package vn.antcontainer.adb;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import vn.antcontainer.LaunchDiagnostics;

/**
 * Quản lý Ghép nối (Pairing) và Kết nối ADB không dây cục bộ (Không cần Termux, không cần PC).
 * Sử dụng binary native libadb.so nhúng sẵn trong ứng dụng.
 */
public final class AdbPairingManager {
    private static final String TAG = "AdbPairingManager";
    private static final long ADB_CMD_TIMEOUT_SECONDS = 12L;
    private static final String PREFS_NAME = "regions_v1";
    private static final String KEY_ADB_EVER_PAIRED = "adb_ever_paired";

    public interface PairingCallback {
        void onProgress(String message);

        void onSuccess(String message);

        void onError(String error);
    }

    public interface StatusObserver {
        void onStatus(String message, boolean isError, boolean isFinished);
    }

    private static final ExecutorService sExecutor = LaunchDiagnostics.newNamedDaemonExecutor("AdbPairing-Worker",
            true);
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<StatusObserver> sObservers = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean sBusy = new AtomicBoolean(false);

    public static void addStatusObserver(StatusObserver observer) {
        if (observer != null && !sObservers.contains(observer)) {
            sObservers.add(observer);
        }
    }

    public static void removeStatusObserver(StatusObserver observer) {
        sObservers.remove(observer);
    }

    public static boolean isOperationRunning() {
        return sBusy.get();
    }

    public static boolean hasPairedKey(Context context) {
        if (context == null) return false;
        Context appCtx = context.getApplicationContext();
        if (new File(appCtx.getFilesDir(), "adb/.android/adbkey").exists()) {
            return true;
        }
        try {
            return appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_ADB_EVER_PAIRED, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Tìm đường dẫn thực thi của libadb.so
     */
    public static File getAdbBinary(Context context) {
        File nativeLib = new File(context.getApplicationInfo().nativeLibraryDir, "libadb.so");
        if (nativeLib.exists() && nativeLib.canExecute()) {
            return nativeLib;
        }

        File fallback = new File(context.getFilesDir(), "adb/libadb.so");
        if (fallback.exists()) {
            try {
                if (!fallback.setExecutable(true)) {
                    Log.w(TAG, "Unable to mark fallback adb binary executable: " + fallback);
                }
            } catch (Throwable t) {
                Log.w(TAG, "setExecutable failed for adb binary: " + t.getMessage());
            }
            return fallback;
        }

        return nativeLib;
    }

    static boolean isAdbPairSuccess(String output) {
        if (output == null) return false;
        String lower = output.toLowerCase(Locale.ROOT);
        if (lower.contains("successfully paired") || lower.contains("already paired")) {
            return true;
        }
        return lower.contains("successfully")
                && !lower.contains("failed")
                && !lower.contains("error");
    }

    static boolean isAdbConnectSuccess(String output) {
        if (output == null) return false;
        String lower = output.toLowerCase(Locale.ROOT);
        if (lower.contains("failed") || lower.contains("unable")
                || lower.contains("cannot") || lower.contains("refused")
                || lower.contains("error:")) {
            return false;
        }
        return lower.contains("connected to") || lower.contains("already connected");
    }

    /**
     * Thực hiện toàn bộ quy trình:
     * 1. adb pair 127.0.0.1:<pairingPort> <pairingCode> (fallback sang IP Wi-Fi nếu cần)
     * 2. Xác định đúng connectPort (KHÔNG dùng nhầm pairingPort đã đóng) và adb connect
     * 3. adb -s <target> tcpip 5555 -> xác minh cổng 5555 mở -> nối LocalAdbClient (fallback 5037)
     */
    public static void pairAndConnect(Context context, int pairingPort, String pairingCode, int connectPort,
            PairingCallback callback) {
        pairAndConnect(context, pairingPort, pairingCode, connectPort, null, callback);
    }

    public static void pairAndConnect(Context context, int pairingPort, String pairingCode, int connectPort,
            String preferredHost, PairingCallback callback) {
        Context appCtx = context.getApplicationContext();

        if (!sBusy.compareAndSet(false, true)) {
            postProgress(callback, "⏳ Đang thực hiện ghép nối/kết nối ADB...");
            return;
        }

        sExecutor.execute(() -> {
            try {
                File adbBin = getAdbBinary(appCtx);
                if (adbBin == null || !adbBin.exists()) {
                    postError(callback, "Không tìm thấy thư viện thực thi libadb.so");
                    return;
                }

                String fallbackHost = normalizeAlternateHost(preferredHost);
                if (fallbackHost == null) {
                    fallbackHost = normalizeAlternateHost(AdbMdnsDiscovery.getRecentConnectHost());
                }

                // Bước 1: Ghép nối (Pair)
                postProgress(callback, "🔄 Bước 1/3: Đang ghép nối với cổng " + pairingPort + "...");
                String pairOut = executeAdb(appCtx, adbBin, "pair", "127.0.0.1:" + pairingPort, pairingCode.trim());
                Log.d(TAG, "adb pair (127.0.0.1) output: " + pairOut);

                if (!isAdbPairSuccess(pairOut) && fallbackHost != null) {
                    String altOut = executeAdb(appCtx, adbBin, "pair", fallbackHost + ":" + pairingPort,
                            pairingCode.trim());
                    Log.d(TAG, "adb pair (" + fallbackHost + ") output: " + altOut);
                    if (isAdbPairSuccess(altOut)) {
                        pairOut = altOut;
                    } else if (!altOut.isEmpty()) {
                        pairOut = pairOut + "\n" + altOut;
                    }
                }

                if (!isAdbPairSuccess(pairOut)) {
                    postError(callback, "Ghép nối thất bại:\n" + (pairOut.isEmpty() ? "Không có phản hồi từ adbd" : pairOut));
                    return;
                }

                markEverPaired(appCtx);

                // Bước 2: Tìm đúng cổng kết nối (tuyệt đối KHÔNG fallback sang pairingPort vốn đã đóng)
                int cPort = (connectPort > 0 && connectPort != pairingPort) ? connectPort : 0;
                if (cPort <= 0) {
                    int cached = AdbMdnsDiscovery.getRecentConnectPort();
                    if (cached > 0 && cached != pairingPort) {
                        cPort = cached;
                    }
                }
                if (cPort <= 0) {
                    postProgress(callback, "📡 Đã ghép nối! Đang dò cổng kết nối mDNS...");
                    int discovered = waitForMdnsConnectPort(appCtx, 3500L, pairingPort);
                    if (discovered > 0) {
                        cPort = discovered;
                    }
                }

                if (cPort <= 0) {
                    postError(callback,
                            "✅ Đã ghép nối thành công! Chưa tìm thấy Cổng kết nối bên ngoài.\n"
                                    + "Hãy mở lại màn hình 'Gỡ lỗi không dây' (hoặc nhập Cổng kết nối rồi bấm Kết nối 5555).");
                    return;
                }

                connectAndActivate5555Locked(appCtx, adbBin, cPort, fallbackHost, callback);
            } catch (Throwable t) {
                Log.e(TAG, "Lỗi pairAndConnect: " + t.getMessage(), t);
                postError(callback, "Lỗi: " + t.getMessage());
            } finally {
                sBusy.set(false);
            }
        });
    }

    /**
     * Kết nối nhanh khi đã ghép nối trước đó (Chỉ cần Connect Port)
     */
    public static void connectOnly(Context context, int connectPort, PairingCallback callback) {
        connectOnly(context, connectPort, null, callback);
    }

    public static void connectOnly(Context context, int connectPort, String preferredHost, PairingCallback callback) {
        Context appCtx = context.getApplicationContext();

        if (connectPort <= 0 || connectPort > 65535) {
            postError(callback, "Cổng kết nối không hợp lệ: " + connectPort);
            return;
        }

        if (!sBusy.compareAndSet(false, true)) {
            postProgress(callback, "⏳ Đang kết nối ADB tới cổng " + connectPort + "...");
            return;
        }

        sExecutor.execute(() -> {
            try {
                File adbBin = getAdbBinary(appCtx);
                if (adbBin == null || !adbBin.exists()) {
                    postError(callback, "Không tìm thấy thư viện thực thi libadb.so");
                    return;
                }

                String fallbackHost = normalizeAlternateHost(preferredHost);
                if (fallbackHost == null) {
                    fallbackHost = normalizeAlternateHost(AdbMdnsDiscovery.getRecentConnectHost());
                }

                connectAndActivate5555Locked(appCtx, adbBin, connectPort, fallbackHost, callback);
            } catch (Throwable t) {
                Log.e(TAG, "Lỗi connectOnly: " + t.getMessage(), t);
                postError(callback, "Lỗi: " + t.getMessage());
            } finally {
                sBusy.set(false);
            }
        });
    }

    private static void connectAndActivate5555Locked(
            Context appCtx,
            File adbBin,
            int connectPort,
            String fallbackHost,
            PairingCallback callback) throws Exception {
        postProgress(callback, "🔌 Bước 2/3: Đang kết nối tới cổng " + connectPort + "...");
        String activeTarget = "127.0.0.1:" + connectPort;
        String connOut = executeAdb(appCtx, adbBin, "connect", activeTarget);
        Log.d(TAG, "adb connect (" + activeTarget + ") output: " + connOut);

        if (!isAdbConnectSuccess(connOut) && fallbackHost != null) {
            String altTarget = fallbackHost + ":" + connectPort;
            String altOut = executeAdb(appCtx, adbBin, "connect", altTarget);
            Log.d(TAG, "adb connect (" + altTarget + ") output: " + altOut);
            if (isAdbConnectSuccess(altOut)) {
                activeTarget = altTarget;
                connOut = altOut;
            } else if (!altOut.isEmpty()) {
                connOut = connOut + "\n" + altOut;
            }
        }

        if (!isAdbConnectSuccess(connOut)) {
            postError(callback, "Không kết nối được cổng " + connectPort + ":\n"
                    + (connOut.isEmpty() ? "Không có phản hồi" : connOut));
            return;
        }

        Thread.sleep(450);

        postProgress(callback, "⚡ Bước 3/3: Đang cố định cổng 5555...");
        String tcpOut = executeAdb(appCtx, adbBin, "-s", activeTarget, "tcpip", "5555");
        Log.d(TAG, "adb tcpip 5555 output: " + tcpOut);

        boolean port5555Open = waitForTcpPort("127.0.0.1", 5555, 2600L);
        if (port5555Open) {
            int state5555 = connectLocalClientBlocking(appCtx, "127.0.0.1", 5555, 4500L);
            if (state5555 == LocalAdbClient.STATE_CONNECTED) {
                markEverPaired(appCtx);
                postSuccess(callback,
                        "🎉 KẾT NỐI THÀNH CÔNG (UID 2000 - Port 5555)!\nDuy trì ổn định ngay cả khi tắt Gỡ lỗi Wi-Fi.");
                return;
            }
            if (state5555 == LocalAdbClient.STATE_WAITING_AUTH) {
                postProgress(callback, "🟠 Đang chờ bạn bấm 'Cho phép' USB Debugging (hoặc chuyển sang 5037)...");
            }
        }

        // Fallback dự phòng: nối qua chính ADB server cục bộ của libadb.so (port 5037)
        // vốn đã xác thực TLS sẵn với activeTarget.
        if (isTcpPortOpen("127.0.0.1", 5037, 300)) {
            executeAdb(appCtx, adbBin, "connect", activeTarget);
            int state5037 = connectLocalClientBlocking(appCtx, "127.0.0.1", 5037, 3500L);
            if (state5037 == LocalAdbClient.STATE_CONNECTED) {
                markEverPaired(appCtx);
                postSuccess(callback,
                        "🎉 KẾT NỐI THÀNH CÔNG (UID 2000 qua ADB nội bộ 5037 -> " + activeTarget + ")!");
                return;
            }
        }

        postError(callback,
                "Đã kết nối " + activeTarget + " nhưng chưa mở được cổng 5555.\n"
                        + "Hãy bật thêm 'Gỡ lỗi USB (Cài đặt bảo mật)' trong Tùy chọn nhà phát triển rồi thử lại.\n"
                        + (tcpOut.isEmpty() ? "" : "Chi tiết: " + tcpOut));
    }

    private static int waitForMdnsConnectPort(Context appCtx, long timeoutMs, int excludePort) {
        final AtomicInteger foundPort = new AtomicInteger(0);
        final CountDownLatch latch = new CountDownLatch(1);
        final AdbMdnsDiscovery mdns = new AdbMdnsDiscovery(appCtx);
        mdns.startDiscovery((serviceType, port, host) -> {
            if (AdbMdnsDiscovery.SERVICE_TYPE_CONNECT.equals(serviceType)
                    && port > 0 && port != excludePort) {
                if (foundPort.compareAndSet(0, port)) {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            mdns.stopDiscovery();
        }
        return foundPort.get();
    }

    private static int connectLocalClientBlocking(Context appCtx, String host, int port, long timeoutMs) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicInteger finalState = new AtomicInteger(LocalAdbClient.STATE_DISCONNECTED);
        final AtomicReference<LocalAdbClient.StateListener> ref = new AtomicReference<>();

        LocalAdbClient.StateListener listener = (state, message) -> {
            if (state == LocalAdbClient.STATE_CONNECTED) {
                finalState.set(state);
                latch.countDown();
            } else if (state == LocalAdbClient.STATE_DISCONNECTED && finalState.get() == LocalAdbClient.STATE_CONNECTING) {
                finalState.set(state);
                latch.countDown();
            } else if (state == LocalAdbClient.STATE_CONNECTING || state == LocalAdbClient.STATE_WAITING_AUTH) {
                finalState.set(state);
            }
        };
        ref.set(listener);
        LocalAdbClient.getInstance().addListener(listener);
        try {
            LocalAdbClient.getInstance().connect(appCtx, host, port);
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
            return LocalAdbClient.getInstance().isConnected()
                    ? LocalAdbClient.STATE_CONNECTED
                    : LocalAdbClient.getInstance().getState();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LocalAdbClient.getInstance().getState();
        } finally {
            LocalAdbClient.getInstance().removeListener(ref.get());
        }
    }

    private static boolean waitForTcpPort(String host, int port, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (isTcpPortOpen(host, port, 250)) {
                return true;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return isTcpPortOpen(host, port, 250);
    }

    private static boolean isTcpPortOpen(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String normalizeAlternateHost(String host) {
        if (host == null) return null;
        String trimmed = host.trim();
        if (trimmed.isEmpty() || "127.0.0.1".equals(trimmed)
                || "localhost".equalsIgnoreCase(trimmed) || "::1".equals(trimmed)) {
            return null;
        }
        return trimmed;
    }

    private static void markEverPaired(Context appCtx) {
        try {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
        } catch (Throwable ignored) {
        }
    }

    private static String executeAdb(Context context, File adbBin, String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(adbBin.getAbsolutePath());
        for (String a : args) {
            cmd.add(a);
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        File homeDir = new File(context.getFilesDir(), "adb");
        if (!homeDir.exists()) {
            homeDir.mkdirs();
        }
        env.put("HOME", homeDir.getAbsolutePath());
        env.put("TMPDIR", context.getCacheDir().getAbsolutePath());
        env.put("PATH", "/system/bin:/system/xbin");
        env.put("ADB_MDNS", "0");
        env.put("ADB_MDNS_AUTO_CONNECT", "0");

        pb.redirectErrorStream(true);
        Process p = pb.start();

        final StringBuilder sb = new StringBuilder();
        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            } catch (Throwable ignored) {
            }
        }, "adb-cmd-reader");
        readerThread.setDaemon(true);
        readerThread.start();

        boolean finished = p.waitFor(ADB_CMD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            readerThread.join(300);
            return sb.toString().trim() + "\nerror: adb command timed out after " + ADB_CMD_TIMEOUT_SECONDS + "s";
        }
        readerThread.join(1000);
        return sb.toString().trim();
    }

    private static void notifyObservers(String msg, boolean isError, boolean isFinished) {
        if (sObservers.isEmpty()) return;
        sHandler.post(() -> {
            for (StatusObserver o : sObservers) {
                try {
                    o.onStatus(msg, isError, isFinished);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static void postProgress(PairingCallback callback, String msg) {
        notifyObservers(msg, false, false);
        if (callback != null)
            sHandler.post(() -> callback.onProgress(msg));
    }

    private static void postSuccess(PairingCallback callback, String msg) {
        notifyObservers(msg, false, true);
        if (callback != null)
            sHandler.post(() -> callback.onSuccess(msg));
    }

    private static void postError(PairingCallback callback, String err) {
        notifyObservers(err, true, true);
        if (callback != null)
            sHandler.post(() -> callback.onError(err));
    }
}
