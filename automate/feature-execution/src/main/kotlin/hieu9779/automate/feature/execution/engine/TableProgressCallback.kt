package hieu9779.automate.feature.execution.engine

/**
 * Callback interface for persisting TABLE loop progress during execution.
 * 
 * This enables auto-resume functionality:
 * - After each row completes successfully, [onTableRowCompleted] is called to persist progress
 * - After all rows complete, [onTableLoopCompleted] is called to reset progress
 */
interface TableProgressCallback {
    /**
     * Called when a TABLE loop row completes successfully.
     * Should persist the next row index so execution can resume from there if interrupted.
     * 
     * @param macroId The macro being executed
     * @param variableName The TABLE variable name
     * @param completedRowIndex The 0-indexed row that just completed
     * @param nextRowIndex The 0-indexed row to resume from (completedRowIndex + 1)
     */
    suspend fun onTableRowCompleted(
        macroId: String,
        variableName: String,
        completedRowIndex: Int,
        nextRowIndex: Int
    )
    
    /**
     * Called when a TABLE loop completes all rows successfully.
     * Should reset the next row index to 0 for fresh start on next execution.
     * 
     * @param macroId The macro being executed
     * @param variableName The TABLE variable name
     */
    suspend fun onTableLoopCompleted(
        macroId: String,
        variableName: String
    )
}
