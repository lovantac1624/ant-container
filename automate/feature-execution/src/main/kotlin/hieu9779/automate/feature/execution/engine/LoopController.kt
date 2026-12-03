package hieu9779.automate.feature.execution.engine

import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.TableRow
import timber.log.Timber

/**
 * Handles loop iteration tracking and loop navigation for macro execution.
 * 
 * Responsibilities:
 * - Track loop iteration counters per loop ID
 * - Track TABLE loop state (current row index)
 * - Find matching LoopEnd for a LoopStart/LoopTable
 * - Check max loop count conditions
 * - Reset loop counters when loops complete
 */
class LoopController {
    
    // Maps loopId -> current iteration count (for LoopStart)
    private val loopCounters = mutableMapOf<String, Int>()
    
    // Maps loopId -> TableLoopState (for LoopTable)
    private val tableLoopStates = mutableMapOf<String, TableLoopState>()
    
    /**
     * State for TABLE variable loops.
     */
    data class TableLoopState(
        val tableVariable: String,
        val rows: List<TableRow>,
        val indexVariable: String?,
        var currentIndex: Int = 0
    ) {
        fun hasMoreRows(): Boolean = currentIndex < rows.size
        fun getCurrentRow(): TableRow? = rows.getOrNull(currentIndex)
        fun rowCount(): Int = rows.size
    }
    
    /**
     * Reset all loop counters for a fresh execution.
     */
    fun reset() {
        loopCounters.clear()
        tableLoopStates.clear()
    }
    
    /**
     * Initialize a loop when entering LoopStart.
     * 
     * @param loopId The loop identifier
     */
    fun initializeLoop(loopId: String) {
        val trimmedId = loopId.trim()
        if (!loopCounters.containsKey(trimmedId)) {
            loopCounters[trimmedId] = 0
        }
    }
    
    /**
     * Initialize a TABLE loop when entering LoopTable.
     * 
     * @param action The LoopTable action
     * @param executionContext The execution context to get table data
     * @param startFromRow 0-indexed row to start from (for auto-resume)
     * @return true if loop was initialized successfully, false if table is empty or not found
     */
    fun initializeTableLoop(
        action: MacroAction.LoopTable, 
        executionContext: ExecutionContext,
        startFromRow: Int = 0
    ): Boolean {
        val loopId = action.loopId.trim()
        val tableData = executionContext.getTableData(action.tableVariable)
        
        if (tableData == null || tableData.isEmpty()) {
            Timber.d("LoopTable: Table '${action.tableVariable}' is empty or not found, skipping loop")
            return false
        }
        
        // Clamp startFromRow to valid range
        val validStartIndex = startFromRow.coerceIn(0, tableData.rowCount() - 1)
        
        tableLoopStates[loopId] = TableLoopState(
            tableVariable = action.tableVariable,
            rows = tableData.rows,
            indexVariable = action.indexVariable,
            currentIndex = validStartIndex
        )
        
        Timber.d("LoopTable: Initialized loop '$loopId' starting from row ${validStartIndex + 1}/${tableData.rowCount()}")
        return true
    }
    
    /**
     * Process the start of a TABLE loop iteration.
     * Sets up the current row in ExecutionContext.
     * 
     * @param loopId The loop identifier
     * @param executionContext The execution context to update
     * @return true if there's a row to process, false if loop should exit
     */
    fun processTableLoopIteration(loopId: String, executionContext: ExecutionContext): Boolean {
        val state = tableLoopStates[loopId.trim()] ?: return false
        
        if (!state.hasMoreRows()) {
            Timber.d("LoopTable '$loopId': No more rows, exiting loop")
            return false
        }
        
        val currentRow = state.getCurrentRow() ?: return false
        
        // Set current row in context for ${table.column} resolution
        executionContext.setCurrentTableRow(state.tableVariable, currentRow)
        
        // Set index variable if specified
        state.indexVariable?.let { indexVar ->
            executionContext.setVariable(indexVar, state.currentIndex.toDouble())
        }
        
        Timber.d("LoopTable '$loopId': Processing row ${state.currentIndex + 1}/${state.rowCount()}")
        return true
    }
    
    /**
     * Advance to next row in TABLE loop.
     */
    fun advanceTableLoop(loopId: String) {
        val state = tableLoopStates[loopId.trim()] ?: return
        state.currentIndex++
    }
    
    /**
     * Check if TABLE loop has more rows.
     */
    fun tableLoopHasMoreRows(loopId: String): Boolean {
        val state = tableLoopStates[loopId.trim()] ?: return false
        return state.hasMoreRows()
    }
    
    /**
     * Clean up TABLE loop state when loop ends.
     */
    fun cleanupTableLoop(loopId: String, executionContext: ExecutionContext) {
        val state = tableLoopStates[loopId.trim()] ?: return
        executionContext.clearCurrentTableRow(state.tableVariable)
        tableLoopStates.remove(loopId.trim())
        Timber.d("LoopTable '$loopId': Cleaned up")
    }
    
    /**
     * Get the table variable name for a loop.
     */
    fun getTableLoopVariable(loopId: String): String? {
        return tableLoopStates[loopId.trim()]?.tableVariable
    }
    
    /**
     * Get the current row index (0-indexed) for a TABLE loop.
     * Used to persist progress after each successful row.
     */
    fun getCurrentRowIndex(loopId: String): Int {
        return tableLoopStates[loopId.trim()]?.currentIndex ?: 0
    }
    
    /**
     * Get the total row count for a TABLE loop.
     */
    fun getTableRowCount(loopId: String): Int {
        return tableLoopStates[loopId.trim()]?.rowCount() ?: 0
    }
    
    /**
     * Check if we should continue looping and increment counter if so.
     * 
     * @param loopEndAction The LoopEnd action with loopStartId
     * @param macro The macro containing the actions
     * @return LoopJumpResult with the next action index to jump to, or null if loop should exit
     */
    fun processLoopEnd(loopEndAction: MacroAction.LoopEnd, macro: Macro): LoopJumpResult {
        val startId = loopEndAction.loopStartId.trim()
        val currentCount = loopCounters[startId] ?: 0
        
        // Find LoopStart action
        val startIndex = macro.actions.indexOfFirst { 
            it is MacroAction.LoopStart && it.loopId.trim() == startId 
        }
        
        if (startIndex == -1) {
            Timber.w("LoopStart not found for id: $startId")
            return LoopJumpResult.ExitLoop
        }
        
        val startAction = macro.actions[startIndex] as MacroAction.LoopStart
        
        return if (currentCount < startAction.maxLoopCount) {
            loopCounters[startId] = currentCount + 1
            Timber.d("Looping back to $startId (Count: ${currentCount + 1}/${startAction.maxLoopCount})")
            LoopJumpResult.JumpToStart(startIndex + 1) // Jump to action AFTER LoopStart
        } else {
            Timber.d("Max loop count reached for $startId. Exiting loop.")
            loopCounters[startId] = 0 // Reset for next time
            LoopJumpResult.ExitLoop
        }
    }
    
    /**
     * Process LoopEnd for a TABLE loop.
     * Advances to next row and determines if loop should continue.
     */
    fun processTableLoopEnd(loopEndAction: MacroAction.LoopEnd, macro: Macro, executionContext: ExecutionContext): LoopJumpResult {
        val loopId = loopEndAction.loopStartId.trim()
        val state = tableLoopStates[loopId]
        
        if (state == null) {
            // Not a table loop, delegate to regular loop processing
            return processLoopEnd(loopEndAction, macro)
        }
        
        // Advance to next row
        state.currentIndex++
        
        // Find LoopTable action
        val loopTableIndex = macro.actions.indexOfFirst {
            it is MacroAction.LoopTable && it.loopId.trim() == loopId
        }
        
        if (loopTableIndex == -1) {
            Timber.w("LoopTable not found for id: $loopId")
            cleanupTableLoop(loopId, executionContext)
            return LoopJumpResult.ExitLoop
        }
        
        // Check if more rows
        return if (state.hasMoreRows()) {
            Timber.d("LoopTable '$loopId': Continuing to row ${state.currentIndex + 1}/${state.rowCount()}")
            LoopJumpResult.JumpToStart(loopTableIndex) // Jump back to LoopTable action
        } else {
            Timber.d("LoopTable '$loopId': All rows processed, exiting loop")
            cleanupTableLoop(loopId, executionContext)
            LoopJumpResult.ExitLoop
        }
    }
    
    /**
     * Check if a loop ID belongs to a TABLE loop.
     */
    fun isTableLoop(loopId: String): Boolean {
        return tableLoopStates.containsKey(loopId.trim())
    }
    
    /**
     * Reset a specific loop counter (when loop conditions fail).
     */
    fun resetLoopCounter(loopId: String) {
        loopCounters[loopId.trim()] = 0
    }
    
    /**
     * Find the index of the matching LoopEnd for a LoopStart or LoopTable.
     * 
     * @param loopId The loop identifier
     * @param macro The macro containing the actions
     * @param startIndex The index of the LoopStart/LoopTable action
     * @return Index of matching LoopEnd, or -1 if not found
     */
    fun findMatchingLoopEndByLoopId(loopId: String, macro: Macro, startIndex: Int): Int {
        val trimmedId = loopId.trim()
        return macro.actions.indexOfFirst { action ->
            action is MacroAction.LoopEnd && 
            action.loopStartId.trim() == trimmedId &&
            macro.actions.indexOf(action) > startIndex
        }
    }
    
    /**
     * Find the index of the matching LoopEnd for a LoopStart.
     * 
     * @param loopStartAction The LoopStart action
     * @param macro The macro containing the actions
     * @param startIndex The index of the LoopStart action
     * @return Index of matching LoopEnd, or -1 if not found
     */
    fun findMatchingLoopEnd(loopStartAction: MacroAction.LoopStart, macro: Macro, startIndex: Int): Int {
        return findMatchingLoopEndByLoopId(loopStartAction.loopId, macro, startIndex)
    }
    
    /**
     * Result of processing a LoopEnd action.
     */
    sealed class LoopJumpResult {
        /** Jump back to the specified action index (after LoopStart) */
        data class JumpToStart(val actionIndex: Int) : LoopJumpResult()
        /** Exit the loop and continue to next action */
        data object ExitLoop : LoopJumpResult()
    }
}
