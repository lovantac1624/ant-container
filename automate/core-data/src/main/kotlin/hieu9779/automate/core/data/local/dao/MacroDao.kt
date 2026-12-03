package hieu9779.automate.core.data.local.dao

import androidx.room.*
import hieu9779.automate.core.data.local.entity.MacroEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MacroDao {
    @Query("SELECT * FROM macros ORDER BY updated_at DESC")
    fun getAllMacros(): Flow<List<MacroEntity>>
    
    @Query("SELECT * FROM macros WHERE id = :id")
    suspend fun getMacroById(id: String): MacroEntity?
    
    @Query("SELECT COUNT(*) FROM macros")
    suspend fun getMacroCount(): Int
    
    @Query("SELECT COUNT(*) FROM macros WHERE group_id = :groupId")
    suspend fun getMacroCountByGroup(groupId: String): Int
    
    @Query("SELECT * FROM macros WHERE group_id = :groupId ORDER BY updated_at DESC")
    fun getMacrosByGroupId(groupId: String): Flow<List<MacroEntity>>
    
    @Query("SELECT * FROM macros WHERE group_id IS NULL ORDER BY updated_at DESC")
    fun getUncategorizedMacros(): Flow<List<MacroEntity>>
    
    @Query("UPDATE macros SET group_id = :groupId, updated_at = :updatedAt WHERE id = :macroId")
    suspend fun updateMacroGroup(macroId: String, groupId: String?, updatedAt: Long = System.currentTimeMillis())
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMacro(macro: MacroEntity)
    
    @Update
    suspend fun updateMacro(macro: MacroEntity)
    
    @Delete
    suspend fun deleteMacro(macro: MacroEntity)
    
    @Query("DELETE FROM macros WHERE id = :id")
    suspend fun deleteMacroById(id: String)
    
    @Query("DELETE FROM macros WHERE group_id = :groupId")
    suspend fun deleteByGroupId(groupId: String)
}
