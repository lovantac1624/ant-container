import top.niunaijun.blackbox.utils.compat.PackageQueryRoute;

public class PackageQueryRouteTest {
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    public static void main(String[] args) {
        String host = "vn.antcontainer.experimental";
        // Android's own host metadata lookup must survive without any virtual user/config.
        check(PackageQueryRoute.useSystemPackageManager(host, host, false));
        check(PackageQueryRoute.useSystemPackageManager(host, host, true));
        check(PackageQueryRoute.useSystemPackageManager("com.google.android.gms", host, false));
        check(PackageQueryRoute.useSystemPackageManager("android", host, false));
        // After configuration, guests must still use the region's package data.
        check(!PackageQueryRoute.useSystemPackageManager("com.global.antgameru", host, true));
        check(!PackageQueryRoute.useSystemPackageManager("com.google.android.gms", host, true));
        check(!PackageQueryRoute.useSystemPackageManager("vn.antcontainer.experimental.other", host, true));
        check(!PackageQueryRoute.useSystemPackageManager(null, host, true));
        System.out.println("PASS: " + checks + " host package routing checks");
    }
}
