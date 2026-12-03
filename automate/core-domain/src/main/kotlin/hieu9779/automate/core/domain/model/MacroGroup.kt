package hieu9779.automate.core.domain.model

/**
 * Domain model for MacroGroup
 * 
 * Supports both local groups and imported groups from Gallery.
 * See: docs/features/GROUP-SHARING-PRD.md Section 2.4
 */
data class MacroGroup(
    val id: String,
    val name: String,
    val icon: String = "Folder",      // Material Icon name
    val color: Long = 0xFF6200EE,     // ARGB color value
    val description: String = "",
    val order: Int = 0,               // Display order
    
    // === Publishing status (for local groups published to Gallery) ===
    val isPublished: Boolean = false,
    val publishedId: String? = null,
    
    // === Import source tracking (for imported groups from Gallery) ===
    val sourceGroupId: String? = null,
    val sourceAuthorId: String? = null,
    val sourceAuthorName: String? = null,
    
    // === Import management ===
    val isLinked: Boolean = false,
    val lastSyncedVersion: Int = 0,
    val autoUpdate: Boolean = true,
    
    // === Entry point for imported groups ===
    val mainMacroId: String? = null,
    
    // === Custom threshold override for imported groups ===
    val customThreshold: Float? = null,
    
    // === Extra post delay for imported groups (helps slower devices) ===
    val extraPostDelayEnabled: Boolean = false,
    val extraPostDelay: Long = 0L,
    
    // === Source device screen resolution (for cross-device coordinate scaling) ===
    val sourceScreenWidth: Int? = null,
    val sourceScreenHeight: Int? = null,
    
    // === Timestamps ===
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * True if this group was imported from Gallery
     */
    val isImported: Boolean get() = sourceGroupId != null
    
    /**
     * True if this is a local group (not imported)
     */
    val isLocal: Boolean get() = sourceGroupId == null
    
    /**
     * True if this is an imported group that can receive updates
     */
    val canReceiveUpdates: Boolean get() = isImported && isLinked
    
    /**
     * True if user can edit this group (local groups only, imported groups are read-only)
     */
    val canEdit: Boolean get() = isLocal
}
