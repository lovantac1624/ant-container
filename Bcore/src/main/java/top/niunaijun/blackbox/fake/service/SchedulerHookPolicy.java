package top.niunaijun.blackbox.fake.service;

/**
 * Pure argument-sanitization helpers for {@link IAlarmManagerProxy}, {@link IJobServiceProxy},
 * and {@link top.niunaijun.blackbox.core.system.am.BJobManagerService}.
 *
 * <p>Kept independent of Android framework calls so Android 8–14 argument layouts and flag masks
 * can be verified with JVM unit tests.</p>
 */
public final class SchedulerHookPolicy {
    // android.app.AlarmManager hidden flags that require privileged/system permissions.
    public static final int ALARM_FLAG_ALLOW_WHILE_IDLE_UNRESTRICTED = 1 << 3;
    public static final int ALARM_FLAG_IDLE_UNTIL = 1 << 4;
    public static final int ALARM_FLAG_PRIORITIZE = 1 << 6;
    private static final int ALARM_PRIVILEGED_FLAGS =
            ALARM_FLAG_ALLOW_WHILE_IDLE_UNRESTRICTED
                    | ALARM_FLAG_IDLE_UNTIL
                    | ALARM_FLAG_PRIORITIZE;

    // android.app.job.JobInfo hidden flags that require privileged/system permissions.
    public static final int JOB_FLAG_WILL_BE_FOREGROUND = 1;
    public static final int JOB_FLAG_IMPORTANT_WHILE_FOREGROUND = 1 << 1;
    public static final int JOB_FLAG_EXEMPT_FROM_APP_STANDBY = 1 << 3;
    private static final int JOB_PRIVILEGED_FLAGS =
            JOB_FLAG_WILL_BE_FOREGROUND
                    | JOB_FLAG_IMPORTANT_WHILE_FOREGROUND
                    | JOB_FLAG_EXEMPT_FROM_APP_STANDBY;

    public static final long FALLBACK_INEXACT_WINDOW_MS = 1_000L;

    private SchedulerHookPolicy() {
    }

    public static int sanitizeAlarmFlags(int flags) {
        return flags & ~ALARM_PRIVILEGED_FLAGS;
    }

    public static int sanitizeJobFlags(int flags) {
        return flags & ~JOB_PRIVILEGED_FLAGS;
    }

    /**
     * Rewrites {@code IAlarmManager.set(...)} arguments so a non-system host package can schedule
     * alarms on behalf of virtualized guest apps without triggering package/WorkSource/privileged
     * flag {@code SecurityException}s.
     *
     * <p>Android 8–14 {@code IAlarmManager.set} layout:
     * {@code (String callingPackage [0], int type [1], long triggerAtTime [2], long windowLength [3],
     * long interval [4], int flags [5], PendingIntent op [6], IAlarmListener listener [7],
     * String listenerTag [8], WorkSource workSource [9], AlarmClockInfo alarmClock [10])}.</p>
     */
    public static Object[] sanitizeAlarmSetArgs(Object[] rawArgs, String hostPkg, boolean downgradeExact) {
        if (rawArgs == null) {
            return null;
        }
        Object[] args = rawArgs.clone();
        if (args.length > 0 && args[0] instanceof String && hostPkg != null && !hostPkg.isEmpty()) {
            args[0] = hostPkg;
        }
        if (args.length > 5 && args[5] instanceof Integer) {
            int flags = (Integer) args[5];
            args[5] = downgradeExact ? 0 : sanitizeAlarmFlags(flags);
        }
        if (downgradeExact && args.length > 3 && args[3] instanceof Long) {
            long windowLength = (Long) args[3];
            if (windowLength == 0L) {
                args[3] = FALLBACK_INEXACT_WINDOW_MS;
            }
        }
        // Clear android.os.WorkSource (requires UPDATE_DEVICE_STATS when attributing another UID)
        // and, on exact-downgrade fallback, clear AlarmClockInfo (exact alarm).
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg == null) {
                continue;
            }
            String className = arg.getClass().getName();
            if ("android.os.WorkSource".equals(className)) {
                args[i] = null;
            } else if (downgradeExact && "android.app.AlarmManager$AlarmClockInfo".equals(className)) {
                args[i] = null;
            }
        }
        return args;
    }

    public static int findJobInfoArgIndex(Object[] args) {
        if (args == null) {
            return -1;
        }
        for (int i = 0; i < args.length; i++) {
            if (args[i] != null && "android.app.job.JobInfo".equals(args[i].getClass().getName())) {
                return i;
            }
        }
        return -1;
    }

    public static String formatJobRecordKey(int userId, String processName, int jobId) {
        return "u" + userId + "_" + (processName != null ? processName : "") + "_" + jobId;
    }
}
