package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

public class SchedulerHookPolicyTest {

    @Test
    public void sanitizesAlarmFlagsAndExactDowngradeArguments() {
        int rawFlags = 0x1 // FLAG_STANDALONE
                | 0x4 // FLAG_ALLOW_WHILE_IDLE
                | SchedulerHookPolicy.ALARM_FLAG_ALLOW_WHILE_IDLE_UNRESTRICTED
                | SchedulerHookPolicy.ALARM_FLAG_IDLE_UNTIL
                | SchedulerHookPolicy.ALARM_FLAG_PRIORITIZE;
        assertEquals(0x5, SchedulerHookPolicy.sanitizeAlarmFlags(rawFlags));

        Object[] rawArgs = new Object[]{
                "com.google.android.gms", // callingPackage
                2,                        // ELAPSED_REALTIME_WAKEUP
                10_000L,                  // triggerAtTime
                0L,                       // windowLength (exact)
                0L,                       // interval
                rawFlags,                 // flags
                new Object(),             // PendingIntent placeholder
                null,                     // listener
                "checkin",                // listenerTag
                null,                     // WorkSource
                null                      // AlarmClockInfo
        };

        Object[] direct = SchedulerHookPolicy.sanitizeAlarmSetArgs(rawArgs, "vn.antcontainer.experimental", false);
        assertNotSame(rawArgs, direct);
        assertEquals("vn.antcontainer.experimental", direct[0]);
        assertEquals(0L, direct[3]);
        assertEquals(0x5, direct[5]);

        Object[] downgraded = SchedulerHookPolicy.sanitizeAlarmSetArgs(rawArgs, "vn.antcontainer.experimental", true);
        assertEquals("vn.antcontainer.experimental", downgraded[0]);
        assertEquals(SchedulerHookPolicy.FALLBACK_INEXACT_WINDOW_MS, downgraded[3]);
        assertEquals(0, downgraded[5]);
        assertNull(SchedulerHookPolicy.sanitizeAlarmSetArgs(null, "vn.antcontainer.experimental", false));
    }

    @Test
    public void sanitizesPrivilegedJobFlagsAndFormatsRegionScopedKeys() {
        int rawJobFlags = SchedulerHookPolicy.JOB_FLAG_WILL_BE_FOREGROUND
                | SchedulerHookPolicy.JOB_FLAG_IMPORTANT_WHILE_FOREGROUND
                | SchedulerHookPolicy.JOB_FLAG_EXEMPT_FROM_APP_STANDBY
                | 0x10; // non-privileged bit
        assertEquals(0x10, SchedulerHookPolicy.sanitizeJobFlags(rawJobFlags));

        assertEquals(
                "u33_com.google.android.gms_42",
                SchedulerHookPolicy.formatJobRecordKey(33, "com.google.android.gms", 42));
        assertEquals(
                "u32_com.google.android.gms_42",
                SchedulerHookPolicy.formatJobRecordKey(32, "com.google.android.gms", 42));
        assertEquals(-1, SchedulerHookPolicy.findJobInfoArgIndex(new Object[]{"ns", 123, null}));
    }
}
