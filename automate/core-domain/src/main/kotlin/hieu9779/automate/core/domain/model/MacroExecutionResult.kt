package hieu9779.automate.core.domain.model

data class MacroExecutionResult(
    val macroId: String,
    val macroName: String,
    val success: Boolean,
    val totalActions: Int,
    val executedActions: Int,
    val successfulActions: Int,
    val failedActions: Int,
    val executionTimeMs: Long,
    val actionResults: List<ActionResult>,
    val errorMessage: String? = null
) {
    companion object {
        fun success(
            macroId: String,
            macroName: String,
            totalActions: Int,
            executionTimeMs: Long,
            actionResults: List<ActionResult>
        ) = MacroExecutionResult(
            macroId = macroId,
            macroName = macroName,
            success = true,
            totalActions = totalActions,
            executedActions = totalActions,
            successfulActions = totalActions,
            failedActions = 0,
            executionTimeMs = executionTimeMs,
            actionResults = actionResults
        )
        
        fun failure(
            macroId: String,
            macroName: String,
            totalActions: Int,
            executedActions: Int,
            executionTimeMs: Long,
            actionResults: List<ActionResult>,
            errorMessage: String
        ) = MacroExecutionResult(
            macroId = macroId,
            macroName = macroName,
            success = false,
            totalActions = totalActions,
            executedActions = executedActions,
            successfulActions = actionResults.count { it is ActionResult.Success },
            failedActions = actionResults.count { it !is ActionResult.Success },
            executionTimeMs = executionTimeMs,
            actionResults = actionResults,
            errorMessage = errorMessage
        )
    }
}
