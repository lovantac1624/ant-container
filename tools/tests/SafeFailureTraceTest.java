import top.niunaijun.blackbox.utils.compat.SafeFailureTrace;

public class SafeFailureTraceTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("Check " + (checks + 1)); checks++; }
    public static void main(String[] args) {
        Throwable cause = new IllegalStateException("user@example.com token=SECRET");
        Throwable error = new RuntimeException("private Bundle contents", cause);
        StackTraceElement[] frames = new StackTraceElement[30];
        for (int i = 0; i < frames.length; i++) frames[i] = new StackTraceElement("com.google.Service", "bind", "/private/secret.java", i);
        error.setStackTrace(frames); cause.setStackTrace(frames);
        String safe = SafeFailureTrace.format(error);
        check(safe.contains("errorType=java.lang.RuntimeException"));
        check(safe.contains("causedBy=java.lang.IllegalStateException"));
        check(safe.contains("at com.google.Service.bind:0"));
        check(safe.lines().filter(line -> line.startsWith("at ")).count() == 16);
        check(!safe.contains("user@example.com") && !safe.contains("SECRET"));
        check(!safe.contains("private Bundle") && !safe.contains("secret.java"));
        check(SafeFailureTrace.format(null).isEmpty());
        Throwable a = new RuntimeException(), b = new RuntimeException();
        a.initCause(b); b.initCause(a);
        check(SafeFailureTrace.format(a).lines().filter(line -> line.startsWith("causedBy=")).count() == 1);
        System.out.println("PASS: " + checks + " safe failure trace checks");
    }
}
