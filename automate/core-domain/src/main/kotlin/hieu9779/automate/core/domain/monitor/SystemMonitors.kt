package hieu9779.automate.core.domain.monitor

import kotlinx.coroutines.flow.Flow

interface AccessibilityServiceMonitor {
    fun monitorServiceStatus(intervalMs: Long = 1000): Flow<Boolean>
    suspend fun waitForReconnection(timeoutMs: Long = 10000): Boolean
}

interface OrientationChangeDetector {
    fun observeOrientationChanges(): Flow<Int>
    fun getCurrentOrientation(): Int
    fun isPortrait(): Boolean
    fun isLandscape(): Boolean
}

interface ScreenStateMonitor {
    sealed class ScreenState {
        data object On : ScreenState()
        data object Off : ScreenState()
        data object Unknown : ScreenState()
    }
    
    fun observeScreenState(): Flow<ScreenState>
}

interface MemoryMonitor {
    data class MemoryStatus(
        val availableMemoryMB: Long,
        val totalMemoryMB: Long,
        val isLowMemory: Boolean,
        val threshold: Float
    )
    
    fun monitorMemory(intervalMs: Long = 5000): Flow<MemoryStatus>
    fun isLowMemory(): Boolean
}
