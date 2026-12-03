package hieu9779.automate.feature.execution.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import hieu9779.automate.core.domain.model.VariableType

/**
 * Centralized color system for the execution overlay UI.
 *
 * Mirrors the D3 design spec used in the builder (BuilderColors),
 * but lives in feature-execution to keep modules independent.
 *
 * Overlay services don't wrap in AutoMateTheme, so all colors
 * must be self-contained rather than referencing MaterialTheme.
 */
internal object ExecutionColors {
    // ===== Core D3 Palette =====
    val background = Color(0xFF1A1A2E)
    val surface = Color(0xFF1E1E36)
    val surfaceHigh = Color(0xFF252540)
    val accent = Color(0xFF6366F1)
    val accentLight = Color(0xFF8B5CF6)
    val accentDim = Color(0xFF6366F1).copy(alpha = 0.2f)

    // ===== Status =====
    val success = Color(0xFF22C55E)
    val warning = Color(0xFFF59E0B)
    val warningDim = Color(0xFFF59E0B).copy(alpha = 0.1f)
    val error = Color(0xFFEF4444)
    val errorDim = Color(0xFFEF4444).copy(alpha = 0.15f)

    // ===== Text =====
    val textPrimary = Color.White.copy(alpha = 0.9f)
    val textSecondary = Color.White.copy(alpha = 0.7f)
    val textTertiary = Color.White.copy(alpha = 0.5f)
    val textDisabled = Color.White.copy(alpha = 0.3f)

    // ===== Borders & Dividers =====
    val border = Color.White.copy(alpha = 0.08f)
    val borderAccent = Color(0xFF6366F1).copy(alpha = 0.3f)
    val divider = Color.White.copy(alpha = 0.06f)

    // ===== Overlay / Scrim =====
    val scrim = Color.Black.copy(alpha = 0.6f)

    // ===== Gradients =====
    val cardBorder = Brush.linearGradient(
        colors = listOf(
            accent.copy(alpha = 0.5f),
            accentLight.copy(alpha = 0.3f),
            accent.copy(alpha = 0.5f)
        )
    )
    val accentGradient = Brush.horizontalGradient(
        colors = listOf(accent, accentLight)
    )
    val headerGradient = Brush.horizontalGradient(
        colors = listOf(accent.copy(alpha = 0.6f), accentLight.copy(alpha = 0.3f), Color.Transparent)
    )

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

    // ===== FAB / Execution Controls =====
    val fabBackground = Color(0xFF1E293B)
    val fabKillRed = Color(0xFFDC2626)
    // NOTE: success (0xFF22C55E) doubles as the FAB emerald accent.

    // ===== Input Fields =====
    val inputBackground = Color.White.copy(alpha = 0.08f)
    val inputBackgroundDim = Color.White.copy(alpha = 0.05f)
    val groupBackground = Color.White.copy(alpha = 0.05f)

    // ===== Chip Colors (FlowRow chip layout — RuntimeVariablePanel) =====
    val chipSelectedBg = Color(0xFF6366F1).copy(alpha = 0.25f)   // BOOLEAN ON
    val chipUnselectedBg = Color.White.copy(alpha = 0.07f)        // BOOLEAN OFF
    val chipDisabledBg = Color.White.copy(alpha = 0.04f)          // read-only chips
    val valueChipBg = Color.White.copy(alpha = 0.10f)             // VALUE chip background
}

// ===== Type Color Helpers =====

internal fun typeColor(type: VariableType): Color = when (type) {
    VariableType.STRING -> ExecutionColors.VarType.string
    VariableType.NUMBER -> ExecutionColors.VarType.number
    VariableType.BOOLEAN -> ExecutionColors.VarType.boolean
    VariableType.DROPDOWN -> ExecutionColors.VarType.dropdown
    VariableType.COORDINATE -> ExecutionColors.VarType.coordinate
    VariableType.TABLE -> ExecutionColors.VarType.table
    VariableType.OBJECT -> ExecutionColors.VarType.obj
}

internal fun typeDimColor(type: VariableType): Color = when (type) {
    VariableType.STRING -> ExecutionColors.VarType.stringDim
    VariableType.NUMBER -> ExecutionColors.VarType.numberDim
    VariableType.BOOLEAN -> ExecutionColors.VarType.booleanDim
    VariableType.DROPDOWN -> ExecutionColors.VarType.dropdownDim
    VariableType.COORDINATE -> ExecutionColors.VarType.coordinateDim
    VariableType.TABLE -> ExecutionColors.VarType.tableDim
    VariableType.OBJECT -> ExecutionColors.VarType.objDim
}

internal fun typeLabel(type: VariableType): String = when (type) {
    VariableType.STRING -> "Abc"
    VariableType.NUMBER -> "123"
    VariableType.BOOLEAN -> "T/F"
    VariableType.DROPDOWN -> "List"
    VariableType.COORDINATE -> "XY"
    VariableType.TABLE -> "Table"
    VariableType.OBJECT -> "Obj"
}
