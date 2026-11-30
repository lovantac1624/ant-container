package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import vn.antcontainer.FloatingBubbleManager;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Quản lý trạng thái hình học và chế độ hiển thị (cửa sổ nổi, toàn màn hình,
 * thu nhỏ ngầm) cho {@link VirtualDisplayOverlayWindow}.
 */
final class VirtualDisplayWindowState {

    private final Context context;
    private final int regionId;
    private final WindowManager windowManager;
    private final float density;
    final int borderPx;

    WindowManager.LayoutParams windowParams;
    boolean isMinimized = false;
    boolean isMaximized = false;
    private int preMaxX = 50;
    private int preMaxY = 150;
    private int preMaxW;
    private int preMaxH;
    private int savedX = 50;
    private int savedY = 150;
    int windowWidth;
    int windowHeight;
    int headerHeightPx;

    VirtualDisplayWindowState(Context context, int regionId, WindowManager windowManager, float density) {
        this.context = context;
        this.regionId = regionId;
        this.windowManager = windowManager;
        this.density = density;

        this.borderPx = Math.max(2, Math.round(1.5f * density));
        this.headerHeightPx = Math.round(34 * density);

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int screenShort = Math.max(1, Math.min(dm.widthPixels, dm.heightPixels));
        int screenLong = Math.max(dm.widthPixels, dm.heightPixels);

        int borderTotal = borderPx * 2;
        // Kích thước mặc định cửa sổ (Vừa: 280dp): chuẩn xác 100% theo tỷ lệ 9:20
        int defaultW = Math.min(Math.round(280 * density), Math.round(screenShort * 0.75f));
        int defaultH = Math.round((defaultW - borderTotal) * VirtualDisplayOverlayWindow.ASPECT_RATIO)
                + headerHeightPx + borderTotal;
        if (defaultH > screenLong * 0.85f) {
            defaultH = Math.round(screenLong * 0.82f);
            defaultW = Math.round((defaultH - headerHeightPx - borderTotal)
                    / VirtualDisplayOverlayWindow.ASPECT_RATIO) + borderTotal;
        }
        this.windowWidth = defaultW;
        this.windowHeight = defaultH;
        this.preMaxW = defaultW;
        this.preMaxH = defaultH;
    }

    @SuppressWarnings("deprecation")
    int[] getRealScreenSize() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Rect b = windowManager.getMaximumWindowMetrics().getBounds();
                if (b.width() > 0 && b.height() > 0) {
                    return new int[] { b.width(), b.height() };
                }
            }
            DisplayMetrics realDm = new DisplayMetrics();
            windowManager.getDefaultDisplay().getRealMetrics(realDm);
            if (realDm.widthPixels > 0 && realDm.heightPixels > 0) {
                return new int[] { realDm.widthPixels, realDm.heightPixels };
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_real_screen_size",
                    "VD real screen size query failed: " + t.getClass().getSimpleName(),
                    30_000L);
        }
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        return new int[] { dm.widthPixels, dm.heightPixels };
    }

    private static final String ADB_FULLSCREEN_MARKER = "adb_immersive_status_active";
    private static final long ADB_FULLSCREEN_DEDUP_MS = 1_500L;
    private static volatile boolean sAdbFullscreenApplied = false;
    private static volatile long sLastAdbFullscreenAppliedMs = 0L;

    static void applyAdbFullscreen(boolean fullscreen) {
        LocalAdbClient adb = LocalAdbClient.getInstance();
        if (adb != null && adb.isConnected()) {
            if (fullscreen) {
                long now = android.os.SystemClock.uptimeMillis();
                if (sAdbFullscreenApplied && (now - sLastAdbFullscreenAppliedMs) < ADB_FULLSCREEN_DEDUP_MS) {
                    return;
                }
                adb.executeShell("settings put global policy_control immersive.status=*");
                sAdbFullscreenApplied = true;
                sLastAdbFullscreenAppliedMs = now;
                setAdbFullscreenMarker(true);
                LaunchDiagnostics.record("ADB fullscreen applied: immersive.status=*");
            } else {
                adb.executeShell("settings put global policy_control null*");
                sAdbFullscreenApplied = false;
                sLastAdbFullscreenAppliedMs = 0L;
                setAdbFullscreenMarker(false);
                LaunchDiagnostics.record("ADB fullscreen restored: policy_control null*");
            }
        } else if (!fullscreen) {
            sAdbFullscreenApplied = false;
            sLastAdbFullscreenAppliedMs = 0L;
        }
    }

    public static void restoreAdbFullscreenIfStale() {
        try {
            Context hostCtx = top.niunaijun.blackbox.BlackBoxCore.getContext();
            if (hostCtx == null) return;
            java.io.File marker = new java.io.File(hostCtx.getFilesDir(), ADB_FULLSCREEN_MARKER);
            if (!marker.exists() && !sAdbFullscreenApplied) return;
            LocalAdbClient adb = LocalAdbClient.getInstance();
            if (adb != null && adb.isConnected()) {
                applyAdbFullscreen(false);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_adb_fs_restore",
                    "Stale ADB fullscreen restore failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
    }

    private static void setAdbFullscreenMarker(boolean active) {
        try {
            Context hostCtx = top.niunaijun.blackbox.BlackBoxCore.getContext();
            if (hostCtx == null) return;
            java.io.File marker = new java.io.File(hostCtx.getFilesDir(), ADB_FULLSCREEN_MARKER);
            if (active) {
                if (!marker.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    marker.createNewFile();
                }
            } else if (marker.exists()) {
                //noinspection ResultOfMethodCallIgnored
                marker.delete();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_adb_fs_marker",
                    "ADB fullscreen marker update failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
    }

    int getNavigationBarHeight() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                android.view.WindowMetrics wm = windowManager.getCurrentWindowMetrics();
                android.view.WindowInsets insets = wm.getWindowInsets();
                if (insets.isVisible(android.view.WindowInsets.Type.navigationBars())) {
                    int bottom = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                    if (bottom > 0) return bottom;
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_nav_insets",
                        "WindowMetrics nav bar query failed: " + t.getClass().getSimpleName(),
                        10_000L);
            }
        }
        try {
            int resourceId = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (resourceId > 0) {
                return context.getResources().getDimensionPixelSize(resourceId);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_nav_res",
                    "Resource nav bar query failed: " + t.getClass().getSimpleName(),
                    10_000L);
        }
        return 0;
    }

    void updateFullscreenNavHeight(int navBottom, FrameLayout rootLayout) {
        if (!isMaximized || windowParams == null || rootLayout == null) return;
        int[] realScreen = getRealScreenSize();
        if (windowParams.height != realScreen[1] || windowParams.width != realScreen[0]
                || windowParams.x != 0 || windowParams.y != 0) {
            windowParams.x = 0;
            windowParams.y = 0;
            windowParams.width = realScreen[0];
            windowParams.height = realScreen[1];
            try {
                windowManager.updateViewLayout(rootLayout, windowParams);
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_update_nav_h_" + regionId,
                        "VD update nav height failed: " + t.getMessage(),
                        5_000L);
            }
        }
    }

    @SuppressWarnings("deprecation")
    WindowManager.LayoutParams createInitialLayoutParams(boolean startFullscreen) {
        int windowType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        int initW = windowWidth;
        int initH = windowHeight;
        int initX = savedX;
        int initY = savedY;
        int initFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

        if (startFullscreen) {
            isMaximized = true;
            preMaxX = savedX;
            preMaxY = savedY;
            preMaxW = windowWidth;
            preMaxH = windowHeight;
            int[] realScreen = getRealScreenSize();
            initW = realScreen[0];
            initH = realScreen[1];
            initX = 0;
            initY = 0;
            initFlags |= WindowManager.LayoutParams.FLAG_FULLSCREEN;
            applyAdbFullscreen(true);
        } else {
            initFlags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            int[] realScreen = getRealScreenSize();
            int maxX = Math.max(0, realScreen[0] - initW);
            int maxY = Math.max(0, realScreen[1] - initH);
            initX = Math.max(0, Math.min(maxX, initX));
            initY = Math.max(0, Math.min(maxY, initY));
        }

        windowParams = new WindowManager.LayoutParams(
                initW, initH, windowType, initFlags, PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.TOP | Gravity.START;
        windowParams.x = initX;
        windowParams.y = initY;
        applyUnrestrictedOverlayInsets(windowParams);
        return windowParams;
    }

    static void applyUnrestrictedOverlayInsets(WindowManager.LayoutParams lp) {
        if (lp == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.setFitInsetsTypes(0);
            lp.setFitInsetsIgnoringVisibility(true);
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
    }

    /**
     * Giới hạn tọa độ kéo cửa sổ nổi trên toàn màn hình vật lý (kể cả vùng status bar / nav bar /
     * màn hình ngang), luôn giữ lại tối thiểu một phần thanh tiêu đề trong màn hình để người dùng
     * có thể kéo lại.
     */
    static int[] clampDragPosition(
            int x,
            int y,
            int screenW,
            int screenH,
            int winW,
            int winH,
            int headerH,
            float density
    ) {
        int safeScreenW = Math.max(1, screenW);
        int safeScreenH = Math.max(1, screenH);
        int safeWinW = Math.max(1, winW);
        int safeWinH = Math.max(1, winH);
        float safeDensity = Math.max(1f, density);

        int minVisibleW = Math.min(safeWinW, Math.round(72f * safeDensity));
        int minX = -(safeWinW - minVisibleW);
        int maxX = Math.max(minX, safeScreenW - minVisibleW);

        int minVisibleH = Math.min(safeWinH, Math.max(headerH, Math.round(44f * safeDensity)));
        int minY = 0;
        int maxY = Math.max(minY, safeScreenH - minVisibleH);

        int clampedX = Math.max(minX, Math.min(maxX, x));
        int clampedY = Math.max(minY, Math.min(maxY, y));
        return new int[] { clampedX, clampedY };
    }

    void applyModeChrome(boolean fullscreen, FrameLayout rootLayout, GradientDrawable rootBg,
                         LinearLayout headerView, TextView btnMaximize, View resizeHandle) {
        if (fullscreen) {
            if (headerView != null) headerView.setVisibility(View.GONE);
            if (rootBg != null) {
                rootBg.setColor(Color.BLACK);
                rootBg.setCornerRadius(0f);
                rootBg.setStroke(0, Color.TRANSPARENT);
            }
            if (rootLayout != null) {
                rootLayout.setClipToOutline(false);
                rootLayout.setPadding(0, 0, 0, 0);
            }
            if (btnMaximize != null) {
                btnMaximize.setText("❐");
                btnMaximize.setTextColor(Color.parseColor("#38BDF8"));
            }
            if (resizeHandle != null) resizeHandle.setVisibility(View.GONE);
        } else {
            if (headerView != null) headerView.setVisibility(View.VISIBLE);
            if (rootBg != null) {
                rootBg.setColor(Color.parseColor("#0F172A"));
                rootBg.setCornerRadius(8 * density);
                rootBg.setStroke(borderPx, Color.parseColor("#38BDF8"));
            }
            if (rootLayout != null) {
                rootLayout.setClipToOutline(false);
                rootLayout.setPadding(borderPx, borderPx, borderPx, borderPx);
            }
            if (btnMaximize != null) {
                btnMaximize.setText("⛶");
                btnMaximize.setTextColor(Color.parseColor("#94A3B8"));
            }
            if (resizeHandle != null) resizeHandle.setVisibility(View.VISIBLE);
        }
    }

    @SuppressWarnings("deprecation")
    void toggleMaximize(FrameLayout rootLayout, GradientDrawable rootBg,
                        LinearLayout headerView, TextView btnMaximize, View resizeHandle) {
        int[] realScreen = getRealScreenSize();
        int realW = realScreen[0];
        int realH = realScreen[1];

        if (!isMaximized) {
            isMaximized = true;
            applyAdbFullscreen(true);
            preMaxX = windowParams.x;
            preMaxY = windowParams.y;
            preMaxW = (windowParams.width > 0) ? windowParams.width : windowWidth;
            preMaxH = (windowParams.height > 0) ? windowParams.height : windowHeight;

            windowParams.x = 0;
            windowParams.y = 0;
            windowParams.width = realW;
            windowParams.height = realH;
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_FULLSCREEN
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
            applyUnrestrictedOverlayInsets(windowParams);
        } else {
            isMaximized = false;
            applyAdbFullscreen(false);
            int targetW = (preMaxW > 0) ? preMaxW : windowWidth;
            int targetH = (preMaxH > 0) ? preMaxH : windowHeight;
            int[] clamped = clampDragPosition(
                    preMaxX, preMaxY, realW, realH, targetW, targetH, headerHeightPx, density);
            windowParams.x = clamped[0];
            windowParams.y = clamped[1];
            windowParams.width = targetW;
            windowParams.height = targetH;
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
            applyUnrestrictedOverlayInsets(windowParams);
        }

        applyModeChrome(isMaximized, rootLayout, rootBg, headerView, btnMaximize, resizeHandle);

        try {
            windowManager.updateViewLayout(rootLayout, windowParams);
            VirtualDisplayWindowGestures.applyFullscreenSystemUi(rootLayout, isMaximized);
            if (rootLayout != null) {
                if (isMaximized) {
                    rootLayout.requestFocus();
                }
                rootLayout.requestApplyInsets();
            }
            FloatingBubbleManager.bringBubbleToFront(context);
        } catch (Throwable error) {
            LaunchDiagnostics.record("VD maximize update failed: " + error.getClass().getSimpleName());
        }
    }

    void minimize(FrameLayout rootLayout) {
        if (isMinimized) return;
        isMinimized = true;

        if (isMaximized) {
            applyAdbFullscreen(false);
            savedX = 0;
            savedY = 0;
        } else {
            savedX = windowParams.x;
            savedY = windowParams.y;
        }

        // Đưa cửa sổ ra ngoài màn hình (x = -10000) và tắt nhận chạm/focus; TextureView và VirtualDisplay vẫn chạy 100%
        windowParams.x = -10000;
        windowParams.y = -10000;
        windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            windowManager.updateViewLayout(rootLayout, windowParams);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_minimize_layout_" + regionId,
                    "VD minimize updateViewLayout failed (region=" + regionId + "): " + t.getMessage(),
                    5_000L);
        }

        FloatingBubbleManager.setWindowMinimized(regionId, true);
        LaunchDiagnostics.record("VirtualDisplay minimized to background: region=" + regionId);
    }

    @SuppressWarnings("deprecation")
    boolean restore(FrameLayout rootLayout, Runnable bringToFrontAction) {
        if (!isMinimized) return false;
        isMinimized = false;

        if (isMaximized) {
            int[] realScreen = getRealScreenSize();
            windowParams.x = 0;
            windowParams.y = 0;
            windowParams.width = realScreen[0];
            windowParams.height = realScreen[1];
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_FULLSCREEN
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
            applyAdbFullscreen(true);
        } else {
            int[] realScreen = getRealScreenSize();
            int targetW = (windowWidth > 0) ? windowWidth : windowParams.width;
            int targetH = (windowHeight > 0) ? windowHeight : windowParams.height;
            int[] clamped = clampDragPosition(
                    savedX, savedY, realScreen[0], realScreen[1], targetW, targetH, headerHeightPx, density);
            windowParams.x = clamped[0];
            windowParams.y = clamped[1];
            windowParams.width = targetW;
            windowParams.height = targetH;
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        }
        applyUnrestrictedOverlayInsets(windowParams);
        try {
            windowManager.updateViewLayout(rootLayout, windowParams);
            bringToFrontAction.run();
            FloatingBubbleManager.bringBubbleToFront(context);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_restore_layout_" + regionId,
                    "VD restore updateViewLayout failed (region=" + regionId + "): " + t.getMessage(),
                    5_000L);
        }

        FloatingBubbleManager.setWindowMinimized(regionId, false);
        LaunchDiagnostics.record("VirtualDisplay restored to screen: region=" + regionId);
        return true;
    }

    void onWindowMoved(int x, int y) {
        int[] realScreen = getRealScreenSize();
        int curW = (windowParams != null && windowParams.width > 0) ? windowParams.width : windowWidth;
        int curH = (windowParams != null && windowParams.height > 0) ? windowParams.height : windowHeight;
        int[] clamped = clampDragPosition(
                x, y, realScreen[0], realScreen[1], curW, curH, headerHeightPx, density);
        savedX = clamped[0];
        savedY = clamped[1];
        if (!isMaximized) {
            preMaxX = savedX;
            preMaxY = savedY;
        }
    }

    void onWindowResized(int width, int height) {
        windowWidth = width;
        windowHeight = height;
    }
}
