package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Xml;

import androidx.annotation.NonNull;

import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import black.com.android.internal.BRRstyleable;
import black.com.android.internal.RstyleableStatic;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Maintains the registered authenticator cache, resolves per-user authenticator
 * metadata, and evaluates package visibility and account filtering rules.
 */
final class AuthenticatorRegistry {
    private static final String TAG = "AccountManagerService";
    static final Account[] EMPTY_ACCOUNT_ARRAY = new Account[]{};

    static final class AuthenticatorInfo {
        final AuthenticatorDescription desc;
        final ServiceInfo serviceInfo;

        AuthenticatorInfo(AuthenticatorDescription desc, ServiceInfo info) {
            this.desc = desc;
            this.serviceInfo = info;
        }
    }

    interface EnvironmentHost {
        String getHostPackageName();

        Map<String, AuthenticatorInfo> resolveAuthenticatorsForUser(int userId);
    }

    private static final class PackageManagerEnvironmentHost implements EnvironmentHost {
        private final Context mContext;
        private final BPackageManagerService mPms;

        PackageManagerEnvironmentHost(Context context, BPackageManagerService pms) {
            this.mContext = context;
            this.mPms = pms;
        }

        @Override
        public String getHostPackageName() {
            return mContext.getPackageName();
        }

        @Override
        public Map<String, AuthenticatorInfo> resolveAuthenticatorsForUser(int userId) {
            Map<String, AuthenticatorInfo> result = new HashMap<>();
            List<ResolveInfo> services = mPms.queryIntentServices(
                    new Intent(AccountManager.ACTION_AUTHENTICATOR_INTENT),
                    PackageManager.GET_META_DATA, userId);
            generateServicesMap(mContext, services, result, new RegisteredServicesParser());
            return result;
        }
    }

    private final EnvironmentHost mHost;
    private final AccountStore mStore;
    final Map<String, AuthenticatorInfo> mGlobalCache = new HashMap<>();

    AuthenticatorRegistry(Context context, BPackageManagerService pms, AccountStore store) {
        this(new PackageManagerEnvironmentHost(context, pms), store);
    }

    AuthenticatorRegistry(EnvironmentHost host, AccountStore store) {
        this.mHost = host;
        this.mStore = store;
    }

    void loadCache() {
        mGlobalCache.clear();
        // Rebuild the entire cache after any package change. A filtered scan after
        // clearing everything previously removed Google's entry when the game installed.
        mGlobalCache.putAll(mHost.resolveAuthenticatorsForUser(BUserHandle.USER_ALL));
    }

    Map<String, AuthenticatorInfo> authenticatorsForUser(int userId) {
        return mHost.resolveAuthenticatorsForUser(userId);
    }

    AuthenticatorInfo findAuthenticator(String accountType, int userId) {
        return authenticatorsForUser(userId).get(accountType);
    }

    AuthenticatorDescription[] getAuthenticatorTypes(int userId) {
        List<AuthenticatorDescription> descriptions = new ArrayList<>();
        // Registered authenticators exist before the first account is added.
        for (AuthenticatorInfo info : authenticatorsForUser(userId).values()) {
            descriptions.add(info.desc);
        }
        return descriptions.toArray(new AuthenticatorDescription[]{});
    }

    Account[] getAccountsForPackage(String packageName, int userId) {
        return collectVisibleAccounts(mStore.getOrCreateUserAccounts(userId), null, packageName);
    }

    Account[] getAccountsByTypeForPackage(String type, String packageName, int userId) {
        return collectVisibleAccounts(mStore.getOrCreateUserAccounts(userId), type, packageName);
    }

    private Account[] collectVisibleAccounts(BUserAccounts userAccounts, String accountType, String packageName) {
        List<Account> accounts = new ArrayList<>();
        synchronized (userAccounts.lock) {
            for (BAccount account : userAccounts.accounts) {
                if (account == null || account.account == null) continue;
                if (accountType == null || account.account.type.equals(accountType)) {
                    int visibility = resolveAccountVisibility(account.account, packageName, userAccounts);
                    if (visibility == AccountManager.VISIBILITY_VISIBLE
                            || visibility == AccountManager.VISIBILITY_USER_MANAGED_VISIBLE) {
                        accounts.add(account.account);
                    }
                }
            }
        }
        return accounts.toArray(new Account[]{});
    }

    Account[] getAccountsAsUser(String accountType, int userId) {
        BUserAccounts userAccounts = mStore.getOrCreateUserAccounts(userId);
        List<Account> accounts = new ArrayList<>();
        synchronized (userAccounts.lock) {
            for (BAccount account : userAccounts.accounts) {
                if (account == null || account.account == null) continue;
                if (accountType == null || account.account.type.equals(accountType)) {
                    accounts.add(account.account);
                }
            }
        }
        return accounts.toArray(new Account[]{});
    }

    Map<Account, Integer> getAccountsAndVisibilityForPackage(String packageName, String accountType, int userId) {
        Map<Account, Integer> result = new HashMap<>();
        BUserAccounts userAccounts = mStore.getOrCreateUserAccounts(userId);
        synchronized (userAccounts.lock) {
            for (BAccount account : userAccounts.accounts) {
                if (account == null || account.account == null) continue;
                if (accountType == null || account.account.type.equals(accountType)) {
                    int visibility = resolveAccountVisibility(account.account, packageName, userAccounts);
                    result.put(account.account, visibility);
                }
            }
        }
        return result;
    }

    int getAccountVisibility(Account account, String packageName, int userId) {
        BUserAccounts accounts = mStore.getOrCreateUserAccounts(userId);
        if (AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE.equals(packageName)) {
            int visibility = mStore.getAccountVisibilityFromCache(account, packageName, accounts);
            return visibility != AccountManager.VISIBILITY_UNDEFINED
                    ? visibility : AccountManager.VISIBILITY_USER_MANAGED_VISIBLE;
        }
        if (AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE.equals(packageName)) {
            int visibility = mStore.getAccountVisibilityFromCache(account, packageName, accounts);
            return visibility != AccountManager.VISIBILITY_UNDEFINED
                    ? visibility : AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE;
        }
        return resolveAccountVisibility(account, packageName, accounts);
    }

    Account[] getAccountsFromCache(BUserAccounts userAccounts, String accountType,
                                   String callingPackage, boolean includeManagedNotVisible) {
        if (userAccounts == null) {
            return EMPTY_ACCOUNT_ARRAY;
        }
        synchronized (userAccounts.lock) {
            Account[] accounts = accountType != null
                    ? userAccounts.getAccountsByType(accountType)
                    : userAccounts.toAccounts();
            if (accounts == null || accounts.length == 0) {
                return EMPTY_ACCOUNT_ARRAY;
            }
            return filterAccounts(userAccounts, Arrays.copyOf(accounts, accounts.length),
                    callingPackage, includeManagedNotVisible);
        }
    }

    @NonNull
    Account[] filterAccounts(BUserAccounts accounts, Account[] unfiltered,
                             String callingPackage, boolean includeManagedNotVisible) {
        if (unfiltered == null || unfiltered.length == 0) {
            return EMPTY_ACCOUNT_ARRAY;
        }
        if (callingPackage == null || callingPackage.isEmpty()) {
            return unfiltered;
        }
        Map<Account, Integer> firstPass = new LinkedHashMap<>();
        for (Account account : unfiltered) {
            if (account == null) continue;
            int visibility = resolveAccountVisibility(account, callingPackage, accounts);
            if (visibility == AccountManager.VISIBILITY_VISIBLE
                    || visibility == AccountManager.VISIBILITY_USER_MANAGED_VISIBLE
                    || (includeManagedNotVisible
                    && visibility == AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE)) {
                firstPass.put(account, visibility);
            }
        }
        return firstPass.keySet().toArray(new Account[]{});
    }

    int resolveAccountVisibility(Account account, String packageName, BUserAccounts accounts) {
        if (accounts == null || account == null) {
            return AccountManager.VISIBILITY_NOT_VISIBLE;
        }
        if (accounts.getAccount(account) == null) {
            return AccountManager.VISIBILITY_NOT_VISIBLE;
        }
        if (packageName == null || packageName.isEmpty()) {
            return AccountManager.VISIBILITY_VISIBLE;
        }
        if (isAuthenticatorOrFramework(packageName, account.type)) {
            return AccountManager.VISIBILITY_VISIBLE;
        }
        int visibility = mStore.getAccountVisibilityFromCache(account, packageName, accounts);
        if (AccountManager.VISIBILITY_UNDEFINED != visibility) {
            return visibility;
        }
        return AccountManager.VISIBILITY_USER_MANAGED_VISIBLE;
    }

    boolean isAuthenticatorOrFramework(String packageName, String accountType) {
        if (packageName == null || packageName.isEmpty()) return true;
        if (packageName.equals(mHost.getHostPackageName())) return true;
        if (GmsCore.isGoogleAppOrService(packageName)) return true;
        if ("com.google".equals(accountType)) {
            if ("com.google.android.gms".equals(packageName)
                    || "com.google.android.gsf".equals(packageName)
                    || "com.google.android.gsf.login".equals(packageName)) {
                return true;
            }
        }
        try {
            for (AuthenticatorInfo info : mGlobalCache.values()) {
                if (info != null && info.desc != null && info.desc.type.equals(accountType)) {
                    if (packageName.equals(info.desc.packageName)) {
                        return true;
                    }
                }
            }
        } catch (Exception error) {
            Slog.d(TAG, "Account package permission check failed: " + error.getMessage());
        }
        return false;
    }

    boolean needToStartChooseAccountActivity(Account[] accounts, String callingPackage, int userId) {
        if (accounts.length < 1) return false;
        if (accounts.length > 1) return true;
        BUserAccounts userAccounts = mStore.getOrCreateUserAccounts(userId);
        return resolveAccountVisibility(accounts[0], callingPackage, userAccounts)
                == AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE;
    }

    private static AuthenticatorDescription parseAuthenticatorDescription(
            Resources resources, String packageName, AttributeSet attributeSet) {
        RstyleableStatic rstyleableStatic = BRRstyleable.get();
        TypedArray array = resources.obtainAttributes(attributeSet, rstyleableStatic.AccountAuthenticator());
        try {
            String accountType = array.getString(rstyleableStatic.AccountAuthenticator_accountType());
            int label = array.getResourceId(rstyleableStatic.AccountAuthenticator_label(), 0);
            int icon = array.getResourceId(rstyleableStatic.AccountAuthenticator_icon(), 0);
            int smallIcon = array.getResourceId(rstyleableStatic.AccountAuthenticator_smallIcon(), 0);
            int accountPreferences = array.getResourceId(rstyleableStatic.AccountAuthenticator_accountPreferences(), 0);
            boolean customTokens = array.getBoolean(rstyleableStatic.AccountAuthenticator_customTokens(), false);
            if (TextUtils.isEmpty(accountType)) {
                return null;
            }
            return new AuthenticatorDescription(accountType, packageName, label, icon, smallIcon,
                    accountPreferences, customTokens);
        } finally {
            array.recycle();
        }
    }

    private static void generateServicesMap(Context context, List<ResolveInfo> services,
                                            Map<String, AuthenticatorInfo> map,
                                            RegisteredServicesParser accountParser) {
        for (ResolveInfo info : services) {
            if (info == null || info.serviceInfo == null || info.serviceInfo.applicationInfo == null) {
                Slog.w(TAG, "Skipping incomplete authenticator service descriptor");
                continue;
            }
            XmlResourceParser parser = accountParser.getParser(context, info.serviceInfo,
                    AccountManager.AUTHENTICATOR_META_DATA_NAME);
            if (parser == null) {
                continue;
            }
            try {
                AttributeSet attributeSet = Xml.asAttributeSet(parser);
                int type;
                while ((type = parser.next()) != XmlPullParser.END_DOCUMENT && type != XmlPullParser.START_TAG) {
                    // Advance to root tag
                }
                if (AccountManager.AUTHENTICATOR_ATTRIBUTES_NAME.equals(parser.getName())) {
                    AuthenticatorDescription desc = parseAuthenticatorDescription(
                            accountParser.getResources(context, info.serviceInfo.applicationInfo),
                            info.serviceInfo.packageName, attributeSet);
                    if (desc != null) {
                        map.put(desc.type, new AuthenticatorInfo(desc, info.serviceInfo));
                    }
                }
            } catch (Exception e) {
                Slog.w(TAG, "Failed to parse authenticator metadata for " + info.serviceInfo.packageName, e);
            } finally {
                parser.close();
            }
        }
    }
}
