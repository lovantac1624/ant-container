package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.BuilderOpenRoute
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.DialogMode
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.HostMode
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.RunPath
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.ServiceEntry
import vn.antcontainer.automate.AutoMateEmbeddedRunPolicy.StartGate

/**
 * The embedded (in-window) Studio's Run routing: embedded runs go through
 * the macro's native ExecutionOverlayService floating control, hosted
 * inside the machine's own VD window (so no overlay permission is
 * involved); activity runs keep the existing flow and the system
 * overlay. The embedded start gates fire in a fixed precedence so the
 * user sees the most fundamental blocker first.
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
    fun `embedded runs host the control inside the machine window`() {
        assertEquals(HostMode.IN_WINDOW, AutoMateEmbeddedRunPolicy.hostMode(embedded = true))
    }

    @Test
    fun `activity runs keep the system overlay host`() {
        assertEquals(HostMode.SYSTEM_OVERLAY, AutoMateEmbeddedRunPolicy.hostMode(embedded = false))
    }

    @Test
    fun `all gates passing starts`() {
        assertEquals(
            StartGate.START,
            AutoMateEmbeddedRunPolicy.startGate(
                legacyAlreadyExecuting = false,
                hasLiveVdTarget = true,
                viewerActive = false
            )
        )
    }

    @Test
    fun `legacy engine already executing blocks first`() {
        // Even with every other gate also failing, the busy engine wins:
        // a second start would re-target the single engine's control.
        // (There is no permission gate at all — the control is hosted
        // in-app, inside the machine's window.)
        assertEquals(
            StartGate.LEGACY_ALREADY_EXECUTING,
            AutoMateEmbeddedRunPolicy.startGate(
                legacyAlreadyExecuting = true,
                hasLiveVdTarget = false,
                viewerActive = true
            )
        )
    }

    @Test
    fun `closed virtual display blocks before the interlock`() {
        assertEquals(
            StartGate.VD_NOT_LIVE,
            AutoMateEmbeddedRunPolicy.startGate(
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

    // Dialog rendering: the embedded Studio's host context is a
    // WindowContext (TYPE_APPLICATION_OVERLAY, 2038) — a platform
    // Dialog defaults to TYPE_APPLICATION (2) and Android 13 kills
    // the process on the mismatch, so embedded dialogs must render
    // in-composition; the activity Studio keeps platform dialogs.
    @Test
    fun `embedded studio renders dialogs in composition`() {
        assertEquals(DialogMode.IN_COMPOSITION, AutoMateEmbeddedRunPolicy.dialogMode(embedded = true))
    }

    @Test
    fun `activity studio keeps platform dialogs`() {
        assertEquals(DialogMode.PLATFORM, AutoMateEmbeddedRunPolicy.dialogMode(embedded = false))
    }

    // Builder opens: from the embedded Studio every Builder open must
    // stay inside the machine's VD window (its own navigation); the
    // floating overlay builder covers the HOST display. The activity
    // Studio keeps the floating builder.
    @Test
    fun `embedded studio opens the builder inside the window`() {
        assertEquals(
            BuilderOpenRoute.IN_WINDOW_NAVIGATION,
            AutoMateEmbeddedRunPolicy.builderOpenRoute(embedded = true)
        )
    }

    @Test
    fun `activity studio keeps the floating overlay builder`() {
        assertEquals(
            BuilderOpenRoute.FLOATING_OVERLAY_SERVICE,
            AutoMateEmbeddedRunPolicy.builderOpenRoute(embedded = false)
        )
    }

    // Recorder mode chooser: embedded sessions must present it as an
    // inline section inside the Studio layout — the dialog form is
    // emitted at the content root before the Scaffold, and an
    // in-composition dialog there renders UNDER the opaque Scaffold,
    // invisible and unclickable in both embedded hosts (field failure
    // 2026-12-04: recorder unstartable after the image-mode build).
    // The activity Studio's platform dialog is its own window and is
    // unaffected by composition order.
    @Test
    fun `embedded studio presents the recorder chooser inline`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.RecordChooserPresentation.INLINE_SECTION,
            AutoMateEmbeddedRunPolicy.recordChooserPresentation(embedded = true)
        )
    }

    @Test
    fun `activity studio keeps the platform recorder chooser dialog`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.RecordChooserPresentation.PLATFORM_DIALOG,
            AutoMateEmbeddedRunPolicy.recordChooserPresentation(embedded = false)
        )
    }
}
