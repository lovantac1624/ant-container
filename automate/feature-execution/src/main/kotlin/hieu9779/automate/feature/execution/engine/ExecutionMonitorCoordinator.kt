package hieu9779.automate.feature.execution.engine

import hieu9779.automate.core.domain.error.ErrorHandler
import hieu9779.automate.core.domain.error.ExecutionError
import hieu9779.automate.core.domain.error.RecoveryStrategy
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.core.domain.monitor.MemoryMonitor
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import hieu9779.automate.core.domain.repository.ExecutionFailureLogger
import hieu9779.automate.core.domain.repository.FailureStopReason
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import hieu9779.automate.feature.execution.error.ErrorNotificationManager
import kotlinx.coroutines.*
import timber.log.Timber

/**
 * Information about the currently executing macro for error logging.
 */
data class ExecutionInfo(
    val macroId: String,
    val macroName: String,
    val currentActionIndex: Int,
    val currentActionName: String?,
    val totalActions: Int,
    val executedActions: Int,
    val startTimeMs: Long,
    val triggeredBy: String? = null
)

/**
 * Coordinates system monitoring during macro execution.
 * 
 * Responsibilities:
 * - Start/stop monitoring jobs
 * - Monitor accessibility service status
 * - Monitor screen orientation changes
 * - Monitor screen on/off state
 * - Monitor memory status
 * - Delegate error handling to ErrorHandler
 * - Log system interrupts to monitoring server
 */
class ExecutionMonitorCoordinator(
    private val accessibilityServiceMonitor: AccessibilityServiceMonitor,
    private val orientationChangeDetector: OrientationChangeDetector,
    private val screenStateMonitor: ScreenStateMonitor,
    private val memoryMonitor: MemoryMonitor,
    private val errorHandler: ErrorHandler,
    private val errorNotificationManager: ErrorNotificationManager? = null,
    private val executionFailureLogger: ExecutionFailureLogger? = null,
    private val screenshotProvider: ScreenshotProvider? = null,
    private val analyticsTracker: AnalyticsTracker? = null
) {
    
    private var monitoringJob: Job? = null
    private var executionStateProvider: (() -> Boolean)? = null
    private var pauseCallback: (() -> Unit)? = null
    private var cancelCallback: ((String) -> Unit)? = null
    private var executionInfoProvider: (() -> ExecutionInfo?)? = null
    
    /**
     * Start all monitoring jobs.
     * 
     * @param scope The coroutine scope for launching monitoring jobs
     * @param isExecuting Function that returns true if execution is in progress
     * @param onPause Callback to pause execution
     * @param onCancel Callback to cancel execution with a reason message
     * @param getExecutionInfo Function that returns current execution info for logging
     */
    fun startMonitoring(
        scope: CoroutineScope,
        isExecuting: () -> Boolean,
        onPause: () -> Unit,
        onCancel: (String) -> Unit,
        getExecutionInfo: (() -> ExecutionInfo?)? = null
    ) {
        executionStateProvider = isExecuting
        pauseCallback = onPause
        cancelCallback = onCancel
        executionInfoProvider = getExecutionInfo
        
        monitoringJob = scope.launch {
            launch { monitorAccessibilityService() }
            launch { monitorOrientation() }
            launch { monitorScreenState() }
            launch { monitorMemory() }
        }
    }
    
    /**
     * Stop all monitoring jobs.
     */
    fun stopMonitoring() {
        monitoringJob?.cancel()
        monitoringJob = null
        executionStateProvider = null
        pauseCallback = null
        cancelCallback = null
        executionInfoProvider = null
    }
    
    private suspend fun monitorAccessibilityService() {
        accessibilityServiceMonitor.monitorServiceStatus().collect { isEnabled ->
            if (!isEnabled && isExecuting()) {
                handleError(ExecutionError.AccessibilityServiceDisconnected)
            }
        }
    }
    
    private suspend fun monitorOrientation() {
        orientationChangeDetector.observeOrientationChanges().collect {
            if (isExecuting()) {
                handleError(ExecutionError.ScreenOrientationChanged)
            }
        }
    }
    
    private suspend fun monitorScreenState() {
        screenStateMonitor.observeScreenState().collect { state ->
            when (state) {
                ScreenStateMonitor.ScreenState.Off -> {
                    if (isExecuting()) {
                        handleError(ExecutionError.ScreenTurnedOff)
                    }
                }
                ScreenStateMonitor.ScreenState.On -> {
                    // Auto-resume if paused due to screen off? 
                    // For now, we just pause on screen off. User must resume manually.
                }
                else -> {}
            }
        }
    }
    
    private suspend fun monitorMemory() {
        memoryMonitor.monitorMemory().collect { status ->
            if (status.isLowMemory && isExecuting()) {
                handleError(ExecutionError.LowMemory)
            }
        }
    }
    
    private fun isExecuting(): Boolean = executionStateProvider?.invoke() ?: false
    
    private suspend fun handleError(error: ExecutionError) {
        Timber.e("Execution error: $error")
        
        // Track system interrupt
        analyticsTracker?.logEvent(AnalyticsEvents.SYSTEM_INTERRUPT, mapOf(
            AnalyticsParams.INTERRUPT_TYPE to error::class.simpleName.orEmpty(),
            AnalyticsParams.MACRO_ID to (executionInfoProvider?.invoke()?.macroId ?: "")
        ))
        
        val strategy = errorHandler.getRecoveryStrategy(error)
        
        when (strategy) {
            RecoveryStrategy.Retry -> {
                // Retry is usually handled within the action execution loop
            }
            RecoveryStrategy.Pause -> {
                pauseCallback?.invoke()
                errorNotificationManager?.showErrorNotification(error)
            }
            RecoveryStrategy.Skip -> {
                Timber.w("Skipping action due to error: $error")
            }
            RecoveryStrategy.Stop -> {
                val message = errorHandler.getUserFriendlyMessage(error)
                // Log system interrupt to monitoring server
                logSystemInterrupt(error, message)
                // Show notification before stopping
                errorNotificationManager?.showErrorNotification(error)
                cancelCallback?.invoke(message)
            }
            is RecoveryStrategy.RetryWithDelay -> {
                delay(strategy.delayMs)
            }
        }
    }
    
    /**
     * Log system interrupt to monitoring server.
     */
    private suspend fun logSystemInterrupt(error: ExecutionError, message: String) {
        val info = executionInfoProvider?.invoke() ?: return
        val executionTimeMs = System.currentTimeMillis() - info.startTimeMs
        
        try {
            executionFailureLogger?.logFailure(
                macroId = info.macroId,
                macroName = info.macroName,
                stopReason = FailureStopReason.SYSTEM_INTERRUPT,
                errorMessage = message,
                stackTrace = null, // System interrupts don't have stack traces
                failedActionIndex = info.currentActionIndex,
                failedActionName = info.currentActionName,
                totalActions = info.totalActions,
                executedActions = info.executedActions,
                executionTimeMs = executionTimeMs,
                screenshotProvider = screenshotProvider,
                triggeredBy = info.triggeredBy,
                isImportedGroupRun = false  // System interrupts don't track iteration context
            )
        } catch (e: Exception) {
            Timber.e(e, "Failed to log system interrupt")
        }
    }
}
