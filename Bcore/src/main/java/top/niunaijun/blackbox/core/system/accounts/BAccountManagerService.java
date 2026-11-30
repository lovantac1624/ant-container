package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.AbstractAccountAuthenticator;
import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.accounts.IAccountManagerResponse;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.Process;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.util.Preconditions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.PackageMonitor;
import top.niunaijun.blackbox.utils.ArrayUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.AccountManagerCompat;
import top.niunaijun.blackbox.utils.compat.AccountRequestOptions;

@SuppressLint("InlinedApi")
public class BAccountManagerService extends IBAccountManagerService.Stub
        implements ISystemService, PackageMonitor, AccountAuthenticatorSession.Host {
    private static final String TAG = "AccountManagerService";

    private static final BAccountManagerService sService = new BAccountManagerService();

    private final Context mContext;
    private final BPackageManagerService mPms;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final AccountStore mStore = new AccountStore();
    private final AuthenticatorRegistry mAuthenticators;
    private final LinkedHashMap<String, AccountAuthenticatorSession> mSessions = new LinkedHashMap<>();

    public static BAccountManagerService get() {
        return sService;
    }

    public BAccountManagerService() {
        mContext = BlackBoxCore.getContext();
        mPms = BPackageManagerService.get();
        mAuthenticators = new AuthenticatorRegistry(mContext, mPms, mStore);
    }

    @Override
    public void systemReady() {
        mStore.load();
        loadAuthenticatorCache(null);
        mPms.addPackageMonitor(this);
    }

    @Override
    public void onPackageUninstalled(String packageName, boolean isRemove, int userId) {
        loadAuthenticatorCache(null);
    }

    @Override
    public void onPackageInstalled(String packageName, int userId) {
        loadAuthenticatorCache(packageName);
    }

    @Override
    public Context getContext() {
        return mContext;
    }

    @Override
    public BPackageManagerService getPackageManagerService() {
        return mPms;
    }

    @Override
    public Handler getHandler() {
        return mHandler;
    }

    @Override
    public LinkedHashMap<String, AccountAuthenticatorSession> getSessions() {
        return mSessions;
    }

    @Override
    public AccountStore getStore() {
        return mStore;
    }

    @Override
    public AuthenticatorRegistry getAuthenticators() {
        return mAuthenticators;
    }

    @Override
    public String getPassword(Account account, int userId) throws RemoteException {
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "getPassword: " + account
                    + ", caller's uid " + Binder.getCallingUid()
                    + ", pid " + Binder.getCallingPid());
        }
        if (account == null) throw new IllegalArgumentException("account is null");
        return mStore.readPassword(getUserAccounts(userId), account);
    }

    @Override
    public String getUserData(Account account, String key, int userId) throws RemoteException {
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, String.format("getUserData( account: %s, key: %s, callerUid: %s, pid: %s",
                    account, key, Binder.getCallingUid(), Binder.getCallingPid()));
        }
        Objects.requireNonNull(account, "account cannot be null");
        Objects.requireNonNull(key, "key cannot be null");
        return mStore.readUserData(getUserAccounts(userId), account, key);
    }

    @Override
    public AuthenticatorDescription[] getAuthenticatorTypes(int userId) throws RemoteException {
        return mAuthenticators.getAuthenticatorTypes(userId);
    }

    @Override
    public Account[] getAccountsForPackage(String packageName, int uid, int userId) throws RemoteException {
        return mAuthenticators.getAccountsForPackage(packageName, userId);
    }

    @Override
    public Account[] getAccountsByTypeForPackage(String type, String packageName, int userId) throws RemoteException {
        return mAuthenticators.getAccountsByTypeForPackage(type, packageName, userId);
    }

    @Override
    public Account[] getAccountsAsUser(String accountType, int userId) throws RemoteException {
        return mAuthenticators.getAccountsAsUser(accountType, userId);
    }

    @Override
    public void getAccountByTypeAndFeatures(IAccountManagerResponse response, String accountType,
                                            String[] features, int userId) throws RemoteException {
        if (response == null) throw new IllegalArgumentException("response is null");
        if (accountType == null) throw new IllegalArgumentException("accountType is null");

        String opPackageName = getCallingPackageName();
        BUserAccounts userAccounts = getUserAccounts(userId);
        if (ArrayUtils.isEmpty(features)) {
            Account[] accountsWithManagedNotVisible = getAccountsFromCache(
                    userAccounts, accountType, opPackageName, true);
            handleGetAccountsResult(response, accountsWithManagedNotVisible, opPackageName, userId);
            return;
        }

        IAccountManagerResponse retrieveAccountsResponse = new IAccountManagerResponse.Stub() {
            @Override
            public void onResult(Bundle value) throws RemoteException {
                Parcelable[] parcelables = value.getParcelableArray(AccountManager.KEY_ACCOUNTS);
                Account[] accounts = new Account[parcelables.length];
                for (int i = 0; i < parcelables.length; i++) {
                    accounts[i] = (Account) parcelables[i];
                }
                handleGetAccountsResult(response, accounts, opPackageName, userId);
            }

            @Override
            public void onError(int errorCode, String errorMessage) throws RemoteException {
                Slog.w(TAG, "getAccountByTypeAndFeatures error " + errorCode + ": " + errorMessage);
            }
        };
        new AccountAuthenticatorSession.GetAccountsByTypeAndFeatureSession(
                this, userAccounts, retrieveAccountsResponse, accountType,
                features, opPackageName, true).bind();
    }

    @Override
    public void getAccountsByFeatures(IAccountManagerResponse response, String type,
                                      String[] features, int userId) throws RemoteException {
        if (response == null) throw new IllegalArgumentException("response is null");
        if (type == null) throw new IllegalArgumentException("accountType is null");

        String opPackageName = getCallingPackageName();
        BUserAccounts userAccounts = getUserAccounts(userId);
        if (features == null || features.length == 0) {
            Account[] accounts = getAccountsFromCache(userAccounts, type, opPackageName, false);
            Bundle result = new Bundle();
            result.putParcelableArray(AccountManager.KEY_ACCOUNTS, accounts);
            onResult(response, result);
            return;
        }
        new AccountAuthenticatorSession.GetAccountsByTypeAndFeatureSession(
                this, userAccounts, response, type, features, opPackageName, false).bind();
    }

    @Override
    public boolean addAccountExplicitly(Account account, String password, Bundle extras, int userId) throws RemoteException {
        return addAccountExplicitlyWithVisibility(account, password, extras, null, userId);
    }

    @Override
    public void removeAccountAsUser(IAccountManagerResponse response, Account account,
                                    boolean expectActivityLaunch, int userId) throws RemoteException {
        Preconditions.checkArgument(account != null, "account cannot be null");
        Preconditions.checkArgument(response != null, "response cannot be null");
        new AccountAuthenticatorSession.RemoveAccountSession(
                this, getUserAccounts(userId), response, account, expectActivityLaunch).bind();
    }

    @Override
    public boolean removeAccountExplicitly(Account account, int userId) throws RemoteException {
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "removeAccountExplicitly: " + account
                    + ", caller's uid " + Binder.getCallingUid()
                    + ", pid " + Binder.getCallingPid());
        }
        if (account == null) {
            Log.e(TAG, "account is null");
            return false;
        }
        return mStore.removeAccount(getUserAccounts(userId), account);
    }

    @Override
    public void copyAccountToUser(IAccountManagerResponse response, Account account, int userFrom, int userTo) throws RemoteException {
        final BUserAccounts fromAccounts = getUserAccounts(userFrom);
        final BUserAccounts toAccounts = getUserAccounts(userTo);
        if (fromAccounts == null || toAccounts == null) {
            if (response != null) {
                Bundle result = new Bundle();
                result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false);
                try {
                    response.onResult(result);
                } catch (RemoteException e) {
                    Slog.w(TAG, "Failed to report error back to the client." + e);
                }
            }
            return;
        }

        Slog.d(TAG, "Copying account " + account.toString() + " from user " + userFrom + " to user " + userTo);
        new AccountAuthenticatorSession(this, fromAccounts, response, account.type,
                false, false, account.name, false) {
            @Override
            protected String toDebugString(long now) {
                return super.toDebugString(now) + ", getAccountCredentialsForClone, " + account.type;
            }

            @Override
            public void run() throws RemoteException {
                mAuthenticator.getAccountCredentialsForCloning(this, account);
            }

            @Override
            public void onResult(Bundle result) {
                if (result != null && result.getBoolean(AccountManager.KEY_BOOLEAN_RESULT, false)) {
                    completeCloningAccount(response, result, account, toAccounts, userFrom);
                } else {
                    super.onResult(result);
                }
            }
        }.bind();
    }

    @Override
    public void invalidateAuthToken(String accountType, String authToken, int userId) throws RemoteException {
        mStore.invalidateAuthToken(accountType, authToken, userId);
    }

    @Override
    public String peekAuthToken(Account account, String authTokenType, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        Objects.requireNonNull(authTokenType, "authTokenType cannot be null");
        return mStore.peekAuthToken(account, authTokenType, userId);
    }

    @Override
    public void setAuthToken(Account account, String authTokenType, String authToken, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        Objects.requireNonNull(authTokenType, "authTokenType cannot be null");
        mStore.saveAuthToken(getUserAccounts(userId), account, authTokenType, authToken);
    }

    @Override
    public void setPassword(Account account, String password, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        mStore.setPassword(account, password, userId);
    }

    @Override
    public void clearPassword(Account account, int userId) throws RemoteException {
        setPassword(account, null, userId);
    }

    @Override
    public void setUserData(Account account, String key, String value, int userId) throws RemoteException {
        if (key == null) throw new IllegalArgumentException("key is null");
        if (account == null) throw new IllegalArgumentException("account is null");
        mStore.setUserData(account, key, value, userId);
    }

    @Override
    public void updateAppPermission(Account account, String authTokenType, int uid, boolean value) throws RemoteException {
    }

    @Override
    public void getAuthToken(IAccountManagerResponse response, Account account, String authTokenType,
                             boolean notifyOnAuthFailure, boolean expectActivityLaunch,
                             Bundle loginOptions, int userId) throws RemoteException {
        Preconditions.checkArgument(response != null, "response cannot be null");
        try {
            if (account == null) {
                Slog.w(TAG, "getAuthToken called with null account");
                response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "account is null");
                return;
            }
            if (authTokenType == null) {
                Slog.w(TAG, "getAuthToken called with null authTokenType");
                response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "authTokenType is null");
                return;
            }
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to report error back to the client." + e);
            return;
        }
        final Bundle options = loginOptions != null ? loginOptions : new Bundle();
        final BUserAccounts accounts = getUserAccounts(userId);
        AuthenticatorRegistry.AuthenticatorInfo authenticatorInfo = mAuthenticators.findAuthenticator(account.type, userId);
        final boolean customTokens = authenticatorInfo != null && authenticatorInfo.desc.customTokens;
        final String callerPkg = options.getString(AccountManager.KEY_ANDROID_PACKAGE_NAME);

        // Fix 0.44: diagnostic logging - helps identify 12501 root cause
        Slog.i(TAG, "getAuthToken: account=" + account
                + "; tokenType=" + authTokenType
                + "; callerPkg=" + callerPkg
                + "; customTokens=" + customTokens
                + "; authenticatorAvailable=" + (authenticatorInfo != null)
                + "; userId=" + userId);

        options.putInt(AccountManager.KEY_CALLER_UID, Binder.getCallingUid());
        options.putInt(AccountManager.KEY_CALLER_PID, Binder.getCallingPid());
        if (notifyOnAuthFailure) {
            options.putBoolean(AccountManagerCompat.KEY_NOTIFY_ON_FAILURE, true);
        }

        String cachedOrStoredToken = customTokens
                ? readCachedTokenInternal(accounts, account, authTokenType, callerPkg)
                : readAuthTokenInternal(accounts, account, authTokenType);
        if (cachedOrStoredToken != null) {
            if (customTokens && Log.isLoggable(TAG, Log.VERBOSE)) {
                Log.v(TAG, "getAuthToken: cache hit for custom token authenticator.");
            }
            Bundle result = new Bundle();
            result.putString(AccountManager.KEY_AUTHTOKEN, cachedOrStoredToken);
            result.putString(AccountManager.KEY_ACCOUNT_NAME, account.name);
            result.putString(AccountManager.KEY_ACCOUNT_TYPE, account.type);
            onResult(response, result);
            return;
        }

        new AccountAuthenticatorSession(this, accounts, response, account.type,
                expectActivityLaunch, false, account.name, false) {
            @Override
            protected String toDebugString(long now) {
                options.keySet();
                return super.toDebugString(now) + ", getAuthToken, " + account
                        + ", authTokenType " + authTokenType
                        + ", loginOptions " + options
                        + ", notifyOnAuthFailure " + notifyOnAuthFailure;
            }

            @Override
            public void run() throws RemoteException {
                mAuthenticator.getAuthToken(this, account, authTokenType, options);
            }

            @Override
            public void onResult(Bundle result) {
                if (result != null) {
                    String authToken = result.getString(AccountManager.KEY_AUTHTOKEN);
                    if (authToken != null) {
                        String name = result.getString(AccountManager.KEY_ACCOUNT_NAME);
                        String type = result.getString(AccountManager.KEY_ACCOUNT_TYPE);
                        if (TextUtils.isEmpty(type) || TextUtils.isEmpty(name)) {
                            onError(AccountManager.ERROR_CODE_INVALID_RESPONSE,
                                    "the type and name should not be empty");
                            return;
                        }
                        Account resultAccount = new Account(name, type);
                        if (!customTokens) {
                            saveAuthTokenToDatabase(mAccounts, resultAccount, authTokenType, authToken);
                        }
                        long expiryMillis = result.getLong(AbstractAccountAuthenticator.KEY_CUSTOM_TOKEN_EXPIRY, 0L);
                        if (customTokens && expiryMillis > System.currentTimeMillis()) {
                            saveCachedToken(mAccounts, account, callerPkg, authTokenType, authToken, expiryMillis);
                        }
                    }
                    Intent intent = result.getParcelable(AccountManager.KEY_INTENT);
                    if (intent != null && notifyOnAuthFailure && !customTokens) {
                        Slog.d(TAG, "getAuthToken returned intent for " + account);
                    }
                }
                super.onResult(result);
            }
        }.bind();
    }

    @Override
    public void addAccount(IAccountManagerResponse response, String accountType, String authTokenType,
                           String[] requiredFeatures, boolean expectActivityLaunch, Bundle optionsIn, int userId) throws RemoteException {
        if (response == null) throw new IllegalArgumentException("response is null");
        if (accountType == null) throw new IllegalArgumentException("accountType is null");

        int callerPid = Binder.getCallingPid();
        int callerUid = Binder.getCallingUid();
        int virtualUid = mPms.getVirtualUidForPid(callerPid, userId);
        if (virtualUid >= Process.FIRST_APPLICATION_UID) callerUid = virtualUid;
        final Bundle options = AccountRequestOptions.withCaller(optionsIn, callerUid, callerPid);
        Slog.i(TAG, "addAccount caller metadata: region=" + userId + "; mappedVirtualCaller=" + (virtualUid >= 0));

        BUserAccounts accounts = getUserAccounts(userId);
        new AccountAuthenticatorSession(this, accounts, response, accountType,
                expectActivityLaunch, true, null, false, true) {
            @Override
            public void run() throws RemoteException {
                mAuthenticator.addAccount(this, mAccountType, authTokenType, requiredFeatures, options);
            }

            @Override
            protected String toDebugString(long now) {
                return super.toDebugString(now) + ", addAccount, accountType " + accountType
                        + ", requiredFeatures " + Arrays.toString(requiredFeatures);
            }
        }.bind();
    }

    @Override
    public void addAccountAsUser(IAccountManagerResponse response, String accountType, String authTokenType,
                                 String[] requiredFeatures, boolean expectActivityLaunch, Bundle options, int userId) throws RemoteException {
        addAccount(response, accountType, authTokenType, requiredFeatures, expectActivityLaunch, options, userId);
    }

    @Override
    public void updateCredentials(IAccountManagerResponse response, Account account, String authTokenType,
                                  boolean expectActivityLaunch, Bundle loginOptions, int userId) throws RemoteException {
        if (response == null) throw new IllegalArgumentException("response is null");
        if (account == null) throw new IllegalArgumentException("account is null");
        clearCallingIdentity();
        BUserAccounts accounts = getUserAccounts(userId);
        new AccountAuthenticatorSession(this, accounts, response, account.type,
                expectActivityLaunch, true, account.name, false, true) {
            @Override
            public void run() throws RemoteException {
                mAuthenticator.updateCredentials(this, account, authTokenType, loginOptions);
            }

            @Override
            protected String toDebugString(long now) {
                if (loginOptions != null) loginOptions.keySet();
                return super.toDebugString(now) + ", updateCredentials, " + account
                        + ", authTokenType " + authTokenType + ", loginOptions " + loginOptions;
            }
        }.bind();
    }

    @Override
    public void editProperties(IAccountManagerResponse response, String accountType,
                               boolean expectActivityLaunch, int userId) throws RemoteException {
        if (response == null) throw new IllegalArgumentException("response is null");
        if (accountType == null) throw new IllegalArgumentException("accountType is null");

        BUserAccounts accounts = getUserAccounts(userId);
        new AccountAuthenticatorSession(this, accounts, response, accountType,
                expectActivityLaunch, true, null, false) {
            @Override
            public void run() throws RemoteException {
                mAuthenticator.editProperties(this, mAccountType);
            }

            @Override
            protected String toDebugString(long now) {
                return super.toDebugString(now) + ", editProperties, accountType " + accountType;
            }
        }.bind();
    }

    @Override
    public void confirmCredentialsAsUser(IAccountManagerResponse response, Account account, Bundle options,
                                         boolean expectActivityLaunch, int userId) throws RemoteException {
        Objects.requireNonNull(response, "response cannot be null");
        Objects.requireNonNull(account, "account cannot be null");
        new AccountAuthenticatorSession(this, getUserAccounts(userId), response, account.type,
                expectActivityLaunch, true, account.name, true, true) {
            @Override
            public void run() throws RemoteException {
                mAuthenticator.confirmCredentials(this, account, options == null ? new Bundle() : options);
            }
        }.bind();
    }

    @Override
    public boolean accountAuthenticated(Account account, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        BUserAccounts userAccounts = getUserAccounts(userId);
        if (userAccounts == null) {
            return false;
        }
        userAccounts.updateLastAuthenticatedTime(account);
        return true;
    }

    @Override
    public void getAuthTokenLabel(IAccountManagerResponse response, String accountType,
                                  String authTokenType, int userId) throws RemoteException {
        Preconditions.checkArgument(accountType != null, "accountType cannot be null");
        Preconditions.checkArgument(authTokenType != null, "authTokenType cannot be null");

        BUserAccounts accounts = getUserAccounts(userId);
        new AccountAuthenticatorSession(this, accounts, response, accountType,
                false, false, null, false) {
            @Override
            protected String toDebugString(long now) {
                return super.toDebugString(now) + ", getAuthTokenLabel, " + accountType
                        + ", authTokenType " + authTokenType;
            }

            @Override
            public void run() throws RemoteException {
                mAuthenticator.getAuthTokenLabel(this, authTokenType);
            }

            @Override
            public void onResult(Bundle result) {
                if (result != null) {
                    String label = result.getString(AccountManager.KEY_AUTH_TOKEN_LABEL);
                    Bundle bundle = new Bundle();
                    bundle.putString(AccountManager.KEY_AUTH_TOKEN_LABEL, label);
                    super.onResult(bundle);
                } else {
                    super.onResult(result);
                }
            }
        }.bind();
    }

    @Override
    public Map getPackagesAndVisibilityForAccount(Account account, int userId) throws RemoteException {
        BUserAccounts userAccounts = getUserAccounts(userId);
        if (userAccounts == null || account == null) {
            return new HashMap<>();
        }
        synchronized (userAccounts.lock) {
            return new HashMap<>(userAccounts.getVisibility(account));
        }
    }

    protected void saveCachedToken(BUserAccounts accounts, Account account, String callerPkg,
                                   String tokenType, String token, long expiryMillis) {
        mStore.saveCachedToken(accounts, account, callerPkg, tokenType, token, expiryMillis);
    }

    protected void saveAuthTokenToDatabase(BUserAccounts accounts, Account account,
                                           String authTokenType, String authToken) {
        mStore.saveAuthToken(accounts, account, authTokenType, authToken);
    }

    protected String readCachedTokenInternal(BUserAccounts accounts, Account account,
                                             String tokenType, String callingPackage) {
        return mStore.readCachedToken(accounts, account, tokenType, callingPackage);
    }

    protected String readAuthTokenInternal(BUserAccounts accounts, Account account, String authTokenType) {
        return mStore.readAuthToken(accounts, account, authTokenType);
    }

    private void completeCloningAccount(IAccountManagerResponse response, Bundle accountCredentials,
                                        Account account, BUserAccounts targetUser, int parentUserId) {
        new AccountAuthenticatorSession(this, targetUser, response, account.type,
                false, false, account.name, false) {
            @Override
            protected String toDebugString(long now) {
                return super.toDebugString(now) + ", getAccountCredentialsForClone, " + account.type;
            }

            @Override
            public void run() throws RemoteException {
                for (Account acc : getAccounts(parentUserId, mContext.getPackageName())) {
                    if (acc.equals(account)) {
                        mAuthenticator.addAccountFromCredentials(this, account, accountCredentials);
                        break;
                    }
                }
            }
        }.bind();
    }

    public Account[] getAccounts(int userId, String opPackageName) {
        BUserAccounts userAccounts = getUserAccounts(userId);
        return mAuthenticators.filterAccounts(userAccounts, userAccounts.toAccounts(), opPackageName, false);
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean addAccountExplicitlyWithVisibility(Account account, String password,
                                                      Bundle extras, Map packageToVisibility, int userId) {
        return mStore.addAccount(getUserAccounts(userId), account, password, extras,
                (Map<String, Integer>) packageToVisibility);
    }

    @Override
    public boolean setAccountVisibility(Account account, String packageName, int newVisibility, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        Objects.requireNonNull(packageName, "packageName cannot be null");
        BUserAccounts userAccounts = getUserAccounts(userId);
        return userAccounts != null && mStore.setAccountVisibility(account, packageName, newVisibility, userAccounts);
    }

    @Override
    public int getAccountVisibility(Account account, String packageName, int userId) throws RemoteException {
        Objects.requireNonNull(account, "account cannot be null");
        Objects.requireNonNull(packageName, "packageName cannot be null");
        return mAuthenticators.getAccountVisibility(account, packageName, userId);
    }

    @Override
    public Map getAccountsAndVisibilityForPackage(String packageName, String accountType, int userId) throws RemoteException {
        return mAuthenticators.getAccountsAndVisibilityForPackage(packageName, accountType, userId);
    }

    @Override
    public void registerAccountListener(String[] accountTypes, String opPackageName, int userId) throws RemoteException {
    }

    @Override
    public void unregisterAccountListener(String[] accountTypes, String opPackageName, int userId) throws RemoteException {
    }

    protected Account[] getAccountsFromCache(BUserAccounts userAccounts, String accountType,
                                             String callingPackage, boolean includeManagedNotVisible) {
        return mAuthenticators.getAccountsFromCache(userAccounts, accountType, callingPackage, includeManagedNotVisible);
    }

    private void handleGetAccountsResult(IAccountManagerResponse response, Account[] accounts,
                                         String callingPackage, int userId) {
        if (mAuthenticators.needToStartChooseAccountActivity(accounts, callingPackage, userId)) {
            return;
        }
        if (accounts.length == 1) {
            Bundle bundle = new Bundle();
            bundle.putString(AccountManager.KEY_ACCOUNT_NAME, accounts[0].name);
            bundle.putString(AccountManager.KEY_ACCOUNT_TYPE, accounts[0].type);
            onResult(response, bundle);
            return;
        }
        onResult(response, new Bundle());
    }

    public String readPasswordInternal(BUserAccounts accounts, Account account) {
        return mStore.readPassword(accounts, account);
    }

    /** Clear region-local credentials as well as APK/app data when a region is deleted or reused. */
    public void removeUser(int userId) throws RemoteException {
        if (!mStore.removeUser(userId)) {
            throw new RemoteException("Không lưu được việc xóa tài khoản trong vùng " + userId);
        }
        List<AccountAuthenticatorSession> pending;
        synchronized (mSessions) {
            pending = new ArrayList<>(mSessions.values());
        }
        for (AccountAuthenticatorSession session : pending) {
            if (session.mAccounts.userId == userId) {
                session.close();
            }
        }
    }

    /** Account credentials belong only to the requested region, including empty regions. */
    public BUserAccounts getUserAccounts(int userId) {
        return mStore.getOrCreateUserAccounts(userId);
    }

    public void loadAuthenticatorCache(String packageName) {
        mAuthenticators.loadCache();
    }

    private void onResult(IAccountManagerResponse response, Bundle result) {
        if (result == null) {
            Log.e(TAG, "the result is unexpectedly null", new Exception());
        }
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, getClass().getSimpleName() + " calling onResult() on response " + response);
        }
        try {
            response.onResult(result);
        } catch (RemoteException e) {
            if (Log.isLoggable(TAG, Log.VERBOSE)) {
                Log.v(TAG, "failure while notifying response", e);
            }
        }
    }

    private String getCallingPackageName() {
        int callingPid = Binder.getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null) {
            throw new IllegalArgumentException("ProcessRecord is null, PID: " + callingPid);
        }
        return processByPid.getPackageName();
    }
}
