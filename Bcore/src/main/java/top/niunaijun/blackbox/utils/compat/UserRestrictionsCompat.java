package top.niunaijun.blackbox.utils.compat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Read the Android host's application restrictions, using its real Android user. */
public final class UserRestrictionsCompat {
    private UserRestrictionsCompat() { }

    public static Object queryHost(Object service, Method method, Object[] args,
                                   String hostPackage, int hostUserId) throws Throwable {
        boolean forUser = "getApplicationRestrictionsForUser".equals(method.getName());
        if ((!forUser && !"getApplicationRestrictions".equals(method.getName()))
                || args == null || args.length != (forUser ? 2 : 1)
                || hostPackage == null || hostPackage.isEmpty() || hostUserId < 0) {
            throw new IllegalArgumentException("Unsupported application restrictions query");
        }
        Object[] hostArgs = args.clone();
        hostArgs[0] = hostPackage;
        if (forUser) hostArgs[1] = hostUserId;
        try {
            // Preserve Android's actual restrictions and errors; never fake an empty result.
            return method.invoke(service, hostArgs);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }
}
