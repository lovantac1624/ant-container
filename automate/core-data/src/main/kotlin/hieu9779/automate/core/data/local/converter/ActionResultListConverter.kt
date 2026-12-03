package hieu9779.automate.core.data.local.converter

import androidx.room.TypeConverter
import hieu9779.automate.core.data.util.JsonProvider
import hieu9779.automate.core.domain.model.ActionResult
import kotlinx.serialization.encodeToString

class ActionResultListConverter {
    
    private val json = JsonProvider.instance
    
    @TypeConverter
    fun fromActionResultList(value: List<ActionResult>): String {
        return json.encodeToString(value)
    }
    
    @TypeConverter
    fun toActionResultList(value: String): List<ActionResult> {
        return try {
            json.decodeFromString(value)
        } catch (e: Exception) {
            emptyList()
        }
    }
}
