package top.niunaijun.blackbox;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import top.niunaijun.blackbox.core.system.DaemonService;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.provider.ProviderCall;

/**
 * Manages DaemonService startup, process liveliness checks, and retry/recovery scheduling
 * uniformly for both the main process and the dedicated server process.
 */
final class DaemonProcessController {
    private static final String TAG = "BlackBoxCore";
    private static final int MAX_START_RETRIES = 3;

    interface RuntimeHooks {
        RuntimeHooks DEFAULT = new AndroidRuntimeHooks();

        boolean callBindProvider();

        ProviderInfo resolveBindProvider(Context context);

        List<String> getRunningServiceClassNames(Context context);

        boolean isOreo();

        Intent createDaemonIntent(Context context);

        void startForegroundService(Context context, Intent intent);

        void startService(Context context, Intent intent);

        void postDelayed(Runnable action, long delayMs);

        void sleep(long millis) throws InterruptedException;
    }

    private static final class AndroidRuntimeHooks implements RuntimeHooks {
        @Override
        public boolean callBindProvider() {
            Bundle testBundle = new Bundle();
            testBundle.putString("_B_|_server_name_", "test");
            Bundle result = ProviderCall.callSafely(ProxyManifest.getBindProvider(), "VM", null, testBundle);
            return result != null;
        }

        @Override
        public ProviderInfo resolveBindProvider(Context context) {
            String authority = ProxyManifest.getBindProvider();
            if (authority == null || authority.isEmpty()) {
                return null;
            }
            return context.getPackageManager().resolveContentProvider(authority, 0);
        }

        @Override
        public List<String> getRunningServiceClassNames(Context context) {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return Collections.emptyList();
            }
            List<ActivityManager.RunningServiceInfo> services = am.getRunningServices(Integer.MAX_VALUE);
            if (services == null || services.isEmpty()) {
                return Collections.emptyList();
            }
            List<String> names = new ArrayList<>(services.size());
            for (ActivityManager.RunningServiceInfo service : services) {
                if (service != null && service.service != null) {
                    names.add(service.service.getClassName());
                }
            }
            return names;
        }

        @Override
        public boolean isOreo() {
            return BuildCompat.isOreo();
        }

        @Override
        public Intent createDaemonIntent(Context context) {
            Intent intent = new Intent();
            intent.setClass(context, DaemonService.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return intent;
        }

        @Override
        public void startForegroundService(Context context, Intent intent) {
            context.startForegroundService(intent);
        }

        @Override
        public void startService(Context context, Intent intent) {
            context.startService(intent);
        }

        @Override
        public void postDelayed(Runnable action, long delayMs) {
            new Handler(Looper.getMainLooper()).postDelayed(action, delayMs);
        }

        @Override
        public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }
    }

    private DaemonProcessController() {
    }

    static boolean isBlackProcessRunning(Context context) {
        return isBlackProcessRunning(context, RuntimeHooks.DEFAULT);
    }

    static boolean isBlackProcessRunning(Context context, RuntimeHooks hooks) {
        if (context == null) {
            return false;
        }
        try {
            try {
                if (hooks.callBindProvider()) {
                    Slog.d(TAG, "Black process is running - SystemCallProvider accessible");
                    return true;
                }
            } catch (Exception e) {
                Slog.w(TAG, "Provider call failed: " + e.getMessage());
            }

            try {
                if (hooks.resolveBindProvider(context) != null) {
                    Slog.d(TAG, "Provider exists but call failed - black process may be starting");
                    return false;
                }
            } catch (Exception e) {
                Slog.w(TAG, "Provider resolution failed: " + e.getMessage());
            }

            try {
                for (String className : hooks.getRunningServiceClassNames(context)) {
                    if (className != null && className.contains("DaemonService")) {
                        Slog.d(TAG, "DaemonService is running - black process active");
                        return true;
                    }
                }
            } catch (Exception e) {
                Slog.w(TAG, "Service check failed: " + e.getMessage());
            }

            Slog.d(TAG, "Black process is not running");
            return false;
        } catch (Exception e) {
            Slog.w(TAG, "Error checking black process status: " + e.getMessage());
            return false;
        }
    }

    static void ensureBlackProcessInitialized(Context context, boolean isMainProcess) {
        ensureBlackProcessInitialized(context, isMainProcess, RuntimeHooks.DEFAULT);
    }

    static void ensureBlackProcessInitialized(Context context, boolean isMainProcess, RuntimeHooks hooks) {
        if (!isMainProcess || isBlackProcessRunning(context, hooks)) {
            return;
        }
        Slog.w(TAG, "Ensuring black process is initialized...");
        startBlackProcess(context, true, hooks);

        int maxRetries = 5;
        int retryCount = 0;
        while (retryCount < maxRetries && !isBlackProcessRunning(context, hooks)) {
            try {
                hooks.sleep(500);
                retryCount++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (isBlackProcessRunning(context, hooks)) {
            Slog.d(TAG, "Black process initialized successfully");
        } else {
            Slog.w(TAG, "Black process failed to initialize, using fallback services");
        }
    }

    static void startBlackProcess(Context context, boolean isMainProcess) {
        startBlackProcess(context, isMainProcess, RuntimeHooks.DEFAULT);
    }

    static void startBlackProcess(Context context, boolean isMainProcess, RuntimeHooks hooks) {
        startDaemonProcess(
                context,
                isMainProcess,
                "black process",
                true,
                () -> BlackBoxCore.get().isMainProcess() && !isBlackProcessRunning(BlackBoxCore.getContext(), hooks),
                () -> startBlackProcess(BlackBoxCore.getContext(), BlackBoxCore.get().isMainProcess(), hooks),
                hooks
        );
    }

    static void startServerDaemonProcess(Context context, boolean canStartServer) {
        startServerDaemonProcess(context, canStartServer, RuntimeHooks.DEFAULT);
    }

    static void startServerDaemonProcess(Context context, boolean canStartServer, RuntimeHooks hooks) {
        startDaemonProcess(
                context,
                canStartServer,
                "server process",
                false,
                () -> BlackBoxCore.get().isServerProcess() && BlackBoxCore.get().isEnableDaemonService(),
                () -> startDaemonServiceDirect(BlackBoxCore.getContext(), hooks),
                hooks
        );
    }

    static void startDaemonProcess(Context context, boolean allowedState, String label,
                                   boolean checkProviderAfterStart,
                                   BooleanSupplier shouldRecover, Runnable recoverAction,
                                   RuntimeHooks hooks) {
        try {
            Slog.d(TAG, "Starting " + label + "...");
            if (!isValidProcessState(context, allowedState)) {
                Slog.w(TAG, "Process state is invalid for " + label + ", delaying service start");
                scheduleDelayedServiceStart(label, shouldRecover, recoverAction, hooks);
                return;
            }

            Intent intent = hooks.createDaemonIntent(context);
            boolean serviceStarted = false;
            for (int retry = 0; retry < MAX_START_RETRIES && !serviceStarted; retry++) {
                try {
                    if (retry > 0) {
                        Slog.d(TAG, "Retry attempt " + (retry + 1) + " for starting DaemonService (" + label + ")");
                        if (retry == 1) {
                            Slog.d(TAG, "First retry - continuing immediately");
                        } else {
                            scheduleDelayedRetry(context, intent, retry, label, hooks);
                            return;
                        }
                    }

                    startDaemonServiceWithFallback(context, intent, label, hooks);
                    serviceStarted = true;
                } catch (SecurityException e) {
                    if (e.getMessage() != null && e.getMessage().contains("MissingForegroundServiceTypeException")) {
                        Slog.w(TAG, "Foreground service type missing (" + label + "), falling back to regular service");
                        try {
                            hooks.startService(context, intent);
                            Slog.d(TAG, "Started DaemonService as regular service (fallback)");
                            serviceStarted = true;
                        } catch (Exception fallbackEx) {
                            Slog.e(TAG, "Failed to start DaemonService even as regular service: " + fallbackEx.getMessage(), fallbackEx);
                            handleServiceStartFailure(context, retry, label, fallbackEx, hooks);
                        }
                    } else if (e.getMessage() != null && e.getMessage().contains("process is bad")) {
                        Slog.w(TAG, "Process is bad (" + label + "), attempting to recover and retry");
                        handleProcessBadError(context, retry, label, shouldRecover, recoverAction, hooks);
                    } else {
                        Slog.e(TAG, "Security exception starting DaemonService (" + label + "): " + e.getMessage(), e);
                        handleServiceStartFailure(context, retry, label, e, hooks);
                    }
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to start DaemonService (" + label + "): " + e.getMessage(), e);
                    handleServiceStartFailure(context, retry, label, e, hooks);
                }
            }

            if (!serviceStarted) {
                Slog.e(TAG, "Failed to start DaemonService (" + label + ") after " + MAX_START_RETRIES + " attempts");
                tryAlternativeStartupMethods(context, label, hooks);
                return;
            }

            if (checkProviderAfterStart) {
                scheduleProviderCheck(hooks);
                Slog.d(TAG, "Started DaemonService to initialize black process");
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to start " + label, e);
            scheduleDelayedServiceStart(label, shouldRecover, recoverAction, hooks);
        }
    }

    private static void startDaemonServiceWithFallback(Context context, Intent intent, String label,
                                                       RuntimeHooks hooks) {
        if (hooks.isOreo()) {
            hooks.startForegroundService(context, intent);
            Slog.d(TAG, "Started DaemonService as foreground service (" + label + ")");
        } else {
            hooks.startService(context, intent);
            Slog.d(TAG, "Started DaemonService as regular service (" + label + ")");
        }
    }

    private static void startDaemonServiceDirect(Context context, RuntimeHooks hooks) {
        if (context == null) return;
        try {
            Intent intent = hooks.createDaemonIntent(context);
            if (hooks.isOreo()) {
                hooks.startForegroundService(context, intent);
            } else {
                hooks.startService(context, intent);
            }
            Slog.d(TAG, "Delayed server service start successful");
        } catch (Exception e) {
            Slog.e(TAG, "Delayed server service start failed: " + e.getMessage());
        }
    }

    static boolean isValidProcessState(Context context, boolean allowedState) {
        try {
            if (context == null) {
                Slog.w(TAG, "Context is null, process state invalid");
                return false;
            }
            if (!allowedState) {
                Slog.w(TAG, "Process role does not permit starting daemon service");
                return false;
            }
            context.getPackageName();
            return true;
        } catch (Exception e) {
            Slog.w(TAG, "Process state validation failed: " + e.getMessage());
            return false;
        }
    }

    private static void scheduleDelayedRetry(Context context, Intent intent, int retry, String label,
                                             RuntimeHooks hooks) {
        try {
            int delayMs = 1000 * retry;
            Slog.d(TAG, "Scheduling delayed retry (" + label + ") in " + delayMs + "ms");
            hooks.postDelayed(() -> {
                try {
                    Slog.d(TAG, "Executing delayed retry for DaemonService (" + label + ")");
                    if (hooks.isOreo()) {
                        hooks.startForegroundService(context, intent);
                    } else {
                        hooks.startService(context, intent);
                    }
                    Slog.d(TAG, "Delayed retry successful (" + label + ")");
                } catch (Exception e) {
                    Slog.e(TAG, "Delayed retry failed (" + label + "): " + e.getMessage());
                    tryAlternativeStartupMethods(context, label, hooks);
                }
            }, delayMs);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to schedule delayed retry (" + label + "): " + e.getMessage());
            tryAlternativeStartupMethods(context, label, hooks);
        }
    }

    private static void scheduleProviderCheck(RuntimeHooks hooks) {
        try {
            hooks.postDelayed(() -> {
                try {
                    if (hooks.callBindProvider()) {
                        Slog.d(TAG, "Black process started successfully, SystemCallProvider is accessible");
                    } else {
                        Slog.w(TAG, "Black process started but SystemCallProvider is not accessible yet");
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "SystemCallProvider not accessible yet, will retry later: " + e.getMessage());
                }
            }, 1000);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to schedule provider check: " + e.getMessage());
        }
    }

    private static void handleServiceStartFailure(Context context, int retry, String label,
                                                  Exception e, RuntimeHooks hooks) {
        if (retry < MAX_START_RETRIES - 1) {
            Slog.w(TAG, "Service start failed (" + label + "), will retry. Attempt " + (retry + 1) + " of " + MAX_START_RETRIES);
        } else {
            Slog.e(TAG, "Service start failed (" + label + ") after " + MAX_START_RETRIES + " attempts: " + e.getMessage());
            tryAlternativeStartupMethods(context, label, hooks);
        }
    }

    private static void handleProcessBadError(Context context, int retry, String label,
                                              BooleanSupplier shouldRecover, Runnable recoverAction,
                                              RuntimeHooks hooks) {
        if (retry < MAX_START_RETRIES - 1) {
            Slog.w(TAG, "Process is bad (" + label + "), attempting recovery. Attempt " + (retry + 1) + " of " + MAX_START_RETRIES);
            scheduleProcessRecovery(label, shouldRecover, recoverAction, hooks);
        } else {
            Slog.e(TAG, "Process recovery failed (" + label + ") after " + MAX_START_RETRIES + " attempts");
            tryAlternativeStartupMethods(context, label, hooks);
        }
    }

    private static void scheduleProcessRecovery(String label, BooleanSupplier shouldRecover,
                                                Runnable recoverAction, RuntimeHooks hooks) {
        try {
            int delayMs = 2000;
            Slog.d(TAG, "Scheduling process recovery (" + label + ") in " + delayMs + "ms");
            hooks.postDelayed(() -> {
                try {
                    Slog.d(TAG, "Executing process recovery (" + label + ")");
                    if (shouldRecover.getAsBoolean()) {
                        recoverAction.run();
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "Process recovery execution failed (" + label + "): " + e.getMessage());
                }
            }, delayMs);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to schedule process recovery (" + label + "): " + e.getMessage());
        }
    }

    private static void scheduleDelayedServiceStart(String label, BooleanSupplier shouldRecover,
                                                    Runnable recoverAction, RuntimeHooks hooks) {
        try {
            hooks.postDelayed(() -> {
                Slog.d(TAG, "Executing delayed service start (" + label + ")");
                if (shouldRecover.getAsBoolean()) {
                    recoverAction.run();
                }
            }, 5000);
            Slog.d(TAG, "Scheduled delayed service start (" + label + ") in 5 seconds");
        } catch (Exception e) {
            Slog.w(TAG, "Failed to schedule delayed service start (" + label + "): " + e.getMessage());
        }
    }

    private static void tryAlternativeStartupMethods(Context context, String label, RuntimeHooks hooks) {
        Slog.w(TAG, "Trying alternative startup methods for " + label + "...");
        if (context == null) {
            Slog.e(TAG, "All alternative startup methods failed for " + label + ": context is null");
            return;
        }
        try {
            Context appContext = context.getApplicationContext();
            if (appContext != null) {
                Intent intent = hooks.createDaemonIntent(appContext);
                hooks.startService(appContext, intent);
                Slog.d(TAG, "Application context startup successful (" + label + ")");
                return;
            }
        } catch (Exception e) {
            Slog.w(TAG, "Application context startup failed (" + label + "): " + e.getMessage());
        }
        Slog.e(TAG, "All alternative startup methods failed for " + label);
    }
}
