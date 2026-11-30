package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackbox.BlackBoxCore;
import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * Keeps rented regions alive: if a region's virtual display is open but its
 * game has had no live activity for several minutes, the region is closed
 * and reopened through the same paths as the Web Control remote open/close.
 * Built for unattended rental phones, where a silently dead game otherwise
 * stays dead until someone reads a diagnostics log.
 *
 * <p>The judgement is deliberately conservative so a healthy region is
 * never restarted: a grace period after the display opens, a sustained-dead
 * window, an exemption while a Google sign-in UI is up in the region (the
 * game activity is legitimately finished then), no action during backup
 * suspend, and a hard cap of restarts per region per hour.
 */
final class RegionWatchdog {

    static final String PREFS = "region_watchdog";
    static final String KEY_ENABLED = "enabled";

    private static final long CHECK_INTERVAL_MS = 60_000L;
    private static final long OPEN_GRACE_MS = 150_000L;
    private static final long DEAD_SUSTAIN_MS = 180_000L;
    private static final long RESTART_WINDOW_MS = 60L * 60L * 1000L;
    private static final int MAX_RESTARTS_PER_WINDOW = 3;

    private static boolean installed;

    private static final class State {
        long firstSeenMs;
        long deadSinceMs;
        final ArrayDeque<Long> restartTimes = new ArrayDeque<>();
    }

    private static final ConcurrentHashMap<Integer, State> sStates = new ConcurrentHashMap<>();

    private RegionWatchdog() {
    }

    static boolean isEnabled(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    static synchronized void install(Context appContext) {
        if (installed) {
            return;
        }
        installed = true;
        Context appCtx = appContext.getApplicationContext();
        Thread thread = new Thread(() -> runLoop(appCtx), "RegionWatchdog");
        thread.setDaemon(true);
        thread.start();
    }

    private static void runLoop(Context appCtx) {
        while (true) {
            try {
                Thread.sleep(CHECK_INTERVAL_MS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                tick(appCtx);
            } catch (Throwable error) {
                // The watchdog must never die because of one bad check.
                LaunchDiagnostics.recordThrottled("region_watchdog_tick",
                        "Watchdog check failed: " + error.getClass().getSimpleName(), 300_000L);
            }
        }
    }

    private static void tick(Context appCtx) {
        if (!isEnabled(appCtx)) {
            sStates.clear();
            return;
        }
        if (DataBackupManager.areRegionsSuspended()) {
            return;
        }
        List<Integer> active = VirtualDisplayManager.getActiveRegionIds();
        sStates.keySet().retainAll(new HashSet<>(active));
        SharedPreferences regionPrefs = appCtx.getSharedPreferences(
                "regions_v1", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        for (int regionId : active) {
            State state = sStates.get(regionId);
            if (state == null) {
                state = new State();
                state.firstSeenMs = now;
                sStates.put(regionId, state);
                continue;
            }
            if (now - state.firstSeenMs < OPEN_GRACE_MS) {
                continue;
            }
            String pkg = RegionGame.get(regionPrefs, regionId);
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            boolean alive;
            try {
                alive = BlackBoxCore.isRunningApplication(pkg, regionId);
            } catch (Throwable error) {
                continue;
            }
            if (!alive && RegionMemoryOptimizer.isGoogleUiActive(regionId)) {
                alive = true; // A sign-in flow owns the region right now.
            }
            if (alive) {
                state.deadSinceMs = 0L;
                continue;
            }
            if (state.deadSinceMs == 0L) {
                state.deadSinceMs = now;
                LaunchDiagnostics.record("Watchdog: region=" + regionId
                        + " game not running; watching before restart");
                continue;
            }
            if (now - state.deadSinceMs < DEAD_SUSTAIN_MS) {
                continue;
            }
            while (!state.restartTimes.isEmpty()
                    && now - state.restartTimes.peekFirst() > RESTART_WINDOW_MS) {
                state.restartTimes.pollFirst();
            }
            if (state.restartTimes.size() >= MAX_RESTARTS_PER_WINDOW) {
                LaunchDiagnostics.recordThrottled("region_watchdog_gaveup_" + regionId,
                        "Watchdog: region=" + regionId + " already restarted "
                                + MAX_RESTARTS_PER_WINDOW + " times in an hour; leaving it",
                        600_000L);
                state.deadSinceMs = now;
                continue;
            }
            state.restartTimes.addLast(now);
            LaunchDiagnostics.record("Watchdog: restarting region=" + regionId
                    + " (game dead for over " + (DEAD_SUSTAIN_MS / 60_000L) + " minutes)");
            restartRegion(appCtx, regionId);
            state.firstSeenMs = System.currentTimeMillis();
            state.deadSinceMs = 0L;
        }
    }

    private static void restartRegion(Context appCtx, int regionId) {
        WebControlHostLink.closeRegion(appCtx, regionId);
        // The close is posted to the main thread; wait for the session to
        // actually go away before reopening, like an operator would.
        for (int i = 0; i < 20; i++) {
            if (!VirtualDisplayManager.hasSession(regionId)) {
                break;
            }
            try {
                Thread.sleep(3_000L);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (VirtualDisplayManager.hasSession(regionId)) {
            LaunchDiagnostics.record("Watchdog: region=" + regionId
                    + " did not close; reopen skipped");
            return;
        }
        try {
            Thread.sleep(2_000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return;
        }
        WebControlHostLink.openRegion(appCtx, regionId);
    }
}
