package vn.antcontainer;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * Shared UI builders & dialogs for all Auto-Clickers (VirtualDisplay, Region
 * Window, Global Screen).
 */
public final class AutoClickUiKit {

    public static final int STOP_MODE_INFINITE = 0;
    public static final int STOP_MODE_TIMER = 1;
    public static final int STOP_MODE_CYCLES = 2;

    public interface ToolbarCallbacks {
        void onTogglePlay();

        void onAddTarget();

        void onRemoveTarget();

        void onToggleTargetsVisibility();

        void onOpenSettings();

        void onClose();
    }

    public interface IntervalSaveCallback {
        void onSave(int intervalMs, boolean applyAll);
    }

    public interface StopSettingsCallback {
        void onSave(int stopMode, int timerSeconds, int targetCycles);
    }

    private AutoClickUiKit() {
    }

    @SuppressWarnings("deprecation")
    public static int getOverlayWindowType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    public static WindowManager.LayoutParams createOverlayWindowParams(int width, int height, int x, int y) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height, getOverlayWindowType(), flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = x;
        lp.y = y;
        return lp;
    }

    public static void applyOverlayWindowTypeIfNeeded(AlertDialog dialog, boolean useOverlayType) {
        if (!useOverlayType || dialog == null || dialog.getWindow() == null)
            return;
        dialog.getWindow().setType(getOverlayWindowType());
    }

    /**
     * Evaluates whether an active auto-click loop should stop based on the selected
     * stop mode.
     */
    public static boolean shouldStopLoop(int stopMode, int completedCycles, int targetCycles,
            long startTimeMs, long nowMs, int timerSeconds) {
        if (stopMode == STOP_MODE_TIMER) {
            long elapsedSeconds = Math.max(0L, nowMs - startTimeMs) / 1000L;
            return elapsedSeconds >= timerSeconds;
        }
        if (stopMode == STOP_MODE_CYCLES) {
            return completedCycles >= targetCycles;
        }
        return false;
    }

    public static TextView buildTargetBadge(Context ctx, int index, float textSizeSp,
            float density, int strokePx, boolean active) {
        TextView tv = new TextView(ctx);
        tv.setText(String.valueOf(index));
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        styleTargetCircle(tv, density, strokePx, active);
        return tv;
    }

    public static void styleTargetCircle(View v, float density, int strokePx, boolean active) {
        if (v == null)
            return;
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor(active ? "#D0065F46" : "#D00F172A"));
        circle.setStroke(Math.max(1, strokePx), Color.parseColor(active ? "#34D399" : "#38BDF8"));
        v.setBackground(circle);
    }

    /**
     * Builds the shared vertical Auto-Click toolbar with consistent button tags.
     */
    public static LinearLayout buildVerticalToolbar(Context ctx, float density, boolean miniStyle,
            ToolbarCallbacks cb) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = miniStyle ? Math.round(2f * density) : Math.round(4f * density);
        int padV = miniStyle ? Math.round(2.5f * density) : Math.round(5f * density);
        bar.setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#EE0F172A"));
        bg.setCornerRadius((miniStyle ? 4f : 8f) * density);
        bg.setStroke(Math.max(1, Math.round((miniStyle ? 0.8f : 1.2f) * density)),
                Color.parseColor("#38BDF8"));
        bar.setBackground(bg);
        bar.setElevation((miniStyle ? 14f : 16f) * density);

        TextView handle = new TextView(ctx);
        handle.setTag("bar_handle");
        handle.setText("⋯");
        handle.setTextColor(Color.parseColor("#94A3B8"));
        handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, miniStyle ? 8f : 11f);
        handle.setTypeface(Typeface.DEFAULT_BOLD);
        handle.setGravity(Gravity.CENTER);
        bar.addView(handle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round((miniStyle ? 8f : 14f) * density)));

        int btnSize = Math.round((miniStyle ? 14f : 26f) * density);
        float textSp = miniStyle ? 7.5f : 12.5f;
        float btnRadius = (miniStyle ? 3f : 6f) * density;
        int topGap = Math.round((miniStyle ? 1.5f : 3.5f) * density);

        addBarBtn(bar, ctx, "▶", "#34D399", "btn_play", btnSize, textSp, btnRadius, topGap, cb::onTogglePlay);
        addBarBtn(bar, ctx, "+", "#38BDF8", "btn_add", btnSize, textSp, btnRadius, topGap, cb::onAddTarget);
        addBarBtn(bar, ctx, "−", "#F87171", "btn_rem", btnSize, textSp, btnRadius, topGap, cb::onRemoveTarget);
        addBarBtn(bar, ctx, "👁", "#94A3B8", "btn_eye", btnSize, textSp, btnRadius, topGap,
                cb::onToggleTargetsVisibility);
        addBarBtn(bar, ctx, "⚙", "#CBD5E1", "btn_settings", btnSize, textSp, btnRadius, topGap, cb::onOpenSettings);
        addBarBtn(bar, ctx, "✕", "#EF4444", "btn_close", btnSize, textSp, btnRadius, topGap, cb::onClose);

        return bar;
    }

    private static void addBarBtn(LinearLayout bar, Context ctx, String icon, String colorHex, String tag,
            int size, float textSp, float radius, int topGap, Runnable onClick) {
        TextView btn = new TextView(ctx);
        btn.setTag(tag);
        btn.setText(icon);
        btn.setTextColor(Color.parseColor(colorHex));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E293B"));
        bg.setCornerRadius(radius);
        btn.setBackground(bg);

        btn.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.topMargin = topGap;
        bar.addView(btn, lp);
    }

    public static void updateToolbarVisuals(View toolbarView, boolean isPlaying, boolean targetsHidden,
            boolean hideExtraWhenPlaying) {
        if (toolbarView == null)
            return;
        TextView playBtn = toolbarView.findViewWithTag("btn_play");
        View addBtn = toolbarView.findViewWithTag("btn_add");
        View remBtn = toolbarView.findViewWithTag("btn_rem");
        TextView eyeBtn = toolbarView.findViewWithTag("btn_eye");
        View setBtn = toolbarView.findViewWithTag("btn_settings");
        View closeBtn = toolbarView.findViewWithTag("btn_close");

        int addRemVis = (isPlaying || targetsHidden) ? View.GONE : View.VISIBLE;
        if (addBtn != null)
            addBtn.setVisibility(addRemVis);
        if (remBtn != null)
            remBtn.setVisibility(addRemVis);

        if (hideExtraWhenPlaying) {
            int otherVis = isPlaying ? View.GONE : View.VISIBLE;
            if (setBtn != null)
                setBtn.setVisibility(otherVis);
            if (closeBtn != null)
                closeBtn.setVisibility(otherVis);
        }

        if (playBtn != null) {
            playBtn.setText(isPlaying ? "⏸" : "▶");
            playBtn.setTextColor(Color.parseColor(isPlaying ? "#FBBF24" : "#34D399"));
        }
        if (eyeBtn != null) {
            eyeBtn.setTextColor(Color.parseColor(targetsHidden ? "#FACC15" : "#94A3B8"));
            eyeBtn.setAlpha(targetsHidden ? 1.0f : 0.75f);
        }
    }

    public static void showTargetIntervalDialog(Context uiCtx, float density, boolean useOverlayType,
            String title, int currentIntervalMs,
            boolean showApplyAll, String applyAllLabel,
            int minIntervalMs, IntervalSaveCallback cb) {
        LinearLayout layout = new LinearLayout(uiCtx);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(18 * density);
        layout.setPadding(pad, pad, pad, pad);

        TextView label = new TextView(uiCtx);
        label.setText("Khoảng cách mỗi lần bấm (mili-giây):");
        label.setTextColor(Color.parseColor("#334155"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        layout.addView(label);

        EditText input = new EditText(uiCtx);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(currentIntervalMs));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setTextColor(Color.parseColor("#0F172A"));
        layout.addView(input);

        CheckBox applyAll = null;
        if (showApplyAll) {
            applyAll = new CheckBox(uiCtx);
            applyAll.setText(applyAllLabel);
            applyAll.setTextColor(Color.parseColor("#475569"));
            applyAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            layout.addView(applyAll);
        }

        final CheckBox finalApplyAll = applyAll;
        AlertDialog dialog = new AlertDialog.Builder(uiCtx)
                .setTitle(title)
                .setView(layout)
                .setPositiveButton("LƯU", (d, which) -> {
                    int parsed = parseSafeInt(input.getText().toString().trim(), -1);
                    if (parsed >= minIntervalMs) {
                        cb.onSave(parsed, finalApplyAll != null && finalApplyAll.isChecked());
                    }
                })
                .setNegativeButton("HỦY", null)
                .create();
        applyOverlayWindowTypeIfNeeded(dialog, useOverlayType);
        dialog.show();
    }

    public static void showStopSettingsDialog(Context uiCtx, Context appCtx, float density,
            boolean useOverlayType, String titleText, String subtitleText,
            int stopMode, int timerSeconds, int targetCycles,
            View extraFooterView,
            StopSettingsCallback stopCb,
            AutoClickConfigStore.HostCallbacks configCallbacks) {
        ScrollView scrollView = new ScrollView(uiCtx);
        scrollView.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(uiCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(18 * density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(uiCtx);
        title.setText(titleText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#0F172A"));
        root.addView(title);

        TextView subtitle = new TextView(uiCtx);
        subtitle.setText(subtitleText);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setTextColor(Color.parseColor("#64748B"));
        subtitle.setPadding(0, Math.round(3 * density), 0, Math.round(10 * density));
        root.addView(subtitle);

        RadioButton rbInfinite = new RadioButton(uiCtx);
        rbInfinite.setText("Chạy vô hạn");
        rbInfinite.setTextColor(Color.parseColor("#0F172A"));
        root.addView(rbInfinite);

        LinearLayout timerHead = new LinearLayout(uiCtx);
        timerHead.setOrientation(LinearLayout.HORIZONTAL);
        timerHead.setGravity(Gravity.CENTER_VERTICAL);
        timerHead.setPadding(0, Math.round(6 * density), 0, 0);

        RadioButton rbTimer = new RadioButton(uiCtx);
        rbTimer.setText("Hẹn giờ:");
        rbTimer.setTextColor(Color.parseColor("#0F172A"));
        timerHead.addView(rbTimer);

        EditText etHours = makeTimeInput(uiCtx, String.format(Locale.US, "%02d", timerSeconds / 3600), density);
        EditText etMinutes = makeTimeInput(uiCtx, String.format(Locale.US, "%02d", (timerSeconds % 3600) / 60),
                density);
        EditText etSeconds = makeTimeInput(uiCtx, String.format(Locale.US, "%02d", timerSeconds % 60), density);
        timerHead.addView(etHours);
        timerHead.addView(makeColon(uiCtx));
        timerHead.addView(etMinutes);
        timerHead.addView(makeColon(uiCtx));
        timerHead.addView(etSeconds);
        root.addView(timerHead);

        LinearLayout cyclesHead = new LinearLayout(uiCtx);
        cyclesHead.setOrientation(LinearLayout.HORIZONTAL);
        cyclesHead.setGravity(Gravity.CENTER_VERTICAL);
        cyclesHead.setPadding(0, Math.round(6 * density), 0, 0);

        RadioButton rbCycles = new RadioButton(uiCtx);
        rbCycles.setText("Số vòng:");
        rbCycles.setTextColor(Color.parseColor("#0F172A"));
        cyclesHead.addView(rbCycles);

        EditText etCycles = new EditText(uiCtx);
        etCycles.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCycles.setText(String.valueOf(targetCycles));
        etCycles.setTextColor(Color.parseColor("#0F172A"));
        etCycles.setGravity(Gravity.CENTER);
        etCycles.setLayoutParams(new LinearLayout.LayoutParams(
                Math.round(60 * density), ViewGroup.LayoutParams.WRAP_CONTENT));
        cyclesHead.addView(etCycles);
        root.addView(cyclesHead);

        AutoClickConfigStore.bindExclusiveRadios(rbInfinite, rbTimer, rbCycles, stopMode,
                etHours, etMinutes, etSeconds, etCycles);

        Runnable commitStopInputs = () -> {
            int mode = STOP_MODE_INFINITE;
            int outTimer = timerSeconds;
            int outCycles = targetCycles;
            if (rbTimer.isChecked()) {
                mode = STOP_MODE_TIMER;
                int total = parseSafeInt(etHours.getText().toString().trim(), 0) * 3600
                        + parseSafeInt(etMinutes.getText().toString().trim(), 0) * 60
                        + parseSafeInt(etSeconds.getText().toString().trim(), 0);
                if (total > 0)
                    outTimer = total;
            } else if (rbCycles.isChecked()) {
                mode = STOP_MODE_CYCLES;
                int c = parseSafeInt(etCycles.getText().toString().trim(), 10);
                if (c > 0)
                    outCycles = c;
            }
            stopCb.onSave(mode, outTimer, outCycles);
        };

        final AlertDialog[] dialogRef = new AlertDialog[1];
        AutoClickConfigStore.attachConfigSection(uiCtx, appCtx, root, density,
                new AutoClickConfigStore.HostCallbacks() {
                    @Override
                    public AutoClickConfigStore.Config captureCurrentConfig(String configName) {
                        commitStopInputs.run();
                        return configCallbacks.captureCurrentConfig(configName);
                    }

                    @Override
                    public void applyConfig(AutoClickConfigStore.Config config) {
                        configCallbacks.applyConfig(config);
                    }

                    @Override
                    public void onDismissDialog() {
                        if (dialogRef[0] != null)
                            dialogRef[0].dismiss();
                    }
                });

        if (extraFooterView != null) {
            root.addView(extraFooterView);
        }

        scrollView.addView(root);
        AlertDialog dialog = new AlertDialog.Builder(uiCtx)
                .setView(scrollView)
                .setPositiveButton("LƯU", (d, which) -> commitStopInputs.run())
                .setNegativeButton("HỦY", null)
                .create();
        dialogRef[0] = dialog;
        applyOverlayWindowTypeIfNeeded(dialog, useOverlayType);
        dialog.show();
    }

    public static int parseSafeInt(String text, int fallback) {
        if (text == null || text.isEmpty())
            return fallback;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static EditText makeTimeInput(Context ctx, String val, float density) {
        EditText et = new EditText(ctx);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(val);
        et.setTextColor(Color.parseColor("#0F172A"));
        et.setGravity(Gravity.CENTER);
        et.setLayoutParams(new LinearLayout.LayoutParams(
                Math.round(42 * density), ViewGroup.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private static TextView makeColon(Context ctx) {
        TextView tv = new TextView(ctx);
        tv.setText(":");
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor("#64748B"));
        tv.setPadding(Math.round(2 * ctx.getResources().getDisplayMetrics().density), 0,
                Math.round(2 * ctx.getResources().getDisplayMetrics().density), 0);
        return tv;
    }
}
