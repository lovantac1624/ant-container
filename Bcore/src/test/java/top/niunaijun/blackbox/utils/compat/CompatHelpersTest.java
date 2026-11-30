package top.niunaijun.blackbox.utils.compat;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import top.niunaijun.blackbox.core.system.user.BUserHandle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CompatHelpersTest {

    @Test
    public void providerTransportScopeSupportsNestingIdempotentCloseAndThreadIsolation() throws Exception {
        assertFalse(ProviderTransportScope.isActive());

        try (ProviderTransportScope outer = ProviderTransportScope.enter()) {
            assertTrue(ProviderTransportScope.isActive());

            AtomicBoolean otherThreadActive = new AtomicBoolean(true);
            Thread worker = new Thread(() -> otherThreadActive.set(ProviderTransportScope.isActive()));
            worker.start();
            worker.join();
            assertFalse(otherThreadActive.get());

            try (ProviderTransportScope inner = ProviderTransportScope.enter()) {
                assertTrue(ProviderTransportScope.isActive());
                inner.close();
                inner.close();
                // Outer scope remains active until closed
                assertTrue(ProviderTransportScope.isActive());
            }
            assertTrue(ProviderTransportScope.isActive());
            outer.close();
            assertFalse(ProviderTransportScope.isActive());
        }
        assertFalse(ProviderTransportScope.isActive());
    }

    @Test
    public void antGoogleServicesRouteMatchesKnownPackagesOnly() {
        assertTrue(AntGoogleServicesRoute.requiresGoogle("com.global.antgameru"));
        assertTrue(AntGoogleServicesRoute.requiresGoogle("com.global.antgame"));
        assertFalse(AntGoogleServicesRoute.requiresGoogle("com.example.other"));
        assertFalse(AntGoogleServicesRoute.requiresGoogle(null));

        assertTrue(AntGoogleServicesRoute.requiresRegionalService(
                "com.global.antgameru", "com.google.android.gms"));
        assertFalse(AntGoogleServicesRoute.requiresRegionalService(
                "com.global.antgameru", "com.android.vending"));
        assertFalse(AntGoogleServicesRoute.requiresRegionalService(
                "com.example.other", "com.google.android.gms"));
    }

    @Test
    public void userHandleMultiUserUidArithmetic() {
        int region29Uid = BUserHandle.getUid(29, 10234);
        int region30Uid = BUserHandle.getUid(30, 10234);
        int region29OtherApp = BUserHandle.getUid(29, 10500);

        assertEquals(29 * BUserHandle.PER_USER_RANGE + 10234, region29Uid);
        assertEquals(29, BUserHandle.getUserId(region29Uid));
        assertEquals(30, BUserHandle.getUserId(region30Uid));
        assertEquals(10234, BUserHandle.getAppId(region29Uid));
        assertEquals(10234, BUserHandle.getAppId(region30Uid));

        assertTrue(BUserHandle.isSameApp(region29Uid, region30Uid));
        assertFalse(BUserHandle.isSameApp(region29Uid, region29OtherApp));
        assertTrue(BUserHandle.isSameUser(region29Uid, region29OtherApp));
        assertFalse(BUserHandle.isSameUser(region29Uid, region30Uid));
        assertEquals(30 * BUserHandle.PER_USER_RANGE + 9997, BUserHandle.getUserGid(30));
    }
}
