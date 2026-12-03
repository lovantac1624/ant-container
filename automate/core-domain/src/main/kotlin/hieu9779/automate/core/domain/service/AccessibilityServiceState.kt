package hieu9779.automate.core.domain.service

import kotlinx.coroutines.flow.StateFlow

/**
 * Interface for checking accessibility service connection state.
 * 
 * This abstraction allows :app module to check service state without
 * directly referencing the implementation in :feature-execution.
 * 
 * Implementation is provided by AutoMateAccessibilityService companion object
 * and registered in Koin DI.
 */
interface AccessibilityServiceState {
    
    /**
     * Check if accessibility service is currently connected and ready.
     * 
     * @return true if service instance exists and is connected, false otherwise
     */
    fun isConnected(): Boolean
    
    /**
     * Get reactive connection state flow.
     * 
     * Useful for observing connection changes in UI.
     * Emits true when service connects, false when disconnects.
     * 
     * @return StateFlow of connection state
     */
    fun getConnectionState(): StateFlow<Boolean>
    
    /**
     * Service class name constant for Settings.Secure accessibility check.
     * 
     * Format: "package/fully.qualified.ServiceClassName"
     * Used to verify if user has enabled the service in system settings.
     */
    val serviceClassName: String
}
