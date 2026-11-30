package top.niunaijun.blackbox.fake.service;

/**
 * Pure argument-inspection and routing helpers for {@link IActivityManagerProxy} and
 * {@link top.niunaijun.blackbox.proxy.record.ProxyBroadcastRecord}.
 *
 * <p>Kept free of Android runtime calls so index resolution across Android Q/R/S/T/U can be
 * verified with JVM unit tests.</p>
 */
public final class ActivityManagerHookPolicy {
    public static final String ACTION_EXPLICIT_BROADCAST = "vn.antcontainer.blackbox.EXPLICIT_BROADCAST";
    public static final String INTERNAL_EXTRA_PREFIX = "_B_|";
    private static final String IINTENT_RECEIVER_NAME = "android.content.IIntentReceiver";

    private ActivityManagerHookPolicy() {
    }

    /**
     * Finds the {@code IIntentReceiver finishedReceiver} parameter index in
     * {@code IActivityManager.sendIntentSender(...)}, which shifted by +1 starting on Android 11
     * when {@code IApplicationThread caller} was prepended.
     */
    public static int findSendIntentSenderFinishedReceiverIndex(Class<?>[] parameterTypes, Object[] args) {
        if (parameterTypes != null) {
            for (int i = 0; i < parameterTypes.length; i++) {
                if (parameterTypes[i] != null && IINTENT_RECEIVER_NAME.equals(parameterTypes[i].getName())) {
                    return i;
                }
            }
        }
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] != null && implementsInterface(args[i].getClass(), IINTENT_RECEIVER_NAME)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Finds the {@code String requiredPermission} parameter index in
     * {@code IActivityManager.sendIntentSender(...)}, immediately following
     * {@code finishedReceiver}.
     */
    public static int findSendIntentSenderPermissionIndex(Class<?>[] parameterTypes, Object[] args) {
        int finishedIdx = findSendIntentSenderFinishedReceiverIndex(parameterTypes, args);
        if (finishedIdx < 0) {
            return -1;
        }
        int permIdx = finishedIdx + 1;
        if (parameterTypes != null) {
            if (permIdx < parameterTypes.length && parameterTypes[permIdx] == String.class) {
                return permIdx;
            }
            return -1;
        }
        if (args != null && permIdx < args.length && (args[permIdx] == null || args[permIdx] instanceof String)) {
            return permIdx;
        }
        return -1;
    }

    /**
     * Finds the {@code int userId} parameter index in {@code getIntentSender},
     * {@code getIntentSenderWithFeature}, and {@code getIntentSenderWithSourceToken}.
     *
     * <p>Across all three signatures, the tail starting at {@code intentsIndex} is always:
     * {@code Intent[] intents (+0), String[] resolvedTypes (+1), int flags (+2), Bundle options (+3), int userId (+4)}
     * (optionally followed by {@code IBinder sourceToken (+5)}).</p>
     */
    public static int findGetIntentSenderUserIdIndex(int intentsIndex, Class<?>[] parameterTypes, Object[] args) {
        if (intentsIndex < 0 || args == null) {
            return -1;
        }
        int userIdIdx = intentsIndex + 4;
        if (userIdIdx >= args.length) {
            return -1;
        }
        if (parameterTypes != null) {
            if (userIdIdx >= parameterTypes.length) {
                return -1;
            }
            Class<?> paramType = parameterTypes[userIdIdx];
            if (paramType != int.class && paramType != Integer.class) {
                return -1;
            }
        }
        return args[userIdIdx] instanceof Integer ? userIdIdx : -1;
    }

    /**
     * Finds the {@code int userId} parameter index in {@code registerReceiver} and
     * {@code registerReceiverWithFeature}, immediately following {@code String requiredPermission}.
     */
    public static int findRegisterReceiverUserIdIndex(int permissionIndex, Class<?>[] parameterTypes, Object[] args) {
        if (permissionIndex < 0 || args == null) {
            return -1;
        }
        int userIdIdx = permissionIndex + 1;
        if (userIdIdx >= args.length) {
            return -1;
        }
        if (parameterTypes != null) {
            if (userIdIdx >= parameterTypes.length) {
                return -1;
            }
            Class<?> paramType = parameterTypes[userIdIdx];
            if (paramType != int.class && paramType != Integer.class) {
                return -1;
            }
        }
        return args[userIdIdx] instanceof Integer ? userIdIdx : -1;
    }

    /**
     * Returns whether an extra key from an outer PendingIntent shadow should be merged back into
     * the unwrapped target intent (preserving {@code fillInIntent} payloads while skipping
     * BlackBox's own wrapper keys).
     */
    public static boolean shouldMergeFillInExtraKey(String key) {
        return key != null && !key.startsWith(INTERNAL_EXTRA_PREFIX);
    }

    /**
     * Host-only receivers that handle real task window bounds or floating bubble callbacks and
     * must not be wrapped into virtual broadcast envelopes.
     */
    public static boolean isHostPrivateBroadcastComponent(String hostPkg, String componentPkg, String componentClass) {
        if (hostPkg == null || componentPkg == null || componentClass == null) {
            return false;
        }
        return hostPkg.equals(componentPkg)
                && ("vn.antcontainer.WindowBoundsReceiver".equals(componentClass)
                || "vn.antcontainer.FloatingBubbleReceiver".equals(componentClass));
    }

    /**
     * Host-internal action broadcasts (touch target switches, inline IME show/hide, VD trampoline
     * dispatch, minimize/autoclick controls) sent between {@code :pN} and {@code :main}.
     * Must bypass {@code ProxyBroadcastRecord} wrapping so the host process receives top-level extras.
     */
    public static boolean isHostInternalBroadcast(String hostPkg, String targetPkg, String action) {
        if (hostPkg == null || hostPkg.isEmpty() || targetPkg == null || action == null) {
            return false;
        }
        return hostPkg.equals(targetPkg) && action.startsWith("vn.antcontainer.action.");
    }

    /**
     * Signature/privileged permissions that Google services check client-side before invoking
     * system managers that BlackBox already proxies safely (e.g. {@code BackupManager} checking
     * {@code android.permission.BACKUP} before calling {@code IBackupManagerProxy}).
     */
    public static boolean isGoogleCompatGrantedPermission(String hostPkg, String guestPkg, String permission) {
        if (permission == null || guestPkg == null || guestPkg.isEmpty()) {
            return false;
        }
        if (hostPkg != null && hostPkg.equals(guestPkg)) {
            return false;
        }
        boolean isGoogle = "com.google.android.gms".equals(guestPkg)
                || "com.google.android.gsf".equals(guestPkg)
                || "com.google.android.gsf.login".equals(guestPkg)
                || "com.android.vending".equals(guestPkg);
        return isGoogle && "android.permission.BACKUP".equals(permission);
    }

    /**
     * Selects the action placed on the outer host broadcast shadow.
     *
     * <p>Explicit broadcasts (those targeting a specific manifest {@code BroadcastReceiver} class
     * via {@code ComponentName}) are routed through {@link #ACTION_EXPLICIT_BROADCAST} so
     * {@code BroadcastManager} always catches and dispatches them even when the receiver declared
     * no matching {@code <intent-filter>} or the sender left {@code action == null}.</p>
     */
    public static String resolveBroadcastShadowAction(String originalAction, boolean hasExplicitComponent) {
        if (hasExplicitComponent) {
            return ACTION_EXPLICIT_BROADCAST;
        }
        return originalAction;
    }

    /**
     * Returns whether a tracked host {@code ServiceConnection} targeting {@code targetPackage}
     * should be proactively unbound from the host {@code ActivityManager} before parking/stopping
     * regional Google services (preventing Android from respawning empty {@code ProxyService}
     * stub processes due to lingering {@code BIND_AUTO_CREATE} connections).
     */
    public static boolean shouldUnbindGoogleConnection(String targetPackage, boolean alreadyHostUnbound) {
        return !alreadyHostUnbound
                && top.niunaijun.blackbox.core.system.ProcessStartPolicy.isGoogleServicePackage(targetPackage);
    }

    /**
     * Pure throttle check for noisy regional Google bind diagnostics.
     */
    public static boolean shouldLogThrottled(java.util.Map<String, Long> lastLogByKey,
                                             String key, long nowMs, long windowMs) {
        if (lastLogByKey == null || key == null || key.isEmpty()) {
            return false;
        }
        Long prev = lastLogByKey.get(key);
        if (prev != null && (nowMs - prev) < windowMs) {
            return false;
        }
        if (lastLogByKey.size() >= 64 && !lastLogByKey.containsKey(key)) {
            lastLogByKey.clear();
        }
        lastLogByKey.put(key, nowMs);
        return true;
    }

    private static boolean implementsInterface(Class<?> clazz, String interfaceName) {
        Class<?> current = clazz;
        while (current != null) {
            for (Class<?> iface : current.getInterfaces()) {
                if (interfaceName.equals(iface.getName()) || implementsInterface(iface, interfaceName)) {
                    return true;
                }
            }
            current = current.getSuperclass();
        }
        return false;
    }
}
