package top.niunaijun.blackbox.utils.compat;

import android.content.Context;
import android.content.pm.PackageManager;
import java.lang.reflect.Method;

/** Compatibility for GSF's own region-local provider initialization. */
public final class GsfProviderCompat {
    private GsfProviderCompat() { }

    public static void useLocalStorage(Context context) throws Exception {
        if (context.checkSelfPermission("android.permission.READ_DEVICE_CONFIG")
                == PackageManager.PERMISSION_GRANTED) return;
        // This GSF build defaults this optional migration flag to false. Keep its
        // existing local SQLite backend when privileged DeviceConfig is unavailable.
        Class<?> state = context.getClassLoader().loadClass(
                "com.google.android.gsf.gservices.GservicesStorageState");
        Method setter = state.getDeclaredMethod("setEnableGmsCoreStorageFlagForTest", boolean.class);
        setter.setAccessible(true);
        setter.invoke(null, false);
    }

}
