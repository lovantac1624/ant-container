package vn.antcontainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import top.niunaijun.blackbox.entity.pm.InstallResult;

/**
 * Trình quản lý đa nhiệm tài khoản & cửa sổ game nổi (Ant Container).
 * Giao diện hiện đại, trực quan, hỗ trợ kéo & thay đổi kích thước cửa sổ đa nhiệm.
 */
public final class MainActivity extends Activity {
    private static final String EXTRA_SHOW_DIAGNOSTICS = "show_diagnostics";
    public static final String EXTRA_SHOW_ADB = "show_adb_manager";
    private static final String EXTRA_CHOOSE_GAME = "choose_installed_game";
    private static final String EXTRA_CREATE_REGION = "create_region_from_bubble";
    private static String pendingCreateToken;
    private static WeakReference<MainActivity> currentActivity = new WeakReference<>(null);
    public static MainActivity getCurrentActivity() { return currentActivity.get(); }
    private static final String EXTRA_LAUNCH_REGION = "launch_region";
    static final String EXTRA_LAUNCH_TOKEN = "launch_token";
    // One-shot tokens armed by this app's own launch senders.
    // MainActivity is exported (it is the launcher), so without
    // this any installed app could send launch_region and pop a
    // game window open. A small set (not a single slot) so a burst
    // of legitimate opens does not invalidate each other.
    private static final java.util.Set<String> pendingLaunchTokens =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    static String armLaunchToken() {
        String token = UUID.randomUUID().toString();
        synchronized (pendingLaunchTokens) {
            if (pendingLaunchTokens.size() >= 8) pendingLaunchTokens.clear();
            pendingLaunchTokens.add(token);
        }
        return token;
    }
    private static final String EXTRA_SWITCH_TOKEN = "region_switch_token";
    private static String pendingSwitchToken;
    private static int pendingSourceRegion;
    private final ExecutorService worker =
            LaunchDiagnostics.newNamedDaemonExecutor("MainActivity-Worker", true);
    private SharedPreferences prefs;
    private static final int REQUEST_OVERLAY_PERMISSION = 41;
    private boolean busy;
    private final RegionLaunchQueue pendingLaunches = new RegionLaunchQueue();
    private int openingRegion = -1;
    private int openingSource = -1;
    private boolean openingSucceeded;
    private boolean openingWindowed;
    private String packageName;
    private final ArrayList<Integer> regions = new ArrayList<>();

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (DataBackupManager.startupRecoveryError != null) {
            new AlertDialog.Builder(this)
                    .setTitle("Chưa hoàn nguyên được dữ liệu")
                    .setMessage(DataBackupManager.startupRecoveryError)
                    .setCancelable(false)
                    .setNegativeButton("Đóng", (dialog, which) -> finish())
                    .setPositiveButton("Thử lại", (dialog, which) -> DataBackupRestartActivity.restart(this))
                    .show();
            return;
        }
        if (handleVirtualDisplayTrampoline(getIntent(), true)) {
            return;
        }
        currentActivity = new WeakReference<>(this);
        prefs = getSharedPreferences("regions_v1", MODE_PRIVATE);
        RegionWindowPlacement.cleanupBadPlacements(this);
        packageName = prefs.getString("game", "");
        for (String id : prefs.getStringSet("regions", Collections.emptySet())) {
            try {
                regions.add(Integer.parseInt(id));
            } catch (NumberFormatException e) {
                LaunchDiagnostics.recordThrottled(
                        "main_bad_region_id",
                        "Skipped invalid persisted region id: " + id,
                        30_000L);
            }
        }
        Collections.sort(regions);
        requestBatteryOptimizationExemption();
        handleRegionLaunch(getIntent());
    }

    private void requestBatteryOptimizationExemption() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                    boolean alreadyAsked = prefs.getBoolean("battery_exemption_asked", false);
                    if (!alreadyAsked) {
                        prefs.edit().putBoolean("battery_exemption_asked", true).apply();
                        Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                        intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    }
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "main_battery_exemption",
                        "Battery optimization exemption request failed: " + t.getMessage(),
                        30_000L);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (DataBackupManager.startupRecoveryError != null) {
            return;
        }
        if (handleVirtualDisplayTrampoline(intent, false)) {
            return;
        }
        setIntent(intent);
        handleRegionLaunch(intent);
    }

    private boolean handleVirtualDisplayTrampoline(Intent intent, boolean finishAfter) {
        if (intent == null || !intent.hasExtra(ContainerApplication.EXTRA_VD_LAUNCH_TOKEN)) {
            return false;
        }
        String token = intent.getStringExtra(ContainerApplication.EXTRA_VD_LAUNCH_TOKEN);
        intent.removeExtra(ContainerApplication.EXTRA_VD_LAUNCH_TOKEN);
        if (!ContainerApplication.dispatchPendingVirtualDisplayLaunch(this, token)) {
            LaunchDiagnostics.record("VD trampoline ignored invalid or expired token");
        }
        if (finishAfter) {
            safeDismissTask();
        }
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OVERLAY_PERMISSION) return;
        if (android.provider.Settings.canDrawOverlays(this)) {
            showBubble();
        } else {
            LaunchDiagnostics.record("Cần quyền hiển thị nổi để mở Ant Container.");
            moveTaskToBack(true);
        }
    }

    private void safeDismissTask() {
        if (!isFinishing() && !isDestroyed()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                finishAndRemoveTask();
            } else {
                finish();
            }
        }
    }

    private void showBubble() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            try {
                startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())), REQUEST_OVERLAY_PERMISSION);
            } catch (android.content.ActivityNotFoundException e) {
                LaunchDiagnostics.record("Cần quyền hiển thị nổi để mở Ant Container.");
                safeDismissTask();
            }
            return;
        }
        FloatingBubbleManager.showBubbleFromLauncher(getApplicationContext());
        vn.antcontainer.adb.AdbManagerDialog.autoConnectOrShowGuide(getApplicationContext());
        safeDismissTask();
    }

    static Intent regionActionIntent(Context context, int id, boolean delete) {
        return new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra(delete ? "delete_region" : "shortcut_region", id);
    }

    static Intent regionLaunchIntent(Context context, int regionId) {
        return new Intent(context, MainActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(EXTRA_LAUNCH_REGION, regionId)
                .putExtra(EXTRA_LAUNCH_TOKEN, armLaunchToken())
                .putExtra("launch_windowed", false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    static Intent regionSwitchIntent(Context context, int sourceRegion, int targetRegion) {
        return regionSwitchIntent(context, sourceRegion, targetRegion, false);
    }

    static Intent regionSwitchIntent(Context context, int sourceRegion, int targetRegion, boolean windowed) {
        pendingSwitchToken = UUID.randomUUID().toString();
        pendingSourceRegion = sourceRegion;
        return regionLaunchIntent(context, targetRegion)
                .putExtra(EXTRA_SWITCH_TOKEN, pendingSwitchToken)
                .putExtra("launch_windowed", windowed);
    }

    static void createRegionFromBubble(Context context) {
        MainActivity activity = currentActivity.get();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            activity.createRegion();
        } else {
            pendingCreateToken = UUID.randomUUID().toString();
            context.startActivity(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_CREATE_REGION, pendingCreateToken));
        }
    }

    static Intent chooseGameIntent(Context context) {
        return new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_CHOOSE_GAME, true);
    }

    static Intent diagnosticsIntent(Context context) {
        return new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_SHOW_DIAGNOSTICS, true);
    }

    public static Intent adbIntent(Context context) {
        return new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_SHOW_ADB, true);
    }

    private void handleRegionLaunch(Intent intent) {
        if (intent == null) { showBubble(); return; }
        if (intent.getBooleanExtra("maintain_fullscreen", false)) {
            intent.removeExtra("maintain_fullscreen");
            applyFullscreenImmersive(true);
            return;
        }
        if (intent.hasExtra("delete_region") || intent.hasExtra("shortcut_region")) {
            boolean delete = intent.hasExtra("delete_region");
            int id = intent.getIntExtra(delete ? "delete_region" : "shortcut_region", -1);
            intent.removeExtra("delete_region");
            intent.removeExtra("shortcut_region");
            if (busy || !regions.contains(id)) {
                moveTaskToBack(true);
            } else if (delete) {
                confirmDeleteRegion(id);
            } else {
                createShortcut(id);
                moveTaskToBack(true);
            }
            return;
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_DIAGNOSTICS, false)) {
            intent.removeExtra(EXTRA_SHOW_DIAGNOSTICS);
            showDiagnostics();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_ADB, false)) {
            intent.removeExtra(EXTRA_SHOW_ADB);
            showAdbManager();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_CHOOSE_GAME, false)) {
            intent.removeExtra(EXTRA_CHOOSE_GAME);
            chooseGame();
            return;
        }
        String createToken = intent.getStringExtra(EXTRA_CREATE_REGION);
        intent.removeExtra(EXTRA_CREATE_REGION);
        if (createToken != null && createToken.equals(pendingCreateToken)) {
            pendingCreateToken = null;
            createRegion();
            moveTaskToBack(true);
            return;
        }
        if (!intent.hasExtra(EXTRA_LAUNCH_REGION)) { showBubble(); return; }
        String launchToken = intent.getStringExtra(EXTRA_LAUNCH_TOKEN);
        intent.removeExtra(EXTRA_LAUNCH_TOKEN);
        if (launchToken == null || !pendingLaunchTokens.remove(launchToken)) {
            // A launch_region extra without one of our one-shot
            // tokens came from another app: do not open anything.
            showBubble();
            return;
        }
        int regionId = intent.getIntExtra(EXTRA_LAUNCH_REGION, -1);
        String token = intent.getStringExtra(EXTRA_SWITCH_TOKEN);
        int sourceRegion = -1;
        if (token != null && token.equals(pendingSwitchToken)) {
            sourceRegion = pendingSourceRegion;
            pendingSwitchToken = null;
        }
        intent.removeExtra(EXTRA_SWITCH_TOKEN);
        intent.removeExtra(EXTRA_LAUNCH_REGION);
        boolean windowed = intent.getBooleanExtra("launch_windowed", false);
        intent.removeExtra("launch_windowed");
        openRegion(regionId, sourceRegion, windowed);
        if (android.provider.Settings.canDrawOverlays(this)) {
            FloatingBubbleManager.showBubbleFromLauncher(getApplicationContext());
            if (windowed) {
                moveTaskToBack(true);
            }
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private interface Operation { void run() throws Exception; }

    private void task(Operation op) {
        if (DataBackupManager.areRegionsSuspended()) {
            OverlayDisplayContext.showToast(this, "Đang sao lưu hoặc khôi phục dữ liệu vùng.",
                    android.widget.Toast.LENGTH_SHORT);
            return;
        }
        if (busy) return;
        if (ContainerApplication.startupError != null) {
            LaunchDiagnostics.record("Engine unavailable: " + ContainerApplication.startupError);
            return;
        }
        busy = true;
        worker.execute(() -> {
            try {
                op.run();
            } catch (Throwable error) {
                LaunchDiagnostics.failure("Operation failed", error);
            } finally {
                runOnUiThread(this::finishOperation);
            }
        });
    }

    private void finishOperation() {
        final int completedRegion = openingSucceeded ? openingRegion : -1;
        final int completedSource = openingSource;
        final boolean completedWindowed = openingWindowed;
        openingRegion = -1;
        openingSource = -1;
        openingSucceeded = false;
        busy = false;
        if (isFinishing() || isDestroyed()) return;
        getWindow().getDecorView().post(() -> {
            if (busy || isFinishing() || isDestroyed()) return;
            RegionLaunchQueue.Request request = pendingLaunches.poll();
            if (request != null) {
                if (request.target == completedRegion && request.source == completedSource && request.windowed == completedWindowed) {
                    LaunchDiagnostics.record("Repeated region launch coalesced: region=" + request.target);
                } else {
                    openRegion(request.target, request.source, request.windowed);
                }
            }
        });
    }

    private void chooseGame() {
        if (busy || !prefs.getString("game", "").isEmpty()) {
            moveTaskToBack(true);
            return;
        }
        // WARN-03 FIX: getInstalledApplications() can be slow on devices with many apps
        // and must NOT run on the main thread to avoid an ANR. Move it to the worker thread.
        busy = true;
        worker.execute(() -> {
            List<ApplicationInfo> apps = getPackageManager().getInstalledApplications(0);
            ArrayList<ApplicationInfo> choices = new ArrayList<>();
            for (ApplicationInfo a : apps) {
                if (!a.packageName.equals(getPackageName()) &&
                        getPackageManager().getLaunchIntentForPackage(a.packageName) != null &&
                        (a.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                    choices.add(a);
                }
            }
            choices.sort(Comparator.comparing(a -> a.loadLabel(getPackageManager()).toString()));
            String[] labels = new String[choices.size()];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = choices.get(i).loadLabel(getPackageManager()) + "\n" + choices.get(i).packageName;
            }
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(this)
                        .setTitle("Chọn Game Cần Đa Nhiệm")
                        .setItems(labels, (d, i) -> {
                            ApplicationInfo a = choices.get(i);
                            if (busy) return;
                            try {
                                if (!RegionGame.select(prefs, a.packageName)) {
                                    LaunchDiagnostics.record("Không lưu được game đã chọn.");
                                    return;
                                }
                                packageName = a.packageName;
                                FloatingBubbleManager.refreshCreatedRegions(getApplicationContext());

                            } catch (Exception e) {
                                LaunchDiagnostics.record(e.toString());
                            }
                        })
                        .setNegativeButton("Hủy", null)
                        .setOnDismissListener(dialog -> moveTaskToBack(true))
                        .show();
            });
        });
    }

    private void createRegion() {
        if (busy) return;
        if (packageName == null || packageName.isEmpty()) {
            LaunchDiagnostics.record("Region creation skipped: no game selected");
            return;
        }
        task(() -> {
            Set<Integer> used = new HashSet<>(regions);
            for (BUserInfo u : BlackBoxCore.get().getUsers()) used.add(u.id);
            int id = 1;
            while (used.contains(id)) id++;

            if (BlackBoxCore.get().createUser(id) == null) {
                throw new Exception("Engine chưa tạo được acc. Thử khởi động lại app.");
            }
            Set<String> saved = new HashSet<>();
            for (int existing : regions) saved.add(String.valueOf(existing));
            saved.add(String.valueOf(id));
            if (!prefs.edit().putStringSet("regions", saved).putString(RegionGame.key(id), packageName).commit()) {
                throw new Exception("Không lưu được danh sách acc.");
            }
            regions.add(id);
            runOnUiThread(() -> FloatingBubbleManager.refreshCreatedRegions(getApplicationContext()));
            try {
                RegionGoogleServices.prepare(id);
            } catch (Throwable t) {
                LaunchDiagnostics.record("Tự động thiết lập dịch vụ acc " + id + ": " + t.getMessage());
            }

        });
    }

    private boolean isGameRunning(String game, int id) throws Exception {
        RunningAppProcessInfo processes = BlackBoxCore.getBActivityManager().getRunningAppProcesses(game, id);
        if (processes == null) throw new IllegalStateException("Cannot query region processes");
        return !processes.mAppProcessInfoList.isEmpty();
    }

    private boolean hasRunningGame(String game) throws Exception {
        for (int id : regions) {
            if (game.equals(RegionGame.get(prefs, id)) && isGameRunning(game, id)) return true;
        }
        return false;
    }

    private void openRegion(int id) {
        openRegion(id, -1);
    }

    private void openRegion(int id, int sourceRegion) { openRegion(id, sourceRegion, false); }

    private void openRegion(int id, int sourceRegion, boolean windowed) {
        if (id <= 0 || !regions.contains(id)) {
            LaunchDiagnostics.record("Region launch skipped: unknown region " + id);
            return;
        }
        if (busy) {
            pendingLaunches.offer(id, sourceRegion, windowed);
            LaunchDiagnostics.record("Region launch queued: region=" + id + "; source=" + sourceRegion);
            return;
        }
        if (ContainerApplication.startupError != null) {
            LaunchDiagnostics.record("Engine unavailable: " + ContainerApplication.startupError);
            return;
        }
        pendingLaunches.clear();
        openingRegion = id;
        openingSource = sourceRegion;
        openingWindowed = windowed;
        openingSucceeded = false;
        task(() -> {
            doOpenRegion(id, sourceRegion, windowed);
            openingSucceeded = true;
        });
    }

    @SuppressWarnings("deprecation")
    private void doOpenRegion(int id, int sourceRegion, boolean windowed) throws Exception {
        if (DataBackupManager.areRegionsSuspended()) {
            throw new IllegalStateException("Đang sao lưu hoặc khôi phục dữ liệu vùng.");
        }
        FloatingBubbleManager.awaitRegionStop(id);
        if (sourceRegion > 0 && sourceRegion != id) FloatingBubbleManager.awaitRegionStop(sourceRegion);
        if (DataBackupManager.areRegionsSuspended()) {
            throw new IllegalStateException("Đang sao lưu hoặc khôi phục dữ liệu vùng.");
        }
        String packageName = RegionGame.get(prefs, id);
        if (packageName.isEmpty()) throw new IllegalStateException("Hãy chọn game trước.");
        LaunchDiagnostics.record("Launch requested: " + packageName + "; region=" + id);
        BlackBoxCore core = BlackBoxCore.get();

        if (top.niunaijun.blackbox.utils.compat.AntGoogleServicesRoute.requiresGoogle(packageName)) {
            if (!core.isInstalled(RegionGoogleServices.GMS, id)) {
                RegionGoogleServices.prepare(id);
            }
        }

        if (!core.isInstalled(packageName, id)) {
            InstallResult result = core.installPackageAsUser(packageName, id);
            if (result == null || !result.success) {
                throw new Exception(result == null ? "Engine không trả kết quả nhập game" : result.msg);
            }
            if (!core.isInstalled(packageName, id)) {
                throw new Exception("Chưa tìm thấy game sau khi nhập.");
            }
        }

        boolean gameRunning = hasRunningGame(packageName);
        if (!gameRunning) {
            int migrated = 0;
            for (int existing : new TreeSet<>(regions)) {
                if (packageName.equals(RegionGame.get(prefs, existing))) {
                    migrated += BEnvironment.migrateRegionAssets(packageName, existing);
                }
            }
            LaunchDiagnostics.record("Shared assets migrated: " + migrated);
        }

        if (SharedGameStartup.isSupportedPackage(packageName) && !isGameRunning(packageName, id)) {
            boolean ready = false;
            try {
                PackageInfo game = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, 0, id);
                if (game != null && game.versionCode == SharedGameStartup.VERIFIED_APK_VERSION) {
                    ready = SharedGameStartup.prepare(packageName, id, gameRunning);
                    LaunchDiagnostics.record("Shared assets ready for region " + id + ": " + ready);
                }
            } catch (Exception e) {
                LaunchDiagnostics.record("Shared asset bootstrap: " + e.getClass().getSimpleName());
            }
            if (gameRunning && !ready) {
                throw new Exception("Tài nguyên dùng chung chưa sẵn sàng. Hãy đợi game tải xong hoặc dừng các vùng đang chạy rồi thử lại.");
            }
        }

        if (sourceRegion > 0 && sourceRegion != id && regions.contains(sourceRegion)) {
            if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(sourceRegion)) {
                vn.antcontainer.virtualdisplay.RegionFullscreenActivity.closeAndAwait(sourceRegion);
            }
            if (vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(sourceRegion)) {
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.closeAndAwait(sourceRegion);
            }
            String sourcePackage = RegionGame.get(prefs, sourceRegion);
            core.stopPackage(sourcePackage, sourceRegion);
            long deadline = android.os.SystemClock.uptimeMillis() + 2500;
            while (isGameRunning(sourcePackage, sourceRegion) && android.os.SystemClock.uptimeMillis() < deadline) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            RegionGoogleServices.stopForRegion(sourceRegion);
            BEnvironment.trimRegionLogs(sourcePackage, sourceRegion);
            runOnUiThread(() -> FloatingBubbleManager.regionStopped(this, sourceRegion, -1));
            LaunchDiagnostics.record("Stopped source region before switching: " + sourceRegion);
        }

        LaunchDiagnostics.record("Region launch: region=" + id
                + "; windowed=" + windowed);
        FloatingBubbleManager.beginRegionLaunch(id);

        boolean canUseVirtualDisplay = windowed || android.provider.Settings.canDrawOverlays(this);
        boolean adbConnected = vn.antcontainer.adb.LocalAdbClient.getInstance().isConnected();
        if (!adbConnected && canUseVirtualDisplay) {
            LaunchDiagnostics.record("ADB disconnected before region launch -> attempting auto-connect (region=" + id + ")");
            adbConnected = vn.antcontainer.adb.AdbManagerDialog.ensureConnectedForLaunch(this);
            LaunchDiagnostics.record("ADB auto-connect before region launch: connected=" + adbConnected + "; region=" + id);
        }
        if (adbConnected && canUseVirtualDisplay) {
            final boolean startFullscreen = !windowed;
            runOnUiThread(() -> {
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.show(
                        getApplicationContext(), id, packageName, startFullscreen);
                safeDismissTask();
            });
            LaunchDiagnostics.record("Region launch routed: region=" + id
                    + "; fullscreen=" + startFullscreen);
            return;
        }
        if (!adbConnected) {
            LaunchDiagnostics.record("ADB disconnected: skipping VirtualDisplay, launching fullscreen for region=" + id);
        }

        if (!core.launchApk(packageName, id,
                top.niunaijun.blackbox.utils.compat.FreeformLaunchCompat.createRegionLaunch(
                        WindowBoundsReceiver.screenBounds(this)))) {
            throw new Exception("Không mở được game. Cần kiểm tra log trên thiết bị.");
        }
        String regionName = prefs.getString("name_" + id, "ACC " + id);
        FloatingBubbleManager.registerWindow(this, id, -1, packageName, regionName, false);
        FloatingBubbleManager.activateWindow(getApplicationContext(), id, -1);
        LaunchDiagnostics.record("Launch command sent successfully");
    }

    private void showDiagnostics() {
        if (isFinishing() || isDestroyed()) return;
        DiagnosticsDialog.show(this, packageName, () -> {
            if (!isFinishing() && !isDestroyed()) {
                moveTaskToBack(true);
            }
        });
    }

    private void showAdbManager() {
        if (isFinishing() || isDestroyed()) return;
        vn.antcontainer.adb.AdbManagerDialog.show(this);
    }

    static boolean renameRegion(Context context, int id, String name) {
        SharedPreferences prefs = context.getSharedPreferences("regions_v1", MODE_PRIVATE);
        if (name.isEmpty() || !prefs.getStringSet("regions", Collections.emptySet()).contains(String.valueOf(id))) {
            return false;
        }
        if (!prefs.edit().putString("name_" + id, name).commit()) return false;
        FloatingBubbleManager.publishRegionTitle(context, id, name);
        updateShortcutIfExists(context, id, name);
        return true;
    }

    private void confirmDeleteRegion(int id) {
        if (busy || id <= 0 || !regions.contains(id)) return;
        String name = prefs.getString("name_" + id, "ACC " + id);
        new AlertDialog.Builder(this)
                .setTitle("Xác Nhận Xóa Vùng " + name + "?")
                .setMessage("Dữ liệu game và tài khoản trong vùng này sẽ bị xóa vĩnh viễn. Các vùng khác và game bên ngoài không bị ảnh hưởng.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xóa vùng", (dialog, which) -> task(() -> {
                    String packageName = RegionGame.get(prefs, id);
                    LaunchDiagnostics.record("Delete region requested: " + id);
                    RegionDeletion.run(id, new HashSet<>(regions),
                            target -> {
                                if (!packageName.isEmpty()) {
                                    BlackBoxCore.get().stopPackage(packageName, target);
                                    if (!hasRunningGame(packageName)) {
                                        BEnvironment.migrateRegionAssets(packageName, target);
                                    }
                                }
                                top.niunaijun.blackbox.fake.frameworks.BUserManager.get().deleteUserChecked(target);
                            },
                            target -> {
                                Set<String> saved = new HashSet<>();
                                for (int existing : regions) {
                                    if (existing != target) saved.add(String.valueOf(existing));
                                }
                                List<Integer> prunedOrder = RegionOrder.removeRegion(RegionOrder.load(prefs), target);
                                String encodedOrder = RegionOrder.serialize(prunedOrder);
                                SharedPreferences.Editor editor = prefs.edit()
                                        .putStringSet("regions", saved)
                                        .remove("name_" + target)
                                        .remove(RegionGame.key(target))
                                        .remove(RegionWindowPlacement.key(target));
                                if (encodedOrder.isEmpty()) {
                                    editor.remove(RegionOrder.KEY_REGION_ORDER);
                                } else {
                                    editor.putString(RegionOrder.KEY_REGION_ORDER, encodedOrder);
                                }
                                if (!editor.commit()) {
                                    throw new Exception("Chưa lưu được danh sách vùng sau khi xóa.");
                                }
                            });
                    regions.remove(Integer.valueOf(id));
                    runOnUiThread(() -> {
                        FloatingBubbleManager.unregisterWindow(this, id, -1);
                        FloatingBubbleManager.refreshCreatedRegions(getApplicationContext());
                    });
                    removeShortcutIfExists(id);
                    LaunchDiagnostics.record("Delete region completed: " + id);

                }))
                .setOnDismissListener(dialog -> moveTaskToBack(true))
                .show();
    }

    private Bitmap createShortcutBitmap(int regionId, String regionName) {
        String packageName = RegionGame.get(prefs, regionId);
        int size = 192;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        // 1. Get base game icon or app icon
        Drawable baseIcon = null;
        if (packageName != null && !packageName.isEmpty()) {
            try {
                baseIcon = getPackageManager().getApplicationIcon(packageName);
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "shortcut_pkg_icon",
                        "Shortcut fallback from game icon (" + packageName + "): " + t.getClass().getSimpleName(),
                        30_000L);
            }
        }
        if (baseIcon == null) {
            try {
                baseIcon = getApplicationInfo().loadIcon(getPackageManager());
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "shortcut_app_icon",
                        "Shortcut fallback from app icon: " + t.getClass().getSimpleName(),
                        30_000L);
            }
        }

        if (baseIcon != null) {
            baseIcon.setBounds(0, 0, size, size);
            baseIcon.draw(canvas);
        } else {
            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgPaint.setColor(Color.parseColor("#0F172A"));
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint);

            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(64);
            textPaint.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textY = (size / 2f) - (fm.ascent + fm.descent) / 2f;
            canvas.drawText("🐜", size / 2f, textY, textPaint);
        }

        // 2. Draw circular badge at bottom-right corner
        float badgeRadius = 38f;
        float cx = size - badgeRadius - 4f;
        float cy = size - badgeRadius - 4f;

        // Shadow under badge
        Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadowPaint.setColor(Color.argb(90, 0, 0, 0));
        canvas.drawCircle(cx, cy + 3f, badgeRadius, shadowPaint);

        // Badge background
        Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgeBg.setColor(Color.parseColor("#0284C7"));
        badgeBg.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, badgeRadius, badgeBg);

        // White border
        Paint badgeBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgeBorder.setColor(Color.WHITE);
        badgeBorder.setStyle(Paint.Style.STROKE);
        badgeBorder.setStrokeWidth(4.5f);
        canvas.drawCircle(cx, cy, badgeRadius, badgeBorder);

        // Text inside badge (Region ID)
        Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setTextSize(badgeRadius * 1.2f);
        Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
        float textY = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(String.valueOf(regionId), cx, textY, badgeTextPaint);

        return bitmap;
    }

    @SuppressWarnings("deprecation")
    private void createShortcut(int regionId) {
        String regionName = prefs.getString("name_" + regionId, "ACC " + regionId);
        Bitmap iconBitmap = createShortcutBitmap(regionId, regionName);

        Intent launchIntent = regionLaunchIntent(this, regionId);

        ShortcutManager shortcutManager = getSystemService(ShortcutManager.class);
        if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported()) {
            ShortcutInfo pinShortcutInfo = new ShortcutInfo.Builder(this, "ant_shortcut_region_" + regionId)
                    .setIcon(Icon.createWithBitmap(iconBitmap))
                    .setShortLabel(regionName)
                    .setLongLabel("Mở " + regionName)
                    .setIntent(launchIntent)
                    .build();

            boolean requested = shortcutManager.requestPinShortcut(pinShortcutInfo, null);
            if (!requested) LaunchDiagnostics.record("Launcher declined shortcut request");
            return;
        }

        // Fallback for older launcher APIs
        try {
            Intent addIntent = new Intent();
            addIntent.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launchIntent);
            addIntent.putExtra(Intent.EXTRA_SHORTCUT_NAME, regionName);
            addIntent.putExtra(Intent.EXTRA_SHORTCUT_ICON, iconBitmap);
            addIntent.putExtra("duplicate", false);
            addIntent.setAction("com.android.launcher.action.INSTALL_SHORTCUT");
            sendBroadcast(addIntent);

        } catch (Throwable error) {
            LaunchDiagnostics.failure("Shortcut creation failed", error);
        }
    }

    private static void updateShortcutIfExists(Context context, int id, String newName) {
        try {
            ShortcutManager shortcuts = context.getSystemService(ShortcutManager.class);
            if (shortcuts != null) {
                ShortcutInfo update = new ShortcutInfo.Builder(context, "ant_shortcut_region_" + id)
                        .setShortLabel(newName)
                        .setLongLabel("Mở " + newName)
                        .build();
                shortcuts.updateShortcuts(Collections.singletonList(update));
            }
        } catch (RuntimeException err) {
            LaunchDiagnostics.record("Shortcut update failed for region=" + id + ": " + err.getClass().getSimpleName());
        }
    }

    private void removeShortcutIfExists(int id) {
        try {
            ShortcutManager shortcutManager = getSystemService(ShortcutManager.class);
            if (shortcutManager != null) {
                shortcutManager.disableShortcuts(
                        Collections.singletonList("ant_shortcut_region_" + id),
                        "Vùng này đã bị xóa."
                );
            }
        } catch (Throwable err) {
            LaunchDiagnostics.record("Shortcut disable failed for region=" + id + ": " + err.getClass().getSimpleName());
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow top =
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.getTopActiveWindow();
        // Any non-minimized region window on screen owns the Back key,
        // not just a maximized one: with a windowed region open, Back
        // previously fell through to the activity default and never
        // reached the game. (getTopActiveWindow already skips
        // minimized windows.)
        if (top != null) {
            vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge.Client bridge = top.getTouchBridge();
            if (bridge != null && !bridge.isClosed()) {
                bridge.sendKeyEvent(KeyEvent.KEYCODE_BACK);
                return;
            }
            int displayId = top.getDisplayId();
            if (displayId > 0) {
                vn.antcontainer.adb.LocalAdbClient.getInstance().keyevent(displayId, KeyEvent.KEYCODE_BACK);
                return;
            }
        }
        super.onBackPressed();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing() && !isChangingConfigurations()) {
            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow top =
                    vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.getTopActiveWindow();
            if (top != null && top.isMaximized()) {
                top.doMinimize();
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && isFullscreenActive()) {
            applyFullscreenImmersive(true);
            vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.applyAdbFullscreen(true);
        }
    }

    public boolean isFullscreenActive() {
        vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow top =
                vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.getTopActiveWindow();
        return top != null && top.isMaximized();
    }

    @SuppressWarnings("deprecation")
    public void applyFullscreenImmersive(boolean fullscreen) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController wic = getWindow().getInsetsController();
                if (wic != null) {
                    if (fullscreen) {
                        wic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                        wic.hide(WindowInsets.Type.statusBars());
                    } else {
                        wic.show(WindowInsets.Type.statusBars());
                    }
                }
            }
            if (fullscreen) {
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("applyFullscreenImmersive failed: " + t.getClass().getSimpleName());
        }
    }

    @Override
    protected void onDestroy() {
        if (currentActivity.get() == this) currentActivity.clear();
        worker.shutdown();
        super.onDestroy();
    }
}
