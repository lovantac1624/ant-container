package vn.antcontainer;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.provider.MediaStore;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hệ thống chẩn đoán và ghi nhật ký khởi động cục bộ (Local Startup Diagnostics).
 * 
 * <p>Đặc tính kỹ thuật & An toàn:
 * <ul>
 *   <li>Hoàn toàn cục bộ, bảo đảm không thu thập hoặc gửi bất kỳ dữ liệu nào ra mạng ngoài.</li>
 *   <li>Tách biệt nhật ký theo từng tiến trình (One file per PID: process-[pid].log) nhằm tránh xung đột ghi đồng thời.</li>
 *   <li>Quản lý nhóm luồng nền có đặt tên (Named daemon executor pool) cho các tác vụ phi đồng bộ.</li>
 *   <li>Tự động giới hạn kích thước tệp và xoay vòng tối đa 64 tệp nhật ký để bảo vệ dung lượng bộ nhớ.</li>
 * </ul>
 */
public final class LaunchDiagnostics {
    private static File directory;
    private static File processLog;
    private static final Map<String, Long> sThrottleTimestamps = new java.util.concurrent.ConcurrentHashMap<>();
    private static final ExecutorService sBackgroundExecutor =
            newNamedDaemonExecutor("ant-bg", false);

    public static ExecutorService newNamedDaemonExecutor(String prefix, boolean singleThread) {
        AtomicInteger seq = new AtomicInteger(1);
        java.util.concurrent.ThreadFactory factory = r -> {
            String name = singleThread ? prefix : (prefix + "-" + seq.getAndIncrement());
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
        return singleThread
                ? Executors.newSingleThreadExecutor(factory)
                : Executors.newCachedThreadPool(factory);
    }

    public static void runBackground(String taskName, Runnable task) {
        if (task == null) return;
        sBackgroundExecutor.execute(() -> {
            Thread cur = Thread.currentThread();
            String prevName = cur.getName();
            if (taskName != null && !taskName.isEmpty()) {
                cur.setName(taskName);
            }
            try {
                task.run();
            } finally {
                cur.setName(prevName);
            }
        });
    }

    public static void recordThrottled(String key, String message, long minIntervalMs) {
        if (key == null || message == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        Long prev = sThrottleTimestamps.get(key);
        if (prev == null || (now - prev) >= minIntervalMs) {
            sThrottleTimestamps.put(key, now);
            record(message);
        }
    }

    public static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException e) {
            Log.v("AntContainer", "Ignored close error: " + e.getMessage());
        }
    }
    static synchronized void init(Context context) {
        directory = new File(context.getFilesDir(), "ant-launch-logs");
        directory.mkdirs();
        String processName = android.os.Build.VERSION.SDK_INT >= 28 ? android.app.Application.getProcessName() : "unknown";
        String fileName = context.getPackageName().equals(processName) ? "controller.log"
                : (context.getPackageName() + ":black").equals(processName) ? "engine.log" : "process-" + Process.myPid() + ".log";
        processLog = new File(directory, fileName);
        File[] old = directory.listFiles((d, n) -> n.startsWith("process-") && n.endsWith(".log"));
        if (old != null) {
            Arrays.sort(old, Comparator.comparingLong(File::lastModified).reversed());
            // Up to 50 proxy slots can be active; retain their logs across multi-window startup.
            for (int i = 64; i < old.length; i++) old[i].delete();
        }
        record("Process started; name=" + processName + "; pid=" + Process.myPid()
                + "; Android " + Build.VERSION.RELEASE + "; " + Build.MANUFACTURER + " " + Build.MODEL);
    }
    public static synchronized void record(String message) {
        Log.i("AntContainer", message);
        if (directory == null) return;
        File file = processLog;
        if (file.length() > 65536) {
            try (Writer trimmed = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
                trimmed.write("Earlier log trimmed\n");
            } catch (IOException e) {
                Log.w("AntContainer", "Failed to trim process log: " + e.getMessage());
                return;
            }
        }
        try (Writer out = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            out.write(new Date() + " " + message + "\n");
        } catch (IOException e) {
            Log.w("AntContainer", "Failed to write process log: " + e.getMessage());
        }
    }
    public static void failure(String stage, Throwable error) {
        record(stage + "\n" + Log.getStackTraceString(error));
    }

    static synchronized void clear() throws IOException {
        if (directory == null) throw new IOException("Nhật ký chưa sẵn sàng.");
        DiagnosticLogFiles.clear(directory, System.currentTimeMillis());
        record("Đã xóa nhật ký cũ. Chỉ thu nhật ký từ thời điểm này.");
    }

    private static long logCutoff() throws IOException {
        return directory == null ? 0 : DiagnosticLogFiles.cutoff(directory);
    }

    private static void addLogcatWindow(List<String> command, long cutoff, int count) {
        if (cutoff > 0) {
            command.add("-T");
            command.add(new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date(cutoff)));
        } else {
            command.add("-t"); command.add(String.valueOf(count));
        }
    }

    static void captureAuthenticatorTrace(Context context) {
        captureExceptionTrace(context, false);
    }
    private static final java.util.concurrent.atomic.AtomicBoolean uiTraceRunning =
            new java.util.concurrent.atomic.AtomicBoolean();
    static void captureGoogleUiTrace(Context context) {
        if (!uiTraceRunning.compareAndSet(false, true)) return;
        runBackground("google-ui-diagnostics", () -> {
            try { captureExceptionTrace(context, true); }
            finally { uiTraceRunning.set(false); }
        });
    }
    private static void captureExceptionTrace(Context context, boolean googleUi) {
        File snapshot = null;
        java.lang.Process reader = null;
        long dumpBytes = -1L;
        int dumpLines = -1;
        try {
            long cutoff = logCutoff();
            snapshot = File.createTempFile("account-exception-", ".txt", context.getCacheDir());
            // AbstractAccountAuthenticator.handleException logs the real exception at WARN
            // before returning only "addAccount failed" to the AccountManager response.
            List<String> command = new ArrayList<>(Arrays.asList("logcat", "-d", "-v", "brief"));
            addLogcatWindow(command, cutoff, 2000);
            // All virtual processes share this real UID. Never read other apps' warning logs.
            command.add("--uid=" + top.niunaijun.blackbox.BlackBoxCore.getHostUid());
            if (googleUi) command.add("*:I");
            else { command.add("AccountAuthenticator:W"); command.add("*:S"); }
            reader = new ProcessBuilder(command)
                    .redirectErrorStream(true).redirectOutput(snapshot).start();
            String trace;
            if (reader.waitFor(5, TimeUnit.SECONDS)) {
                try (RandomAccessFile input = new RandomAccessFile(snapshot, "r")) {
                    dumpBytes = input.length();
                    long offset = Math.max(0, input.length() - (googleUi ? 2097152 : 524288));
                    input.seek(offset);
                    byte[] data = new byte[(int) (input.length() - offset)];
                    input.readFully(data);
                    String raw = new String(data, StandardCharsets.UTF_8);
                    int lines = 0;
                    for (int i = 0; i < raw.length(); i++) {
                        if (raw.charAt(i) == '\n') {
                            lines++;
                        }
                    }
                    dumpLines = lines;
                    trace = googleUi ? AuthenticatorTrace.sanitizeWarnings(raw) : AuthenticatorTrace.sanitize(raw);
                }
            } else {
                trace = "AccountAuthenticator logcat timed out.\n";
            }
            if (directory != null && cutoff == logCutoff()) {
                try (Writer out = new OutputStreamWriter(new FileOutputStream(
                        new File(directory, googleUi ? "google-ui.log" : "authenticator.log")), StandardCharsets.UTF_8)) {
                    out.write(new Date() + " Latest Google " + (googleUi ? "services/UI" : "addAccount")
                            + " snapshot; exception messages omitted\n");
                    out.write(trace);
                }
            }
            if (trace.equals(AuthenticatorTrace.EMPTY_GOOGLE_UI)
                    || trace.equals(AuthenticatorTrace.EMPTY_AUTHENTICATOR)) {
                record("Google exception trace capture EMPTY (no matching log lines); googleUi="
                        + googleUi + "; dumpBytes=" + dumpBytes + "; dumpLines=" + dumpLines);
            } else {
                record("Google exception trace captured; googleUi=" + googleUi + "; code locations only");
            }
        } catch (Exception error) {
            record("Authenticator exception capture failed: " + error.getClass().getSimpleName());
        } finally {
            if (reader != null) reader.destroy();
            if (snapshot != null) snapshot.delete();
        }
    }
    static void recordGoogleResult(android.app.Activity activity) {
        String message = "Google Activity finished: class=" + activity.getClass().getName();
        try {
            if ("com.games37.riversdk.functions.googleplay.login.GoogleActivity".equals(activity.getClass().getName())) {
                android.content.Intent intent = activity.getIntent();
                if (intent != null) {
                    message += "; sdkRequest=" + intent.getIntExtra("REQUEST_CODE", -1);
                }
            }
            java.lang.reflect.Field codeField = android.app.Activity.class.getDeclaredField("mResultCode");
            java.lang.reflect.Field dataField = android.app.Activity.class.getDeclaredField("mResultData");
            codeField.setAccessible(true); dataField.setAccessible(true);
            message += "; resultCode=" + codeField.getInt(activity);
            android.content.Intent result = (android.content.Intent) dataField.get(activity);
            if (result != null) {
                result.setExtrasClassLoader(activity.getClassLoader());
                android.os.Parcelable status = readParcelableExtraCompat(result, "googleSignInStatus");
                if (status != null) {
                    Object code = status.getClass().getMethod("getStatusCode").invoke(status);
                    if (code instanceof Integer) message += "; googleStatus=" + code;
                }
                if (result.hasExtra("errorCode")) message += "; errorCode=" + result.getIntExtra("errorCode", -1);
            }
            record(message);

            // Fix 0.46: Forward Google SignInActivity / target activity result to ProxyPendingActivity across processes.
            // When ProxyPendingActivity launches SignInActivity, Android/BlackBox task decoupling
            // prevents onActivityResult from delivering to ProxyPendingActivity, causing GoogleApiActivity
            // to wait 24s and time out with 12501 (SIGN_IN_CANCELLED).
            String activityClassName = activity.getClass().getName();
            if ("com.google.android.gms.signin.activity.SignInActivity".equals(activityClassName)
                    || activityClassName.endsWith(".SignInActivity")) {
                try {
                    android.content.Intent broadcast = new android.content.Intent("vn.antcontainer.ACTION_PENDING_RESULT");
                    String hostPkg = top.niunaijun.blackbox.BlackBoxCore.getHostPkg();
                    if (hostPkg != null && !hostPkg.isEmpty()) {
                        broadcast.setPackage(hostPkg);
                    } else {
                        broadcast.setPackage(activity.getPackageName());
                    }
                    broadcast.putExtra("className", activityClassName);
                    broadcast.putExtra("resultCode", codeField.getInt(activity));
                    if (result != null) {
                        broadcast.putExtra("resultData", result);
                    }
                    activity.sendBroadcast(broadcast);
                    record("Dispatched ACTION_PENDING_RESULT for " + activityClassName + ": resultCode=" + codeField.getInt(activity));
                } catch (Throwable t) {
                    record("Failed to dispatch ACTION_PENDING_RESULT: " + t.getMessage());
                }
            }
        } catch (Throwable error) {
            record(message + "; statusUnavailable=" + error.getClass().getName());
        }
    }
    private static final int DIALOG_SECTION_MAX_BYTES = 20_000;
    private static final int EXPORT_SECTION_MAX_BYTES = 65_536;

    private static String tail(File file, int maxBytes) throws IOException {
        int clamped = Math.max(1024, maxBytes);
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long offset = Math.max(0, input.length() - clamped);
            input.seek(offset);
            byte[] data = new byte[(int) (input.length() - offset)];
            input.readFully(data);
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    static String buildExportFileName(long timestampMs) {
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        return "ant_container_log_" + fmt.format(new Date(timestampMs)) + ".txt";
    }

    static String exportReportToTxt(Context context, String game) throws IOException {
        String content = report(context, game, EXPORT_SECTION_MAX_BYTES);
        return exportTextToTxt(context, content, System.currentTimeMillis());
    }

    static File stageReportForExport(Context context, String game) throws IOException {
        if (context == null) {
            throw new IOException("Context không hợp lệ.");
        }
        String content = report(context, game, EXPORT_SECTION_MAX_BYTES);
        String fileName = buildExportFileName(System.currentTimeMillis());
        byte[] bytes = (content == null ? "" : content).getBytes(StandardCharsets.UTF_8);
        return DiagnosticsLogProvider.writeSharedLogFile(context.getCacheDir(), fileName, bytes);
    }

    static void copyFileToUri(Context context, File sourceFile, Uri destinationUri) throws IOException {
        if (context == null || sourceFile == null || !sourceFile.isFile() || destinationUri == null) {
            throw new IOException("Tham số ghi file không hợp lệ.");
        }
        ContentResolver resolver = context.getContentResolver();
        if (resolver == null) {
            throw new IOException("ContentResolver không khả dụng.");
        }
        OutputStream rawOut;
        try {
            rawOut = resolver.openOutputStream(destinationUri, "wt");
        } catch (IllegalArgumentException | IOException modeFallback) {
            rawOut = resolver.openOutputStream(destinationUri, "w");
        }
        if (rawOut == null) {
            throw new IOException("Không mở được luồng ghi cho đích đã chọn.");
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(sourceFile);
             OutputStream out = rawOut) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    static String resolveDisplayName(Context context, Uri uri, String fallbackName) {
        if (context == null || uri == null) {
            return fallbackName;
        }
        try (android.database.Cursor cursor = context.getContentResolver().query(
                uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) {
                    return name.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return fallbackName;
    }

    static String exportTextToTxt(Context context, String content, long timestampMs) throws IOException {
        if (context == null) {
            throw new IOException("Context không hợp lệ.");
        }
        String fileName = buildExportFileName(timestampMs);
        byte[] bytes = (content == null ? "" : content).getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            String mediaStorePath = trySaveToDownloadsMediaStore(context, fileName, bytes);
            if (mediaStorePath != null) {
                return mediaStorePath;
            }
        }
        return saveToAppDocumentsFile(context, fileName, bytes);
    }

    private static String trySaveToDownloadsMediaStore(Context context, String fileName, byte[] bytes) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null;
        }
        ContentResolver resolver = context.getContentResolver();
        if (resolver == null) {
            return null;
        }
        String relativePath = Environment.DIRECTORY_DOWNLOADS + "/AntContainer";
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = null;
        try {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                return null;
            }
            try (OutputStream out = resolver.openOutputStream(uri, "w")) {
                if (out == null) {
                    throw new IOException("Không mở được luồng ghi MediaStore.");
                }
                out.write(bytes);
                out.flush();
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            return "Download/AntContainer/" + fileName;
        } catch (Throwable err) {
            Log.w("AntContainer", "MediaStore log export fallback: " + err.getMessage());
            if (uri != null) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    private static String saveToAppDocumentsFile(Context context, String fileName, byte[] bytes) throws IOException {
        File baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (baseDir == null) {
            baseDir = context.getFilesDir();
        }
        File outDir = new File(baseDir, "AntContainer");
        if (!outDir.exists() && !outDir.mkdirs() && !outDir.isDirectory()) {
            throw new IOException("Không tạo được thư mục lưu log: " + outDir.getAbsolutePath());
        }
        File outFile = new File(outDir, fileName);
        try (FileOutputStream out = new FileOutputStream(outFile)) {
            out.write(bytes);
            out.flush();
        }
        return outFile.getAbsolutePath();
    }

    static String report(Context context, String game) {
        return report(context, game, DIALOG_SECTION_MAX_BYTES);
    }

    static String report(Context context, String game, int maxBytesPerSection) {
        // A stalled Google loading screen may never call onError or show ErrorActivity.
        // Capture its current diagnostics on demand as well as on explicit failure.
        captureExceptionTrace(context, true);
        StringBuilder result = new StringBuilder("Ant Container 0.120 Diagnostics\n");
        result.append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append("; Android ").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT)
            .append("\nABI: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append("\nGame: ").append(game).append('\n');
        result.append("Build: ").append(Build.DISPLAY).append("\nFingerprint: ").append(Build.FINGERPRINT).append('\n');
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(game, 0);
            result.append("Game version: ").append(info.versionName).append(" / ").append(readVersionCodeCompat(info))
                .append("\nSplits: ").append(Arrays.toString(info.splitNames)).append('\n');
        } catch (Exception error) { result.append(error).append('\n'); }
        if (directory != null) {
            for (String name : new String[]{"controller.log", "engine.log", "authenticator.log", "google-ui.log"}) {
                File log = new File(directory, name);
                if (log.isFile()) {
                    try { result.append("\n--- ").append(name).append(" ---\n").append(tail(log, maxBytesPerSection)); }
                    catch (IOException error) { result.append(error).append('\n'); }
                }
            }
        }
        File[] logs = directory == null ? null : directory.listFiles((d, n) -> n.startsWith("process-") && n.endsWith(".log"));
        if (logs != null) {
            Arrays.sort(logs, Comparator.comparingLong(File::lastModified).reversed());
            for (int i = 0; i < Math.min(8, logs.length); i++) {
                try { result.append("\n--- ").append(logs[i].getName()).append(" ---\n").append(tail(logs[i], maxBytesPerSection)); }
                catch (IOException error) { result.append(error).append('\n'); }
            }
        }
        // Android exposes this app UID's log messages; the tag filter excludes general game logs.
        File snapshot = null;
        java.lang.Process reader = null;
        try {
            snapshot = File.createTempFile("launch-logcat-", ".txt", context.getCacheDir());
            List<String> command = new ArrayList<>(Arrays.asList("logcat", "-d", "-v", "threadtime",
                "AntContainer:V", "XepGach:D", "XepGachVD:D", "BActivityThread:V", "AppInstrumentation:V", "HCallbackStub:V",
                "ActivityStack:I", "ActivityManagerStub:W", "ActiveServices:W", "AppServiceDispatcher:W", "BActivityManagerService:W",
                "JobServiceStub:W", "IAlarmManagerProxy:W", "AppJobServiceDispatcher:W",
                "FreeformLaunch:W", "BEnvironment:I", "BroadcastManager:W", "SplashScreen:V", "PackageManagerCompat:V", "BPackageManager:V", "BPackageManagerService:I", "IAccountManagerProxy:D", "AccountManagerService:I", "Unity:E", "System.err:W", "AndroidRuntime:E", "libc:F", "DEBUG:F", "*:S"));
            addLogcatWindow(command, logCutoff(), 500);
            reader = new ProcessBuilder(command)
                .redirectErrorStream(true).redirectOutput(snapshot).start();
            if (reader.waitFor(5, TimeUnit.SECONDS)) result.append("\n--- logcat ---\n").append(tail(snapshot, maxBytesPerSection));
            else result.append("\nLogcat timed out.\n");
        } catch (Exception error) { result.append("\nLogcat: ").append(error); }
        finally {
            if (reader != null) reader.destroy();
            if (snapshot != null) snapshot.delete();
        }
        return result.toString();
    }

    @SuppressWarnings("deprecation")
    private static android.os.Parcelable readParcelableExtraCompat(android.content.Intent intent, String key) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(key, android.os.Parcelable.class);
        }
        return intent.getParcelableExtra(key);
    }

    @SuppressWarnings("deprecation")
    private static long readVersionCodeCompat(android.content.pm.PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
