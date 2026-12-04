package vn.antcontainer.automate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Quick Test Studio-restore bookkeeping: a region's Studio is
 * restored exactly once after its quick-test session ends, only for
 * the region that started the session, and a mark taken back early
 * (manual Studio reopen, a superseding list run) never fires.
 */
class AutoMateQuickTestHubTest {

    @Test
    fun `a marked region consumes its restore exactly once`() {
        val state = QuickTestRestoreState()
        state.markStarted(1)
        assertTrue(state.isPending(1))
        assertTrue(state.consumeRestore(1))
        assertFalse(state.isPending(1))
        // A second detach (or any later one) must not restore again.
        assertFalse(state.consumeRestore(1))
    }

    @Test
    fun `an unmarked region has nothing to restore`() {
        val state = QuickTestRestoreState()
        assertFalse(state.isPending(1))
        assertFalse(state.consumeRestore(1))
    }

    @Test
    fun `the restore is owed only to the region that started the test`() {
        val state = QuickTestRestoreState()
        state.markStarted(1)
        assertFalse(state.consumeRestore(2))
        assertTrue(state.isPending(1))
        assertTrue(state.consumeRestore(1))
    }

    @Test
    fun `clearing retires the pending restore`() {
        val state = QuickTestRestoreState()
        state.markStarted(1)
        state.clear(1)
        assertFalse(state.consumeRestore(1))
    }

    @Test
    fun `clearing another region keeps the pending restore`() {
        val state = QuickTestRestoreState()
        state.markStarted(1)
        state.clear(2)
        assertTrue(state.consumeRestore(1))
    }

    @Test
    fun `a new mark replaces the previous one`() {
        // The execution control is a single global instance, so a new
        // quick test supersedes any older pending restore.
        val state = QuickTestRestoreState()
        state.markStarted(1)
        state.markStarted(2)
        assertFalse(state.consumeRestore(1))
        assertTrue(state.consumeRestore(2))
    }
}
