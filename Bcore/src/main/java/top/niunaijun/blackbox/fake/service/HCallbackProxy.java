package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Message;
import android.util.Log;

import androidx.annotation.NonNull;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import black.android.app.ActivityThreadActivityClientRecordContext;
import black.android.app.BRActivityClient;
import black.android.app.BRActivityClientActivityClientControllerSingleton;
import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityThread;
import black.android.app.BRActivityThreadActivityClientRecord;
import black.android.app.BRActivityThreadCreateServiceData;
import black.android.app.BRActivityThreadH;
import black.android.app.BRIActivityManager;
import black.android.app.servertransaction.BRClientTransaction;
import black.android.app.servertransaction.BRLaunchActivityItem;
import black.android.app.servertransaction.LaunchActivityItemContext;
import black.android.os.BRHandler;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyActivityRecord;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.GamePackages;



public class HCallbackProxy implements IInjectHook, Handler.Callback {
    public static final String TAG = "HCallbackStub";
    private Handler.Callback mOtherCallback;
    private AtomicBoolean mBeing = new AtomicBoolean(false);

    private Handler.Callback getHCallback() {
        return BRHandler.get(getH()).mCallback();
    }

    private Handler getH() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mH();
    }

    @Override
    public void injectHook() {
        mOtherCallback = getHCallback();
        if (mOtherCallback != null && (mOtherCallback == this || mOtherCallback.getClass().getName().equals(this.getClass().getName()))) {
            mOtherCallback = null;
        }
        BRHandler.get(getH())._set_mCallback(this);
    }

    @Override
    public boolean isBadEnv() {
        Handler.Callback hCallback = getHCallback();
        return hCallback != null && hCallback != this;
    }

    @Override
    public boolean handleMessage(@NonNull Message msg) {
        if (!mBeing.getAndSet(true)) {
            try {
                if (BuildCompat.isPie()) {
                    if (msg.what == BRActivityThreadH.get().EXECUTE_TRANSACTION()) {
                        if (handleLaunchActivity(msg.obj)) {
                            getH().sendMessageAtFrontOfQueue(Message.obtain(msg));
                            return true;
                        }
                    }
                } else {
                    if (msg.what == BRActivityThreadH.get().LAUNCH_ACTIVITY()) {
                        if (handleLaunchActivity(msg.obj)) {
                            getH().sendMessageAtFrontOfQueue(Message.obtain(msg));
                            return true;
                        }
                    }
                }
                if (msg.what == BRActivityThreadH.get().CREATE_SERVICE()) {
                    return handleCreateService(msg.obj);
                }
                if (mOtherCallback != null) {
                    return mOtherCallback.handleMessage(msg);
                }
                return false;
            } finally {
                mBeing.set(false);
            }
        }
        return false;
    }

    private Object getLaunchActivityItem(Object clientTransaction) {
        List<Object> mActivityCallbacks = BRClientTransaction.get(clientTransaction).mActivityCallbacks();

        if (mActivityCallbacks == null) {
            Slog.e(TAG, "mActivityCallbacks is null for clientTransaction: " + clientTransaction);
            return null;
        }

        for (Object obj : mActivityCallbacks) {
            if ("android.app.servertransaction.ActivityResultItem".equals(obj.getClass().getName())) {
                traceGameActivityResults(clientTransaction, obj);
            }
            if (BRLaunchActivityItem.getRealClass().getName().equals(obj.getClass().getCanonicalName())) {
                return obj;
            }
        }
        return null;
    }

    private void traceGameActivityResults(Object transaction, Object item) {
        if (!"vn.antcontainer.experimental".equals(BlackBoxCore.getHostPkg())
                || !GamePackages.isAntLegion(BActivityThread.getAppPackageName())) return;
        try {
            android.app.Activity receiver = BActivityThread.getActivityByToken(
                    BRClientTransaction.get(transaction).mActivityToken());
            List<?> results = top.niunaijun.blackbox.utils.Reflector.with(item).field("mResultInfoList").get();
            if (results == null) return;
            for (Object result : results) {
                int request = top.niunaijun.blackbox.utils.Reflector.with(result).field("mRequestCode").get();
                if (request != 60000 && request != 60001 && request != 9003) continue;
                int code = top.niunaijun.blackbox.utils.Reflector.with(result).field("mResultCode").get();
                Object who = top.niunaijun.blackbox.utils.Reflector.with(result).field("mResultWho").get();
                Intent data = null;
                int extraCount = -1;
                String extraSchema = "";
                try {
                    data = top.niunaijun.blackbox.utils.Reflector.with(result).field("mData").get();
                    if (data != null) {
                        android.app.Application guestApp = BActivityThread.getApplication();
                        if (guestApp != null && guestApp.getClassLoader() != null) {
                            data.setExtrasClassLoader(guestApp.getClassLoader());
                        }
                        android.os.Bundle extras = data.getExtras();
                        extraCount = extras != null ? extras.size() : 0;
                        extraSchema = describeBundleSchema(extras);
                    }
                } catch (Throwable ignored) {
                }
                BActivityThread.reportBindDiagnostic("Game Google result transaction: receiver="
                        + (receiver == null ? "null" : receiver.getClass().getName())
                        + "; requestCode=" + request + "; resultCode=" + code + "; whoPresent=" + (who != null)
                        + "; hasData=" + (data != null) + "; extraCount=" + extraCount
                        + (extraSchema.isEmpty() ? "" : "; extraSchema=[" + extraSchema + "]"));
            }
        } catch (Throwable error) {
            BActivityThread.reportBindDiagnostic("Game result trace unavailable: " + error.getClass().getName());
        }
    }

    @SuppressWarnings("deprecation")
    private static String describeBundleSchema(android.os.Bundle extras) {
        if (extras == null || extras.isEmpty()) {
            return "";
        }
        java.util.List<String> keys = new java.util.ArrayList<>(extras.keySet());
        java.util.Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(keys.size(), 12);
        for (int i = 0; i < limit; i++) {
            String key = keys.get(i);
            if (key == null) continue;
            if (sb.length() > 0) sb.append(", ");
            Object val = extras.get(key);
            sb.append(key).append(':');
            if (val == null) {
                sb.append("null");
            } else if (val instanceof CharSequence) {
                sb.append(((CharSequence) val).length() > 0 ? "String(nonEmpty)" : "String(empty)");
            } else {
                sb.append(val.getClass().getSimpleName());
            }
        }
        if (keys.size() > limit) {
            sb.append(", +").append(keys.size() - limit);
        }
        return sb.toString();
    }

    private boolean handleLaunchActivity(Object client) {
        Object r;
        if (BuildCompat.isPie()) {
            
            r = getLaunchActivityItem(client);
        } else {
            
            r = client;
        }
        if (r == null)
            return false;

        Intent intent;
        IBinder token;
        if (BuildCompat.isPie()) {
            intent = BRLaunchActivityItem.get(r).mIntent();
            token = BRClientTransaction.get(client).mActivityToken();
        } else {
            ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
            intent = clientRecordContext.intent();
            token = clientRecordContext.token();
        }

        if (intent == null)
            return false;

        intent.setExtrasClassLoader(HCallbackProxy.class.getClassLoader());
        ProxyActivityRecord stubRecord = ProxyActivityRecord.create(intent);
        ActivityInfo activityInfo = stubRecord.mActivityInfo;
        if (activityInfo == null) {
            ComponentName component = intent.getComponent();
            String componentClass = component != null ? component.getClassName() : null;
            boolean hasPendingTarget = intent.hasExtra("_B_|_P_target_");
            if (PendingStubRecoveryPolicy.shouldAttemptRecovery(componentClass, hasPendingTarget)) {
                int extraVpid = intent.getIntExtra("_B_|_vpid_", intent.getIntExtra("vpid", -1));
                int vpid = PendingStubRecoveryPolicy.resolveRecoveryVpid(
                        componentClass, extraVpid, BActivityThread.getAppPid());
                if (vpid >= 0) {
                    Intent pendingShadow = BlackBoxCore.getBActivityManager().getPendingStubIntent(vpid);
                    if (pendingShadow != null) {
                        pendingShadow.setExtrasClassLoader(HCallbackProxy.class.getClassLoader());
                        ProxyActivityRecord recoveredRecord = ProxyActivityRecord.create(pendingShadow);
                        ActivityInfo recoveredInfo = recoveredRecord.mActivityInfo;
                        boolean processBound = BActivityThread.getAppConfig() != null;
                        String boundPackage = processBound ? BActivityThread.getAppPackageName() : null;
                        int boundUserId = processBound ? BActivityThread.getUserId() : -1;
                        String recoveredPackage = recoveredInfo != null ? recoveredInfo.packageName : null;
                        if (PendingStubRecoveryPolicy.canApplyRecoveredStub(
                                processBound, boundPackage, boundUserId, recoveredPackage, recoveredRecord.mUserId)) {
                            stubRecord = recoveredRecord;
                            activityInfo = recoveredInfo;
                            intent.putExtras(pendingShadow);
                            BActivityThread.reportBindDiagnostic("VirtualDisplay stub recovered: vpid=" + vpid
                                    + "; target=" + (stubRecord.mTarget != null ? stubRecord.mTarget.getComponent() : "null"));
                            Slog.d(TAG, "VirtualDisplay stub recovered for vpid=" + vpid + "; target=" + stubRecord.mTarget);
                        } else {
                            BActivityThread.reportBindDiagnostic("VirtualDisplay stub recovery rejected: vpid=" + vpid
                                    + "; boundPkg=" + boundPackage + "; boundUser=" + boundUserId
                                    + "; recoveredPkg=" + recoveredPackage + "; recoveredUser=" + recoveredRecord.mUserId);
                            Slog.w(TAG, "Rejected mismatched VirtualDisplay stub for vpid=" + vpid
                                    + ": bound=" + boundPackage + "@" + boundUserId
                                    + ", recovered=" + recoveredPackage + "@" + recoveredRecord.mUserId);
                        }
                    }
                }
            }
        }
        if (activityInfo != null) {
            if (BActivityThread.getAppConfig() == null) {
                BlackBoxCore.getBActivityManager().restartProcess(activityInfo.packageName, activityInfo.processName, stubRecord.mUserId);

                Intent launchIntentForPackage = BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(activityInfo.packageName, stubRecord.mUserId);
                intent.setExtrasClassLoader(this.getClass().getClassLoader());
                ProxyActivityRecord.saveStub(intent, launchIntentForPackage, stubRecord.mActivityInfo, stubRecord.mActivityRecord, stubRecord.mUserId);
                if (BuildCompat.isPie()) {
                    LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                    launchActivityItemContext._set_mIntent(intent);
                    launchActivityItemContext._set_mInfo(activityInfo);
                } else {
                    ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
                    clientRecordContext._set_intent(intent);
                    clientRecordContext._set_activityInfo(activityInfo);
                }
                return true;
            }
            
            if (!BActivityThread.currentActivityThread().isInit()) {
                BActivityThread.currentActivityThread().bindApplication(activityInfo.packageName,
                        activityInfo.processName);
            }

            int taskId = BRIActivityManager.get(BRActivityManagerNative.get().getDefault()).getTaskForActivity(token, false);
            BlackBoxCore.getBActivityManager().onActivityCreated(taskId, token, stubRecord.mActivityRecord);

            top.niunaijun.blackbox.utils.compat.FreeformCompat.applyFreeformFlags(activityInfo);

            if (intent.getBooleanExtra("extra_virtual_display", false) && stubRecord.mTarget != null) {
                // Set the guest application's ClassLoader BEFORE mutating mTarget extras.
                // Otherwise putExtra() triggers Bundle.unparcel() under BootClassLoader and breaks
                // guest Parcelables (e.g. SignInConfiguration in SignInHubActivity.onCreate).
                android.app.Application guestApp = BActivityThread.getApplication();
                if (guestApp != null && guestApp.getClassLoader() != null) {
                    stubRecord.mTarget.setExtrasClassLoader(guestApp.getClassLoader());
                }
                if (stubRecord.mTarget.getExtras() == null) {
                    stubRecord.mTarget.putExtra("extra_virtual_display", true);
                }
            }

            if(BuildCompat.isTiramisu()){
                LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                launchActivityItemContext._set_mIntent(stubRecord.mTarget);
                launchActivityItemContext._set_mInfo(activityInfo);
                // Android 12L (SDK_INT 32) also reports isTiramisu() but keeps
                // the Android 12 framework behaviour: the ActivityClientRecord
                // is snapshotted from the item inside scheduleTransaction(),
                // before this callback, so the item mutation alone never
                // reaches the instantiated activity and the raw ProxyActivity
                // stub is created instead (field case 2026-12-06, MuMu
                // SM-G9980 build: ro.build.version.sdk=32 on an Android 12
                // framework — VD left empty/black, touch target never set).
                // Mutate the pre-created record too when one exists; on
                // genuine Android 13+ none exists yet and this is a no-op.
                mutateLaunchingRecordIfPresent(token, stubRecord.mTarget, activityInfo);
                // ActivityClient caches its controller on Android 13 as well.
                // Hook that cached instance so finish/resume/destroy reach the
                // virtual stack before the next startActivityForResult request.
                checkActivityClient();
            } else if (BuildCompat.isS()) {
                // Android 12 snapshots the ActivityClientRecord from the
                // LaunchActivityItem inside
                // ClientTransactionHandler.scheduleTransaction() — on the
                // binder thread, BEFORE this callback runs (verified against
                // the device framework) — and execute() then launches from
                // that record. Mutate BOTH the item and the pre-created
                // record; either write alone can miss the object the
                // framework actually instantiates from.
                LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                launchActivityItemContext._set_mIntent(stubRecord.mTarget);
                launchActivityItemContext._set_mInfo(activityInfo);
                mutateLaunchingRecordIfPresent(token, stubRecord.mTarget, activityInfo);

                checkActivityClient();
            } else if (BuildCompat.isPie()) {
                LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                launchActivityItemContext._set_mIntent(stubRecord.mTarget);
                launchActivityItemContext._set_mInfo(activityInfo);
            } else {
                ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
                clientRecordContext._set_intent(stubRecord.mTarget);
                clientRecordContext._set_activityInfo(activityInfo);
            }
        }
        return false;
    }

    /**
     * On Android 12/12L the framework creates the ActivityClientRecord from the
     * LaunchActivityItem inside ClientTransactionHandler.scheduleTransaction()
     * (binder thread) — before the H callback runs — and execute() launches
     * from that record, ignoring later mutations of the item. When such a
     * pre-created record exists, rewrite it with the real target as well. On
     * Android 13+ the record is only built from the item at execute time, so
     * no record exists at this point and this is a no-op.
     */
    private void mutateLaunchingRecordIfPresent(IBinder token, Intent target, ActivityInfo activityInfo) {
        try {
            Object record = BRActivityThread.get(BlackBoxCore.mainThread()).getLaunchingActivity(token);
            if (record == null) {
                return;
            }
            ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(record);
            clientRecordContext._set_intent(target);
            clientRecordContext._set_activityInfo(activityInfo);
            clientRecordContext._set_packageInfo(BActivityThread.currentActivityThread().getPackageInfo());
            BActivityThread.reportBindDiagnostic("Launch conversion: mutated pre-created launching record");
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to mutate launching record: " + error.getMessage());
        }
    }

    private boolean handleCreateService(Object data) {
        if (BActivityThread.getAppConfig() != null) {
            String appPackageName = BActivityThread.getAppPackageName();
            assert appPackageName != null;

            ServiceInfo serviceInfo = BRActivityThreadCreateServiceData.get(data).info();
            if (!serviceInfo.name.equals(ProxyManifest.getProxyService(BActivityThread.getAppPid()))
                    && !serviceInfo.name.equals(ProxyManifest.getProxyJobService(BActivityThread.getAppPid()))) {
                Slog.d(TAG, "handleCreateService: " + data);
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(appPackageName, serviceInfo.name));
                BlackBoxCore.getBActivityManager().startService(intent, null, false, BActivityThread.getUserId());
                return true;
            }
        }
        return false;
    }

    private void checkActivityClient() {
        try {
            Object instance = BRActivityClient.get().getInstance();
            if (instance == null) {
                return;
            }
            Object o = BRActivityClient.get(instance).INTERFACE_SINGLETON();
            if (o == null) {
                return;
            }
            Object currentKnown = null;
            try {
                currentKnown = BRActivityClientActivityClientControllerSingleton.get(o).mKnownInstance();
            } catch (Throwable error) {
                Slog.d(TAG, "mKnownInstance unavailable: " + error.getMessage());
            }
            Object currentInstance = null;
            try {
                currentInstance = black.android.util.BRSingleton.get(o).get();
            } catch (Throwable error) {
                Slog.d(TAG, "Singleton.get unavailable: " + error.getMessage());
            }

            if (currentKnown instanceof Proxy || currentInstance instanceof Proxy) {
                Object activeProxy = (currentKnown instanceof Proxy) ? currentKnown : currentInstance;
                try {
                    BRActivityClientActivityClientControllerSingleton.get(o)._set_mKnownInstance(activeProxy);
                } catch (Throwable error) {
                    Slog.d(TAG, "Unable to set mKnownInstance: " + error.getMessage());
                }
                try {
                    black.android.util.BRSingleton.get(o)._set_mInstance(activeProxy);
                } catch (Throwable error) {
                    Slog.d(TAG, "Unable to set Singleton.mInstance: " + error.getMessage());
                }
                try {
                    BRActivityClient.get().setActivityClientController(activeProxy);
                } catch (Throwable error) {
                    Slog.d(TAG, "Unable to set ActivityClientController: " + error.getMessage());
                }
                return;
            }

            top.niunaijun.blackbox.fake.hook.HookManager.get().checkEnv(IActivityClientProxy.class);
            BActivityThread.reportBindDiagnostic("ActivityClient controller: container hook installed");
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }
}
