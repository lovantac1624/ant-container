"""Exercise the production startup policy with isolated, in-memory preferences."""
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parents[2]
source = (root / 'container/src/main/java/vn/antcontainer/GameLoginIsolation.java').read_text(encoding='utf-8')
source = '\n'.join(line for line in source.splitlines() if not line.startswith(('package ', 'import ')))
source = source.replace('android.provider.Settings.Secure.getString(app.getContentResolver(), "android_id")', '"actual"').replace('top.niunaijun.blackbox.utils.compat.RegionGameIdentity', 'RegionGameIdentity')
test = r'''
import java.util.*;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

@interface SuppressLint {
  String[] value();
}

class BEnvironment {
  static File getDataFilesDir(String pkg, int region) {
    File f = new File(System.getProperty("java.io.tmpdir"), "ant-test-" + pkg + "-" + region);
    f.mkdirs();
    return f;
  }
}

class Context {
  static final int MODE_PRIVATE=0;
  SharedPreferences prefs=new SharedPreferences(); int reads;
  java.io.File filesDir = new java.io.File(System.getProperty("java.io.tmpdir"), "ant-test-files");
  java.io.File getFilesDir() { filesDir.mkdirs(); return filesDir; }
  ClassLoader getClassLoader() { return getClass().getClassLoader(); }
  SharedPreferences getSharedPreferences(String name,int mode) {
    if(!name.equals("RIVERSDK_LOGIN_SP_STORAGE"))throw new AssertionError("wrong store");
    reads++;return prefs;
  }
}
class RiverSdkLoginHook {
  static void resetForNewSession() {}
  static void setup(Context c) {}
}
class SharedPreferences {
  Map<String,Object> values=new HashMap<>(); int edits; boolean writable=true;
  boolean getBoolean(String key,boolean fallback){return (boolean)values.getOrDefault(key,fallback);}
  String getString(String key,String fallback){return (String)values.getOrDefault(key,fallback);}
  Editor edit(){edits++;return new Editor();}
  class Editor {
    Map<String,Object> pending=new HashMap<>();
    Editor putBoolean(String k,boolean v){pending.put(k,v);return this;}
    Editor putString(String k,String v){pending.put(k,v);return this;}
    Editor remove(String k){pending.remove(k);values.remove(k);return this;}
    boolean commit(){if(!writable)return false;values.putAll(pending);return true;}
  }
}
class LaunchDiagnostics {static void record(String text){}}
class RegionGameIdentity {static boolean scoped=false, fresh=true; static boolean matches(String p,int r,String actual){return scoped;} static boolean isNewIdentity(){return fresh;}}
class GamePackages {static boolean isAntLegion(String p){return "com.global.antgameru".equals(p)||"com.global.antgame".equals(p);}}
public class GameLoginIsolationTest {
  static void check(boolean ok){if(!ok)throw new AssertionError();}
  public static void main(String[] args){
    String game="com.global.antgameru";
    RegionGameIdentity.scoped=true;RegionGameIdentity.fresh=true;
    Context first=new Context(),second=new Context();
    first.prefs.values.put("PREF_USERTYPE","EMAIL_TYPE");
    first.prefs.values.put("PREF_AUTOLOGIN_V2",true);
    first.prefs.values.put("PREF_PRE_UID","private-one");
    second.prefs.values.put("PREF_AUTOLOGIN_V2",true);
    second.prefs.values.put("PREF_PRE_UID","private-two");
    GameLoginIsolation.prepare(game,game,first,1);
    check(!first.prefs.getBoolean("PREF_AUTOLOGIN_V2",true));
    check(!first.prefs.getBoolean("PREF_AUTO_LOGON_FLAG",true));
    check(first.prefs.getString("PREF_USERTYPE","").isEmpty() || first.prefs.getString("PREF_USERTYPE","").equals("ANYNOMOUS_TYPE"));
    check(first.prefs.values.get("PREF_PRE_UID").equals("private-one"));
    check(second.prefs.getBoolean("PREF_AUTOLOGIN_V2",false));
    GameLoginIsolation.prepare(game,game,first,1);
    check(first.prefs.edits>=1);
    RegionGameIdentity.fresh=false;
    // An unfinished 0.107/0.108 EMAIL migration also clears auto-login.
    Context unfinished=new Context();unfinished.prefs.values.put("PREF_USERTYPE","EMAIL_TYPE");
    GameLoginIsolation.prepare(game,game,unfinished,5);
    check(unfinished.prefs.getString("PREF_USERTYPE","").isEmpty() || unfinished.prefs.getString("PREF_USERTYPE","").equals("ANYNOMOUS_TYPE"));
    // A valid signed-in session, e.g. real region 6, remains untouched.
    second.prefs.values.put("PREF_USERTYPE","EMAIL_TYPE");
    second.prefs.values.put("PREF_AUTO_LOGON_FLAG",true);
    GameLoginIsolation.prepare(game,game,second,6);
    check(second.prefs.edits==0);
    check(second.prefs.getString("PREF_USERTYPE","").equals("EMAIL_TYPE"));
    check(second.prefs.values.get("PREF_PRE_UID").equals("private-two"));
    for(String method:new String[]{"NORMAL_TYPE","MIGRATE_CODE"}) {
      Context credentials=new Context();credentials.prefs.values.put("PREF_USERTYPE",method);
      credentials.prefs.values.put("PREF_AUTOLOGIN_V2",false);
      credentials.prefs.values.put("PREF_AUTO_LOGON_FLAG",true);
      credentials.prefs.values.put("PREF_PRE_UID","own-credential-account");
      GameLoginIsolation.prepare(game,game,credentials,8);
      check(credentials.prefs.edits==0&&credentials.prefs.getString("PREF_USERTYPE","").equals(method));
    }
    Context other=new Context();
    GameLoginIsolation.prepare("com.google.android.gms","com.google.android.gms",other,1);
    GameLoginIsolation.prepare(game,game+":pushservice",other,1);
    GameLoginIsolation.prepare(game,game,other,0);
    check(other.reads==0);
    RegionGameIdentity.scoped=false;
    Context unsafe=new Context();unsafe.prefs.values.put("PREF_AUTOLOGIN_V2",true);
    unsafe.prefs.values.put("PREF_AUTO_LOGON_FLAG",true);unsafe.prefs.values.put("PREF_USERTYPE","EMAIL_TYPE");
    GameLoginIsolation.prepare(game,game,unsafe,7);
    check(!unsafe.prefs.getBoolean("PREF_AUTOLOGIN_V2",true));
    check(!unsafe.prefs.getBoolean("PREF_AUTO_LOGON_FLAG",true));
    check(unsafe.prefs.getString("PREF_USERTYPE","").isEmpty() || unsafe.prefs.getString("PREF_USERTYPE","").equals("EMAIL_TYPE"));
    Context empty=new Context();GameLoginIsolation.prepare(game,game,empty,3);
    check(!empty.prefs.getBoolean("PREF_AUTOLOGIN_V2",false));
    RegionGameIdentity.scoped=true;
    Context failed=new Context();failed.prefs.writable=false;
    GameLoginIsolation.prepare(game,game,failed,4);
    check(!failed.prefs.getBoolean("PREF_AUTOLOGIN_V2",false));
    System.out.println("PASS: guest startup, signed-in session retention, private credentials and safe unscoped fallback");
  }
}
'''
out = root / 'build/game-login-isolation-check'
out.mkdir(parents=True, exist_ok=True)
path = out / 'GameLoginIsolationTest.java'
path.write_text(test + source, encoding='utf-8')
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
subprocess.run([javac_cmd, '-encoding', 'UTF-8', '-d', str(out), str(path)], check=True)
subprocess.run([java_cmd, '-cp', str(out), 'GameLoginIsolationTest'], check=True)
