from pathlib import Path
import subprocess,os
root=Path(__file__).resolve().parents[2]
s=(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/BProcessManagerService.java').read_text(encoding='utf-8')
start=s.index('    private void reclaimOrphanL(');opening=s.index('{',start);end=opening+1;depth=1
while depth:depth+=(s[end]=='{')-(s[end]=='}');end+=1
method=s[start:end]
java=r'''import java.io.*;import java.util.*;import java.nio.file.*;
import top.niunaijun.blackbox.core.system.ProcessSlotOwner;
public class OrphanReclaimTest {
 static final String OWNER_FILE="ant-owner.properties";static final long RECLAIM_TIMEOUT_MS=500;
 static class BEnvironment {static File root;static File getProcDir(int n){File d=new File(root,""+n);d.mkdirs();return d;}}
 static class ProcessFingerprint {
  static final Map<Integer,top.niunaijun.blackbox.core.system.ProcessFingerprint> live=new HashMap<>();
  static top.niunaijun.blackbox.core.system.ProcessFingerprint read(int pid){return live.get(pid);}
 }
 static class Process {static final Set<Integer> killed=new HashSet<>();static int myUid(){return 10110;}static void killProcess(int pid){killed.add(pid);ProcessFingerprint.live.remove(pid);}}
 static class ProcessRecord {int bpid;ProcessRecord(int n){bpid=n;}}
 static class FileUtils {static void deleteDir(File d){}}
 final Set<Integer> initializingSlots=new HashSet<>();final List<ProcessRecord> mPidsSelfLocked=new ArrayList<>();
 final Map<Integer,Integer> inventory=new HashMap<>();Map<Integer,Integer> liveSlots(){return inventory;}
 static void recordLifecycle(String s){}
 void owner(int slot,int region,String pkg,String proc,long diskStart,long realStart)throws Exception{
  int pid=100+slot;inventory.put(slot,pid);
  top.niunaijun.blackbox.core.system.ProcessFingerprint fp=new top.niunaijun.blackbox.core.system.ProcessFingerprint(pid,10110,diskStart);
  Files.write(new File(BEnvironment.getProcDir(slot),OWNER_FILE).toPath(),new ProcessSlotOwner(slot,region,pkg,proc,fp).encode());
  ProcessFingerprint.live.put(pid,new top.niunaijun.blackbox.core.system.ProcessFingerprint(pid,10110,realStart));
 }
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 METHOD
 public static void main(String[]args)throws Exception{
  BEnvironment.root=Files.createTempDirectory("orphan-owner-test").toFile();OrphanReclaimTest t=new OrphanReclaimTest();
  t.owner(0,8,"game","game",1,1);t.owner(1,9,"game","game",2,2);t.owner(2,8,"other","other",3,3);
  t.owner(3,8,"game","game",4,5);t.owner(4,8,"game","game",6,6);t.owner(5,8,"game","game",7,7);
  t.initializingSlots.add(4);t.mPidsSelfLocked.add(new ProcessRecord(5));
  t.reclaimOrphanL("game","game",8);check(Process.killed.equals(new HashSet<>(Arrays.asList(100))));
  t.reclaimOrphanL("game",null,9);check(Process.killed.equals(new HashSet<>(Arrays.asList(100,101))));
  t.initializingSlots.clear();t.mPidsSelfLocked.clear();t.reclaimOrphanL("game",null,8);
  check(Process.killed.equals(new HashSet<>(Arrays.asList(100,101,104,105))));
  check(!Process.killed.contains(102)&&!Process.killed.contains(103));
  System.out.println("PASS production orphan cleanup: exact region/package, PID reuse, initializing and tracked slots protected");
 }
}'''.replace('METHOD',method)
out=root/'build/orphan-reclaim-check';out.mkdir(parents=True,exist_ok=True);path=out/'OrphanReclaimTest.java';path.write_text(java,encoding='utf-8')
clock=out/'android/os/SystemClock.java';clock.parent.mkdir(parents=True,exist_ok=True);clock.write_text('package android.os;public class SystemClock {static long now;public static long elapsedRealtime(){return now;}public static void sleep(long n){now+=n;}}')
slog=out/'top/niunaijun/blackbox/utils/Slog.java';slog.parent.mkdir(parents=True,exist_ok=True);slog.write_text('package top.niunaijun.blackbox.utils;public class Slog{public static void d(String t,String m){}public static void i(String t,String m){}public static void w(String t,String m){}public static void e(String t,String m){}}',encoding='utf-8')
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
subprocess.run([javac_cmd,'-encoding','UTF-8','-d',str(out),str(path),str(clock),str(slog),str(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/ProcessFingerprint.java'),str(root/'Bcore/src/main/java/top/niunaijun/blackbox/core/system/ProcessSlotOwner.java')],check=True)
subprocess.run([java_cmd,'-cp',str(out),'OrphanReclaimTest'],check=True)
