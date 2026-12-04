package hieu9779.automate.feature.overlay.builder

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.withConditions
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.feature.overlay.builder.delegate.ActionEditorDelegate
import hieu9779.automate.feature.overlay.builder.delegate.MacroTestingDelegate
import hieu9779.automate.feature.overlay.builder.delegate.VariableManagerDelegate
import hieu9779.automate.feature.overlay.builder.undo.UndoRedoManager
import hieu9779.automate.feature.overlay.builder.utils.ConditionTreeHelper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * ViewModel for the Floating Builder UI.
 * 
 * Delegates responsibilities to specialized classes:
 * - [ActionEditorDelegate]: Action CRUD, clipboard, descriptions
 * - [VariableManagerDelegate]: Variable CRUD, usage checking
 * - [MacroTestingDelegate]: Test execution, play/stop
 */
class FloatingBuilderViewModel(
    private val macroRepository: MacroRepository,
    private val actionExecutor: ActionExecutor,
    private val templateRepository: TemplateRepository,
    private val macroExecutionEngine: MacroEngine,
    private val settingsRepository: SettingsRepository,
    private val macroGroupRepository: MacroGroupRepository,
    private val analyticsTracker: AnalyticsTracker? = null
) : ViewModel() {

    // Builder session tracking
    private var sessionStartTime: Long = System.currentTimeMillis()
    private var sessionActionsAdded: Int = 0
    private var sessionActionsEdited: Int = 0

    // ========== State ==========
    
    private val _uiState = MutableStateFlow(BuilderUiState())
    val uiState: StateFlow<BuilderUiState> = _uiState.asStateFlow()
    
    private val _toastMessage = MutableSharedFlow<String>()
    val toastMessage = _toastMessage.asSharedFlow()
    
    private val _clipboard = MutableStateFlow<BuilderActionItem?>(null)
    val clipboard = _clipboard.asStateFlow()
    
    private val _conditionClipboard = MutableStateFlow<MacroCondition?>(null)
    val conditionClipboard = _conditionClipboard.asStateFlow()
    
    private val _currentScreen = MutableStateFlow(BuilderScreen.MAIN)
    val currentScreen = _currentScreen.asStateFlow()
    
    private val _editingActionItem = MutableStateFlow<BuilderActionItem?>(null)
    val editingActionItem = _editingActionItem.asStateFlow()
    
    private val _editingConditionPath = MutableStateFlow<List<Int>?>(null)
    val editingConditionPath = _editingConditionPath.asStateFlow()
    
    private val _targetMacro = MutableStateFlow<Macro?>(null)
    val targetMacro = _targetMacro.asStateFlow()
    
    // Scroll position for action list - survives screen changes
    private val _scrollPosition = MutableStateFlow(0)
    val scrollPosition = _scrollPosition.asStateFlow()
    
    fun updateScrollPosition(position: Int) {
        _scrollPosition.value = position
    }
    
    val templates: StateFlow<List<Template>> = templateRepository.getAllTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val macros: StateFlow<List<Macro>> = macroRepository.getAllMacros()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val groups: StateFlow<List<MacroGroup>> = macroGroupRepository.getAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val quickCaptureSize: StateFlow<Int> = settingsRepository.quickCaptureSize
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 200)

    // ========== Delegates ==========
    
    val undoManager = UndoRedoManager()
    private val actionEditor = ActionEditorDelegate(_uiState, _clipboard, _conditionClipboard, undoManager)
    private val variableManager = VariableManagerDelegate(_uiState, undoManager)
    private val macroTesting = MacroTestingDelegate(
        uiState = _uiState,
        actionExecutor = actionExecutor,
        macroExecutionEngine = macroExecutionEngine,
        toastMessage = _toastMessage,
        scope = viewModelScope
    )
    
    val isPlayingTest: StateFlow<Boolean> = macroTesting.isPlayingTest
    
    // ========== Template Capture State ==========
    
    var isWaitingForTemplate = false
        private set
    
    private var editingActionId: String? = null
    private var _pendingTemplateActionId: String? = null
    private var pickTarget: PickTarget? = null
    
    // ========== Initialization ==========
    
    init {
        viewModelScope.launch {
            settingsRepository.defaultTemplatePadding.collect { padding ->
                _uiState.update { it.copy(defaultTemplatePadding = padding) }
            }
        }
    }
    
    // ========== Screen Navigation ==========
    
    fun setScreen(screen: BuilderScreen) {
        _currentScreen.value = screen
    }
    
    fun setEditingActionItem(item: BuilderActionItem?) {
        Log.d("ConditionDebug", "ViewModel setEditingActionItem: ${item?.action?.conditions}")
        _editingActionItem.value = item
        Log.d("ConditionDebug", "ViewModel _editingActionItem.value now: ${_editingActionItem.value?.action?.conditions}")
    }
    
    fun setEditingConditionPath(path: List<Int>?) {
        _editingConditionPath.value = path
    }
    
    // ========== Action Editor (Delegated) ==========
    
    fun setPendingInsertionIndex(index: Int?) = actionEditor.setPendingInsertionIndex(index)
    
    fun addAction(action: MacroAction, description: String? = null) {
        actionEditor.addAction(action, description)
        sessionActionsAdded++
        analyticsTracker?.logEvent(AnalyticsEvents.ACTION_ADDED, mapOf(
            AnalyticsParams.ACTION_TYPE to action::class.simpleName.orEmpty()
        ))
    }
    
    fun updateAction(itemId: String, newAction: MacroAction, description: String? = null) {
        actionEditor.updateAction(itemId, newAction, description)
        sessionActionsEdited++
    }
    
    fun updateAction(item: BuilderActionItem) = actionEditor.updateAction(item)
    
    fun removeAction(itemId: String) = actionEditor.removeAction(itemId)
    
    fun duplicateAction(itemId: String) = actionEditor.duplicateAction(itemId)
    
    fun copyAction(item: BuilderActionItem) = actionEditor.copyAction(item)
    
    fun pasteAction(index: Int) = actionEditor.pasteAction(index)
    
    fun reorderActions(fromIndex: Int, toIndex: Int) = actionEditor.reorderActions(fromIndex, toIndex)
    
    fun copyCondition(condition: MacroCondition) = actionEditor.copyCondition(condition)
    
    fun getCopiedCondition(): MacroCondition? = actionEditor.getCopiedCondition()
    
    fun pasteCondition(currentConditions: List<MacroCondition>): List<MacroCondition> =
        actionEditor.pasteCondition(currentConditions)
    
    // ========== Variable Manager (Delegated) ==========
    
    fun addVariable(variable: MacroVariable) = variableManager.addVariable(variable)
    
    fun removeVariable(variableName: String) = variableManager.removeVariable(variableName)
    
    fun updateVariable(oldName: String, newVariable: MacroVariable) = 
        variableManager.updateVariable(oldName, newVariable)
    
    fun reorderVariables(fromIndex: Int, toIndex: Int) =
        variableManager.reorderVariables(fromIndex, toIndex)
    
    fun reorderGroups(fromIndex: Int, toIndex: Int) =
        variableManager.reorderGroups(fromIndex, toIndex)
    
    fun renameGroup(oldName: String, newName: String) =
        variableManager.renameGroup(oldName, newName)
    
    fun deleteGroup(groupName: String) =
        variableManager.deleteGroup(groupName)
    
    fun checkVariableUsage(variableName: String): List<String> = 
        variableManager.checkVariableUsage(variableName)
    
    // ========== Macro Testing (Delegated) ==========
    
    fun testAction(item: BuilderActionItem) {
        analyticsTracker?.logEvent(AnalyticsEvents.BUILDER_TEST_ACTION, mapOf(
            AnalyticsParams.ACTION_TYPE to item.action::class.simpleName.orEmpty()
        ))
        macroTesting.testAction(item)
    }
    
    fun playAllActions() {
        analyticsTracker?.logEvent(AnalyticsEvents.BUILDER_PLAY_ALL, mapOf(
            AnalyticsParams.ACTION_COUNT to _uiState.value.actions.size
        ))
        macroTesting.playAllActions()
    }

    /**
     * The Quick Test macro for the current editor buffer (see
     * [MacroTestingDelegate.buildTestMacro]), or null when the buffer
     * is empty. Hosts with their own Quick Test presentation (the
     * VD-embedded Studio's in-window execution control) run THIS
     * macro through their route instead of [playAllActions]' direct
     * engine call.
     */
    fun buildQuickTestMacro(): Macro? {
        val macro = macroTesting.buildTestMacro() ?: return null
        analyticsTracker?.logEvent(AnalyticsEvents.BUILDER_PLAY_ALL, mapOf(
            AnalyticsParams.ACTION_COUNT to _uiState.value.actions.size
        ))
        return macro
    }
    
    fun stopTest() = macroTesting.stopTest()
    
    // ========== Macro State ==========
    
    fun updateMacroName(name: String) {
        _uiState.update { it.copy(macroName = name) }
    }
    
    fun updateGroupId(groupId: String?) {
        _uiState.update { it.copy(groupId = groupId) }
    }
    
    fun updateLoopConfig(config: LoopConfiguration) {
        _uiState.update { it.copy(loopConfig = config) }
    }
    
    // ========== Undo / Redo ==========

    val canUndo: StateFlow<Boolean> = undoManager.canUndo
    val canRedo: StateFlow<Boolean> = undoManager.canRedo

    fun undo() {
        undoManager.undo(_uiState.value)?.let { previousState ->
            _uiState.value = previousState
        }
    }

    fun redo() {
        undoManager.redo(_uiState.value)?.let { nextState ->
            _uiState.value = nextState
        }
    }

    /**
     * Insert multiple actions at once (for action templates).
     * Captures a single undo checkpoint for the entire batch.
     */
    fun insertActions(actions: List<BuilderActionItem>) {
        if (actions.isEmpty()) return
        undoManager.checkpoint(_uiState.value)
        _uiState.update { state ->
            state.copy(actions = state.actions + actions)
        }
    }

    // ========== Template Capture ==========
    
    fun setPendingTemplateActionId(id: String?) {
        _pendingTemplateActionId = id
    }
    
    fun getPendingTemplateActionId(): String? = _pendingTemplateActionId
    
    fun setEditingAction(id: String?) {
        editingActionId = id
    }
    
    fun setPickTarget(target: PickTarget) {
        pickTarget = target
    }
    
    fun setWaitingForTemplate(waiting: Boolean, actionIdToUpdate: String? = null) {
        isWaitingForTemplate = waiting
        editingActionId = actionIdToUpdate
    }
    
    fun onTemplateCaptured(template: Template) {
        if (!isWaitingForTemplate) return
        
        // If we are editing a condition, just reset state - template appears in list
        if (_editingConditionPath.value != null) {
            isWaitingForTemplate = false
            return
        }
        
        viewModelScope.launch {
            val padding = settingsRepository.defaultTemplatePadding.first()
            val searchRegion = createSearchRegion(template, padding)
            val defaultRetryCount = settingsRepository.templateRetryCount.first()
            val defaultRetryInterval = settingsRepository.templateRetryInterval.first()
            
            val condition = MacroCondition.TemplateVisible(
                templateId = template.id,
                threshold = null,
                searchRegion = searchRegion
            )
            
            val defaultDelay = settingsRepository.defaultClickDelay.first()
            val defaultPostDelay = settingsRepository.defaultPostDelay.first()
            
            val action = MacroAction.TapOnTemplate(
                templateId = template.id,
                searchRegion = searchRegion,
                conditions = listOf(condition),
                timeout = 5000L, // Default timeout (not used - retry is at action level)
                delay = defaultDelay,
                postDelay = defaultPostDelay,
                conditionRetryCount = defaultRetryCount,
                conditionRetryInterval = defaultRetryInterval
            )
            val desc = "Tap Template: ${template.name}"
            
            val targetId = editingActionId ?: _pendingTemplateActionId
            
            if (targetId != null) {
                actionEditor.updateAction(targetId, action, desc)
                
                val updatedItem = _uiState.value.actions.find { it.id == targetId }
                if (updatedItem != null) {
                    setEditingActionItem(updatedItem)
                    setScreen(BuilderScreen.EDIT_ACTION)
                }
            } else {
                actionEditor.addAction(action, desc)
                setScreen(BuilderScreen.MAIN)
            }
            
            isWaitingForTemplate = false
            editingActionId = null
            _pendingTemplateActionId = null
        }
    }
    
    fun onTemplateSelectedFromList(template: Template) {
        val editingPath = _editingConditionPath.value
        
        if (editingPath != null) {
            handleTemplateForCondition(template, editingPath)
        } else {
            handleTemplateForAction(template)
        }
    }
    
    private fun handleTemplateForCondition(template: Template, path: List<Int>) {
        val currentItem = _editingActionItem.value ?: return
        val currentAction = currentItem.action
        
        viewModelScope.launch {
            val padding = settingsRepository.defaultTemplatePadding.first()
            val searchRegion = createSearchRegion(template, padding)
            
            val updatedConditions = ConditionTreeHelper.updateCondition(
                currentAction.conditions,
                path
            ) { condition ->
                if (condition is MacroCondition.TemplateVisible) {
                    condition.copy(
                        templateId = template.id, 
                        threshold = template.threshold,
                        searchRegion = searchRegion
                    )
                } else {
                    MacroCondition.TemplateVisible(
                        templateId = template.id,
                        threshold = template.threshold,
                        searchRegion = searchRegion
                    )
                }
            }
            
            val updatedAction = currentAction.withConditions(updatedConditions)
            setEditingActionItem(currentItem.copy(action = updatedAction))
            setScreen(BuilderScreen.EDIT_ACTION)
            setEditingConditionPath(null)
        }
    }
    
    private fun handleTemplateForAction(template: Template) {
        viewModelScope.launch {
            val padding = settingsRepository.defaultTemplatePadding.first()
            val searchRegion = createSearchRegion(template, padding)
            val defaultRetryCount = settingsRepository.templateRetryCount.first()
            val defaultRetryInterval = settingsRepository.templateRetryInterval.first()
            
            val currentEditingItem = _editingActionItem.value
            val currentAction = currentEditingItem?.action
            
            // Check if we're editing a FindTemplate action - update it instead of creating TapOnTemplate
            if (currentAction is MacroAction.FindTemplate) {
                // Create or update TemplateVisible condition (same behavior as TapOnTemplate)
                val condition = MacroCondition.TemplateVisible(
                    templateId = template.id,
                    threshold = template.threshold,
                    searchRegion = searchRegion
                )
                
                // Check if there's already a TemplateVisible condition, update it; otherwise add new one
                val existingConditionIndex = currentAction.conditions.indexOfFirst { 
                    it is MacroCondition.TemplateVisible 
                }
                val updatedConditions = if (existingConditionIndex >= 0) {
                    currentAction.conditions.toMutableList().apply {
                        set(existingConditionIndex, condition)
                    }
                } else {
                    currentAction.conditions + condition
                }
                
                val updatedAction = currentAction.copy(
                    templateId = template.id,
                    searchRegion = searchRegion,
                    conditions = updatedConditions
                )
                val desc = "Find Template → ${currentAction.variableName}"
                
                actionEditor.updateAction(currentEditingItem.id, updatedAction, desc)
                
                val updatedItem = _uiState.value.actions.find { it.id == currentEditingItem.id }
                if (updatedItem != null) {
                    setEditingActionItem(updatedItem)
                }
                setScreen(BuilderScreen.EDIT_ACTION)
                return@launch
            }
            
            // Check if we're editing a FindAllTemplates action - update templateId
            if (currentAction is MacroAction.FindAllTemplates) {
                // Create or update TemplateVisible condition (same behavior as TapOnTemplate)
                val condition = MacroCondition.TemplateVisible(
                    templateId = template.id,
                    threshold = template.threshold,
                    searchRegion = searchRegion
                )
                
                val existingConditionIndex = currentAction.conditions.indexOfFirst { 
                    it is MacroCondition.TemplateVisible 
                }
                val updatedConditions = if (existingConditionIndex >= 0) {
                    currentAction.conditions.toMutableList().apply {
                        set(existingConditionIndex, condition)
                    }
                } else {
                    currentAction.conditions + condition
                }
                
                val updatedAction = currentAction.copy(
                    templateId = template.id,
                    searchRegion = searchRegion,
                    conditions = updatedConditions
                )
                val desc = "Find All Templates → ${currentAction.tableVariable}"
                
                actionEditor.updateAction(currentEditingItem.id, updatedAction, desc)
                
                val updatedItem = _uiState.value.actions.find { it.id == currentEditingItem.id }
                if (updatedItem != null) {
                    setEditingActionItem(updatedItem)
                }
                setScreen(BuilderScreen.EDIT_ACTION)
                return@launch
            }
            
            // Check if we're editing a CustomSwipe action - update templateId only (keep as anchor)
            if (currentAction is MacroAction.CustomSwipe) {
                val condition = MacroCondition.TemplateVisible(
                    templateId = template.id,
                    threshold = template.threshold,
                    searchRegion = searchRegion
                )
                val existingConditionIndex = currentAction.conditions.indexOfFirst {
                    it is MacroCondition.TemplateVisible
                }
                val updatedConditions = if (existingConditionIndex >= 0) {
                    currentAction.conditions.toMutableList().apply {
                        set(existingConditionIndex, condition)
                    }
                } else {
                    currentAction.conditions + condition
                }
                val updatedAction = currentAction.copy(
                    templateId = template.id,
                    searchRegion = searchRegion,
                    conditions = updatedConditions
                )
                val desc = "Custom Swipe anchored to: ${template.name}"
                actionEditor.updateAction(currentEditingItem.id, updatedAction, desc)
                val updatedItem = _uiState.value.actions.find { it.id == currentEditingItem.id }
                if (updatedItem != null) {
                    setEditingActionItem(updatedItem)
                }
                setScreen(BuilderScreen.EDIT_ACTION)
                return@launch
            }
            
            val condition = MacroCondition.TemplateVisible(
                templateId = template.id,
                threshold = template.threshold,
                searchRegion = searchRegion
            )
            
            val action = MacroAction.TapOnTemplate(
                templateId = template.id,
                searchRegion = searchRegion,
                conditions = listOf(condition),
                conditionRetryCount = defaultRetryCount,
                conditionRetryInterval = defaultRetryInterval
            )
            val desc = "Tap Template: ${template.name}"
            
            val pendingId = getPendingTemplateActionId()
            if (pendingId != null) {
                actionEditor.updateAction(pendingId, action, desc)
                setPendingTemplateActionId(null)
            } else {
                actionEditor.addAction(action, desc)
            }
            setEditingActionItem(null)
            setScreen(BuilderScreen.MAIN)
        }
    }
    
    private fun createSearchRegion(template: Template, padding: Int): Region? {
        return if (template.roiX != null && template.roiY != null && 
                   template.roiWidth != null && template.roiHeight != null) {
            Region(
                x = (template.roiX!! - padding).coerceAtLeast(0),
                y = (template.roiY!! - padding).coerceAtLeast(0),
                width = template.roiWidth!! + (padding * 2),
                height = template.roiHeight!! + (padding * 2)
            )
        } else null
    }
    

    
    // ========== Coordinate Picker ==========
    
    fun updatePickedCoordinates(x1: Int, y1: Int, x2: Int? = null, y2: Int? = null) {
        val currentItem = _editingActionItem.value ?: return
        val action = currentItem.action
        
        val newAction = when (pickTarget) {
            PickTarget.TAP_COORDINATE -> {
                when (action) {
                    is MacroAction.TapCoordinate -> action.copy(x = x1, y = y1)
                    is MacroAction.LongPress -> action.copy(x = x1, y = y1)
                    is MacroAction.DoubleTap -> action.copy(x = x1, y = y1)
                    else -> action
                }
            }
            PickTarget.SWIPE_PATH -> {
                if (action is MacroAction.Swipe && x2 != null && y2 != null) {
                    action.copy(fromX = x1, fromY = y1, toX = x2, toY = y2)
                } else action
            }
            PickTarget.CUSTOM_SWIPE_APPROACH -> {
                if (action is MacroAction.CustomSwipe) {
                    action.copy(approachX = x1, approachY = y1)
                } else action
            }
            null -> action
            else -> action
        }
        
        if (newAction != action) {
            _editingActionItem.value = currentItem.copy(action = newAction)
        }
    }
    
    fun getCurrentActionCoordinates(): Quad<Int, Int, Int?, Int?> {
        val action = _editingActionItem.value?.action
        return when (action) {
            is MacroAction.TapCoordinate -> Quad(action.x, action.y, null, null)
            is MacroAction.LongPress -> Quad(action.x, action.y, null, null)
            is MacroAction.DoubleTap -> Quad(action.x, action.y, null, null)
            is MacroAction.Swipe -> Quad(action.fromX, action.fromY, action.toX, action.toY)
            else -> Quad(0, 0, null, null)
        }
    }
    
    // ========== Add Default Action ==========
    
    fun addDefaultAction(type: ActionType) {
        viewModelScope.launch {
            val defaultDelay = settingsRepository.defaultClickDelay.first()
            val defaultPostDelay = settingsRepository.defaultPostDelay.first()
            val defaultSwipeDuration = settingsRepository.defaultSwipeDuration.first()
            
            val action = createDefaultAction(type, defaultDelay, defaultPostDelay, defaultSwipeDuration)
            if (action != null) {
                actionEditor.addAction(action)
            }
        }
    }
    
    private fun createDefaultAction(
        type: ActionType, 
        defaultDelay: Long, 
        defaultPostDelay: Long,
        defaultSwipeDuration: Long
    ): MacroAction? {
        return when (type) {
            ActionType.WAIT -> MacroAction.Wait(1000)
            ActionType.TAP_COORDINATE -> MacroAction.TapCoordinate(
                x = 500, y = 1000,
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.SWIPE -> MacroAction.Swipe(
                fromX = 500, fromY = 1000, toX = 500, toY = 500,
                duration = defaultSwipeDuration,
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.BACK -> MacroAction.GoBack(
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.SET_VARIABLE -> MacroAction.SetVariable("", "")
            ActionType.PASTE_VARIABLE -> MacroAction.PasteVariable(
                variableName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.SET_COORDINATE -> MacroAction.SetCoordinate(variableName = "")
            ActionType.END_MACRO -> MacroAction.EndMacro()
            ActionType.LOOP_START -> {
                val loopId = UUID.randomUUID().toString().substring(0, 8)
                MacroAction.LoopStart(loopId = loopId)
            }
            ActionType.LOOP_END -> MacroAction.LoopEnd(loopStartId = "")
            ActionType.LOOP_TABLE -> {
                val loopId = UUID.randomUUID().toString().substring(0, 8)
                MacroAction.LoopTable(loopId = loopId, tableVariable = "")
            }
            ActionType.TAP_TEXT -> MacroAction.TapText(
                text = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.FIND_TEXT_TO_COORD -> MacroAction.FindTextToCoordinate(
                text = "",
                variableName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.READ_TEXT -> MacroAction.ReadText(
                variableName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.FIND_TEMPLATE -> MacroAction.FindTemplate(
                templateId = "",
                variableName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.FIND_ALL_TEMPLATES -> MacroAction.FindAllTemplates(
                templateId = "",
                tableVariable = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.CLEAR_TABLE -> MacroAction.ClearTable(tableVariable = "")
            ActionType.CUSTOM_SWIPE -> MacroAction.CustomSwipe(
                waypoints = emptyList(),
                duration = 300L,
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.HTTP_REQUEST -> MacroAction.HttpRequest(
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.LONG_PRESS -> MacroAction.LongPress(
                x = 500, y = 1000,
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.DOUBLE_TAP -> MacroAction.DoubleTap(
                x = 500, y = 1000,
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.TYPE_TEXT -> MacroAction.TypeText(
                text = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.PRESS_KEY -> MacroAction.PressKeyAction(
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.LAUNCH_APP -> MacroAction.LaunchApp(
                packageName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.FIND_COLOR -> MacroAction.FindColor(
                variableName = "",
                delay = defaultDelay,
                postDelay = defaultPostDelay
            )
            ActionType.LABEL -> MacroAction.Label(name = "")
            ActionType.GOTO -> MacroAction.GoTo(label = "")
            else -> null
        }
    }
    
    // ========== Macro I/O ==========
    
    fun saveMacro() {
        val currentState = _uiState.value
        if (currentState.macroName.isBlank() || currentState.actions.isEmpty()) return
        
        viewModelScope.launch {
            val isNew = currentState.macroId == null
            val id = currentState.macroId ?: UUID.randomUUID().toString()
            val created = if (isNew) System.currentTimeMillis() else currentState.createdAt
            
            val macro = Macro(
                id = id,
                name = currentState.macroName,
                actions = currentState.actions.map { it.action },
                variables = currentState.variables,
                variableGroupOrder = currentState.variableGroupOrder,
                loopConfig = currentState.loopConfig,
                groupId = currentState.groupId,
                isEnabled = true,
                createdAt = created,
                updatedAt = System.currentTimeMillis()
            )
            macroRepository.insertMacro(macro)
            
            // Track macro created/edited
            val hasConditions = currentState.actions.any { it.action.conditions.isNotEmpty() }
            if (isNew) {
                analyticsTracker?.logEvent(AnalyticsEvents.MACRO_CREATED, mapOf(
                    AnalyticsParams.MACRO_ID to id,
                    AnalyticsParams.ACTION_COUNT to currentState.actions.size,
                    AnalyticsParams.HAS_VARIABLES to currentState.variables.isNotEmpty(),
                    AnalyticsParams.HAS_LOOPS to (currentState.loopConfig.loopCount != 1),
                    AnalyticsParams.HAS_CONDITIONS to hasConditions,
                    AnalyticsParams.VARIABLE_COUNT to currentState.variables.size,
                    AnalyticsParams.CONDITION_COUNT to currentState.actions.sumOf { it.action.conditions.size }
                ))
            } else {
                analyticsTracker?.logEvent(AnalyticsEvents.MACRO_EDITED, mapOf(
                    AnalyticsParams.MACRO_ID to id,
                    AnalyticsParams.ACTION_COUNT to currentState.actions.size
                ))
            }
            
            // Track builder session
            val sessionDuration = System.currentTimeMillis() - sessionStartTime
            analyticsTracker?.logEvent(AnalyticsEvents.BUILDER_SESSION, mapOf(
                AnalyticsParams.DURATION_MS to sessionDuration,
                AnalyticsParams.ACTIONS_ADDED to sessionActionsAdded,
                AnalyticsParams.ACTIONS_EDITED to sessionActionsEdited
            ))
            
            // Reset session counters
            sessionStartTime = System.currentTimeMillis()
            sessionActionsAdded = 0
            sessionActionsEdited = 0
            
            _uiState.value = BuilderUiState()
        }
    }
    
    fun loadMacro(macroId: String) {
        viewModelScope.launch {
            val macro = macroRepository.getMacroById(macroId)
            if (macro != null) {
                // Check if macro belongs to an imported group
                val isImportedGroup = macro.groupId?.let { groupId ->
                    macroGroupRepository.getGroupById(groupId)?.isImported
                } ?: false
                
                _uiState.update {
                    // Auto-populate variableGroupOrder from existing variables if empty (backward compatibility)
                    val groupOrder = if (macro.variableGroupOrder.isEmpty()) {
                        macro.variables.mapNotNull { it.group }.distinct()
                    } else {
                        macro.variableGroupOrder
                    }
                    
                    BuilderUiState(
                        macroId = macro.id,
                        createdAt = macro.createdAt,
                        macroName = macro.name,
                        groupId = macro.groupId,
                        actions = macro.actions.map { action ->
                            BuilderActionItem(
                                action = action,
                                description = actionEditor.getDescription(action)
                            )
                        },
                        variables = macro.variables,
                        variableGroupOrder = groupOrder,
                        loopConfig = macro.loopConfig,
                        isReadOnly = isImportedGroup,
                        readOnlyReason = if (isImportedGroup) "This macro belongs to an imported group and cannot be edited" else null
                    )
                }
            }
        }
    }
    
    fun loadTargetMacro(macroId: String) {
        viewModelScope.launch {
            _targetMacro.value = macroRepository.getMacroById(macroId)
        }
    }
    
    fun clear() {
        _uiState.value = BuilderUiState()
        isWaitingForTemplate = false
    }
    
    // ========== Helper Data Classes ==========
    
    data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}

// ========== Data Classes & Enums ==========

/**
 * UI state for the macro builder.
 * Marked as @Stable for Compose performance optimization.
 * This tells Compose that these objects are stable and changes are trackable.
 */
@androidx.compose.runtime.Stable
data class BuilderUiState(
    val macroId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val macroName: String = "",
    val groupId: String? = null,
    val actions: List<BuilderActionItem> = emptyList(),
    val variables: List<MacroVariable> = emptyList(),
    val variableGroupOrder: List<String> = emptyList(), // Order of variable groups
    val loopConfig: LoopConfiguration = LoopConfiguration.DEFAULT,
    val isTesting: Boolean = false,
    val defaultTemplatePadding: Int = 50,
    val isReadOnly: Boolean = false,  // True if macro belongs to an imported group
    val readOnlyReason: String? = null  // Reason why it's read-only
)

/**
 * Represents a single action item in the macro builder.
 * Marked as @Stable for Compose stability and skipping recomposition.
 * The 'id' field provides stable identity for LazyColumn keys.
 */
@androidx.compose.runtime.Stable
data class BuilderActionItem(
    val id: String = UUID.randomUUID().toString(),
    val action: MacroAction,
    val description: String
)

enum class PickTarget {
    TAP_COORDINATE,
    SWIPE_PATH,
    CUSTOM_SWIPE_APPROACH
}

enum class BuilderScreen {
    MAIN, ADD_ACTION, EDIT_ACTION, TEMPLATE_SELECT, VARIABLES, MACRO_SELECT, ACTION_TEMPLATES
}
