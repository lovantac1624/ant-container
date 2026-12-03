package hieu9779.automate.core.domain.repository

/**
 * Enum representing the reason for macro execution stop.
 */
enum class FailureStopReason {
    /** Execution crashed due to exception, timeout, or unavailable service */
    ERROR,
    
    /** Execution interrupted by system event (accessibility disconnect, screen off, low memory, orientation change) */
    SYSTEM_INTERRUPT,
    
    /** Execution completed successfully */
    COMPLETED,
    
    /** Single iteration of imported group main macro completed */
    ITERATION_COMPLETE
}

/**
 * Interface for logging macro execution failures.
 * 
 * Implementations should:
 * - Capture and compress screenshot (480p, JPEG 70%)
 * - Queue logs locally for batch upload
 * - Handle network upload when online
 * 
 * Logged cases:
 * - Exception/Error: crash, timeout, accessibility service unavailable
 * - System Event: accessibility disconnect, screen off, low memory, orientation change
 * - Successful completions (for Telegram success notifications)
 * 
 * NOT logged:
 * - User-initiated stops (intentional action)
 * - Template not found (not critical for monitoring)
 * - Condition failures (expected behavior)
 */
interface ExecutionFailureLogger {
    
    /**
     * Log an execution failure with optional screenshot.
     * 
     * @param macroId ID of the macro that failed
     * @param macroName Name of the macro
     * @param stopReason Reason for failure (ERROR or SYSTEM_INTERRUPT)
     * @param errorMessage Human-readable error message
     * @param stackTrace Full stack trace (for exceptions)
     * @param failedActionIndex Index of the action that failed (nullable)
     * @param failedActionName Name/type of the action that failed (nullable)
     * @param totalActions Total number of actions in macro
     * @param executedActions Number of actions executed before failure
     * @param executionTimeMs Total execution time in milliseconds
     * @param screenshotProvider Provider to capture current screen (lazy evaluation)
     * @param triggeredBy Source of trigger: "retry" for FCM remote retry, null for manual
     * @param isImportedGroupRun True when running imported group's main macro
     * @param currentIteration Current iteration number (1-indexed), null for local macros
     * @param totalIterations Total iterations to run (-1 for infinite), null for local macros
     */
    suspend fun logFailure(
        macroId: String,
        macroName: String,
        stopReason: FailureStopReason,
        errorMessage: String?,
        stackTrace: String?,
        failedActionIndex: Int?,
        failedActionName: String?,
        totalActions: Int,
        executedActions: Int,
        executionTimeMs: Long,
        screenshotProvider: ScreenshotProvider?,
        triggeredBy: String? = null,
        isImportedGroupRun: Boolean = false,
        currentIteration: Int? = null,
        totalIterations: Int? = null
    )
}
