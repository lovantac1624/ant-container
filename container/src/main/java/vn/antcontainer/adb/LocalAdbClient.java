package vn.antcontainer.adb;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import vn.antcontainer.LaunchDiagnostics;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local ADB Client cho Ant Container.
 * Hỗ trợ 2 chế độ:
 * 1. Kết nối trực tiếp ADB Daemon (adbd) qua cổng 5555 hoặc cổng Wireless Debugging với xác thực RSA.
 * 2. Kết nối qua ADB Server cục bộ (Termux / Cổng 5037).
 */
public class LocalAdbClient {
    private static final String TAG = "LocalAdbClient";

    public static final int STATE_DISCONNECTED = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_WAITING_AUTH = 2;
    public static final int STATE_CONNECTED = 3;

    public interface StateListener {
        void onStateChanged(int state, String message);
    }

    private static volatile LocalAdbClient instance;

    public static LocalAdbClient getInstance() {
        if (instance == null) {
            synchronized (LocalAdbClient.class) {
                if (instance == null) {
                    instance = new LocalAdbClient();
                }
            }
        }
        return instance;
    }

    private final ExecutorService executor =
            LaunchDiagnostics.newNamedDaemonExecutor("ant-adb-client", false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<StateListener> listeners = new CopyOnWriteArrayList<>();

    private final Object writeLock = new Object();
    private volatile int currentState = STATE_DISCONNECTED;
    private volatile Socket socket;
    private volatile OutputStream outStream;
    private volatile InputStream inStream;

    private String lastHost = "127.0.0.1";
    private int lastPort = 5555;
    private boolean isTermuxServerMode = false;

    private static final int MAX_EXEC_OUTPUT_CHARS = 8192;
    private static final int INTERACTIVE_CMD_MAX_LEN = 80;

    private static final class ExecStreamState {
        final CountDownLatch completed = new CountDownLatch(1);
        final StringBuilder output = new StringBuilder();
        volatile int remoteId = -1;
        boolean closed = false;

        synchronized void append(byte[] payload) {
            if (payload != null && payload.length > 0 && output.length() < MAX_EXEC_OUTPUT_CHARS) {
                String chunk = new String(payload, StandardCharsets.UTF_8);
                int remaining = MAX_EXEC_OUTPUT_CHARS - output.length();
                if (chunk.length() <= remaining) {
                    output.append(chunk);
                } else {
                    output.append(chunk, 0, remaining);
                }
            }
            notifyAll();
        }

        synchronized void markClosed() {
            closed = true;
            completed.countDown();
            notifyAll();
        }

        synchronized String waitForOutputMatching(
                java.util.function.Predicate<String> predicate,
                long timeoutMs) {
            long deadline = android.os.SystemClock.uptimeMillis() + Math.max(50L, timeoutMs);
            while (true) {
                String current = output.toString();
                if (predicate != null && predicate.test(current)) {
                    return current;
                }
                if (closed) {
                    return current;
                }
                long remaining = deadline - android.os.SystemClock.uptimeMillis();
                if (remaining <= 0L) {
                    return current;
                }
                try {
                    wait(remaining);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return output.toString();
                }
            }
        }

        synchronized String getTrimmedOutput() {
            return output.toString().trim();
        }
    }

    /**
     * Tay cầm giữ một tiến trình shell chạy dài (kiểu {@code scrcpy} / {@code app_process})
     * gắn trực tiếp vào một luồng ADB riêng biệt, không bị SIGHUP do nền {@code &} và đọc được
     * stdout/stderr thời gian thực.
     */
    public final class ShellProcessHandle implements AutoCloseable {
        private final int localId;
        private final ExecStreamState state;
        private final Socket termuxSocket;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private ShellProcessHandle(int localId, ExecStreamState state, Socket termuxSocket) {
            this.localId = localId;
            this.state = state;
            this.termuxSocket = termuxSocket;
        }

        public String waitForOutputMatching(
                java.util.function.Predicate<String> predicate,
                long timeoutMs) {
            return state.waitForOutputMatching(predicate, timeoutMs);
        }

        public String getOutput() {
            return state.getTrimmedOutput();
        }

        public boolean isClosed() {
            return closed.get() || state.closed;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            if (termuxSocket != null) {
                try {
                    termuxSocket.close();
                } catch (Throwable ignored) {
                }
                state.markClosed();
                return;
            }
            activeExecStreams.remove(localId);
            int remoteId = state.remoteId;
            if (remoteId > 0) {
                try {
                    writePacket(AdbProtocol.generateClose(localId, remoteId));
                } catch (Throwable ignored) {
                }
            }
            state.markClosed();
        }
    }

    // Direct adbd interactive shell & per-command exec stream state
    private final AtomicInteger nextLocalId = new AtomicInteger(1);
    private volatile int interactiveLocalId = -1;
    private volatile int interactiveRemoteId = -1;
    private final AtomicBoolean interactiveConfigured = new AtomicBoolean(false);
    private final ConcurrentHashMap<Integer, ExecStreamState> activeExecStreams = new ConcurrentHashMap<>();

    private LocalAdbClient() {}

    public void addListener(StateListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
            listener.onStateChanged(currentState, getStatusMessage());
        }
    }

    public void removeListener(StateListener listener) {
        listeners.remove(listener);
    }

    public int getState() {
        return currentState;
    }

    public boolean isConnected() {
        return currentState == STATE_CONNECTED && socket != null && !socket.isClosed();
    }

    public String getStatusMessage() {
        switch (currentState) {
            case STATE_CONNECTED:
                return "🟢 Đã kết nối ADB (" + lastHost + ":" + lastPort + ")";
            case STATE_CONNECTING:
                return "🟡 Đang kết nối ADB (" + lastHost + ":" + lastPort + ")...";
            case STATE_WAITING_AUTH:
                return "🟠 Chờ xác nhận USB Debugging trên màn hình...";
            default:
                return "⚪ Chưa kết nối ADB";
        }
    }

    private void setState(int state, String message) {
        this.currentState = state;
        mainHandler.post(() -> {
            for (StateListener l : listeners) {
                l.onStateChanged(state, message);
            }
        });
    }

    public synchronized void connect(Context context, String host, int port) {
        if (isConnected() && host.equals(lastHost) && port == lastPort) {
            return;
        }
        disconnect();

        this.lastHost = (host == null || host.trim().isEmpty()) ? "127.0.0.1" : host.trim();
        this.lastPort = port <= 0 ? 5555 : port;
        this.isTermuxServerMode = (lastPort == 5037);

        setState(STATE_CONNECTING, "Đang kết nối tới " + lastHost + ":" + lastPort + "...");

        executor.execute(() -> {
            try {
                if (isTermuxServerMode) {
                    connectTermuxServer(lastHost, lastPort);
                } else {
                    connectDirectAdbd(context, lastHost, lastPort);
                }
            } catch (Throwable t) {
                Log.e(TAG, "Lỗi kết nối ADB: " + t.getMessage(), t);
                disconnectInternal("Lỗi: " + t.getMessage());
            }
        });
    }

    public synchronized void disconnect() {
        disconnectInternal("Đã ngắt kết nối");
    }

    private synchronized void disconnectInternal(String reason) {
        interactiveLocalId = -1;
        interactiveRemoteId = -1;
        interactiveConfigured.set(false);
        completeAndClearExecStreams();
        vn.antcontainer.LaunchDiagnostics.closeQuietly(socket);
        socket = null;
        outStream = null;
        inStream = null;
        setState(STATE_DISCONNECTED, reason);
    }

    private void completeAndClearExecStreams() {
        for (ExecStreamState state : activeExecStreams.values()) {
            state.markClosed();
        }
        activeExecStreams.clear();
    }

    /**
     * Chế độ 1: Kết nối ADB Server cục bộ (Termux / port 5037)
     */
    private void connectTermuxServer(String host, int port) throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 4000);
        s.setTcpNoDelay(true);

        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();

        // Kiểm tra xem server có sẵn sàng không
        sendHexLengthString(out, "host:transport-any");
        byte[] resp = readExact(in, 4);
        String status = new String(resp);
        if (!"OKAY".equals(status)) {
            // Đọc error message nếu có
            byte[] lenBytes = readExact(in, 4);
            int len = Integer.parseInt(new String(lenBytes), 16);
            byte[] msgBytes = readExact(in, len);
            throw new RuntimeException("ADB Server từ chối: " + new String(msgBytes));
        }

        this.socket = s;
        this.outStream = out;
        this.inStream = in;
        setState(STATE_CONNECTED, "🟢 Đã kết nối qua ADB Server Termux (Port 5037)");
    }

    /**
     * Chế độ 2: Kết nối trực tiếp ADB Daemon (adbd) qua TCP (Port 5555 hoặc Wireless Debugging)
     */
    private void connectDirectAdbd(Context context, String host, int port) throws Exception {
        AdbCrypto crypto = AdbCrypto.loadOrCreate(context);

        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 5000);
        s.setTcpNoDelay(true);

        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();

        // 1. Gửi gói tin CNXN
        out.write(AdbProtocol.generateConnect());
        out.flush();

        boolean authenticated = false;
        ByteBuffer headerBuf = ByteBuffer.allocate(AdbProtocol.ADB_HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN);

        while (!authenticated) {
            byte[] headerBytes = readExact(in, AdbProtocol.ADB_HEADER_LENGTH);
            headerBuf.clear();
            headerBuf.put(headerBytes);
            headerBuf.flip();

            int cmd = headerBuf.getInt(0);
            int arg0 = headerBuf.getInt(4);
            int arg1 = headerBuf.getInt(8);
            int length = headerBuf.getInt(12);

            byte[] payload = (length > 0) ? readExact(in, length) : new byte[0];

            if (cmd == AdbProtocol.CMD_AUTH) {
                if (arg0 == AdbProtocol.AUTH_TYPE_TOKEN) {
                    // Thử ký token bằng RSA Private Key
                    try {
                        byte[] sig = crypto.signAdbToken(payload);
                        out.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_SIGNATURE, sig));
                        out.flush();
                    } catch (Throwable t) {
                        // Nếu lỗi ký, gửi thẳng public key
                        byte[] pubKey = crypto.getAdbPublicKeyPayload();
                        out.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_RSAPUBLICKEY, pubKey));
                        out.flush();
                        setState(STATE_WAITING_AUTH, "Vui lòng cho phép 'Gỡ lỗi USB' trên màn hình điện thoại...");
                    }
                } else {
                    // Yêu cầu xác thực khóa công khai
                    byte[] pubKey = crypto.getAdbPublicKeyPayload();
                    out.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_RSAPUBLICKEY, pubKey));
                    out.flush();
                    setState(STATE_WAITING_AUTH, "Vui lòng cho phép 'Gỡ lỗi USB' trên màn hình điện thoại...");
                }
            } else if (cmd == AdbProtocol.CMD_CNXN) {
                // Xác thực thành công!
                authenticated = true;
                break;
            } else {
                Log.w(TAG, "Gói tin không mong muốn trong lúc xác thực: " + Integer.toHexString(cmd));
            }
        }

        this.socket = s;
        this.outStream = out;
        this.inStream = in;

        // Cập nhật trạng thái CONNECTED trước khi khởi chạy reader loop để tránh race condition
        // khiến vòng đọc thoát sớm trước khi kịp đọc gói tin đầu tiên.
        setState(STATE_CONNECTED, "🟢 Đã kết nối trực tiếp ADB (Port " + port + ") - Quyền UID 2000");

        // Bắt đầu reader loop và phiên interactive shell cho lệnh chạm ngắn (< 2ms)
        openInteractiveShellAsync(s, in);
    }

    private boolean writePacket(byte[] packet) throws Exception {
        synchronized (writeLock) {
            OutputStream out = this.outStream;
            if (out == null) {
                return false;
            }
            out.write(packet);
            out.flush();
            return true;
        }
    }

    private void openInteractiveShellAsync(Socket boundSocket, InputStream boundIn) {
        LaunchDiagnostics.runBackground("AdbClient-Reader", () -> {
            try {
                if (boundSocket == null || outStream == null || boundIn == null) return;
                int localId = nextLocalId.incrementAndGet();
                interactiveLocalId = localId;
                interactiveRemoteId = -1;
                interactiveConfigured.set(false);

                if (!writePacket(AdbProtocol.generateOpen(localId, "shell:"))) {
                    return;
                }

                ByteBuffer headerBuf = ByteBuffer.allocate(AdbProtocol.ADB_HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN);
                while (this.socket == boundSocket && !boundSocket.isClosed()) {
                    byte[] headerBytes = readExact(boundIn, AdbProtocol.ADB_HEADER_LENGTH);
                    headerBuf.clear();
                    headerBuf.put(headerBytes);
                    headerBuf.flip();

                    int cmd = headerBuf.getInt(0);
                    int arg0 = headerBuf.getInt(4); // remoteId khi nhận OKAY / WRTE / CLSE
                    int arg1 = headerBuf.getInt(8); // localId
                    int length = headerBuf.getInt(12);

                    byte[] payload = (length > 0) ? readExact(boundIn, length) : null;

                    if (cmd == AdbProtocol.CMD_OKAY) {
                        if (arg1 == interactiveLocalId) {
                            interactiveRemoteId = arg0;
                            if (interactiveConfigured.compareAndSet(false, true)) {
                                // Tắt echo và chế độ line-editor mksh để tránh cuộn ngang '<' trên PTY.
                                byte[] setup = "stty -echo 2>/dev/null; set +o emacs +o vi 2>/dev/null\n"
                                        .getBytes(StandardCharsets.UTF_8);
                                writePacket(AdbProtocol.generateWrite(arg1, arg0, setup));
                            }
                        } else {
                            ExecStreamState exec = activeExecStreams.get(arg1);
                            if (exec != null) {
                                exec.remoteId = arg0;
                            }
                        }
                    } else if (cmd == AdbProtocol.CMD_WRTE) {
                        ExecStreamState exec = activeExecStreams.get(arg1);
                        if (exec != null) {
                            exec.append(payload);
                        } else if (payload != null && payload.length > 0) {
                            String outStr = new String(payload, StandardCharsets.UTF_8).trim();
                            if (!outStr.isEmpty()) {
                                Log.i(TAG, "ADB shell output: " + outStr);
                                LaunchDiagnostics.record("ADB out: " + outStr);
                            }
                        }
                        if (!writePacket(AdbProtocol.generateReady(arg1, arg0))) {
                            break;
                        }
                    } else if (cmd == AdbProtocol.CMD_CLSE) {
                        if (arg0 != 0) {
                            writePacket(AdbProtocol.generateClose(arg1, arg0));
                        }
                        if (arg1 == interactiveLocalId) {
                            interactiveLocalId = -1;
                            interactiveRemoteId = -1;
                            interactiveConfigured.set(false);
                            LaunchDiagnostics.record("Interactive ADB shell closed; keeping transport alive");
                        } else {
                            ExecStreamState finished = activeExecStreams.remove(arg1);
                            if (finished != null) {
                                String outStr = finished.getTrimmedOutput();
                                if (!outStr.isEmpty()) {
                                    Log.i(TAG, "ADB exec output: " + outStr);
                                    LaunchDiagnostics.record("ADB exec out: " + outStr);
                                }
                                finished.markClosed();
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Log.d(TAG, "ADB reader loop kết thúc: " + t.getMessage());
            } finally {
                onReaderLoopEnded(boundSocket);
            }
        });
    }

    private synchronized void onReaderLoopEnded(Socket boundSocket) {
        if (boundSocket != null && this.socket == boundSocket) {
            LaunchDiagnostics.record("ADB reader loop ended; marking transport disconnected");
            disconnectInternal("Mất kết nối ADB daemon");
        }
    }

    /**
     * Quyết định chạy lệnh qua luồng non-interactive {@code shell:<cmd>} hay interactive PTY.
     * Lệnh dài hoặc lệnh hệ thống (am/pm/settings/input text) phải đi qua non-interactive stream
     * để tránh bị mksh PTY cuộn ngang hoặc cắt cụt ở giới hạn bộ đệm dòng.
     */
    static boolean shouldUseExecStream(String command) {
        if (command == null) {
            return true;
        }
        String trimmed = command.trim();
        if (trimmed.isEmpty()
                || trimmed.length() >= INTERACTIVE_CMD_MAX_LEN
                || trimmed.indexOf('\n') >= 0
                || trimmed.indexOf('\r') >= 0) {
            return true;
        }
        if (trimmed.startsWith("input ") && !trimmed.contains(" text ")) {
            return false;
        }
        return true;
    }

    /**
     * Thực thi lệnh shell trên thiết bị với quyền UID 2000 (Shell) theo chế độ bất đồng bộ.
     */
    public void executeShell(String command) {
        if (!isConnected()) {
            Log.w(TAG, "Chưa kết nối ADB, không thể chạy: " + command);
            return;
        }

        executor.execute(() -> {
            try {
                if (isTermuxServerMode) {
                    executeShellTermuxForOutput(command, shouldUseExecStream(command) ? 4000L : 600L);
                } else {
                    executeShellDirect(command);
                }
            } catch (Throwable t) {
                Log.e(TAG, "Lỗi thực thi shell [" + command + "]: " + t.getMessage());
            }
        });
    }

    /**
     * Thực thi lệnh qua luồng non-interactive {@code shell:<command>} và chờ lấy toàn bộ stdout/stderr.
     * Phải gọi trên luồng nền, không gọi trên UI thread.
     */
    public String executeShellForOutput(String command, long timeoutMs) {
        if (!isConnected() || command == null || command.trim().isEmpty()) {
            return "";
        }
        long clampedTimeout = Math.max(200L, Math.min(timeoutMs, 15_000L));
        try {
            if (isTermuxServerMode) {
                return executeShellTermuxForOutput(command, clampedTimeout);
            }
            return executeShellDirectExecForOutput(command, clampedTimeout);
        } catch (Throwable t) {
            Log.e(TAG, "Lỗi thực thi ADB exec [" + command + "]: " + t.getMessage());
            LaunchDiagnostics.record("ADB exec error: " + t.getMessage());
            return "";
        }
    }

    /**
     * Mở một luồng {@code shell:<command>} chạy dài (kiểu {@code scrcpy} / {@code app_process})
     * và trả về {@link ShellProcessHandle} để chờ dòng {@code READY} hoặc đóng sạch luồng.
     */
    public ShellProcessHandle startLongRunningShell(String command) {
        if (!isConnected() || command == null || command.trim().isEmpty()) {
            return null;
        }
        Socket activeSocket = this.socket;
        try {
            if (isTermuxServerMode) {
                return startLongRunningShellTermux(command);
            }
            int newLocalId = nextLocalId.incrementAndGet();
            ExecStreamState state = new ExecStreamState();
            activeExecStreams.put(newLocalId, state);
            if (!writePacket(AdbProtocol.generateOpen(newLocalId, "shell:" + command))) {
                activeExecStreams.remove(newLocalId);
                state.markClosed();
                return null;
            }
            return new ShellProcessHandle(newLocalId, state, null);
        } catch (Throwable t) {
            if (!isTermuxServerMode && t instanceof java.io.IOException) {
                onReaderLoopEnded(activeSocket);
            }
            Log.e(TAG, "Lỗi mở luồng ADB dài [" + command + "]: " + t.getMessage());
            LaunchDiagnostics.record("ADB long shell start error: " + t.getMessage());
            return null;
        }
    }

    private ShellProcessHandle startLongRunningShellTermux(String command) throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(lastHost, lastPort), 2_000);
        s.setTcpNoDelay(true);
        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();

        sendHexLengthString(out, "host:transport-any");
        if (!"OKAY".equals(new String(readExact(in, 4), StandardCharsets.US_ASCII))) {
            s.close();
            return null;
        }
        sendHexLengthString(out, "shell:" + command);
        if (!"OKAY".equals(new String(readExact(in, 4), StandardCharsets.US_ASCII))) {
            s.close();
            return null;
        }

        ExecStreamState state = new ExecStreamState();
        LaunchDiagnostics.runBackground("adb-termux-shell-stream", () -> {
            byte[] buf = new byte[1024];
            try {
                while (!s.isClosed()) {
                    int n = in.read(buf);
                    if (n == -1) break;
                    if (n > 0) {
                        byte[] chunk = new byte[n];
                        System.arraycopy(buf, 0, chunk, 0, n);
                        state.append(chunk);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                state.markClosed();
            }
        });
        return new ShellProcessHandle(-1, state, s);
    }

    private void executeShellDirect(String command) throws Exception {
        if (shouldUseExecStream(command)) {
            openExecStreamAsync(command);
            return;
        }
        long start = System.currentTimeMillis();
        while (interactiveRemoteId <= 0 && isConnected() && (System.currentTimeMillis() - start < 100)) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        int localId = interactiveLocalId;
        int remoteId = interactiveRemoteId;
        if (localId > 0 && remoteId > 0) {
            // Dùng interactive shell đang mở cho lệnh chạm ngắn -> tốc độ cực nhanh (< 2ms)
            String cmdWithNewline = command + "\n";
            byte[] data = cmdWithNewline.getBytes(StandardCharsets.UTF_8);
            writePacket(AdbProtocol.generateWrite(localId, remoteId, data));
        } else {
            openExecStreamAsync(command);
        }
    }

    private ExecStreamState openExecStreamAsync(String command) throws Exception {
        int newLocalId = nextLocalId.incrementAndGet();
        ExecStreamState state = new ExecStreamState();
        activeExecStreams.put(newLocalId, state);
        try {
            if (!writePacket(AdbProtocol.generateOpen(newLocalId, "shell:" + command))) {
                activeExecStreams.remove(newLocalId);
                state.completed.countDown();
            }
        } catch (Throwable t) {
            activeExecStreams.remove(newLocalId);
            state.completed.countDown();
            throw t;
        }
        return state;
    }

    private String executeShellDirectExecForOutput(String command, long timeoutMs) throws Exception {
        int newLocalId = nextLocalId.incrementAndGet();
        ExecStreamState state = new ExecStreamState();
        activeExecStreams.put(newLocalId, state);
        try {
            if (!writePacket(AdbProtocol.generateOpen(newLocalId, "shell:" + command))) {
                activeExecStreams.remove(newLocalId);
                return "";
            }
            boolean done = state.completed.await(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                activeExecStreams.remove(newLocalId);
                int remoteId = state.remoteId;
                if (remoteId > 0) {
                    try {
                        writePacket(AdbProtocol.generateClose(newLocalId, remoteId));
                    } catch (Throwable ignored) {
                    }
                }
                String partial = state.getTrimmedOutput();
                if (!partial.isEmpty()) {
                    Log.i(TAG, "ADB exec partial output (timeout): " + partial);
                    LaunchDiagnostics.record("ADB exec timeout out: " + partial);
                }
                return partial;
            }
            return state.getTrimmedOutput();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            activeExecStreams.remove(newLocalId);
            return state.getTrimmedOutput();
        } catch (Throwable t) {
            activeExecStreams.remove(newLocalId);
            throw t;
        }
    }

    private String executeShellTermuxForOutput(String command, long timeoutMs) {
        // Mỗi lệnh Termux ADB Server dùng 1 socket con nhanh gọn và đọc trọn stdout/stderr
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(lastHost, lastPort), 2000);
            s.setTcpNoDelay(true);
            s.setSoTimeout((int) Math.max(200L, Math.min(timeoutMs, 15_000L)));
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();

            sendHexLengthString(out, "host:transport-any");
            byte[] resp = readExact(in, 4);
            if (!"OKAY".equals(new String(resp, StandardCharsets.US_ASCII))) return "";

            sendHexLengthString(out, "shell:" + command);
            byte[] shellResp = readExact(in, 4);
            if (!"OKAY".equals(new String(shellResp, StandardCharsets.US_ASCII))) return "";

            ByteArrayOutputStream collected = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            try {
                while (collected.size() < MAX_EXEC_OUTPUT_CHARS) {
                    int maxRead = Math.min(buf.length, MAX_EXEC_OUTPUT_CHARS - collected.size());
                    int n = in.read(buf, 0, maxRead);
                    if (n == -1) {
                        break;
                    }
                    collected.write(buf, 0, n);
                }
            } catch (SocketTimeoutException ignored) {
                // Đã hết thời gian chờ output; trả phần đã thu được.
            }
            String outStr = new String(collected.toByteArray(), StandardCharsets.UTF_8).trim();
            if (!outStr.isEmpty()) {
                Log.i(TAG, "ADB server output: " + outStr);
                LaunchDiagnostics.record("ADB exec out: " + outStr);
            }
            return outStr;
        } catch (Throwable t) {
            Log.e(TAG, "Lỗi Termux ADB shell: " + t.getMessage());
            return "";
        }
    }

    public void tap(int x, int y) {
        tap(-1, x, y);
    }

    public void tap(int displayId, int x, int y) {
        if (displayId > 0) {
            executeShell("input -d " + displayId + " tap " + x + " " + y);
        } else {
            executeShell("input tap " + x + " " + y);
        }
    }

    public void swipe(int x1, int y1, int x2, int y2, int durationMs) {
        swipe(-1, x1, y1, x2, y2, durationMs);
    }

    public void swipe(int displayId, int x1, int y1, int x2, int y2, int durationMs) {
        if (displayId > 0) {
            executeShell("input -d " + displayId + " swipe " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + durationMs);
        } else {
            executeShell("input swipe " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + durationMs);
        }
    }

    public void keyevent(int keyCode) {
        keyevent(-1, keyCode);
    }

    public void keyevent(int displayId, int keyCode) {
        if (displayId > 0) {
            executeShell("input -d " + displayId + " keyevent " + keyCode);
        } else {
            executeShell("input keyevent " + keyCode);
        }
    }

    static String sanitizeShellInputText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder cleaned = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            // Loại bỏ ký tự điều khiển (\r, \n, \0, ...) để tránh thoát khỏi lệnh trong interactive shell
            if (ch < 0x20 || ch == 0x7F) {
                if (ch == '\t') {
                    cleaned.append(' ');
                }
                continue;
            }
            cleaned.append(ch);
        }
        return cleaned.toString()
                .replace("'", "'\\''")
                .replace(" ", "%s");
    }

    public void inputText(int displayId, String text, boolean sendEnter) {
        String escaped = sanitizeShellInputText(text);
        if (escaped.isEmpty()) {
            if (sendEnter) {
                keyevent(displayId, 66); // KEYCODE_ENTER
            }
            return;
        }
        if (displayId > 0) {
            executeShell("input -d " + displayId + " text '" + escaped + "'");
        } else {
            executeShell("input text '" + escaped + "'");
        }
        if (sendEnter) {
            keyevent(displayId, 66);
        }
    }

    private static void sendHexLengthString(OutputStream out, String s) throws Exception {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        String hexLen = String.format(java.util.Locale.US, "%04x", bytes.length);
        out.write(hexLen.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static byte[] readExact(InputStream in, int length) throws Exception {
        byte[] data = new byte[length];
        int totalRead = 0;
        while (totalRead < length) {
            int read = in.read(data, totalRead, length - totalRead);
            if (read == -1) {
                throw new java.io.EOFException("Đóng kết nối bất ngờ từ ADB daemon");
            }
            totalRead += read;
        }
        return data;
    }
}
