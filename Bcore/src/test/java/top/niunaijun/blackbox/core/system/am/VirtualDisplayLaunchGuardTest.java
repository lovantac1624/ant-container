package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayLaunchGuardTest {

    private static final String GAME = "com.global.antgameru/com.games37.sdk.AtlasPluginDemoActivity";
    private static final String OTHER = "com.global.antgame/com.global.antgame.MainActivity";

    @Test
    public void firstDispatchIsAllowedAndIdenticalSecondIsSuppressed() {
        AtomicLong clock = new AtomicLong(1_000L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
        assertTrue(guard.isInFlight(1, GAME, 8));

        clock.set(1_300L);
        assertFalse(guard.tryMarkInFlight(1, GAME, 8));
        assertEquals(1, guard.size());
    }

    @Test
    public void trampolineLoopStormProducesAtMostOneDispatchPerWindow() {
        // Field scenario (2026-12-05, region 1): the raw proxy stub's fallback
        // re-dispatches the same target every ~300 ms for ~45 s. Without the guard
        // each attempt became a broadcast + ADB trampoline cycle. With the guard,
        // the whole storm yields one dispatch per guard window and nothing more.
        AtomicLong clock = new AtomicLong(0L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        int allowed = 0;
        int suppressed = 0;
        for (long t = 0L; t <= 45_000L; t += 300L) {
            clock.set(t);
            if (guard.tryMarkInFlight(1, GAME, 8)) {
                allowed++;
            } else {
                suppressed++;
            }
        }

        // Dispatches at t=0 and then once per 10 s window (t=10200, 20400, 30600,
        // 40800): the tight loop is deterministically broken.
        assertEquals(5, allowed);
        assertEquals(146, suppressed);
    }

    @Test
    public void completionClearsInFlightSoRelaunchIsAllowedImmediately() {
        AtomicLong clock = new AtomicLong(2_000L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
        assertFalse(guard.tryMarkInFlight(1, GAME, 8));

        // The target activity was created: the launch settled, so a genuine
        // sequential relaunch of the same activity must not be swallowed.
        guard.onActivitySettled(1, GAME);
        assertFalse(guard.isInFlight(1, GAME, 8));
        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
    }

    @Test
    public void suppressionExpiresAfterWindowSoFailedLaunchCanBeRetried() {
        AtomicLong clock = new AtomicLong(5_000L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));

        clock.set(14_999L);
        assertFalse(guard.tryMarkInFlight(1, GAME, 8));

        // The first dispatch never settled (trampoline failed / activity never
        // created): after the window the next attempt is a genuine retry.
        clock.set(15_001L);
        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
    }

    @Test
    public void keysAreIndependentPerRegionComponentAndDisplay() {
        AtomicLong clock = new AtomicLong(3_000L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
        assertTrue(guard.tryMarkInFlight(2, GAME, 8));
        assertTrue(guard.tryMarkInFlight(1, OTHER, 8));
        assertTrue(guard.tryMarkInFlight(1, GAME, 9));
        assertEquals(4, guard.size());

        // Settling one region's activity must not release another region's guard.
        guard.onActivitySettled(2, GAME);
        assertFalse(guard.isInFlight(2, GAME, 8));
        assertTrue(guard.isInFlight(1, GAME, 8));
        assertTrue(guard.isInFlight(1, GAME, 9));
    }

    @Test
    public void redeliveryRefreshRestartsTheWindow() {
        AtomicLong clock = new AtomicLong(0L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
        clock.set(9_000L);
        guard.markInFlight(1, GAME, 8);

        // 9 s after the redelivery the launch is still in flight even though the
        // original broadcast is 18 s old.
        clock.set(18_000L);
        assertFalse(guard.tryMarkInFlight(1, GAME, 8));
        clock.set(19_001L);
        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
    }

    @Test
    public void settleForUnknownKeyIsHarmlessAndExpiredEntriesArePruned() {
        AtomicLong clock = new AtomicLong(0L);
        VirtualDisplayLaunchGuard guard = new VirtualDisplayLaunchGuard(10_000L, clock::get);

        guard.onActivitySettled(7, GAME);
        assertEquals(0, guard.size());

        assertTrue(guard.tryMarkInFlight(1, GAME, 8));
        clock.set(60_000L);
        assertTrue(guard.tryMarkInFlight(1, OTHER, 8));
        // The expired GAME entry was pruned when the new mark was recorded.
        assertEquals(1, guard.size());
    }
}
