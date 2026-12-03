package hieu9779.automate.feature.macro.list.components

import androidx.compose.ui.graphics.Color

/**
 * Predefined color palette for group customization
 */
object GroupColors {
    
    data class ColorItem(
        val name: String,
        val value: Long
    )
    
    val colors = listOf(
        ColorItem("Purple", 0xFF6200EE),
        ColorItem("Dark Purple", 0xFF3700B3),
        ColorItem("Teal", 0xFF03DAC6),
        ColorItem("Dark Teal", 0xFF018786),
        ColorItem("Light Purple", 0xFFBB86FC),
        ColorItem("Pink", 0xFFCF6679),
        ColorItem("Deep Orange", 0xFFFF5722),
        ColorItem("Orange", 0xFFFF9800),
        ColorItem("Amber", 0xFFFFC107),
        ColorItem("Green", 0xFF4CAF50),
        ColorItem("Blue", 0xFF2196F3),
        ColorItem("Grey", 0xFF9E9E9E)
    )
    
    val defaultColor = colors.first().value
    
    fun toComposeColor(value: Long): Color = Color(value)
}
