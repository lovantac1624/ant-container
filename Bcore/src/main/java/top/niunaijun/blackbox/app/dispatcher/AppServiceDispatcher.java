package top.niunaijun.blackbox.app.dispatcher;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.IBinder;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.ServiceRecord;
import top.niunaijun.blackbox.entity.UnbindRecord;
import top.niunaijun.blackbox.proxy.record.ProxyServiceRecord;

import static android.app.Service.START_NOT_STICKY;



public class AppServiceDispatcher {
    public static final String TAG = "AppServiceDispatcher";

    private static final AppServiceDispatcher sServiceDispatcher = new AppServiceDispatcher();

    private Map<Intent.FilterComparison, ServiceRecord> mService = new HashMap<>();

    public static AppServiceDispatcher get() {
        return sServiceDispatcher;
    }

    private final Handler mHandler = BlackBoxCore.get().getHandler();

    public IBinder onBind(Intent proxyIntent) {
        ProxyServiceRecord serviceRecord = ProxyServiceRecord.create(proxyIntent);
        Intent intent = serviceRecord.mServiceIntent;
        ServiceInfo serviceInfo = serviceRecord.mServiceInfo;

        if (intent == null || serviceInfo == null)
            return null;



        Service service = getOrCreateService(serviceRecord);
        if (service == null) {
            BActivityThread.reportBindDiagnostic("Service unavailable for bind: " + serviceInfo.packageName + "/" + serviceInfo.name
                    + "; region=" + serviceRecord.mUserId);
            return null;
        }
        intent.setExtrasClassLoader(service.getClassLoader());

        ServiceRecord record = findRecord(intent);
        record.incrementAndGetBindCount(intent);
        if (record.hasBinder(intent)) {
            if (record.isRebind()) {
                service.onRebind(intent);
                record.setRebind(false);
            }
            return record.getBinder(intent);
        }

        try {
            IBinder iBinder = service.onBind(intent);
            String descriptor;
            try { descriptor = iBinder == null ? "<null-binder>" : iBinder.getInterfaceDescriptor(); }
            catch (android.os.RemoteException unavailable) { descriptor = "unavailable"; }
            BActivityThread.reportBindDiagnostic("Service binder returned: " + serviceInfo.name
                    + "; binderPresent=" + (iBinder != null) + "; descriptor=" + descriptor
                    + "; binderClass=" + (iBinder == null ? "none" : iBinder.getClass().getName())
                    + "; region=" + serviceRecord.mUserId);
            if (iBinder == null) return null;
            record.addBinder(intent, iBinder);
            return iBinder;
        } catch (Throwable e) {
            BActivityThread.reportBindDiagnostic("Service binding failed: " + serviceInfo.name + "; "
                    + top.niunaijun.blackbox.utils.compat.SafeFailureTrace.format(e));
            e.printStackTrace();
        }
        return null;
    }

    public int onStartCommand(Intent proxyIntent, int flags, int startId) {
        ProxyServiceRecord stubRecord = ProxyServiceRecord.create(proxyIntent);
        if (stubRecord.mServiceIntent == null || stubRecord.mServiceInfo == null) {
            return START_NOT_STICKY;
        }


        Service service = getOrCreateService(stubRecord);
        if (service == null)
            return START_NOT_STICKY;
        stubRecord.mServiceIntent.setExtrasClassLoader(service.getClassLoader());
        ServiceRecord record = findRecord(stubRecord.mServiceIntent);
        record.setStartId(stubRecord.mStartId);
        try {
            String opAction = stubRecord.mServiceIntent.getAction();
            if (stubRecord.mServiceInfo.name != null
                    && stubRecord.mServiceInfo.name.endsWith("IntentOperationService")
                    && !"com.google.android.chimera.container.IntentOperationService.MODULE_SPECIFIC".equals(opAction)
                    && !"com.google.android.chimera.container.IntentOperationService.NO_OP".equals(opAction)
                    && !"com.google.android.gms.chimera.debug.WRITE_JOURNAL_UPDATE_ACTION".equals(opAction)
                    && !"com.google.android.gms.update.INSTALLATION_EVENT".equals(opAction)
                    && top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                            BlackBoxCore.getHostPkg(), stubRecord.mServiceInfo.packageName)) {
                BActivityThread.reportBindDiagnostic("Google intent operation: service="
                        + stubRecord.mServiceInfo.name + "; action=" + opAction);
            }
            int i = service.onStartCommand(stubRecord.mServiceIntent, flags, stubRecord.mStartId);
            BlackBoxCore.getBActivityManager().onStartCommand(proxyIntent, stubRecord.mUserId);
            return i;
        } catch (Throwable e) {
            BActivityThread.reportBindDiagnostic("Service onStartCommand failed: " + stubRecord.mServiceInfo.name
                    + "; " + top.niunaijun.blackbox.utils.compat.SafeFailureTrace.format(e));
            e.printStackTrace();
        }
        return START_NOT_STICKY;
    }

    public void onDestroy() {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onDestroy();
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
        mService.clear();

    }

    public void onConfigurationChanged(Configuration newConfig) {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onConfigurationChanged(newConfig);
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }

    }

    public void onLowMemory() {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onLowMemory();
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }

    }

    public void onTrimMemory(int level) {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onTrimMemory(level);
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
        
    }

    public boolean onUnbind(Intent proxyIntent) {
        ProxyServiceRecord stubRecord = ProxyServiceRecord.create(proxyIntent);
        if (stubRecord.mServiceIntent == null || stubRecord.mServiceInfo == null) {
            return false;
        }
        Intent intent = stubRecord.mServiceIntent;

        try {
            UnbindRecord unbindRecord = BlackBoxCore.getBActivityManager().onServiceUnbind(proxyIntent, BlackBoxCore.getUserId());
            if (unbindRecord == null)
                return false;

            Service service = getOrCreateService(stubRecord);
            if (service == null)
                return false;

            stubRecord.mServiceIntent.setExtrasClassLoader(service.getClassLoader());

            ServiceRecord record = findRecord(intent);

            boolean destroy = unbindRecord.getStartId() == 0;
            if (destroy || record.decreaseConnectionCount(intent)) {
                boolean b = service.onUnbind(intent);
                if (destroy) {
                    service.onDestroy();
                    BlackBoxCore.getBActivityManager().onServiceDestroy(proxyIntent, BlackBoxCore.getUserId());
                    mService.remove(new Intent.FilterComparison(intent));
                }
                record.setRebind(true);

            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return false;
    }

    public IBinder peekService(Intent intent) {
        ServiceRecord record = findRecord(intent);
        if (record == null) {
            return null;
        }
        return record.getBinder(intent);
    }

    public void stopService(Intent intent) {
        if (intent == null)
            return;
        ServiceRecord record = findRecord(intent);
        if (record == null)
            return;
        if (record.getService() != null) {
            boolean destroy = record.getStartId() > 0;
            try {
                if (destroy) {
                    mHandler.post(() -> record.getService().onDestroy());
                    BlackBoxCore.getBActivityManager().onServiceDestroy(intent, BlackBoxCore.getUserId());
                    mService.remove(new Intent.FilterComparison(intent));
                }
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }
    }

    private ServiceRecord findRecord(Intent intent) {
        return mService.get(new Intent.FilterComparison(intent));
    }

    private Service getOrCreateService(ProxyServiceRecord proxyServiceRecord) {
        Intent intent = proxyServiceRecord.mServiceIntent;
        ServiceInfo serviceInfo = proxyServiceRecord.mServiceInfo;
        IBinder token = proxyServiceRecord.mToken;
        // Android may recreate a proxy service from its saved Intent without first
        // visiting our process-init provider. Activity launches already recover this case.
        if (BActivityThread.getAppConfig() == null) {
            BActivityThread.reportBindDiagnostic("Recovering service process: package=" + serviceInfo.packageName
                    + "; process=" + serviceInfo.processName + "; region=" + proxyServiceRecord.mUserId);
            BlackBoxCore.getBActivityManager().restartProcess(serviceInfo.packageName,
                    serviceInfo.processName, proxyServiceRecord.mUserId);
        }
        top.niunaijun.blackbox.entity.AppConfig config = BActivityThread.getAppConfig();
        if (config == null || config.userId != proxyServiceRecord.mUserId
                || !serviceInfo.packageName.equals(config.packageName)
                || !java.util.Objects.equals(serviceInfo.processName, config.processName)) {
            BActivityThread.reportBindDiagnostic("Service process identity unavailable/mismatched: expected="
                    + serviceInfo.packageName + "/" + serviceInfo.processName + "; region=" + proxyServiceRecord.mUserId
                    + "; actual=" + (config == null ? "unconfigured" : config.packageName + "/" + config.processName + "; region=" + config.userId));
            return null;
        }

        ServiceRecord record = findRecord(intent);
        if (record != null && record.getService() != null) {
            return record.getService();
        }
        Service service = BlackBoxCore.currentActivityThread().createService(serviceInfo, token);
        if (service == null)
            return null;
        record = new ServiceRecord();
        record.setService(service);
        mService.put(new Intent.FilterComparison(intent), record);
        return service;
    }
}
