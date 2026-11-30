package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.os.Bundle;
import android.os.Parcel;

import androidx.core.util.AtomicFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.Map;
import java.util.Objects;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.CloseUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Stores per-region {@link BUserAccounts}, handles atomic parcel persistence,
 * and manages the in-memory custom auth-token expiration cache.
 */
final class AccountStore {
    private static final String TAG = "AccountManagerService";

    interface Persistence {
        Map<Integer, BUserAccounts> load();

        boolean save(Map<Integer, BUserAccounts> userAccounts);
    }

    private static final class ParcelPersistence implements Persistence {
        @Override
        public Map<Integer, BUserAccounts> load() {
            Parcel parcel = Parcel.obtain();
            InputStream is = null;
            try {
                File userInfoConf = BEnvironment.getAccountsConf();
                if (!userInfoConf.exists()) {
                    Slog.d(TAG, "loadAccounts: accounts.conf does not exist yet");
                    return null;
                }
                is = new FileInputStream(userInfoConf);
                byte[] bytes = FileUtils.toByteArray(is);
                parcel.unmarshall(bytes, 0, bytes.length);
                parcel.setDataPosition(0);

                @SuppressWarnings("unchecked")
                HashMap<Integer, BUserAccounts> accountsMap = parcel.readHashMap(BUserAccounts.class.getClassLoader());
                if (accountsMap == null) {
                    Slog.w(TAG, "loadAccounts: accountsMap is null after readHashMap");
                }
                return accountsMap;
            } catch (Exception e) {
                Slog.e(TAG, "loadAccounts failed", e);
                return null;
            } finally {
                parcel.recycle();
                CloseUtils.close(is);
            }
        }

        @Override
        public boolean save(Map<Integer, BUserAccounts> userAccounts) {
            Parcel parcel = Parcel.obtain();
            AtomicFile atomicFile = new AtomicFile(BEnvironment.getAccountsConf());
            FileOutputStream fileOutputStream = null;
            try {
                parcel.writeMap(userAccounts);
                try {
                    fileOutputStream = atomicFile.startWrite();
                    FileUtils.writeParcelToOutput(parcel, fileOutputStream);
                    atomicFile.finishWrite(fileOutputStream);
                    return true;
                } catch (IOException e) {
                    Slog.e(TAG, "saveAllAccounts failed", e);
                    atomicFile.failWrite(fileOutputStream);
                    return false;
                } finally {
                    CloseUtils.close(fileOutputStream);
                }
            } finally {
                parcel.recycle();
            }
        }
    }

    private final Persistence mPersistence;
    private final Map<Integer, BUserAccounts> mUserAccountsMap = new HashMap<>();
    private final LinkedList<TokenCache> mTokenCaches = new LinkedList<>();

    AccountStore() {
        this(new ParcelPersistence());
    }

    AccountStore(Persistence persistence) {
        this.mPersistence = persistence;
    }

    void load() {
        Map<Integer, BUserAccounts> loaded = mPersistence.load();
        if (loaded == null) {
            return;
        }
        synchronized (mUserAccountsMap) {
            mUserAccountsMap.clear();
            for (Map.Entry<Integer, BUserAccounts> entry : loaded.entrySet()) {
                BUserAccounts userAccounts = BUserAccounts.forUser(entry.getKey(), entry.getValue());
                mUserAccountsMap.put(entry.getKey(), userAccounts);
                Slog.d(TAG, "loadAccounts: region=" + entry.getKey()
                        + "; accounts=" + (userAccounts.accounts != null ? userAccounts.accounts.size() : 0));
            }
        }
    }

    boolean saveAll() {
        synchronized (mUserAccountsMap) {
            return mPersistence.save(mUserAccountsMap);
        }
    }

    BUserAccounts getOrCreateUserAccounts(int userId) {
        synchronized (mUserAccountsMap) {
            BUserAccounts accounts = mUserAccountsMap.get(userId);
            if (accounts == null) {
                accounts = BUserAccounts.forUser(userId, null);
                mUserAccountsMap.put(userId, accounts);
            }
            return accounts;
        }
    }

    boolean removeUser(int userId) {
        synchronized (mUserAccountsMap) {
            BUserAccounts removed = mUserAccountsMap.remove(userId);
            if (removed != null && !saveAll()) {
                mUserAccountsMap.put(userId, removed);
                return false;
            }
        }
        synchronized (mTokenCaches) {
            Iterator<TokenCache> tokens = mTokenCaches.iterator();
            while (tokens.hasNext()) {
                if (tokens.next().userId == userId) {
                    tokens.remove();
                }
            }
        }
        return true;
    }

    boolean isAccountPresent(String accountName, String accountType, int userId) {
        BUserAccounts userAccounts = getOrCreateUserAccounts(userId);
        if (userAccounts == null || accountName == null || accountType == null) {
            return false;
        }
        synchronized (userAccounts.lock) {
            return userAccounts.getAccount(new Account(accountName, accountType)) != null;
        }
    }

    boolean addAccount(BUserAccounts accounts, Account account, String password,
                       Bundle extras, Map<String, Integer> packageToVisibility) {
        if (accounts == null) {
            accounts = new BUserAccounts();
        }
        synchronized (accounts.lock) {
            BAccount bAccount = accounts.getAccount(account);
            if (bAccount != null) {
                Slog.d(TAG, "skipping since account already exists for " + account);
                return false;
            }
            bAccount = accounts.addAccount(account);
            bAccount.password = password;
            if (extras != null) {
                for (String key : extras.keySet()) {
                    bAccount.insertExtra(key, extras.getString(key));
                }
            }
            if (packageToVisibility != null) {
                for (Map.Entry<String, Integer> entry : packageToVisibility.entrySet()) {
                    bAccount.visibility.put(entry.getKey(), entry.getValue());
                }
            }
            Slog.d(TAG, "Added account " + account + " in region " + accounts.userId);
        }
        saveAll();
        return true;
    }

    boolean removeAccount(BUserAccounts accounts, Account account) {
        if (accounts == null || account == null) {
            return false;
        }
        synchronized (accounts.lock) {
            boolean deleted = accounts.delAccount(account);
            if (deleted) {
                saveAll();
            }
            return deleted;
        }
    }

    boolean setAccountVisibility(Account account, String packageName, int newVisibility, BUserAccounts accounts) {
        if (accounts == null || account == null || packageName == null) {
            return false;
        }
        synchronized (accounts.lock) {
            BAccount bAccount = accounts.getAccount(account);
            if (bAccount == null) {
                return false;
            }
            bAccount.visibility.put(packageName, newVisibility);
            saveAll();
            return true;
        }
    }

    int getAccountVisibilityFromCache(Account account, String packageName, BUserAccounts accounts) {
        synchronized (accounts.lock) {
            Map<String, Integer> accountVisibility = accounts.getVisibility(account);
            Integer visibility = accountVisibility.get(packageName);
            return visibility != null ? visibility : AccountManager.VISIBILITY_UNDEFINED;
        }
    }

    String readPassword(BUserAccounts accounts, Account account) {
        if (accounts == null) {
            return null;
        }
        synchronized (accounts.lock) {
            BAccount bAccount = accounts.getAccount(account);
            return bAccount != null ? bAccount.password : null;
        }
    }

    void setPassword(Account account, String password, int userId) {
        BUserAccounts accounts = getOrCreateUserAccounts(userId);
        if (accounts == null) {
            return;
        }
        synchronized (accounts.lock) {
            BAccount bAccount = accounts.getAccount(account);
            if (bAccount == null) {
                return;
            }
            bAccount.password = password;
            // Fix 0.44: for Google accounts, preserve cached authTokens when password is
            // cleared during sign-out so that peekAuthToken can still serve them on
            // the next sign-in attempt (avoids network token refresh -> 12501 error).
            // Only erase tokens when an actual new password is being set (password != null),
            // which means the credentials changed and old tokens are stale.
            if (password != null) {
                bAccount.authTokens.clear();
                Slog.d(TAG, "setPassword: cleared authTokens for " + account
                        + " (new password set); userId=" + userId);
            } else {
                Slog.d(TAG, "setPassword: preserved authTokens for " + account
                        + " (clearPassword - sign-out); userId=" + userId);
            }
            saveAll();
        }
        synchronized (mTokenCaches) {
            Iterator<TokenCache> iterator = mTokenCaches.iterator();
            while (iterator.hasNext()) {
                TokenCache next = iterator.next();
                if (next.account.equals(account) && next.userId == userId) {
                    iterator.remove();
                }
            }
        }
    }

    String readUserData(BUserAccounts accounts, Account account, String key) {
        if (accounts == null) {
            return null;
        }
        synchronized (accounts.lock) {
            return accounts.getAccountUserData(account).get(key);
        }
    }

    void setUserData(Account account, String key, String value, int userId) {
        BUserAccounts accounts = getOrCreateUserAccounts(userId);
        if (accounts == null) {
            return;
        }
        synchronized (accounts.lock) {
            accounts.getAccountUserData(account).put(key, value);
            saveAll();
        }
    }

    String readAuthToken(BUserAccounts accounts, Account account, String authTokenType) {
        if (accounts == null) {
            return null;
        }
        synchronized (accounts.lock) {
            return accounts.getAuthToken(account).get(authTokenType);
        }
    }

    String peekAuthToken(Account account, String authTokenType, int userId) {
        BUserAccounts accounts = getOrCreateUserAccounts(userId);
        if (accounts == null) {
            return null;
        }
        synchronized (accounts.lock) {
            String token = accounts.getAuthToken(account).get(authTokenType);
            // Fix 0.44: diagnostic - shows whether cached token survives sign-out
            Slog.d(TAG, "peekAuthToken: account=" + account
                    + "; tokenType=" + authTokenType
                    + "; hit=" + (token != null) + "; userId=" + userId);
            return token;
        }
    }

    void saveAuthToken(BUserAccounts accounts, Account account, String authTokenType, String authToken) {
        if (accounts == null) {
            return;
        }
        synchronized (accounts.lock) {
            accounts.getAuthToken(account).put(authTokenType, authToken);
            saveAll();
        }
    }

    void invalidateAuthToken(String accountType, String authToken, int userId) {
        BUserAccounts accounts = getOrCreateUserAccounts(userId);
        synchronized (accounts.lock) {
            boolean changed = false;
            for (BAccount account : accounts.accounts) {
                if (account != null && account.account != null && Objects.equals(accountType, account.account.type)) {
                    // Fix 0.44: must remove from authTokens (not accountUserData)
                    if (account.authTokens.values().remove(authToken)) {
                        changed = true;
                    }
                }
            }
            if (changed) {
                Slog.d(TAG, "invalidateAuthToken: removed token for type=" + accountType + "; userId=" + userId);
                saveAll();
            }
        }
        synchronized (mTokenCaches) {
            Iterator<TokenCache> iterator = mTokenCaches.iterator();
            while (iterator.hasNext()) {
                TokenCache next = iterator.next();
                if (next.account != null
                        && Objects.equals(accountType, next.account.type)
                        && next.userId == userId
                        && Objects.equals(authToken, next.authToken)) {
                    iterator.remove();
                }
            }
        }
    }

    void saveCachedToken(BUserAccounts accounts, Account account, String callerPkg,
                         String tokenType, String token, long expiryMillis) {
        if (accounts == null || account == null || tokenType == null || callerPkg == null) {
            return;
        }
        TokenCache cache = new TokenCache(accounts.userId, account, callerPkg, tokenType, token, expiryMillis);
        synchronized (mTokenCaches) {
            mTokenCaches.add(cache);
        }
    }

    String readCachedToken(BUserAccounts accounts, Account account, String tokenType, String callingPackage) {
        return readCachedToken(accounts, account, tokenType, callingPackage, System.currentTimeMillis());
    }

    String readCachedToken(BUserAccounts accounts, Account account, String tokenType,
                           String callingPackage, long nowMillis) {
        if (accounts == null || account == null || tokenType == null || callingPackage == null) {
            return null;
        }
        synchronized (mTokenCaches) {
            Iterator<TokenCache> iterator = mTokenCaches.iterator();
            while (iterator.hasNext()) {
                TokenCache next = iterator.next();
                if (next.userId == accounts.userId
                        && account.equals(next.account)
                        && tokenType.equals(next.authTokenType)
                        && callingPackage.equals(next.packageName)) {
                    if (next.expiryEpochMillis > nowMillis) {
                        return next.authToken;
                    }
                    iterator.remove();
                }
            }
            return null;
        }
    }
}
