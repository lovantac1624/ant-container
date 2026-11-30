package vn.antcontainer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps code locations and exception classes only, never account or exception messages. */
final class AuthenticatorTrace {
    private static final Pattern PREFIX = Pattern.compile(
            "^[WE]/AccountAuthenticator\\(\\s*([0-9]+)\\):\\s?(.*)$");
    private static final Pattern WARN_PREFIX = Pattern.compile(
            "^[IWE]/[^()\\r\\n]+\\(\\s*([0-9]+)\\):\\s?(.*)$");
    private static final String SYMBOL = "[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+";
    private static final Pattern EXCEPTION = Pattern.compile(
            "^(?:(Caused by: |Suppressed: ))?(" + SYMBOL + ")(?::.*)?$");
    private static final Pattern FRAME = Pattern.compile("^at (" + SYMBOL + ")\\((.*)\\)$");
    private static final Pattern LINE = Pattern.compile(":([0-9]+)\\)?$");
    private static final Pattern INLINE_EXCEPTION = Pattern.compile(
            "\\b((?:java|javax|android)\\.[A-Za-z0-9_.$]*(?:Exception|Error))(?=[:\\s]|$)");
    private static final Pattern STATUS = Pattern.compile(
            "(?<![A-Za-z0-9_])(?:NO_CONNECTION|NETWORK_ERROR|SERVICE_UNAVAILABLE|INTERNAL_ERROR|"
            + "SERVICE_INVALID|DEVELOPER_ERROR|BadAuthentication|NetworkError|ServiceUnavailable|"
            + "NeedsBrowser|DeviceManagementRequired|AUTHENTICATION_FAILED)(?![A-Za-z0-9_])");

    static final String EMPTY_AUTHENTICATOR = "No AccountAuthenticator exception trace visible.\n";
    static final String EMPTY_GOOGLE_UI = "No Google UI exception trace visible.\n";

    static String sanitize(String raw) {
        return sanitize(raw, PREFIX, EMPTY_AUTHENTICATOR);
    }
    static String sanitizeWarnings(String raw) {
        return sanitize(raw, WARN_PREFIX, EMPTY_GOOGLE_UI);
    }
    private static String sanitize(String raw, Pattern linePrefix, String empty) {
        java.util.ArrayDeque<String> kept = new java.util.ArrayDeque<>();
        java.util.Map<String, Integer> framesPerPid = new java.util.HashMap<>();
        java.util.Set<String> statuses = new java.util.LinkedHashSet<>();
        boolean warnings = linePrefix == WARN_PREFIX;
        for (String line : raw.split("\\r?\\n")) {
            Matcher prefix = linePrefix.matcher(line);
            if (!prefix.matches()) continue;
            String lower = line.toLowerCase(java.util.Locale.ROOT);
            if (warnings && (lower.contains("assetpack") || lower.contains("playcore"))) {
                continue;
            }
            String value = prefix.group(2).trim();
            String pid = prefix.group(1);
            if (warnings && !lower.contains("google") && !lower.contains("gms")
                    && !lower.contains("account") && !lower.contains("vcloudsettings")
                    && !lower.contains("signin") && !lower.contains("auth")
                    && !lower.contains("checkin") && !lower.contains("frp")
                    && !lower.contains("cronet") && !lower.contains("chimera")
                    && !lower.contains("system.err") && !lower.contains("androidruntime")
                    && !INLINE_EXCEPTION.matcher(value).find()) {
                continue;
            }
            if (warnings) {
                Matcher status = STATUS.matcher(value);
                while (status.find()) statuses.add("pid=" + pid + " status=" + status.group());
            }
            Matcher error = EXCEPTION.matcher(value);
            Matcher inlineError = INLINE_EXCEPTION.matcher(value);
            Matcher frame = FRAME.matcher(value);
            String safe = null;
            if ("addAccount(com.google)".equals(value)) {
                safe = "addAccount(com.google)";
            } else if (error.matches() && (error.group(2).endsWith("Exception")
                    || error.group(2).endsWith("Error") || error.group(2).endsWith("Throwable"))) {
                safe = (error.group(1) == null ? "exception=" : error.group(1)) + error.group(2);
                framesPerPid.put(pid, 0);
            } else if (warnings && inlineError.find()) {
                safe = "exception=" + inlineError.group(1);
                framesPerPid.put(pid, 0);
            } else if (frame.matches() && (!warnings || framesPerPid.getOrDefault(pid, 8) < 8)) {
                Matcher number = LINE.matcher(frame.group(2));
                safe = "at " + frame.group(1) + (number.find() ? ":" + number.group(1) : "");
                if (warnings) framesPerPid.put(pid, framesPerPid.get(pid) + 1);
            }
            if (safe != null) {
                kept.addLast("pid=" + pid + " " + safe + "\n");
                if (kept.size() > 160) kept.removeFirst();
            }
        }
        StringBuilder out = new StringBuilder();
        for (String status : statuses) out.append(status).append('\n');
        for (String location : kept) out.append(location);
        return out.length() == 0 ? empty : out.toString();
    }
}
