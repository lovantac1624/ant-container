package vn.antcontainer;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

public class AutoClickManager {
    private static final String PREFS_NAME = "ant_autoclick_prefs";
    private static final String KEY_DEFAULT_INTERVAL = "default_interval_ms";
    private static final String KEY_DURATION = "click_duration_ms";
    private static final String KEY_STOP_MODE = "stop_mode";
    private static final String KEY_TIMER_SECONDS = "timer_seconds";
    private static final String KEY_TARGET_CYCLES = "target_cycles";

    // Application-scoped overlay manager; windowManager and toolbar use applicationContext and are cleared on hide().
    private static WindowManager sWindowManager;
    @SuppressLint("StaticFieldLeak")
    private static View sToolbarView;
    private static final List<TargetMarker> sTargets = new ArrayList<>();
    private static boolean sIsPlaying = false;
    private static boolean sTargetsHidden = false;
    private static int sCurrentTargetIndex = 0;
    private static int sCompletedCycles = 0;
    private static long sStartTimeMs = 0;

    private static int sDefaultIntervalMs = 200;
    private static int sTapDurationMs = 25;

    // Stop conditions
    private static int sStopMode = AutoClickUiKit.STOP_MODE_INFINITE;
    private static int sTimerSeconds = 300; // 5 minutes
    private static int sTargetCycles = 10;

    private static final Handler sHandler = new Handler(Looper.getMainLooper());

    public static boolean isToolbarVisible() {
        return sToolbarView != null;
    }

    public static void toggle(Context context) {
        if (isToolbarVisible()) {
            hide(context);
        } else {
            show(context);
        }
    }

    public static void show(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        loadSettings(appCtx);

        if (!AntAutoClickService.isServiceRunning(appCtx)) {
            promptEnableAccessibility(appCtx);
            return;
        }

        Context overlayCtx = OverlayDisplayContext.forDefaultDisplay(appCtx);
        if (sWindowManager == null) {
            sWindowManager = (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE);
        }

        if (sToolbarView == null) {
            createToolbar(overlayCtx);
        }

        if (sTargets.isEmpty()) {
            addTarget(overlayCtx);
        }
    }

    public static void hide(Context context) {
        stopClicking();
        sTargetsHidden = false;
        if (sWindowManager != null) {
            for (TargetMarker marker : sTargets) {
                marker.remove(sWindowManager);
            }
            sTargets.clear();

            if (sToolbarView != null) {
                try {
                    sWindowManager.removeView(sToolbarView);
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "autoclick_toolbar_remove",
                            "AutoClick toolbar removeView failed: " + t.getMessage(),
                            5_000L);
                }
                sToolbarView = null;
            }
        }
    }

    private static void promptEnableAccessibility(Context context) {
        Context dialogCtx = OverlayDisplayContext.forDefaultDisplay(context);
        AlertDialog dialog = new AlertDialog.Builder(dialogCtx != null ? dialogCtx : context)
                .setTitle("Cần bật Hỗ trợ tiếp cận")
                .setMessage("Để sử dụng tính năng Auto Click, vui lòng bật quyền 'Ant Container' trong cài đặt Hỗ trợ tiếp cận (Accessibility).")
                .setPositiveButton("Mở Cài đặt", (d, which) -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(intent);
                    } catch (Throwable t) {
                        LaunchDiagnostics.failure("Failed to open Accessibility settings", t);
                    }
                })
                .setNegativeButton("Hủy", null)
                .create();

        AutoClickUiKit.applyOverlayWindowTypeIfNeeded(dialog, true);
        dialog.show();
    }

    private static void loadSettings(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sDefaultIntervalMs = sp.getInt(KEY_DEFAULT_INTERVAL, 200);
        sTapDurationMs = sp.getInt(KEY_DURATION, 25);
        sStopMode = sp.getInt(KEY_STOP_MODE, AutoClickUiKit.STOP_MODE_INFINITE);
        sTimerSeconds = sp.getInt(KEY_TIMER_SECONDS, 300);
        sTargetCycles = sp.getInt(KEY_TARGET_CYCLES, 10);
    }

    private static void saveSettings(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sp.edit().putInt(KEY_DEFAULT_INTERVAL, sDefaultIntervalMs)
                .putInt(KEY_DURATION, sTapDurationMs)
                .putInt(KEY_STOP_MODE, sStopMode)
                .putInt(KEY_TIMER_SECONDS, sTimerSeconds)
                .putInt(KEY_TARGET_CYCLES, sTargetCycles)
                .apply();
    }

    private static void createToolbar(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout bar = AutoClickUiKit.buildVerticalToolbar(context, density, false,
                new AutoClickUiKit.ToolbarCallbacks() {
                    @Override public void onTogglePlay() { togglePlay(context); }
                    @Override public void onAddTarget() { addTarget(context); }
                    @Override public void onRemoveTarget() { removeTarget(); }
                    @Override public void onToggleTargetsVisibility() { toggleTargetsVisibility(); }
                    @Override public void onOpenSettings() { showStopSettingsDialog(context); }
                    @Override public void onClose() { hide(context); }
                });

        WindowManager.LayoutParams lp = AutoClickUiKit.createOverlayWindowParams(
                Math.round(44 * density),
                WindowManager.LayoutParams.WRAP_CONTENT,
                Math.round(12 * density),
                Math.round(180 * density));

        setupToolbarDrag(bar, lp);

        sToolbarView = bar;
        try {
            sWindowManager.addView(bar, lp);
        } catch (Throwable t) {
            sToolbarView = null;
            LaunchDiagnostics.failure("AutoClick toolbar addView failed", t);
        }
    }

    private static void setupToolbarDrag(View view, WindowManager.LayoutParams lp) {
        view.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float touchX, touchY;
            private boolean isMoving = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = lp.x;
                        initialY = lp.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        isMoving = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - touchX);
                        int dy = (int) (event.getRawY() - touchY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8 || isMoving) {
                            isMoving = true;
                            lp.x = initialX + dx;
                            lp.y = initialY + dy;
                            updateOverlayLayout(sWindowManager, sToolbarView, lp, "autoclick_toolbar_move");
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                        return isMoving;
                }
                return false;
            }
        });
    }

    private static void togglePlay(Context context) {
        if (sIsPlaying) {
            pauseClicking();
        } else {
            startClicking(context);
        }
    }

    private static void startClicking(Context context) {
        if (!AntAutoClickService.isServiceRunning(context)) {
            promptEnableAccessibility(context);
            return;
        }

        if (sTargets.isEmpty()) {
            addTarget(context);
        }

        sIsPlaying = true;
        sCurrentTargetIndex = 0;
        sCompletedCycles = 0;
        sStartTimeMs = System.currentTimeMillis();
        updatePlayButton();

        for (TargetMarker marker : sTargets) {
            marker.setActiveState(sWindowManager, true);
        }

        runClickLoop();
    }

    private static void pauseClicking() {
        sIsPlaying = false;
        sHandler.removeCallbacksAndMessages(null);
        updatePlayButton();

        for (TargetMarker marker : sTargets) {
            marker.setActiveState(sWindowManager, false);
        }
    }

    private static void stopClicking() {
        sIsPlaying = false;
        sHandler.removeCallbacksAndMessages(null);
        updatePlayButton();
    }

    private static void toggleTargetsVisibility() {
        sTargetsHidden = !sTargetsHidden;
        int vis = sTargetsHidden ? View.GONE : View.VISIBLE;
        for (TargetMarker m : sTargets) {
            m.view.setVisibility(vis);
        }
        updatePlayButton();
    }

    private static void updatePlayButton() {
        AutoClickUiKit.updateToolbarVisuals(sToolbarView, sIsPlaying, sTargetsHidden, false);
    }

    private static void runClickLoop() {
        if (!sIsPlaying || sTargets.isEmpty()) return;

        if (AutoClickUiKit.shouldStopLoop(
                sStopMode, sCompletedCycles, sTargetCycles, sStartTimeMs, System.currentTimeMillis(), sTimerSeconds)) {
            pauseClicking();
            return;
        }

        int idx = sCurrentTargetIndex % sTargets.size();
        TargetMarker target = sTargets.get(idx);
        float[] point = target.getCenterPoint();

        AntAutoClickService service = AntAutoClickService.getInstance();
        if (service == null) {
            pauseClicking();
            return;
        }

        service.performTap(point[0], point[1], sTapDurationMs, () -> {
            if (sIsPlaying) {
                sCurrentTargetIndex++;
                if (sCurrentTargetIndex % sTargets.size() == 0) {
                    sCompletedCycles++;
                }
                long delay = Math.max(10, target.intervalMs);
                sHandler.postDelayed(AutoClickManager::runClickLoop, delay);
            }
        });
    }

    private static void addTarget(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        int nextIndex = sTargets.size() + 1;

        int x = Math.round(120 * density + (sTargets.size() * 30 * density));
        int y = Math.round(200 * density + (sTargets.size() * 40 * density));

        TargetMarker marker = new TargetMarker(context, nextIndex, x, y, sDefaultIntervalMs, density);
        sTargets.add(marker);
        marker.addTo(sWindowManager);
    }

    private static void removeTarget() {
        if (sTargets.size() <= 1) {
            return;
        }
        TargetMarker last = sTargets.remove(sTargets.size() - 1);
        last.remove(sWindowManager);
    }

    private static void showTargetSettingsDialog(Context context, TargetMarker target) {
        if (sIsPlaying) pauseClicking();
        float density = context.getResources().getDisplayMetrics().density;
        AutoClickUiKit.showTargetIntervalDialog(
                context,
                density,
                true,
                "Cài đặt điểm ngắm " + target.index,
                target.intervalMs,
                sTargets.size() > 1,
                "Áp dụng cho tất cả điểm ngắm",
                10,
                (parsed, applyAll) -> {
                    target.intervalMs = parsed;
                    sDefaultIntervalMs = parsed;
                    if (applyAll) {
                        for (TargetMarker m : sTargets) {
                            m.intervalMs = parsed;
                        }
                    }
                    saveSettings(context);
                });
    }

    private static void showStopSettingsDialog(Context context) {
        if (sIsPlaying) pauseClicking();
        float density = context.getResources().getDisplayMetrics().density;
        AutoClickUiKit.showStopSettingsDialog(
                context,
                context.getApplicationContext(),
                density,
                true,
                "Cài đặt Auto-Click",
                "Chọn điều kiện dừng auto",
                sStopMode,
                sTimerSeconds,
                sTargetCycles,
                null,
                (mode, sec, cycles) -> {
                    sStopMode = mode;
                    sTimerSeconds = sec;
                    sTargetCycles = cycles;
                    saveSettings(context);
                },
                new AutoClickConfigStore.HostCallbacks() {
                    @Override
                    public AutoClickConfigStore.Config captureCurrentConfig(String configName) {
                        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
                        int sw = Math.max(1, dm.widthPixels);
                        int sh = Math.max(1, dm.heightPixels);
                        List<AutoClickConfigStore.TargetEntry> list = new ArrayList<>();
                        for (TargetMarker m : sTargets) {
                            float[] pt = m.getCenterPoint();
                            list.add(new AutoClickConfigStore.TargetEntry(
                                    Math.max(0.01f, Math.min(0.99f, pt[0] / sw)),
                                    Math.max(0.01f, Math.min(0.99f, pt[1] / sh)),
                                    m.intervalMs));
                        }
                        return new AutoClickConfigStore.Config(configName, sStopMode, sTimerSeconds,
                                sTargetCycles, sDefaultIntervalMs, list);
                    }

                    @Override
                    public void applyConfig(AutoClickConfigStore.Config config) {
                        if (sIsPlaying) pauseClicking();
                        sStopMode = config.stopMode;
                        if (config.timerSeconds > 0) sTimerSeconds = config.timerSeconds;
                        if (config.targetCycles > 0) sTargetCycles = config.targetCycles;
                        if (config.defaultIntervalMs >= 10) sDefaultIntervalMs = config.defaultIntervalMs;
                        for (TargetMarker m : sTargets) {
                            m.remove(sWindowManager);
                        }
                        sTargets.clear();
                        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
                        int half = Math.round(21 * density);
                        if (config.targets.isEmpty()) {
                            addTarget(context);
                        } else {
                            for (int i = 0; i < config.targets.size(); i++) {
                                AutoClickConfigStore.TargetEntry t = config.targets.get(i);
                                int px = Math.round(t.rx * dm.widthPixels) - half;
                                int py = Math.round(t.ry * dm.heightPixels) - half;
                                TargetMarker marker = new TargetMarker(context, i + 1, px, py,
                                        Math.max(10, t.intervalMs), density);
                                if (sTargetsHidden) marker.view.setVisibility(View.GONE);
                                sTargets.add(marker);
                                marker.addTo(sWindowManager);
                            }
                        }
                        saveSettings(context);
                    }

                    @Override
                    public void onDismissDialog() {
                        // Managed by AutoClickUiKit.showStopSettingsDialog
                    }
                });
    }

    /**
     * Represents a single target point marker on the screen.
     */
    private static class TargetMarker {
        final View view;
        final WindowManager.LayoutParams lp;
        final int index;
        final float density;
        final int size;
        int intervalMs;

        TargetMarker(Context context, int index, int startX, int startY, int defaultInterval, float density) {
            this.index = index;
            this.intervalMs = defaultInterval;
            this.density = density;
            this.size = Math.round(42 * density);

            view = AutoClickUiKit.buildTargetBadge(
                    context, index, 14f, density, Math.round(2 * density), false);
            lp = AutoClickUiKit.createOverlayWindowParams(size, size, startX, startY);

            setupTouch(context);
        }

        private void setupTouch(Context context) {
            view.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float touchX, touchY;
                private long downTime;
                private boolean isDragging = false;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (sIsPlaying) return false;

                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = lp.x;
                            initialY = lp.y;
                            touchX = event.getRawX();
                            touchY = event.getRawY();
                            downTime = System.currentTimeMillis();
                            isDragging = false;
                            return true;

                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) (event.getRawX() - touchX);
                            int dy = (int) (event.getRawY() - touchY);
                            if (Math.abs(dx) > 10 || Math.abs(dy) > 10 || isDragging) {
                                isDragging = true;
                                lp.x = initialX + dx;
                                lp.y = initialY + dy;
                                updateOverlayLayout(sWindowManager, view, lp, "autoclick_marker_move");
                            }
                            return true;

                        case MotionEvent.ACTION_UP:
                            long elapsed = System.currentTimeMillis() - downTime;
                            int totalDx = Math.abs((int) (event.getRawX() - touchX));
                            int totalDy = Math.abs((int) (event.getRawY() - touchY));
                            // If user tapped without dragging, open target settings dialog
                            if (!isDragging && totalDx < 12 && totalDy < 12 && elapsed < 400) {
                                showTargetSettingsDialog(context, TargetMarker.this);
                            }
                            return true;
                    }
                    return false;
                }
            });
        }

        void setActiveState(WindowManager wm, boolean active) {
            AutoClickUiKit.styleTargetCircle(view, density, Math.round(2 * density), active);
            if (active) {
                lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            } else {
                lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            }
            updateOverlayLayout(wm, view, lp, "autoclick_marker_active");
        }

        float[] getCenterPoint() {
            return new float[]{lp.x + (size / 2f), lp.y + (size / 2f)};
        }

        void addTo(WindowManager wm) {
            if (wm != null && view != null) {
                try {
                    wm.addView(view, lp);
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "autoclick_marker_add",
                            "AutoClick marker addView failed: " + t.getMessage(),
                            5_000L);
                }
            }
        }

        void remove(WindowManager wm) {
            if (wm != null && view != null) {
                try {
                    wm.removeView(view);
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "autoclick_marker_remove",
                            "AutoClick marker removeView failed: " + t.getMessage(),
                            5_000L);
                }
            }
        }
    }

    private static void updateOverlayLayout(WindowManager wm, View view, WindowManager.LayoutParams lp, String diagKey) {
        if (wm == null || view == null) return;
        try {
            wm.updateViewLayout(view, lp);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    diagKey,
                    "AutoClick updateViewLayout failed (" + diagKey + "): " + t.getMessage(),
                    5_000L);
        }
    }
}
