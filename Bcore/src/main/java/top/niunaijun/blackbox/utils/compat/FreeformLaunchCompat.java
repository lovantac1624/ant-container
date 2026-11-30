package top.niunaijun.blackbox.utils.compat;

import android.app.ActivityOptions;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Bundle;

import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.proxy.ProxyActivity;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;

public final class FreeformLaunchCompat {
    // ActivityOptions' Android 13 windowing-mode field. Mode 5 is WINDOWING_MODE_FREEFORM.
    private static final String WINDOWING_MODE = "android.activity.windowingMode";
    private static final String WINDOWING_MODE_ALT = "android:activity.windowingMode";
    private static final String PRESERVE_EXISTING_TASK = "vn.antcontainer.preserveExistingTask";
    private static final int FREEFORM = 5;

    private FreeformLaunchCompat() {}

    public static Bundle create(Rect bounds) {
        return create(bounds, FREEFORM);
    }

    /** Open a new region fullscreen; bring an existing region forward without resizing it. */
    public static Bundle createRegionLaunch(Rect screenBounds) {
        Bundle options = createFullscreen(screenBounds);
        options.putBoolean(PRESERVE_EXISTING_TASK, true);
        return options;
    }

    public static Bundle createWindowRegionLaunch(Rect bounds) {
        Bundle options = create(bounds);
        options.putBoolean(PRESERVE_EXISTING_TASK, true);
        options.putBoolean("vn.antcontainer.windowRegion", true);
        return options;
    }

    public static boolean requestsWindow(Bundle options) {
        return options != null && options.getBoolean("vn.antcontainer.windowRegion", false);
    }

    public static boolean preservesExistingTask(Bundle options) {
        return options != null && options.getBoolean(PRESERVE_EXISTING_TASK, false);
    }

    public static Bundle createFullscreen(Rect bounds) {
        // moveTaskToFront evaluates the requested mode when launch bounds are supplied.
        if (bounds != null && !bounds.isEmpty()) {
            Rect safe = new Rect(bounds);
            safe.offsetTo(0, 0);
            return create(safe, 1);
        }
        return create(null, 1);
    }

    private static Bundle create(Rect bounds, int windowingMode) {
        ActivityOptions activityOptions = ActivityOptions.makeBasic();
        if (bounds != null && !bounds.isEmpty()) {
            activityOptions.setLaunchBounds(bounds);
            invokeOption(activityOptions, "semSetLaunchBounds", Rect.class, bounds);
            invokeOption(activityOptions, "setSemLaunchBounds", Rect.class, bounds);
        }
        invokeOption(activityOptions, "setLaunchWindowingMode", int.class, windowingMode);
        invokeOption(activityOptions, "semSetLaunchWindowingMode", int.class, windowingMode);
        Bundle options = activityOptions.toBundle();
        options.putInt(WINDOWING_MODE, windowingMode);
        options.putInt(WINDOWING_MODE_ALT, windowingMode);
        if (bounds != null && !bounds.isEmpty()) {
            options.putParcelable("android:activity.launchBounds", bounds);
            options.putParcelable("android.activity.launchBounds", bounds);
        }
        return options;
    }

    private static void invokeOption(ActivityOptions activityOptions, String methodName,
                                     Class<?> paramType, Object arg) {
        try {
            java.lang.reflect.Method method = ActivityOptions.class.getMethod(methodName, paramType);
            method.invoke(activityOptions, arg);
        } catch (Throwable error) {
            Slog.d("FreeformLaunch", "ActivityOptions." + methodName + " skipped: " + error.getMessage());
        }
    }

    public static Bundle sanitize(Bundle options) {
        if (options == null) return null;
        options.setClassLoader(Rect.class.getClassLoader());
        int mode = options.getInt(WINDOWING_MODE_ALT, options.getInt(WINDOWING_MODE, 0));
        Rect bounds = null;
        try {
            bounds = options.getParcelable("android:activity.launchBounds");
            if (bounds == null) {
                bounds = options.getParcelable("android.activity.launchBounds");
            }
        } catch (Throwable error) {
            Slog.d("FreeformLaunch", "Unable to read launchBounds from options: " + error.getMessage());
        }
        if (mode == 1) return preservesExistingTask(options)
                ? createRegionLaunch(bounds) : createFullscreen(bounds);
        if (mode != FREEFORM && (bounds == null || bounds.isEmpty())) return null;
        return requestsWindow(options) ? createWindowRegionLaunch(bounds) : create(bounds);
    }

    public static void restoreRegionWindows(ActivityManager manager, int targetTaskId) {
        restoreRegionWindows(manager, targetTaskId, taskId -> true);
    }

    public static void restoreRegionWindows(ActivityManager manager, int targetTaskId,
                                            java.util.function.IntPredicate restoreTask) {
        // Bringing the full-screen region picker forward covers earlier floating tasks.
        List<ActivityManager.AppTask> tasks = manager.getAppTasks();
        for (int i = tasks.size() - 1; i >= 0; i--) {
            try {
                ActivityManager.RecentTaskInfo info = tasks.get(i).getTaskInfo();
                ComponentName component = info.baseIntent.getComponent();
                if (!info.isRunning || info.taskId == targetTaskId || !restoreTask.test(info.taskId) || component == null
                        || !BlackBoxCore.getHostPkg().equals(component.getPackageName())
                        || !component.getClassName().contains("ProxyActivity")) {
                    continue;
                }
                Object configuration = Reflector.with(info).field("configuration").get();
                Object window = Reflector.with(configuration).field("windowConfiguration").get();
                int mode = Reflector.with(window).method("getWindowingMode").call();
                if (mode == FREEFORM) {
                    Rect bounds = Reflector.with(window).method("getBounds").call();
                    if (bounds != null && !bounds.isEmpty()) {
                        // AppTask.moveToFront can reuse the fullscreen launch bounds
                        // on VMOS. Supply this peer's current mode and rectangle.
                        manager.moveTaskToFront(info.taskId, 0, create(new Rect(bounds)));
                    }
                }
            } catch (Throwable e) {
                Slog.w("FreeformLaunch", "Unable to restore a region window: " + e.getClass().getSimpleName());
            }
        }
    }
}
