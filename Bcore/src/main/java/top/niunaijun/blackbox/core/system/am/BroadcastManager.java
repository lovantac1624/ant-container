package top.niunaijun.blackbox.core.system.am;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.pm.BPackage;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.core.system.pm.PackageMonitor;
import top.niunaijun.blackbox.entity.am.PendingResultData;
import top.niunaijun.blackbox.proxy.ProxyBroadcastReceiver;
import top.niunaijun.blackbox.proxy.record.ProxyBroadcastRecord;
import top.niunaijun.blackbox.utils.Slog;


public class BroadcastManager implements PackageMonitor {
    public static final String TAG = "BroadcastManager";

    public static final int TIMEOUT = 9000;

    public static final int MSG_TIME_OUT = 1;

    private static BroadcastManager sBroadcastManager;

    private final BActivityManagerService mAms;
    private final BPackageManagerService mPms;
    private final Map<String, List<BroadcastReceiver>> mReceivers = new HashMap<>();
    private final Map<String, PendingResultData> mReceiversData = new HashMap<>();

    private final Handler mHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            super.handleMessage(msg);
            switch (msg.what) {
                case MSG_TIME_OUT:
                    try {
                        PendingResultData data = (PendingResultData) msg.obj;
                        synchronized (mReceiversData) {
                            if (mReceiversData.get(data.mBToken) != data) break;
                            mReceiversData.remove(data.mBToken);
                        }
                        data.build().finish();
                        Slog.d(TAG, "Timeout Receiver: " + data);
                    } catch (Throwable error) {
                        Slog.w(TAG, "Unable to finish timed-out broadcast receiver", error);
                    }
                    break;
            }
        }
    };

    public static BroadcastManager startSystem(BActivityManagerService ams, BPackageManagerService pms) {
        if (sBroadcastManager == null) {
            synchronized (BroadcastManager.class) {
                if (sBroadcastManager == null) {
                    sBroadcastManager = new BroadcastManager(ams, pms);
                }
            }
        }
        return sBroadcastManager;
    }

    public BroadcastManager(BActivityManagerService ams, BPackageManagerService pms) {
        mAms = ams;
        mPms = pms;
    }

    private ProxyBroadcastReceiver mExplicitBroadcastReceiver;

    public void startup() {
        registerExplicitBroadcastReceiver();
        mPms.addPackageMonitor(this);
        List<BPackageSettings> bPackageSettings = mPms.getBPackageSettings();
        for (BPackageSettings bPackageSetting : bPackageSettings) {
            BPackage bPackage = bPackageSetting.pkg;
            registerPackage(bPackage);
        }
    }

    private void registerExplicitBroadcastReceiver() {
        synchronized (mReceivers) {
            if (mExplicitBroadcastReceiver != null) {
                return;
            }
            ProxyBroadcastReceiver receiver = new ProxyBroadcastReceiver();
            IntentFilter filter = new IntentFilter(ProxyBroadcastRecord.ACTION_EXPLICIT_BROADCAST);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                BlackBoxCore.getContext().registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                BlackBoxCore.getContext().registerReceiver(receiver, filter);
            }
            mExplicitBroadcastReceiver = receiver;
        }
    }

    private void registerPackage(BPackage bPackage) {
        synchronized (mReceivers) {
            unregisterPackage(bPackage.packageName);
            try {
                Slog.d(TAG, "register: " + bPackage.packageName + ", size: " + bPackage.receivers.size());
                for (BPackage.Activity receiver : bPackage.receivers) {
                    List<BPackage.ActivityIntentInfo> intents = receiver.intents;
                    for (BPackage.ActivityIntentInfo intent : intents) {
                        ProxyBroadcastReceiver proxyBroadcastReceiver = new ProxyBroadcastReceiver();
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            BlackBoxCore.getContext().registerReceiver(proxyBroadcastReceiver, intent.intentFilter, Context.RECEIVER_EXPORTED);
                        }else{
                            BlackBoxCore.getContext().registerReceiver(proxyBroadcastReceiver, intent.intentFilter);
                        }
                        addReceiver(bPackage.packageName, proxyBroadcastReceiver);
                    }
                }
            } catch (RuntimeException failure) {
                unregisterPackage(bPackage.packageName);
                throw failure;
            }
        }
    }

    private void addReceiver(String packageName, BroadcastReceiver receiver) {
        List<BroadcastReceiver> broadcastReceivers = mReceivers.get(packageName);
        if (broadcastReceivers == null) {
            broadcastReceivers = new ArrayList<>();
            mReceivers.put(packageName, broadcastReceivers);
        }
        broadcastReceivers.add(receiver);
    }

    public void sendBroadcast(PendingResultData pendingResultData) {
        synchronized (mReceiversData) {
            
            mReceiversData.put(pendingResultData.mBToken, pendingResultData);
            Message obtain = Message.obtain(mHandler, MSG_TIME_OUT, pendingResultData);
            mHandler.sendMessageDelayed(obtain, TIMEOUT);
        }
    }

    public void finishBroadcast(PendingResultData data) {
        synchronized (mReceiversData) {
            
            PendingResultData pending = mReceiversData.remove(data.mBToken);
            if (pending != null) mHandler.removeMessages(MSG_TIME_OUT, pending);
        }
    }

    private void unregisterPackage(String packageName) {
        List<BroadcastReceiver> receivers = mReceivers.remove(packageName);
        if (receivers == null) return;
        for (BroadcastReceiver receiver : receivers) {
            try {
                BlackBoxCore.getContext().unregisterReceiver(receiver);
            } catch (IllegalArgumentException alreadyRemoved) {
                Slog.w(TAG, "Receiver already removed: " + packageName);
            }
        }
    }

    @Override
    public void onPackageUninstalled(String packageName, boolean removeApp, int userId) {
        if (removeApp) synchronized (mReceivers) { unregisterPackage(packageName); }
    }

    @Override
    public void onPackageInstalled(String packageName, int userId) {
        synchronized (mReceivers) {
            BPackageSettings bPackageSetting = mPms.getBPackageSetting(packageName);
            if (bPackageSetting != null) {
                registerPackage(bPackageSetting.pkg);
            }
        }
    }
}
