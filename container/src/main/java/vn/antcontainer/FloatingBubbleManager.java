package vn.antcontainer;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Quản lý nút nổi toàn hệ thống (Shared Floating Bubble) và bảng menu điều khiển nhanh.
 * 
 * <p>Các chức năng chính:
 * <ul>
 *   <li>Hiển thị bóng nổi trên màn hình với hiệu ứng vật lý hút cạnh (dock to edge) và huy hiệu số lượng vùng đang chạy.</li>
 *   <li>Mở và đóng bảng menu thao tác nhanh (FloatingMenuView) cho phép chuyển đổi, ẩn/hiện, hoặc đóng vùng.</li>
 *   <li>Điều khiển trạng thái cử chỉ, bàn phím và tích hợp ADB Discovery nếu bật.</li>
 *   <li>Ủy quyền điều phối vòng đời phiên và danh sách vùng sang {@link RegionSessionCoordinator}.</li>
 * </ul>
 */
public final class FloatingBubbleManager {
    private static final String TAG = "FloatingBubbleManager";

    public static class WindowEntry {
        public final int regionId;
        public int taskId;
        public final String packageName;
        public String title;
        public boolean isMinimized;

        public WindowEntry(int regionId, int taskId, String packageName, String title, boolean isMinimized) {
            this.regionId = regionId;
            this.taskId = taskId;
            this.packageName = packageName;
            this.title = title != null && !title.isEmpty() ? title : "ACC " + regionId;
            this.isMinimized = isMinimized;
        }
    }

    static final String ACTION_REGION_TITLE = RegionSessionCoordinator.ACTION_REGION_TITLE;

    // Application-scoped overlay bubble/menu views; inflated with applicationContext and detached in hide()/destroy().
    @SuppressLint("StaticFieldLeak")
    private static View sBubbleView;
    private static boolean sBubbleAddPending = false;
    private static boolean sBubbleReordering = false;
    @SuppressLint("StaticFieldLeak")
    private static TextView sBadgeView;
    @SuppressLint("StaticFieldLeak")
    private static TextView sIconView;
    @SuppressLint("StaticFieldLeak")
    private static View sDockIndicator;
    private static WindowManager.LayoutParams sBubbleParams;
    @SuppressLint("StaticFieldLeak")
    private static View sMenuCard;
    private static WindowManager sMenuWindowManager;
    private static final MenuGestureState sMenuGestures = new MenuGestureState();
    @SuppressLint("StaticFieldLeak")
    private static Context sAppContext;
    private static boolean sAdbListenerRegistered = false;

    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final FloatingBubblePhysics sPhysics = new FloatingBubblePhysics();
    private static final Runnable sIdleDockRunnable = () -> {
        if (sAppContext != null) {
            sPhysics.dockToEdge(sAppContext, sBubbleView, sBubbleParams,
                    sDockIndicator, sIconView, sBadgeView,
                    sMenuCard != null && sMenuCard.isAttachedToWindow());
        }
    };

    private static final FloatingBubblePhysics.Host PHYSICS_HOST = new FloatingBubblePhysics.Host() {
        @Override public void removeIdleDockCallback() { sHandler.removeCallbacks(sIdleDockRunnable); }
        @Override public void resetIdleTimer() { FloatingBubbleManager.resetIdleTimer(); }
        @Override public void onDismissMenu(Context context) { FloatingBubbleManager.dismissMenu(context); }
        @Override public void onShowMenu(Context context) { FloatingBubbleManager.showMenu(context); }
        @Override public void onToggleMenu(Context context, long downTime) { FloatingBubbleManager.toggleWindowListMenu(context, downTime); }
        @Override public void onUpdateBadge() { FloatingBubbleManager.updateBadge(); }
        @Override public boolean isMenuAttached() { return sMenuCard != null && sMenuCard.isAttachedToWindow(); }
    };

    static {
        RegionSessionCoordinator.attachUiCallbacks(new RegionSessionCoordinator.UiCallbacks() {
            @Override public Context getAppContext() { return sAppContext; }
            @Override public boolean isMenuVisible() {
                return sMenuCard != null && sMenuCard.getVisibility() == View.VISIBLE;
            }
            @Override public boolean isMenuAttached() {
                return sMenuCard != null && sMenuCard.isAttachedToWindow();
            }
            @Override public void onUiUpdated(Context context, boolean ensureBubble, boolean refreshMenu) {
                try {
                    if (ensureBubble && context != null) ensureBubbleShowing(context);
                    updateBadge();
                    if (refreshMenu && context != null && sMenuCard != null && sMenuCard.isAttachedToWindow()) {
                        refreshMenuContent(context);
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "Bubble UI update error: " + t.getMessage());
                }
            }
            @Override public void onDismissMenu(Context context) {
                FloatingBubbleManager.dismissMenu(context);
            }
        });
    }

    private FloatingBubbleManager() {}

    // ==================== Điều phối sang RegionSessionCoordinator ====================

    public static void beginRegionLaunch(int region) { RegionSessionCoordinator.beginRegionLaunch(region); }
    static void awaitRegionStop(int region) throws Exception { RegionSessionCoordinator.awaitRegionStop(region); }
    public static void regionStopped(Context context, int region, int task) { RegionSessionCoordinator.regionStopped(context, region, task); }

    public static void notifyRegister(Context context, int region, int taskId, String pkg, String title) {
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_REGISTER, region, taskId, pkg, title);
    }

    public static void notifyMinimize(Context context, int region, int taskId, String pkg, String title) {
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_MINIMIZE, region, taskId, pkg, title);
    }

    public static void notifyRestore(Context context, int region, int taskId, String pkg, String title) {
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_RESTORE, region, taskId, pkg, title);
    }

    public static void notifyFocus(Context context, int region, int taskId) {
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_FOCUS, region, taskId, null, null);
    }

    public static void activateWindow(Context context, int region, int taskId) {
        RegionSessionCoordinator.activateWindow(context, region, taskId);
    }

    public static void notifyUnregister(Context context, int region, int taskId) {
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_UNREGISTER, region, taskId, null, null);
    }

    public static void requestClose(Context context, int region, int taskId) {
        LaunchDiagnostics.record("Window close requested: region=" + region + "; task=" + taskId);
        sendBroadcastToHost(context, FloatingBubbleReceiver.ACTION_CLOSE, region, taskId, null, null);
    }

    static void closeRequestedWindow(Context context, int region, int taskId) {
        RegionSessionCoordinator.closeRequestedWindow(context, region, taskId);
    }

    public static String getRegionName(Context context, int region, String defaultTitle) {
        return RegionSessionCoordinator.getRegionName(context, region, defaultTitle);
    }

    public static void updateTitle(Context context, int region, String newTitle) {
        RegionSessionCoordinator.updateTitle(context, region, newTitle);
    }

    public static void registerWindow(Context context, int region, int taskId,
                                      String pkg, String title, boolean isMinimized) {
        RegionSessionCoordinator.registerWindow(context, region, taskId, pkg, title, isMinimized);
    }

    static void publishRegionTitle(Context context, int region, String title) {
        RegionSessionCoordinator.publishRegionTitle(context, region, title);
    }

    public static void setWindowMinimized(int region, boolean isMinimized) {
        RegionSessionCoordinator.setWindowMinimized(region, isMinimized);
    }

    static Set<Integer> restorableWindowTasks() {
        return RegionSessionCoordinator.restorableWindowTasks();
    }

    public static void unregisterWindow(Context context, int region, int taskId) {
        RegionSessionCoordinator.unregisterWindow(context, region, taskId);
    }

    public static int getRunningCount() { return RegionSessionCoordinator.getRunningCount(); }
    public static int getActiveRegion() { return RegionSessionCoordinator.getActiveRegion(); }
    public static List<Integer> getAllCreatedRegions(Context context) { return RegionSessionCoordinator.getAllCreatedRegions(context); }
    public static int getNextRegion(Context context, boolean forward) { return RegionSessionCoordinator.getNextRegion(context, forward); }
    public static void openFullscreenWithoutAdb(Context context, int regionId) { RegionSessionCoordinator.openFullscreenWithoutAdb(context, regionId); }
    public static void openTargetRegion(Context context, int regionId) { RegionSessionCoordinator.openTargetRegion(context, regionId); }
    public static List<Integer> getUnopenedRegions(Context context) { return RegionSessionCoordinator.getUnopenedRegions(context); }
    public static void closeSingleWindow(Context context, WindowEntry entry) { RegionSessionCoordinator.closeSingleWindow(context, entry); }

    static int resolveActiveRegion(Map<Integer, WindowEntry> runningWindows, int activeRegion, List<Integer> createdRegions) {
        return RegionSessionCoordinator.resolveActiveRegion(runningWindows, activeRegion, createdRegions);
    }

    static int resolveNextRegion(List<Integer> createdRegions, int currentRegion, boolean forward) {
        return RegionSessionCoordinator.resolveNextRegion(createdRegions, currentRegion, forward);
    }

    static boolean resolveSwitchWindowed(boolean vdRunning, boolean vdFullscreen, int taskW, int taskH, int screenW, int screenH) {
        return RegionSessionCoordinator.resolveSwitchWindowed(vdRunning, vdFullscreen, taskW, taskH, screenW, screenH);
    }

    static void refreshCreatedRegions(Context context) {
        refreshMenuContent(context);
    }

    private static void sendBroadcastToHost(Context context, String action, int region, int taskId, String pkg, String title) {
        if (context == null) return;
        try {
            Intent intent = new Intent(action);
            intent.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), FloatingBubbleReceiver.class.getName()));
            intent.putExtra(FloatingBubbleReceiver.EXTRA_REGION, region);
            intent.putExtra(FloatingBubbleReceiver.EXTRA_TASK_ID, taskId);
            if (pkg != null) intent.putExtra(FloatingBubbleReceiver.EXTRA_PACKAGE, pkg);
            if (title != null) intent.putExtra(FloatingBubbleReceiver.EXTRA_TITLE, title);
            context.sendBroadcast(intent);
        } catch (Throwable t) {
            Slog.w(TAG, "sendBroadcastToHost error: " + t.getMessage());
        }
    }

    // ==================== Quyền Vẽ Lên Trên (SYSTEM_ALERT_WINDOW) ====================

    public static void ensureOverlayPermission(Context context) {
        ensureOverlayPermission(context, null);
    }

    public static void ensureOverlayPermission(Context context, Runnable onGranted) {
        if (context == null) return;
        if (Settings.canDrawOverlays(context)) {
            if (onGranted != null) onGranted.run();
            return;
        }
        sHandler.post(() -> {
            try {
                context.startActivity(new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (RuntimeException error) {
                LaunchDiagnostics.failure("Cannot open manual overlay permission flow", error);
            }
        });
    }

    // ==================== Giao diện Nút Nổi (Floating Bubble) ====================

    static void showBubbleFromLauncher(Context context) {
        context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .edit().remove("bubble_dismissed").apply();
        ensureBubbleShowing(context);
    }

    private static boolean isBubbleDismissed(Context context) {
        return context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getBoolean("bubble_dismissed", false);
    }

    static boolean isBubbleInWindowManager(
            boolean hasView, boolean attached, boolean hasParent, boolean addPending) {
        return hasView && (attached || hasParent || addPending);
    }

    private static boolean isBubbleInWindowManager(View view) {
        return isBubbleInWindowManager(
                view != null,
                view != null && view.isAttachedToWindow(),
                view != null && view.getParent() != null,
                sBubbleAddPending);
    }

    private static void exitBubble(Context context) {
        context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .edit().putBoolean("bubble_dismissed", true).apply();
        dismissMenu(context);
        AntKeepAliveService.stop(context);
        MainActivity act = MainActivity.getCurrentActivity();
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                act.finishAndRemoveTask();
            } else {
                act.finish();
            }
        }
        sPhysics.cancelAnimations();
        sHandler.removeCallbacks(sIdleDockRunnable);
        View bubble = sBubbleView;
        boolean wasAdded = isBubbleInWindowManager(bubble);
        sBubbleView = null;
        sBubbleAddPending = false;
        if (bubble == null || !wasAdded) return;
        bubble.animate().cancel();
        WindowManager manager = OverlayDisplayContext.getWindowManager(context);
        if (manager != null) {
            try {
                manager.removeView(bubble);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void ensureBubbleShowing(Context appCtx) {
        if (appCtx == null || isBubbleDismissed(appCtx)) return;
        sAppContext = appCtx.getApplicationContext();
        if (isBubbleInWindowManager(sBubbleView)) {
            updateBadge();
            return;
        }

        if (!Settings.canDrawOverlays(appCtx)) {
            ensureOverlayPermission(appCtx, () -> ensureBubbleShowing(appCtx));
            return;
        }

        Context overlayCtx = OverlayDisplayContext.forDefaultDisplay(appCtx);
        WindowManager wm = (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;

        DisplayMetrics dm = overlayCtx.getResources().getDisplayMetrics();
        float density = dm.density;
        int size = Math.round(56 * density);

        int windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

        sBubbleParams = new WindowManager.LayoutParams(size, size, windowType, flags, PixelFormat.TRANSLUCENT);
        sBubbleParams.gravity = Gravity.TOP | Gravity.START;
        sBubbleParams.x = Math.round(6 * density);
        sBubbleParams.y = dm.heightPixels / 3;
        sPhysics.reset();

        if (sBubbleView != null) {
            // View cũ đã bị detach khỏi WindowManager -> dựng lại view mới sạch trạng thái alpha/dock.
            sBubbleView.animate().cancel();
            sBubbleView = null;
        }
        sBubbleView = buildBubbleLayout(overlayCtx, density, wm);

        try {
            wm.addView(sBubbleView, sBubbleParams);
            sBubbleAddPending = true;
            sBubbleView.setAlpha(0.0f);
            sBubbleView.setScaleX(0.2f);
            sBubbleView.setScaleY(0.2f);
            sBubbleView.animate().scaleX(1.0f).scaleY(1.0f).alpha(1.0f).setDuration(220)
                    .setInterpolator(new OvershootInterpolator(1.2f)).start();
            updateBadge();
            resetIdleTimer();
        } catch (IllegalStateException alreadyAdded) {
            // View đã nằm trong WindowManagerGlobal nhưng chưa kịp hoàn tất frame attach đầu tiên
            sBubbleAddPending = !sBubbleView.isAttachedToWindow();
            updateBadge();
            resetIdleTimer();
        } catch (Throwable t) {
            Slog.w(TAG, "wm.addView bubble error: " + t.getMessage());
            ensureOverlayPermission(appCtx, () -> {
                try {
                    if (!isBubbleDismissed(appCtx) && sBubbleView != null && !isBubbleInWindowManager(sBubbleView)) {
                        wm.addView(sBubbleView, sBubbleParams);
                        sBubbleAddPending = true;
                        updateBadge();
                        resetIdleTimer();
                    }
                } catch (IllegalStateException alreadyAdded) {
                    sBubbleAddPending = sBubbleView != null && !sBubbleView.isAttachedToWindow();
                    updateBadge();
                    resetIdleTimer();
                } catch (Throwable retryErr) {
                    LaunchDiagnostics.recordThrottled("bubble_add_retry",
                            "Bubble addView retry failed: " + retryErr.getClass().getSimpleName(), 10_000L);
                }
            });
        }
    }

    /**
     * Đảm bảo nút nổi còn hiển thị và bung rõ sau khi đóng hộp thoại overlay (ADB, Nhật ký...).
     * Tôn trọng cờ {@code bubble_dismissed} nếu người dùng đã chủ động bấm Thoát nút nổi.
     */
    public static void ensureBubbleVisibleAfterDialog(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        sHandler.post(() -> {
            if (isBubbleDismissed(appCtx) || !Settings.canDrawOverlays(appCtx)) {
                return;
            }
            if (!isBubbleInWindowManager(sBubbleView)) {
                LaunchDiagnostics.record("Floating bubble missing after dialog dismiss -> restoring");
                ensureBubbleShowing(appCtx);
                return;
            }
            Context overlayCtx = OverlayDisplayContext.forDefaultDisplay(appCtx);
            WindowManager wm = OverlayDisplayContext.getWindowManager(appCtx);
            if (sPhysics.isDocked() && wm != null && sBubbleView != null && sBubbleParams != null) {
                sPhysics.undock(overlayCtx, wm, sBubbleView, sBubbleParams,
                        sDockIndicator, sIconView, sBadgeView, FloatingBubbleManager::updateBadge);
            } else if (sBubbleView != null) {
                sBubbleView.setVisibility(View.VISIBLE);
                sBubbleView.animate().alpha(1.0f).scaleX(1.0f).scaleY(1.0f).setDuration(120).start();
                if (sIconView != null) {
                    sIconView.animate().alpha(1.0f).setDuration(120).start();
                }
                if (sDockIndicator != null) {
                    sDockIndicator.setVisibility(View.GONE);
                }
            }
            updateBadge();
            resetIdleTimer();
        });
    }

    public static void bringBubbleToFront(Context context) {
        if (context == null) return;
        sHandler.post(() -> {
            if (sBubbleView == null || sBubbleParams == null || !isBubbleInWindowManager(sBubbleView)) return;
            try {
                WindowManager wm = OverlayDisplayContext.getWindowManager(context);
                if (wm != null) {
                    sBubbleReordering = true;
                    try {
                        wm.removeViewImmediate(sBubbleView);
                        sBubbleAddPending = false;
                        wm.addView(sBubbleView, sBubbleParams);
                        sBubbleAddPending = true;
                    } finally {
                        sBubbleReordering = false;
                    }
                }
            } catch (Throwable err) {
                sBubbleAddPending = false;
                LaunchDiagnostics.recordThrottled("bubble_front",
                        "Bubble bringToFront failed: " + err.getClass().getSimpleName(), 10_000L);
            }
        });
    }

    private static void resetIdleTimer() {
        sHandler.removeCallbacks(sIdleDockRunnable);
        if (sBubbleView != null && !sPhysics.isDocked()) {
            sBubbleView.animate().alpha(1.0f).setDuration(120).start();
        }
        sHandler.postDelayed(sIdleDockRunnable, 2800);
    }

    private static View buildBubbleLayout(Context context, float density, WindowManager wm) {
        FrameLayout bubble = new FrameLayout(context);

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#1E293B"), Color.parseColor("#0B0F19")}
        );
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(Math.round(2.5f * density), Color.parseColor("#00E5FF"));
        bubble.setBackground(bg);
        bubble.setElevation(16 * density);

        sIconView = new TextView(context);
        sIconView.setText("🐜");
        sIconView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        sIconView.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        iconLp.gravity = Gravity.CENTER;
        iconLp.setMargins(0, 0, 0, Math.round(2 * density));
        bubble.addView(sIconView, iconLp);

        sBadgeView = new TextView(context);
        sBadgeView.setTextColor(Color.WHITE);
        sBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        sBadgeView.setTypeface(Typeface.DEFAULT_BOLD);
        sBadgeView.setGravity(Gravity.CENTER);
        int badgeSize = Math.round(20 * density);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Color.parseColor("#EF4444"));
        badgeBg.setStroke(Math.round(1.5f * density), Color.WHITE);
        sBadgeView.setBackground(badgeBg);

        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(badgeSize, badgeSize);
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        bubble.addView(sBadgeView, badgeLp);

        sDockIndicator = new View(context);
        GradientDrawable indBg = new GradientDrawable();
        indBg.setShape(GradientDrawable.RECTANGLE);
        indBg.setColor(Color.parseColor("#00E5FF"));
        indBg.setCornerRadius(3 * density);
        sDockIndicator.setBackground(indBg);
        sDockIndicator.setVisibility(View.GONE);
        FrameLayout.LayoutParams indLp = new FrameLayout.LayoutParams(
                Math.round(4 * density), Math.round(24 * density));
        indLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        indLp.setMargins(0, 0, Math.round(7 * density), 0);
        bubble.addView(sDockIndicator, indLp);

        updateBadge();
        bubble.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (sBubbleView == v) {
                    sBubbleAddPending = false;
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (sBubbleView == v) {
                    sBubbleAddPending = false;
                    if (!sBubbleReordering) {
                        LaunchDiagnostics.recordThrottled(
                                "bubble_detached",
                                "Floating bubble detached from WindowManager",
                                5_000L);
                    }
                }
            }
        });
        sPhysics.attachTouchListener(context, wm, bubble, sBubbleParams,
                sDockIndicator, sIconView, sBadgeView, PHYSICS_HOST);
        return bubble;
    }

    private static void updateBadge() {
        if (sBadgeView == null) return;
        int count = RegionSessionCoordinator.getRunningCount();
        boolean docked = sPhysics.isDocked();
        if (count > 0 && !docked) {
            sBadgeView.setVisibility(View.VISIBLE);
            sBadgeView.setAlpha(1.0f);
            sBadgeView.setText(String.valueOf(count));
        } else if (count > 0) {
            sBadgeView.setText(String.valueOf(count));
            sBadgeView.setVisibility(View.GONE);
        } else {
            sBadgeView.setVisibility(View.GONE);
        }
    }

    private static void toggleWindowListMenu(Context context, long downTime) {
        if (sMenuGestures.consumeDismissedTap(downTime)) {
            LaunchDiagnostics.record("Bubble tap consumed after outside menu dismissal");
            return;
        }
        if (sMenuCard != null) {
            dismissMenu(context);
        } else {
            showMenu(context);
        }
    }

    @SuppressWarnings("deprecation")
    private static void showMenu(Context context) {
        dismissMenu(context);
        if (sMenuCard != null) return;
        RegionSessionCoordinator.reconcileRunningWindows(context);
        sHandler.removeCallbacks(sIdleDockRunnable);
        Context overlayCtx = OverlayDisplayContext.forDefaultDisplay(context);
        WindowManager wm = overlayCtx != null
                ? (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE)
                : null;
        if (wm == null) return;

        if (sPhysics.isDocked() && sBubbleView != null) {
            sPhysics.undock(overlayCtx, wm, sBubbleView, sBubbleParams,
                    sDockIndicator, sIconView, sBadgeView, FloatingBubbleManager::updateBadge);
        }

        DisplayMetrics dm = overlayCtx.getResources().getDisplayMetrics();
        float density = dm.density;
        int flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

        int menuWidth = Math.min(dm.widthPixels - Math.round(24 * density), Math.round(480 * density));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                menuWidth, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;

        View menu = FloatingMenuView.buildMenuCard(overlayCtx, density, MENU_HOST);
        sMenuCard = menu;
        sMenuWindowManager = wm;
        menu.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                if (sMenuCard == v) {
                    sMenuCard = null;
                    sMenuWindowManager = null;
                }
            }
        });

        try {
            wm.addView(menu, lp);
            menu.setFocusableInTouchMode(true);
            menu.requestFocus();
            menu.setAlpha(0.0f);
            menu.setScaleX(0.85f);
            menu.setScaleY(0.85f);
            menu.animate().scaleX(1.0f).scaleY(1.0f).alpha(1.0f).setDuration(180)
                    .setInterpolator(new OvershootInterpolator(1.1f)).start();
            LaunchDiagnostics.record("Floating menu opened: display="
                    + OverlayDisplayContext.getDisplayId(overlayCtx)
                    + "; running=" + RegionSessionCoordinator.getRunningCount());
        } catch (Throwable t) {
            LaunchDiagnostics.record("Floating menu addView failed (display="
                    + OverlayDisplayContext.getDisplayId(overlayCtx) + "): "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
            Slog.w(TAG, "wm.addView menu error: " + t.getMessage());
            dismissMenu(context);
        }
    }

    private static final FloatingMenuView.Host MENU_HOST = new FloatingMenuView.Host() {
        @Override public int getRunningCount() { return RegionSessionCoordinator.getRunningCount(); }
        @Override public List<WindowEntry> getRunningWindowsSnapshot() { return RegionSessionCoordinator.getRunningWindowsSnapshot(); }
        @Override public boolean isStopping(int regionId) { return RegionSessionCoordinator.isStopping(regionId); }
        @Override public int getActiveRegion() { return RegionSessionCoordinator.getActiveRegion(); }
        @Override public List<Integer> getUnopenedRegions(Context context) { return RegionSessionCoordinator.getUnopenedRegions(context); }
        @Override public String getRegionName(Context context, int regionId, String defaultTitle) {
            return RegionSessionCoordinator.getRegionName(context, regionId, defaultTitle);
        }
        @Override public void onOutsideDismissed(long downTime) { sMenuGestures.outsideDismissed(downTime); }
        @Override public void dismissMenu(Context context) { FloatingBubbleManager.dismissMenu(context); }
        @Override public void refreshMenuContent(Context context) { FloatingBubbleManager.refreshMenuContent(context); }
        @Override public void openTargetRegion(Context context, int regionId) { RegionSessionCoordinator.openTargetRegion(context, regionId); }
        @Override public void openFullscreenWithoutAdb(Context context, int regionId) {
            RegionSessionCoordinator.openFullscreenWithoutAdb(context, regionId);
        }
        @Override public void closeSingleWindow(Context context, WindowEntry entry) { RegionSessionCoordinator.closeSingleWindow(context, entry); }
        @Override public void minimizeAllWindows(Context context) { RegionSessionCoordinator.minimizeAllWindows(context); }
        @Override public void closeAllWindows(Context context) { RegionSessionCoordinator.closeAllWindows(context); }
        @Override public void exitBubble(Context context) { FloatingBubbleManager.exitBubble(context); }
        @Override public void ensureAdbStateListener(Context context) { FloatingBubbleManager.ensureAdbStateListener(context); }
        @Override public void onRegionRenamed(int regionId, String newTitle) { RegionSessionCoordinator.onRegionRenamed(regionId, newTitle); }
        @Override public void reorderRegions(Context context, List<Integer> orderedSectionIds, boolean runningSection) {
            RegionSessionCoordinator.reorderRegions(context, orderedSectionIds, runningSection);
        }
    };

    private static void ensureAdbStateListener(Context context) {
        if (sAdbListenerRegistered) return;
        sAdbListenerRegistered = true;
        final Context appCtx = context != null ? context.getApplicationContext() : sAppContext;
        vn.antcontainer.adb.LocalAdbClient.getInstance().addListener((state, message) ->
                sHandler.post(() -> {
                    Context ctx = sAppContext != null ? sAppContext : appCtx;
                    if (sMenuCard != null && sMenuCard.isAttachedToWindow() && ctx != null) {
                        refreshMenuContent(ctx);
                    }
                }));
    }

    private static void refreshMenuContent(Context context) {
        if (sMenuCard == null || context == null) return;
        FloatingMenuView.refresh(context, sMenuCard, MENU_HOST);
    }

    private static void dismissMenu(Context context) {
        View menu = sMenuCard;
        if (menu != null) {
            menu.animate().cancel();
            menu.clearFocus();
            menu.setVisibility(View.GONE);
            if (context != null) {
                try {
                    InputMethodManager input = context.getSystemService(InputMethodManager.class);
                    if (input != null) input.hideSoftInputFromWindow(menu.getWindowToken(), 0);
                } catch (RuntimeException error) {
                    LaunchDiagnostics.record("Menu keyboard close unavailable: " + error.getClass().getSimpleName());
                }
            }
            removeMenu(menu, sMenuWindowManager, 0);
        }
        resetIdleTimer();
    }

    private static void removeMenu(View menu, WindowManager manager, int attempt) {
        if (sMenuCard != menu) return;
        if (manager != null && OverlayRemoval.remove(menu, manager::removeViewImmediate, View::isAttachedToWindow)) {
            if (sMenuCard == menu) {
                sMenuCard = null;
                sMenuWindowManager = null;
            }
            LaunchDiagnostics.record("Floating menu closed");
        } else if (attempt < 3) {
            LaunchDiagnostics.record("Floating menu removal pending: retry=" + (attempt + 1));
            sHandler.postDelayed(() -> removeMenu(menu, manager, attempt + 1), 50L * (attempt + 1));
        } else {
            LaunchDiagnostics.record("Floating menu removal failed; retaining window reference");
        }
    }
}
