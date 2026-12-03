package vn.antcontainer.automate

import android.content.Context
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
 * only a thin UI adapter: it observes the runner's statuses for its region
 * (to tint the header button) and forwards header-button toggles to the
 * runner for its region.
 *
 * Lifecycle note: [destroy] cancels ONLY the status observation. It must
 * never stop the runner — a windowed view is destroyed during fullscreen
 * transitions while its macro should keep running; the runner's session
 * watchdog stops the instance when the VD session truly dies.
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

    /**
     * Cancels the status observation ONLY. Deliberately does not stop the
     * runner instance for this region (see class doc).
     */
    fun destroy() {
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
