package top.niunaijun.blackbox.proxy;

/**
 * Pure validation for the host-private provider bootstrap protocol.
 *
 * This does not isolate guests sharing the same Linux UID. It only keeps callers
 * outside the host UID from acquiring the process binder. The provider must also
 * remain non-exported in the merged manifest.
 */
public final class ProcessBootstrapPolicy {
    private ProcessBootstrapPolicy() {}

    public static void enforceHostUid(int callingUid, int hostUid) {
        if (callingUid != hostUid) {
            throw new SecurityException("External process bootstrap is not allowed");
        }
    }

    public static void validateConfig(String packageName, String processName, int bpid) {
        if (packageName == null || packageName.trim().isEmpty()
                || processName == null || processName.trim().isEmpty()
                || bpid < 0) {
            throw new IllegalArgumentException("Invalid process bootstrap configuration");
        }
    }
}
