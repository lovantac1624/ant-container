package top.niunaijun.blackbox.core.system;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.am.BActivityManagerService;
import top.niunaijun.blackbox.core.system.notification.BNotificationManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ApplicationThreadCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;
import top.niunaijun.blackbox.utils.provider.ProviderCall;


public class BProcessManagerService implements ISystemService {
    public static final String TAG = "BProcessManager";

    public static BProcessManagerService sBProcessManagerService = new BProcessManagerService();
    private final Map<Integer, Map<String, ProcessRecord>> mProcessMap = new HashMap<>();
    private final List<ProcessRecord> mPidsSelfLocked = new ArrayList<>();
    private final Object mProcessLock = new Object();
    private static final long INIT_TIMEOUT_MS = 8000, RECLAIM_TIMEOUT_MS = 500;
    private static final String OWNER_FILE = "ant-owner.properties";
    private final ProcessCrashGuard crashGuard = new ProcessCrashGuard();
    private final ProcessStartPolicy startPolicy = new ProcessStartPolicy();
    private final ProcessInitExecutor initExecutor = new ProcessInitExecutor(4);
    private final Set<Integer> initializingSlots = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public void setRegionGmsParked(int userId, boolean parked) {
        startPolicy.setGmsParked(userId, parked);
    }

    public void allowInteractiveStart(int userId, String packageName) {
        startPolicy.allowRegionInteractiveStart(userId, packageName);
    }

    public void allowRegionGoogleServices(int userId) {
        startPolicy.allowRegionGoogleServices(userId);
    }

    public void clearUserPolicy(int userId) {
        startPolicy.clearUser(userId);
    }

    public interface ProcessLifecycleListener {
        void onProcessStarted(int bpid);
        void onProcessDied(int bpid);
    }

    private final List<ProcessLifecycleListener> mListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void addProcessLifecycleListener(ProcessLifecycleListener listener) {
        if (listener != null && !mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    public void removeProcessLifecycleListener(ProcessLifecycleListener listener) {
        mListeners.remove(listener);
    }

    private void notifyProcessStarted(int bpid) {
        for (ProcessLifecycleListener listener : mListeners) {
            try {
                listener.onProcessStarted(bpid);
            } catch (Throwable t) {
                t.printStackTrace();
            }
        }
    }

    private void notifyProcessDied(int bpid) {
        for (ProcessLifecycleListener listener : mListeners) {
            try {
                listener.onProcessDied(bpid);
            } catch (Throwable t) {
                t.printStackTrace();
            }
        }
    }

    public List<Integer> getRunningBpids() {
        synchronized (mPidsSelfLocked) {
            List<Integer> bpids = new ArrayList<>();
            for (ProcessRecord record : mPidsSelfLocked) {
                if (record.bpid >= 0 && !record.expectedExit) {
                    bpids.add(record.bpid);
                }
            }
            return bpids;
        }
    }

    public static BProcessManagerService get() {
        return sBProcessManagerService;
    }

    public ProcessRecord startProcessLocked(String packageName, String processName, int userId, int bpid, int callingPid) {
        return startProcessLocked(packageName, processName, userId, bpid, callingPid, false);
    }

    public ProcessRecord startProcessLocked(String packageName, String processName, int userId, int bpid, int callingPid, boolean interactive) {
        if (interactive) {
            startPolicy.allowRegionInteractiveStart(userId, packageName);
        } else if (startPolicy.isBackgroundStartBlocked(userId, packageName)) {
            return null;
        }
        ApplicationInfo info=BPackageManagerService.get().getApplicationInfo(packageName,0,userId);
        if(info==null)return null;
        int key=BUserHandle.getUid(userId,BPackageManagerService.get().getAppId(packageName));

        ProcessRecord app;
        for (int attempt = 0; ; attempt++) {
            ProcessRecord waitTarget = null;
            synchronized(mProcessLock) {
                if (!interactive && startPolicy.isBackgroundStartBlocked(userId, packageName)) {
                    return null;
                }
                long cooldown=crashGuard.remaining(userId,packageName,processName,android.os.SystemClock.elapsedRealtime());
                if(cooldown>0) {
                    recordLifecycle("Process restart cooling down: region="+userId+"; package="+packageName+"; remainingMs="+cooldown);
                    return null;
                }
                Map<String,ProcessRecord> processes;
                synchronized(mProcessMap) { processes=mProcessMap.get(key); }
                ProcessRecord existing=processes==null?null:processes.get(processName);
                if(existing!=null) {
                    if(!existing.expectedExit) {
                        if(existing.bActivityThread!=null && existing.bActivityThread.asBinder().isBinderAlive()) {
                            return existing;
                        }
                        if(existing.bActivityThread==null && initializingSlots.contains(existing.bpid) && attempt < 2) {
                            waitTarget=existing;
                        }
                    }
                    if(waitTarget==null) {
                        existing.expectedExit=true;
                        killVerified(existing);
                        dropRecordL(key,existing);
                    }
                }
                if(waitTarget==null) {
                    reclaimOrphanL(packageName,processName,userId);
                    int chosenSlot=bpid<0?getUsingBPidL():bpid;
                    if((chosenSlot<0 || chosenSlot>=ProxyManifest.FREE_COUNT) && bpid<0 && interactive) {
                        // The pool is exhausted but the user is actively
                        // launching something: take a slot back from a
                        // restartable Google-services process or an empty
                        // stub shell instead of failing the launch. Games
                        // and other real apps are never victims (see
                        // SlotPreemptionPolicy).
                        int freed=preemptSlotForInteractiveL(packageName,userId);
                        if(freed>=0) chosenSlot=freed;
                    }
                    if(chosenSlot<0 || chosenSlot>=ProxyManifest.FREE_COUNT || initializingSlots.contains(chosenSlot)) {
                        recordLifecycle("Process slot unavailable: region="+userId+"; package="+packageName);
                        return null;
                    }
                    // A reattach request may use its own live slot, never someone else's.
                    synchronized(mPidsSelfLocked) {
                        for(ProcessRecord other:mPidsSelfLocked) {
                            if(other.bpid==chosenSlot) return null;
                        }
                    }
                    BActivityManagerService.get().clearPendingStubIntent(chosenSlot);
                    app=new ProcessRecord(info,processName);
                    app.uid=Process.myUid();app.bpid=chosenSlot;app.buid=BPackageManagerService.get().getAppId(packageName);
                    app.callingBUid=getBUidByPidOrPackageName(callingPid,packageName);app.userId=userId;
                    initializingSlots.add(chosenSlot);
                    synchronized(mProcessMap) {
                        processes=mProcessMap.computeIfAbsent(key,unused->new HashMap<>());
                        processes.put(processName,app);
                    }
                    synchronized(mPidsSelfLocked) { mPidsSelfLocked.add(app); }
                    break;
                }
            }
            waitTarget.initLock.block(INIT_TIMEOUT_MS + 1000L);
            if(waitTarget.bActivityThread!=null && waitTarget.bActivityThread.asBinder().isBinderAlive()
                    && !waitTarget.expectedExit) {
                return waitTarget;
            }
            if(!interactive && startPolicy.isBackgroundStartBlocked(userId, packageName)) {
                return null;
            }
        }

        // Run blocking ProviderCall process bootstrap outside mProcessLock so killPackageAsUser
        // and other regions never stall behind a slow process boot.
        InitReply reply = null;
        boolean initialized = false;
        try {
            reply = runProcessInitUnlocked(app);
        } finally {
            synchronized(mProcessLock) {
                boolean blocked = !interactive && startPolicy.isBackgroundStartBlocked(userId, packageName);
                if(reply!=null && !app.expectedExit && !blocked && reply.binder.isBinderAlive()) {
                    initialized=attachClientL(app,reply);
                }
                if(!initialized) {
                    boolean intentionallyStopped=app.expectedExit || blocked;
                    app.expectedExit=true;
                    BActivityManagerService.get().clearPendingStubIntent(app.bpid);
                    killVerified(app);
                    dropRecordL(key,app);
                    if(!app.initializationBackpressure && !intentionallyStopped)noteFailure(app);
                }
                app.initLock.open();
            }
        }
        return initialized ? app : null;
    }

    private int getUsingBPidL() {
        Map<Integer,Integer> live=liveSlots();
        if(live==null)return -1;
        Set<Integer> used=new HashSet<>(live.keySet());used.addAll(initializingSlots);
        synchronized(mPidsSelfLocked) {
            for(ProcessRecord record:mPidsSelfLocked)used.add(record.bpid);
        }
        for(int slot=0;slot<ProxyManifest.FREE_COUNT;slot++)if(!used.contains(slot))return slot;
        return -1;
    }

    /**
     * Frees one slot for an interactive launch when the pool is exhausted.
     * Caller must hold {@code mProcessLock}. The victim is chosen by
     * {@link SlotPreemptionPolicy}: empty stub shells and Google-services
     * processes only — both are safe to kill (a shell never ran guest code;
     * GMS restarts on demand, exactly as when the memory optimizer parks it).
     * Returns the newly free slot, or -1 when nothing may be preempted.
     */
    private int preemptSlotForInteractiveL(String packageName, int userId) {
        Map<Integer,Integer> live=liveSlots();
        if(live==null)return -1;
        Map<Integer,ProcessRecord> trackedBySlot=new HashMap<>();
        synchronized(mPidsSelfLocked) {
            for(ProcessRecord record:mPidsSelfLocked)trackedBySlot.put(record.bpid,record);
        }
        List<SlotPreemptionPolicy.SlotState> states=new ArrayList<>();
        for(Map.Entry<Integer,Integer> entry:live.entrySet()) {
            int slot=entry.getKey();
            ProcessRecord record=trackedBySlot.get(slot);
            String ownerPkg;int ownerRegion;
            if(record!=null) {
                ownerPkg=record.getPackageName();ownerRegion=record.userId;
            } else {
                ProcessSlotOwner owner=ProcessSlotOwner.read(new File(BEnvironment.getProcDir(slot),OWNER_FILE));
                ownerPkg=owner==null?null:owner.pkg;
                ownerRegion=owner==null?-1:owner.region;
            }
            states.add(new SlotPreemptionPolicy.SlotState(slot,record!=null,
                    initializingSlots.contains(slot),ownerPkg,ownerRegion));
        }
        SlotPreemptionPolicy.Choice choice=SlotPreemptionPolicy.chooseVictim(states,userId,packageName);
        if(choice.slot<0)return -1;
        ProcessRecord victimRecord=trackedBySlot.get(choice.slot);
        if(victimRecord!=null) {
            int victimKey=BUserHandle.getUid(victimRecord.userId,BUserHandle.getAppId(victimRecord.buid));
            victimRecord.expectedExit=true;
            BActivityManagerService.get().clearPendingStubIntent(victimRecord.bpid);
            killVerified(victimRecord);
            victimRecord.kill();
            dropRecordL(victimKey,victimRecord);
            notifyProcessDied(victimRecord.bpid);
        } else {
            // Untracked OS process: re-verify its identity on a fresh snapshot
            // immediately before killing so a recycled pid is never hit.
            Map<Integer,Integer> fresh=liveSlots();
            Integer pid=fresh==null?null:fresh.get(choice.slot);
            if(pid==null || !pid.equals(live.get(choice.slot)))return -1;
            synchronized(mPidsSelfLocked) {
                for(ProcessRecord record:mPidsSelfLocked)if(record.bpid==choice.slot)return -1;
            }
            if(initializingSlots.contains(choice.slot))return -1;
            if(choice.kind==SlotPreemptionPolicy.VictimKind.ORPHAN_GOOGLE) {
                // Fingerprint-verify against the owner file, mirroring
                // reclaimOrphanL, before touching an untracked process.
                ProcessSlotOwner owner=ProcessSlotOwner.read(new File(BEnvironment.getProcDir(choice.slot),OWNER_FILE));
                if(owner==null || owner.slot!=choice.slot || owner.fingerprint.pid!=pid
                        || owner.fingerprint.uid!=Process.myUid()
                        || !owner.fingerprint.same(ProcessFingerprint.read(pid)))return -1;
            }
            Process.killProcess(pid);
            if(choice.kind==SlotPreemptionPolicy.VictimKind.ORPHAN_GOOGLE) {
                FileUtils.deleteDir(BEnvironment.getProcDir(choice.slot));
            }
        }
        recordLifecycle("Preempted process slot for interactive launch: region="+userId
                +"; package="+packageName+"; slot="+choice.slot+"; victim="+choice.kind);
        // Wait for the OS process to actually release the slot, then re-pick.
        long until=android.os.SystemClock.elapsedRealtime()+RECLAIM_TIMEOUT_MS;
        while(true) {
            int slot=getUsingBPidL();
            if(slot>=0)return slot;
            if(android.os.SystemClock.elapsedRealtime()>=until)return -1;
            android.os.SystemClock.sleep(25);
        }
    }

    public void restartAppProcess(String packageName, String processName, int userId) {
        if (startPolicy.isBackgroundStartBlocked(userId, packageName)) {
            return;
        }
        int callingPid = Binder.getCallingPid();
        ProcessRecord app = findProcessByPid(callingPid);
        if (app == null) {
            String stubProcessName = getProcessName(BlackBoxCore.getContext(), callingPid);
            int bpid = parseBPid(stubProcessName);
            startProcessLocked(packageName, processName, userId, bpid, callingPid, false);
        }
    }

    private int parseBPid(String stubProcessName) {
        String prefix;
        if (stubProcessName == null) {
            return -1;
        } else {
            prefix = BlackBoxCore.getHostPkg() + ":p";
        }
        if (stubProcessName.startsWith(prefix)) {
            try {
                return Integer.parseInt(stubProcessName.substring(prefix.length()));
            } catch (NumberFormatException error) {
                Slog.d(TAG, "Non-numeric stub VPID suffix in " + stubProcessName);
            }
        }
        return -1;
    }

    private static final class InitReply {
        final IBinder binder;
        final android.os.IInterface application;
        InitReply(IBinder binder,android.os.IInterface application){this.binder=binder;this.application=application;}
    }

    private InitReply runProcessInitUnlocked(ProcessRecord record) {
        if (record.expectedExit) {
            initializingSlots.remove(record.bpid);
            return null;
        }
        try {
            InitReply reply=initExecutor.call(()->fetchInit(record),INIT_TIMEOUT_MS,()->initializingSlots.remove(record.bpid));
            if(reply==null || record.expectedExit || !reply.binder.isBinderAlive())return null;
            return reply;
        } catch(java.util.concurrent.RejectedExecutionException busy) {
            record.expectedExit=true;
            record.initializationBackpressure=true;
            recordLifecycle("Process init workers busy; retry later: region="+record.userId);
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            record.expectedExit=true;
            recordLifecycle("Process init interrupted: region="+record.userId+"; slot="+record.bpid);
        } catch(Exception error) {
            record.expectedExit=true;
            recordLifecycle("Process init failed: region="+record.userId+"; slot="+record.bpid
                    +"; timeoutMs="+INIT_TIMEOUT_MS+"; error="+error.getClass().getSimpleName());
        }
        return null;
    }

    private InitReply fetchInit(ProcessRecord record) throws Exception {
        try {
            if(record.expectedExit)return null;
            Bundle request=new Bundle();request.putParcelable(AppConfig.KEY,record.getClientConfig());
            Bundle result=ProviderCall.callSafely(record.getProviderAuthority(),"_Black_|_init_process_",null,request);
            if(result==null)return null;
            int pid=result.getInt("_Black_|_pid_",-1),uid=result.getInt("_Black_|_uid_",-1);
            if(pid<=0 || uid!=Process.myUid())return null;
            ProcessFingerprint fingerprint=ProcessFingerprint.read(pid);
            if(fingerprint!=null && fingerprint.uid!=Process.myUid())return null;
            record.pid=pid;record.fingerprint=fingerprint;
            if(record.expectedExit)return null;
            createProc(record);
            IBinder binder=BundleCompat.getBinder(result,"_Black_|_client_");
            if(binder==null || !binder.isBinderAlive())return null;
            IBActivityThread client=IBActivityThread.Stub.asInterface(binder);
            android.os.IInterface application=ApplicationThreadCompat.asInterface(client.getActivityThread());
            return application==null?null:new InitReply(binder,application);
        } finally {
            if(record.expectedExit){killVerified(record);removeProc(record);}
        }
    }

    private boolean attachClientL(final ProcessRecord app, final InitReply reply) {
        IBActivityThread client=IBActivityThread.Stub.asInterface(reply.binder);
        if(client==null)return false;
        try {
            reply.binder.linkToDeath(new IBinder.DeathRecipient() {
                @Override public void binderDied() {
                    reply.binder.unlinkToDeath(this,0);
                    onProcessDie(app);
                }
            },0);
        } catch(RemoteException dead) { return false; }
        app.bActivityThread=client;app.appThread=reply.application;
        app.initLock.open();
        notifyProcessStarted(app.bpid);
        return true;
    }

    public void onProcessDie(ProcessRecord record) {
        synchronized (mProcessLock) {
            // buid exposed to guest code is the app ID; the table key also
            // includes the region. A delayed death callback must not evict a
            // replacement process started under the same name.
            int key = BUserHandle.getUid(record.userId, BUserHandle.getAppId(record.buid));
            boolean replacementAlive;
            synchronized (mProcessMap) {
                Map<String, ProcessRecord> process = mProcessMap.get(key);
                if (process != null && process.get(record.processName) == record) {
                    process.remove(record.processName);
                    if (process.isEmpty()) mProcessMap.remove(key);
                }
                process = mProcessMap.get(key);
                replacementAlive = process != null && !process.isEmpty();
            }
            boolean tracked;
            synchronized (mPidsSelfLocked) { tracked = mPidsSelfLocked.remove(record); }
            if (tracked && !record.expectedExit) noteFailure(record);
            record.initLock.open();
            removeProc(record);
            BActivityManagerService.get().clearPendingStubIntent(record.bpid);
            if (!replacementAlive) {
                BNotificationManagerService.get().deletePackageNotification(record.getPackageName(), record.userId);
            }
            notifyProcessDied(record.bpid);
        }
    }

    public ProcessRecord findProcessRecord(String packageName, String processName, int userId) {
        synchronized (mProcessMap) {
            int appId = BPackageManagerService.get().getAppId(packageName);
            int buid = BUserHandle.getUid(userId, appId);
            Map<String, ProcessRecord> processRecordMap = mProcessMap.get(buid);
            if (processRecordMap == null)
                return null;
            return processRecordMap.get(processName);
        }
    }

    public void killAllByPackageName(String packageName) {
        synchronized (mProcessLock) {
            crashGuard.forgetPackage(-1,packageName);
            List<ProcessRecord> killed = new ArrayList<>();
            synchronized (mPidsSelfLocked) {
                List<ProcessRecord> tmp = new ArrayList<>(mPidsSelfLocked);
                int appId = BPackageManagerService.get().getAppId(packageName);
                for (ProcessRecord processRecord : mPidsSelfLocked) {
                    int appId1 = BUserHandle.getAppId(processRecord.buid);
                    if (appId == appId1) {
                        synchronized (mProcessMap) {
                            mProcessMap.remove(BUserHandle.getUid(processRecord.userId, appId1));
                        }
                        tmp.remove(processRecord);
                        killed.add(processRecord);
                        BActivityManagerService.get().clearPendingStubIntent(processRecord.bpid);
                        processRecord.kill();
                        removeProc(processRecord);
                        processRecord.initLock.open();
                    }
                }
                mPidsSelfLocked.clear();
                mPidsSelfLocked.addAll(tmp);
            }
            for (ProcessRecord record : killed) {
                notifyProcessDied(record.bpid);
            }
            reclaimOrphanL(packageName,null,-1);
        }
    }

    public void killPackageAsUser(String packageName, int userId) {
        startPolicy.markPackageStopped(userId, packageName);
        synchronized (mProcessLock) {
            crashGuard.forgetPackage(userId,packageName);
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process;
            synchronized (mProcessMap) { process = mProcessMap.remove(buid); }
            if (process != null) {
                for (ProcessRecord value : process.values()) {
                    BActivityManagerService.get().clearPendingStubIntent(value.bpid);
                    value.kill();
                    removeProc(value);
                    synchronized (mPidsSelfLocked) {
                        mPidsSelfLocked.remove(value);
                    }
                    value.initLock.open();
                    notifyProcessDied(value.bpid);
                }
            }
            reclaimOrphanL(packageName,null,userId);
        }
    }

    public List<ProcessRecord> getPackageProcessAsUser(String packageName, int userId) {
        List<ProcessRecord> result;
        synchronized(mProcessMap) {
            int key=BUserHandle.getUid(userId,BPackageManagerService.get().getAppId(packageName));
            Map<String,ProcessRecord> map=mProcessMap.get(key);
            result=map==null?new ArrayList<>():new ArrayList<>(map.values());
        }
        if(!result.isEmpty())return result;
        // An engine restart loses the table but not necessarily its game
        // processes. Keep resource migration from mistaking those for stopped
        // games. These descriptors are for this read-only query, never attached.
        Map<Integer,Integer> live=liveSlots();if(live==null)return result;
        ApplicationInfo info=null;
        for(Map.Entry<Integer,Integer> entry:live.entrySet()) {
            ProcessSlotOwner owner=ProcessSlotOwner.read(new File(BEnvironment.getProcDir(entry.getKey()),OWNER_FILE));
            if(owner==null || owner.region!=userId || !owner.pkg.equals(packageName) || owner.slot!=entry.getKey()
                    || owner.fingerprint.pid!=entry.getValue() || owner.fingerprint.uid!=Process.myUid()
                    || !owner.fingerprint.same(ProcessFingerprint.read(entry.getValue())))continue;
            if(info==null)info=BPackageManagerService.get().getApplicationInfo(packageName,0,userId);
            if(info==null)return result;
            ProcessRecord descriptor=new ProcessRecord(info,owner.process);
            descriptor.pid=owner.fingerprint.pid;descriptor.fingerprint=owner.fingerprint;
            descriptor.bpid=owner.slot;descriptor.userId=userId;descriptor.uid=Process.myUid();
            descriptor.buid=BPackageManagerService.get().getAppId(packageName);result.add(descriptor);
        }
        return result;
    }

    public int getBUidByPidOrPackageName(int pid, String packageName) {
        ProcessRecord callingProcess = findProcessByPid(pid);
        if (callingProcess == null) {
            return BPackageManagerService.get().getAppId(packageName);
        }
        return BUserHandle.getAppId(callingProcess.buid);
    }

    public int getUserIdByCallingPid(int callingPid) {
        ProcessRecord callingProcess = findProcessByPid(callingPid);
        if (callingProcess == null) {
            return 0;
        }
        return callingProcess.userId;
    }

    public ProcessRecord findProcessByPid(int pid) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord processRecord : mPidsSelfLocked) {
                if (processRecord.pid == pid)
                    return processRecord;
            }
            return null;
        }
    }

    private static String getProcessName(Context context, int pid) {
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo info : am.getRunningAppProcesses()) {
            if (info.pid == pid) {
                processName = info.processName;
                break;
            }
        }
        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static int getPid(Context context, String processName) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
            for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                if (runningAppProcess.processName.equals(processName)) {
                    return runningAppProcess.pid;
                }
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return -1;
    }

    private static void createProc(ProcessRecord record) {
        try {
            FileUtils.writeToFile(record.processName.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    new File(BEnvironment.getProcDir(record.bpid),"cmdline"));
            if(record.fingerprint==null)return;
            ProcessSlotOwner owner=new ProcessSlotOwner(record.bpid,record.userId,record.getPackageName(),record.processName,record.fingerprint);
            android.util.AtomicFile target=new android.util.AtomicFile(new File(BEnvironment.getProcDir(record.bpid),OWNER_FILE));
            java.io.FileOutputStream stream=target.startWrite();
            try {stream.write(owner.encode());target.finishWrite(stream);}
            catch(IOException error){target.failWrite(stream);throw error;}
        } catch(IOException error) { Slog.w(TAG,"Cannot persist process owner: "+error.getClass().getSimpleName()); }
    }

    private static void removeProc(ProcessRecord record) {
        ProcessSlotOwner owner=ProcessSlotOwner.read(new File(BEnvironment.getProcDir(record.bpid),OWNER_FILE));
        if(owner!=null && owner.belongsTo(record.bpid,record.userId,record.getPackageName(),record.processName)
                && owner.fingerprint.same(record.fingerprint)) {
            FileUtils.deleteDir(BEnvironment.getProcDir(record.bpid));
        }
    }

    private static void recordLifecycle(String message) {
        Slog.w(TAG,message);
        for(top.niunaijun.blackbox.app.configuration.AppLifecycleCallback callback:BlackBoxCore.get().getAppLifecycleCallbacks()) {
            try {
                callback.onCompatibilityWarning(message);
            } catch (RuntimeException error) {
                Slog.d(TAG, "Lifecycle compatibility callback failed: " + error.getMessage());
            }
        }
    }

    private void noteFailure(ProcessRecord record) {
        if(crashGuard.failed(record.userId,record.getPackageName(),record.processName,android.os.SystemClock.elapsedRealtime())) {
            recordLifecycle("Process crash loop paused: region="+record.userId+"; package="+record.getPackageName()
                    +"; process="+record.processName+"; cooldownMs="+ProcessCrashGuard.COOLDOWN_MS);
        }
    }

    private void dropRecordL(int key,ProcessRecord record) {
        synchronized(mProcessMap) {
            Map<String,ProcessRecord> map=mProcessMap.get(key);
            if(map!=null && map.get(record.processName)==record) {
                map.remove(record.processName);if(map.isEmpty())mProcessMap.remove(key);
            }
        }
        synchronized(mPidsSelfLocked){mPidsSelfLocked.remove(record);}
        record.initLock.open();removeProc(record);
    }

    private Map<Integer,Integer> liveSlots() {
        try {
            ActivityManager manager=(ActivityManager)BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> processes=manager==null?null:manager.getRunningAppProcesses();
            if(processes==null)return null;
            Map<Integer,Integer> live=new HashMap<>();
            for(ActivityManager.RunningAppProcessInfo process:processes) {
                int slot=parseBPid(process.processName);
                if(slot>=0 && slot<ProxyManifest.FREE_COUNT && process.uid==Process.myUid())live.put(slot,process.pid);
            }
            return live;
        } catch(RuntimeException unavailable){return null;}
    }

    private static void killVerified(ProcessRecord record) {
        ProcessFingerprint identity=record.fingerprint;
        if(identity!=null && identity.uid==Process.myUid() && identity.same(ProcessFingerprint.read(identity.pid))) {
            Process.killProcess(identity.pid);
        }
    }

    private void reclaimOrphanL(String pkg,String process,int region) {
        Map<Integer,Integer> live=liveSlots();if(live==null)return;
        for(Map.Entry<Integer,Integer> entry:live.entrySet()) {
            int slot=entry.getKey();
            if(initializingSlots.contains(slot))continue;
            boolean tracked=false;
            synchronized(mPidsSelfLocked) {
                for(ProcessRecord record:mPidsSelfLocked)if(record.bpid==slot){tracked=true;break;}
            }
            if(tracked)continue;
            File dir=BEnvironment.getProcDir(slot);
            ProcessSlotOwner owner=ProcessSlotOwner.read(new File(dir,OWNER_FILE));
            if(owner==null || (region>=0 && owner.region!=region) || !owner.pkg.equals(pkg)
                    || (process!=null && !owner.process.equals(process)) || owner.slot!=slot
                    || owner.fingerprint.pid!=entry.getValue()
                    || owner.fingerprint.uid!=Process.myUid()
                    || !owner.fingerprint.same(ProcessFingerprint.read(entry.getValue())))continue;
            Process.killProcess(entry.getValue());
            long until=android.os.SystemClock.elapsedRealtime()+RECLAIM_TIMEOUT_MS;
            while(owner.fingerprint.same(ProcessFingerprint.read(entry.getValue()))
                    && android.os.SystemClock.elapsedRealtime()<until)android.os.SystemClock.sleep(25);
            if(!owner.fingerprint.same(ProcessFingerprint.read(entry.getValue()))) {
                FileUtils.deleteDir(dir);
                recordLifecycle("Reclaimed orphan process: region="+region+"; package="+pkg+"; slot="+slot);
            }
        }
    }

    @Override
    public void systemReady() {
        // Preserve live-slot ownership across an engine restart. Unknown or
        // unreadable inventory is never treated as permission to delete/kill.
        Map<Integer,Integer> live=liveSlots();if(live==null)return;
        for(int slot=0;slot<ProxyManifest.FREE_COUNT;slot++) {
            if(!live.containsKey(slot))FileUtils.deleteDir(new File(BEnvironment.getProcDir(),String.valueOf(slot)));
        }
    }
}
