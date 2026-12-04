package vn.antcontainer.automate

import android.content.Context
import android.widget.FrameLayout
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.OverlayDisplayContext
import vn.antcontainer.WebControlLiveGate

/**
 * Per-window AutoMate controller: the AutoMate analogue of
 * VirtualDisplayXepGachController. One instance is created per Virtual
 * Display window (windowed overlay and fullscreen activity) and bound to
 * that window's own regionId — but unlike Xep Gach it owns NO engine:
 * [AutoMateMultiRunner] owns the per-region instances. This controller
 * is a thin UI adapter: it observes the runner's statuses for its region
 * (to tint the header button), hosts the in-window full Studio
 * ([AutoMateStudioWindow]) inside the window's overlay container, and
 * owns the Studio pin while the in-window Studio is open. The Studio is
 * opened from the window header 🤖 (windowed) or the fullscreen floating
 * menu's AutoMate entry — there is deliberately NO floating button
 * inside the VD area: touches there belong to the guest.
 *
 * Pin ownership: opening the in-window Studio installs this region as
 * the Studio pin (so capture/template/builder inside the Studio resolve
 * THIS machine's VD frame only); closing it clears the pin only if this
 * controller installed it and it still points at this region — the pin
 * is a single process-wide slot shared with the pinned activity Studio
 * (see afce6e2), so a second Studio opening moves the pin.
 *
 * The controller also feeds [AutoMateOverlayHostRegistry] with its
 * window's overlay container, so a run started from the embedded Studio
 * can host the macro's floating control inside THIS window (the control
 * follows the region across window close / recreate through the
 * registry, independently of this controller's lifetime). While that
 * control shows its variable panel, the controller forwards the
 * registry's focus need to the hosting window ([PanelFocusListener]),
 * which lends the window focus so the panel's text fields can open
 * the soft keyboard. It also forwards the control's PRESENCE to the
 * Studio window, which keeps its lifecycle owners (the window's
 * composition frame clock) running while a control is hosted — see
 * AutoMateStudioWindow's frame-clock note.
 *
 * Lifecycle note: [destroy] cancels ONLY the status observation and
 * removes the Studio view. It must never stop the runner — a
 * windowed view is destroyed during fullscreen transitions while its
 * macro should keep running; the runner's session watchdog stops the
 * instance when the VD session truly dies.
 */
class VirtualDisplayAutoMateController @JvmOverloads constructor(
    private val context: Context,
    private val regionId: Int,
    private val stateListener: StateListener?,
    private val panelFocusListener: PanelFocusListener? = null
) {

    fun interface StateListener {
        fun onStateChanged(running: Boolean, queued: Boolean)
    }

    /**
     * Receives the hosted execution overlay's focus need for this
     * window: true while a run's variable panel is presented inside
     * this window (its text fields need a focusable window so the soft
     * keyboard can open), false when the panel goes away. Only the
     * windowed host passes one — the fullscreen activity's window is
     * focusable already and needs no loan.
     */
    fun interface PanelFocusListener {
        fun onPanelFocusNeeded(needed: Boolean)
    }

    companion object {
        /**
         * Pure mapping from a region's runner status to the header-button
         * UI pair (running, queued). Kept static and Android-free so the
         * mapping is JVM-unit-testable. PAUSED maps to (false, true): the
         * amber "active but not running" tint, same as QUEUED — and it
         * keeps [isActive] true so a paused instance stays stoppable.
         */
        fun uiStateFor(status: AutoMateInstanceRegistry.Status?): Pair<Boolean, Boolean> =
            Pair(
                status?.state == AutoMateInstanceRegistry.State.RUNNING,
                status?.state == AutoMateInstanceRegistry.State.QUEUED ||
                    status?.state == AutoMateInstanceRegistry.State.PAUSED
            )

        /**
         * Pure pin-close rule: an in-window Studio clears the shared
         * Studio pin on close ONLY when the pin still points at its own
         * region (i.e. nobody else — another window's Studio or the
         * pinned activity Studio — has taken the pin over meanwhile).
         */
        fun shouldClearPinOnClose(currentPin: Int?, regionId: Int): Boolean =
            currentPin == regionId
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * This window's touch recorder: observes (never alters) the
     * window's texture touches while armed and turns them into a new
     * macro. Registered in [AutoMateRecorderHub] so the embedded
     * Studio's "Ghi thao tác" entry can start it for this region; its
     * floating control lives in the same overlay container as the
     * Studio (see [setPanelContainer]). On a successful save it brings
     * this window's Studio back so the Studio can open the new macro
     * in the Builder.
     */
    val recorder = AutoMateRecorderController(context, regionId) {
        showStudioWindow()
    }

    @Volatile
    private var lastNotified: Pair<Boolean, Boolean>? = null

    /** True while THIS controller holds the shared Studio pin. */
    @Volatile
    private var pinHeldByMe = false

    /** The full Studio hosted as a floating window inside this VD window. */
    private val studioWindow = AutoMateStudioWindow(regionId) {
        hideStudioWindow()
    }

    /** The overlay container this window last handed over (for registry bookkeeping). */
    private var panelContainer: FrameLayout? = null

    /**
     * Stable registry subscription forwarding the hosted overlay's
     * focus need to this window's [PanelFocusListener]. Registered
     * alongside the overlay container in [setPanelContainer] (the
     * registry replays the current need on registration, so a window
     * recreated while a variable panel is open grants focus at once)
     * and removed in [destroy].
     */
    private val focusNeededListener: (Boolean) -> Unit = { needed ->
        panelFocusListener?.onPanelFocusNeeded(needed)
    }

    /**
     * Stable registry subscription forwarding hosted-control presence
     * (a run's floating control living in this window) to the Studio
     * window, which keeps its lifecycle owners — the window's
     * composition frame clock — running while a control is present
     * (see AutoMateStudioWindow's frame-clock note). Registered
     * alongside the overlay container in [setPanelContainer] (the
     * registry replays the current presence on registration) and
     * removed in [destroy]. Unlike the focus subscription this one is
     * unconditional: the frame-clock coupling applies to both hosts,
     * not just the windowed one that needs the focus loan.
     */
    private val controlPresentListener: (Boolean) -> Unit = { present ->
        studioWindow.setHostedControlPresent(present)
        // Quick Test restore: only a true→false TRANSITION counts —
        // the registry replays the current value on subscription, and
        // a replayed "absent" (window created while no control is
        // hosted) must not consume a restore mark before the
        // quick-test control has even attached.
        val wasPresent = lastControlPresent
        lastControlPresent = present
        if (wasPresent == true && !present) {
            restoreStudioAfterQuickTest()
        }
    }

    /** Last hosted-control presence this controller observed (null until the first replay). */
    @Volatile
    private var lastControlPresent: Boolean? = null

    /**
     * Hands the screen back to the Studio after a Builder Quick Test
     * session ends: the session's execution control has detached (its
     * service stops itself when the test run terminates), and if this
     * region's Studio started that session it is owed a restore (see
     * [AutoMateQuickTestHub]). The Studio window kept its views
     * attached while hidden, so re-showing lands exactly where the
     * user left it — the Builder, mid-edit. List runs leave no mark
     * and are never auto-restored.
     */
    private fun restoreStudioAfterQuickTest() {
        if (!AutoMateQuickTestHub.consumeRestore(regionId)) return
        if (studioWindow.isShowing()) {
            LaunchDiagnostics.record(
                "AutoMateVD quick test Studio restore skipped: region=$regionId " +
                    "reason=already-showing"
            )
            return
        }
        LaunchDiagnostics.record(
            "AutoMateVD quick test Studio restored: region=$regionId"
        )
        showStudioWindow()
    }

    init {
        AutoMateRecorderHub.register(regionId, recorder)
        // Notify the initial state right away, then follow status changes.
        notifyIfChanged(uiStateFor(AutoMateMultiRunner.statuses.value[regionId]))
        scope.launch {
            AutoMateMultiRunner.statuses.collect { statuses ->
                notifyIfChanged(uiStateFor(statuses[regionId]))
            }
        }
    }

    private fun notifyIfChanged(state: Pair<Boolean, Boolean>) {
        if (state == lastNotified) return
        lastNotified = state
        stateListener?.onStateChanged(state.first, state.second)
    }

    /** True while this region has a RUNNING or QUEUED (or PAUSED) AutoMate instance. */
    fun isActive(): Boolean {
        val (running, queued) = uiStateFor(AutoMateMultiRunner.statuses.value[regionId])
        return running || queued
    }

    fun toggle() {
        if (isActive()) {
            LaunchDiagnostics.record("AutoMateVD stop: region=$regionId")
            AutoMateMultiRunner.stop(regionId)
            return
        }
        if (AutoMateRegionAssignments.shared(context).assignedMacroId(regionId) == null) {
            showToast("Máy $regionId chưa gán macro — mở AutoMate Studio để gán")
            return
        }
        if (WebControlLiveGate.isRegionViewerActive(regionId)) {
            showToast("Máy $regionId đang có khách Web Control")
            return
        }
        LaunchDiagnostics.record("AutoMateVD start: region=$regionId")
        val started = AutoMateMultiRunner.start(regionId)
        if (!started && !isActive()) {
            showToast("Không khởi động được AutoMate cho máy $regionId")
        }
    }

    /**
     * Opens the AutoMate Studio ACTIVITY pinned to this window's region
     * (long-press on the header button): the fallback full-screen path,
     * kept alongside the in-window Studio.
     */
    fun openStudio() {
        LaunchDiagnostics.record("AutoMateVD openStudio pinned: region=$regionId")
        AutoMateStudioActivity.startForRegion(context, regionId)
    }

    /** The hosting window hands over the overlay container the Studio lives in. */
    fun setPanelContainer(container: FrameLayout?) {
        if (panelContainer !== container) {
            panelContainer?.let {
                AutoMateOverlayHostRegistry.unregister(regionId, it)
                AutoMateOverlayHostRegistry.removeFocusNeededListener(regionId, focusNeededListener)
                AutoMateOverlayHostRegistry.removeControlPresentListener(regionId, controlPresentListener)
            }
            panelContainer = container
            container?.let {
                AutoMateOverlayHostRegistry.register(regionId, it)
                if (panelFocusListener != null) {
                    AutoMateOverlayHostRegistry.addFocusNeededListener(regionId, focusNeededListener)
                }
                AutoMateOverlayHostRegistry.addControlPresentListener(regionId, controlPresentListener)
            }
        }
        studioWindow.setContainer(container)
        recorder.setContainer(container)
    }

    /**
     * Observe-only recorder feed, forwarded by the hosting window's
     * texture-touch hook with the touch position normalized to the
     * texture area and the VD frame size for conversion into action
     * coordinates. Recording or not, this never affects the touch.
     */
    fun onTextureTouchObserved(
        actionMasked: Int,
        pointerIndex: Int,
        normX: Float,
        normY: Float,
        eventTimeMs: Long,
        frameWidth: Int,
        frameHeight: Int
    ) {
        recorder.onTextureTouchObserved(
            actionMasked, pointerIndex, normX, normY, eventTimeMs, frameWidth, frameHeight
        )
    }

    /** 🤖 tap (window header button or fullscreen floating-menu entry): opens/closes the in-window Studio. */
    fun toggleStudioWindow() {
        if (studioWindow.isShowing()) {
            hideStudioWindow()
        } else {
            showStudioWindow()
        }
    }

    fun isStudioShowing(): Boolean = studioWindow.isShowing()

    fun showStudioWindow() {
        // Taking the screen back — by hand (🤖 / recorder return) or
        // via the Quick Test restore, which consumes its mark BEFORE
        // calling this — retires any pending Quick Test restore for
        // this region: the Studio is open, so a later control detach
        // must not "restore" it again (see AutoMateQuickTestHub).
        AutoMateQuickTestHub.clear(regionId)
        // Install this region as the Studio pin FIRST so every Studio
        // layer (capture, templates, builder, run) resolves this
        // machine's VD frame only, even if the global selection moves.
        VirtualDisplayTargetManager.setStudioPin(regionId)
        pinHeldByMe = true
        // The window itself records "AutoMateVD studio window shown"
        // once it is actually attached and visible.
        studioWindow.show()
    }

    fun hideStudioWindow() {
        studioWindow.hide()
        if (pinHeldByMe &&
            shouldClearPinOnClose(VirtualDisplayTargetManager.studioPinnedRegionId(), regionId)
        ) {
            VirtualDisplayTargetManager.setStudioPin(null)
        }
        pinHeldByMe = false
        LaunchDiagnostics.record("AutoMateVD studio window hidden: region=$regionId")
    }

    /**
     * Cancels the status observation and removes the Studio view ONLY.
     * Deliberately does not stop the runner instance for this region
     * (see class doc).
     */
    fun destroy() {
        AutoMateRecorderHub.unregister(regionId, recorder)
        recorder.destroy()
        hideStudioWindow()
        studioWindow.destroy()
        AutoMateOverlayHostRegistry.removeFocusNeededListener(regionId, focusNeededListener)
        AutoMateOverlayHostRegistry.removeControlPresentListener(regionId, controlPresentListener)
        // Instance-checked: a successor window for this region may
        // already have registered its own container — never remove that.
        panelContainer?.let { AutoMateOverlayHostRegistry.unregister(regionId, it) }
        panelContainer = null
        scope.cancel()
    }

    private fun showToast(message: String) {
        try {
            OverlayDisplayContext.showToast(context, message, Toast.LENGTH_SHORT)
        } catch (t: Throwable) {
            LaunchDiagnostics.record(
                "AutoMateVD toast failed: region=$regionId; ${t.javaClass.simpleName}"
            )
        }
    }
}
