package vn.antcontainer;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;
import java.util.WeakHashMap;

import vn.antcontainer.adb.LocalAdbClient;

/**
 * Region window Auto-Click adapter backed by the shared {@link RegionAutoClickController}.
 */
public class WindowAutoClicker implements RegionAutoClickController.HostAdapter {
    public static final String TAG_BAR = RegionAutoClickController.TAG_BAR;
    public static final String TAG_TARGET = RegionAutoClickController.TAG_TARGET;
    public static final String TAG_TARGET_ACTIVE = RegionAutoClickController.TAG_TARGET_ACTIVE;
    public static final int SOURCE_AUTOCLICK = InputDevice.SOURCE_TOUCHSCREEN | 0x00004000;

    private static final Map<Activity, WindowAutoClicker> sInstances = new WeakHashMap<>();

    private final Activity activity;
    private final FrameLayout decor;
    private final int userId;
    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final View.OnLayoutChangeListener layoutChangeListener;
    private final RegionAutoClickController controller;

    public static void onDestroy(Activity activity) {
        if (activity == null) return;
        WindowAutoClicker inst = sInstances.remove(activity);
        if (inst != null) {
            inst.hide();
        }
    }

    public static WindowAutoClicker get(Activity activity) {
        return sInstances.get(activity);
    }

    public static void toggle(Activity activity, FrameLayout decor, int userId) {
        if (activity == null || decor == null) return;
        WindowAutoClicker inst = sInstances.get(activity);
        if (inst != null && inst.isShowing()) {
            inst.hide();
        } else {
            if (inst == null) {
                inst = new WindowAutoClicker(activity, decor, userId);
                sInstances.put(activity, inst);
            }
            inst.show();
        }
    }

    private WindowAutoClicker(Activity activity, FrameLayout decor, int userId) {
        this.activity = activity;
        this.decor = decor;
        this.userId = userId;
        this.density = decor.getResources().getDisplayMetrics().density;
        this.controller = new RegionAutoClickController(activity, decor, userId, this);
        this.layoutChangeListener = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int oldW = oldRight - oldLeft;
            int oldH = oldBottom - oldTop;
            int newW = right - left;
            int newH = bottom - top;
            if (newW > 0 && newH > 0 && (oldW != newW || oldH != newH || v != decor)) {
                int w = decor.getWidth() > 0 ? decor.getWidth() : newW;
                int h = decor.getHeight() > 0 ? decor.getHeight() : newH;
                onWindowSizeChanged(w, h);
            }
        };
    }

    public boolean isShowing() {
        return controller.isShowing();
    }

    public boolean isPlaying() {
        return controller.isPlaying();
    }

    public void show() {
        decor.removeOnLayoutChangeListener(layoutChangeListener);
        decor.addOnLayoutChangeListener(layoutChangeListener);
        View content = activity.findViewById(android.R.id.content);
        if (content != null) {
            content.removeOnLayoutChangeListener(layoutChangeListener);
            content.addOnLayoutChangeListener(layoutChangeListener);
        }
        controller.show();
    }

    public void hide() {
        decor.removeOnLayoutChangeListener(layoutChangeListener);
        View content = activity.findViewById(android.R.id.content);
        if (content != null) {
            content.removeOnLayoutChangeListener(layoutChangeListener);
        }
        controller.hide();
    }

    public void onWindowSizeChanged(int newW, int newH) {
        if (newW <= 0 || newH <= 0) {
            newW = decor.getWidth();
            newH = decor.getHeight();
        }
        if (newW <= 0 || newH <= 0) return;
        controller.repositionAll(getGameContentBounds());
        controller.saveTargets();
    }

    public Rect getGameContentBounds() {
        View content = activity.findViewById(android.R.id.content);
        if (content != null && content.getWidth() > 0 && content.getHeight() > 0
                && decor.getWidth() > 0 && decor.getHeight() > 0) {
            int left = 0;
            int top = 0;
            View cur = content;
            while (cur != null && cur != decor) {
                left += cur.getLeft();
                top += cur.getTop();
                if (!(cur.getParent() instanceof View)) break;
                cur = (View) cur.getParent();
            }
            if (cur == decor) {
                int right = Math.min(decor.getWidth(), left + content.getWidth());
                int bottom = Math.min(decor.getHeight(), top + content.getHeight());
                if (right > left && bottom > top) {
                    return new Rect(left, top, right, bottom);
                }
            }
        }
        int decorW = decor.getWidth();
        int decorH = decor.getHeight();
        if (decorW <= 0 || decorH <= 0) {
            android.util.DisplayMetrics dm = decor.getResources().getDisplayMetrics();
            decorW = dm.widthPixels;
            decorH = dm.heightPixels;
        }
        return new Rect(0, 0, Math.max(1, decorW), Math.max(1, decorH));
    }

    @Override public Context getUiContext() { return activity; }
    @Override public Context getDialogContext() { return activity; }
    @Override public boolean useOverlayDialog() { return false; }
    @Override public boolean isMiniToolbar() { return true; }
    @Override public int getMinIntervalMs() { return 10; }
    @Override public Rect getContentBounds() { return getGameContentBounds(); }
    @Override public int calculateMarkerSizePx() { return Math.round(28f * density); }
    @Override public float calculateTextSizeSp(int markerSizePx) { return 9.5f; }
    @Override public int calculateStrokePx(int markerSizePx) { return Math.max(1, Math.round(1.5f * density)); }

    @Override
    public boolean canStartPlayback() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    @Override
    public boolean canContinuePlayback() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    @Override
    public void dispatchTap(float rx, float ry, int tapDurationMs, Runnable onComplete) {
        Rect gb = getGameContentBounds();
        float localX = ScrcpyTouchHelper.computeScaledX(gb, rx);
        float localY = ScrcpyTouchHelper.computeScaledY(gb, ry);

        if (LocalAdbClient.getInstance().isConnected()) {
            int vdDisplayId = vn.antcontainer.virtualdisplay.VirtualDisplayManager.getDisplayId(userId);
            if (vdDisplayId > 0) {
                vn.antcontainer.virtualdisplay.VirtualDisplayManager.Session session =
                        vn.antcontainer.virtualdisplay.VirtualDisplayManager.getSession(userId);
                int vdWidth = (session != null && session.width > 0)
                        ? session.width
                        : vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.VIRTUAL_WIDTH;
                int vdHeight = (session != null && session.height > 0)
                        ? session.height
                        : vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT;
                int vx = gb.width() > 0 ? Math.round((localX - gb.left) / gb.width() * vdWidth) : Math.round(localX);
                int vy = gb.height() > 0 ? Math.round((localY - gb.top) / gb.height() * vdHeight) : Math.round(localY);
                LocalAdbClient.getInstance().tap(vdDisplayId, vx, vy);
            } else {
                int[] decorPos = new int[2];
                decor.getLocationOnScreen(decorPos);
                LocalAdbClient.getInstance().tap(Math.round(decorPos[0] + localX), Math.round(decorPos[1] + localY));
            }
            if (onComplete != null) {
                handler.postDelayed(onComplete, Math.max(10, tapDurationMs));
            }
            return;
        }

        ScrcpyTouchHelper.dispatchFingerTap(decor, localX, localY, tapDurationMs, onComplete);
    }

    @Override
    public void onAfterPause() {
        try {
            long now = SystemClock.uptimeMillis();
            MotionEvent cancelEvent = ScrcpyTouchHelper.obtainFingerEvent(now, now, MotionEvent.ACTION_CANCEL, 0, 0);
            cancelEvent.setSource(SOURCE_AUTOCLICK);
            decor.dispatchTouchEvent(cancelEvent);
            cancelEvent.recycle();
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "win_autoclick_cancel",
                    "WindowAutoClicker cancel dispatch failed: " + t.getMessage(),
                    10_000L);
        }
    }

    @Override
    public void onStateChanged(boolean showing, boolean playing) {
        // WindowAutoClicker manages decor children directly
    }

    @Override
    public View buildStopDialogExtraFooter(Context dialogCtx) {
        LinearLayout container = new LinearLayout(dialogCtx);
        container.setOrientation(LinearLayout.VERTICAL);

        View divider = new View(dialogCtx);
        divider.setBackgroundColor(Color.parseColor("#E2E8F0"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(1 * density));
        divLp.topMargin = Math.round(12 * density);
        divLp.bottomMargin = Math.round(10 * density);
        container.addView(divider, divLp);

        LinearLayout adbBox = new LinearLayout(dialogCtx);
        adbBox.setOrientation(LinearLayout.VERTICAL);
        adbBox.setPadding(Math.round(10 * density), Math.round(8 * density),
                Math.round(10 * density), Math.round(8 * density));
        GradientDrawable adbBg = new GradientDrawable();
        adbBg.setColor(Color.parseColor("#F8FAFC"));
        adbBg.setCornerRadius(8 * density);
        adbBg.setStroke(Math.round(1 * density), Color.parseColor("#CBD5E1"));
        adbBox.setBackground(adbBg);

        TextView tvAdbMode = new TextView(dialogCtx);
        boolean isAdb = LocalAdbClient.getInstance().isConnected();
        tvAdbMode.setText(isAdb
                ? "🟢 Chế độ Click: ADB Client (UID 2000 - Bấm nền & xuyên cửa sổ)"
                : "⚪ Chế độ Click: Scrcpy Touch (Bấm nội bộ cửa sổ)");
        tvAdbMode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvAdbMode.setTextColor(Color.parseColor(isAdb ? "#059669" : "#475569"));
        tvAdbMode.setTypeface(Typeface.DEFAULT_BOLD);
        adbBox.addView(tvAdbMode);

        TextView btnOpenAdb = new TextView(dialogCtx);
        btnOpenAdb.setText("🔌 Cấu hình ADB Client (Không cần PC)...");
        btnOpenAdb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnOpenAdb.setTextColor(Color.parseColor("#2563EB"));
        btnOpenAdb.setPadding(0, Math.round(6 * density), 0, 0);
        btnOpenAdb.setOnClickListener(v -> vn.antcontainer.adb.AdbManagerDialog.show(activity));
        adbBox.addView(btnOpenAdb);

        container.addView(adbBox);
        return container;
    }
}
