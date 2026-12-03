package hieu9779.automate.core.domain.usecase

import android.content.Context
import hieu9779.automate.core.domain.model.ImportResult
import hieu9779.automate.core.domain.model.ImportedGroupData
import hieu9779.automate.core.domain.model.ImportedMacroData
import hieu9779.automate.core.domain.model.ImportedTemplateData
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.GalleryRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.model.LoopConfiguration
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
 * Use case to import a published group from the gallery.
 *
 * Import flow:
 * 1. Fetch full group data from API (group + macros + templates)
 * 2. Generate new local UUIDs for group, macros, templates
 * 3. Download template images to local storage
 * 4. Remap template IDs in action JSONs
 * 5. Remap macro IDs in RunMacro actions
 * 6. Save all to local Room database
 *
 * @param galleryRepository Repository for fetching from cloud
 * @param macroGroupRepository Repository for local groups
 * @param macroRepository Repository for local macros
 * @param templateRepository Repository for local templates
 * @param context Android context for file operations
 */
class ImportGroupUseCase(
    private val galleryRepository: GalleryRepository,
    private val macroGroupRepository: MacroGroupRepository,
    private val macroRepository: MacroRepository,
    private val templateRepository: TemplateRepository,
    private val context: Context,
    private val authRepository: AuthRepository
) {
    private val remapper = ActionTemplateRemapper.instance

    /**
     * Import a group from the gallery.
     *
     * @param groupId Published group ID to import
     * @return ImportResult.Success with local group ID or ImportResult.Error
     */
    suspend operator fun invoke(groupId: String): ImportResult {
        return withContext(Dispatchers.IO) {
            try {
                // Step 1: Fetch full data from API up-front so we can decide whether the
                // current user is the original author of the published group.
                val importData = galleryRepository.fetchGroupForImport(groupId).getOrElse { e ->
                    return@withContext ImportResult.Error("Failed to fetch group: ${e.message}", e)
                }

                val currentUserId = authRepository.getCurrentUserId()
                val isAuthor = currentUserId != null && currentUserId == importData.group.authorId

                // Idempotent duplicate check (different lookup key per branch):
                // - Author: identify own restored group via published_id
                // - Foreign import: identify via source_group_id (existing behaviour)
                val existingGroup = if (isAuthor) {
                    macroGroupRepository.getGroupByPublishedId(groupId)
                        ?: macroGroupRepository.getGroupBySourceId(groupId)
                } else {
                    macroGroupRepository.getGroupBySourceId(groupId)
                }
                if (existingGroup != null) {
                    // Group already imported / restored - refresh variableGroupOrder for existing macros
                    // so users don't need to delete and re-import to get the latest schema.
                    try {
                        updateExistingMacrosVariableGroupOrder(existingGroup.id, importData.macros)
                    } catch (e: Exception) {
                        Timber.w(e, "Failed to update variableGroupOrder for existing group")
                    }

                    return@withContext ImportResult.AlreadyImported(
                        groupId = existingGroup.id,
                        groupName = existingGroup.name
                    )
                }

                // Step 2: Generate local UUIDs
                val localGroupId = UUID.randomUUID().toString()
                // Template mapping: use localTemplateId (original publisher's ID) as key if available,
                // since actions reference the original local IDs, not cloud IDs
                val templateMapping = mutableMapOf<String, String>()
                // Macro mapping: use localMacroId (original publisher's ID) as key if available,
                // since RunMacro actions reference the original local IDs
                val macroMapping = mutableMapOf<String, String>()

                // Pre-generate all IDs with proper key (localId or cloudId as fallback)
                // CRITICAL: Check if IDs already exist in local DB to prevent overwriting
                // (e.g., when user imports their own published group)
                importData.templates.forEach { template ->
                    val candidateId = template.localTemplateId
                    val newLocalId = if (candidateId != null) {
                        // Check if this ID already exists locally (e.g., user importing own group)
                        val existing = templateRepository.getTemplateById(candidateId)
                        if (existing != null) {
                            Timber.w("Template ID '$candidateId' already exists locally, generating new UUID to prevent collision")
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
                        // Check if this ID already exists locally (e.g., user importing own group)
                        val existing = macroRepository.getMacroById(candidateId)
                        if (existing != null) {
                            Timber.w("Macro ID '$candidateId' already exists locally, generating new UUID to prevent collision")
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

                // Step 3: Download template images in parallel
                val downloadResults = downloadTemplates(importData.templates, templateMapping)
                val successfulDownloads = downloadResults.filterValues { it != null }

                // Some template downloads may have failed, continue with successful ones

                // Step 4 & 5: Remap IDs and create local entities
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

                // Remap main macro ID
                val localMainMacroId = macroMapping[importData.group.mainMacroId]
                    ?: macroMapping.values.firstOrNull() // fallback to first macro
                    ?: return@withContext ImportResult.Error("No valid main macro after import")

                // Step 6: Create local group entity. Author-restored groups are NOT marked
                // as imported (sourceGroupId = null) so they remain editable. We instead set
                // isPublished + publishedId so future edits flow back to the same row in the
                // gallery via publishGroupVersion.
                val localGroup = if (isAuthor) {
                    MacroGroup(
                        id = localGroupId,
                        name = importData.group.name,
                        icon = importData.group.icon,
                        color = importData.group.color.toLong(),
                        description = importData.group.description ?: "",
                        order = 0,
                        isPublished = true,
                        publishedId = importData.group.id,
                        sourceGroupId = null,
                        sourceAuthorId = null,
                        sourceAuthorName = null,
                        isLinked = false,
                        lastSyncedVersion = importData.group.version,
                        autoUpdate = false,
                        mainMacroId = localMainMacroId,
                        // Author restore on a different device may still benefit from preserving
                        // the source screen dimensions for cross-device scaling.
                        sourceScreenWidth = importData.group.sourceScreenWidth,
                        sourceScreenHeight = importData.group.sourceScreenHeight,
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                } else {
                    MacroGroup(
                        id = localGroupId,
                        name = importData.group.name,
                        icon = importData.group.icon,
                        color = importData.group.color.toLong(),
                        description = importData.group.description ?: "",
                        order = 0,
                        isPublished = false,
                        publishedId = null,
                        sourceGroupId = importData.group.id,
                        sourceAuthorId = importData.group.authorId,
                        sourceAuthorName = importData.group.authorName,
                        isLinked = true,
                        lastSyncedVersion = importData.group.version,
                        autoUpdate = true,
                        mainMacroId = localMainMacroId,
                        sourceScreenWidth = importData.group.sourceScreenWidth,
                        sourceScreenHeight = importData.group.sourceScreenHeight,
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                }

                // Save all to database
                macroGroupRepository.insertGroup(localGroup)
                localMacros.forEach { macro ->
                    macroRepository.insertMacro(macro)
                }
                localTemplates.forEach { template ->
                    templateRepository.insertTemplate(template)
                }

                if (isAuthor) {
                    ImportResult.RestoredAsAuthor(
                        groupId = localGroupId,
                        groupName = localGroup.name,
                        macroCount = localMacros.size,
                        templateCount = localTemplates.size
                    )
                } else {
                    ImportResult.Success(
                        groupId = localGroupId,
                        macroCount = localMacros.size,
                        templateCount = localTemplates.size
                    )
                }

            } catch (e: Exception) {
                ImportResult.Error("Import failed: ${e.message}", e)
            }
        }
    }

    /**
     * Download template images in parallel.
     * @return Map of cloud ID to local file path (null if failed)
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
        // Remap template and macro IDs in actions
        val remappedActions = remapper.remap(
            actions = macroData.actions,
            templateMapping = templateMapping,
            macroMapping = macroMapping
        )

        val macro = Macro(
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

        return macro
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

    /**
     * Update variableGroupOrder for existing macros in an already-imported group.
     * This is called when user tries to import a group that was already imported,
     * to ensure the variableGroupOrder is updated without requiring delete & re-import.
     */
    private suspend fun updateExistingMacrosVariableGroupOrder(
        localGroupId: String,
        importedMacros: List<ImportedMacroData>
    ) {
        // Get existing macros in the group
        val existingMacros = macroRepository.getMacrosByGroupId(localGroupId).first()

        // Create a map of macro name to variableGroupOrder from imported data
        val variableGroupOrderByName = importedMacros.associate {
            it.name to it.variableGroupOrder
        }

        // Update each existing macro if it has a matching imported macro with non-empty variableGroupOrder
        for (macro in existingMacros) {
            val newOrder = variableGroupOrderByName[macro.name]
            if (newOrder != null && newOrder.isNotEmpty() && macro.variableGroupOrder.isEmpty()) {
                val updatedMacro = macro.copy(
                    variableGroupOrder = newOrder,
                    updatedAt = System.currentTimeMillis()
                )
                macroRepository.updateMacro(updatedMacro)
            }
        }
    }
}
