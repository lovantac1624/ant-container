package hieu9779.automate.feature.execution.engine

import hieu9779.automate.core.domain.repository.MacroRepository
import timber.log.Timber

/**
 * Implementation of [TableProgressCallback] that persists TABLE loop progress
 * to the MacroRepository for auto-resume functionality.
 */
class TableProgressCallbackImpl(
    private val macroRepository: MacroRepository
) : TableProgressCallback {
    
    override suspend fun onTableRowCompleted(
        macroId: String,
        variableName: String,
        completedRowIndex: Int,
        nextRowIndex: Int
    ) {
        try {
            macroRepository.updateTableNextRow(macroId, variableName, nextRowIndex)
            Timber.d("TableProgress: Row ${completedRowIndex + 1} completed, saved next row as ${nextRowIndex + 1}")
        } catch (e: Exception) {
            Timber.e(e, "TableProgress: Failed to persist progress for $variableName")
        }
    }
    
    override suspend fun onTableLoopCompleted(
        macroId: String,
        variableName: String
    ) {
        try {
            macroRepository.updateTableNextRow(macroId, variableName, 0)
            Timber.d("TableProgress: Loop completed for $variableName, reset to row 1")
        } catch (e: Exception) {
            Timber.e(e, "TableProgress: Failed to reset progress for $variableName")
        }
    }
}
