package hieu9779.automate.feature.macro.list

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.model.GroupUpdateInfo
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.repository.GalleryRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.usecase.CheckImportUpdatesUseCase
import hieu9779.automate.core.domain.usecase.DeleteMacroUseCase
import hieu9779.automate.core.domain.usecase.DuplicateMacroUseCase
import hieu9779.automate.core.domain.usecase.DuplicateResult
import hieu9779.automate.core.domain.usecase.GetAllMacrosUseCase
import hieu9779.automate.core.domain.usecase.UpdateMacroUseCase
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID
import androidx.compose.runtime.Stable

enum class ViewMode {
    GROUPED,    // Expandable sections
    ALL         // Flat list
}

@Stable
data class MacroListUiState(
    val allMacros: List<Macro> = emptyList(),
    val filteredMacros: List<Macro> = emptyList(),
    val groups: List<MacroGroup> = emptyList(),
    val groupedMacros: Map<String?, List<Macro>> = emptyMap(), // null key = uncategorized
    val expandedGroupIds: Set<String> = emptySet(),
    val viewMode: ViewMode = ViewMode.GROUPED,
    val searchQuery: String = "",
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val showAddGroupDialog: Boolean = false,
    val editingGroup: MacroGroup? = null,
    val thresholdConfigGroup: MacroGroup? = null,  // Group being configured for threshold
    val extraDelayConfigGroup: MacroGroup? = null,  // Group being configured for extra delay
    val groupUpdates: Map<String, GroupUpdateInfo> = emptyMap()  // sourceGroupId → update info
)

// Helper class for combining flows
private data class BasicState(
    val macros: List<Macro>,
    val groups: List<MacroGroup>,
    val query: String,
    val expandedIds: Set<String>,
    val viewMode: ViewMode
)

@OptIn(FlowPreview::class)
class MacroListViewModel(
    private val context: Context,
    private val getAllMacrosUseCase: GetAllMacrosUseCase,
    private val deleteMacroUseCase: DeleteMacroUseCase,
    private val updateMacroUseCase: UpdateMacroUseCase,
    private val macroGroupRepository: MacroGroupRepository,
    private val galleryRepository: GalleryRepository? = null,  // Optional for group import status
    private val checkImportUpdatesUseCase: CheckImportUpdatesUseCase? = null,
    private val analyticsTracker: AnalyticsTracker? = null,
    private val duplicateMacroUseCase: DuplicateMacroUseCase? = null
) : ViewModel() {
    
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    
    private val _allMacros = MutableStateFlow<List<Macro>>(emptyList())
    private val _groups = MutableStateFlow<List<MacroGroup>>(emptyList())
    private val _expandedGroupIds = MutableStateFlow<Set<String>>(emptySet())
    private val _viewMode = MutableStateFlow(ViewMode.GROUPED)
    private val _showAddGroupDialog = MutableStateFlow(false)
    private val _editingGroup = MutableStateFlow<MacroGroup?>(null)
    private val _thresholdConfigGroup = MutableStateFlow<MacroGroup?>(null)
    private val _extraDelayConfigGroup = MutableStateFlow<MacroGroup?>(null)
    private val _isRefreshing = MutableStateFlow(false)
    private val _groupUpdates = MutableStateFlow<Map<String, GroupUpdateInfo>>(emptyMap())
    
    private val _toastMessage = MutableSharedFlow<String>()
    val toastMessage = _toastMessage.asSharedFlow()
    
    /** Flag to ensure screen size migration only runs once per ViewModel lifecycle */
    private var hasMigratedScreenSize = false

    // Combine basic flows first
    private val basicState = combine(
        _allMacros,
        _groups,
        _searchQuery.debounce(300),
        _expandedGroupIds,
        _viewMode
    ) { macros, groups, query, expandedIds, viewMode ->
        BasicState(macros, groups, query, expandedIds, viewMode)
    }
    
    // Combine dialog states
    private data class DialogState(
        val showAddDialog: Boolean,
        val editingGroup: MacroGroup?,
        val thresholdConfigGroup: MacroGroup?,
        val extraDelayConfigGroup: MacroGroup?,
        val isRefreshing: Boolean,
        val groupUpdates: Map<String, GroupUpdateInfo>
    )
    
    private val dialogState = combine(
        _showAddGroupDialog,
        _editingGroup,
        _thresholdConfigGroup,
        _extraDelayConfigGroup,
        _isRefreshing,
        _groupUpdates
    ) { values ->
        DialogState(
            showAddDialog = values[0] as Boolean,
            editingGroup = values[1] as MacroGroup?,
            thresholdConfigGroup = values[2] as MacroGroup?,
            extraDelayConfigGroup = values[3] as MacroGroup?,
            isRefreshing = values[4] as Boolean,
            groupUpdates = @Suppress("UNCHECKED_CAST") (values[5] as Map<String, GroupUpdateInfo>)
        )
    }
    
    // Combine with dialog states
    val uiState: StateFlow<MacroListUiState> = combine(
        basicState,
        dialogState
    ) { basic, dialogs ->
        // IDs of imported groups — their macros should be hidden in list view
        val importedGroupIds = basic.groups.filter { it.isImported }.map { it.id }.toSet()
        
        val filtered = if (basic.query.isBlank()) {
            basic.macros
        } else {
            basic.macros.filter { it.name.contains(basic.query, ignoreCase = true) }
        }
        
        // For list view (ALL), exclude macros belonging to imported groups
        val listViewMacros = filtered.filter { it.groupId !in importedGroupIds }
        
        // Group macros by groupId
        val grouped = filtered.groupBy { it.groupId }
        
        MacroListUiState(
            allMacros = basic.macros,
            filteredMacros = listViewMacros,
            groups = basic.groups,
            groupedMacros = grouped,
            expandedGroupIds = basic.expandedIds,
            viewMode = basic.viewMode,
            searchQuery = basic.query,
            isLoading = false,
            isRefreshing = dialogs.isRefreshing,
            showAddGroupDialog = dialogs.showAddDialog,
            editingGroup = dialogs.editingGroup,
            thresholdConfigGroup = dialogs.thresholdConfigGroup,
            extraDelayConfigGroup = dialogs.extraDelayConfigGroup,
            groupUpdates = dialogs.groupUpdates
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MacroListUiState()
    )
    
    init {
        loadMacros()
        loadGroups()
        checkImportUpdates()
    }
    
    private fun loadMacros() {
        viewModelScope.launch {
            getAllMacrosUseCase()
                .catch { e ->
                    Timber.e(e, "Failed to load macros")
                }
                .collect { macros ->
                    _allMacros.value = macros
                }
        }
    }
    
    private fun loadGroups() {
        viewModelScope.launch {
            macroGroupRepository.getAllGroups()
                .catch { e ->
                    Timber.e(e, "Failed to load groups")
                }
                .collect { groups ->
                    _groups.value = groups
                    // Expand all groups by default
                    if (_expandedGroupIds.value.isEmpty() && groups.isNotEmpty()) {
                        _expandedGroupIds.value = groups.map { it.id }.toSet()
                    }
                    // Auto-migrate old groups: inject current screen dimensions if missing
                    migrateOldGroupsWithScreenSize(groups)
                }
        }
    }
    
    /**
     * Auto-migrate old LOCAL groups that don't have source screen dimensions.
     * This ensures backward compatibility - old groups will use current device's
     * screen size as their source, so coordinates won't be scaled.
     * 
     * NOTE: Imported groups are excluded - they should keep their original
     * source screen from the publisher's device for proper cross-device scaling.
     * 
     * Only runs ONCE per ViewModel lifecycle to avoid repeated migrations.
     */
    private fun migrateOldGroupsWithScreenSize(groups: List<MacroGroup>) {
        if (hasMigratedScreenSize) return
        hasMigratedScreenSize = true
        
        val screenSize = ScreenSizeUtils.getRealScreenSize(context)
        val groupsToMigrate = groups.filter { 
            it.isLocal && (it.sourceScreenWidth == null || it.sourceScreenHeight == null)
        }
        
        if (groupsToMigrate.isEmpty()) return
        
        Timber.d("Migrating ${groupsToMigrate.size} old groups with screen size ${screenSize.x}x${screenSize.y}")
        
        viewModelScope.launch {
            groupsToMigrate.forEach { group ->
                try {
                    val updatedGroup = group.copy(
                        sourceScreenWidth = screenSize.x,
                        sourceScreenHeight = screenSize.y,
                        updatedAt = System.currentTimeMillis()
                    )
                    macroGroupRepository.updateGroup(updatedGroup)
                    Timber.d("Migrated group '${group.name}' with screen ${screenSize.x}x${screenSize.y}")
                } catch (e: Exception) {
                    Timber.e(e, "Failed to migrate group '${group.name}'")
                }
            }
        }
    }
    
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                // Re-trigger data collection by resetting the flows
                loadMacros()
                loadGroups()
                checkImportUpdates()
                // Give some time for data to load
                kotlinx.coroutines.delay(500)
            } finally {
                _isRefreshing.value = false
            }
        }
    }
    
    /**
     * Check for updates on imported groups from gallery.
     * Runs silently — fails without affecting UX.
     */
    private fun checkImportUpdates() {
        val useCase = checkImportUpdatesUseCase ?: return
        viewModelScope.launch {
            val updates = useCase()
            if (updates.isNotEmpty()) {
                Timber.i("Found ${updates.size} imported group(s) with updates")
            }
            _groupUpdates.value = updates
        }
    }
    
    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }
    
    fun deleteMacro(macro: Macro) {
        viewModelScope.launch {
            try {
                deleteMacroUseCase(macro)
                Timber.d("Macro deleted: ${macro.id}")
                
                // Track macro deleted
                val ageDays = ((System.currentTimeMillis() - macro.createdAt) / 86_400_000).toInt()
                analyticsTracker?.logEvent(AnalyticsEvents.MACRO_DELETED, mapOf(
                    AnalyticsParams.MACRO_ID to macro.id,
                    AnalyticsParams.ACTION_COUNT to macro.actions.size,
                    AnalyticsParams.AGE_DAYS to ageDays
                ))
            } catch (e: Exception) {
                Timber.e(e, "Failed to delete macro")
            }
        }
    }
    
    fun duplicateMacro(macro: Macro) {
        val useCase = duplicateMacroUseCase ?: return
        viewModelScope.launch {
            when (val result = useCase(macro.id)) {
                is DuplicateResult.Success -> {
                    Timber.d("Macro duplicated: ${macro.id} → ${result.macro.id}")
                    _toastMessage.emit("Macro duplicated")
                    analyticsTracker?.logEvent("macro_duplicated", mapOf(
                        "source_macro_id" to macro.id,
                        "action_count" to macro.actions.size
                    ))
                }
                is DuplicateResult.LimitReached -> {
                    _toastMessage.emit("Macro limit reached. Upgrade to Pro for unlimited macros.")
                }
                is DuplicateResult.NotFound -> {
                    Timber.e("Macro not found for duplication: ${macro.id}")
                }
            }
        }
    }
    
    fun toggleMacroEnabled(macroId: String, enabled: Boolean) {
        viewModelScope.launch {
            try {
                val macro = _allMacros.value.find { it.id == macroId } ?: return@launch
                updateMacroUseCase(macro.copy(isEnabled = enabled))
                Timber.d("Macro enabled state changed: $macroId -> $enabled")
            } catch (e: Exception) {
                Timber.e(e, "Failed to toggle macro enabled state")
            }
        }
    }
    
    // ===== View Mode =====
    
    fun toggleViewMode() {
        _viewMode.value = when (_viewMode.value) {
            ViewMode.GROUPED -> ViewMode.ALL
            ViewMode.ALL -> ViewMode.GROUPED
        }
    }
    
    // ===== Group Expand/Collapse =====
    
    fun toggleGroupExpanded(groupId: String) {
        _expandedGroupIds.value = if (_expandedGroupIds.value.contains(groupId)) {
            _expandedGroupIds.value - groupId
        } else {
            _expandedGroupIds.value + groupId
        }
    }
    
    fun expandAllGroups() {
        _expandedGroupIds.value = _groups.value.map { it.id }.toSet()
    }
    
    fun collapseAllGroups() {
        _expandedGroupIds.value = emptySet()
    }
    
    // ===== Group CRUD =====
    
    fun showAddGroupDialog() {
        _showAddGroupDialog.value = true
    }
    
    fun hideAddGroupDialog() {
        _showAddGroupDialog.value = false
    }
    
    fun showEditGroupDialog(group: MacroGroup) {
        _editingGroup.value = group
    }
    
    fun hideEditGroupDialog() {
        _editingGroup.value = null
    }
    
    fun createGroup(
        name: String, 
        icon: String, 
        color: Long, 
        description: String = "",
        sourceScreenWidth: Int? = null,
        sourceScreenHeight: Int? = null
    ) {
        viewModelScope.launch {
            try {
                val group = MacroGroup(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    icon = icon,
                    color = color,
                    description = description,
                    sourceScreenWidth = sourceScreenWidth,
                    sourceScreenHeight = sourceScreenHeight
                )
                macroGroupRepository.insertGroup(group)
                _expandedGroupIds.value = _expandedGroupIds.value + group.id
                hideAddGroupDialog()
                Timber.d("Group created: ${group.id}, sourceScreen: ${sourceScreenWidth}x${sourceScreenHeight}")
            } catch (e: Exception) {
                Timber.e(e, "Failed to create group")
            }
        }
    }
    
    fun updateGroup(group: MacroGroup) {
        viewModelScope.launch {
            try {
                macroGroupRepository.updateGroup(group.copy(updatedAt = System.currentTimeMillis()))
                hideEditGroupDialog()
                Timber.d("Group updated: ${group.id}")
            } catch (e: Exception) {
                Timber.e(e, "Failed to update group")
            }
        }
    }
    
    fun deleteGroup(groupId: String, deleteContents: Boolean = false) {
        viewModelScope.launch {
            try {
                if (deleteContents) {
                    // Delete group with cascade - delete all macros and their templates
                    macroGroupRepository.deleteGroupWithContents(groupId)
                    Timber.d("Group deleted with contents: $groupId")
                } else {
                    // Move macros to uncategorized, then delete group
                    macroGroupRepository.deleteGroup(groupId)
                    Timber.d("Group deleted (macros moved to uncategorized): $groupId")
                }
                _expandedGroupIds.value = _expandedGroupIds.value - groupId
            } catch (e: Exception) {
                Timber.e(e, "Failed to delete group")
            }
        }
    }
    
    // ===== Group Reordering =====
    
    fun moveGroupUp(groupId: String) {
        viewModelScope.launch {
            try {
                macroGroupRepository.moveGroupUp(groupId)
                Timber.d("Group moved up: $groupId")
            } catch (e: Exception) {
                Timber.e(e, "Failed to move group up")
            }
        }
    }
    
    fun moveGroupDown(groupId: String) {
        viewModelScope.launch {
            try {
                macroGroupRepository.moveGroupDown(groupId)
                Timber.d("Group moved down: $groupId")
            } catch (e: Exception) {
                Timber.e(e, "Failed to move group down")
            }
        }
    }
    
    // ===== Macro Group Assignment =====
    
    fun assignMacroToGroup(macroId: String, groupId: String?) {
        viewModelScope.launch {
            try {
                val macro = _allMacros.value.find { it.id == macroId } ?: return@launch
                updateMacroUseCase(macro.copy(groupId = groupId, updatedAt = System.currentTimeMillis()))
                Timber.d("Macro $macroId assigned to group $groupId")
            } catch (e: Exception) {
                Timber.e(e, "Failed to assign macro to group")
            }
        }
    }

    /**
     * DEBUG: Reset publish state for a group (keeps all macros/templates intact)
     * Use this when server data is cleaned but local still thinks it's published
     */
    fun resetGroupPublishState(groupId: String) {
        viewModelScope.launch {
            try {
                val group = macroGroupRepository.getGroupById(groupId) ?: return@launch
                val resetGroup = group.copy(
                    isPublished = false,
                    publishedId = null,
                    lastSyncedVersion = 0
                )
                macroGroupRepository.updateGroup(resetGroup)
                Timber.d("Reset publish state for group: ${group.name}")
            } catch (e: Exception) {
                Timber.e(e, "Failed to reset group publish state")
            }
        }
    }
    
    // ===== Threshold Configuration (Imported Groups) =====
    
    /**
     * Show threshold configuration dialog for an imported group
     */
    fun showThresholdConfigDialog(group: MacroGroup) {
        if (group.isImported) {
            _thresholdConfigGroup.value = group
        }
    }
    
    /**
     * Hide threshold configuration dialog
     */
    fun hideThresholdConfigDialog() {
        _thresholdConfigGroup.value = null
    }
    
    /**
     * Update custom threshold for an imported group
     * @param groupId The group to update
     * @param threshold The new threshold value (null = reset to template defaults)
     */
    fun updateGroupThreshold(groupId: String, threshold: Float?) {
        viewModelScope.launch {
            try {
                val group = macroGroupRepository.getGroupById(groupId) ?: return@launch
                val updatedGroup = group.copy(
                    customThreshold = threshold,
                    updatedAt = System.currentTimeMillis()
                )
                macroGroupRepository.updateGroup(updatedGroup)
                hideThresholdConfigDialog()
                
                val thresholdStr = threshold?.let { "${(it * 100).toInt()}%" } ?: "template defaults"
                Timber.d("Updated threshold for group '${group.name}': $thresholdStr")
            } catch (e: Exception) {
                Timber.e(e, "Failed to update group threshold")
            }
        }
    }
    
    // ===== Extra Post Delay Configuration (Imported Groups) =====
    
    /**
     * Show extra delay configuration dialog for an imported group
     */
    fun showExtraDelayConfigDialog(group: MacroGroup) {
        if (group.isImported) {
            _extraDelayConfigGroup.value = group
        }
    }
    
    /**
     * Hide extra delay configuration dialog
     */
    fun hideExtraDelayConfigDialog() {
        _extraDelayConfigGroup.value = null
    }
    
    /**
     * Update extra post delay for an imported group
     * @param groupId The group to update
     * @param enabled Whether extra delay is enabled
     * @param delayMs The delay value in milliseconds (0-5000)
     */
    fun updateGroupExtraDelay(groupId: String, enabled: Boolean, delayMs: Long) {
        viewModelScope.launch {
            try {
                val group = macroGroupRepository.getGroupById(groupId) ?: return@launch
                val updatedGroup = group.copy(
                    extraPostDelayEnabled = enabled,
                    extraPostDelay = delayMs.coerceIn(0L, 5000L),
                    updatedAt = System.currentTimeMillis()
                )
                macroGroupRepository.updateGroup(updatedGroup)
                hideExtraDelayConfigDialog()
                
                val status = if (enabled) "enabled (${delayMs}ms)" else "disabled"
                Timber.d("Updated extra delay for group '${group.name}': $status")
            } catch (e: Exception) {
                Timber.e(e, "Failed to update group extra delay")
            }
        }
    }
}
