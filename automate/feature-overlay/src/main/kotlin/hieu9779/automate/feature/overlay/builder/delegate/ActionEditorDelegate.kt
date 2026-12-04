package hieu9779.automate.feature.overlay.builder.delegate

import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import hieu9779.automate.feature.overlay.builder.undo.UndoRedoManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Delegate for action CRUD operations.
 * Handles: addAction, updateAction, removeAction, duplicateAction, copy/paste, descriptions.
 */
class ActionEditorDelegate(
    private val uiState: MutableStateFlow<BuilderUiState>,
    private val clipboard: MutableStateFlow<BuilderActionItem?>,
    private val conditionClipboard: MutableStateFlow<MacroCondition?>,
    private val undoManager: UndoRedoManager
) {
    
    // Index to insert new action at. If null, append to end.
    private var pendingInsertionIndex: Int? = null
    
    fun setPendingInsertionIndex(index: Int?) {
        pendingInsertionIndex = index
    }
    
    fun addAction(action: MacroAction, description: String? = null) {
        val desc = description ?: getDescription(action)
        
        val item = BuilderActionItem(
            action = action,
            description = desc
        )
        
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val newActions = state.actions.toMutableList()
            if (pendingInsertionIndex != null && pendingInsertionIndex!! in 0..newActions.size) {
                newActions.add(pendingInsertionIndex!!, item)
            } else {
                newActions.add(item)
            }
            state.copy(actions = newActions)
        }
        
        // Reset insertion index after adding
        pendingInsertionIndex = null
    }
    
    fun updateAction(itemId: String, newAction: MacroAction, description: String? = null) {
        val desc = description ?: getDescription(newAction)
        
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            state.copy(actions = state.actions.map { 
                if (it.id == itemId) it.copy(action = newAction, description = desc) else it 
            })
        }
    }
    
    fun updateAction(item: BuilderActionItem) {
        updateAction(item.id, item.action, item.description)
    }
    
    fun removeAction(itemId: String) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            state.copy(actions = state.actions.filter { it.id != itemId })
        }
    }
    
    fun duplicateAction(itemId: String) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val index = state.actions.indexOfFirst { it.id == itemId }
            if (index != -1) {
                val itemToDuplicate = state.actions[index]
                val newItem = itemToDuplicate.copy(
                    id = UUID.randomUUID().toString()
                )
                val newActions = state.actions.toMutableList()
                newActions.add(index + 1, newItem)
                state.copy(actions = newActions)
            } else {
                state
            }
        }
    }
    
    fun copyAction(item: BuilderActionItem) {
        clipboard.value = item
    }
    
    fun pasteAction(index: Int) {
        val itemToPaste = clipboard.value ?: return
        val newItem = itemToPaste.copy(
            id = UUID.randomUUID().toString()
        )
        
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val newActions = state.actions.toMutableList()
            if (index in 0..newActions.size) {
                newActions.add(index, newItem)
            } else {
                newActions.add(newItem)
            }
            state.copy(actions = newActions)
        }
    }
    
    fun reorderActions(fromIndex: Int, toIndex: Int) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            if (fromIndex == toIndex) return@update state
            if (fromIndex !in state.actions.indices) return@update state
            if (toIndex !in state.actions.indices) return@update state
            
            val newActions = state.actions.toMutableList()
            val item = newActions.removeAt(fromIndex)
            newActions.add(toIndex, item)
            state.copy(actions = newActions)
        }
    }
    
    fun copyCondition(condition: MacroCondition) {
        conditionClipboard.value = condition
    }
    
    /**
     * Get a deep copy of the copied condition (for pasting into groups)
     */
    fun getCopiedCondition(): MacroCondition? {
        val conditionToPaste = conditionClipboard.value ?: return null
        return copyConditionDeep(conditionToPaste)
    }
    
    fun pasteCondition(currentConditions: List<MacroCondition>): List<MacroCondition> {
        val conditionToPaste = conditionClipboard.value ?: return currentConditions
        
        // Deep copy the condition to avoid reference issues
        val newCondition = copyConditionDeep(conditionToPaste)
        
        // Add to root level (end of list)
        return currentConditions + newCondition
    }
    
    private fun copyConditionDeep(condition: MacroCondition): MacroCondition {
        return when (condition) {
            is MacroCondition.TemplateVisible -> condition.copy()
            is MacroCondition.TextVisible -> condition.copy()
            is MacroCondition.ColorVisible -> condition.copy()
            is MacroCondition.CheckVariable -> condition.copy()
            is MacroCondition.CompareVariables -> condition.copy()
            is MacroCondition.LogicOr -> condition.copy(
                conditions = condition.conditions.map { copyConditionDeep(it) }
            )
            is MacroCondition.LogicAnd -> condition.copy(
                conditions = condition.conditions.map { copyConditionDeep(it) }
            )
        }
    }
    
    fun getDescription(action: MacroAction): String {
        return when (action) {
            is MacroAction.TapOnTemplate -> "Tap Template"
            is MacroAction.TapText -> "Tap Text '${action.text}'"
            is MacroAction.FindTextToCoordinate -> "Find '${action.text}' → ${action.variableName}"
            is MacroAction.ReadText -> "Read Text to '${action.variableName}'"
            is MacroAction.TapCoordinate -> "Tap (${action.x}, ${action.y})"
            is MacroAction.Swipe -> "Swipe"
            is MacroAction.Wait -> "Wait ${action.durationMs}ms"
            is MacroAction.GoBack -> "Go Back"
            is MacroAction.SetVariable -> "Set Variable ${action.variableName}"
            is MacroAction.EndMacro -> "End Macro"
            is MacroAction.LoopStart -> "Loop Start"
            is MacroAction.LoopEnd -> "Loop End"
            is MacroAction.LoopTable -> "Loop Table: ${action.tableVariable}"
            is MacroAction.RunMacro -> "Run Macro"
            is MacroAction.FindTemplate -> "Find Template → ${action.variableName}"
            is MacroAction.FindAllTemplates -> "Find All Templates → ${action.tableVariable}"
            is MacroAction.SetCoordinate -> "Set Coord ${action.variableName}"
            is MacroAction.ClearTable -> "Clear Table: ${action.tableVariable}"
            is MacroAction.CustomSwipe -> "Custom Swipe (${action.waypoints.size} pts, ${action.duration}ms)"
            is MacroAction.HttpRequest -> "HTTP ${action.method.name} ${action.url.ifEmpty { "(no url)" }}"
            is MacroAction.PasteVariable -> "Paste ${action.variableName}"
            is MacroAction.LongPress -> "Long Press ${action.durationMs}ms"
            is MacroAction.DoubleTap -> "Double Tap (${action.x}, ${action.y})"
            is MacroAction.TypeText -> "Type '${action.text}'"
            is MacroAction.PressKeyAction -> "Press Key ${action.key.name}"
            is MacroAction.LaunchApp -> "Launch ${action.packageName}"
            is MacroAction.FindColor -> "Find Color ${action.colorHex} → ${action.variableName}"
            is MacroAction.Label -> "Label '${action.name}'"
            is MacroAction.GoTo -> "GoTo '${action.label}'"
        }
    }
}
