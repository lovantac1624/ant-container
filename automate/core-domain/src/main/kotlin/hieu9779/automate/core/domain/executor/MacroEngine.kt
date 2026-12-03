package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.ExecutionState
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroExecutionResult
import kotlinx.coroutines.flow.StateFlow

interface MacroEngine {
    val executionState: StateFlow<ExecutionState>
    
    /** Set to "retry" when triggered by FCM remote retry, null otherwise */
    var triggeredBy: String?
    
    suspend fun executeMacro(
        macroId: String, 
        runtimeVariables: Map<String, String> = emptyMap(),
        groupThresholdOverride: Float? = null,
        sourceScreenWidth: Int? = null,
        sourceScreenHeight: Int? = null,
        extraPostDelay: Long = 0L
    ): MacroExecutionResult
    
    suspend fun executeMacro(
        macro: Macro, 
        runtimeVariables: Map<String, String> = emptyMap(),
        groupThresholdOverride: Float? = null,
        sourceScreenWidth: Int? = null,
        sourceScreenHeight: Int? = null,
        extraPostDelay: Long = 0L
    ): MacroExecutionResult
    
    fun pause()
    fun resume()
    fun stop()
    fun reset()
    fun isExecuting(): Boolean
}
