package top.niunaijun.blackbox.fake.service;

import top.niunaijun.blackbox.proxy.ProxyManifest;

/**
 * Pure guardrails controlling when {@link HCallbackProxy} may recover missing stub extras from the
 * VirtualDisplay pending-stub cache.
 */
final class PendingStubRecoveryPolicy {
    private PendingStubRecoveryPolicy() {}

    /**
     * Only {@code ProxyActivity$P*} and {@code TransparentProxyActivity$P*} launches without
     * {@code ProxyPendingRecord} extras are eligible for VirtualDisplay stub recovery.
     * {@code ProxyPendingActivity$P*} intentionally omits {@code _B_|_activity_info_} because its
     * own {@code onCreate()} unwraps and forwards the PendingIntent target.
     */
    static boolean shouldAttemptRecovery(String componentClassName, boolean hasProxyPendingTarget) {
        if (hasProxyPendingTarget) {
            return false;
        }
        return ProxyManifest.isProxyActivity(componentClassName);
    }

    /**
     * Resolves the stub slot from the proxy component name and rejects inconsistent process/extra
     * slot values.
     */
    static int resolveRecoveryVpid(String componentClassName, int intentExtraVpid, int currentAppPid) {
        int componentVpid = ProxyManifest.parseProxyActivityBPid(componentClassName);
        if (componentVpid < 0) {
            return -1;
        }
        if (currentAppPid >= 0 && currentAppPid != componentVpid) {
            return -1;
        }
        if (intentExtraVpid >= 0 && intentExtraVpid != componentVpid) {
            return -1;
        }
        return componentVpid;
    }

    /**
     * Ensures a recovered stub cannot inject a different package or region into an already-bound
     * guest process (for example, launching the game inside a {@code com.google.android.gms} slot).
     */
    static boolean canApplyRecoveredStub(
            boolean processBound,
            String boundPackage,
            int boundUserId,
            String recoveredPackage,
            int recoveredUserId) {
        if (recoveredPackage == null || recoveredPackage.isEmpty() || recoveredUserId < 0) {
            return false;
        }
        if (!processBound) {
            return true;
        }
        return recoveredPackage.equals(boundPackage) && boundUserId == recoveredUserId;
    }
}
