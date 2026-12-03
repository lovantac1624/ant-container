package hieu9779.automate.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import hieu9779.automate.core.domain.model.VariablePreset
import hieu9779.automate.core.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.util.UUID

class SettingsRepositoryImpl(
    private val dataStore: DataStore<Preferences>
) : SettingsRepository {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val QUICK_CAPTURE_SIZE = intPreferencesKey("quick_capture_size")
        
        // Detection
        val DEFAULT_MATCH_THRESHOLD = floatPreferencesKey("default_match_threshold")
        val CONTRAST_ENHANCEMENT_ENABLED = booleanPreferencesKey("contrast_enhancement_enabled")
        val DEFAULT_TEMPLATE_PADDING = intPreferencesKey("default_template_padding")
        val MAX_DETECTION_RESOLUTION = intPreferencesKey("max_detection_resolution")
        
        // Template Retry Settings
        val TEMPLATE_RETRY_COUNT = intPreferencesKey("template_retry_count")
        val TEMPLATE_RETRY_INTERVAL = longPreferencesKey("template_retry_interval")
        
        // Action Defaults
        val DEFAULT_CLICK_DELAY = longPreferencesKey("default_click_delay")
        val DEFAULT_POST_DELAY = longPreferencesKey("default_post_delay")
        val DEFAULT_SWIPE_DURATION = longPreferencesKey("default_swipe_duration")
        
        // Cache Settings
        val TEMPLATE_CACHE_SIZE = intPreferencesKey("template_cache_size")

        // Cloud Sync Settings
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val LAST_SYNC_TIME = longPreferencesKey("last_sync_time")
        val MAX_IMAGE_SIZE = intPreferencesKey("max_image_size")
        val DEFAULT_CONFLICT_RESOLUTION = stringPreferencesKey("default_conflict_resolution")
        
        // App Update
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
    }

    override val language: Flow<String> = dataStore.data
        .map { preferences ->
            preferences[Keys.LANGUAGE] ?: "en"
        }

    override suspend fun setLanguage(languageCode: String) {
        dataStore.edit { preferences ->
            preferences[Keys.LANGUAGE] = languageCode
        }
    }

    override val quickCaptureSize: Flow<Int> = dataStore.data
        .map { preferences ->
            preferences[Keys.QUICK_CAPTURE_SIZE] ?: 200
        }

    override suspend fun setQuickCaptureSize(size: Int) {
        dataStore.edit { preferences ->
            preferences[Keys.QUICK_CAPTURE_SIZE] = size
        }
    }

    // Detection Settings
    override val defaultMatchThreshold: Flow<Float> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_MATCH_THRESHOLD] ?: 0.8f }

    override suspend fun setDefaultMatchThreshold(threshold: Float) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_MATCH_THRESHOLD] = threshold }
    }

    override val contrastEnhancementEnabled: Flow<Boolean> = dataStore.data
        .map { preferences -> preferences[Keys.CONTRAST_ENHANCEMENT_ENABLED] ?: false }

    override suspend fun setContrastEnhancementEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[Keys.CONTRAST_ENHANCEMENT_ENABLED] = enabled }
    }

    override val defaultTemplatePadding: Flow<Int> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_TEMPLATE_PADDING] ?: 50 }

    override suspend fun setDefaultTemplatePadding(padding: Int) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_TEMPLATE_PADDING] = padding }
    }

    override val maxDetectionResolution: Flow<Int> = dataStore.data
        .map { preferences -> preferences[Keys.MAX_DETECTION_RESOLUTION] ?: 1000 }

    override suspend fun setMaxDetectionResolution(resolution: Int) {
        dataStore.edit { preferences -> preferences[Keys.MAX_DETECTION_RESOLUTION] = resolution }
    }

    // Template Retry Settings
    override val templateRetryCount: Flow<Int> = dataStore.data
        .map { preferences -> preferences[Keys.TEMPLATE_RETRY_COUNT] ?: 10 }

    override suspend fun setTemplateRetryCount(count: Int) {
        dataStore.edit { preferences -> preferences[Keys.TEMPLATE_RETRY_COUNT] = count }
    }

    override val templateRetryInterval: Flow<Long> = dataStore.data
        .map { preferences -> preferences[Keys.TEMPLATE_RETRY_INTERVAL] ?: 500L }

    override suspend fun setTemplateRetryInterval(interval: Long) {
        dataStore.edit { preferences -> preferences[Keys.TEMPLATE_RETRY_INTERVAL] = interval }
    }

    // Action Defaults
    override val defaultClickDelay: Flow<Long> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_CLICK_DELAY] ?: 100L }

    override suspend fun setDefaultClickDelay(delay: Long) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_CLICK_DELAY] = delay }
    }

    override val defaultPostDelay: Flow<Long> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_POST_DELAY] ?: 500L }

    override suspend fun setDefaultPostDelay(delay: Long) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_POST_DELAY] = delay }
    }

    override val defaultSwipeDuration: Flow<Long> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_SWIPE_DURATION] ?: 300L }

    override suspend fun setDefaultSwipeDuration(duration: Long) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_SWIPE_DURATION] = duration }
    }

    // Cache Settings
    override val templateCacheSize: Flow<Int> = dataStore.data
        .map { preferences -> preferences[Keys.TEMPLATE_CACHE_SIZE] ?: 20 }

    override suspend fun setTemplateCacheSize(size: Int) {
        dataStore.edit { preferences -> preferences[Keys.TEMPLATE_CACHE_SIZE] = size }
    }

    // Cloud Sync Settings
    override val cloudSyncEnabled: Flow<Boolean> = dataStore.data
        .map { preferences -> preferences[Keys.CLOUD_SYNC_ENABLED] ?: false }

    override suspend fun setCloudSyncEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[Keys.CLOUD_SYNC_ENABLED] = enabled }
    }

    override val lastSyncTime: Flow<Long> = dataStore.data
        .map { preferences -> preferences[Keys.LAST_SYNC_TIME] ?: 0L }

    override suspend fun setLastSyncTime(timestamp: Long) {
        dataStore.edit { preferences -> preferences[Keys.LAST_SYNC_TIME] = timestamp }
    }

    override val maxImageSize: Flow<Int> = dataStore.data
        .map { preferences -> preferences[Keys.MAX_IMAGE_SIZE] ?: (5 * 1024 * 1024) }  // 5MB default

    override suspend fun setMaxImageSize(size: Int) {
        dataStore.edit { preferences -> preferences[Keys.MAX_IMAGE_SIZE] = size }
    }

    override val defaultConflictResolution: Flow<String> = dataStore.data
        .map { preferences -> preferences[Keys.DEFAULT_CONFLICT_RESOLUTION] ?: "server" }

    override suspend fun setDefaultConflictResolution(resolution: String) {
        dataStore.edit { preferences -> preferences[Keys.DEFAULT_CONFLICT_RESOLUTION] = resolution }
    }

    // Variable Values Cache
    private fun variableCacheKey(macroId: String) = stringPreferencesKey("var_cache_$macroId")

    override suspend fun getCachedVariableValues(macroId: String): Map<String, String> {
        val jsonString = dataStore.data.first()[variableCacheKey(macroId)]
        return if (jsonString.isNullOrEmpty()) {
            emptyMap()
        } else {
            try {
                Json.decodeFromString<Map<String, String>>(jsonString)
            } catch (e: Exception) {
                emptyMap()
            }
        }
    }

    override suspend fun setCachedVariableValues(macroId: String, values: Map<String, String>) {
        val jsonString = Json.encodeToString(values)
        dataStore.edit { preferences -> preferences[variableCacheKey(macroId)] = jsonString }
    }

    override suspend fun clearCachedVariableValues(macroId: String) {
        dataStore.edit { preferences -> preferences.remove(variableCacheKey(macroId)) }
    }

    // Loop Configuration Cache
    private fun loopCacheKey(macroId: String) = stringPreferencesKey("loop_cache_$macroId")

    override suspend fun getCachedLoopConfig(macroId: String): Map<String, String> {
        val jsonString = dataStore.data.first()[loopCacheKey(macroId)]
        return if (jsonString.isNullOrEmpty()) {
            emptyMap()
        } else {
            try {
                Json.decodeFromString<Map<String, String>>(jsonString)
            } catch (e: Exception) {
                emptyMap()
            }
        }
    }

    override suspend fun setCachedLoopConfig(macroId: String, values: Map<String, String>) {
        val jsonString = Json.encodeToString(values)
        dataStore.edit { preferences -> preferences[loopCacheKey(macroId)] = jsonString }
    }
    
    // Variable Groups Expand/Collapse State
    private fun expandedGroupsKey(macroId: String) = stringPreferencesKey("expanded_groups_$macroId")
    
    override suspend fun getExpandedVariableGroups(macroId: String): Set<String?> {
        val jsonString = dataStore.data.first()[expandedGroupsKey(macroId)]
        return if (jsonString.isNullOrEmpty()) {
            emptySet()
        } else {
            try {
                // Store as list of strings, with "___NULL___" representing null (ungrouped)
                val list = Json.decodeFromString<List<String>>(jsonString)
                list.map { if (it == "___NULL___") null else it }.toSet()
            } catch (e: Exception) {
                emptySet()
            }
        }
    }
    
    override suspend fun setExpandedVariableGroups(macroId: String, expandedGroups: Set<String?>) {
        // Store as list of strings, with "___NULL___" representing null (ungrouped)
        val list = expandedGroups.map { it ?: "___NULL___" }
        val jsonString = Json.encodeToString(list)
        dataStore.edit { preferences -> preferences[expandedGroupsKey(macroId)] = jsonString }
    }
    
    // ==================== Variable Presets ====================
    
    // In-memory cache for presets per macro
    private val presetsCache = mutableMapOf<String, MutableStateFlow<List<VariablePreset>>>()
    
    private fun presetsCacheKey(macroId: String) = stringPreferencesKey("presets_$macroId")
    
    private fun getOrCreatePresetsFlow(macroId: String): MutableStateFlow<List<VariablePreset>> {
        return presetsCache.getOrPut(macroId) {
            MutableStateFlow(emptyList())
        }
    }
    
    override fun getPresetsForMacro(macroId: String): Flow<List<VariablePreset>> {
        return getOrCreatePresetsFlow(macroId)
    }
    
    override suspend fun savePreset(preset: VariablePreset): Result<VariablePreset> = withContext(Dispatchers.IO) {
        try {
            val macroId = preset.macroId
            val currentPresets = loadPresetsFromCache(macroId).toMutableList()
            
            // Check limit (only for new presets)
            val existingIndex = currentPresets.indexOfFirst { it.name == preset.name }
            if (existingIndex == -1 && currentPresets.size >= VariablePreset.MAX_PRESETS_PER_MACRO) {
                return@withContext Result.failure(Exception("Maximum ${VariablePreset.MAX_PRESETS_PER_MACRO} presets per macro reached"))
            }
            
            var savedPreset = preset.copy(
                id = preset.id.ifEmpty { UUID.randomUUID().toString() },
                createdAt = if (preset.createdAt == 0L) System.currentTimeMillis() else preset.createdAt,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
            
            // Update local cache
            if (existingIndex >= 0) {
                currentPresets[existingIndex] = savedPreset
            } else {
                currentPresets.add(savedPreset)
            }
            
            // Persist to DataStore
            savePresetsToCache(macroId, currentPresets)
            
            // Emit to flow
            getOrCreatePresetsFlow(macroId).value = currentPresets.sortedBy { it.name }
            
            Result.success(savedPreset)
        } catch (e: Exception) {
            Timber.e(e, "Failed to save preset")
            Result.failure(e)
        }
    }
    
    override suspend fun deletePreset(presetId: String, macroId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val currentPresets = loadPresetsFromCache(macroId).toMutableList()
            val presetToDelete = currentPresets.find { it.id == presetId }
            
            if (presetToDelete == null) {
                return@withContext Result.failure(Exception("Preset not found"))
            }
            
            // Remove from local cache
            currentPresets.removeAll { it.id == presetId }
            
            // Persist to DataStore
            savePresetsToCache(macroId, currentPresets)
            
            // Emit to flow
            getOrCreatePresetsFlow(macroId).value = currentPresets.sortedBy { it.name }
            
            Result.success(Unit)
        } catch (e: Exception) {
            Timber.e(e, "Failed to delete preset")
            Result.failure(e)
        }
    }
    
    override suspend fun syncPresets(macroId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cached = loadPresetsFromCache(macroId)
        getOrCreatePresetsFlow(macroId).value = cached.sortedBy { it.name }
        Result.success(Unit)
    }
    
    override suspend fun getPresetCount(macroId: String): Int {
        return loadPresetsFromCache(macroId).size
    }
    
    override suspend fun migrateMacroUserData(oldMacroId: String, newMacroId: String) = withContext(Dispatchers.IO) {
        if (oldMacroId == newMacroId) return@withContext
        
        Timber.d("Migrating macro user data: $oldMacroId → $newMacroId")
        
        // 1. Migrate presets (local cache)
        val oldPresets = loadPresetsFromCache(oldMacroId)
        if (oldPresets.isNotEmpty()) {
            val migratedPresets = oldPresets.map { it.copy(macroId = newMacroId) }
            savePresetsToCache(newMacroId, migratedPresets)
            getOrCreatePresetsFlow(newMacroId).value = migratedPresets.sortedBy { it.name }

            // Clean up old local cache
            dataStore.edit { preferences -> preferences.remove(presetsCacheKey(oldMacroId)) }
            presetsCache.remove(oldMacroId)
            Timber.d("Migrated ${oldPresets.size} presets")
        }
        
        // 2. Migrate cached variable values
        val cachedValues = getCachedVariableValues(oldMacroId)
        if (cachedValues.isNotEmpty()) {
            setCachedVariableValues(newMacroId, cachedValues)
            clearCachedVariableValues(oldMacroId)
            Timber.d("Migrated cached variable values")
        }
        
        // 3. Migrate expanded groups state
        val expandedGroups = getExpandedVariableGroups(oldMacroId)
        if (expandedGroups.isNotEmpty()) {
            setExpandedVariableGroups(newMacroId, expandedGroups)
            dataStore.edit { preferences -> preferences.remove(expandedGroupsKey(oldMacroId)) }
            Timber.d("Migrated expanded groups state")
        }

        // 4. Migrate loop config cache
        val cachedLoopConfig = getCachedLoopConfig(oldMacroId)
        if (cachedLoopConfig.isNotEmpty()) {
            setCachedLoopConfig(newMacroId, cachedLoopConfig)
            dataStore.edit { preferences -> preferences.remove(loopCacheKey(oldMacroId)) }
            Timber.d("Migrated loop config cache")
        }
    }
    
    private suspend fun loadPresetsFromCache(macroId: String): List<VariablePreset> {
        val jsonString = dataStore.data.first()[presetsCacheKey(macroId)]
        return if (jsonString.isNullOrEmpty()) {
            emptyList()
        } else {
            try {
                Json.decodeFromString<List<VariablePreset>>(jsonString)
            } catch (e: Exception) {
                Timber.e(e, "Failed to parse presets cache")
                emptyList()
            }
        }
    }
    
    private suspend fun savePresetsToCache(macroId: String, presets: List<VariablePreset>) {
        val jsonString = Json.encodeToString(presets)
        dataStore.edit { preferences -> preferences[presetsCacheKey(macroId)] = jsonString }
    }
    
    // App Update
    override val dismissedUpdateVersion: Flow<String> = dataStore.data
        .map { preferences -> preferences[Keys.DISMISSED_UPDATE_VERSION] ?: "" }

    override suspend fun setDismissedUpdateVersion(version: String) {
        dataStore.edit { preferences -> preferences[Keys.DISMISSED_UPDATE_VERSION] = version }
    }
}
