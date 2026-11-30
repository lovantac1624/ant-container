package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.content.pm.ServiceInfo;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.core.GmsCore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuthenticatorRegistryTest {

    private static AuthenticatorDescription stubDescription(String type, String packageName) {
        AuthenticatorDescription desc = new AuthenticatorDescription(type, packageName, 0, 0, 0, 0);
        try {
            Field typeField = AuthenticatorDescription.class.getField("type");
            typeField.setAccessible(true);
            typeField.set(desc, type);
            Field pkgField = AuthenticatorDescription.class.getField("packageName");
            pkgField.setAccessible(true);
            pkgField.set(desc, packageName);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to populate AuthenticatorDescription fields", e);
        }
        return desc;
    }

    private static AuthenticatorRegistry registryWithHost(String hostPkg, Map<Integer, BUserAccounts> seed,
                                                        AccountStore[] outStore) {
        AccountStore store = new AccountStore(new AccountStore.Persistence() {
            @Override
            public Map<Integer, BUserAccounts> load() {
                return seed;
            }

            @Override
            public boolean save(Map<Integer, BUserAccounts> userAccounts) {
                return true;
            }
        });
        outStore[0] = store;
        return new AuthenticatorRegistry(new AuthenticatorRegistry.EnvironmentHost() {
            @Override
            public String getHostPackageName() {
                return hostPkg;
            }

            @Override
            public Map<String, AuthenticatorRegistry.AuthenticatorInfo> resolveAuthenticatorsForUser(int userId) {
                Map<String, AuthenticatorRegistry.AuthenticatorInfo> map = new HashMap<>();
                map.put("com.custom.auth", new AuthenticatorRegistry.AuthenticatorInfo(
                        stubDescription("com.custom.auth", "com.custom.pkg"),
                        new ServiceInfo()));
                return map;
            }
        }, store);
    }

    @Test
    public void hostGoogleAndAuthenticatorPackagesSeeAccountsWhileOtherPackagesHonorVisibility() {
        AccountStore[] storeHolder = new AccountStore[1];
        AuthenticatorRegistry registry = registryWithHost("vn.antcontainer.experimental", new HashMap<>(), storeHolder);
        AccountStore store = storeHolder[0];
        registry.loadCache();

        BUserAccounts region = store.getOrCreateUserAccounts(0);
        Account googleAccount = AccountStoreTest.stubAccount("player", "com.google");
        Account customAccount = AccountStoreTest.stubAccount("custom", "com.custom.auth");
        store.addAccount(region, googleAccount, null, null, null);
        store.addAccount(region, customAccount, null, null, null);

        // Framework/host/GMS/authenticator own package always see VISIBLE
        assertEquals(AccountManager.VISIBILITY_VISIBLE,
                registry.resolveAccountVisibility(googleAccount, "vn.antcontainer.experimental", region));
        assertEquals(AccountManager.VISIBILITY_VISIBLE,
                registry.resolveAccountVisibility(googleAccount, GmsCore.GMS_PKG, region));
        assertEquals(AccountManager.VISIBILITY_VISIBLE,
                registry.resolveAccountVisibility(googleAccount, GmsCore.VENDING_PKG, region));
        assertEquals(AccountManager.VISIBILITY_VISIBLE,
                registry.resolveAccountVisibility(customAccount, "com.custom.pkg", region));

        // Undefined third-party defaults to USER_MANAGED_VISIBLE
        assertEquals(AccountManager.VISIBILITY_USER_MANAGED_VISIBLE,
                registry.resolveAccountVisibility(googleAccount, "com.example.game", region));

        // Explicit USER_MANAGED_NOT_VISIBLE hides unless includeManagedNotVisible=true
        store.setAccountVisibility(googleAccount, "com.example.game",
                AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE, region);
        assertEquals(0, registry.filterAccounts(region, new Account[]{googleAccount}, "com.example.game", false).length);
        assertEquals(1, registry.filterAccounts(region, new Account[]{googleAccount}, "com.example.game", true).length);
        assertTrue(registry.needToStartChooseAccountActivity(new Account[]{googleAccount}, "com.example.game", 0));

        // Explicit VISIBLE returns single account without chooser
        store.setAccountVisibility(googleAccount, "com.example.game",
                AccountManager.VISIBILITY_VISIBLE, region);
        assertFalse(registry.needToStartChooseAccountActivity(new Account[]{googleAccount}, "com.example.game", 0));
    }

    @Test
    public void legacyVisibilityKeysFallbackToExpectedDefaults() {
        AccountStore[] storeHolder = new AccountStore[1];
        AuthenticatorRegistry registry = registryWithHost("host", new HashMap<>(), storeHolder);
        AccountStore store = storeHolder[0];
        BUserAccounts region = store.getOrCreateUserAccounts(3);
        Account acc = AccountStoreTest.stubAccount("u", "t");
        store.addAccount(region, acc, null, null, Collections.emptyMap());

        assertEquals(AccountManager.VISIBILITY_USER_MANAGED_VISIBLE,
                registry.getAccountVisibility(acc, AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE, 3));
        assertEquals(AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE,
                registry.getAccountVisibility(acc, AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE, 3));
    }
}
