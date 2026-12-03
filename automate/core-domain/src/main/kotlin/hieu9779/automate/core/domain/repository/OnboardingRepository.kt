package hieu9779.automate.core.domain.repository

/**
 * Repository interface for onboarding-related preferences.
 * Implementation should use SharedPreferences or DataStore.
 */
interface OnboardingRepository {
    
    /**
     * Whether user has completed the onboarding flow
     */
    var isOnboardingCompleted: Boolean
    
    /**
     * Whether to show tips/hints in the app
     */
    var showTips: Boolean
    
    /**
     * Reset onboarding state (for debugging/testing)
     */
    fun resetOnboarding()
}
