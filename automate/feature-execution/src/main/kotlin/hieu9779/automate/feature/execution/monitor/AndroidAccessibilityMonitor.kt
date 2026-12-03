package hieu9779.automate.feature.execution.monitor

import android.content.Context
import android.provider.Settings
import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.feature.execution.service.AccessibilityHostBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import timber.log.Timber

class AndroidAccessibilityMonitor(
    private val context: Context
) : AccessibilityServiceMonitor {
    
    override fun monitorServiceStatus(intervalMs: Long): Flow<Boolean> {
        // Use the real-time connection state from the unified service bridge
        return AccessibilityHostBridge.getConnectionState()
    }

    override suspend fun waitForReconnection(timeoutMs: Long): Boolean {
        val startTime = System.currentTimeMillis()

        while (System.currentTimeMillis() - startTime < timeoutMs) {
            if (AccessibilityHostBridge.isConnected()) {
                Timber.d("AccessibilityService reconnected")
                return true
            }
            delay(500)
        }
        
        Timber.w("AccessibilityService reconnection timeout")
        return false
    }
}
