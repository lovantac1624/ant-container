package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.view.TextureView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import vn.antcontainer.AntKeepAliveService;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.adb.LocalAdbClient;
import vn.antcontainer.adb.ShellVirtualDisplayProtocol;

/**
 * Client trong tiến trình chính giao tiếp với {@code ShellVirtualDisplayDaemon} (UID 2000) dùng
 * chung qua loopback TCP {@code 127.0.0.1} có xác thực token phiên 128-bit.
 *
 * <ul>
 *   <li>Gộp tất cả cửa sổ đang mở vào <b>1 tiến trình daemon UID 2000 duy nhất</b> (chế độ
 *       {@code --multi}) để loại bỏ chi phí ART VM cho từng cửa sổ và mở cửa sổ thứ 2+ tức thì.</li>
 *   <li>Cấp phát lười và <b>giải phóng ngay</b> {@code previewBitmap}, {@code rawBytes} ở tiến
 *       trình chính cùng đệm RGBA trong daemon sau 1,5 giây kể từ khi cửa sổ thu nhỏ hoặc tắt màn
 *       hình (trừ khi Xếp Gạch đang cần bắt hình ngầm).</li>
 * </ul>
 */
public final class ShellVirtualDisplayClient {

    static final int HANDSHAKE_TIMEOUT_MS = 10_000;
    static final int HANDSHAKE_MAX_ATTEMPTS = 2;
    static final long PREVIEW_RELEASE_GRACE_MS = 1_500L;
    private static final long HANDSHAKE_RETRY_DELAY_MS = 250L;
    private static final int RPC_CONNECT_TIMEOUT_MS = 2_000;
    private static final int RPC_READ_TIMEOUT_MS = 4_000;
    private static final long PREVIEW_FRAME_INTERVAL_MS = 33L;
    private static final long IDLE_SLEEP_MS = 250L;
    private static final long HEARTBEAT_INTERVAL_MS = 3_500L;

    private static final Object SHARED_DAEMON_LOCK = new Object();
    private static SharedDaemonHost sSharedDaemon;

    private static final class SharedDaemonHost {
        final int port;
        final String token;
        final int pid;
        final LocalAdbClient.ShellProcessHandle shellHandle;
        final AtomicBoolean alive = new AtomicBoolean(true);
        final Set<Integer> activeRegions = new HashSet<>();

        SharedDaemonHost(int port, String token, int pid, LocalAdbClient.ShellProcessHandle shellHandle) {
            this.port = port;
            this.token = token;
            this.pid = pid;
            this.shellHandle = shellHandle;
        }

        boolean isUsable() {
            return alive.get() && shellHandle != null && !shellHandle.isClosed();
        }
    }

    private static final class OpenSlotResult {
        final int displayId;
        final int groupId;
        final int state;
        final String combo;
        final boolean independent;

        OpenSlotResult(int displayId, int groupId, int state, String combo, boolean independent) {
            this.displayId = displayId;
            this.groupId = groupId;
            this.state = state;
            this.combo = combo;
            this.independent = independent;
        }
    }

    private static final class RpcConn {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;

        RpcConn(Socket socket) throws Exception {
            this.socket = socket;
            this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 256 * 1024));
            this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 16 * 1024));
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    public final int regionId;
    public final int displayId;
    public final int displayGroupId;
    public final int width;
    public final int height;
    public final int dpi;
    public final int daemonPort;
    public final int daemonPid;
    public final String combo;
    public final boolean independentScreenOff;

    private final SharedDaemonHost sharedHost;
    private final String token;
    private final PowerManager powerManager;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile boolean daemonAlive = true;
    private volatile boolean previewPaused = false;
    private volatile boolean offscreenCaptureRequired = false;
    private volatile long lastPreviewSeq = 0L;
    private volatile int lastObservedDisplayState = -1;
    private boolean loggedSleepSurvival = false;

    private final Object previewLock = new Object();
    private TextureView previewTextureView;

    private final Object grabLock = new Object();
    private RpcConn grabConn;
    private byte[] grabScratchBytes;

    private volatile Thread pumpThread;

    private ShellVirtualDisplayClient(
            Context appCtx,
            int regionId,
            int width,
            int height,
            int dpi,
            SharedDaemonHost sharedHost,
            OpenSlotResult slot) {
        this.regionId = regionId;
        this.displayId = slot.displayId;
        this.displayGroupId = slot.groupId;
        this.width = width;
        this.height = height;
        this.dpi = dpi;
        this.sharedHost = sharedHost;
        this.daemonPort = sharedHost.port;
        this.daemonPid = sharedHost.pid;
        this.combo = slot.combo;
        this.independentScreenOff = slot.independent;
        this.lastObservedDisplayState = slot.state;
        this.token = sharedHost.token;
        this.powerManager = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
    }

    /**
     * Khởi chạy hoặc tái sử dụng {@code ShellVirtualDisplayDaemon} dùng chung ở UID 2000 và mở
     * một khe VirtualDisplay cho {@code regionId}. Phải gọi trên luồng nền.
     */
    public static ShellVirtualDisplayClient start(
            Context context,
            int regionId,
            int width,
            int height,
            int dpi) {
        if (context == null || regionId <= 0) {
            return null;
        }
        if (!LocalAdbClient.getInstance().isConnected()) {
            LaunchDiagnostics.record("ShellVD skipped (ADB not connected): region=" + regionId);
            return null;
        }
        Context appCtx = context.getApplicationContext();

        for (int daemonAttempt = 0; daemonAttempt < 2; daemonAttempt++) {
            boolean reused;
            SharedDaemonHost host;
            synchronized (SHARED_DAEMON_LOCK) {
                reused = sSharedDaemon != null && sSharedDaemon.isUsable();
                host = reused ? sSharedDaemon : startSharedDaemonLocked(appCtx, regionId);
                if (host != null) {
                    sSharedDaemon = host;
                }
            }
            if (host == null) {
                return null;
            }

            if (reused) {
                LaunchDiagnostics.record("ShellVD reusing shared UID 2000 daemon: region=" + regionId
                        + "; daemonPid=" + host.pid + "; port=" + host.port);
            }

            long openStartMs = SystemClock.uptimeMillis();
            RpcConn conn = openAuthenticatedConnection(host.port, host.token,
                    RPC_CONNECT_TIMEOUT_MS, RPC_READ_TIMEOUT_MS);
            if (conn == null) {
                invalidateSharedDaemon(host);
                if (reused) {
                    LaunchDiagnostics.record("ShellVD shared daemon stale, respawning: region=" + regionId);
                    continue;
                }
                LaunchDiagnostics.record("ShellVD failed initial authenticated RPC connect: region=" + regionId
                        + "; port=" + host.port);
                return null;
            }

            OpenAttempt openAttempt = openDisplaySlot(conn, regionId, width, height, dpi);
            OpenSlotResult slot = openAttempt.slot;
            if (slot == null) {
                conn.closeQuietly();
                if (openAttempt.daemonResponded) {
                    // The daemon is alive and refused THIS slot (e.g. a
                    // display limit). Other regions share the daemon;
                    // killing it would drop every open display.
                    LaunchDiagnostics.record("ShellVD open display refused by live daemon: region="
                            + regionId);
                    return null;
                }
                invalidateSharedDaemon(host);
                if (reused) {
                    LaunchDiagnostics.record("ShellVD open display failed on reused daemon, respawning: region="
                            + regionId);
                    continue;
                }
                LaunchDiagnostics.record("ShellVD open display failed: region=" + regionId);
                return null;
            }

            synchronized (SHARED_DAEMON_LOCK) {
                host.activeRegions.add(regionId);
            }

            ShellVirtualDisplayClient client = new ShellVirtualDisplayClient(
                    appCtx, regionId, width, height, dpi, host, slot);
            client.startPumpThread(conn);
            long openElapsedMs = Math.max(0L, SystemClock.uptimeMillis() - openStartMs);
            LaunchDiagnostics.record("ShellVD ready: region=" + regionId
                    + "; displayId=" + slot.displayId
                    + "; groupId=" + slot.groupId
                    + "; independent=" + slot.independent
                    + "; combo=" + slot.combo
                    + "; sharedDaemonPid=" + host.pid
                    + "; reused=" + reused
                    + "; port=" + host.port
                    + "; openMs=" + openElapsedMs);
            return client;
        }
        return null;
    }

    private static SharedDaemonHost startSharedDaemonLocked(Context appCtx, int triggerRegionId) {
        String apkPath = (appCtx.getApplicationInfo() != null)
                ? appCtx.getApplicationInfo().sourceDir
                : null;
        if (apkPath == null || apkPath.trim().isEmpty()) {
            LaunchDiagnostics.record("ShellVD failed: missing APK sourceDir for region=" + triggerRegionId);
            return null;
        }
        String helperExecPath = (appCtx.getApplicationInfo() != null)
                ? ShellVirtualDisplayProtocol.resolveHelperExecPath(appCtx.getApplicationInfo().nativeLibraryDir)
                : "";

        String token = generateSessionToken();
        String launchCmd = ShellVirtualDisplayProtocol.buildMultiLaunchCommand(
                apkPath, helperExecPath, token, Process.myPid());
        if (launchCmd.isEmpty()) {
            LaunchDiagnostics.record("ShellVD failed: invalid shared daemon launch parameters");
            return null;
        }

        for (int attempt = 0; attempt < HANDSHAKE_MAX_ATTEMPTS; attempt++) {
            LocalAdbClient.ShellProcessHandle shellHandle = null;
            long attemptStartMs = SystemClock.uptimeMillis();
            try {
                if (attempt == 0) {
                    LaunchDiagnostics.record("ShellVD starting shared UID 2000 daemon: triggerRegion="
                            + triggerRegionId
                            + "; keepAliveEnabled=" + AntKeepAliveService.isKeepAliveEnabled(appCtx));
                } else {
                    LaunchDiagnostics.record("ShellVD retrying shared UID 2000 daemon: triggerRegion="
                            + triggerRegionId
                            + "; attempt=" + (attempt + 1) + "/" + HANDSHAKE_MAX_ATTEMPTS);
                }
                shellHandle = LocalAdbClient.getInstance().startLongRunningShell(launchCmd);
                if (shellHandle == null) {
                    LaunchDiagnostics.record("ShellVD failed: could not open ADB shell stream");
                    return null;
                }

                String stdout = shellHandle.waitForOutputMatching(
                        out -> ShellVirtualDisplayProtocol.findReadyLine(out) != null,
                        HANDSHAKE_TIMEOUT_MS);
                long elapsedMs = Math.max(0L, SystemClock.uptimeMillis() - attemptStartMs);
                ShellVirtualDisplayProtocol.ReadyInfo ready = ShellVirtualDisplayProtocol.findReadyLine(stdout);
                if (ready == null) {
                    boolean streamClosed = shellHandle.isClosed();
                    String compactOut = compactDiag(stdout);
                    LaunchDiagnostics.record("ShellVD handshake timed out / no READY line (region="
                            + triggerRegionId
                            + "; elapsedMs=" + elapsedMs
                            + "; timeoutMs=" + HANDSHAKE_TIMEOUT_MS
                            + "; closed=" + streamClosed
                            + "; out=" + (compactOut.isEmpty() ? "<empty>" : compactOut) + ")");
                    shellHandle.close();
                    if (shouldRetryHandshake(attempt, HANDSHAKE_MAX_ATTEMPTS, streamClosed, compactOut)
                            && LocalAdbClient.getInstance().isConnected()) {
                        sleepQuietly(HANDSHAKE_RETRY_DELAY_MS);
                        continue;
                    }
                    return null;
                }
                if (!ShellVirtualDisplayProtocol.constantTimeEquals(token, ready.token)) {
                    LaunchDiagnostics.record("ShellVD shared daemon handshake token mismatch");
                    shellHandle.close();
                    return null;
                }
                if (!ready.ok || ready.daemonPort <= 0) {
                    LaunchDiagnostics.record("ShellVD shared daemon reported failure: error=" + ready.error);
                    shellHandle.close();
                    return null;
                }

                LaunchDiagnostics.record("ShellVD shared daemon ready: daemonPid=" + ready.pid
                        + "; port=" + ready.daemonPort
                        + "; combo=" + ready.combo
                        + "; elapsedMs=" + elapsedMs);
                return new SharedDaemonHost(ready.daemonPort, token, ready.pid, shellHandle);
            } catch (Throwable err) {
                if (shellHandle != null) {
                    shellHandle.close();
                }
                LaunchDiagnostics.record("ShellVD shared daemon startup failed: "
                        + err.getClass().getSimpleName() + ": " + err.getMessage());
                return null;
            }
        }
        return null;
    }

    private static final class OpenAttempt {
        OpenSlotResult slot;
        // True when the daemon answered the open request at all (even
        // with an error): the daemon is alive, so a refusal is specific
        // to this region's slot and must not tear the daemon down for
        // every other region sharing it.
        boolean daemonResponded;
    }

    private static OpenAttempt openDisplaySlot(
            RpcConn conn, int regionId, int width, int height, int dpi) {
        OpenAttempt attempt = new OpenAttempt();
        try {
            conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_OPEN_DISPLAY);
            conn.out.writeInt(regionId);
            conn.out.writeInt(width);
            conn.out.writeInt(height);
            conn.out.writeInt(dpi);
            conn.out.flush();

            int status = conn.in.readInt();
            attempt.daemonResponded = true;
            if (status != ShellVirtualDisplayProtocol.STATUS_OK) {
                return attempt;
            }
            int displayId = conn.in.readInt();
            int groupId = conn.in.readInt();
            int state = conn.in.readInt();
            String combo = conn.in.readUTF();
            boolean independent = conn.in.readBoolean();
            if (displayId <= 0) {
                return attempt;
            }
            attempt.slot = new OpenSlotResult(displayId, groupId, state, combo, independent);
            return attempt;
        } catch (Throwable err) {
            LaunchDiagnostics.record("ShellVD CMD_OPEN_DISPLAY error (region=" + regionId + "): "
                    + err.getClass().getSimpleName());
            return attempt;
        }
    }

    private static void invalidateSharedDaemon(SharedDaemonHost host) {
        if (host == null) return;
        host.alive.set(false);
        synchronized (SHARED_DAEMON_LOCK) {
            if (sSharedDaemon == host) {
                sSharedDaemon = null;
            }
        }
        if (host.shellHandle != null) {
            try {
                host.shellHandle.close();
            } catch (Throwable ignored) {
            }
        }
    }

    static boolean shouldRetryHandshake(
            int attemptIndex,
            int maxAttempts,
            boolean streamClosed,
            String compactStdout) {
        return attemptIndex >= 0
                && (attemptIndex + 1) < maxAttempts
                && streamClosed
                && (compactStdout == null || compactStdout.trim().isEmpty());
    }

    static boolean shouldReleasePreviewBuffers(
            boolean shouldRenderPreview,
            long hiddenSinceMs,
            long nowMs,
            long graceMs) {
        return !shouldRenderPreview && hiddenSinceMs > 0L && (nowMs - hiddenSinceMs) >= graceMs;
    }

    private static String compactDiag(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().replace('\r', ' ').replace('\n', '|');
        return cleaned.length() > 300 ? cleaned.substring(0, 300) + "..." : cleaned;
    }

    public boolean isAlive() {
        return !closed.get() && daemonAlive && sharedHost != null && sharedHost.alive.get();
    }

    public int getLastObservedDisplayState() {
        return lastObservedDisplayState;
    }

    public void attachPreviewTextureView(TextureView textureView) {
        synchronized (previewLock) {
            this.previewTextureView = textureView;
            this.lastPreviewSeq = 0L;
        }
    }

    public void detachPreviewTextureView(TextureView textureView) {
        synchronized (previewLock) {
            if (textureView == null || this.previewTextureView == textureView) {
                this.previewTextureView = null;
            }
        }
    }

    public void setPreviewPaused(boolean paused) {
        this.previewPaused = paused;
        if (!paused) {
            this.lastPreviewSeq = 0L;
        }
    }

    public void setOffscreenCaptureRequired(boolean required) {
        this.offscreenCaptureRequired = required;
        releaseIdleGrabConnection();
    }

    private volatile boolean remoteCaptureRequired;
    private volatile boolean automateCaptureRequired;

    public void setRemoteCaptureRequired(boolean required) {
        remoteCaptureRequired = required;
        releaseIdleGrabConnection();
    }

    public void setAutoMateCaptureRequired(boolean required) {
        automateCaptureRequired = required;
        releaseIdleGrabConnection();
    }

    private void releaseIdleGrabConnection() {
        if (!offscreenCaptureRequired && !remoteCaptureRequired && !automateCaptureRequired) {
            synchronized (grabLock) {
                if (!offscreenCaptureRequired && !remoteCaptureRequired && !automateCaptureRequired) {
                    closeGrabConnLocked();
                    grabScratchBytes = null;
                }
            }
        }
    }

    public void requestPreviewRepaint() {
        this.lastPreviewSeq = 0L;
    }

    /**
     * Lấy trực tiếp khung hình {@code RGBA_8888} kích thước {@code width x height}
     * từ khe VirtualDisplay của vùng này trong daemon UID 2000.
     */
    public boolean grabLatestRgbaFrame(ByteBuffer dstBuffer) {
        return grabRgbaFrame(dstBuffer, 0L, 350) >= 0L;
    }

    long grabRgbaFrame(ByteBuffer dstBuffer, long previousSequence, int waitMs) {
        if (closed.get() || !daemonAlive || dstBuffer == null) {
            return -1L;
        }
        int expectedBytes = width * height * 4;
        if (dstBuffer.capacity() < expectedBytes) {
            return -1L;
        }

        synchronized (grabLock) {
            for (int attempt = 0; attempt < 2; attempt++) {
                if (closed.get() || !daemonAlive) return -1L;
                try {
                    if (grabConn == null) {
                        grabConn = openAuthenticatedConnection();
                        if (grabConn == null) {
                            return -1L;
                        }
                    }
                    if (grabScratchBytes == null || grabScratchBytes.length != expectedBytes) {
                        grabScratchBytes = new byte[expectedBytes];
                    }
                    grabConn.out.writeInt(ShellVirtualDisplayProtocol.CMD_GRAB_RGBA_REGION);
                    grabConn.out.writeInt(regionId);
                    grabConn.out.writeLong(previousSequence);
                    grabConn.out.writeInt(waitMs);
                    grabConn.out.flush();

                    int status = grabConn.in.readInt();
                    if (status == ShellVirtualDisplayProtocol.STATUS_NO_FRAME) {
                        return -1L;
                    }
                    if (status == ShellVirtualDisplayProtocol.STATUS_UNCHANGED) {
                        grabConn.in.readLong();
                        return -1L;
                    }
                    if (status != ShellVirtualDisplayProtocol.STATUS_OK) {
                        closeGrabConnLocked();
                        return -1L;
                    }

                    int fw = grabConn.in.readInt();
                    int fh = grabConn.in.readInt();
                    long sequence = grabConn.in.readLong();
                    int byteLen = grabConn.in.readInt();
                    if (fw != width || fh != height || byteLen != expectedBytes) {
                        closeGrabConnLocked();
                        return -1L;
                    }
                    grabConn.in.readFully(grabScratchBytes, 0, byteLen);
                    dstBuffer.clear();
                    dstBuffer.put(grabScratchBytes, 0, byteLen);
                    dstBuffer.rewind();
                    return sequence;
                } catch (Throwable err) {
                    closeGrabConnLocked();
                    if (attempt == 1) {
                        LaunchDiagnostics.recordThrottled(
                                "shell_vd_grab_err_" + regionId,
                                "ShellVD offscreen grab failed (region=" + regionId + "): "
                                        + err.getClass().getSimpleName(),
                                5_000L);
                    }
                }
            }
            return -1L;
        }
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        daemonAlive = false;
        offscreenCaptureRequired = false;
        automateCaptureRequired = false;
        synchronized (previewLock) {
            previewTextureView = null;
        }
        synchronized (grabLock) {
            closeGrabConnLocked();
            grabScratchBytes = null;
        }
        Thread pt = pumpThread;
        pumpThread = null;
        if (pt != null) {
            pt.interrupt();
        }
        final boolean shutdownSharedDaemon;
        synchronized (SHARED_DAEMON_LOCK) {
            sharedHost.activeRegions.remove(regionId);
            shutdownSharedDaemon = sharedHost.activeRegions.isEmpty();
            if (shutdownSharedDaemon && sSharedDaemon == sharedHost) {
                sSharedDaemon = null;
                sharedHost.alive.set(false);
            }
        }
        LaunchDiagnostics.runBackground("vd-shell-stop-r" + regionId, () -> {
            sendCloseSlotBestEffort(shutdownSharedDaemon);
            if (shutdownSharedDaemon && sharedHost.shellHandle != null) {
                sharedHost.shellHandle.close();
            }
        });
    }

    private void sendCloseSlotBestEffort(boolean shutdownDaemon) {
        RpcConn conn = null;
        try {
            conn = openAuthenticatedConnection(1_000, 1_000);
            if (conn != null) {
                conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_CLOSE_DISPLAY);
                conn.out.writeInt(regionId);
                conn.out.writeInt(displayId);
                conn.out.flush();
                conn.in.readInt();
                if (shutdownDaemon) {
                    conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_SHUTDOWN);
                    conn.out.flush();
                    conn.in.readInt();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) {
                conn.closeQuietly();
            }
        }
    }

    // Any well-formed reply to a ping - OK or error - proves the shared
    // daemon process is alive and answering.
    private boolean probeDaemonAlive() {
        RpcConn probe = null;
        try {
            probe = openAuthenticatedConnection(1_000, 1_000);
            if (probe == null) {
                return false;
            }
            probe.out.writeInt(ShellVirtualDisplayProtocol.CMD_PING_REGION);
            probe.out.writeInt(regionId);
            probe.out.flush();
            probe.in.readInt();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (probe != null) {
                probe.closeQuietly();
            }
        }
    }

    private void closeGrabConnLocked() {
        if (grabConn != null) {
            grabConn.closeQuietly();
            grabConn = null;
        }
    }

    private RpcConn openAuthenticatedConnection() {
        return openAuthenticatedConnection(daemonPort, token, RPC_CONNECT_TIMEOUT_MS, RPC_READ_TIMEOUT_MS);
    }

    private RpcConn openAuthenticatedConnection(int connectTimeoutMs, int readTimeoutMs) {
        return openAuthenticatedConnection(daemonPort, token, connectTimeoutMs, readTimeoutMs);
    }

    private static RpcConn openAuthenticatedConnection(
            int port, String sessionToken, int connectTimeoutMs, int readTimeoutMs) {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.setTcpNoDelay(true);
            socket.setReceiveBufferSize(2 * 1024 * 1024);
            socket.connect(new InetSocketAddress("127.0.0.1", port), connectTimeoutMs);
            socket.setSoTimeout(readTimeoutMs);
            RpcConn conn = new RpcConn(socket);
            conn.out.writeInt(ShellVirtualDisplayProtocol.MAGIC);
            conn.out.writeUTF(sessionToken);
            conn.out.flush();
            int status = conn.in.readInt();
            if (status != ShellVirtualDisplayProtocol.STATUS_OK) {
                conn.closeQuietly();
                return null;
            }
            return conn;
        } catch (Throwable err) {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    private boolean isScreenInteractive() {
        try {
            return powerManager == null || powerManager.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean hasAvailablePreviewTexture() {
        synchronized (previewLock) {
            return previewTextureView != null && previewTextureView.isAvailable();
        }
    }

    private void startPumpThread(RpcConn initialConn) {
        Thread thread = new Thread(() -> runPumpLoop(initialConn), "ant-shell-vd-pump-r" + regionId);
        thread.setDaemon(true);
        pumpThread = thread;
        thread.start();
    }

    private boolean sendCaptureActiveState(RpcConn conn, boolean active) throws Exception {
        conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_SET_CAPTURE_ACTIVE);
        conn.out.writeInt(regionId);
        conn.out.writeInt(active ? 1 : 0);
        conn.out.flush();
        return conn.in.readInt() == ShellVirtualDisplayProtocol.STATUS_OK;
    }

    private void runPumpLoop(RpcConn initialConn) {
        RpcConn conn = initialConn;
        int frameBytes = width * height * 4;
        byte[] rawBytes = null;
        ByteBuffer wrappedBuf = null;
        Bitmap previewBitmap = null;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Rect dstRect = new Rect();

        long lastHeartbeatMs = SystemClock.uptimeMillis();
        long hiddenSinceMs = 0L;
        boolean daemonCaptureActive = true;
        int consecutiveFailures = 0;

        try {
            while (!closed.get()) {
                if (conn == null) {
                    conn = openAuthenticatedConnection();
                    if (conn == null) {
                        consecutiveFailures++;
                        if (consecutiveFailures >= 4) {
                            daemonAlive = false;
                            invalidateSharedDaemon(sharedHost);
                            LaunchDiagnostics.record("ShellVD daemon connection lost: region=" + regionId
                                    + "; displayId=" + displayId);
                            break;
                        }
                        sleepQuietly(400L);
                        continue;
                    }
                    consecutiveFailures = 0;
                    lastPreviewSeq = 0L;
                    daemonCaptureActive = true;
                }

                boolean interactive = isScreenInteractive();
                boolean shouldRenderPreview = interactive && !previewPaused && hasAvailablePreviewTexture();

                if (!shouldRenderPreview) {
                    long now = SystemClock.uptimeMillis();
                    if (hiddenSinceMs == 0L) {
                        hiddenSinceMs = now;
                    }
                    if (shouldReleasePreviewBuffers(false, hiddenSinceMs, now, PREVIEW_RELEASE_GRACE_MS)) {
                        boolean releasedLocal = false;
                        if (previewBitmap != null) {
                            if (!previewBitmap.isRecycled()) {
                                previewBitmap.recycle();
                            }
                            previewBitmap = null;
                            releasedLocal = true;
                        }
                        if (rawBytes != null) {
                            rawBytes = null;
                            wrappedBuf = null;
                            releasedLocal = true;
                        }
                        boolean desiredDaemonCapture = offscreenCaptureRequired || remoteCaptureRequired || automateCaptureRequired;
                        if (daemonCaptureActive != desiredDaemonCapture) {
                            try {
                                if (sendCaptureActiveState(conn, desiredDaemonCapture)) {
                                    daemonCaptureActive = desiredDaemonCapture;
                                    lastHeartbeatMs = now;
                                    consecutiveFailures = 0;
                                }
                            } catch (Throwable err) {
                                conn.closeQuietly();
                                conn = null;
                                consecutiveFailures++;
                                sleepQuietly(IDLE_SLEEP_MS);
                                continue;
                            }
                        }
                        if (releasedLocal) {
                            LaunchDiagnostics.recordThrottled(
                                    "shell_vd_buf_release_" + regionId,
                                    "ShellVD released hidden preview buffers: region=" + regionId
                                            + "; daemonCaptureActive=" + daemonCaptureActive,
                                    10_000L);
                        }
                    }

                    if (now - lastHeartbeatMs >= HEARTBEAT_INTERVAL_MS) {
                        try {
                            conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_PING_REGION);
                            conn.out.writeInt(regionId);
                            conn.out.flush();
                            int st = conn.in.readInt();
                            if (st == ShellVirtualDisplayProtocol.STATUS_OK) {
                                conn.in.readInt(); // displayId
                                int gid = conn.in.readInt();
                                int dState = conn.in.readInt();
                                conn.in.readLong(); // seq
                                lastObservedDisplayState = dState;
                                lastHeartbeatMs = now;
                                consecutiveFailures = 0;
                                if (!interactive && !loggedSleepSurvival) {
                                    loggedSleepSurvival = true;
                                    LaunchDiagnostics.record("ShellVD sleep heartbeat: region=" + regionId
                                            + "; displayId=" + displayId
                                            + "; groupId=" + gid
                                            + "; vdState=" + dState);
                                }
                            } else {
                                conn.closeQuietly();
                                conn = null;
                            }
                        } catch (Throwable err) {
                            conn.closeQuietly();
                            conn = null;
                            consecutiveFailures++;
                        }
                    }
                    sleepQuietly(IDLE_SLEEP_MS);
                    continue;
                }

                hiddenSinceMs = 0L;
                if (!daemonCaptureActive) {
                    try {
                        if (sendCaptureActiveState(conn, true)) {
                            daemonCaptureActive = true;
                            lastPreviewSeq = 0L;
                        }
                    } catch (Throwable err) {
                        conn.closeQuietly();
                        conn = null;
                        consecutiveFailures++;
                        sleepQuietly(100L);
                        continue;
                    }
                }
                if (rawBytes == null) {
                    rawBytes = new byte[frameBytes];
                    wrappedBuf = ByteBuffer.wrap(rawBytes);
                }
                if (previewBitmap == null || previewBitmap.isRecycled()) {
                    previewBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                }

                long tickStart = SystemClock.uptimeMillis();
                try {
                    long waitSeq = lastPreviewSeq;
                    conn.out.writeInt(ShellVirtualDisplayProtocol.CMD_GRAB_RGBA_REGION);
                    conn.out.writeInt(regionId);
                    conn.out.writeLong(waitSeq);
                    conn.out.writeInt(45);
                    conn.out.flush();

                    int status = conn.in.readInt();
                    lastHeartbeatMs = SystemClock.uptimeMillis();
                    consecutiveFailures = 0;

                    if (status == ShellVirtualDisplayProtocol.STATUS_UNCHANGED) {
                        conn.in.readLong();
                        continue;
                    }
                    if (status == ShellVirtualDisplayProtocol.STATUS_NO_FRAME) {
                        sleepQuietly(50L);
                        continue;
                    }
                    if (status != ShellVirtualDisplayProtocol.STATUS_OK) {
                        conn.closeQuietly();
                        conn = null;
                        continue;
                    }

                    int fw = conn.in.readInt();
                    int fh = conn.in.readInt();
                    long seq = conn.in.readLong();
                    int byteLen = conn.in.readInt();
                    if (fw != width || fh != height || byteLen != frameBytes) {
                        conn.closeQuietly();
                        conn = null;
                        continue;
                    }
                    conn.in.readFully(rawBytes, 0, byteLen);
                    lastPreviewSeq = seq;

                    wrappedBuf.clear();
                    previewBitmap.copyPixelsFromBuffer(wrappedBuf);

                    synchronized (previewLock) {
                        TextureView tv = previewTextureView;
                        if (tv != null && tv.isAvailable() && !previewPaused && !closed.get()) {
                            Canvas canvas = null;
                            try {
                                canvas = tv.lockCanvas();
                                if (canvas != null) {
                                    dstRect.set(0, 0, canvas.getWidth(), canvas.getHeight());
                                    canvas.drawBitmap(previewBitmap, null, dstRect, paint);
                                }
                            } catch (Throwable drawErr) {
                                LaunchDiagnostics.recordThrottled(
                                        "shell_vd_preview_draw_" + regionId,
                                        "ShellVD preview draw skipped (region=" + regionId + "): "
                                                + drawErr.getClass().getSimpleName(),
                                        10_000L);
                            } finally {
                                if (canvas != null) {
                                    try {
                                        tv.unlockCanvasAndPost(canvas);
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                    }

                    long elapsed = SystemClock.uptimeMillis() - tickStart;
                    if (elapsed < PREVIEW_FRAME_INTERVAL_MS) {
                        sleepQuietly(PREVIEW_FRAME_INTERVAL_MS - elapsed);
                    }
                } catch (Throwable err) {
                    conn.closeQuietly();
                    conn = null;
                    consecutiveFailures++;
                    if (consecutiveFailures >= 4) {
                        daemonAlive = false;
                        if (probeDaemonAlive()) {
                            // Only this region's slot is gone; the daemon
                            // still serves the other regions and stays up.
                            LaunchDiagnostics.record("ShellVD pump stopped (slot lost, daemon alive): region="
                                    + regionId + "; err=" + err.getClass().getSimpleName());
                        } else {
                            invalidateSharedDaemon(sharedHost);
                            LaunchDiagnostics.record("ShellVD pump stopped after repeated errors: region=" + regionId
                                    + "; err=" + err.getClass().getSimpleName());
                        }
                        break;
                    }
                    sleepQuietly(150L);
                }
            }
        } finally {
            if (conn != null) {
                conn.closeQuietly();
            }
            if (previewBitmap != null && !previewBitmap.isRecycled()) {
                previewBitmap.recycle();
            }
        }
    }

    private static void sleepQuietly(long ms) {
        if (ms <= 0L) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static String generateSessionToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
