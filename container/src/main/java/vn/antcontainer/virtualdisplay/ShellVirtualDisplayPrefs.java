package vn.antcontainer.virtualdisplay;

import android.content.Context;

/**
 * Lưu cấu hình bật/tắt chế độ VirtualDisplay độc lập ở ADB UID 2000
 * ({@code TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED} + {@code ImageReader})
 * để duy trì game và Xếp Gạch ngay cả khi tắt màn hình vật lý.
 */
public final class ShellVirtualDisplayPrefs {

    private static final String PREFS_NAME = "regions_v1";
    private static final String KEY_SHELL_INDEPENDENT_VD = "shell_independent_vd_enabled";

    private ShellVirtualDisplayPrefs() {}

    public static boolean isEnabled(Context context) {
        if (context == null) return true;
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SHELL_INDEPENDENT_VD, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SHELL_INDEPENDENT_VD, enabled)
                .apply();
    }
}
