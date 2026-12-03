package hieu9779.automate.core.domain.model

/**
 * A group of macros published to the public gallery.
 * Groups are the primary sharing unit in the Gallery.
 */
data class PublishedGroup(
    val id: String,
    val authorId: String,
    val authorName: String? = null,

    // Content
    val name: String,
    val description: String? = null,
    val categoryId: String = "other",
    val tags: List<String> = emptyList(),
    val icon: String = "Folder",
    val color: Int = 0xFF6200EE.toInt(),

    // Entry point
    val mainMacroId: String? = null,

    // Statistics
    val macroCount: Int = 0,
    val templateCount: Int = 0,
    val downloadCount: Int = 0,
    val ratingSum: Double = 0.0,
    val ratingCount: Int = 0,

    // Moderation
    val status: PublishedGroupStatus = PublishedGroupStatus.PENDING,

    // Featuring
    val isFeatured: Boolean = false,

    // Versioning
    val version: Int = 1,
    val changelog: String? = null,

    // Timestamps
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * Calculate average rating (0.0 if no ratings)
     */
    val averageRating: Double
        get() = if (ratingCount > 0) ratingSum / ratingCount else 0.0
}

/**
 * Status of a published group in moderation workflow
 */
enum class PublishedGroupStatus {
    PENDING,    // Awaiting moderation
    APPROVED,   // Visible in gallery
    REJECTED,   // Rejected by moderator
    REMOVED     // Removed by author or admin
}

/**
 * Full published group data including macros and templates.
 * Used for group detail view and import.
 */
data class PublishedGroupDetail(
    val group: PublishedGroup,
    val macros: List<PublishedMacro>,
    val templates: List<PublishedTemplate>,
    val recentReviews: List<GroupReview> = emptyList()
)

/**
 * A macro within a published group
 */
data class PublishedMacro(
    val id: String,
    val name: String,
    val description: String? = null,
    val actions: List<MacroAction>,
    val variables: List<MacroVariable> = emptyList(),
    val loopConfig: LoopConfiguration? = null,
    val displayOrder: Int = 0
)

/**
 * A template within a published group
 */
data class PublishedTemplate(
    val id: String,
    val name: String,
    val imageUrl: String,
    val width: Int,
    val height: Int,
    val threshold: Float = 0.8f,
    val roi: TemplateRoi? = null
)

/**
 * Region of Interest for a template
 */
data class TemplateRoi(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * A review for a published group
 */
data class GroupReview(
    val id: String,
    val userId: String,
    val userName: String = "Anonymous",
    val rating: Int,
    val comment: String? = null,
    val helpfulCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Information about an available update for a group linked to a published version.
 *
 * For foreign imports (`isOwnPublished = false`):
 * - [sourceGroupId] = the local row's `source_group_id` = published_groups.id
 * - update means the original author published a newer version
 *
 * For own-published groups (`isOwnPublished = true`, restored / synced from another device):
 * - [sourceGroupId] = the local row's `published_id` = published_groups.id
 * - update means the same user published a newer version from a different device;
 *   applying the update will OVERWRITE local edits (callers MUST confirm with user)
 */
data class GroupUpdateInfo(
    val sourceGroupId: String,
    val currentVersion: Int,
    val latestVersion: Int,
    val changelog: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val isOwnPublished: Boolean = false
) {
    val hasUpdate: Boolean get() = latestVersion > currentVersion
}

/**
 * Analytics data for a published group (author dashboard)
 */
data class GroupAnalytics(
    val groupId: String,
    val groupName: String,
    val totalDownloads: Int,
    val downloadsToday: Int = 0,
    val downloadsThisWeek: Int = 0,
    val downloadsThisMonth: Int = 0,
    val averageRating: Double,
    val ratingCount: Int,
    val ratingBreakdown: RatingBreakdown,
    val recentReviews: List<AnalyticsReview> = emptyList(),
    val versionHistory: List<VersionHistory> = emptyList()
)

/**
 * Rating breakdown by star count
 */
data class RatingBreakdown(
    val fiveStar: Int = 0,
    val fourStar: Int = 0,
    val threeStar: Int = 0,
    val twoStar: Int = 0,
    val oneStar: Int = 0
)

/**
 * Review summary for analytics
 */
data class AnalyticsReview(
    val id: String,
    val userName: String,
    val rating: Int,
    val comment: String? = null,
    val createdAt: Long,
    val helpfulCount: Int = 0
)

/**
 * Version history entry
 */
data class VersionHistory(
    val version: Int,
    val changelog: String? = null,
    val publishedAt: Long,
    val downloads: Int = 0
)
