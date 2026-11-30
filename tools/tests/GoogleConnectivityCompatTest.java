import java.lang.reflect.Method;
import top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat;

public class GoogleConnectivityCompatTest {
    static int checks;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }
    public static class Connectivity {
        public void requestNetwork(int uid, Object caps, int type, Object messenger, int timeout,
                Object binder, int legacy, int flags, String pkg, String attribution) { }
        public void listenForNetwork(Object caps, Object messenger, Object binder, int flags,
                String pkg, String attribution) { }
        public void getNetworkCapabilities(Object network, String pkg, String attribution) { }
        public void getActiveNetworkForUid(int uid, boolean ignoreBlocked) { }
        public void getNetworkInfo(int type) { }
    }
    static Object[] route(Method method, Object[] args) {
        return GoogleConnectivityCompat.hostArguments(method, args, "com.google.android.gms",
                "vn.antcontainer.experimental", 10123, 110123, 10456);
    }
    public static void main(String[] args) throws Exception {
        check(GoogleConnectivityCompat.applies("vn.antcontainer.experimental", "com.google.android.gms"));
        check(GoogleConnectivityCompat.applies("vn.antcontainer.experimental", "com.google.android.gsf"));
        check(!GoogleConnectivityCompat.applies("other.host", "com.google.android.gms"));
        check(!GoogleConnectivityCompat.applies("vn.antcontainer.experimental", "com.global.antgameru"));
        check(!GoogleConnectivityCompat.applies("vn.antcontainer.experimental", null));
        check(GoogleConnectivityCompat.handles("listenForNetwork"));
        check(GoogleConnectivityCompat.handles("getActiveNetwork"));
        check(!GoogleConnectivityCompat.handles("setAirplaneMode"));
        Method request = Connectivity.class.getMethod("requestNetwork", int.class, Object.class,
                int.class, Object.class, int.class, Object.class, int.class, int.class, String.class, String.class);
        Object caps = new Object(), callback = new Object(), binder = new Object();
        Object[] original = {10123, caps, 2, callback, 30000, binder, -1, 1, "com.google.android.gms", "feature"};
        Object[] mapped = route(request, original);
        check(mapped != original && mapped[0].equals(10456));
        check(mapped[8].equals("vn.antcontainer.experimental") && mapped[9].equals("feature"));
        check(mapped[1] == caps && mapped[3] == callback && mapped[5] == binder);
        check(mapped[2].equals(2) && mapped[4].equals(30000) && mapped[6].equals(-1) && mapped[7].equals(1));
        check(original[0].equals(10123) && original[8].equals("com.google.android.gms"));
        for (int uid : new int[]{-1, 1000, 20345}) {
            original[0] = uid;
            check(route(request, original)[0].equals(uid));
        }
        original[0] = 110123;
        check(route(request, original)[0].equals(10456));
        Method listen = Connectivity.class.getMethod("listenForNetwork", Object.class, Object.class,
                Object.class, int.class, String.class, String.class);
        mapped = route(listen, new Object[]{caps, callback, binder, 3, "com.google.android.gms", "com.google.android.gms"});
        check(mapped[4].equals("vn.antcontainer.experimental"));
        check(mapped[5].equals("com.google.android.gms"));
        mapped = route(listen, new Object[]{caps, callback, binder, 3, "different.caller", null});
        check(mapped[4].equals("different.caller") && mapped[5] == null);
        Method info = Connectivity.class.getMethod("getNetworkInfo", int.class);
        check(route(info, new Object[]{10123})[0].equals(10123));
        Method active = Connectivity.class.getMethod("getActiveNetworkForUid", int.class, boolean.class);
        mapped = route(active, new Object[]{110123, false});
        check(mapped[0].equals(10456) && mapped[1].equals(false));
        check(route(active, null) == null);
        System.out.println("PASS: " + checks + " Google connectivity routing checks");
    }
}
