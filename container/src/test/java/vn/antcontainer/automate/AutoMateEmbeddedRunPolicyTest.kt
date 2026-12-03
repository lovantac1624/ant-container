package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.RunPath
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.ServiceEntry
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.StartGate

/**
 * The embedded (in-window) Studio's Run routing: embedded runs go through
 * the macro's native ExecutionOverlayService floating control; activity
 * runs keep the existing flow. The embedded start gates fire in a fixed
 * precedence so the user sees the most fundamental blocker first.
 */
class AutoMateEmbeddedRunPolicyTest {

    @Test
    fun `embedded studio routes runs to the legacy overlay service`() {
        assertEquals(RunPath.EMBEDDED_LEGACY_SERVICE, AutoMateEmbeddedRunPolicy.runPath(embedded = true))
    }

    @Test
    fun `activity studio keeps the existing run flow`() {
        assertEquals(RunPath.ACTIVITY_FLOW, AutoMateEmbeddedRunPolicy.runPath(embedded = false))
    }

    @Test
    fun `all gates passing starts`() {
        assertEquals(
            StartGate.START,
            AutoMateEmbeddedRunPolicy.startGate(
                canDrawOverlays = true,
                legacyAlreadyExecuting = false,
                hasLiveVdTarget = true,
                viewerActive = false
            )
        )
    }

    @Test
    fun `missing overlay permission blocks first`() {
        // Even with every other gate also failing, permission wins: the
        // floating control cannot appear at all without it.
        assertEquals(
            StartGate.NEEDS_OVERLAY_PERMISSION,
            AutoMateEmbeddedRunPolicy.startGate(
                canDrawOverlays = false,
                legacyAlreadyExecuting = true,
                hasLiveVdTarget = false,
                viewerActive = true
            )
        )
    }

    @Test
    fun `legacy engine already executing blocks a second embedded start`() {
        assertEquals(
            StartGate.LEGACY_ALREADY_EXECUTING,
            AutoMateEmbeddedRunPolicy.startGate(
                canDrawOverlays = true,
                legacyAlreadyExecuting = true,
                hasLiveVdTarget = true,
                viewerActive = false
            )
        )
    }

    @Test
    fun `closed virtual display blocks before the interlock`() {
        assertEquals(
            StartGate.VD_NOT_LIVE,
            AutoMateEmbeddedRunPolicy.startGate(
                canDrawOverlays = true,
                legacyAlreadyExecuting = false,
                hasLiveVdTarget = false,
                viewerActive = true
            )
        )
    }

    @Test
    fun `active web control viewer blocks the start`() {
        assertEquals(
            StartGate.VIEWER_ACTIVE,
            AutoMateEmbeddedRunPolicy.startGate(
                canDrawOverlays = true,
                legacyAlreadyExecuting = false,
                hasLiveVdTarget = true,
                viewerActive = true
            )
        )
    }

    @Test
    fun `plain macro run uses the plain service entry`() {
        assertEquals(
            ServiceEntry.PLAIN,
            AutoMateEmbeddedRunPolicy.serviceEntry(
                groupThreshold = null,
                sourceWidth = null,
                extraPostDelay = 0L
            )
        )
    }

    @Test
    fun `group threshold uses the group service entry`() {
        assertEquals(
            ServiceEntry.GROUP,
            AutoMateEmbeddedRunPolicy.serviceEntry(
                groupThreshold = 0.85f,
                sourceWidth = null,
                extraPostDelay = 0L
            )
        )
    }

    @Test
    fun `group source size uses the group service entry`() {
        assertEquals(
            ServiceEntry.GROUP,
            AutoMateEmbeddedRunPolicy.serviceEntry(
                groupThreshold = null,
                sourceWidth = 1080,
                extraPostDelay = 0L
            )
        )
    }

    @Test
    fun `group extra delay uses the group service entry`() {
        assertEquals(
            ServiceEntry.GROUP,
            AutoMateEmbeddedRunPolicy.serviceEntry(
                groupThreshold = null,
                sourceWidth = null,
                extraPostDelay = 250L
            )
        )
    }
}
