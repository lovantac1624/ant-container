package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.IAccountAuthenticator;
import android.accounts.IAccountAuthenticatorResponse;
import android.accounts.IAccountManagerResponse;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.RemoteException;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.am.BActivityManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.proxy.record.ProxyServiceRecord;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Base Binder/ServiceConnection session bridging {@link BAccountManagerService}
 * calls to an app's {@link IAccountAuthenticator} service.
 */
abstract class AccountAuthenticatorSession extends IAccountAuthenticatorResponse.Stub
        implements IBinder.DeathRecipient, ServiceConnection {
    private static final String TAG = "AccountManagerService";
    private static final int MESSAGE_TIMED_OUT = 3;

    interface Host {
        Context getContext();

        BPackageManagerService getPackageManagerService();

        Handler getHandler();

        LinkedHashMap<String, AccountAuthenticatorSession> getSessions();

        AccountStore getStore();

        AuthenticatorRegistry getAuthenticators();
    }

    protected final Host mHost;
    protected final BUserAccounts mAccounts;
    IAccountManagerResponse mResponse;
    final String mAccountType;
    final boolean mExpectActivityLaunch;
    final long mCreationTime;
    final String mAccountName;
    final boolean mAuthDetailsRequired;
    final boolean mUpdateLastAuthenticatedTime;
    private final boolean mStripAuthTokenFromResult;

    public int mNumResults = 0;
    private int mNumRequestContinued = 0;
    private int mNumErrors = 0;

    IAccountAuthenticator mAuthenticator = null;
    private boolean mServiceBound;

    AccountAuthenticatorSession(Host host, BUserAccounts accounts, IAccountManagerResponse response,
                                String accountType, boolean expectActivityLaunch,
                                boolean stripAuthTokenFromResult, String accountName,
                                boolean authDetailsRequired) {
        this(host, accounts, response, accountType, expectActivityLaunch,
                stripAuthTokenFromResult, accountName, authDetailsRequired, false);
    }

    AccountAuthenticatorSession(Host host, BUserAccounts accounts, IAccountManagerResponse response,
                                String accountType, boolean expectActivityLaunch,
                                boolean stripAuthTokenFromResult, String accountName,
                                boolean authDetailsRequired, boolean updateLastAuthenticatedTime) {
        if (accountType == null) throw new IllegalArgumentException("accountType is null");
        mHost = host;
        mAccounts = accounts;
        mStripAuthTokenFromResult = stripAuthTokenFromResult;
        mResponse = response;
        mAccountType = accountType;
        mExpectActivityLaunch = expectActivityLaunch;
        mCreationTime = SystemClock.elapsedRealtime();
        mAccountName = accountName;
        mAuthDetailsRequired = authDetailsRequired;
        mUpdateLastAuthenticatedTime = updateLastAuthenticatedTime;

        LinkedHashMap<String, AccountAuthenticatorSession> sessions = mHost.getSessions();
        synchronized (sessions) {
            sessions.put(toString(), this);
        }
        if (response != null) {
            try {
                response.asBinder().linkToDeath(this, 0);
            } catch (RemoteException e) {
                mResponse = null;
                binderDied();
            }
        }
    }

    private void reportStage(String stage) {
        String message = "Account session: region=" + mAccounts.userId + "; type=" + mAccountType + "; " + stage;
        Slog.i(TAG, message);
        for (AppLifecycleCallback callback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            try {
                callback.onCompatibilityWarning(message);
            } catch (Throwable error) {
                Slog.d(TAG, "Lifecycle compatibility callback failed: " + error.getMessage());
            }
        }
    }

    IAccountManagerResponse getResponseAndClose() {
        if (mResponse == null) {
            return null;
        }
        IAccountManagerResponse response = mResponse;
        close();
        return response;
    }

    protected boolean checkKeyIntent(int authUid, Intent intent) {
        if (intent.getClipData() == null) {
            intent.setClipData(ClipData.newPlainText(null, null));
        }
        intent.setFlags(intent.getFlags() & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
        long bid = Binder.clearCallingIdentity();
        try {
            Intent lookup = intent.getComponent() == null && intent.getSelector() != null
                    ? intent.getSelector() : intent;
            ResolveInfo resolveInfo = mHost.getPackageManagerService()
                    .resolveActivity(intent, 0, lookup.getType(), mAccounts.userId);
            boolean resolved = resolveInfo != null && resolveInfo.activityInfo != null;
            reportStage("intent-validation: component=" + lookup.getComponent()
                    + "; package=" + lookup.getPackage()
                    + "; hasType=" + (lookup.getType() != null)
                    + "; resolved=" + resolved);
            return resolved;
        } finally {
            Binder.restoreCallingIdentity(bid);
        }
    }

    void close() {
        LinkedHashMap<String, AccountAuthenticatorSession> sessions = mHost.getSessions();
        synchronized (sessions) {
            if (sessions.remove(toString()) == null) {
                return;
            }
        }
        if (mResponse != null) {
            mResponse.asBinder().unlinkToDeath(this, 0);
            mResponse = null;
        }
        cancelTimeout();
        unbind();
    }

    @Override
    public void binderDied() {
        mResponse = null;
        close();
    }

    protected String toDebugString() {
        return toDebugString(SystemClock.elapsedRealtime());
    }

    protected String toDebugString(long now) {
        return "Session: expectLaunch " + mExpectActivityLaunch
                + ", connected " + (mAuthenticator != null)
                + ", stats (" + mNumResults + "/" + mNumRequestContinued
                + "/" + mNumErrors + ")"
                + ", lifetime " + ((now - mCreationTime) / 1000.0);
    }

    void bind() {
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "initiating bind to authenticator type " + mAccountType);
        }
        if (!bindToAuthenticator(mAccountType)) {
            Log.d(TAG, "bind attempt failed for " + toDebugString());
            onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "bind failure");
        }
    }

    private void unbind() {
        mAuthenticator = null;
        if (mServiceBound) {
            mServiceBound = false;
            try {
                mHost.getContext().unbindService(this);
            } catch (IllegalArgumentException error) {
                reportStage("unbind-not-registered");
            }
        }
    }

    public void cancelTimeout() {
        mHost.getHandler().removeMessages(MESSAGE_TIMED_OUT, this);
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        reportStage("connected=" + name + "; binderPresent=" + (service != null));
        if (service == null) {
            onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "null binding");
            return;
        }
        mAuthenticator = IAccountAuthenticator.Stub.asInterface(service);
        try {
            run();
        } catch (RemoteException e) {
            reportStage("remote-call-failed; errorType=" + e.getClass().getName());
            onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "remote exception");
        } catch (RuntimeException error) {
            reportStage("authenticator-call-failed; errorType=" + error.getClass().getName());
            onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "remote exception");
        }
    }

    @Override
    public void onNullBinding(ComponentName name) {
        reportStage("null-binding=" + name);
        onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "null binding");
    }

    @Override
    public void onBindingDied(ComponentName name) {
        reportStage("binding-died=" + name);
        onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "binding died");
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        reportStage("disconnected=" + name);
        mAuthenticator = null;
        IAccountManagerResponse response = getResponseAndClose();
        if (response != null) {
            try {
                response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "disconnected");
            } catch (RemoteException e) {
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "Session.onServiceDisconnected: caught RemoteException while responding", e);
                }
            }
        }
    }

    public abstract void run() throws RemoteException;

    public void onTimedOut() {
        IAccountManagerResponse response = getResponseAndClose();
        if (response != null) {
            try {
                response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "timeout");
            } catch (RemoteException e) {
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "Session.onTimedOut: caught RemoteException while responding", e);
                }
            }
        }
    }

    @Override
    public void onResult(Bundle result) {
        mNumResults++;
        Intent intent = null;
        if (result != null) {
            boolean isSuccessfulConfirmCreds = result.getBoolean(AccountManager.KEY_BOOLEAN_RESULT, false);
            boolean isSuccessfulUpdateCredsOrAddAccount = result.containsKey(AccountManager.KEY_ACCOUNT_NAME)
                    && result.containsKey(AccountManager.KEY_ACCOUNT_TYPE);

            boolean needUpdate = mUpdateLastAuthenticatedTime
                    && (isSuccessfulConfirmCreds || isSuccessfulUpdateCredsOrAddAccount);
            if (needUpdate || mAuthDetailsRequired) {
                boolean accountPresent = mHost.getStore().isAccountPresent(mAccountName, mAccountType, mAccounts.userId);
                if (needUpdate && accountPresent) {
                    mAccounts.updateLastAuthenticatedTime(new Account(mAccountName, mAccountType));
                }
                if (mAuthDetailsRequired) {
                    long lastAuthenticatedTime = accountPresent
                            ? mAccounts.findAccountLastAuthenticatedTime(new Account(mAccountName, mAccountType))
                            : -1;
                    result.putLong(AccountManager.KEY_LAST_AUTHENTICATED_TIME, lastAuthenticatedTime);
                }
            }
        }
        if (result != null && (intent = result.getParcelable(AccountManager.KEY_INTENT)) != null) {
            if (!checkKeyIntent(Binder.getCallingUid(), intent)) {
                onError(AccountManager.ERROR_CODE_INVALID_RESPONSE, "invalid intent in bundle returned");
                return;
            }
        }
        if (result != null && !TextUtils.isEmpty(result.getString(AccountManager.KEY_AUTHTOKEN))) {
            String accountName = result.getString(AccountManager.KEY_ACCOUNT_NAME);
            String accountType = result.getString(AccountManager.KEY_ACCOUNT_TYPE);
            if (!TextUtils.isEmpty(accountName) && !TextUtils.isEmpty(accountType)) {
                new Account(accountName, accountType);
            }
        }
        IAccountManagerResponse response = (mExpectActivityLaunch && result != null
                && result.containsKey(AccountManager.KEY_INTENT))
                ? mResponse : getResponseAndClose();
        if (response != null) {
            try {
                if (result == null) {
                    if (Log.isLoggable(TAG, Log.VERBOSE)) {
                        Log.v(TAG, getClass().getSimpleName() + " calling onError() on response " + response);
                    }
                    response.onError(AccountManager.ERROR_CODE_INVALID_RESPONSE, "null bundle returned");
                } else {
                    if (mStripAuthTokenFromResult) {
                        result.remove(AccountManager.KEY_AUTHTOKEN);
                    }
                    if (Log.isLoggable(TAG, Log.VERBOSE)) {
                        Log.v(TAG, getClass().getSimpleName() + " calling onResult() on response " + response);
                    }
                    if (result.getInt(AccountManager.KEY_ERROR_CODE, -1) > 0 && intent == null) {
                        response.onError(result.getInt(AccountManager.KEY_ERROR_CODE),
                                result.getString(AccountManager.KEY_ERROR_MESSAGE));
                    } else {
                        response.onResult(result);
                    }
                }
            } catch (RemoteException e) {
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "failure while notifying response", e);
                }
            }
        }
    }

    @Override
    public void onRequestContinued() {
        mNumRequestContinued++;
    }

    @Override
    public void onError(int errorCode, String errorMessage) {
        mNumErrors++;
        IAccountManagerResponse response = getResponseAndClose();
        if (response != null) {
            if (Log.isLoggable(TAG, Log.VERBOSE)) {
                Log.v(TAG, getClass().getSimpleName() + " calling onError() on response " + response);
            }
            try {
                response.onError(errorCode, errorMessage);
            } catch (RemoteException e) {
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "Session.onError: caught RemoteException while responding", e);
                }
            }
        } else if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "Session.onError: already closed");
        }
    }

    private boolean bindToAuthenticator(String authenticatorType) {
        AuthenticatorRegistry.AuthenticatorInfo authenticatorInfo =
                mHost.getAuthenticators().findAuthenticator(authenticatorType, mAccounts.userId);
        Slog.i(TAG, "Authenticator bind: type=" + authenticatorType + "; region=" + mAccounts.userId
                + "; available=" + (authenticatorInfo != null));
        if (authenticatorInfo == null) {
            if (Log.isLoggable(TAG, Log.VERBOSE)) {
                Log.v(TAG, "there is no authenticator for " + authenticatorType + ", bailing out");
            }
            return false;
        }

        Intent intent = new Intent();
        intent.setAction(AccountManager.ACTION_AUTHENTICATOR_INTENT);
        ComponentName componentName = new ComponentName(
                authenticatorInfo.serviceInfo.packageName, authenticatorInfo.serviceInfo.name);
        intent.setComponent(componentName);
        intent.putExtra("_B_|_UserId", mAccounts.userId);

        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "performing bindService to " + componentName);
        }
        try {
            BProcessManagerService.get().allowRegionGoogleServices(mAccounts.userId);
            Intent proxy = BActivityManagerService.get().bindService(intent, null, null, mAccounts.userId);
            ProxyServiceRecord record = proxy == null ? null : ProxyServiceRecord.create(proxy);
            if (proxy == null || proxy.getComponent() == null
                    || !BlackBoxCore.getHostPkg().equals(proxy.getComponent().getPackageName())
                    || record.mUserId != mAccounts.userId || record.mServiceInfo == null
                    || !componentName.equals(new ComponentName(record.mServiceInfo.packageName, record.mServiceInfo.name))) {
                reportStage("proxy-routing-failed; target=" + componentName);
                return false;
            }
            reportStage("binding-proxy=" + proxy.getComponent() + "; target=" + componentName);
            mServiceBound = true;
            mServiceBound = mHost.getContext().bindService(proxy, this, Context.BIND_AUTO_CREATE);
            reportStage("bind-accepted=" + mServiceBound);
            return mServiceBound;
        } catch (Exception error) {
            mServiceBound = false;
            reportStage("bind-exception; errorType=" + error.getClass().getName());
            return false;
        }
    }

    static final class RemoveAccountSession extends AccountAuthenticatorSession {
        final Account mAccount;

        RemoveAccountSession(Host host, BUserAccounts accounts, IAccountManagerResponse response,
                             Account account, boolean expectActivityLaunch) {
            super(host, accounts, response, account.type, expectActivityLaunch,
                    true, account.name, false);
            mAccount = account;
        }

        @Override
        protected String toDebugString(long now) {
            return super.toDebugString(now) + ", removeAccount, account " + mAccount;
        }

        @Override
        public void run() throws RemoteException {
            mAuthenticator.getAccountRemovalAllowed(this, mAccount);
        }

        @Override
        public void onResult(Bundle result) {
            if (result != null && result.containsKey(AccountManager.KEY_BOOLEAN_RESULT)
                    && !result.containsKey(AccountManager.KEY_INTENT)) {
                if (result.getBoolean(AccountManager.KEY_BOOLEAN_RESULT)) {
                    mHost.getStore().removeAccount(mAccounts, mAccount);
                }
                IAccountManagerResponse response = getResponseAndClose();
                if (response != null) {
                    if (Log.isLoggable(TAG, Log.VERBOSE)) {
                        Log.v(TAG, getClass().getSimpleName() + " calling onResult() on response " + response);
                    }
                    try {
                        response.onResult(result);
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Error calling onResult()", e);
                    }
                }
            }
            super.onResult(result);
        }
    }

    static final class GetAccountsByTypeAndFeatureSession extends AccountAuthenticatorSession {
        private final String[] mFeatures;
        private volatile Account[] mAccountsOfType = null;
        private volatile ArrayList<Account> mAccountsWithFeatures = null;
        private volatile int mCurrentAccount = 0;
        private final String mPackageName;
        private final boolean mIncludeManagedNotVisible;

        GetAccountsByTypeAndFeatureSession(Host host, BUserAccounts accounts,
                                           IAccountManagerResponse response, String type,
                                           String[] features, String packageName,
                                           boolean includeManagedNotVisible) {
            super(host, accounts, response, type, false, true, null, false);
            mFeatures = features;
            mPackageName = packageName;
            mIncludeManagedNotVisible = includeManagedNotVisible;
        }

        @Override
        public void run() throws RemoteException {
            mAccountsOfType = mHost.getAuthenticators().getAccountsFromCache(
                    mAccounts, mAccountType, mPackageName, mIncludeManagedNotVisible);
            mAccountsWithFeatures = new ArrayList<>(mAccountsOfType.length);
            mCurrentAccount = 0;
            checkAccount();
        }

        public void checkAccount() {
            if (mCurrentAccount >= mAccountsOfType.length) {
                sendResult();
                return;
            }
            IAccountAuthenticator accountAuthenticator = mAuthenticator;
            if (accountAuthenticator == null) {
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "checkAccount: aborting session since we are no longer"
                            + " connected to the authenticator, " + toDebugString());
                }
                return;
            }
            try {
                accountAuthenticator.hasFeatures(this, mAccountsOfType[mCurrentAccount], mFeatures);
            } catch (RemoteException e) {
                onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "remote exception");
            }
        }

        @Override
        public void onResult(Bundle result) {
            mNumResults++;
            if (result == null) {
                onError(AccountManager.ERROR_CODE_INVALID_RESPONSE, "null bundle");
                return;
            }
            if (result.getBoolean(AccountManager.KEY_BOOLEAN_RESULT, false)) {
                mAccountsWithFeatures.add(mAccountsOfType[mCurrentAccount]);
            }
            mCurrentAccount++;
            checkAccount();
        }

        public void sendResult() {
            IAccountManagerResponse response = getResponseAndClose();
            if (response != null) {
                try {
                    Account[] accounts = mAccountsWithFeatures.toArray(new Account[0]);
                    if (Log.isLoggable(TAG, Log.VERBOSE)) {
                        Log.v(TAG, getClass().getSimpleName() + " calling onResult() on response " + response);
                    }
                    Bundle result = new Bundle();
                    result.putParcelableArray(AccountManager.KEY_ACCOUNTS, accounts);
                    response.onResult(result);
                } catch (RemoteException e) {
                    if (Log.isLoggable(TAG, Log.VERBOSE)) {
                        Log.v(TAG, "failure while notifying response", e);
                    }
                }
            }
        }

        @Override
        protected String toDebugString(long now) {
            return super.toDebugString(now) + ", getAccountsByTypeAndFeatures, "
                    + (mFeatures != null ? TextUtils.join(",", mFeatures) : null);
        }
    }
}
