package vn.antcontainer.automate

import kotlin.math.roundToInt

/**
 * Pure routing/gating decisions for the Studio's Run flow, split by host:
 * the legacy full-screen Studio activity (removed 2026-12-05 — the Studio
 * now exists only in-window) versus the EMBEDDED (in-window)
 * Studio hosted inside one machine's Virtual Display window. Deliberately
 * free of Android dependencies so the rules are JVM-unit-testable;
 * [AutoMateStudioContent] drives its Run behaviour from these functions.
 *
 * Embedded runs deliberately do NOT use [AutoMateMultiRunner]: Joshua's
 * model is that tapping a macro's green ▶ in the machine's Studio brings
 * up that macro's OWN native floating control — the vendored
 * ExecutionOverlayService overlay (floating button → Run Macro
 * Variables/Configuration panel → pause/resume/stop while running) —
 * exactly like the standalone AutoMate app. Since the control is hosted
 * INSIDE the machine's own VD window (see [HostMode.IN_WINDOW]), an
 * embedded start needs no draw-overlays permission at all. The legacy
 * engine is a single global instance whose capture/gesture layers
 * resolve [VirtualDisplayTargetManager.effectiveRegionId]; the run is
 * bound to its machine by the target manager's EXECUTION LEASE, which
 * the host installs from the service's host-region report for the
 * control's whole lifetime — NOT by the Studio pin: a successful start
 * hides the Studio, and hiding clears the pin, which used to leave the
 * run with no target at all (taps fell back to the host display, scans
 * captured nothing). The control's HOST is likewise bound explicitly
 * to the starting region at start time, so it stays in that machine's
 * window even if the Studio pin later moves.
 */
object AutoMateEmbeddedRunPolicy {

    /** Which execution path a Studio Run request takes. */
    enum class RunPath {
        /** Embedded (in-window) Studio: the macro's native floating control via ExecutionOverlayService. */
        EMBEDDED_LEGACY_SERVICE,

        /** Activity Studio: the existing launch flow (overlay service / media projection / accessibility). */
        ACTIVITY_FLOW
    }

    fun runPath(embedded: Boolean): RunPath =
        if (embedded) RunPath.EMBEDDED_LEGACY_SERVICE else RunPath.ACTIVITY_FLOW

    /** Where the execution floating control is hosted for a Studio run. */
    enum class HostMode {
        /** Inside the run region's own Virtual Display window, at the VD-proportional scale. */
        IN_WINDOW,

        /** The system overlay (TYPE_APPLICATION_OVERLAY), as the standalone app does. */
        SYSTEM_OVERLAY
    }

    fun hostMode(embedded: Boolean): HostMode =
        if (embedded) HostMode.IN_WINDOW else HostMode.SYSTEM_OVERLAY

    /**
     * Gate outcome for an embedded start. Conditions are evaluated in
     * declaration order: the FIRST failing gate wins, so the user sees
     * the most fundamental problem first (a busy engine before liveness
     * before the Web Control interlock). There is deliberately no
     * permission gate: the control is hosted in-app, inside the
     * machine's window, which needs no system permission.
     */
    enum class StartGate {
        /** All gates pass — start the execution overlay service. */
        START,

        /** The single legacy engine is already executing a macro; a second start would re-target its overlay. */
        LEGACY_ALREADY_EXECUTING,

        /** The pinned machine's Virtual Display session is gone. */
        VD_NOT_LIVE,

        /** A Web Control customer is actually connected to the pinned region. */
        VIEWER_ACTIVE
    }

    fun startGate(
        legacyAlreadyExecuting: Boolean,
        hasLiveVdTarget: Boolean,
        viewerActive: Boolean
    ): StartGate = when {
        legacyAlreadyExecuting -> StartGate.LEGACY_ALREADY_EXECUTING
        !hasLiveVdTarget -> StartGate.VD_NOT_LIVE
        viewerActive -> StartGate.VIEWER_ACTIVE
        else -> StartGate.START
    }

    /** How dialogs are rendered for a Studio session. */
    enum class DialogMode {
        /**
         * Real platform windows (material3 AlertDialog / compose Dialog).
         * Only safe when the composition's host context can create
         * TYPE_APPLICATION windows — i.e. a real Activity.
         */
        PLATFORM,

        /**
         * In-composition overlays (scrim + centered Surface inside the
         * host's own view hierarchy). Required when the Studio is
         * embedded in a VD window: that window's context is a
         * WindowContext of TYPE_APPLICATION_OVERLAY (2038), and a
         * platform Dialog shown from it defaults to TYPE_APPLICATION
         * (2) — Android 13's WindowManagerImpl rejects the mismatch
         * with "Window type mismatch" and kills the process
         * (field crash 2026-12-04, right after a recorder save opened
         * the Builder). In-composition dialogs also stay visually
         * INSIDE the machine's window instead of escaping onto the
         * host display as separate overlay windows.
         */
        IN_COMPOSITION
    }

    fun dialogMode(embedded: Boolean): DialogMode =
        if (embedded) DialogMode.IN_COMPOSITION else DialogMode.PLATFORM

    /** Where a Builder open from the Studio goes. */
    enum class BuilderOpenRoute {
        /** The Studio's own in-window Builder destination (StudioRoute.Builder). */
        IN_WINDOW_NAVIGATION,

        /** FloatingOverlayService.startBuilder — a system overlay on the host display. */
        FLOATING_OVERLAY_SERVICE
    }

    /**
     * Every Builder open (new macro, edit, single-action test) from an
     * EMBEDDED Studio must stay inside that machine's VD window via
     * its own navigation; the floating overlay builder would cover the
     * HOST display (field report 2026-12-04: "không nằm trong máy
     * ảo"). The standalone activity Studio keeps the floating builder,
     * whose live-screen test flow needs the system overlay.
     */
    fun builderOpenRoute(embedded: Boolean): BuilderOpenRoute =
        if (embedded) BuilderOpenRoute.IN_WINDOW_NAVIGATION
        else BuilderOpenRoute.FLOATING_OVERLAY_SERVICE

    /** How the recorder mode chooser (tọa độ / hình ảnh) is presented. */
    enum class RecordChooserPresentation {
        /**
         * An inline expanding section inside the Studio's own layout
         * (under the "⏺ Ghi thao tác" row in the top bar). Required
         * when embedded: the chooser used to be a HostedAlertDialog
         * emitted at the content root BEFORE the Scaffold, and an
         * in-composition dialog emitted there is drawn — and
         * hit-tested — UNDER the opaque Scaffold that follows it in
         * composition order, so in the embedded hosts it was invisible
         * and unclickable (field failure 2026-12-04: after the
         * 3c4c884 build the recorder could not be started at all —
         * "không bấm vào chế độ hình ảnh được" — and no recorder line
         * ever reached the log). Inline content inside the Scaffold
         * has no z-order ambiguity in either embedded host (windowed
         * or fullscreen, same composition).
         */
        INLINE_SECTION,

        /**
         * The platform (material3) alert dialog. Only for the
         * standalone Activity Studio, whose pinned sessions can also
         * show the chooser; a real Activity window draws dialogs
         * above the content as their own windows, so ordering inside
         * the composition does not matter there.
         */
        PLATFORM_DIALOG
    }

    fun recordChooserPresentation(embedded: Boolean): RecordChooserPresentation =
        if (embedded) RecordChooserPresentation.INLINE_SECTION
        else RecordChooserPresentation.PLATFORM_DIALOG

    /** Which ExecutionOverlayService start entry an embedded start uses. */
    enum class ServiceEntry {
        /** ExecutionOverlayService.startInWindow — a plain macro run. */
        PLAIN,

        /** ExecutionOverlayService.startForGroupInWindow — group overrides (threshold / source size / extra delay) present. */
        GROUP
    }

    fun serviceEntry(
        groupThreshold: Float?,
        sourceWidth: Int?,
        extraPostDelay: Long
    ): ServiceEntry =
        if (groupThreshold != null || sourceWidth != null || extraPostDelay > 0L) {
            ServiceEntry.GROUP
        } else {
            ServiceEntry.PLAIN
        }

    /** Where a Builder "Pick Region" request from a Studio session goes. */
    enum class RegionPickerRoute {
        /**
         * An in-composition picker over the pinned machine's captured
         * VD frame, rendered inside the Studio window itself. Required
         * when embedded: the Studio-hosted Builder
         * (FullScreenBuilderScreen) historically passed an EMPTY
         * onPickRegion lambda ("requires overlay — delegate to
         * service") that never delegated anywhere, so every Pick
         * Region tap in the Studio Builder — condition editors and
         * action editors alike — silently did nothing (field report
         * 2026-12-04, build 3305754: tap leaves no trace in the log).
         * The working picker lives only in the FloatingOverlayService
         * builder over a MediaProjection screenshot, and the embedded
         * Studio must never start that service: it would draw on the
         * HOST display (the ad00796 rule). Picking over the region's
         * own captured VD frame inside the window is the embedded
         * equivalent — same static-screenshot drag-select semantics.
         */
        IN_WINDOW,

        /**
         * No picker is provided to the Studio Builder: the session
         * keeps its existing behaviour (the no-op in
         * FullScreenBuilderScreen; the floating overlay builder owns
         * the working region picker). Used by the standalone Activity
         * Studio, whose behaviour this fix deliberately does not
         * change.
         */
        HOST_EXISTING
    }

    fun regionPickerRoute(embedded: Boolean): RegionPickerRoute =
        if (embedded) RegionPickerRoute.IN_WINDOW else RegionPickerRoute.HOST_EXISTING

    /** Which execution path a Builder "Quick Test" (⚡ / Play All) takes. */
    enum class QuickTestRoute {
        /**
         * Through ExecutionOverlayService as a quick-test session
         * hosted inside the pinned machine's VD window: the Studio
         * hides, the macro's native floating control appears, the
         * staged editor buffer executes immediately, and when the run
         * ends the control dismisses itself and the Studio reappears
         * on the Builder. Required when embedded: the historical
         * Quick Test executed the buffer directly on the shared
         * engine from inside the Builder's ViewModel — no Studio
         * hide, no target lease, no floating control — so inside a
         * machine the test ran invisibly behind the still-open
         * Studio and the screen never switched to the floating
         * button (field report 2026-12-04, build 2c315c4: a lone
         * detect line, no execution start, Studio still shown).
         */
        IN_WINDOW_SERVICE,

        /**
         * The Builder's historical direct engine call
         * (MacroTestingDelegate.playAllActions): the standalone
         * Activity Studio and the floating overlay builder, whose
         * hosts either own the real screen or collapse themselves
         * while the test runs. Unchanged.
         */
        DIRECT_ENGINE
    }

    fun quickTestRoute(embedded: Boolean): QuickTestRoute =
        if (embedded) QuickTestRoute.IN_WINDOW_SERVICE else QuickTestRoute.DIRECT_ENGINE

    /** A rectangle in VD frame coordinates, Android-free for JVM tests. */
    data class FrameRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * Maps a rect picked over a captured frame bitmap into VD frame
     * coordinates. The picker UI (CaptureOverlayView /
     * CropOverlayView.getCropRect) already returns the selection in
     * BITMAP pixels, undoing whatever display scaling the Studio
     * window applied; the VD capture produces bitmaps at exactly the
     * session's frame size, so the map is normally the identity. It
     * still scales by frame/bitmap per axis (and clamps into the
     * frame) so the saved search region is in frame coordinates
     * (720×1600 space) even if a capture ever arrives at a different
     * size. Returns null for degenerate input: non-positive bitmap or
     * frame dimensions, or a selection that collapses to zero area
     * after mapping/clamping.
     */
    fun mapPickedRectToFrame(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        bitmapWidth: Int,
        bitmapHeight: Int,
        frameWidth: Int,
        frameHeight: Int
    ): FrameRect? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || frameWidth <= 0 || frameHeight <= 0) {
            return null
        }
        val scaleX = frameWidth.toDouble() / bitmapWidth
        val scaleY = frameHeight.toDouble() / bitmapHeight
        val mappedLeft = (left * scaleX).roundToInt().coerceIn(0, frameWidth)
        val mappedTop = (top * scaleY).roundToInt().coerceIn(0, frameHeight)
        val mappedRight = (right * scaleX).roundToInt().coerceIn(0, frameWidth)
        val mappedBottom = (bottom * scaleY).roundToInt().coerceIn(0, frameHeight)
        if (mappedRight - mappedLeft <= 0 || mappedBottom - mappedTop <= 0) {
            return null
        }
        return FrameRect(mappedLeft, mappedTop, mappedRight, mappedBottom)
    }
}
