package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.Template

/**
 * Conflict resolution strategy for cloud sync
 */
enum class ConflictResolution {
    /** Replace local data with server data */
    USE_SERVER,
    /** Keep local data, skip conflicting items */
    USE_LOCAL
}

/**
 * Sync status for tracking progress
 */
sealed class SyncStatus {
    data object Idle : SyncStatus()
    data object Connecting : SyncStatus()
    data class Uploading(val current: Int, val total: Int, val itemName: String) : SyncStatus()
    data class Downloading(val current: Int, val total: Int, val itemName: String) : SyncStatus()
    data class Success(val uploadedCount: Int, val downloadedCount: Int) : SyncStatus()
    data class Error(val message: String) : SyncStatus()
}

/**
 * Result of a sync operation
 */
data class SyncResult(
    val success: Boolean,
    val uploadedMacros: Int = 0,
    val uploadedGroups: Int = 0,
    val uploadedTemplates: Int = 0,
    val downloadedMacros: Int = 0,
    val downloadedGroups: Int = 0,
    val downloadedTemplates: Int = 0,
    val conflictingItems: List<ConflictItem> = emptyList(),
    val error: String? = null
)

/**
 * Represents an item that conflicts between local and server
 */
data class ConflictItem(
    val id: String,
    val name: String,
    val type: ConflictItemType,
    val localUpdatedAt: Long,
    val serverUpdatedAt: Long
)

enum class ConflictItemType {
    MACRO,
    GROUP,
    TEMPLATE
}

/**
 * Repository interface for cloud sync operations
 */
interface SyncRepository {

    /**
     * Check if the backend server is reachable
     * @return true if server responds with healthy status
     */
    suspend fun checkConnection(): Boolean

    /**
     * Get macros from cloud without applying
     * @return List of macros from server
     */
    suspend fun fetchMacros(): Result<List<Macro>>

    /**
     * Get groups from cloud without applying
     * @return List of groups from server
     */
    suspend fun fetchGroups(): Result<List<MacroGroup>>

    /**
     * Get templates from cloud without applying
     * @return List of templates from server
     */
    suspend fun fetchTemplates(): Result<List<Template>>

    /**
     * Delete a macro from cloud
     */
    suspend fun deleteMacro(id: String): Result<Unit>

    /**
     * Delete a group from cloud
     */
    suspend fun deleteGroup(id: String): Result<Unit>

    /**
     * Delete a template from cloud
     */
    suspend fun deleteTemplate(id: String): Result<Unit>
}
