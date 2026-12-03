package hieu9779.automate.core.domain.debug

import kotlinx.coroutines.flow.StateFlow

/**
 * Interface for managing debug mode state.
 * Implementations handle the storage and notification of debug mode changes.
 */
interface DebugStateManager {
    /**
     * Observable state of whether debug mode is enabled.
     */
    val isDebugModeEnabled: StateFlow<Boolean>

    /**
     * Enable or disable debug mode.
     */
    fun setDebugMode(enabled: Boolean)
}
