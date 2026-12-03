package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.MacroCondition

interface ConditionEvaluator {
    suspend fun evaluate(
        condition: MacroCondition, 
        context: ExecutionContext? = null,
        groupThresholdOverride: Float? = null
    ): Boolean
    
    /**
     * Evaluate multiple conditions with batch optimization.
     * Visual conditions (TemplateVisible, TextVisible) share the same screen capture.
     * 
     * Priority:
     * 1. skipOnPass conditions - if ANY passes, skip action immediately (return false)
     * 2. Regular conditions - evaluated with AND/OR logic
     * 
     * @param conditions List of conditions to evaluate
     * @param logicType How to combine results: AND (all must pass) or OR (any must pass)
     * @param retryCount Number of retries if conditions fail (0 = only initial attempt)
     * @param retryInterval Delay between retries in milliseconds
     * @param context Execution context for variable access
     * @param groupThresholdOverride Group-level threshold override (highest priority)
     * @return true if conditions are met based on logicType
     */
    suspend fun evaluateBatch(
        conditions: List<MacroCondition>,
        logicType: BatchLogicType,
        retryCount: Int = 10,
        retryInterval: Long = 500L,
        context: ExecutionContext? = null,
        groupThresholdOverride: Float? = null
    ): Boolean
}

enum class BatchLogicType {
    AND, // All conditions must be true
    OR   // Any condition must be true
}
