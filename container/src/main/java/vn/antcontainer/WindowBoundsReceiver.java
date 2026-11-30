package vn.antcontainer;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.compat.FreeformLaunchCompat;

/**
 * Applies bounds to the existing system task, preserving the game's live
 * surface and input.
 */
public final class WindowBoundsReceiver extends BroadcastReceiver {
    public static final String TASK = "window_task";
    public static final String BOUNDS = "window_bounds";
    private static final String SHOW = "window_show";
    private static final String FULLSCREEN = "window_fullscreen";
    private static final ExecutorService RESIZE_WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("WindowBounds-Resize", true);
    private static final Map<Integer, Rect> PENDING = new LinkedHashMap<>();

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context context, Intent intent) {
        if (intent == null)
            return;
        int taskId = intent.getIntExtra(TASK, -1);
        if (intent.getBooleanExtra("remember_bounds", false)) {
            int region = intent.getIntExtra("extra_region", -1);
            Rect actual = intent.getParcelableExtra(BOUNDS);
            int sysTop = intent.getIntExtra("extra_caption_top", -1);
            if (region > 0 && actual != null && !actual.isEmpty()) {
                Context host = context.getApplicationContext();
                RESIZE_WORKER.execute(() -> {
                    int resolvedSysTop = sysTop;
                    if (sysTop >= 0) {
                        host.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                                .edit().putInt("sys_caption_top", sysTop).apply();
                    } else {
                        resolvedSysTop = Math.max(0, host.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                                .getInt("sys_caption_top", 0));
                    }
                    int captionH = Math.round(24 * host.getResources().getDisplayMetrics().density) + resolvedSysTop;
                    int contentH = actual.height() - captionH;
                    if (contentH > 0 && Math.abs((actual.width() / (float) contentH) - (9f / 20f)) <= 0.03f) {
                        RegionWindowPlacement.save(host, region, actual);
                    }
                });
            }
            return;
        }
        if (intent.getBooleanExtra("remember_window", false)) {
            Context host = context.getApplicationContext();
            RESIZE_WORKER.execute(() -> rememberTask(host, taskId));
            return;
        }
        Rect bounds = intent.getParcelableExtra(BOUNDS);
        boolean fullscreen = intent.getBooleanExtra(FULLSCREEN, false);
        if (taskId <= 0 || (!fullscreen && (bounds == null || bounds.isEmpty())))
            return;
        if (!ownsTask(context, taskId)) {
            LaunchDiagnostics.record("Window resize rejected: unknown task=" + taskId);
            return;
        }
        if (fullscreen)
            setWindowMode(context, taskId, null);
        else if (intent.getBooleanExtra(SHOW, false)) {
            int region = regionForTask(context, taskId);
            Rect targetBounds = bounds;
            if (targetBounds == null && region > 0) {
                targetBounds = RegionWindowPlacement.load(context, region,
                        smallRegionBounds(context, region), screenBounds(context));
            } else if (region > 0 && targetBounds != null) {
                RegionWindowPlacement.save(context, region, targetBounds);
            }
            showWindow(context, taskId, targetBounds);
            if (targetBounds != null) {
                applyRootResize(taskId, targetBounds);
            }
        }
        else {
            showWindow(context, taskId, bounds);
            applyRootResize(taskId, bounds);
        }
    }

    static int headerHeight(Context context) {
        int sysTop = Math.max(0, context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getInt("sys_caption_top", 0));
        return Math.round(24 * context.getResources().getDisplayMetrics().density) + sysTop;
    }

    static void requestRememberBounds(Context context, int region, Rect bounds) {
        requestRememberBounds(context, region, bounds, -1);
    }

    static void requestRememberBounds(Context context, int region, Rect bounds, int sysCaptionTop) {
        if (region <= 0 || bounds == null || bounds.isEmpty()) return;
        Intent command = new Intent();
        command.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), WindowBoundsReceiver.class.getName()));
        command.putExtra("extra_region", region);
        command.putExtra(BOUNDS, new Rect(bounds));
        if (sysCaptionTop >= 0) {
            command.putExtra("extra_caption_top", sysCaptionTop);
        }
        command.putExtra("remember_bounds", true);
        Context host = BlackBoxCore.getContext();
        (host == null ? context : host).sendBroadcast(command);
    }

    static void requestRemember(Context context, int taskId) {
        Intent command = new Intent();
        command.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), WindowBoundsReceiver.class.getName()));
        command.putExtra(TASK, taskId).putExtra("remember_window", true);
        Context host = BlackBoxCore.getContext();
        (host == null ? context : host).sendBroadcast(command);
    }

    static void rememberTask(Context context, int taskId) {
        if (taskId <= 0) return;
        // BUG-08 FIX: windowConfiguration only exists on API 26+. Skip on older devices
        // instead of silently swallowing the NoSuchFieldException so that placement
        // data is never corrupted by a failed reflection call.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return;
            for (ActivityManager.AppTask task : manager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info == null || taskId(info) != taskId || info.baseIntent == null) continue;
                ComponentName component = info.baseIntent.getComponent();
                android.net.Uri uri = info.baseIntent.getData();
                if (component == null || !BlackBoxCore.getHostPkg().equals(component.getPackageName())
                        || !component.getClassName().contains("ProxyActivity") || uri == null
                        || !"region".equals(uri.getScheme()) || !"window".equals(uri.getHost())) return;
                int region = Integer.parseInt(uri.getLastPathSegment());
                Object config = info.getClass().getField("configuration").get(info);
                Object window = config.getClass().getField("windowConfiguration").get(config);
                int mode = (Integer) window.getClass().getMethod("getWindowingMode").invoke(window);
                if (mode != 5) return;
                Rect bounds = (Rect) window.getClass().getMethod("getBounds").invoke(window);
                Rect screen = screenBounds(context);
                if (screen.height() > screen.width() && bounds != null && bounds.width() > bounds.height()) return;
                int captionH = headerHeight(context);
                int contentH = bounds != null ? bounds.height() - captionH : 0;
                if (bounds != null && !bounds.isEmpty()
                        && contentH > 0
                        && Math.abs((bounds.width() / (float) contentH) - (9f / 20f)) <= 0.03f
                        && (bounds.width() < screen.width() || bounds.height() < screen.height())) {
                    RegionWindowPlacement.save(context, region, new Rect(bounds));
                }
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            LaunchDiagnostics.record("Window placement unavailable: " + error.getClass().getSimpleName());
        }
    }

    private static int regionForTask(Context context, int taskId) {
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return -1;
            for (ActivityManager.AppTask task : manager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info == null || taskId(info) != taskId || info.baseIntent == null) continue;
                android.net.Uri uri = info.baseIntent.getData();
                if (uri != null && "region".equals(uri.getScheme()) && "window".equals(uri.getHost()))
                    return Integer.parseInt(uri.getLastPathSegment());
            }
        } catch (RuntimeException t) {
            LaunchDiagnostics.recordThrottled(
                    "bounds_region_for_task",
                    "regionForTask lookup failed: " + t.getClass().getSimpleName(),
                    15_000L);
        }
        return -1;
    }

    static boolean ownsTask(Context context, int taskId) {
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null)
                return false;
            for (ActivityManager.AppTask task : manager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info != null && taskId(info) == taskId)
                    return true;
            }
        } catch (RuntimeException error) {
            LaunchDiagnostics.record("Window task query failed: " + error.getClass().getSimpleName());
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    static int taskId(ActivityManager.RecentTaskInfo info) {
        return Build.VERSION.SDK_INT >= 29 ? info.taskId : info.id;
    }

    static Rect taskBounds(Context context, int taskId) {
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null)
                return null;
            for (ActivityManager.AppTask task : manager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info == null || taskId(info) != taskId)
                    continue;
                Object config = info.getClass().getField("configuration").get(info);
                Object window = config.getClass().getField("windowConfiguration").get(config);
                Rect bounds = (Rect) window.getClass().getMethod("getBounds").invoke(window);
                if (bounds != null && !bounds.isEmpty())
                    return new Rect(bounds);
            }
        } catch (ReflectiveOperationException | RuntimeException err) {
            // Older VMOS builds may expose only the decor view bounds.
            LaunchDiagnostics.recordThrottled(
                    "bounds_task_reflection",
                    "taskBounds reflection fallback: " + err.getClass().getSimpleName(),
                    30_000L);
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    static Rect screenBounds(Context context) {
        Context host = BlackBoxCore.getContext();
        if (host == null)
            host = context.getApplicationContext();
        Context displayCtx = OverlayDisplayContext.forDefaultDisplay(host);
        WindowManager manager = displayCtx != null
                ? displayCtx.getSystemService(WindowManager.class)
                : host.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 30 && manager != null) {
            try {
                android.view.WindowMetrics metrics = manager.getMaximumWindowMetrics();
                if (metrics != null && metrics.getBounds() != null) {
                    Rect area = new Rect(metrics.getBounds());
                    area.offsetTo(0, 0);
                    return area;
                }
            } catch (Throwable err) {
                LaunchDiagnostics.recordThrottled(
                        "bounds_max_metrics",
                        "MaximumWindowMetrics lookup failed: " + err.getClass().getSimpleName(),
                        30_000L);
            }
        }
        if (manager != null) {
            try {
                Point size = new Point();
                manager.getDefaultDisplay().getRealSize(size);
                return new Rect(0, 0, size.x, size.y);
            } catch (Throwable err) {
                LaunchDiagnostics.recordThrottled(
                        "bounds_real_size",
                        "DefaultDisplay getRealSize failed: " + err.getClass().getSimpleName(),
                        30_000L);
            }
        }
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        return new Rect(0, 0, dm.widthPixels, dm.heightPixels);
    }

    static Rect smallRegionBounds(Context context, int region) {
        Rect screen = screenBounds(context);
        float density = context.getResources().getDisplayMetrics().density;
        int padding = Math.round(8 * density);
        int captionHeight = headerHeight(context);
        screen.inset(padding, padding);

        // Chuẩn tỉ lệ 9:20 cho phần nội dung hiển thị game (1080 x 2400)
        boolean isLandscape = screen.width() > screen.height();
        float aspect = 9f / 20f;
        int height, width;
        if (isLandscape) {
            height = Math.max(1, Math.round(screen.height() * 0.85f));
            int contentH = Math.max(1, height - captionHeight);
            width = Math.round(contentH * aspect);
            height = contentH + captionHeight;
        } else {
            height = Math.max(1, Math.round(screen.height() * 0.55f));
            int contentH = Math.max(1, height - captionHeight);
            width = Math.round(contentH * aspect);
            // Android / Samsung freeform enforces a 220dp minimum width. Keep at least 220dp
            // so the OS does not widen the window without scaling height, preserving 9:20.
            int minOsWidth = Math.round(220 * density);
            int maxWidth = Math.round(screen.width() * 0.9f);
            if (width < minOsWidth && maxWidth >= minOsWidth) {
                width = minOsWidth;
                contentH = Math.round(width / aspect);
                height = contentH + captionHeight;
            }
            if (width > maxWidth || height > screen.height()) {
                if (height > screen.height()) {
                    height = Math.max(captionHeight + 1, screen.height());
                    contentH = Math.max(1, height - captionHeight);
                    width = Math.round(contentH * aspect);
                }
                if (width > maxWidth) {
                    width = maxWidth;
                    contentH = Math.round(width / aspect);
                    height = contentH + captionHeight;
                }
            }
        }
        int slot = Math.floorMod(region - 1, 4);
        int left = (slot & 1) == 0 ? screen.left : screen.right - width;
        int top = slot < 2 ? screen.top : screen.bottom - height;
        return new Rect(left, top, left + width, top + height);
    }

    static void request(Context context, int taskId, Rect bounds, boolean show) {
        Intent command = new Intent();
        command.setComponent(new ComponentName(BlackBoxCore.getHostPkg(),
                WindowBoundsReceiver.class.getName()));
        command.putExtra(TASK, taskId);
        command.putExtra(BOUNDS, bounds);
        command.putExtra(SHOW, show);
        command.putExtra(FULLSCREEN, show && bounds == null);
        Context host = BlackBoxCore.getContext();
        if (host == null)
            host = context.getApplicationContext();
        host.sendBroadcast(command);
    }

    static void showWindow(Context context, int taskId, Rect bounds) {
        if (taskId <= 0 || bounds == null || bounds.isEmpty())
            return;
        setWindowMode(context, taskId, new Rect(bounds));
    }

    private static void setWindowMode(Context context, int taskId, Rect bounds) {
        Context host = context.getApplicationContext();
        java.util.Set<Integer> peers = FloatingBubbleManager.restorableWindowTasks();
        synchronized (PENDING) {
            PENDING.remove(taskId);
        }
        // Apply mode changes after earlier resize operations, so a completed drag
        // cannot overwrite the bounds after the user selects fullscreen.
        RESIZE_WORKER.execute(() -> {
            if (!ownsTask(host, taskId))
                return;
            try {
                ActivityManager manager = host.getSystemService(ActivityManager.class);
                if (manager == null)
                    throw new IllegalStateException("No activity manager");
                if (bounds == null) rememberTask(host, taskId);
                Rect targetBounds = bounds != null ? new Rect(bounds) : screenBounds(host);
                if (bounds == null && targetBounds != null) {
                    targetBounds.offsetTo(0, 0);
                }
                android.os.Bundle options = bounds == null
                        ? FreeformLaunchCompat.createFullscreen(targetBounds)
                        : FreeformLaunchCompat.create(bounds);
                if (bounds != null) {
                    // The fullscreen launcher/Home can leave earlier freeform tasks
                    // below Home. Restore the window group before focusing this task;
                    // keep peer bounds and intentionally hidden regions unchanged.
                    FreeformLaunchCompat.restoreRegionWindows(manager, taskId, peers::contains);
                }
                manager.moveTaskToFront(taskId, 0, options);
                // BUG-01 FIX: Only call resizeTask once.
                // When going fullscreen (bounds == null), pass null so the system
                // removes the freeform bounding rect entirely.
                // When going windowed (bounds != null), pass the target rectangle.
                // Previously both branches ran, causing a double-resize race that
                // could leave a stale offset on some OEM builds.
                resizeTask(taskId, bounds == null ? null : targetBounds);
                if (bounds != null) {
                    // VMOS can commit the fullscreen -> freeform mode before it
                    // applies launch bounds. Apply the same rectangle once more
                    // after the mode handoff; no delayed focus-stealing retry.
                    manager.moveTaskToFront(taskId, 0, options);
                }
                LaunchDiagnostics.record("Window mode requested: task=" + taskId
                        + "; mode=" + (bounds == null ? "fullscreen" : "freeform")
                        + "; bounds=" + bounds);
            } catch (RuntimeException error) {
                LaunchDiagnostics.record("Window mode failed: " + error.getClass().getSimpleName());
            }
        });
    }

    public static void applyRootResize(int taskId, Rect bounds) {
        if (taskId <= 0 || bounds == null || bounds.isEmpty())
            return;
        Rect snapshot = new Rect(bounds);
        synchronized (PENDING) {
            boolean alreadyQueued = PENDING.containsKey(taskId);
            PENDING.put(taskId, snapshot);
            if (alreadyQueued)
                return;
        }
        RESIZE_WORKER.execute(() -> {
            Rect next;
            synchronized (PENDING) {
                next = PENDING.remove(taskId);
            }
            if (next != null)
                resizeTask(taskId, next);
        });
    }

    private static void resizeTask(int taskId, Rect bounds) {
        try {
            Class<?> type = Class.forName("android.app.ActivityTaskManager");
            Object service = type.getMethod("getService").invoke(null);
            Method method = type.getMethod("getService").getReturnType()
                    .getMethod("resizeTask", int.class, Rect.class, int.class);
            Object result = method.invoke(service, taskId, bounds, 0);
            if (!(result instanceof Boolean) || (Boolean) result)
                return;
        } catch (ReflectiveOperationException | RuntimeException error) {
            LaunchDiagnostics.record("Window resize unavailable without task permission: task="
                    + taskId + "; error=" + error.getClass().getSimpleName());
            return;
        }
        LaunchDiagnostics.record("Window resize rejected by system: task=" + taskId);
    }
}
