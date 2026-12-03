package hieu9779.automate.core.domain.model

/**
 * A macro shared to the public gallery by a Pro user
 */
data class SharedMacro(
    val id: String,
    val authorId: String,
    val authorName: String? = null,
    
    // Content
    val name: String,
    val description: String? = null,
    val categoryId: String = "other",
    val tags: List<String> = emptyList(),
    val iconUrl: String? = null,
    
    // Macro data
    val actions: List<MacroAction>,
    val variables: List<MacroVariable> = emptyList(),
    val loopConfig: LoopConfiguration? = null,
    
    // Template dependencies
    val requiredTemplates: List<SharedTemplateInfo> = emptyList(),
    
    // Statistics
    val downloadCount: Int = 0,
    val ratingSum: Double = 0.0,
    val ratingCount: Int = 0,
    
    // Moderation
    val status: SharedMacroStatus = SharedMacroStatus.PENDING,
    val moderationNote: String? = null,
    
    // Featuring
    val isFeatured: Boolean = false,
    
    // Versioning
    val version: Int = 1,
    val changelog: String? = null,
    
    // Timestamps
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    
    // Soft delete (null = not deleted)
    val deletedAt: Long? = null
) {
    /**
     * Check if macro is soft-deleted
     */
    val isDeleted: Boolean
        get() = deletedAt != null
    
    /**
     * Calculate average rating (0.0 if no ratings)
     */
    val averageRating: Double
        get() = if (ratingCount > 0) ratingSum / ratingCount else 0.0
}

/**
 * Minimal template info for display in macro details
 */
data class SharedTemplateInfo(
    val id: String,
    val name: String,
    val description: String? = null
)

/**
 * Status of a shared macro in moderation workflow
 */
enum class SharedMacroStatus {
    PENDING,    // Awaiting moderation
    APPROVED,   // Visible in gallery
    REJECTED,   // Rejected by moderator
    REMOVED     // Removed by author or admin
}
