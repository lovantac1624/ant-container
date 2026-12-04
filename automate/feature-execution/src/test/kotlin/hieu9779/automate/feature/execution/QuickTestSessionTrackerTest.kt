package hieu9779.automate.feature.execution

import hieu9779.automate.core.domain.executor.QuickTestMacroStore
import hieu9779.automate.core.domain.model.ExecutionState
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.feature.execution.service.QuickTestSessionTracker
import hieu9779.automate.feature.execution.service.QuickTestSessionTracker.EndReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The Quick Test session state machine: a session ends exactly once,
 * when the run it started reaches a terminal engine state — and never
 * on a terminal state replayed from an earlier, unrelated run.
 */
class QuickTestSessionTrackerTest {

    private val running = ExecutionState.Running(
        macroId = "temp_test_macro",
        macroName = "Test Macro",
        currentActionIndex = 0,
        totalActions = 1,
        currentAction = MacroAction.Wait(100)
    )
    private val paused = ExecutionState.Paused(
        macroId = "temp_test_macro",
        macroName = "Test Macro",
        pausedAtActionIndex = 0,
        totalActions = 1
    )
    private val loopDelaying = ExecutionState.LoopDelaying(
        macroId = "temp_test_macro",
        macroName = "Test Macro",
        remainingMs = 500,
        totalDelayMs = 1000,
        currentLoop = 1,
        totalLoops = 2
    )
    private val completed = ExecutionState.Completed(
        macroId = "temp_test_macro",
        macroName = "Test Macro",
        totalActions = 1,
        executionTimeMs = 1000,
        successfulActions = 1
    )
    private val failed = ExecutionState.Failed(
        macroId = "temp_test_macro",
        macroName = "Test Macro",
        failedAtActionIndex = 0,
        totalActions = 1,
        error = "boom",
        actionResult = null
    )

    @Test
    fun `completed after running ends the session as finished`() {
        val tracker = QuickTestSessionTracker()
        assertNull(tracker.onState(running))
        assertEquals(EndReason.FINISHED, tracker.onState(completed))
    }

    @Test
    fun `failed after running ends the session as failed`() {
        val tracker = QuickTestSessionTracker()
        assertNull(tracker.onState(running))
        assertEquals(EndReason.FAILED, tracker.onState(failed))
    }

    @Test
    fun `idle after running ends the session as stopped`() {
        // The control's Stop button calls engine.stop(), which lands
        // the engine on Idle — that is the "stopped" end.
        val tracker = QuickTestSessionTracker()
        assertNull(tracker.onState(running))
        assertEquals(EndReason.STOPPED, tracker.onState(ExecutionState.Idle))
    }

    @Test
    fun `paused and loop delaying count as executing`() {
        val tracker = QuickTestSessionTracker()
        assertNull(tracker.onState(paused))
        assertNull(tracker.onState(loopDelaying))
        assertEquals(EndReason.FINISHED, tracker.onState(completed))
    }

    @Test
    fun `terminal states without a preceding run are ignored`() {
        // The engine StateFlow replays its last value to a new
        // collector: a Completed/Failed/Idle left over from an earlier
        // run must not end a fresh session before it starts.
        val tracker = QuickTestSessionTracker()
        assertNull(tracker.onState(completed))
        assertNull(tracker.onState(failed))
        assertNull(tracker.onState(ExecutionState.Idle))
    }

    @Test
    fun `the end is reported exactly once`() {
        val tracker = QuickTestSessionTracker()
        tracker.onState(running)
        assertEquals(EndReason.FINISHED, tracker.onState(completed))
        // The StateFlow keeps holding Completed; further emissions
        // (and the stopSelf teardown's Idle) must not re-fire.
        assertNull(tracker.onState(completed))
        assertNull(tracker.onState(ExecutionState.Idle))
    }

    @Test
    fun `reset re-arms the tracker for the next session`() {
        val tracker = QuickTestSessionTracker()
        tracker.onState(running)
        tracker.reset()
        // After a reset, even the Idle that follows a killed run is a
        // stale replay, not an end.
        assertNull(tracker.onState(ExecutionState.Idle))
        assertNull(tracker.onState(running))
        assertEquals(EndReason.STOPPED, tracker.onState(ExecutionState.Idle))
    }

    @Test
    fun `end reason wire names are the diagnostics spellings`() {
        assertEquals("finished", EndReason.FINISHED.wire)
        assertEquals("failed", EndReason.FAILED.wire)
        assertEquals("stopped", EndReason.STOPPED.wire)
        assertEquals("killed", EndReason.KILLED.wire)
    }
}

/**
 * The staged editor-buffer handoff: the service resolves the
 * well-known quick-test id from the store, and only that id.
 */
class QuickTestMacroStoreTest {

    private fun macro(id: String) = Macro(
        id = id,
        name = "Test Macro",
        actions = listOf(MacroAction.Wait(100)),
        variables = emptyList(),
        isEnabled = true,
        createdAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun `staged macro is returned for the quick test id`() {
        val staged = macro(QuickTestMacroStore.QUICK_TEST_MACRO_ID)
        QuickTestMacroStore.stage(staged)
        try {
            assertSame(staged, QuickTestMacroStore.staged())
        } finally {
            QuickTestMacroStore.clear()
        }
    }

    @Test
    fun `a macro with any other id is not served as the staged buffer`() {
        QuickTestMacroStore.stage(macro("some-real-macro-id"))
        try {
            assertNull(QuickTestMacroStore.staged())
        } finally {
            QuickTestMacroStore.clear()
        }
    }

    @Test
    fun `clear drops the staged macro`() {
        QuickTestMacroStore.stage(macro(QuickTestMacroStore.QUICK_TEST_MACRO_ID))
        QuickTestMacroStore.clear()
        assertNull(QuickTestMacroStore.staged())
    }
}
