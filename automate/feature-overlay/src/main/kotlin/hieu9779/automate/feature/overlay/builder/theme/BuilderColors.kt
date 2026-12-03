package hieu9779.automate.feature.overlay.builder.theme

import androidx.compose.ui.graphics.Color

/**
 * Centralized color system for the overlay builder.
 * Replaces 30+ scattered hardcoded Color(0xFF...) literals.
 *
 * Based on D3 design spec.
 */
object BuilderColors {
    // ===== Core D3 Palette =====
    val background = Color(0xFF1A1A2E)
    val backgroundDark = Color(0xFF161628)
    val surface = Color(0xFF1E1E36)
    val surfaceHigh = Color(0xFF252540)
    val accent = Color(0xFF6366F1)
    val accentLight = Color(0xFF8B5CF6)
    val accentDim = Color(0xFF6366F1).copy(alpha = 0.2f)

    // ===== Status =====
    val success = Color(0xFF22C55E)
    val successDim = Color(0xFF22C55E).copy(alpha = 0.15f)
    val warning = Color(0xFFF59E0B)
    val warningDim = Color(0xFFF59E0B).copy(alpha = 0.15f)
    val error = Color(0xFFDC2626)
    val errorDim = Color(0xFFDC2626).copy(alpha = 0.15f)

    // ===== Text =====
    val textPrimary = Color.White.copy(alpha = 0.9f)
    val textSecondary = Color.White.copy(alpha = 0.7f)
    val textTertiary = Color.White.copy(alpha = 0.5f)
    val textDisabled = Color.White.copy(alpha = 0.3f)

    // ===== Borders & Dividers =====
    val border = Color.White.copy(alpha = 0.08f)
    val borderAccent = Color(0xFF6366F1).copy(alpha = 0.3f)
    val divider = Color.White.copy(alpha = 0.06f)

    // ===== Handle =====
    val handle = Color.White.copy(alpha = 0.3f)
    val handleActive = Color.White.copy(alpha = 0.5f)

    // ===== Overlay / Scrim =====
    val scrim = Color.Black.copy(alpha = 0.4f)
    val panelBackground = Color(0xFF16162A).copy(alpha = 0.98f)

    // ===== Variable Type Colors =====
    object VarType {
        val string = Color(0xFF3B82F6)
        val number = Color(0xFF10B981)
        val boolean = Color(0xFF8B5CF6)
        val dropdown = Color(0xFFF59E0B)
        val coordinate = Color(0xFF06B6D4)
        val table = Color(0xFFEC4899)
        val obj = Color(0xFF6366F1)

        val stringDim = string.copy(alpha = 0.15f)
        val numberDim = number.copy(alpha = 0.15f)
        val booleanDim = boolean.copy(alpha = 0.15f)
        val dropdownDim = dropdown.copy(alpha = 0.15f)
        val coordinateDim = coordinate.copy(alpha = 0.15f)
        val tableDim = table.copy(alpha = 0.15f)
        val objDim = obj.copy(alpha = 0.15f)
    }

    // ===== Action Category Colors =====
    object ActionCategory {
        val tap = Color(0xFF3B82F6)
        val control = Color(0xFF8B5CF6)
        val variable = Color(0xFFEC4899)
    }
}
