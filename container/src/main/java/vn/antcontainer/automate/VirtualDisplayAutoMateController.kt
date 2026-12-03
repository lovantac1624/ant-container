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
 * [AutoMateMultiRunner] owns the per-region instances. This controller is
 * a thin UI adapter: it observes the runner's statuses for its region
 * (to tint the header button), hosts the in-window macro panel
 * ([AutoMateMacroPanel] — tap a macro to run it on this machine, no
 * assignment step), and forwards run/stop requests to the runner.
 *
 * Lifecycle note: [destroy] cancels ONLY the status observation and
 * removes the panel view. It must never stop the runner — a windowed
 * view is destroyed during fullscreen transitions while its macro should
 * keep running; the runner's session watchdog stops the instance when
 * the VD session truly dies.
 */
class VirtualDisplayAutoMateController(
    private val context: Context,
    private val regionId: Int,
    private val stateListener: StateListener?
) {

    fun interface StateListener {
        fun onStateChanged(running: Boolean, queued: Boolean)
    }

    companion object {
        /**
         * Pure mapping from a region's runner status to the header-button
         * UI pair (running, queued). Kept static and Android-free so the
         * mapping is JVM-unit-testable.
         */
        fun uiStateFor(status: AutoMateInstanceRegistry.Status?): Pair<Boolean, Boolean> =
            Pair(
                status?.state == AutoMateInstanceRegistry.State.RUNNING,
                status?.state == AutoMateInstanceRegistry.State.QUEUED
            )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var lastNotified: Pair<Boolean, Boolean>? = null

    /** Overlay container of the hosting window, set via [setPanelContainer]. */
    private var panelContainer: FrameLayout? = null
    private var panel: AutoMateMacroPanel? = null

    private val panelCallbacks = object : AutoMateMacroPanel.Callbacks {
        override fun onRunMacro(macroId: String) {
            startMacroFromPanel(macroId)
        }

        override fun onStopMacro() {
            LaunchDiagnostics.record("AutoMateVD panel stop: region=$regionId")
            AutoMateMultiRunner.stop(regionId)
        }

        override fun onClose() {
            hidePanel()
        }
    }

    init {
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

    /** True while this region has a RUNNING or QUEUED AutoMate instance. */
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
     * Opens the AutoMate Studio PINNED to this window's region (long-press
     * on the header button): the whole Studio session — macro list, template
     * library, builder — works against this machine only.
     */
    fun openStudio() {
        LaunchDiagnostics.record("AutoMateVD openStudio pinned: region=$regionId")
        AutoMateStudioActivity.startForRegion(context, regionId)
    }

    /** The hosting window hands over the overlay container the panel lives in. */
    fun setPanelContainer(container: FrameLayout?) {
        if (panelContainer === container) return
        hidePanel()
        panelContainer = container
    }

    /** 🤖 tap: opens/closes this window's in-window macro panel. */
    fun togglePanel() {
        if (isPanelShowing()) {
            hidePanel()
        } else {
            showPanel()
        }
    }

    fun isPanelShowing(): Boolean = panel?.isShowing() == true

    fun showPanel() {
        val container = panelContainer ?: run {
            LaunchDiagnostics.record("AutoMateVD panel: no container region=$regionId")
            return
        }
        val current = panel ?: AutoMateMacroPanel(context, regionId, panelCallbacks)
            .also { panel = it }
        current.show(container)
        LaunchDiagnostics.record("AutoMateVD panel shown: region=$regionId")
    }

    fun hidePanel() {
        panel?.hide()
    }

    /**
     * Panel row tap: run [macroId] on THIS region directly (no assignment
     * lookup). The runner switches macros if another one is active here.
     */
    fun startMacroFromPanel(macroId: String) {
        if (WebControlLiveGate.isRegionViewerActive(regionId)) {
            showToast("Máy $regionId đang có khách Web Control")
            return
        }
        LaunchDiagnostics.record("AutoMateVD panel start: region=$regionId macro=$macroId")
        val started = AutoMateMultiRunner.start(regionId, macroId)
        if (!started && !isActive()) {
            showToast("Không khởi động được AutoMate cho máy $regionId")
        }
    }

    /**
     * Cancels the status observation and removes the panel view ONLY.
     * Deliberately does not stop the runner instance for this region
     * (see class doc).
     */
    fun destroy() {
        panel?.destroy()
        panel = null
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
