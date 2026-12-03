package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

/**
 * A named preset storing variable values and table cursor positions.
 * Used to quickly restore variable configurations for repeated macro runs.
 *
 * Synced across devices via Supabase. Max 20 presets per macro per user.
 */
@Serializable
data class VariablePreset(
    /** Unique ID (UUID from server, or local UUID for offline-created presets) */
    val id: String,
    /** Local macro ID this preset belongs to */
    val macroId: String,
    /** User-assigned name for the preset (e.g., "Shop A Config", "Morning Routine") */
    val name: String,
    /**
     * Map of variable name → serialized value.
     * For TABLE variables, value is JSON-serialized List<TableRow>.
     */
    val values: Map<String, String>,
    /**
     * Map of TABLE variable name → tableNextRow cursor.
     * Used for auto-resume feature in LoopTable.
     */
    val tableNextRows: Map<String, Int>,
    /** Creation timestamp (epoch millis) */
    val createdAt: Long,
    /** Last update timestamp (epoch millis) */
    val updatedAt: Long,
    /** Flag indicating preset was created offline and not yet synced */
    val pendingSync: Boolean = false
) {
    companion object {
        const val MAX_PRESETS_PER_MACRO = 20
    }
}
