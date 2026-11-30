package top.niunaijun.blackbox.proxy;

import java.util.Locale;
import top.niunaijun.blackbox.utils.Slog;

import top.niunaijun.blackbox.BlackBoxCore;


public class ProxyManifest {
    public static final int FREE_COUNT = 50;

    public static boolean isProxy(String msg) {
        return getBindProvider().equals(msg) || msg.contains("proxy_content_provider_");
    }

    public static String getBindProvider() {
        return BlackBoxCore.getHostPkg() + ".blackbox.SystemCallProvider";
    }

    public static String getProxyAuthorities(int index) {
        return String.format(Locale.CHINA, "%s.proxy_content_provider_%d", BlackBoxCore.getHostPkg(), index);
    }

    public static String getProxyPendingActivity(int index) {
        return String.format(Locale.CHINA, "top.niunaijun.blackbox.proxy.ProxyPendingActivity$P%d", index);
    }

    public static String getProxyActivity(int index) {
        return String.format(Locale.CHINA, "top.niunaijun.blackbox.proxy.ProxyActivity$P%d", index);
    }

    public static String TransparentProxyActivity(int index) {
        return String.format(Locale.CHINA, "top.niunaijun.blackbox.proxy.TransparentProxyActivity$P%d", index);
    }

    public static String getProxyService(int index) {
        return String.format(Locale.CHINA, "top.niunaijun.blackbox.proxy.ProxyService$P%d", index);
    }

    public static String getProxyJobService(int index) {
        return String.format(Locale.CHINA, "top.niunaijun.blackbox.proxy.ProxyJobService$P%d", index);
    }

    public static String getProxyFileProvider() {
        return BlackBoxCore.getHostPkg() + ".blackbox.FileProvider";
    }

    public static String getProxyReceiver() {
        return BlackBoxCore.getHostPkg() + ".stub_receiver";
    }

    public static String getProcessName(int bPid) {
        return BlackBoxCore.getHostPkg() + ":p" + bPid;
    }

    public static boolean isProxyActivity(String className) {
        if (className == null) {
            return false;
        }
        return className.startsWith("top.niunaijun.blackbox.proxy.ProxyActivity$P")
                || className.startsWith("top.niunaijun.blackbox.proxy.TransparentProxyActivity$P");
    }

    public static boolean isProxyPendingActivity(String className) {
        return className != null
                && className.startsWith("top.niunaijun.blackbox.proxy.ProxyPendingActivity$P");
    }

    public static int parseProxyActivityBPid(String className) {
        if (!isProxyActivity(className)) {
            return -1;
        }
        int idx = className.lastIndexOf("$P");
        if (idx == -1) {
            return -1;
        }
        try {
            int parsed = Integer.parseInt(className.substring(idx + 2));
            return (parsed >= 0 && parsed < FREE_COUNT) ? parsed : -1;
        } catch (Throwable error) {
            Slog.d("ProxyManifest", "Unable to parse proxy activity VPID from " + className + ": " + error.getMessage());
            return -1;
        }
    }

    public static int getBPid(String className) {
        if (className == null) return 0;
        int idx = className.lastIndexOf("$P");
        if (idx != -1) {
            try {
                return Integer.parseInt(className.substring(idx + 2));
            } catch (Throwable error) {
                Slog.d("ProxyManifest", "Unable to parse VPID from " + className + ": " + error.getMessage());
            }
        }
        return 0;
    }
}
