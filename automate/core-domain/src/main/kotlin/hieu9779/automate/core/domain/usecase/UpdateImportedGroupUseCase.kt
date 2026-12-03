package hieu9779.automate.core.domain.usecase

import android.content.Context
import hieu9779.automate.core.domain.model.ImportedGroupData
import hieu9779.automate.core.domain.model.ImportedMacroData
import hieu9779.automate.core.domain.model.ImportedTemplateData
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.repository.GalleryRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.util.ActionTemplateRemapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.net.URL
import java.util.UUID

/**
 * Use case to update an imported group to the latest version.
 * 
 * Update flow:
 * 1. Fetch latest group data from API
 * 2. Delete existing macros and templates for this group
 * 3. Re-import macros and templates with new IDs
 * 4. Update group metadata with new version
 */
class UpdateImportedGroupUseCase(
    private val galleryRepository: GalleryRepository,
    private val macroGroupRepository: MacroGroupRepository,
    private val macroRepository: MacroRepository,
    private val templateRepository: TemplateRepository,
    private val settingsRepository: SettingsRepository,
    private val context: Context
) {
    private val remapper = ActionTemplateRemapper.instance
    
    /**
     * Update an imported group to the latest version.
     * 
     * @param localGroupId Local group ID to update
     * @param sourceGroupId Published group ID on server
     * @return Result with Unit on success or error
     */
    suspend operator fun invoke(localGroupId: String, sourceGroupId: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            runCatching {
                // Step 1: Get existing local group
                val existingGroup = macroGroupRepository.getGroupById(localGroupId)
                    ?: throw IllegalStateException("Local group not found: $localGroupId")
                
                // Step 2: Fetch latest data from server
                val importData = galleryRepository.fetchGroupUpdate(sourceGroupId).getOrThrow()
                
                // Step 2.5: Collect old macro IDs before deletion (for user data migration)
                val existingMacros = macroRepository.getMacrosByGroupId(localGroupId).first()
                val oldMacroIdByName = existingMacros.associate { it.name to it.id }
                
                // Step 3: Delete existing macros and templates for this group
                macroRepository.deleteByGroupId(localGroupId)
                templateRepository.deleteByGroupId(localGroupId)
                
                // Step 4: Generate new local UUIDs for macros and templates
                // Template mapping: use localTemplateId (original publisher's ID) as key if available,
                // since actions reference the original local IDs, not cloud IDs
                val templateMapping = mutableMapOf<String, String>()
                // Macro mapping: use localMacroId (original publisher's ID) as key if available,
                // since RunMacro actions reference the original local IDs
                val macroMapping = mutableMapOf<String, String>()
                
                importData.templates.forEach { template ->
                    val candidateId = template.localTemplateId
                    val newLocalId = if (candidateId != null) {
                        // Check if this ID exists in another group (not the one being updated)
                        val existing = templateRepository.getTemplateById(candidateId)
                        if (existing != null && existing.groupId != localGroupId) {
                            Timber.w("Template ID '$candidateId' belongs to another group, generating new UUID")
                            UUID.randomUUID().toString()
                        } else {
                            candidateId
                        }
                    } else {
                        UUID.randomUUID().toString()
                    }
                    val mappingKey = template.localTemplateId ?: template.cloudId
                    templateMapping[mappingKey] = newLocalId
                    // Also map by cloudId for backwards compatibility
                    if (template.localTemplateId != null) {
                        templateMapping[template.cloudId] = newLocalId
                    }
                }
                importData.macros.forEach { macro ->
                    val candidateId = macro.localMacroId
                    val newLocalId = if (candidateId != null) {
                        // Check if this ID exists in another group (not the one being updated)
                        val existing = macroRepository.getMacroById(candidateId)
                        if (existing != null && existing.groupId != localGroupId) {
                            Timber.w("Macro ID '$candidateId' belongs to another group, generating new UUID")
                            UUID.randomUUID().toString()
                        } else {
                            candidateId
                        }
                    } else {
                        UUID.randomUUID().toString()
                    }
                    val mappingKey = macro.localMacroId ?: macro.cloudId
                    macroMapping[mappingKey] = newLocalId
                    // Also map by cloudId for backwards compatibility
                    if (macro.localMacroId != null) {
                        macroMapping[macro.cloudId] = newLocalId
                    }
                }
                
                // Step 5: Download template images in parallel
                val downloadResults = downloadTemplates(importData.templates, templateMapping)
                val successfulDownloads = downloadResults.filterValues { it != null }
                
                // Step 6: Create local macros with remapped IDs
                val localMacros = importData.macros.map { macroData ->
                    val mappingKey = macroData.localMacroId ?: macroData.cloudId
                    createLocalMacro(
                        macroData = macroData,
                        localId = macroMapping[mappingKey]!!,
                        localGroupId = localGroupId,
                        templateMapping = templateMapping,
                        macroMapping = macroMapping
                    )
                }
                
                // Step 7: Create local templates
                val localTemplates = importData.templates.mapNotNull { templateData ->
                    val localPath = successfulDownloads[templateData.cloudId]
                    if (localPath != null) {
                        val mappingKey = templateData.localTemplateId ?: templateData.cloudId
                        createLocalTemplate(
                            templateData = templateData,
                            localId = templateMapping[mappingKey]!!,
                            localGroupId = localGroupId,
                            localImagePath = localPath
                        )
                    } else null
                }
                
                // Step 8: Remap main macro ID
                val localMainMacroId = macroMapping[importData.group.mainMacroId]
                    ?: macroMapping.values.firstOrNull()
                    ?: throw IllegalStateException("No valid main macro after update")
                
                // Step 9: Update group metadata
                val updatedGroup = existingGroup.copy(
                    name = importData.group.name,
                    description = importData.group.description ?: "",
                    icon = importData.group.icon,
                    color = importData.group.color.toLong(),
                    mainMacroId = localMainMacroId,
                    lastSyncedVersion = importData.group.version,
                    updatedAt = System.currentTimeMillis()
                )
                
                // Step 10: Save to database
                macroGroupRepository.updateGroup(updatedGroup)
                localMacros.forEach { macro ->
                    macroRepository.insertMacro(macro)
                }
                localTemplates.forEach { template ->
                    templateRepository.insertTemplate(template)
                }
                
                // Step 11: Migrate user data (presets, cached values, expanded groups)
                // For existing users who had random UUIDs, migrate to stable localMacroId
                for (macroData in importData.macros) {
                    val oldMacroId = oldMacroIdByName[macroData.name] ?: continue
                    val mappingKey = macroData.localMacroId ?: macroData.cloudId
                    val newMacroId = macroMapping[mappingKey] ?: continue
                    if (oldMacroId != newMacroId) {
                        try {
                            settingsRepository.migrateMacroUserData(oldMacroId, newMacroId)
                            Timber.d("Migrated user data for macro '${macroData.name}': $oldMacroId → $newMacroId")
                        } catch (e: Exception) {
                            Timber.w(e, "Failed to migrate user data for macro '${macroData.name}'")
                        }
                    }
                }
            }
        }
    }
    
    /**
     * Download template images in parallel.
     */
    private suspend fun downloadTemplates(
        templates: List<ImportedTemplateData>,
        templateMapping: Map<String, String>
    ): Map<String, String?> = withContext(Dispatchers.IO) {
        val templatesDir = File(context.filesDir, "templates").apply { mkdirs() }
        
        templates.map { template ->
            async {
                try {
                    val localId = templateMapping[template.cloudId]!!
                    val extension = template.imageUrl.substringAfterLast('.', "png")
                    val localFile = File(templatesDir, "$localId.$extension")
                    
                    URL(template.imageUrl).openStream().use { input ->
                        localFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    
                    template.cloudId to localFile.absolutePath
                    
                } catch (e: Exception) {
                    template.cloudId to null
                }
            }
        }.awaitAll().toMap()
    }
    
    /**
     * Create local Macro entity with remapped IDs.
     */
    private fun createLocalMacro(
        macroData: ImportedMacroData,
        localId: String,
        localGroupId: String,
        templateMapping: Map<String, String>,
        macroMapping: Map<String, String>
    ): Macro {
        val remappedActions = remapper.remap(
            actions = macroData.actions,
            templateMapping = templateMapping,
            macroMapping = macroMapping
        )
        
        return Macro(
            id = localId,
            name = macroData.name,
            actions = remappedActions,
            variables = macroData.variables,
            variableGroupOrder = macroData.variableGroupOrder,
            loopConfig = macroData.loopConfig ?: LoopConfiguration.DEFAULT,
            groupId = localGroupId,
            isEnabled = macroData.isEnabled,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
    }
    
    /**
     * Create local Template entity.
     */
    private fun createLocalTemplate(
        templateData: ImportedTemplateData,
        localId: String,
        localGroupId: String,
        localImagePath: String
    ): Template {
        return Template(
            id = localId,
            name = templateData.name,
            imagePath = localImagePath,
            width = templateData.width,
            height = templateData.height,
            threshold = templateData.threshold,
            roiX = templateData.roiX,
            roiY = templateData.roiY,
            roiWidth = templateData.roiWidth,
            roiHeight = templateData.roiHeight,
            groupId = localGroupId,
            createdAt = System.currentTimeMillis()
        )
    }
}
