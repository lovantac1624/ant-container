package vn.antcontainer;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-PII post-login diagnostic probe for game activities resuming right after
 * RiverSDK / Google Sign-In flows on a VirtualDisplay.
 *
 * <p>Logs ONLY structural metadata: displayId, window focus, attached root view classes/types/children,
 * UnityPlayer boolean state flags, non-PII RiverSDK preference key names and enum flags,
 * UserInformation/manager/bridge field presence, full Java thread call stacks, and strictly
 * PII-sanitized logcat lines from this game PID during the login return window.
 * Never logs emails, tokens, passwords, account names, or user IDs.</p>
 */
final class PostLoginDiagnostics {

    static final long LOGIN_FLOW_WINDOW_MS = 120_000L;
    static final int GAME_MAX_THREADS = 24;
    static final int GAME_MAX_FRAMES_PER_THREAD = 36;
    static final int MAX_LOGCAT_LINES = 100;
    static final int MAX_LOGCAT_CHARS = 8_500;
    private static final int MAX_LOGCAT_LINE_LEN = 200;
    private static final int MAX_PREF_KEYS = 30;
    private static final int MAX_OBJECT_FIELDS = 24;

    private static final long INITIAL_PROBE_DELAY_MS = 800L;
    private static final long STALL_PROBE_DELAY_MS = 4_500L;
    private static final long LATE_STALL_PROBE_DELAY_MS = 12_000L;

    private static final Pattern LOGCAT_TIME_LINE = Pattern.compile(
            "^\\d{2}-\\d{2}\\s+(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+([VDIWEF])/([^(\\r\\n]+?)\\(\\s*\\d+\\):\\s?(.*)$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern JWT_PATTERN = Pattern.compile(
            "eyJ[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]+)*");
    private static final Pattern SENSITIVE_KV_PATTERN = Pattern.compile(
            "(?i)(\"?(?:token|gametoken|logintoken|idtoken|authcode|sign|signature|uid|userid|user_id|"
                    + "account|loginaccount|email|mail|password|passwd|pwd|session|sessionid|ticket|"
                    + "cookie|secret|gpid|imei|imsi|android_id|androidid|oaid|gaid|adid|device_id|"
                    + "deviceid|mac|phone|mobile|nick|nickname|rolename|username|openid|unionid|"
                    + "access_token|refresh_token|authorization|bearer)\"?\\s*[:=]\\s*)"
                    + "(\"[^\"]*\"|'[^']*'|[^\\s,}\\]&]+)");
    private static final Pattern OPAQUE_TOKEN_PATTERN = Pattern.compile(
            "\\b(?=[A-Za-z0-9+/=_-]*[A-Za-z])(?=[A-Za-z0-9+/=_-]*[0-9])[A-Za-z0-9+/=_-]{24,}\\b");
    private static final Pattern LONG_HEX_PATTERN = Pattern.compile(
            "\\b[0-9a-fA-F]{20,}\\b");
    private static final Pattern LONG_NUMBER_PATTERN = Pattern.compile(
            "\\b\\d{8,}\\b");

    private static final String[] ALWAYS_SUPPRESSED_LOGCAT_TAG_PREFIXES = new String[] {
            "AntContainer", "BActivityThread", "AppInstrumentation", "HCallbackStub",
            "ActivityStack", "IAccountManagerProxy", "ActivityThread", "VSettings",
            "VCloudSettings", "TransactionThrottler", "AppsFlyer", "Bugly", "CrashReport",
            "libc", "linker", "experimental:", "FreeformCompat", "AudioPermissionProxy",
            "VDTouch", "OpenGLRenderer", "TrafficStats", "Choreographer", "SurfaceView",
            "ViewRootImpl", "BLASTBufferQueue", "BufferQueue", "Surface", "libEGL", "EGL_",
            "mali", "Adreno", "Gralloc", "qdgralloc", "GraphicBuffer", "AHardwareBuffer",
            "RenderThread", "hwui", "Skia", "libGLES", "Vulkan"
    };

    private static final String[] NOISE_LOGCAT_TAG_PREFIXES = new String[] {
            "AudioTrack", "AudioManager", "MediaPlayer", "InputMethodManager",
            "InsetsController", "InsetsSource", "DecorView", "CompatibilityChangeReporter",
            "Parcel", "art", "vndksupport", "NetworkSecurityConfig", "Getui", "GTPush",
            "FA", "Dynamite", "GoogleApiManager", "GmsClient", "Chimera", "PlayCore",
            "AssetPack", "chromium", "cr_", "WebView", "conscrypt", "libprocessgroup",
            "ProfileInstaller", "WindowOnBackDispatcher", "InputTransport",
            "InputEventReceiver", "InteractionJankMonitor", "ResourcesManager",
            "LoadedApk", "Binder", "IPCThreadState", "libbinder", "hwservicemanager",
            "FMOD", "Wwise", "SoundPool", "SensorManager", "DisplayManager",
            "WindowManager", "ConnectivityManager", "TelephonyManager", "AdServices",
            "Firebase", "Measurement", "OneTap", "Gms", "GooglePlayServices",
            "StrictMode", "TextView", "BufferPool", "C2Store", "MediaCodec", "CCodec"
    };

    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static volatile long sLastLoginFlowMs = 0L;
    private static volatile long sReturnWallMs = 0L;
    private static volatile boolean sGameActivityResumed = false;
    private static volatile String sLastDetailSignature = "";
    private static WeakReference<Activity> sProbedGameActivity = new WeakReference<>(null);
    private static Runnable sImmediateProbeRunnable;
    private static Runnable sInitialProbeRunnable;
    private static Runnable sStallProbeRunnable;
    private static Runnable sLateStallProbeRunnable;

    private PostLoginDiagnostics() {
    }

    static boolean isLoginFlowActivity(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        return className.endsWith(".SDKLoginActivity")
                || className.endsWith(".GoogleActivity")
                || className.endsWith(".SignInHubActivity")
                || className.endsWith(".WebViewActivity");
    }

    static boolean shouldRunPostLoginProbe(
            boolean isGameActivity,
            boolean isVirtualDisplay,
            long lastLoginFlowMs,
            long nowMs) {
        if (!isGameActivity || !isVirtualDisplay || lastLoginFlowMs <= 0L) {
            return false;
        }
        long elapsed = nowMs - lastLoginFlowMs;
        return elapsed >= 0L && elapsed <= LOGIN_FLOW_WINDOW_MS;
    }

    static void onActivityCreatedOrResumed(Activity activity, boolean isGameActivity, boolean isVirtualDisplay) {
        if (activity == null) {
            return;
        }
        String className = activity.getClass().getName();
        if (isLoginFlowActivity(className)) {
            sLastLoginFlowMs = SystemClock.uptimeMillis();
            return;
        }
        if (!isGameActivity) {
            return;
        }
        sGameActivityResumed = true;
        sProbedGameActivity = new WeakReference<>(activity);
        long now = SystemClock.uptimeMillis();
        if (!shouldRunPostLoginProbe(true, isVirtualDisplay, sLastLoginFlowMs, now)) {
            return;
        }
        sReturnWallMs = System.currentTimeMillis();
        sLastDetailSignature = "";
        scheduleProbes(activity);
    }

    static void onActivityPausedOrDestroyed(Activity activity, boolean isGameActivity) {
        if (activity == null) {
            return;
        }
        if (isLoginFlowActivity(activity.getClass().getName())) {
            sLastLoginFlowMs = SystemClock.uptimeMillis();
            return;
        }
        if (isGameActivity && sProbedGameActivity.get() == activity) {
            sGameActivityResumed = false;
            cancelPendingProbes();
        }
    }

    private static void cancelPendingProbes() {
        if (sImmediateProbeRunnable != null) {
            sHandler.removeCallbacks(sImmediateProbeRunnable);
            sImmediateProbeRunnable = null;
        }
        if (sInitialProbeRunnable != null) {
            sHandler.removeCallbacks(sInitialProbeRunnable);
            sInitialProbeRunnable = null;
        }
        if (sStallProbeRunnable != null) {
            sHandler.removeCallbacks(sStallProbeRunnable);
            sStallProbeRunnable = null;
        }
        if (sLateStallProbeRunnable != null) {
            sHandler.removeCallbacks(sLateStallProbeRunnable);
            sLateStallProbeRunnable = null;
        }
    }

    private static void scheduleProbes(Activity activity) {
        cancelPendingProbes();
        final WeakReference<Activity> ref = new WeakReference<>(activity);
        sImmediateProbeRunnable = () -> runProbe(ref.get(), "0ms", false, false, false);
        sInitialProbeRunnable = () -> runProbe(ref.get(), "800ms", false, false, false);
        sStallProbeRunnable = () -> runProbe(ref.get(), "4500ms", false, false, false);
        sLateStallProbeRunnable = null;
        sHandler.post(sImmediateProbeRunnable);
        sHandler.postDelayed(sInitialProbeRunnable, INITIAL_PROBE_DELAY_MS);
        sHandler.postDelayed(sStallProbeRunnable, STALL_PROBE_DELAY_MS);
    }

    private static void runProbe(
            Activity activity,
            String stage,
            boolean includeDetails,
            boolean dumpThreads,
            boolean captureGameLogcat) {
        if (activity == null || !sGameActivityResumed || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        int displayId = readDisplayId(activity);
        boolean hasFocus = activity.hasWindowFocus();
        View decor = (activity.getWindow() != null) ? activity.getWindow().peekDecorView() : null;
        boolean decorVisible = decor != null && decor.isAttachedToWindow() && decor.getVisibility() == View.VISIBLE;

        String summary = "PostLogin probe (" + stage + "): activity=" + activity.getClass().getSimpleName()
                + "; display=" + displayId
                + "; hasWindowFocus=" + hasFocus
                + "; decorVisible=" + decorVisible
                + "; views=[" + inspectAttachedViews() + "]"
                + "; unity=[" + inspectUnityPlayerState(activity) + "]"
                + "; river=[" + inspectRiverSdkState(activity) + "]";
        LaunchDiagnostics.record(summary);

        if (includeDetails) {
            String details = inspectRiverSdkDetails(activity);
            if (details.equals(sLastDetailSignature)) {
                LaunchDiagnostics.record("PostLogin river-detail (" + stage + "): unchanged");
            } else {
                sLastDetailSignature = details;
                LaunchDiagnostics.record("PostLogin river-detail (" + stage + "): " + details);
            }
        }

        if (dumpThreads) {
            LaunchDiagnostics.runBackground("post-login-threads", () -> {
                try {
                    String snapshot = formatGameThreads(Thread.getAllStackTraces());
                    LaunchDiagnostics.record("PostLogin threads (" + stage + "):\n" + snapshot);
                } catch (Throwable err) {
                    LaunchDiagnostics.record("PostLogin thread snapshot failed: " + err.getClass().getSimpleName());
                }
            });
        }

        if (captureGameLogcat) {
            final long cutoffMs = sReturnWallMs > 0L
                    ? Math.max(0L, sReturnWallMs - 2_000L)
                    : Math.max(0L, System.currentTimeMillis() - 10_000L);
            LaunchDiagnostics.runBackground("post-login-logcat", () -> {
                try {
                    String logcat = captureSanitizedProcessLogcat(Process.myPid(), cutoffMs);
                    LaunchDiagnostics.record("PostLogin game-logcat (" + stage + "):\n" + logcat);
                } catch (Throwable err) {
                    LaunchDiagnostics.record("PostLogin game-logcat failed: " + err.getClass().getSimpleName());
                }
            });
        }
    }

    private static String captureSanitizedProcessLogcat(int pid, long cutoffWallMs) {
        java.lang.Process proc = null;
        try {
            List<String> cmd = new ArrayList<>(Arrays.asList(
                    "logcat", "-d", "-v", "time", "--pid=" + pid));
            if (cutoffWallMs > 0L) {
                String since = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
                        .format(new Date(cutoffWallMs));
                cmd.add("-T");
                cmd.add(since);
            } else {
                cmd.add("-t");
                cmd.add("600");
            }
            cmd.add("*:D");
            proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            List<String> rawLines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    rawLines.add(line);
                    if (rawLines.size() >= 4_000) {
                        break;
                    }
                }
            }
            proc.waitFor(4, TimeUnit.SECONDS);
            return filterAndSanitizeProcessLogcat(rawLines);
        } catch (Throwable err) {
            return "logcat-error:" + err.getClass().getSimpleName();
        } finally {
            if (proc != null) {
                proc.destroy();
            }
        }
    }

    static String filterAndSanitizeProcessLogcat(List<String> rawLines) {
        if (rawLines == null || rawLines.isEmpty()) {
            return "no-lines";
        }
        Map<String, Integer> allTagCounts = new LinkedHashMap<>();
        List<String> deduped = new ArrayList<>();
        String prevKey = null;
        int prevRepeat = 0;

        for (String raw : rawLines) {
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            Matcher m = LOGCAT_TIME_LINE.matcher(raw);
            if (!m.matches()) {
                continue;
            }
            String time = m.group(1);
            String level = m.group(2);
            String tag = m.group(3).trim();
            String msg = m.group(4);
            allTagCounts.put(tag, allTagCounts.getOrDefault(tag, 0) + 1);

            if (isNoiseLogcatTag(tag, level)) {
                continue;
            }
            String cleanMsg = sanitizeLogcatMessage(msg);
            String dedupeKey = level + "/" + tag + ": " + cleanMsg;
            if (dedupeKey.equals(prevKey) && !deduped.isEmpty()) {
                prevRepeat++;
                continue;
            }
            if (prevRepeat > 0 && !deduped.isEmpty()) {
                int lastIdx = deduped.size() - 1;
                deduped.set(lastIdx, deduped.get(lastIdx) + " (x" + (prevRepeat + 1) + ")");
                prevRepeat = 0;
            }
            prevKey = dedupeKey;
            deduped.add(time + " " + dedupeKey);
        }
        if (prevRepeat > 0 && !deduped.isEmpty()) {
            int lastIdx = deduped.size() - 1;
            deduped.set(lastIdx, deduped.get(lastIdx) + " (x" + (prevRepeat + 1) + ")");
        }

        // Keep the newest lines inside the window so early spam can never crowd out post-login logs.
        int startIdx = deduped.size();
        int totalChars = 0;
        int keptCount = 0;
        for (int i = deduped.size() - 1; i >= 0; i--) {
            String line = deduped.get(i);
            if (keptCount >= MAX_LOGCAT_LINES || (totalChars + line.length() + 1) > MAX_LOGCAT_CHARS) {
                break;
            }
            totalChars += line.length() + 1;
            keptCount++;
            startIdx = i;
        }
        int droppedEarlier = startIdx;

        StringBuilder sb = new StringBuilder();
        sb.append("tags=[").append(formatTopTags(allTagCounts, 35)).append(']');
        if (keptCount == 0) {
            sb.append("\n(no non-noise lines captured)");
            return sb.toString();
        }
        if (droppedEarlier > 0) {
            sb.append("\n... (").append(droppedEarlier).append(" earlier lines omitted)");
        }
        for (int i = startIdx; i < deduped.size(); i++) {
            sb.append('\n').append(deduped.get(i));
        }
        return sb.toString();
    }

    static boolean isNoiseLogcatTag(String tag, String level) {
        if (tag == null || tag.isEmpty()) {
            return true;
        }
        for (String prefix : ALWAYS_SUPPRESSED_LOGCAT_TAG_PREFIXES) {
            if (tag.equals(prefix) || tag.startsWith(prefix)) {
                return true;
            }
        }
        if ("E".equals(level) || "F".equals(level)) {
            return false;
        }
        for (String prefix : NOISE_LOGCAT_TAG_PREFIXES) {
            if (tag.equals(prefix) || tag.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static String sanitizeLogcatMessage(String msg) {
        if (msg == null || msg.isEmpty()) {
            return "";
        }
        String s = EMAIL_PATTERN.matcher(msg).replaceAll("<email>");
        s = JWT_PATTERN.matcher(s).replaceAll("<jwt>");
        s = SENSITIVE_KV_PATTERN.matcher(s).replaceAll("$1<redacted>");
        s = OPAQUE_TOKEN_PATTERN.matcher(s).replaceAll("<tok>");
        s = LONG_HEX_PATTERN.matcher(s).replaceAll("<hex>");
        s = LONG_NUMBER_PATTERN.matcher(s).replaceAll("<num>");
        s = s.replace('\r', ' ').replace('\n', ' ').trim();
        if (s.length() > MAX_LOGCAT_LINE_LEN) {
            s = s.substring(0, MAX_LOGCAT_LINE_LEN) + "...";
        }
        return s;
    }

    private static String formatTopTags(Map<String, Integer> counts, int maxTags) {
        if (counts.isEmpty()) {
            return "";
        }
        List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        list.sort((a, b) -> {
            int cmp = Integer.compare(b.getValue(), a.getValue());
            return cmp != 0 ? cmp : a.getKey().compareTo(b.getKey());
        });
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(list.size(), maxTags);
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(',');
            Map.Entry<String, Integer> e = list.get(i);
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        if (list.size() > limit) {
            sb.append(",+").append(list.size() - limit);
        }
        return sb.toString();
    }

    @SuppressWarnings("deprecation")
    private static int readDisplayId(Activity activity) {
        try {
            Display display = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    ? activity.getDisplay()
                    : (activity.getWindowManager() != null ? activity.getWindowManager().getDefaultDisplay() : null);
            return display != null ? display.getDisplayId() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static String inspectAttachedViews() {
        try {
            Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
            Object wmg = wmgClass.getMethod("getInstance").invoke(null);
            Field viewsField = wmgClass.getDeclaredField("mViews");
            viewsField.setAccessible(true);
            Object raw = viewsField.get(wmg);
            StringBuilder sb = new StringBuilder();
            if (raw instanceof List<?>) {
                List<?> list = (List<?>) raw;
                for (int i = 0; i < list.size(); i++) {
                    Object item = list.get(i);
                    if (item instanceof View) {
                        appendViewSummary(sb, (View) item);
                    }
                }
            } else if (raw instanceof View[]) {
                for (View v : (View[]) raw) {
                    if (v != null) {
                        appendViewSummary(sb, v);
                    }
                }
            }
            return sb.toString();
        } catch (Throwable err) {
            return "err:" + err.getClass().getSimpleName();
        }
    }

    private static void appendViewSummary(StringBuilder sb, View v) {
        if (sb.length() > 0) {
            sb.append(", ");
        }
        int vis = v.getVisibility();
        char visChar = (vis == View.VISIBLE) ? 'V' : (vis == View.INVISIBLE ? 'I' : 'G');
        Display d = v.getDisplay();
        int did = (d != null) ? d.getDisplayId() : -1;
        int lpType = -1;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof WindowManager.LayoutParams) {
            lpType = ((WindowManager.LayoutParams) lp).type;
        }
        String ctxName = describeViewContext(v.getContext());
        View childView = findFirstMeaningfulChild(v);
        sb.append(v.getClass().getSimpleName())
                .append(':').append(visChar)
                .append('@').append(did)
                .append('(').append(v.getWidth()).append('x').append(v.getHeight())
                .append(",wf=").append(v.hasWindowFocus())
                .append(",t=").append(lpType)
                .append(",ctx=").append(ctxName);
        if (childView != null) {
            sb.append(",child=").append(shortClassName(childView.getClass()));
            String resId = safeResourceEntryName(childView);
            if (!resId.isEmpty()) {
                sb.append('#').append(resId);
            }
        }
        sb.append(')');
    }

    private static String safeResourceEntryName(View v) {
        if (v == null || v.getId() == View.NO_ID || v.getId() == 0) {
            return "";
        }
        try {
            String name = v.getResources().getResourceEntryName(v.getId());
            return name != null ? name : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String describeViewContext(Context ctx) {
        Context cur = ctx;
        for (int depth = 0; cur != null && depth < 5; depth++) {
            if (cur instanceof Activity) {
                return cur.getClass().getSimpleName();
            }
            if (cur instanceof ContextWrapper) {
                Context base = ((ContextWrapper) cur).getBaseContext();
                if (base == cur) {
                    break;
                }
                cur = base;
            } else {
                break;
            }
        }
        return ctx != null ? ctx.getClass().getSimpleName() : "null";
    }

    private static View findFirstMeaningfulChild(View root) {
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        int[] visited = new int[] { 0 };
        return findFirstMeaningfulChildDfs((ViewGroup) root, 0, visited);
    }

    private static View findFirstMeaningfulChildDfs(ViewGroup group, int depth, int[] visited) {
        if (depth > 6 || visited[0] >= 36) {
            return null;
        }
        int count = group.getChildCount();
        for (int i = 0; i < count && visited[0] < 36; i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            visited[0]++;
            String clsName = child.getClass().getName();
            if (!isGenericContainerClass(clsName)) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View nested = findFirstMeaningfulChildDfs((ViewGroup) child, depth + 1, visited);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static boolean isGenericContainerClass(String clsName) {
        if (clsName == null) {
            return true;
        }
        return clsName.startsWith("com.android.internal.")
                || clsName.equals("android.view.View")
                || clsName.equals("android.view.ViewStub")
                || clsName.equals("android.widget.FrameLayout")
                || clsName.equals("android.widget.LinearLayout")
                || clsName.equals("android.widget.RelativeLayout")
                || clsName.equals("android.widget.ScrollView")
                || clsName.endsWith(".ContentFrameLayout")
                || clsName.endsWith(".FitWindowsLinearLayout")
                || clsName.endsWith(".FitWindowsFrameLayout")
                || clsName.endsWith(".ActionBarOverlayLayout");
    }

    private static String inspectUnityPlayerState(Activity activity) {
        try {
            Object unityPlayer = findFieldContainingClassName(activity, "UnityPlayer");
            if (unityPlayer == null) {
                return "none";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("cls=").append(shortClassName(unityPlayer.getClass()));
            if (unityPlayer instanceof View) {
                View uv = (View) unityPlayer;
                sb.append(";vis=").append(uv.getVisibility() == View.VISIBLE ? 'V' : 'H')
                        .append(";wf=").append(uv.hasWindowFocus())
                        .append(";f=").append(uv.hasFocus())
                        .append(";preserved=").append(hasPixelCopyOverlayChild(unityPlayer));
            }
            Object stateObj = findFieldByNameOrType(unityPlayer, "mState", "UnityPlayer");
            if (stateObj != null) {
                Class<?> sc = stateObj.getClass();
                for (Field f : sc.getDeclaredFields()) {
                    if (f.getType() == boolean.class) {
                        f.setAccessible(true);
                        sb.append(';').append(f.getName()).append('=').append(f.getBoolean(stateObj));
                    }
                }
            }
            return sb.toString();
        } catch (Throwable err) {
            return "err:" + err.getClass().getSimpleName();
        }
    }

    private static boolean hasPixelCopyOverlayChild(Object unityPlayer) {
        if (!(unityPlayer instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) unityPlayer;
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = group.getChildAt(i);
            if (child == null) continue;
            Class<?> cls = child.getClass();
            while (cls != null && cls != Object.class) {
                for (Class<?> iface : cls.getInterfaces()) {
                    if ("android.view.PixelCopy$OnPixelCopyFinishedListener".equals(iface.getName())) {
                        return true;
                    }
                }
                cls = cls.getSuperclass();
            }
        }
        return false;
    }

    private static Object findFieldContainingClassName(Object target, String classToken) {
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(target);
                    if (val != null && val.getClass().getName().contains(classToken)) {
                        return val;
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    private static Object findFieldByNameOrType(Object target, String fieldName, String typeHint) {
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                if (fieldName.equals(f.getName())
                        || (typeHint != null && f.getType().getName().contains("MultiWindowSupport")
                                || f.getType().getName().endsWith("UnityPlayer$State")
                                || f.getType().getSimpleName().contains("State"))) {
                    try {
                        f.setAccessible(true);
                        Object val = f.get(target);
                        if (val != null) {
                            return val;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    private static String inspectRiverSdkState(Activity activity) {
        StringBuilder sb = new StringBuilder();
        try {
            SharedPreferences loginSp = activity.getSharedPreferences("RIVERSDK_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            SharedPreferences globalSp = activity.getSharedPreferences("RIVERSDK_GLOBAL_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            sb.append("type=").append(safePrefEnum(loginSp.getString("PREF_USERTYPE", "")))
                    .append("/").append(safePrefEnum(globalSp.getString("PREF_USERTYPE", "")))
                    .append(";cur=").append(safePrefEnum(loginSp.getString("PREF_CUR_USERTYPE", "")))
                    .append(";autoV2=").append(loginSp.getBoolean("PREF_AUTOLOGIN_V2", false))
                    .append("/").append(globalSp.getBoolean("PREF_AUTOLOGIN_V2", false))
                    .append(";autoFlag=").append(loginSp.getBoolean("PREF_AUTO_LOGON_FLAG", false))
                    .append("/").append(globalSp.getBoolean("PREF_AUTO_LOGON_FLAG", false))
                    .append(";mode=").append(safePrefEnum(globalSp.getString("PREF_USER_MODE", "")))
                    .append(";hasTok=").append(!TextUtils.isEmpty(loginSp.getString("PREF_TOKEN", "")))
                    .append("/").append(!TextUtils.isEmpty(globalSp.getString("PREF_TOKEN", "")));
        } catch (Throwable err) {
            sb.append("spErr=").append(err.getClass().getSimpleName());
        }
        try {
            ClassLoader cl = activity.getClassLoader();
            Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
            Field bField = glmClass.getDeclaredField("b");
            bField.setAccessible(true);
            Object mgr = bField.get(null);
            sb.append(";mgr=").append(mgr != null ? mgr.getClass().getName() : "null");
        } catch (Throwable err) {
            sb.append(";mgrErr=").append(err.getClass().getSimpleName());
        }
        try {
            ClassLoader cl = activity.getClassLoader();
            Class<?> cbInstanceClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance");
            Object cbInstance = cbInstanceClass.getMethod("a").invoke(null);
            Class<?> cbTypeClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance$SDKCallbackType");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object loginType = Enum.valueOf((Class<Enum>) cbTypeClass, "LOGIN");
            Object callback = fetchCallback(cbInstanceClass, cbInstance, cbTypeClass, loginType);
            sb.append(";loginCb=").append(describeCallback(callback));
            sb.append(";cbKeys=[").append(listRegisteredCallbackKeys(cbInstanceClass, cbInstance, cbTypeClass)).append(']');
        } catch (Throwable err) {
            sb.append(";cbErr=").append(err.getClass().getSimpleName());
        }
        return sb.toString();
    }

    private static String inspectRiverSdkDetails(Activity activity) {
        StringBuilder sb = new StringBuilder();
        ClassLoader cl = activity.getClassLoader();
        try {
            SharedPreferences loginSp = activity.getSharedPreferences("RIVERSDK_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            SharedPreferences globalSp = activity.getSharedPreferences("RIVERSDK_GLOBAL_LOGIN_SP_STORAGE", Context.MODE_PRIVATE);
            sb.append("loginKeys=[").append(extractNonEmptyPrefKeys(loginSp.getAll())).append(']');
            sb.append("; globalKeys=[").append(extractNonEmptyPrefKeys(globalSp.getAll())).append(']');
        } catch (Throwable err) {
            sb.append("spKeysErr=").append(err.getClass().getSimpleName());
        }

        try {
            Class<?> userInfoClass = cl.loadClass("com.games37.riversdk.core.model.UserInformation");
            Object userInfo = userInfoClass.getMethod("getInstance").invoke(null);
            sb.append("; userInfo=[").append(summarizeObjectFields(userInfo, null, MAX_OBJECT_FIELDS)).append(']');
        } catch (Throwable err) {
            sb.append("; userInfoErr=").append(err.getClass().getSimpleName());
        }

        try {
            Class<?> cbInstanceClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance");
            Object cbInstance = cbInstanceClass.getMethod("a").invoke(null);
            Class<?> cbTypeClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance$SDKCallbackType");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object loginType = Enum.valueOf((Class<Enum>) cbTypeClass, "LOGIN");
            Object callback = fetchCallback(cbInstanceClass, cbInstance, cbTypeClass, loginType);
            sb.append("; loginCbFields=[").append(summarizeObjectFields(callback, null, 12, true)).append(']');
        } catch (Throwable err) {
            sb.append("; loginCbFieldsErr=").append(err.getClass().getSimpleName());
        }

        try {
            Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
            Field bField = glmClass.getDeclaredField("b");
            bField.setAccessible(true);
            Object mgr = bField.get(null);
            sb.append("; mgrFields=[").append(summarizeObjectFields(mgr, glmClass, MAX_OBJECT_FIELDS)).append(']');
        } catch (Throwable err) {
            sb.append("; mgrFieldsErr=").append(err.getClass().getSimpleName());
        }

        try {
            Class<?> sqUtilClass = cl.loadClass("com.games37.sdk.SqUtil");
            sb.append("; sqUtil=[").append(summarizeObjectFields(null, sqUtilClass, MAX_OBJECT_FIELDS)).append(']');
        } catch (Throwable err) {
            sb.append("; sqUtilErr=").append(err.getClass().getSimpleName());
        }

        try {
            Class<?> atuClass = cl.loadClass("com.eyugame.mysdk.AndroidToUnity");
            Object atuInstance = findExistingSingletonInstance(atuClass);
            sb.append("; atu=[").append(summarizeObjectFields(atuInstance, atuClass, MAX_OBJECT_FIELDS)).append(']');
        } catch (Throwable err) {
            sb.append("; atuErr=").append(err.getClass().getSimpleName());
        }

        return sb.toString();
    }

    private static Object findExistingSingletonInstance(Class<?> cls) {
        if (cls == null) {
            return null;
        }
        for (Field f : cls.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            if (!cls.isAssignableFrom(f.getType())) {
                continue;
            }
            try {
                f.setAccessible(true);
                Object val = f.get(null);
                if (val != null) {
                    return val;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Object fetchCallback(Class<?> cbInstanceClass, Object cbInstance, Class<?> cbTypeClass, Object type) {
        if (cbInstance == null || type == null) {
            return null;
        }
        try {
            Object cb = cbInstanceClass.getMethod("d", cbTypeClass).invoke(cbInstance, type);
            if (cb != null) {
                return cb;
            }
        } catch (Throwable ignored) {
        }
        try {
            return cbInstanceClass.getMethod("b", cbTypeClass).invoke(cbInstance, type);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String describeCallback(Object callback) {
        if (callback == null) {
            return "null";
        }
        Class<?> cls = callback.getClass();
        StringBuilder sb = new StringBuilder(cls.getName());
        Class<?> sup = cls.getSuperclass();
        Class<?>[] ifaces = cls.getInterfaces();
        boolean hasSuper = sup != null && sup != Object.class;
        boolean hasIfaces = ifaces.length > 0;
        if (hasSuper || hasIfaces) {
            sb.append('(');
            if (hasSuper) {
                sb.append("super=").append(shortClassName(sup));
            }
            if (hasIfaces) {
                if (hasSuper) sb.append(',');
                sb.append("ifaces=");
                for (int i = 0; i < ifaces.length; i++) {
                    if (i > 0) sb.append('+');
                    sb.append(shortClassName(ifaces[i]));
                }
            }
            sb.append(')');
        }
        return sb.toString();
    }

    private static String listRegisteredCallbackKeys(Class<?> cbInstanceClass, Object cbInstance, Class<?> cbTypeClass) {
        Object[] constants = cbTypeClass.getEnumConstants();
        if (constants == null || constants.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Object constant : constants) {
            if (!(constant instanceof Enum<?>)) {
                continue;
            }
            Object cb = fetchCallback(cbInstanceClass, cbInstance, cbTypeClass, constant);
            if (cb != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(((Enum<?>) constant).name());
            }
        }
        return sb.toString();
    }

    static String extractNonEmptyPrefKeys(Map<String, ?> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, ?> entry : entries.entrySet()) {
            String key = entry.getKey();
            Object val = entry.getValue();
            if (key == null || key.isEmpty() || val == null) {
                continue;
            }
            if (val instanceof Boolean && !((Boolean) val)) {
                continue;
            }
            if (val instanceof CharSequence && ((CharSequence) val).length() == 0) {
                continue;
            }
            if (val instanceof Collection<?> && ((Collection<?>) val).isEmpty()) {
                continue;
            }
            keys.add(key);
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(keys.size(), MAX_PREF_KEYS);
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(',');
            sb.append(keys.get(i));
        }
        if (keys.size() > limit) {
            sb.append(",+").append(keys.size() - limit);
        }
        return sb.toString();
    }

    /**
     * Produces a compact zero-PII field summary for an instance and/or static class.
     * Never emits raw string or numeric values (except safe short enum fields and booleans).
     */
    static String summarizeObjectFields(Object target, Class<?> staticClass, int maxFields) {
        return summarizeObjectFields(target, staticClass, maxFields, false);
    }

    static String summarizeObjectFields(
            Object target, Class<?> staticClass, int maxFields, boolean includeSynthetic) {
        List<String> parts = new ArrayList<>();
        if (staticClass != null) {
            collectFields(staticClass, null, true, parts, maxFields, includeSynthetic);
        }
        if (target != null) {
            Class<?> cls = target.getClass();
            while (cls != null && cls != Object.class && parts.size() < maxFields) {
                collectFields(cls, target, false, parts, maxFields, includeSynthetic);
                cls = cls.getSuperclass();
            }
        }
        if (parts.isEmpty()) {
            return "empty";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private static void collectFields(
            Class<?> cls,
            Object target,
            boolean onlyStatic,
            List<String> out,
            int maxFields,
            boolean includeSynthetic) {
        Field[] fields = cls.getDeclaredFields();
        for (Field f : fields) {
            if (out.size() >= maxFields) {
                return;
            }
            int mod = f.getModifiers();
            if (!includeSynthetic && f.isSynthetic()) {
                continue;
            }
            boolean isStatic = Modifier.isStatic(mod);
            if (onlyStatic != isStatic) {
                continue;
            }
            if (isStatic && Modifier.isFinal(mod) && (f.getType().isPrimitive() || f.getType() == String.class)) {
                continue;
            }
            try {
                f.setAccessible(true);
                Object val = f.get(isStatic ? null : target);
                String encoded = encodeSafeFieldValue(f.getName(), val);
                if (encoded != null) {
                    out.add((isStatic ? "S." : "") + f.getName() + "=" + encoded);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static String encodeSafeFieldValue(String fieldName, Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Boolean) {
            return String.valueOf(val);
        }
        if (val instanceof Enum<?>) {
            return ((Enum<?>) val).name();
        }
        if (val instanceof CharSequence) {
            String s = val.toString();
            if (s.isEmpty()) {
                return null;
            }
            if (isSafeEnumFieldName(fieldName)) {
                return safePrefEnum(s);
            }
            return "nonEmpty";
        }
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            return d == 0.0d ? null : "nonzero";
        }
        if (val instanceof Map<?, ?>) {
            int sz = ((Map<?, ?>) val).size();
            return sz == 0 ? null : ("Map(" + sz + ")");
        }
        if (val instanceof Collection<?>) {
            int sz = ((Collection<?>) val).size();
            return sz == 0 ? null : ("Col(" + sz + ")");
        }
        return shortClassName(val.getClass());
    }

    private static boolean isSafeEnumFieldName(String fieldName) {
        if (fieldName == null) {
            return false;
        }
        String lower = fieldName.toLowerCase(Locale.US);
        return lower.contains("platform") || lower.contains("usertype") || lower.contains("logintype")
                || lower.contains("usermode");
    }

    private static String shortClassName(Class<?> cls) {
        if (cls == null) {
            return "null";
        }
        String simple = cls.getSimpleName();
        if (!simple.isEmpty()) {
            return simple;
        }
        String full = cls.getName();
        int dot = full.lastIndexOf('.');
        return dot >= 0 ? full.substring(dot + 1) : full;
    }

    /**
     * Formats game/RiverSDK/Unity Java threads with deep stacks (up to 36 frames) and
     * prioritizes main, UnityMain, RiverSDK/game packages, and active socket/HTTP threads
     * while filtering out known idle/telemetry/touch-bridge noise threads.
     */
    static String formatGameThreads(Map<Thread, StackTraceElement[]> allStacks) {
        if (allStacks == null || allStacks.isEmpty()) {
            return "No active/blocked game threads captured.";
        }
        List<Map.Entry<Thread, StackTraceElement[]>> entries = new ArrayList<>();
        for (Map.Entry<Thread, StackTraceElement[]> entry : allStacks.entrySet()) {
            Thread thread = entry.getKey();
            StackTraceElement[] stack = entry.getValue();
            if (thread == null || stack == null || stack.length == 0) {
                continue;
            }
            if (isNoiseGameThread(thread.getName(), stack)) {
                continue;
            }
            entries.add(entry);
        }
        if (entries.isEmpty()) {
            return "All game threads idle.";
        }
        entries.sort(Comparator.comparingInt((Map.Entry<Thread, StackTraceElement[]> e) ->
                        gameThreadPriority(e.getKey().getName(), e.getValue()))
                .thenComparing(e -> safeThreadName(e.getKey().getName())));

        StringBuilder sb = new StringBuilder();
        int emitted = 0;
        for (Map.Entry<Thread, StackTraceElement[]> entry : entries) {
            if (emitted >= GAME_MAX_THREADS) {
                sb.append("\n... (").append(entries.size() - emitted).append(" more active threads omitted)");
                break;
            }
            Thread thread = entry.getKey();
            StackTraceElement[] stack = entry.getValue();
            if (emitted > 0) {
                sb.append('\n');
            }
            sb.append("thread=").append(safeThreadName(thread.getName()))
                    .append(" state=").append(thread.getState())
                    .append(" frames=[");
            int frameLimit = Math.min(stack.length, GAME_MAX_FRAMES_PER_THREAD);
            for (int i = 0; i < frameLimit; i++) {
                if (i > 0) {
                    sb.append(" <- ");
                }
                StackTraceElement el = stack[i];
                sb.append(el.getClassName()).append('.').append(el.getMethodName());
                if (el.getLineNumber() > 0) {
                    sb.append(':').append(el.getLineNumber());
                }
            }
            if (stack.length > frameLimit) {
                sb.append(" <- (+").append(stack.length - frameLimit).append(" more)");
            }
            sb.append(']');
            emitted++;
        }
        return sb.toString();
    }

    static boolean isNoiseGameThread(String threadName, StackTraceElement[] stack) {
        String name = safeThreadName(threadName);
        if ("main".equals(name) || "UnityMain".equals(name)) {
            return false;
        }
        if (name.startsWith("VDTouch")
                || name.startsWith("BUGLY_")
                || name.startsWith("Bugly-")
                || name.equals("OkHttp_ConnectionPool")
                || name.equals("OkHttp_TaskRunner")
                || name.equals("Okio_Watchdog")
                || name.equals("FileObserver")
                || name.equals("GmsDynamite")
                || name.equals("Measurement_Worker")) {
            return true;
        }
        if (GoogleStallSnapshot.isIdleInfrastructureThread(threadName, stack)) {
            return true;
        }
        if (name.startsWith("DefaultDispatcher-worker-")) {
            for (StackTraceElement el : stack) {
                String cls = el.getClassName();
                String method = el.getMethodName();
                if (cls.contains("CoroutineScheduler$Worker")
                        && ("park".equals(method) || "tryPark".equals(method))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int gameThreadPriority(String threadName, StackTraceElement[] stack) {
        String name = safeThreadName(threadName);
        if ("main".equals(name) || "UnityMain".equals(name)) {
            return 0;
        }
        if (name.startsWith("queue-")) {
            return 1;
        }
        for (StackTraceElement el : stack) {
            String cls = el.getClassName();
            if (cls.startsWith("com.games37.")
                    || cls.startsWith("com.eyugame.")
                    || cls.startsWith("com.unity3d.")
                    || cls.contains("Socket")
                    || cls.contains("Http")
                    || cls.contains("okhttp")
                    || cls.contains("conscrypt")
                    || cls.contains("BinderProxy")) {
                return 1;
            }
        }
        return 2;
    }

    private static String safeThreadName(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "unnamed";
        }
        String cleaned = raw.replace('\r', '_').replace('\n', '_').replace(' ', '_');
        return cleaned.length() > 48 ? cleaned.substring(0, 48) : cleaned;
    }

    static String safePrefEnum(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        if (value.length() > 24 || value.contains("@")) {
            return "<redacted>";
        }
        return value;
    }
}
