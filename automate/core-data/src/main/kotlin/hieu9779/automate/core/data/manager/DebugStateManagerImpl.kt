package hieu9779.automate.core.data.manager

import hieu9779.automate.core.domain.debug.DebugStateManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Implementation of DebugStateManager that stores debug state in memory.
 * State is lost when the app is killed.
 */
class DebugStateManagerImpl : DebugStateManager {
    
    private val _isDebugModeEnabled = MutableStateFlow(false)
    override val isDebugModeEnabled: StateFlow<Boolean> = _isDebugModeEnabled.asStateFlow()

    override fun setDebugMode(enabled: Boolean) {
        _isDebugModeEnabled.value = enabled
    }
}
