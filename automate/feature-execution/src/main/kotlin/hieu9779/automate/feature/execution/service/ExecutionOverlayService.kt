package hieu9779.automate.feature.execution.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.app.NotificationCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import hieu9779.automate.core.ui.service.ComposeOverlayService
import hieu9779.automate.core.ui.window.OverlayDiagnostics
import hieu9779.automate.core.ui.window.OverlayWindowManager
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.executor.QuickTestMacroStore
import hieu9779.automate.feature.execution.ui.ExecutionControls
import hieu9779.automate.feature.execution.R
import org.koin.android.ext.android.inject
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import timber.log.Timber
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

import hieu9779.automate.core.domain.model.ExecutionState
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.VariablePreset
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.feature.execution.ui.RuntimeVariablePanel
import kotlinx.coroutines.flow.MutableStateFlow

class ExecutionOverlayService : ComposeOverlayService() {

    override val overlayPrefsName = "execution_overlay_prefs"

    private val executionEngine: MacroEngine by inject()
    private val macroRepository: MacroRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private var composeView: ComposeView? = null
    
    private val _overlayState = MutableStateFlow<OverlayState>(OverlayState.Loading)
    private var currentMacro: Macro? = null
    /** Group-level threshold override (for imported groups) */
    private var currentGroupThreshold: Float? = null
    /** Source screen dimensions for cross-device coordinate scaling */
    private var sourceScreenWidth: Int? = null
    private var sourceScreenHeight: Int? = null
    /** Extra post delay for slower devices */
    private var currentExtraPostDelay: Long = 0L

    /**
     * Region this service's floating control is currently hosted in
     * (in-window starts), or null while system-hosted. Execution
     * launched from this service carries this region as its
     * [hieu9779.automate.core.domain.executor.RegionCoroutineContext]
     * and reports it through [onHostRegionChanged], so a run started
     * from a machine's own control acts on THAT machine even after
     * the Studio that started the service is gone.
     */
    @Volatile
    private var currentHostRegionId: Int? = null

    /** Coroutine context binding executions from this service to its host region. */
    private fun runRegionContext(): kotlin.coroutines.CoroutineContext =
        currentHostRegionId?.let {
            hieu9779.automate.core.domain.executor.RegionCoroutineContext(it)
        } ?: kotlin.coroutines.EmptyCoroutineContext

    /**
     * True while the current start is a Builder Quick Test session
     * (see [EXTRA_QUICK_TEST]): the staged editor buffer was executed
     * immediately on load, and the session must END — control
     * dismissed via stopSelf — as soon as that run terminates, so the
     * host can hand the screen back to the Builder.
     */
    @Volatile
    private var currentQuickTestSession = false

    /** End-of-run detection for the live quick-test session. */
    private val quickTestTracker = QuickTestSessionTracker()

    /** Guards the single "quick test run ended" line per session. */
    @Volatile
    private var quickTestEndReported = false

    /**
     * Emits the session's one "quick test run ended" diagnostics line
     * and drops the staged editor buffer. Called by the session
     * tracker on a terminal engine state, and by [onServiceDestroyed]
     * for sessions dismissed before any run ended (Kill).
     */
    private fun reportQuickTestEnded(reason: QuickTestSessionTracker.EndReason) {
        if (quickTestEndReported) return
        quickTestEndReported = true
        OverlayDiagnostics.report(
            "AutoMateVD quick test run ended: reason=${reason.wire} " +
                "macro=${currentMacro?.id ?: QuickTestMacroStore.QUICK_TEST_MACRO_ID}"
        )
        QuickTestMacroStore.clear()
    }

    /** Diagnostics line emitted at every execution start from this service. */
    private fun reportExecutionStart(macro: Macro) {
        val region = currentHostRegionId
        OverlayDiagnostics.report(
            "AutoMateVD execution start: path=${if (region != null) "in-window-legacy" else "system-legacy"} " +
                "region=${region ?: "none"} macro=${macro.id} actions=${macro.actions.size}"
        )
    }
    
    /**
     * Called when service is destroyed - ensure execution is stopped.
     */
    override fun onServiceDestroyed() {
        // A quick-test session whose service dies before its run's end
        // was reported (the control's Kill button, an external stop)
        // ends here as KILLED, so the field log always carries exactly
        // one "quick test run ended" line per session.
        if (currentQuickTestSession && !quickTestEndReported) {
            reportQuickTestEnded(QuickTestSessionTracker.EndReason.KILLED)
        }
        currentQuickTestSession = false
        Timber.d("ExecutionOverlayService destroyed - stopping any running execution")
        isRunning = false
        engineRef = null
        executionEngine.stop()
        currentMacro = null
        currentHostRegionId = null
        onHostRegionChanged?.invoke(null)
        onServiceLifecycleChanged?.invoke(false)
    }

    sealed class OverlayState {
        object Loading : OverlayState()
        /** Initial state - floating button shown, waiting for user to click Play */
        object Idle : OverlayState()
        /** User clicked Play - show config dialog for loop settings and variables */
        data class Configuring(val macro: Macro) : OverlayState()
        /** Macro is running/paused or ready to run (after stop) */
        object Running : OverlayState()
    }

    companion object {
        private const val NOTIFICATION_ID = 2001
        private const val CHANNEL_ID = "execution_overlay_channel"
        const val EXTRA_MACRO_ID = "extra_macro_id"
        const val EXTRA_RUNTIME_VARIABLES = "extra_runtime_variables"
        const val EXTRA_GROUP_THRESHOLD = "extra_group_threshold"
        const val EXTRA_SOURCE_SCREEN_WIDTH = "extra_source_screen_width"
        const val EXTRA_SOURCE_SCREEN_HEIGHT = "extra_source_screen_height"
        const val EXTRA_POST_DELAY = "extra_post_delay"
        const val EXTRA_AUTO_START = "extra_auto_start"

        /**
         * Marks a start as a Builder Quick Test session: the macro id
         * is [QuickTestMacroStore.QUICK_TEST_MACRO_ID] and the macro
         * itself (the Builder's current editor buffer, unsaved changes
         * included) is staged in [QuickTestMacroStore] by the caller.
         * A quick-test session executes the staged macro IMMEDIATELY
         * on load — no variable panel, exactly like the Builder's own
         * direct test run — and the service stops itself when that run
         * terminates (finished / failed / stopped), dismissing the
         * floating control so the host can restore the Builder.
         */
        const val EXTRA_QUICK_TEST = "extra_quick_test"

        /**
         * Optional region id binding the run's floating control to that
         * region's in-app window (see
         * [hieu9779.automate.core.ui.window.OverlayWindowManager.setHostRegion]).
         * Starts carrying this extra host ALL overlay UI — collapsed
         * button, expanded controls and the runtime variable panel —
         * inside the region's own window at that window's proportional
         * scale, and never touch the system WindowManager. Starts
         * without it keep the system overlay, exactly as before.
         */
        const val EXTRA_HOST_REGION_ID = "extra_host_region_id"
        
        /**
         * Track if service is currently running.
         * Set to true in onCreate, false in onDestroy.
         */
        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Whether a macro is actively executing (Running or Paused).
         * Unlike [isRunning] which tracks the service lifecycle,
         * this checks the actual execution engine state.
         * Use this for FCM retry guard to allow retry when overlay is idle.
         */
        val isExecuting: Boolean
            get() = engineRef?.isExecuting() == true

        @Volatile
        private var engineRef: MacroEngine? = null

        @Volatile
        var onServiceLifecycleChanged: ((running: Boolean) -> Unit)? = null

        /**
         * Host hook fired whenever this service's host region changes:
         * the region of an in-window start (see [EXTRA_HOST_REGION_ID]),
         * or null when a plain start re-hosts the control to the system
         * overlay and when the service is destroyed. The host app uses
         * it to bind the EXECUTION (not just the control's UI) to that
         * region for the control's whole lifetime: the legacy engine is
         * a single unbound instance whose capture/gesture layers resolve
         * their target from host-side global state, and the start extra
         * alone only ever reached the overlay window manager — so
         * in-window runs used to execute with NO target at all once the
         * Studio that started them hid and dropped its own targeting
         * state (field failure 2026-12-04: macro ran, taps never
         * reached the game, template scans found nothing).
         */
        @Volatile
        var onHostRegionChanged: ((Int?) -> Unit)? = null
        
        /**
         * Start execution service with a macro ID.
         * Will show configuration dialog if macro has variables.
         */
        fun start(context: Context, macroId: String? = null) {
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                if (macroId != null) {
                    putExtra(EXTRA_MACRO_ID, macroId)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        /**
         * Start execution service with pre-configured variables.
         * Skips configuration dialog and runs immediately.
         * 
         * @param macroId The macro to execute
         * @param variables Map of variable name to value (as strings)
         */
        fun startWithVariables(context: Context, macroId: String, variables: Map<String, String>) {
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                putExtra(EXTRA_MACRO_ID, macroId)
                // Serialize variables as bundled string pairs
                val bundle = android.os.Bundle()
                variables.forEach { (key, value) ->
                    bundle.putString(key, value)
                }
                putExtra(EXTRA_RUNTIME_VARIABLES, bundle)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        /**
         * Start execution service for a group's main macro.
         * Supports custom threshold override, source screen dimensions for cross-device scaling,
         * and extra post delay for slower devices.
         * 
         * @param macroId The macro to execute
         * @param groupThreshold Optional group-level threshold override (0.0 to 1.0)
         * @param sourceScreenWidth Width of screen where macro was created (for coordinate scaling)
         * @param sourceScreenHeight Height of screen where macro was created (for coordinate scaling)
         * @param extraPostDelay Extra delay to add after each action (in ms, for slower devices)
         */
        fun startForGroup(
            context: Context, 
            macroId: String, 
            groupThreshold: Float? = null,
            sourceScreenWidth: Int? = null,
            sourceScreenHeight: Int? = null,
            extraPostDelay: Long = 0L
        ) {
            Timber.d("ExecutionOverlayService.startForGroup: macroId=$macroId, groupThreshold=$groupThreshold, sourceScreen=${sourceScreenWidth}x${sourceScreenHeight}, extraPostDelay=${extraPostDelay}ms")
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                putExtra(EXTRA_MACRO_ID, macroId)
                if (groupThreshold != null) {
                    putExtra(EXTRA_GROUP_THRESHOLD, groupThreshold)
                    Timber.d("ExecutionOverlayService.startForGroup: Added EXTRA_GROUP_THRESHOLD=$groupThreshold to intent")
                }
                if (sourceScreenWidth != null && sourceScreenHeight != null) {
                    putExtra(EXTRA_SOURCE_SCREEN_WIDTH, sourceScreenWidth)
                    putExtra(EXTRA_SOURCE_SCREEN_HEIGHT, sourceScreenHeight)
                }
                if (extraPostDelay > 0) {
                    putExtra(EXTRA_POST_DELAY, extraPostDelay)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        fun stop(context: Context) {
            context.stopService(Intent(context, ExecutionOverlayService::class.java))
        }

        /**
         * Start the execution service with the floating control hosted
         * INSIDE [regionId]'s own window (in-app host) instead of the
         * system overlay. Used by the embedded (in-window) Studio: the
         * region is bound at start, so the control attaches to that
         * machine even if the caller's target later moves elsewhere.
         */
        fun startInWindow(context: Context, macroId: String?, regionId: Int) {
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                if (macroId != null) {
                    putExtra(EXTRA_MACRO_ID, macroId)
                }
                putExtra(EXTRA_HOST_REGION_ID, regionId)
            }
            launch(context, intent)
        }

        /**
         * [startForGroup] with the floating control hosted inside
         * [regionId]'s own window — see [startInWindow].
         */
        fun startForGroupInWindow(
            context: Context,
            macroId: String,
            regionId: Int,
            groupThreshold: Float? = null,
            sourceScreenWidth: Int? = null,
            sourceScreenHeight: Int? = null,
            extraPostDelay: Long = 0L
        ) {
            Timber.d("ExecutionOverlayService.startForGroupInWindow: macroId=$macroId, regionId=$regionId, groupThreshold=$groupThreshold, sourceScreen=${sourceScreenWidth}x${sourceScreenHeight}, extraPostDelay=${extraPostDelay}ms")
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                putExtra(EXTRA_MACRO_ID, macroId)
                putExtra(EXTRA_HOST_REGION_ID, regionId)
                if (groupThreshold != null) {
                    putExtra(EXTRA_GROUP_THRESHOLD, groupThreshold)
                }
                if (sourceScreenWidth != null && sourceScreenHeight != null) {
                    putExtra(EXTRA_SOURCE_SCREEN_WIDTH, sourceScreenWidth)
                    putExtra(EXTRA_SOURCE_SCREEN_HEIGHT, sourceScreenHeight)
                }
                if (extraPostDelay > 0) {
                    putExtra(EXTRA_POST_DELAY, extraPostDelay)
                }
            }
            launch(context, intent)
        }

        /**
         * Starts a Builder Quick Test session with the floating
         * control hosted inside [regionId]'s own window — see
         * [startInWindow] and [EXTRA_QUICK_TEST]. The caller must
         * stage the editor-buffer macro in [QuickTestMacroStore]
         * BEFORE this call; [macroId] is normally
         * [QuickTestMacroStore.QUICK_TEST_MACRO_ID].
         */
        fun startQuickTestInWindow(context: Context, macroId: String, regionId: Int) {
            val intent = Intent(context, ExecutionOverlayService::class.java).apply {
                putExtra(EXTRA_MACRO_ID, macroId)
                putExtra(EXTRA_HOST_REGION_ID, regionId)
                putExtra(EXTRA_QUICK_TEST, true)
            }
            launch(context, intent)
        }

        private fun launch(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onServiceCreated() {
        isRunning = true
        engineRef = executionEngine
        createNotificationChannel()
        // Quick Test session watchdog: while a quick-test session is
        // live, feed the engine's state through the tracker; when the
        // run it started terminates (finished / failed / stopped via
        // the control's Stop button, which lands the engine on Idle),
        // report the end and stop the service — dismissing the
        // floating control is what lets the host restore the Builder
        // screen the test was launched from. Outside quick-test
        // sessions the tracker is simply kept re-armed.
        lifecycleScope.launch {
            executionEngine.executionState.collect { state ->
                if (!currentQuickTestSession) {
                    quickTestTracker.reset()
                    return@collect
                }
                val reason = quickTestTracker.onState(state) ?: return@collect
                reportQuickTestEnded(reason)
                stopSelf()
            }
        }
        // The overlay view is NOT attached here: which host it belongs
        // to (system WindowManager vs a region's in-app window) is only
        // known once the first start intent arrives — see
        // ensureOverlayShown in onStartCommand. Attaching here first
        // would briefly put an in-window run's control on the system
        // overlay before the intent could move it.
        onServiceLifecycleChanged?.invoke(true)
    }

    /** Builds and attaches the overlay view on first use. */
    private fun ensureOverlayShown() {
        if (composeView == null) {
            showOverlay()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        val notification = createNotification()
        startForeground(NOTIFICATION_ID, notification)

        // Host selection follows the LATEST start intent: a region
        // extra binds the floating control to that region's in-app
        // window; a plain start (re)selects the system overlay. A null
        // intent (sticky restart) leaves the current host untouched.
        if (intent != null) {
            val hostRegion = if (intent.hasExtra(EXTRA_HOST_REGION_ID)) {
                intent.getIntExtra(EXTRA_HOST_REGION_ID, -1).takeIf { it >= 0 }
            } else {
                null
            }
            overlayWindowManager.setHostRegion(hostRegion)
            // The host region binds the EXECUTION too, not just the
            // control's UI: publish it for the host app's target lease
            // and for this service's own execution launches.
            currentHostRegionId = hostRegion
            onHostRegionChanged?.invoke(hostRegion)
            // The latest start intent decides the session kind: a
            // quick-test extra opens a Quick Test session (tracker
            // re-armed, end line unreported); any other start closes
            // it, so a normal run can never inherit quick-test
            // auto-dismissal.
            currentQuickTestSession = intent.getBooleanExtra(EXTRA_QUICK_TEST, false)
            if (currentQuickTestSession) {
                quickTestTracker.reset()
                quickTestEndReported = false
            }
            OverlayDiagnostics.report(
                "AutoMateVD execution service start: macroId=${intent.getStringExtra(EXTRA_MACRO_ID)} " +
                    if (hostRegion != null) "host=in-window region=$hostRegion" else "host=system"
            )
        }
        ensureOverlayShown()

        val macroId = intent?.getStringExtra(EXTRA_MACRO_ID)
        val runtimeVariablesBundle = intent?.getBundleExtra(EXTRA_RUNTIME_VARIABLES)
        
        // Parse group threshold from intent
        val hasThresholdExtra = intent?.hasExtra(EXTRA_GROUP_THRESHOLD) == true
        Timber.d("ExecutionOverlayService.onStartCommand: hasThresholdExtra=$hasThresholdExtra")
        val groupThreshold = if (hasThresholdExtra) {
            val rawValue = intent?.getFloatExtra(EXTRA_GROUP_THRESHOLD, 0f) ?: 0f
            Timber.d("ExecutionOverlayService.onStartCommand: rawThresholdValue=$rawValue")
            rawValue.takeIf { it > 0f }
        } else null
        
        // Store group threshold for later use in play button
        if (groupThreshold != null) {
            currentGroupThreshold = groupThreshold
            Timber.d("ExecutionOverlayService: currentGroupThreshold SET to $currentGroupThreshold (${(groupThreshold * 100).toInt()}%)")
        } else {
            Timber.d("ExecutionOverlayService: No group threshold provided, currentGroupThreshold remains $currentGroupThreshold")
        }
        
        // Parse source screen dimensions for cross-device scaling
        if (intent?.hasExtra(EXTRA_SOURCE_SCREEN_WIDTH) == true && intent.hasExtra(EXTRA_SOURCE_SCREEN_HEIGHT)) {
            sourceScreenWidth = intent.getIntExtra(EXTRA_SOURCE_SCREEN_WIDTH, 0).takeIf { it > 0 }
            sourceScreenHeight = intent.getIntExtra(EXTRA_SOURCE_SCREEN_HEIGHT, 0).takeIf { it > 0 }
            Timber.d("ExecutionOverlayService: sourceScreen SET to ${sourceScreenWidth}x${sourceScreenHeight}")
        }
        
        // Parse extra post delay for slower devices
        if (intent?.hasExtra(EXTRA_POST_DELAY) == true) {
            currentExtraPostDelay = intent.getLongExtra(EXTRA_POST_DELAY, 0L)
            Timber.d("ExecutionOverlayService: extraPostDelay SET to ${currentExtraPostDelay}ms")
        }
        
        if (macroId != null) {
            lifecycleScope.launch(runRegionContext()) {
                val macro = try {
                    // A Quick Test start carries the well-known temp
                    // id: its macro is the Builder's editor buffer,
                    // staged in-process by the caller (it is NOT in
                    // the repository — persisting an unsaved buffer
                    // would leak a phantom "Test Macro" into the saved
                    // list). The repository is only a fallback.
                    if (macroId == QuickTestMacroStore.QUICK_TEST_MACRO_ID) {
                        QuickTestMacroStore.staged() ?: macroRepository.getMacroById(macroId)
                    } else {
                        macroRepository.getMacroById(macroId)
                    }
                } catch (e: Exception) {
                    // Used to propagate out of the launch (crashing the
                    // service) with nothing in any log a field check can
                    // read; now the load result is always reported and
                    // the service stops cleanly.
                    Timber.e(e, "Failed to load macro $macroId")
                    OverlayDiagnostics.report(
                        "AutoMateVD execution macro load FAILED: macro=$macroId " +
                            "(${e.javaClass.simpleName}: ${e.message})"
                    )
                    stopSelf()
                    return@launch
                }
                if (macro != null) {
                    OverlayDiagnostics.report(
                        "AutoMateVD execution macro loaded: macro=${macro.id} " +
                            "variables=${macro.variables.size} " +
                            "presetVars=${runtimeVariablesBundle != null}"
                    )
                    if (currentQuickTestSession) {
                        // Quick Test: run the staged editor buffer
                        // IMMEDIATELY, exactly as the Builder's own
                        // direct test did — the macro as edited, its
                        // variables at their editor values, NO variable
                        // panel. The floating control stays up in
                        // Running state for pause/stop/kill; the
                        // session watchdog (see onServiceCreated) ends
                        // the session when this run terminates.
                        currentMacro = macro
                        _overlayState.value = OverlayState.Running
                        overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                        OverlayDiagnostics.report(
                            "AutoMateVD quick test control shown: region=${currentHostRegionId ?: -1} " +
                                "macro=${macro.id} actions=${macro.actions.size}"
                        )
                        reportExecutionStart(macro)
                        executionEngine.executeMacro(macro, emptyMap(), currentGroupThreshold, sourceScreenWidth, sourceScreenHeight, currentExtraPostDelay)
                    } else if (runtimeVariablesBundle != null) {
                        // Check if we have pre-configured variables (from group run)
                        // Extract variables from bundle and run immediately
                        val variables = mutableMapOf<String, String>()
                        runtimeVariablesBundle.keySet().forEach { key ->
                            runtimeVariablesBundle.getString(key)?.let { value ->
                                variables[key] = value
                            }
                        }
                        Timber.d("Running with pre-configured variables: $variables, groupThreshold: $currentGroupThreshold, sourceScreen: ${sourceScreenWidth}x${sourceScreenHeight}, extraPostDelay: ${currentExtraPostDelay}ms")
                        currentMacro = macro
                        _overlayState.value = OverlayState.Running
                        overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                        reportExecutionStart(macro)
                        executionEngine.executeMacro(macro, variables, currentGroupThreshold, sourceScreenWidth, sourceScreenHeight, currentExtraPostDelay)
                    } else {
                        // Check if auto-start is requested (e.g. from FCM remote retry)
                        val autoStart = intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true
                        if (autoStart) {
                            // FCM retry: execute immediately with cached variable & loop values
                            Timber.i("Auto-starting macro (FCM retry): ${macro.name}")
                            executionEngine.triggeredBy = "retry"
                            currentMacro = macro
                            _overlayState.value = OverlayState.Running
                            overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                            val cachedVars = settingsRepository.getCachedVariableValues(macro.id)
                            val cachedLoop = settingsRepository.getCachedLoopConfig(macro.id)
                            val loopConfig = if (cachedLoop.isNotEmpty()) {
                                LoopConfiguration(
                                    loopCount = cachedLoop["loopCount"]?.toIntOrNull() ?: macro.loopConfig.loopCount,
                                    loopDelayMs = cachedLoop["loopDelayMs"]?.toLongOrNull() ?: macro.loopConfig.loopDelayMs,
                                    stopOnError = macro.loopConfig.stopOnError
                                )
                            } else {
                                macro.loopConfig
                            }
                            val macroWithLoop = macro.copy(loopConfig = loopConfig)
                            Timber.d("FCM retry using cached variables: $cachedVars, loopConfig: $loopConfig")
                            reportExecutionStart(macroWithLoop)
                            executionEngine.executeMacro(macroWithLoop, cachedVars, currentGroupThreshold, sourceScreenWidth, sourceScreenHeight, currentExtraPostDelay)
                        } else {
                            // NEW FLOW: Always start in Idle state
                            // User must click Play to trigger variable config or execution
                            currentMacro = macro
                            _overlayState.value = OverlayState.Idle
                            overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                        }
                    }
                } else {
                    OverlayDiagnostics.report(
                        "AutoMateVD execution macro NOT FOUND: macro=$macroId (service stopping)"
                    )
                    stopSelf()
                }
            }
        }
        
        return START_STICKY
    }

    private fun showOverlay() {
        composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@ExecutionOverlayService)
            setViewTreeViewModelStoreOwner(this@ExecutionOverlayService)
            setViewTreeSavedStateRegistryOwner(this@ExecutionOverlayService)
            
            setContent {
                val executionState by executionEngine.executionState.collectAsState()
                val overlayState by _overlayState.collectAsState()
                // While hosted inside a region's window, compose at
                // that window's proportional (VD) density instead of
                // the host display's — the same treatment the in-window
                // Studio gets. The factor is null while system-hosted,
                // which keeps the ambient density (and the user's font
                // scale is always taken from the ambient density).
                val inAppDensityFactor by overlayWindowManager.inAppDensityFactor.collectAsState()
                val ambientDensity = LocalDensity.current
                val effectiveDensity = inAppDensityFactor
                    ?.let { factor -> Density(factor, ambientDensity.fontScale) }
                    ?: ambientDensity

                CompositionLocalProvider(LocalDensity provides effectiveDensity) {
                when (val state = overlayState) {
                    is OverlayState.Configuring -> {
                        // Load cached variable values for this macro
                        var cachedValues by androidx.compose.runtime.remember { 
                            androidx.compose.runtime.mutableStateOf<Map<String, String>>(emptyMap()) 
                        }
                        // Load cached loop config values for this macro
                        var cachedLoopValues by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf<Map<String, String>>(emptyMap())
                        }
                        // Use null to indicate "not loaded yet", empty set means "user closed all"
                        var expandedGroups by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf<Set<String?>?>(null)
                        }
                        // Loading state for presets
                        var isLoadingPresets by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf(true)
                        }
                        // Saving/deleting state for presets
                        var isSavingPreset by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf(false)
                        }
                        // Collect presets from repository
                        val presets by settingsRepository.getPresetsForMacro(state.macro.id)
                            .collectAsState(initial = emptyList())
                        
                        androidx.compose.runtime.LaunchedEffect(state.macro.id) {
                            // Reaching this effect proves the Configuring
                            // branch actually composed (the panel is on
                            // screen); its absence after a "panel shown"
                            // line would isolate a composition failure.
                            OverlayDiagnostics.report(
                                "AutoMateVD variable panel composed: macro=${state.macro.id}"
                            )
                            cachedValues = settingsRepository.getCachedVariableValues(state.macro.id)
                            cachedLoopValues = settingsRepository.getCachedLoopConfig(state.macro.id)
                            val loaded = settingsRepository.getExpandedVariableGroups(state.macro.id)
                            // If nothing was saved before, use null to trigger default (all expanded)
                            // If saved as empty, it means user intentionally closed all
                            expandedGroups = if (loaded.isEmpty()) null else loaded
                            // Sync presets from cloud
                            isLoadingPresets = true
                            settingsRepository.syncPresets(state.macro.id)
                            isLoadingPresets = false
                        }
                        
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center
                        ) {
                            RuntimeVariablePanel(
                                variables = state.macro.variables,
                                variableGroupOrder = state.macro.variableGroupOrder,
                                loopConfig = state.macro.loopConfig,
                                macroName = state.macro.name,
                                cachedValues = cachedValues,
                                cachedLoopValues = cachedLoopValues,
                                expandedGroups = expandedGroups,
                                onExpandedGroupsChange = { newExpanded ->
                                    expandedGroups = newExpanded
                                    lifecycleScope.launch {
                                        settingsRepository.setExpandedVariableGroups(state.macro.id, newExpanded)
                                    }
                                },
                                // Preset support
                                presets = presets,
                                isLoadingPresets = isLoadingPresets,
                                isSavingPreset = isSavingPreset,
                                onLoadPreset = { preset ->
                                    Timber.d("Loading preset: ${preset.name}")
                                    // Update cached values to trigger UI refresh
                                    cachedValues = preset.values
                                },
                                onSavePreset = { name, values, tableNextRows ->
                                    Timber.d("Saving preset: $name")
                                    isSavingPreset = true
                                    lifecycleScope.launch {
                                        val newPreset = VariablePreset(
                                            id = "", // Will be generated
                                            macroId = state.macro.id,
                                            name = name,
                                            values = values,
                                            tableNextRows = tableNextRows,
                                            createdAt = 0L, // Will be set
                                            updatedAt = 0L  // Will be set
                                        )
                                        settingsRepository.savePreset(newPreset).onSuccess {
                                            Timber.d("Preset saved: ${it.name}")
                                        }.onFailure { e ->
                                            Timber.e(e, "Failed to save preset")
                                        }
                                        isSavingPreset = false
                                    }
                                },
                                onDeletePreset = { preset ->
                                    Timber.d("Deleting preset: ${preset.name}")
                                    isSavingPreset = true
                                    lifecycleScope.launch {
                                        settingsRepository.deletePreset(preset.id, state.macro.id).onSuccess {
                                            Timber.d("Preset deleted: ${preset.name}")
                                        }.onFailure { e ->
                                            Timber.e(e, "Failed to delete preset")
                                        }
                                        isSavingPreset = false
                                    }
                                },
                                onRun = { variables, tableNextRowOverrides, runtimeLoopConfig ->
                                    Timber.d("User clicked Run with variables: $variables, tableNextRowOverrides: $tableNextRowOverrides, loopConfig: $runtimeLoopConfig, groupThreshold: $currentGroupThreshold, sourceScreen: ${sourceScreenWidth}x${sourceScreenHeight}, extraPostDelay: ${currentExtraPostDelay}ms")
                                    OverlayDiagnostics.report(
                                        "AutoMateVD variable panel run tapped: macro=${state.macro.id} variables=${variables.size}"
                                    )
                                    lifecycleScope.launch(runRegionContext()) {
                                        // Cache the variable values for next time
                                        settingsRepository.setCachedVariableValues(state.macro.id, variables)
                                        // Cache loop config for next time
                                        settingsRepository.setCachedLoopConfig(state.macro.id, mapOf(
                                            "loopCount" to runtimeLoopConfig.loopCount.toString(),
                                            "loopDelayMs" to runtimeLoopConfig.loopDelayMs.toString()
                                        ))
                                        
                                        // Apply tableNextRow overrides before execution
                                        val updatedMacro = if (tableNextRowOverrides.isNotEmpty()) {
                                            val updatedVariables = state.macro.variables.map { variable ->
                                                tableNextRowOverrides[variable.name]?.let { nextRow ->
                                                    // Also persist to repository
                                                    macroRepository.updateTableNextRow(state.macro.id, variable.name, nextRow)
                                                    variable.copy(tableNextRow = nextRow)
                                                } ?: variable
                                            }
                                            state.macro.copy(variables = updatedVariables)
                                        } else {
                                            state.macro
                                        }
                                        
                                        // Apply runtime loop configuration
                                        val finalMacro = updatedMacro.copy(loopConfig = runtimeLoopConfig)
                                        
                                        _overlayState.value = OverlayState.Running
                                        overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                                        reportExecutionStart(finalMacro)
                                        executionEngine.executeMacro(finalMacro, variables, currentGroupThreshold, sourceScreenWidth, sourceScreenHeight, currentExtraPostDelay)
                                    }
                                },
                                onCancel = {
                                    OverlayDiagnostics.report(
                                        "AutoMateVD variable panel hidden: macro=${state.macro.id} (cancel)"
                                    )
                                    // Go back to Idle state instead of closing
                                    _overlayState.value = OverlayState.Idle
                                    overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.COLLAPSED)
                                }
                            )
                        }
                    }
                    is OverlayState.Running, OverlayState.Idle -> {
                        Box(
                            modifier = Modifier.pointerInput(Unit) {
                                detectDragGestures(
                                    onDragEnd = {
                                        overlayWindowManager.snapToEdge()
                                        overlayWindowManager.savePosition()
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    overlayWindowManager.move(dragAmount.x.toInt(), dragAmount.y.toInt())
                                }
                            }
                        ) {
                            ExecutionControls(
                                executionState = executionState,
                                onPlay = {
                                    Timber.d("Play clicked")
                                    val macro = currentMacro
                                    OverlayDiagnostics.report(
                                        "AutoMateVD execution control play tapped: " +
                                            "macro=${macro?.id ?: "null"} engineState=${executionState.javaClass.simpleName}"
                                    )
                                    if (macro == null) {
                                        // Used to be a silent no-op: the tap
                                        // looked completely dead in the field.
                                        Timber.w("Play clicked with no current macro - ignoring")
                                    } else {
                                        // Open the variable panel IMMEDIATELY
                                        // with the cached macro. The panel
                                        // used to open only after an async
                                        // DB reload finished, so any failure
                                        // or stall in that reload silently
                                        // swallowed the tap and the panel
                                        // never appeared.
                                        _overlayState.value = OverlayState.Configuring(macro)
                                        overlayWindowManager.setWindowMode(OverlayWindowManager.WindowMode.EXPANDED)
                                        OverlayDiagnostics.report(
                                            "AutoMateVD variable panel shown: macro=${macro.id}"
                                        )
                                        // Reload the macro from DB in the
                                        // background to pick up the latest
                                        // tableNextRow values; swap it in
                                        // only if it actually changed, and
                                        // never let a reload failure close
                                        // or block the already-open panel.
                                        lifecycleScope.launch {
                                            try {
                                                val freshMacro = macroRepository.getMacroById(macro.id) ?: macro
                                                if (freshMacro != macro) {
                                                    currentMacro = freshMacro
                                                    val current = _overlayState.value
                                                    if (current is OverlayState.Configuring &&
                                                        current.macro.id == macro.id
                                                    ) {
                                                        _overlayState.value = OverlayState.Configuring(freshMacro)
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                Timber.e(e, "Failed to reload macro for variable panel")
                                                OverlayDiagnostics.report(
                                                    "AutoMateVD variable panel macro reload FAILED: macro=${macro.id} (${e.javaClass.simpleName}: ${e.message})"
                                                )
                                            }
                                        }
                                    }
                                },
                                onPause = {
                                    Timber.d("Pause clicked")
                                    OverlayDiagnostics.report("AutoMateVD execution control pause tapped")
                                    executionEngine.pause()
                                },
                                onResume = {
                                    Timber.d("Resume clicked")
                                    OverlayDiagnostics.report("AutoMateVD execution control resume tapped")
                                    executionEngine.resume()
                                },
                                onStop = {
                                    Timber.d("Stop clicked - stopping execution but keeping overlay")
                                    OverlayDiagnostics.report("AutoMateVD execution control stop tapped")
                                    executionEngine.stop()
                                    // Stay in Running state so user can click Play again
                                },
                                onKill = {
                                    Timber.d("Kill clicked - closing overlay")
                                    OverlayDiagnostics.report("AutoMateVD execution control kill tapped")
                                    executionEngine.stop()
                                    stopSelf()
                                },
                                onExpandedChanged = { expanded ->
                                    OverlayDiagnostics.report(
                                        "AutoMateVD execution control floating button tapped: expanded=$expanded " +
                                            "overlayState=${overlayState.javaClass.simpleName} " +
                                            "engineState=${executionState.javaClass.simpleName} " +
                                            "macro=${currentMacro?.id ?: "null"}"
                                    )
                                }
                            )
                        }
                    }
                    OverlayState.Loading -> {
                        // Optional: Show loading spinner
                    }
                }
                }
            }
        }

        overlayWindowManager.addView(composeView!!)
    }

    private fun createNotification(): Notification {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_execution_title))
            .setContentText(getString(R.string.notification_execution_text))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_execution_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_execution_desc)
                setShowBadge(false)
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }
}
