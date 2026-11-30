package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * One-tap connection self-check for the Settings dialog: Web Control
 * configuration, Windows server reachability, the host link as seen by the
 * server, the publisher key, and this device's virtual-display mode. Built
 * after a day of debugging by log file: every failure these checks catch
 * used to be invisible to the user until a diagnostics export was read.
 */
final class ConnectionHealthCheck {

    static final int PENDING = 0;
    static final int OK = 1;
    static final int WARN = 2;
    static final int FAIL = 3;

    static final String[] TITLES = {
            "Cấu hình điều khiển web",
            "Máy chủ Windows phản hồi",
            "Liên kết host (máy chủ thấy điện thoại)",
            "Khóa tạo phiên",
            "Chế độ màn ảo của máy này",
    };

    interface Listener {
        void onResult(int index, int state, String detail);
    }

    private ConnectionHealthCheck() {
    }

    static void run(Context appCtx, Listener listener) {
        LaunchDiagnostics.runBackground("connection-health", () -> {
            SharedPreferences prefs = appCtx.getSharedPreferences(
                    WebControlDialog.PREFS, Context.MODE_PRIVATE);
            String server = prefs.getString(WebControlDialog.LAST_SERVER, "");
            String key = prefs.getString(WebControlDialog.PUBLISHER_KEY, "");
            boolean configured = server != null && !server.trim().isEmpty()
                    && key != null && !key.trim().isEmpty();
            listener.onResult(0, configured ? OK : FAIL, configured
                    ? "Đã lưu địa chỉ máy chủ và khóa tạo phiên"
                    : "Chưa lưu — mở mục Điều khiển trên web trong Cài đặt để nhập");
            checkVirtualDisplayMode(listener);
            if (!configured) {
                listener.onResult(1, WARN, "Chưa kiểm tra được — thiếu cấu hình");
                listener.onResult(2, WARN, "Chưa kiểm tra được — thiếu cấu hình");
                listener.onResult(3, WARN, "Chưa kiểm tra được — thiếu cấu hình");
                return;
            }
            String origin = normalizeOrigin(server);
            JSONObject status = null;
            try {
                HttpResult result = httpGet(origin + "/api/status", null);
                if (result.code == 200) {
                    // Parse separately from the HTTP call: a tunnel
                    // interstitial page can answer 200 with non-JSON,
                    // which must not be reported as "server unreachable".
                    try {
                        status = new JSONObject(result.body);
                    } catch (Exception parseError) {
                        status = null;
                    }
                    if (status != null) {
                        listener.onResult(1, OK, "Máy chủ đang trực tuyến");
                    } else {
                        listener.onResult(1, WARN,
                                "Máy chủ có phản hồi nhưng nội dung lạ — có thể tunnel đang hiện trang trung gian");
                    }
                } else {
                    listener.onResult(1, FAIL, "Máy chủ trả lỗi HTTP " + result.code);
                }
            } catch (Exception error) {
                listener.onResult(1, FAIL, "Không tới được máy chủ: " + shortError(error));
            }
            if (status != null) {
                boolean hostOnline = status.optBoolean("hostOnline", false);
                listener.onResult(2, hostOnline ? OK : WARN, hostOnline
                        ? "Máy chủ đang thấy điện thoại này online"
                        : "Máy chủ chưa thấy điện thoại — giữ app mở và chờ vài giây rồi kiểm tra lại");
            } else {
                listener.onResult(2, WARN, "Chưa kiểm tra được — máy chủ không phản hồi");
            }
            try {
                HttpResult result = httpGet(origin + "/api/regions", key.trim());
                if (result.code == 200 && "admin".equals(result.keyRole)) {
                    // /api/regions accepts both keys; only the publisher
                    // key can create sessions. The status board prints
                    // both, so this mix-up is easy to make.
                    listener.onResult(3, FAIL,
                            "Khóa đang lưu là khóa ADMIN — vào Điều khiển Web và lưu khóa phát hành");
                } else if (result.code == 200) {
                    listener.onResult(3, OK, "Khóa đúng" + regionCountSuffix(result.body));
                } else if (result.code == 401 || result.code == 403) {
                    listener.onResult(3, FAIL,
                            "Máy chủ từ chối khóa — kiểm tra lại khóa tạo phiên đã lưu");
                } else {
                    listener.onResult(3, WARN, "Máy chủ trả lỗi HTTP " + result.code);
                }
            } catch (Exception error) {
                listener.onResult(3, WARN, "Chưa kiểm tra được: " + shortError(error));
            }
        });
    }

    private static void checkVirtualDisplayMode(Listener listener) {
        try {
            List<Integer> active = VirtualDisplayManager.getActiveRegionIds();
            if (active == null || active.isEmpty()) {
                listener.onResult(4, WARN,
                        "Chưa có vùng nào đang mở — mở một vùng rồi kiểm tra lại");
                return;
            }
            VirtualDisplayManager.Session session = VirtualDisplayManager.getSession(active.get(0));
            if (session == null || session.shellClient == null) {
                listener.onResult(4, OK, "Đang chạy phiên màn ảo thường (không qua shell daemon)");
                return;
            }
            String combo = session.shellClient.combo != null ? session.shellClient.combo : "";
            if (combo.contains("TRUSTED")) {
                listener.onResult(4, OK, "Chế độ mạnh (" + combo + ") — máy hỗ trợ tốt");
            } else if (combo.contains("PUBLIC_OWN_CONTENT_ONLY")) {
                listener.onResult(4, WARN, "Chế độ tương thích (" + combo
                        + ") — máy này yếu hơn, mở vùng và cảm ứng có thể gặp lỗi");
            } else {
                listener.onResult(4, OK, "Chế độ màn ảo: " + combo);
            }
        } catch (Throwable error) {
            listener.onResult(4, WARN, "Không đọc được chế độ màn ảo");
        }
    }

    private static String regionCountSuffix(String body) {
        try {
            String trimmed = body != null ? body.trim() : "";
            if (trimmed.startsWith("[")) {
                return " (" + new JSONArray(trimmed).length() + " vùng có mã)";
            }
            if (trimmed.startsWith("{")) {
                return " (" + new JSONObject(trimmed).length() + " vùng có mã)";
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String normalizeOrigin(String server) {
        String origin = server.trim();
        while (origin.endsWith("/")) {
            origin = origin.substring(0, origin.length() - 1);
        }
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) {
            origin = "https://" + origin;
        }
        return origin;
    }

    private static String shortError(Exception error) {
        String message = error.getMessage();
        String name = error.getClass().getSimpleName();
        return message == null || message.isEmpty() ? name : name + ": " + message;
    }

    private static final class HttpResult {
        String keyRole;
        final int code;
        final String body;

        HttpResult(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static HttpResult httpGet(String url, String bearerKey) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(7_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            if (bearerKey != null) {
                connection.setRequestProperty("Authorization", "Bearer " + bearerKey);
            }
            int code = connection.getResponseCode();
            InputStream in = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = "";
            if (in != null) {
                try (InputStream stream = in) {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        bytes.write(buffer, 0, read);
                        if (bytes.size() > 512 * 1024) {
                            break;
                        }
                    }
                    body = bytes.toString(StandardCharsets.UTF_8.name());
                }
            }
            HttpResult result = new HttpResult(code, body);
            result.keyRole = connection.getHeaderField("X-Ant-Key-Role");
            return result;
        } finally {
            connection.disconnect();
        }
    }
}
