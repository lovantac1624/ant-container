package vn.antcontainer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutoClickLoopPolicyTest {

    @Test
    public void shouldStopLoopHandlesInfiniteTimerAndCycleModes() {
        assertFalse(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_INFINITE, 9999, 1, 0L, 9_999_999L, 1));

        // Timer mode
        assertFalse(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_TIMER, 0, 0, 10_000L, 19_999L, 10));
        assertTrue(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_TIMER, 0, 0, 10_000L, 20_000L, 10));
        assertFalse(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_TIMER, 0, 0, 20_000L, 10_000L, 10));

        // Cycle mode
        assertFalse(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_CYCLES, 9, 10, 0L, 0L, 0));
        assertTrue(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_CYCLES, 10, 10, 0L, 0L, 0));
        assertTrue(AutoClickUiKit.shouldStopLoop(
                AutoClickUiKit.STOP_MODE_CYCLES, 12, 10, 0L, 0L, 0));
    }

    @Test
    public void parseSafeIntReturnsFallbackForBlankOrMalformedInput() {
        assertEquals(250, AutoClickUiKit.parseSafeInt("250", 10));
        assertEquals(-1, AutoClickUiKit.parseSafeInt("", -1));
        assertEquals(-1, AutoClickUiKit.parseSafeInt(null, -1));
        assertEquals(42, AutoClickUiKit.parseSafeInt("abc", 42));
    }
}
