package top.niunaijun.blackbox.utils.compat;

/** Keep only known engine error labels, never an authenticator's arbitrary message. */
public final class AccountErrorStage {
    private AccountErrorStage() { }
    public static String of(String message) {
        if ("bind failure".equals(message)) return "bind-failed";
        if ("remote exception".equals(message)) return "remote-call";
        if ("disconnected".equals(message)) return "disconnected";
        if ("timeout".equals(message)) return "timeout";
        if ("null binding".equals(message)) return "null-binding";
        if ("binding died".equals(message)) return "binding-died";
        if ("invalid intent in bundle returned".equals(message)) return "invalid-ui-intent";
        return "authenticator-response";
    }
}
