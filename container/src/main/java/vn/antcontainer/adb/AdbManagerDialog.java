package vn.antcontainer.adb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import vn.antcontainer.AntAutoClickService;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.OverlayDisplayContext;
import vn.antcontainer.R;
import vn.antcontainer.databinding.DialogAdbGuideBinding;
import vn.antcontainer.databinding.DialogAdbManagerBinding;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

import java.io.File;
import java.lang.ref.WeakReference;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class AdbManagerDialog {

    private static final String PREFS_NAME = "regions_v1";
    private static final String KEY_ADB_EVER_PAIRED = "adb_ever_paired";
    private static final String KEY_ADB_GUIDE_SHOWN = "adb_guide_shown";
    static final int LAUNCH_PORT_PROBE_TIMEOUT_MS = 350;
    static final int LAUNCH_LOCAL_DAEMON_PROBE_TIMEOUT_MS = 200;
    static final long LAUNCH_IN_FLIGHT_CONNECT_WAIT_MS = 3_000L;
    static final long LAUNCH_IN_FLIGHT_PAIRING_WAIT_MS = 6_000L;
    static final long LAUNCH_DIRECT_CONNECT_TIMEOUT_MS = 2_500L;
    static final long LAUNCH_LOCAL_DAEMON_CONNECT_TIMEOUT_MS = 1_500L;
    static final long LAUNCH_MDNS_DISCOVERY_TIMEOUT_MS = 2_500L;
    static final long LAUNCH_PAIRING_CONNECT_TIMEOUT_MS = 6_000L;
    private static volatile boolean sStartupAutoChecked = false;
    private static WeakReference<AlertDialog> sActiveDialog = new WeakReference<>(null);

    static final class DiscoveredEndpoint {
        final String host;
        final int port;

        DiscoveredEndpoint(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    interface LaunchConnectEnv {
        boolean isMainThread();
        boolean isConnected();
        boolean isConnecting();
        boolean isPairingRunning();
        boolean awaitInFlight(long timeoutMs);
        boolean isPortOpen(String host, int port, int timeoutMs);
        boolean connectDirectAndAwait(String host, int port, long timeoutMs);
        boolean isEverPaired();
        int getRecentConnectPort();
        String getRecentConnectHost();
        DiscoveredEndpoint discoverMdnsConnect(long timeoutMs);
        boolean connectViaPairingAndAwait(int port, String host, long timeoutMs);
        void markConnected();
        void record(String message);
    }

    @SuppressWarnings("deprecation")
    public static void show(Context context) {
        if (context == null) return;

        try {
            Context appCtx = context.getApplicationContext();
            boolean canOverlay = Settings.canDrawOverlays(appCtx);
            boolean useOverlay = canOverlay
                    && (!(context instanceof Activity) || VirtualDisplayOverlayWindow.getFirstRunningRegion() > 0);
            if (!useOverlay && context instanceof Activity) {
                Activity act = (Activity) context;
                if (act.isFinishing() || act.isDestroyed()) return;
            }
            dismissActive();
            Context themedContext = useOverlay
                    ? new ContextThemeWrapper(
                            OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                            android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    : context;
            Handler handler = new Handler(Looper.getMainLooper());

            LaunchDiagnostics.record("ADB Manager dialog requested");

            DialogAdbManagerBinding binding = DialogAdbManagerBinding.inflate(LayoutInflater.from(themedContext));

            binding.tvStatus.setText(LocalAdbClient.getInstance().getStatusMessage());
            updateStatusTextColor(binding.tvStatus, LocalAdbClient.getInstance().getState());
            binding.tvLogs.setVisibility(LocalAdbClient.getInstance().isConnected() ? View.GONE : View.VISIBLE);

            boolean isA11yActive = AntAutoClickService.isRunning();
            binding.a11yBanner.setBackgroundResource(isA11yActive
                    ? R.drawable.bg_banner_a11y_on
                    : R.drawable.bg_banner_a11y_off);
            binding.tvA11yStatus.setText(isA11yActive
                    ? "⚡ Tự động bắt mã 6 số: Đang bật"
                    : "👆 Chạm để bật Tự động bắt mã (Trợ năng)");
            binding.tvA11yStatus.setTextColor(Color.parseColor(isA11yActive ? "#34D399" : "#FBBF24"));
            binding.tvA11yDesc.setVisibility(isA11yActive ? View.GONE : View.VISIBLE);
            if (!isA11yActive) {
                binding.a11yBanner.setOnClickListener(v -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(intent);
                    } catch (Throwable err) {
                        LaunchDiagnostics.record("Accessibility settings open failed: " + err.getClass().getSimpleName());
                    }
                });
            }

            boolean devEnabled = isDeveloperOptionsEnabled(appCtx);
            binding.btnOpenDevSettings.setText(devEnabled ? "📶 Gỡ lỗi Wi-Fi" : "⚙ Nhà phát triển");
            binding.btnOpenDevSettings.setOnClickListener(v -> openDeveloperOrWirelessDebugging(context));

            binding.btnToggleManualPair.setOnClickListener(v -> {
                boolean show = binding.pairCard.getVisibility() != View.VISIBLE;
                binding.pairCard.setVisibility(show ? View.VISIBLE : View.GONE);
                binding.btnToggleManualPair.setText(show
                        ? "⌨ Nhập tay ghép nối ▲"
                        : "⌨ Nhập tay ghép nối ▼");
            });

            boolean shellVdEnabled = vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.isEnabled(appCtx);
            updateShellVdToggleButton(binding.btnToggleShellVd, shellVdEnabled);
            binding.btnToggleShellVd.setOnClickListener(v -> {
                boolean next = !vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.isEnabled(appCtx);
                vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.setEnabled(appCtx, next);
                updateShellVdToggleButton(binding.btnToggleShellVd, next);
                LaunchDiagnostics.record("ShellVD preference toggled: enabled=" + next);
                OverlayDisplayContext.showToast(
                        appCtx,
                        next
                                ? "Đã BẬT VD độc lập tắt màn hình (UID 2000). Áp dụng khi mở lại vùng game."
                                : "Đã TẮT VD độc lập UID 2000 (dùng VD GPU thường). Áp dụng khi mở lại vùng game.",
                        android.widget.Toast.LENGTH_SHORT);
            });

            binding.btnProbeScreenOff.setOnClickListener(v ->
                    showScreenOffProbeMenu(themedContext, appCtx, useOverlay, handler));

            binding.btnDisconnect.setVisibility(LocalAdbClient.getInstance().isConnected() ? View.VISIBLE : View.GONE);
            binding.btnDisconnect.setOnClickListener(v -> {
                LocalAdbClient.getInstance().disconnect();
                LaunchDiagnostics.record("ADB: Disconnected manually");
            });

            final AtomicBoolean autoConnectTriggered = new AtomicBoolean(false);
            final String[] discoveredConnectHost = new String[]{ AdbMdnsDiscovery.getRecentConnectHost() };

            final AdbPairingManager.PairingCallback dialogPairingCallback = new AdbPairingManager.PairingCallback() {
                @Override
                public void onProgress(String message) {
                    LaunchDiagnostics.record("ADB: " + message);
                    binding.progressBar.setVisibility(View.VISIBLE);
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText(message);
                    binding.tvLogs.setTextColor(Color.parseColor("#38BDF8"));
                }

                @Override
                public void onSuccess(String message) {
                    LaunchDiagnostics.record("ADB SUCCESS: " + message);
                    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
                    binding.progressBar.setVisibility(View.GONE);
                    binding.btnStartPairing.setEnabled(true);
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText(message);
                    binding.tvLogs.setTextColor(Color.parseColor("#34D399"));
                }

                @Override
                public void onError(String error) {
                    LaunchDiagnostics.record("ADB ERROR: " + error);
                    binding.progressBar.setVisibility(View.GONE);
                    binding.btnStartPairing.setEnabled(true);
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText(error);
                    binding.tvLogs.setTextColor(Color.parseColor("#EF4444"));
                }
            };

            // Nếu Trợ năng hoặc mDNS vừa thấy cổng kết nối trước đó, điền sẵn và tự nối luôn nếu đã ghép nối
            int cachedConnectPort = AdbMdnsDiscovery.getRecentConnectPort();
            if (cachedConnectPort > 0) {
                binding.etConnectPort.setText(String.valueOf(cachedConnectPort));
                if (!LocalAdbClient.getInstance().isConnected()) {
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText("📡 Đã thấy cổng gỡ lỗi Wi-Fi: " + cachedConnectPort);
                    binding.tvLogs.setTextColor(Color.parseColor("#34D399"));
                    if (AdbPairingManager.hasPairedKey(appCtx)
                            && !AdbPairingManager.isOperationRunning()
                            && autoConnectTriggered.compareAndSet(false, true)) {
                        AdbPairingManager.connectOnly(appCtx, cachedConnectPort, discoveredConnectHost[0],
                                dialogPairingCallback);
                    }
                }
            }

            // Bắt đầu tự động dò tìm cổng qua mDNS
            AdbMdnsDiscovery mdns = new AdbMdnsDiscovery(appCtx);
            mdns.startDiscovery((serviceType, port, host) -> {
                if (AdbMdnsDiscovery.SERVICE_TYPE_PAIRING.equals(serviceType)) {
                    binding.etPairPort.setText(String.valueOf(port));
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText("📡 Đã nhận diện Cổng ghép nối: " + port);
                    binding.tvLogs.setTextColor(Color.parseColor("#34D399"));
                } else if (AdbMdnsDiscovery.SERVICE_TYPE_CONNECT.equals(serviceType)) {
                    discoveredConnectHost[0] = host;
                    binding.etConnectPort.setText(String.valueOf(port));
                    if (!LocalAdbClient.getInstance().isConnected()) {
                        binding.tvLogs.setVisibility(View.VISIBLE);
                        binding.tvLogs.setText("📡 Đã tìm thấy cổng gỡ lỗi Wi-Fi: " + port);
                        binding.tvLogs.setTextColor(Color.parseColor("#34D399"));
                        if (AdbPairingManager.hasPairedKey(appCtx)
                                && !AdbPairingManager.isOperationRunning()
                                && autoConnectTriggered.compareAndSet(false, true)) {
                            AdbPairingManager.connectOnly(appCtx, port, host, dialogPairingCallback);
                        }
                    }
                }
            });

            // Nhận phản hồi thời gian thực từ Trợ năng khi đang chạy ghép nối/kết nối ngầm
            AdbPairingManager.StatusObserver pairingObserver = (message, isError, isFinished) -> {
                binding.progressBar.setVisibility(isFinished ? View.GONE : View.VISIBLE);
                binding.tvLogs.setVisibility(View.VISIBLE);
                binding.tvLogs.setText(message);
                binding.tvLogs.setTextColor(Color.parseColor(
                        isError ? "#EF4444" : (isFinished ? "#34D399" : "#38BDF8")));
            };
            AdbPairingManager.addStatusObserver(pairingObserver);

            // Tạo AlertDialog không có thanh trắng hệ thống bên dưới
            AlertDialog dialog = new AlertDialog.Builder(themedContext)
                    .setView(binding.getRoot())
                    .create();
            binding.btnClose.setOnClickListener(v -> dialog.dismiss());

            try {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    if (useOverlay) {
                        dialog.getWindow().setType(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE);
                        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                    }
                }
            } catch (Throwable err) {
                LaunchDiagnostics.record("ADB dialog window config error: " + err.getClass().getSimpleName());
            }

            // Lắng nghe thay đổi trạng thái thời gian thực
            LocalAdbClient.StateListener stateListener = (state, message) -> handler.post(() -> {
                binding.tvStatus.setText(message);
                updateStatusTextColor(binding.tvStatus, state);
                boolean connected = (state == LocalAdbClient.STATE_CONNECTED);
                binding.btnDisconnect.setVisibility(connected ? View.VISIBLE : View.GONE);
                if (connected) {
                    binding.tvLogs.setVisibility(View.GONE);
                    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
                } else if (binding.tvLogs.getText().length() > 0) {
                    binding.tvLogs.setVisibility(View.VISIBLE);
                }
            });

            LocalAdbClient.getInstance().addListener(stateListener);
            dialog.setOnDismissListener(d -> {
                if (sActiveDialog.get() == dialog) {
                    sActiveDialog.clear();
                }
                mdns.stopDiscovery();
                AdbPairingManager.removeStatusObserver(pairingObserver);
                LocalAdbClient.getInstance().removeListener(stateListener);
                if (context instanceof vn.antcontainer.MainActivity) {
                    Activity act = (Activity) context;
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        act.moveTaskToBack(true);
                    }
                }
                vn.antcontainer.FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appCtx);
                handler.postDelayed(() ->
                        vn.antcontainer.FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appCtx), 180L);
            });

            // Xử lý nút kết nối nhanh 5555 (tự fallback qua cổng gỡ lỗi Wi-Fi nếu 5555 chưa mở)
            binding.btnFastConnect.setOnClickListener(v -> {
                LaunchDiagnostics.record("ADB: Fast connect 5555 requested");
                int uiConnectPort = 0;
                String uiPortText = binding.etConnectPort.getText().toString().trim();
                if (!uiPortText.isEmpty()) {
                    try {
                        uiConnectPort = Integer.parseInt(uiPortText);
                    } catch (NumberFormatException ignored) {
                    }
                }
                final int fallbackConnectPort = uiConnectPort > 0
                        ? uiConnectPort
                        : AdbMdnsDiscovery.getRecentConnectPort();
                final String fallbackHost = discoveredConnectHost[0] != null
                        ? discoveredConnectHost[0]
                        : AdbMdnsDiscovery.getRecentConnectHost();

                binding.progressBar.setVisibility(View.VISIBLE);
                binding.tvLogs.setVisibility(View.VISIBLE);
                binding.tvLogs.setText("⚡ Đang kiểm tra cổng 5555...");
                binding.tvLogs.setTextColor(Color.parseColor("#38BDF8"));

                LaunchDiagnostics.runBackground("ant-adb-fastconnect", () -> {
                    if (isTcpPortOpen("127.0.0.1", 5555, 350)) {
                        handler.post(() -> binding.progressBar.setVisibility(View.GONE));
                        LocalAdbClient.getInstance().connect(appCtx, "127.0.0.1", 5555);
                        return;
                    }
                    if (fallbackConnectPort > 0) {
                        AdbPairingManager.connectOnly(appCtx, fallbackConnectPort, fallbackHost,
                                dialogPairingCallback);
                        return;
                    }
                    if (isTcpPortOpen("127.0.0.1", 5037, 300)) {
                        handler.post(() -> binding.progressBar.setVisibility(View.GONE));
                        LocalAdbClient.getInstance().connect(appCtx, "127.0.0.1", 5037);
                        return;
                    }
                    handler.post(() -> {
                        binding.progressBar.setVisibility(View.GONE);
                        binding.tvLogs.setVisibility(View.VISIBLE);
                        binding.tvLogs.setText(
                                "Cổng 5555 chưa mở. Hãy bấm 'Gỡ lỗi Wi-Fi' để tự lấy cổng kết nối hoặc nhập tay.");
                        binding.tvLogs.setTextColor(Color.parseColor("#F59E0B"));
                    });
                });
            });

            // Xử lý nút ghép nối & kích hoạt
            binding.btnStartPairing.setOnClickListener(v -> {
                String pPortStr = binding.etPairPort.getText().toString().trim();
                String pCodeStr = binding.etPairCode.getText().toString().trim();
                String cPortStr = binding.etConnectPort.getText().toString().trim();

                if (pPortStr.isEmpty() || pCodeStr.isEmpty()) {
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText("Vui lòng nhập Cổng ghép nối và Mã 6 số!");
                    binding.tvLogs.setTextColor(Color.parseColor("#F59E0B"));
                    return;
                }

                int pPort;
                try {
                    pPort = Integer.parseInt(pPortStr);
                } catch (NumberFormatException e) {
                    binding.tvLogs.setVisibility(View.VISIBLE);
                    binding.tvLogs.setText("Cổng ghép nối không hợp lệ");
                    binding.tvLogs.setTextColor(Color.parseColor("#EF4444"));
                    return;
                }

                int cPort = 0;
                if (!cPortStr.isEmpty()) {
                    try {
                        cPort = Integer.parseInt(cPortStr);
                    } catch (NumberFormatException err) {
                        LaunchDiagnostics.record("ADB connect port invalid, using mDNS/default: " + cPortStr);
                    }
                }

                binding.progressBar.setVisibility(View.VISIBLE);
                binding.btnStartPairing.setEnabled(false);

                LaunchDiagnostics.record("ADB: Starting wireless pairing: port=" + pPort + "; connectPort=" + cPort);

                AdbPairingManager.pairAndConnect(appCtx, pPort, pCodeStr, cPort, discoveredConnectHost[0],
                        dialogPairingCallback);
            });

            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);
        } catch (Throwable t) {
            LaunchDiagnostics.record("AdbManagerDialog error: " + t.getMessage());
        }
    }

    private static void showScreenOffProbeMenu(
            Context themedContext,
            Context appCtx,
            boolean useOverlay,
            Handler handler) {
        if (!LocalAdbClient.getInstance().isConnected()) {
            OverlayDisplayContext.showToast(
                    appCtx,
                    "Hãy kết nối ADB (UID 2000) trước khi chạy test.",
                    android.widget.Toast.LENGTH_SHORT);
            return;
        }
        CharSequence[] items = new CharSequence[]{
                "⚡ Test nhanh (4 giây): Quyền Shell + VD độc lập + Tắt tấm nền (scrcpy)",
                "🔒 Test nút nguồn (10 giây): Bấm nút nguồn tắt màn hình để đo trạng thái VD"
        };
        AlertDialog menu = new AlertDialog.Builder(themedContext)
                .setTitle("Test chạy khi tắt màn hình (UID 2000)")
                .setItems(items, (d, which) -> {
                    String mode = (which == 1)
                            ? ShellDisplayProbeRunner.MODE_SLEEP
                            : ShellDisplayProbeRunner.MODE_QUICK;
                    runScreenOffProbe(themedContext, appCtx, useOverlay, handler, mode);
                })
                .setNegativeButton("Hủy", null)
                .create();
        if (useOverlay && menu.getWindow() != null) {
            menu.getWindow().setType(vn.antcontainer.AutoClickUiKit.getOverlayWindowType());
        }
        try {
            menu.show();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Screen-off probe menu failed: " + err.getMessage());
        }
    }

    private static void runScreenOffProbe(
            Context themedContext,
            Context appCtx,
            boolean useOverlay,
            Handler handler,
            String mode) {
        boolean isSleepMode = ShellDisplayProbeRunner.MODE_SLEEP.equals(mode);
        OverlayDisplayContext.showToast(
                appCtx,
                isSleepMode
                        ? "Đang đo 10 giây: HÃY BẤM NÚT NGUỒN tắt màn hình, đợi 3 giây rồi mở sáng lại!"
                        : "Đang chạy test nhanh (màn hình có thể tắt 1,8 giây rồi tự sáng lại)...",
                android.widget.Toast.LENGTH_LONG);

        LaunchDiagnostics.runBackground("ant-adb-display-probe", () -> {
            ShellDisplayProbeRunner.ProbeReport report = ShellDisplayProbeRunner.run(appCtx, mode);
            String fullText = report.summary + "\n\n" + report.rawOutput;
            handler.post(() -> {
                AlertDialog resultDialog = new AlertDialog.Builder(themedContext)
                        .setTitle("Kết quả Test Tắt Màn Hình (ADB)")
                        .setMessage(fullText)
                        .setPositiveButton("Sao chép", (d, w) -> {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                        "AntContainer ScreenOff Probe", fullText));
                                OverlayDisplayContext.showToast(appCtx, "Đã sao chép kết quả test.", android.widget.Toast.LENGTH_SHORT);
                            }
                        })
                        .setNegativeButton("Đóng", null)
                        .create();
                if (useOverlay && resultDialog.getWindow() != null) {
                    resultDialog.getWindow().setType(vn.antcontainer.AutoClickUiKit.getOverlayWindowType());
                }
                try {
                    resultDialog.show();
                } catch (Throwable err) {
                    LaunchDiagnostics.record("Screen-off probe result dialog failed: " + err.getMessage());
                }
            });
        });
    }

    private static void dismissActive() {
        AlertDialog previous = sActiveDialog.get();
        if (previous != null && previous.isShowing()) {
            try {
                previous.dismiss();
            } catch (Throwable err) {
                LaunchDiagnostics.record("AdbManagerDialog previous dismiss skipped: " + err.getClass().getSimpleName());
            }
        }
        sActiveDialog.clear();
    }

    private static void updateShellVdToggleButton(android.widget.Button btn, boolean enabled) {
        if (btn == null) return;
        btn.setText(enabled
                ? "🌙 VD chạy tắt màn hình (UID 2000): BẬT"
                : "🌙 VD chạy tắt màn hình (UID 2000): TẮT");
        btn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                Color.parseColor(enabled ? "#0F766E" : "#334155")));
    }

    private static void updateStatusTextColor(TextView tv, int state) {
        if (state == LocalAdbClient.STATE_CONNECTED) {
            tv.setTextColor(Color.parseColor("#34D399")); // Emerald 400
        } else if (state == LocalAdbClient.STATE_WAITING_AUTH) {
            tv.setTextColor(Color.parseColor("#F59E0B")); // Amber 500
        } else if (state == LocalAdbClient.STATE_CONNECTING) {
            tv.setTextColor(Color.parseColor("#38BDF8")); // Sky 400
        } else {
            tv.setTextColor(Color.parseColor("#94A3B8")); // Slate 400
        }
    }

    /**
     * Tự động kiểm tra và kết nối nhanh ADB Port 5555 khi mở Ant Container.
     * - Nếu đã mở sẵn Port 5555: tự động kết nối ngầm.
     * - Nếu đã từng ghép nối trước đó nhưng máy vừa khởi động lại / đóng 5555: thử tìm cổng mDNS để tự kích hoạt lại.
     * - Nếu là lần đầu tiên (chưa từng ghép nối): hiện hộp thoại hướng dẫn 1 lần duy nhất.
     */
    public static void autoConnectOrShowGuide(Context context) {
        if (context == null || sStartupAutoChecked) return;
        sStartupAutoChecked = true;

        final Context appCtx = context.getApplicationContext();
        final SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        final Handler handler = new Handler(Looper.getMainLooper());

        if (LocalAdbClient.getInstance().isConnected()) {
            prefs.edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
            return;
        }

        LaunchDiagnostics.runBackground("ant-adb-startup", () -> {
            if (isTcpPortOpen("127.0.0.1", 5555, 350)) {
                LaunchDiagnostics.record("ADB startup: Port 5555 is open -> auto fast-connect");
                final AtomicBoolean handled = new AtomicBoolean(false);
                final LocalAdbClient.StateListener[] listenerRef = new LocalAdbClient.StateListener[1];
                listenerRef[0] = (state, message) -> {
                    if (state == LocalAdbClient.STATE_CONNECTED && handled.compareAndSet(false, true)) {
                        LocalAdbClient.getInstance().removeListener(listenerRef[0]);
                        prefs.edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
                    } else if (state == LocalAdbClient.STATE_DISCONNECTED
                            && handled.compareAndSet(false, true)) {
                        LocalAdbClient.getInstance().removeListener(listenerRef[0]);
                    }
                };
                LocalAdbClient.getInstance().addListener(listenerRef[0]);
                LocalAdbClient.getInstance().connect(appCtx, "127.0.0.1", 5555);
                return;
            }

            boolean everPaired = prefs.getBoolean(KEY_ADB_EVER_PAIRED, false)
                    || new File(appCtx.getFilesDir(), "adb/.android/adbkey").exists();

            if (everPaired) {
                LaunchDiagnostics.record("ADB startup: Port 5555 closed, trying mDNS auto-reconnect");
                final AtomicBoolean foundConnect = new AtomicBoolean(false);
                final AdbMdnsDiscovery mdns = new AdbMdnsDiscovery(appCtx);
                mdns.startDiscovery((serviceType, port, host) -> {
                    if (AdbMdnsDiscovery.SERVICE_TYPE_CONNECT.equals(serviceType)
                            && foundConnect.compareAndSet(false, true)) {
                        mdns.stopDiscovery();
                        AdbPairingManager.connectOnly(appCtx, port, host, new AdbPairingManager.PairingCallback() {
                            @Override
                            public void onProgress(String message) {
                                LaunchDiagnostics.record("ADB startup mDNS: " + message);
                            }

                            @Override
                            public void onSuccess(String message) {
                                LaunchDiagnostics.record("ADB startup mDNS SUCCESS: " + message);
                                prefs.edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
                            }

                            @Override
                            public void onError(String error) {
                                LaunchDiagnostics.record("ADB startup mDNS error: " + error);
                            }
                        });
                    }
                });
                handler.postDelayed(() -> {
                    if (!foundConnect.get()) {
                        mdns.stopDiscovery();
                    }
                }, 2500);
                return;
            }

            if (!prefs.getBoolean(KEY_ADB_GUIDE_SHOWN, false)) {
                handler.postDelayed(() -> showFirstTimeGuideDialog(appCtx), 450);
            }
        });
    }

    /**
     * Chủ động kích hoạt và chờ kết nối ADB trong giới hạn thời gian trên luồng nền
     * trước khi quyết định mở VirtualDisplay hay fallback (phục vụ mở game từ shortcut
     * lúc cold start hoặc mở region ngay khi ADB đang bắt tay dở).
     */
    public static boolean ensureConnectedForLaunch(Context context) {
        if (context == null) return false;
        final Context appCtx = context.getApplicationContext();
        final SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return ensureConnectedForLaunch(new LaunchConnectEnv() {
            @Override
            public boolean isMainThread() {
                return Looper.myLooper() == Looper.getMainLooper();
            }

            @Override
            public boolean isConnected() {
                return LocalAdbClient.getInstance().isConnected();
            }

            @Override
            public boolean isConnecting() {
                int state = LocalAdbClient.getInstance().getState();
                return state == LocalAdbClient.STATE_CONNECTING
                        || state == LocalAdbClient.STATE_WAITING_AUTH;
            }

            @Override
            public boolean isPairingRunning() {
                return AdbPairingManager.isOperationRunning();
            }

            @Override
            public boolean awaitInFlight(long timeoutMs) {
                return awaitInFlightAdbConnection(timeoutMs);
            }

            @Override
            public boolean isPortOpen(String host, int port, int timeoutMs) {
                return isTcpPortOpen(host, port, timeoutMs);
            }

            @Override
            public boolean connectDirectAndAwait(String host, int port, long timeoutMs) {
                return connectDirectBlocking(appCtx, host, port, timeoutMs);
            }

            @Override
            public boolean isEverPaired() {
                return prefs.getBoolean(KEY_ADB_EVER_PAIRED, false)
                        || AdbPairingManager.hasPairedKey(appCtx)
                        || new File(appCtx.getFilesDir(), "adb/.android/adbkey").exists();
            }

            @Override
            public int getRecentConnectPort() {
                return AdbMdnsDiscovery.getRecentConnectPort();
            }

            @Override
            public String getRecentConnectHost() {
                return AdbMdnsDiscovery.getRecentConnectHost();
            }

            @Override
            public DiscoveredEndpoint discoverMdnsConnect(long timeoutMs) {
                return discoverMdnsConnectEndpointBlocking(appCtx, timeoutMs);
            }

            @Override
            public boolean connectViaPairingAndAwait(int port, String host, long timeoutMs) {
                return connectOnlyBlocking(appCtx, port, host, timeoutMs);
            }

            @Override
            public void markConnected() {
                sStartupAutoChecked = true;
                prefs.edit().putBoolean(KEY_ADB_EVER_PAIRED, true).apply();
            }

            @Override
            public void record(String message) {
                LaunchDiagnostics.record(message);
            }
        });
    }

    static boolean ensureConnectedForLaunch(LaunchConnectEnv env) {
        if (env == null) return false;
        if (env.isConnected()) {
            env.markConnected();
            return true;
        }
        if (env.isMainThread()) {
            env.record("ADB launch-connect skipped: called on main thread");
            return false;
        }

        if (env.isConnecting() || env.isPairingRunning()) {
            long waitMs = env.isPairingRunning()
                    ? LAUNCH_IN_FLIGHT_PAIRING_WAIT_MS
                    : LAUNCH_IN_FLIGHT_CONNECT_WAIT_MS;
            env.record("ADB launch-connect: awaiting in-flight handshake (" + waitMs + "ms)");
            if (env.awaitInFlight(waitMs) || env.isConnected()) {
                env.markConnected();
                return true;
            }
        }

        if (env.isPortOpen("127.0.0.1", 5555, LAUNCH_PORT_PROBE_TIMEOUT_MS)) {
            env.record("ADB launch-connect: Port 5555 open -> fast-connect");
            if (env.connectDirectAndAwait("127.0.0.1", 5555, LAUNCH_DIRECT_CONNECT_TIMEOUT_MS)
                    || env.isConnected()) {
                env.markConnected();
                return true;
            }
        }

        if (!env.isEverPaired()) {
            env.record("ADB launch-connect: Port 5555 closed and never paired -> skip mDNS");
            return false;
        }

        if (env.isPortOpen("127.0.0.1", 5037, LAUNCH_LOCAL_DAEMON_PROBE_TIMEOUT_MS)) {
            env.record("ADB launch-connect: Port 5037 open -> trying local ADB daemon");
            if (env.connectDirectAndAwait("127.0.0.1", 5037, LAUNCH_LOCAL_DAEMON_CONNECT_TIMEOUT_MS)
                    || env.isConnected()) {
                env.markConnected();
                return true;
            }
        }

        int recentPort = env.getRecentConnectPort();
        if (recentPort > 0) {
            String recentHost = env.getRecentConnectHost();
            env.record("ADB launch-connect: trying recent Wireless ADB port " + recentPort);
            if (env.connectViaPairingAndAwait(recentPort, recentHost, LAUNCH_PAIRING_CONNECT_TIMEOUT_MS)
                    || env.isConnected()) {
                env.markConnected();
                return true;
            }
        }

        env.record("ADB launch-connect: Port 5555 closed, discovering Wireless ADB via mDNS");
        DiscoveredEndpoint endpoint = env.discoverMdnsConnect(LAUNCH_MDNS_DISCOVERY_TIMEOUT_MS);
        if (endpoint != null && endpoint.port > 0) {
            env.record("ADB launch-connect: mDNS found "
                    + (endpoint.host != null ? endpoint.host : "127.0.0.1") + ":" + endpoint.port
                    + " -> activating 5555");
            if (env.connectViaPairingAndAwait(endpoint.port, endpoint.host, LAUNCH_PAIRING_CONNECT_TIMEOUT_MS)
                    || env.isConnected()) {
                env.markConnected();
                return true;
            }
        } else {
            env.record("ADB launch-connect: mDNS found no Wireless ADB connect port within timeout");
        }

        if (env.isConnected()) {
            env.markConnected();
            return true;
        }
        return false;
    }

    private static boolean awaitInFlightAdbConnection(long timeoutMs) {
        if (LocalAdbClient.getInstance().isConnected()) return true;
        final CountDownLatch latch = new CountDownLatch(1);
        final LocalAdbClient.StateListener listener = (state, message) -> {
            if (state == LocalAdbClient.STATE_CONNECTED) {
                latch.countDown();
            } else if (state == LocalAdbClient.STATE_DISCONNECTED && !AdbPairingManager.isOperationRunning()) {
                latch.countDown();
            }
        };
        LocalAdbClient.getInstance().addListener(listener);
        try {
            long deadline = android.os.SystemClock.uptimeMillis() + Math.max(0L, timeoutMs);
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                if (LocalAdbClient.getInstance().isConnected()) return true;
                int st = LocalAdbClient.getInstance().getState();
                if (st == LocalAdbClient.STATE_DISCONNECTED && !AdbPairingManager.isOperationRunning()) {
                    return false;
                }
                long remaining = deadline - android.os.SystemClock.uptimeMillis();
                if (remaining <= 0L) break;
                latch.await(Math.min(150L, remaining), TimeUnit.MILLISECONDS);
            }
            return LocalAdbClient.getInstance().isConnected();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LocalAdbClient.getInstance().isConnected();
        } finally {
            LocalAdbClient.getInstance().removeListener(listener);
        }
    }

    private static boolean connectDirectBlocking(Context appCtx, String host, int port, long timeoutMs) {
        if (LocalAdbClient.getInstance().isConnected()) return true;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean sawConnecting = new AtomicBoolean(false);
        final LocalAdbClient.StateListener listener = (state, message) -> {
            if (state == LocalAdbClient.STATE_CONNECTED) {
                latch.countDown();
            } else if (state == LocalAdbClient.STATE_CONNECTING
                    || state == LocalAdbClient.STATE_WAITING_AUTH) {
                sawConnecting.set(true);
            } else if (state == LocalAdbClient.STATE_DISCONNECTED && sawConnecting.get()) {
                latch.countDown();
            }
        };
        LocalAdbClient.getInstance().addListener(listener);
        try {
            LocalAdbClient.getInstance().connect(appCtx, host, port);
            if (LocalAdbClient.getInstance().isConnected()) return true;
            latch.await(Math.max(0L, timeoutMs), TimeUnit.MILLISECONDS);
            return LocalAdbClient.getInstance().isConnected();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LocalAdbClient.getInstance().isConnected();
        } finally {
            LocalAdbClient.getInstance().removeListener(listener);
        }
    }

    private static DiscoveredEndpoint discoverMdnsConnectEndpointBlocking(Context appCtx, long timeoutMs) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<DiscoveredEndpoint> found = new AtomicReference<>(null);
        final AdbMdnsDiscovery mdns = new AdbMdnsDiscovery(appCtx);
        mdns.startDiscovery((serviceType, port, host) -> {
            if (AdbMdnsDiscovery.SERVICE_TYPE_CONNECT.equals(serviceType) && port > 0) {
                if (found.compareAndSet(null, new DiscoveredEndpoint(host, port))) {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(Math.max(0L, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            mdns.stopDiscovery();
        }
        return found.get();
    }

    private static boolean connectOnlyBlocking(Context appCtx, int port, String host, long timeoutMs) {
        if (LocalAdbClient.getInstance().isConnected()) return true;
        if (AdbPairingManager.isOperationRunning()) {
            return awaitInFlightAdbConnection(timeoutMs);
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        AdbPairingManager.connectOnly(appCtx, port, host, new AdbPairingManager.PairingCallback() {
            @Override
            public void onProgress(String message) {
                LaunchDiagnostics.record("ADB launch mDNS: " + message);
            }

            @Override
            public void onSuccess(String message) {
                LaunchDiagnostics.record("ADB launch mDNS SUCCESS: " + message);
                ok.set(true);
                latch.countDown();
            }

            @Override
            public void onError(String error) {
                LaunchDiagnostics.record("ADB launch mDNS error: " + error);
                latch.countDown();
            }
        });
        try {
            latch.await(Math.max(0L, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok.get() || LocalAdbClient.getInstance().isConnected();
    }

    private static boolean isDeveloperOptionsEnabled(Context context) {
        try {
            return Settings.Global.getInt(
                    context.getContentResolver(),
                    Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                    0) == 1;
        } catch (Throwable t) {
            vn.antcontainer.LaunchDiagnostics.recordThrottled(
                    "adb_dev_opt_query",
                    "Developer options query failed: " + t.getClass().getSimpleName(),
                    30_000L);
            return false;
        }
    }

    private static void openDeveloperOrWirelessDebugging(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        boolean devEnabled = isDeveloperOptionsEnabled(appCtx);

        if (devEnabled) {
            PackageManager pm = appCtx.getPackageManager();
            Intent[] directCandidates = new Intent[] {
                    new Intent().setComponent(new ComponentName(
                            "com.android.settings",
                            "com.android.settings.Settings$WirelessDebuggingActivity")),
                    new Intent("android.settings.ADB_WIRELESS_SETTINGS")
            };
            for (Intent candidate : directCandidates) {
                try {
                    candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ResolveInfo ri = pm != null ? pm.resolveActivity(candidate, 0) : null;
                    if (ri != null && ri.activityInfo != null && ri.activityInfo.exported) {
                        context.startActivity(candidate);
                        return;
                    }
                } catch (Throwable t) {
                    vn.antcontainer.LaunchDiagnostics.recordThrottled(
                            "adb_direct_wireless_intent",
                            "Direct wireless debug activity probe failed: " + t.getClass().getSimpleName(),
                            10_000L);
                }
            }

            // Fallback an toàn: mở Nhà phát triển và tự cuộn + highlight mục Gỡ lỗi không dây (Android 11+)
            try {
                Intent devIntent = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
                devIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                Bundle args = new Bundle();
                args.putString(":settings:fragment_args_key", "toggle_adb_wireless");
                devIntent.putExtra(":settings:fragment_args_key", "toggle_adb_wireless");
                devIntent.putExtra(":settings:show_fragment_args", args);
                context.startActivity(devIntent);
                return;
            } catch (Throwable err) {
                vn.antcontainer.LaunchDiagnostics.record("Wireless debug highlight fallback failed: " + err.getClass().getSimpleName());
            }
        }

        try {
            Intent devIntent = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            devIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(devIntent);
        } catch (Throwable devErr) {
            vn.antcontainer.LaunchDiagnostics.record("Developer settings unavailable: " + devErr.getClass().getSimpleName());
            try {
                Intent aboutIntent = new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS);
                aboutIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(aboutIntent);
            } catch (Throwable aboutErr) {
                vn.antcontainer.LaunchDiagnostics.record("Device info settings unavailable: " + aboutErr.getClass().getSimpleName());
            }
        }
    }

    private static boolean isTcpPortOpen(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Throwable t) {
            android.util.Log.d("AdbManagerDialog", "TCP probe " + host + ":" + port + " closed: " + t.getMessage());
            return false;
        }
    }

    private static void showFirstTimeGuideDialog(Context appCtx) {
        try {
            if (LocalAdbClient.getInstance().isConnected()) return;
            final SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (prefs.getBoolean(KEY_ADB_GUIDE_SHOWN, false)) return;

            Context themedContext = new ContextThemeWrapper(
                    OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                    android.R.style.Theme_DeviceDefault_Dialog_Alert);
            DialogAdbGuideBinding binding = DialogAdbGuideBinding.inflate(LayoutInflater.from(themedContext));

            final AlertDialog[] dialogRef = new AlertDialog[1];

            if (AntAutoClickService.isRunning()) {
                binding.btnA11yGuide.setVisibility(View.GONE);
            } else {
                binding.btnA11yGuide.setOnClickListener(v -> {
                    prefs.edit().putBoolean(KEY_ADB_GUIDE_SHOWN, true).apply();
                    try {
                        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        appCtx.startActivity(intent);
                    } catch (Throwable err) {
                        LaunchDiagnostics.record("Accessibility settings open failed: " + err.getClass().getSimpleName());
                    }
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                });
            }

            binding.btnOpenAdbManager.setOnClickListener(v -> {
                prefs.edit().putBoolean(KEY_ADB_GUIDE_SHOWN, true).apply();
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                show(appCtx);
            });

            AlertDialog dialog = new AlertDialog.Builder(themedContext)
                    .setView(binding.getRoot())
                    .setNegativeButton("Để sau", (d, w) -> prefs.edit().putBoolean(KEY_ADB_GUIDE_SHOWN, true).apply())
                    .create();
            dialogRef[0] = dialog;
            dialog.setOnCancelListener(d -> prefs.edit().putBoolean(KEY_ADB_GUIDE_SHOWN, true).apply());

            try {
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                }
            } catch (Throwable err) {
                LaunchDiagnostics.record("ADB guide overlay window error: " + err.getClass().getSimpleName());
            }

            dialog.show();
        } catch (Throwable t) {
            LaunchDiagnostics.record("showFirstTimeGuideDialog error: " + t.getMessage());
        }
    }
}
