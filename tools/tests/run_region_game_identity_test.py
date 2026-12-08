"""Test production identity persistence and provider-call scoping without a device."""
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parents[2]
out = root / 'build/region-game-identity-check'
out.mkdir(parents=True, exist_ok=True)
files = {
'android/content/Context.java': '''package android.content;
public class Context { public static final int MODE_PRIVATE=0;
 public final SharedPreferences prefs; private final java.io.File dir;
 public Context(){this(temp());}
 public Context(java.io.File root){dir=root;dir.mkdirs();prefs=new SharedPreferences(new java.io.File(root,"identity.properties"));}
 private static java.io.File temp(){try{return java.nio.file.Files.createTempDirectory("ant-identity-test").toFile();}catch(Exception e){throw new RuntimeException(e);}}
 public java.io.File getFilesDir(){return dir;}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
}''',
'android/content/SharedPreferences.java': '''package android.content;
public class SharedPreferences {
 public java.util.Map<String,String> values=new java.util.HashMap<>(); public boolean writable=true;
 private final java.io.File file;private boolean loaded;
 public SharedPreferences(java.io.File f){file=f;}
 public String getString(String k,String fallback){
  if(!loaded){loaded=true;if(file.exists())try(java.io.FileInputStream in=new java.io.FileInputStream(file)){
   java.util.Properties p=new java.util.Properties();p.load(in);for(String key:p.stringPropertyNames())values.put(key,p.getProperty(key));
  }catch(Exception e){throw new RuntimeException(e);}}
  return values.getOrDefault(k,fallback);
 }
 public Editor edit(){return new Editor();}
 public class Editor {String key,value;
 public Editor putString(String k,String v){key=k;value=v;return this;}
 public boolean commit(){if(!writable)return false;values.put(key,value);
  try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){
   java.util.Properties p=new java.util.Properties();p.putAll(values);p.store(out,"");return true;
  }catch(Exception e){return false;}}}
}''',
'android/os/Bundle.java': '''package android.os;
public class Bundle {private final java.util.Map<String,String> values=new java.util.HashMap<>();
 public void putString(String k,String v){values.put(k,v);}
 public String getString(String k){return values.get(k);}
}''',
'top/niunaijun/blackbox/utils/Slog.java': '''package top.niunaijun.blackbox.utils;
public class Slog {
 public static void d(String tag,String msg){}
 public static void i(String tag,String msg){}
 public static void w(String tag,String msg){}
 public static void e(String tag,String msg){}
}''',
'RegionGameIdentityTest.java': '''import android.content.Context;
import android.os.Bundle;
import top.niunaijun.blackbox.utils.compat.RegionGameIdentity;
public class RegionGameIdentityTest {
 static String pkg="com.global.antgameru";
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static Bundle read(int region){return RegionGameIdentity.intercept(pkg,region,"call",new Object[]{new Object(),"settings","GET_secure","android_id",null});}
 public static void main(String[] args) throws Exception {
  if(args.length>0){Context child=new Context(new java.io.File(args[0]));RegionGameIdentity.prepare(child,pkg,1);System.out.println(read(1).getString("value"));return;}
  Context a=new Context(),b=new Context();
  RegionGameIdentity.prepare(a,pkg,1);
  String first=read(1).getString("value");
  check(first.matches("[0-9a-f]{16}")&&RegionGameIdentity.isNewIdentity());
  check(RegionGameIdentity.matches(pkg,1,first));
  check(read(2)==null);
  RegionGameIdentity.prepare(b,pkg,2);
  String second=read(2).getString("value");
  check(!first.equals(second)&&RegionGameIdentity.isNewIdentity());
  RegionGameIdentity.prepare(a,pkg,1);
  check(first.equals(read(1).getString("value"))&&!RegionGameIdentity.isNewIdentity());
  for(String method:new String[]{"query","insert","update","delete"})
   check(RegionGameIdentity.intercept(pkg,1,method,new Object[]{"GET_secure","android_id"})==null);
  check(RegionGameIdentity.intercept(pkg,1,"call",new Object[]{"PUT_secure","android_id"})==null);
  check(RegionGameIdentity.intercept(pkg,1,"call",new Object[]{"GET_global","android_id"})==null);
  check(RegionGameIdentity.intercept(pkg,1,"call",new Object[]{"GET_secure","other_key"})==null);
  check(RegionGameIdentity.intercept(pkg,1,"call",null)==null);
  check(RegionGameIdentity.intercept("com.google.android.gms",1,"call",new Object[]{"GET_secure","android_id"})==null);
  check(RegionGameIdentity.intercept(pkg,0,"call",new Object[]{"GET_secure","android_id"})==null);
  check(!RegionGameIdentity.matches(pkg,2,first));
  Context replaced=new Context();RegionGameIdentity.prepare(replaced,pkg,1);
  check(!first.equals(read(1).getString("value")));
  Context denied=new Context();denied.prefs.writable=false;boolean threw=false;
  try{RegionGameIdentity.prepare(denied,pkg,3);}catch(IllegalStateException e){threw=true;}
  check(threw);
  java.io.File shared=java.nio.file.Files.createTempDirectory("ant-identity-race").toFile();
  java.util.List<Process> children=new java.util.ArrayList<>();
  String jvm = java.nio.file.Paths.get(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString();
  for(int i=0;i<8;i++)children.add(new ProcessBuilder(jvm,"-cp",System.getProperty("java.class.path"),"RegionGameIdentityTest",shared.getAbsolutePath()).redirectErrorStream(true).start());
  java.util.Set<String> observed=new java.util.HashSet<>();
  for(Process child:children){check(child.waitFor(15,java.util.concurrent.TimeUnit.SECONDS));String value=new String(child.getInputStream().readAllBytes()).trim();check(child.exitValue()==0&&value.matches("[0-9a-f]{16}"));observed.add(value);}
  check(observed.size()==1);
  Context locked=new Context();
  try(java.io.RandomAccessFile file=new java.io.RandomAccessFile(new java.io.File(locked.getFilesDir(),".ant-region-identity.lock"),"rw");java.nio.channels.FileLock lock=file.getChannel().lock()){
    long start=System.nanoTime();boolean timeout=false;
    try{RegionGameIdentity.prepare(locked,pkg,9);}catch(IllegalStateException e){timeout=e.getCause() instanceof java.io.IOException;}
    check(timeout&&(System.nanoTime()-start)<4_000_000_000L);
  }
  System.out.println("PASS: persistent scoped IDs, safe failures, and eight simultaneous processes agree on one identity");
 }
}'''
}
paths = []
for name, contents in files.items():
    path = out / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(contents, encoding='utf-8')
    paths.append(str(path))
paths.append(str(root / 'Bcore/src/main/java/top/niunaijun/blackbox/utils/compat/RegionGameIdentity.java'))
paths.append(str(root / 'Bcore/src/main/java/top/niunaijun/blackbox/utils/compat/GamePackages.java'))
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
subprocess.run([javac_cmd, '-encoding', 'UTF-8', '-d', str(out)] + paths, check=True)
subprocess.run([java_cmd, '-cp', str(out), 'RegionGameIdentityTest'], check=True)
