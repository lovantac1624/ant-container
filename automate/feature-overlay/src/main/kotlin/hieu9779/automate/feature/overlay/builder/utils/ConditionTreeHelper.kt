package hieu9779.automate.feature.overlay.builder.utils

import hieu9779.automate.core.domain.model.MacroCondition

object ConditionTreeHelper {
    fun updateCondition(
        rootConditions: List<MacroCondition>,
        path: List<Int>,
        transform: (MacroCondition) -> MacroCondition
    ): List<MacroCondition> {
        if (path.isEmpty()) return rootConditions
        
        val index = path.first()
        if (index !in rootConditions.indices) return rootConditions
        
        val current = rootConditions[index]
        
        if (path.size == 1) {
            return rootConditions.toMutableList().apply { set(index, transform(current)) }
        }
        
        val remainingPath = path.drop(1)
        
        val updatedCurrent = when (current) {
            is MacroCondition.LogicOr -> current.copy(conditions = updateCondition(current.conditions, remainingPath, transform))
            is MacroCondition.LogicAnd -> current.copy(conditions = updateCondition(current.conditions, remainingPath, transform))
            else -> current
        }
        
        return rootConditions.toMutableList().apply { set(index, updatedCurrent) }
    }

    fun updateCondition(
        rootConditions: List<MacroCondition>,
        path: List<Int>,
        newCondition: MacroCondition
    ): List<MacroCondition> {
        return updateCondition(rootConditions, path) { newCondition }
    }
    
    fun addCondition(
        rootConditions: List<MacroCondition>,
        path: List<Int>,
        newCondition: MacroCondition
    ): List<MacroCondition> {
        if (path.isEmpty()) {
            return rootConditions + newCondition
        }
        
        val index = path.first()
        val current = rootConditions[index]
        val remainingPath = path.drop(1)
        
        val updatedCurrent = when (current) {
            is MacroCondition.LogicOr -> current.copy(conditions = addCondition(current.conditions, remainingPath, newCondition))
            is MacroCondition.LogicAnd -> current.copy(conditions = addCondition(current.conditions, remainingPath, newCondition))
            else -> current
        }
        
        return rootConditions.toMutableList().apply { set(index, updatedCurrent) }
    }
    
    fun removeCondition(
        rootConditions: List<MacroCondition>,
        path: List<Int>
    ): List<MacroCondition> {
        if (path.isEmpty()) return rootConditions
        
        val index = path.first()
        if (path.size == 1) {
            return rootConditions.toMutableList().apply { removeAt(index) }
        }
        
        val current = rootConditions[index]
        val remainingPath = path.drop(1)
        
        val updatedCurrent = when (current) {
            is MacroCondition.LogicOr -> current.copy(conditions = removeCondition(current.conditions, remainingPath))
            is MacroCondition.LogicAnd -> current.copy(conditions = removeCondition(current.conditions, remainingPath))
            else -> current
        }
        
        return rootConditions.toMutableList().apply { set(index, updatedCurrent) }
    }
}
