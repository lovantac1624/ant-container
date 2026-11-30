"""Run the production account lookup/add methods with small in-memory Android stand-ins."""
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parents[2]
source = (root / 'Bcore/src/main/java/top/niunaijun/blackbox/core/system/accounts/AccountStore.java').read_text(encoding='utf-8')

def method(signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

methods = method('    BUserAccounts getOrCreateUserAccounts(') + '\n' + method('    boolean addAccount(')

java = r'''
import java.util.*;
public class AccountIsolationTest {
  static final String TAG = "test";
  final Map<Integer,BUserAccounts> mUserAccountsMap = new HashMap<>();
  int saves;
  boolean saveAll() { saves++; return true; }
  void saveAllAccounts() { saves++; }
  BUserAccounts getUserAccounts(int userId) { return getOrCreateUserAccounts(userId); }
  boolean addAccountInternal(BUserAccounts u, Account a, String p, Bundle e, Map<String,Integer> v) { return addAccount(u, a, p, e, v); }
  void setAccountVisibility(Account a,String p,int v,BUserAccounts u) { u.getAccount(a).visibility.put(p,v); }
  static class Slog { static void d(String tag,String text) {} }
  static class Account { String name,type; Account(String n,String t){name=n;type=t;} }
  static class Bundle extends HashMap<String,String> { String getString(String k){return get(k);} }
  static class BAccount {
    Account account; String password; long updateLastAuthenticatedTime;
    Map<String,String> accountUserData=new HashMap<>(), authTokens=new HashMap<>();
    Map<String,Integer> visibility=new HashMap<>();
    void insertExtra(String k,String v){accountUserData.put(k,v);}
  }
  static class BUserAccounts {
    int userId; Object lock=new Object(); List<BAccount> accounts=new ArrayList<>();
    static BUserAccounts forUser(int u,Object ignored){BUserAccounts b=new BUserAccounts();b.userId=u;return b;}
    BAccount getAccount(Account a){return accounts.stream().filter(b->b.account.name.equals(a.name)&&b.account.type.equals(a.type)).findFirst().orElse(null);}
    BAccount addAccount(Account a){BAccount b=new BAccount();b.account=a;accounts.add(b);return b;}
  }
  static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
  public static void main(String[] args){
    AccountIsolationTest s=new AccountIsolationTest();
    BUserAccounts first=s.getUserAccounts(1);
    Account a=new Account("first","com.google");
    Bundle extras=new Bundle();extras.put("private","only-first");
    check(s.addAccountInternal(first,a,"secret-one",extras,Map.of("game",1)),"add first");
    first.getAccount(a).authTokens.put("auth","token-one");
    check(!s.mUserAccountsMap.containsKey(0),"adding an account must not create a global credential pool");
    int saves=s.saves;
    for(int u=2;u<=30;u++) {
      BUserAccounts empty=s.getUserAccounts(u);
      check(empty.accounts.isEmpty(),"empty region must not inherit credentials: "+u);
      check(empty.userId==u,"region identity");
    }
    check(s.saves==saves,"account reads must not save inherited accounts");
    BUserAccounts second=s.getUserAccounts(2);
    check(s.addAccountInternal(second,new Account("second","com.google"),"secret-two",null,null),"add second");
    check(second.accounts.size()==1&&first.accounts.size()==1,"accounts remain separate");
    check(second.getAccount(a)==null,"no first account in second region");
    BUserAccounts global=s.getUserAccounts(0);
    s.addAccountInternal(global,new Account("legacy","com.google"),"legacy-secret",null,null);
    check(s.getUserAccounts(31).accounts.isEmpty(),"legacy region zero must not seed a new region");
    check(s.getUserAccounts(1)==first&&first.getAccount(a).authTokens.get("auth").equals("token-one"),"existing credentials retained");
    check(!s.addAccountInternal(first,a,"replacement",null,null),"duplicate account rejected");
    check(first.getAccount(a).password.equals("secret-one"),"duplicate cannot overwrite credentials");
    System.out.println("PASS: account reads/additions isolate 31 regions and retain existing credentials");
  }
'''
java += methods + '\n}\n'
out = root / 'build/account-isolation-check'
out.mkdir(parents=True, exist_ok=True)
(out / 'AccountIsolationTest.java').write_text(java, encoding='utf-8')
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
subprocess.run([javac_cmd, '-encoding', 'UTF-8', '-d', str(out), str(out / 'AccountIsolationTest.java')], check=True)
subprocess.run([java_cmd, '-cp', str(out), 'AccountIsolationTest'], check=True)
