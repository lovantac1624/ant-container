package hieu9779.automate.core.data.local.dao

import androidx.room.*
import hieu9779.automate.core.data.local.entity.TemplateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TemplateDao {
    @Query("SELECT * FROM templates ORDER BY created_at DESC")
    fun getAllTemplates(): Flow<List<TemplateEntity>>
    
    @Query("SELECT * FROM templates WHERE id = :id")
    suspend fun getTemplateById(id: String): TemplateEntity?
    
    @Query("SELECT COUNT(*) FROM templates")
    suspend fun getTemplateCount(): Int
    
    @Query("SELECT * FROM templates WHERE name LIKE '%' || :query || '%'")
    fun searchTemplates(query: String): Flow<List<TemplateEntity>>
    
    /**
     * Get templates by group ID.
     * If groupId is null, returns templates that don't belong to any group (ungrouped).
     */
    @Query("SELECT * FROM templates WHERE group_id = :groupId ORDER BY created_at DESC")
    fun getTemplatesByGroup(groupId: String): Flow<List<TemplateEntity>>
    
    /**
     * Get ungrouped templates (where group_id is NULL).
     */
    @Query("SELECT * FROM templates WHERE group_id IS NULL ORDER BY created_at DESC")
    fun getUngroupedTemplates(): Flow<List<TemplateEntity>>
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: TemplateEntity)
    
    @Delete
    suspend fun deleteTemplate(template: TemplateEntity)
    
    @Query("SELECT * FROM templates WHERE group_id = :groupId")
    suspend fun getTemplatesByGroupIdSync(groupId: String): List<TemplateEntity>
    
    @Query("DELETE FROM templates WHERE group_id = :groupId")
    suspend fun deleteByGroupId(groupId: String)
}
