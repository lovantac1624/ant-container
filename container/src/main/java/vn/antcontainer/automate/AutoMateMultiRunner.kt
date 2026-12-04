package vn.antcontainer.automate

import android.content.Context
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.executor.RegionCoroutineContext
import hieu9779.automate.core.domain.model.ExecutionState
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
import kotlinx.coroutines.runBlocking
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
 * Runs are headless at the engine level (no system overlay). The user
 * controls them from the in-window AutoMate Studio (AutoMateStudioWindow,
 * driven via VirtualDisplayAutoMateController), whose Run flow starts
 * instances here directly and whose pause/resume/stop act on the region's
 * instance. The legacy ExecutionOverlayService UI still serves the
 * activity Studio's single-run path only.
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

    /**
     * Regions whose current instance was started by the buyer from the Web
     * Control play page. Web-owned instances are exempt from the
     * viewer-active interlock (see [AutoMateWebInterlock]): the active
     * viewer IS the buyer who started the run. Cleared whenever the
     * region's instance stops or finishes.
     */
    private val webOwnedRegions = ConcurrentHashMap.newKeySet<Int>()

    /**
     * Runtime variables the buyer supplied for a web-owned run, keyed by
     * region. Set when the web start is accepted (so a QUEUED web run
     * keeps its configuration until promotion), consumed by the launch,
     * and cleared with the web-owned marker. Per-run only: never written
     * back into the macro or the assignment.
     */
    private val webRunVariables = ConcurrentHashMap<Int, Map<String, String>>()

    /** Assigned-macro schema cache for the Web Control report, per region. */
    private val webSchemaCache = ConcurrentHashMap<Int, WebMacroSchema>()

    fun isWebOwned(regionId: Int): Boolean = webOwnedRegions.contains(regionId)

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
     * Web Control buyer entry point: starts the macro ASSIGNED to this
     * region, marked web-owned so the viewer-active interlock does not
     * block or watchdog-stop it (the viewer is the buyer who asked).
     * Returns false when the region has no assignment or already has an
     * instance.
     */
    fun startFromWeb(
        regionId: Int,
        runtimeVariables: Map<String, String> = emptyMap()
    ): Boolean {
        val assignments = assignments() ?: return false
        val macroId = assignments.assignedMacroId(regionId) ?: run {
            publish()
            return false
        }
        val factory = engineFactory() ?: return false
        return startInternal(factory, regionId, macroId, 0, webOwned = true,
            runtimeVariables = runtimeVariables)
    }

    /**
     * The assigned macro's name + variable definitions for the Web Control
     * report, or null when the region has no assignment (or the macro is
     * gone). Cached per region while the assignment is unchanged. Loads
     * synchronously — call from a worker thread, never the main thread.
     */
    fun webMacroSchema(regionId: Int): WebMacroSchema? {
        val macroId = assignments()?.assignedMacroId(regionId) ?: run {
            webSchemaCache.remove(regionId)
            return null
        }
        webSchemaCache[regionId]?.let { if (it.macroId == macroId) return it }
        val repo = try {
            GlobalContext.getOrNull()?.get<MacroRepository>()
        } catch (t: Throwable) {
            Timber.w(t, "AutoMateMultiRunner: macro repository unavailable")
            null
        } ?: return webSchemaCache[regionId]
        val macro = try {
            runBlocking { repo.getMacroById(macroId) }
        } catch (t: Throwable) {
            Timber.w(t, "AutoMateMultiRunner: macro load failed region=$regionId")
            null
        } ?: return null
        val schema = WebMacroSchema(
            macroId = macro.id,
            name = macro.name,
            variables = macro.variables.map { variable ->
                WebVariableDef(
                    name = variable.name,
                    type = variable.type.name,
                    initialValue = variable.initialValue,
                    options = variable.options,
                    group = variable.group
                )
            }
        )
        webSchemaCache[regionId] = schema
        return schema
    }

    /** Web Control buyer entry point: stops this region's instance only. */
    fun stopFromWeb(regionId: Int) {
        stop(regionId)
    }

    /**
     * Stops the region's instance only when it is web-owned. Called when
     * the Web Control session that owns the run finishes or expires, so a
     * buyer-started macro never outlives the buyer's session; a locally
     * started instance is left alone.
     */
    fun stopWebOwned(regionId: Int) {
        if (isWebOwned(regionId)) {
            Timber.i("AutoMateMultiRunner: region=$regionId web session ended — stopping web-owned instance")
            stop(regionId)
        }
    }

    /** State string for the Web Control host sync (see [AutoMateWebInterlock.webState]). */
    fun webControlState(regionId: Int): String {
        val hasAssignment = assignments()?.assignedMacroId(regionId) != null
        return AutoMateWebInterlock.webState(registry.statusOf(regionId), hasAssignment)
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
        startIndex: Int,
        webOwned: Boolean = false,
        runtimeVariables: Map<String, String> = emptyMap()
    ): Boolean {
        if (AutoMateWebInterlock.viewerBlocksStart(
                WebControlLiveGate.isRegionViewerActive(regionId), webOwned
            )
        ) {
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
                if (webOwned) {
                    webOwnedRegions.add(regionId)
                    webRunVariables[regionId] = runtimeVariables
                }
                publish()
                Timber.i("AutoMateMultiRunner: region=$regionId queued (cap $MAX_INSTANCES)")
                true
            }
            AutoMateInstanceRegistry.StartDecision.STARTED -> {
                if (webOwned) {
                    webOwnedRegions.add(regionId)
                    webRunVariables[regionId] = runtimeVariables
                }
                publish()
                launchInstance(factory, regionId, macroId, startIndex * START_STAGGER_MS,
                    runtimeVariables)
                true
            }
        }
    }

    /**
     * Requests a pause of ONE region's running instance (no-op returning
     * false when the region has no live RUNNING instance). The request is
     * delegated to the region's engine, which pauses at its next action
     * checkpoint; the published status flips to PAUSED only when the
     * engine's own execution state confirms it (see the state sync in
     * [launchInstance]) — so the UI can never claim "paused" while the
     * engine is still tapping.
     */
    fun pause(regionId: Int): Boolean {
        val engine = engines[regionId] ?: return false
        if (registry.statusOf(regionId)?.state != AutoMateInstanceRegistry.State.RUNNING) {
            return false
        }
        return try {
            engine.pause()
            Timber.i("AutoMateMultiRunner: region=$regionId pause requested")
            true
        } catch (t: Throwable) {
            Timber.w(t, "AutoMateMultiRunner: engine pause failed region=$regionId")
            false
        }
    }

    /**
     * Resumes ONE region's paused instance (no-op returning false when the
     * region is not PAUSED). The published status flips back to RUNNING
     * when the engine leaves its pause checkpoint.
     */
    fun resume(regionId: Int): Boolean {
        val engine = engines[regionId] ?: return false
        if (registry.statusOf(regionId)?.state != AutoMateInstanceRegistry.State.PAUSED) {
            return false
        }
        return try {
            engine.resume()
            Timber.i("AutoMateMultiRunner: region=$regionId resume requested")
            true
        } catch (t: Throwable) {
            Timber.w(t, "AutoMateMultiRunner: engine resume failed region=$regionId")
            false
        }
    }

    fun isPaused(regionId: Int): Boolean =
        registry.statusOf(regionId)?.state == AutoMateInstanceRegistry.State.PAUSED

    /** Stops ONE region's instance; other regions keep running. */
    fun stop(regionId: Int) {
        webOwnedRegions.remove(regionId)
        webRunVariables.remove(regionId)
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
        staggerMs: Long,
        runtimeVariables: Map<String, String> = emptyMap()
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
        // Same identity guard for pause sync: a replaced run's engine must
        // not flip the NEW run's published status.
        fun syncPauseIfMine(paused: Boolean) {
            val current = registry.statusOf(regionId)
            if (current == null || current.macroId != macroId || current.startedAtMs != runStamp) {
                return
            }
            val changed = if (paused) {
                registry.markPaused(regionId)
            } else {
                registry.markResumed(regionId)
            }
            if (changed) publish()
        }
        VirtualDisplayTargetManager.acquireCaptureForRegion(regionId)
        val jobHolder = arrayOfNulls<Job>(1)
        val job = scope.launch(RegionCoroutineContext(regionId)) {
            try {
                if (staggerMs > 0) delay(staggerMs)
                Timber.i("AutoMateMultiRunner: starting macro=$macroId region=$regionId")
                val watchdog = launchSessionWatchdog(regionId)
                val pauseSync = launchPauseStateSync(engine) { syncPauseIfMine(it) }
                try {
                    val result = engine.executeMacro(macroId, runtimeVariables)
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
                    pauseSync.cancel()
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
                    // This run is the region's current one, so its
                    // web-owned marker (if any) dies with it; a replaced
                    // run must not clear the NEW run's marker.
                    webOwnedRegions.remove(regionId)
                    webRunVariables.remove(regionId)
                }
                VirtualDisplayTargetManager.releaseCaptureForRegion(regionId)
                promoteQueued()
            }
        }
        jobHolder[0] = job
        jobs[regionId] = job
    }

    /**
     * Mirrors the engine's own pause state into the registry: the engine is
     * the source of truth (it pauses at action checkpoints, and its pause()
     * is a no-op outside the Running state), so PAUSED is published only
     * when the engine actually reports [ExecutionState.Paused], and RUNNING
     * is restored when it reports [ExecutionState.Running] again. Other
     * states (Idle, LoopDelaying, terminal) leave the pause flag untouched;
     * terminal bookkeeping belongs to the executeMacro result path.
     */
    private fun CoroutineScope.launchPauseStateSync(
        engine: MacroEngine,
        sync: (Boolean) -> Unit
    ): Job = launch {
        var lastPaused: Boolean? = null
        engine.executionState.collect { state ->
            val paused = when (state) {
                is ExecutionState.Paused -> true
                is ExecutionState.Running -> false
                else -> null
            }
            if (paused != null && paused != lastPaused) {
                lastPaused = paused
                sync(paused)
            }
        }
    }

    /**
     * Stops only this instance when its region's VD session closes/invalidates,
     * or when a Web Control customer actually connects to the region mid-run
     * (a paying customer must never fight AutoMate over the same machine).
     */
    private fun CoroutineScope.launchSessionWatchdog(regionId: Int): Job = launch {
        while (isActive) {
            delay(SESSION_WATCH_MS)
            if (AutoMateWebInterlock.watchdogStopsForViewer(
                    WebControlLiveGate.isRegionViewerActive(regionId), isWebOwned(regionId)
                )
            ) {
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
        if (AutoMateWebInterlock.promotionBlockedByViewer(
                WebControlLiveGate.isRegionViewerActive(next), isWebOwned(next)
            ) ||
            !VirtualDisplayTargetManager.hasLiveSession(next)
        ) {
            registry.finish(next, AutoMateInstanceRegistry.State.SKIPPED, "Máy không còn sẵn sàng")
            webOwnedRegions.remove(next)
            webRunVariables.remove(next)
            publish()
            promoteQueued()
            return
        }
        val factory = engineFactory() ?: return
        Timber.i("AutoMateMultiRunner: promoting queued region=$next (context=${context.packageName})")
        launchInstance(factory, next, status.macroId, START_STAGGER_MS,
            webRunVariables[next] ?: emptyMap())
    }
}
