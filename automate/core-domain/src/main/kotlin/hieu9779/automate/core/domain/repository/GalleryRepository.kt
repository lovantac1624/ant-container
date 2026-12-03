package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.GroupAnalytics
import hieu9779.automate.core.domain.model.GroupReview
import hieu9779.automate.core.domain.model.GroupUpdateInfo
import hieu9779.automate.core.domain.model.HelpfulVoteResult
import hieu9779.automate.core.domain.model.ImportedGroupData
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroCategory
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.PublishedGroup
import hieu9779.automate.core.domain.model.PublishedGroupDetail
import hieu9779.automate.core.domain.model.Template

/**
 * Repository interface for Gallery operations.
 * 
 * Model: Published Groups (group-based sharing)
 * - Users browse and import entire groups with macros + templates
 * - Reviews are attached to groups
 * - Authors can publish, update, and manage their groups
 */
interface GalleryRepository {
    
    // ==================== CATEGORIES ====================
    
    /**
     * Get all categories for filtering
     */
    suspend fun getCategories(): Result<List<MacroCategory>>
    
    // ==================== AUTH ====================
    
    /**
     * Check if user is logged in
     */
    suspend fun isLoggedIn(): Boolean
    
    // ==================== GROUPS - BROWSE ====================
    
    /**
     * Get published groups with optional filtering
     */
    suspend fun getPublishedGroups(
        categoryId: String? = null,
        search: String? = null,
        sortBy: GroupSortOption = GroupSortOption.POPULAR,
        featured: Boolean? = null,
        page: Int = 1,
        pageSize: Int = 20
    ): Result<PaginatedGroups>
    
    /**
     * Get group details including macros and templates
     */
    suspend fun getGroupDetail(groupId: String): Result<PublishedGroupDetail>
    
    // ==================== GROUPS - IMPORT ====================
    
    /**
     * Fetch full group data for import (calls n8n import endpoint)
     * Increments download count on server
     * 
     * @param groupId Published group ID
     * @return Full import data including group, macros, and templates
     */
    suspend fun fetchGroupForImport(groupId: String): Result<ImportedGroupData>
    
    /**
     * Check for updates on imported groups.
     * Compares local lastSyncedVersion with server version.
     * 
     * @param groupVersions Map of sourceGroupId to lastSyncedVersion
     * @return List of groups that have updates available
     */
    suspend fun checkGroupUpdates(
        groupVersions: Map<String, Int>
    ): Result<List<GroupUpdateInfo>>
    
    /**
     * Fetch updated group data for re-import.
     * Called when user confirms update.
     * 
     * @param sourceGroupId Published group ID on server
     * @return Full import data with updated content
     */
    suspend fun fetchGroupUpdate(sourceGroupId: String): Result<ImportedGroupData>
    
    /**
     * Update an imported group to the latest version.
     * Fetches new data from server and updates local database.
     * 
     * @param localGroupId Local group ID to update
     * @param sourceGroupId Published group ID on server
     * @return Success or failure
     */
    suspend fun updateImportedGroup(localGroupId: String, sourceGroupId: String): Result<Unit>

    // ==================== GROUPS - PUBLISH (Pro) ====================
    
    /**
     * Check if current user has Pro subscription
     */
    suspend fun isProUser(): Result<Boolean>
    
    /**
     * Publish a group to gallery (Pro only).
     * This uploads all macros and templates in the group.
     * 
     * @param group Local group to publish
     * @param name Display name for the published group
     * @param description Description of what the group does
     * @param categoryId Category for discoverability
     * @param tags Tags for search
     * @param mainMacroId Optional entry point macro ID
     * @param macros Macros in the group
     * @param templates Templates used by macros
     * @return Published group data with new server ID
     */
    suspend fun publishGroup(
        group: MacroGroup,
        name: String,
        description: String,
        categoryId: String,
        tags: List<String>,
        mainMacroId: String? = null,
        macros: List<Macro>,
        templates: List<Template>
    ): Result<PublishedGroup>
    
    /**
     * Update a published group's metadata.
     * Does not update macros/templates - use publishGroupVersion for that.
     */
    suspend fun updatePublishedGroup(
        publishedGroupId: String,
        name: String? = null,
        description: String? = null,
        categoryId: String? = null,
        tags: List<String>? = null,
        mainMacroId: String? = null
    ): Result<PublishedGroup>
    
    /**
     * Publish a new version of a group (Pro only).
     * Uploads updated macros/templates and bumps version.
     * 
     * @param publishedGroupId Server-side published group ID
     * @param changelog Description of changes
     * @param mainMacroId Local ID of the main macro (entry point)
     * @param macros List of macros to publish
     * @param templates List of templates to publish
     * @param group Local group (for source screen dimensions)
     * @return Updated published group
     */
    suspend fun publishGroupVersion(
        publishedGroupId: String,
        changelog: String,
        mainMacroId: String?,
        macros: List<Macro>,
        templates: List<Template>,
        group: MacroGroup? = null
    ): Result<PublishedGroup>
    
    /**
     * Get user's published groups (author dashboard)
     */
    suspend fun getMyPublishedGroups(): Result<List<PublishedGroup>>
    
    /**
     * Delete a published group (author only)
     */
    suspend fun deletePublishedGroup(groupId: String): Result<Unit>
    
    /**
     * Get analytics for a published group (author only)
     */
    suspend fun getGroupAnalytics(groupId: String): Result<GroupAnalytics>

    // ==================== REVIEWS ====================
    
    /**
     * Submit a review for a group
     * One review per user per group
     */
    suspend fun submitGroupReview(
        groupId: String,
        rating: Int,
        comment: String? = null
    ): Result<GroupReview>
    
    /**
     * Get reviews for a group (paginated)
     */
    suspend fun getGroupReviews(
        groupId: String,
        sortBy: ReviewSortOption = ReviewSortOption.NEWEST,
        page: Int = 1,
        pageSize: Int = 20
    ): Result<List<GroupReview>>
    
    /**
     * Toggle helpful vote for a review
     * Returns action (added/removed) and new count
     */
    suspend fun toggleReviewHelpful(reviewId: String): Result<HelpfulVoteResult>
}

/**
 * Sort options for group gallery
 */
enum class GroupSortOption {
    POPULAR,  // By download count
    RATING,   // By average rating
    NEWEST,   // By created date
    UPDATED   // By last updated
}

/**
 * Paginated groups response
 */
data class PaginatedGroups(
    val groups: List<PublishedGroup>,
    val page: Int,
    val pageSize: Int,
    val totalCount: Int,
    val hasMore: Boolean
)

/**
 * Sort options for reviews
 */
enum class ReviewSortOption {
    MOST_HELPFUL, // By helpful count
    NEWEST,       // By created date
    HIGHEST,      // By rating (high to low)
    LOWEST        // By rating (low to high)
}
