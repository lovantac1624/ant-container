package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pause/resume bookkeeping for multi-instance runs. The runner delegates
 * pause()/resume() to the region's engine and mirrors the engine's
 * confirmed state into the registry via markPaused/markResumed — these
 * registry transitions are the published-status seam the in-window
 * Studio (pause/resume buttons) and the floating 🤖 button observe, so
 * they are pinned down here: a paused instance stays active, stoppable,
 * and slot-holding; pause/resume signals arriving in the wrong state
 * are rejected instead of resurrecting finished runs.
 */
class AutoMatePauseResumeTest {

    private fun pausedRegistry(maxInstances: Int = 8): AutoMateInstanceRegistry {
        val registry = AutoMateInstanceRegistry(maxInstances)
        registry.tryStart(5, "macro-a")
        assertTrue(registry.markPaused(5))
        return registry
    }

    @Test
    fun pause_runningInstance_becomesPaused_andResumeRestores() {
        val registry = AutoMateInstanceRegistry(maxInstances = 8)
        registry.tryStart(5, "macro-a")

        assertTrue(registry.markPaused(5))
        assertEquals(
            AutoMateInstanceRegistry.State.PAUSED,
            registry.statusOf(5)?.state
        )
        assertEquals("macro-a", registry.statusOf(5)?.macroId)

        assertTrue(registry.markResumed(5))
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(5)?.state
        )
    }

    @Test
    fun pause_wrongStates_areRejected() {
        val registry = AutoMateInstanceRegistry(maxInstances = 1)
        // No instance at all.
        assertFalse(registry.markPaused(9))
        assertFalse(registry.markResumed(9))
        // QUEUED has no engine yet — nothing to pause.
        registry.tryStart(1, "macro-x")
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.QUEUED,
            registry.tryStart(5, "macro-a")
        )
        assertFalse(registry.markPaused(5))
        assertEquals(
            AutoMateInstanceRegistry.State.QUEUED,
            registry.statusOf(5)?.state
        )
        // RUNNING cannot "resume"; a finished run cannot pause.
        assertFalse(registry.markResumed(1))
        registry.finish(1, AutoMateInstanceRegistry.State.COMPLETED)
        assertFalse(registry.markPaused(1))
        assertEquals(
            AutoMateInstanceRegistry.State.COMPLETED,
            registry.statusOf(1)?.state
        )
    }

    @Test
    fun pause_doublePauseAndDoubleResume_areRejected() {
        val registry = pausedRegistry()
        assertFalse(registry.markPaused(5))
        assertTrue(registry.markResumed(5))
        assertFalse(registry.markResumed(5))
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(5)?.state
        )
    }

    @Test
    fun pausedInstance_isStillStoppable() {
        val registry = pausedRegistry()
        assertEquals(
            AutoMateInstanceRegistry.State.PAUSED,
            registry.requestStop(5)
        )
        assertEquals(
            AutoMateInstanceRegistry.State.STOPPED,
            registry.statusOf(5)?.state
        )
    }

    @Test
    fun pausedInstance_canFinishTerminally() {
        val registry = pausedRegistry()
        registry.finish(5, AutoMateInstanceRegistry.State.FAILED, "Lỗi")
        assertEquals(
            AutoMateInstanceRegistry.State.FAILED,
            registry.statusOf(5)?.state
        )
        assertEquals("Lỗi", registry.statusOf(5)?.detail)
    }

    @Test
    fun pausedInstance_holdsItsSlot_andBlocksPromotion() {
        val registry = AutoMateInstanceRegistry(maxInstances = 1)
        registry.tryStart(1, "macro-x")
        assertTrue(registry.markPaused(1))
        // The paused instance still occupies the single slot.
        assertEquals(1, registry.runningCount())
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.QUEUED,
            registry.tryStart(2, "macro-b")
        )
        assertNull(registry.promoteNextQueued())
        // Only when the paused run ends does the queued region promote.
        registry.finish(1, AutoMateInstanceRegistry.State.COMPLETED)
        assertEquals(2, registry.promoteNextQueued())
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(2)?.state
        )
    }

    @Test
    fun pausedInstance_rejectsDuplicateStart_andStaysActive() {
        val registry = pausedRegistry()
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.REJECTED_DUPLICATE,
            registry.tryStart(5, "macro-b")
        )
        assertEquals(listOf(5), registry.activeRegionIds())
        assertEquals("macro-a", registry.statusOf(5)?.macroId)
    }

    @Test
    fun pause_oneRegion_doesNotAffectAnother() {
        val registry = AutoMateInstanceRegistry(maxInstances = 8)
        registry.tryStart(1, "macro-a")
        registry.tryStart(2, "macro-b")
        assertTrue(registry.markPaused(1))
        assertEquals(
            AutoMateInstanceRegistry.State.PAUSED,
            registry.statusOf(1)?.state
        )
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(2)?.state
        )
        assertEquals(2, registry.runningCount())
    }
}
