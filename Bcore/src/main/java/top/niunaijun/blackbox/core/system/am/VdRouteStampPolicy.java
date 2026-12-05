package top.niunaijun.blackbox.core.system.am;

/**
 * Routing decision for a guest {@code startActivity} whose intent carries the
 * VirtualDisplay route stamp written by the VD new-task broadcast route
 * ({@code ActivityStack.EXTRA_VD_ROUTE_STATE}).
 *
 * <p>The stamp is the authoritative re-entry signal. It is written onto the
 * target intent object referenced by the proxy stub record immediately before
 * the launch broadcast is sent, so the only intent that can ever carry it back
 * into {@code startActivityLocked} is the stub's own fallback re-dispatch
 * ({@code ProxyActivity.onCreate} starting its target after being instantiated
 * raw). A genuine guest-initiated start always uses a fresh, unstamped intent.
 *
 * <p>Round-1 field evidence (MuMu, Android 12, region 1, 251 loop cycles)
 * showed why the decision must not depend on the caller having no source
 * record: {@code HCallbackProxy} reports {@code onActivityCreated} for the
 * stub's launch transaction — registering the target's activity record under
 * the stub's token and settling the in-flight launch guard — <em>before</em>
 * its in-place intent swap. When the swap then does not take effect (the
 * Android 12 record-mutation path), the raw stub is instantiated and its
 * re-dispatch arrives <em>with</em> a source record, so a redelivery branch
 * gated on "sourceless" can never fire, and the already-settled guard cannot
 * suppress the next broadcast either. The stamp survives both failures, so it
 * alone arbitrates:
 *
 * <ul>
 *   <li>{@code BROADCAST} + the caller is the target's own guest process and
 *       the routed display is still alive → {@link Decision#REDELIVER}: one
 *       direct in-guest delivery of a fresh shadow, no second broadcast.</li>
 *   <li>{@code REDELIVERED} → {@link Decision#ABSORB}: this launch chain
 *       already had its broadcast and its direct redelivery; a further
 *       fallback re-dispatch is absorbed so the chain terminates instead of
 *       alternating routes forever. The container-level launch recovery
 *       (bridge-based verification) remains free to start a fresh chain.</li>
 *   <li>Anything else → {@link Decision#NORMAL}: ordinary routing, with the
 *       in-flight guard arbitrating the VD new-task branch.</li>
 * </ul>
 */
final class VdRouteStampPolicy {
    enum Decision {
        NORMAL,
        REDELIVER,
        ABSORB
    }

    private VdRouteStampPolicy() {
    }

    static Decision decide(int routeState, int broadcastState, int redeliveredState,
                           boolean hostDirectLaunch, boolean callerIsTargetGuestProcess,
                           boolean routeDisplayAlive) {
        if (routeState == 0 || hostDirectLaunch) {
            return Decision.NORMAL;
        }
        if (routeState == broadcastState) {
            return callerIsTargetGuestProcess && routeDisplayAlive
                    ? Decision.REDELIVER
                    : Decision.NORMAL;
        }
        if (routeState == redeliveredState) {
            return Decision.ABSORB;
        }
        return Decision.NORMAL;
    }
}
