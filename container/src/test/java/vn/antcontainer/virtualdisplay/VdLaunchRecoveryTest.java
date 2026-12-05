package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VdLaunchRecoveryTest {

    @Test
    public void lostHandoffSequenceRelaunchesTwiceThenGivesUp() {
        // Field scenario (2026-12-05, region 29): launchApk reported success
        // but the engine's launch broadcast was never acted on — no trampoline,
        // no guest process, touch bridge refused forever. The recovery chain
        // must retry the launch a bounded number of times and then stop,
        // never cycling indefinitely.
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        assertTrue(recovery.isArmed());

        // Verification ticks while the guest never appears.
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));
        assertEquals(1, recovery.relaunchesUsed());

        clock.set(2 * VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));
        assertEquals(2, recovery.relaunchesUsed());

        clock.set(3 * VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.GIVE_UP, recovery.check(false));
        assertFalse(recovery.isArmed());

        // After giving up the chain stays dead until a fresh launch re-arms it.
        clock.set(10 * VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.IDLE, recovery.check(false));
        assertEquals(2, recovery.relaunchesUsed());
    }

    @Test
    public void healthyLaunchSettlesWithoutAnyRelaunch() {
        // Healthy field shape: the guest's touch bridge connects about a
        // second after the trampoline delivers the shadow, long before the
        // verification is due.
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        clock.set(1_000L);
        assertEquals(VdLaunchRecovery.Decision.SETTLED, recovery.check(true));
        assertFalse(recovery.isArmed());
        assertEquals(0, recovery.relaunchesUsed());

        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.IDLE, recovery.check(true));
    }

    @Test
    public void missingGuestBeforeDueTimeWaitsInsteadOfRelaunching() {
        // A slow-but-alive guest process may need a few seconds to bind; the
        // verification must not fire early just because an early tick found
        // no bridge yet.
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS - 1L);
        assertEquals(VdLaunchRecovery.Decision.WAIT, recovery.check(false));
        assertTrue(recovery.isArmed());
        assertEquals(0, recovery.relaunchesUsed());

        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.SETTLED, recovery.check(true));
    }

    @Test
    public void relaunchThatLandsSettlesTheChain() {
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));

        // The relaunched dispatch produced a guest before its own deadline.
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS + 3_000L);
        assertEquals(VdLaunchRecovery.Decision.SETTLED, recovery.check(true));
        assertEquals(1, recovery.relaunchesUsed());
        assertFalse(recovery.isArmed());
    }

    @Test
    public void freshLaunchRearmsWithAFullRelaunchBudget() {
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));
        clock.set(2 * VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));
        clock.set(3 * VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.GIVE_UP, recovery.check(false));

        // A later genuine open starts a brand-new chain, not a continuation
        // of the exhausted one.
        clock.set(100_000L);
        recovery.begin();
        assertTrue(recovery.isArmed());
        assertEquals(0, recovery.relaunchesUsed());
        assertEquals(100_000L + VdLaunchRecovery.VERIFY_DELAY_MS, recovery.verifyDueAtMs());
        clock.set(100_000L + VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.RELAUNCH, recovery.check(false));
    }

    @Test
    public void cancelDisarmsWithoutAVerdict() {
        AtomicLong clock = new AtomicLong(0L);
        VdLaunchRecovery recovery = new VdLaunchRecovery(clock::get);

        recovery.begin();
        recovery.cancel();
        assertFalse(recovery.isArmed());
        clock.set(VdLaunchRecovery.VERIFY_DELAY_MS);
        assertEquals(VdLaunchRecovery.Decision.IDLE, recovery.check(false));
    }

    @Test
    public void verifyDelayStaysBeyondTheEngineGuardWindow() {
        // The engine's in-flight guard suppresses identical VD dispatches for
        // 10 s (VirtualDisplayLaunchGuard.DEFAULT_WINDOW_MS in Bcore). Host
        // relaunches must be spaced beyond that window or the guard would
        // swallow them as re-entries; 20 s keeps a full window of margin.
        assertTrue(VdLaunchRecovery.VERIFY_DELAY_MS >= 20_000L);
        assertTrue(VdLaunchRecovery.MAX_RELAUNCHES >= 1);
        assertTrue(VdLaunchRecovery.MAX_RELAUNCHES <= 3);
    }
}
