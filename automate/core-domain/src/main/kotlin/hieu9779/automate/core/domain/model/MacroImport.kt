package hieu9779.automate.core.domain.model

/**
 * A user's import of a shared macro (links to original for updates)
 */
data class MacroImport(
    val id: String,
    val userId: String,
    val sharedMacroId: String,
    
    // The shared macro data (joined from shared_macros)
    val sharedMacro: SharedMacro? = null,
    
    // Link to local copy
    val localMacroId: String? = null,
    
    // Local customizations
    val localName: String? = null,
    val localGroupId: String? = null,
    val isEnabled: Boolean = true,
    
    // Sync tracking
    val lastSyncedVersion: Int,
    val autoUpdate: Boolean = true,
    val isLinked: Boolean = true,
    
    // Status
    val status: ImportStatus = ImportStatus.UP_TO_DATE,
    
    // Timestamps
    val importedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * Display name (custom name or original name)
     */
    val displayName: String
        get() = localName ?: sharedMacro?.name ?: "Unknown Macro"
    
    /**
     * Check if update is available
     */
    val hasUpdate: Boolean
        get() = sharedMacro?.version?.let { it > lastSyncedVersion } ?: false
    
    /**
     * Author name from shared macro
     */
    val authorName: String
        get() = sharedMacro?.authorName ?: "Unknown"
}

/**
 * Status of an imported macro
 */
enum class ImportStatus {
    UP_TO_DATE,       // Local matches latest version
    UPDATE_AVAILABLE, // New version available
    UPDATING,         // Update in progress
    UNLINKED,         // Disconnected from source
    ERROR             // Update failed
}

/**
 * Statistics for user's imports
 */
data class ImportStats(
    val totalImports: Int = 0,
    val updatesAvailable: Int = 0,
    val linkedCount: Int = 0,
    val unlinkedCount: Int = 0
)
