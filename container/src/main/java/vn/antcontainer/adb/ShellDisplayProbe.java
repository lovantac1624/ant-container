package vn.antcontainer.adb;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.system.Os;
import android.view.Display;
import android.view.Surface;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Chương trình kiểm tra chạy độc lập dưới quyền ADB shell (UID 2000) qua {@code app_process}:
 * <pre>
 *   CLASSPATH=&lt;apk&gt; app_process /system/bin vn.antcontainer.adb.ShellDisplayProbe [quick|sleep]
 * </pre>
 *
 * <p>Kiểm chứng thực tế trên thiết bị không root:</p>
 * <ol>
 *   <li>Đọc giá trị cờ {@code VIRTUAL_DISPLAY_FLAG_*} từ chính framework của ROM.</li>
 *   <li>Thử tạo VirtualDisplay (gắn {@link ImageReader}) với
 *       {@code TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED} ở UID 2000 và đọc
 *       {@code displayGroupId} + {@code state} thật từ {@code DisplayManagerGlobal}.</li>
 *   <li>Chế độ {@code quick}: thử tắt tấm nền Display 0 trong 1,8 giây bằng
 *       {@code SurfaceControl.setDisplayPowerMode(OFF)} (kiểu scrcpy --turn-screen-off)
 *       rồi tự động bật lại {@code POWER_MODE_NORMAL} trong khối {@code finally}.</li>
 *   <li>Chế độ {@code sleep}: giữ VirtualDisplay sống 10,5 giây để người dùng bấm nút nguồn
 *       tắt màn hình rồi bật lại, ghi nhận trạng thái {@code isInteractive}, {@code Display 0}
 *       và {@code VirtualDisplay} trong lúc máy đang ngủ.</li>
 * </ol>
 */
public final class ShellDisplayProbe {

    private static final int POWER_MODE_OFF = 0;
    private static final int POWER_MODE_NORMAL = 2;

    private static final String[] FLAG_NAMES = new String[]{
            "VIRTUAL_DISPLAY_FLAG_PUBLIC",
            "VIRTUAL_DISPLAY_FLAG_PRESENTATION",
            "VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY",
            "VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH",
            "VIRTUAL_DISPLAY_FLAG_TRUSTED",
            "VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP",
            "VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED",
            "VIRTUAL_DISPLAY_FLAG_OWN_FOCUS",
            "VIRTUAL_DISPLAY_FLAG_DEVICE_DISPLAY_GROUP"
    };

    private ShellDisplayProbe() {}

    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        String mode = (args != null && args.length > 0 && args[0] != null)
                ? args[0].trim().toLowerCase(java.util.Locale.US)
                : "quick";

        String uidDropState = ShellVirtualDisplayDaemon.dropRootToShellUidIfNeeded();
        System.out.println("PROBE_BEGIN mode=" + mode
                + " sdk=" + Build.VERSION.SDK_INT
                + " model=" + Build.MODEL
                + " uid=" + Process.myUid()
                + " uidState=" + uidDropState
                + " pid=" + Process.myPid());

        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
        } catch (Throwable t) {
            System.out.println("LOOPER_WARN=" + describe(t));
        }

        Context shellContext = buildShellContext();
        int fPublic = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_PUBLIC", DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC);
        int fOwnContent = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY", DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        int fSupportsTouch = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH", 0);
        int fTrusted = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_TRUSTED", 0);
        int fOwnGroup = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP", 0);
        int fAlwaysUnlocked = readDisplayFlag("VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED", 0);

        printResolvedFlags();

        ImageReader reader = null;
        VirtualDisplay vd = null;
        int vdDisplayId = -1;
        try {
            reader = ImageReader.newInstance(320, 640, PixelFormat.RGBA_8888, 2);
            Surface surface = reader.getSurface();

            int baseFlags = fPublic | fOwnContent | fSupportsTouch;
            int[] flagCombos = new int[]{
                    baseFlags | fTrusted | fOwnGroup | fAlwaysUnlocked,
                    baseFlags | fTrusted | fOwnGroup,
                    baseFlags | fTrusted,
                    fPublic | fOwnContent
            };
            String[] comboNames = new String[]{
                    "TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED",
                    "TRUSTED+OWN_GROUP",
                    "TRUSTED_ONLY",
                    "PUBLIC_OWN_CONTENT_ONLY"
            };

            String winnerCombo = null;
            for (int i = 0; i < flagCombos.length; i++) {
                int flags = flagCombos[i];
                String comboName = comboNames[i];
                if (i == 0 && (fOwnGroup == 0 || fAlwaysUnlocked == 0)) {
                    System.out.println("VD_TRY combo=" + comboName + " SKIPPED (missing hidden flags)");
                    continue;
                }
                if (i == 1 && fOwnGroup == 0) {
                    System.out.println("VD_TRY combo=" + comboName + " SKIPPED (missing OWN_DISPLAY_GROUP)");
                    continue;
                }
                if (i == 2 && fTrusted == 0) {
                    System.out.println("VD_TRY combo=" + comboName + " SKIPPED (missing TRUSTED)");
                    continue;
                }
                try {
                    vd = createVirtualDisplayAsShell(shellContext, "AntShellProbeVD", 320, 640, 160, surface, flags);
                    if (vd != null && vd.getDisplay() != null) {
                        vdDisplayId = vd.getDisplay().getDisplayId();
                        winnerCombo = comboName;
                        DisplaySnapshot snap = queryDisplaySnapshot(vdDisplayId);
                        System.out.println("VD_CREATE_OK combo=" + comboName
                                + " reqFlags=0x" + Integer.toHexString(flags)
                                + " displayId=" + vdDisplayId
                                + " groupId=" + snap.displayGroupId
                                + " state=" + stateName(snap.state)
                                + " infoFlags=0x" + Integer.toHexString(snap.flags));
                        break;
                    } else {
                        System.out.println("VD_TRY combo=" + comboName + " RETURNED_NULL");
                    }
                } catch (Throwable err) {
                    System.out.println("VD_TRY combo=" + comboName + " FAILED=" + describe(err));
                }
            }

            if (winnerCombo == null) {
                System.out.println("VD_CREATE_RESULT=FAILED_ALL");
            }

            if ("sleep".equals(mode)) {
                runPowerButtonSleepProbe(vdDisplayId);
            } else {
                runScrcpyPowerModeProbe(vdDisplayId);
            }
        } catch (Throwable fatal) {
            System.out.println("PROBE_FATAL=" + describe(fatal));
        } finally {
            try {
                if (vd != null) {
                    vd.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (Throwable ignored) {
            }
            System.out.println("PROBE_END");
        }
    }

    private static void printResolvedFlags() {
        StringBuilder sb = new StringBuilder("FRAMEWORK_FLAGS:");
        for (String name : FLAG_NAMES) {
            int val = readDisplayFlag(name, -1);
            sb.append(' ').append(name.replace("VIRTUAL_DISPLAY_FLAG_", ""))
                    .append('=').append(val >= 0 ? "0x" + Integer.toHexString(val) : "NONE");
        }
        System.out.println(sb.toString());
    }

    private static int readDisplayFlag(String fieldName, int fallback) {
        try {
            Field f = DisplayManager.class.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getInt(null);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static Context buildShellContext() {
        Context base = null;
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Method systemMain = atClass.getDeclaredMethod("systemMain");
            systemMain.setAccessible(true);
            Object at = systemMain.invoke(null);
            if (at != null) {
                Method getSystemContext = atClass.getDeclaredMethod("getSystemContext");
                getSystemContext.setAccessible(true);
                base = (Context) getSystemContext.invoke(at);
            }
        } catch (Throwable t) {
            System.out.println("SYSTEM_CONTEXT_WARN=" + describe(t));
        }
        return new FakeShellContext(base);
    }

    @SuppressLint("NewApi")
    private static final class FakeShellContext extends ContextWrapper {
        private final String identityPackage;

        FakeShellContext(Context base) {
            super(base);
            String[] candidates = ShellVirtualDisplayDaemon.candidatePackagesForUid(Process.myUid());
            this.identityPackage = (candidates.length > 0) ? candidates[0] : "com.android.shell";
        }

        @Override
        public String getPackageName() {
            return identityPackage;
        }

        @Override
        public String getOpPackageName() {
            return identityPackage;
        }

        @Override
        public String getAttributionTag() {
            return null;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public AttributionSource getAttributionSource() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return new AttributionSource.Builder(Process.myUid())
                        .setPackageName(identityPackage)
                        .build();
            }
            return super.getAttributionSource();
        }

        @Override
        public int getDeviceId() {
            return 0;
        }
    }

    private static VirtualDisplay createVirtualDisplayAsShell(
            Context shellContext,
            String name,
            int width,
            int height,
            int dpi,
            Surface surface,
            int flags) throws Exception {
        Constructor<DisplayManager> ctor = DisplayManager.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        DisplayManager dm = ctor.newInstance(shellContext);
        try {
            return dm.createVirtualDisplay(name, width, height, dpi, surface, flags);
        } catch (NoSuchMethodError | Exception primaryErr) {
            // Fallback: Android 13/14+ DisplayManager.createVirtualDisplay(VirtualDisplayConfig)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    Class<?> cfgClass = Class.forName("android.hardware.display.VirtualDisplayConfig");
                    Class<?> builderClass = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
                    Object builder = builderClass
                            .getConstructor(String.class, int.class, int.class, int.class)
                            .newInstance(name, width, height, dpi);
                    builderClass.getMethod("setSurface", Surface.class).invoke(builder, surface);
                    builderClass.getMethod("setFlags", int.class).invoke(builder, flags);
                    Object config = builderClass.getMethod("build").invoke(builder);
                    Method createMethod = DisplayManager.class.getMethod("createVirtualDisplay", cfgClass);
                    return (VirtualDisplay) createMethod.invoke(dm, config);
                } catch (Throwable fallbackErr) {
                    throw primaryErr;
                }
            }
            throw primaryErr;
        }
    }

    private static final class DisplaySnapshot {
        final int state;
        final int flags;
        final int displayGroupId;

        DisplaySnapshot(int state, int flags, int displayGroupId) {
            this.state = state;
            this.flags = flags;
            this.displayGroupId = displayGroupId;
        }
    }

    private static DisplaySnapshot queryDisplaySnapshot(int displayId) {
        if (displayId < 0) {
            return new DisplaySnapshot(-1, 0, -1);
        }
        try {
            Class<?> dmgClass = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object dmg = dmgClass.getMethod("getInstance").invoke(null);
            Object info = dmgClass.getMethod("getDisplayInfo", int.class).invoke(dmg, displayId);
            if (info == null) {
                return new DisplaySnapshot(-1, 0, -1);
            }
            int state = readIntFieldSafe(info, "state", -1);
            int flags = readIntFieldSafe(info, "flags", 0);
            int groupId = readIntFieldSafe(info, "displayGroupId", -1);
            return new DisplaySnapshot(state, flags, groupId);
        } catch (Throwable t) {
            return new DisplaySnapshot(-1, 0, -1);
        }
    }

    private static int readIntFieldSafe(Object obj, String fieldName, int fallback) {
        try {
            Field f = obj.getClass().getField(fieldName);
            return f.getInt(obj);
        } catch (Throwable ignored) {
            try {
                Field f = obj.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.getInt(obj);
            } catch (Throwable ignored2) {
                return fallback;
            }
        }
    }

    private static Boolean queryIsInteractive() {
        try {
            Class<?> smClass = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) smClass.getMethod("getService", String.class).invoke(null, "power");
            if (binder == null) return null;
            Class<?> stubClass = Class.forName("android.os.IPowerManager$Stub");
            Object pm = stubClass.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (pm == null) return null;
            return (Boolean) pm.getClass().getMethod("isInteractive").invoke(pm);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void runScrcpyPowerModeProbe(int vdDisplayId) {
        IBinder token = null;
        String tokenSource = "none";
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                token = resolvePhysicalDisplayTokenApi34();
                if (token != null) {
                    tokenSource = "DisplayControl(services.jar)";
                }
            }
            if (token == null) {
                token = resolvePhysicalDisplayTokenLegacy();
                if (token != null) {
                    tokenSource = "SurfaceControl(legacy)";
                }
            }
        } catch (Throwable err) {
            System.out.println("POWER_TOKEN_ERROR=" + describe(err));
        }

        if (token == null) {
            System.out.println("POWER_MODE_PROBE=NO_PHYSICAL_TOKEN");
            return;
        }
        System.out.println("POWER_TOKEN_OK source=" + tokenSource);

        boolean turnedOff = false;
        try {
            Class<?> scClass = Class.forName("android.view.SurfaceControl");
            Method setPowerMode = scClass.getMethod("setDisplayPowerMode", IBinder.class, int.class);
            setPowerMode.invoke(null, token, POWER_MODE_OFF);
            turnedOff = true;
            System.out.println("POWER_MODE_OFF_CALLED=OK");

            Thread.sleep(1800L);

            Boolean interactive = queryIsInteractive();
            DisplaySnapshot d0 = queryDisplaySnapshot(Display.DEFAULT_DISPLAY);
            DisplaySnapshot vdSnap = queryDisplaySnapshot(vdDisplayId);
            System.out.println("POWER_MODE_OFF_SNAPSHOT interactive=" + interactive
                    + " d0State=" + stateName(d0.state)
                    + " vdState=" + stateName(vdSnap.state)
                    + " vdGroupId=" + vdSnap.displayGroupId);
        } catch (Throwable err) {
            System.out.println("POWER_MODE_OFF_FAILED=" + describe(err));
        } finally {
            if (turnedOff) {
                try {
                    Class<?> scClass = Class.forName("android.view.SurfaceControl");
                    Method setPowerMode = scClass.getMethod("setDisplayPowerMode", IBinder.class, int.class);
                    setPowerMode.invoke(null, token, POWER_MODE_NORMAL);
                    System.out.println("POWER_MODE_RESTORED=OK");
                } catch (Throwable restoreErr) {
                    System.out.println("POWER_MODE_RESTORE_FAILED=" + describe(restoreErr));
                }
            }
        }
    }

    // Executed strictly inside standalone ADB shell app_process (UID 2000), never inside app process.
    @SuppressLint({"BlockedPrivateApi", "PrivateApi", "DiscouragedPrivateApi"})
    private static IBinder resolvePhysicalDisplayTokenApi34() {
        try {
            String classPath = Os.getenv("SYSTEMSERVERCLASSPATH");
            if (classPath == null || classPath.trim().isEmpty()) {
                classPath = "/system/framework/services.jar";
            }
            Class<?> factoryClass = Class.forName("com.android.internal.os.ClassLoaderFactory");
            Method createCl = factoryClass.getDeclaredMethod(
                    "createClassLoader",
                    String.class,
                    String.class,
                    String.class,
                    ClassLoader.class,
                    int.class,
                    boolean.class,
                    String.class);
            createCl.setAccessible(true);
            ClassLoader cl = (ClassLoader) createCl.invoke(
                    null,
                    classPath,
                    null,
                    null,
                    ClassLoader.getSystemClassLoader(),
                    Build.VERSION.SDK_INT,
                    true,
                    null);
            Class<?> dcClass = cl.loadClass("com.android.server.display.DisplayControl");
            loadAndroidServersNativeLibrary(cl, dcClass);
            long[] ids = (long[]) dcClass.getMethod("getPhysicalDisplayIds").invoke(null);
            if (ids != null && ids.length > 0) {
                return (IBinder) dcClass.getMethod("getPhysicalDisplayToken", long.class).invoke(null, ids[0]);
            }
        } catch (Throwable err) {
            System.out.println("DISPLAY_CONTROL_API34_ERR=" + describe(err));
        }
        return null;
    }

    // Executed strictly inside standalone ADB shell app_process (UID 2000), never inside app process.
    @SuppressLint({"BlockedPrivateApi", "PrivateApi", "DiscouragedPrivateApi"})
    private static void loadAndroidServersNativeLibrary(ClassLoader cl, Class<?> dcClass) {
        try {
            Method loadLib = Runtime.class.getDeclaredMethod("loadLibrary0", ClassLoader.class, String.class);
            loadLib.setAccessible(true);
            loadLib.invoke(Runtime.getRuntime(), cl, "android_servers");
            return;
        } catch (Throwable ignored) {
        }
        try {
            Method loadLib = Runtime.class.getDeclaredMethod("loadLibrary0", Class.class, String.class);
            loadLib.setAccessible(true);
            loadLib.invoke(Runtime.getRuntime(), dcClass, "android_servers");
        } catch (Throwable err) {
            System.out.println("LOAD_ANDROID_SERVERS_WARN=" + describe(err));
        }
    }

    private static IBinder resolvePhysicalDisplayTokenLegacy() {
        try {
            Class<?> scClass = Class.forName("android.view.SurfaceControl");
            try {
                long[] ids = (long[]) scClass.getMethod("getPhysicalDisplayIds").invoke(null);
                if (ids != null && ids.length > 0) {
                    return (IBinder) scClass.getMethod("getPhysicalDisplayToken", long.class).invoke(null, ids[0]);
                }
            } catch (NoSuchMethodException ignored) {
            }
            try {
                return (IBinder) scClass.getMethod("getInternalDisplayToken").invoke(null);
            } catch (NoSuchMethodException ignored) {
            }
        } catch (Throwable err) {
            System.out.println("SURFACE_CONTROL_LEGACY_ERR=" + describe(err));
        }
        return null;
    }

    private static void runPowerButtonSleepProbe(int vdDisplayId) {
        System.out.println("SLEEP_PROBE_START vdDisplayId=" + vdDisplayId + " durationMs=10500");
        boolean sawSleep = false;
        boolean vdOnDuringSleep = false;
        boolean vdOffDuringSleep = false;
        int d0StateDuringSleep = -1;
        int vdStateDuringSleep = -1;
        int wakeTicksAfterSleep = 0;
        String lastKey = "";

        long startMs = System.currentTimeMillis();
        for (int tick = 0; tick < 21; tick++) {
            Boolean interactive = queryIsInteractive();
            DisplaySnapshot d0 = queryDisplaySnapshot(Display.DEFAULT_DISPLAY);
            DisplaySnapshot vd = queryDisplaySnapshot(vdDisplayId);

            boolean sleeping = Boolean.FALSE.equals(interactive) || d0.state == Display.STATE_OFF;
            if (sleeping) {
                sawSleep = true;
                d0StateDuringSleep = d0.state;
                vdStateDuringSleep = vd.state;
                if (vd.state == Display.STATE_ON) {
                    vdOnDuringSleep = true;
                } else {
                    vdOffDuringSleep = true;
                }
                wakeTicksAfterSleep = 0;
            } else if (sawSleep && Boolean.TRUE.equals(interactive)) {
                wakeTicksAfterSleep++;
            }

            String key = interactive + "|" + d0.state + "|" + vd.state;
            if (!key.equals(lastKey)) {
                lastKey = key;
                System.out.println("SLEEP_STATE t=" + (System.currentTimeMillis() - startMs) + "ms"
                        + " interactive=" + interactive
                        + " d0State=" + stateName(d0.state)
                        + " vdState=" + stateName(vd.state)
                        + " vdGroupId=" + vd.displayGroupId);
            }

            if (wakeTicksAfterSleep >= 2) {
                break;
            }
            try {
                Thread.sleep(500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        System.out.println("SLEEP_PROBE_SUMMARY sawSleep=" + sawSleep
                + " d0DuringSleep=" + stateName(d0StateDuringSleep)
                + " vdDuringSleep=" + stateName(vdStateDuringSleep)
                + " vdOnDuringSleep=" + vdOnDuringSleep
                + " vdOffDuringSleep=" + vdOffDuringSleep);
    }

    private static String stateName(int state) {
        switch (state) {
            case Display.STATE_OFF:
                return "STATE_OFF(1)";
            case Display.STATE_ON:
                return "STATE_ON(2)";
            case Display.STATE_DOZE:
                return "STATE_DOZE(3)";
            case Display.STATE_DOZE_SUSPEND:
                return "STATE_DOZE_SUSPEND(4)";
            case 6: // Display.STATE_ON_SUSPEND (API 28+)
                return "STATE_ON_SUSPEND(6)";
            case Display.STATE_UNKNOWN:
                return "STATE_UNKNOWN(0)";
            default:
                return "STATE_" + state;
        }
    }

    private static String describe(Throwable t) {
        if (t == null) return "null";
        Throwable root = t;
        int depth = 0;
        while (root.getCause() != null && root.getCause() != root && depth < 6) {
            root = root.getCause();
            depth++;
        }
        if (root != t) {
            return t.getClass().getSimpleName() + " -> " + root.getClass().getSimpleName() + ": " + root.getMessage();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
