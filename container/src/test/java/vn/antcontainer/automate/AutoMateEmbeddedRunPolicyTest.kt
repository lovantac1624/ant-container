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

    // Region picker routing: the Studio-hosted Builder's Pick Region
    // used to land on an empty stub in BOTH Studio hosts — the working
    // picker lives only in the floating overlay builder, which the
    // embedded Studio must never start (host-display escape). Embedded
    // sessions therefore get an in-window picker over the pinned
    // region's captured VD frame; the activity Studio keeps its
    // existing behaviour (no hook provided to the Builder).
    @Test
    fun `embedded studio picks regions inside the window`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.RegionPickerRoute.IN_WINDOW,
            AutoMateEmbeddedRunPolicy.regionPickerRoute(embedded = true)
        )
    }

    @Test
    fun `activity studio keeps its existing region picker behaviour`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.RegionPickerRoute.HOST_EXISTING,
            AutoMateEmbeddedRunPolicy.regionPickerRoute(embedded = false)
        )
    }

    // Picked-rect mapping: the picker returns bitmap pixels; the saved
    // search region must be in VD frame coordinates regardless of the
    // Studio window's display scale or the capture's pixel size.
    @Test
    fun `picked rect at native frame size maps identically`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.FrameRect(100, 200, 460, 900),
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 100, top = 200, right = 460, bottom = 900,
                bitmapWidth = 720, bitmapHeight = 1600,
                frameWidth = 720, frameHeight = 1600
            )
        )
    }

    @Test
    fun `picked rect over a double-size capture scales down to frame coordinates`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.FrameRect(100, 200, 460, 900),
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 200, top = 400, right = 920, bottom = 1800,
                bitmapWidth = 1440, bitmapHeight = 3200,
                frameWidth = 720, frameHeight = 1600
            )
        )
    }

    @Test
    fun `picked rect over a half-size capture scales up to frame coordinates`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.FrameRect(100, 200, 460, 900),
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 50, top = 100, right = 230, bottom = 450,
                bitmapWidth = 360, bitmapHeight = 800,
                frameWidth = 720, frameHeight = 1600
            )
        )
    }

    @Test
    fun `picked rect is clamped into the frame`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.FrameRect(0, 0, 720, 1600),
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = -40, top = -10, right = 900, bottom = 2000,
                bitmapWidth = 720, bitmapHeight = 1600,
                frameWidth = 720, frameHeight = 1600
            )
        )
    }

    @Test
    fun `degenerate picked rect is rejected`() {
        assertEquals(
            null,
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 300, top = 300, right = 300, bottom = 600,
                bitmapWidth = 720, bitmapHeight = 1600,
                frameWidth = 720, frameHeight = 1600
            )
        )
    }

    @Test
    fun `embedded studio routes quick test through the in-window service`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.QuickTestRoute.IN_WINDOW_SERVICE,
            AutoMateEmbeddedRunPolicy.quickTestRoute(embedded = true)
        )
    }

    @Test
    fun `activity studio keeps the direct engine quick test`() {
        assertEquals(
            AutoMateEmbeddedRunPolicy.QuickTestRoute.DIRECT_ENGINE,
            AutoMateEmbeddedRunPolicy.quickTestRoute(embedded = false)
        )
    }

    @Test
    fun `picked rect with degenerate dimensions is rejected`() {
        assertEquals(
            null,
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 0, top = 0, right = 100, bottom = 100,
                bitmapWidth = 0, bitmapHeight = 1600,
                frameWidth = 720, frameHeight = 1600
            )
        )
        assertEquals(
            null,
            AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                left = 0, top = 0, right = 100, bottom = 100,
                bitmapWidth = 720, bitmapHeight = 1600,
                frameWidth = 720, frameHeight = 0
            )
        )
    }
}
