import java.lang.reflect.Method;
import top.niunaijun.blackbox.utils.compat.UserRestrictionsCompat;

public class UserRestrictionsCompatTest {
    static int checks;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }
    public static class SystemUserManager {
        final int realUser;
        final Object managedPolicy = new Object();
        final SecurityException denial = new SecurityException("Policy service unavailable");
        boolean deny;
        SystemUserManager(int user) { realUser = user; }
        public Object getApplicationRestrictions(String pkg) {
            return getApplicationRestrictionsForUser(pkg, realUser);
        }
        public Object getApplicationRestrictionsForUser(String pkg, int user) {
            // Android rejects a non-system caller asking for another app/user's policy.
            if (!"vn.antcontainer.experimental".equals(pkg) || user != realUser) {
                throw new SecurityException("Other application/user");
            }
            if (deny) throw denial;
            return managedPolicy;
        }
        public Object unrelated(String pkg) { throw new AssertionError("Must not be called"); }
    }
    public static void main(String[] args) throws Throwable {
        Method modern = SystemUserManager.class.getMethod("getApplicationRestrictionsForUser", String.class, int.class);
        Method legacy = SystemUserManager.class.getMethod("getApplicationRestrictions", String.class);
        for (int realUser : new int[]{0, 10}) {
            SystemUserManager service = new SystemUserManager(realUser);
            Object[] request = {"com.google.android.gms", 1};
            try {
                service.getApplicationRestrictionsForUser((String) request[0], (Integer) request[1]);
                throw new AssertionError("Original guest query must fail");
            } catch (SecurityException expected) { check(true); }
            check(UserRestrictionsCompat.queryHost(service, modern, request,
                    "vn.antcontainer.experimental", realUser) == service.managedPolicy);
            check("com.google.android.gms".equals(request[0]) && request[1].equals(1));
            check(UserRestrictionsCompat.queryHost(service, legacy, new Object[]{"com.google.android.gms"},
                    "vn.antcontainer.experimental", realUser) == service.managedPolicy);
            service.deny = true;
            try {
                UserRestrictionsCompat.queryHost(service, modern, request, "vn.antcontainer.experimental", realUser);
                throw new AssertionError("Must preserve service denial");
            } catch (SecurityException expected) { check(expected == service.denial); }
        }
        try {
            UserRestrictionsCompat.queryHost(new SystemUserManager(0),
                    SystemUserManager.class.getMethod("unrelated", String.class),
                    new Object[]{"com.google.android.gms"}, "vn.antcontainer.experimental", 0);
            throw new AssertionError("Unrelated methods must not be routed");
        } catch (IllegalArgumentException expected) { check(true); }
        System.out.println("PASS: " + checks + " host user restriction checks");
    }
}
