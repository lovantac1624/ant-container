package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lưu trữ & giao diện chọn nhanh Cấu hình (Config) Auto-Click dùng chung giữa các vùng.
 */
public final class AutoClickConfigStore {

    private static final String PREFS_NAME = "autoclick_configs_v1";
    private static final String KEY_CONFIGS = "configs_json";

    public static final class TargetEntry {
        public final float rx;
        public final float ry;
        public final int intervalMs;

        public TargetEntry(float rx, float ry, int intervalMs) {
            this.rx = rx;
            this.ry = ry;
            this.intervalMs = intervalMs;
        }
    }

    public static final class Config {
        public final String name;
        public final int stopMode;
        public final int timerSeconds;
        public final int targetCycles;
        public final int defaultIntervalMs;
        public final List<TargetEntry> targets;

        public Config(String name, int stopMode, int timerSeconds, int targetCycles,
                      int defaultIntervalMs, List<TargetEntry> targets) {
            this.name = name;
            this.stopMode = stopMode;
            this.timerSeconds = timerSeconds;
            this.targetCycles = targetCycles;
            this.defaultIntervalMs = defaultIntervalMs;
            this.targets = targets != null ? targets : new ArrayList<>();
        }
    }

    public interface HostCallbacks {
        Config captureCurrentConfig(String configName);
        void applyConfig(Config config);
        void onDismissDialog();
    }

    private AutoClickConfigStore() {}

    /**
     * Ràng buộc 3 RadioButton độc quyền (ngay cả khi đặt bên trong LinearLayout con).
     */
    public static void bindExclusiveRadios(RadioButton rbInfinite, RadioButton rbTimer, RadioButton rbCycles,
                                           int initialMode,
                                           View... focusTriggersTimer) {
        final Runnable[] selectFn = new Runnable[3];
        selectFn[0] = () -> {
            rbInfinite.setChecked(true);
            rbTimer.setChecked(false);
            rbCycles.setChecked(false);
        };
        selectFn[1] = () -> {
            rbInfinite.setChecked(false);
            rbTimer.setChecked(true);
            rbCycles.setChecked(false);
        };
        selectFn[2] = () -> {
            rbInfinite.setChecked(false);
            rbTimer.setChecked(false);
            rbCycles.setChecked(true);
        };

        rbInfinite.setOnClickListener(v -> selectFn[0].run());
        rbTimer.setOnClickListener(v -> selectFn[1].run());
        rbCycles.setOnClickListener(v -> selectFn[2].run());

        if (focusTriggersTimer != null && focusTriggersTimer.length > 0) {
            for (int i = 0; i < focusTriggersTimer.length - 1; i++) {
                View et = focusTriggersTimer[i];
                if (et != null) {
                    et.setOnFocusChangeListener((v, hasFocus) -> {
                        if (hasFocus) selectFn[1].run();
                    });
                }
            }
            View etCycles = focusTriggersTimer[focusTriggersTimer.length - 1];
            if (etCycles != null) {
                etCycles.setOnFocusChangeListener((v, hasFocus) -> {
                    if (hasFocus) selectFn[2].run();
                });
            }
        }

        if (initialMode == 1) selectFn[1].run();
        else if (initialMode == 2) selectFn[2].run();
        else selectFn[0].run();
    }

    public static List<Config> loadAll(Context context) {
        List<Config> list = new ArrayList<>();
        if (context == null) return list;
        try {
            SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_CONFIGS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String name = obj.optString("name", "");
                if (name.isEmpty()) continue;
                int stopMode = obj.optInt("stopMode", 0);
                int timerSeconds = obj.optInt("timerSeconds", 300);
                int targetCycles = obj.optInt("targetCycles", 10);
                int defaultIntervalMs = obj.optInt("defaultIntervalMs", 200);
                List<TargetEntry> targets = new ArrayList<>();
                JSONArray tArr = obj.optJSONArray("targets");
                if (tArr != null) {
                    for (int j = 0; j < tArr.length(); j++) {
                        JSONObject tObj = tArr.optJSONObject(j);
                        if (tObj == null) continue;
                        float rx = (float) tObj.optDouble("rx", 0.5);
                        float ry = (float) tObj.optDouble("ry", 0.5);
                        int interval = Math.max(10, tObj.optInt("interval", defaultIntervalMs));
                        targets.add(new TargetEntry(rx, ry, interval));
                    }
                }
                list.add(new Config(name, stopMode, timerSeconds, targetCycles, defaultIntervalMs, targets));
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "autoclick_cfg_load",
                    "AutoClick config load failed: " + t.getMessage(),
                    10_000L);
        }
        return list;
    }

    public static void saveConfig(Context context, Config config) {
        if (context == null || config == null || config.name == null || config.name.trim().isEmpty()) return;
        List<Config> list = loadAll(context);
        String targetName = config.name.trim();
        for (int i = 0; i < list.size(); i++) {
            if (targetName.equalsIgnoreCase(list.get(i).name)) {
                list.remove(i);
                break;
            }
        }
        list.add(0, new Config(targetName, config.stopMode, config.timerSeconds,
                config.targetCycles, config.defaultIntervalMs, config.targets));
        persistAll(context, list);
    }

    public static void deleteConfig(Context context, String name) {
        if (context == null || name == null) return;
        List<Config> list = loadAll(context);
        for (int i = 0; i < list.size(); i++) {
            if (name.equalsIgnoreCase(list.get(i).name)) {
                list.remove(i);
                break;
            }
        }
        persistAll(context, list);
    }

    private static void persistAll(Context context, List<Config> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Config c : list) {
                JSONObject obj = new JSONObject();
                obj.put("name", c.name);
                obj.put("stopMode", c.stopMode);
                obj.put("timerSeconds", c.timerSeconds);
                obj.put("targetCycles", c.targetCycles);
                obj.put("defaultIntervalMs", c.defaultIntervalMs);
                JSONArray tArr = new JSONArray();
                for (TargetEntry t : c.targets) {
                    JSONObject tObj = new JSONObject();
                    tObj.put("rx", t.rx);
                    tObj.put("ry", t.ry);
                    tObj.put("interval", t.intervalMs);
                    tArr.put(tObj);
                }
                obj.put("targets", tArr);
                arr.put(obj);
            }
            context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_CONFIGS, arr.toString()).apply();
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "autoclick_cfg_save",
                    "AutoClick config persist failed: " + t.getMessage(),
                    10_000L);
        }
    }

    /**
     * Gắn khối Lưu & Dùng Config trực tiếp vào hộp thoại Cài đặt Auto-Click.
     */
    public static void attachConfigSection(Context uiCtx, Context appCtx, LinearLayout parent,
                                           float density, HostCallbacks callbacks) {
        View divider = new View(uiCtx);
        divider.setBackgroundColor(Color.parseColor("#E2E8F0"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(density)));
        divLp.topMargin = Math.round(12 * density);
        divLp.bottomMargin = Math.round(10 * density);
        parent.addView(divider, divLp);

        TextView header = new TextView(uiCtx);
        header.setText("Cấu hình Auto-Click (Lưu / Dùng nhanh)");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(Color.parseColor("#0F172A"));
        parent.addView(header);

        LinearLayout saveRow = new LinearLayout(uiCtx);
        saveRow.setOrientation(LinearLayout.HORIZONTAL);
        saveRow.setGravity(Gravity.CENTER_VERTICAL);
        saveRow.setPadding(0, Math.round(6 * density), 0, Math.round(6 * density));

        EditText etName = new EditText(uiCtx);
        etName.setHint("Tên config (VD: Boss)");
        etName.setHintTextColor(Color.parseColor("#94A3B8"));
        etName.setTextColor(Color.parseColor("#0F172A"));
        etName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        etName.setSingleLine(true);
        saveRow.addView(etName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnSaveCfg = makePillButton(uiCtx, "Lưu config", "#2563EB", density);
        LinearLayout.LayoutParams saveBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveBtnLp.setMarginStart(Math.round(8 * density));
        saveRow.addView(btnSaveCfg, saveBtnLp);
        parent.addView(saveRow);

        LinearLayout listContainer = new LinearLayout(uiCtx);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        parent.addView(listContainer);

        Runnable renderList = new Runnable() {
            @Override
            public void run() {
                listContainer.removeAllViews();
                List<Config> configs = loadAll(appCtx);
                if (configs.isEmpty()) {
                    TextView empty = new TextView(uiCtx);
                    empty.setText("Chưa có cấu hình nào được lưu");
                    empty.setTextColor(Color.parseColor("#94A3B8"));
                    empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    empty.setPadding(0, Math.round(4 * density), 0, Math.round(4 * density));
                    listContainer.addView(empty);
                    return;
                }
                for (Config cfg : configs) {
                    LinearLayout row = new LinearLayout(uiCtx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    int rPadH = Math.round(10 * density);
                    int rPadV = Math.round(7 * density);
                    row.setPadding(rPadH, rPadV, rPadH, rPadV);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(Color.parseColor("#F1F5F9"));
                    bg.setCornerRadius(8 * density);
                    bg.setStroke(Math.max(1, Math.round(density * 0.75f)), Color.parseColor("#CBD5E1"));
                    row.setBackground(bg);

                    LinearLayout info = new LinearLayout(uiCtx);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView tvName = new TextView(uiCtx);
                    tvName.setText(cfg.name);
                    tvName.setTextColor(Color.parseColor("#0F172A"));
                    tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    tvName.setTypeface(Typeface.DEFAULT_BOLD);
                    tvName.setSingleLine(true);
                    info.addView(tvName);

                    TextView tvMeta = new TextView(uiCtx);
                    tvMeta.setText(cfg.targets.size() + " điểm · " + describeStopMode(cfg));
                    tvMeta.setTextColor(Color.parseColor("#64748B"));
                    tvMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    info.addView(tvMeta);

                    row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView btnUse = makePillButton(uiCtx, "Dùng", "#059669", density);
                    btnUse.setOnClickListener(v -> {
                        callbacks.applyConfig(cfg);
                        callbacks.onDismissDialog();
                    });
                    LinearLayout.LayoutParams useLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    useLp.setMarginStart(Math.round(6 * density));
                    row.addView(btnUse, useLp);

                    TextView btnDel = makePillButton(uiCtx, "✕", "#DC2626", density);
                    btnDel.setOnClickListener(v -> {
                        deleteConfig(appCtx, cfg.name);
                        run();
                    });
                    LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    delLp.setMarginStart(Math.round(6 * density));
                    row.addView(btnDel, delLp);

                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rowLp.topMargin = Math.round(6 * density);
                    listContainer.addView(row, rowLp);
                }
            }
        };

        btnSaveCfg.setOnClickListener(v -> {
            String rawName = etName.getText().toString().trim();
            if (rawName.isEmpty()) {
                rawName = "Config " + (loadAll(appCtx).size() + 1);
            }
            Config captured = callbacks.captureCurrentConfig(rawName);
            saveConfig(appCtx, captured);
            etName.setText("");
            renderList.run();
        });

        renderList.run();
    }

    private static String describeStopMode(Config cfg) {
        if (cfg.stopMode == 1) {
            int h = cfg.timerSeconds / 3600;
            int m = (cfg.timerSeconds % 3600) / 60;
            int s = cfg.timerSeconds % 60;
            return h > 0 ? String.format(Locale.US, "Hẹn %02d:%02d:%02d", h, m, s)
                    : String.format(Locale.US, "Hẹn %02d:%02d", m, s);
        }
        if (cfg.stopMode == 2) {
            return cfg.targetCycles + " vòng";
        }
        return "Vô hạn";
    }

    private static TextView makePillButton(Context ctx, String text, String colorHex, float density) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Math.round(10 * density), Math.round(6 * density),
                Math.round(10 * density), Math.round(6 * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(colorHex));
        bg.setCornerRadius(6 * density);
        tv.setBackground(bg);
        return tv;
    }
}
