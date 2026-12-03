package hieu9779.automate.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room Entity for macro_groups table
 * 
 * Supports both local groups and imported groups from Gallery.
 * See: docs/features/GROUP-SHARING-ARCHITECTURE.md Section 3.1.1
 */
@Entity(tableName = "macro_groups")
data class MacroGroupEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "icon") val icon: String = "Folder",
    @ColumnInfo(name = "color") val color: Long = 0xFF6200EE,
    @ColumnInfo(name = "description") val description: String = "",
    @ColumnInfo(name = "display_order") val order: Int = 0,
    
    // === Publishing status (for local groups published to Gallery) ===
    @ColumnInfo(name = "is_published") val isPublished: Boolean = false,
    @ColumnInfo(name = "published_id") val publishedId: String? = null,
    
    // === Import source tracking (for imported groups from Gallery) ===
    @ColumnInfo(name = "source_group_id") val sourceGroupId: String? = null,
    @ColumnInfo(name = "source_author_id") val sourceAuthorId: String? = null,
    @ColumnInfo(name = "source_author_name") val sourceAuthorName: String? = null,
    
    // === Import management ===
    @ColumnInfo(name = "is_linked") val isLinked: Boolean = false,
    @ColumnInfo(name = "last_synced_version") val lastSyncedVersion: Int = 0,
    @ColumnInfo(name = "auto_update") val autoUpdate: Boolean = true,
    
    // === Entry point for imported groups ===
    @ColumnInfo(name = "main_macro_id") val mainMacroId: String? = null,
    
    // === Custom threshold override for imported groups ===
    @ColumnInfo(name = "custom_threshold") val customThreshold: Float? = null,
    
    // === Extra post delay for imported groups (helps slower devices) ===
    @ColumnInfo(name = "extra_post_delay_enabled") val extraPostDelayEnabled: Boolean = false,
    @ColumnInfo(name = "extra_post_delay") val extraPostDelay: Long = 0L,
    
    // === Source device screen resolution (for cross-device coordinate scaling) ===
    @ColumnInfo(name = "source_screen_width") val sourceScreenWidth: Int? = null,
    @ColumnInfo(name = "source_screen_height") val sourceScreenHeight: Int? = null,
    
    // === Timestamps ===
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * True if this group was imported from Gallery
     */
    val isImported: Boolean get() = sourceGroupId != null
    
    /**
     * True if this is a local group (not imported)
     */
    val isLocal: Boolean get() = sourceGroupId == null
}
