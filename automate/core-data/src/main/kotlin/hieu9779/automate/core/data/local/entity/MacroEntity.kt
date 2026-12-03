package hieu9779.automate.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "macros")
data class MacroEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "description") val description: String = "",
    @ColumnInfo(name = "actions") val actions: String, // JSON serialized
    @ColumnInfo(name = "variables") val variables: String = "[]", // JSON serialized
    @ColumnInfo(name = "variable_group_order") val variableGroupOrder: String = "[]", // JSON serialized list of group names
    @ColumnInfo(name = "loop_config") val loopConfig: String = "{}", // JSON serialized
    @ColumnInfo(name = "group_id") val groupId: String? = null, // Group reference
    @ColumnInfo(name = "is_enabled") val isEnabled: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)
