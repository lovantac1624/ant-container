package top.niunaijun.blackbox.utils.compat;

/** Regions are independent full users, without Android managed-profile semantics. */
public final class RegionUserType {
    private RegionUserType() { }

    public static Boolean query(int region, int hostUser, Object[] args) {
        if (region < 0 || args == null || args.length != 2
                || !(args[0] instanceof Integer)
                || (args[1] != null && !(args[1] instanceof String))) return null;
        int requested = (Integer) args[0];
        // USER_CURRENT is the current virtual region. Never expose outer users.
        // UserManager can derive its user from Process.myUid(), which belongs to
        // the host. Within a Google guest this also denotes the current region.
        if (requested != region && requested != -2
                && (hostUser < 0 || requested != hostUser)) return null;
        String type = region == 0 ? "android.os.usertype.full.SYSTEM"
                : "android.os.usertype.full.SECONDARY";
        return type.equals(args[1]);
    }
}
