package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure mappings used by the per-window AutoMate controller: the
 * header-button tint pair (RUNNING -> (true, false), QUEUED and PAUSED
 * -> (false, true) — "active but not running", anything else including
 * no status -> (false, false)) and the Studio-pin close rule (an
 * in-window Studio clears the shared pin on close only while the pin
 * still points at its own region).
 */
class VirtualDisplayAutoMateControllerTest {

    private fun status(state: AutoMateInstanceRegistry.State) =
        AutoMateInstanceRegistry.Status(regionId = 5, macroId = "m1", state = state)

    @Test
    fun uiStateFor_running_mapsToRunningOnly() {
        assertEquals(
            Pair(true, false),
            VirtualDisplayAutoMateController.uiStateFor(status(AutoMateInstanceRegistry.State.RUNNING))
        )
    }

    @Test
    fun uiStateFor_queued_mapsToQueuedOnly() {
        assertEquals(
            Pair(false, true),
            VirtualDisplayAutoMateController.uiStateFor(status(AutoMateInstanceRegistry.State.QUEUED))
        )
    }

    @Test
    fun uiStateFor_paused_mapsToActiveNotRunning() {
        assertEquals(
            Pair(false, true),
            VirtualDisplayAutoMateController.uiStateFor(status(AutoMateInstanceRegistry.State.PAUSED))
        )
    }

    @Test
    fun uiStateFor_terminalStatesAndNull_mapToIdle() {
        for (state in listOf(
            AutoMateInstanceRegistry.State.COMPLETED,
            AutoMateInstanceRegistry.State.FAILED,
            AutoMateInstanceRegistry.State.STOPPED,
            AutoMateInstanceRegistry.State.SKIPPED
        )) {
            assertEquals(Pair(false, false), VirtualDisplayAutoMateController.uiStateFor(status(state)))
        }
        assertEquals(Pair(false, false), VirtualDisplayAutoMateController.uiStateFor(null))
    }

    // ---------- Studio pin close rule ----------

    @Test
    fun shouldClearPinOnClose_onlyWhenPinStillMine() {
        assertEquals(
            true,
            VirtualDisplayAutoMateController.shouldClearPinOnClose(currentPin = 5, regionId = 5)
        )
        // Another Studio took the pin over: closing mine must not clear it.
        assertEquals(
            false,
            VirtualDisplayAutoMateController.shouldClearPinOnClose(currentPin = 7, regionId = 5)
        )
        assertEquals(
            false,
            VirtualDisplayAutoMateController.shouldClearPinOnClose(currentPin = null, regionId = 5)
        )
    }
}
