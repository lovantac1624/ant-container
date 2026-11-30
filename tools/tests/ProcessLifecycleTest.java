package top.niunaijun.blackbox.core.system;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class ProcessLifecycleTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[]args)throws Exception{
  ProcessCrashGuard guard=new ProcessCrashGuard();
  for(int n=0;n<3;n++)check(!guard.failed(1,"game","game",1000+n*100));
  check(guard.failed(1,"game","game",1300));check(guard.remaining(1,"game","game",1400)==19900);
  check(guard.remaining(2,"game","game",1400)==0&&guard.remaining(1,"other","game",1400)==0);
  check(!guard.failed(1,"game","game",2000));check(guard.remaining(1,"game","game",21300)==0);
  for(int n=0;n<20;n++){guard.forgetPackage(1,"game");check(!guard.failed(1,"game","game",22000+n));}
  guard.forgetPackage(-1,"game");check(guard.remaining(1,"game","game",22050)==0);
  check(!guard.failed(1,"game","game",60000));check(!guard.failed(1,"game","game",100000));
  String stat="77 (name with ) spaces) S";for(int n=0;n<18;n++)stat+=" 0";stat+=" 999 0";
  ProcessFingerprint fp=ProcessFingerprint.parse(77,stat,"Name: test\nUid:\t10110\t10110\t10110\t10110\n");
  check(fp!=null&&fp.pid==77&&fp.uid==10110&&fp.started==999);
  check(!fp.same(new ProcessFingerprint(77,10110,1000))&&!fp.same(new ProcessFingerprint(77,10111,999)));
  check(ProcessFingerprint.parse(78,stat,"Uid: 10110")==null);
  Path tmp=Files.createTempDirectory("owner-check");Path file=tmp.resolve("owner");
  ProcessSlotOwner owner=new ProcessSlotOwner(2,1,"game","game:push",fp);Files.write(file,owner.encode());
  ProcessSlotOwner loaded=ProcessSlotOwner.read(file.toFile());check(loaded.belongsTo(2,1,"game","game:push"));
  check(!loaded.belongsTo(2,2,"game","game:push")&&loaded.fingerprint.same(fp));
  Files.writeString(file,"slot=2\nregion=1\npid=77\n");check(ProcessSlotOwner.read(file.toFile())==null);
  Files.delete(file);Files.delete(tmp);
  try(ProcessInitExecutor executor=new ProcessInitExecutor(1)){
   CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);AtomicInteger leases=new AtomicInteger();
   long started=System.nanoTime();boolean timed=false;
   try{executor.call(()->{entered.countDown();release.await();return 7;},50,leases::incrementAndGet);}catch(TimeoutException expected){timed=true;}
   check(timed&&TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)<1000&&entered.getCount()==0&&leases.get()==0);
   boolean busy=false;try{executor.call(()->8,50,leases::incrementAndGet);}catch(RejectedExecutionException expected){busy=true;}
   check(busy&&leases.get()==1);release.countDown();
   for(int n=0;n<100&&leases.get()!=2;n++)Thread.sleep(5);check(leases.get()==2);
   Integer value=null;for(int n=0;n<100&&value==null;n++){try{value=executor.call(()->9,100,()->{});}catch(RejectedExecutionException busyAgain){Thread.sleep(5);}}
   check(value!=null&&value==9);
  }
  System.out.println("PASS crash cooldown/isolation/reset, PID reuse/owner validation, bounded init and late completion lease");
 }
}
