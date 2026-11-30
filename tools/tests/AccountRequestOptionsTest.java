import android.accounts.AccountManager;
import android.os.Bundle;
import top.niunaijun.blackbox.utils.compat.AccountRequestOptions;

public class AccountRequestOptionsTest {
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    public static void main(String[] args) {
        Bundle options = new Bundle();
        options.putString("androidPackageName", "vn.antcontainer.experimental");
        options.putInt(AccountManager.KEY_CALLER_UID, 1000);
        options.putInt(AccountManager.KEY_CALLER_PID, 1);
        Bundle result = AccountRequestOptions.withCaller(options, 10123, 500);
        check(result != options);
        check(result.getInt(AccountManager.KEY_CALLER_UID) == 10123);
        check(result.getInt(AccountManager.KEY_CALLER_PID) == 500);
        check("vn.antcontainer.experimental".equals(result.getString("androidPackageName")));
        check(options.getInt(AccountManager.KEY_CALLER_UID) == 1000 && options.getInt(AccountManager.KEY_CALLER_PID) == 1);
        Bundle empty = AccountRequestOptions.withCaller(null, 10234, 600);
        check(empty.getInt(AccountManager.KEY_CALLER_UID) == 10234);
        check(empty.getInt(AccountManager.KEY_CALLER_PID) == 600);
        System.out.println("PASS: " + checks + " account caller metadata checks (host Bundle double)");
    }
}
