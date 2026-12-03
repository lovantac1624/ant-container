package vn.antcontainer.automate

import android.content.Context
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.executor.RegionCoroutineContext
import hieu9779.automate.feature.execution.engine.MacroExecutionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import timber.log.Timber
import vn.antcontainer.WebControlLiveGate
import java.util.concurrent.ConcurrentHashMap

/**
 * Parallel multi-instance runner: EVERY active region runs ITS OWN assigned
 * macro at the same time (Joshua's model: "mỗi máy 1 macro riêng, chạy song
 * song cùng lúc") — each region gets its own independent instance (own
 * engine, own execution state/timing; NOT lockstep). The region -> macro
 * mapping lives in [AutoMateRegionAssignments] (SharedPreferences).
 *
 * How isolation works:
 * - A fresh [MacroExecutionEngine] is built per instance via the Koin engine
 *   factory (see ExecutionModule), bound to its regionId.
 * - The instance's coroutines carry [RegionCoroutineContext]; capture,
 *   gesture and monitor layers resolve the target from that binding, never
 *   from the Studio's selected region, so instances cannot leak into each
 *   other even if the user switches the Studio target mid-run.
 * - Offscreen capture is pinned per region; an instance releases only its own.
 *
 * Limits: at most [MAX_INSTANCES] heavy vision loops run concurrently —
 * regions beyond the cap are QUEUED (see [AutoMateInstanceRegistry]) and
 * promoted as slots free up, instead of starting 31 loops unbounded.
 * Starts are staggered by [START_STAGGER_MS] to avoid a capture/CPU spike.
 *
 * Interlock: a region with a live Web Control customer session is SKIPPED.
 *
 * Note: this runner is headless — the legacy ExecutionOverlayService UI
 * (single floating control panel) still serves single-region runs only.
 */
object AutoMateMultiRunner {

    const val MAX_INSTANCES = 8
    const val START_STAGGER_MS = 400L
    private const val SESSION_WATCH_MS = 1_000L

    private val registry = AutoMateInstanceRegistry(MAX_INSTANCES)

    private val _statuses = MutableStateFlow<Map<Int, AutoMateInstanceRegistry.Status>>(emptyMap())
    val statuses: StateFlow<Map<Int, AutoMateInstanceRegistry.Status>> = _statuses.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engines = ConcurrentHashMap<Int, MacroEngine>()
    private val jobs = ConcurrentHashMap<Int, Job>()

    @Volatile
    private var appContext: Context? = null

    fun bind(context: Context) {
        appContext = context.applicationContext
    }

    private fun publish() {
        _statuses.value = registry.snapshot()
    }

    private fun engineFactory(): ((Int?) -> MacroExecutionEngine)? {
        val koin = GlobalContext.getOrNull() ?: return null
        return try {
            koin.get<(Int?) -> MacroExecutionEngine>()
        } catch (t: Throwable) {
            Timber.e(t, "AutoMateMultiRunner: engine factory unavailable")
            null
        }
    }

    private fun assignments(): AutoMateRegionAssignments? {
        val context = appContext ?: return null
        return AutoMateRegionAssignments.shared(context)
    }

    /**
     * Starts, for every currently active region, THE MACRO ASSIGNED TO THAT
     * REGION (see [AutoMateRegionAssignments]). Regions with no assignment
     * are skipped and reported as SKIPPED ("Chưa gán macro"); regions with a
     * live Web Control customer session are skipped by the interlock.
     * Returns how many instances were started or queued.
     */
    fun startAll(): Int {
        val context = appContext ?: run {
            Timber.w("AutoMateMultiRunner.startAll: not bound to a context")
            return 0
        }
        val factory = engineFactory() ?: return 0
        val assignments = assignments() ?: return 0
        val regions = VirtualDisplayTargetManager.refreshActiveRegions(context)
        val decisions = AutoMateStartPlanner.plan(
            activeRegionIds = regions.map { it.regionId },
            assignments = assignments.snapshot(),
            isWebControlViewerActive = { WebControlLiveGate.isRegionViewerActive(it) }
        )
        var accepted = 0
        var startIndex = 0
        for (decision in decisions) {
            when (decision) {
                is AutoMateStartPlanner.Decision.Skip -> {
                    registry.markSkipped(decision.regionId, decision.macroId, decision.reason)
                    publish()
                    Timber.i(
                        "AutoMateMultiRunner: region=${decision.regionId} skipped (${decision.reason})"
                    )
                }
                is AutoMateStartPlanner.Decision.Start -> {
                    // Interlock was already applied by the planner; pass
                    // through startInternal which re-checks defensively.
                    if (startInternal(factory, decision.regionId, decision.macroId, startIndex)) {
                        accepted++
                        startIndex++
                    }
                }
            }
        }
        return accepted
    }

    /**
     * Starts the macro assigned to ONE region. Returns false when the region
     * has no assignment, has a Web Control viewer actually connected, or
     * already has an instance.
     */
    fun start(regionId: Int): Boolean {
        val assignments = assignments() ?: return false
        val macroId = assignments.assignedMacroId(regionId) ?: run {
            registry.markSkipped(regionId, "", "Chưa gán macro")
            publish()
            return false
        }
        val factory = engineFactory() ?: return false
        return startInternal(factory, regionId, macroId, 0)
    }

    /**
     * Direct start used by the in-window macro panel: starts [macroId] on
     * [regionId] WITHOUT consulting [AutoMateRegionAssignments] — the user
     * tapped the macro in the machine's own panel, so no assignment step is
     * involved. If a DIFFERENT macro is active on the region it is stopped
     * first (switch); if the SAME macro is already active this is a no-op
     * success. The Web Control interlock still applies (via [startInternal]).
     */
    fun start(regionId: Int, macroId: String): Boolean {
        val factory = engineFactory() ?: return false
        when (AutoMatePanelLogic.directStartAction(registry.statusOf(regionId), macroId)) {
            AutoMatePanelLogic.DirectStartAction.ALREADY_ACTIVE -> return true
            AutoMatePanelLogic.DirectStartAction.SWITCH -> {
                Timber.i(
                    "AutoMateMultiRunner: region=$regionId switching macro " +
                        "${registry.statusOf(regionId)?.macroId} -> $macroId"
                )
                stop(regionId)
            }
            AutoMatePanelLogic.DirectStartAction.START -> Unit
        }
        return startInternal(factory, regionId, macroId, 0)
    }

    private fun startInternal(
        factory: (Int?) -> MacroExecutionEngine,
        regionId: Int,
        macroId: String,
        startIndex: Int
    ): Boolean {
        if (WebControlLiveGate.isRegionViewerActive(regionId)) {
            registry.markSkipped(regionId, macroId, "Đang có khách Web Control")
            publish()
            Timber.i("AutoMateMultiRunner: region=$regionId skipped (Web Control live)")
            return false
        }
        return when (registry.tryStart(regionId, macroId)) {
            AutoMateInstanceRegistry.StartDecision.REJECTED_DUPLICATE -> {
                Timber.i("AutoMateMultiRunner: region=$regionId already has an instance")
                false
            }
            AutoMateInstanceRegistry.StartDecision.QUEUED -> {
                publish()
                Timber.i("AutoMateMultiRunner: region=$regionId queued (cap $MAX_INSTANCES)")
                true
            }
            AutoMateInstanceRegistry.StartDecision.STARTED -> {
                publish()
                launchInstance(factory, regionId, macroId, startIndex * START_STAGGER_MS)
                true
            }
        }
    }

    /** Stops ONE region's instance; other regions keep running. */
    fun stop(regionId: Int) {
        val was = registry.requestStop(regionId)
        publish()
        if (was == null) return
        jobs.remove(regionId)?.cancel()
        engines.remove(regionId)?.let { engine ->
            try {
                engine.stop()
            } catch (t: Throwable) {
                Timber.w(t, "AutoMateMultiRunner: engine stop failed region=$regionId")
            }
        }
        Timber.i("AutoMateMultiRunner: region=$regionId stopped")
        promoteQueued()
    }

    fun stopAll() {
        registry.activeRegionIds().forEach { stop(it) }
    }

    fun isRunning(regionId: Int): Boolean =
        registry.statusOf(regionId)?.state == AutoMateInstanceRegistry.State.RUNNING

    private fun launchInstance(
        factory: (Int?) -> MacroExecutionEngine,
        regionId: Int,
        macroId: String,
        staggerMs: Long
    ) {
        val engine = factory(regionId)
        engines[regionId] = engine
        // Identity of THIS run, captured from the status tryStart just wrote.
        // A stop->start switch replaces the region's engine/job/status while
        // this coroutine may still be unwinding; the guards below stop the
        // old run from finishing/unregistering the NEW run's bookkeeping.
        val runStamp = registry.statusOf(regionId)?.startedAtMs ?: 0L
        fun finishIfMine(state: AutoMateInstanceRegistry.State, detail: String) {
            val current = registry.statusOf(regionId)
            if (current != null && current.macroId == macroId && current.startedAtMs == runStamp) {
                registry.finish(regionId, state, detail)
            }
        }
        VirtualDisplayTargetManager.acquireCaptureForRegion(regionId)
        val jobHolder = arrayOfNulls<Job>(1)
        val job = scope.launch(RegionCoroutineContext(regionId)) {
            try {
                if (staggerMs > 0) delay(staggerMs)
                Timber.i("AutoMateMultiRunner: starting macro=$macroId region=$regionId")
                val watchdog = launchSessionWatchdog(regionId)
                try {
                    val result = engine.executeMacro(macroId)
                    val state = if (result.success) {
                        AutoMateInstanceRegistry.State.COMPLETED
                    } else {
                        AutoMateInstanceRegistry.State.FAILED
                    }
                    finishIfMine(state, result.errorMessage ?: "")
                    Timber.i(
                        "AutoMateMultiRunner: region=$regionId finished success=${result.success} " +
                            "actions=${result.executedActions}/${result.totalActions}"
                    )
                } finally {
                    watchdog.cancel()
                }
            } catch (e: CancellationException) {
                finishIfMine(AutoMateInstanceRegistry.State.STOPPED, "Đã dừng")
                Timber.i("AutoMateMultiRunner: region=$regionId cancelled")
            } catch (t: Throwable) {
                finishIfMine(AutoMateInstanceRegistry.State.FAILED, t.message ?: "Lỗi")
                Timber.e(t, "AutoMateMultiRunner: region=$regionId failed")
            } finally {
                publish()
                if (engines[regionId] === engine) {
                    engines.remove(regionId)
                }
                if (jobs[regionId] === jobHolder[0]) {
                    jobs.remove(regionId)
                }
                VirtualDisplayTargetManager.releaseCaptureForRegion(regionId)
                promoteQueued()
            }
        }
        jobHolder[0] = job
        jobs[regionId] = job
    }

    /**
     * Stops only this instance when its region's VD session closes/invalidates,
     * or when a Web Control customer actually connects to the region mid-run
     * (a paying customer must never fight AutoMate over the same machine).
     */
    private fun CoroutineScope.launchSessionWatchdog(regionId: Int): Job = launch {
        while (isActive) {
            delay(SESSION_WATCH_MS)
            if (WebControlLiveGate.isRegionViewerActive(regionId)) {
                Timber.i(
                    "AutoMateMultiRunner: region=$regionId Web Control viewer connected — stopping its instance"
                )
                stop(regionId)
                break
            }
            if (!VirtualDisplayTargetManager.hasLiveSession(regionId)) {
                Timber.i("AutoMateMultiRunner: region=$regionId session closed — stopping its instance")
                engines[regionId]?.let { engine ->
                    try {
                        engine.stop()
                    } catch (t: Throwable) {
                        Timber.w(t, "AutoMateMultiRunner: watchdog stop failed region=$regionId")
                    }
                }
                break
            }
        }
    }

    private fun promoteQueued() {
        val context = appContext ?: return
        val next = registry.promoteNextQueued() ?: return
        publish()
        val status = registry.statusOf(next) ?: return
        if (WebControlLiveGate.isRegionViewerActive(next) ||
            !VirtualDisplayTargetManager.hasLiveSession(next)
        ) {
            registry.finish(next, AutoMateInstanceRegistry.State.SKIPPED, "Máy không còn sẵn sàng")
            publish()
            promoteQueued()
            return
        }
        val factory = engineFactory() ?: return
        Timber.i("AutoMateMultiRunner: promoting queued region=$next (context=${context.packageName})")
        launchInstance(factory, next, status.macroId, START_STAGGER_MS)
    }
}
