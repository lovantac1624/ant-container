package top.niunaijun.blackbox.core.system.am;

/**
 * Pure routing policy that keeps {@code ProxyPendingActivity} forwards and guest new-task launches
 * inside the region's active VirtualDisplay instead of escaping to Display 0.
 */
final class VirtualDisplayRoutePolicy {
    private VirtualDisplayRoutePolicy() {}

    /**
     * When a host proxy activity inside a guest process (such as {@code ProxyPendingActivity})
     * starts an activity without {@code FLAG_ACTIVITY_NEW_TASK} and supplies its live Android
     * {@code resultTo} token, launch directly in the caller's Android task so both display
     * placement (VirtualDisplay) and native {@code onActivityResult} delivery are preserved.
     */
    static boolean shouldLaunchInCallerTask(
            boolean hasSourceRecord,
            boolean hasRawResultTo,
            boolean hasNewTaskFlag,
            boolean hasCallerAppThread) {
        return !hasSourceRecord && hasRawResultTo && !hasNewTaskFlag && hasCallerAppThread;
    }

    /**
     * Resolves which VirtualDisplay ID a new-task launch should target, or {@code -1} for normal
     * Display 0 launches.
     */
    static int resolveVirtualDisplayForNewTask(
            boolean isHostDirectLaunch,
            boolean explicitVirtualDisplay,
            int explicitDisplayId,
            int trackedVirtualDisplayId,
            boolean trackedDisplayAlive) {
        if (explicitVirtualDisplay && explicitDisplayId > 0) {
            return explicitDisplayId;
        }
        if (isHostDirectLaunch && !explicitVirtualDisplay) {
            return -1;
        }
        if (!isHostDirectLaunch && trackedVirtualDisplayId > 0 && trackedDisplayAlive) {
            return trackedVirtualDisplayId;
        }
        return -1;
    }
}
