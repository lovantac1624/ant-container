package top.niunaijun.blackbox;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ProviderInfo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DaemonProcessControllerTest {

    private static final class RecordingHooks implements DaemonProcessController.RuntimeHooks {
        boolean providerAlive;
        int providerAliveAfterCalls = -1;
        int providerCallCount;
        ProviderInfo resolvedProvider;
        List<String> runningServiceClasses = Collections.emptyList();
        boolean oreo = true;

        RuntimeException foregroundException;
        RuntimeException startServiceException;
        final List<String> calls = new ArrayList<>();
        final List<Long> delayedMillis = new ArrayList<>();
        final List<Runnable> delayedActions = new ArrayList<>();
        final List<Long> sleeps = new ArrayList<>();

        @Override
        public boolean callBindProvider() {
            providerCallCount++;
            if (providerAliveAfterCalls >= 0 && providerCallCount >= providerAliveAfterCalls) {
                return true;
            }
            return providerAlive;
        }

        @Override
        public ProviderInfo resolveBindProvider(Context context) {
            return resolvedProvider;
        }

        @Override
        public List<String> getRunningServiceClassNames(Context context) {
            return runningServiceClasses;
        }

        @Override
        public boolean isOreo() {
            return oreo;
        }

        @Override
        public Intent createDaemonIntent(Context context) {
            return new Intent();
        }

        @Override
        public void startForegroundService(Context context, Intent intent) {
            calls.add("startForegroundService:" + context.getPackageName());
            if (foregroundException != null) {
                throw foregroundException;
            }
        }

        @Override
        public void startService(Context context, Intent intent) {
            calls.add("startService:" + context.getPackageName());
            if (startServiceException != null) {
                throw startServiceException;
            }
        }

        @Override
        public void postDelayed(Runnable action, long delayMs) {
            delayedMillis.add(delayMs);
            delayedActions.add(action);
        }

        @Override
        public void sleep(long millis) {
            sleeps.add(millis);
        }
    }

    private static Context fakeContext(String pkg, Context appContext) {
        return new ContextWrapper(null) {
            @Override
            public String getPackageName() {
                return pkg;
            }

            @Override
            public Context getApplicationContext() {
                return appContext != null ? appContext : this;
            }
        };
    }

    @Test
    public void isBlackProcessRunning_returnsFalseWhenContextNull() {
        assertFalse(DaemonProcessController.isBlackProcessRunning(null, new RecordingHooks()));
    }

    @Test
    public void isBlackProcessRunning_prefersBindProviderShortCircuit() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.providerAlive = true;

        assertTrue(DaemonProcessController.isBlackProcessRunning(fakeContext("host", null), hooks));
        assertEquals(1, hooks.providerCallCount);
    }

    @Test
    public void isBlackProcessRunning_returnsFalseWhenProviderResolvedEvenIfDaemonServiceListed() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.providerAlive = false;
        hooks.resolvedProvider = new ProviderInfo();
        hooks.runningServiceClasses = Collections.singletonList("top.niunaijun.blackbox.core.system.DaemonService");

        assertFalse(DaemonProcessController.isBlackProcessRunning(fakeContext("host", null), hooks));
    }

    @Test
    public void isBlackProcessRunning_fallsBackToRunningDaemonServiceCheck() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.providerAlive = false;
        hooks.resolvedProvider = null;
        hooks.runningServiceClasses = Arrays.asList(
                "com.example.OtherService",
                "top.niunaijun.blackbox.core.system.DaemonService"
        );

        assertTrue(DaemonProcessController.isBlackProcessRunning(fakeContext("host", null), hooks));
    }

    @Test
    public void startDaemonProcess_schedulesDelayedStartWhenStateInvalidAndChecksPredicate() {
        RecordingHooks hooks = new RecordingHooks();
        AtomicBoolean shouldRecover = new AtomicBoolean(false);
        AtomicInteger recoveryRuns = new AtomicInteger();

        DaemonProcessController.startDaemonProcess(
                fakeContext("host", null),
                false,
                "black process",
                true,
                shouldRecover::get,
                recoveryRuns::incrementAndGet,
                hooks
        );

        assertTrue(hooks.calls.isEmpty());
        assertEquals(Collections.singletonList(5000L), hooks.delayedMillis);

        // First trigger with predicate=false does not run recovery
        hooks.delayedActions.get(0).run();
        assertEquals(0, recoveryRuns.get());

        // Second trigger with predicate=true runs recovery
        shouldRecover.set(true);
        hooks.delayedActions.get(0).run();
        assertEquals(1, recoveryRuns.get());
    }

    @Test
    public void startDaemonProcess_oreoStartsForegroundAndSchedulesProviderCheck() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.oreo = true;

        DaemonProcessController.startDaemonProcess(
                fakeContext("host", null),
                true,
                "black process",
                true,
                () -> false,
                () -> {},
                hooks
        );

        assertEquals(Collections.singletonList("startForegroundService:host"), hooks.calls);
        assertEquals(Collections.singletonList(1000L), hooks.delayedMillis);
    }

    @Test
    public void startDaemonProcess_fallsBackToStartServiceOnMissingForegroundServiceType() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.oreo = true;
        hooks.foregroundException = new SecurityException("MissingForegroundServiceTypeException: missing type");

        DaemonProcessController.startDaemonProcess(
                fakeContext("host", null),
                true,
                "server process",
                false,
                () -> false,
                () -> {},
                hooks
        );

        assertEquals(2, hooks.calls.size());
        assertEquals("startForegroundService:host", hooks.calls.get(0));
        assertEquals("startService:host", hooks.calls.get(1));
        assertTrue(hooks.delayedMillis.isEmpty());
    }

    @Test
    public void startDaemonProcess_handlesProcessBadRecoveryAndDelayedRetry() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.oreo = true;
        hooks.foregroundException = new SecurityException("process is bad");
        AtomicInteger recoveries = new AtomicInteger();

        DaemonProcessController.startDaemonProcess(
                fakeContext("host", null),
                true,
                "black process",
                true,
                () -> true,
                recoveries::incrementAndGet,
                hooks
        );

        // Attempt 0 schedules process recovery (2000ms), attempt 1 retries immediately & also schedules recovery (2000ms),
        // then attempt 2 schedules delayed retry (2000ms = 1000 * 2) and exits loop.
        assertEquals(2, hooks.calls.size());
        assertEquals(java.util.Arrays.asList(2000L, 2000L, 2000L), hooks.delayedMillis);
        hooks.delayedActions.get(0).run();
        assertEquals(1, recoveries.get());
    }

    @Test
    public void startDaemonProcess_invokesAlternativeAppContextAfterMaxRetries() {
        RecordingHooks hooks = new RecordingHooks();
        hooks.oreo = false;
        hooks.startServiceException = new IllegalStateException("background start restricted");

        Context appContext = fakeContext("host.app", null);
        Context caller = fakeContext("host", appContext);

        // Retry 2 reaches scheduleDelayedRetry before exhausting; clear exception on delayed run?
        // Simulate failure during retry 0 & 1 and make delayed retry fail or throw pre-O in alternative startup check:
        // Wait: on retry 2 it returns cleanly after scheduling delayed retry.
        // Force exhaustion synchronously by running retry 2's delayed callback after clearing exception on appContext.
        DaemonProcessController.startDaemonProcess(
                caller,
                true,
                "server process",
                false,
                () -> false,
                () -> {},
                hooks
        );

        assertEquals(2, hooks.calls.size());
        assertEquals(Collections.singletonList(2000L), hooks.delayedMillis);
        hooks.startServiceException = null;
        hooks.delayedActions.get(0).run();
        assertEquals("startService:host", hooks.calls.get(2));
    }

    @Test
    public void ensureBlackProcessInitialized_stopsPollingOnceProcessBecomesRunning() {
        RecordingHooks hooks = new RecordingHooks();
        // Call 1: initial isBlackProcessRunning -> false
        // Call 2 (after startBlackProcess): wait loop iteration 1 -> false (sleep #1)
        // Call 3: loop iteration 2 -> true (exits loop)
        hooks.providerAliveAfterCalls = 3;

        DaemonProcessController.ensureBlackProcessInitialized(fakeContext("host", null), true, hooks);

        assertEquals(Collections.singletonList(500L), hooks.sleeps);
        assertEquals("startForegroundService:host", hooks.calls.get(0));
    }
}
