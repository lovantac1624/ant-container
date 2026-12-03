package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.VariablePreset
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val language: Flow<String>
    suspend fun setLanguage(languageCode: String)

    val quickCaptureSize: Flow<Int>
    suspend fun setQuickCaptureSize(size: Int)

    // Detection Settings
    val defaultMatchThreshold: Flow<Float>
    suspend fun setDefaultMatchThreshold(threshold: Float)

    val contrastEnhancementEnabled: Flow<Boolean>
    suspend fun setContrastEnhancementEnabled(enabled: Boolean)

    val defaultTemplatePadding: Flow<Int>
    suspend fun setDefaultTemplatePadding(padding: Int)

    val maxDetectionResolution: Flow<Int>
    suspend fun setMaxDetectionResolution(resolution: Int)

    // Template Retry Settings (for TemplateVisible condition)
    val templateRetryCount: Flow<Int>
    suspend fun setTemplateRetryCount(count: Int)

    val templateRetryInterval: Flow<Long>
    suspend fun setTemplateRetryInterval(interval: Long)

    // Action Defaults
    val defaultClickDelay: Flow<Long>
    suspend fun setDefaultClickDelay(delay: Long)

    val defaultPostDelay: Flow<Long>
    suspend fun setDefaultPostDelay(delay: Long)

    val defaultSwipeDuration: Flow<Long>
    suspend fun setDefaultSwipeDuration(duration: Long)

    // Cache Settings
    val templateCacheSize: Flow<Int>
    suspend fun setTemplateCacheSize(size: Int)

    // Cloud Sync Settings
    val cloudSyncEnabled: Flow<Boolean>
    suspend fun setCloudSyncEnabled(enabled: Boolean)

    val lastSyncTime: Flow<Long>
    suspend fun setLastSyncTime(timestamp: Long)

    val maxImageSize: Flow<Int>  // in bytes, default 5MB
    suspend fun setMaxImageSize(size: Int)

    val defaultConflictResolution: Flow<String>  // "server" or "local"
    suspend fun setDefaultConflictResolution(resolution: String)

    // Variable Values Cache - stores last used variable values per macro
    suspend fun getCachedVariableValues(macroId: String): Map<String, String>
    suspend fun setCachedVariableValues(macroId: String, values: Map<String, String>)
    suspend fun clearCachedVariableValues(macroId: String)

    // Loop Configuration Cache - stores last used loop config per macro
    suspend fun getCachedLoopConfig(macroId: String): Map<String, String>
    suspend fun setCachedLoopConfig(macroId: String, values: Map<String, String>)
    
    // Variable Groups Expand/Collapse State - stores expanded groups per macro
    suspend fun getExpandedVariableGroups(macroId: String): Set<String?>
    suspend fun setExpandedVariableGroups(macroId: String, expandedGroups: Set<String?>)
    
    // Variable Presets - named configurations for quick restore
    /**
     * Get all presets for a macro (local cache, synced from cloud).
     * Returns Flow to observe changes.
     */
    fun getPresetsForMacro(macroId: String): Flow<List<VariablePreset>>
    
    /**
     * Save a preset (create or update by name).
     * Will sync to cloud if online.
     * @return Result with saved preset or error
     */
    suspend fun savePreset(preset: VariablePreset): Result<VariablePreset>
    
    /**
     * Delete a preset by ID.
     * Will sync deletion to cloud if online.
     * @return Result indicating success or error
     */
    suspend fun deletePreset(presetId: String, macroId: String): Result<Unit>
    
    /**
     * Sync presets with cloud for a specific macro.
     * Called on app launch and when user opens variable input.
     */
    suspend fun syncPresets(macroId: String): Result<Unit>
    
    /**
     * Get preset count for a macro (for limit enforcement).
     */
    suspend fun getPresetCount(macroId: String): Int
    
    /**
     * Migrate all macro-specific user data from one macroId to another.
     * This includes: presets (local + cloud), cached variable values, expanded groups state.
     * Used when imported group is updated and macro IDs change from random UUID to stable localMacroId.
     */
    suspend fun migrateMacroUserData(oldMacroId: String, newMacroId: String)
    
    // App Update
    val dismissedUpdateVersion: Flow<String>
    suspend fun setDismissedUpdateVersion(version: String)
}
