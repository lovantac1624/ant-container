package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Panel direct-start rules (tap a macro to run it on THIS machine — no
 * assignment step): the decision the runner's start(regionId, macroId)
 * applies, the per-row rendering state, and the registry-level switch
 * (stop the region's current macro, then start the tapped one) that the
 * direct start is built on. The registry has no assignment concept at
 * all, which is what makes the panel flow assignment-free.
 */
class AutoMatePanelLogicTest {

    private fun status(
        state: AutoMateInstanceRegistry.State,
        macroId: String = "macro-a"
    ) = AutoMateInstanceRegistry.Status(regionId = 5, macroId = macroId, state = state)

    // ---------- direct start decision ----------

    @Test
    fun directStart_noStatus_startsFresh() {
        assertEquals(
            AutoMatePanelLogic.DirectStartAction.START,
            AutoMatePanelLogic.directStartAction(null, "macro-a")
        )
    }

    @Test
    fun directStart_terminalStatus_startsFresh() {
        for (state in listOf(
            AutoMateInstanceRegistry.State.COMPLETED,
            AutoMateInstanceRegistry.State.FAILED,
            AutoMateInstanceRegistry.State.STOPPED,
            AutoMateInstanceRegistry.State.SKIPPED
        )) {
            assertEquals(
                AutoMatePanelLogic.DirectStartAction.START,
                AutoMatePanelLogic.directStartAction(status(state), "macro-a")
            )
        }
    }

    @Test
    fun directStart_sameMacroRunningOrQueued_isAlreadyActive() {
        assertEquals(
            AutoMatePanelLogic.DirectStartAction.ALREADY_ACTIVE,
            AutoMatePanelLogic.directStartAction(
                status(AutoMateInstanceRegistry.State.RUNNING, "macro-a"), "macro-a"
            )
        )
        assertEquals(
            AutoMatePanelLogic.DirectStartAction.ALREADY_ACTIVE,
            AutoMatePanelLogic.directStartAction(
                status(AutoMateInstanceRegistry.State.QUEUED, "macro-a"), "macro-a"
            )
        )
    }

    @Test
    fun directStart_differentMacroRunningOrQueued_switches() {
        assertEquals(
            AutoMatePanelLogic.DirectStartAction.SWITCH,
            AutoMatePanelLogic.directStartAction(
                status(AutoMateInstanceRegistry.State.RUNNING, "macro-a"), "macro-b"
            )
        )
        assertEquals(
            AutoMatePanelLogic.DirectStartAction.SWITCH,
            AutoMatePanelLogic.directStartAction(
                status(AutoMateInstanceRegistry.State.QUEUED, "macro-a"), "macro-b"
            )
        )
    }

    // ---------- row state ----------

    @Test
    fun rowState_idleWhenNoOrTerminalStatus() {
        assertEquals(
            AutoMatePanelLogic.RowState.IDLE,
            AutoMatePanelLogic.rowStateFor(null, "macro-a")
        )
        assertEquals(
            AutoMatePanelLogic.RowState.IDLE,
            AutoMatePanelLogic.rowStateFor(
                status(AutoMateInstanceRegistry.State.STOPPED, "macro-a"), "macro-a"
            )
        )
    }

    @Test
    fun rowState_runningAndQueuedThis() {
        assertEquals(
            AutoMatePanelLogic.RowState.RUNNING_THIS,
            AutoMatePanelLogic.rowStateFor(
                status(AutoMateInstanceRegistry.State.RUNNING, "macro-a"), "macro-a"
            )
        )
        assertEquals(
            AutoMatePanelLogic.RowState.QUEUED_THIS,
            AutoMatePanelLogic.rowStateFor(
                status(AutoMateInstanceRegistry.State.QUEUED, "macro-a"), "macro-a"
            )
        )
    }

    @Test
    fun rowState_otherMacroActive() {
        assertEquals(
            AutoMatePanelLogic.RowState.OTHER_ACTIVE,
            AutoMatePanelLogic.rowStateFor(
                status(AutoMateInstanceRegistry.State.RUNNING, "macro-a"), "macro-b"
            )
        )
        assertEquals(
            AutoMatePanelLogic.RowState.OTHER_ACTIVE,
            AutoMatePanelLogic.rowStateFor(
                status(AutoMateInstanceRegistry.State.QUEUED, "macro-a"), "macro-b"
            )
        )
    }

    // ---------- registry-level switch (what start(regionId, macroId) does) ----------

    @Test
    fun registry_stopThenStartDifferentMacro_switchesOnSameRegion() {
        val registry = AutoMateInstanceRegistry(maxInstances = 8)
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.STARTED,
            registry.tryStart(5, "macro-a")
        )
        // Switch = stop the current macro, then start the tapped one.
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.requestStop(5)
        )
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.STARTED,
            registry.tryStart(5, "macro-b")
        )
        assertEquals("macro-b", registry.statusOf(5)?.macroId)
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(5)?.state
        )
        assertEquals(1, registry.runningCount())
    }

    @Test
    fun registry_queuedMacroCanBeSwitchedBeforeItStarts() {
        val registry = AutoMateInstanceRegistry(maxInstances = 1)
        registry.tryStart(1, "macro-x")
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.QUEUED,
            registry.tryStart(5, "macro-a")
        )
        assertEquals(
            AutoMateInstanceRegistry.State.QUEUED,
            registry.requestStop(5)
        )
        // The freed queue slot belongs to region 5's new choice; region 1
        // still holds the single running slot, so the new macro queues.
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.QUEUED,
            registry.tryStart(5, "macro-b")
        )
        assertEquals("macro-b", registry.statusOf(5)?.macroId)
    }
}
