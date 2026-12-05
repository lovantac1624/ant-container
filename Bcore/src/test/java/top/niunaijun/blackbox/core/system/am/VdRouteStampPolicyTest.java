package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Simulates the field cycle from 2026-12-06 (MuMu, Android 12, region 1):
 * broadcast dispatch → ADB trampoline → shadow delivered to the guest →
 * HCallbackProxy registers the target record for the stub's token (settling
 * the in-flight guard) but its Android 12 intent swap does not take effect →
 * raw ProxyActivity fallback re-dispatch. The route stamp — not the caller's
 * source record, which the stub bookkeeping creates — must arbitrate.
 */
public class VdRouteStampPolicyTest {

    private static final int BROADCAST = 1;
    private static final int REDELIVERED = 2;

    @Test
    public void mumuCycleRedeliversOnceThenAbsorbs() {
        // Dispatch 1 (not a policy input): the VD new-task route stamps the
        // target BROADCAST and broadcasts it. The trampoline delivers the
        // shadow; the stub is instantiated raw and re-dispatches its target.
        // The caller is the game's own guest process and the VD is alive, so
        // the re-dispatch is claimed for direct redelivery — even though
        // HCallbackProxy's bookkeeping registered a source record for the
        // stub's token (the precondition that defeated the round-1 branch).
        assertEquals(VdRouteStampPolicy.Decision.REDELIVER,
                VdRouteStampPolicy.decide(BROADCAST, BROADCAST, REDELIVERED,
                        false, true, true));

        // The redelivery stamps the target REDELIVERED. If that delivery also
        // falls back to a raw stub, the next re-dispatch is absorbed: the
        // chain terminates with exactly one broadcast and one redelivery,
        // instead of alternating routes at ADB round-trip speed forever.
        assertEquals(VdRouteStampPolicy.Decision.ABSORB,
                VdRouteStampPolicy.decide(REDELIVERED, BROADCAST, REDELIVERED,
                        false, true, true));
    }

    @Test
    public void broadcastStampWithDeadDisplayFallsThroughToNormalRouting() {
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(BROADCAST, BROADCAST, REDELIVERED,
                        false, true, false));
    }

    @Test
    public void broadcastStampFromForeignProcessFallsThroughToNormalRouting() {
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(BROADCAST, BROADCAST, REDELIVERED,
                        false, false, true));
    }

    @Test
    public void hostDirectLaunchIsNeverClaimed() {
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(BROADCAST, BROADCAST, REDELIVERED,
                        true, true, true));
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(REDELIVERED, BROADCAST, REDELIVERED,
                        true, true, true));
    }

    @Test
    public void unstampedAndUnknownStatesUseNormalRouting() {
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(0, BROADCAST, REDELIVERED,
                        false, true, true));
        assertEquals(VdRouteStampPolicy.Decision.NORMAL,
                VdRouteStampPolicy.decide(99, BROADCAST, REDELIVERED,
                        false, true, true));
    }
}
