package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.ImportedGroupData
import hieu9779.automate.core.domain.model.MacroGroup
import kotlinx.coroutines.flow.Flow

interface MacroGroupRepository {
    fun getAllGroups(): Flow<List<MacroGroup>>
    fun getLocalGroups(): Flow<List<MacroGroup>>
    fun getImportedGroups(): Flow<List<MacroGroup>>
    suspend fun getGroupById(id: String): MacroGroup?
    suspend fun getGroupBySourceId(sourceGroupId: String): MacroGroup?
    suspend fun getGroupByPublishedId(publishedId: String): MacroGroup?

    /**
     * Author-owned (editable) groups that are linked to a published version on the
     * server. Used by [hieu9779.automate.core.domain.usecase.CheckImportUpdatesUseCase]
     * to detect newer versions the user published from another device.
     */
    suspend fun getOwnPublishedGroups(): List<MacroGroup>
    suspend fun insertGroup(group: MacroGroup)
    suspend fun updateGroup(group: MacroGroup)
    suspend fun deleteGroup(id: String)
    suspend fun deleteGroupWithContents(id: String)
    suspend fun reorderGroups(groupIds: List<String>)
    suspend fun moveGroupUp(groupId: String)
    suspend fun moveGroupDown(groupId: String)
    suspend fun getTemplateCountByGroup(groupId: String): Int

    /**
     * Update an imported group with new data from the server.
     * Updates macros and templates while preserving local settings.
     *
     * @param groupId Local group ID to update
     * @param importData New data from server
     */
    suspend fun updateImportedGroup(groupId: String, importData: ImportedGroupData)
}
