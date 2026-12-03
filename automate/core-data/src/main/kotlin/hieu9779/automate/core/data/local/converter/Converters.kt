package hieu9779.automate.core.data.local.converter

import androidx.room.TypeConverter
import hieu9779.automate.core.data.util.JsonProvider
import hieu9779.automate.core.domain.model.MacroAction
import kotlinx.serialization.encodeToString

class Converters {
    private val json = JsonProvider.instance
    
    @TypeConverter
    fun fromActionListString(value: String): List<MacroAction> {
        return try {
            json.decodeFromString<List<MacroAction>>(value)
        } catch (e: Exception) {
            emptyList() // CRITICAL: Never return null
        }
    }
    
    @TypeConverter
    fun toActionListString(actions: List<MacroAction>): String {
        return json.encodeToString(actions)
    }
}
