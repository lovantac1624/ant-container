package vn.antcontainer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.ProxyService;

/**
 * Dịch vụ tiền cảnh (Foreground Service) giữ cho các vùng game chạy ngầm liên tục:
 * 1. Nâng Process Priority lên mức Foreground (OOM Adj = 200), chống bị Android LMK kill.
 * 2. Ràng buộc liên kết (bindService với BIND_IMPORTANT) sang các tiến trình con (:p0, :p1...)
 *    để nâng mức ưu tiên của tiến trình game lên BOUND_FOREGROUND_SERVICE, ngăn chặn
 *    hoàn toàn cơ chế cgroup freezer của Android 13 đóng băng CPU/mạng ngầm.
 * 3. Giữ CPU luôn thức qua PARTIAL_WAKE_LOCK khi tắt màn hình hoặc chuyển app.
 * 4. Giữ kết nối mạng WiFi luôn ổn định qua WifiLock, chống ngắt kết nối game online.
 */
public final class AntKeepAliveService extends Service {
    private static final String CHANNEL_ID = "ant_keepalive_channel";
    private static final int NOTIFICATION_ID = 202611;
    private static final String PREF_KEEP_ALIVE = "keep_alive_enabled";
    private static final String KEEP_ALIVE_DISABLED_MARKER = "keep_alive_disabled";

    public static final String ACTION_START = "vn.antcontainer.action.START_KEEP_ALIVE";
    public static final String ACTION_STOP = "vn.antcontainer.action.STOP_KEEP_ALIVE";
    public static final String ACTION_TOGGLE = "vn.antcontainer.action.TOGGLE_KEEP_ALIVE";

    private static volatile boolean sIsRunning = false;
    private static PowerManager.WakeLock sWakeLock = null;
    private static WifiManager.WifiLock sWifiLock = null;

    private static final Map<Integer, ServiceConnection> sBoundConnections = new ConcurrentHashMap<>();
    private static final BProcessManagerService.ProcessLifecycleListener sProcListener =
            new BProcessManagerService.ProcessLifecycleListener() {
                @Override
                public void onProcessStarted(int bpid) {
                    if (sIsRunning) {
                        bindChildProcess(sAppContext, bpid);
                    }
                }

                @Override
                public void onProcessDied(int bpid) {
                    unbindChildProcess(sAppContext, bpid);
                }
            };
    private static volatile Context sAppContext = null;

    public static boolean isRunning() {
        return sIsRunning;
    }

    public static boolean isKeepAliveEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        return prefs.getBoolean(PREF_KEEP_ALIVE, true);
    }

    public static void setKeepAliveEnabled(Context context, boolean enabled) {
        if (context == null) return;
        context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEEP_ALIVE, enabled).apply();
        syncKeepAliveMarker(context, enabled);
    }

    private static void syncKeepAliveMarker(Context context, boolean enabled) {
        try {
            java.io.File marker = new java.io.File(context.getApplicationContext().getFilesDir(), KEEP_ALIVE_DISABLED_MARKER);
            if (enabled) {
                if (marker.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    marker.delete();
                }
            } else if (!marker.exists()) {
                //noinspection ResultOfMethodCallIgnored
                marker.createNewFile();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "keep_alive_marker",
                    "Sync keep-alive marker failed: " + t.getClass().getSimpleName(),
                    5_000L);
        }
    }

    public static void start(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(context, AntKeepAliveService.class);
            intent.setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("KeepAlive start failed: " + t.getMessage());
        }
    }

    public static void stop(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(context, AntKeepAliveService.class);
            context.stopService(intent);
        } catch (Throwable t) {
            LaunchDiagnostics.record("KeepAlive stop failed: " + t.getMessage());
        }
    }

    public static void syncState(Context context, int activeWindowsCount) {
        if (context == null) return;
        boolean enabled = isKeepAliveEnabled(context);
        syncKeepAliveMarker(context, enabled);
        if (enabled && activeWindowsCount > 0) {
            start(context);
            bindAllRunningProcesses(context.getApplicationContext());
        } else if (!enabled || activeWindowsCount <= 0) {
            unbindAllProcesses(context.getApplicationContext());
            stop(context);
        }
    }

    public static void bindChildProcess(Context context, int bpid) {
        if (context == null || bpid < 0) return;
        if (sBoundConnections.containsKey(bpid)) return;
        try {
            String serviceName = ProxyManifest.getProxyService(bpid);
            Intent intent = new Intent(ProxyService.ACTION_KEEP_ALIVE_BIND);
            intent.setComponent(new ComponentName(context, serviceName));
            ServiceConnection conn = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder service) {
                    LaunchDiagnostics.record("Child process keep-alive bound: slot=" + bpid);
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    sBoundConnections.remove(bpid);
                }
            };
            boolean ok = context.bindService(intent, conn, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
            if (ok) {
                sBoundConnections.put(bpid, conn);
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("bindChildProcess error slot=" + bpid + ": " + t.getMessage());
        }
    }

    public static void unbindChildProcess(Context context, int bpid) {
        ServiceConnection conn = sBoundConnections.remove(bpid);
        if (conn != null && context != null) {
            try {
                context.unbindService(conn);
                LaunchDiagnostics.record("Child process keep-alive unbound: slot=" + bpid);
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "keepalive_unbind_" + bpid,
                        "KeepAlive unbindChildProcess failed (slot=" + bpid + "): " + t.getMessage(),
                        10_000L);
            }
        }
    }

    private static void bindAllRunningProcesses(Context context) {
        if (context == null) return;
        try {
            List<Integer> activeSlots = BProcessManagerService.get().getRunningBpids();
            if (activeSlots != null) {
                for (int slot : activeSlots) {
                    bindChildProcess(context, slot);
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "keepalive_bind_all",
                    "KeepAlive bindAllRunningProcesses failed: " + t.getMessage(),
                    10_000L);
        }
    }

    private static void unbindAllProcesses(Context context) {
        if (context == null) return;
        for (Map.Entry<Integer, ServiceConnection> entry : sBoundConnections.entrySet()) {
            try {
                context.unbindService(entry.getValue());
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "keepalive_unbind_all",
                        "KeepAlive unbind failed (slot=" + entry.getKey() + "): " + t.getMessage(),
                        10_000L);
            }
        }
        sBoundConnections.clear();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sAppContext = getApplicationContext();
        createNotificationChannel();
        acquireLocks();
        BProcessManagerService.get().addProcessLifecycleListener(sProcListener);
        bindAllRunningProcesses(sAppContext);
        sIsRunning = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notification = buildNotification(FloatingBubbleManager.getRunningCount());
        startForeground(NOTIFICATION_ID, notification);
        acquireLocks();
        bindAllRunningProcesses(getApplicationContext());
        sIsRunning = true;
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        "Ant Container - Treo ngầm",
                        NotificationManager.IMPORTANCE_LOW
                );
                channel.setDescription("Duy trì các vùng game và Auto Clicker chạy ngầm liên tục");
                channel.enableLights(false);
                channel.enableVibration(false);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(int activeWindows) {
        Intent openAppIntent = new Intent(this, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pOpen = PendingIntent.getActivity(
                this, 0, openAppIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0
        );

        Intent stopIntent = new Intent(this, AntKeepAliveService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent pStop = PendingIntent.getService(
                this, 1, stopIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0
        );

        String title = "Ant Container: Đang treo ngầm";
        String content = activeWindows > 0
                ? "Đang giữ " + activeWindows + " vùng game & kết nối mạng liên tục"
                : "Chế độ treo ngầm đang hoạt động";

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setContentTitle(title)
                .setContentText(content)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pOpen)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Tắt treo ngầm", pStop);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.setColor(Color.parseColor("#0284C7"));
        }

        return builder.build();
    }

    @SuppressWarnings("deprecation")
    private void acquireLocks() {
        try {
            if (sWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    sWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AntContainer:KeepAliveWakeLock");
                    sWakeLock.setReferenceCounted(false);
                }
            }
            if (sWakeLock != null && !sWakeLock.isHeld()) {
                sWakeLock.acquire(12 * 3600 * 1000L); // 12 hours timeout safety
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("WakeLock acquire error: " + t.getMessage());
        }

        try {
            if (sWifiLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    sWifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AntContainer:KeepAliveWifiLock");
                    sWifiLock.setReferenceCounted(false);
                }
            }
            if (sWifiLock != null && !sWifiLock.isHeld()) {
                sWifiLock.acquire();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("WifiLock acquire error: " + t.getMessage());
        }
    }

    private void releaseLocks() {
        try {
            if (sWakeLock != null && sWakeLock.isHeld()) {
                sWakeLock.release();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "keepalive_wakelock_release",
                    "WakeLock release warning: " + t.getMessage(),
                    10_000L);
        }

        try {
            if (sWifiLock != null && sWifiLock.isHeld()) {
                sWifiLock.release();
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "keepalive_wifilock_release",
                    "WifiLock release warning: " + t.getMessage(),
                    10_000L);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDestroy() {
        sIsRunning = false;
        BProcessManagerService.get().removeProcessLifecycleListener(sProcListener);
        unbindAllProcesses(getApplicationContext());
        releaseLocks();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
