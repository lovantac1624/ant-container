package hieu9779.automate.feature.execution.engine

/**
 * Configuration constants for macro execution.
 * Centralizes magic numbers that were previously scattered across the codebase.
 */
object ExecutionConfig {
    
    // Template matching
    const val MAX_TEMPLATE_RETRY_ATTEMPTS = 10
    const val TEMPLATE_RETRY_INTERVAL_MS = 500L
    
    // Text search
    const val TEXT_SEARCH_RETRY_INTERVAL_MS = 200L
    const val SCREEN_CAPTURE_RETRY_INTERVAL_MS = 500L
    
    // Execution history
    const val HISTORY_RETENTION_DAYS = 30
    
    // Default thresholds
    const val DEFAULT_MATCH_THRESHOLD = 0.8f
}
