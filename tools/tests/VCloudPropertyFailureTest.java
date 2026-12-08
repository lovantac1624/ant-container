import top.niunaijun.blackbox.utils.compat.VCloudPropertyFailure;

public final class VCloudPropertyFailureTest {
    private static int checks;
    private static void check(boolean value) { checks++; if (!value) throw new AssertionError("Check " + checks); }
    private static final String HOST = "vn.antcontainer.experimental";
    private static final String GAME = "com.global.antgameru";
    private static final String KEY = "pm.boot.disable_package_cache";
    private static final String MESSAGE = "failed to set system property (check logcat for reason)";
    private static StackTraceElement frame(String owner, String method) { return new StackTraceElement(owner, method, "Test.java", 1); }
    public static void main(String[] args) {
        StackTraceElement vendor = frame("android.provider.VCloudSettings$NameValueCache", "getStringForUser");
        StackTraceElement activity = frame("android.app.Activity", "attach");
        StackTraceElement[] stack = {frame("android.os.SystemProperties", "set"), vendor, activity};
        Throwable denied = new RuntimeException(MESSAGE);
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, stack));
        check(VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied, stack));
        check(VCloudPropertyFailure.matches(33, HOST, "com.google.android.gsf", KEY, denied, stack));
        check(VCloudPropertyFailure.matches(33, HOST, "com.google.android.gsf.login", KEY, denied, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, "another.property", denied, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", "another.property", denied, stack));
        check(!VCloudPropertyFailure.matches(34, HOST, GAME, KEY, denied, stack));
        check(!VCloudPropertyFailure.matches(33, "other.host", GAME, KEY, denied, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, "other.game", KEY, denied, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, null, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, new RuntimeException("another failure"), stack));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, new SecurityException(MESSAGE), stack));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, new StackTraceElement[]{vendor}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, new StackTraceElement[]{activity}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, new StackTraceElement[]{
            frame("android.provider.VCloudSettings$NameValueCache", "putStringForUser"), activity}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, new StackTraceElement[]{
            frame("android.provider.Settings$NameValueCache", "getStringForUser"), activity}));
        StackTraceElement screen = frame("android.provider.VCloudSettings", "getScreenConfig");
        StackTraceElement metrics = frame("android.content.res.ResourcesImpl", "getDisplayMetrics");
        StackTraceElement[] display = {vendor, screen, metrics};
        check(VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied, display));
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied, display));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", "other.key", denied, display));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied, new StackTraceElement[]{vendor, screen}));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied, new StackTraceElement[]{vendor, metrics}));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied,
                new StackTraceElement[]{vendor, screen, metrics, frame("com.android.pifix.FakeKeyStoreKeyPairGeneratorSpi", "generateKeyPair")}));
        check(!VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied, null));
        check(VCloudPropertyFailure.matches(33, HOST, "com.google.android.gms", KEY, denied,
                new StackTraceElement[]{vendor, screen, frame("android.view.Display", "getRealMetrics")}));
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, frame("android.view.Display", "getRealMetrics")}));
        StackTraceElement bounds = frame("android.view.WindowManagerImpl", "getCurrentBounds");
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, bounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, bounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, "other.key", denied,
                new StackTraceElement[]{vendor, screen, bounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, bounds,
                    frame("com.android.pifix.AndroidPatch", "spoofProvider")}));
        StackTraceElement maxBounds = frame("android.view.WindowManagerImpl", "getMaximumBounds");
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, maxBounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, maxBounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, "other.key", denied,
                new StackTraceElement[]{vendor, screen, maxBounds}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, maxBounds,
                    frame("com.android.pifix.AndroidPatch", "spoofProvider")}));
        StackTraceElement realSize = frame("android.view.Display", "getRealSize");
        check(VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, screen, realSize}));
        check(!VCloudPropertyFailure.matches(33, HOST, GAME, KEY, denied,
                new StackTraceElement[]{vendor, realSize}));
        // The global distribution (com.global.antgame) shares the same scope:
        // it must be covered on both the attach and the display-metrics paths,
        // and stay rejected for the wrong key or a pifix-tainted stack.
        String global = "com.global.antgame";
        check(VCloudPropertyFailure.matches(33, HOST, global, KEY, denied, stack));
        check(VCloudPropertyFailure.matches(33, HOST, global, KEY, denied, display));
        check(VCloudPropertyFailure.matches(33, HOST, global, KEY, denied,
                new StackTraceElement[]{vendor, screen, maxBounds}));
        check(VCloudPropertyFailure.matches(33, HOST, global, KEY, denied,
                new StackTraceElement[]{vendor, screen, realSize}));
        check(!VCloudPropertyFailure.matches(33, HOST, global, "another.property", denied, stack));
        check(!VCloudPropertyFailure.matches(33, HOST, global, KEY, denied,
                new StackTraceElement[]{vendor, screen, realSize,
                    frame("com.android.pifix.AndroidPatch", "spoofProvider")}));
        System.out.println("PASS: " + checks + " VMOS compatibility scope checks");
    }
}
