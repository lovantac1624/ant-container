package hieu9779.automate.feature.overlay.builder.delegate

import android.util.Log
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import hieu9779.automate.feature.overlay.builder.undo.UndoRedoManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Delegate for variable CRUD, grouping, and usage checking.
 * Handles: addVariable, removeVariable, updateVariable, reorderVariables,
 *          group management, and checkVariableUsage.
 */
class VariableManagerDelegate(
    private val uiState: MutableStateFlow<BuilderUiState>,
    private val undoManager: UndoRedoManager
) {
    
    fun addVariable(variable: MacroVariable) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            // Auto-add group to groupOrder if not exists
            val groupName = variable.group
            val newGroupOrder = if (groupName != null && groupName !in state.variableGroupOrder) {
                state.variableGroupOrder + groupName
            } else {
                state.variableGroupOrder
            }
            state.copy(
                variables = state.variables + variable,
                variableGroupOrder = newGroupOrder
            )
        }
    }
    
    fun removeVariable(variableName: String) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val newVariables = state.variables.filter { it.name != variableName }
            // Clean up empty groups from order
            val usedGroups = newVariables.mapNotNull { it.group }.toSet()
            val newGroupOrder = state.variableGroupOrder.filter { it in usedGroups }
            state.copy(
                variables = newVariables,
                variableGroupOrder = newGroupOrder
            )
        }
    }
    
    fun updateVariable(oldName: String, newVariable: MacroVariable) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val newVariables = state.variables.map { 
                if (it.name == oldName) newVariable else it 
            }
            // Auto-add group to groupOrder if not exists
            val groupName = newVariable.group
            val newGroupOrder = if (groupName != null && groupName !in state.variableGroupOrder) {
                state.variableGroupOrder + groupName
            } else {
                state.variableGroupOrder
            }
            state.copy(
                variables = newVariables,
                variableGroupOrder = newGroupOrder
            )
        }
    }
    
    /**
     * Reorder variables by moving an item from one position to another.
     */
    fun reorderVariables(fromIndex: Int, toIndex: Int) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val mutableList = state.variables.toMutableList()
            if (fromIndex in mutableList.indices && toIndex in mutableList.indices) {
                val item = mutableList.removeAt(fromIndex)
                mutableList.add(toIndex, item)
            }
            state.copy(variables = mutableList)
        }
    }
    
    // ========== Group Management ==========
    
    /**
     * Reorder groups by moving a group from one position to another.
     */
    fun reorderGroups(fromIndex: Int, toIndex: Int) {
        Log.d("VariableManagerDelegate", "reorderGroups called: from=$fromIndex, to=$toIndex")
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            val mutableList = state.variableGroupOrder.toMutableList()
            Log.d("VariableManagerDelegate", "Current groupOrder: $mutableList")
            if (fromIndex in mutableList.indices && toIndex in mutableList.indices) {
                val item = mutableList.removeAt(fromIndex)
                mutableList.add(toIndex, item)
                Log.d("VariableManagerDelegate", "New groupOrder: $mutableList")
            } else {
                Log.e("VariableManagerDelegate", "Invalid indices: from=$fromIndex, to=$toIndex, size=${mutableList.size}")
            }
            state.copy(variableGroupOrder = mutableList)
        }
    }
    
    /**
     * Rename a variable group.
     */
    fun renameGroup(oldName: String, newName: String) {
        if (newName.isBlank() || newName == oldName) return
        
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            // Update all variables in this group
            val newVariables = state.variables.map { variable ->
                if (variable.group == oldName) {
                    variable.copy(group = newName)
                } else {
                    variable
                }
            }
            // Update group order
            val newGroupOrder = state.variableGroupOrder.map { 
                if (it == oldName) newName else it 
            }
            state.copy(
                variables = newVariables,
                variableGroupOrder = newGroupOrder
            )
        }
    }
    
    /**
     * Delete a group, moving all its variables to Ungrouped.
     */
    fun deleteGroup(groupName: String) {
        undoManager.checkpoint(uiState.value)
        uiState.update { state ->
            // Remove group from all variables
            val newVariables = state.variables.map { variable ->
                if (variable.group == groupName) {
                    variable.copy(group = null)
                } else {
                    variable
                }
            }
            // Remove from group order
            val newGroupOrder = state.variableGroupOrder.filter { it != groupName }
            state.copy(
                variables = newVariables,
                variableGroupOrder = newGroupOrder
            )
        }
    }
    
    /**
     * Check where a variable is used in actions.
     * @return List of action descriptions that use this variable.
     */
    fun checkVariableUsage(variableName: String): List<String> {
        val usages = mutableListOf<String>()
        val actions = uiState.value.actions
        
        actions.forEachIndexed { index, item ->
            val action = item.action
            var isUsed = false
            
            // Check if used in SetVariable action
            if (action is MacroAction.SetVariable && action.variableName == variableName) {
                isUsed = true
            }
            
            // Check if used in ReadText action
            if (action is MacroAction.ReadText && action.variableName == variableName) {
                isUsed = true
            }
            
            // Check if used in conditions
            if (!isUsed) {
                isUsed = checkConditionsForVariable(action.conditions, variableName)
            }
            
            if (isUsed) {
                usages.add("Action #${index + 1}: ${item.description}")
            }
        }
        
        return usages
    }
    
    private fun checkConditionsForVariable(conditions: List<MacroCondition>, variableName: String): Boolean {
        for (condition in conditions) {
            when (condition) {
                is MacroCondition.CheckVariable -> {
                    if (condition.variableName == variableName) return true
                }
                is MacroCondition.LogicAnd -> {
                    if (checkConditionsForVariable(condition.conditions, variableName)) return true
                }
                is MacroCondition.LogicOr -> {
                    if (checkConditionsForVariable(condition.conditions, variableName)) return true
                }
                else -> {}
            }
        }
        return false
    }
}
