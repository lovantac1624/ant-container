package vn.antcontainer.adb;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Giao thức thuần túy giữa tiến trình chính ({@code ShellVirtualDisplayClient})
 * và daemon chạy dưới quyền ADB UID 2000 ({@link ShellVirtualDisplayDaemon}).
 *
 * <p>Tách riêng thành hàm thuần (không phụ thuộc Android framework) để dễ kiểm thử cô lập.</p>
 */
public final class ShellVirtualDisplayProtocol {

    public static final int MAGIC = 0x41564431; // "AVD1"

    public static final int CMD_PING = 1;
    public static final int CMD_GRAB_RGBA = 2;
    public static final int CMD_SHUTDOWN = 3;
    public static final int CMD_OPEN_DISPLAY = 4;
    public static final int CMD_CLOSE_DISPLAY = 5;
    public static final int CMD_PING_REGION = 6;
    public static final int CMD_GRAB_RGBA_REGION = 7;
    public static final int CMD_SET_CAPTURE_ACTIVE = 8;

    public static final String MULTI_MODE_ARG = "--multi";

    public static final int STATUS_OK = 0;
    public static final int STATUS_UNCHANGED = 1;
    public static final int STATUS_NO_FRAME = 2;
    public static final int STATUS_ERROR = 3;

    public static final int MIN_DIMENSION = 64;
    public static final int MAX_DIMENSION = 4096;
    public static final int MIN_DPI = 72;
    public static final int MAX_DPI = 640;
    public static final int MAX_FRAME_BYTES = 16 * 1024 * 1024;
    public static final int MAX_WAIT_MS = 2_000;
    public static final String SHELL_UID_HELPER_LIB = "libant_shell_exec.so";

    private ShellVirtualDisplayProtocol() {}

    public static final class ReadyInfo {
        public final boolean ok;
        public final String token;
        public final int daemonPort;
        public final int displayId;
        public final int groupId;
        public final int state;
        public final String combo;
        public final boolean independent;
        public final int pid;
        public final String error;

        public ReadyInfo(
                boolean ok,
                String token,
                int daemonPort,
                int displayId,
                int groupId,
                int state,
                String combo,
                boolean independent,
                int pid,
                String error) {
            this.ok = ok;
            this.token = token != null ? token : "";
            this.daemonPort = daemonPort;
            this.displayId = displayId;
            this.groupId = groupId;
            this.state = state;
            this.combo = combo != null ? combo : "";
            this.independent = independent;
            this.pid = pid;
            this.error = error != null ? error : "";
        }
    }

    public static String quoteSingleShellArg(String raw) {
        if (raw == null) {
            return "''";
        }
        return "'" + raw.replace("'", "'\"'\"'") + "'";
    }

    public static String resolveHelperExecPath(String nativeLibraryDir) {
        if (nativeLibraryDir == null || nativeLibraryDir.trim().isEmpty()) {
            return "";
        }
        String base = nativeLibraryDir.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base.isEmpty() ? "" : (base + "/" + SHELL_UID_HELPER_LIB);
    }

    public static String wrapCommandForShellUid(String innerCommand) {
        return wrapCommandForShellUid(innerCommand, null);
    }

    /**
     * Bọc lệnh {@code app_process} sao cho nếu phiên ADB đang chạy dưới quyền {@code root} (UID 0,
     * ví dụ VMOS Cloud / ROM debug), shell sẽ hạ xuống {@code UID 2000 (com.android.shell)}
     * <strong>trước khi</strong> {@code app_process} mở {@code /dev/binder}.
     *
     * <p>Ưu tiên chạy helper native {@code libant_shell_exec.so} (nằm sẵn trong {@code nativeLibraryDir},
     * tự gọi {@code setgroups/setregid/setreuid(2000)} rồi {@code execvp}) để không phụ thuộc
     * {@code su} trên các ROM cloud; fallback sang {@code su 2000} / {@code su shell} nếu không có helper.</p>
     */
    public static String wrapCommandForShellUid(String innerCommand, String helperExecPath) {
        if (innerCommand == null || innerCommand.trim().isEmpty()) {
            return "";
        }
        String trimmed = innerCommand.trim();
        String quotedInner = quoteSingleShellArg(trimmed);
        StringBuilder sb = new StringBuilder();
        sb.append("if [ \"$(id -u 2>/dev/null)\" = \"0\" ]; then ");
        boolean hasBranch = false;
        if (helperExecPath != null && !helperExecPath.trim().isEmpty()) {
            String quotedHelper = quoteSingleShellArg(helperExecPath.trim());
            sb.append("if [ -x ").append(quotedHelper).append(" ]; then ")
                    .append("exec ").append(quotedHelper).append(" sh -c ").append(quotedInner).append("; ");
            hasBranch = true;
        }
        sb.append(hasBranch ? "elif " : "if ")
                .append("su 2000 sh -c 'test \"$(id -u)\" = \"2000\"' >/dev/null 2>&1; then ")
                .append("exec su 2000 sh -c ").append(quotedInner).append("; ")
                .append("elif su 2000 -c 'test \"$(id -u)\" = \"2000\"' >/dev/null 2>&1; then ")
                .append("exec su 2000 -c ").append(quotedInner).append("; ")
                .append("elif su shell sh -c 'test \"$(id -u)\" = \"2000\"' >/dev/null 2>&1; then ")
                .append("exec su shell sh -c ").append(quotedInner).append("; ")
                .append("elif su shell -c 'test \"$(id -u)\" = \"2000\"' >/dev/null 2>&1; then ")
                .append("exec su shell -c ").append(quotedInner).append("; ")
                .append("fi; fi; ")
                .append("exec sh -c ").append(quotedInner);
        return sb.toString();
    }

    /**
     * Tạo lệnh chạy trực tiếp {@link ShellVirtualDisplayDaemon} trong luồng {@code shell:} riêng
     * của {@link LocalAdbClient} (giống cơ chế {@code scrcpy} và {@link ShellDisplayProbe}, không
     * dùng {@code &} để tránh {@code adbd} đóng PTY sớm gửi SIGHUP).
     */
    public static String buildLaunchCommand(
            String apkPath,
            int regionId,
            int width,
            int height,
            int dpi,
            String token,
            int parentPid) {
        return buildLaunchCommand(apkPath, null, regionId, width, height, dpi, token, parentPid);
    }

    public static String buildLaunchCommand(
            String apkPath,
            String helperExecPath,
            int regionId,
            int width,
            int height,
            int dpi,
            String token,
            int parentPid) {
        if (apkPath == null || apkPath.trim().isEmpty()) {
            return "";
        }
        if (regionId <= 0
                || width < MIN_DIMENSION || width > MAX_DIMENSION
                || height < MIN_DIMENSION || height > MAX_DIMENSION
                || dpi < MIN_DPI || dpi > MAX_DPI
                || token == null || token.trim().isEmpty()) {
            return "";
        }
        String safeToken = sanitizeToken(token);
        if (safeToken.isEmpty()) {
            return "";
        }
        String directCmd = "CLASSPATH=" + quoteSingleShellArg(apkPath.trim())
                + " app_process /system/bin " + ShellVirtualDisplayDaemon.class.getName()
                + " " + regionId
                + " " + width
                + " " + height
                + " " + dpi
                + " " + safeToken
                + " " + Math.max(0, parentPid)
                + " 2>&1";
        return wrapCommandForShellUid(directCmd, helperExecPath);
    }

    /**
     * Tạo lệnh khởi chạy một tiến trình {@link ShellVirtualDisplayDaemon} dùng chung cho nhiều
     * vùng ảo (chế độ {@code --multi}) để tránh nhân bản ART VM cho từng cửa sổ.
     */
    public static String buildMultiLaunchCommand(
            String apkPath,
            String helperExecPath,
            String token,
            int parentPid) {
        if (apkPath == null || apkPath.trim().isEmpty()
                || token == null || token.trim().isEmpty()) {
            return "";
        }
        String safeToken = sanitizeToken(token);
        if (safeToken.isEmpty()) {
            return "";
        }
        String directCmd = "CLASSPATH=" + quoteSingleShellArg(apkPath.trim())
                + " app_process /system/bin " + ShellVirtualDisplayDaemon.class.getName()
                + " " + MULTI_MODE_ARG
                + " " + safeToken
                + " " + Math.max(0, parentPid)
                + " 2>&1";
        return wrapCommandForShellUid(directCmd, helperExecPath);
    }

    public static String sanitizeToken(String token) {
        if (token == null) return "";
        StringBuilder sb = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if ((c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || c == '_' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) return false;
        return MessageDigest.isEqual(
                expected.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                actual.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static String formatReadyLine(
            String token,
            int daemonPort,
            int displayId,
            int groupId,
            int state,
            String combo,
            boolean independent,
            int pid) {
        String safeCombo = sanitizeValue(combo);
        return "READY"
                + " token=" + sanitizeToken(token)
                + " port=" + daemonPort
                + " displayId=" + displayId
                + " groupId=" + groupId
                + " state=" + state
                + " combo=" + safeCombo
                + " independent=" + independent
                + " pid=" + pid;
    }

    public static String formatFailLine(String token, String error) {
        return "FAIL token=" + sanitizeToken(token) + " error=" + sanitizeValue(error);
    }

    public static ReadyInfo findReadyLine(String multiLineOutput) {
        if (multiLineOutput == null || multiLineOutput.isEmpty()) {
            return null;
        }
        String[] lines = multiLineOutput.split("\\r?\\n");
        for (String line : lines) {
            ReadyInfo info = parseReadyLine(line);
            if (info != null) {
                return info;
            }
        }
        return null;
    }

    public static ReadyInfo parseReadyLine(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        boolean ok;
        if (trimmed.startsWith("READY ")) {
            ok = true;
        } else if (trimmed.startsWith("FAIL ")) {
            ok = false;
        } else {
            return null;
        }
        Map<String, String> kv = new LinkedHashMap<>();
        String[] parts = trimmed.split("\\s+");
        for (int i = 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0 && eq < parts[i].length() - 1) {
                kv.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
            }
        }
        return new ReadyInfo(
                ok,
                kv.get("token"),
                parseIntSafe(kv.get("port"), -1),
                parseIntSafe(kv.get("displayId"), -1),
                parseIntSafe(kv.get("groupId"), -1),
                parseIntSafe(kv.get("state"), -1),
                kv.get("combo"),
                "true".equalsIgnoreCase(kv.get("independent")),
                parseIntSafe(kv.get("pid"), -1),
                kv.get("error"));
    }

    /**
     * Đóng gói mặt phẳng ảnh {@code RGBA_8888} từ {@code ImageReader} thành mảng byte liền mạch
     * kích thước {@code width * height * 4}, tự động loại bỏ padding {@code rowStride}.
     */
    public static boolean packRgbaImage(
            ByteBuffer planeBuf,
            int width,
            int height,
            int pixelStride,
            int rowStride,
            byte[] outRgba) {
        if (planeBuf == null || outRgba == null) return false;
        if (width < MIN_DIMENSION || width > MAX_DIMENSION
                || height < MIN_DIMENSION || height > MAX_DIMENSION) {
            return false;
        }
        long expectedLong = (long) width * (long) height * 4L;
        if (expectedLong <= 0L || expectedLong > MAX_FRAME_BYTES || outRgba.length < expectedLong) {
            return false;
        }
        int rowBytes = width * 4;
        if (pixelStride < 4 || rowStride < rowBytes) {
            return false;
        }
        ByteBuffer dup = planeBuf.duplicate();
        int limit = dup.limit();
        int minRequired = (height - 1) * rowStride + (width - 1) * pixelStride + 4;
        if (limit < minRequired) {
            return false;
        }
        if (pixelStride == 4 && rowStride == rowBytes) {
            dup.position(0);
            dup.get(outRgba, 0, (int) expectedLong);
            return true;
        }
        if (pixelStride == 4) {
            for (int y = 0; y < height; y++) {
                dup.position(y * rowStride);
                dup.get(outRgba, y * rowBytes, rowBytes);
            }
            return true;
        }
        int outOffset = 0;
        for (int y = 0; y < height; y++) {
            int rowBase = y * rowStride;
            for (int x = 0; x < width; x++) {
                int p = rowBase + x * pixelStride;
                outRgba[outOffset++] = dup.get(p);
                outRgba[outOffset++] = dup.get(p + 1);
                outRgba[outOffset++] = dup.get(p + 2);
                outRgba[outOffset++] = dup.get(p + 3);
            }
        }
        return true;
    }

    private static String sanitizeValue(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "unknown";
        }
        String cleaned = raw.trim().replace('\r', '_').replace('\n', '_').replace(' ', '_');
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }

    private static int parseIntSafe(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
