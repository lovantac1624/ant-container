package vn.antcontainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Hộp thoại Cài đặt nhanh mở từ nút ⚙ cạnh nút Nhật ký trên menu nổi.
 *
 * <p>Chứa công tắc bật/tắt chế độ mở dạng cửa sổ cho danh sách vùng chưa mở (bật = cửa sổ nổi,
 * tắt = toàn màn hình) cùng 2 chức năng Export và Import sao lưu dữ liệu.</p>
 */
public final class FloatingSettingsDialog {

    public static final String KEY_UNOPENED_WINDOWED_MODE = "unopened_windowed_mode";
    private static final String PREFS_REGIONS = "regions_v1";

    private static WeakReference<AlertDialog> sActiveDialog = new WeakReference<>(null);

    private FloatingSettingsDialog() {}

    public static boolean isUnopenedWindowedMode(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_UNOPENED_WINDOWED_MODE, false);
    }

    public static boolean setUnopenedWindowedMode(Context context, boolean windowed) {
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE);
        boolean saved = prefs.edit().putBoolean(KEY_UNOPENED_WINDOWED_MODE, windowed).commit();
        LaunchDiagnostics.record("Settings updated: unopened_windowed_mode=" + windowed
                + "; saved=" + saved);
        return saved;
    }

    static String formatWindowedModeSubtitle(boolean windowed) {
        return windowed
                ? "Đang bật · Chạm vùng chưa mở sẽ mở dạng cửa sổ"
                : "Đang tắt · Chạm vùng chưa mở sẽ mở toàn màn hình";
    }

    static String formatUnopenedSectionHeader(int count, boolean windowed) {
        String modeLabel = windowed ? "Cửa sổ" : "Toàn màn";
        return "CHƯA MỞ (" + count + ") · " + modeLabel;
    }

    public interface RenameCallback {
        void onRenamed(String newName);
    }

    /**
     * Hiện bảng tùy chọn nhanh nổi (Đổi tên / Tạo icon / Xóa vùng) khi người dùng giữ yên vào một
     * ô viên thuốc trong danh sách chưa mở.
     */
    public static void showRegionQuickActions(Context context, int regionId, String currentName,
                                              Runnable onDismissMenu, RenameCallback onRenamed) {
        if (context == null || regionId <= 0) return;
        Context appCtx = context.getApplicationContext();
        boolean canOverlay = Settings.canDrawOverlays(appCtx);
        boolean useOverlay = canOverlay
                && (!(context instanceof Activity) || VirtualDisplayOverlayWindow.getFirstRunningRegion() > 0);
        if (!useOverlay && context instanceof Activity) {
            Activity act = (Activity) context;
            if (act.isFinishing() || act.isDestroyed()) return;
        }

        dismissActive();
        Context dialogCtx = useOverlay
                ? new ContextThemeWrapper(
                        OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                : context;

        float density = dialogCtx.getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * density);
        int itemGap = Math.round(8 * density);

        LinearLayout root = new LinearLayout(dialogCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(8 * density), pad, Math.round(4 * density));

        final AlertDialog[] dialogRef = new AlertDialog[1];

        LinearLayout renameCard = buildActionCard(
                dialogCtx,
                "\u270E  Đổi tên",
                "Thay đổi tên hiển thị của vùng này",
                "#34D399",
                "#112824",
                "#1F4B43",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    showRenameDialog(context, appCtx, useOverlay, regionId, currentName, onRenamed);
                });
        LinearLayout.LayoutParams cardLp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp1.bottomMargin = itemGap;
        root.addView(renameCard, cardLp1);

        LinearLayout shortcutCard = buildActionCard(
                dialogCtx,
                "↗  Tạo icon ngoài màn hình",
                "Ghim lối tắt mở trực tiếp vùng này ra màn hình chính",
                "#60A5FA",
                "#132236",
                "#254364",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    if (onDismissMenu != null) onDismissMenu.run();
                    context.startActivity(MainActivity.regionActionIntent(context, regionId, false));
                });
        LinearLayout.LayoutParams cardLp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp2.bottomMargin = itemGap;
        root.addView(shortcutCard, cardLp2);

        LinearLayout deleteCard = buildActionCard(
                dialogCtx,
                "🗑  Xóa vùng",
                "Xóa dữ liệu và tài khoản của vùng này khỏi máy",
                "#FCA5A5",
                "#2C1A24",
                "#53293A",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    if (onDismissMenu != null) onDismissMenu.run();
                    context.startActivity(MainActivity.regionActionIntent(context, regionId, true));
                });
        root.addView(deleteCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle(currentName != null && !currentName.isEmpty() ? currentName : ("ACC " + regionId))
                .setView(root)
                .setNegativeButton("Đóng", null)
                .create();
        dialogRef[0] = dialog;

        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        dialog.setOnDismissListener(d -> {
            if (sActiveDialog.get() == dialog) {
                sActiveDialog.clear();
            }
        });
        try {
            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);
        } catch (Throwable err) {
            LaunchDiagnostics.record("Region quick action dialog failed: "
                    + err.getClass().getSimpleName() + ": " + err.getMessage());
        }
    }

    private static void showRenameDialog(Context hostContext, Context appCtx, boolean useOverlay,
                                         int regionId, String currentName, RenameCallback onRenamed) {
        dismissActive();
        Context dialogCtx = useOverlay
                ? new ContextThemeWrapper(
                        OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                : hostContext;

        float density = dialogCtx.getResources().getDisplayMetrics().density;
        int hPad = Math.round(16 * density);
        int vPad = Math.round(10 * density);

        LinearLayout container = new LinearLayout(dialogCtx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(hPad, vPad, hPad, Math.round(4 * density));

        EditText input = new EditText(dialogCtx);
        input.setSingleLine(true);
        input.setText(currentName != null ? currentName : ("ACC " + regionId));
        input.setTextColor(Color.WHITE);
        input.setHint("Nhập tên mới");
        input.setHintTextColor(Color.parseColor("#64748B"));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.selectAll();
        container.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle("Đổi tên vùng")
                .setView(container)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Lưu", null)
                .create();

        Runnable commit = () -> {
            String value = input.getText().toString().trim();
            if (!MainActivity.renameRegion(appCtx, regionId, value)) {
                input.setError("Nhập tên hợp lệ.");
                return;
            }
            dialog.dismiss();
            if (onRenamed != null) {
                onRenamed.onRenamed(value);
            }
        };

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            commit.run();
            return true;
        });

        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.setOnShowListener(d -> {
            if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> commit.run());
            }
            input.requestFocus();
        });
        dialog.setOnDismissListener(d -> {
            if (sActiveDialog.get() == dialog) {
                sActiveDialog.clear();
            }
        });
        try {
            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);
        } catch (Throwable err) {
            LaunchDiagnostics.record("Region rename dialog failed: "
                    + err.getClass().getSimpleName() + ": " + err.getMessage());
        }
    }

    public static void show(Context context, int runningCount,
                            Runnable onDismissMenu, Runnable onSettingsChanged) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        boolean canOverlay = Settings.canDrawOverlays(appCtx);
        boolean useOverlay = canOverlay
                && (!(context instanceof Activity) || VirtualDisplayOverlayWindow.getFirstRunningRegion() > 0);
        if (!useOverlay && context instanceof Activity) {
            Activity act = (Activity) context;
            if (act.isFinishing() || act.isDestroyed()) return;
        }

        dismissActive();
        Context dialogCtx = useOverlay
                ? new ContextThemeWrapper(
                        OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                : context;

        float density = dialogCtx.getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * density);
        int gap = Math.round(8 * density);

        ScrollView scrollView = new ScrollView(dialogCtx);
        LinearLayout root = new LinearLayout(dialogCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(8 * density), pad, Math.round(4 * density));
        scrollView.addView(root);

        // 0. Trạng thái RAM & zRAM + nút dọn RAM nền ngay
        RegionMemoryOptimizer.DeviceMemoryInfo initialMem = RegionMemoryOptimizer.readDeviceMemoryInfo();
        LinearLayout memCard = buildCardContainer(dialogCtx, "#101B2B", "#22344D", density);
        memCard.setOrientation(LinearLayout.VERTICAL);

        TextView memText = new TextView(dialogCtx);
        memText.setText(RegionMemoryOptimizer.formatMemorySummary(initialMem));
        memText.setTextColor(Color.parseColor("#CBD5E1"));
        memText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        memText.setTypeface(Typeface.DEFAULT_BOLD);
        memCard.addView(memText);

        TextView trimBtn = new TextView(dialogCtx);
        trimBtn.setText("🧹  Dọn RAM nền ngay (GMS + Cache)");
        trimBtn.setTextColor(Color.parseColor("#38BDF8"));
        trimBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        trimBtn.setTypeface(Typeface.DEFAULT_BOLD);
        trimBtn.setGravity(Gravity.CENTER);
        trimBtn.setPadding(Math.round(8 * density), Math.round(6 * density),
                Math.round(8 * density), Math.round(6 * density));
        GradientDrawable trimBg = new GradientDrawable();
        trimBg.setColor(Color.parseColor("#16283E"));
        trimBg.setCornerRadius(8 * density);
        trimBtn.setBackground(trimBg);
        trimBtn.setOnClickListener(v -> {
            trimBtn.setEnabled(false);
            trimBtn.setText("Đang dọn RAM nền…");
            RegionMemoryOptimizer.trimAllBackgroundNow(appCtx, () -> {
                memText.setText(RegionMemoryOptimizer.formatMemorySummary(
                        RegionMemoryOptimizer.readDeviceMemoryInfo()));
                trimBtn.setText("✓  Đã dọn RAM nền");
                trimBtn.setEnabled(true);
            });
        });
        LinearLayout.LayoutParams trimLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trimLp.topMargin = Math.round(6 * density);
        memCard.addView(trimBtn, trimLp);

        LinearLayout.LayoutParams memLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        memLp.bottomMargin = gap;
        root.addView(memCard, memLp);

        root.addView(buildSectionLabel(dialogCtx, "HIỂN THỊ", density, gap));

        // 1. Công tắc chế độ cửa sổ cho danh sách chưa mở
        boolean initialWindowed = isUnopenedWindowedMode(appCtx);
        LinearLayout modeCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        modeCard.setOrientation(LinearLayout.HORIZONTAL);
        modeCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout modeTextCol = new LinearLayout(dialogCtx);
        modeTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView modeTitle = new TextView(dialogCtx);
        modeTitle.setText("🖥  Chế độ cửa sổ");
        modeTitle.setTextColor(Color.WHITE);
        modeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        modeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        modeTextCol.addView(modeTitle);

        TextView modeSub = new TextView(dialogCtx);
        modeSub.setText(formatWindowedModeSubtitle(initialWindowed));
        modeSub.setTextColor(Color.parseColor(initialWindowed ? "#38BDF8" : "#94A3B8"));
        modeSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        modeSub.setPadding(0, Math.round(2 * density), 0, 0);
        modeTextCol.addView(modeSub);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(Math.round(8 * density));
        modeCard.addView(modeTextCol, textLp);

        Switch modeSwitch = new Switch(dialogCtx);
        modeSwitch.setChecked(initialWindowed);
        modeSwitch.setContentDescription("Bật hoặc tắt chế độ cửa sổ cho danh sách chưa mở");
        modeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            setUnopenedWindowedMode(appCtx, isChecked);
            modeSub.setText(formatWindowedModeSubtitle(isChecked));
            modeSub.setTextColor(Color.parseColor(isChecked ? "#38BDF8" : "#94A3B8"));
            if (onSettingsChanged != null) {
                onSettingsChanged.run();
            }
        });
        modeCard.addView(modeSwitch);
        modeCard.setOnClickListener(v -> modeSwitch.toggle());
        root.addView(modeCard);

        // 2. Nhóm Tối ưu RAM đa cửa sổ
        root.addView(buildSectionLabel(dialogCtx, "TỐI ƯU RAM ĐA CỬA SỔ", density, gap));

        // 2a. Tự động dọn GMS sau khi vào game
        boolean initialReapGms = RegionMemoryOptimizer.isAutoReapGmsEnabled(appCtx);
        LinearLayout gmsCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        gmsCard.setOrientation(LinearLayout.HORIZONTAL);
        gmsCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout gmsTextCol = new LinearLayout(dialogCtx);
        gmsTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView gmsTitle = new TextView(dialogCtx);
        gmsTitle.setText("🧹  Tự động dọn GMS sau login");
        gmsTitle.setTextColor(Color.WHITE);
        gmsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        gmsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        gmsTextCol.addView(gmsTitle);

        TextView gmsSub = new TextView(dialogCtx);
        gmsSub.setText(initialReapGms
                ? "Đang bật · Tự dừng GMS thừa sau 25s vào game"
                : "Đang tắt · Giữ tiến trình GMS sống tới khi tắt vùng");
        gmsSub.setTextColor(Color.parseColor(initialReapGms ? "#34D399" : "#94A3B8"));
        gmsSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        gmsSub.setPadding(0, Math.round(2 * density), 0, 0);
        gmsTextCol.addView(gmsSub);

        LinearLayout.LayoutParams gmsTextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        gmsTextLp.setMarginEnd(Math.round(8 * density));
        gmsCard.addView(gmsTextCol, gmsTextLp);

        Switch gmsSwitch = new Switch(dialogCtx);
        gmsSwitch.setChecked(initialReapGms);
        gmsSwitch.setContentDescription("Tự động dọn GMS sau khi đăng nhập vào game");
        gmsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            RegionMemoryOptimizer.setAutoReapGmsEnabled(appCtx, isChecked);
            gmsSub.setText(isChecked
                    ? "Đang bật · Tự dừng GMS thừa sau 25s vào game"
                    : "Đang tắt · Giữ tiến trình GMS sống tới khi tắt vùng");
            gmsSub.setTextColor(Color.parseColor(isChecked ? "#34D399" : "#94A3B8"));
        });
        gmsCard.addView(gmsSwitch);
        gmsCard.setOnClickListener(v -> gmsSwitch.toggle());
        LinearLayout.LayoutParams gmsCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gmsCardLp.bottomMargin = gap;
        root.addView(gmsCard, gmsCardLp);

        // Nâng cao (thu gọn): các núm tinh chỉnh ít dùng nằm trong hộp này.
        final boolean[] advancedOpen = {appCtx.getSharedPreferences("settings_ui",
                Context.MODE_PRIVATE).getBoolean("advanced_expanded", false)};
        TextView advancedToggle = new TextView(dialogCtx);
        advancedToggle.setTextColor(Color.parseColor("#38BDF8"));
        advancedToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        advancedToggle.setTypeface(Typeface.DEFAULT_BOLD);
        advancedToggle.setPadding(Math.round(2 * density), Math.round(10 * density),
                0, Math.round(2 * density));
        LinearLayout advancedBox = new LinearLayout(dialogCtx);
        advancedBox.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] refreshAdvanced = new Runnable[1];
        refreshAdvanced[0] = () -> {
            advancedToggle.setText(advancedOpen[0] ? "NÂNG CAO  ▾" : "NÂNG CAO  ▸");
            advancedBox.setVisibility(advancedOpen[0]
                    ? android.view.View.VISIBLE : android.view.View.GONE);
        };
        advancedToggle.setOnClickListener(v -> {
            advancedOpen[0] = !advancedOpen[0];
            appCtx.getSharedPreferences("settings_ui", Context.MODE_PRIVATE).edit()
                    .putBoolean("advanced_expanded", advancedOpen[0]).apply();
            refreshAdvanced[0].run();
        });
        refreshAdvanced[0].run();
        root.addView(advancedToggle);
        root.addView(advancedBox);

        // 2b. Bóp FPS nền + ép onTrimMemory
        final int[] currentBgFps = {RegionMemoryOptimizer.getBackgroundFpsLimit(appCtx)};
        LinearLayout fpsCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        fpsCard.setOrientation(LinearLayout.HORIZONTAL);
        fpsCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout fpsTextCol = new LinearLayout(dialogCtx);
        fpsTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView fpsTitle = new TextView(dialogCtx);
        fpsTitle.setText("⚡  Bóp FPS nền & xả RAM");
        fpsTitle.setTextColor(Color.WHITE);
        fpsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        fpsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        fpsTextCol.addView(fpsTitle);

        TextView fpsSub = new TextView(dialogCtx);
        fpsSub.setText("Hook eglSwapBuffers + onTrimMemory (tự mở Full FPS khi chạy Xếp Gạch)");
        fpsSub.setTextColor(Color.parseColor("#94A3B8"));
        fpsSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        fpsSub.setPadding(0, Math.round(2 * density), 0, 0);
        fpsTextCol.addView(fpsSub);

        LinearLayout.LayoutParams fpsTextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fpsTextLp.setMarginEnd(Math.round(8 * density));
        fpsCard.addView(fpsTextCol, fpsTextLp);

        TextView fpsBadge = buildValueBadge(dialogCtx,
                RegionMemoryOptimizer.formatBackgroundFpsLabel(currentBgFps[0]), density);
        fpsCard.addView(fpsBadge);
        fpsCard.setOnClickListener(v -> {
            currentBgFps[0] = RegionMemoryOptimizer.nextBackgroundFpsPreset(currentBgFps[0]);
            RegionMemoryOptimizer.setBackgroundFpsLimit(appCtx, currentBgFps[0]);
            fpsBadge.setText(RegionMemoryOptimizer.formatBackgroundFpsLabel(currentBgFps[0]));
        });
        LinearLayout.LayoutParams fpsCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fpsCardLp.bottomMargin = gap;
        advancedBox.addView(fpsCard, fpsCardLp);

        // 2c. Xoay vòng cửa sổ (giới hạn số cửa sổ chạy đồng thời)
        final int[] currentMaxWin = {RegionMemoryOptimizer.getMaxConcurrentWindows(appCtx)};
        LinearLayout rotCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        rotCard.setOrientation(LinearLayout.HORIZONTAL);
        rotCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout rotTextCol = new LinearLayout(dialogCtx);
        rotTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView rotTitle = new TextView(dialogCtx);
        rotTitle.setText("🔄  Xoay vòng cửa sổ");
        rotTitle.setTextColor(Color.WHITE);
        rotTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        rotTitle.setTypeface(Typeface.DEFAULT_BOLD);
        rotTextCol.addView(rotTitle);

        TextView rotSub = new TextView(dialogCtx);
        rotSub.setText("Tự đóng cửa sổ nền lâu nhất khi vượt giới hạn để tránh tràn RAM");
        rotSub.setTextColor(Color.parseColor("#94A3B8"));
        rotSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        rotSub.setPadding(0, Math.round(2 * density), 0, 0);
        rotTextCol.addView(rotSub);

        LinearLayout.LayoutParams rotTextLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rotTextLp.setMarginEnd(Math.round(8 * density));
        rotCard.addView(rotTextCol, rotTextLp);

        TextView rotBadge = buildValueBadge(dialogCtx,
                RegionMemoryOptimizer.formatMaxConcurrentLabel(currentMaxWin[0]), density);
        rotCard.addView(rotBadge);
        rotCard.setOnClickListener(v -> {
            currentMaxWin[0] = RegionMemoryOptimizer.nextMaxConcurrentPreset(currentMaxWin[0]);
            RegionMemoryOptimizer.setMaxConcurrentWindows(appCtx, currentMaxWin[0]);
            rotBadge.setText(RegionMemoryOptimizer.formatMaxConcurrentLabel(currentMaxWin[0]));
        });
        advancedBox.addView(rotCard);

        TextView tipText = new TextView(dialogCtx);
        String tip = "Mẹo: chỉnh đồ họa & FPS trong game về Thấp nhất trên các acc farm"
                + (initialMem.hasZramOrSwap()
                ? "."
                : "; bật thêm zRAM/RAM Plus trong cài đặt máy để treo được nhiều cửa sổ hơn.");
        tipText.setText(tip);
        tipText.setTextColor(Color.parseColor("#64748B"));
        tipText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tipText.setPadding(Math.round(2 * density), Math.round(6 * density), 0, 0);
        root.addView(tipText);

        // 3. Nhóm Sao lưu dữ liệu (Export / Import)
        root.addView(buildSectionLabel(dialogCtx, "SAO LƯU & DỮ LIỆU", density, gap));

        final AlertDialog[] dialogRef = new AlertDialog[1];

        LinearLayout exportCard = buildActionCard(
                dialogCtx,
                "📤  Export dữ liệu",
                "Sao lưu vùng, tài khoản & cấu hình ra file .zip",
                "#38BDF8",
                "#132236",
                "#254364",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    if (onDismissMenu != null) onDismissMenu.run();
                    DataBackupDialog.showExportOptions(appCtx, runningCount);
                });
        LinearLayout.LayoutParams exportLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exportLp.bottomMargin = Math.round(8 * density);
        root.addView(exportCard, exportLp);

        LinearLayout importCard = buildActionCard(
                dialogCtx,
                "📥  Import dữ liệu",
                "Khôi phục toàn bộ hoặc cấu hình từ file .zip",
                "#34D399",
                "#112824",
                "#1F4B43",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    if (onDismissMenu != null) onDismissMenu.run();
                    DataBackupDialog.launchImport(appCtx);
                });
        root.addView(importCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Tự động sao lưu định kỳ: công tắc + chu kỳ (bấm để đổi) + lần chạy gần nhất.
        final boolean[] autoBackupOn = {AutoBackupManager.isEnabled(appCtx)};
        final int[] autoBackupDays = {AutoBackupManager.intervalDays(appCtx)};
        LinearLayout autoBackupCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        autoBackupCard.setOrientation(LinearLayout.VERTICAL);

        LinearLayout autoBackupRow = new LinearLayout(dialogCtx);
        autoBackupRow.setOrientation(LinearLayout.HORIZONTAL);
        autoBackupRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout autoBackupTextCol = new LinearLayout(dialogCtx);
        autoBackupTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView autoBackupTitle = new TextView(dialogCtx);
        autoBackupTitle.setText("⏰  Tự động sao lưu định kỳ");
        autoBackupTitle.setTextColor(Color.WHITE);
        autoBackupTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        autoBackupTitle.setTypeface(Typeface.DEFAULT_BOLD);
        autoBackupTextCol.addView(autoBackupTitle);
        TextView autoBackupSub = new TextView(dialogCtx);
        autoBackupSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        autoBackupSub.setPadding(0, Math.round(2 * density), 0, 0);
        autoBackupTextCol.addView(autoBackupSub);
        autoBackupRow.addView(autoBackupTextCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch autoBackupSwitch = new Switch(dialogCtx);
        autoBackupSwitch.setChecked(autoBackupOn[0]);
        autoBackupSwitch.setContentDescription("Tự động sao lưu định kỳ");
        autoBackupRow.addView(autoBackupSwitch);
        autoBackupCard.addView(autoBackupRow);

        TextView autoBackupMeta = new TextView(dialogCtx);
        autoBackupMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        autoBackupMeta.setTextColor(Color.parseColor("#38BDF8"));
        autoBackupMeta.setPadding(0, Math.round(6 * density), 0, 0);
        autoBackupCard.addView(autoBackupMeta);

        final Runnable[] refreshAutoBackup = new Runnable[1];
        refreshAutoBackup[0] = () -> {
            if (autoBackupOn[0]) {
                autoBackupSub.setText("Đang bật · " + AutoBackupManager.intervalLabel(autoBackupDays[0])
                        + " · chỉ chạy khi không có vùng nào đang mở (bấm để đổi chu kỳ)");
                autoBackupSub.setTextColor(Color.parseColor("#34D399"));
                String last = AutoBackupManager.lastResult(appCtx);
                long lastMs = AutoBackupManager.lastAttemptMs(appCtx);
                autoBackupMeta.setText(lastMs > 0
                        ? "Lần gần nhất: " + new java.text.SimpleDateFormat("HH:mm dd/MM",
                                java.util.Locale.US).format(new java.util.Date(lastMs))
                                + (last.isEmpty() ? "" : " · " + last)
                        : "Chưa chạy lần nào — sẽ chạy ngay khi đủ điều kiện");
                autoBackupMeta.setVisibility(android.view.View.VISIBLE);
            } else {
                autoBackupSub.setText("Đang tắt · App tự xuất bản sao lưu toàn bộ, giữ 3 bản gần nhất");
                autoBackupSub.setTextColor(Color.parseColor("#94A3B8"));
                autoBackupMeta.setVisibility(android.view.View.GONE);
            }
        };
        refreshAutoBackup[0].run();
        autoBackupSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            autoBackupOn[0] = isChecked;
            AutoBackupManager.setEnabled(appCtx, isChecked);
            refreshAutoBackup[0].run();
            if (isChecked) {
                AutoBackupManager.maybeRun(appCtx);
            }
        });
        autoBackupCard.setOnClickListener(v -> {
            if (!autoBackupOn[0]) {
                autoBackupSwitch.toggle();
                return;
            }
            autoBackupDays[0] = autoBackupDays[0] == AutoBackupManager.INTERVAL_WEEKLY
                    ? AutoBackupManager.INTERVAL_DAILY : AutoBackupManager.INTERVAL_WEEKLY;
            AutoBackupManager.setIntervalDays(appCtx, autoBackupDays[0]);
            refreshAutoBackup[0].run();
        });
        LinearLayout.LayoutParams autoBackupLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        autoBackupLp.topMargin = Math.round(8 * density);
        root.addView(autoBackupCard, autoBackupLp);

        LinearLayout storageCard = buildActionCard(
                dialogCtx,
                "🗄  Dung lượng từng vùng",
                "Bấm để xem mỗi vùng đang chiếm bao nhiêu bộ nhớ trong máy",
                "#93C5FD",
                "#1B2740",
                "#2E4566",
                density,
                () -> showRegionStorage(dialogCtx, appCtx, useOverlay));
        LinearLayout.LayoutParams storageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        storageLp.topMargin = Math.round(8 * density);
        root.addView(storageCard, storageLp);

        root.addView(buildSectionLabel(dialogCtx, "KẾT NỐI & ĐIỀU KHIỂN WEB", density, gap));

        LinearLayout webControlCard = buildActionCard(
                dialogCtx,
                "🌐  Điều khiển trên web",
                "Phát một màn ảo và nhận click, kéo/vuốt từ trình duyệt",
                "#A9E978",
                "#212C1C",
                "#3A5031",
                density,
                () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    if (onDismissMenu != null) onDismissMenu.run();
                    WebControlDialog.show(appCtx, dialogCtx, useOverlay);
                });
        LinearLayout.LayoutParams webControlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        webControlLp.topMargin = Math.round(8 * density);
        root.addView(webControlCard, webControlLp);

        LinearLayout healthCard = buildActionCard(
                dialogCtx,
                "🔌  Kiểm tra kết nối",
                "Dò cấu hình, máy chủ Windows, liên kết host, khóa và chế độ màn ảo của máy này",
                "#6EE7B7",
                "#1C2B26",
                "#2F5243",
                density,
                () -> showConnectionHealth(dialogCtx, appCtx, useOverlay));
        LinearLayout.LayoutParams healthLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        healthLp.topMargin = Math.round(8 * density);
        root.addView(healthCard, healthLp);

        root.addView(buildSectionLabel(dialogCtx, "VẬN HÀNH", density, gap));

        // Người gác vùng: tự mở lại vùng mà game đã chết.
        boolean initialWatchdog = RegionWatchdog.isEnabled(appCtx);
        LinearLayout watchdogCard = buildCardContainer(dialogCtx, "#132033", "#253954", density);
        watchdogCard.setOrientation(LinearLayout.HORIZONTAL);
        watchdogCard.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout watchdogTextCol = new LinearLayout(dialogCtx);
        watchdogTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView watchdogTitle = new TextView(dialogCtx);
        watchdogTitle.setText("🛡️  Tự khởi động lại vùng khi game chết");
        watchdogTitle.setTextColor(Color.WHITE);
        watchdogTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        watchdogTitle.setTypeface(Typeface.DEFAULT_BOLD);
        watchdogTextCol.addView(watchdogTitle);
        TextView watchdogSub = new TextView(dialogCtx);
        watchdogSub.setText(initialWatchdog
                ? "Đang bật · Game tắt bất thường quá 3 phút sẽ tự mở lại (tối đa 3 lần/giờ)"
                : "Đang tắt · Vùng có game chết sẽ giữ nguyên đến khi bạn mở lại");
        watchdogSub.setTextColor(Color.parseColor(initialWatchdog ? "#34D399" : "#94A3B8"));
        watchdogSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        watchdogSub.setPadding(0, Math.round(2 * density), 0, 0);
        watchdogTextCol.addView(watchdogSub);
        watchdogCard.addView(watchdogTextCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch watchdogSwitch = new Switch(dialogCtx);
        watchdogSwitch.setChecked(initialWatchdog);
        watchdogSwitch.setContentDescription("Tự khởi động lại vùng khi game chết");
        watchdogSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            RegionWatchdog.setEnabled(appCtx, isChecked);
            watchdogSub.setText(isChecked
                    ? "Đang bật · Game tắt bất thường quá 3 phút sẽ tự mở lại (tối đa 3 lần/giờ)"
                    : "Đang tắt · Vùng có game chết sẽ giữ nguyên đến khi bạn mở lại");
            watchdogSub.setTextColor(Color.parseColor(isChecked ? "#34D399" : "#94A3B8"));
        });
        watchdogCard.addView(watchdogSwitch);
        watchdogCard.setOnClickListener(v -> watchdogSwitch.toggle());
        LinearLayout.LayoutParams watchdogLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        watchdogLp.topMargin = Math.round(8 * density);
        root.addView(watchdogCard, watchdogLp);

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle("Cài đặt")
                .setView(scrollView)
                .setPositiveButton("Đóng", null)
                .create();
        dialogRef[0] = dialog;

        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        dialog.setOnDismissListener(d -> {
            if (sActiveDialog.get() == dialog) {
                sActiveDialog.clear();
            }
        });
        try {
            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);
        } catch (Throwable err) {
            LaunchDiagnostics.record("FloatingSettingsDialog show failed: "
                    + err.getClass().getSimpleName() + ": " + err.getMessage());
        }
    }

    private static void showRegionStorage(Context dialogCtx, Context appCtx, boolean useOverlay) {
        float density = dialogCtx.getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * density);

        ScrollView scrollView = new ScrollView(dialogCtx);
        LinearLayout root = new LinearLayout(dialogCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(8 * density), pad, Math.round(4 * density));
        scrollView.addView(root);

        TextView totalText = new TextView(dialogCtx);
        totalText.setText("Tổng: Đang tính…");
        totalText.setTextColor(Color.WHITE);
        totalText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        totalText.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(totalText);

        TextView cleanAllBtn = new TextView(dialogCtx);
        cleanAllBtn.setText("🧹  Dọn cache tất cả vùng");
        cleanAllBtn.setTextColor(Color.parseColor("#38BDF8"));
        cleanAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        cleanAllBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cleanAllBtn.setGravity(Gravity.CENTER);
        cleanAllBtn.setPadding(Math.round(8 * density), Math.round(6 * density),
                Math.round(8 * density), Math.round(6 * density));
        GradientDrawable cleanAllBg = new GradientDrawable();
        cleanAllBg.setColor(Color.parseColor("#16283E"));
        cleanAllBg.setCornerRadius(8 * density);
        cleanAllBtn.setBackground(cleanAllBg);
        LinearLayout.LayoutParams cleanAllLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cleanAllLp.topMargin = Math.round(6 * density);
        cleanAllLp.bottomMargin = Math.round(8 * density);
        root.addView(cleanAllBtn, cleanAllLp);

        java.util.List<Integer> regionIds = RegionSessionCoordinator.getAllCreatedRegions(appCtx);
        int count = regionIds.size();
        final long[] sizes = new long[count];
        final boolean[] sized = new boolean[count];
        final long[] totalBytes = {0L};
        final java.util.List<TextView> sizeViews = new java.util.ArrayList<>();
        final java.util.List<TextView> cleanBtns = new java.util.ArrayList<>();
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicBoolean cleaning =
                new java.util.concurrent.atomic.AtomicBoolean(false);

        if (regionIds.isEmpty()) {
            TextView empty = new TextView(dialogCtx);
            empty.setText("Chưa có vùng nào");
            empty.setTextColor(Color.parseColor("#94A3B8"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            root.addView(empty);
            totalText.setText("Tổng: 0 B");
            cleanAllBtn.setVisibility(android.view.View.GONE);
        }
        for (int i = 0; i < count; i++) {
            final int index = i;
            final int regionId = regionIds.get(i);
            final String regionName = RegionSessionCoordinator.getRegionName(
                    appCtx, regionId, "ACC " + regionId);
            final boolean running = VirtualDisplayOverlayWindow.isRunning(regionId);

            LinearLayout row = new LinearLayout(dialogCtx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Math.round(5 * density), 0, Math.round(5 * density));

            TextView nameView = new TextView(dialogCtx);
            nameView.setText(regionName + "  ·  Vùng " + regionId);
            nameView.setTextColor(Color.parseColor("#E2E8F0"));
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            row.addView(nameView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView sizeView = new TextView(dialogCtx);
            sizeView.setText("Đang tính…");
            sizeView.setTextColor(Color.parseColor("#94A3B8"));
            sizeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sizeView.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(sizeView);
            sizeViews.add(sizeView);

            TextView cleanBtn = new TextView(dialogCtx);
            cleanBtn.setText(running ? "Đang chạy" : "Dọn");
            cleanBtn.setTextColor(Color.parseColor(running ? "#64748B" : "#38BDF8"));
            cleanBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            cleanBtn.setTypeface(Typeface.DEFAULT_BOLD);
            cleanBtn.setGravity(Gravity.CENTER);
            cleanBtn.setPadding(Math.round(8 * density), Math.round(4 * density),
                    Math.round(8 * density), Math.round(4 * density));
            GradientDrawable cleanBg = new GradientDrawable();
            cleanBg.setColor(Color.parseColor("#16283E"));
            cleanBg.setCornerRadius(7 * density);
            cleanBtn.setBackground(cleanBg);
            LinearLayout.LayoutParams cleanLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cleanLp.setMarginStart(Math.round(8 * density));
            row.addView(cleanBtn, cleanLp);
            cleanBtns.add(cleanBtn);
            root.addView(row);

            cleanBtn.setOnClickListener(v -> {
                if (running) {
                    showStorageNotice(dialogCtx, useOverlay, "Vùng đang chạy",
                            "Hãy đóng vùng " + regionName
                                    + " trước khi dọn cache để tránh lỗi game.");
                    return;
                }
                if (!sized[index] || cleaning.get()) {
                    return;
                }
                confirmCleanRegion(dialogCtx, appCtx, useOverlay, regionId, regionName, () -> {
                    if (!cleaning.compareAndSet(false, true)) {
                        return;
                    }
                    cleanBtn.setEnabled(false);
                    cleanBtn.setText("Đang dọn…");
                    LaunchDiagnostics.runBackground("region-storage-clean", () -> {
                        long freed = RegionStorageStats.cleanCacheBytes(appCtx, regionId);
                        long newSize = RegionStorageStats.sizeBytes(appCtx, regionId);
                        cleanBtn.post(() -> {
                            cleaning.set(false);
                            if (cancelled.get()) {
                                return;
                            }
                            totalBytes[0] -= Math.max(0L, sizes[index] - newSize);
                            sizes[index] = newSize;
                            sizeView.setText(RegionStorageStats.formatSize(newSize));
                            totalText.setText("Tổng: " + RegionStorageStats.formatSize(totalBytes[0]));
                            cleanBtn.setEnabled(true);
                            cleanBtn.setText("✓ Đã dọn " + RegionStorageStats.formatSize(freed));
                            cleanBtn.postDelayed(() -> {
                                if (!cancelled.get()) {
                                    cleanBtn.setText("Dọn");
                                }
                            }, 2500L);
                        });
                    });
                });
            });
        }

        cleanAllBtn.setOnClickListener(v -> {
            if (cleaning.get()) {
                return;
            }
            for (boolean isSized : sized) {
                if (!isSized) {
                    return;
                }
            }
            confirmCleanRegion(dialogCtx, appCtx, useOverlay, -1, null, () -> {
                if (!cleaning.compareAndSet(false, true)) {
                    return;
                }
                cleanAllBtn.setEnabled(false);
                LaunchDiagnostics.runBackground("region-storage-clean-all", () -> {
                    for (int i = 0; i < count; i++) {
                        if (cancelled.get()) {
                            return;
                        }
                        final int index = i;
                        final int regionId = regionIds.get(i);
                        if (VirtualDisplayOverlayWindow.isRunning(regionId)) {
                            continue;
                        }
                        cleanAllBtn.post(() -> {
                            if (!cancelled.get()) {
                                cleanAllBtn.setText("Đang dọn… " + (index + 1) + "/" + count);
                            }
                        });
                        RegionStorageStats.cleanCacheBytes(appCtx, regionId);
                        long newSize = RegionStorageStats.sizeBytes(appCtx, regionId);
                        final long delta = Math.max(0L, sizes[index] - newSize);
                        final long updatedSize = newSize;
                        cleanAllBtn.post(() -> {
                            if (cancelled.get()) {
                                return;
                            }
                            sizes[index] = updatedSize;
                            totalBytes[0] -= delta;
                            sizeViews.get(index).setText(
                                    RegionStorageStats.formatSize(updatedSize));
                            totalText.setText(
                                    "Tổng: " + RegionStorageStats.formatSize(totalBytes[0]));
                        });
                    }
                    cleanAllBtn.post(() -> {
                        cleaning.set(false);
                        if (cancelled.get()) {
                            return;
                        }
                        cleanAllBtn.setEnabled(true);
                        cleanAllBtn.setText("✓  Đã dọn cache tất cả vùng");
                        cleanAllBtn.postDelayed(() -> {
                            if (!cancelled.get()) {
                                cleanAllBtn.setText("🧹  Dọn cache tất cả vùng");
                            }
                        }, 2500L);
                    });
                });
            });
        });

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle("Dung lượng từng vùng")
                .setView(scrollView)
                .setPositiveButton("Đóng", null)
                .create();
        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        dialog.setOnDismissListener(d -> cancelled.set(true));
        try {
            dialog.show();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Region storage dialog show failed: "
                    + err.getClass().getSimpleName() + ": " + err.getMessage());
            return;
        }
        if (regionIds.isEmpty()) {
            return;
        }
        LaunchDiagnostics.runBackground("region-storage", () -> {
            for (int i = 0; i < count; i++) {
                if (cancelled.get()) {
                    return;
                }
                long bytes = RegionStorageStats.sizeBytes(appCtx, regionIds.get(i));
                final int index = i;
                final boolean done = i == count - 1;
                totalBytes[0] += bytes;
                sizes[index] = bytes;
                sized[index] = true;
                final TextView sizeView = sizeViews.get(index);
                final String sizeText = RegionStorageStats.formatSize(bytes);
                final long totalSoFar = totalBytes[0];
                sizeView.post(() -> {
                    if (cancelled.get()) {
                        return;
                    }
                    sizeView.setText(sizeText);
                    sizeView.setTextColor(Color.parseColor("#38BDF8"));
                    totalText.setText("Tổng: " + RegionStorageStats.formatSize(totalSoFar)
                            + (done ? "" : " …"));
                });
            }
        });
    }

    private static void confirmCleanRegion(Context dialogCtx, Context appCtx, boolean useOverlay,
                                           int regionId, String regionName, Runnable onConfirm) {
        String title = regionId > 0 ? "Dọn cache vùng này?" : "Dọn cache tất cả vùng?";
        String message = regionId > 0
                ? "Chỉ xóa cache của " + regionName
                        + " (các thư mục cache / code_cache). Dữ liệu game và tài khoản không bị đụng; cache sẽ được tạo lại khi chơi."
                : "Chỉ xóa cache của mọi vùng đang đóng (các thư mục cache / code_cache). Vùng đang chạy sẽ được bỏ qua. Dữ liệu game và tài khoản không bị đụng.";
        AlertDialog confirm = new AlertDialog.Builder(dialogCtx)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Dọn", (d, which) -> onConfirm.run())
                .create();
        if (useOverlay && confirm.getWindow() != null) {
            confirm.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        confirm.show();
    }

    private static void showStorageNotice(Context dialogCtx, boolean useOverlay,
                                          String title, String message) {
        AlertDialog notice = new AlertDialog.Builder(dialogCtx)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đã hiểu", null)
                .create();
        if (useOverlay && notice.getWindow() != null) {
            notice.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        notice.show();
    }

    private static void showConnectionHealth(Context dialogCtx, Context appCtx, boolean useOverlay) {
        float density = dialogCtx.getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * density);

        ScrollView scrollView = new ScrollView(dialogCtx);
        LinearLayout root = new LinearLayout(dialogCtx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(8 * density), pad, Math.round(4 * density));
        scrollView.addView(root);

        final java.util.List<TextView> detailViews = new java.util.ArrayList<>();
        for (String title : ConnectionHealthCheck.TITLES) {
            TextView titleView = new TextView(dialogCtx);
            titleView.setText(title);
            titleView.setTextColor(Color.WHITE);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            titleView.setTypeface(Typeface.DEFAULT_BOLD);
            titleView.setPadding(0, Math.round(7 * density), 0, 0);
            root.addView(titleView);

            TextView detailView = new TextView(dialogCtx);
            detailView.setText("… Đang kiểm tra");
            detailView.setTextColor(Color.parseColor("#94A3B8"));
            detailView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            detailView.setPadding(0, Math.round(2 * density), 0, Math.round(4 * density));
            root.addView(detailView);
            detailViews.add(detailView);
        }

        TextView recheckBtn = new TextView(dialogCtx);
        recheckBtn.setText("Kiểm tra lại");
        recheckBtn.setTextColor(Color.parseColor("#38BDF8"));
        recheckBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        recheckBtn.setTypeface(Typeface.DEFAULT_BOLD);
        recheckBtn.setGravity(Gravity.CENTER);
        recheckBtn.setPadding(Math.round(8 * density), Math.round(7 * density),
                Math.round(8 * density), Math.round(7 * density));
        GradientDrawable recheckBg = new GradientDrawable();
        recheckBg.setColor(Color.parseColor("#16283E"));
        recheckBg.setCornerRadius(8 * density);
        recheckBtn.setBackground(recheckBg);
        LinearLayout.LayoutParams recheckLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        recheckLp.topMargin = Math.round(10 * density);
        root.addView(recheckBtn, recheckLp);

        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable[] runRef = new Runnable[1];
        runRef[0] = () -> {
            for (TextView detailView : detailViews) {
                detailView.setText("… Đang kiểm tra");
                detailView.setTextColor(Color.parseColor("#94A3B8"));
            }
            ConnectionHealthCheck.run(appCtx, (index, state, detail) -> {
                if (index < 0 || index >= detailViews.size()) {
                    return;
                }
                TextView detailView = detailViews.get(index);
                detailView.post(() -> {
                    if (cancelled.get()) {
                        return;
                    }
                    String symbol;
                    String color;
                    switch (state) {
                        case ConnectionHealthCheck.OK:
                            symbol = "✓ ";
                            color = "#34D399";
                            break;
                        case ConnectionHealthCheck.WARN:
                            symbol = "⚠ ";
                            color = "#FACC15";
                            break;
                        case ConnectionHealthCheck.FAIL:
                            symbol = "✗ ";
                            color = "#F87171";
                            break;
                        default:
                            symbol = "… ";
                            color = "#94A3B8";
                            break;
                    }
                    detailView.setText(symbol + detail);
                    detailView.setTextColor(Color.parseColor(color));
                });
            });
        };
        recheckBtn.setOnClickListener(v -> runRef[0].run());

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle("Kiểm tra kết nối")
                .setView(scrollView)
                .setPositiveButton("Đóng", null)
                .create();
        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        dialog.setOnDismissListener(d -> cancelled.set(true));
        try {
            dialog.show();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Connection health dialog show failed: "
                    + err.getClass().getSimpleName() + ": " + err.getMessage());
            return;
        }
        runRef[0].run();
    }

    private static TextView buildSectionLabel(Context ctx, String text, float density, int gap) {
        TextView label = new TextView(ctx);
        label.setText(text);
        label.setTextColor(Color.parseColor("#94A3B8"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(Math.round(2 * density), gap + Math.round(4 * density),
                0, Math.round(6 * density));
        return label;
    }

    private static LinearLayout buildCardContainer(Context ctx, String fillHex, String strokeHex,
                                                   float density) {
        LinearLayout box = new LinearLayout(ctx);
        int hPad = Math.round(12 * density);
        int vPad = Math.round(10 * density);
        box.setPadding(hPad, vPad, hPad, vPad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(fillHex));
        bg.setCornerRadius(10 * density);
        bg.setStroke(Math.max(1, Math.round(density)), Color.parseColor(strokeHex));
        box.setBackground(bg);
        return box;
    }

    private static LinearLayout buildActionCard(Context ctx, String title, String subtitle,
                                                String titleColorHex, String fillHex, String strokeHex,
                                                float density, Runnable onClick) {
        LinearLayout card = buildCardContainer(ctx, fillHex, strokeHex, density);
        card.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor(titleColorHex));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor("#94A3B8"));
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvSub.setPadding(0, Math.round(2 * density), 0, 0);
        card.addView(tvSub);

        card.setOnClickListener(v -> onClick.run());
        return card;
    }

    private static TextView buildValueBadge(Context ctx, String text, float density) {
        TextView badge = new TextView(ctx);
        badge.setText(text);
        badge.setTextColor(Color.parseColor("#38BDF8"));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setSingleLine(true);
        badge.setPadding(Math.round(8 * density), Math.round(4 * density),
                Math.round(8 * density), Math.round(4 * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#182B44"));
        bg.setCornerRadius(8 * density);
        bg.setStroke(Math.max(1, Math.round(density)), Color.parseColor("#2A4A70"));
        badge.setBackground(bg);
        return badge;
    }

    private static void dismissActive() {
        AlertDialog existing = sActiveDialog.get();
        if (existing != null) {
            try {
                if (existing.isShowing()) existing.dismiss();
            } catch (Throwable ignored) {
            }
            sActiveDialog.clear();
        }
    }
}
