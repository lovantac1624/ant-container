package hieu9779.automate.core.data.repository

import hieu9779.automate.core.data.local.dao.MacroGroupDao
import hieu9779.automate.core.data.mapper.toDomain
import hieu9779.automate.core.data.mapper.toEntity
import hieu9779.automate.core.domain.model.ImportedGroupData
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

class MacroGroupRepositoryImpl(
    private val macroGroupDao: MacroGroupDao
) : MacroGroupRepository {

    override fun getAllGroups(): Flow<List<MacroGroup>> {
        return macroGroupDao.getAllGroups().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getLocalGroups(): Flow<List<MacroGroup>> {
        return macroGroupDao.getLocalGroups().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getImportedGroups(): Flow<List<MacroGroup>> {
        return macroGroupDao.getImportedGroups().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun getGroupById(id: String): MacroGroup? {
        return macroGroupDao.getGroupById(id)?.toDomain()
    }

    override suspend fun getGroupBySourceId(sourceGroupId: String): MacroGroup? {
        return macroGroupDao.getGroupBySourceId(sourceGroupId)?.toDomain()
    }

    override suspend fun getGroupByPublishedId(publishedId: String): MacroGroup? {
        return macroGroupDao.getGroupByPublishedId(publishedId)?.toDomain()
    }

    override suspend fun getOwnPublishedGroups(): List<MacroGroup> {
        return macroGroupDao.getOwnPublishedGroups().map { it.toDomain() }
    }

    override suspend fun insertGroup(group: MacroGroup) {
        val maxOrder = macroGroupDao.getMaxOrder() ?: -1
        val groupWithOrder = if (group.order == 0) {
            group.copy(order = maxOrder + 1)
        } else {
            group
        }
        macroGroupDao.insertGroup(groupWithOrder.toEntity())
    }

    override suspend fun updateGroup(group: MacroGroup) {
        macroGroupDao.updateGroup(group.toEntity())
    }

    override suspend fun deleteGroup(id: String) {
        macroGroupDao.deleteGroupAndClearMacros(id)
    }

    override suspend fun deleteGroupWithContents(id: String) {
        // Get template file paths for cleanup
        val templatePaths = macroGroupDao.getTemplatePathsByGroupId(id)

        // Delete from database (cascade)
        macroGroupDao.deleteGroupWithContents(id)

        // Clean up template files
        templatePaths.forEach { path ->
            try {
                val file = File(path)
                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                // Log but don't fail - file cleanup is best effort
            }
        }
    }

    override suspend fun getTemplateCountByGroup(groupId: String): Int {
        return macroGroupDao.getTemplateCountByGroupId(groupId)
    }

    override suspend fun reorderGroups(groupIds: List<String>) {
        groupIds.forEachIndexed { index, groupId ->
            macroGroupDao.updateGroupOrder(groupId, index)
        }
    }

    override suspend fun moveGroupUp(groupId: String) {
        val groups = macroGroupDao.getAllGroups().first()
        val currentIndex = groups.indexOfFirst { it.id == groupId }

        if (currentIndex > 0) {
            val currentGroup = groups[currentIndex]
            val aboveGroup = groups[currentIndex - 1]

            // Swap orders
            macroGroupDao.updateGroupOrder(currentGroup.id, aboveGroup.order)
            macroGroupDao.updateGroupOrder(aboveGroup.id, currentGroup.order)
        }
    }

    override suspend fun moveGroupDown(groupId: String) {
        val groups = macroGroupDao.getAllGroups().first()
        val currentIndex = groups.indexOfFirst { it.id == groupId }

        if (currentIndex >= 0 && currentIndex < groups.size - 1) {
            val currentGroup = groups[currentIndex]
            val belowGroup = groups[currentIndex + 1]

            // Swap orders
            macroGroupDao.updateGroupOrder(currentGroup.id, belowGroup.order)
            macroGroupDao.updateGroupOrder(belowGroup.id, currentGroup.order)
        }
    }

    override suspend fun updateImportedGroup(
        groupId: String,
        importData: ImportedGroupData
    ) {
        val existingGroup = macroGroupDao.getGroupById(groupId)
            ?: throw IllegalStateException("Group not found: $groupId")

        // Update group metadata with new version
        val updatedGroup = existingGroup.copy(
            name = importData.group.name,
            description = importData.group.description ?: "",
            lastSyncedVersion = importData.group.version,
            updatedAt = System.currentTimeMillis()
        )
        macroGroupDao.updateGroup(updatedGroup)

        // Note: Updating macros and templates is complex and should be handled
        // by a dedicated UseCase that:
        // 1. Maps cloud IDs to local IDs
        // 2. Updates existing macros, adds new ones, removes deleted ones
        // 3. Downloads new templates, updates existing, removes deleted
        //
        // For now, just update the group metadata and version.
        // Full content update will be implemented in UpdateImportedGroupUseCase.
    }
}
