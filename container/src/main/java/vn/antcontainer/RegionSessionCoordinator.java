package vn.antcontainer;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Điều phối trạng thái phiên làm việc giữa các vùng ảo hóa (Region Session Coordinator).
 * 
 * <p>Nhiệm vụ trọng tâm:
 * <ul>
 *   <li>Theo dõi và đồng bộ danh sách vùng đang hoạt động (active regions), Task ID và trạng thái cửa sổ.</li>
 *   <li>Thực hiện đối soát tiến trình định kỳ trên background worker (process reconciliation) để loại bỏ cửa sổ chết.</li>
 *   <li>Điều hướng chuyển đổi giữa các vùng (arrow navigation) và lưu tọa độ cửa sổ.</li>
 *   <li>Ủy quyền dừng an toàn vùng qua {@link RegionStopQueue} mà không gây đơ giao diện chính.</li>
 * </ul>
 */
final class RegionSessionCoordinator {

    interface UiCallbacks {
        Context getAppContext();
        boolean isMenuVisible();
        boolean isMenuAttached();
        void onUiUpdated(Context context, boolean ensureBubble, boolean refreshMenu);
        void onDismissMenu(Context context);
    }

    static final String ACTION_REGION_TITLE = "vn.antcontainer.action.REGION_TITLE";

    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService RECONCILE_WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("region-running-list-check", true);
    private static final RegionStopQueue sStops = new RegionStopQueue(
            LaunchDiagnostics.newNamedDaemonExecutor("region-window-stop", true),
            command -> sHandler.post(command));

    private static final Map<Integer, FloatingBubbleManager.WindowEntry> sWindows = new LinkedHashMap<>();
    private static final RegionWindowState sWindowState = new RegionWindowState();
    private static volatile boolean sReconcilePending;
    private static int sActiveRegion = -1;
    private static volatile UiCallbacks sUiCallbacks;

    private RegionSessionCoordinator() {}

    static void attachUiCallbacks(UiCallbacks callbacks) {
        sUiCallbacks = callbacks;
    }

    private static Context resolveAppContext(Context context) {
        if (context != null) return context.getApplicationContext();
        UiCallbacks cb = sUiCallbacks;
        return cb != null ? cb.getAppContext() : null;
    }

    private static void notifyUi(Context context, boolean ensureBubble, boolean refreshMenu) {
        UiCallbacks cb = sUiCallbacks;
        if (cb != null) {
            cb.onUiUpdated(resolveAppContext(context), ensureBubble, refreshMenu);
        }
    }

    static synchronized int getRunningCount() {
        ensureActiveVirtualDisplaysRegistered();
        return sWindows.size();
    }

    static synchronized List<FloatingBubbleManager.WindowEntry> getRunningWindowsSnapshot() {
        ensureActiveVirtualDisplaysRegistered();
        Context ctx = resolveAppContext(null);
        if (ctx == null || sWindows.size() <= 1) {
            return new ArrayList<>(sWindows.values());
        }
        SharedPreferences prefs = ctx.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        List<Integer> savedOrder = RegionOrder.load(prefs);
        if (savedOrder.isEmpty()) {
            return new ArrayList<>(sWindows.values());
        }
        return orderWindowEntries(sWindows, savedOrder);
    }

    static List<FloatingBubbleManager.WindowEntry> orderWindowEntries(
            Map<Integer, FloatingBubbleManager.WindowEntry> windows,
            List<Integer> preferredOrder) {
        if (windows == null || windows.isEmpty()) {
            return new ArrayList<>();
        }
        if (preferredOrder == null || preferredOrder.isEmpty() || windows.size() <= 1) {
            return new ArrayList<>(windows.values());
        }
        List<FloatingBubbleManager.WindowEntry> ordered = new ArrayList<>(windows.size());
        Set<Integer> added = new HashSet<>(windows.size());
        for (Integer id : preferredOrder) {
            if (id != null && windows.containsKey(id) && added.add(id)) {
                ordered.add(windows.get(id));
            }
        }
        for (Map.Entry<Integer, FloatingBubbleManager.WindowEntry> item : windows.entrySet()) {
            if (added.add(item.getKey())) {
                ordered.add(item.getValue());
            }
        }
        return ordered;
    }

    static synchronized boolean reorderRegions(Context context,
                                               List<Integer> orderedSectionIds,
                                               boolean runningSection) {
        if (context == null || orderedSectionIds == null || orderedSectionIds.size() < 2) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        List<Integer> currentAll = getAllCreatedRegions(context);
        List<Integer> updatedAll = RegionOrder.reorderSubset(currentAll, orderedSectionIds);
        if (updatedAll.isEmpty()) {
            return false;
        }
        boolean persisted = RegionOrder.save(prefs, updatedAll);
        if (runningSection && sWindows.size() > 1) {
            List<FloatingBubbleManager.WindowEntry> reordered = orderWindowEntries(sWindows, updatedAll);
            sWindows.clear();
            for (FloatingBubbleManager.WindowEntry entry : reordered) {
                sWindows.put(entry.regionId, entry);
            }
        }
        LaunchDiagnostics.record("Region order updated: section="
                + (runningSection ? "running" : "unopened")
                + "; persisted=" + persisted
                + "; order=" + RegionOrder.serialize(updatedAll));
        return persisted;
    }

    private static void ensureActiveVirtualDisplaysRegistered() {
        Context ctx = resolveAppContext(null);
        if (ctx == null) return;
        List<Integer> allRegions = getAllCreatedRegions(ctx);
        for (int r : allRegions) {
            if (!sWindows.containsKey(r)) {
                if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(r)
                        || vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(r)) {
                    String pkg = RegionGame.get(ctx.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), r);
                    if (pkg != null && !pkg.isEmpty()) {
                        String name = getRegionName(ctx, r, null) + " [VD]";
                        sWindowState.registered(r, -1);
                        sWindows.put(r, new FloatingBubbleManager.WindowEntry(r, -1, pkg, name, false));
                        publishRegionTitle(ctx, r, name);
                        AntKeepAliveService.syncState(ctx, sWindows.size());
                    }
                }
            }
        }
    }

    static boolean isStopping(int regionId) {
        return sStops.isStopping(regionId);
    }

    static void beginRegionLaunch(int region) {
        if (region > 0) {
            sActiveRegion = region;
            Context ctx = resolveAppContext(null);
            if (ctx != null) {
                sHandler.post(() -> notifyUi(ctx, false, true));
            }
        }
        sWindowState.beginOpen(region, android.os.SystemClock.uptimeMillis());
    }

    static void awaitRegionStop(int region) throws Exception {
        sStops.await(region, 20, TimeUnit.SECONDS);
    }

    static void runWhenRegionStopped(int region, Runnable action) {
        sStops.whenStopped(region, action);
    }

    static void regionStopped(Context context, int region, int task) {
        FloatingBubbleManager.WindowEntry existing = sWindows.get(region);
        int retiredTask = task > 0 ? task : existing != null ? existing.taskId : -1;
        sWindowState.close(region, retiredTask);
        unregisterWindow(context, region, task);
    }

    static void reconcileRunningWindows(Context context) {
        if (sReconcilePending || sWindows.isEmpty() || context == null) return;
        sReconcilePending = true;
        final Context app = context.getApplicationContext();
        final List<FloatingBubbleManager.WindowEntry> snapshot = new ArrayList<>(sWindows.values());
        final Map<Integer, Long> revisions = new HashMap<>();
        for (FloatingBubbleManager.WindowEntry entry : snapshot) {
            revisions.put(entry.regionId, sWindowState.revision(entry.regionId));
        }
        RECONCILE_WORKER.execute(() -> {
            List<FloatingBubbleManager.WindowEntry> stopped = new ArrayList<>();
            try {
                for (FloatingBubbleManager.WindowEntry entry : snapshot) {
                    if (entry.packageName == null || entry.packageName.isEmpty()) continue;
                    if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(entry.regionId)
                            || vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                        continue;
                    }
                    try {
                        RunningAppProcessInfo info = BlackBoxCore.getBActivityManager()
                                .getRunningAppProcesses(entry.packageName, entry.regionId);
                        if (info != null && info.mAppProcessInfoList != null && info.mAppProcessInfoList.isEmpty()) {
                            stopped.add(entry);
                        }
                    } catch (Exception error) {
                        LaunchDiagnostics.recordThrottled("reconcile_" + entry.regionId,
                                "Running list query unavailable: region=" + entry.regionId
                                        + " (" + error.getClass().getSimpleName() + ")", 10_000L);
                    }
                }
            } finally {
                sHandler.post(() -> {
                    sReconcilePending = false;
                    for (FloatingBubbleManager.WindowEntry entry : stopped) {
                        Long rev = revisions.get(entry.regionId);
                        if (sWindows.get(entry.regionId) == entry && rev != null
                                && sWindowState.canRemove(entry.regionId, rev, android.os.SystemClock.uptimeMillis())) {
                            sWindowState.close(entry.regionId, entry.taskId);
                            unregisterWindow(app, entry.regionId, -1);
                        }
                    }
                });
            }
        });
    }

    static synchronized void activateWindow(Context context, int region, int taskId) {
        FloatingBubbleManager.WindowEntry entry = sWindows.get(region);
        if (entry == null || (taskId > 0 && entry.taskId > 0 && entry.taskId != taskId)) return;
        if (sActiveRegion == region) return;
        sActiveRegion = region;
        LaunchDiagnostics.record("Active region changed: region=" + region + "; task=" + taskId);
        final Context appCtx = resolveAppContext(context);
        sHandler.post(() -> notifyUi(appCtx, false, true));
    }

    static synchronized void onRegionRenamed(int regionId, String newTitle) {
        FloatingBubbleManager.WindowEntry entry = sWindows.get(regionId);
        if (entry != null) {
            entry.title = newTitle;
        }
    }

    static String getRegionName(Context context, int region, String defaultTitle) {
        if (context != null) {
            for (String prefsName : new String[]{"regions_v1", "ant_container"}) {
                try {
                    SharedPreferences prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE);
                    String customName = prefs.getString("name_" + region, null);
                    if (customName != null && !customName.trim().isEmpty()) {
                        return customName.trim();
                    }
                } catch (Throwable err) {
                    LaunchDiagnostics.recordThrottled("read_region_name_" + prefsName,
                            "Read region name failed (" + prefsName + "): " + err.getClass().getSimpleName(), 15_000L);
                }
            }
        }
        if (defaultTitle != null && !defaultTitle.isEmpty()
                && !defaultTitle.startsWith("Vùng ") && !defaultTitle.startsWith("ACC ")) {
            return defaultTitle;
        }
        return "ACC " + region;
    }

    static synchronized void updateTitle(Context context, int region, String newTitle) {
        FloatingBubbleManager.WindowEntry entry = sWindows.get(region);
        if (entry != null && newTitle != null && !newTitle.trim().isEmpty()) {
            entry.title = newTitle.trim();
            final Context appCtx = resolveAppContext(context);
            if (appCtx != null) {
                sHandler.post(() -> notifyUi(appCtx, false, true));
            }
        }
    }

    static synchronized void registerWindow(Context context, int region, int taskId,
                                            String pkg, String title, boolean isMinimized) {
        if (context == null) return;
        if (!sWindowState.accept(region, taskId)) {
            LaunchDiagnostics.record("Ignored late window event: region=" + region + "; task=" + taskId);
            return;
        }
        sWindowState.registered(region, taskId);
        String resolvedTitle = getRegionName(context, region, title);
        FloatingBubbleManager.WindowEntry existing = sWindows.get(region);
        if (existing != null) {
            if (taskId > 0) existing.taskId = taskId;
            existing.isMinimized = isMinimized;
            existing.title = resolvedTitle;
        } else {
            sWindows.put(region, new FloatingBubbleManager.WindowEntry(
                    region, taskId, pkg, resolvedTitle, isMinimized));
        }
        publishRegionTitle(context, region, resolvedTitle);
        AntKeepAliveService.syncState(context, sWindows.size());
        final Context appCtx = context.getApplicationContext();
        sHandler.post(() -> notifyUi(appCtx, true, true));
    }

    static void publishRegionTitle(Context context, int region, String title) {
        if (context == null || region <= 0 || title == null || title.trim().isEmpty()) return;
        Intent command = new Intent(ACTION_REGION_TITLE).setPackage(context.getPackageName());
        command.putExtra("extra_region", region).putExtra("region_title", title);
        context.sendBroadcast(command);
    }

    static synchronized void setWindowMinimized(int region, boolean isMinimized) {
        FloatingBubbleManager.WindowEntry entry = sWindows.get(region);
        if (entry != null) {
            entry.isMinimized = isMinimized;
        }
        sHandler.post(() -> notifyUi(null, false, false));
    }

    static synchronized Set<Integer> restorableWindowTasks() {
        Set<Integer> tasks = new HashSet<>();
        for (FloatingBubbleManager.WindowEntry entry : sWindows.values()) {
            if (entry.taskId > 0 && !entry.isMinimized && !sStops.isStopping(entry.regionId)) {
                tasks.add(entry.taskId);
            }
        }
        return tasks;
    }

    static synchronized void unregisterWindow(Context context, int region, int taskId) {
        FloatingBubbleManager.WindowEntry entry = sWindows.get(region);
        if (entry == null) return;
        if (taskId > 0 && entry.taskId > 0 && entry.taskId != taskId) {
            return;
        }
        // Every path that removes a window (VD close, controller release,
        // reconcile) is terminal for that incarnation. The worker stop
        // path already marked the region closed; the VD paths did not,
        // so a guest created/resumed broadcast still in flight could
        // re-register the region as running while its process was being
        // killed — a phantom entry nothing removed afterwards.
        sWindowState.close(region, taskId > 0 ? taskId : entry.taskId);
        sWindows.remove(region);
        RegionMemoryOptimizer.onRegionClosed(region);
        if (context != null) {
            AntKeepAliveService.syncState(context, sWindows.size());
        }
        LaunchDiagnostics.record("Region removed from running list: region=" + region + "; task=" + taskId);
        final Context appCtx = resolveAppContext(context);
        sHandler.post(() -> notifyUi(appCtx, false, appCtx != null));
        // Guest-exit teardown for VD regions. The classic path's window
        // IS the guest task's window, so unregistering ends it; a VD
        // region's overlay/fullscreen window is a separate host window
        // that nothing closed when the guest game finished its last
        // activity - it stayed open forever on the frozen last frame
        // ("bam thoat trong game nhung vung khong dong"). Close it the
        // same way closeSingleWindow does. Posted + revision-gated so a
        // region reopened in the meantime is never torn down, and the
        // VD close paths' own unregister calls no-op (entry already
        // gone, isRunning already false by then).
        if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(region)
                || vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(region)) {
            final long revAtUnregister = sWindowState.revision(region);
            sHandler.post(() -> {
                if (!sWindowState.canRemove(region, revAtUnregister,
                        android.os.SystemClock.uptimeMillis())) {
                    return;
                }
                if (sWindows.containsKey(region)) {
                    return;
                }
                if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(region)) {
                    vn.antcontainer.virtualdisplay.RegionFullscreenActivity.close(region);
                    LaunchDiagnostics.record(
                            "Region fullscreen closed after guest exit: region=" + region);
                } else if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow
                        .isRunning(region)) {
                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.close(region);
                    LaunchDiagnostics.record(
                            "Region window closed after guest exit: region=" + region);
                }
            });
        }
    }

    // The guest game can exit by killing its own process (the SDK's exit
    // dialog confirm does exactly that), which loses the activity-destroy
    // broadcast unregisterWindow's guest-exit teardown depends on - and
    // the push service then restarts the slot's main process WITHOUT any
    // activity, so the VD window keeps showing the frozen last frame and
    // taps dispatch into a process whose target activity is null. The
    // touch bridge reports the replacement (its target socket name
    // carries the guest pid); if the new process raises no game activity
    // shortly after, close the window the same way the guest-exit
    // teardown does. A process that relaunches its activity (crash
    // recovery) refreshes lastGameActivityMs within seconds and is left
    // alone.
    private static final long GUEST_REPLACEMENT_CLOSE_DELAY_MS = 20_000L;

    static void onGuestProcessReplaced(int region) {
        if (region <= 0) return;
        if (!vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(region)
                && !vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(region)) {
            return;
        }
        final long replacedAt = android.os.SystemClock.uptimeMillis();
        LaunchDiagnostics.record("Guest process replaced under open VD window: region=" + region
                + "; verifying the new process raises a game activity");
        sHandler.postDelayed(() -> {
            if (RegionMemoryOptimizer.lastGameActivityMs(region) >= replacedAt) {
                return;
            }
            if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(region)) {
                vn.antcontainer.virtualdisplay.RegionFullscreenActivity.close(region);
                LaunchDiagnostics.record(
                        "Region fullscreen closed after guest process died: region=" + region);
            } else if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow
                    .isRunning(region)) {
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.close(region);
                LaunchDiagnostics.record(
                        "Region window closed after guest process died: region=" + region);
            }
        }, GUEST_REPLACEMENT_CLOSE_DELAY_MS);
    }

    static int resolveActiveRegion(Map<Integer, FloatingBubbleManager.WindowEntry> runningWindows,
                                   int activeRegion, List<Integer> createdRegions) {
        if (createdRegions != null && !createdRegions.isEmpty()) {
            for (int r : createdRegions) {
                if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(r)) {
                    return r;
                }
            }
        }
        if (runningWindows != null && !runningWindows.isEmpty()) {
            if (activeRegion > 0 && runningWindows.containsKey(activeRegion)) {
                return activeRegion;
            }
            for (FloatingBubbleManager.WindowEntry entry : runningWindows.values()) {
                if (!entry.isMinimized) {
                    return entry.regionId;
                }
            }
            return runningWindows.keySet().iterator().next();
        }
        if (createdRegions != null && !createdRegions.isEmpty()) {
            if (activeRegion > 0 && createdRegions.contains(activeRegion)) {
                return activeRegion;
            }
            return createdRegions.get(0);
        }
        return activeRegion > 0 ? activeRegion : 1;
    }

    static int resolveNextRegion(List<Integer> createdRegions, int currentRegion, boolean forward) {
        if (createdRegions == null || createdRegions.size() <= 1) return -1;
        int currentIndex = createdRegions.indexOf(currentRegion);
        if (currentIndex < 0) {
            return forward ? createdRegions.get(0) : createdRegions.get(createdRegions.size() - 1);
        }
        int size = createdRegions.size();
        int nextIndex = (currentIndex + (forward ? 1 : -1) + size) % size;
        return createdRegions.get(nextIndex);
    }

    static boolean resolveSwitchWindowed(boolean vdRunning, boolean vdFullscreen,
                                         int taskW, int taskH, int screenW, int screenH) {
        if (vdRunning) {
            return !vdFullscreen;
        }
        return taskW > 0 && taskH > 0 && screenW > 0 && screenH > 0
                && (taskW < screenW || taskH < screenH);
    }

    static int getActiveRegion() {
        Context appCtx = resolveAppContext(null);
        List<Integer> created = appCtx != null ? getAllCreatedRegions(appCtx) : null;
        int resolved = resolveActiveRegion(sWindows, sActiveRegion, created);
        sActiveRegion = resolved;
        return resolved;
    }

    static List<Integer> getAllCreatedRegions(Context context) {
        Set<Integer> all = new TreeSet<>();
        if (context == null) return new ArrayList<>(all);
        SharedPreferences prefs = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        String game = prefs.getString("game", "");
        Set<String> saved = prefs.getStringSet("regions", null);
        if (saved == null || game.isEmpty()) return new ArrayList<>(all);
        for (String value : saved) {
            try {
                int id = Integer.parseInt(value);
                if (id > 0 && game.equals(RegionGame.get(prefs, id))) all.add(id);
            } catch (NumberFormatException invalidId) {
                LaunchDiagnostics.recordThrottled("bad_region_id_" + value,
                        "Ignored invalid stored region id: " + value, 30_000L);
            }
        }
        return RegionOrder.apply(prefs, all);
    }

    static int getNextRegion(Context context, boolean forward) {
        List<Integer> targetList = getAllCreatedRegions(context);
        int current = resolveActiveRegion(sWindows, sActiveRegion, targetList);
        return resolveNextRegion(targetList, current, forward);
    }

    static void switchRegion(Context context, boolean forward) {
        UiCallbacks cb = sUiCallbacks;
        if (cb != null && !cb.isMenuVisible()) return;
        List<Integer> created = getAllCreatedRegions(context);
        int source = resolveActiveRegion(sWindows, sActiveRegion, created);
        int target = resolveNextRegion(created, source, forward);
        if (target <= 0 || target == source) return;
        sActiveRegion = target;
        LaunchDiagnostics.record("Region arrow switch: source=" + source + "; target=" + target
                + "; direction=" + (forward ? "next" : "previous"));
        if (cb != null) cb.onDismissMenu(context);

        // 1. Nếu đang chạy toàn màn hình, chuyển vùng trực tiếp trong Activity (<1s, không qua MainActivity)
        if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(source)) {
            if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.switchRegion(source, target)) {
                return;
            }
        }

        // 2. Nếu đang chạy cửa sổ nổi, chuyển vùng trực tiếp trong OverlayWindow (<1s, không qua MainActivity)
        if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(source)) {
            if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.switchRegion(source, target)) {
                return;
            }
        }

        boolean vdRunning = vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(source)
                || vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(source);
        boolean vdFullscreen = vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(source)
                || (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(source)
                && vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isFullscreen(source));
        int taskW = 0, taskH = 0, screenW = 0, screenH = 0;
        if (!vdRunning) {
            FloatingBubbleManager.WindowEntry entry = sWindows.get(source);
            if (entry != null && entry.taskId > 0) {
                Rect bounds = WindowBoundsReceiver.taskBounds(context, entry.taskId);
                Rect screen = WindowBoundsReceiver.screenBounds(context);
                if (bounds != null && screen != null) {
                    taskW = bounds.width();
                    taskH = bounds.height();
                    screenW = screen.width();
                    screenH = screen.height();
                }
            }
        }
        boolean windowed = resolveSwitchWindowed(vdRunning, vdFullscreen, taskW, taskH, screenW, screenH);
        context.startActivity(MainActivity.regionSwitchIntent(context, source, target, windowed));
    }

    static void openFullscreenWithoutAdb(Context context, int regionId) {
        if (context == null || regionId <= 0) return;
        FloatingBubbleManager.WindowEntry entry = sWindows.get(regionId);
        if (entry != null && entry.taskId > 0 && WindowBoundsReceiver.ownsTask(context, entry.taskId)) {
            entry.isMinimized = false;
            notifyUi(context, false, false);
            WindowBoundsReceiver.request(context, entry.taskId, null, true);
            return;
        }
        context.startActivity(MainActivity.regionLaunchIntent(context, regionId));
    }

    static void openTargetRegion(Context context, int regionId) {
        if (context == null || regionId <= 0) return;
        beginRegionLaunch(regionId);
        UiCallbacks cb = sUiCallbacks;
        if (cb != null) cb.onDismissMenu(context);
        if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(regionId)) {
            VirtualDisplayOverlayWindow win = vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.get(regionId);
            if (win != null) {
                if (win.isMinimized()) win.doRestore();
                if (!win.isMaximized()) win.toggleMaximize();
                win.bringToFront();
            }
            return;
        }
        if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(regionId)) {
            vn.antcontainer.virtualdisplay.RegionFullscreenActivity.bringToFront(context, regionId);
            return;
        }
        if (!vn.antcontainer.adb.LocalAdbClient.getInstance().isConnected()) {
            int victim = RegionMemoryOptimizer.enforceWindowRotationBeforeOpen(context, regionId);
            if (victim > 0) {
                final Context ctx = context;
                runWhenRegionStopped(victim, () -> openFullscreenWithoutAdb(ctx, regionId));
            } else {
                openFullscreenWithoutAdb(context, regionId);
            }
            return;
        }
        String pkg = RegionGame.get(context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), regionId);
        if (pkg != null && !pkg.isEmpty()) {
            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.show(context, regionId, pkg, true);
            return;
        }
        FloatingBubbleManager.WindowEntry entry = sWindows.get(regionId);
        if (entry != null && entry.taskId > 0 && WindowBoundsReceiver.ownsTask(context, entry.taskId)) {
            entry.isMinimized = false;
            notifyUi(context, false, false);
            WindowBoundsReceiver.request(context, entry.taskId, null, true);
            return;
        }
        int victim = RegionMemoryOptimizer.enforceWindowRotationBeforeOpen(context, regionId);
        if (victim > 0) {
            final Context ctx = context;
            runWhenRegionStopped(victim,
                    () -> ctx.startActivity(MainActivity.regionLaunchIntent(ctx, regionId)));
        } else {
            context.startActivity(MainActivity.regionLaunchIntent(context, regionId));
        }
    }

    static List<Integer> getUnopenedRegions(Context context) {
        List<Integer> unopened = new ArrayList<>();
        for (int id : getAllCreatedRegions(context)) {
            if (!sWindows.containsKey(id)) {
                unopened.add(id);
            }
        }
        return unopened;
    }

    static void closeSingleWindow(Context context, FloatingBubbleManager.WindowEntry entry) {
        if (entry == null || context == null) return;
        if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(entry.regionId)) {
            vn.antcontainer.virtualdisplay.RegionFullscreenActivity.close(entry.regionId);
            unregisterWindow(context, entry.regionId, -1);
            return;
        }
        if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.close(entry.regionId);
            unregisterWindow(context, entry.regionId, -1);
            return;
        }
        final Context app = context.getApplicationContext();
        final FloatingBubbleManager.WindowEntry target = new FloatingBubbleManager.WindowEntry(
                entry.regionId, entry.taskId, entry.packageName, entry.title, entry.isMinimized);
        sStops.submit(target.regionId, () -> {
            sWindowState.close(target.regionId, target.taskId);
            LaunchDiagnostics.record("Closing region in worker: region=" + target.regionId
                    + "; task=" + target.taskId);
            notifyUi(app, false, true);
        }, () -> performRegionStop(app, target), error -> {
            if (error == null) {
                unregisterWindow(app, target.regionId, target.taskId);
            } else {
                sWindowState.cancelClose(target.regionId, target.taskId);
                LaunchDiagnostics.failure("Region stop failed: region=" + target.regionId, error);
            }
            sHandler.post(() -> notifyUi(app, false, true));
        });
    }

    static void closeRequestedWindow(Context context, int region, int taskId) {
        if (region <= 0 || taskId <= 0) return;
        FloatingBubbleManager.WindowEntry entry = sWindows.get(region);
        if (entry != null && entry.taskId > 0 && entry.taskId != taskId
                && !WindowBoundsReceiver.ownsTask(context, taskId)) {
            LaunchDiagnostics.record("Window close rejected: stale task; region=" + region + "; task=" + taskId);
            return;
        }
        if (!getAllCreatedRegions(context).contains(region)) {
            LaunchDiagnostics.record("Window close rejected: unknown region=" + region);
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        String game = RegionGame.get(prefs, region);
        if (game.isEmpty()) return;
        FloatingBubbleManager.WindowEntry target = new FloatingBubbleManager.WindowEntry(
                region, taskId, game, getRegionName(context, region, null), false);
        closeSingleWindow(context, target);
    }

    private static void performRegionStop(Context context, FloatingBubbleManager.WindowEntry entry) {
        WindowBoundsReceiver.rememberTask(context, entry.taskId);
        LaunchDiagnostics.record("Region stop worker: region=" + entry.regionId
                + "; mainThread=" + (Looper.myLooper() == Looper.getMainLooper()));
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (entry.taskId > 0 && am != null) {
            try {
                for (ActivityManager.AppTask task : am.getAppTasks()) {
                    if (task.getTaskInfo() != null && WindowBoundsReceiver.taskId(task.getTaskInfo()) == entry.taskId) {
                        task.finishAndRemoveTask();
                        LaunchDiagnostics.record("Region task removed: " + entry.taskId);
                        break;
                    }
                }
            } catch (RuntimeException error) {
                LaunchDiagnostics.record("Region task removal failed: " + error.getClass().getSimpleName());
            }
        }
        if (entry.packageName != null && !entry.packageName.isEmpty()) {
            try {
                BlackBoxCore.get().stopPackage(entry.packageName, entry.regionId);
                LaunchDiagnostics.record("Region stopped: " + entry.regionId);
                RegionGoogleServices.stopForRegion(entry.regionId);
                BEnvironment.trimRegionLogs(entry.packageName, entry.regionId);
            } catch (RuntimeException error) {
                LaunchDiagnostics.record("Region stop failed: " + error.getClass().getSimpleName());
                throw error;
            }
        }
    }

    static void minimizeAllWindows(Context context) {
        for (FloatingBubbleManager.WindowEntry entry : sWindows.values()) {
            if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(entry.regionId)) {
                vn.antcontainer.virtualdisplay.RegionFullscreenActivity.minimize(entry.regionId);
                entry.isMinimized = true;
                continue;
            }
            if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.minimize(entry.regionId);
                entry.isMinimized = true;
                continue;
            }
            entry.isMinimized = true;
            try {
                Intent intent = new Intent("vn.antcontainer.action.MINIMIZE_REGION");
                intent.setPackage(context.getPackageName());
                intent.putExtra("extra_region", entry.regionId);
                intent.putExtra("extra_task_id", entry.taskId);
                context.sendBroadcast(intent);
            } catch (Throwable err) {
                LaunchDiagnostics.recordThrottled("min_bcast_" + entry.regionId,
                        "Minimize broadcast failed: " + err.getClass().getSimpleName(), 10_000L);
            }
            ScrcpyServiceHelper.moveTaskToBack(entry.taskId, true);
        }
        UiCallbacks cb = sUiCallbacks;
        notifyUi(context, false, cb != null && cb.isMenuAttached());
    }

    static List<Integer> closeAllWindows(Context context) {
        List<Integer> closing = new ArrayList<>();
        for (FloatingBubbleManager.WindowEntry entry : new ArrayList<>(sWindows.values())) {
            closing.add(entry.regionId);
            closeSingleWindow(context, entry);
        }
        return closing;
    }
}
