package hieu9779.automate.core.domain.model

/**
 * Data class representing all data needed to import a group locally.
 * This is the domain model converted from the API response.
 */
data class ImportedGroupData(
    val group: GroupData,
    val macros: List<ImportedMacroData>,
    val templates: List<ImportedTemplateData>
) {
    /**
     * Group metadata for import
     */
    data class GroupData(
        val id: String,
        val name: String,
        val description: String?,
        val icon: String,
        val color: Int,
        val mainMacroId: String?,
        val version: Int,
        val downloadCount: Int,
        val averageRating: Double,
        val ratingCount: Int,
        val authorId: String,
        val authorName: String?,
        /** Source screen width for cross-device coordinate scaling */
        val sourceScreenWidth: Int? = null,
        /** Source screen height for cross-device coordinate scaling */
        val sourceScreenHeight: Int? = null
    )
}

/**
 * Macro data for import, contains cloud ID for remapping.
 * localMacroId is the original local ID from the publisher (used for RunMacro remapping).
 */
data class ImportedMacroData(
    val cloudId: String,
    val localMacroId: String? = null,
    val name: String,
    val description: String?,
    val actions: List<MacroAction>,
    val variables: List<MacroVariable>,
    val variableGroupOrder: List<String> = emptyList(),
    val loopConfig: LoopConfiguration?,
    val displayOrder: Int,
    val isEnabled: Boolean
)

/**
 * Template data for import, contains cloud ID and URL for download.
 * localTemplateId is the original local ID from the publisher (used for template action remapping).
 */
data class ImportedTemplateData(
    val cloudId: String,
    val localTemplateId: String? = null,
    val name: String,
    val imageUrl: String,
    val width: Int,
    val height: Int,
    val threshold: Float,
    val roiX: Int?,
    val roiY: Int?,
    val roiWidth: Int?,
    val roiHeight: Int?
)

/**
 * Result of import operation
 */
sealed class ImportResult {
    /**
     * Import succeeded
     * @param groupId Local group ID
     * @param macroCount Number of macros imported
     * @param templateCount Number of templates imported
     */
    data class Success(
        val groupId: String,
        val macroCount: Int,
        val templateCount: Int
    ) : ImportResult()

    /**
     * Group was already imported before
     * @param groupId Existing local group ID
     * @param groupName Name of the existing group
     */
    data class AlreadyImported(
        val groupId: String,
        val groupName: String
    ) : ImportResult()

    /**
     * Restored a group that the current user originally published.
     *
     * Differs from [Success] in that the resulting local group is editable
     * (not a foreign import) and is linked back to the published group via
     * [hieu9779.automate.core.domain.model.MacroGroup.publishedId] so the
     * author can publish a new version later via `publishGroupVersion`.
     *
     * @param groupId Local group ID (newly created, editable)
     * @param groupName Name of the group
     * @param macroCount Number of macros restored
     * @param templateCount Number of templates restored
     */
    data class RestoredAsAuthor(
        val groupId: String,
        val groupName: String,
        val macroCount: Int,
        val templateCount: Int
    ) : ImportResult()

    /**
     * Import failed
     * @param error Error message
     */
    data class Error(
        val error: String,
        val cause: Throwable? = null
    ) : ImportResult()
}
