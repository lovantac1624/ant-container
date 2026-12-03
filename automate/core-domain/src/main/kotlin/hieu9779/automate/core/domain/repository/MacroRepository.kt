package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.Macro
import kotlinx.coroutines.flow.Flow

interface MacroRepository {
    fun getAllMacros(): Flow<List<Macro>>
    fun getMacrosByGroupId(groupId: String): Flow<List<Macro>>
    suspend fun getMacroById(id: String): Macro?
    suspend fun getMacroCount(): Int
    suspend fun getMacroCountByGroup(groupId: String): Int
    suspend fun insertMacro(macro: Macro)
    suspend fun updateMacro(macro: Macro)
    suspend fun deleteMacro(macro: Macro)
    suspend fun deleteByGroupId(groupId: String)
    
    /**
     * Update the tableNextRow field for a TABLE variable within a macro.
     * Used for auto-resume functionality in LoopTable execution.
     * 
     * @param macroId The macro containing the variable
     * @param variableName The name of the TABLE variable
     * @param nextRow The 0-indexed row to resume from
     */
    suspend fun updateTableNextRow(macroId: String, variableName: String, nextRow: Int)
}
