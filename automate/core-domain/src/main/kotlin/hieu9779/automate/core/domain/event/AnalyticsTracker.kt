package hieu9779.automate.core.domain.event

/**
 * Analytics tracking interface for Firebase Analytics events.
 * 
 * Follows Clean Architecture: interface in core-domain, implementation in core-data.
 * Injected via Koin DI into ViewModels and Engines that need tracking.
 * 
 * Event naming convention: snake_case (Firebase requirement)
 * Param keys: snake_case, max 40 chars
 * Param values: max 100 chars for strings
 */
interface AnalyticsTracker {
    
    /**
     * Log a custom event with optional parameters.
     */
    fun logEvent(event: String, params: Map<String, Any> = emptyMap())
    
    /**
     * Set a user property for segmentation.
     */
    fun setUserProperty(key: String, value: String)
    
    /**
     * Set the user ID for cross-device tracking.
     */
    fun setUserId(userId: String?)
}
