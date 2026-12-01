package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodically uploads the diagnostics report to the Web Control server
 * (the same /api/diagnostics endpoint as the manual "send to server"
 * button), so the phone's logs can be watched without anyone exporting
 * them by hand. Driven from the Web Control host-link loop: attempts at
 * most every 30 minutes, and only when the report has actually grown
 * since the last successful send — or after a long quiet stretch, so a
 * healthy phone still checks in a few times a day.
 */
final class AutoLogUpload {

    private static final String PREFS = "auto_log_upload";
    private static final String KEY_LAST_ATTEMPT_MS = "last_attempt_ms";
    private static final String KEY_LAST_SUCCESS_MS = "last_success_ms";
    private static final String KEY_LAST_BYTES = "last_bytes";

    private static final long ATTEMPT_INTERVAL_MS = 30 * 60_000L;
    private static final long QUIET_REPEAT_MS = 4 * 60 * 60_000L;
    private static final int MIN_GROWTH_BYTES = 1024;

    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean();

    private AutoLogUpload() {
    }

    /** Cheap gate, safe to call often (the host-link loop calls it every iteration). */
    static void maybeRun(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (now - prefs.getLong(KEY_LAST_ATTEMPT_MS, 0L) < ATTEMPT_INTERVAL_MS) {
            return;
        }
        SharedPreferences webPrefs =
                app.getSharedPreferences(WebControlDialog.PREFS, Context.MODE_PRIVATE);
        String address = webPrefs.getString(WebControlDialog.LAST_SERVER, "");
        String key = webPrefs.getString(WebControlDialog.PUBLISHER_KEY, "");
        if (address == null || address.trim().isEmpty()
                || key == null || key.trim().isEmpty()) {
            return;
        }
        if (!IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        prefs.edit().putLong(KEY_LAST_ATTEMPT_MS, now).apply();
        final String serverAddress = address.trim();
        final String serverKey = key.trim();
        LaunchDiagnostics.runBackground("AutoLogUpload", () -> {
            try {
                uploadIfChanged(app, serverAddress, serverKey);
            } finally {
                IN_FLIGHT.set(false);
            }
        });
    }

    private static void uploadIfChanged(Context app, String address, String key) {
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String content = LaunchDiagnostics.report(app, "");
        byte[] body = (content == null ? "" : content).getBytes(StandardCharsets.UTF_8);
        long now = System.currentTimeMillis();
        long lastBytes = prefs.getLong(KEY_LAST_BYTES, -1L);
        long lastSuccess = prefs.getLong(KEY_LAST_SUCCESS_MS, 0L);
        boolean grew = Math.abs(body.length - lastBytes) > MIN_GROWTH_BYTES;
        if (!grew && now - lastSuccess < QUIET_REPEAT_MS) {
            return;
        }
        try {
            post(address, key, body);
            prefs.edit()
                    .putLong(KEY_LAST_SUCCESS_MS, now)
                    .putLong(KEY_LAST_BYTES, body.length)
                    .apply();
            LaunchDiagnostics.record(
                    "AutoLogUpload: diagnostics sent to server (" + body.length + " bytes)");
        } catch (Throwable err) {
            LaunchDiagnostics.record("AutoLogUpload: send failed: "
                    + (err.getMessage() != null
                            ? err.getMessage() : err.getClass().getSimpleName()));
        }
    }

    private static void post(String address, String key, byte[] body) throws IOException {
        String base = address.endsWith("/")
                ? address.substring(0, address.length() - 1) : address;
        HttpURLConnection connection =
                (HttpURLConnection) new URL(base + "/api/diagnostics").openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(60_000);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + key);
        connection.setRequestProperty("X-Ant-Log-Name",
                LaunchDiagnostics.buildExportFileName(System.currentTimeMillis()));
        connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        connection.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = connection.getOutputStream()) {
            out.write(body);
        }
        int code = connection.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? connection.getInputStream() : connection.getErrorStream();
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
                // Nothing to salvage from the response stream here.
            }
        }
        if (code != HttpURLConnection.HTTP_CREATED) {
            throw new IOException("HTTP " + code);
        }
    }
}
