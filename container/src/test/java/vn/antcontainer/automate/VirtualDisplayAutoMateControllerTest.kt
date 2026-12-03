package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure mapping used by the per-window AutoMate controller to tint its
 * header button: RUNNING -> (true, false), QUEUED -> (false, true),
 * anything else (including no status) -> (false, false).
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
}
