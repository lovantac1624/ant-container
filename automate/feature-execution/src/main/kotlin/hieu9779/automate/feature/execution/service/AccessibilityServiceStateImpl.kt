package hieu9779.automate.feature.execution.service

import hieu9779.automate.core.domain.service.AccessibilityServiceState
import kotlinx.coroutines.flow.StateFlow

/**
 * Implementation of [AccessibilityServiceState] that delegates to
 * [AccessibilityHostBridge] backed by Ant Container's `AntAutoClickService`.
 */
class AccessibilityServiceStateImpl : AccessibilityServiceState {

    override fun isConnected(): Boolean {
        return AccessibilityHostBridge.isConnected()
    }

    override fun getConnectionState(): StateFlow<Boolean> {
        return AccessibilityHostBridge.getConnectionState()
    }

    override val serviceClassName: String
        get() = AccessibilityHostBridge.serviceClassName
}
