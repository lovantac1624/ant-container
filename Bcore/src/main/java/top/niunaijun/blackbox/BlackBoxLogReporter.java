package top.niunaijun.blackbox;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.app.configuration.ClientConfiguration;
import top.niunaijun.blackbox.utils.BcoreExecutors;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.LogSender;
import top.niunaijun.blackbox.utils.ShellUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Handles diagnostic device metadata formatting, local logcat capture, and log uploads.
 */
final class BlackBoxLogReporter {
    private static final String TAG = "BlackBoxCore";
    private static final int UPLOAD_NOTIFICATION_ID = 9999;

    private BlackBoxLogReporter() {
    }

    static void startLogcat(Context context) {
        if (context == null) return;
        BcoreExecutors.runBackground("ant-logcat", () -> {
            String fileName = context.getPackageName() + "_logcat.txt";
            boolean useMediaStore = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
            logDeviceInfo(context);
            try {
                if (useMediaStore) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                    values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/logs");
                    Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri != null) {
                        try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                            ShellUtils.execCommand("logcat -c", false);
                            Process process = Runtime.getRuntime().exec("logcat");
                            try (InputStream in = process.getInputStream()) {
                                byte[] buffer = new byte[4096];
                                int len;
                                while ((len = in.read(buffer)) != -1) {
                                    out.write(buffer, 0, len);
                                }
                            }
                        }
                    }
                } else {
                    File documentsDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "logs");
                    if (!documentsDir.exists()) {
                        documentsDir.mkdirs();
                    }
                    File logFile = new File(documentsDir, fileName);
                    FileUtils.deleteDir(logFile);
                    ShellUtils.execCommand("logcat -c", false);
                    ShellUtils.execCommand("logcat -f " + logFile.getAbsolutePath(), false);
                }
            } catch (Exception e) {
                Slog.e(TAG, "Failed to save logcat: " + e.getMessage());
            }
        });
    }

    static void sendLogs(Context context, ClientConfiguration clientConfiguration,
                         String caption, boolean async, BlackBoxCore.LogSendListener listener) {
        String chatId = clientConfiguration != null ? clientConfiguration.getLogSenderChatId() : null;
        if (chatId == null || chatId.isEmpty() || context == null) return;

        Handler mainHandler = new Handler(Looper.getMainLooper());
        Runnable sendTask = () -> {
            try {
                File tempLog = File.createTempFile("crash_log_", ".txt", context.getCacheDir());
                String deviceInfo = buildDeviceInfoString(context);

                try (FileOutputStream fos = new FileOutputStream(tempLog)) {
                    String header = "Caption: " + caption + "\n\n" + deviceInfo + "\n\n--- LOGCAT ---\n";
                    fos.write(header.getBytes("UTF-8"));
                    Process process = Runtime.getRuntime().exec("logcat -d -v threadtime");
                    try (InputStream in = process.getInputStream()) {
                        byte[] buffer = new byte[8192];
                        int len;
                        while ((len = in.read(buffer)) != -1) {
                            fos.write(buffer, 0, len);
                        }
                    }
                    fos.flush();
                }

                String error = LogSender.send(chatId, tempLog, deviceInfo);
                if (error != null) {
                    Slog.e(TAG, "Log upload failed: " + error);
                    mainHandler.post(() -> {
                        if (listener != null) listener.onFailure(error);
                    });
                    notifyUploadStatus(context, android.R.drawable.stat_notify_error,
                            "BlackBox Log Upload Failed", error);
                } else {
                    mainHandler.post(() -> {
                        if (listener != null) listener.onSuccess();
                    });
                    notifyUploadStatus(context, android.R.drawable.stat_sys_upload_done,
                            "BlackBox Log Upload", "Logs sent successfully");
                }
                tempLog.delete();
            } catch (Exception e) {
                Slog.e(TAG, "Failed to send logs: " + e.getMessage());
                mainHandler.post(() -> {
                    if (listener != null) listener.onFailure(e.getMessage());
                });
            }
        };

        if (async) {
            BcoreExecutors.runBackground("ant-log-upload", sendTask);
        } else {
            sendTask.run();
        }
    }

    @SuppressWarnings("deprecation")
    private static void notifyUploadStatus(Context context, int smallIcon, String title, String content) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channelId = context.getPackageName() + ".blackbox_core";
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, channelId)
                : new Notification.Builder(context);
        builder.setSmallIcon(smallIcon)
                .setContentTitle(title)
                .setContentText(content)
                .setAutoCancel(true);
        nm.notify(UPLOAD_NOTIFICATION_ID, builder.build());
    }

    static void logDeviceInfo(Context context) {
        try {
            Slog.i(TAG, "╔══════════════════════════════════════════════════════════════╗");
            Slog.i(TAG, "║                    DEVICE INFORMATION                        ║");
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Android Version: " + Build.VERSION.RELEASE);
            Slog.i(TAG, "║ SDK Level: " + Build.VERSION.SDK_INT);
            Slog.i(TAG, "║ Build ID: " + Build.ID);
            Slog.i(TAG, "║ Build Display: " + Build.DISPLAY);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Slog.i(TAG, "║ Security Patch: " + Build.VERSION.SECURITY_PATCH);
            }
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Manufacturer: " + Build.MANUFACTURER);
            Slog.i(TAG, "║ Brand: " + Build.BRAND);
            Slog.i(TAG, "║ Model: " + Build.MODEL);
            Slog.i(TAG, "║ Device: " + Build.DEVICE);
            Slog.i(TAG, "║ Product: " + Build.PRODUCT);
            Slog.i(TAG, "║ Board: " + Build.BOARD);
            Slog.i(TAG, "║ Hardware: " + Build.HARDWARE);
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Supported ABIs: " + String.join(", ", Build.SUPPORTED_ABIS));
            if (Build.SUPPORTED_32_BIT_ABIS.length > 0) {
                Slog.i(TAG, "║ 32-bit ABIs: " + String.join(", ", Build.SUPPORTED_32_BIT_ABIS));
            }
            if (Build.SUPPORTED_64_BIT_ABIS.length > 0) {
                Slog.i(TAG, "║ 64-bit ABIs: " + String.join(", ", Build.SUPPORTED_64_BIT_ABIS));
            }
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Fingerprint: " + Build.FINGERPRINT);
            Slog.i(TAG, "║ Type: " + Build.TYPE);
            Slog.i(TAG, "║ Tags: " + Build.TAGS);
            appendRuntimeAndPackageLogs(context);
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Timestamp: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",
                    Locale.getDefault()).format(new Date()));
            Slog.i(TAG, "╚══════════════════════════════════════════════════════════════╝");
        } catch (Exception e) {
            Slog.e(TAG, "Failed to log device info: " + e.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private static void appendRuntimeAndPackageLogs(Context context) {
        try {
            Runtime runtime = Runtime.getRuntime();
            long maxMem = runtime.maxMemory() / (1024 * 1024);
            long totalMem = runtime.totalMemory() / (1024 * 1024);
            long freeMem = runtime.freeMemory() / (1024 * 1024);
            Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
            Slog.i(TAG, "║ Max Heap: " + maxMem + " MB");
            Slog.i(TAG, "║ Total Heap: " + totalMem + " MB");
            Slog.i(TAG, "║ Free Heap: " + freeMem + " MB");
            Slog.i(TAG, "║ Used Heap: " + (totalMem - freeMem) + " MB");
        } catch (Exception e) {
            Slog.w(TAG, "║ Memory info unavailable: " + e.getMessage());
        }

        try {
            if (context != null) {
                Slog.i(TAG, "╠══════════════════════════════════════════════════════════════╣");
                Slog.i(TAG, "║ Package: " + context.getPackageName());
                PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                Slog.i(TAG, "║ App Version: " + pInfo.versionName);
                long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pInfo.getLongVersionCode()
                        : pInfo.versionCode;
                Slog.i(TAG, "║ Version Code: " + versionCode);
            }
        } catch (Exception e) {
            Slog.w(TAG, "║ App info unavailable: " + e.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    static String buildDeviceInfoString(Context context) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("DEVICE INFORMATION\n");
            sb.append("------------------\n");
            sb.append("Android Version: ").append(Build.VERSION.RELEASE).append("\n");
            sb.append("SDK Level: ").append(Build.VERSION.SDK_INT).append("\n");
            sb.append("Build ID: ").append(Build.ID).append("\n");
            sb.append("Build Display: ").append(Build.DISPLAY).append("\n");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                sb.append("Security Patch: ").append(Build.VERSION.SECURITY_PATCH).append("\n");
            }
            sb.append("Manufacturer: ").append(Build.MANUFACTURER).append("\n");
            sb.append("Brand: ").append(Build.BRAND).append("\n");
            sb.append("Model: ").append(Build.MODEL).append("\n");
            sb.append("Device: ").append(Build.DEVICE).append("\n");
            sb.append("Product: ").append(Build.PRODUCT).append("\n");
            sb.append("Board: ").append(Build.BOARD).append("\n");
            sb.append("Hardware: ").append(Build.HARDWARE).append("\n");
            sb.append("Supported ABIs: ").append(String.join(", ", Build.SUPPORTED_ABIS)).append("\n");
            if (Build.SUPPORTED_32_BIT_ABIS.length > 0) {
                sb.append("32-bit ABIs: ").append(String.join(", ", Build.SUPPORTED_32_BIT_ABIS)).append("\n");
            }
            if (Build.SUPPORTED_64_BIT_ABIS.length > 0) {
                sb.append("64-bit ABIs: ").append(String.join(", ", Build.SUPPORTED_64_BIT_ABIS)).append("\n");
            }

            try {
                Runtime runtime = Runtime.getRuntime();
                long maxMem = runtime.maxMemory() / (1024 * 1024);
                long totalMem = runtime.totalMemory() / (1024 * 1024);
                long freeMem = runtime.freeMemory() / (1024 * 1024);
                sb.append("Max Heap: ").append(maxMem).append(" MB\n");
                sb.append("Total Heap: ").append(totalMem).append(" MB\n");
                sb.append("Free Heap: ").append(freeMem).append(" MB\n");
                sb.append("Used Heap: ").append(totalMem - freeMem).append(" MB\n");
            } catch (Exception e) {
                sb.append("Memory info unavailable: ").append(e.getMessage()).append("\n");
            }

            try {
                if (context != null) {
                    sb.append("Package: ").append(context.getPackageName()).append("\n");
                    PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                    sb.append("App Version: ").append(pInfo.versionName).append("\n");
                    long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                            ? pInfo.getLongVersionCode()
                            : pInfo.versionCode;
                    sb.append("Version Code: ").append(versionCode).append("\n");
                }
            } catch (Exception e) {
                sb.append("App info unavailable: ").append(e.getMessage()).append("\n");
            }

            sb.append("Timestamp: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",
                    Locale.getDefault()).format(new Date())).append("\n");
        } catch (Exception e) {
            sb.append("Failed to build device info: ").append(e.getMessage());
        }
        return sb.toString();
    }
}
