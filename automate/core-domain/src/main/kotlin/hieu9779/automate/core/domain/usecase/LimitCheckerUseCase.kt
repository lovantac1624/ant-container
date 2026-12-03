package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.repository.UserLimits

/**
 * Use case for checking user limits
 * Enforces tier-based limits on macros, templates, and devices
 */
class LimitCheckerUseCase(
    private val authRepository: AuthRepository,
    private val macroRepository: MacroRepository,
    private val templateRepository: TemplateRepository
) {
    /**
     * Check if user can create a new macro
     * @return true if under limit, false if at/over limit
     */
    suspend fun canCreateMacro(): Boolean {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        if (limits.maxMacros == -1) return true // Unlimited
        
        val currentCount = macroRepository.getMacroCount()
        return currentCount < limits.maxMacros
    }

    /**
     * Check if user can create a new template
     * @return true if under limit, false if at/over limit
     */
    suspend fun canCreateTemplate(): Boolean {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        if (limits.maxTemplates == -1) return true // Unlimited
        
        val currentCount = templateRepository.getTemplateCount()
        return currentCount < limits.maxTemplates
    }

    /**
     * Get usage stats for display
     */
    suspend fun getUsageStats(): UsageStats {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        val macroCount = macroRepository.getMacroCount()
        val templateCount = templateRepository.getTemplateCount()
        
        return UsageStats(
            currentMacros = macroCount,
            maxMacros = limits.maxMacros,
            currentTemplates = templateCount,
            maxTemplates = limits.maxTemplates,
            maxDevices = limits.maxDevices
        )
    }

    /**
     * Get remaining macro slots
     * @return remaining count, or -1 if unlimited
     */
    suspend fun getRemainingMacros(): Int {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        if (limits.maxMacros == -1) return -1
        
        val currentCount = macroRepository.getMacroCount()
        return (limits.maxMacros - currentCount).coerceAtLeast(0)
    }

    /**
     * Get remaining template slots
     * @return remaining count, or -1 if unlimited
     */
    suspend fun getRemainingTemplates(): Int {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        if (limits.maxTemplates == -1) return -1
        
        val currentCount = templateRepository.getTemplateCount()
        return (limits.maxTemplates - currentCount).coerceAtLeast(0)
    }

    /**
     * Check if user is over their limit (e.g., after downgrade)
     */
    suspend fun isOverLimit(): OverLimitStatus {
        val limits = authRepository.getUserLimits() ?: UserLimits.FREE
        val macroCount = macroRepository.getMacroCount()
        val templateCount = templateRepository.getTemplateCount()

        val overMacros = if (limits.maxMacros != -1) {
            (macroCount - limits.maxMacros).coerceAtLeast(0)
        } else 0

        val overTemplates = if (limits.maxTemplates != -1) {
            (templateCount - limits.maxTemplates).coerceAtLeast(0)
        } else 0

        return OverLimitStatus(
            macrosOver = overMacros,
            templatesOver = overTemplates,
            isOverAnyLimit = overMacros > 0 || overTemplates > 0
        )
    }
}

/**
 * User's resource usage statistics
 */
data class UsageStats(
    val currentMacros: Int,
    val maxMacros: Int, // -1 = unlimited
    val currentTemplates: Int,
    val maxTemplates: Int, // -1 = unlimited
    val maxDevices: Int
) {
    val macroUsagePercent: Float
        get() = if (maxMacros == -1) 0f else (currentMacros.toFloat() / maxMacros).coerceIn(0f, 1f)
    
    val templateUsagePercent: Float
        get() = if (maxTemplates == -1) 0f else (currentTemplates.toFloat() / maxTemplates).coerceIn(0f, 1f)
    
    val isMacroWarning: Boolean
        get() = macroUsagePercent >= 0.8f && maxMacros != -1
    
    val isTemplateWarning: Boolean
        get() = templateUsagePercent >= 0.8f && maxTemplates != -1
    
    val isMacroAtLimit: Boolean
        get() = maxMacros != -1 && currentMacros >= maxMacros
    
    val isTemplateAtLimit: Boolean
        get() = maxTemplates != -1 && currentTemplates >= maxTemplates
}

/**
 * Status when user is over their limit
 */
data class OverLimitStatus(
    val macrosOver: Int,
    val templatesOver: Int,
    val isOverAnyLimit: Boolean
)
