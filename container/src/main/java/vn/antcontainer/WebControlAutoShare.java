package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * Keeps standing Web Control sharing always on: whenever a region's virtual
 * display is registered, a standing session starts automatically from the
 * saved server configuration (address + publisher key from the dialog).
 * Installed once from the main process; does nothing until the user has
 * configured Web Control in the dialog at least once.
 */
final class WebControlAutoShare {
    // A cached pool, not a single thread: start() ends in session.run(),
    // which blocks for the standing session's whole life. On one shared
    // thread the first live region would starve every later region's
    // start (and every sweep pass) until its session happened to end.
    // start() is fully guarded (STARTING + isLive), so concurrent starts
    // are safe and healthy regions cost one blocked thread each.
    private static final ExecutorService WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("WebControl", false);
    private static final Set<Integer> STARTING = ConcurrentHashMap.newKeySet();
    private static boolean installed;

    private WebControlAutoShare() {}

    static synchronized void install(Context appContext) {
        if (installed) return;
        installed = true;
        VirtualDisplayManager.addSessionListener(regionId ->
                WORKER.execute(() -> start(appContext, regionId)));
        // The registration listener alone misses displays that were restored
        // without a fresh registration (app update, process restart) and any
        // session that ended while its display stayed open. A slow sweep
        // over the currently open displays closes those gaps; start() is
        // fully guarded, so sweeping a healthy region is a no-op.
        ScheduledExecutorService sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "WebControlSweep");
            thread.setDaemon(true);
            return thread;
        });
        sweeper.scheduleWithFixedDelay(() -> {
            try {
                for (int regionId : VirtualDisplayManager.getActiveRegionIds()) {
                    WORKER.execute(() -> start(appContext, regionId));
                }
            } catch (Exception ignored) {
                // The next sweep retries.
            }
        }, 5, 60, TimeUnit.SECONDS);
    }

    /** Starts standing sharing for every currently open display right now
     * instead of waiting for the next sweep; the dialog calls this after the
     * configuration is saved. start() applies all the usual guards, so
     * regions already sharing are skipped. */
    static void shareAllOpen(Context appContext) {
        for (int regionId : VirtualDisplayManager.getActiveRegionIds()) {
            WORKER.execute(() -> start(appContext, regionId));
        }
    }

    private static void start(Context appContext, int regionId) {
        if (!STARTING.add(regionId)) return;
        try {
            SharedPreferences prefs =
                    appContext.getSharedPreferences(WebControlDialog.PREFS, Context.MODE_PRIVATE);
            // Auto-share is unconditional: standing sharing follows the saved
            // configuration, with no opt-out toggle.
            String address = prefs.getString(WebControlDialog.LAST_SERVER, "");
            String publisherKey = prefs.getString(WebControlDialog.PUBLISHER_KEY, "");
            if (address == null || address.trim().isEmpty()
                    || publisherKey == null || publisherKey.trim().isEmpty()) {
                return; // Web Control has not been configured yet.
            }
            if (WebControlSessions.isLive(regionId) || DataBackupManager.areRegionsSuspended()) return;
            VirtualDisplayManager.Session display = VirtualDisplayManager.getSession(regionId);
            if (display == null || !display.isValid()) return;
            WebControlSignaling signaling = new WebControlSignaling(address, WebControlDialog.hostId(prefs));
            WebControlSession session = new WebControlSession(appContext, display, signaling);
            String regionName = RegionSessionCoordinator.getRegionName(appContext, regionId, null);
            session.setRoomCode(WebControlSessions.resolveRoomCode(
                    signaling, prefs, publisherKey, regionId, regionName));
            WebControlSessions.put(session);
            LaunchDiagnostics.record("WebControl: auto-share standing on region=" + regionId);
            session.run(publisherKey);
        } catch (Exception error) {
            LaunchDiagnostics.record("WebControl: auto-share failed region=" + regionId
                    + ": " + error.getMessage());
        } finally {
            STARTING.remove(regionId);
        }
    }
}
