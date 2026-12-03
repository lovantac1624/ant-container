package vn.antcontainer;

import android.content.SharedPreferences;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of Web Control sessions by region, shared by the dialog and the
 * auto-share hook so a region never gets two sessions at once.
 */
final class WebControlSessions {
    private static final Map<Integer, WebControlSession> SESSIONS = new ConcurrentHashMap<>();

    private WebControlSessions() {}

    static WebControlSession get(int regionId) {
        return SESSIONS.get(regionId);
    }

    static boolean isLive(int regionId) {
        WebControlSession session = SESSIONS.get(regionId);
        return session != null && !session.finished;
    }

    /** True only while a viewer is actually connected on this region. */
    static boolean isViewerActive(int regionId) {
        WebControlSession session = SESSIONS.get(regionId);
        return session != null && session.isViewerActive();
    }

    static void put(WebControlSession session) {
        SESSIONS.put(session.regionId, session);
    }

    /**
     * Resolves the standing room code for a region. The server is the source
     * of truth (its launcher prints the codes), so a server-assigned code is
     * fetched and stored over the local one; when the server cannot provide
     * one (older build, unreachable), the locally stored/generated code is
     * used so standing mode keeps working.
     */
    static String resolveRoomCode(WebControlSignaling signaling, SharedPreferences prefs,
                                  String publisherKey, int regionId, String regionName) {
        try {
            String serverCode = signaling.fetchRegionCode(publisherKey, regionId, regionName);
            if (serverCode != null) {
                prefs.edit().putString(WebControlDialog.CODE_PREFIX + regionId, serverCode).apply();
                return serverCode;
            }
        } catch (Exception ignored) {
            // Fall through to the local code.
        }
        return WebControlDialog.roomCodeFor(prefs, regionId, true);
    }
}
