package top.niunaijun.blackbox.core.system.accounts;

import android.accounts.Account;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AccountStoreTest {

    private static final class InMemoryPersistence implements AccountStore.Persistence {
        Map<Integer, BUserAccounts> savedSnapshot = new HashMap<>();
        boolean failNextSave = false;
        int saveCount = 0;

        @Override
        public Map<Integer, BUserAccounts> load() {
            return new HashMap<>(savedSnapshot);
        }

        @Override
        public boolean save(Map<Integer, BUserAccounts> userAccounts) {
            saveCount++;
            if (failNextSave) {
                return false;
            }
            savedSnapshot = new HashMap<>(userAccounts);
            return true;
        }
    }

    static Account stubAccount(String accountName, String accountType) {
        Account account = new Account(accountName, accountType) {
            @Override
            public boolean equals(Object o) {
                if (this == o) return true;
                if (!(o instanceof Account)) return false;
                Account other = (Account) o;
                return Objects.equals(this.name, other.name)
                        && Objects.equals(this.type, other.type);
            }

            @Override
            public int hashCode() {
                return Objects.hash(this.name, this.type);
            }
        };
        try {
            Field nameField = Account.class.getField("name");
            nameField.setAccessible(true);
            nameField.set(account, accountName);
            Field typeField = Account.class.getField("type");
            typeField.setAccessible(true);
            typeField.set(account, accountType);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to populate stub Account fields", e);
        }
        return account;
    }

    @Test
    public void regionsAreIsolatedAndDuplicateAccountsAreSkipped() {
        InMemoryPersistence persistence = new InMemoryPersistence();
        AccountStore store = new AccountStore(persistence);

        BUserAccounts region0 = store.getOrCreateUserAccounts(0);
        BUserAccounts region1 = store.getOrCreateUserAccounts(1);
        assertNotSame(region0, region1);

        Account acc = stubAccount("u0", "com.google");
        assertTrue(store.addAccount(region0, acc, "pw0", null,
                Collections.singletonMap("com.game", 1)));
        assertFalse(store.addAccount(region0, acc, "pw0-dup", null, null));

        assertEquals(1, persistence.saveCount);
        assertEquals("pw0", store.readPassword(region0, acc));
        assertNull(store.readPassword(region1, acc));
        assertEquals(1, store.getAccountVisibilityFromCache(acc, "com.game", region0));
    }

    @Test
    public void clearPasswordPreservesAuthTokensWhileNewPasswordClearsTokensAndCache() {
        InMemoryPersistence persistence = new InMemoryPersistence();
        AccountStore store = new AccountStore(persistence);

        BUserAccounts region = store.getOrCreateUserAccounts(5);
        Account acc = stubAccount("u", "com.google");
        store.addAccount(region, acc, "initial-pw", null, null);
        store.saveAuthToken(region, acc, "oauth2:mail", "tok-123");
        store.saveCachedToken(region, acc, "com.game", "oauth2:mail", "cached-123", 10_000L);

        // Signing out (null password) preserves persisted authTokens for fast re-sign-in,
        // while clearing short-lived TokenCache.
        store.setPassword(acc, null, 5);
        assertNull(store.readPassword(region, acc));
        assertEquals("tok-123", store.peekAuthToken(acc, "oauth2:mail", 5));
        assertNull(store.readCachedToken(region, acc, "oauth2:mail", "com.game", 1_000L));

        // Setting a new non-null password clears old authTokens too.
        store.saveCachedToken(region, acc, "com.game", "oauth2:mail", "cached-456", 10_000L);
        store.setPassword(acc, "new-pw", 5);
        assertEquals("new-pw", store.readPassword(region, acc));
        assertNull(store.peekAuthToken(acc, "oauth2:mail", 5));
        assertNull(store.readCachedToken(region, acc, "oauth2:mail", "com.game", 1_000L));
    }

    @Test
    public void invalidateAuthTokenRemovesFromAuthTokensAndCacheForMatchingRegion() {
        InMemoryPersistence persistence = new InMemoryPersistence();
        AccountStore store = new AccountStore(persistence);

        BUserAccounts r1 = store.getOrCreateUserAccounts(1);
        BUserAccounts r2 = store.getOrCreateUserAccounts(2);
        Account acc = stubAccount("u@gmail.com", "com.google");
        store.addAccount(r1, acc, null, null, null);
        store.addAccount(r2, acc, null, null, null);

        store.saveAuthToken(r1, acc, "sid", "stale-tok");
        store.saveAuthToken(r1, acc, "lsid", "keep-tok");
        store.saveAuthToken(r2, acc, "sid", "stale-tok");
        store.saveCachedToken(r1, acc, "com.game", "sid", "stale-tok", 20_000L);
        store.saveCachedToken(r2, acc, "com.game", "sid", "stale-tok", 20_000L);

        store.invalidateAuthToken("com.google", "stale-tok", 1);

        assertNull(store.peekAuthToken(acc, "sid", 1));
        assertEquals("keep-tok", store.peekAuthToken(acc, "lsid", 1));
        assertNull(store.readCachedToken(r1, acc, "sid", "com.game", 1_000L));
        // Region 2 stays isolated
        assertEquals("stale-tok", store.peekAuthToken(acc, "sid", 2));
        assertEquals("stale-tok", store.readCachedToken(r2, acc, "sid", "com.game", 1_000L));
    }

    @Test
    public void cachedTokensHonorExpiryBoundaryAndEvictExpiredEntries() {
        AccountStore store = new AccountStore(new InMemoryPersistence());
        BUserAccounts region = store.getOrCreateUserAccounts(2);
        Account acc = stubAccount("user", "com.google");
        store.addAccount(region, acc, null, null, null);

        store.saveCachedToken(region, acc, "com.app", "scope", "tok-exp", 5_000L);
        assertEquals("tok-exp", store.readCachedToken(region, acc, "scope", "com.app", 4_999L));
        // At or after expiry -> evicts and returns null
        assertNull(store.readCachedToken(region, acc, "scope", "com.app", 5_000L));
        assertNull(store.readCachedToken(region, acc, "scope", "com.app", 1_000L));
    }

    @Test
    public void removeUserRollsBackOnSaveFailureAndEvictsOnlyTargetRegionTokens() {
        InMemoryPersistence persistence = new InMemoryPersistence();
        AccountStore store = new AccountStore(persistence);

        BUserAccounts r1 = store.getOrCreateUserAccounts(1);
        BUserAccounts r2 = store.getOrCreateUserAccounts(2);
        Account a1 = stubAccount("a1", "t");
        Account a2 = stubAccount("a2", "t");
        store.addAccount(r1, a1, "p1", null, null);
        store.addAccount(r2, a2, "p2", null, null);
        store.saveCachedToken(r1, a1, "pkg", "type", "tok1", 10_000L);
        store.saveCachedToken(r2, a2, "pkg", "type", "tok2", 10_000L);

        persistence.failNextSave = true;
        assertFalse(store.removeUser(1));
        assertEquals("p1", store.readPassword(store.getOrCreateUserAccounts(1), a1));
        assertEquals("tok1", store.readCachedToken(r1, a1, "type", "pkg", 1_000L));

        persistence.failNextSave = false;
        assertTrue(store.removeUser(1));
        assertNull(store.readCachedToken(r1, a1, "type", "pkg", 1_000L));
        assertEquals("tok2", store.readCachedToken(r2, a2, "type", "pkg", 1_000L));
    }
}
