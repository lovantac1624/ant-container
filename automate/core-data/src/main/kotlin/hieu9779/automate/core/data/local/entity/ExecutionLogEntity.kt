package hieu9779.automate.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local queue entity for execution failure logs.
 * Logs are stored locally first, then uploaded to server when online.
 */
@Entity(
    tableName = "execution_logs",
    indices = [Index(value = ["uploaded"])]
)
data class ExecutionLogEntity(
    @PrimaryKey
    val id: String,
    
    @ColumnInfo(name = "macro_id")
    val macroId: String,
    
    @ColumnInfo(name = "macro_name")
    val macroName: String,
    
    @ColumnInfo(name = "stop_reason")
    val stopReason: String, // "error", "system_interrupt", "completed", or "iteration_complete"
    
    @ColumnInfo(name = "error_message")
    val errorMessage: String?,
    
    @ColumnInfo(name = "stack_trace")
    val stackTrace: String?,
    
    @ColumnInfo(name = "failed_action_index")
    val failedActionIndex: Int?,
    
    @ColumnInfo(name = "failed_action_name")
    val failedActionName: String?,
    
    @ColumnInfo(name = "total_actions")
    val totalActions: Int,
    
    @ColumnInfo(name = "executed_actions")
    val executedActions: Int,
    
    @ColumnInfo(name = "execution_time_ms")
    val executionTimeMs: Long,
    
    @ColumnInfo(name = "device_model")
    val deviceModel: String,
    
    @ColumnInfo(name = "android_version")
    val androidVersion: String,
    
    @ColumnInfo(name = "app_version")
    val appVersion: String,
    
    @ColumnInfo(name = "screenshot_path")
    val screenshotPath: String?, // Local file path for screenshot thumbnail
    
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
    
    @ColumnInfo(name = "uploaded", defaultValue = "0")
    val uploaded: Boolean = false,
    
    @ColumnInfo(name = "upload_attempts", defaultValue = "0")
    val uploadAttempts: Int = 0,
    
    @ColumnInfo(name = "triggered_by")
    val triggeredBy: String? = null,
    
    // === Imported Group Iteration Tracking ===
    @ColumnInfo(name = "is_imported_group_run", defaultValue = "0")
    val isImportedGroupRun: Boolean = false,
    
    @ColumnInfo(name = "current_iteration")
    val currentIteration: Int? = null,
    
    @ColumnInfo(name = "total_iterations")
    val totalIterations: Int? = null
)
