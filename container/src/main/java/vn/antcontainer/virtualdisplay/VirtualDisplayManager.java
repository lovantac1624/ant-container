package vn.antcontainer.virtualdisplay;

import android.app.ActivityOptions;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Bundle;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import vn.antcontainer.LaunchDiagnostics;

/**
 * Quản lý các màn hình ảo (VirtualDisplay) độc lập cho từng Vùng (Region).
 * 
 * Ưu điểm vượt trội của VirtualDisplay:
 * 1. Chạy ngầm 100%: Hoạt động như một màn hình vật lý riêng biệt, game luôn ở trạng thái RESUMED.
 * 2. Không bị Samsung One UI chặn thu nhỏ/đổi kích thước hay InvocationTargetException.
 * 3. Hỗ trợ Auto-Click ngầm qua ADB (input -d <displayId> tap ...) kể cả khi thu nhỏ ẩn hoàn toàn.
 */
public final class VirtualDisplayManager {
    private static final String TAG = "VirtualDisplayManager";

    /** Notified after a region's virtual-display session is registered. */
    public interface SessionListener {
        void onSessionRegistered(int regionId);
    }

    private static final java.util.List<SessionListener> sSessionListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addSessionListener(SessionListener listener) {
        if (listener != null) sSessionListeners.add(listener);
    }

    private static void notifySessionRegistered(int regionId) {
        for (SessionListener listener : sSessionListeners) {
            try {
                listener.onSessionRegistered(regionId);
            } catch (Throwable ignored) {
                // A listener must never break display creation.
            }
        }
    }

    public static class Session {
        public final int regionId;
        public final int displayId;
        public final int displayGroupId;
        public final boolean independentScreenOff;
        public final int width;
        public final int height;
        public final int dpi;
        public final VirtualDisplay virtualDisplay;
        public final ShellVirtualDisplayClient shellClient;
        public volatile Surface surface;
        private volatile boolean released = false;

        public Session(int regionId, int displayId, int width, int height, int dpi,
                       VirtualDisplay virtualDisplay, Surface surface) {
            this.regionId = regionId;
            this.displayId = displayId;
            this.displayGroupId = 0;
            this.independentScreenOff = false;
            this.width = width;
            this.height = height;
            this.dpi = dpi;
            this.virtualDisplay = virtualDisplay;
            this.shellClient = null;
            this.surface = surface;
        }

        public Session(int regionId, ShellVirtualDisplayClient shellClient) {
            this.regionId = regionId;
            this.displayId = shellClient.displayId;
            this.displayGroupId = shellClient.displayGroupId;
            this.independentScreenOff = shellClient.independentScreenOff;
            this.width = shellClient.width;
            this.height = shellClient.height;
            this.dpi = shellClient.dpi;
            this.virtualDisplay = null;
            this.shellClient = shellClient;
            this.surface = null;
        }

        public boolean isShellBacked() {
            return shellClient != null;
        }

        public boolean supportsOffscreenFrameGrab() {
            return !released && shellClient != null && shellClient.isAlive();
        }

        public boolean grabLatestRgbaFrame(ByteBuffer dstBuffer) {
            if (released || shellClient == null) return false;
            return shellClient.grabLatestRgbaFrame(dstBuffer);
        }

        public void attachPreviewTextureView(TextureView textureView) {
            if (!released && shellClient != null) {
                shellClient.attachPreviewTextureView(textureView);
            }
        }

        public void detachPreviewTextureView(TextureView textureView) {
            if (shellClient != null) {
                shellClient.detachPreviewTextureView(textureView);
            }
        }

        public void setPreviewPaused(boolean paused) {
            if (shellClient != null) {
                shellClient.setPreviewPaused(paused);
            }
        }

        public void setOffscreenCaptureRequired(boolean required) {
            if (shellClient != null) {
                shellClient.setOffscreenCaptureRequired(required);
            }
        }

        public void requestPreviewRepaint() {
            if (shellClient != null) {
                shellClient.requestPreviewRepaint();
            }
        }

        public synchronized void updateSurface(Surface newSurface) {
            if (released || virtualDisplay == null || newSurface == null) return;
            try {
                virtualDisplay.setSurface(newSurface);
                Surface old = this.surface;
                this.surface = newSurface;
                if (old != null && old != newSurface && old.isValid()) {
                    old.release();
                }
            } catch (Throwable t) {
                Log.w(TAG, "updateSurface error region " + regionId + ": " + t.getMessage());
            }
        }

        public boolean isValid() {
            if (released) return false;
            if (shellClient != null) {
                return shellClient.isAlive() && displayId > 0;
            }
            return virtualDisplay != null && virtualDisplay.getDisplay() != null
                    && virtualDisplay.getDisplay().isValid();
        }

        public synchronized void release() {
            if (released) return;
            released = true;
            try {
                if (shellClient != null) {
                    shellClient.close();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Lỗi giải phóng ShellVirtualDisplayClient region " + regionId + ": " + t.getMessage());
            }
            try {
                if (virtualDisplay != null) {
                    virtualDisplay.release();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Lỗi giải phóng VirtualDisplay region " + regionId + ": " + t.getMessage());
            }
            try {
                if (surface != null && surface.isValid()) {
                    surface.release();
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_surface_release_mgr_" + regionId,
                        "VirtualDisplay surface release warning (region=" + regionId + "): " + t.getMessage(),
                        5_000L);
            }
            setActiveMarker(regionId, false);
            LaunchDiagnostics.record("VirtualDisplay released: region=" + regionId
                    + "; display=" + displayId + "; shellBacked=" + (shellClient != null));
        }
    }

    private static final Map<Integer, Session> sSessions = new ConcurrentHashMap<>();

    private VirtualDisplayManager() {}

    public static void setActiveMarker(int regionId, boolean active) {
        try {
            Context ctx = top.niunaijun.blackbox.BlackBoxCore.getContext();
            if (ctx == null || regionId <= 0) return;
            java.io.File marker = new java.io.File(ctx.getFilesDir(), "vd_active_" + regionId);
            if (active) {
                if (!marker.exists()) marker.createNewFile();
            } else if (marker.exists()) {
                marker.delete();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_marker_write_" + regionId,
                    "Failed updating VD active marker (region=" + regionId + "): " + t.getMessage(),
                    10_000L);
        }
    }

    public static boolean hasActiveMarker(int regionId) {
        try {
            Context ctx = top.niunaijun.blackbox.BlackBoxCore.getContext();
            if (ctx == null || regionId <= 0) return false;
            return new java.io.File(ctx.getFilesDir(), "vd_active_" + regionId).exists();
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_marker_read_" + regionId,
                    "Failed checking VD active marker (region=" + regionId + "): " + t.getMessage(),
                    10_000L);
            return false;
        }
    }

    /**
     * Tạo một VirtualDisplay mới cho regionId gắn kết với Surface truyền vào.
     */
    // Create/destroy of a region's session is serialized per region:
    // two controllers racing to create (overlay + fullscreen overlap)
    // used to overwrite each other's session in the registry without
    // releasing it, leaking the client, its pump thread and its daemon
    // slot for the process lifetime.
    private static final java.util.concurrent.ConcurrentHashMap<Integer, Object> sRegionLocks =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static Object regionLock(int regionId) {
        return sRegionLocks.computeIfAbsent(regionId, k -> new Object());
    }

    public static Session createSession(Context context, int regionId, int width, int height, int dpi, Surface surface) {
        synchronized (regionLock(regionId)) {
            return createSessionLocked(context, regionId, width, height, dpi, surface);
        }
    }

    private static Session createSessionLocked(Context context, int regionId, int width, int height, int dpi, Surface surface) {
        destroySession(regionId);

        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) {
            LaunchDiagnostics.record("DisplayManager unavailable for region " + regionId);
            return null;
        }

        VirtualDisplay vd = null;
        try {
            // Thử cờ PUBLIC | OWN_CONTENT_ONLY trước: cho phép mở công khai cho riêng nội dung của app,
            // tránh bị giới hạn bảo mật private display
            vd = dm.createVirtualDisplay(
                    "AntRegionVD_" + regionId,
                    width,
                    height,
                    dpi,
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            );
        } catch (Throwable t) {
            LaunchDiagnostics.record("createVirtualDisplay with PUBLIC|OWN_CONTENT rejected: " + t.getMessage());
        }

        if (vd == null || vd.getDisplay() == null) {
            if (vd != null) {
                // The first display object is unusable; release it before
                // overwriting the reference or it leaks for the process.
                vd.release();
                vd = null;
            }
            try {
                // Fallback về cờ 0 (private display thông thường)
                vd = dm.createVirtualDisplay(
                        "AntRegionVD_" + regionId,
                        width,
                        height,
                        dpi,
                        surface,
                        0
                );
            } catch (Throwable t) {
                LaunchDiagnostics.record("Error creating VirtualDisplay for region " + regionId + ": " + t.getMessage());
                Log.e(TAG, "Lỗi tạo VirtualDisplay", t);
                return null;
            }
        }

        if (vd == null || vd.getDisplay() == null) {
            if (vd != null) {
                vd.release();
            }
            LaunchDiagnostics.record("Failed to create VirtualDisplay for region " + regionId);
            return null;
        }

        int displayId = vd.getDisplay().getDisplayId();
        Session session = new Session(regionId, displayId, width, height, dpi, vd, surface);
        sSessions.put(regionId, session);
        setActiveMarker(regionId, true);

        LaunchDiagnostics.record("VirtualDisplay created: region=" + regionId
                + "; displayId=" + displayId + " (" + width + "x" + height + "@" + dpi + "dpi)");
        notifySessionRegistered(regionId);
        return session;
    }

    /**
     * Tạo phiên VirtualDisplay độc lập trong daemon ADB UID 2000
     * ({@code TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED} + {@code ImageReader}).
     * Phải gọi trên luồng nền (không gọi trên UI thread).
     */
    public static Session createShellSession(Context context, int regionId, int width, int height, int dpi) {
        // The daemon start can take seconds and runs UNLOCKED so a close
        // is never blocked behind it; only the registry swap below is
        // serialized per region. If two creates race, the loser's client
        // is released by the winner's destroySession under the lock (and
        // its daemon slot close is displayId-guarded on the daemon).
        ShellVirtualDisplayClient client = ShellVirtualDisplayClient.start(context, regionId, width, height, dpi);
        if (client == null) {
            return null;
        }
        synchronized (regionLock(regionId)) {
            destroySession(regionId);
            Session session = new Session(regionId, client);
            sSessions.put(regionId, session);
            setActiveMarker(regionId, true);
            LaunchDiagnostics.record("Shell VirtualDisplay session registered: region=" + regionId
                    + "; displayId=" + session.displayId
                    + "; groupId=" + session.displayGroupId
                    + "; independent=" + session.independentScreenOff
                    + " (" + width + "x" + height + "@" + dpi + "dpi)");
            notifySessionRegistered(regionId);
            return session;
        }
    }

    public static Session getSession(int regionId) {
        return sSessions.get(regionId);
    }

    public static java.util.List<Integer> getActiveRegionIds() {
        java.util.List<Integer> regions = new java.util.ArrayList<>();
        for (Session session : sSessions.values()) {
            if (session.isValid()) regions.add(session.regionId);
        }
        java.util.Collections.sort(regions);
        return regions;
    }

    public static int getDisplayId(int regionId) {
        Session s = sSessions.get(regionId);
        return (s != null && s.isValid()) ? s.displayId : -1;
    }

    public static boolean hasSession(int regionId) {
        Session s = sSessions.get(regionId);
        return s != null && s.isValid();
    }

    public static void destroySession(int regionId) {
        synchronized (regionLock(regionId)) {
            VirtualDisplayTouchBridge.clearActiveTarget(regionId);
            Session s = sSessions.remove(regionId);
            if (s != null) {
                s.release();
            }
        }
    }

    // Owner-scoped destroy: a stale controller releasing after its
    // region was reopened must not tear down the NEW live session.
    public static void destroySessionIfCurrent(int regionId, Session expected) {
        if (expected == null) {
            destroySession(regionId);
            return;
        }
        synchronized (regionLock(regionId)) {
            if (sSessions.get(regionId) != expected) {
                return;
            }
            VirtualDisplayTouchBridge.clearActiveTarget(regionId);
            sSessions.remove(regionId);
            expected.release();
        }
    }

    public static void destroyAll() {
        for (Integer regionId : sSessions.keySet()) {
            destroySession(regionId);
        }
    }

    /**
     * Tạo Bundle khởi chạy Activity gắn trực tiếp vào VirtualDisplay này.
     */
    public static Bundle createLaunchOptions(int displayId) {
        ActivityOptions options = ActivityOptions.makeBasic();
        try {
            options.setLaunchDisplayId(displayId);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_launch_display_opt",
                    "ActivityOptions.setLaunchDisplayId failed (display=" + displayId + "): " + t.getMessage(),
                    10_000L);
        }

        Bundle bundle = options.toBundle();
        bundle.putInt("android.activity.launchDisplayId", displayId);
        bundle.putInt("android:activity.launchDisplayId", displayId);
        bundle.putBoolean("vn.antcontainer.virtualDisplay", true);
        return bundle;
    }
}
