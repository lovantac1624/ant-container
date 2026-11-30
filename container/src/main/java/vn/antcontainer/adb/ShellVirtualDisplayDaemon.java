package vn.antcontainer.adb;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Surface;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Daemon chạy dưới quyền ADB Shell (UID 2000) qua {@code app_process}, sở hữu các
 * {@link VirtualDisplay} thuộc nhóm hiển thị độc lập ({@code TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED})
 * gắn trực tiếp vào {@link ImageReader} ({@code RGBA_8888}).
 *
 * <p>Hỗ trợ 2 chế độ:
 * <ul>
 *   <li><b>Chế độ dùng chung ({@code --multi})</b>: một tiến trình {@code app_process} duy nhất
 *       phục vụ đồng thời nhiều vùng qua {@code CMD_OPEN_DISPLAY} / {@code CMD_CLOSE_DISPLAY} /
 *       {@code CMD_PING_REGION} / {@code CMD_GRAB_RGBA_REGION} / {@code CMD_SET_CAPTURE_ACTIVE},
 *       loại bỏ việc nhân bản ART VM và tự xả bộ đệm {@code latestRgba}/{@code scratchRgba}/
 *       {@code sendBuf} khi cửa sổ ẩn.</li>
 *   <li><b>Chế độ tương thích đơn vùng</b>: giữ nguyên CLI 6 tham số cũ.</li>
 * </ul>
 */
public final class ShellVirtualDisplayDaemon {

    private static final long HEARTBEAT_TIMEOUT_MS = 25_000L;
    private static final long EMPTY_SLOTS_IDLE_TIMEOUT_MS = 15_000L;
    private static final long WATCHDOG_INTERVAL_MS = 2_000L;
    private static final int SHELL_UID = 2000;
    private static final int IMAGE_READER_MAX_IMAGES = 2;

    private final boolean multiMode;
    private final int initialRegionId;
    private final int initialWidth;
    private final int initialHeight;
    private final int initialDpi;
    private final String token;
    private final int parentPid;

    private final AtomicBoolean running = new AtomicBoolean(true);
    private volatile long lastClientActivityMs = SystemClock.uptimeMillis();
    private volatile long emptySinceMs = 0L;
    private volatile ServerSocket serverSocket;
    private volatile Context baseSystemContext;
    private volatile HandlerThread imageThread;
    private volatile Handler imageHandler;

    private final Object slotLifecycleLock = new Object();
    private final Map<Integer, DisplaySlot> slots = new ConcurrentHashMap<>();

    private static final class DisplaySlot {
        final int regionId;
        final int width;
        final int height;
        final int dpi;
        final int frameBytes;

        final Object frameLock = new Object();
        boolean captureActive = true;
        byte[] latestRgba;
        byte[] scratchRgba;
        boolean hasFrame = false;
        long frameSeq = 0L;

        final AtomicBoolean closed = new AtomicBoolean(false);
        volatile VirtualDisplay virtualDisplay;
        volatile ImageReader imageReader;
        volatile int displayId = -1;
        volatile int displayGroupId = -1;
        volatile int displayState = -1;
        volatile String activeCombo = "none";
        volatile String lastCreateError = "none";

        DisplaySlot(int regionId, int width, int height, int dpi) {
            this.regionId = regionId;
            this.width = width;
            this.height = height;
            this.dpi = dpi;
            this.frameBytes = width * height * 4;
        }

        void setCaptureActive(boolean active) {
            synchronized (frameLock) {
                if (this.captureActive == active) return;
                this.captureActive = active;
                if (!active) {
                    // Giải phóng ngay ~9.2 MB đệm RGBA khi cửa sổ đang ẩn và không cần bắt hình.
                    this.latestRgba = null;
                    this.scratchRgba = null;
                    this.hasFrame = false;
                }
                frameLock.notifyAll();
            }
        }

        void onImageAvailable(ImageReader reader, AtomicBoolean daemonRunning) {
            if (!daemonRunning.get() || closed.get()) return;
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image == null) return;
                byte[] targetScratch;
                synchronized (frameLock) {
                    if (!captureActive || closed.get()) {
                        return;
                    }
                    if (scratchRgba == null || scratchRgba.length != frameBytes) {
                        scratchRgba = new byte[frameBytes];
                    }
                    targetScratch = scratchRgba;
                }
                Image.Plane[] planes = image.getPlanes();
                if (planes == null || planes.length == 0 || planes[0] == null) return;
                Image.Plane p0 = planes[0];
                if (ShellVirtualDisplayProtocol.packRgbaImage(
                        p0.getBuffer(),
                        width,
                        height,
                        p0.getPixelStride(),
                        p0.getRowStride(),
                        targetScratch)) {
                    synchronized (frameLock) {
                        if (!captureActive || closed.get()) {
                            return;
                        }
                        byte[] prev = latestRgba;
                        latestRgba = targetScratch;
                        scratchRgba = prev;
                        hasFrame = true;
                        frameSeq++;
                        frameLock.notifyAll();
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (image != null) {
                    try {
                        image.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        void refreshDisplaySnapshot() {
            int did = displayId;
            if (did < 0) return;
            try {
                Class<?> dmgClass = Class.forName("android.hardware.display.DisplayManagerGlobal");
                Object dmg = dmgClass.getMethod("getInstance").invoke(null);
                Object info = dmgClass.getMethod("getDisplayInfo", int.class).invoke(dmg, did);
                if (info != null) {
                    displayState = readIntFieldSafe(info, "state", displayState);
                    displayGroupId = readIntFieldSafe(info, "displayGroupId", displayGroupId);
                }
            } catch (Throwable ignored) {
            }
        }

        void close() {
            if (!closed.compareAndSet(false, true)) return;
            synchronized (frameLock) {
                captureActive = false;
                latestRgba = null;
                scratchRgba = null;
                hasFrame = false;
                frameLock.notifyAll();
            }
            VirtualDisplay vd = virtualDisplay;
            virtualDisplay = null;
            if (vd != null) {
                try {
                    vd.release();
                } catch (Throwable ignored) {
                }
            }
            ImageReader reader = imageReader;
            imageReader = null;
            if (reader != null) {
                try {
                    reader.setOnImageAvailableListener(null, null);
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private ShellVirtualDisplayDaemon(
            boolean multiMode,
            int regionId,
            int width,
            int height,
            int dpi,
            String token,
            int parentPid) {
        this.multiMode = multiMode;
        this.initialRegionId = regionId;
        this.initialWidth = width;
        this.initialHeight = height;
        this.initialDpi = dpi;
        this.token = token;
        this.parentPid = parentPid;
    }

    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        if (args == null || args.length < 3) {
            emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine("", "invalid_arg_count"));
            System.exit(2);
            return;
        }
        ShellVirtualDisplayDaemon daemon;
        if (ShellVirtualDisplayProtocol.MULTI_MODE_ARG.equals(args[0])) {
            String token = ShellVirtualDisplayProtocol.sanitizeToken(args[1]);
            int parentPid = parseInt(args[2], 0);
            if (token.isEmpty()) {
                emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine("", "invalid_multi_args"));
                System.exit(2);
                return;
            }
            daemon = new ShellVirtualDisplayDaemon(true, 0, 0, 0, 0, token, parentPid);
        } else {
            if (args.length < 6) {
                emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine("", "invalid_arg_count"));
                System.exit(2);
                return;
            }
            int regionId = parseInt(args[0], -1);
            int width = parseInt(args[1], -1);
            int height = parseInt(args[2], -1);
            int dpi = parseInt(args[3], -1);
            String token = ShellVirtualDisplayProtocol.sanitizeToken(args[4]);
            int parentPid = parseInt(args[5], 0);
            if (regionId <= 0
                    || !isValidDisplayParams(width, height, dpi)
                    || token.isEmpty()) {
                emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine(token, "invalid_args"));
                System.exit(2);
                return;
            }
            daemon = new ShellVirtualDisplayDaemon(false, regionId, width, height, dpi, token, parentPid);
        }

        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
        } catch (Throwable ignored) {
        }

        int exitCode = daemon.run();
        System.exit(exitCode);
    }

    private static boolean isValidDisplayParams(int width, int height, int dpi) {
        return width >= ShellVirtualDisplayProtocol.MIN_DIMENSION
                && width <= ShellVirtualDisplayProtocol.MAX_DIMENSION
                && height >= ShellVirtualDisplayProtocol.MIN_DIMENSION
                && height <= ShellVirtualDisplayProtocol.MAX_DIMENSION
                && dpi >= ShellVirtualDisplayProtocol.MIN_DPI
                && dpi <= ShellVirtualDisplayProtocol.MAX_DPI
                && ((long) width * (long) height * 4L) <= ShellVirtualDisplayProtocol.MAX_FRAME_BYTES;
    }

    @SuppressLint("WrongConstant")
    private int run() {
        try {
            // Bind loopback ServerSocket BEFORE dropping root UID 0 -> SHELL_UID 2000 so
            // CONFIG_ANDROID_PARANOID_NETWORK kernels never reject socket(AF_INET).
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            ServerSocket srv = new ServerSocket(0, 16, loopback);
            serverSocket = srv;
            int daemonPort = srv.getLocalPort();

            String uidDropState = dropRootToShellUidIfNeeded();
            baseSystemContext = obtainSystemContext();

            HandlerThread ht = new HandlerThread(multiMode
                    ? "ant-shell-vd-img-shared"
                    : ("ant-shell-vd-img-r" + initialRegionId));
            ht.start();
            imageThread = ht;
            imageHandler = new Handler(ht.getLooper());

            if (multiMode) {
                String readyLine = ShellVirtualDisplayProtocol.formatReadyLine(
                        token,
                        daemonPort,
                        0,
                        0,
                        0,
                        "MULTI_DAEMON@" + uidDropState,
                        true,
                        Process.myPid());
                emitStdoutLine(readyLine);
            } else {
                DisplaySlot slot = openSlotLocked(initialRegionId, initialWidth, initialHeight, initialDpi);
                if (slot == null) {
                    emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine(
                            token,
                            "create_virtual_display_failed:uid=" + Process.myUid()
                                    + ":" + uidDropState));
                    cleanup();
                    return 3;
                }
                boolean independent = slot.displayGroupId > 0;
                String readyLine = ShellVirtualDisplayProtocol.formatReadyLine(
                        token,
                        daemonPort,
                        slot.displayId,
                        slot.displayGroupId,
                        slot.displayState,
                        slot.activeCombo,
                        independent,
                        Process.myPid());
                emitStdoutLine(readyLine);
            }

            startWatchdog();
            acceptLoop(srv);
            return 0;
        } catch (Throwable fatal) {
            emitStdoutLine(ShellVirtualDisplayProtocol.formatFailLine(
                    token, fatal.getClass().getSimpleName() + ":" + fatal.getMessage()));
            return 4;
        } finally {
            cleanup();
        }
    }

    @SuppressLint("WrongConstant")
    private DisplaySlot openSlotLocked(int regionId, int width, int height, int dpi) {
        if (regionId <= 0 || !isValidDisplayParams(width, height, dpi)
                || baseSystemContext == null || imageHandler == null) {
            return null;
        }
        DisplaySlot existing = slots.remove(regionId);
        if (existing != null) {
            existing.close();
        }
        DisplaySlot slot = new DisplaySlot(regionId, width, height, dpi);
        ImageReader reader = ImageReader.newInstance(
                width, height, PixelFormat.RGBA_8888, IMAGE_READER_MAX_IMAGES);
        slot.imageReader = reader;
        reader.setOnImageAvailableListener(r -> slot.onImageAvailable(r, running), imageHandler);

        if (!createVirtualDisplayProgressive(baseSystemContext, slot, reader.getSurface())) {
            slot.close();
            return null;
        }
        slots.put(regionId, slot);
        emptySinceMs = 0L;
        return slot;
    }

    // A close names the display it was issued for. The client's close
    // RPC is asynchronous: if the region was reopened in the meantime,
    // its slot is a new incarnation with a different displayId, and the
    // stale close must not kill it (the host would still believe the
    // region is live, leaving a black display nothing detects).
    private void closeSlotIfDisplayMatches(int regionId, int expectedDisplayId) {
        synchronized (slotLifecycleLock) {
            DisplaySlot slot = slots.get(regionId);
            if (slot == null) {
                return;
            }
            if (expectedDisplayId > 0 && slot.displayId != expectedDisplayId) {
                return;
            }
            slots.remove(regionId);
            slot.close();
            if (slots.isEmpty()) {
                emptySinceMs = SystemClock.uptimeMillis();
            }
        }
    }

    private void closeSlot(int regionId) {
        synchronized (slotLifecycleLock) {
            DisplaySlot slot = slots.remove(regionId);
            if (slot != null) {
                slot.close();
            }
            if (slots.isEmpty()) {
                emptySinceMs = SystemClock.uptimeMillis();
            }
        }
    }

    @SuppressWarnings("deprecation")
    static String dropRootToShellUidIfNeeded() {
        int currentUid = Process.myUid();
        if (currentUid != 0) {
            return "uid" + currentUid;
        }
        try {
            android.system.Os.setgid(SHELL_UID);
            android.system.Os.setuid(SHELL_UID);
            return "dropped0to" + Process.myUid();
        } catch (Throwable err) {
            return "dropErr:" + err.getClass().getSimpleName();
        }
    }

    static String[] candidatePackagesForUid(int uid) {
        if (uid == 0) {
            return new String[]{"root", "android", "com.android.shell"};
        }
        if (uid == 1000) {
            return new String[]{"android", "com.android.shell"};
        }
        return new String[]{"com.android.shell"};
    }

    private boolean createVirtualDisplayProgressive(Context baseCtx, DisplaySlot slot, Surface surface) {
        int fPublic = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_PUBLIC", DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC);
        int fOwnContent = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY",
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        int fSupportsTouch = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH", 0);
        int fTrusted = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_TRUSTED", 0);
        int fOwnGroup = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP", 0);
        int fAlwaysUnlocked = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED", 0);

        int baseFlags = fPublic | fOwnContent | fSupportsTouch;
        int[] flagCombos = new int[]{
                baseFlags | fTrusted | fOwnGroup | fAlwaysUnlocked,
                baseFlags | fTrusted | fOwnGroup,
                baseFlags | fTrusted,
                fPublic | fOwnContent
        };
        String[] comboNames = new String[]{
                "TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED",
                "TRUSTED+OWN_GROUP",
                "TRUSTED_ONLY",
                "PUBLIC_OWN_CONTENT_ONLY"
        };

        String vdName = "AntShellVD_r" + slot.regionId;
        String[] candidatePackages = candidatePackagesForUid(Process.myUid());
        String recordedError = "no_combo_attempted";
        for (String pkg : candidatePackages) {
            Context shellContext = new FakeShellContext(baseCtx, pkg);
            for (int i = 0; i < flagCombos.length; i++) {
                if (i == 0 && (fOwnGroup == 0 || fAlwaysUnlocked == 0)) continue;
                if (i == 1 && fOwnGroup == 0) continue;
                if (i == 2 && fTrusted == 0) continue;
                try {
                    VirtualDisplay vd = createVirtualDisplayAsShell(
                            shellContext, vdName, slot.width, slot.height, slot.dpi, surface, flagCombos[i]);
                    if (vd != null && vd.getDisplay() != null) {
                        slot.virtualDisplay = vd;
                        slot.displayId = vd.getDisplay().getDisplayId();
                        slot.activeCombo = comboNames[i] + "@" + pkg;
                        slot.refreshDisplaySnapshot();
                        return true;
                    }
                    recordedError = pkg + "/" + comboNames[i] + "=null";
                } catch (Throwable err) {
                    Throwable root = err;
                    while (root.getCause() != null && root.getCause() != root) {
                        root = root.getCause();
                    }
                    recordedError = pkg + "/" + comboNames[i] + ":"
                            + root.getClass().getSimpleName()
                            + (root.getMessage() != null ? "(" + root.getMessage() + ")" : "");
                }
            }
        }
        slot.lastCreateError = recordedError;
        return false;
    }

    private void acceptLoop(ServerSocket srv) {
        while (running.get() && !srv.isClosed()) {
            try {
                Socket client = srv.accept();
                if (!running.get()) {
                    closeQuietly(client);
                    break;
                }
                Thread worker = new Thread(() -> handleClient(client), "ant-shell-vd-conn");
                worker.setDaemon(true);
                worker.start();
            } catch (Throwable err) {
                if (!running.get() || srv.isClosed()) {
                    break;
                }
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket) {
            s.setTcpNoDelay(true);
            s.setSendBufferSize(2 * 1024 * 1024);
            s.setSoTimeout(15_000);

            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 16 * 1024));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 256 * 1024));

            int magic = in.readInt();
            if (magic != ShellVirtualDisplayProtocol.MAGIC) {
                return;
            }
            String clientToken = in.readUTF();
            if (!ShellVirtualDisplayProtocol.constantTimeEquals(token, clientToken)) {
                out.writeInt(ShellVirtualDisplayProtocol.STATUS_ERROR);
                out.flush();
                return;
            }
            lastClientActivityMs = SystemClock.uptimeMillis();
            out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
            out.flush();

            // Cấp phát sendBuf theo nhu cầu (lazy) và xả ngay khi client tạm dừng bắt hình.
            byte[][] sendBufRef = new byte[1][];
            while (running.get()) {
                int cmd;
                try {
                    cmd = in.readInt();
                } catch (EOFException eof) {
                    break;
                }
                lastClientActivityMs = SystemClock.uptimeMillis();

                if (cmd == ShellVirtualDisplayProtocol.CMD_PING) {
                    DisplaySlot slot = slots.get(initialRegionId);
                    servePing(out, slot);
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_PING_REGION) {
                    int rid = in.readInt();
                    servePing(out, slots.get(rid));
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_GRAB_RGBA) {
                    long waitIfSeqEquals = in.readLong();
                    int rawWaitMs = in.readInt();
                    int maxWaitMs = Math.max(0, Math.min(rawWaitMs, ShellVirtualDisplayProtocol.MAX_WAIT_MS));
                    serveGrabRgba(out, slots.get(initialRegionId), sendBufRef, waitIfSeqEquals, maxWaitMs);
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_GRAB_RGBA_REGION) {
                    int rid = in.readInt();
                    long waitIfSeqEquals = in.readLong();
                    int rawWaitMs = in.readInt();
                    int maxWaitMs = Math.max(0, Math.min(rawWaitMs, ShellVirtualDisplayProtocol.MAX_WAIT_MS));
                    serveGrabRgba(out, slots.get(rid), sendBufRef, waitIfSeqEquals, maxWaitMs);
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_OPEN_DISPLAY) {
                    int rid = in.readInt();
                    int w = in.readInt();
                    int h = in.readInt();
                    int d = in.readInt();
                    DisplaySlot opened;
                    synchronized (slotLifecycleLock) {
                        opened = openSlotLocked(rid, w, h, d);
                    }
                    if (opened == null) {
                        out.writeInt(ShellVirtualDisplayProtocol.STATUS_ERROR);
                        out.flush();
                    } else {
                        out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
                        out.writeInt(opened.displayId);
                        out.writeInt(opened.displayGroupId);
                        out.writeInt(opened.displayState);
                        out.writeUTF(opened.activeCombo != null ? opened.activeCombo : "");
                        out.writeBoolean(opened.displayGroupId > 0);
                        out.flush();
                    }
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_CLOSE_DISPLAY) {
                    int rid = in.readInt();
                    int expectedDisplayId = in.readInt();
                    closeSlotIfDisplayMatches(rid, expectedDisplayId);
                    sendBufRef[0] = null;
                    out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
                    out.flush();
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_SET_CAPTURE_ACTIVE) {
                    int rid = in.readInt();
                    boolean active = in.readInt() != 0;
                    DisplaySlot slot = slots.get(rid);
                    if (slot != null) {
                        slot.setCaptureActive(active);
                    }
                    if (!active) {
                        sendBufRef[0] = null;
                    }
                    out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
                    out.flush();
                } else if (cmd == ShellVirtualDisplayProtocol.CMD_SHUTDOWN) {
                    out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
                    out.flush();
                    requestShutdown();
                    break;
                } else {
                    out.writeInt(ShellVirtualDisplayProtocol.STATUS_ERROR);
                    out.flush();
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void servePing(DataOutputStream out, DisplaySlot slot) throws Exception {
        if (slot == null || slot.closed.get()) {
            out.writeInt(ShellVirtualDisplayProtocol.STATUS_ERROR);
            out.flush();
            return;
        }
        slot.refreshDisplaySnapshot();
        long seq;
        synchronized (slot.frameLock) {
            seq = slot.frameSeq;
        }
        out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
        out.writeInt(slot.displayId);
        out.writeInt(slot.displayGroupId);
        out.writeInt(slot.displayState);
        out.writeLong(seq);
        out.flush();
    }

    private void serveGrabRgba(
            DataOutputStream out,
            DisplaySlot slot,
            byte[][] sendBufRef,
            long waitIfSeqEquals,
            int maxWaitMs) throws Exception {
        if (slot == null || slot.closed.get()) {
            out.writeInt(ShellVirtualDisplayProtocol.STATUS_ERROR);
            out.flush();
            return;
        }
        byte[] sendBuf = sendBufRef[0];
        if (sendBuf == null || sendBuf.length != slot.frameBytes) {
            sendBuf = new byte[slot.frameBytes];
            sendBufRef[0] = sendBuf;
        }

        long seqToSend;
        boolean ready;
        boolean unchanged = false;

        synchronized (slot.frameLock) {
            if (!slot.captureActive) {
                slot.captureActive = true;
            }
            if (maxWaitMs > 0
                    && (!slot.hasFrame || (waitIfSeqEquals > 0L && slot.frameSeq == waitIfSeqEquals))) {
                long deadline = SystemClock.uptimeMillis() + maxWaitMs;
                while (running.get() && !slot.closed.get()
                        && (!slot.hasFrame || (waitIfSeqEquals > 0L && slot.frameSeq == waitIfSeqEquals))) {
                    long remaining = deadline - SystemClock.uptimeMillis();
                    if (remaining <= 0L) break;
                    try {
                        slot.frameLock.wait(remaining);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            ready = slot.hasFrame && slot.latestRgba != null && slot.latestRgba.length == sendBuf.length;
            seqToSend = slot.frameSeq;
            if (ready && waitIfSeqEquals > 0L && seqToSend == waitIfSeqEquals) {
                unchanged = true;
            } else if (ready) {
                System.arraycopy(slot.latestRgba, 0, sendBuf, 0, sendBuf.length);
            }
        }

        if (!ready) {
            out.writeInt(ShellVirtualDisplayProtocol.STATUS_NO_FRAME);
            out.flush();
            return;
        }
        if (unchanged) {
            out.writeInt(ShellVirtualDisplayProtocol.STATUS_UNCHANGED);
            out.writeLong(seqToSend);
            out.flush();
            return;
        }

        out.writeInt(ShellVirtualDisplayProtocol.STATUS_OK);
        out.writeInt(slot.width);
        out.writeInt(slot.height);
        out.writeLong(seqToSend);
        out.writeInt(sendBuf.length);
        out.write(sendBuf, 0, sendBuf.length);
        out.flush();
    }

    private void startWatchdog() {
        final boolean parentProcVisibleAtStart =
                parentPid > 0 && new File("/proc/" + parentPid).exists();
        Thread watchdog = new Thread(() -> {
            while (running.get()) {
                try {
                    Thread.sleep(WATCHDOG_INTERVAL_MS);
                } catch (InterruptedException e) {
                    break;
                }
                if (!running.get()) break;
                if (parentProcVisibleAtStart && !new File("/proc/" + parentPid).exists()) {
                    requestShutdown();
                    break;
                }
                long now = SystemClock.uptimeMillis();
                long idleMs = now - lastClientActivityMs;
                if (idleMs > HEARTBEAT_TIMEOUT_MS) {
                    requestShutdown();
                    break;
                }
                long emptySince = emptySinceMs;
                if (multiMode && emptySince > 0L && slots.isEmpty()
                        && (now - emptySince) > EMPTY_SLOTS_IDLE_TIMEOUT_MS) {
                    requestShutdown();
                    break;
                }
            }
        }, "ant-shell-vd-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private void requestShutdown() {
        running.set(false);
        for (DisplaySlot slot : new ArrayList<>(slots.values())) {
            synchronized (slot.frameLock) {
                slot.frameLock.notifyAll();
            }
        }
        closeQuietly(serverSocket);
    }

    private void cleanup() {
        running.set(false);
        closeQuietly(serverSocket);
        serverSocket = null;

        synchronized (slotLifecycleLock) {
            for (DisplaySlot slot : new ArrayList<>(slots.values())) {
                slot.close();
            }
            slots.clear();
        }

        HandlerThread ht = imageThread;
        imageThread = null;
        imageHandler = null;
        if (ht != null) {
            try {
                ht.quitSafely();
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static int readDisplayFlag(String fieldName, int fallback) {
        try {
            Field f = DisplayManager.class.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getInt(null);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static Context obtainSystemContext() {
        Context base = null;
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Method systemMain = atClass.getDeclaredMethod("systemMain");
            systemMain.setAccessible(true);
            Object at = systemMain.invoke(null);
            if (at != null) {
                Method getSystemContext = atClass.getDeclaredMethod("getSystemContext");
                getSystemContext.setAccessible(true);
                base = (Context) getSystemContext.invoke(at);
            }
        } catch (Throwable ignored) {
        }
        return base;
    }

    @SuppressLint("NewApi")
    private static final class FakeShellContext extends ContextWrapper {
        private final String identityPackage;

        FakeShellContext(Context base, String identityPackage) {
            super(base);
            this.identityPackage = (identityPackage != null && !identityPackage.isEmpty())
                    ? identityPackage
                    : "com.android.shell";
        }

        @Override
        public String getPackageName() {
            return identityPackage;
        }

        @Override
        public String getOpPackageName() {
            return identityPackage;
        }

        @Override
        public String getAttributionTag() {
            return null;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public AttributionSource getAttributionSource() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return new AttributionSource.Builder(Process.myUid())
                        .setPackageName(identityPackage)
                        .build();
            }
            return super.getAttributionSource();
        }

        @Override
        public int getDeviceId() {
            return 0;
        }
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static VirtualDisplay createVirtualDisplayAsShell(
            Context shellContext,
            String name,
            int width,
            int height,
            int dpi,
            Surface surface,
            int flags) throws Exception {
        Constructor<DisplayManager> ctor = DisplayManager.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        DisplayManager dm = ctor.newInstance(shellContext);
        try {
            return dm.createVirtualDisplay(name, width, height, dpi, surface, flags);
        } catch (NoSuchMethodError | Exception primaryErr) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    Class<?> cfgClass = Class.forName("android.hardware.display.VirtualDisplayConfig");
                    Class<?> builderClass = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
                    Object builder = builderClass
                            .getConstructor(String.class, int.class, int.class, int.class)
                            .newInstance(name, width, height, dpi);
                    builderClass.getMethod("setSurface", Surface.class).invoke(builder, surface);
                    builderClass.getMethod("setFlags", int.class).invoke(builder, flags);
                    Object config = builderClass.getMethod("build").invoke(builder);
                    Method createMethod = DisplayManager.class.getMethod("createVirtualDisplay", cfgClass);
                    return (VirtualDisplay) createMethod.invoke(dm, config);
                } catch (Throwable fallbackErr) {
                    throw primaryErr;
                }
            }
            throw primaryErr;
        }
    }

    private static int readIntFieldSafe(Object obj, String fieldName, int fallback) {
        try {
            Field f = obj.getClass().getField(fieldName);
            return f.getInt(obj);
        } catch (Throwable ignored) {
            try {
                Field f = obj.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.getInt(obj);
            } catch (Throwable ignored2) {
                return fallback;
            }
        }
    }

    private static void emitStdoutLine(String line) {
        if (line == null) return;
        System.out.println(line);
        System.out.flush();
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void closeQuietly(AutoCloseable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
