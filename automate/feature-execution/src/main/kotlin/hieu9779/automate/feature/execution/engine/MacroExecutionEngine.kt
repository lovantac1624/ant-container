package hieu9779.automate.feature.execution.engine

import android.content.Context
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.executor.RegionCoroutineContext
import hieu9779.automate.core.domain.logging.DetectLogLines
import hieu9779.automate.core.domain.logging.DetectionDiagnostics
import hieu9779.automate.core.domain.model.*
import hieu9779.automate.core.domain.repository.ExecutionFailureLogger
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import hieu9779.automate.core.domain.repository.FailureStopReason
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import hieu9779.automate.feature.execution.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.system.measureTimeMillis

/**
 * Core execution engine for running macros.
 * 
 * Refactored to delegate responsibilities:
 * - LoopController: Loop iteration tracking and navigation
 * - ExecutionMonitorCoordinator: System monitoring (accessibility, orientation, memory)
 * - PauseResumeManager: Pause/resume state machine
 * - ExecutionConfig: Centralized configuration constants
 */
class MacroExecutionEngine(
    private val context: Context,
    private val actionExecutor: ActionExecutor,
    private val macroRepository: MacroRepository,
    private val executionRecordRepository: ExecutionRecordRepository,
    private val monitorCoordinator: ExecutionMonitorCoordinator,
    private val conditionEvaluator: ConditionEvaluator,
    private val loopController: LoopController = LoopController(),
    private val pauseResumeManager: PauseResumeManager = PauseResumeManager(),
    private val executionFailureLogger: ExecutionFailureLogger? = null,
    private val screenshotProvider: ScreenshotProvider? = null,
    private val tableProgressCallback: TableProgressCallback? = null,
    private val analyticsTracker: AnalyticsTracker? = null,
    /**
     * Multi-instance support: when non-null, this engine instance is bound to
     * that Ant Container Virtual Display region for its whole run. The binding
     * is carried in this engine's own coroutine scope (and by the caller's
     * launch context) so capture/gesture layers route to this region even if
     * the Studio's selected region changes mid-run. Engines are created per
     * instance (Koin factory), so per-run fields below are never shared.
     */
    val boundRegionId: Int? = null
) : MacroEngine {

    private val regionContext: kotlin.coroutines.CoroutineContext =
        boundRegionId?.let { RegionCoroutineContext(it) } ?: kotlin.coroutines.EmptyCoroutineContext

    private var executionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + regionContext)
    
    private val _executionState = MutableStateFlow<ExecutionState>(ExecutionState.Idle)
    override val executionState: StateFlow<ExecutionState> = _executionState.asStateFlow()
    
    private var currentExecutionJob: Job? = null
    
    /** Flag to signal immediate cancellation - checked frequently during execution */
    private val cancellationRequested = AtomicBoolean(false)
    
    /** Group-level threshold override (highest priority) */
    private var currentGroupThreshold: Float? = null
    
    /** Source screen dimensions for cross-device coordinate scaling */
    private var currentSourceScreenWidth: Int? = null
    private var currentSourceScreenHeight: Int? = null
    
    /** Extra post delay to add after each action (for slower devices) */
    private var currentExtraPostDelay: Long = 0L
    
    /** Set to "retry" when triggered by FCM remote retry, null otherwise */
    override var triggeredBy: String? = null
    
    /** Current execution info for error logging */
    private var currentExecutionInfo: ExecutionInfo? = null
    
    /** Flattened total actions (resolves RunMacro to sub-macro actions recursively) */
    private var flattenedTotalActions: Int = 0
    
    /** Global action index across parent + sub-macro boundaries */
    private val globalActionIndex = AtomicInteger(0)
    
    /**
     * Execute a macro by ID
     */
    override suspend fun executeMacro(
        macroId: String, 
        runtimeVariables: Map<String, String>,
        groupThresholdOverride: Float?,
        sourceScreenWidth: Int?,
        sourceScreenHeight: Int?,
        extraPostDelay: Long
    ): MacroExecutionResult {
        val macro = macroRepository.getMacroById(macroId)
            ?: throw IllegalArgumentException(context.getString(R.string.engine_error_macro_not_found, macroId))
        
        if (!macro.isEnabled) {
            throw IllegalStateException(context.getString(R.string.engine_error_macro_disabled, macro.name))
        }
        
        if (macro.actions.isEmpty()) {
            throw IllegalStateException(context.getString(R.string.engine_error_macro_no_actions, macro.name))
        }
        
        return executeMacro(macro, runtimeVariables, groupThresholdOverride, sourceScreenWidth, sourceScreenHeight, extraPostDelay)
    }
    
    /**
     * Execute a macro object
     */
    override suspend fun executeMacro(
        macro: Macro, 
        runtimeVariables: Map<String, String>,
        groupThresholdOverride: Float?,
        sourceScreenWidth: Int?,
        sourceScreenHeight: Int?,
        extraPostDelay: Long
    ): MacroExecutionResult {
        if (isExecuting()) {
            throw IllegalStateException(context.getString(R.string.engine_error_execution_in_progress))
        }
        currentGroupThreshold = groupThresholdOverride
        currentSourceScreenWidth = sourceScreenWidth
        currentSourceScreenHeight = sourceScreenHeight
        currentExtraPostDelay = extraPostDelay
        Timber.d("MacroExecutionEngine.executeMacro: groupThreshold=$currentGroupThreshold, sourceScreen=${sourceScreenWidth}x${sourceScreenHeight}, extraPostDelay=${extraPostDelay}ms")
        return executeMacroInternal(macro, false, runtimeVariables)
    }

    private suspend fun executeMacroInternal(
        macro: Macro, 
        isSubMacro: Boolean, 
        runtimeVariables: Map<String, String> = emptyMap()
    ): MacroExecutionResult {
        Timber.i("EXEC: Starting '${macro.name}' (${macro.actions.size} actions) region=${boundRegionId ?: "main"}")
        
        val actionResults = mutableListOf<ActionResult>()
        var currentActionIndex = 0
        val executionStartTime = System.currentTimeMillis()
        
        if (!isSubMacro) {
            pauseResumeManager.reset()
            loopController.reset()
            cancellationRequested.set(false)  // Reset cancellation flag for new execution
            
            // Track execution started
            analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_STARTED, mapOf(
                AnalyticsParams.MACRO_ID to macro.id,
                AnalyticsParams.MACRO_NAME to macro.name,
                AnalyticsParams.ACTION_COUNT to macro.actions.size,
                AnalyticsParams.LOOP_COUNT to macro.loopConfig.loopCount,
                AnalyticsParams.IS_GROUP_RUN to (currentGroupThreshold != null)
            ))
            
            // Calculate flattened total (resolves RunMacro sub-flows)
            flattenedTotalActions = calculateFlattenedTotal(macro)
            globalActionIndex.set(0)
            Timber.i("EXEC: Flattened total actions = $flattenedTotalActions (raw = ${macro.actions.size})")
            
            // Initialize execution info for error logging
            currentExecutionInfo = ExecutionInfo(
                macroId = macro.id,
                macroName = macro.name,
                currentActionIndex = 0,
                currentActionName = macro.actions.firstOrNull()?.let { it::class.simpleName },
                totalActions = flattenedTotalActions,
                executedActions = 0,
                startTimeMs = executionStartTime,
                triggeredBy = triggeredBy
            )
        }
        var executionError: ExecutionException? = null
        
        val executionContext = createExecutionContext(
            macro, 
            runtimeVariables,
            currentSourceScreenWidth,
            currentSourceScreenHeight
        )
        
        val totalExecutionTime = measureTimeMillis {
            try {
                if (!isSubMacro) startMonitoring()
                
                val deferred = executionScope.async {
                    executeMainLoop(macro, executionContext, actionResults, isSubMacro) { index ->
                        currentActionIndex = index
                        // Update execution info for error logging
                        if (!isSubMacro) {
                            val currentAction = macro.actions.getOrNull(index)
                            currentExecutionInfo = currentExecutionInfo?.copy(
                                currentActionIndex = index,
                                currentActionName = currentAction?.let { it::class.simpleName },
                                executedActions = index
                            )
                        }
                    }
                }
                
                currentExecutionJob = deferred
                deferred.await()
                
            } catch (e: CancellationException) {
                Timber.d("Execution cancelled")
                if (!isSubMacro) {
                    analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_STOPPED, mapOf(
                        AnalyticsParams.MACRO_ID to macro.id,
                        AnalyticsParams.STOP_REASON to "user",
                        AnalyticsParams.PROGRESS_PERCENT to if (macro.actions.isNotEmpty()) (currentActionIndex * 100 / macro.actions.size) else 0
                    ))
                }
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Execution failed with exception")
                executionError = if (e is ExecutionException) e else ExecutionException("Unexpected error: ${e.message}")
            } finally {
                if (!isSubMacro) {
                    stopMonitoring()
                    currentExecutionJob = null
                    currentExecutionInfo = null
                }
            }
        }

        if (!isSubMacro) {
            // One-line detection tally for the diagnostics log: proves
            // from a field log whether recognition actually matched
            // during this run, without reading every per-action line.
            val stats = executionContext.detectionStats
            if (stats.searches > 0) {
                DetectionDiagnostics.report(
                    DetectLogLines.summary(
                        macroId = macro.id,
                        regionId = executionContext.regionId ?: boundRegionId,
                        searches = stats.searches,
                        found = stats.found,
                        missed = stats.missed,
                        elapsedMs = totalExecutionTime
                    )
                )
            }
        }

        return buildResult(macro, isSubMacro, executionError, currentActionIndex, totalExecutionTime, actionResults)
    }
    
    private fun createExecutionContext(
        macro: Macro, 
        runtimeVariables: Map<String, String>,
        sourceScreenWidth: Int? = null,
        sourceScreenHeight: Int? = null
    ): ExecutionContext {
        val mergedVariables = macro.variables.map { variable ->
            if (runtimeVariables.containsKey(variable.name)) {
                val newValue = runtimeVariables[variable.name] ?: variable.initialValue
                Timber.d("Overriding variable ${variable.name}: ${variable.initialValue} -> $newValue")
                
                // For TABLE variables, parse the JSON rows from newValue
                if (variable.type == VariableType.TABLE && newValue.isNotEmpty()) {
                    try {
                        val rows = kotlinx.serialization.json.Json.decodeFromString<List<TableRow>>(newValue)
                        Timber.d("Parsed ${rows.size} table rows for ${variable.name}")
                        variable.copy(tableRows = rows)
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to parse table rows for ${variable.name}, using original")
                        variable
                    }
                } else {
                    variable.copy(initialValue = newValue)
                }
            } else {
                variable
            }
        }
        return ExecutionContext(
            initialVariables = mergedVariables,
            sourceScreenWidth = sourceScreenWidth,
            sourceScreenHeight = sourceScreenHeight,
            regionId = boundRegionId
        )
    }
    
    private suspend fun executeMainLoop(
        macro: Macro,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>,
        isSubMacro: Boolean,
        onActionIndexChanged: (Int) -> Unit
    ) = coroutineScope {
        var loopIteration = 0
        val loopCount = macro.loopConfig.loopCount
        val isInfinite = LoopConfiguration.isInfinite(loopCount)
        
        // Check if this is an imported group run (main macro)
        // Imported groups have custom threshold or source screen dimensions set
        val isImportedGroupRun = !isSubMacro && (currentGroupThreshold != null || currentSourceScreenWidth != null)

        loop@ while (isActive && !cancellationRequested.get() && (isInfinite || loopIteration < loopCount)) {
            loopIteration++
            val iterationStartTime = System.currentTimeMillis()
            Timber.d("Starting loop iteration $loopIteration")
            
            // Reset action counter at start of each loop iteration
            // so progress shows within the current loop (not cumulative)
            globalActionIndex.set(0)
            
            // Check cancellation before loop delay
            if (cancellationRequested.get()) break@loop
            
            // Delay between loops (cancellable)
            if (loopIteration > 1 && macro.loopConfig.loopDelayMs > 0) {
                cancellableDelay(
                    totalMs = macro.loopConfig.loopDelayMs,
                    macroId = macro.id,
                    macroName = macro.name,
                    loopIteration = loopIteration,
                    loopCount = loopCount
                )
            }

            var index = 0
            var iterationCompleted = true
            while (index < macro.actions.size && !cancellationRequested.get()) {
                // Check cancellation at start of each action
                ensureActive()
                if (cancellationRequested.get()) {
                    iterationCompleted = false
                    break@loop
                }
                
                val action = macro.actions[index]
                onActionIndexChanged(index)
                
                // Update state
                updateRunningState(macro, index, action, loopIteration, loopCount)
                
                // Handle pause if requested (also check cancellation)
                if (pauseResumeManager.isPauseRequested && !cancellationRequested.get()) {
                    handlePause(macro, index, loopIteration, loopCount)
                    // After resume, check if cancelled during pause
                    if (cancellationRequested.get()) {
                        iterationCompleted = false
                        break@loop
                    }
                    updateRunningState(macro, index, action, loopIteration, loopCount)
                }

                // Apply action delay (cancellable - responds to stop/pause immediately)
                if (action.delay > 0 && !cancellationRequested.get()) {
                    Timber.d("Waiting ${action.delay}ms before action $index")
                    cancellableDelay(action.delay)
                }

                // Process action
                val actionProcessResult = processAction(
                    action, macro, index, loopIteration, 
                    executionContext, actionResults, isSubMacro
                )
                
                // Increment global counter for non-RunMacro actions
                // (RunMacro sub-actions increment their own)
                if (action !is MacroAction.RunMacro) {
                    globalActionIndex.incrementAndGet()
                }
                
                when (actionProcessResult) {
                    is ActionProcessResult.Continue -> {
                        index++
                    }
                    is ActionProcessResult.JumpTo -> {
                        index = actionProcessResult.targetIndex
                    }
                    is ActionProcessResult.BreakLoop -> {
                        iterationCompleted = false
                        break@loop
                    }
                }
            }
            
            // For imported groups: log each iteration completion (per-iteration notification)
            // This enables "10 loops = 10 notifications" behavior for pain point macros
            if (iterationCompleted && isImportedGroupRun) {
                val iterationTimeMs = System.currentTimeMillis() - iterationStartTime
                logIterationComplete(
                    macro = macro,
                    iterationTimeMs = iterationTimeMs,
                    currentIteration = loopIteration,
                    totalIterations = if (isInfinite) -1 else loopCount
                )
            }
        }
    }
    
    private suspend fun processAction(
        action: MacroAction,
        macro: Macro,
        index: Int,
        loopIteration: Int,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>,
        isSubMacro: Boolean
    ): ActionProcessResult {
        
        // Check conditions (Skip for LoopEnd as it has its own logic)
        if (action !is MacroAction.LoopEnd && action.conditions.isNotEmpty()) {
            val conditionResult = checkConditions(action, macro, index, executionContext, actionResults)
            if (conditionResult != null) return conditionResult
        }

        // Handle special actions
        return when (action) {
            is MacroAction.EndMacro -> {
                Timber.d("EndMacro action encountered. Stopping execution successfully.")
                actionResults.add(ActionResult.Success(action, 0))
                ActionProcessResult.BreakLoop
            }
            
            is MacroAction.LoopStart -> {
                loopController.initializeLoop(action.loopId)
                ActionProcessResult.Continue
            }
            
            is MacroAction.LoopTable -> {
                processLoopTable(action, macro, index, loopIteration, executionContext, actionResults)
            }
            
            is MacroAction.LoopEnd -> {
                processLoopEnd(action, macro, executionContext, actionResults)
            }
            
            is MacroAction.RunMacro -> {
                processRunMacro(action, macro, executionContext, actionResults, isSubMacro)
            }

            is MacroAction.Label -> {
                // No-op marker; GoTo targets resolve to this index and the
                // main loop advances past it.
                actionResults.add(ActionResult.Success(action, 0))
                ActionProcessResult.Continue
            }

            is MacroAction.GoTo -> {
                val labelIndex = LabelResolver.findLabelIndex(macro.actions, action.label)
                if (labelIndex == -1) {
                    Timber.e("GoTo: label '${action.label}' not found in macro '${macro.name}'")
                    actionResults.add(ActionResult.Failure(action, "Label '${action.label}' not found", 0))
                    if (macro.loopConfig.stopOnError) {
                        throw ExecutionException("GoTo label not found: '${action.label}'")
                    }
                    ActionProcessResult.Continue
                } else {
                    // Note: like the loop jumps, there is no extra tight-loop
                    // safeguard here beyond the engine's existing protections
                    // (cancellation, pause, and the macro-level loop config) —
                    // a GoTo cycle with no Wait behaves exactly like an
                    // unbounded LoopStart/LoopEnd cycle.
                    Timber.d("GoTo: jumping to label '${action.label}' at index $labelIndex")
                    actionResults.add(ActionResult.Success(action, 0))
                    ActionProcessResult.JumpTo(labelIndex)
                }
            }
            
            else -> {
                // Execute regular action
                executeRegularAction(action, macro, index, loopIteration, executionContext, actionResults)
            }
        }
    }
    
    private suspend fun checkConditions(
        action: MacroAction,
        macro: Macro,
        index: Int,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>
    ): ActionProcessResult? {
        Timber.d("Checking ${action.conditions.size} conditions for action $index (retry: ${action.conditionRetryCount}, interval: ${action.conditionRetryInterval}ms)")
        // Use batch evaluation for better performance (shared screen capture)
        val allConditionsMet = conditionEvaluator.evaluateBatch(
            conditions = action.conditions,
            logicType = hieu9779.automate.core.domain.executor.BatchLogicType.AND,
            retryCount = action.conditionRetryCount,
            retryInterval = action.conditionRetryInterval,
            context = executionContext,
            groupThresholdOverride = currentGroupThreshold
        )
        
        if (!allConditionsMet) {
            Timber.d("Skipping action $index: Conditions not met")
            actionResults.add(ActionResult.Skipped(action))
            
            // Special handling for LoopStart: Skip to LoopEnd
            if (action is MacroAction.LoopStart) {
                val loopEndIndex = loopController.findMatchingLoopEnd(action, macro, index)
                if (loopEndIndex != -1) {
                    Timber.d("LoopStart condition failed. Jumping to LoopEnd at $loopEndIndex")
                    return ActionProcessResult.JumpTo(loopEndIndex + 1)
                }
            }
            return ActionProcessResult.Continue
        }
        return null // Conditions met, continue processing
    }
    
    private suspend fun processLoopTable(
        action: MacroAction.LoopTable,
        macro: Macro,
        index: Int,
        outerLoopIteration: Int,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>
    ): ActionProcessResult {
        // Find the matching LoopEnd
        val loopEndIndex = loopController.findMatchingLoopEndByLoopId(action.loopId, macro, index)
        if (loopEndIndex == -1) {
            Timber.e("No matching LoopEnd found for LoopTable ${action.loopId}")
            actionResults.add(ActionResult.Failure(action, "No matching LoopEnd found", 0))
            return ActionProcessResult.Continue
        }
        
        // Check if this is first time entering the loop
        val isFirstEntry = !loopController.isTableLoop(action.loopId)
        
        if (isFirstEntry) {
            // Only use tableNextRow for auto-resume on the FIRST outer loop iteration.
            // On subsequent outer loop iterations, always start from row 0 so the
            // table is fully re-processed each time.
            val startRow = if (outerLoopIteration == 1) {
                val tableVariable = macro.variables.find { it.name == action.tableVariable }
                tableVariable?.tableNextRow ?: 0
            } else {
                0
            }
            
            // First time - initialize the loop with start row
            val initialized = loopController.initializeTableLoop(action, executionContext, startRow)
            if (!initialized) {
                // Table is empty - skip the loop entirely
                Timber.d("LoopTable ${action.loopId}: Table empty, skipping loop")
                return ActionProcessResult.JumpTo(loopEndIndex + 1)
            }
        }
        // Note: When returning from LoopEnd, the index was already advanced there
        // So we just need to check if there are more rows to process
        
        // Check if there are rows to process
        if (!loopController.tableLoopHasMoreRows(action.loopId)) {
            // No more rows - exit the loop
            Timber.d("LoopTable ${action.loopId}: No more rows, exiting loop")
            loopController.cleanupTableLoop(action.loopId, executionContext)
            return ActionProcessResult.JumpTo(loopEndIndex + 1)
        }
        
        // Process the current iteration (sets up current row in context)
        loopController.processTableLoopIteration(action.loopId, executionContext)
        Timber.d("LoopTable ${action.loopId}: Processing row")
        
        actionResults.add(ActionResult.Success(action, 0))
        return ActionProcessResult.Continue
    }
    
    private suspend fun processLoopEnd(
        action: MacroAction.LoopEnd,
        macro: Macro,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>
    ): ActionProcessResult {
        // Check if this is a TABLE loop
        if (loopController.isTableLoop(action.loopStartId)) {
            return processTableLoopEnd(action, macro, executionContext, actionResults)
        }
        
        // Regular loop - Check loop conditions (While True) - use batch evaluation
        val shouldLoop = conditionEvaluator.evaluateBatch(
            conditions = action.conditions,
            logicType = hieu9779.automate.core.domain.executor.BatchLogicType.AND,
            retryCount = action.conditionRetryCount,
            retryInterval = action.conditionRetryInterval,
            context = executionContext,
            groupThresholdOverride = currentGroupThreshold
        )
        
        if (!shouldLoop) {
            Timber.d("Loop conditions not met. Exiting loop.")
            loopController.resetLoopCounter(action.loopStartId)
            return ActionProcessResult.Continue
        }
        
        return when (val result = loopController.processLoopEnd(action, macro)) {
            is LoopController.LoopJumpResult.JumpToStart -> ActionProcessResult.JumpTo(result.actionIndex)
            is LoopController.LoopJumpResult.ExitLoop -> ActionProcessResult.Continue
        }
    }
    
    private suspend fun processTableLoopEnd(
        action: MacroAction.LoopEnd,
        macro: Macro,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>
    ): ActionProcessResult {
        val loopId = action.loopStartId.trim()
        val tableVariable = loopController.getTableLoopVariable(loopId)
        val completedRowIndex = loopController.getCurrentRowIndex(loopId)
        
        // TABLE loop - jump back to LoopTable action which will handle advancing/exiting
        // Note: cleanupTableLoop is already called inside processTableLoopEnd when ExitLoop
        return when (val result = loopController.processTableLoopEnd(action, macro, executionContext)) {
            is LoopController.LoopJumpResult.JumpToStart -> {
                // Row completed successfully, persist progress for auto-resume
                val nextRowIndex = loopController.getCurrentRowIndex(loopId)
                if (tableVariable != null && tableProgressCallback != null) {
                    tableProgressCallback.onTableRowCompleted(
                        macroId = macro.id,
                        variableName = tableVariable,
                        completedRowIndex = completedRowIndex,
                        nextRowIndex = nextRowIndex
                    )
                }
                ActionProcessResult.JumpTo(result.actionIndex)
            }
            is LoopController.LoopJumpResult.ExitLoop -> {
                // All rows completed, reset progress for next execution
                if (tableVariable != null && tableProgressCallback != null) {
                    tableProgressCallback.onTableLoopCompleted(
                        macroId = macro.id,
                        variableName = tableVariable
                    )
                }
                ActionProcessResult.Continue
            }
        }
    }
    
    private suspend fun processRunMacro(
        action: MacroAction.RunMacro,
        macro: Macro,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>,
        isSubMacro: Boolean
    ): ActionProcessResult {
        Timber.d("Executing sub-macro: ${action.macroId}")
        
        val subMacro = macroRepository.getMacroById(action.macroId)
        if (subMacro == null) {
            Timber.e("Sub-macro not found: ${action.macroId}")
            actionResults.add(ActionResult.Failure(action, "Sub-macro not found", 0))
            if (macro.loopConfig.stopOnError) {
                throw ExecutionException("Sub-macro not found: ${action.macroId}")
            }
            return ActionProcessResult.Continue
        }

        // Map arguments with conditional logic support
        val subMacroVariables = subMacro.variables.map { variable ->
            // 1. Check conditional arguments first (higher priority)
            val conditionalArg = action.conditionalArguments[variable.name]
            if (conditionalArg != null && conditionalArg.conditions.isNotEmpty()) {
                val resolvedValue = evaluateConditionalArgument(conditionalArg, executionContext)
                if (resolvedValue != null) {
                    Timber.d("Conditional argument '${variable.name}' resolved to: $resolvedValue")
                    return@map variable.copy(initialValue = resolveArgumentValue(resolvedValue, executionContext, variable.initialValue))
                }
                // No condition matched, fall through to simple arguments or default
            }
            
            // 2. Check simple arguments (backward compatible)
            val argValue = action.arguments[variable.name]
            if (argValue != null) {
                return@map variable.copy(initialValue = resolveArgumentValue(argValue, executionContext, variable.initialValue))
            }
            
            // 3. No argument provided, use default value
            variable
        }
        
        val macroToRun = subMacro.copy(variables = subMacroVariables)
        val subResult = executeMacroInternal(macroToRun, true)
        
        if (subResult.success) {
            actionResults.add(ActionResult.Success(action, subResult.executionTimeMs))
        } else {
            val errorMsg = subResult.errorMessage ?: "Unknown error"
            actionResults.add(ActionResult.Failure(action, "Sub-macro failed: $errorMsg", subResult.executionTimeMs))
            if (macro.loopConfig.stopOnError) {
                throw ExecutionException("Sub-macro failed: $errorMsg")
            }
        }
        
        return ActionProcessResult.Continue
    }
    
    /**
     * Resolve an argument value, handling variable references ({varName}).
     */
    private fun resolveArgumentValue(
        value: String, 
        executionContext: ExecutionContext, 
        defaultValue: String
    ): String {
        return if (value.startsWith("{") && value.endsWith("}")) {
            val parentVarName = value.substring(1, value.length - 1)
            val parentValue = executionContext.getVariable(parentVarName)
            parentValue?.toString() ?: defaultValue
        } else {
            value
        }
    }
    
    /**
     * Evaluate conditional argument - returns the first matching condition's resultValue, or null if no match.
     */
    private fun evaluateConditionalArgument(
        conditionalArg: ConditionalArgument,
        executionContext: ExecutionContext
    ): String? {
        for (condition in conditionalArg.conditions) {
            val sourceValue = executionContext.getVariable(condition.sourceVariable)?.toString() ?: ""
            val matches = evaluateArgumentCondition(sourceValue, condition.operator, condition.compareValue)
            Timber.d("Condition: '$sourceValue' ${condition.operator} '${condition.compareValue}' = $matches")
            if (matches) {
                // Check if this condition has a nested switch
                val switchVar = condition.switchVariable
                if (switchVar != null && condition.switchCases.isNotEmpty()) {
                    val switchValue = executionContext.getVariable(switchVar)?.toString() ?: ""
                    Timber.d("Switch on '$switchValue' (from $switchVar)")
                    
                    // Find matching case
                    for (case in condition.switchCases) {
                        if (switchValue == case.caseValue) {
                            Timber.d("Switch case matched: '${case.caseValue}' -> '${case.resultValue}'")
                            return case.resultValue
                        }
                    }
                    
                    // No case matched, use switchDefault or fallback to resultValue
                    val defaultValue = condition.switchDefault ?: condition.resultValue
                    Timber.d("Switch no match, using default: '$defaultValue'")
                    return defaultValue.ifEmpty { null }
                }
                
                // Simple mode - just return resultValue
                return condition.resultValue
            }
        }
        return null
    }
    
    /**
     * Evaluate a single argument condition.
     */
    private fun evaluateArgumentCondition(
        sourceValue: String,
        operator: ArgumentOperator,
        compareValue: String
    ): Boolean {
        return when (operator) {
            ArgumentOperator.EQUALS -> sourceValue == compareValue
            ArgumentOperator.NOT_EQUALS -> sourceValue != compareValue
            ArgumentOperator.GREATER_THAN -> {
                val src = sourceValue.toDoubleOrNull() ?: return false
                val cmp = compareValue.toDoubleOrNull() ?: return false
                src > cmp
            }
            ArgumentOperator.LESS_THAN -> {
                val src = sourceValue.toDoubleOrNull() ?: return false
                val cmp = compareValue.toDoubleOrNull() ?: return false
                src < cmp
            }
            ArgumentOperator.GREATER_THAN_OR_EQUALS -> {
                val src = sourceValue.toDoubleOrNull() ?: return false
                val cmp = compareValue.toDoubleOrNull() ?: return false
                src >= cmp
            }
            ArgumentOperator.LESS_THAN_OR_EQUALS -> {
                val src = sourceValue.toDoubleOrNull() ?: return false
                val cmp = compareValue.toDoubleOrNull() ?: return false
                src <= cmp
            }
            ArgumentOperator.CONTAINS -> sourceValue.contains(compareValue, ignoreCase = true)
            ArgumentOperator.STARTS_WITH -> sourceValue.startsWith(compareValue, ignoreCase = true)
            ArgumentOperator.ENDS_WITH -> sourceValue.endsWith(compareValue, ignoreCase = true)
        }
    }
    
    private suspend fun executeRegularAction(
        action: MacroAction,
        macro: Macro,
        index: Int,
        loopIteration: Int,
        executionContext: ExecutionContext,
        actionResults: MutableList<ActionResult>
    ): ActionProcessResult {
        Timber.i("EXEC: Action ${index + 1}/${macro.actions.size}: ${action::class.simpleName}")
        
        val startTime = System.currentTimeMillis()
        val result = actionExecutor.executeAction(action, executionContext, currentGroupThreshold, currentExtraPostDelay)
        val duration = System.currentTimeMillis() - startTime
        actionResults.add(result)
        
        when (result) {
            is ActionResult.Success -> {
                Timber.i("EXEC: ✓ Action ${index + 1} OK (${duration}ms)")
            }
            is ActionResult.Skipped -> {
                Timber.i("EXEC: ↷ Action ${index + 1} skipped")
            }
            is ActionResult.Failure -> {
                Timber.e("EXEC: ✗ Action ${index + 1} FAILED: ${result.error}")
                if (macro.loopConfig.stopOnError) {
                    throw ExecutionException("Action failed: ${result.error}")
                }
            }
            is ActionResult.TemplateNotFound -> {
                Timber.w("EXEC: ⊘ Action ${index + 1} template NOT FOUND (${result.attempts} attempts)")
                analyticsTracker?.logEvent(AnalyticsEvents.TEMPLATE_NOT_FOUND, mapOf(
                    AnalyticsParams.MACRO_ID to macro.id,
                    AnalyticsParams.ACTION_INDEX to index,
                    AnalyticsParams.ACTION_TYPE to action::class.simpleName.orEmpty(),
                    AnalyticsParams.ATTEMPTS to result.attempts
                ))
                if (macro.loopConfig.stopOnError) {
                    throw ExecutionException("Template not found after ${result.attempts} attempts")
                }
            }
        }
        
        return ActionProcessResult.Continue
    }
    
    private fun updateRunningState(macro: Macro, index: Int, action: MacroAction, loopIteration: Int, loopCount: Int) {
        _executionState.value = ExecutionState.Running(
            macroId = macro.id,
            macroName = macro.name,
            currentActionIndex = globalActionIndex.get(),
            totalActions = flattenedTotalActions,
            currentAction = action,
            currentLoop = loopIteration,
            totalLoops = loopCount
        )
    }
    
    private suspend fun handlePause(macro: Macro, index: Int, loopIteration: Int, loopCount: Int) {
        Timber.d("Execution paused at action $index (Loop $loopIteration)")
        
        pauseResumeManager.awaitResume(
            onPaused = {
                _executionState.value = ExecutionState.Paused(
                    macroId = macro.id,
                    macroName = macro.name,
                    pausedAtActionIndex = globalActionIndex.get(),
                    totalActions = flattenedTotalActions,
                    currentLoop = loopIteration,
                    totalLoops = loopCount
                )
            }
        )
    }
    
    private suspend fun buildResult(
        macro: Macro,
        isSubMacro: Boolean,
        executionError: ExecutionException?,
        currentActionIndex: Int,
        totalExecutionTime: Long,
        actionResults: List<ActionResult>
    ): MacroExecutionResult {
        if (executionError != null) {
            if (!isSubMacro) {
                _executionState.value = ExecutionState.Failed(
                    macroId = macro.id,
                    macroName = macro.name,
                    failedAtActionIndex = globalActionIndex.get(),
                    totalActions = flattenedTotalActions,
                    error = executionError.message ?: "Unknown error",
                    actionResult = actionResults.lastOrNull() as? ActionResult.Failure
                )
                
                // Track execution error
                analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_ERROR, mapOf(
                    AnalyticsParams.MACRO_ID to macro.id,
                    AnalyticsParams.ERROR_TYPE to (executionError.message?.take(100) ?: "unknown"),
                    AnalyticsParams.ACTION_INDEX to currentActionIndex,
                    AnalyticsParams.ACTION_TYPE to (macro.actions.getOrNull(currentActionIndex)?.let { it::class.simpleName } ?: "unknown"),
                    AnalyticsParams.DURATION_MS to totalExecutionTime
                ))
                
                // Log failure to server (only for main macro, not sub-macros)
                logExecutionFailure(
                    macro = macro,
                    executionError = executionError,
                    currentActionIndex = currentActionIndex,
                    totalExecutionTime = totalExecutionTime,
                    actionResults = actionResults
                )
            }
            
            val result = MacroExecutionResult.failure(
                macroId = macro.id,
                macroName = macro.name,
                totalActions = macro.actions.size,
                executedActions = currentActionIndex + 1,
                executionTimeMs = totalExecutionTime,
                actionResults = actionResults,
                errorMessage = executionError.message ?: "Unknown error"
            )
            
            if (!isSubMacro) saveExecutionRecord(result)
            return result
        }
        
        // Success
        if (!isSubMacro) {
            _executionState.value = ExecutionState.Completed(
                macroId = macro.id,
                macroName = macro.name,
                totalActions = flattenedTotalActions,
                executionTimeMs = totalExecutionTime,
                successfulActions = flattenedTotalActions
            )
            
            // Track execution completed
            val successCount = actionResults.count { it is ActionResult.Success }
            val failureCount = actionResults.count { it is ActionResult.Failure || it is ActionResult.TemplateNotFound }
            analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_COMPLETED, mapOf(
                AnalyticsParams.MACRO_ID to macro.id,
                AnalyticsParams.MACRO_NAME to macro.name,
                AnalyticsParams.SUCCESS to true,
                AnalyticsParams.DURATION_MS to totalExecutionTime,
                AnalyticsParams.TOTAL_ACTIONS to macro.actions.size,
                AnalyticsParams.SUCCESSFUL_ACTIONS to successCount,
                AnalyticsParams.FAILED_ACTIONS to failureCount
            ))
            
            // Log success to server (for Telegram success notifications)
            // Skip for imported groups since we already log per iteration
            val isImportedGroupRun = currentGroupThreshold != null || currentSourceScreenWidth != null
            if (!isImportedGroupRun) {
                logExecutionSuccess(
                    macro = macro,
                    totalExecutionTime = totalExecutionTime,
                    actionResults = actionResults
                )
            } else {
                // Reset triggeredBy for imported groups (since we don't call logExecutionSuccess at end)
                triggeredBy = null
            }
        }
        
        Timber.i("EXEC: Completed '${macro.name}' in ${totalExecutionTime}ms")
        
        val result = MacroExecutionResult.success(
            macroId = macro.id,
            macroName = macro.name,
            totalActions = macro.actions.size,
            executionTimeMs = totalExecutionTime,
            actionResults = actionResults
        )
        
        if (!isSubMacro) saveExecutionRecord(result)
        return result
    }
    
    private suspend fun saveExecutionRecord(result: MacroExecutionResult) {
        executionRecordRepository.insertRecord(
            ExecutionRecord.fromExecutionResult(
                result = result,
                deviceModel = android.os.Build.MODEL,
                androidVersion = android.os.Build.VERSION.RELEASE
            )
        )
    }
    
    /**
     * Log execution failure to monitoring server.
     * Captures screenshot and sends error details for analysis.
     */
    private suspend fun logExecutionFailure(
        macro: Macro,
        executionError: ExecutionException,
        currentActionIndex: Int,
        totalExecutionTime: Long,
        actionResults: List<ActionResult>
    ) {
        try {
            val failedAction = macro.actions.getOrNull(currentActionIndex)
            val stackTrace = StringWriter().apply {
                executionError.printStackTrace(PrintWriter(this))
            }.toString()
            
            // Check if this is an imported group run
            val isImportedGroupRun = currentGroupThreshold != null || currentSourceScreenWidth != null
            
            executionFailureLogger?.logFailure(
                macroId = macro.id,
                macroName = macro.name,
                stopReason = FailureStopReason.ERROR,
                errorMessage = executionError.message,
                stackTrace = stackTrace,
                failedActionIndex = currentActionIndex,
                failedActionName = failedAction?.let { it::class.simpleName },
                totalActions = macro.actions.size,
                executedActions = currentActionIndex + 1,
                executionTimeMs = totalExecutionTime,
                screenshotProvider = screenshotProvider,
                triggeredBy = triggeredBy,
                isImportedGroupRun = isImportedGroupRun
                // Note: iteration info not passed for failures since we don't track it in buildResult
            )
            triggeredBy = null // reset after use
        } catch (e: Exception) {
            Timber.e(e, "Failed to log execution failure")
        }
    }
    
    /**
     * Log execution success to server (for Telegram success notifications).
     * No screenshot, no error details — just macro name, time, and action count.
     * 
     * Called once at the end for local macros, or per iteration for imported groups (via logIterationComplete).
     */
    private suspend fun logExecutionSuccess(
        macro: Macro,
        totalExecutionTime: Long,
        actionResults: List<ActionResult>,
        isImportedGroupRun: Boolean = false,
        currentIteration: Int? = null,
        totalIterations: Int? = null
    ) {
        try {
            executionFailureLogger?.logFailure(
                macroId = macro.id,
                macroName = macro.name,
                stopReason = FailureStopReason.COMPLETED,
                errorMessage = null,
                stackTrace = null,
                failedActionIndex = null,
                failedActionName = null,
                totalActions = macro.actions.size,
                executedActions = macro.actions.size,
                executionTimeMs = totalExecutionTime,
                screenshotProvider = null, // No screenshot for success
                triggeredBy = triggeredBy,
                isImportedGroupRun = isImportedGroupRun,
                currentIteration = currentIteration,
                totalIterations = totalIterations
            )
            // Only reset triggeredBy after final log (not per-iteration)
            if (!isImportedGroupRun) {
                triggeredBy = null
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to log execution success")
        }
    }
    
    /**
     * Log a single iteration completion for imported groups (per-iteration notification).
     * Only called for imported group main macros (when currentGroupThreshold != null or currentSourceScreenWidth != null).
     */
    private suspend fun logIterationComplete(
        macro: Macro,
        iterationTimeMs: Long,
        currentIteration: Int,
        totalIterations: Int
    ) {
        try {
            Timber.d("EXEC: Logging iteration $currentIteration/$totalIterations complete for '${macro.name}'")
            executionFailureLogger?.logFailure(
                macroId = macro.id,
                macroName = macro.name,
                stopReason = FailureStopReason.ITERATION_COMPLETE,
                errorMessage = null,
                stackTrace = null,
                failedActionIndex = null,
                failedActionName = null,
                totalActions = macro.actions.size,
                executedActions = macro.actions.size,
                executionTimeMs = iterationTimeMs,
                screenshotProvider = null,
                triggeredBy = triggeredBy,
                isImportedGroupRun = true,
                currentIteration = currentIteration,
                totalIterations = totalIterations
            )
        } catch (e: Exception) {
            Timber.e(e, "Failed to log iteration complete")
        }
    }
    
    /**
     * Recursively calculate the total action count, resolving RunMacro to sub-macro actions.
     * E.g., Macro A [a1, a2, RunMacro(B)] + Macro B [b1..b8] = 10 total.
     */
    private suspend fun calculateFlattenedTotal(
        macro: Macro,
        visited: MutableSet<String> = mutableSetOf()
    ): Int {
        if (!visited.add(macro.id)) return 0 // circular reference guard
        var total = 0
        for (action in macro.actions) {
            if (action is MacroAction.RunMacro) {
                val subMacro = macroRepository.getMacroById(action.macroId)
                total += if (subMacro != null) calculateFlattenedTotal(subMacro, visited) else 1
            } else {
                total++
            }
        }
        visited.remove(macro.id) // allow same macro in different branches
        return total
    }
    
    // Public control methods
    
    override fun pause() {
        if (_executionState.value is ExecutionState.Running) {
            pauseResumeManager.requestPause()
            analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_PAUSED, mapOf(
                AnalyticsParams.MACRO_ID to ((_executionState.value as? ExecutionState.Running)?.macroId ?: "")
            ))
        }
    }
    
    override fun resume() {
        if (_executionState.value is ExecutionState.Paused) {
            pauseResumeManager.resume()
            analyticsTracker?.logEvent(AnalyticsEvents.EXECUTION_RESUMED, mapOf(
                AnalyticsParams.MACRO_ID to ((_executionState.value as? ExecutionState.Paused)?.macroId ?: "")
            ))
        }
    }
    
    override fun stop() {
        Timber.d("Stop requested - immediate cancellation")
        
        // 1. Set cancellation flag FIRST (checked by all operations)
        cancellationRequested.set(true)
        
        // 2. Cancel pause state (in case paused)
        pauseResumeManager.cancel()
        
        // 3. Cancel current job
        currentExecutionJob?.cancel(CancellationException("User requested stop"))
        currentExecutionJob = null
        
        // 4. Cancel entire scope and recreate for next execution
        executionScope.cancel()
        executionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + regionContext)
        
        // 5. Update state
        _executionState.value = ExecutionState.Idle
        
        Timber.d("Stop completed - execution cancelled")
    }
    
    override fun reset() {
        stop()
        _executionState.value = ExecutionState.Idle
    }
    
    override fun isExecuting(): Boolean {
        return _executionState.value is ExecutionState.Running || _executionState.value is ExecutionState.Paused || _executionState.value is ExecutionState.LoopDelaying
    }
    
    // Monitoring
    
    private fun startMonitoring() {
        monitorCoordinator.startMonitoring(
            scope = executionScope,
            isExecuting = { isExecuting() },
            onPause = { pause() },
            onCancel = { message -> 
                currentExecutionJob?.cancel(CancellationException(message))
            },
            getExecutionInfo = { currentExecutionInfo }
        )
    }
    
    private fun stopMonitoring() {
        monitorCoordinator.stopMonitoring()
    }
    
    // Cancellation helpers
    
    /**
     * Cancellable delay that responds immediately to stop/pause requests.
     * Splits long delays into small chunks and checks cancellation between chunks.
     * 
     * @param totalMs Total delay time in milliseconds
     * @param chunkMs Size of each delay chunk (default 50ms for responsive cancellation)
     */
    private suspend fun cancellableDelay(
        totalMs: Long,
        macroId: String = "",
        macroName: String = "",
        loopIteration: Int = 0,
        loopCount: Int = 0,
        chunkMs: Long = 50L
    ) {
        val showTimer = macroId.isNotEmpty() && totalMs >= 1000L
        var remaining = totalMs
        var lastUiUpdate = 0L
        
        // Emit initial delay state
        if (showTimer) {
            _executionState.value = ExecutionState.LoopDelaying(
                macroId = macroId,
                macroName = macroName,
                remainingMs = remaining,
                totalDelayMs = totalMs,
                currentLoop = loopIteration,
                totalLoops = loopCount
            )
        }
        
        while (remaining > 0 && !cancellationRequested.get()) {
            coroutineContext.ensureActive()  // Check coroutine cancellation
            val delayTime = minOf(remaining, chunkMs)
            delay(delayTime)
            remaining -= delayTime
            
            // Update timer UI every 500ms
            if (showTimer) {
                val elapsed = totalMs - remaining
                if (elapsed - lastUiUpdate >= 500L || remaining <= 0) {
                    lastUiUpdate = elapsed
                    _executionState.value = ExecutionState.LoopDelaying(
                        macroId = macroId,
                        macroName = macroName,
                        remainingMs = remaining,
                        totalDelayMs = totalMs,
                        currentLoop = loopIteration,
                        totalLoops = loopCount
                    )
                }
            }
            
            // Also check for pause request during delay
            if (pauseResumeManager.isPauseRequested && !cancellationRequested.get()) {
                return  // Exit delay early to handle pause
            }
        }
    }
    
    /**
     * Check if execution should be cancelled immediately.
     * Call this frequently in long-running operations.
     */
    fun isCancellationRequested(): Boolean = cancellationRequested.get()
    
    // Internal types
    
    private class ExecutionException(message: String) : Exception(message)
    
    private sealed class ActionProcessResult {
        data object Continue : ActionProcessResult()
        data class JumpTo(val targetIndex: Int) : ActionProcessResult()
        data object BreakLoop : ActionProcessResult()
    }
}
