package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The floating 🤖 button inside a machine's VD window mirrors the
 * region's runner state through its ring color: green while running,
 * amber while queued or paused, grey otherwise (including terminal
 * states and no status at all).
 */
class AutoMateStudioButtonTest {

    private fun status(state: AutoMateInstanceRegistry.State) =
        AutoMateInstanceRegistry.Status(regionId = 5, macroId = "m1", state = state)

    @Test
    fun ring_runningIsGreen() {
        assertEquals(
            AutoMateStudioButton.Ring.RUNNING,
            AutoMateStudioButton.ringStateFor(status(AutoMateInstanceRegistry.State.RUNNING))
        )
    }

    @Test
    fun ring_queuedAndPausedAreAmber() {
        assertEquals(
            AutoMateStudioButton.Ring.QUEUED,
            AutoMateStudioButton.ringStateFor(status(AutoMateInstanceRegistry.State.QUEUED))
        )
        assertEquals(
            AutoMateStudioButton.Ring.PAUSED,
            AutoMateStudioButton.ringStateFor(status(AutoMateInstanceRegistry.State.PAUSED))
        )
    }

    @Test
    fun ring_terminalStatesAndNullAreIdle() {
        for (state in listOf(
            AutoMateInstanceRegistry.State.COMPLETED,
            AutoMateInstanceRegistry.State.FAILED,
            AutoMateInstanceRegistry.State.STOPPED,
            AutoMateInstanceRegistry.State.SKIPPED
        )) {
            assertEquals(
                AutoMateStudioButton.Ring.IDLE,
                AutoMateStudioButton.ringStateFor(status(state))
            )
        }
        assertEquals(AutoMateStudioButton.Ring.IDLE, AutoMateStudioButton.ringStateFor(null))
    }
}
