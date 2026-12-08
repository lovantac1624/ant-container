package top.niunaijun.blackbox.core.system.am;

import android.app.ActivityManager;

import top.niunaijun.blackbox.utils.compat.FreeformLaunchCompat;
import top.niunaijun.blackbox.utils.compat.FreeformCompat;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import black.android.app.BRActivityManagerNative;
import black.android.app.BRIActivityManager;
import black.com.android.internal.BRRstyleable;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.PackageManagerCompat;
import top.niunaijun.blackbox.proxy.ProxyActivity;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyActivityRecord;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.GamePackages;

import static android.content.pm.PackageManager.GET_ACTIVITIES;


@SuppressWarnings({"deprecation", "unchecked"})
public class ActivityStack {
    public static final String TAG = "ActivityStack";

    private final ActivityManager mAms;
    private final Map<Integer, TaskRecord> mTasks = new LinkedHashMap<>();
    private final Set<ActivityRecord> mLaunchingActivities = new HashSet<>();
    private volatile int mActiveVirtualDisplayId = -1;

    /**
     * Route stamps placed on a guest target intent when the VirtualDisplay new-task
     * route dispatches it. If the trampoline-delivered proxy stub is instantiated raw
     * instead of being converted in place, ProxyActivity's fallback re-dispatches the
     * target intent — the stamp lets the engine recognise that re-dispatch as an
     * already-routed launch and keep it out of the broadcast/trampoline route.
     */
    static final String EXTRA_VD_ROUTE_STATE = "vn.antcontainer.vd_route_state";
    static final String EXTRA_VD_ROUTE_DISPLAY = "vn.antcontainer.vd_route_display";
    static final int VD_ROUTE_STATE_BROADCAST = 1;
    static final int VD_ROUTE_STATE_REDELIVERED = 2;

    private final VirtualDisplayLaunchGuard mVdLaunchGuard = new VirtualDisplayLaunchGuard(
            VirtualDisplayLaunchGuard.DEFAULT_WINDOW_MS, SystemClock::elapsedRealtime);

    private static String vdComponentKey(ActivityInfo activityInfo) {
        return activityInfo.packageName + "/" + activityInfo.name;
    }

    private static String vdComponentKey(ComponentName component) {
        return component.getPackageName() + "/" + component.getClassName();
    }

    public static final int LAUNCH_TIME_OUT = 0;
    private final Handler mHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case LAUNCH_TIME_OUT:
                    ActivityRecord record = (ActivityRecord) msg.obj;
                    if (record != null) {
                        mLaunchingActivities.remove(record);
                    }
                    break;
                default:
                    break;
            }
        }
    };

    public ActivityStack() {
        mAms = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
    }

    public boolean containsFlag(Intent intent, int flag) {
        return (intent.getFlags() & flag) != 0;
    }

    public int startActivitiesLocked(int userId, Intent[] intents, String[] resolvedTypes, IBinder resultTo, Bundle options) {
        if (intents == null) {
            throw new NullPointerException("intents is null");
        }
        if (resolvedTypes == null) {
            throw new NullPointerException("resolvedTypes is null");
        }
        if (intents.length != resolvedTypes.length) {
            throw new IllegalArgumentException("intents are length different than resolvedTypes");
        }
        for (int i = 0; i < intents.length; i++) {
            startActivityLocked(userId, intents[i], resolvedTypes[i], resultTo, null, -1, 0, options);
        }
        return 0;
    }

    public int startActivityLocked(int userId, Intent intent, String resolvedType, IBinder resultTo, String resultWho, int requestCode, int flags, Bundle options) {
        synchronized (mTasks) {
            synchronizeTasks();
        }

        ResolveInfo resolveInfo = BPackageManagerService.get().resolveActivity(intent, GET_ACTIVITIES, resolvedType, userId);
        if (resolveInfo == null || resolveInfo.activityInfo == null) {
            return 0;
        }
        Log.d(TAG, "startActivityLocked : " + resolveInfo.activityInfo);
        ActivityInfo activityInfo = resolveInfo.activityInfo;
        // Apply free‑form flags to make the activity resizable and always focusable on Samsung devices
        top.niunaijun.blackbox.utils.compat.FreeformCompat.applyFreeformFlags(activityInfo);

        final IBinder rawResultTo = resultTo;
        ActivityRecord sourceRecord = findActivityRecordByToken(userId, resultTo);
        if (sourceRecord == null) {
            resultTo = null;
        }

        String callingPackage = sourceRecord != null ? (sourceRecord.callingPackage != null ? sourceRecord.callingPackage : sourceRecord.info.packageName) : null;
        if (callingPackage == null || BlackBoxCore.getHostPkg().equals(callingPackage)) {
            int callingPid = Binder.getCallingPid();
            ProcessRecord callerProcess = BProcessManagerService.get().findProcessByPid(callingPid);
            if (callerProcess != null && callerProcess.getPackageName() != null && !BlackBoxCore.getHostPkg().equals(callerProcess.getPackageName())) {
                callingPackage = callerProcess.getPackageName();
            }
        }
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_FORWARD_RESULT) != 0 && sourceRecord != null) {
            resultTo = sourceRecord.resultTo;
            resultWho = sourceRecord.resultWho;
            requestCode = sourceRecord.requestCode;
            callingPackage = sourceRecord.callingPackage != null ? sourceRecord.callingPackage : sourceRecord.info.packageName;
            sourceRecord.resultTo = null;
            sourceRecord.resultWho = null;
            sourceRecord.requestCode = -1;
        }
        TaskRecord sourceTask = null;
        if (sourceRecord != null) {
            sourceTask = sourceRecord.task;
        }

        String taskAffinity = ComponentUtils.getTaskAffinity(activityInfo);

        int launchModeFlags = 0;
        boolean singleTop = containsFlag(intent, Intent.FLAG_ACTIVITY_SINGLE_TOP) || activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TOP;
        boolean newTask = containsFlag(intent, Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean clearTop = containsFlag(intent, Intent.FLAG_ACTIVITY_CLEAR_TOP);
        boolean clearTask = containsFlag(intent, Intent.FLAG_ACTIVITY_CLEAR_TASK);

        TaskRecord taskRecord = null;
        switch (activityInfo.launchMode) {
            case ActivityInfo.LAUNCH_SINGLE_TOP:
            case ActivityInfo.LAUNCH_MULTIPLE:
            case ActivityInfo.LAUNCH_SINGLE_TASK:
                taskRecord = findTaskRecordByTaskAffinityLocked(userId, taskAffinity);
                if (taskRecord == null && !newTask) {
                    taskRecord = sourceTask;
                }
                break;
            case ActivityInfo.LAUNCH_SINGLE_INSTANCE:
                taskRecord = findTaskRecordByTaskAffinityLocked(userId, taskAffinity);
                break;
        }

        
        boolean hostDirectLaunch = sourceRecord == null && Binder.getCallingUid() == BlackBoxCore.getHostUid()
                && BProcessManagerService.get().findProcessByPid(Binder.getCallingPid()) == null;
        Bundle windowOptions = null;
        if (options != null && hostDirectLaunch) {
            // Keep Samsung free‑form flags intact; không sanitize lại
            windowOptions = options;
            if (windowOptions != null) {
                FreeformLaunchCompat.restoreRegionWindows(mAms,
                        taskRecord == null ? -1 : taskRecord.id);
            }
        }
        // A trampoline-consumed shadow whose proxy stub was instantiated raw makes
        // ProxyActivity re-dispatch its target intent from the guest process. The
        // route stamp on that intent is the authoritative re-entry signal (see
        // VdRouteStampPolicy): the re-dispatch is NOT sourceless in general —
        // HCallbackProxy registers the target's record under the stub's token
        // when it processes the stub's launch transaction, before its in-place
        // intent swap — so this decision deliberately does not depend on
        // sourceRecord. A BROADCAST-stamped re-dispatch from the target's own
        // guest process gets one direct in-guest redelivery instead of a second
        // broadcast; a REDELIVERED-stamped fallback is absorbed so the chain
        // terminates (the container-level launch recovery may start a fresh
        // chain if the guest never appeared).
        int vdRouteState = intent.getIntExtra(EXTRA_VD_ROUTE_STATE, 0);
        if (vdRouteState != 0 && !hostDirectLaunch) {
            int vdRouteDisplay = intent.getIntExtra(EXTRA_VD_ROUTE_DISPLAY, -1);
            ProcessRecord vdCallerProcess =
                    BProcessManagerService.get().findProcessByPid(Binder.getCallingPid());
            boolean callerIsTargetGuestProcess = vdCallerProcess != null
                    && vdCallerProcess.appThread != null
                    && activityInfo.packageName.equals(vdCallerProcess.getPackageName());
            VdRouteStampPolicy.Decision vdDecision = VdRouteStampPolicy.decide(
                    vdRouteState, VD_ROUTE_STATE_BROADCAST, VD_ROUTE_STATE_REDELIVERED,
                    false, callerIsTargetGuestProcess,
                    vdRouteDisplay > 0 && isDisplayAlive(vdRouteDisplay));
            if (vdDecision == VdRouteStampPolicy.Decision.REDELIVER) {
                return redeliverVirtualDisplayFallbackLocked(userId, intent, resolvedType,
                        rawResultTo, resultWho, requestCode, flags, vdCallerProcess,
                        activityInfo, launchModeFlags, callingPackage, vdRouteDisplay);
            }
            if (vdDecision == VdRouteStampPolicy.Decision.ABSORB) {
                Slog.i(TAG, "VirtualDisplay launch chain exhausted; absorbing stub re-dispatch: region="
                        + userId + "; display=" + vdRouteDisplay + "; target=" + activityInfo.name);
                return 0;
            }
            // Caller gone, foreign process, or the display died: fall through to the
            // normal routing; the in-flight guard in the new-task VD branch still
            // prevents a second broadcast while the first dispatch is in flight.
        }
        if (taskRecord == null || taskRecord.needNewTask()) {
            ProcessRecord callerProcess = (sourceRecord == null)
                    ? BProcessManagerService.get().findProcessByPid(Binder.getCallingPid())
                    : null;
            if (VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(
                    sourceRecord != null,
                    rawResultTo != null,
                    newTask,
                    callerProcess != null && callerProcess.appThread != null)) {
                return startActivityInCallerTask(
                        intent, resolvedType, rawResultTo, resultWho, requestCode, flags, options,
                        userId, callerProcess, activityInfo, launchModeFlags, callingPackage);
            }
            return startActivityInNewTaskLocked(userId, intent, activityInfo, resultTo, launchModeFlags,
                    requestCode, resultWho, callingPackage, windowOptions, hostDirectLaunch);
        }

        // Only the host's common region launcher supplies this option. Reuse the
        // live task without relaunching its root activity. The explicit window
        // action applies saved bounds; normal opens preserve the current mode.
        if (FreeformLaunchCompat.preservesExistingTask(windowOptions)) {
            mAms.moveTaskToFront(taskRecord.id, 0,
                    FreeformLaunchCompat.requestsWindow(windowOptions) ? windowOptions : null);
            Slog.i(TAG, "Region task restored without resizing: region=" + userId
                    + "; task=" + taskRecord.id);
            return 0;
        }
        
        mAms.moveTaskToFront(taskRecord.id, 0, windowOptions);

        boolean notStartToFront = false;
        if (clearTop || singleTop || clearTask) {
            notStartToFront = true;
        }

        ActivityRecord topActivityRecord = taskRecord.getTopActivityRecord();
        boolean isTopAlive = topActivityRecord != null && !topActivityRecord.finished
                && topActivityRecord.processRecord != null
                && topActivityRecord.processRecord.bActivityThread != null
                && topActivityRecord.processRecord.bActivityThread.asBinder().isBinderAlive();

        boolean startTaskToFront = !notStartToFront && isTopAlive
                && (ComponentUtils.intentFilterEquals(taskRecord.rootIntent, intent)
                || (newTask && intent.getComponent() != null && intent.getComponent().equals(taskRecord.rootIntent.getComponent())));

        if (startTaskToFront)
            return 0;
        ActivityRecord targetActivityRecord = findActivityRecordByComponentName(userId, ComponentUtils.toComponentName(activityInfo));
        ActivityRecord newIntentRecord = null;
        boolean ignore = false;

        if (clearTop) {
            if (targetActivityRecord != null) {
                
                synchronized (targetActivityRecord.task.activities) {
                    for (int i = targetActivityRecord.task.activities.size() - 1; i >= 0; i--) {
                        ActivityRecord next = targetActivityRecord.task.activities.get(i);
                        if (next != targetActivityRecord) {
                            next.finished = true;
                            Log.d(TAG, "makerFinish: " + next.component.toString());
                        } else {
                            if (singleTop) {
                                newIntentRecord = targetActivityRecord;
                            } else {
                                
                                targetActivityRecord.finished = true;
                            }
                            break;
                        }
                    }
                }
            }
        }

        if (singleTop && !clearTop) {
            if (ComponentUtils.intentFilterEquals(topActivityRecord.intent, intent)) {
                newIntentRecord = topActivityRecord;
            } else {
                synchronized (mLaunchingActivities) {
                    for (ActivityRecord launchingActivity : mLaunchingActivities) {
                        if (launchingActivity.userId == userId && !launchingActivity.finished
                                && launchingActivity.component.equals(intent.getComponent())) {
                            
                            ignore = true;
                        }
                    }
                }
            }
        }

        if (activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK && !clearTop) {
            if (ComponentUtils.intentFilterEquals(topActivityRecord.intent, intent)) {
                newIntentRecord = topActivityRecord;
            } else {
                ActivityRecord record = findActivityRecordByComponentName(userId, ComponentUtils.toComponentName(activityInfo));
                if (record != null) {
                    
                    newIntentRecord = record;
                    
                    synchronized (taskRecord.activities) {
                        for (int i = taskRecord.activities.size() - 1; i >= 0; i--) {
                            ActivityRecord next = taskRecord.activities.get(i);
                            if (next != record) {
                                next.finished = true;
                            } else {
                                break;
                            }
                        }
                    }
                }
            }
        }

        if (activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE) {
            newIntentRecord = topActivityRecord;
        }

        
        if (clearTask && newTask) {
            for (ActivityRecord activity : taskRecord.activities) {
                activity.finished = true;
            }
            finishAllActivity(userId);
        }
        

        if (newIntentRecord != null) {
            
            deliverNewIntentLocked(newIntentRecord, intent);
            return 0;
        } else if (ignore) {
            return 0;
        }

        boolean preserveGoogleResultSource = sourceRecord != null && requestCode >= 0
                && "vn.antcontainer.experimental".equals(BlackBoxCore.getHostPkg())
                && GamePackages.isAntLegion(activityInfo.packageName)
                && "com.games37.riversdk.functions.googleplay.login.GoogleActivity".equals(activityInfo.name);
        if (preserveGoogleResultSource) {
            Log.i(TAG, "Game Google result route: region=" + userId + "; requestCode=" + requestCode
                    + "; source=" + sourceRecord.component + "; top=" + topActivityRecord.component
                    + "; sameSource=" + (sourceRecord == topActivityRecord));
        }
        if (resultTo == null) {
            ActivityRecord top = taskRecord.getTopActivityRecord();
            if (top != null) {
                resultTo = top.token;
            }
        } else if (sourceTask != null && !preserveGoogleResultSource) {
            ActivityRecord top = sourceTask.getTopActivityRecord();
            if (top != null) {
                resultTo = top.token;
            }
        }
        return startActivityInSourceTask(intent,
                resolvedType, resultTo, resultWho, requestCode, flags, options, userId,
                preserveGoogleResultSource ? sourceRecord : topActivityRecord, activityInfo, launchModeFlags, callingPackage);
    }

    private void deliverNewIntentLocked(ActivityRecord activityRecord, Intent intent) {
        try {
            activityRecord.processRecord.bActivityThread.handleNewIntent(activityRecord.token, intent);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    /**
     * Starts (or reuses) the target guest process and builds the shadow intent
     * for it. Returns null when the process could not be started — most
     * importantly when the process-slot pool is exhausted. This must NOT be
     * signalled with an exception: this code runs inside the :black engine
     * behind the IBActivityManagerService AIDL boundary, and a plain
     * RuntimeException crossing Binder is not delivered as a result value, so
     * callers such as BlackBoxCore.launchApk kept reporting success for a
     * launch whose guest process never existed (VMOS pad, 2026-12-06).
     * Callers turn the null into a non-zero start result instead.
     */
    private Intent startActivityProcess(int userId, Intent intent, ActivityInfo
            info, ActivityRecord record) {
        ProxyActivityRecord stubRecord = new ProxyActivityRecord(userId, info, intent, record);
        ProcessRecord targetApp = BProcessManagerService.get().startProcessLocked(
                info.packageName, info.processName, userId, -1, Binder.getCallingPid(), true);
        if (targetApp == null) {
            Slog.w(TAG, "Unable to create process for activity launch: region=" + userId
                    + "; target=" + info.name + "; package=" + info.packageName);
            return null;
        }
        Intent shadow = getStartStubActivityIntentInner(intent, targetApp.bpid, userId, stubRecord, info);
        return shadow;
    }

    private boolean isDisplayAlive(int displayId) {
        if (displayId <= 0) {
            return false;
        }
        try {
            android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager)
                    BlackBoxCore.getContext().getSystemService(Context.DISPLAY_SERVICE);
            return dm != null && dm.getDisplay(displayId) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int startActivityInCallerTask(Intent intent, String resolvedType,
                                          IBinder rawResultTo, String resultWho, int requestCode, int flags,
                                          Bundle options,
                                          int userId, ProcessRecord callerProcess, ActivityInfo activityInfo,
                                          int launchMode, String callingPackage) {
        ActivityRecord selfRecord = newActivityRecord(intent, activityInfo, rawResultTo, userId, requestCode, resultWho, callingPackage);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, selfRecord);
        if (shadow == null) {
            return -1;
        }
        shadow.setAction(UUID.randomUUID().toString());
        shadow.addFlags(launchMode);
        Slog.i(TAG, "Preserving caller task for proxy launch: region=" + userId
                + "; target=" + activityInfo.name + "; requestCode=" + requestCode
                + "; vd=" + mActiveVirtualDisplayId);
        return realStartActivityLocked(callerProcess.appThread, shadow, resolvedType, rawResultTo, resultWho, requestCode, flags, options);
    }

    /**
     * Second (and final) delivery attempt for a VirtualDisplay-routed launch whose
     * trampoline-delivered stub fell back to re-dispatching its target intent.
     * Instead of broadcasting again, a fresh shadow is delivered straight to the
     * calling guest process with the launch display pinned, mirroring the caller-task
     * delivery (raw resultTo is preserved). The target is stamped REDELIVERED before
     * the shadow is built — the shadow's stub record references this same intent
     * object — so if this delivery also falls back, the next re-dispatch carries
     * the REDELIVERED stamp and {@link VdRouteStampPolicy} absorbs it, terminating
     * the chain instead of alternating broadcast/direct routes forever.
     */
    private int redeliverVirtualDisplayFallbackLocked(int userId, Intent intent, String resolvedType,
                                                      IBinder rawResultTo, String resultWho, int requestCode, int flags,
                                                      ProcessRecord callerProcess, ActivityInfo activityInfo,
                                                      int launchMode, String callingPackage, int displayId) {
        intent.putExtra(EXTRA_VD_ROUTE_STATE, VD_ROUTE_STATE_REDELIVERED);
        intent.putExtra(EXTRA_VD_ROUTE_DISPLAY, displayId);
        ActivityRecord record = newActivityRecord(intent, activityInfo, rawResultTo, userId, requestCode, resultWho, callingPackage);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, record);
        if (shadow == null) {
            return -1;
        }
        shadow.setAction(UUID.randomUUID().toString());
        shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        shadow.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        shadow.addFlags(launchMode);
        shadow.putExtra("extra_virtual_display", true);
        Bundle options;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            options = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();
        } else {
            options = new Bundle();
            options.putInt("android.activity.launchDisplayId", displayId);
        }
        options.putBoolean("vn.antcontainer.virtualDisplay", true);
        options.putInt("vn.antcontainer.launchDisplayId", displayId);
        mVdLaunchGuard.markInFlight(userId, vdComponentKey(activityInfo), displayId);
        Slog.i(TAG, "VirtualDisplay trampoline fallback redelivered directly: region=" + userId
                + "; display=" + displayId + "; target=" + activityInfo.name);
        return realStartActivityLocked(callerProcess.appThread, shadow, resolvedType, rawResultTo, resultWho, requestCode, flags, options);
    }

    private int startActivityInNewTaskLocked(int userId, Intent intent, ActivityInfo
            activityInfo, IBinder resultTo, int launchMode, int requestCode, String resultWho, String callingPackage, Bundle windowOptions, boolean hostDirectLaunch) {
        ActivityRecord record = newActivityRecord(intent, activityInfo, resultTo, userId, requestCode, resultWho, callingPackage);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, record);
        if (shadow == null) {
            // Process allocation failed (e.g. slot pool exhausted even after
            // preemption). Report a real failure instead of routing a launch
            // for a guest process that does not exist: launchApk maps this
            // non-zero result to false, so the caller sees the failure.
            return -1;
        }

        boolean explicitVd = windowOptions != null && windowOptions.getBoolean("vn.antcontainer.virtualDisplay", false);
        int explicitDisplayId = explicitVd
                ? windowOptions.getInt("android.activity.launchDisplayId",
                        windowOptions.getInt("vn.antcontainer.launchDisplayId", -1))
                : -1;
        int trackedVd = mActiveVirtualDisplayId;
        boolean trackedAlive = !hostDirectLaunch && !explicitVd && isDisplayAlive(trackedVd);
        int resolvedVdId = VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(
                hostDirectLaunch, explicitVd, explicitDisplayId, trackedVd, trackedAlive);

        if (explicitVd && explicitDisplayId > 0) {
            mActiveVirtualDisplayId = explicitDisplayId;
        } else if (hostDirectLaunch && !explicitVd) {
            mActiveVirtualDisplayId = -1;
        } else if (!trackedAlive && trackedVd > 0) {
            mActiveVirtualDisplayId = -1;
        }

        boolean isVirtualDisplay = resolvedVdId > 0;
        if (isVirtualDisplay && windowOptions == null) {
            Bundle inherited;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                inherited = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(resolvedVdId).toBundle();
            } else {
                inherited = new Bundle();
                inherited.putInt("android.activity.launchDisplayId", resolvedVdId);
            }
            inherited.putBoolean("vn.antcontainer.virtualDisplay", true);
            inherited.putInt("vn.antcontainer.launchDisplayId", resolvedVdId);
            windowOptions = inherited;
            Slog.i(TAG, "Inherited active VirtualDisplay for guest new-task launch: region=" + userId
                    + "; display=" + resolvedVdId + "; target=" + activityInfo.name);
        }

        shadow.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        shadow.addFlags(launchMode);

        if (!isVirtualDisplay) {
            shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT);
            shadow.addFlags(Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS);
            shadow.setData(android.net.Uri.parse("region://window/" + userId));
        }

        if (isVirtualDisplay) {
            // One dispatch per (region, target, display) at a time: while a VD
            // launch is in flight, an identical re-dispatch (classically the raw
            // proxy stub's fallback re-starting its target) is absorbed instead of
            // producing another broadcast/trampoline cycle. The guard clears when
            // the target activity is created or destroyed, or when its window
            // expires, so a genuine relaunch after completion or failure still
            // goes through.
            if (!mVdLaunchGuard.tryMarkInFlight(userId, vdComponentKey(activityInfo), resolvedVdId)) {
                Slog.i(TAG, "VirtualDisplay launch re-entry suppressed: region=" + userId
                        + "; display=" + resolvedVdId + "; target=" + activityInfo.name);
                return 0;
            }
            // Stamp the target intent (the shadow's stub record references this
            // same intent object, and the broadcast parcels it after this point)
            // so the guest-side fallback re-dispatch, if any, is recognised as
            // already routed and kept out of this broadcast route.
            intent.putExtra(EXTRA_VD_ROUTE_STATE, VD_ROUTE_STATE_BROADCAST);
            intent.putExtra(EXTRA_VD_ROUTE_DISPLAY, resolvedVdId);
            shadow.putExtra("extra_virtual_display", true);
            int displayId = resolvedVdId;
            int vpid = -1;
            if (shadow.getComponent() != null) {
                vpid = ProxyManifest.parseProxyActivityBPid(shadow.getComponent().getClassName());
            }
            if (vpid >= 0) {
                BActivityManagerService.get().savePendingStubIntent(vpid, shadow);
            }
            int broadcastVpid = Math.max(vpid, 0);
            Slog.d(TAG, "VirtualDisplay launch routed via broadcast to Main Host: display=" + displayId + "; vpid=" + broadcastVpid);
            Intent launchBroadcast = new Intent("vn.antcontainer.action.START_VIRTUAL_DISPLAY_ACTIVITY");
            launchBroadcast.setPackage(BlackBoxCore.getHostPkg());
            launchBroadcast.putExtra("extra_shadow_intent", shadow);
            launchBroadcast.putExtra("extra_window_options", windowOptions);
            launchBroadcast.putExtra("extra_display_id", displayId);
            launchBroadcast.putExtra("extra_vpid", broadcastVpid);
            launchBroadcast.putExtra("extra_user_id", userId);
            BlackBoxCore.getContext().sendBroadcast(launchBroadcast);
        } else {
            if (windowOptions != null) {
                BlackBoxCore.getContext().startActivity(shadow, windowOptions);
            } else {
                BlackBoxCore.getContext().startActivity(shadow);
            }
        }
        return 0;
    }

    private int startActivityInSourceTask(Intent intent, String resolvedType,
                                          IBinder resultTo, String resultWho, int requestCode, int flags,
                                          Bundle options,
                                          int userId, ActivityRecord sourceRecord, ActivityInfo activityInfo, int launchMode,
                                          String callingPackage) {
        ActivityRecord selfRecord = newActivityRecord(intent, activityInfo, resultTo, userId, requestCode, resultWho, callingPackage);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, selfRecord);
        if (shadow == null) {
            return -1;
        }
        shadow.setAction(UUID.randomUUID().toString());
        shadow.addFlags(launchMode);
        if (resultTo == null) {
            shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return realStartActivityLocked(sourceRecord.processRecord.appThread, shadow, resolvedType, resultTo, resultWho, requestCode, flags, options);
    }

    private int realStartActivityLocked(IInterface appThread, Intent intent, String resolvedType,
                                        IBinder resultTo, String resultWho, int requestCode, int flags,
                                        Bundle options) {
        try {
            flags &= ~ActivityManagerCompat.START_FLAG_DEBUG;
            flags &= ~ActivityManagerCompat.START_FLAG_NATIVE_DEBUGGING;
            flags &= ~ActivityManagerCompat.START_FLAG_TRACK_ALLOCATION;

            BRIActivityManager.get(BRActivityManagerNative.get().getDefault()).startActivity(appThread, BlackBoxCore.getHostPkg(), intent,
                    resolvedType, resultTo, resultWho, requestCode, flags, null, options);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return 0;
    }

    private ActivityRecord getTopActivityRecord() {
        synchronized (mTasks) {
            synchronizeTasks();
        }
        List<TaskRecord> tasks = new LinkedList<>(mTasks.values());
        if (tasks.isEmpty())
            return null;
        return tasks.get(tasks.size() - 1).getTopActivityRecord();
    }

    private Intent getStartStubActivityIntentInner(Intent intent, int vpid,
                                                   int userId, ProxyActivityRecord target,
                                                   ActivityInfo activityInfo) {
        Intent shadow = new Intent();
        TypedArray typedArray = null;
        try {
            Resources resources = PackageManagerCompat.getResources(BlackBoxCore.getContext(), activityInfo.applicationInfo);
            int id;
            if (activityInfo.theme != 0) {
                id = activityInfo.theme;
            } else {
                id = activityInfo.applicationInfo.theme;
            }
            assert resources != null;
            typedArray = resources.newTheme().obtainStyledAttributes(id, BRRstyleable.get().Window());
            boolean windowIsTranslucent = typedArray.getBoolean(BRRstyleable.get().Window_windowIsTranslucent(), false);
            if (windowIsTranslucent) {
                shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.TransparentProxyActivity(vpid)));
            } else {
                shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyActivity(vpid)));
            }
            Slog.d(TAG, activityInfo + ", windowIsTranslucent: " + windowIsTranslucent);
        } catch (Throwable e) {
            e.printStackTrace();
            shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyActivity(vpid)));
        } finally {
            if (typedArray != null) {
                typedArray.recycle();
            }
        }
        ProxyActivityRecord.saveStub(shadow, intent, target.mActivityInfo, target.mActivityRecord, target.mUserId);
        return shadow;
    }

    private void finishAllActivity(int userId) {
        for (TaskRecord task : mTasks.values()) {
            for (ActivityRecord activity : task.activities) {
                if (activity.userId == userId) {
                    if (activity.finished) {
                        try {
                            activity.processRecord.bActivityThread.finishActivity(activity.token);
                        } catch (RemoteException error) {
                            Slog.w(TAG, "Unable to finish activity via client thread", error);
                        }
                    }
                }
            }
        }
    }

    ActivityRecord newActivityRecord(Intent intent, ActivityInfo info, IBinder resultTo,
                                     int userId) {
        return newActivityRecord(intent, info, resultTo, userId, -1, null, null);
    }

    ActivityRecord newActivityRecord(Intent intent, ActivityInfo info, IBinder resultTo,
                                     int userId, int requestCode, String resultWho, String callingPackage) {
        ActivityRecord targetRecord = ActivityRecord.create(intent, info, resultTo, userId, requestCode, resultWho, callingPackage);
        synchronized (mLaunchingActivities) {
            mLaunchingActivities.add(targetRecord);
            Message obtain = Message.obtain(mHandler, LAUNCH_TIME_OUT, targetRecord);
            mHandler.sendMessageDelayed(obtain, 2000);
        }
        return targetRecord;
    }

    private ActivityRecord findActivityRecordByComponentName(int userId, ComponentName
            componentName) {
        ActivityRecord record = null;
        for (TaskRecord next : mTasks.values()) {
            if (userId == next.userId) {
                for (ActivityRecord activity : next.activities) {
                    if (activity.component.equals(componentName)) {
                        record = activity;
                        break;
                    }
                }
            }
        }
        return record;
    }

    private ActivityRecord findActivityRecordByToken(int userId, IBinder token) {
        ActivityRecord record = null;
        if (token != null) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId) {
                    for (ActivityRecord activity : next.activities) {
                        if (activity.token == token || (activity.token != null && activity.token.equals(token))) {
                            record = activity;
                            break;
                        }
                    }
                }
            }
        }
        return record;
    }

    private TaskRecord findTaskRecordByTaskAffinityLocked(int userId, String taskAffinity) {
        synchronized (mTasks) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId && next.taskAffinity.equals(taskAffinity))
                    return next;
            }
            return null;
        }
    }

    private TaskRecord findTaskRecordByTokenLocked(int userId, IBinder token) {
        synchronized (mTasks) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId) {
                    for (ActivityRecord activity : next.activities) {
                        if (activity.token == token || (activity.token != null && activity.token.equals(token))) {
                            return next;
                        }
                    }
                }
            }
            return null;
        }
    }

    public void onActivityCreated(ProcessRecord processRecord, int taskId, IBinder
            token, ActivityRecord record) {
        synchronized (mLaunchingActivities) {
            mLaunchingActivities.remove(record);
            mHandler.removeMessages(LAUNCH_TIME_OUT, record);
        }
        synchronized (mTasks) {
            synchronizeTasks();
            TaskRecord taskRecord = mTasks.get(taskId);
            if (taskRecord == null) {
                taskRecord = new TaskRecord(taskId, record.userId, ComponentUtils.getTaskAffinity(record.info));
                taskRecord.rootIntent = record.intent;
                mTasks.put(taskId, taskRecord);
            }
            record.token = token;
            record.processRecord = processRecord;
            record.task = taskRecord;
            taskRecord.addTopActivity(record);
            if (record.component != null) {
                // The VD launch chain completed: release the in-flight guard so a
                // later launch of the same activity is treated as a fresh launch.
                mVdLaunchGuard.onActivitySettled(record.userId, vdComponentKey(record.component));
            }
            Log.d(TAG, "onActivityCreated : " + record.component.toString());
        }
    }

    public void onActivityResumed(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            Log.d(TAG, "onActivityResumed : " + activityRecord.component.toString());
            activityRecord.task.removeActivity(activityRecord);
            activityRecord.task.addTopActivity(activityRecord);
        }
    }

    public void onActivityDestroyed(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            activityRecord.finished = true;
            if (activityRecord.component != null) {
                mVdLaunchGuard.onActivitySettled(activityRecord.userId, vdComponentKey(activityRecord.component));
            }
            Log.d(TAG, "onActivityDestroyed : " + activityRecord.component.toString());
            activityRecord.task.removeActivity(activityRecord);
        }
    }

    public void onFinishActivity(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            activityRecord.finished = true;
            if (activityRecord.component != null) {
                mVdLaunchGuard.onActivitySettled(activityRecord.userId, vdComponentKey(activityRecord.component));
            }
            Log.d(TAG, "onFinishActivity : " + activityRecord.component.toString());
        }
    }

    public String getCallingPackage(IBinder token, int userId) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecordByToken = findActivityRecordByToken(userId, token);
            if (activityRecordByToken != null) {
                if (activityRecordByToken.callingPackage != null && !BlackBoxCore.getHostPkg().equals(activityRecordByToken.callingPackage)) {
                    return activityRecordByToken.callingPackage;
                }
                ActivityRecord resultTo = findActivityRecordByToken(userId, activityRecordByToken.resultTo);
                if (resultTo != null && resultTo.info != null && resultTo.info.packageName != null
                        && !BlackBoxCore.getHostPkg().equals(resultTo.info.packageName)) {
                    return resultTo.info.packageName;
                }
            }
            // Check active activities in tasks for this user space
            for (TaskRecord task : mTasks.values()) {
                if (task.userId == userId) {
                    for (ActivityRecord activity : task.activities) {
                        if (activity != null && activity.info != null && activity.info.packageName != null) {
                            String pkg = activity.info.packageName;
                            if (!pkg.equals(BlackBoxCore.getHostPkg()) && !pkg.startsWith("com.google.android.")) {
                                return pkg;
                            }
                        }
                    }
                }
            }
            // Fallback to installed guest app in this user space
            try {
                List<PackageInfo> installed = BPackageManagerService.get().getInstalledPackages(0, userId);
                if (installed != null) {
                    for (PackageInfo info : installed) {
                        if (info != null && info.packageName != null) {
                            String pkg = info.packageName;
                            if (!pkg.equals(BlackBoxCore.getHostPkg()) && !pkg.startsWith("com.google.android.")) {
                                return pkg;
                            }
                        }
                    }
                }
            } catch (Throwable error) {
                Slog.w(TAG, "Unable to resolve calling package for user " + userId, error);
            }
            return BlackBoxCore.getHostPkg();
        }
    }

    public ComponentName getCallingActivity(IBinder token, int userId) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecordByToken = findActivityRecordByToken(userId, token);
            if (activityRecordByToken != null) {
                ActivityRecord resultTo = findActivityRecordByToken(userId, activityRecordByToken.resultTo);
                if (resultTo != null && resultTo.component != null) {
                    return resultTo.component;
                }
            }
            String guestPkg = getCallingPackage(token, userId);
            if (guestPkg != null && !BlackBoxCore.getHostPkg().equals(guestPkg)) {
                return new ComponentName(guestPkg, "com.google.android.gms.auth.api.signin.internal.SignInHubActivity");
            }
            return new ComponentName(BlackBoxCore.getHostPkg(), ProxyActivity.P0.class.getName());
        }
    }

    @SuppressWarnings("deprecation")
    private void synchronizeTasks() {
        try {
            List<ActivityManager.RecentTaskInfo> recentTasks = mAms.getRecentTasks(100, 0);
            if (recentTasks == null || recentTasks.isEmpty()) {
                return;
            }
            Set<Integer> recentIds = new HashSet<>();
            for (ActivityManager.RecentTaskInfo next : recentTasks) {
                recentIds.add(next.id);
            }
            java.util.Iterator<Map.Entry<Integer, TaskRecord>> it = mTasks.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, TaskRecord> entry = it.next();
                int taskId = entry.getKey();
                TaskRecord tr = entry.getValue();
                if (!recentIds.contains(taskId)) {
                    if (tr.activities != null) {
                        for (ActivityRecord ar : tr.activities) {
                            ar.finished = true;
                        }
                    }
                    it.remove();
                }
            }
        } catch (Throwable error) {
            Slog.w(TAG, "Unable to synchronize recent tasks", error);
        }
    }

    public void onPackageStopped(String packageName, int userId) {
        Set<Integer> stoppedTasks = new HashSet<>();
        synchronized (mTasks) {
            java.util.Iterator<TaskRecord> iterator = mTasks.values().iterator();
            while (iterator.hasNext()) {
                TaskRecord task = iterator.next();
                if (task.userId != userId || task.rootIntent == null) continue;
                ComponentName root = task.rootIntent.getComponent();
                String rootPackage = root == null ? task.rootIntent.getPackage() : root.getPackageName();
                if (!packageName.equals(rootPackage)) continue;
                for (ActivityRecord activity : task.activities) activity.finished = true;
                stoppedTasks.add(task.id);
                iterator.remove();
            }
            if (mTasks.isEmpty() && !isDisplayAlive(mActiveVirtualDisplayId)) {
                mActiveVirtualDisplayId = -1;
            }
        }
        if (stoppedTasks.isEmpty()) return;

        // Remove only Android tasks owned by the host and tracked for this package and region.
        for (ActivityManager.AppTask appTask : mAms.getAppTasks()) {
            try {
                if (stoppedTasks.contains(appTask.getTaskInfo().persistentId)) appTask.finishAndRemoveTask();
            } catch (RuntimeException error) {
                Log.w(TAG, "Unable to remove stopped region task", error);
            }
        }
    }
}
