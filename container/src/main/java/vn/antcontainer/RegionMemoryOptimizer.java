package vn.antcontainer;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.NativeCore;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import top.niunaijun.blackbox.fake.delegate.ServiceConnectionDelegate;
import vn.antcontainer.virtualdisplay.VirtualDisplayManager;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Bộ tối ưu RAM đa cửa sổ cho Ant Container:
 *
 * <ul>
 *   <li><b>Tự động dọn GMS sau khi vào game</b>: chờ đủ thời gian an toàn ({@link #GMS_IDLE_GRACE_MS})
 *       sau khi không còn màn hình đăng nhập Google nào hoạt động rồi dừng các tiến trình
 *       {@code com.google.android.gms}/{@code gsf} còn tồn trong vùng đó mà không đụng tiến trình game.</li>
 *   <li><b>Bóp FPS nền &amp; ép {@code onTrimMemory}</b>: khi cửa sổ thu nhỏ hoặc tắt màn hình
 *       (và Xếp Gạch không chạy), gửi lệnh xuống tiến trình game giới hạn {@code eglSwapBuffers}
 *       và ép xả cache Unity/HWUI/ART.</li>
 *   <li><b>Xoay vòng cửa sổ (tùy chọn)</b>: khi đặt giới hạn số cửa sổ tối đa đang chạy, tự đóng
 *       cửa sổ nền lâu nhất không chạy Xếp Gạch trước khi mở thêm acc mới.</li>
 *   <li><b>Đọc thông số RAM &amp; zRAM/Swap</b> trực tiếp từ {@code /proc/meminfo}.</li>
 * </ul>
 */
public final class RegionMemoryOptimizer {

    public static final String ACTION_REGION_MEMORY_POLICY = "vn.antcontainer.action.REGION_MEMORY_POLICY";
    public static final String ACTION_REGION_GOOGLE_UI_STATE = "vn.antcontainer.action.REGION_GOOGLE_UI_STATE";
    public static final String EXTRA_REGION = "extra_region";
    public static final String EXTRA_FPS_LIMIT = "extra_fps_limit";
    public static final String EXTRA_TRIM_LEVEL = "extra_trim_level";
    public static final String EXTRA_GMS_PARK_ACTION = "extra_gms_park_action";
    public static final int GMS_PARK_ACTION_NONE = 0;
    public static final int GMS_PARK_ACTION_PARK_AND_UNBIND = 1;
    public static final int GMS_PARK_ACTION_UNPARK = -1;
    public static final String EXTRA_GOOGLE_UI_ACTIVE = "extra_google_ui_active";
    public static final String EXTRA_GAME_RESUMED = "extra_game_resumed";

    public static final String KEY_AUTO_REAP_GMS = "auto_reap_gms";
    public static final String KEY_BG_FPS_LIMIT = "bg_fps_limit";
    public static final String KEY_MAX_CONCURRENT_WINDOWS = "max_concurrent_windows";

    static final int DEFAULT_BG_FPS_LIMIT = 6;
    static final long GMS_IDLE_GRACE_MS = 45_000L;
    static final long GMS_REAP_COOLDOWN_MS = 45_000L;
    private static final long GUEST_TRIM_COOLDOWN_MS = 15_000L;
    private static final String PREFS_REGIONS = "regions_v1";

    private static final int[] BG_FPS_PRESETS = {6, 8, 12, 0};
    private static final int[] MAX_CONCURRENT_PRESETS = {0, 2, 3, 4, 6};

    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService sWorker =
            LaunchDiagnostics.newNamedDaemonExecutor("region-memory-opt", true);
    private static final AtomicLong sFocusCounter = new AtomicLong(0L);
    private static final ConcurrentHashMap<Integer, RegionState> sStates = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, Runnable> sPendingGmsReaps = new ConcurrentHashMap<>();
    private static volatile long sLastLocalTrimMs = 0L;
    private static volatile int sLastAppliedGuestFps = 0;

    private static final class RegionState {
        volatile boolean minimized = false;
        volatile boolean xepGachPlaying = false;
        volatile boolean xepGachStateKnown = false;
        volatile int lastSentFpsLimit = 0;
        volatile int googleUiActiveCount = 0;
        volatile long lastGameActiveMs = 0L;
        volatile long lastGoogleUiMs = 0L;
        volatile long lastGmsReapMs = 0L;
        volatile long lastFocusSeq = 0L;
    }

    public static final class DeviceMemoryInfo {
        public final long memTotalKb;
        public final long memAvailableKb;
        public final long swapTotalKb;
        public final long swapFreeKb;

        public DeviceMemoryInfo(long memTotalKb, long memAvailableKb, long swapTotalKb, long swapFreeKb) {
            this.memTotalKb = Math.max(0L, memTotalKb);
            this.memAvailableKb = Math.max(0L, memAvailableKb);
            this.swapTotalKb = Math.max(0L, swapTotalKb);
            this.swapFreeKb = Math.max(0L, swapFreeKb);
        }

        public boolean hasZramOrSwap() {
            return swapTotalKb > 0L;
        }
    }

    private RegionMemoryOptimizer() {}

    // --- Cấu hình lưu trong regions_v1 (tự động đi theo backup SCOPE_FULL) ---

    public static boolean isAutoReapGmsEnabled(Context context) {
        if (context == null) return true;
        return context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_REAP_GMS, true);
    }

    public static boolean setAutoReapGmsEnabled(Context context, boolean enabled) {
        if (context == null) return false;
        Context appCtx = context.getApplicationContext();
        boolean saved = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_REAP_GMS, enabled).commit();
        LaunchDiagnostics.record("Memory setting updated: auto_reap_gms=" + enabled);
        if (!enabled) {
            List<FloatingBubbleManager.WindowEntry> running = RegionSessionCoordinator.getRunningWindowsSnapshot();
            sWorker.execute(() -> {
                for (FloatingBubbleManager.WindowEntry entry : running) {
                    setRegionGmsParkedSafely(entry.regionId, false);
                    dispatchGmsParkAction(appCtx, entry.regionId, GMS_PARK_ACTION_UNPARK);
                }
            });
        }
        return saved;
    }

    public static int getBackgroundFpsLimit(Context context) {
        if (context == null) return DEFAULT_BG_FPS_LIMIT;
        int raw = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .getInt(KEY_BG_FPS_LIMIT, DEFAULT_BG_FPS_LIMIT);
        return sanitizeBgFps(raw);
    }

    public static boolean setBackgroundFpsLimit(Context context, int fps) {
        if (context == null) return false;
        int clean = sanitizeBgFps(fps);
        boolean saved = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_BG_FPS_LIMIT, clean).commit();
        LaunchDiagnostics.record("Memory setting updated: bg_fps_limit=" + clean);
        reapplyFpsPolicyToAllRunning(context);
        return saved;
    }

    public static int nextBackgroundFpsPreset(int current) {
        for (int i = 0; i < BG_FPS_PRESETS.length; i++) {
            if (BG_FPS_PRESETS[i] == current) {
                return BG_FPS_PRESETS[(i + 1) % BG_FPS_PRESETS.length];
            }
        }
        return BG_FPS_PRESETS[0];
    }

    public static String formatBackgroundFpsLabel(int fps) {
        return fps <= 0 ? "Tắt (Full FPS)" : (fps + " FPS khi ẩn");
    }

    public static int getMaxConcurrentWindows(Context context) {
        if (context == null) return 0;
        int raw = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .getInt(KEY_MAX_CONCURRENT_WINDOWS, 0);
        return Math.max(0, Math.min(raw, 16));
    }

    public static boolean setMaxConcurrentWindows(Context context, int maxWindows) {
        if (context == null) return false;
        int clean = Math.max(0, Math.min(maxWindows, 16));
        boolean saved = context.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_MAX_CONCURRENT_WINDOWS, clean).commit();
        LaunchDiagnostics.record("Memory setting updated: max_concurrent_windows=" + clean);
        return saved;
    }

    public static int nextMaxConcurrentPreset(int current) {
        for (int i = 0; i < MAX_CONCURRENT_PRESETS.length; i++) {
            if (MAX_CONCURRENT_PRESETS[i] == current) {
                return MAX_CONCURRENT_PRESETS[(i + 1) % MAX_CONCURRENT_PRESETS.length];
            }
        }
        return MAX_CONCURRENT_PRESETS[0];
    }

    public static String formatMaxConcurrentLabel(int maxWindows) {
        return maxWindows <= 0 ? "Không giới hạn" : ("Tối đa " + maxWindows + " cửa sổ");
    }

    static int sanitizeBgFps(int fps) {
        if (fps <= 0) return 0;
        return Math.min(30, fps);
    }

    // --- Các hàm chính sách thuần túy (JVM unit testable) ---

    static int computeTargetFps(boolean screenInteractive,
                                boolean windowMinimized,
                                boolean xepGachPlaying,
                                int configuredBgFps) {
        int bgFps = sanitizeBgFps(configuredBgFps);
        if (bgFps <= 0 || xepGachPlaying) {
            return 0;
        }
        if (windowMinimized || !screenInteractive) {
            return bgFps;
        }
        return 0;
    }

    static boolean shouldDispatchPolicy(int lastSentFpsLimit, int targetFps, int trimLevel) {
        if (trimLevel > 0) {
            return true;
        }
        return lastSentFpsLimit != targetFps;
    }

    static boolean isMainRenderGuestProcess(String appPkg, String processName) {
        if (appPkg == null || appPkg.isEmpty()
                || appPkg.startsWith("com.google.")
                || appPkg.startsWith("com.android.")) {
            return false;
        }
        return processName == null || processName.isEmpty() || processName.equals(appPkg);
    }

    static boolean shouldApplyGuestPolicy(String appPkg, String processName,
                                          int lastAppliedFps, int fpsLimit, int trimLevel) {
        if (appPkg == null || appPkg.isEmpty()
                || appPkg.startsWith("com.google.")
                || appPkg.startsWith("com.android.")) {
            return false;
        }
        if (!isMainRenderGuestProcess(appPkg, processName)) {
            return trimLevel > 0;
        }
        if (trimLevel > 0) {
            return true;
        }
        return fpsLimit >= 0 && fpsLimit != lastAppliedFps;
    }

    static boolean shouldReapGms(boolean enabled,
                                 boolean regionRunning,
                                 int activeGoogleUiCount,
                                 long nowMs,
                                 long lastGameActiveMs,
                                 long lastGoogleUiMs,
                                 long lastReapMs) {
        if (!enabled || !regionRunning || activeGoogleUiCount > 0) {
            return false;
        }
        if (lastGameActiveMs <= 0L || (nowMs - lastGameActiveMs) < GMS_IDLE_GRACE_MS) {
            return false;
        }
        if (lastGoogleUiMs > 0L && (nowMs - lastGoogleUiMs) < GMS_IDLE_GRACE_MS) {
            return false;
        }
        if (lastReapMs > 0L && (nowMs - lastReapMs) < GMS_REAP_COOLDOWN_MS) {
            return false;
        }
        return true;
    }

    /**
     * Chọn vùng cần đóng để giữ số cửa sổ đang chạy trong giới hạn {@code maxConcurrent}
     * (chế độ xoay vòng cửa sổ). Ưu tiên: (1) cửa sổ đã thu nhỏ & không chạy Xếp Gạch lâu nhất,
     * (2) cửa sổ không chạy Xếp Gạch lâu nhất, (3) cửa sổ lâu nhất khác {@code incomingRegionId}.
     */
    static int pickRotationVictim(List<Integer> runningRegionIds,
                                  Map<Integer, Long> lastFocusSeqByRegion,
                                  Set<Integer> minimizedRegions,
                                  Set<Integer> xepGachRegions,
                                  int incomingRegionId,
                                  int maxConcurrent) {
        if (maxConcurrent <= 0 || runningRegionIds == null || runningRegionIds.size() < maxConcurrent) {
            return -1;
        }
        if (runningRegionIds.contains(incomingRegionId)) {
            return -1;
        }
        int bestVictim = -1;
        int bestTier = Integer.MAX_VALUE;
        long bestSeq = Long.MAX_VALUE;

        for (Integer id : runningRegionIds) {
            if (id == null || id <= 0 || id == incomingRegionId) continue;
            boolean isMin = minimizedRegions != null && minimizedRegions.contains(id);
            boolean isXepGach = xepGachRegions != null && xepGachRegions.contains(id);
            int tier;
            if (isMin && !isXepGach) {
                tier = 0;
            } else if (!isXepGach) {
                tier = 1;
            } else {
                tier = 2;
            }
            long seq = (lastFocusSeqByRegion != null && lastFocusSeqByRegion.containsKey(id))
                    ? lastFocusSeqByRegion.get(id)
                    : 0L;
            if (tier < bestTier || (tier == bestTier && seq < bestSeq)) {
                bestTier = tier;
                bestSeq = seq;
                bestVictim = id;
            }
        }
        return bestVictim;
    }

    public static DeviceMemoryInfo parseProcMeminfo(String rawText) {
        if (rawText == null || rawText.isEmpty()) {
            return new DeviceMemoryInfo(0L, 0L, 0L, 0L);
        }
        long memTotal = 0L;
        long memAvailable = -1L;
        long memFree = 0L;
        long buffers = 0L;
        long cached = 0L;
        long swapTotal = 0L;
        long swapFree = 0L;

        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String key = line.substring(0, colon).trim();
            long valueKb = parseLeadingLong(line.substring(colon + 1));
            if ("MemTotal".equals(key)) {
                memTotal = valueKb;
            } else if ("MemAvailable".equals(key)) {
                memAvailable = valueKb;
            } else if ("MemFree".equals(key)) {
                memFree = valueKb;
            } else if ("Buffers".equals(key)) {
                buffers = valueKb;
            } else if ("Cached".equals(key)) {
                cached = valueKb;
            } else if ("SwapTotal".equals(key)) {
                swapTotal = valueKb;
            } else if ("SwapFree".equals(key)) {
                swapFree = valueKb;
            }
        }
        if (memAvailable < 0L) {
            memAvailable = memFree + buffers + cached;
        }
        return new DeviceMemoryInfo(memTotal, memAvailable, swapTotal, swapFree);
    }

    private static long parseLeadingLong(String tail) {
        if (tail == null) return 0L;
        int len = tail.length();
        int i = 0;
        while (i < len && !Character.isDigit(tail.charAt(i))) {
            i++;
        }
        int start = i;
        while (i < len && Character.isDigit(tail.charAt(i))) {
            i++;
        }
        if (start >= i) return 0L;
        try {
            return Long.parseLong(tail.substring(start, i));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    public static DeviceMemoryInfo readDeviceMemoryInfo() {
        File meminfo = new File("/proc/meminfo");
        if (!meminfo.isFile()) {
            return new DeviceMemoryInfo(0L, 0L, 0L, 0L);
        }
        StringBuilder sb = new StringBuilder(1024);
        try (BufferedReader reader = new BufferedReader(new FileReader(meminfo))) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null && count < 40) {
                sb.append(line).append('\n');
                count++;
            }
        } catch (Throwable ignored) {
            return new DeviceMemoryInfo(0L, 0L, 0L, 0L);
        }
        return parseProcMeminfo(sb.toString());
    }

    public static String formatMemorySummary(DeviceMemoryInfo info) {
        if (info == null || info.memTotalKb <= 0L) {
            return "RAM: không đọc được /proc/meminfo";
        }
        String ramPart = String.format(Locale.US, "RAM trống: %.1f / %.1f GB",
                info.memAvailableKb / (1024.0 * 1024.0),
                info.memTotalKb / (1024.0 * 1024.0));
        if (info.swapTotalKb > 0L) {
            long swapUsedKb = Math.max(0L, info.swapTotalKb - info.swapFreeKb);
            return String.format(Locale.US, "%s · zRAM/Swap: %.1f / %.1f GB",
                    ramPart,
                    swapUsedKb / (1024.0 * 1024.0),
                    info.swapTotalKb / (1024.0 * 1024.0));
        }
        return ramPart + " · zRAM: Chưa bật";
    }

    // --- Điều phối runtime trên tiến trình chính (:main) ---

    private static RegionState stateOf(int regionId) {
        RegionState existing = sStates.get(regionId);
        if (existing != null) return existing;
        RegionState created = new RegionState();
        RegionState raced = sStates.putIfAbsent(regionId, created);
        return raced != null ? raced : created;
    }

    public static void onRegionVisible(Context context, int regionId) {
        if (context == null || regionId <= 0) return;
        Context appCtx = context.getApplicationContext();
        RegionState st = stateOf(regionId);
        st.minimized = false;
        st.lastFocusSeq = sFocusCounter.incrementAndGet();
        if (st.lastGameActiveMs == 0L) {
            st.lastGameActiveMs = SystemClock.uptimeMillis();
        }
        applyFpsAndTrimToRegion(appCtx, regionId, st, false);
        scheduleGmsReapCheck(appCtx, regionId, GMS_IDLE_GRACE_MS);
    }

    public static void onRegionMinimized(Context context, int regionId) {
        if (context == null || regionId <= 0) return;
        Context appCtx = context.getApplicationContext();
        RegionState st = stateOf(regionId);
        st.minimized = true;
        applyFpsAndTrimToRegion(appCtx, regionId, st, true);
        scheduleGmsReapCheck(appCtx, regionId, 1_500L);
    }

    public static void onXepGachPlayingChanged(Context context, int regionId, boolean playing) {
        if (context == null || regionId <= 0) return;
        RegionState st = stateOf(regionId);
        if (st.xepGachStateKnown && st.xepGachPlaying == playing) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        st.xepGachPlaying = playing;
        st.xepGachStateKnown = true;
        VirtualDisplayManager.Session session = VirtualDisplayManager.getSession(regionId);
        if (session != null) {
            session.setOffscreenCaptureRequired(playing);
        }
        applyFpsAndTrimToRegion(appCtx, regionId, st, false);
    }

    public static void onRegionClosed(int regionId) {
        if (regionId <= 0) return;
        cancelScheduledGmsReap(regionId);
        sStates.remove(regionId);
    }

    // A Google UI count can latch above zero when the guest process dies
    // before its activity-destroyed callback runs. The event timestamp is
    // the reconciliation: no Google UI event for this long means the count
    // is stale and the region is no longer treated as mid-sign-in (which
    // otherwise blocked GMS reaping and the region watchdog forever).
    private static final long GOOGLE_UI_STALE_MS = 10 * 60_000L;

    static boolean googleUiActiveNow(RegionState st) {
        if (st == null || st.googleUiActiveCount <= 0) {
            return false;
        }
        long last = st.lastGoogleUiMs;
        return last > 0L
                && (SystemClock.uptimeMillis() - last) < GOOGLE_UI_STALE_MS;
    }

    /** Uptime-ms of the region's last recorded game-activity event, or 0. */
    static long lastGameActivityMs(int regionId) {
        RegionState st = sStates.get(regionId);
        return st != null ? st.lastGameActiveMs : 0L;
    }

    /** True while a Google sign-in/account UI is up inside the region. */
    static boolean isGoogleUiActive(int regionId) {
        return googleUiActiveNow(sStates.get(regionId));
    }

    public static void onGoogleUiStateChanged(Context context, int regionId, boolean active, boolean gameResumed) {
        if (context == null || regionId <= 0) return;
        Context appCtx = context.getApplicationContext();
        RegionState st = stateOf(regionId);
        long now = SystemClock.uptimeMillis();
        if (active) {
            st.googleUiActiveCount = Math.max(0, st.googleUiActiveCount) + 1;
            st.lastGoogleUiMs = now;
            cancelScheduledGmsReap(regionId);
            sWorker.execute(() -> {
                setRegionGmsParkedSafely(regionId, false);
                dispatchGmsParkAction(appCtx, regionId, GMS_PARK_ACTION_UNPARK);
            });
        } else if (gameResumed) {
            st.lastGameActiveMs = now;
            scheduleGmsReapCheck(appCtx, regionId, GMS_IDLE_GRACE_MS);
        } else {
            st.googleUiActiveCount = Math.max(0, st.googleUiActiveCount - 1);
            st.lastGoogleUiMs = now;
            if (st.googleUiActiveCount == 0) {
                scheduleGmsReapCheck(appCtx, regionId, GMS_IDLE_GRACE_MS);
            }
        }
    }

    public static void onScreenInteractiveChanged(Context context, boolean interactive) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        List<FloatingBubbleManager.WindowEntry> running = RegionSessionCoordinator.getRunningWindowsSnapshot();
        for (FloatingBubbleManager.WindowEntry entry : running) {
            RegionState st = stateOf(entry.regionId);
            st.minimized = entry.isMinimized;
            int targetFps = computeTargetFps(interactive, st.minimized, st.xepGachPlaying,
                    getBackgroundFpsLimit(appCtx));
            int trimLevel = (!interactive && !st.xepGachPlaying)
                    ? ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                    : 0;
            dispatchIfChanged(appCtx, entry.regionId, st, targetFps, trimLevel);
        }
    }

    /**
     * Nếu bật giới hạn xoay vòng cửa sổ, đóng cửa sổ nền lâu nhất trước khi mở {@code incomingRegionId}.
     */
    // Returns the region closed to make room, or -1 when none was.
    public static int enforceWindowRotationBeforeOpen(Context context, int incomingRegionId) {
        if (context == null || incomingRegionId <= 0) return -1;
        Context appCtx = context.getApplicationContext();
        int limit = getMaxConcurrentWindows(appCtx);
        if (limit <= 0) return -1;

        List<FloatingBubbleManager.WindowEntry> running = RegionSessionCoordinator.getRunningWindowsSnapshot();
        if (running.size() < limit) return -1;

        List<Integer> runningIds = new ArrayList<>(running.size());
        Map<Integer, Long> focusSeqs = new HashMap<>();
        Set<Integer> minimized = new HashSet<>();
        Set<Integer> xepGach = new HashSet<>();
        Map<Integer, FloatingBubbleManager.WindowEntry> byId = new HashMap<>();

        for (FloatingBubbleManager.WindowEntry entry : running) {
            runningIds.add(entry.regionId);
            byId.put(entry.regionId, entry);
            RegionState st = sStates.get(entry.regionId);
            focusSeqs.put(entry.regionId, st != null ? st.lastFocusSeq : 0L);
            if (entry.isMinimized || (st != null && st.minimized)) {
                minimized.add(entry.regionId);
            }
            if (st != null && st.xepGachPlaying) {
                xepGach.add(entry.regionId);
            }
        }

        int victimId = pickRotationVictim(runningIds, focusSeqs, minimized, xepGach, incomingRegionId, limit);
        if (victimId > 0) {
            FloatingBubbleManager.WindowEntry victim = byId.get(victimId);
            if (victim != null) {
                LaunchDiagnostics.record("Window rotation closing oldest idle region=" + victimId
                        + " for incoming region=" + incomingRegionId + "; limit=" + limit);
                RegionSessionCoordinator.closeSingleWindow(appCtx, victim);
                return victimId;
            }
        }
        return -1;
    }

    /**
     * Dọn RAM nền thủ công ngay lập tức (nút trong Settings): dọn GMS nhàn rỗi trên mọi vùng đang
     * chạy, gửi {@code onTrimMemory} tới các cửa sổ nền và chạy GC nhẹ cho tiến trình chính.
     */
    @SuppressWarnings("deprecation")
    public static void trimAllBackgroundNow(Context context, Runnable onDoneUi) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        List<FloatingBubbleManager.WindowEntry> running = RegionSessionCoordinator.getRunningWindowsSnapshot();
        int bgFps = getBackgroundFpsLimit(appCtx);
        for (FloatingBubbleManager.WindowEntry entry : running) {
            RegionState st = stateOf(entry.regionId);
            int fps = computeTargetFps(isScreenInteractive(appCtx), entry.isMinimized, st.xepGachPlaying, bgFps);
            int trimLevel = entry.isMinimized
                    ? ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                    : ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW;
            dispatchIfChanged(appCtx, entry.regionId, st, fps, trimLevel);
        }

        sWorker.execute(() -> {
            int reapedRegions = 0;
            for (FloatingBubbleManager.WindowEntry entry : running) {
                RegionState st = sStates.get(entry.regionId);
                if (googleUiActiveNow(st)) {
                    continue;
                }
                if (reapIdleGmsProcessNow(appCtx, entry.regionId)) {
                    if (st != null) {
                        st.lastGmsReapMs = SystemClock.uptimeMillis();
                    }
                    reapedRegions++;
                }
            }
            Runtime.getRuntime().gc();
            LaunchDiagnostics.record("Manual background RAM trim completed: running=" + running.size()
                    + "; gmsReapedRegions=" + reapedRegions);
            if (onDoneUi != null) {
                sMainHandler.post(onDoneUi);
            }
        });
    }

    private static void reapplyFpsPolicyToAllRunning(Context context) {
        Context appCtx = context.getApplicationContext();
        boolean interactive = isScreenInteractive(appCtx);
        int bgFps = getBackgroundFpsLimit(appCtx);
        for (FloatingBubbleManager.WindowEntry entry : RegionSessionCoordinator.getRunningWindowsSnapshot()) {
            RegionState st = stateOf(entry.regionId);
            int fps = computeTargetFps(interactive, entry.isMinimized || st.minimized, st.xepGachPlaying, bgFps);
            dispatchIfChanged(appCtx, entry.regionId, st, fps, 0);
        }
    }

    private static void applyFpsAndTrimToRegion(Context appCtx, int regionId,
                                                RegionState st, boolean requestTrim) {
        int targetFps = computeTargetFps(
                isScreenInteractive(appCtx),
                st.minimized,
                st.xepGachPlaying,
                getBackgroundFpsLimit(appCtx));
        int trimLevel = (requestTrim && !st.xepGachPlaying)
                ? ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                : 0;
        dispatchIfChanged(appCtx, regionId, st, targetFps, trimLevel);
    }

    private static void dispatchIfChanged(Context appCtx, int regionId, RegionState st,
                                          int targetFps, int trimLevel) {
        if (!shouldDispatchPolicy(st.lastSentFpsLimit, targetFps, trimLevel)) {
            return;
        }
        st.lastSentFpsLimit = targetFps;
        dispatchRegionMemoryPolicy(appCtx, regionId, targetFps, trimLevel);
    }

    private static void dispatchRegionMemoryPolicy(Context appCtx, int regionId,
                                                   int fpsLimit, int trimLevel) {
        dispatchRegionMemoryPolicy(appCtx, regionId, fpsLimit, trimLevel, GMS_PARK_ACTION_NONE);
    }

    private static void dispatchGmsParkAction(Context appCtx, int regionId, int gmsParkAction) {
        if (appCtx == null || regionId <= 0 || gmsParkAction == GMS_PARK_ACTION_NONE) return;
        dispatchRegionMemoryPolicy(appCtx, regionId, -1, 0, gmsParkAction);
    }

    private static void dispatchRegionMemoryPolicy(Context appCtx, int regionId,
                                                   int fpsLimit, int trimLevel, int gmsParkAction) {
        try {
            Intent intent = new Intent(ACTION_REGION_MEMORY_POLICY);
            intent.setPackage(appCtx.getPackageName());
            intent.putExtra(EXTRA_REGION, regionId);
            intent.putExtra(EXTRA_FPS_LIMIT, fpsLimit);
            intent.putExtra(EXTRA_TRIM_LEVEL, trimLevel);
            if (gmsParkAction != GMS_PARK_ACTION_NONE) {
                intent.putExtra(EXTRA_GMS_PARK_ACTION, gmsParkAction);
            }
            appCtx.sendBroadcast(intent);
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "mem_policy_bcast_" + regionId,
                    "Region memory policy broadcast failed: " + err.getClass().getSimpleName(),
                    10_000L);
        }
    }

    private static void scheduleGmsReapCheck(Context appCtx, int regionId, long delayMs) {
        if (!isAutoReapGmsEnabled(appCtx)) return;
        cancelScheduledGmsReap(regionId);
        Runnable task = () -> {
            sPendingGmsReaps.remove(regionId);
            runScheduledGmsReapCheck(appCtx, regionId);
        };
        sPendingGmsReaps.put(regionId, task);
        sMainHandler.postDelayed(task, Math.max(500L, delayMs));
    }

    private static void cancelScheduledGmsReap(int regionId) {
        Runnable existing = sPendingGmsReaps.remove(regionId);
        if (existing != null) {
            sMainHandler.removeCallbacks(existing);
        }
    }

    private static void runScheduledGmsReapCheck(Context appCtx, int regionId) {
        if (!isAutoReapGmsEnabled(appCtx)) return;
        RegionState st = sStates.get(regionId);
        if (st == null) return;
        boolean running = isRegionActiveWindow(regionId);
        long now = SystemClock.uptimeMillis();
        if (!shouldReapGms(true, running, googleUiActiveNow(st) ? st.googleUiActiveCount : 0, now,
                st.lastGameActiveMs, st.lastGoogleUiMs, st.lastGmsReapMs)) {
            if (running && st.googleUiActiveCount == 0 && st.lastGameActiveMs > 0L) {
                long remainingGame = GMS_IDLE_GRACE_MS - (now - st.lastGameActiveMs);
                long remainingGoogle = st.lastGoogleUiMs > 0L
                        ? (GMS_IDLE_GRACE_MS - (now - st.lastGoogleUiMs))
                        : 0L;
                long waitMore = Math.max(remainingGame, remainingGoogle);
                if (waitMore > 0L && waitMore <= GMS_IDLE_GRACE_MS) {
                    scheduleGmsReapCheck(appCtx, regionId, waitMore + 500L);
                }
            }
            return;
        }
        sWorker.execute(() -> {
            if (!isAutoReapGmsEnabled(appCtx) || googleUiActiveNow(st) || !isRegionActiveWindow(regionId)) {
                return;
            }
            if (reapIdleGmsProcessNow(appCtx, regionId)) {
                st.lastGmsReapMs = SystemClock.uptimeMillis();
            }
        });
    }

    private static boolean isRegionActiveWindow(int regionId) {
        if (VirtualDisplayOverlayWindow.isRunning(regionId)
                || vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(regionId)) {
            return true;
        }
        for (FloatingBubbleManager.WindowEntry entry : RegionSessionCoordinator.getRunningWindowsSnapshot()) {
            if (entry.regionId == regionId) return true;
        }
        return false;
    }

    private static void setRegionGmsParkedSafely(int regionId, boolean parked) {
        if (regionId <= 0) return;
        try {
            BlackBoxCore.getBActivityManager().setRegionGmsParked(regionId, parked);
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "gms_park_" + regionId,
                    "setRegionGmsParked(" + regionId + ", " + parked + ") skipped: "
                            + err.getClass().getSimpleName(),
                    10_000L);
        }
    }

    private static boolean reapIdleGmsProcessNow(Context appCtx, int regionId) {
        int runningGmsCount = 0;
        for (String pkg : new String[]{RegionGoogleServices.GMS, RegionGoogleServices.GSF}) {
            try {
                RunningAppProcessInfo info = BlackBoxCore.getBActivityManager()
                        .getRunningAppProcesses(pkg, regionId);
                if (info != null && info.mAppProcessInfoList != null) {
                    runningGmsCount += info.mAppProcessInfoList.size();
                }
            } catch (Throwable ignored) {
            }
        }
        if (runningGmsCount <= 0) {
            return false;
        }
        // 1. Park GMS BEFORE stopping processes so new background binds fail fast in 0ms.
        setRegionGmsParkedSafely(regionId, true);
        // 2. Ask all guest processes in this region (game + :pushservice) to release host
        //    BIND_AUTO_CREATE ServiceConnections to GMS so system_server won't respawn empty shells.
        dispatchGmsParkAction(appCtx, regionId, GMS_PARK_ACTION_PARK_AND_UNBIND);
        try {
            Thread.sleep(200L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        // 3. Stop GMS/GSF processes cleanly.
        RegionGoogleServices.stopForRegion(regionId);
        LaunchDiagnostics.record("Auto-reaped & parked idle GMS for region=" + regionId
                + "; stoppedProcs=" + runningGmsCount);
        return true;
    }

    private static boolean isScreenInteractive(Context appCtx) {
        try {
            PowerManager pm = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    // --- Thực thi bên trong tiến trình game ảo (:p0..:p49) ---

    public static void notifyGoogleUiFromGuest(Context context, int regionId,
                                               boolean active, boolean gameResumed) {
        if (context == null || regionId <= 0) return;
        try {
            Intent intent = new Intent(ACTION_REGION_GOOGLE_UI_STATE);
            intent.setPackage(context.getPackageName());
            intent.putExtra(EXTRA_REGION, regionId);
            intent.putExtra(EXTRA_GOOGLE_UI_ACTIVE, active);
            intent.putExtra(EXTRA_GAME_RESUMED, gameResumed);
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    public static void applyPolicyInGuestProcess(int targetRegion, int fpsLimit, int trimLevel) {
        applyPolicyInGuestProcess(targetRegion, fpsLimit, trimLevel, GMS_PARK_ACTION_NONE);
    }

    public static void applyPolicyInGuestProcess(int targetRegion, int fpsLimit,
                                                 int trimLevel, int gmsParkAction) {
        if (BlackBoxCore.get().isMainProcess()) return;
        int myRegion = BActivityThread.getUserId();
        if (targetRegion <= 0 || myRegion != targetRegion) return;
        String appPkg = BActivityThread.getAppPackageName();
        String procName = BActivityThread.getAppProcessName();
        if (appPkg == null || appPkg.isEmpty()
                || appPkg.startsWith("com.google.")
                || appPkg.startsWith("com.android.")) {
            return;
        }

        // Release host BIND_AUTO_CREATE GMS bindings in ALL non-Google guest processes
        // of this region (both main game and auxiliary processes like :pushservice).
        if (gmsParkAction == GMS_PARK_ACTION_PARK_AND_UNBIND) {
            ServiceConnectionDelegate.setGoogleServicesParked(true);
            int unbound = ServiceConnectionDelegate.unbindAllGoogleConnections();
            if (unbound > 0) {
                LaunchDiagnostics.record("Released host GMS bindings before park: region=" + myRegion
                        + "; proc=" + (procName != null ? procName : appPkg)
                        + "; count=" + unbound);
            }
        } else if (gmsParkAction == GMS_PARK_ACTION_UNPARK) {
            ServiceConnectionDelegate.setGoogleServicesParked(false);
        }

        if (!shouldApplyGuestPolicy(appPkg, procName, sLastAppliedGuestFps, fpsLimit, trimLevel)) {
            return;
        }

        boolean mainRenderProc = isMainRenderGuestProcess(appPkg, procName);
        boolean fpsChanged = false;
        boolean hookApplied = false;
        if (mainRenderProc && fpsLimit >= 0 && fpsLimit != sLastAppliedGuestFps) {
            try {
                hookApplied = NativeCore.setBackgroundFpsLimit(fpsLimit);
                sLastAppliedGuestFps = fpsLimit;
                fpsChanged = true;
            } catch (Throwable err) {
                LaunchDiagnostics.recordThrottled(
                        "guest_fps_hook_" + myRegion,
                        "Guest FPS throttle failed (region=" + myRegion + "): "
                                + err.getClass().getSimpleName(),
                        15_000L);
            }
        }

        boolean trimmed = false;
        if (trimLevel > 0) {
            long now = SystemClock.uptimeMillis();
            if (now - sLastLocalTrimMs >= GUEST_TRIM_COOLDOWN_MS) {
                sLastLocalTrimMs = now;
                trimmed = true;
                sMainHandler.post(() -> performGuestTrimOnMain(myRegion, trimLevel));
            }
        }

        if (fpsChanged || trimmed) {
            LaunchDiagnostics.recordThrottled(
                    "guest_mem_policy_" + myRegion + "_" + fpsLimit + "_" + trimmed,
                    "Guest memory policy applied: region=" + myRegion
                            + "; proc=" + (procName != null ? procName : appPkg)
                            + "; fpsLimit=" + (mainRenderProc ? fpsLimit : -1)
                            + "; hookOk=" + hookApplied
                            + "; trimRequested=" + trimmed,
                    3_000L);
        }
    }

    @SuppressWarnings("deprecation")
    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static void performGuestTrimOnMain(int regionId, int trimLevel) {
        try {
            Application guestApp = BActivityThread.getApplication();
            if (guestApp != null) {
                // TRIM_MEMORY_RUNNING_CRITICAL (15) kích hoạt UnityPlayer.lowMemory() xả asset/texture thừa.
                guestApp.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
                if (trimLevel != ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                    guestApp.onTrimMemory(trimLevel);
                }
            }
            Activity act = ContainerApplication.getCurrentGameActivity();
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                act.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
            }
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "guest_trim_err_" + regionId,
                    "Guest onTrimMemory warning (region=" + regionId + "): "
                            + err.getClass().getSimpleName(),
                    15_000L);
        }

        try {
            Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
            Object wmg = wmgClass.getMethod("getInstance").invoke(null);
            if (wmg != null) {
                Method trim = wmgClass.getMethod("trimMemory", int.class);
                trim.invoke(wmg, trimLevel);
            }
        } catch (Throwable ignored) {
        }

        sWorker.execute(() -> {
            try {
                Thread.sleep(250L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
            Runtime.getRuntime().gc();
        });
    }
}
