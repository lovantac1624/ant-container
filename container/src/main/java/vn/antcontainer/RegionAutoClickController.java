package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared normalized FrameLayout Auto-Click core controller backing both
 * VirtualDisplayAutoClicker
 * and WindowAutoClicker.
 */
public final class RegionAutoClickController {

    public static final String TAG_BAR = "ant_win_ac_bar";
    public static final String TAG_TARGET = "ant_win_ac_target";
    public static final String TAG_TARGET_ACTIVE = "ant_win_ac_target_active";

    public interface HostAdapter {
        Context getUiContext();

        Context getDialogContext();

        boolean useOverlayDialog();

        boolean isMiniToolbar();

        int getMinIntervalMs();

        Rect getContentBounds();

        int calculateMarkerSizePx();

        float calculateTextSizeSp(int markerSizePx);

        int calculateStrokePx(int markerSizePx);

        boolean canStartPlayback();

        boolean canContinuePlayback();

        void dispatchTap(float rx, float ry, int tapDurationMs, Runnable onComplete);

        void onAfterPause();

        void onStateChanged(boolean showing, boolean playing);

        View buildStopDialogExtraFooter(Context dialogCtx);
    }

    private final Context appCtx;
    private final FrameLayout container;
    private final int regionId;
    private final float density;
    private final HostAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View toolbarView;
    private final List<TargetMarker> targets = new ArrayList<>();
    private boolean isShowing = false;
    private boolean isPlaying = false;
    private boolean targetsHidden = false;
    private int currentTargetIndex = 0;
    private int completedCycles = 0;
    private long startTimeMs = 0L;

    private int defaultIntervalMs = 200;
    private int tapDurationMs = 25;
    private int stopMode = AutoClickUiKit.STOP_MODE_INFINITE;
    private int timerSeconds = 300;
    private int targetCycles = 10;

    private final Runnable clickLoopRunnable = this::runClickLoop;

    public RegionAutoClickController(Context context, FrameLayout container, int regionId, HostAdapter adapter) {
        this.appCtx = context.getApplicationContext();
        this.container = container;
        this.regionId = regionId;
        this.density = container.getResources().getDisplayMetrics().density;
        this.adapter = adapter;
        loadSettings();
    }

    public boolean isShowing() {
        return isShowing && toolbarView != null;
    }

    public boolean isPlaying() {
        return isPlaying;
    }

    public void setShowContainerVisibility(boolean makeVisible) {
        container.setVisibility(makeVisible ? View.VISIBLE : View.GONE);
    }

    public void toggle() {
        if (isShowing()) {
            hide();
        } else {
            show();
        }
    }

    public void show() {
        isShowing = true;
        container.setVisibility(View.VISIBLE);
        if (toolbarView == null) {
            createToolbar();
        }
        if (targets.isEmpty()) {
            if (container.getWidth() > 0 && container.getHeight() > 0) {
                loadSavedTargetsOrAddDefault();
            } else {
                container.post(() -> {
                    if (isShowing && targets.isEmpty()) {
                        loadSavedTargetsOrAddDefault();
                    }
                });
            }
        } else {
            Rect gb = adapter.getContentBounds();
            repositionAll(gb);
        }
        adapter.onStateChanged(isShowing, isPlaying);
    }

    public void hide() {
        if (!isShowing && !isPlaying && toolbarView == null)
            return;
        pause();
        isShowing = false;
        targetsHidden = false;
        for (TargetMarker m : targets) {
            container.removeView(m.view);
        }
        targets.clear();
        if (toolbarView != null) {
            container.removeView(toolbarView);
            toolbarView = null;
        }
        adapter.onStateChanged(false, false);
    }

    public void destroy() {
        pause();
        isShowing = false;
        targetsHidden = false;
        targets.clear();
        toolbarView = null;
        handler.removeCallbacksAndMessages(null);
    }

    public void togglePlay() {
        if (isPlaying)
            pause();
        else
            play();
    }

    public void play() {
        if (targets.isEmpty()) {
            addNewTarget();
        }
        if (!adapter.canStartPlayback()) {
            return;
        }
        isPlaying = true;
        currentTargetIndex = 0;
        completedCycles = 0;
        startTimeMs = System.currentTimeMillis();
        updateToolbarUi();
        for (TargetMarker m : targets) {
            m.setActiveState(true);
        }
        adapter.onStateChanged(isShowing, isPlaying);
        runClickLoop();
    }

    public void pause() {
        if (!isPlaying && currentTargetIndex == 0) {
            adapter.onAfterPause();
            return;
        }
        isPlaying = false;
        handler.removeCallbacks(clickLoopRunnable);
        adapter.onAfterPause();
        updateToolbarUi();
        for (TargetMarker m : targets) {
            m.setActiveState(false);
        }
        adapter.onStateChanged(isShowing, isPlaying);
    }

    public void repositionAll(Rect gb) {
        if (gb == null)
            gb = adapter.getContentBounds();
        if (gb.width() <= 0 || gb.height() <= 0)
            return;

        for (TargetMarker m : targets) {
            applyTargetPosition(m, gb);
        }
        if (toolbarView != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) toolbarView.getLayoutParams();
            if (lp != null) {
                int barW = toolbarView.getWidth() > 0 ? toolbarView.getWidth() : Math.round(28 * density);
                int barH = toolbarView.getHeight() > 0 ? toolbarView.getHeight() : Math.round(150 * density);
                int minLeft = gb.left;
                int maxLeft = Math.max(minLeft, gb.right - barW);
                int minTop = gb.top;
                int maxTop = Math.max(minTop, gb.bottom - barH);
                int newLeft = Math.max(minLeft, Math.min(maxLeft, lp.leftMargin));
                int newTop = Math.max(minTop, Math.min(maxTop, lp.topMargin));
                if (newLeft != lp.leftMargin || newTop != lp.topMargin) {
                    lp.leftMargin = newLeft;
                    lp.topMargin = newTop;
                    toolbarView.setLayoutParams(lp);
                }
            }
        }
    }

    private void runClickLoop() {
        if (!isPlaying || targets.isEmpty())
            return;
        if (!adapter.canContinuePlayback()) {
            pause();
            return;
        }
        if (AutoClickUiKit.shouldStopLoop(
                stopMode, completedCycles, targetCycles, startTimeMs, System.currentTimeMillis(), timerSeconds)) {
            pause();
            return;
        }

        TargetMarker target = targets.get(currentTargetIndex % targets.size());
        Runnable nextStep = () -> {
            if (!isPlaying)
                return;
            currentTargetIndex++;
            if (currentTargetIndex % targets.size() == 0) {
                completedCycles++;
            }
            handler.postDelayed(clickLoopRunnable, Math.max(adapter.getMinIntervalMs(), target.intervalMs));
        };
        adapter.dispatchTap(target.rx, target.ry, tapDurationMs, nextStep);
    }

    private void createToolbar() {
        boolean mini = adapter.isMiniToolbar();
        LinearLayout bar = AutoClickUiKit.buildVerticalToolbar(adapter.getUiContext(), density, mini,
                new AutoClickUiKit.ToolbarCallbacks() {
                    @Override
                    public void onTogglePlay() {
                        togglePlay();
                    }

                    @Override
                    public void onAddTarget() {
                        addNewTarget();
                    }

                    @Override
                    public void onRemoveTarget() {
                        removeTarget();
                    }

                    @Override
                    public void onToggleTargetsVisibility() {
                        toggleTargetsVisibility();
                    }

                    @Override
                    public void onOpenSettings() {
                        openStopSettingsDialog();
                    }

                    @Override
                    public void onClose() {
                        hide();
                    }
                });
        bar.setTag(TAG_BAR);

        Rect gb = adapter.getContentBounds();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Math.max(0, gb.left + Math.round((mini ? 4 : 8) * density));
        lp.topMargin = Math.max(0, gb.top + Math.round((mini ? 24 : 8) * density));

        View handle = bar.findViewWithTag("bar_handle");
        setupToolbarDrag(bar, handle, lp);

        toolbarView = bar;
        container.addView(bar, lp);
        updateToolbarUi();
    }

    private void setupToolbarDrag(View bar, View handle, FrameLayout.LayoutParams lp) {
        final int touchSlop = Math.max(4, ViewConfiguration.get(appCtx).getScaledTouchSlop() / 2);
        View.OnTouchListener drag = new View.OnTouchListener() {
            private int initialX, initialY;
            private float touchX, touchY;
            private boolean isMoving = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = lp.leftMargin;
                        initialY = lp.topMargin;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        isMoving = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - touchX);
                        int dy = (int) (event.getRawY() - touchY);
                        if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop || isMoving) {
                            isMoving = true;
                            Rect gb = adapter.getContentBounds();
                            int minLeft = gb.left;
                            int maxLeft = Math.max(minLeft, gb.right - bar.getWidth());
                            int minTop = gb.top;
                            int maxTop = Math.max(minTop, gb.bottom - bar.getHeight());
                            lp.leftMargin = Math.max(minLeft, Math.min(maxLeft, initialX + dx));
                            lp.topMargin = Math.max(minTop, Math.min(maxTop, initialY + dy));
                            bar.setLayoutParams(lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                }
                return false;
            }
        };
        bar.setOnTouchListener(drag);
        if (handle != null)
            handle.setOnTouchListener(drag);
    }

    private void toggleTargetsVisibility() {
        targetsHidden = !targetsHidden;
        int vis = targetsHidden ? View.GONE : View.VISIBLE;
        for (TargetMarker m : targets) {
            m.view.setVisibility(vis);
        }
        updateToolbarUi();
    }

    private void updateToolbarUi() {
        AutoClickUiKit.updateToolbarVisuals(toolbarView, isPlaying, targetsHidden, true);
    }

    private void addNewTarget() {
        float nextRx = 0.5f;
        float nextRy = 0.5f;
        if (!targets.isEmpty()) {
            TargetMarker last = targets.get(targets.size() - 1);
            nextRx = Math.min(0.92f, last.rx + 0.08f);
            nextRy = Math.min(0.92f, last.ry + 0.08f);
        }
        addTargetWithRatio(nextRx, nextRy, defaultIntervalMs);
        saveTargets();
    }

    private void addTargetWithRatio(float rx, float ry, int interval) {
        TargetMarker m = new TargetMarker(targets.size() + 1, rx, ry, interval);
        m.view.setVisibility(targetsHidden ? View.GONE : View.VISIBLE);
        targets.add(m);
        container.addView(m.view, m.lp);
        Rect gb = adapter.getContentBounds();
        if (gb.width() > 0 && gb.height() > 0) {
            applyTargetPosition(m, gb);
        }
    }

    private void removeTarget() {
        if (targets.size() <= 1)
            return;
        TargetMarker last = targets.remove(targets.size() - 1);
        container.removeView(last.view);
        saveTargets();
    }

    private void applyTargetPosition(TargetMarker m, Rect gb) {
        if (gb == null)
            gb = adapter.getContentBounds();
        int cW = Math.max(1, gb.width());
        int cH = Math.max(1, gb.height());
        int newSize = adapter.calculateMarkerSizePx();
        m.updateSize(newSize);

        int cx = Math.round(gb.left + m.rx * cW);
        int cy = Math.round(gb.top + m.ry * cH);
        int left = Math.round(cx - (newSize / 2f));
        int top = Math.round(cy - (newSize / 2f));

        left = Math.max(gb.left, Math.min(Math.max(gb.left, gb.right - newSize), left));
        top = Math.max(gb.top, Math.min(Math.max(gb.top, gb.bottom - newSize), top));
        m.lp.leftMargin = left;
        m.lp.topMargin = top;
        m.view.setLayoutParams(m.lp);
    }

    private void openTargetIntervalDialog(TargetMarker target) {
        if (isPlaying)
            pause();
        int minMs = adapter.getMinIntervalMs();
        AutoClickUiKit.showTargetIntervalDialog(
                adapter.getDialogContext(),
                density,
                adapter.useOverlayDialog(),
                "Vùng " + regionId + " - Điểm " + target.index,
                target.intervalMs,
                targets.size() > 1,
                "Áp dụng cho tất cả điểm trong vùng này",
                minMs,
                (parsed, applyAll) -> {
                    target.intervalMs = parsed;
                    defaultIntervalMs = parsed;
                    if (applyAll) {
                        for (TargetMarker m : targets) {
                            m.intervalMs = parsed;
                        }
                    }
                    saveSettings();
                    saveTargets();
                });
    }

    private void openStopSettingsDialog() {
        if (isPlaying)
            pause();
        Context dialogCtx = adapter.getDialogContext();
        AutoClickUiKit.showStopSettingsDialog(
                dialogCtx,
                appCtx,
                density,
                adapter.useOverlayDialog(),
                "Cài đặt Auto-Click (Vùng " + regionId + ")",
                "Chọn điều kiện dừng cho vùng này",
                stopMode,
                timerSeconds,
                targetCycles,
                adapter.buildStopDialogExtraFooter(dialogCtx),
                (mode, sec, cycles) -> {
                    stopMode = mode;
                    timerSeconds = sec;
                    targetCycles = cycles;
                    saveSettings();
                },
                new AutoClickConfigStore.HostCallbacks() {
                    @Override
                    public AutoClickConfigStore.Config captureCurrentConfig(String configName) {
                        List<AutoClickConfigStore.TargetEntry> list = new ArrayList<>();
                        for (TargetMarker m : targets) {
                            list.add(new AutoClickConfigStore.TargetEntry(m.rx, m.ry, m.intervalMs));
                        }
                        return new AutoClickConfigStore.Config(configName, stopMode, timerSeconds,
                                targetCycles, defaultIntervalMs, list);
                    }

                    @Override
                    public void applyConfig(AutoClickConfigStore.Config config) {
                        if (isPlaying)
                            pause();
                        int minMs = adapter.getMinIntervalMs();
                        stopMode = config.stopMode;
                        if (config.timerSeconds > 0)
                            timerSeconds = config.timerSeconds;
                        if (config.targetCycles > 0)
                            targetCycles = config.targetCycles;
                        if (config.defaultIntervalMs >= minMs)
                            defaultIntervalMs = config.defaultIntervalMs;
                        for (TargetMarker m : targets) {
                            container.removeView(m.view);
                        }
                        targets.clear();
                        if (config.targets.isEmpty()) {
                            addTargetWithRatio(0.5f, 0.5f, defaultIntervalMs);
                        } else {
                            for (AutoClickConfigStore.TargetEntry t : config.targets) {
                                addTargetWithRatio(
                                        Math.max(0.01f, Math.min(0.99f, t.rx)),
                                        Math.max(0.01f, Math.min(0.99f, t.ry)),
                                        Math.max(minMs, t.intervalMs));
                            }
                        }
                        saveSettings();
                        saveTargets();
                    }

                    @Override
                    public void onDismissDialog() {
                        // Managed by AutoClickUiKit.showStopSettingsDialog
                    }
                });
    }

    public void loadSettings() {
        SharedPreferences sp = appCtx.getSharedPreferences("autoclick_region_" + regionId, Context.MODE_PRIVATE);
        defaultIntervalMs = sp.getInt("default_interval", 200);
        tapDurationMs = sp.getInt("tap_duration", 25);
        stopMode = sp.getInt("stop_mode", AutoClickUiKit.STOP_MODE_INFINITE);
        timerSeconds = sp.getInt("timer_seconds", 300);
        targetCycles = sp.getInt("target_cycles", 10);
    }

    private void saveSettings() {
        appCtx.getSharedPreferences("autoclick_region_" + regionId, Context.MODE_PRIVATE).edit()
                .putInt("default_interval", defaultIntervalMs)
                .putInt("tap_duration", tapDurationMs)
                .putInt("stop_mode", stopMode)
                .putInt("timer_seconds", timerSeconds)
                .putInt("target_cycles", targetCycles)
                .apply();
    }

    public void saveTargets() {
        SharedPreferences.Editor ed = appCtx.getSharedPreferences("autoclick_region_" + regionId, Context.MODE_PRIVATE)
                .edit();
        ed.putInt("target_count", targets.size());
        for (int i = 0; i < targets.size(); i++) {
            TargetMarker m = targets.get(i);
            ed.putFloat("target_rx_" + i, m.rx);
            ed.putFloat("target_ry_" + i, m.ry);
            ed.putInt("target_interval_" + i, m.intervalMs);
        }
        ed.apply();
    }

    private void loadSavedTargetsOrAddDefault() {
        SharedPreferences sp = appCtx.getSharedPreferences("autoclick_region_" + regionId, Context.MODE_PRIVATE);
        int count = sp.getInt("target_count", 0);
        if (count > 0) {
            for (int i = 0; i < count; i++) {
                float rx = Math.max(0.01f, Math.min(0.99f, sp.getFloat("target_rx_" + i, 0.5f)));
                float ry = Math.max(0.01f, Math.min(0.99f, sp.getFloat("target_ry_" + i, 0.5f)));
                int interval = sp.getInt("target_interval_" + i, defaultIntervalMs);
                addTargetWithRatio(rx, ry, interval);
            }
        } else {
            addTargetWithRatio(0.5f, 0.5f, defaultIntervalMs);
        }
    }

    private final class TargetMarker {
        final TextView view;
        final FrameLayout.LayoutParams lp;
        final int index;
        int size;
        int intervalMs;
        float rx;
        float ry;

        TargetMarker(int index, float rx, float ry, int interval) {
            this.index = index;
            this.rx = rx;
            this.ry = ry;
            this.intervalMs = interval;
            this.size = adapter.calculateMarkerSizePx();

            view = new TextView(adapter.getUiContext()) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent event) {
                    if (isPlaying)
                        return false;
                    return super.dispatchTouchEvent(event);
                }
            };
            view.setTag(TAG_TARGET);
            view.setText(String.valueOf(index));
            view.setTextColor(Color.WHITE);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, adapter.calculateTextSizeSp(size));
            view.setTypeface(Typeface.DEFAULT_BOLD);
            view.setGravity(Gravity.CENTER);
            view.setIncludeFontPadding(false);
            view.setPadding(0, 0, 0, 0);
            view.setElevation(12 * density);
            AutoClickUiKit.styleTargetCircle(view, density, adapter.calculateStrokePx(size), false);

            lp = new FrameLayout.LayoutParams(size, size);
            lp.gravity = Gravity.TOP | Gravity.START;
            setupDrag();
        }

        void updateSize(int newSize) {
            if (size == newSize && lp.width == newSize && lp.height == newSize)
                return;
            size = newSize;
            lp.width = newSize;
            lp.height = newSize;
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, adapter.calculateTextSizeSp(newSize));
            AutoClickUiKit.styleTargetCircle(view, density, adapter.calculateStrokePx(newSize), isPlaying);
        }

        void setActiveState(boolean active) {
            AutoClickUiKit.styleTargetCircle(view, density, adapter.calculateStrokePx(size), active);
            view.setTag(active ? TAG_TARGET_ACTIVE : TAG_TARGET);
            view.setClickable(!active);
            view.setFocusable(!active);
        }

        private void setupDrag() {
            final int touchSlop = ViewConfiguration.get(appCtx).getScaledTouchSlop();
            view.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float touchX, touchY;
                private long downTime;
                private boolean isDragging = false;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (isPlaying)
                        return false;
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = lp.leftMargin;
                            initialY = lp.topMargin;
                            touchX = event.getRawX();
                            touchY = event.getRawY();
                            downTime = System.currentTimeMillis();
                            isDragging = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) (event.getRawX() - touchX);
                            int dy = (int) (event.getRawY() - touchY);
                            if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop || isDragging) {
                                isDragging = true;
                                Rect gb = adapter.getContentBounds();
                                int cW = Math.max(1, gb.width());
                                int cH = Math.max(1, gb.height());
                                int mw = view.getWidth() > 0 ? view.getWidth() : size;
                                int mh = view.getHeight() > 0 ? view.getHeight() : size;
                                int minLeft = gb.left;
                                int maxLeft = Math.max(minLeft, gb.right - mw);
                                int minTop = gb.top;
                                int maxTop = Math.max(minTop, gb.bottom - mh);
                                lp.leftMargin = Math.max(minLeft, Math.min(maxLeft, initialX + dx));
                                lp.topMargin = Math.max(minTop, Math.min(maxTop, initialY + dy));
                                view.setLayoutParams(lp);
                                rx = Math.max(0.01f, Math.min(0.99f, (lp.leftMargin - gb.left + mw / 2f) / (float) cW));
                                ry = Math.max(0.01f, Math.min(0.99f, (lp.topMargin - gb.top + mh / 2f) / (float) cH));
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                            long elapsed = System.currentTimeMillis() - downTime;
                            if (!isDragging && elapsed < 500) {
                                openTargetIntervalDialog(TargetMarker.this);
                            } else if (isDragging) {
                                Rect gb = adapter.getContentBounds();
                                int cW = Math.max(1, gb.width());
                                int cH = Math.max(1, gb.height());
                                int mw = view.getWidth() > 0 ? view.getWidth() : size;
                                int mh = view.getHeight() > 0 ? view.getHeight() : size;
                                rx = Math.max(0.01f, Math.min(0.99f, (lp.leftMargin - gb.left + mw / 2f) / (float) cW));
                                ry = Math.max(0.01f, Math.min(0.99f, (lp.topMargin - gb.top + mh / 2f) / (float) cH));
                                saveTargets();
                            }
                            return true;
                    }
                    return false;
                }
            });
        }
    }
}
