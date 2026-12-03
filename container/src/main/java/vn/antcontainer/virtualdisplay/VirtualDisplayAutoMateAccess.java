package vn.antcontainer.virtualdisplay;

import android.view.TextureView;

/**
 * Package-private bridge exposing Virtual Display capture textures, touch bridges,
 * window visibility state, and AutoMate offscreen capture toggles to {@code vn.antcontainer.automate}.
 */
public final class VirtualDisplayAutoMateAccess {

    private VirtualDisplayAutoMateAccess() {
    }

    public static TextureView getCaptureTexture(int regionId) {
        if (regionId <= 0) {
            return null;
        }
        VirtualDisplayManager.Session session = VirtualDisplayManager.getSession(regionId);
        RegionFullscreenActivity full = RegionFullscreenActivity.getActiveWindow(regionId);
        if (full != null && (session == null || full.getDisplaySession() == session)) {
            return full.getCaptureTexture();
        }
        VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(regionId);
        if (win != null && (session == null || win.getDisplayId() == session.displayId)) {
            return win.getCaptureTexture();
        }
        return null;
    }

    public static VirtualDisplayTouchBridge.Client getTouchBridge(int regionId) {
        if (regionId <= 0) {
            return null;
        }
        VirtualDisplayManager.Session session = VirtualDisplayManager.getSession(regionId);
        RegionFullscreenActivity full = RegionFullscreenActivity.getActiveWindow(regionId);
        if (full != null && (session == null || full.getDisplaySession() == session)) {
            return full.getTouchBridgeClient();
        }
        VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(regionId);
        if (win != null && (session == null || win.getDisplayId() == session.displayId)) {
            return win.getTouchBridge();
        }
        return null;
    }

    public static boolean isWindowMinimized(int regionId) {
        if (regionId <= 0) {
            return true;
        }
        if (RegionFullscreenActivity.isRunning(regionId)) {
            return false;
        }
        VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(regionId);
        return win == null || win.isMinimized();
    }

    public static int getPreferredActiveRegionId() {
        VirtualDisplayOverlayWindow top = VirtualDisplayOverlayWindow.getTopActiveWindow();
        if (top != null && top.getRegionId() > 0 && VirtualDisplayManager.hasSession(top.getRegionId())) {
            return top.getRegionId();
        }
        for (Integer id : VirtualDisplayManager.getActiveRegionIds()) {
            if (id != null && id > 0) {
                if (RegionFullscreenActivity.isRunning(id)) {
                    return id;
                }
            }
        }
        for (Integer id : VirtualDisplayManager.getActiveRegionIds()) {
            if (id != null && id > 0) {
                return id;
            }
        }
        return -1;
    }

    public static void setAutoMateCaptureRequired(VirtualDisplayManager.Session session, boolean required) {
        if (session != null && session.shellClient != null) {
            session.shellClient.setAutoMateCaptureRequired(required);
        }
    }
}
