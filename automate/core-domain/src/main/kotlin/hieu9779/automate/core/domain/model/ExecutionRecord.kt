package hieu9779.automate.core.domain.model

import java.util.UUID

data class ExecutionRecord(
    val id: String,
    val macroId: String,
    val macroName: String,
    val success: Boolean,
    val totalActions: Int,
    val executedActions: Int,
    val successfulActions: Int,
    val failedActions: Int,
    val executionTimeMs: Long,
    val actionResults: List<ActionResult>,
    val errorMessage: String?,
    val timestamp: Long,
    val deviceModel: String? = null,
    val androidVersion: String? = null
) {
    companion object {
        fun fromExecutionResult(
            result: MacroExecutionResult,
            recordId: String = UUID.randomUUID().toString(),
            deviceModel: String? = null,
            androidVersion: String? = null
        ): ExecutionRecord {
            return ExecutionRecord(
                id = recordId,
                macroId = result.macroId,
                macroName = result.macroName,
                success = result.success,
                totalActions = result.totalActions,
                executedActions = result.executedActions,
                successfulActions = result.successfulActions,
                failedActions = result.failedActions,
                executionTimeMs = result.executionTimeMs,
                actionResults = result.actionResults,
                errorMessage = result.errorMessage,
                timestamp = System.currentTimeMillis(),
                deviceModel = deviceModel,
                androidVersion = androidVersion
            )
        }
    }
}
