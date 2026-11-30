package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import top.niunaijun.blackbox.proxy.ProxyManifest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PendingStubRecoveryPolicyTest {

    @Test
    public void proxyPendingActivityNeverTriggersVirtualDisplayRecovery() {
        String pendingStub = ProxyManifest.getProxyPendingActivity(4);
        assertTrue(ProxyManifest.isProxyPendingActivity(pendingStub));
        assertFalse(ProxyManifest.isProxyActivity(pendingStub));
        assertEquals(-1, ProxyManifest.parseProxyActivityBPid(pendingStub));
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(pendingStub, true));
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(pendingStub, false));
    }

    @Test
    public void proxyActivityAndTransparentProxyActivityAreEligibleWithoutPendingTarget() {
        String normalStub = ProxyManifest.getProxyActivity(4);
        String transparentStub = ProxyManifest.TransparentProxyActivity(17);

        assertTrue(ProxyManifest.isProxyActivity(normalStub));
        assertTrue(ProxyManifest.isProxyActivity(transparentStub));
        assertEquals(4, ProxyManifest.parseProxyActivityBPid(normalStub));
        assertEquals(17, ProxyManifest.parseProxyActivityBPid(transparentStub));

        assertTrue(PendingStubRecoveryPolicy.shouldAttemptRecovery(normalStub, false));
        assertTrue(PendingStubRecoveryPolicy.shouldAttemptRecovery(transparentStub, false));
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(normalStub, true));
    }

    @Test
    public void nonProxyOrMalformedComponentsNeverTriggerRecovery() {
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(null, false));
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(
                "com.google.android.gms.auth.api.signin.ui.SignInActivity", false));
        assertFalse(PendingStubRecoveryPolicy.shouldAttemptRecovery(
                "vn.antcontainer.MainActivity", false));
        assertEquals(-1, ProxyManifest.parseProxyActivityBPid("vn.antcontainer.MainActivity"));
        assertEquals(-1, ProxyManifest.parseProxyActivityBPid(
                "top.niunaijun.blackbox.proxy.ProxyActivity$P999"));
        assertEquals(-1, ProxyManifest.parseProxyActivityBPid(
                "top.niunaijun.blackbox.proxy.ProxyActivity$Pabc"));
    }

    @Test
    public void resolveRecoveryVpidEnforcesSlotConsistency() {
        String stubP4 = ProxyManifest.getProxyActivity(4);

        // Cold process (appPid = -1) and no extra vpid: parses slot 4 from component.
        assertEquals(4, PendingStubRecoveryPolicy.resolveRecoveryVpid(stubP4, -1, -1));
        // Bound process in slot 4 with matching extra: accepted.
        assertEquals(4, PendingStubRecoveryPolicy.resolveRecoveryVpid(stubP4, 4, 4));
        // Mismatched process slot or extra slot: rejected.
        assertEquals(-1, PendingStubRecoveryPolicy.resolveRecoveryVpid(stubP4, -1, 17));
        assertEquals(-1, PendingStubRecoveryPolicy.resolveRecoveryVpid(stubP4, 5, 4));
        // ProxyPendingActivity never resolves a recovery slot.
        assertEquals(-1, PendingStubRecoveryPolicy.resolveRecoveryVpid(
                ProxyManifest.getProxyPendingActivity(4), 4, 4));
    }

    @Test
    public void boundGmsProcessRejectsRecoveredGameStub() {
        // Exact Samsung SM-G990W region 32 regression: slot :p4 bound to GMS must never accept game stub.
        assertFalse(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                true,
                "com.google.android.gms",
                32,
                "com.global.antgameru",
                32));
    }

    @Test
    public void boundProcessRejectsCrossRegionStubAndAcceptsMatchingStub() {
        assertFalse(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                true,
                "com.global.antgameru",
                32,
                "com.global.antgameru",
                5));
        assertTrue(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                true,
                "com.global.antgameru",
                32,
                "com.global.antgameru",
                32));
    }

    @Test
    public void coldUnboundProcessAcceptsValidRecoveredStubAndRejectsMalformedStub() {
        assertTrue(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                false,
                null,
                -1,
                "com.global.antgameru",
                32));
        assertFalse(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                false,
                null,
                -1,
                null,
                32));
        assertFalse(PendingStubRecoveryPolicy.canApplyRecoveredStub(
                false,
                null,
                -1,
                "com.global.antgameru",
                -1));
    }
}
