package top.niunaijun.blackbox.utils.compat;

import java.lang.reflect.Method;

/** Only connectivity reads and callback registration used by region-local Google services. */
public final class GoogleConnectivityCompat {
    private GoogleConnectivityCompat() { }

    public static boolean applies(String host, String guest) {
        return "vn.antcontainer.experimental".equals(host)
                && ("com.google.android.gms".equals(guest)
                || "com.google.android.gsf".equals(guest)
                || "com.google.android.gsf.login".equals(guest));
    }

    public static boolean handles(String name) {
        switch (name) {
            case "requestNetwork": case "listenForNetwork":
            case "pendingRequestForNetwork": case "pendingListenForNetwork":
            case "releaseNetworkRequest": case "releasePendingNetworkRequest":
            case "getActiveNetwork": case "getActiveNetworkInfo":
            case "getActiveNetworkForUid": case "getActiveNetworkInfoForUid":
            case "getAllNetworks": case "getAllNetworkInfo":
            case "getNetworkInfo": case "getNetworkInfoForUid": case "getNetworkForType":
            case "getNetworkCapabilities": case "getLinkProperties":
            case "getActiveLinkProperties": case "getLinkPropertiesForType":
            case "getRedactedNetworkCapabilitiesForPackage":
            case "getRedactedLinkPropertiesForPackage":
                return true;
            default: return false;
        }
    }

    public static Object[] hostArguments(Method method, Object[] args, String guest,
                                         String host, int appId, int virtualUid, int hostUid) {
        if (args == null) return null;
        Object[] result = args.clone();
        // In the supported Android connectivity methods, the first String is the caller
        // package; a following String is its attribution tag, which must stay untouched.
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (types[i] == String.class) {
                if (guest.equals(result[i])) result[i] = host;
                break;
            }
        }
        int uidIndex = -1;
        switch (method.getName()) {
            case "requestNetwork": case "getActiveNetworkForUid":
            case "getActiveNetworkInfoForUid": uidIndex = 0; break;
            case "getNetworkInfoForUid": case "getRedactedNetworkCapabilitiesForPackage":
            case "getRedactedLinkPropertiesForPackage": uidIndex = 1; break;
        }
        if (uidIndex >= 0 && uidIndex < result.length && result[uidIndex] instanceof Integer) {
            int uid = (Integer) result[uidIndex];
            if (uid >= 10000 && (uid == appId || uid == virtualUid)) result[uidIndex] = hostUid;
        }
        return result;
    }
}
