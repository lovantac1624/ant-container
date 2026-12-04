package hieu9779.automate.core.domain.util

import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition

/**
 * Utility class to remap template and macro IDs in imported actions.
 * 
 * When importing a group from the gallery, cloud UUIDs need to be
 * replaced with newly generated local UUIDs. This class handles
 * the recursive remapping of all ID references in actions and conditions.
 * 
 * Supports:
 * - Template IDs in TapOnTemplate actions
 * - Template IDs in TemplateVisible conditions
 * - Macro IDs in RunMacro actions
 * - Nested conditions in LogicOr/LogicAnd
 * - Conditions attached to any action type
 */
class ActionTemplateRemapper {
    
    /**
     * Remaps all template and macro IDs in a list of actions.
     * 
     * @param actions Original actions with cloud IDs
     * @param templateMapping Map of cloud template ID to local template ID
     * @param macroMapping Map of cloud macro ID to local macro ID
     * @return New list of actions with remapped IDs
     */
    fun remap(
        actions: List<MacroAction>,
        templateMapping: Map<String, String>,
        macroMapping: Map<String, String> = emptyMap()
    ): List<MacroAction> {
        return actions.map { action ->
            remapAction(action, templateMapping, macroMapping)
        }
    }
    
    /**
     * Remaps IDs in a single action.
     */
    private fun remapAction(
        action: MacroAction,
        templateMapping: Map<String, String>,
        macroMapping: Map<String, String>
    ): MacroAction {
        // First remap conditions for all action types
        val remappedConditions = remapConditions(action.conditions, templateMapping)
        
        return when (action) {
            is MacroAction.TapOnTemplate -> action.copy(
                templateId = templateMapping[action.templateId] ?: action.templateId,
                conditions = remappedConditions
            )
            
            is MacroAction.FindTemplate -> action.copy(
                templateId = templateMapping[action.templateId] ?: action.templateId,
                conditions = remappedConditions
            )
            
            is MacroAction.FindAllTemplates -> action.copy(
                templateId = templateMapping[action.templateId] ?: action.templateId,
                conditions = remappedConditions
            )
            
            is MacroAction.RunMacro -> action.copy(
                macroId = macroMapping[action.macroId] ?: action.macroId,
                conditions = remappedConditions
            )
            
            // Actions without template/macro IDs - just update conditions
            is MacroAction.TapText -> action.copy(conditions = remappedConditions)
            is MacroAction.FindTextToCoordinate -> action.copy(conditions = remappedConditions)
            is MacroAction.ReadText -> action.copy(conditions = remappedConditions)
            is MacroAction.TapCoordinate -> action.copy(conditions = remappedConditions)
            is MacroAction.Swipe -> action.copy(conditions = remappedConditions)
            is MacroAction.Wait -> action.copy(conditions = remappedConditions)
            is MacroAction.GoBack -> action.copy(conditions = remappedConditions)
            is MacroAction.SetVariable -> action.copy(conditions = remappedConditions)
            is MacroAction.PasteVariable -> action.copy(conditions = remappedConditions)
            is MacroAction.SetCoordinate -> action.copy(conditions = remappedConditions)
            is MacroAction.EndMacro -> action.copy(conditions = remappedConditions)
            is MacroAction.LoopStart -> action.copy(conditions = remappedConditions)
            is MacroAction.LoopEnd -> action.copy(conditions = remappedConditions)
            is MacroAction.LoopTable -> action.copy(conditions = remappedConditions)
            is MacroAction.ClearTable -> action.copy(conditions = remappedConditions)
            is MacroAction.CustomSwipe -> action.copy(
                templateId = action.templateId?.let { templateMapping[it] ?: it },
                conditions = remappedConditions
            )
            is MacroAction.HttpRequest -> action.copy(conditions = remappedConditions)
            is MacroAction.LongPress -> action.copy(conditions = remappedConditions)
            is MacroAction.DoubleTap -> action.copy(conditions = remappedConditions)
            is MacroAction.TypeText -> action.copy(conditions = remappedConditions)
            is MacroAction.PressKeyAction -> action.copy(conditions = remappedConditions)
            is MacroAction.LaunchApp -> action.copy(conditions = remappedConditions)
            is MacroAction.FindColor -> action.copy(conditions = remappedConditions)
            is MacroAction.Label -> action.copy(conditions = remappedConditions)
            is MacroAction.GoTo -> action.copy(conditions = remappedConditions)
        }
    }
    
    /**
     * Recursively remaps template IDs in conditions.
     */
    private fun remapConditions(
        conditions: List<MacroCondition>,
        templateMapping: Map<String, String>
    ): List<MacroCondition> {
        return conditions.map { condition ->
            remapCondition(condition, templateMapping)
        }
    }
    
    /**
     * Remaps IDs in a single condition, handling nested logic operators.
     */
    private fun remapCondition(
        condition: MacroCondition,
        templateMapping: Map<String, String>
    ): MacroCondition {
        return when (condition) {
            is MacroCondition.TemplateVisible -> condition.copy(
                templateId = templateMapping[condition.templateId] ?: condition.templateId
            )
            
            is MacroCondition.LogicOr -> condition.copy(
                conditions = remapConditions(condition.conditions, templateMapping)
            )
            
            is MacroCondition.LogicAnd -> condition.copy(
                conditions = remapConditions(condition.conditions, templateMapping)
            )
            
            // Conditions without template IDs
            is MacroCondition.TextVisible -> condition
            is MacroCondition.ColorVisible -> condition
            is MacroCondition.CheckVariable -> condition
            is MacroCondition.CompareVariables -> condition
        }
    }
    
    companion object {
        /**
         * Singleton instance for convenience.
         */
        val instance = ActionTemplateRemapper()
    }
}
