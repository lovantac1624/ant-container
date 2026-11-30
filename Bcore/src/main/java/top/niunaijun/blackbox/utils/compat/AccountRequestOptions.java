package top.niunaijun.blackbox.utils.compat;

import android.accounts.AccountManager;
import android.os.Bundle;

/** Set trusted caller metadata without changing the options supplied by the client. */
public final class AccountRequestOptions {
    private AccountRequestOptions() { }
    public static Bundle withCaller(Bundle original, int uid, int pid) {
        Bundle result = original == null ? new Bundle() : new Bundle(original);
        result.putInt(AccountManager.KEY_CALLER_UID, uid);
        result.putInt(AccountManager.KEY_CALLER_PID, pid);
        return result;
    }
}
