package top.niunaijun.blackbox.proxy;

import android.app.Service;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.dispatcher.AppServiceDispatcher;
import top.niunaijun.blackbox.fake.service.ActivityManagerHookPolicy;
import top.niunaijun.blackbox.proxy.record.ProxyPendingRecord;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class ProxyService extends Service {
    public static final String TAG = "StubService";
    public static final String ACTION_KEEP_ALIVE_BIND = "vn.antcontainer.action.KEEP_ALIVE_BIND";
    public static final String EXTRA_PENDING_SERVICE = "_B_|_pending_service_";
    public static final String EXTRA_PENDING_FOREGROUND = "_B_|_pending_fg_";

    private static android.os.PowerManager.WakeLock sProcWakeLock;
    private static android.net.wifi.WifiManager.WifiLock sProcWifiLock;
    private final android.os.IBinder mKeepAliveBinder = new android.os.Binder();

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        if (intent == null) return null;
        if (ACTION_KEEP_ALIVE_BIND.equals(intent.getAction())) {
            acquireProcLocks();
            return mKeepAliveBinder;
        }
        IBinder binder = AppServiceDispatcher.get().onBind(intent);
        if (binder == null && BActivityThread.getAppConfig() == null) {
            stopSelf();
        }
        return binder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        if (ACTION_KEEP_ALIVE_BIND.equals(intent.getAction())) {
            acquireProcLocks();
            return START_STICKY;
        }
        if (intent.getBooleanExtra(EXTRA_PENDING_SERVICE, false)) {
            dispatchPendingService(intent);
            return START_NOT_STICKY;
        }
        AppServiceDispatcher.get().onStartCommand(intent, flags, startId);
        return START_NOT_STICKY;
    }

    private void dispatchPendingService(Intent proxyIntent) {
        try {
            android.app.Application guestApp = BActivityThread.getApplication();
            ClassLoader loader = guestApp != null
                    ? guestApp.getClassLoader()
                    : getClassLoader();
            proxyIntent.setExtrasClassLoader(loader);
            ProxyPendingRecord record = ProxyPendingRecord.create(proxyIntent);
            if (record == null || record.mTarget == null) {
                return;
            }
            record.mTarget.setExtrasClassLoader(loader);
            android.os.Bundle outerExtras = proxyIntent.getExtras();
            if (outerExtras != null && outerExtras.size() > 4) {
                android.os.Bundle fillIn = new android.os.Bundle(outerExtras);
                for (String key : new java.util.ArrayList<>(fillIn.keySet())) {
                    if (!ActivityManagerHookPolicy.shouldMergeFillInExtraKey(key)) {
                        fillIn.remove(key);
                    }
                }
                if (!fillIn.isEmpty()) {
                    record.mTarget.putExtras(fillIn);
                }
            }
            boolean requireForeground = proxyIntent.getBooleanExtra(EXTRA_PENDING_FOREGROUND, false);
            BlackBoxCore.getBActivityManager().startService(
                    record.mTarget, record.mTarget.getType(), requireForeground, record.mUserId);
        } catch (Throwable err) {
            Slog.w(TAG, "Unable to dispatch pending service intent", err);
        }
    }

    @Override
    public void onDestroy() {
        releaseProcLocks();
        super.onDestroy();
        AppServiceDispatcher.get().onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        AppServiceDispatcher.get().onConfigurationChanged(newConfig);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AppServiceDispatcher.get().onLowMemory();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        AppServiceDispatcher.get().onTrimMemory(level);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (intent != null && ACTION_KEEP_ALIVE_BIND.equals(intent.getAction())) {
            releaseProcLocks();
            return true;
        }
        if (intent == null) return false;
        AppServiceDispatcher.get().onUnbind(intent);
        return false;
    }

    private void acquireProcLocks() {
        try {
            if (sProcWakeLock == null) {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(android.content.Context.POWER_SERVICE);
                if (pm != null) {
                    sProcWakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "AntContainer:ProcWakeLock");
                    sProcWakeLock.setReferenceCounted(false);
                }
            }
            if (sProcWakeLock != null && !sProcWakeLock.isHeld()) {
                sProcWakeLock.acquire(12 * 3600 * 1000L);
            }
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to acquire proc wake lock", error);
        }
        try {
            if (sProcWifiLock == null) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
                if (wm != null) {
                    sProcWifiLock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AntContainer:ProcWifiLock");
                    sProcWifiLock.setReferenceCounted(false);
                }
            }
            if (sProcWifiLock != null && !sProcWifiLock.isHeld()) {
                sProcWifiLock.acquire();
            }
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to acquire proc wifi lock", error);
        }
    }

    private void releaseProcLocks() {
        try {
            if (sProcWakeLock != null && sProcWakeLock.isHeld()) {
                sProcWakeLock.release();
            }
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to release proc wake lock", error);
        }
        try {
            if (sProcWifiLock != null && sProcWifiLock.isHeld()) {
                sProcWifiLock.release();
            }
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to release proc wifi lock", error);
        }
    }

    private void showNotification() {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(getApplicationContext(), getPackageName() + ".blackbox_proxy")
                .setPriority(NotificationCompat.PRIORITY_MAX);
        if (BuildCompat.isOreo()) {
            startForeground(BlackBoxCore.getHostPkg().hashCode(), builder.build());
        }
    }

    public static class P0 extends ProxyService {

    }

    public static class P1 extends ProxyService {

    }

    public static class P2 extends ProxyService {

    }

    public static class P3 extends ProxyService {

    }

    public static class P4 extends ProxyService {

    }

    public static class P5 extends ProxyService {

    }

    public static class P6 extends ProxyService {

    }

    public static class P7 extends ProxyService {

    }

    public static class P8 extends ProxyService {

    }

    public static class P9 extends ProxyService {

    }

    public static class P10 extends ProxyService {

    }

    public static class P11 extends ProxyService {

    }

    public static class P12 extends ProxyService {

    }

    public static class P13 extends ProxyService {

    }

    public static class P14 extends ProxyService {

    }

    public static class P15 extends ProxyService {

    }

    public static class P16 extends ProxyService {

    }

    public static class P17 extends ProxyService {

    }

    public static class P18 extends ProxyService {

    }

    public static class P19 extends ProxyService {

    }

    public static class P20 extends ProxyService {

    }

    public static class P21 extends ProxyService {

    }

    public static class P22 extends ProxyService {

    }

    public static class P23 extends ProxyService {

    }

    public static class P24 extends ProxyService {

    }

    public static class P25 extends ProxyService {

    }

    public static class P26 extends ProxyService {

    }

    public static class P27 extends ProxyService {

    }

    public static class P28 extends ProxyService {

    }

    public static class P29 extends ProxyService {

    }

    public static class P30 extends ProxyService {

    }

    public static class P31 extends ProxyService {

    }

    public static class P32 extends ProxyService {

    }

    public static class P33 extends ProxyService {

    }

    public static class P34 extends ProxyService {

    }

    public static class P35 extends ProxyService {

    }

    public static class P36 extends ProxyService {

    }

    public static class P37 extends ProxyService {

    }

    public static class P38 extends ProxyService {

    }

    public static class P39 extends ProxyService {

    }

    public static class P40 extends ProxyService {

    }

    public static class P41 extends ProxyService {

    }

    public static class P42 extends ProxyService {

    }

    public static class P43 extends ProxyService {

    }

    public static class P44 extends ProxyService {

    }

    public static class P45 extends ProxyService {

    }

    public static class P46 extends ProxyService {

    }

    public static class P47 extends ProxyService {

    }

    public static class P48 extends ProxyService {

    }

    public static class P49 extends ProxyService {

    }
}
