package top.niunaijun.blackbox.utils.compat;

/** Narrow workaround for denied VMOS cache writes in Activity.attach/display reads. */
public final class VCloudPropertyFailure {
    private VCloudPropertyFailure() { }

    public static boolean matches(int api, String host, String game, String key, Throwable error, StackTraceElement[] stack) {
        if (api != 33 || !"vn.antcontainer.experimental".equals(host)
                || !("com.global.antgameru".equals(game) || "com.google.android.gms".equals(game)
                    || "com.google.android.gsf".equals(game) || "com.google.android.gsf.login".equals(game))
                || !"pm.boot.disable_package_cache".equals(key)
                || error == null || error.getClass() != RuntimeException.class
                || !"failed to set system property (check logcat for reason)".equals(error.getMessage())) return false;
        boolean vendorRead = false;
        boolean activityAttach = false;
        boolean screenConfig = false;
        boolean displayMetrics = false;
        boolean vendorKeyStore = false;
        if (stack == null) return false;
        for (StackTraceElement frame : stack) {
            if ("android.provider.VCloudSettings$NameValueCache".equals(frame.getClassName())
                    && "getStringForUser".equals(frame.getMethodName())) vendorRead = true;
            if ("android.app.Activity".equals(frame.getClassName()) && "attach".equals(frame.getMethodName())) activityAttach = true;
            if ("android.provider.VCloudSettings".equals(frame.getClassName())
                    && "getScreenConfig".equals(frame.getMethodName())) screenConfig = true;
            if ("android.content.res.ResourcesImpl".equals(frame.getClassName())
                    && "getDisplayMetrics".equals(frame.getMethodName())) displayMetrics = true;
            if ("android.view.Display".equals(frame.getClassName())
                    && ("getRealMetrics".equals(frame.getMethodName())
                        || "getRealSize".equals(frame.getMethodName()))) displayMetrics = true;
            if ("android.view.WindowManagerImpl".equals(frame.getClassName())
                    && ("getCurrentBounds".equals(frame.getMethodName())
                        || "getMaximumBounds".equals(frame.getMethodName()))) displayMetrics = true;
            if (frame.getClassName().startsWith("com.android.pifix.")) vendorKeyStore = true;
        }
        return vendorRead && !vendorKeyStore && (activityAttach || (screenConfig && displayMetrics));
    }
}
