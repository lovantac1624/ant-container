package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class VariableType {
    STRING,
    NUMBER,
    BOOLEAN,
    DROPDOWN,
    COORDINATE,
    TABLE,      // Structured data with columns, supports loop iteration
    OBJECT      // Arbitrary JSON value (object/array/primitive). Stored as JSON string.
}

/**
 * Represents a screen coordinate (x, y).
 * Use [EMPTY] to indicate template not found / no coordinate.
 */
@Serializable
data class Coordinate(
    val x: Int,
    val y: Int
) {
    companion object {
        val EMPTY = Coordinate(-1, -1)
    }
    
    fun isEmpty(): Boolean = x == -1 && y == -1
    fun isValid(): Boolean = x >= 0 && y >= 0
}

@Serializable
data class MacroVariable(
    val name: String,
    val type: VariableType,
    val initialValue: String,
    val options: List<String> = emptyList(), // For DROPDOWN type
    val group: String? = null, // Group name for organizing variables
    // For TABLE type
    val tableSchema: TableSchema? = null,
    val tableRows: List<TableRow> = emptyList(),
    /**
     * Auto-resume cursor for TABLE loops.
     * Stores the 0-indexed row to resume from on next execution.
     * - Incremented after each row completes successfully
     * - Reset to 0 after all rows complete
     * - Display as 1-indexed to user (0 = "Row 1")
     */
    val tableNextRow: Int = 0
)
