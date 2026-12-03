package hieu9779.automate.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import hieu9779.automate.core.data.local.converter.ActionResultListConverter
import hieu9779.automate.core.domain.model.ActionResult

@Entity(tableName = "execution_records")
@TypeConverters(ActionResultListConverter::class)
data class ExecutionRecordEntity(
    @PrimaryKey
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
)
