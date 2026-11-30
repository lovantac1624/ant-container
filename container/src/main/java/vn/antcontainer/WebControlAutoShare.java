package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.concurrent.ExecutorService;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * Keeps standing Web Control sharing always on: whenever a region's virtual
 * display is registered, a standing session starts automatically from the
 * saved server configuration (address + publisher key from the dialog).
 * Installed once from the main process; does nothing until the user has
 * configured Web Control in the dialog at least once.
 */
final class WebControlAutoShare {
    private static final ExecutorService WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("WebControl", true);
    private static boolean installed;

    private WebControlAutoShare() {}

    static synchronized void install(Context appContext) {
        if (installed) return;
        installed = true;
        VirtualDisplayManager.addSessionListener(regionId ->
                WORKER.execute(() -> start(appContext, regionId)));
    }

    private static void start(Context appContext, int regionId) {
        try {
            SharedPreferences prefs =
                    appContext.getSharedPreferences(WebControlDialog.PREFS, Context.MODE_PRIVATE);
            if (!prefs.getBoolean(WebControlDialog.AUTO_SHARE, true)) return;
            String address = prefs.getString(WebControlDialog.LAST_SERVER, "");
            String publisherKey = prefs.getString(WebControlDialog.PUBLISHER_KEY, "");
            if (address == null || address.trim().isEmpty()
                    || publisherKey == null || publisherKey.trim().isEmpty()) {
                return; // Web Control has not been configured yet.
            }
            if (WebControlSessions.isLive(regionId) || DataBackupManager.areRegionsSuspended()) return;
            VirtualDisplayManager.Session display = VirtualDisplayManager.getSession(regionId);
            if (display == null || !display.isValid()) return;
            WebControlSignaling signaling = new WebControlSignaling(address);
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
        }
    }
}
