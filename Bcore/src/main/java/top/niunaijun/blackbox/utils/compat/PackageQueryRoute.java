package top.niunaijun.blackbox.utils.compat;

/** The Android host must remain visible before and after a virtual process is configured. */
public final class PackageQueryRoute {
    private PackageQueryRoute() { }
    public static boolean useSystemPackageManager(String requested, String host, boolean virtualConfigured) {
        return !virtualConfigured || (host != null && host.equals(requested));
    }
}
