package hieu9779.automate.core.data.repository

import hieu9779.automate.core.data.local.dao.MacroDao
import hieu9779.automate.core.data.mapper.toDomain
import hieu9779.automate.core.data.mapper.toEntity
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.repository.MacroRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class MacroRepositoryImpl(
    private val macroDao: MacroDao
) : MacroRepository {
    
    override fun getAllMacros(): Flow<List<Macro>> {
        return macroDao.getAllMacros().map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override fun getMacrosByGroupId(groupId: String): Flow<List<Macro>> {
        return macroDao.getMacrosByGroupId(groupId).map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override suspend fun getMacroById(id: String): Macro? {
        return macroDao.getMacroById(id)?.toDomain()
    }
    
    override suspend fun getMacroCount(): Int {
        return macroDao.getMacroCount()
    }
    
    override suspend fun getMacroCountByGroup(groupId: String): Int {
        return macroDao.getMacroCountByGroup(groupId)
    }
    
    override suspend fun insertMacro(macro: Macro) {
        macroDao.insertMacro(macro.toEntity())
    }
    
    override suspend fun updateMacro(macro: Macro) {
        macroDao.updateMacro(macro.toEntity())
    }
    
    override suspend fun deleteMacro(macro: Macro) {
        macroDao.deleteMacro(macro.toEntity())
    }
    
    override suspend fun deleteByGroupId(groupId: String) {
        macroDao.deleteByGroupId(groupId)
    }
    
    override suspend fun updateTableNextRow(macroId: String, variableName: String, nextRow: Int) {
        val macro = getMacroById(macroId) ?: return
        
        val updatedVariables = macro.variables.map { variable ->
            if (variable.name == variableName && variable.type == VariableType.TABLE) {
                variable.copy(tableNextRow = nextRow)
            } else {
                variable
            }
        }
        
        val updatedMacro = macro.copy(
            variables = updatedVariables,
            updatedAt = System.currentTimeMillis()
        )
        
        updateMacro(updatedMacro)
    }
}
