package hieu9779.automate.core.data.local.dao

import androidx.room.*
import hieu9779.automate.core.data.local.entity.MacroGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MacroGroupDao {
    @Query("SELECT * FROM macro_groups ORDER BY display_order ASC")
    fun getAllGroups(): Flow<List<MacroGroupEntity>>

    @Query("SELECT * FROM macro_groups WHERE source_group_id IS NULL ORDER BY display_order ASC")
    fun getLocalGroups(): Flow<List<MacroGroupEntity>>

    @Query("SELECT * FROM macro_groups WHERE source_group_id IS NOT NULL ORDER BY display_order ASC")
    fun getImportedGroups(): Flow<List<MacroGroupEntity>>

    @Query("SELECT * FROM macro_groups WHERE id = :id")
    suspend fun getGroupById(id: String): MacroGroupEntity?

    @Query("SELECT * FROM macro_groups WHERE source_group_id = :sourceGroupId LIMIT 1")
    suspend fun getGroupBySourceId(sourceGroupId: String): MacroGroupEntity?

    @Query("SELECT * FROM macro_groups WHERE published_id = :publishedId LIMIT 1")
    suspend fun getGroupByPublishedId(publishedId: String): MacroGroupEntity?

    /**
     * Author-owned (locally editable) groups that are linked to a published version.
     * Used to detect newer versions published from the user's other devices.
     * Excludes foreign imports (source_group_id IS NULL).
     */
    @Query("SELECT * FROM macro_groups WHERE published_id IS NOT NULL AND is_published = 1 AND source_group_id IS NULL ORDER BY display_order ASC")
    suspend fun getOwnPublishedGroups(): List<MacroGroupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: MacroGroupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(groups: List<MacroGroupEntity>)

    @Update
    suspend fun updateGroup(group: MacroGroupEntity)

    @Query("DELETE FROM macro_groups WHERE id = :id")
    suspend fun deleteGroupById(id: String)

    @Query("UPDATE macros SET group_id = NULL WHERE group_id = :groupId")
    suspend fun clearMacrosFromGroup(groupId: String)

    @Query("DELETE FROM macros WHERE group_id = :groupId")
    suspend fun deleteMacrosByGroupId(groupId: String)

    @Query("SELECT id FROM macros WHERE group_id = :groupId")
    suspend fun getMacroIdsByGroupId(groupId: String): List<String>

    @Query("SELECT MAX(display_order) FROM macro_groups")
    suspend fun getMaxOrder(): Int?

    @Query("UPDATE macro_groups SET display_order = :newOrder WHERE id = :groupId")
    suspend fun updateGroupOrder(groupId: String, newOrder: Int)

    @Query("SELECT COUNT(*) FROM templates WHERE group_id = :groupId")
    suspend fun getTemplateCountByGroupId(groupId: String): Int

    @Query("DELETE FROM templates WHERE group_id = :groupId")
    suspend fun deleteTemplatesByGroupId(groupId: String)

    @Query("SELECT image_path FROM templates WHERE group_id = :groupId")
    suspend fun getTemplatePathsByGroupId(groupId: String): List<String>

    @Transaction
    suspend fun deleteGroupAndClearMacros(groupId: String) {
        clearMacrosFromGroup(groupId)
        deleteGroupById(groupId)
    }

    @Transaction
    suspend fun deleteGroupWithContents(groupId: String) {
        // Delete templates first
        deleteTemplatesByGroupId(groupId)
        // Delete macros
        deleteMacrosByGroupId(groupId)
        // Delete group
        deleteGroupById(groupId)
    }
}
