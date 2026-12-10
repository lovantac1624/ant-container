package vn.antcontainer;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Điểm khởi nhập chính (Application class) của ứng dụng Ant Container.
 * 
 * <p>Chịu trách nhiệm:
 * <ul>
 *   <li>Khởi tạo hệ thống chẩn đoán lỗi khởi động ({@link LaunchDiagnostics}).</li>
 *   <li>Gắn context và nạp engine ảo hóa BlackBox ({@link BlackBoxCore}) với cấu hình tùy biến.</li>
 *   <li>Bắt các ngoại lệ không xử lý (uncaught exceptions) để ghi log chẩn đoán trước khi crash.</li>
 *   <li>Quản lý vòng đời Activity và khởi tạo dịch vụ bóng nổi Floating Bubble.</li>
 * </ul>
 */
public final class ContainerApplication extends Application {
    public static volatile String startupError;
    static final String EXTRA_VD_LAUNCH_TOKEN = "vd_launch_token";
    static final long PENDING_VD_LAUNCH_TTL_MS = 15_000L;
    private static final String ACTION_DUMP_GOOGLE_STALL = "vn.antcontainer.action.DUMP_GOOGLE_STALL";
    private static final long PRE_ADD_ACCOUNT_STALL_WATCHDOG_MS = 8_000L;
    private static final android.os.Handler sGoogleStallHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable sPreAddAccountStallRunnable;
    private static volatile long sLastGoogleStallDumpMs = 0L;

    static final class PendingVirtualDisplayLaunch {
        final Intent shadow;
        final Bundle windowOptions;
        final int displayId;
        final int vpid;
        final int userId;
        final long createdAtMs;
        final CountDownLatch dispatched = new CountDownLatch(1);
        volatile boolean launched = false;
        // Set the moment a host activity consumes the token, BEFORE its
        // startActivity runs: the waiter must know the launch is owned
        // (possibly still in flight on a slow device) so it neither
        // retries the shell command nor launches the same shadow itself.
        volatile boolean claimed = false;

        PendingVirtualDisplayLaunch(
                Intent shadow,
                Bundle windowOptions,
                int displayId,
                int vpid,
                int userId,
                long createdAtMs) {
            this.shadow = shadow;
            this.windowOptions = windowOptions;
            this.displayId = displayId;
            this.vpid = vpid;
            this.userId = userId;
            this.createdAtMs = createdAtMs;
        }
    }

    private static final ConcurrentHashMap<String, PendingVirtualDisplayLaunch> sPendingVdLaunches =
            new ConcurrentHashMap<>();
    private Thread.UncaughtExceptionHandler platformHandler;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (DataBackupRestartActivity.isRestartProcess(base)) {
            return;
        }
        platformHandler = Thread.getDefaultUncaughtExceptionHandler();
        LaunchDiagnostics.init(base);
        try {
            DataBackupManager.recoverAtStartup(base);
        } catch (java.io.IOException error) {
            startupError = error.toString();
            DataBackupManager.startupRecoveryError = error.getMessage();
            LaunchDiagnostics.failure("Backup recovery failed during startup", error);
            return;
        }
        try {
            BlackBoxCore.get().doAttachBaseContext(base, new ClientConfiguration() {
                @Override
                public String getHostPackageName() {
                    return base.getPackageName();
                }

                @Override
                public boolean isEnableDaemonService() {
                    return true;
                }

                @Override
                public String getLogSenderChatId() {
                    return "";
                }

                @Override
                public boolean isEnableLauncherActivity() {
                    return false;
                }

                @Override
                public boolean isDisableFlagSecure() {
                    // Guest apps (especially Google Sign-In / PreAddAccount / MinuteMaid) set
                    // FLAG_SECURE, which makes SurfaceFlinger render solid black on classic app
                    // VirtualDisplays. HookManager only installs IWindowSessionProxy in guest
                    // processes (:pN), so :main overlays keep their own FLAG_SECURE intact.
                    return true;
                }
            });
        } catch (Throwable error) {
            startupError = error.toString();
            LaunchDiagnostics.failure("Engine attach failed", error);
            Log.e("AntContainer", "Engine attach failed", error);
        }
    }

    private static volatile java.lang.ref.WeakReference<Activity> sCurrentGameActivityRef =
            new java.lang.ref.WeakReference<>(null);
    private static volatile long sLastInputDismissTime = 0;

    public static void markInputDismissed() {
        sLastInputDismissTime = System.currentTimeMillis();
    }
    private final RegionActivityTracker gameActivities = new RegionActivityTracker();

    public static Activity getCurrentGameActivity() {
        return sCurrentGameActivityRef.get();
    }

    public static void minimizeCurrentGameActivity(int targetRegion, int targetTaskId) {
        int myRegion = top.niunaijun.blackbox.app.BActivityThread.getUserId();
        // Require the requested region and, when supplied, the exact task.
        Activity act = getCurrentGameActivity();
        boolean regionMatches = (targetRegion > 0 && targetRegion == myRegion);
        boolean taskMatches = (targetTaskId > 0 && act != null
                && act.getTaskId() == targetTaskId);
        if (!regionMatches || (targetTaskId > 0 && !taskMatches)) {
            return;
        }

        if (act != null && !act.isFinishing()) {
            act.runOnUiThread(() -> {
                try {
                    if (act.moveTaskToBack(true)) {
                        FloatingBubbleManager.notifyMinimize(act.getApplicationContext(), myRegion,
                                act.getTaskId(), act.getPackageName(), null);
                    }
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "app_minimize_other_" + myRegion,
                            "Minimize sibling region failed (region=" + myRegion + "): " + t.getMessage(),
                            5_000L);
                }
            });
        }
    }

    static boolean isGameActivityName(String packageName, String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        if (packageName != null && (packageName.startsWith("com.google.")
                || packageName.startsWith("com.android.")
                || packageName.startsWith("vn.antcontainer"))) {
            return false;
        }
        if (className.startsWith("vn.antcontainer.")
                || className.startsWith("top.niunaijun.blackbox.")
                || className.startsWith("com.google.")
                || className.startsWith("com.android.")
                || className.contains("SignInActivity")
                || className.contains("Google")
                || className.contains("LauncherActivity")) {
            return false;
        }
        return true;
    }

    private static boolean isGameActivity(android.app.Activity activity) {
        if (activity == null)
            return false;
        String appPkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
        String pkg = (appPkg != null && !appPkg.isEmpty()) ? appPkg : activity.getPackageName();
        return isGameActivityName(pkg, activity.getClass().getName());
    }

    private static boolean isGoogleOrLoginActivity(android.app.Activity activity) {
        if (activity == null) return false;
        String cls = activity.getClass().getName();
        String appPkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
        String pkg = (appPkg != null && !appPkg.isEmpty()) ? appPkg : activity.getPackageName();
        return (pkg != null && pkg.startsWith("com.google."))
                || cls.startsWith("com.google.")
                || PostLoginDiagnostics.isLoginFlowActivity(cls);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onCreate() {
        super.onCreate();
        if (DataBackupRestartActivity.isRestartProcess(this)) {
            return;
        }
        if (startupError == null) {
            try {
                BlackBoxCore.get().doCreate();
                if (BlackBoxCore.get().isMainProcess()) {
                    try {
                        vn.antcontainer.automate.AutoMateHostBridge.initIfMainProcess(this);
                    } catch (Throwable autoMateErr) {
                        LaunchDiagnostics.record("AutoMate init failed: " + autoMateErr.getClass().getSimpleName()
                                + " - " + autoMateErr.getMessage());
                    }
                    WebControlAutoShare.install(this);
                    WebControlHostLink.install(this);
                    try {
                        GuestAutoRouter.install(this);
                    } catch (Throwable autoErr) {
                        LaunchDiagnostics.record("GuestAutoRouter install failed: " + autoErr.getClass().getSimpleName()
                                + " - " + autoErr.getMessage());
                    }
                    RegionWatchdog.install(this);
                }

                try {
                    android.content.BroadcastReceiver minimizeReceiver = new android.content.BroadcastReceiver() {
                        @Override
                        public void onReceive(Context context, Intent intent) {
                            if (intent == null)
                                return;
                            if ("vn.antcontainer.action.TOGGLE_REGION_AUTOCLICK".equals(intent.getAction())) {
                                int targetRegion = intent.getIntExtra("extra_region", -1);
                                int myRegion = top.niunaijun.blackbox.app.BActivityThread.getUserId();
                                Activity act = getCurrentGameActivity();
                                if (targetRegion > 0 && targetRegion == myRegion && act != null) {
                                    act.runOnUiThread(() -> {
                                        if (!act.isFinishing() && !act.isDestroyed() && act.getWindow() != null) {
                                            View decor = act.getWindow().getDecorView();
                                            if (decor instanceof android.widget.FrameLayout) {
                                                WindowAutoClicker.toggle(act, (android.widget.FrameLayout) decor,
                                                        myRegion);
                                            }
                                        }
                                    });
                                }
                                return;
                            }
                            if ("vn.antcontainer.action.START_VIRTUAL_DISPLAY_ACTIVITY".equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess())
                                    return;
                                Intent shadow = intent.getParcelableExtra("extra_shadow_intent");
                                Bundle windowOptions = intent.getParcelableExtra("extra_window_options");
                                int displayId = intent.getIntExtra("extra_display_id", -1);
                                int vpid = intent.getIntExtra("extra_vpid", 0);
                                int userId = intent.getIntExtra("extra_user_id", 0);
                                if (shadow == null) {
                                    // Never drop a VD launch silently: without this
                                    // log the launch looks successful upstream while
                                    // the guest simply never starts.
                                    LaunchDiagnostics.record("VD launch broadcast dropped: shadow intent missing"
                                            + " (display=" + displayId + "; user=" + userId + ")");
                                } else if (shadow.getComponent() == null) {
                                    LaunchDiagnostics.record("VD launch broadcast dropped: shadow has no component"
                                            + " (display=" + displayId + "; user=" + userId + ")");
                                } else if (!getPackageName().equals(shadow.getComponent().getPackageName())) {
                                    LaunchDiagnostics.record("VD launch broadcast dropped: shadow package mismatch"
                                            + " (display=" + displayId + "; user=" + userId + ")");
                                } else {
                                    boolean adbConnected = LocalAdbClient.getInstance().isConnected();
                                    LaunchDiagnostics.record("VD launch broadcast received: display=" + displayId
                                            + "; vpid=" + vpid + "; user=" + userId
                                            + "; adbConnected=" + adbConnected);
                                    shadow.setExtrasClassLoader(context.getClassLoader());
                                    shadow.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                                    if (windowOptions != null) {
                                        windowOptions.setClassLoader(context.getClassLoader());
                                    }
                                    if (displayId > 0 && adbConnected) {
                                        launchVirtualDisplayViaAdbTrampoline(
                                                context, shadow, windowOptions, displayId, vpid, userId);
                                    } else {
                                        launchValidatedShadowActivity(context, shadow, windowOptions, displayId);
                                    }
                                }
                                return;
                            }
                            if ("vn.antcontainer.action.SHOW_INPUT".equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess())
                                    return;
                                long now = System.currentTimeMillis();
                                if (now - sLastInputDismissTime < 600L) {
                                    LaunchDiagnostics.record("SHOW_INPUT suppressed by dismiss cooldown ("
                                            + (now - sLastInputDismissTime) + "ms)");
                                    return;
                                }
                                int r = intent.getIntExtra("extra_region", -1);
                                if (r <= 0) {
                                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow top =
                                            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.getTopActiveWindow();
                                    if (top != null) {
                                        r = top.getRegionId();
                                    }
                                }
                                if (r > 0) {
                                    if (WebControlInputGate.isWebDriven(r)) {
                                        // A web viewer is driving this
                                        // region and injects its text
                                        // directly; the inline keyboard
                                        // would only cover the game.
                                        LaunchDiagnostics.recordThrottled(
                                                "show_input_web_driven_" + r,
                                                "SHOW_INPUT suppressed: region=" + r + " is web-driven",
                                                10_000L);
                                        return;
                                    }
                                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.showInput(getApplicationContext(), r);
                                }
                                return;
                            }
                            if ("vn.antcontainer.action.HIDE_INPUT".equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess())
                                    return;
                                int r = intent.getIntExtra("extra_region", -1);
                                if (r <= 0) {
                                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow top =
                                            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.getTopActiveWindow();
                                    if (top != null) {
                                        r = top.getRegionId();
                                    }
                                }
                                if (r > 0) {
                                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.hideInput(r);
                                }
                                return;
                            }
                            if (GuestAutoAgent.ACTION_AUTO_TARGET_CHANGED.equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess())
                                    return;
                                int region = intent.getIntExtra(GuestAutoAgent.EXTRA_REGION, -1);
                                String socketName = intent.getStringExtra(GuestAutoAgent.EXTRA_SOCKET_NAME);
                                String autoToken = intent.getStringExtra(GuestAutoAgent.EXTRA_TOKEN);
                                GuestAutoRouter.onTargetChanged(region, socketName, autoToken);
                                return;
                            }
                            if (vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.ACTION_TOUCH_TARGET_CHANGED
                                    .equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess())
                                    return;
                                int region = intent.getIntExtra(
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.EXTRA_REGION, -1);
                                String socketName = intent.getStringExtra(
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.EXTRA_SOCKET_NAME);
                                String previousSocket =
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                                .onTouchTargetChanged(region, socketName);
                                int prevPid = vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                        .pidFromTargetSocketName(previousSocket);
                                int newPid = vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                        .pidFromTargetSocketName(socketName);
                                if (region > 0 && prevPid > 0 && newPid > 0 && prevPid != newPid) {
                                    RegionSessionCoordinator.onGuestProcessReplaced(region);
                                }
                                return;
                            }
                            if (ACTION_DUMP_GOOGLE_STALL.equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess()
                                        && top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                                                getPackageName(),
                                                top.niunaijun.blackbox.app.BActivityThread.getAppPackageName())) {
                                    dumpGoogleStallThreadsAsync("broadcast");
                                }
                                return;
                            }
                            if (RegionMemoryOptimizer.ACTION_REGION_MEMORY_POLICY.equals(intent.getAction())) {
                                int targetRegion = intent.getIntExtra(RegionMemoryOptimizer.EXTRA_REGION, -1);
                                int fpsLimit = intent.getIntExtra(RegionMemoryOptimizer.EXTRA_FPS_LIMIT, -1);
                                int trimLevel = intent.getIntExtra(RegionMemoryOptimizer.EXTRA_TRIM_LEVEL, 0);
                                int gmsParkAction = intent.getIntExtra(RegionMemoryOptimizer.EXTRA_GMS_PARK_ACTION, 0);
                                RegionMemoryOptimizer.applyPolicyInGuestProcess(
                                        targetRegion, fpsLimit, trimLevel, gmsParkAction);
                                return;
                            }
                            if (RegionMemoryOptimizer.ACTION_REGION_GOOGLE_UI_STATE.equals(intent.getAction())) {
                                if (!BlackBoxCore.get().isMainProcess()) return;
                                int region = intent.getIntExtra(RegionMemoryOptimizer.EXTRA_REGION, -1);
                                boolean active = intent.getBooleanExtra(RegionMemoryOptimizer.EXTRA_GOOGLE_UI_ACTIVE, false);
                                boolean gameResumed = intent.getBooleanExtra(RegionMemoryOptimizer.EXTRA_GAME_RESUMED, false);
                                RegionMemoryOptimizer.onGoogleUiStateChanged(context, region, active, gameResumed);
                                return;
                            }
                            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())
                                    || Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                                if (BlackBoxCore.get().isMainProcess()) {
                                    RegionMemoryOptimizer.onScreenInteractiveChanged(
                                            context, Intent.ACTION_SCREEN_ON.equals(intent.getAction()));
                                }
                                return;
                            }
                            if (!"vn.antcontainer.action.MINIMIZE_REGION".equals(intent.getAction()))
                                return;
                            int targetRegion = intent.getIntExtra("extra_region", -1);
                            int targetTaskId = intent.getIntExtra("extra_task_id", -1);
                            minimizeCurrentGameActivity(targetRegion, targetTaskId);
                        }
                    };
                    android.content.IntentFilter filter = new android.content.IntentFilter(
                            "vn.antcontainer.action.MINIMIZE_REGION");
                    filter.addAction(FloatingBubbleManager.ACTION_REGION_TITLE);
                    filter.addAction("vn.antcontainer.action.TOGGLE_REGION_AUTOCLICK");
                    filter.addAction("vn.antcontainer.action.SWITCH_WINDOW_MODE");
                    filter.addAction("vn.antcontainer.action.START_VIRTUAL_DISPLAY_ACTIVITY");
                    filter.addAction("vn.antcontainer.action.SHOW_INPUT");
                    filter.addAction("vn.antcontainer.action.HIDE_INPUT");
                    filter.addAction(
                            vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.ACTION_TOUCH_TARGET_CHANGED);
                    filter.addAction(GuestAutoAgent.ACTION_AUTO_TARGET_CHANGED);
                    filter.addAction(ACTION_DUMP_GOOGLE_STALL);
                    filter.addAction(RegionMemoryOptimizer.ACTION_REGION_MEMORY_POLICY);
                    filter.addAction(RegionMemoryOptimizer.ACTION_REGION_GOOGLE_UI_STATE);
                    if (BlackBoxCore.get().isMainProcess()) {
                        filter.addAction(Intent.ACTION_SCREEN_OFF);
                        filter.addAction(Intent.ACTION_SCREEN_ON);
                    }
                    registerInternalBroadcastReceiver(minimizeReceiver, filter);
                } catch (Throwable err) {
                    LaunchDiagnostics
                            .record("Minimize receiver registration failed: " + err.getClass().getSimpleName());
                }

                BlackBoxCore.get()
                        .addAppLifecycleCallback(new top.niunaijun.blackbox.app.configuration.AppLifecycleCallback() {
                            @Override
                            public void onCompatibilityWarning(String message) {
                                LaunchDiagnostics.record(message);
                            }

                            @Override
                            public void beforeCreateApplication(String pkg, String process, Context context, int user) {
                                LaunchDiagnostics.record("Before game Application: " + pkg + "; process=" + process
                                        + "; region=" + user);
                                top.niunaijun.blackbox.utils.compat.RegionGameIdentity.prepare(context, pkg, user);
                            }

                            @Override
                            public void beforeApplicationOnCreate(String pkg, String process, Application app,
                                    int user) {
                                LaunchDiagnostics.record("Before Application.onCreate: " + app.getClass().getName());
                                GameLoginIsolation.prepare(pkg, process, app, user);
                                if ("com.google.android.gms".equals(pkg)) {
                                    try {
                                        LaunchDiagnostics
                                                .record("GMS AndroidKeyStore: " + PlatformKeyStoreRepair.repair(
                                                        android.os.Build.VERSION.SDK_INT, BlackBoxCore.getHostPkg(),
                                                        pkg));
                                    } catch (Exception error) {
                                        LaunchDiagnostics.record("GMS AndroidKeyStore repair unavailable: "
                                                + top.niunaijun.blackbox.utils.compat.SafeFailureTrace.format(error));
                                    }
                                    try {
                                        android.content.pm.PackageManager pm = app.getPackageManager();
                                        android.content.pm.PackageInfo info = pm.getPackageInfo(pkg,
                                                android.content.pm.PackageManager.GET_SIGNATURES);
                                        android.content.pm.ApplicationInfo direct = pm.getApplicationInfo(pkg, 0);
                                        LaunchDiagnostics.record("GMS package context: packageMatches="
                                                + pkg.equals(info.packageName) + "; uidMatches="
                                                + (info.applicationInfo != null
                                                        && info.applicationInfo.uid == direct.uid)
                                                + "; dataDirMatches=" + (info.applicationInfo != null
                                                        && java.util.Objects.equals(info.applicationInfo.dataDir,
                                                                direct.dataDir))
                                                + "; signaturesPresent="
                                                + (info.signatures != null && info.signatures.length > 0));
                                    } catch (Exception error) {
                                        LaunchDiagnostics.record("GMS package context query failed: "
                                                + error.getClass().getSimpleName());
                                    }
                                }
                            }

                            @Override
                            public void afterApplicationOnCreate(String pkg, String process, Application app,
                                    int user) {
                                LaunchDiagnostics.record("Application.onCreate completed: " + pkg);
                                if (SharedGameStartup.isSupportedPackage(pkg)
                                        && !BlackBoxCore.get().isMainProcess()) {
                                    try {
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                                .startServerForApplication(user, pkg.equals(process),
                                                        app.getApplicationContext());
                                    } catch (Throwable err) {
                                        LaunchDiagnostics.record("VDTouchBridge application server"
                                                + " start failed: " + err.getClass().getSimpleName());
                                    }
                                    // MVP Ant Auto (Option D): guest agent chay TRONG process
                                    // game — chi process game chinh (pkg == process), khong
                                    // phai :pushservice / GMS. Xem GuestAutoAgent.kt.
                                    if (pkg.equals(process)) {
                                        try {
                                            GuestAutoAgent.start(user, pkg, process,
                                                    app.getApplicationContext());
                                        } catch (Throwable err) {
                                            LaunchDiagnostics.record("GuestAutoAgent start failed: "
                                                    + err.getClass().getSimpleName());
                                        }
                                    }
                                }
                            }

                            @Override
                            public void onActivityCreated(android.app.Activity activity, android.os.Bundle state) {
                                LaunchDiagnostics.record("Game Activity created: " + activity.getClass().getName());
                                if (isGameActivity(activity)) {
                                    gameActivities.track(activity, activity.getTaskId());
                                    sCurrentGameActivityRef = new java.lang.ref.WeakReference<>(activity);
                                    int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
                                    if (isVirtualDisplayActivity(activity)) {
                                        clearVirtualDisplaySecureFlag(activity);
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                                .activateTarget(activity, userId, true);
                                        applyVirtualDisplayWindowSettings(activity);
                                    }
                                    FloatingBubbleManager.notifyRegister(activity.getApplicationContext(), userId,
                                            activity.getTaskId(), activity.getPackageName(), "Vùng " + userId);
                                } else if (!BlackBoxCore.get().isMainProcess() && isVirtualDisplayActivity(activity)) {
                                    clearVirtualDisplaySecureFlag(activity);
                                    vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.activateTarget(
                                            activity,
                                            top.niunaijun.blackbox.app.BActivityThread.getUserId(),
                                            false);
                                }
                                if ("com.google.android.gms.auth.api.signin.ui.SignInActivity"
                                        .equals(activity.getClass().getName())) {
                                    LaunchDiagnostics.record(
                                            "Google SignIn Activity caller: package=" + activity.getCallingPackage());
                                }
                                if (!BlackBoxCore.get().isMainProcess() && isGoogleOrLoginActivity(activity)) {
                                    top.niunaijun.blackbox.fake.delegate.ServiceConnectionDelegate
                                            .setGoogleServicesParked(false);
                                    RegionMemoryOptimizer.notifyGoogleUiFromGuest(
                                            activity.getApplicationContext(),
                                            top.niunaijun.blackbox.app.BActivityThread.getUserId(),
                                            true,
                                            false);
                                }
                            }

                            @Override
                            public void onActivityResumed(android.app.Activity activity) {
                                if (!activity.getClass().getName().contains("RegionFullscreenActivity")) {
                                    LaunchDiagnostics.record("Game Activity resumed: " + activity.getClass().getName());
                                }
                                if (isGameActivity(activity)) {
                                    gameActivities.track(activity, activity.getTaskId());
                                    sCurrentGameActivityRef = new java.lang.ref.WeakReference<>(activity);
                                    int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
                                    boolean vdAct = isVirtualDisplayActivity(activity);
                                    if (vdAct) {
                                        clearVirtualDisplaySecureFlag(activity);
                                        vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                                .activateTarget(activity, userId, true);
                                        applyVirtualDisplayWindowSettings(activity);
                                    }
                                    PostLoginDiagnostics.onActivityCreatedOrResumed(activity, true, vdAct);
                                    RegionMemoryOptimizer.notifyGoogleUiFromGuest(
                                            activity.getApplicationContext(), userId, false, true);
                                    FloatingBubbleManager.notifyRestore(activity.getApplicationContext(), userId,
                                            activity.getTaskId(), activity.getPackageName(), "Vùng " + userId);
                                } else if (!BlackBoxCore.get().isMainProcess() && isVirtualDisplayActivity(activity)) {
                                    int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
                                    clearVirtualDisplaySecureFlag(activity);
                                    vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
                                            .activateTarget(activity, userId, false);
                                    PostLoginDiagnostics.onActivityCreatedOrResumed(activity, false, true);
                                }
                                if ("com.google.android.gms.auth.uiflows.addaccount.ErrorActivity"
                                        .equals(activity.getClass().getName())) {
                                    LaunchDiagnostics.captureGoogleUiTrace(getApplicationContext());
                                }
                                if ("com.google.android.gms.auth.uiflows.addaccount.PreAddAccountActivity"
                                        .equals(activity.getClass().getName())) {
                                    schedulePreAddAccountStallWatchdog(activity);
                                }
                            }

                            @Override
                            public void onActivityPaused(android.app.Activity activity) {
                                PostLoginDiagnostics.onActivityPausedOrDestroyed(activity, isGameActivity(activity));
                                if ("com.google.android.gms.auth.uiflows.addaccount.PreAddAccountActivity"
                                        .equals(activity.getClass().getName())) {
                                    cancelPreAddAccountStallWatchdog();
                                }
                            }

                            @Override
                            public void onActivityDestroyed(android.app.Activity activity) {
                                PostLoginDiagnostics.onActivityPausedOrDestroyed(activity, isGameActivity(activity));
                                if ("com.google.android.gms.auth.uiflows.addaccount.PreAddAccountActivity"
                                        .equals(activity.getClass().getName())) {
                                    cancelPreAddAccountStallWatchdog();
                                }
                                WindowAutoClicker.onDestroy(activity);
                                if (isGameActivity(activity)) {
                                    if (getCurrentGameActivity() == activity) {
                                        sCurrentGameActivityRef = new java.lang.ref.WeakReference<>(null);
                                    }
                                    if (gameActivities.destroyed(activity, activity.getTaskId(),
                                            activity.isFinishing())) {
                                        int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
                                        FloatingBubbleManager.notifyUnregister(activity.getApplicationContext(), userId,
                                                activity.getTaskId());
                                    }
                                }
                                if (activity.isFinishing() && (activity.getClass().getName()
                                        .toLowerCase(java.util.Locale.ROOT).contains("google")
                                        || activity.getPackageName().startsWith("com.google."))) {
                                    LaunchDiagnostics.recordGoogleResult(activity);
                                } else if (PostLoginDiagnostics.isLoginFlowActivity(activity.getClass().getName())) {
                                    LaunchDiagnostics.record("Login flow Activity destroyed: class="
                                            + activity.getClass().getName()
                                            + "; finishing=" + activity.isFinishing());
                                }
                                if (!BlackBoxCore.get().isMainProcess() && isGoogleOrLoginActivity(activity)) {
                                    RegionMemoryOptimizer.notifyGoogleUiFromGuest(
                                            activity.getApplicationContext(),
                                            top.niunaijun.blackbox.app.BActivityThread.getUserId(),
                                            false,
                                            false);
                                }
                            }
                        });
                if (BlackBoxCore.get().isMainProcess()) {
                    LocalAdbClient.getInstance().addListener((state, msg) -> {
                        if (state == LocalAdbClient.STATE_CONNECTED) {
                            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.restoreAdbFullscreenIfStale();
                        }
                    });
                }
                Thread.UncaughtExceptionHandler handler = (thread, error) -> {
                    LaunchDiagnostics.failure("Fatal exception in " + thread.getName(), error);
                    if (BlackBoxCore.get().isMainProcess()) {
                        vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.restoreAdbFullscreenIfStale();
                    }
                    // Returning from a main-thread uncaught exception leaves a dead UI thread.
                    // Preserve Android's fatal-exception handling instead of pretending to recover.
                    if (platformHandler != null)
                        platformHandler.uncaughtException(thread, error);
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                };
                BlackBoxCore.get().setExceptionHandler(handler);
                Thread.setDefaultUncaughtExceptionHandler(handler);
                LaunchDiagnostics.record("Engine ready");
            } catch (Throwable error) {
                startupError = error.toString();
                LaunchDiagnostics.failure("Engine startup failed", error);
                Log.e("AntContainer", "Engine startup failed", error);
            }
        }
    }

    private static boolean isVirtualDisplayActivity(Activity activity) {
        if (activity == null)
            return false;
        try {
            android.content.Intent intent = activity.getIntent();
            if (intent != null && intent.getBooleanExtra("extra_virtual_display", false)) {
                return true;
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_detect_intent",
                    "VD intent check failed: " + t.getClass().getSimpleName(),
                    10_000L);
        }
        try {
            int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
            if (vn.antcontainer.virtualdisplay.VirtualDisplayManager.hasSession(userId)
                    || vn.antcontainer.virtualdisplay.VirtualDisplayManager.hasActiveMarker(userId)
                    || vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(userId)) {
                return true;
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_detect_session",
                    "VD session marker check failed: " + t.getClass().getSimpleName(),
                    10_000L);
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.view.Display display = activity.getDisplay();
                if (display != null && display.getDisplayId() != android.view.Display.DEFAULT_DISPLAY) {
                    return true;
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_detect_display",
                    "VD display check failed: " + t.getClass().getSimpleName(),
                    10_000L);
        }
        return false;
    }

    private void schedulePreAddAccountStallWatchdog(Activity activity) {
        cancelPreAddAccountStallWatchdog();
        final java.lang.ref.WeakReference<Activity> ref = new java.lang.ref.WeakReference<>(activity);
        sPreAddAccountStallRunnable = () -> {
            Activity current = ref.get();
            if (current == null || current.isFinishing() || current.isDestroyed()) {
                return;
            }
            dumpGoogleStallThreadsAsync("PreAddAccountActivity-8s");
            try {
                Intent broadcast = new Intent(ACTION_DUMP_GOOGLE_STALL);
                broadcast.setPackage(getPackageName());
                sendBroadcast(broadcast);
            } catch (Throwable err) {
                LaunchDiagnostics.record("Google stall broadcast skipped: " + err.getClass().getSimpleName());
            }
        };
        sGoogleStallHandler.postDelayed(sPreAddAccountStallRunnable, PRE_ADD_ACCOUNT_STALL_WATCHDOG_MS);
    }

    private static void cancelPreAddAccountStallWatchdog() {
        Runnable pending = sPreAddAccountStallRunnable;
        if (pending != null) {
            sGoogleStallHandler.removeCallbacks(pending);
            sPreAddAccountStallRunnable = null;
        }
    }

    private static void dumpGoogleStallThreadsAsync(String trigger) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastGoogleStallDumpMs < 4_000L) {
            return;
        }
        sLastGoogleStallDumpMs = now;
        LaunchDiagnostics.runBackground("google-stall-dump", () -> {
            try {
                String proc = top.niunaijun.blackbox.app.BActivityThread.getAppProcessName();
                String snapshot = GoogleStallSnapshot.format(Thread.getAllStackTraces());
                LaunchDiagnostics.record("Google stall snapshot (" + trigger + "; process=" + proc + "):\n" + snapshot);
            } catch (Throwable err) {
                LaunchDiagnostics.record("Google stall snapshot failed: " + err.getClass().getSimpleName());
            }
        });
    }

    private static void clearVirtualDisplaySecureFlag(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            android.view.Window window = activity.getWindow();
            if (window != null) {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyVirtualDisplayWindowSettings(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed())
            return;
        try {
            android.view.Window window = activity.getWindow();
            if (window == null)
                return;
            window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            android.view.WindowManager.LayoutParams lp = window.getAttributes();
            if (lp != null) {
                lp.width = android.view.WindowManager.LayoutParams.MATCH_PARENT;
                lp.height = android.view.WindowManager.LayoutParams.MATCH_PARENT;
                lp.x = 0;
                lp.y = 0;
                lp.gravity = android.view.Gravity.FILL;
                window.setAttributes(lp);
            }
            View d = window.peekDecorView();
            final View decor = d != null ? d : window.getDecorView();
            if (decor != null) {
                decor.setPadding(0, 0, 0, 0);
                decor.setBackgroundColor(android.graphics.Color.BLACK);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.setDecorFitsSystemWindows(false);
                    android.view.WindowInsetsController controller = window.getInsetsController();
                    if (controller != null) {
                        controller.hide(android.view.WindowInsets.Type.statusBars()
                                | android.view.WindowInsets.Type.navigationBars());
                        controller.setSystemBarsBehavior(
                                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    }
                } else {
                    decor.setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_window_settings",
                    "VD window settings failed: " + t.getMessage(),
                    10_000L);
        }
    }

    // Internal broadcast receiver guarded by signature-level .permission.INTERNAL on API < 33.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerInternalBroadcastReceiver(
            android.content.BroadcastReceiver receiver, android.content.IntentFilter filter) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter, getPackageName() + ".permission.INTERNAL", null);
        }
    }

    static String buildVirtualDisplayTrampolineCommand(
            String packageName, int displayId, String token, boolean includeWindowingMode) {
        // 0x10800000 = FLAG_ACTIVITY_NEW_TASK (0x10000000) | FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS (0x00800000)
        // Phải dùng tên class đầy đủ (vn.antcontainer.VdLaunchTrampolineActivity) thay vì
        // /.VdLaunchTrampolineActivity vì applicationId (vn.antcontainer.experimental)
        // khác namespace (vn.antcontainer).
        // Đích phải là VdLaunchTrampolineActivity (standard launchMode), KHÔNG phải
        // MainActivity: MainActivity là singleTask nên trên Android 10 lệnh
        // "am start --display N" kéo task sẵn có ở display 0 lên thay vì tạo instance
        // trên màn ảo, khiến bước mở shadow bị từ chối quyền và game không mở được.
        StringBuilder cmd = new StringBuilder("am start -n '")
                .append(packageName)
                .append('/')
                .append(VdLaunchTrampolineActivity.class.getName())
                .append("' --display ")
                .append(displayId);
        if (includeWindowingMode) {
            cmd.append(" --windowingMode 1");
        }
        cmd.append(" -f 0x10800000 --es ")
                .append(EXTRA_VD_LAUNCH_TOKEN)
                .append(" '")
                .append(token)
                .append('\'');
        return cmd.toString();
    }

    static boolean isAdbStartError(String output) {
        if (output == null || output.trim().isEmpty()) {
            return false;
        }
        String lower = output.toLowerCase(Locale.US);
        return lower.contains("error:")
                || lower.contains("exception")
                || lower.contains("permission denial")
                || lower.contains("not exported")
                || lower.contains("unknown option")
                || lower.contains("does not exist")
                || lower.contains("unable to resolve")
                || lower.contains("bad component");
    }

    static boolean isWindowingModeOptionError(String output) {
        if (output == null || output.isEmpty()) {
            return false;
        }
        String lower = output.toLowerCase(Locale.US);
        return lower.contains("windowingmode")
                && (lower.contains("unknown option") || lower.contains("illegalargument"));
    }

    static String registerPendingVirtualDisplayLaunch(PendingVirtualDisplayLaunch entry, long nowMs) {
        pruneExpiredPendingVdLaunches(nowMs);
        String token = UUID.randomUUID().toString();
        sPendingVdLaunches.put(token, entry);
        return token;
    }

    static PendingVirtualDisplayLaunch consumePendingVirtualDisplayLaunch(String token, long nowMs) {
        pruneExpiredPendingVdLaunches(nowMs);
        if (token == null || token.trim().isEmpty()) {
            return null;
        }
        PendingVirtualDisplayLaunch entry = sPendingVdLaunches.remove(token);
        if (entry == null) {
            return null;
        }
        if ((nowMs - entry.createdAtMs) > PENDING_VD_LAUNCH_TTL_MS) {
            return null;
        }
        return entry;
    }

    static void clearPendingVirtualDisplayLaunchesForTest() {
        sPendingVdLaunches.clear();
    }

    private static void pruneExpiredPendingVdLaunches(long nowMs) {
        Iterator<Map.Entry<String, PendingVirtualDisplayLaunch>> it = sPendingVdLaunches.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PendingVirtualDisplayLaunch> item = it.next();
            PendingVirtualDisplayLaunch value = item.getValue();
            if (value == null || (nowMs - value.createdAtMs) > PENDING_VD_LAUNCH_TTL_MS) {
                it.remove();
            }
        }
    }

    /**
     * Được {@link VdLaunchTrampolineActivity} gọi khi mở lên bằng ADB trampoline
     * trên màn ảo (MainActivity vẫn giữ đường xử lý token cũ làm dự phòng).
     * Chạy cùng UID nên mở được {@code ProxyActivity$P*} dù {@code android:exported="false"} trên Android 14 release.
     */
    static boolean dispatchPendingVirtualDisplayLaunch(Activity hostActivity, String token) {
        PendingVirtualDisplayLaunch entry = consumePendingVirtualDisplayLaunch(token, System.currentTimeMillis());
        if (entry == null || hostActivity == null) {
            return false;
        }
        entry.claimed = true;
        int hostDisplayId = getActivityDisplayId(hostActivity);
        LaunchDiagnostics.record("VD trampoline launching shadow: display=" + entry.displayId
                + "; hostDisplay=" + hostDisplayId + "; vpid=" + entry.vpid + "; user=" + entry.userId);
        boolean ok = launchValidatedShadowOnDisplay(
                hostActivity, entry.shadow, entry.windowOptions, entry.displayId, hostDisplayId);
        entry.launched = ok;
        entry.dispatched.countDown();
        return ok;
    }

    private void launchVirtualDisplayViaAdbTrampoline(
            Context context,
            Intent shadow,
            Bundle windowOptions,
            int displayId,
            int vpid,
            int userId) {
        long now = System.currentTimeMillis();
        PendingVirtualDisplayLaunch entry =
                new PendingVirtualDisplayLaunch(shadow, windowOptions, displayId, vpid, userId, now);
        String token = registerPendingVirtualDisplayLaunch(entry, now);
        Context appCtx = context.getApplicationContext();

        LaunchDiagnostics.runBackground("vd-adb-trampoline-d" + displayId, () -> {
            String adbCmd = buildVirtualDisplayTrampolineCommand(getPackageName(), displayId, token, true);
            LaunchDiagnostics.record("ADB VD trampoline dispatched: " + adbCmd);
            String adbOut = LocalAdbClient.getInstance().executeShellForOutput(adbCmd, 4000L);
            if (!entry.launched && !entry.claimed && isWindowingModeOptionError(adbOut)) {
                String retryCmd = buildVirtualDisplayTrampolineCommand(getPackageName(), displayId, token, false);
                LaunchDiagnostics.record("ADB VD trampoline retry without windowingMode: " + retryCmd);
                adbOut = LocalAdbClient.getInstance().executeShellForOutput(retryCmd, 4000L);
            }
            LaunchDiagnostics.record("ADB VD trampoline result: " + (adbOut.isEmpty() ? "<empty>" : adbOut));

            if (!entry.launched && !isAdbStartError(adbOut)) {
                try {
                    entry.dispatched.await(1500L, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            if (!entry.launched && entry.claimed) {
                // The trampoline consumed the token but its
                // startActivity is still in flight (a loaded low-end
                // device can block for seconds). Wait for the outcome
                // instead of launching the same shadow a second time;
                // fall back only if the claimed launch actually failed.
                try {
                    entry.dispatched.await(10_000L, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            if (!entry.launched) {
                sPendingVdLaunches.remove(token);
                LaunchDiagnostics.record("ADB VD trampoline did not complete (display=" + displayId
                        + "; claimed=" + entry.claimed
                        + "); falling back to direct same-UID launch");
                launchValidatedShadowActivity(appCtx, shadow, windowOptions, displayId);
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static int getActivityDisplayId(Activity activity) {
        if (activity == null) {
            return -1;
        }
        try {
            Display display = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display = activity.getDisplay();
            } else if (activity.getWindowManager() != null) {
                display = activity.getWindowManager().getDefaultDisplay();
            }
            return display != null ? display.getDisplayId() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    // Shadow intent component is verified to belong to this package and stripped of URI grants before launch.
    private void launchValidatedShadowActivity(
            Context context, Intent shadow, Bundle windowOptions, int displayId) {
        MainActivity mainAct = MainActivity.getCurrentActivity();
        if (mainAct != null && !mainAct.isFinishing() && !mainAct.isDestroyed()) {
            launchValidatedShadowOnDisplay(
                    mainAct, shadow, windowOptions, displayId, getActivityDisplayId(mainAct));
        } else {
            launchValidatedShadowOnDisplay(context, shadow, windowOptions, displayId, -1);
        }
    }

    // Shadow intent component is verified to belong to this package and stripped of URI grants before launch.
    @SuppressLint("UnsafeIntentLaunch")
    private static boolean launchValidatedShadowOnDisplay(
            Context launchCtx, Intent shadow, Bundle windowOptions, int displayId, int hostDisplayId) {
        shadow.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        if (displayId > 0) {
            try {
                ActivityOptions displayOptions = ActivityOptions.makeBasic();
                displayOptions.setLaunchDisplayId(displayId);
                launchCtx.startActivity(shadow, displayOptions.toBundle());
                LaunchDiagnostics.record("Host same-UID startActivity dispatched on display=" + displayId
                        + " (hostDisplay=" + hostDisplayId + ")");
                return true;
            } catch (Throwable t) {
                LaunchDiagnostics.record("Host startActivity with launchDisplayId=" + displayId
                        + " failed (" + describeThrowable(t) + ")");
                if (launchCtx instanceof Activity && hostDisplayId == displayId) {
                    try {
                        launchCtx.startActivity(shadow);
                        LaunchDiagnostics.record("Host startActivity inherited hostDisplay=" + hostDisplayId);
                        return true;
                    } catch (Throwable inheritErr) {
                        LaunchDiagnostics.record("Host startActivity inherit-display failed ("
                                + describeThrowable(inheritErr) + ")");
                    }
                }
            }
        }
        try {
            Bundle safeOptions = null;
            if (windowOptions != null) {
                safeOptions = new Bundle(windowOptions);
                safeOptions.remove("android.activity.launchDisplayId");
                safeOptions.remove("android:activity.launchDisplayId");
            }
            launchCtx.startActivity(shadow, safeOptions);
            LaunchDiagnostics.record(
                    "Host process standard startActivity dispatched (non-display fallback)");
            return true;
        } catch (Throwable t) {
            LaunchDiagnostics.record("Host process startActivity error (" + describeThrowable(t) + ")");
            Log.e("AntContainer", "Host startActivity failed", t);
            return false;
        }
    }

    static String describeThrowable(Throwable t) {
        if (t == null) {
            return "null";
        }
        Throwable root = t;
        int depth = 0;
        while (root.getCause() != null && root.getCause() != root && depth < 6) {
            root = root.getCause();
            depth++;
        }
        if (root != t) {
            return t.getClass().getSimpleName() + ": " + t.getMessage()
                    + " -> " + root.getClass().getSimpleName() + ": " + root.getMessage();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
