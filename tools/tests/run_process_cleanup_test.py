from pathlib import Path
import subprocess,os
root=Path(__file__).resolve().parents[2]
s=(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/BProcessManagerService.java').read_text(encoding='utf-8')
def method(signature):
 start=s.index(signature); opening=s.index('{',start);depth=1;end=opening+1
 while depth:
  depth+=(s[end]=='{')-(s[end]=='}');end+=1
 return s[start:end]
methods='\n'.join(method(sig) for sig in ['    public void onProcessDie(', '    public void killAllByPackageName(', '    public void killPackageAsUser('])
java=r'''import java.util.*;
public class ProcessCleanupTest {
 final top.niunaijun.blackbox.core.system.ProcessCrashGuard crashGuard = new top.niunaijun.blackbox.core.system.ProcessCrashGuard();
 final top.niunaijun.blackbox.core.system.ProcessStartPolicy startPolicy = new top.niunaijun.blackbox.core.system.ProcessStartPolicy();
 int failures;long clock=1000;
 void notifyProcessDied(int bpid){}
 void noteFailure(ProcessRecord r){failures++;crashGuard.failed(r.userId,r.getPackageName(),r.processName,clock++);}
 void reclaimOrphanL(String p,String process,int region){}
 final Object mProcessLock=new Object();
 final Map<Integer,Map<String,ProcessRecord>> mProcessMap=new HashMap<>();
 final List<ProcessRecord> mPidsSelfLocked=new ArrayList<>();
 static class BUserHandle {static int getUid(int region,int app){return region*100000+app;} static int getAppId(int uid){return uid%100000;}}
 static class Lock {void open(){}}
 static class ProcessRecord {boolean expectedExit;Lock initLock=new Lock();int buid=10001,bpid=1,userId,kills;String processName="game";ProcessRecord(int r){userId=r;}void kill(){expectedExit=true;kills++;}String getPackageName(){return "game";}}
 static class BPackageManagerService {static BPackageManagerService get(){return new BPackageManagerService();}int getAppId(String s){return "game".equals(s)?10001:10002;}}
 static class BActivityManagerService {static final List<Integer> clearedBpids=new ArrayList<>();static BActivityManagerService get(){return new BActivityManagerService();}void clearPendingStubIntent(int bpid){clearedBpids.add(bpid);}}
 static class BNotificationManagerService {static BNotificationManagerService get(){return new BNotificationManagerService();}void deletePackageNotification(String s,int r){}}
 void removeProc(ProcessRecord r){}
 void add(ProcessRecord r){mProcessMap.computeIfAbsent(BUserHandle.getUid(r.userId,r.buid),k->new HashMap<>()).put(r.processName,r);mPidsSelfLocked.add(r);}
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 METHODS
 public static void main(String[] args){
  BActivityManagerService.clearedBpids.clear();
  ProcessCleanupTest p=new ProcessCleanupTest();ProcessRecord a=new ProcessRecord(1),b=new ProcessRecord(2);p.add(a);p.add(b);p.onProcessDie(a);
  check(!p.mProcessMap.containsKey(110001)&&p.mProcessMap.get(210001).get("game")==b);check(a.kills==0&&p.failures==1&&BActivityManagerService.clearedBpids.size()==1);
  ProcessRecord old=new ProcessRecord(1),replacement=new ProcessRecord(1);p.add(old);p.add(replacement);p.onProcessDie(old);check(p.mProcessMap.get(110001).get("game")==replacement);
  p.killPackageAsUser("game",1);check(replacement.kills==1&&b.kills==0&&p.mProcessMap.containsKey(210001));check(p.startPolicy.isStopped(1,"game")&&!p.startPolicy.isStopped(2,"game")); int failureCount=p.failures;p.onProcessDie(replacement);check(p.failures==failureCount);
  ProcessRecord c=new ProcessRecord(3);p.add(c);p.killAllByPackageName("game");check(p.mProcessMap.isEmpty()&&p.mPidsSelfLocked.isEmpty()&&b.kills==1&&c.kills==1);
  ProcessCleanupTest q=new ProcessCleanupTest();
  for(int n=0;n<4;n++){ProcessRecord r=new ProcessRecord(4);q.add(r);q.onProcessDie(r);}
  check(q.crashGuard.remaining(4,"game","game",1004)>0&&q.crashGuard.remaining(5,"game","game",1004)==0);
  q.killPackageAsUser("game",4);check(q.crashGuard.remaining(4,"game","game",1004)==0&&q.startPolicy.isStopped(4,"game")&&!q.startPolicy.isStopped(5,"game"));
  for(int n=0;n<20;n++){ProcessRecord r=new ProcessRecord(4);q.add(r);q.killPackageAsUser("game",4);q.onProcessDie(r);}
  check(q.crashGuard.remaining(4,"game","game",1004)==0);
  System.out.println("Production process cleanup: region isolation, late death callback, stop-one and stop-all PASS");
 }
}'''.replace('METHODS',methods)
out=root/'build/process-cleanup-check';out.mkdir(parents=True,exist_ok=True);path=out/'ProcessCleanupTest.java';path.write_text(java,encoding='utf-8')
import shutil

def get_jdk_tool(name):
    if shutil.which(name):
        return name
    ext = '.exe' if os.name == 'nt' else ''
    if 'JAVA_HOME' in os.environ:
        bin_dir = Path(os.environ['JAVA_HOME']) / 'bin'
        for cand in [bin_dir / f'{name}{ext}', bin_dir / name]:
            if cand.exists():
                return str(cand)
    fallback = Path(r'C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot\bin') / f'{name}{ext}'
    return str(fallback) if fallback.exists() else f'{name}{ext}'

javac_cmd = get_jdk_tool('javac')
java_cmd = get_jdk_tool('java')
subprocess.run([javac_cmd,'-encoding','UTF-8','-d',str(out),str(path),str(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/ProcessCrashGuard.java'),str(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/ProcessStartPolicy.java')],check=True)
subprocess.run([java_cmd,'-cp',str(out),'ProcessCleanupTest'],check=True)
