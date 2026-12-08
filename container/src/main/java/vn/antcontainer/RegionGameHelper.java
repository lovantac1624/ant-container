package vn.antcontainer;

import android.content.Context;
import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Chuẩn bị môi trường khởi chạy game cho Vùng (Google Services, Shared Assets, Cache).
 */
public final class RegionGameHelper {
    private RegionGameHelper() {}

    public static void prepareRegionEnvironment(Context context, String packageName, int regionId) {
        BlackBoxCore core = BlackBoxCore.get();
        if (top.niunaijun.blackbox.utils.compat.AntGoogleServicesRoute.requiresGoogle(packageName)) {
            if (!core.isInstalled(RegionGoogleServices.GMS, regionId)) {
                try {
                    RegionGoogleServices.prepare(regionId);
                    LaunchDiagnostics.record("Region Google Services prepared: region=" + regionId);
                } catch (Throwable t) {
                    LaunchDiagnostics.record("GMS prepare warning: " + t.getMessage());
                }
            }
        }
        try {
            SharedGameStartup.prepare(packageName, regionId, false);
        } catch (Throwable t) {
            LaunchDiagnostics.record("SharedGameStartup warning: " + t.getMessage());
        }
    }
}
