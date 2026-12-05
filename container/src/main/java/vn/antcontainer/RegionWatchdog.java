package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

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
 * game activity is legitimately finished then), an exemption for the
 * region the operator is actively using on the phone itself, no action
 * during backup suspend, and a hard cap of restarts per region per hour.
 *
 * <p>Restarts are state-machine driven, never blocking: the watchdog
 * issues the close, then a pending-reopen entry tracks the region across
 * ticks (waiting for the close to land, issuing the open, waiting for the
 * session to appear). A reopen deferred by a backup is retried until it
 * lands instead of being silently dropped, and the restart budget is
 * charged when the close is issued — the disruptive act — from a history
 * map that survives the region's own close/reopen cycle.
 */
final class RegionWatchdog {
    // Last tick's raw signal values, for the flag log line.
    private static boolean sLastProcAlive;
    private static boolean sLastTaskAlive;

    static final String PREFS = "region_watchdog";
    static final String KEY_ENABLED = "enabled";

    private static final long CHECK_INTERVAL_MS = 60_000L;
    private static final long OPEN_GRACE_MS = 150_000L;
    private static final long DEAD_SUSTAIN_MS = 180_000L;
    private static final long RESTART_WINDOW_MS = 60L * 60L * 1000L;
    private static final int MAX_RESTARTS_PER_WINDOW = 3;
    private static final long CLOSE_WAIT_GIVE_UP_MS = 90_000L;
    private static final long REOPEN_GIVE_UP_MS = 5L * 60_000L;
    private static final long REOPEN_RETRY_MS = 30_000L;

    private static boolean installed;

    private static final class State {
        long firstSeenMs;
        long deadSinceMs;
    }

    private static final class PendingReopen {
        final long sinceMs;
        boolean openIssued;
        long lastOpenAttemptMs;

        PendingReopen(long sinceMs) {
            this.sinceMs = sinceMs;
        }
    }

    private static final ConcurrentHashMap<Integer, State> sStates = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, ArrayDeque<Long>> sRestartHistory =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, PendingReopen> sPendingReopen =
            new ConcurrentHashMap<>();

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
            sPendingReopen.clear();
            return;
        }
        if (DataBackupManager.areRegionsSuspended()) {
            return;
        }
        // Monotonic clock for all watchdog state: a wall-clock jump
        // (NTP sync, the user changing the time) must not compress
        // or stretch the grace/sustain windows. The state is
        // in-memory only, and the game-activity signal it is
        // compared against already runs on uptimeMillis.
        long now = SystemClock.uptimeMillis();
        processPendingReopens(appCtx, now);
        List<Integer> active = VirtualDisplayManager.getActiveRegionIds();
        sStates.keySet().retainAll(new HashSet<>(active));
        SharedPreferences regionPrefs = appCtx.getSharedPreferences(
                "regions_v1", Context.MODE_PRIVATE);
        int phoneActiveRegion = -1;
        try {
            phoneActiveRegion = FloatingBubbleManager.getActiveRegion();
        } catch (Throwable ignored) {
        }
        for (int regionId : active) {
            if (sPendingReopen.containsKey(regionId)) {
                continue;
            }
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
            // Liveness is judged from three independent signals; ANY one
            // saying "alive" wins, because a false restart destroys a
            // paying user's session while a missed restart only delays
            // recovery of a region nobody can use anyway.
            //  1. The game's main PROCESS exists in the region (the same
            //     BActivityManager query reconcileRunningWindows uses).
            //     This is the primary signal: field logs proved the
            //     task-stack scan below returns false for this game even
            //     after it was fixed to match activities by package -
            //     its tasks simply are not visible in that map.
            //  2. The task-stack scan (kept for engines where it works).
            //  3. A game-activity event within the grace+sustain window.
            boolean procAlive = false;
            try {
                top.niunaijun.blackbox.entity.am.RunningAppProcessInfo info =
                        BlackBoxCore.getBActivityManager()
                                .getRunningAppProcesses(pkg, regionId);
                if (info != null && info.mAppProcessInfoList != null) {
                    for (android.app.ActivityManager.RunningAppProcessInfo p
                            : info.mAppProcessInfoList) {
                        if (p != null && pkg.equals(p.processName)) {
                            procAlive = true;
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Query unavailable: fall through to the other signals.
            }
            sLastProcAlive = procAlive;
            boolean taskAlive;
            try {
                taskAlive = BlackBoxCore.isRunningApplication(pkg, regionId);
            } catch (Throwable error) {
                continue;
            }
            sLastTaskAlive = taskAlive;
            boolean alive = procAlive || taskAlive;
            if (!alive) {
                long lastActivity = RegionMemoryOptimizer.lastGameActivityMs(regionId);
                if (lastActivity > 0L && SystemClock.uptimeMillis() - lastActivity
                        < DEAD_SUSTAIN_MS + OPEN_GRACE_MS) {
                    alive = true;
                }
            }
            if (!alive && RegionMemoryOptimizer.isGoogleUiActive(regionId)) {
                alive = true; // A sign-in flow owns the region right now.
            }
            if (!alive && regionId == phoneActiveRegion) {
                // The operator is using this very window on the phone —
                // whatever is on its screen (game exited to the VD home,
                // a handoff to another app) is in active use, not a crash.
                // Log it (throttled): a launch that silently never started
                // the game otherwise leaves no trace at all while this
                // exemption keeps the watchdog out (field case 2026-12-05,
                // region 29 stayed black for hours under this exemption).
                LaunchDiagnostics.recordThrottled(
                        "region_watchdog_phone_exempt_" + regionId,
                        "Watchdog: region=" + regionId
                                + " game not running but the operator is using this window"
                                + " on the phone; not restarting",
                        600_000L);
                alive = true;
            }
            if (alive) {
                state.deadSinceMs = 0L;
                continue;
            }
            if (state.deadSinceMs == 0L) {
                state.deadSinceMs = now;
                long lastAct = RegionMemoryOptimizer.lastGameActivityMs(regionId);
                long ageSec = lastAct > 0L
                        ? (SystemClock.uptimeMillis() - lastAct) / 1000L : -1L;
                LaunchDiagnostics.record("Watchdog: region=" + regionId
                        + " game not running; watching before restart"
                        + " (procAlive=" + sLastProcAlive
                        + "; taskAlive=" + sLastTaskAlive
                        + "; lastGameActivityAgeSec=" + ageSec + ")");
                continue;
            }
            if (now - state.deadSinceMs < DEAD_SUSTAIN_MS) {
                continue;
            }
            ArrayDeque<Long> history = sRestartHistory.computeIfAbsent(
                    regionId, k -> new ArrayDeque<>());
            synchronized (history) {
                while (!history.isEmpty() && now - history.peekFirst() > RESTART_WINDOW_MS) {
                    history.pollFirst();
                }
                if (history.size() >= MAX_RESTARTS_PER_WINDOW) {
                    LaunchDiagnostics.recordThrottled("region_watchdog_gaveup_" + regionId,
                            "Watchdog: region=" + regionId + " already restarted "
                                    + MAX_RESTARTS_PER_WINDOW + " times in an hour; leaving it",
                            600_000L);
                    state.deadSinceMs = now;
                    continue;
                }
                history.addLast(now);
            }
            LaunchDiagnostics.record("Watchdog: restarting region=" + regionId
                    + " (game dead for over " + (DEAD_SUSTAIN_MS / 60_000L) + " minutes)");
            WebControlHostLink.closeRegion(appCtx, regionId);
            sPendingReopen.put(regionId, new PendingReopen(now));
            sStates.remove(regionId);
        }
        // Restart history for regions that no longer exist at all is
        // dropped once every entry has aged out of the window.
        sRestartHistory.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                while (!entry.getValue().isEmpty()
                        && now - entry.getValue().peekFirst() > RESTART_WINDOW_MS) {
                    entry.getValue().pollFirst();
                }
                return entry.getValue().isEmpty()
                        && !VirtualDisplayManager.hasSession(entry.getKey());
            }
        });
    }

    private static void processPendingReopens(Context appCtx, long now) {
        if (sPendingReopen.isEmpty()) {
            return;
        }
        boolean backupBusy = DataBackupManager.isBackupOperationActive();
        for (java.util.Map.Entry<Integer, PendingReopen> entry
                : sPendingReopen.entrySet()) {
            int regionId = entry.getKey();
            PendingReopen pending = entry.getValue();
            boolean hasSession = VirtualDisplayManager.hasSession(regionId);
            if (!pending.openIssued) {
                if (hasSession) {
                    if (now - pending.sinceMs > CLOSE_WAIT_GIVE_UP_MS) {
                        LaunchDiagnostics.record("Watchdog: region=" + regionId
                                + " did not close; reopen abandoned");
                        sPendingReopen.remove(regionId);
                    }
                    continue; // Still closing.
                }
                if (backupBusy) {
                    continue; // The open would be refused while suspended.
                }
                WebControlHostLink.openRegion(appCtx, regionId);
                pending.openIssued = true;
                pending.lastOpenAttemptMs = now;
                continue;
            }
            if (hasSession) {
                // Reopen landed: fresh grace period for the new session.
                State state = new State();
                state.firstSeenMs = now;
                sStates.put(regionId, state);
                sPendingReopen.remove(regionId);
                LaunchDiagnostics.record("Watchdog: region=" + regionId + " reopened");
                continue;
            }
            if (now - pending.sinceMs > REOPEN_GIVE_UP_MS) {
                LaunchDiagnostics.record("Watchdog: region=" + regionId
                        + " reopen never landed; giving up until it is opened again");
                sPendingReopen.remove(regionId);
                continue;
            }
            if (!backupBusy && now - pending.lastOpenAttemptMs > REOPEN_RETRY_MS) {
                WebControlHostLink.openRegion(appCtx, regionId);
                pending.lastOpenAttemptMs = now;
            }
        }
    }
}
