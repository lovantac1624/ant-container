package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web Control buyer channel rules: a locally started instance keeps the
 * viewer-active interlock, while a web-owned instance (started by the
 * buyer from the play page) is exempt — the active viewer is the buyer
 * who started it. Also covers the state strings reported to the page.
 */
class AutoMateWebInterlockTest {

    @Test
    fun viewerBlocksStart_localInstance_viewerActive() {
        assertTrue(AutoMateWebInterlock.viewerBlocksStart(viewerActive = true, webOwned = false))
    }

    @Test
    fun viewerBlocksStart_webOwnedInstance_exempt() {
        assertFalse(AutoMateWebInterlock.viewerBlocksStart(viewerActive = true, webOwned = true))
    }

    @Test
    fun viewerBlocksStart_noViewer_neverBlocks() {
        assertFalse(AutoMateWebInterlock.viewerBlocksStart(viewerActive = false, webOwned = false))
        assertFalse(AutoMateWebInterlock.viewerBlocksStart(viewerActive = false, webOwned = true))
    }

    @Test
    fun watchdogStops_localInstance_whenViewerConnects() {
        assertTrue(AutoMateWebInterlock.watchdogStopsForViewer(viewerActive = true, webOwned = false))
    }

    @Test
    fun watchdogStops_webOwnedInstance_survivesItsOwnBuyer() {
        assertFalse(AutoMateWebInterlock.watchdogStopsForViewer(viewerActive = true, webOwned = true))
        assertFalse(AutoMateWebInterlock.watchdogStopsForViewer(viewerActive = false, webOwned = false))
    }

    @Test
    fun promotionBlocked_localQueued_byViewer_webOwnedQueued_promotes() {
        assertTrue(AutoMateWebInterlock.promotionBlockedByViewer(viewerActive = true, webOwned = false))
        assertFalse(AutoMateWebInterlock.promotionBlockedByViewer(viewerActive = true, webOwned = true))
        assertFalse(AutoMateWebInterlock.promotionBlockedByViewer(viewerActive = false, webOwned = false))
    }

    private fun status(state: AutoMateInstanceRegistry.State) =
        AutoMateInstanceRegistry.Status(regionId = 1, macroId = "macro-a", state = state)

    @Test
    fun webState_runningAndPaused_areOn_queuedIsQueued() {
        assertEquals("on", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.RUNNING), true))
        assertEquals("on", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.PAUSED), true))
        assertEquals("queued", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.QUEUED), true))
    }

    @Test
    fun webState_idle_assignedIsOff_unassignedIsUnassigned() {
        assertEquals("off", AutoMateWebInterlock.webState(null, hasAssignment = true))
        assertEquals("off", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.COMPLETED), true))
        assertEquals("off", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.STOPPED), true))
        assertEquals("unassigned", AutoMateWebInterlock.webState(null, hasAssignment = false))
        assertEquals("unassigned", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.SKIPPED), false))
    }

    @Test
    fun webState_activeInstance_winsOverMissingAssignmentRecord() {
        // A running instance reports "on" even if the assignment record was
        // cleared mid-run: the page must offer Stop for what is running.
        assertEquals("on", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.RUNNING), false))
        assertEquals("queued", AutoMateWebInterlock.webState(status(AutoMateInstanceRegistry.State.QUEUED), false))
    }
}
