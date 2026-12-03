package hieu9779.automate.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room Entity for templates table
 * 
 * Templates can optionally belong to a group for publishing.
 * See: docs/features/GROUP-SHARING-ARCHITECTURE.md Section 3.1.2
 */
@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "image_path") val imagePath: String,
    @ColumnInfo(name = "width") val width: Int,
    @ColumnInfo(name = "height") val height: Int,
    @ColumnInfo(name = "threshold") val threshold: Float = 0.8f,
    @ColumnInfo(name = "roi_x") val roiX: Int? = null,
    @ColumnInfo(name = "roi_y") val roiY: Int? = null,
    @ColumnInfo(name = "roi_width") val roiWidth: Int? = null,
    @ColumnInfo(name = "roi_height") val roiHeight: Int? = null,
    
    // === Group association (for publishing) ===
    @ColumnInfo(name = "group_id") val groupId: String? = null,
    
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)
