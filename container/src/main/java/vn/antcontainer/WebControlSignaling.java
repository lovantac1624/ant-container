package vn.antcontainer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.PeerConnection;
import org.webrtc.SessionDescription;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

final class WebControlSignaling {
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    static final class Room {
        final String endpoint;
        final String hostToken;
        final String viewerLink;
        final List<PeerConnection.IceServer> iceServers;
        final boolean httpsRelay;
        final boolean webSocket;
        final boolean xepGach;
        final boolean autoMate;
        // Kenh antauto qua relay per-session 850ms (2026-12-09): true khi
        // relay ho tro endpoint /antauto/host (xem reportAntAuto).
        final boolean antAuto;
        // Standing room code this session is bound to; null for one-shot link sessions.
        final String code;

        Room(String endpoint, String hostToken, String viewerLink, List<PeerConnection.IceServer> iceServers,
             boolean httpsRelay, boolean webSocket, boolean xepGach, boolean autoMate, boolean antAuto, String code) {
            this.endpoint = endpoint;
            this.hostToken = hostToken;
            this.viewerLink = viewerLink;
            this.iceServers = iceServers;
            this.httpsRelay = httpsRelay;
            this.webSocket = webSocket;
            this.xepGach = xepGach;
            this.autoMate = autoMate;
            this.antAuto = antAuto;
            this.code = code;
        }
    }

    private final String origin;
    // This device's host ID ("Mã máy chủ"): session creates carry it so
    // the relay attributes the session — and the liveness checks that
    // gate claiming it — to the right device when several share a shop.
    private final String hostId;

    /** The normalized server origin (scheme + authority) this instance targets. */
    String origin() {
        return origin;
    }

    /** This device's host ID as the relay knows it. */
    String hostId() {
        return hostId;
    }

    WebControlSignaling(String suppliedUrl) throws IOException {
        this(suppliedUrl, WebControlDialog.DEFAULT_HOST_ID);
    }

    WebControlSignaling(String suppliedUrl, String hostId) throws IOException {
        String normalized = WebControlDialog.normalizeHostId(hostId);
        this.hostId = normalized != null ? normalized : WebControlDialog.DEFAULT_HOST_ID;
        try {
            URI uri = new URI(suppliedUrl.trim());
            String host = uri.getHost();
            String scheme = uri.getScheme();
            boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
            String path = uri.getRawPath();
            if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (path != null && !path.isEmpty() && !"/".equals(path))
                    || !("https".equalsIgnoreCase(scheme) || (loopback && "http".equalsIgnoreCase(scheme)))) {
                throw new IOException("Nhập địa chỉ HTTPS của máy chủ, không kèm đường dẫn.");
            }
            origin = scheme.toLowerCase(java.util.Locale.ROOT) + "://" + uri.getRawAuthority();
        } catch (URISyntaxException error) {
            throw new IOException("Địa chỉ máy chủ không hợp lệ.", error);
        }
    }

    Room create(String publisherKey) throws IOException, JSONException {
        return create(publisherKey, null);
    }

    Room create(String publisherKey, String roomCode) throws IOException, JSONException {
        byte[] raw = requestBytes("POST", "/api/sessions", publisherKey, null, "application/json", roomCode, true);
        if (raw == null) throw new IOException("Máy chủ không trả thông tin phiên.");
        JSONObject value = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        String id = value.getString("id");
        String hostToken = value.getString("hostToken");
        String viewerToken = value.getString("viewerToken");
        if (!id.matches("[A-Za-z0-9_-]{22}") || !hostToken.matches("[A-Za-z0-9_-]{43}")
                || !viewerToken.matches("[A-Za-z0-9_-]{43}")) {
            throw new IOException("Thông tin phiên từ máy chủ không hợp lệ.");
        }
        JSONArray configuration = value.getJSONArray("iceServers");
        if (configuration.length() > 8) throw new IOException("Cấu hình ICE quá lớn.");
        List<PeerConnection.IceServer> ice = new ArrayList<>();
        for (int i = 0; i < configuration.length(); i++) {
            JSONObject entry = configuration.getJSONObject(i);
            JSONArray urls = entry.getJSONArray("urls");
            List<String> addresses = new ArrayList<>();
            if (urls.length() == 0 || urls.length() > 8) throw new IOException("Cấu hình ICE không hợp lệ.");
            for (int j = 0; j < urls.length(); j++) addresses.add(urls.getString(j));
            ice.add(PeerConnection.IceServer.builder(addresses)
                    .setUsername(entry.optString("username"))
                    .setPassword(entry.optString("credential"))
                    .createIceServer());
        }
        return new Room("/api/sessions/" + id, hostToken, origin + "/#id=" + id + "&key=" + viewerToken, ice,
                "https".equals(value.optString("transport")), value.optBoolean("webSocket"), value.optBoolean("xepGach"),
                value.optBoolean("autoMate"), value.optBoolean("antAuto"), roomCode);
    }

    /**
     * Returns the standing room code the server assigned to this region, or
     * null when the server does not provide one (older server, no code yet).
     */
    String fetchRegionCode(String publisherKey, int regionId, String regionName)
            throws IOException, JSONException {
        JSONObject payload = new JSONObject();
        payload.put("region", regionId);
        payload.put("host", hostId);
        if (regionName != null) payload.put("name", regionName);
        JSONObject value = request("POST", "/api/regions/code", publisherKey, payload, true);
        if (value == null) return null;
        String code = value.optString("code", null);
        return code != null && code.matches("[A-Za-z0-9_-]{16,64}") ? code : null;
    }

    static final int RENEW_FAILED = 0;
    static final int RENEW_OK = 1;
    static final int RENEW_KEY_LAPSED = 2;

    /**
     * Extends a standing room's server-side expiry. RENEW_KEY_LAPSED when the
     * customer key currently controlling the room expired or was revoked, so
     * the host can end the in-progress session.
     */
    int renew(Room room) {
        try {
            JSONObject value = request("POST", room.endpoint + "/renew", room.hostToken, null, true);
            if (value == null) return RENEW_FAILED;
            return value.optBoolean("controllerExpired") ? RENEW_KEY_LAPSED : RENEW_OK;
        } catch (IOException | JSONException error) {
            return RENEW_FAILED;
        }
    }

    JSONObject reportAutoMate(Room room, JSONObject report) throws IOException, JSONException {
        JSONObject reply = request("POST", room.endpoint + "/automate/host", room.hostToken, report);
        return reply != null ? reply.optJSONObject("command") : null;
    }

    JSONObject reportAntAuto(Room room, JSONObject report) throws IOException, JSONException {
        JSONObject reply = request("POST", room.endpoint + "/antauto/host", room.hostToken, report);
        return reply != null ? reply.optJSONObject("command") : null;
    }

    JSONObject reportXepGach(Room room, JSONObject report) throws IOException, JSONException {
        JSONObject reply = request("POST", room.endpoint + "/xep-gach/host", room.hostToken, report);
        return reply != null ? reply.optJSONObject("command") : null;
    }

    boolean httpsViewerReady(Room room) throws IOException, JSONException {
        JSONObject value = request("GET", room.endpoint + "/ready", room.hostToken, null, true);
        return value != null && value.optBoolean("ready");
    }

    byte[] sendHttpsFrame(Room room, byte[] jpeg) throws IOException {
        return requestBytes("POST", room.endpoint + "/frame", room.hostToken, jpeg, "image/jpeg");
    }

    /** Publishes a view-only preview snapshot for watchers of this room. */
    void uploadPreview(Room room, byte[] jpeg) throws IOException {
        requestBytes("POST", room.endpoint + "/preview", room.hostToken, jpeg, "image/jpeg", null, true);
    }

    WebControlFrameSocket openFrameSocket(Room room, Consumer<ByteBuffer> input) throws InterruptedException {
        return WebControlFrameSocket.open(origin + room.endpoint + "/publisher", room.hostToken, input);
    }

    void publishOffer(Room room, SessionDescription offer) throws IOException, JSONException {
        JSONObject data = new JSONObject().put("type", "offer").put("sdp", offer.description);
        request("POST", room.endpoint + "/offer", room.hostToken, data, true);
    }

    SessionDescription waitForAnswer(Room room) throws IOException, JSONException {
        JSONObject answer = request("GET", room.endpoint + "/answer", room.hostToken, null, true);
        if (answer == null) return null;
        if (!"answer".equals(answer.optString("type"))) throw new IOException("Câu trả lời WebRTC không hợp lệ.");
        return new SessionDescription(SessionDescription.Type.ANSWER, answer.getString("sdp"));
    }

    void close(Room room) {
        try {
            request("DELETE", room.endpoint, room.hostToken, null, true);
        } catch (IOException | JSONException ignored) {
            // The peer is already closed. The relay also expires each room independently.
        }
    }

    private JSONObject request(String method, String path, String token, JSONObject payload)
            throws IOException, JSONException {
        return request(method, path, token, payload, false);
    }

    private JSONObject request(String method, String path, String token, JSONObject payload, boolean retryable)
            throws IOException, JSONException {
        byte[] data = payload == null ? null : payload.toString().getBytes(StandardCharsets.UTF_8);
        byte[] response = requestBytes(method, path, token, data, "application/json", null, retryable);
        return response == null ? null : new JSONObject(new String(response, StandardCharsets.UTF_8));
    }

    private byte[] requestBytes(String method, String path, String token, byte[] payload, String contentType)
            throws IOException {
        return requestBytes(method, path, token, payload, contentType, null, false);
    }

    /** A deliberate HTTP-status failure; network failures stay plain IOExceptions. */
    private static final class HttpStatusException extends IOException {
        final int status;

        HttpStatusException(int status, String message) {
            super(message);
            this.status = status;
        }

        /** Tunnel/proxy hiccups worth one more attempt; the rest are final answers. */
        boolean transientStatus() {
            return status == 502 || status == 503 || status == 530;
        }
    }

    /**
     * The single HTTP funnel. Retryable calls (idempotent or safely
     * repeatable: room create/renew, offer publish, reads, preview,
     * close) get one extra attempt after a short pause when the failure
     * is a network error or a transient tunnel status — a flaky tunnel
     * must not kill a whole session attempt over one dropped request.
     * Frame posts stay single-shot: a retried frame could deliver the
     * viewer's queued input twice.
     */
    private byte[] requestBytes(String method, String path, String token, byte[] payload, String contentType,
                                String roomCode, boolean retryable) throws IOException {
        int maxAttempts = retryable ? 2 : 1;
        for (int attempt = 0; ; attempt++) {
            try {
                return requestBytesOnce(method, path, token, payload, contentType, roomCode);
            } catch (HttpStatusException error) {
                if (attempt + 1 >= maxAttempts || !error.transientStatus()) throw error;
                pauseBeforeRetry();
            } catch (IOException error) {
                if (attempt + 1 >= maxAttempts) throw error;
                pauseBeforeRetry();
            }
        }
    }

    private static void pauseBeforeRetry() {
        try {
            Thread.sleep(700);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private byte[] requestBytesOnce(String method, String path, String token, byte[] payload, String contentType,
                                    String roomCode) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(origin + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(7_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-Ant-Host-Id", hostId);
            connection.setRequestProperty("X-Ant-HTTPS-Relay", "1");
            connection.setRequestProperty("X-Ant-WebSocket", "1");
            connection.setRequestProperty("X-Ant-Xep-Gach", "1");
            connection.setRequestProperty("X-Ant-Auto-Mate", "1");
            connection.setRequestProperty("X-Ant-Ant-Auto", "1");
            if (roomCode != null) connection.setRequestProperty("X-Ant-Room-Code", roomCode);
            if (payload != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", contentType);
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
            }
            int status = connection.getResponseCode();
            if (status == 204) return null;
            if (status == 401 || status == 403) throw new HttpStatusException(status, "Máy chủ từ chối khóa tạo phiên.");
            if (status == 404) throw new HttpStatusException(status, "Phiên điều khiển không còn tồn tại.");
            if (status != 200 && status != 201) throw new HttpStatusException(status, "Máy chủ trả lỗi HTTP " + status + ".");
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (bytes.size() + read > MAX_RESPONSE_BYTES) throw new HttpStatusException(0, "Phản hồi máy chủ quá lớn.");
                    bytes.write(buffer, 0, read);
                }
                return bytes.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }
}
