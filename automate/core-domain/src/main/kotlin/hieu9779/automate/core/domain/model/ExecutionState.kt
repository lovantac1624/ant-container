package hieu9779.automate.core.domain.model

sealed class ExecutionState {
    object Idle : ExecutionState()
    
    data class Running(
        val macroId: String,
        val macroName: String,
        val currentActionIndex: Int,
        val totalActions: Int,
        val currentAction: MacroAction,
        val currentLoop: Int = 1,
        val totalLoops: Int = 1
    ) : ExecutionState()
    
    data class Paused(
        val macroId: String,
        val macroName: String,
        val pausedAtActionIndex: Int,
        val totalActions: Int,
        val currentLoop: Int = 1,
        val totalLoops: Int = 1
    ) : ExecutionState()
    
    data class LoopDelaying(
        val macroId: String,
        val macroName: String,
        val remainingMs: Long,
        val totalDelayMs: Long,
        val currentLoop: Int,
        val totalLoops: Int
    ) : ExecutionState()
    
    data class Completed(
        val macroId: String,
        val macroName: String,
        val totalActions: Int,
        val executionTimeMs: Long,
        val successfulActions: Int
    ) : ExecutionState()
    
    data class Failed(
        val macroId: String,
        val macroName: String,
        val failedAtActionIndex: Int,
        val totalActions: Int,
        val error: String,
        val actionResult: ActionResult.Failure?
    ) : ExecutionState()
}
