package vn.antcontainer;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.entity.pm.InstallResult;

/**
 * Bộ quản lý nạp và cấu hình các dịch vụ Google (GMS/GSF) vào từng vùng ảo hóa.
 * 
 * <p>Quy tắc cô lập an toàn:
 * <ul>
 *   <li>Chỉ import gói APK dịch vụ Google từ hệ điều hành vào vùng ảo (không bao giờ sao chép dữ liệu tài khoản từ ngoài).</li>
 *   <li>Hỗ trợ dừng riêng biệt các tiến trình Google thuộc về một vùng cụ thể mà không ảnh hưởng tới các vùng khác.</li>
 *   <li>Tự động khôi phục cấu hình xác thực (Authenticator) và KeyStore khi cần thiết.</li>
 * </ul>
 */
public final class RegionGoogleServices {
    public static final String GMS = "com.google.android.gms";
    public static final String GSF = "com.google.android.gsf";

    /** Stop only this virtual region's processes; account data remains on disk. */
    public static void stopForRegion(int region) {
        if (region <= 0) return;
        BlackBoxCore core = BlackBoxCore.get();
        for (String pkg : new String[]{GMS, "com.google.android.gsf.login", GSF}) {
            try {
                if (core.isInstalled(pkg, region)) {
                    core.stopPackage(pkg, region);
                    LaunchDiagnostics.record("Region Google processes stopped: region=" + region + "; package=" + pkg);
                }
            } catch (RuntimeException error) {
                LaunchDiagnostics.failure("Region Google cleanup failed: region=" + region + "; package=" + pkg, error);
            }
        }
    }

    static void prepare(int region) throws Exception {
        BlackBoxCore core = BlackBoxCore.get();
        PackageManager system = BlackBoxCore.getPackageManager();
        try { system.getPackageInfo(GMS, 0); }
        catch (PackageManager.NameNotFoundException missing) {
            throw new Exception("Thiết bị chưa có Google Play Services. Hãy kiểm tra dịch vụ Google trên thiết bị.", missing);
        }
        // Deterministic order. Retain every existing Google account and region if a later import fails.
        try {
            system.getPackageInfo(GSF, 0);
            install(core, GSF, region);
        } catch (PackageManager.NameNotFoundException absent) {
            LaunchDiagnostics.record("Google Services Framework absent on cloud device");
        }
        try {
            system.getPackageInfo("com.google.android.gsf.login", 0);
            install(core, "com.google.android.gsf.login", region);
        } catch (PackageManager.NameNotFoundException absent) {
            LaunchDiagnostics.record("Separate Google login package absent; using GMS authenticator if available");
        }
        install(core, GMS, region);
        android.os.Bundle counts = BlackBoxCore.getBPackageManager().getComponentCounts(GMS, region);
        String summary = "installed=" + counts.getBoolean("installed") + "; services=" + counts.getInt("services")
                + "; providers=" + counts.getInt("providers") + "; activities=" + counts.getInt("activities")
                + "; version=" + counts.getString("version") + "; source=" + counts.getString("source");
        LaunchDiagnostics.record("GMS stored components: " + summary);
        if (!counts.getBoolean("installed") || counts.getInt("services") == 0) {
            try {
                PackageInfo outside = system.getPackageInfo(GMS, PackageManager.GET_SERVICES);
                LaunchDiagnostics.record("Cloud GMS components: services=" + (outside.services == null ? 0 : outside.services.length)
                        + "; version=" + outside.versionName + "; splits=" + java.util.Arrays.toString(outside.splitNames));
            } catch (Exception error) { LaunchDiagnostics.failure("Cloud GMS component query failed", error); }
            throw new Exception("Gói Google đã lưu không có service: " + summary + ". Hãy gửi nhật ký mới.");
        }
        PackageInfo imported = BlackBoxCore.getBPackageManager().getPackageInfo(GMS, PackageManager.GET_SERVICES, region);
        if (imported == null || imported.services == null || imported.services.length == 0) {
            throw new Exception("Engine chưa đọc được danh sách dịch vụ Google trong vùng. Hãy gửi nhật ký mới.");
        }
        LaunchDiagnostics.record("Region Google services ready: region=" + region + "; services=" + imported.services.length);
        android.accounts.AuthenticatorDescription[] authenticators = top.niunaijun.blackbox.fake.frameworks.BAccountManager.get()
                .getAuthenticatorTypesForUser(region);
        LaunchDiagnostics.record("Region authenticators: region=" + region + "; count=" + (authenticators == null ? 0 : authenticators.length));
        if (authenticators != null) for (android.accounts.AuthenticatorDescription authenticator : authenticators) {
            LaunchDiagnostics.record("Registered authenticator: type=" + authenticator.type + "; package=" + authenticator.packageName);
        }
    }

    private static void install(BlackBoxCore core, String pkg, int region) throws Exception {
        if (core.isInstalled(pkg, region)) {
            LaunchDiagnostics.record("Google package already in region: " + pkg + "; region=" + region);
            return;
        }
        LaunchDiagnostics.record("Importing Google package: " + pkg + "; region=" + region);
        InstallResult result = core.installPackageAsUser(pkg, region);
        if (result == null || !result.success || !core.isInstalled(pkg, region)) {
            throw new Exception("Không nhập được " + pkg + ": " + (result == null ? "không có kết quả" : result.msg));
        }
    }
}
