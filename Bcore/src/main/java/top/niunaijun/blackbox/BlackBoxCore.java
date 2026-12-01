package top.niunaijun.blackbox;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import black.android.app.BRActivityThread;
import black.android.os.BRUserHandle;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.LauncherActivity;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.NativeCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.DaemonService;
import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;

import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.frameworks.BActivityManager;
import top.niunaijun.blackbox.fake.frameworks.BJobManager;
import top.niunaijun.blackbox.fake.frameworks.BPackageManager;
import top.niunaijun.blackbox.fake.frameworks.BStorageManager;
import top.niunaijun.blackbox.fake.frameworks.BUserManager;

import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.BcoreExecutors;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.ShellUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SimpleCrashFix;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;

import top.niunaijun.blackbox.utils.provider.ProviderCall;
import top.niunaijun.blackbox.utils.StackTraceFilter;
import top.niunaijun.blackbox.utils.SocialMediaAppCrashPrevention;
import top.niunaijun.blackbox.utils.DexCrashPrevention;
import top.niunaijun.blackbox.utils.NativeCrashPrevention;
import top.niunaijun.blackbox.utils.CrashMonitor;
import top.niunaijun.blackbox.utils.StoragePermissionHelper;
import top.niunaijun.blackbox.utils.LogSender;

@SuppressLint({"StaticFieldLeak", "NewApi"})
@SuppressWarnings({"unchecked", "deprecation"})
public class BlackBoxCore extends ClientConfiguration {
    public static final String TAG = "BlackBoxCore";

    private static final BlackBoxCore sBlackBoxCore = new BlackBoxCore();
    private static Context sContext;

    static {
        try {
            StackTraceFilter.install();
            Slog.d(TAG, "Stack trace filter installed at class loading time");

            CrashMonitor.initialize();
            Slog.d(TAG, "Comprehensive crash monitoring initialized at class loading time");
        } catch (Exception e) {
            Slog.w(TAG, "Failed to install stack trace filter or crash monitor at class loading: " + e.getMessage());
        }
    }
    private ProcessType mProcessType;
    private final Map<String, IBinder> mServices = new HashMap<>();
    private Thread.UncaughtExceptionHandler mExceptionHandler;
    private ClientConfiguration mClientConfiguration;
    private final List<AppLifecycleCallback> mAppLifecycleCallbacks = new ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final int mHostUid = Process.myUid();
    private final int mHostUserId = BRUserHandle.get().myUserId();

    private boolean mServicesInitialized = false;
    private long mLastServiceInitAttempt = 0;
    private static final long SERVICE_INIT_TIMEOUT_MS = 10000;

    private final List<Runnable> mServiceAvailableCallbacks = new ArrayList<>();
    private final Object mServiceCallbackLock = new Object();

    private int mCurrentAppUid = -1;
    private String mCurrentAppPackage = null;
    private boolean mIsSandboxedEnvironment = false;

    public static BlackBoxCore get() {
        return sBlackBoxCore;
    }

    public Handler getHandler() {
        return mHandler;
    }

    public static PackageManager getPackageManager() {
        return sContext.getPackageManager();
    }

    public static String getHostPkg() {
        return get().getHostPackageName();
    }

    public static int getHostUid() {
        return get().mHostUid;
    }

    public static int getHostUserId() {
        return get().mHostUserId;
    }

    public static Context getContext() {
        return sContext;
    }

    public Thread.UncaughtExceptionHandler getExceptionHandler() {
        return mExceptionHandler;
    }

    public void setExceptionHandler(Thread.UncaughtExceptionHandler exceptionHandler) {
        mExceptionHandler = exceptionHandler;
    }

    public void setCurrentAppUid(int uid, String packageName) {
        mCurrentAppUid = uid;
        mCurrentAppPackage = packageName;

        if (uid != mHostUid && uid > Process.FIRST_APPLICATION_UID && uid < Process.LAST_APPLICATION_UID) {
            mIsSandboxedEnvironment = true;
            Slog.d("BlackBoxCore", "Detected sandboxed environment for " + packageName + " with UID: " + uid);
        }
    }

    public int getCurrentAppUid() {
        return mCurrentAppUid > 0 ? mCurrentAppUid : mHostUid;
    }

    public String getCurrentAppPackage() {
        return mCurrentAppPackage != null ? mCurrentAppPackage : getHostPackageName();
    }

    public boolean isSandboxedEnvironment() {
        return mIsSandboxedEnvironment;
    }

    public int resolveUidForOperation(int originalUid, String operation) {
        try {

            if (originalUid > 0 && originalUid < Process.FIRST_APPLICATION_UID) {
                return originalUid;
            }

            if (originalUid > Process.LAST_APPLICATION_UID) {
                return originalUid;
            }

            if (mIsSandboxedEnvironment && mCurrentAppUid > 0) {
                Slog.d("BlackBoxCore", "Resolving UID for " + operation + ": " + originalUid + " -> " + mCurrentAppUid);
                return mCurrentAppUid;
            }

            return originalUid;
        } catch (Exception e) {
            Slog.e("BlackBoxCore", "Error resolving UID for " + operation + ": " + e.getMessage());
            return originalUid;
        }
    }

    public boolean areServicesAvailable() {
        if (mServicesInitialized) {
            return true;
        }

        try {

            if (isMainProcess() && !isBlackProcessRunning()) {
                Slog.w(TAG, "Black process not running, starting it and using fallback services...");
                startBlackProcess();

                String[] serviceNames = {
                    ServiceManager.ACTIVITY_MANAGER,
                    ServiceManager.PACKAGE_MANAGER,
                    ServiceManager.STORAGE_MANAGER,
                    ServiceManager.USER_MANAGER,
                    ServiceManager.JOB_MANAGER,

                    ServiceManager.ACCOUNT_MANAGER,
                    ServiceManager.LOCATION_MANAGER,
                    ServiceManager.NOTIFICATION_MANAGER
                };

                for (String serviceName : serviceNames) {
                    try {
                        IBinder service = createFallbackService(serviceName);
                        if (service != null) {
                            mServices.put(serviceName, service);
                        }
                    } catch (Exception e) {
                        Slog.w(TAG, "Failed to create fallback service: " + serviceName, e);
                    }
                }

                mServicesInitialized = true;
                Slog.d(TAG, "Services initialized with fallbacks");

                notifyServiceAvailableCallbacks();
                return true;
            }

            String[] serviceNames = {
                ServiceManager.ACTIVITY_MANAGER,
                ServiceManager.PACKAGE_MANAGER,
                ServiceManager.STORAGE_MANAGER,
                ServiceManager.USER_MANAGER,
                ServiceManager.JOB_MANAGER,

                ServiceManager.ACCOUNT_MANAGER,
                ServiceManager.LOCATION_MANAGER,
                ServiceManager.NOTIFICATION_MANAGER
            };

            for (String serviceName : serviceNames) {
                try {
                    getServiceInternal(serviceName);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to initialize service: " + serviceName + ", trying fallback", e);

                    IBinder fallbackService = createFallbackService(serviceName);
                    if (fallbackService != null) {
                        mServices.put(serviceName, fallbackService);
                    }
                }
            }

            Slog.d(TAG, "Services initialized successfully");
            mServicesInitialized = true;

            notifyServiceAvailableCallbacks();
        } catch (Exception e) {
            Slog.e(TAG, "Failed to initialize services, using fallbacks: " + e.getMessage());

            try {
                String[] serviceNames = {
                    ServiceManager.ACTIVITY_MANAGER,
                    ServiceManager.PACKAGE_MANAGER,
                    ServiceManager.STORAGE_MANAGER,
                    ServiceManager.USER_MANAGER,
                    ServiceManager.JOB_MANAGER,

                    ServiceManager.ACCOUNT_MANAGER,
                    ServiceManager.LOCATION_MANAGER,
                    ServiceManager.NOTIFICATION_MANAGER
                };

                for (String serviceName : serviceNames) {
                    try {
                        IBinder service = createFallbackService(serviceName);
                        if (service != null) {
                            mServices.put(serviceName, service);
                        }
                    } catch (Exception fallbackEx) {
                        Slog.w(TAG, "Failed to create fallback service: " + serviceName, fallbackEx);
                    }
                }

                mServicesInitialized = true;
                Slog.d(TAG, "Services initialized with fallbacks after error");

                notifyServiceAvailableCallbacks();
                return true;
            } catch (Exception fallbackEx) {
                Slog.e(TAG, "Failed to create fallback services", fallbackEx);
                mServicesInitialized = false;
                return false;
            }
        }
        return true;
    }

    public IBinder getService(String name) {
        if (!areServicesAvailable()) {
            Slog.w(TAG, "Services not available, skipping service request: " + name);
            return null;
        }

        return getServiceInternal(name);
    }

    private IBinder getServiceInternal(String name) {
        IBinder binder = mServices.get(name);
        if (binder != null && binder.isBinderAlive()) {
            return binder;
        }

        if (isMainProcess() && !isBlackProcessRunning()) {
            Slog.w(TAG, "Main process trying to access service " + name + " but black process not running, starting it...");
            startBlackProcess();

            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        long startTime = System.currentTimeMillis();
        long timeout = 3000;

        try {
            Bundle bundle = new Bundle();
            bundle.putString("_B_|_server_name_", name);

            Bundle vm = null;
            try {
                vm = ProviderCall.callSafely(ProxyManifest.getBindProvider(), "VM", null, bundle);
            } catch (Exception e) {

                if (System.currentTimeMillis() - startTime > timeout) {
                    Slog.w(TAG, "Provider call timeout for service: " + name + ", using fallback");
                    return createFallbackService(name);
                }
                throw e;
            }

            if (vm == null) {
                Slog.w(TAG, "Provider call returned null for service: " + name);

                return createFallbackService(name);
            }

            binder = BundleCompat.getBinder(vm, "_B_|_server_");
            Slog.d(TAG, "getService: " + name + ", " + binder);
            if (binder != null) {
                mServices.put(name, binder);
            } else {
                Slog.w(TAG, "Failed to get binder for service: " + name);

                return createFallbackService(name);
            }
            return binder;
        } catch (Exception e) {
            Slog.e(TAG, "Error getting service: " + name + ", creating fallback: " + e.getMessage());
            return createFallbackService(name);
        }
    }

    private IBinder createFallbackService(String name) {
        try {

            Slog.w(TAG, "No fallback available for service: " + name + " (avoiding circular dependency)");
            return null;
        } catch (Exception e) {
            Slog.e(TAG, "Error creating fallback service for " + name, e);
            return null;
        }
    }

    private boolean isBlackProcessRunning() {
        return DaemonProcessController.isBlackProcessRunning(getContext());
    }

    private void startBlackProcess() {
        DaemonProcessController.startBlackProcess(getContext(), isMainProcess());
    }

    public void ensureBlackProcessInitialized() {
        DaemonProcessController.ensureBlackProcessInitialized(getContext(), isMainProcess());
    }

    public void doAttachBaseContext(Context context,
                                   ClientConfiguration clientConfiguration) {
        try {

            setEssentialProperties(context, clientConfiguration);

            try {
                Class<?> windowManagerClass = Class.forName("android.view.WindowManager");
                Field ignoreLeaksField = windowManagerClass.getDeclaredField("mIgnoreWindowLeaks");
                ignoreLeaksField.setAccessible(true);

            } catch (Exception e) {
                Slog.w(TAG, "Could not access WindowManager leak field: " + e.getMessage());
            }

        } catch (Exception e) {
            Slog.w(TAG, "Failed to set essential properties: " + e.getMessage());
        }

        sContext = context;
        mClientConfiguration = clientConfiguration;

        installSystemHooks();

        initNotificationManager();

        String processName = getProcessName(getContext());
        if (processName.equals(BlackBoxCore.getHostPkg())) {
            mProcessType = ProcessType.Main;
            BlackBoxLogReporter.startLogcat(getContext());
        } else if (processName.endsWith(getContext().getString(R.string.black_box_service_name))) {
            mProcessType = ProcessType.Server;
        } else {
            mProcessType = ProcessType.BAppClient;
        }
        if (BlackBoxCore.get().isBlackProcess()) {
            BEnvironment.load();
            if (processName.endsWith("p0")) {

            }
            // Phase 2: install Play Integrity token bridge for virtualised WhatsApp
            try {
                String virtualPkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
                if (virtualPkg != null) {
                    top.niunaijun.blackbox.hooks.IntegrityProxy.install(
                        context.getClassLoader(), virtualPkg);
                }
            } catch (Throwable error) {
                Slog.d(TAG, "IntegrityProxy install skipped: " + error.getMessage());
            }
        }
        if (isServerProcess() && clientConfiguration.isEnableDaemonService()) {
            DaemonProcessController.startServerDaemonProcess(getContext(), isServerProcess());
        }

        initVpnService();

        HookManager.get().init();
    }

    public void doCreate() {

        installSystemHooks();

        long startTime = System.currentTimeMillis();
        long maxInitTime = 10000;

        try {

            ensureBlackProcessInitialized();

            if (System.currentTimeMillis() - startTime > maxInitTime) {
                Slog.w(TAG, "Initialization timeout exceeded, proceeding with fallback services");
            }

            ensureProperInitialization();

            if (isBlackProcess()) {
                ContentProviderDelegate.init();
            }
            if (!isServerProcess()) {

                try {
                    ServiceManager.initBlackManager();
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to initialize ServiceManager, continuing with fallback: " + e.getMessage());
                }

                getBPackageManager().resetTransactionThrottler();
            }

            long totalTime = System.currentTimeMillis() - startTime;
            Slog.d(TAG, "BlackBox initialization completed in " + totalTime + "ms");

        } catch (Exception e) {
            long totalTime = System.currentTimeMillis() - startTime;
            Slog.e(TAG, "BlackBox initialization failed after " + totalTime + "ms", e);

            try {
                if (!isServerProcess()) {
                    ServiceManager.initBlackManager();
                }
            } catch (Exception fallbackEx) {
                Slog.e(TAG, "Fallback initialization also failed", fallbackEx);
            }
        }
    }

    public static Object mainThread() {
        return BRActivityThread.get().currentActivityThread();
    }

    public void startActivity(Intent intent, int userId) {
        if (mClientConfiguration.isEnableLauncherActivity()) {
            LauncherActivity.launch(intent, userId);
        } else {
            getBActivityManager().startActivity(intent, userId);
        }
    }

    public static BJobManager getBJobManager() {
        return BJobManager.get();
    }

    public static BPackageManager getBPackageManager() {
        return BPackageManager.get();
    }

    public static BActivityManager getBActivityManager() {
        return BActivityManager.get();
    }

    public static BStorageManager getBStorageManager() {
        return BStorageManager.get();
    }

    public boolean hasStoragePermission() {
        return StoragePermissionHelper.hasStoragePermission(sContext);
    }

    public boolean hasAllFilesAccess() {
        return StoragePermissionHelper.hasAllFilesAccess();
    }

    public boolean hasFullFileAccess() {
        return StoragePermissionHelper.hasFullFileAccess(sContext);
    }

    public void requestStoragePermission(android.app.Activity activity) {
        StoragePermissionHelper.requestStoragePermission(activity);
    }

    public void requestAllFilesAccess(android.app.Activity activity) {
        StoragePermissionHelper.requestAllFilesAccess(activity);
    }

    public void requestFullFileAccess(android.app.Activity activity) {
        StoragePermissionHelper.requestFullFileAccess(activity);
    }

    public boolean handleStoragePermissionResult(android.app.Activity activity, int requestCode,
            String[] permissions, int[] grantResults) {
        return StoragePermissionHelper.handlePermissionResult(activity, requestCode, permissions, grantResults);
    }

    public boolean handleAllFilesAccessResult(int requestCode) {
        return StoragePermissionHelper.handleAllFilesAccessResult(requestCode);
    }

    public static int getStoragePermissionRequestCode() {
        return StoragePermissionHelper.REQUEST_CODE_STORAGE_PERMISSION;
    }

    public static int getAllFilesAccessRequestCode() {
        return StoragePermissionHelper.REQUEST_CODE_MANAGE_STORAGE;
    }

    public boolean launchApk(String packageName, int userId) {
        return launchApk(packageName, userId, null);
    }

    public boolean launchApk(String packageName, int userId, Bundle options) {
        onBeforeMainLaunchApk(packageName, userId);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!hasAllFilesAccess()) {
                Slog.w(TAG, "All files access not granted for launching: " + packageName);

                for (AppLifecycleCallback callback : mAppLifecycleCallbacks) {
                    if (callback.onStoragePermissionNeeded(packageName, userId)) {

                        Slog.d(TAG, "Launch cancelled - host app handling permission request");
                        return false;
                    }
                }

                Slog.w(TAG, "Launching without all files access - some file operations may fail");
            }
        }

        Intent launchIntentForPackage = getBPackageManager().getLaunchIntentForPackage(packageName, userId);
        if (launchIntentForPackage == null) {
            return false;
        }
        if (options != null) {
            return getBActivityManager().startActivityAms(userId, launchIntentForPackage,
                    null, null, null, -1, 0, options) == 0;
        }
        startActivity(launchIntentForPackage, userId);
        return true;
    }
    public boolean isInstalled(String packageName, int userId) {
        return getBPackageManager().isInstalled(packageName, userId);
    }

    public void uninstallPackageAsUser(String packageName, int userId) {
        getBPackageManager().uninstallPackageAsUser(packageName, userId);
    }

    public void uninstallPackage(String packageName) {
        getBPackageManager().uninstallPackage(packageName);
    }

    public InstallResult installPackageAsUser(String packageName, int userId) {
        File staging = null;
        try {

            if (packageName.equals(getHostPkg())) {
                return new InstallResult().installError("Cannot clone BlackBox app from within BlackBox. This would create infinite recursion and is not allowed for security reasons.");
            }

            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            String[] splits = packageInfo.applicationInfo.splitSourceDirs;
            if (splits != null && splits.length > 0) {
                staging = new File(getContext().getCacheDir(), "split-import-" + java.util.UUID.randomUUID());
                if (!staging.mkdirs()) throw new java.io.IOException("Không tạo được thư mục nhập game.");
                top.niunaijun.blackbox.utils.SplitApkUtils.copyApk(new File(packageInfo.applicationInfo.sourceDir), new File(staging, "base.apk"));
                for (int i = 0; i < splits.length; i++) {
                    top.niunaijun.blackbox.utils.SplitApkUtils.copyApk(new File(splits[i]), new File(staging, "split_" + i + ".apk"));
                }
                InstallOption option = InstallOption.installByStorage();
                option.flags |= InstallOption.FLAG_SPLIT_APK;
                return getBPackageManager().installPackageAsUser(staging.getAbsolutePath(), option, userId);
            }
            return getBPackageManager().installPackageAsUser(packageInfo.applicationInfo.sourceDir, InstallOption.installBySystem(), userId);
        } catch (Exception e) {
            e.printStackTrace();
            return new InstallResult().installError(e.getMessage());
        } finally {
            if (staging != null) FileUtils.deleteDir(staging);
        }
    }

    public InstallResult installPackageAsUser(File apk, int userId) {

        try {
            PackageInfo packageInfo = getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (packageInfo != null) {
                String packageName = packageInfo.packageName;
                if (packageName.equals(getHostPkg())) {
                    return new InstallResult().installError("Cannot clone BlackBox app from within BlackBox. This would create infinite recursion and is not allowed for security reasons.");
                }
            }
        } catch (Exception e) {

            Slog.w(TAG, "Could not verify package info for APK: " + apk.getAbsolutePath());
        }

        return getBPackageManager().installPackageAsUser(apk.getAbsolutePath(), InstallOption.installByStorage(), userId);
    }

    public InstallResult installPackageAsUser(Uri apk, int userId) {

        return getBPackageManager().installPackageAsUser(apk.toString(), InstallOption.installByStorage().makeUriFile(), userId);
    }

    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        return getBPackageManager().getInstalledApplications(flags, userId);
    }

    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        return getBPackageManager().getInstalledPackages(flags, userId);
    }

    public void clearPackage(String packageName, int userId) {
        BPackageManager.get().clearPackage(packageName, userId);
    }

    public void stopPackage(String packageName, int userId) {
        BPackageManager.get().stopPackage(packageName, userId);
    }

    public List<BUserInfo> getUsers() {
        return BUserManager.get().getUsers();
    }

    public BUserInfo createUser(int userId) {
        return BUserManager.get().createUser(userId);
    }

    public void deleteUser(int userId) {
        BUserManager.get().deleteUser(userId);
    }

    public List<AppLifecycleCallback> getAppLifecycleCallbacks() {
        return mAppLifecycleCallbacks;
    }

    public void removeAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.remove(appLifecycleCallback);
    }

    public void addAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.add(appLifecycleCallback);
    }

    public boolean isSupportGms() {
        return GmsCore.isSupportGms();
    }

    public boolean isInstallGms(int userId) {
        return GmsCore.isInstalledGoogleService(userId);
    }

    public InstallResult installGms(int userId) {
        return GmsCore.installGApps(userId);
    }

    public boolean uninstallGms(int userId) {
        GmsCore.uninstallGApps(userId);
        return !GmsCore.isInstalledGoogleService(userId);
    }

    private enum ProcessType {

        Server,

        BAppClient,

        Main,
    }

    public boolean isBlackProcess() {
        return mProcessType == ProcessType.BAppClient;
    }

    public boolean isMainProcess() {
        return mProcessType == ProcessType.Main;
    }

    public boolean isServerProcess() {
        return mProcessType == ProcessType.Server;
    }

    @Override
    public boolean isHideRoot() {
        return mClientConfiguration.isHideRoot();
    }

    @Override
    public boolean isDisableFlagSecure() {
        return mClientConfiguration.isDisableFlagSecure();
    }

    @Override
    public String getHostPackageName() {
        return mClientConfiguration.getHostPackageName();
    }

    @Override
    public boolean requestInstallPackage(File file, int userId) {
        return mClientConfiguration.requestInstallPackage(file, userId);
    }

    private void startLogcat() {
        BlackBoxLogReporter.startLogcat(getContext());
    }

    private void logDeviceInfo() {
        BlackBoxLogReporter.logDeviceInfo(getContext());
    }

    @SuppressWarnings("deprecation")
    private static String getProcessName(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            String directName = Application.getProcessName();
            if (directName != null && !directName.isEmpty()) {
                return directName;
            }
        }

        int pid = Process.myPid();
        String processName = null;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> processes = am != null ? am.getRunningAppProcesses() : null;
            if (processes != null) {
                for (ActivityManager.RunningAppProcessInfo info : processes) {
                    if (info.pid == pid) {
                        processName = info.processName;
                        break;
                    }
                }
            }
        } catch (Exception e) {
            Slog.w(TAG, "Failed to get process name via ActivityManager", e);
        }

        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static boolean is64Bit() {
        if (BuildCompat.isM()) {
            return Process.is64Bit();
        } else {
            return Build.CPU_ABI.equals("arm64-v8a");
        }
    }

    private void initNotificationManager() {
        NotificationManager nm = (NotificationManager) BlackBoxCore.getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        String CHANNEL_ONE_ID = BlackBoxCore.getContext().getPackageName() + ".blackbox_core";
        String CHANNEL_ONE_NAME = "blackbox_core";
        if (BuildCompat.isOreo()) {
            NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ONE_ID,
                    CHANNEL_ONE_NAME, NotificationManager.IMPORTANCE_HIGH);
            notificationChannel.enableLights(true);
            notificationChannel.setLightColor(Color.RED);
            notificationChannel.setShowBadge(true);
            notificationChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(notificationChannel);
        }
    }

    public void closeCodeInit(){
        try {
            Class entry = Class.forName("top.niunaijun.blackbox.closecode.Entry");
            Method attach = entry.getDeclaredMethod("attach");
            attach.invoke(null);
        } catch (Exception e) {
            Slog.w(TAG, "closeCodeInit reflection failed: " + e.getMessage());
        }
    }
    public void onBeforeMainLaunchApk(String packageName,int userid) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeMainLaunchApk(packageName,userid);
        }
    }
    public void onBeforeMainApplicationAttach(Application app, Context context) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeMainApplicationAttach(app, context);
        }
    }
    public void onAfterMainApplicationAttach(Application app, Context context) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.afterMainApplicationAttach(app, context);
        }
    }
    public void onBeforeMainActivityOnCreate(android.app.Activity activity) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeMainActivityOnCreate(activity);
        }
    }
    public void onAfterMainActivityOnCreate(android.app.Activity activity) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.afterMainActivityOnCreate(activity);
        }
    }

    public static boolean isThreadInit() {
        try {
            return BActivityThread.isThreadInit();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.isThreadInit() failed, returning false", e);
            return false;
        }
    }

    public static BActivityThread currentActivityThread() {
        try {
            return BActivityThread.currentActivityThread();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.currentActivityThread() failed, returning null", e);
            return null;
        }
    }

    public static top.niunaijun.blackbox.entity.AppConfig getAppConfig() {
        try {
            return BActivityThread.getAppConfig();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getAppConfig() failed, returning null", e);
            return null;
        }
    }

    public static String getAppProcessName() {
        try {
            return BActivityThread.getAppProcessName();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getAppProcessName() failed, returning null", e);
            return null;
        }
    }

    public static String getAppPackageName() {
        try {
            return BActivityThread.getAppPackageName();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getAppPackageName() failed, returning null", e);
            return null;
        }
    }

    public static Application getApplication() {
        try {
            return BActivityThread.getApplication();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getApplication() failed, returning null", e);
            return null;
        }
    }

    public static int getAppPid() {
        try {
            return BActivityThread.getAppPid();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getAppPid() failed, returning -1", e);
            return -1;
        }
    }

    public static int getBUid() {
        try {
            return BActivityThread.getBUid();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getBUid() failed, returning -1", e);
            return -1;
        }
    }

    public static int getCallingBUid() {
        try {
            return BActivityThread.getCallingBUid();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getCallingBUid() failed, returning -1", e);
            return -1;
        }
    }

    public static int getUid() {
        try {
            return BActivityThread.getUid();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getUid() failed, returning -1", e);
            return -1;
        }
    }

    public static int getUserId() {
        try {
            return BActivityThread.getUserId();
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.getUserId() failed, returning -1", e);
            return -1;
        }
    }

    public static void ensureActivityContext(android.app.Activity activity) {
        try {
            BActivityThread.ensureActivityContext(activity);
        } catch (Exception e) {
            Slog.w(TAG, "BActivityThread.ensureActivityContext() failed", e);
        }
    }

    public static void installSystemHooks() {
        // ContextWrapperHook and exception handling are managed explicitly by host ContainerApplication
        // rather than swallowing fatal UI-thread exceptions in SimpleCrashFix.
        try {
            top.niunaijun.blackbox.utils.ContextWrapperHook.installHook();
        } catch (Exception e) {
            Slog.e(TAG, "Failed to install ContextWrapperHook", e);
        }
    }

    private void setEssentialProperties(Context context, ClientConfiguration clientConfiguration) {
        if (clientConfiguration == null) {
            throw new IllegalArgumentException("ClientConfiguration is null!");
        }

        if (!NativeCore.disableHiddenApi() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("L");
                Slog.d(TAG, "Hidden API restrictions bypassed via LSPosed HiddenApiBypass");
            } catch (Throwable t) {
                Slog.w(TAG, "HiddenApiBypass.addHiddenApiExemptions failed: " + t.getMessage());
            }
        }

        try {
            System.setProperty("android.view.WindowManager.IGNORE_WINDOW_LEAKS", "true");
            System.setProperty("android.app.Activity.IGNORE_WINDOW_LEAKS", "true");
            System.setProperty("android.view.WindowManager.SUPPRESS_WINDOW_LEAK_WARNINGS", "true");
        } catch (Exception e) {
            Slog.w(TAG, "Failed to set essential properties: " + e.getMessage());
        }
    }

    private void initVpnService() {
        try {

            if (mClientConfiguration == null || !mClientConfiguration.isUseVpnNetwork()) {
                Slog.d(TAG, "VPN network mode disabled, using normal network");
                return;
            }

            BcoreExecutors.runBackground("VPNServiceInit", () -> {
                try {
                    Intent vpnIntent = new Intent(getContext(), top.niunaijun.blackbox.proxy.ProxyVpnService.class);
                    vpnIntent.setAction("android.net.VpnService");

                    if (BuildCompat.isOreo()) {
                        getContext().startForegroundService(vpnIntent);
                    } else {
                        getContext().startService(vpnIntent);
                    }

                    Slog.d(TAG, "VPN service started successfully for internet access");
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to start VPN service: " + e.getMessage());
                }
            });

        } catch (Exception e) {
            Slog.w(TAG, "Failed to initialize VPN service: " + e.getMessage());

        }
    }

    private static void ensureProperInitialization() {
        try {

            Slog.d(TAG, "Ensuring proper initialization order...");

            try {
                NativeCore.init(android.os.Build.VERSION.SDK_INT);
                Slog.d(TAG, "NativeCore initialized successfully");
            } catch (Exception e) {
                Slog.w(TAG, "NativeCore initialization failed: " + e.getMessage());
            }

            try {
                ServiceManager.initBlackManager();
                Slog.d(TAG, "ServiceManager initialized successfully");
            } catch (Exception e) {
                Slog.w(TAG, "ServiceManager initialization failed: " + e.getMessage());
            }

            try {
                BActivityThread.hookActivityThread();
                Slog.d(TAG, "BActivityThread hooks initialized successfully");
            } catch (Exception e) {
                Slog.w(TAG, "BActivityThread hooks initialization failed: " + e.getMessage());
            }

            Slog.d(TAG, "Proper initialization order ensured");
        } catch (Exception e) {
            Slog.e(TAG, "Failed to ensure proper initialization order", e);
        }
    }

    public static boolean isRunningApplication(String packageName, int userId) {

        try {

            android.app.ActivityManager am = (android.app.ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;

            ServiceManager.get();
            top.niunaijun.blackbox.core.system.am.ActivityStack stack =
                (top.niunaijun.blackbox.core.system.am.ActivityStack) ServiceManager.getService(ServiceManager.ACTIVITY_MANAGER);
            if (stack == null) return false;
            java.util.Map<Integer, top.niunaijun.blackbox.core.system.am.TaskRecord> tasks =
                    top.niunaijun.blackbox.utils.Reflector.with(stack).field("mTasks").get();
            if (tasks == null) return false;
            for (top.niunaijun.blackbox.core.system.am.TaskRecord task : tasks.values()) {
                if (task.userId != userId) {
                    continue;
                }
                // Judge by the activities themselves: the previous check
                // required the task's affinity string to CONTAIN the
                // package name, which is false for games whose SDK
                // launcher activity declares its own affinity (e.g.
                // com.games37.sdk) - such a game was reported "not
                // running" while alive and rendering.
                for (top.niunaijun.blackbox.core.system.am.ActivityRecord activity : task.activities) {
                    if (activity.finished) {
                        continue;
                    }
                    String activityPackage = activity.info != null
                            ? activity.info.packageName
                            : activity.component != null
                                    ? activity.component.getPackageName() : null;
                    if (packageName.equals(activityPackage)) {
                        return true;
                    }
                }
                if (task.taskAffinity != null && task.taskAffinity.contains(packageName)) {
                    for (top.niunaijun.blackbox.core.system.am.ActivityRecord activity : task.activities) {
                        if (!activity.finished) {
                            return true;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Slog.w(TAG, "isRunningApplication failed: " + e.getMessage());
        }
        return false;
    }

    public void addServiceAvailableCallback(Runnable callback) {
        synchronized (mServiceCallbackLock) {
            if (mServicesInitialized) {

                callback.run();
            } else {
                mServiceAvailableCallbacks.add(callback);
            }
        }
    }

    public void removeServiceAvailableCallback(Runnable callback) {
        synchronized (mServiceCallbackLock) {
            mServiceAvailableCallbacks.remove(callback);
        }
    }

    private void notifyServiceAvailableCallbacks() {
        synchronized (mServiceCallbackLock) {
            if (!mServiceAvailableCallbacks.isEmpty()) {
                Slog.d(TAG, "Notifying " + mServiceAvailableCallbacks.size() + " callbacks that services are available");
                for (Runnable callback : mServiceAvailableCallbacks) {
                    try {
                        callback.run();
                    } catch (Exception e) {
                        Slog.e(TAG, "Error in service available callback", e);
                    }
                }
                mServiceAvailableCallbacks.clear();
            }
        }
    }

    public boolean waitForServicesAvailable(long timeoutMs) {
        if (mServicesInitialized) {
            return true;
        }

        long startTime = System.currentTimeMillis();
        while (!mServicesInitialized && (System.currentTimeMillis() - startTime) < timeoutMs) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        return mServicesInitialized;
    }

    public boolean isServicesAvailable() {
        return mServicesInitialized;
    }

    public boolean isBlackBoxApp(File apkFile) {
        try {
            if (apkFile == null || !apkFile.exists()) {
                return false;
            }

            PackageInfo packageInfo = getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
            if (packageInfo != null) {
                String packageName = packageInfo.packageName;
                return packageName.equals(getHostPkg());
            }
        } catch (Exception e) {
            Slog.w(TAG, "Error checking if APK is BlackBox app: " + e.getMessage());
        }
        return false;
    }

    public boolean isBlackBoxApp(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        return packageName.equals(getHostPkg());
    }

    public interface LogSendListener {
        void onSuccess();
        void onFailure(String error);
    }

    public void sendLogs(String caption, boolean async) {
        sendLogs(caption, async, null);
    }

    public void sendLogs(String caption, boolean async, LogSendListener listener) {
        BlackBoxLogReporter.sendLogs(getContext(), mClientConfiguration, caption, async, listener);
    }
}
