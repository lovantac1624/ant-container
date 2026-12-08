package vn.antcontainer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.compat.GamePackages;
import top.niunaijun.blackbox.utils.compat.RegionGameIdentity;

/**
 * Quản lý chính sách đăng nhập cho game chạy RiverSDK (Ant Legion 7.1.199...).
 * - Khi region mới hoặc chưa có tài khoản thực, ép {@code GlobalBaseLoginManager}
 *   ({@code PREF_USER_MODE = "1"}) và tắt auto-login khách để RiverSDK mở bảng chọn
 *   đăng nhập gốc (5 icon: Google/Gmail, Facebook, Email, Khách...).
 * - Giữ nguyên giao diện bảng chọn gốc ({@link RiverSdkLoginHook#FORCE_EMAIL_LOGIN_UI} = false).
 * - Sau khi người dùng đã liên kết hoặc đăng nhập tài khoản thực (Email, Google, FB...),
 *   các lần mở sau sẽ tự động vào thẳng tài khoản đó.
 */
final class GameLoginIsolation {

    static final String[] RIVER_STORAGE_FILES = new String[] {
            "RIVERSDK_LOGIN_SP_STORAGE",
            "RIVERSDK_GLOBAL_LOGIN_SP_STORAGE",
            "RIVERSDK_REALITIME_LOGIN_SP_STORAGE"
    };

    private GameLoginIsolation() {}

    // Reads android_id only to verify per-region virtual identity isolation.
    @SuppressLint("HardwareIds")
    static void prepare(String pkg, String process, Context app, int region) {
        if (region <= 0 || !pkg.equals(process)) return;

        boolean isRiverSdk = GamePackages.isAntLegion(pkg);
        if (!isRiverSdk) {
            try {
                File sp = new File(app.getFilesDir().getParentFile(), "shared_prefs/RIVERSDK_LOGIN_SP_STORAGE.xml");
                if (sp.exists()) isRiverSdk = true;
            } catch (Throwable t) {
                LaunchDiagnostics.record("GameLoginIsolation: probe RIVERSDK_LOGIN_SP_STORAGE failed: "
                        + t.getClass().getSimpleName());
            }
        }
        if (!isRiverSdk) return;

        RiverSdkLoginHook.resetForNewSession();

        // Ép RiverSDK chuyển sang chế độ GlobalBaseLoginManager (userMode = "1")
        // để khi chưa có tài khoản, RiverSDK mở UI đăng nhập thay vì tự động đăng nhập khách
        forceGlobalBaseLoginManager(app.getClassLoader(), app);

        // Giữ GlobalBaseLoginManager xuyên suốt vòng đời Activity; không ẩn bảng 5 icon gốc
        RiverSdkLoginHook.setup(app);

        String actual = android.provider.Settings.Secure.getString(app.getContentResolver(), "android_id");
        boolean scoped = RegionGameIdentity.matches(pkg, region, actual);
        boolean isNew = RegionGameIdentity.isNewIdentity();
        LaunchDiagnostics.record("Game login identity: region=" + region + "; scoped=" + scoped
                + "; first-use=" + isNew);

        // 1. Kiểm tra nếu có yêu cầu đổi tài khoản chủ động từ AntContainer
        File marker = new File(app.getFilesDir(), ".force_login_prompt");
        if (marker.exists()) {
            if (!marker.delete()) {
                LaunchDiagnostics.record("GameLoginIsolation: failed to remove .force_login_prompt marker");
            }
            clearAutoLogin(app, region, "requested-switch-account");
            return;
        }

        // 2. Kiểm tra nếu vùng này đã có tài khoản thực được lưu và đăng nhập trước đó
        // (Email, Google, Facebook, Twitter, VK, Normal, hoặc Migrate Code)
        if (hasRealAccountSaved(app) && scoped && !isNew) {
            LaunchDiagnostics.record("Game login isolation: region=" + region
                    + "; startup=preserved-account");
            return;
        }

        // 3. Nếu là vùng mới, hoặc tài khoản hiện tại chỉ là Khách (ANYNOMOUS_TYPE) / chưa đăng nhập:
        // Tắt tự động đăng nhập khách -> RiverSDK khi khởi động sẽ tự động mở hộp thoại đăng nhập.
        clearAutoLogin(app, region, "prompt-login-selection");
    }

    // Synchronous commit() ensures RiverSDK observes PREF_USER_MODE before login UI initialization.
    @SuppressLint("ApplySharedPref")
    static void forceGlobalBaseLoginManager(ClassLoader cl, Context context) {
        if (cl == null && context != null) {
            cl = context.getClassLoader();
        }
        if (context != null) {
            try {
                context.getSharedPreferences("RIVERSDK_GLOBAL_LOGIN_SP_STORAGE", Context.MODE_PRIVATE)
                        .edit()
                        .putString("PREF_USER_MODE", "1")
                        .commit();
            } catch (Throwable t) {
                LaunchDiagnostics.record("GameLoginIsolation: write PREF_USER_MODE failed: "
                        + t.getClass().getSimpleName());
            }
        }
        if (cl == null) return;
        try {
            // 1. Đặt PREF_USER_MODE qua com.games37.riversdk.b6.a.Z.x(context, "1")
            if (context != null) {
                try {
                    Class<?> b6aClass = cl.loadClass("com.games37.riversdk.b6.a");
                    Object zInstance = b6aClass.getField("Z").get(null);
                    Method xMethod = b6aClass.getMethod("x", Context.class, String.class);
                    xMethod.invoke(zInstance, context, "1");
                } catch (Throwable t) {
                    LaunchDiagnostics.record("GameLoginIsolation: b6.a.Z userMode skipped: "
                            + t.getClass().getSimpleName());
                }
            }

            // 2. Đặt setUserMode("1") trên RiverSDKSettings
            if (context != null) {
                try {
                    Class<?> sdkInfoClass = cl.loadClass("com.games37.riversdk.core.model.SDKInformation");
                    Object sdkInfo = sdkInfoClass.getMethod("getInstance").invoke(null);
                    Object settings = sdkInfoClass.getMethod("getRiverSDKSettings", Context.class).invoke(sdkInfo, context);
                    if (settings != null) {
                        settings.getClass().getMethod("setUserMode", String.class).invoke(settings, "1");
                    }
                } catch (Throwable t) {
                    LaunchDiagnostics.record("GameLoginIsolation: SDKInformation.setUserMode skipped: "
                            + t.getClass().getSimpleName());
                }
            }

            // 3. Inject trực tiếp GlobalBaseLoginManager (d6.f) vào com.games37.riversdk.c6.b.b
            Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
            Field bField = glmClass.getDeclaredField("b");
            bField.setAccessible(true);
            Object cur = bField.get(null);
            Class<?> fClass = cl.loadClass("com.games37.riversdk.d6.f");
            if (cur == null || !fClass.isInstance(cur)) {
                Object manager = fClass.getDeclaredConstructor().newInstance();
                bField.set(null, manager);
                LaunchDiagnostics.record("GameLoginIsolation: Successfully forced GlobalBaseLoginManager (d6.f) into c6.b.b");
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("GameLoginIsolation: forceGlobalBaseLoginManager error: " + t.getMessage());
        }
    }

    private static boolean hasRealAccountSaved(Context context) {
        if (context == null) return false;
        try {
            SharedPreferences prefs = context.getSharedPreferences("RIVERSDK_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            String type = prefs.getString("PREF_USERTYPE", "");
            if (isAnonymousOrEmpty(type)) {
                SharedPreferences globalPrefs = context.getSharedPreferences(
                        "RIVERSDK_GLOBAL_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
                type = globalPrefs.getString("PREF_USERTYPE", "");
                if (isAnonymousOrEmpty(type)) {
                    return false;
                }
            }
            if (hasAutoLoginFlag(prefs)) {
                return true;
            }
            SharedPreferences globalPrefs = context.getSharedPreferences(
                    "RIVERSDK_GLOBAL_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            return hasAutoLoginFlag(globalPrefs);
        } catch (Throwable t) {
            LaunchDiagnostics.record("GameLoginIsolation: hasRealAccountSaved error: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isAnonymousOrEmpty(String userType) {
        return userType == null || userType.isEmpty()
                || "ANYNOMOUS_TYPE".equals(userType) || "NULL_TYPE".equals(userType);
    }

    private static boolean hasAutoLoginFlag(SharedPreferences prefs) {
        return prefs.getBoolean("PREF_AUTO_LOGON_FLAG", false)
                || prefs.getBoolean("PREF_AUTOLOGIN_V2", false);
    }

    // Synchronous commit() ensures cleared auto-login prefs take effect before RiverSDK reads them.
    @SuppressLint("ApplySharedPref")
    private static void clearAutoLogin(Context context, int region, String reason) {
        for (String file : RIVER_STORAGE_FILES) {
            try {
                SharedPreferences sp = context.getSharedPreferences(file, Context.MODE_PRIVATE);
                sp.edit()
                        .putBoolean("PREF_AUTOLOGIN_V2", false)
                        .putBoolean("PREF_AUTO_LOGON_FLAG", false)
                        .putString("PREF_USER_MODE", "1")
                        .remove("PREF_USERTYPE")
                        .remove("PREF_CUR_USERTYPE")
                        .remove("PREF_ACCOUNT")
                        .remove("PREF_PASSWORD")
                        .remove("PREF_TOKEN")
                        .commit();
            } catch (Throwable t) {
                LaunchDiagnostics.record("GameLoginIsolation: clearAutoLogin failed (" + file + "): "
                        + t.getClass().getSimpleName());
            }
        }
        forceGlobalBaseLoginManager(context.getClassLoader(), context);
        LaunchDiagnostics.record("Game login isolation: region=" + region + "; startup=" + reason);
    }

    /**
     * Yêu cầu hiển thị lại bảng chọn đăng nhập trong lần mở tiếp theo của vùng này.
     */
    static void requestAccountSwitch(String packageName, int region) {
        if (region <= 0 || packageName == null || packageName.isEmpty()) return;
        try {
            File dir = BEnvironment.getDataFilesDir(packageName, region);
            if (!dir.exists()) dir.mkdirs();
            File marker = new File(dir, ".force_login_prompt");
            if (!marker.exists() && !marker.createNewFile()) {
                LaunchDiagnostics.record("Account switch marker creation returned false for region " + region);
            }
            LaunchDiagnostics.record("Account switch marker created for region " + region);
        } catch (Throwable t) {
            LaunchDiagnostics.record("Failed to create account switch marker: " + t.getMessage());
        }
    }
}
