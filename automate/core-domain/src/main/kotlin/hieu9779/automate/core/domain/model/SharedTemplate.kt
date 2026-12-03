package hieu9779.automate.core.domain.model

/**
 * A template shared as part of a shared macro
 */
data class SharedTemplate(
    val id: String,
    val authorId: String,
    val sharedMacroId: String? = null,
    
    // Content
    val name: String,
    val description: String? = null,
    val imageUrl: String,
    
    // Detection settings
    val matchThreshold: Float = 0.8f,
    val searchArea: Region? = null,
    
    // Timestamps
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * A user's import of a shared template
 */
data class TemplateImport(
    val id: String,
    val userId: String,
    val sharedTemplateId: String,
    val localImagePath: String? = null,
    val importedAt: Long = System.currentTimeMillis()
)
