package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.model.MacroExecutionResult
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.repository.MacroRepository

/**
 * Use case for running a group's main macro with variable overrides.
 * 
 * When running an imported group, users can configure boolean variables
 * (called "flows") to customize execution. This use case:
 * 1. Loads the main macro from the group
 * 2. Validates the macro and variables
 * 3. Executes with the provided variable overrides
 * 
 * @see hieu9779.automate.core.domain.model.MacroGroup.mainMacroId
 */
class RunGroupUseCase(
    private val macroRepository: MacroRepository,
    private val macroEngine: MacroEngine
) {
    /**
     * Run a group's main macro with flow selections.
     * 
     * @param group The group to run
     * @param flowSelections Map of variable name to boolean value for flow selection
     * @return MacroExecutionResult or throws exception if group has no main macro
     */
    suspend operator fun invoke(
        group: MacroGroup,
        flowSelections: Map<String, Boolean> = emptyMap()
    ): MacroExecutionResult {
        val mainMacroId = group.mainMacroId
            ?: throw IllegalArgumentException("Group '${group.name}' has no main macro configured")
        
        val mainMacro = macroRepository.getMacroById(mainMacroId)
            ?: throw IllegalArgumentException("Main macro not found for group '${group.name}'")
        
        // Convert boolean flow selections to string map for execution
        val runtimeVariables = flowSelections.mapValues { (_, selected) ->
            if (selected) "true" else "false"
        }
        
        // Calculate effective extra post delay (only if enabled)
        val effectiveExtraPostDelay = if (group.extraPostDelayEnabled) group.extraPostDelay else 0L
        
        // Pass group's custom threshold, source screen dimensions, and extra post delay
        return macroEngine.executeMacro(
            macro = mainMacro, 
            runtimeVariables = runtimeVariables,
            groupThresholdOverride = group.customThreshold,
            sourceScreenWidth = group.sourceScreenWidth,
            sourceScreenHeight = group.sourceScreenHeight,
            extraPostDelay = effectiveExtraPostDelay
        )
    }
    
    /**
     * Get the flow options (boolean variables) for a group's main macro.
     * These are the variables users can toggle to enable/disable flows.
     * 
     * @param group The group to get flows for
     * @return List of boolean variables that can be configured
     */
    suspend fun getFlowOptions(group: MacroGroup): List<MacroVariable> {
        val mainMacroId = group.mainMacroId ?: return emptyList()
        val mainMacro = macroRepository.getMacroById(mainMacroId) ?: return emptyList()
        
        return mainMacro.variables.filter { it.type == VariableType.BOOLEAN }
    }
    
    /**
     * Check if a group has configurable flows.
     * 
     * @param group The group to check
     * @return true if the group has boolean variables to configure
     */
    suspend fun hasConfigurableFlows(group: MacroGroup): Boolean {
        return getFlowOptions(group).isNotEmpty()
    }
}
