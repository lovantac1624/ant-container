package top.niunaijun.blackbox.proxy;

public final class ProcessBootstrapPolicyHostTest {
    public static void main(String[] args) {
        ProcessBootstrapPolicy.enforceHostUid(12345, 12345);
        expectThrows(SecurityException.class,
                () -> ProcessBootstrapPolicy.enforceHostUid(2000, 12345));
        expectThrows(SecurityException.class,
                () -> ProcessBootstrapPolicy.enforceHostUid(0, 12345));
        ProcessBootstrapPolicy.validateConfig("com.global.antgameru", "ant:p0", 0);
        expectThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig(" ", "ant:p0", 0));
        expectThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig("ant", "", 0));
        expectThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig("ant", "ant:p0", -1));
        System.out.println("PASS: process bootstrap host UID and payload policy");
    }

    private static void expectThrows(Class<? extends Throwable> error, Runnable runnable) {
        try {
            runnable.run();
        } catch (Throwable caught) {
            if (error.isInstance(caught)) return;
            throw new AssertionError("Unexpected error " + caught);
        }
        throw new AssertionError("Expected " + error.getSimpleName());
    }
}
