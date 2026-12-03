package hieu9779.automate.feature.overlay.builder.screens.editaction.variable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.ArgumentCondition
import hieu9779.automate.core.domain.model.ArgumentOperator
import hieu9779.automate.core.domain.model.ConditionalArgument
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.SwitchCase
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton
import hieu9779.automate.feature.overlay.builder.components.GlassTextField

/**
 * Editor for conditional argument mapping.
 * Shows a list of IF-THEN conditions with add/remove functionality.
 */
@Composable
fun ConditionalArgumentEditor(
    targetVariableName: String,
    conditionalArgument: ConditionalArgument,
    parentVariables: List<MacroVariable>,
    onConditionalArgumentChange: (ConditionalArgument) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = Color(0xFFF59E0B) // Amber for conditional
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    var isExpanded by remember { mutableStateOf(true) }
    
    // Clipboard for copy/paste conditions (within this editor only)
    var copiedCondition by remember { mutableStateOf<ArgumentCondition?>(null) }
    
    Column(modifier = modifier) {
        // Header with expand/collapse
        Surface(
            onClick = { isExpanded = !isExpanded },
            shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = if (isExpanded) 0.dp else 10.dp, bottomEnd = if (isExpanded) 0.dp else 10.dp),
            color = accentColor.copy(alpha = 0.15f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = "Conditions (${conditionalArgument.conditions.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = accentColor
                )
            }
        }
        
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Surface(
                shape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
                color = itemBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Conditions list
                    conditionalArgument.conditions.forEachIndexed { index, condition ->
                        ConditionRow(
                            index = index,
                            condition = condition,
                            parentVariables = parentVariables,
                            onConditionChange = { updatedCondition ->
                                val newConditions = conditionalArgument.conditions.toMutableList()
                                newConditions[index] = updatedCondition
                                onConditionalArgumentChange(conditionalArgument.copy(conditions = newConditions))
                            },
                            onRemove = {
                                val newConditions = conditionalArgument.conditions.toMutableList()
                                newConditions.removeAt(index)
                                onConditionalArgumentChange(conditionalArgument.copy(conditions = newConditions))
                            },
                            onCopy = {
                                copiedCondition = condition
                            },
                            onFocusChange = onFocusChange
                        )
                        
                        if (index < conditionalArgument.conditions.lastIndex) {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    
                    if (conditionalArgument.conditions.isEmpty()) {
                        Text(
                            text = "No conditions. Add a condition to enable conditional mapping.",
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    
                    Spacer(Modifier.height(12.dp))
                    
                    // Add/Paste condition buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        GlassOutlineButton(
                            text = "Add",
                            onClick = {
                                val newCondition = ArgumentCondition(
                                    sourceVariable = parentVariables.firstOrNull()?.name ?: "",
                                    operator = ArgumentOperator.EQUALS,
                                    compareValue = "",
                                    resultValue = ""
                                )
                                val newConditions = conditionalArgument.conditions + newCondition
                                onConditionalArgumentChange(conditionalArgument.copy(conditions = newConditions))
                            },
                            icon = Icons.Default.Add,
                            modifier = Modifier.weight(1f)
                        )
                        
                        // Paste button - only enabled if clipboard has content
                        GlassOutlineButton(
                            text = "Paste",
                            onClick = {
                                copiedCondition?.let { copied ->
                                    val newConditions = conditionalArgument.conditions + copied
                                    onConditionalArgumentChange(conditionalArgument.copy(conditions = newConditions))
                                }
                            },
                            icon = Icons.Default.ContentPaste,
                            enabled = copiedCondition != null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    
                    // Info text
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "ℹ️ First matching condition wins. If none match, uses default value.",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }
        }
    }
}

/**
 * Single condition row: IF [variable] [operator] [value] THEN [result]
 */
@Composable
private fun ConditionRow(
    index: Int,
    condition: ArgumentCondition,
    parentVariables: List<MacroVariable>,
    onConditionChange: (ArgumentCondition) -> Unit,
    onRemove: () -> Unit,
    onCopy: () -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val itemBackground = Color(0xFF1E1E36)
    val borderColor = Color(0xFF3B82F6).copy(alpha = 0.3f)
    val textColor = Color.White.copy(alpha = 0.9f)
    val labelColor = Color.White.copy(alpha = 0.5f)
    
    // Find selected variable's type for operator filtering
    val selectedVariable = parentVariables.find { it.name == condition.sourceVariable }
    val variableType = selectedVariable?.type ?: VariableType.STRING
    val availableOperators = ArgumentOperator.forType(variableType)
    
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = itemBackground,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Row header with IF label and delete button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color(0xFF3B82F6).copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "IF",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF3B82F6),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                
                Spacer(Modifier.weight(1f))
                
                // Copy button
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "Copy condition",
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(18.dp)
                    )
                }
                
                // Delete button
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove condition",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            
            Spacer(Modifier.height(8.dp))
            
            // Variable selector
            VariableDropdownSelector(
                label = "Variable",
                selectedValue = condition.sourceVariable,
                variables = parentVariables,
                onValueChange = { newVar ->
                    // Reset operator if type changes
                    val newType = parentVariables.find { it.name == newVar }?.type ?: VariableType.STRING
                    val newOperators = ArgumentOperator.forType(newType)
                    val newOperator = if (condition.operator in newOperators) condition.operator else newOperators.first()
                    onConditionChange(condition.copy(sourceVariable = newVar, operator = newOperator))
                }
            )
            
            Spacer(Modifier.height(8.dp))
            
            // Operator and compare value in same row
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Operator dropdown
                OperatorDropdown(
                    selectedOperator = condition.operator,
                    availableOperators = availableOperators,
                    onOperatorChange = { onConditionChange(condition.copy(operator = it)) },
                    modifier = Modifier.width(120.dp)
                )
                
                // Compare value
                GlassTextField(
                    value = condition.compareValue,
                    onValueChange = { onConditionChange(condition.copy(compareValue = it)) },
                    label = "Value",
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
            }
            
            Spacer(Modifier.height(12.dp))
            
            // THEN result - only show when NOT using switch mode
            val hasSwitchEnabled = condition.switchVariable != null
            
            if (!hasSwitchEnabled) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = "THEN",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    
                    Text(
                        text = "use:",
                        style = MaterialTheme.typography.bodySmall,
                        color = labelColor
                    )
                }
                
                Spacer(Modifier.height(8.dp))
                
                // Result value input with variable toggle
                ResultValueInput(
                    currentValue = condition.resultValue,
                    parentVariables = parentVariables,
                    onValueChange = { onConditionChange(condition.copy(resultValue = it)) },
                    onFocusChange = onFocusChange
                )
            }
            
            Spacer(Modifier.height(12.dp))
            
            // Switch-case section (nested)
            SwitchCaseSection(
                condition = condition,
                parentVariables = parentVariables,
                onConditionChange = onConditionChange,
                onFocusChange = onFocusChange
            )
        }
    }
}

/**
 * Switch-case section for nested condition mapping.
 * Allows: IF X == "a" THEN SWITCH Y: CASE "1" -> val1, CASE "2" -> val2, DEFAULT -> val3
 */
@Composable
private fun SwitchCaseSection(
    condition: ArgumentCondition,
    parentVariables: List<MacroVariable>,
    onConditionChange: (ArgumentCondition) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val switchColor = Color(0xFFEC4899) // Pink for switch
    val caseColor = Color(0xFF06B6D4)   // Cyan for cases
    val defaultColor = Color(0xFFF97316) // Orange for default
    val itemBackground = Color(0xFF1E1E36)
    val textColor = Color.White.copy(alpha = 0.9f)
    val labelColor = Color.White.copy(alpha = 0.5f)
    
    val hasSwitchEnabled = condition.switchVariable != null
    
    Column {
        // Toggle switch mode
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = hasSwitchEnabled,
                onClick = {
                    if (hasSwitchEnabled) {
                        // Disable switch mode
                        onConditionChange(condition.copy(
                            switchVariable = null,
                            switchCases = emptyList(),
                            switchDefault = null
                        ))
                    } else {
                        // Enable switch mode with first variable
                        val firstVar = parentVariables.firstOrNull()?.name ?: ""
                        onConditionChange(condition.copy(
                            switchVariable = firstVar,
                            switchCases = emptyList(),
                            switchDefault = null
                        ))
                    }
                },
                label = { Text("+ Switch") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = switchColor.copy(alpha = 0.2f),
                    selectedLabelColor = switchColor,
                    labelColor = labelColor
                )
            )
            
            if (hasSwitchEnabled) {
                Text(
                    text = "on another variable",
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor
                )
            }
        }
        
        // Switch content when enabled
        AnimatedVisibility(
            visible = hasSwitchEnabled,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = switchColor.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .border(1.dp, switchColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // SWITCH label and variable selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = switchColor.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "SWITCH",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = switchColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        
                        Text("on:", style = MaterialTheme.typography.bodySmall, color = labelColor)
                    }
                    
                    Spacer(Modifier.height(8.dp))
                    
                    // Switch variable selector
                    VariableDropdownSelector(
                        label = "Switch Variable",
                        selectedValue = condition.switchVariable ?: "",
                        variables = parentVariables,
                        onValueChange = { onConditionChange(condition.copy(switchVariable = it)) }
                    )
                    
                    Spacer(Modifier.height(12.dp))
                    
                    // Cases list
                    condition.switchCases.forEachIndexed { index, case ->
                        SwitchCaseRow(
                            index = index,
                            case = case,
                            parentVariables = parentVariables,
                            onCaseChange = { updatedCase ->
                                val newCases = condition.switchCases.toMutableList()
                                newCases[index] = updatedCase
                                onConditionChange(condition.copy(switchCases = newCases))
                            },
                            onRemove = {
                                val newCases = condition.switchCases.toMutableList()
                                newCases.removeAt(index)
                                onConditionChange(condition.copy(switchCases = newCases))
                            },
                            onFocusChange = onFocusChange
                        )
                        
                        if (index < condition.switchCases.lastIndex) {
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    
                    // Add case button
                    Spacer(Modifier.height(8.dp))
                    GlassOutlineButton(
                        text = "Add Case",
                        onClick = {
                            val newCase = SwitchCase(caseValue = "", resultValue = "")
                            onConditionChange(condition.copy(switchCases = condition.switchCases + newCase))
                        },
                        icon = Icons.Default.Add,
                        modifier = Modifier.fillMaxWidth()
                    )
                    
                    Spacer(Modifier.height(12.dp))
                    
                    // Default value
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = defaultColor.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "DEFAULT",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = defaultColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        
                        Text("(if no case matches):", style = MaterialTheme.typography.bodySmall, color = labelColor)
                    }
                    
                    Spacer(Modifier.height(8.dp))
                    
                    ResultValueInput(
                        currentValue = condition.switchDefault ?: condition.resultValue,
                        parentVariables = parentVariables,
                        onValueChange = { onConditionChange(condition.copy(switchDefault = it)) },
                        onFocusChange = onFocusChange
                    )
                    
                    // Info text
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "ℹ️ Cases are checked in order. If no case matches, DEFAULT is used.",
                        style = MaterialTheme.typography.bodySmall,
                        color = labelColor
                    )
                }
            }
        }
    }
}

/**
 * Single case row in a switch statement: CASE [value] -> [result]
 */
@Composable
private fun SwitchCaseRow(
    index: Int,
    case: SwitchCase,
    parentVariables: List<MacroVariable>,
    onCaseChange: (SwitchCase) -> Unit,
    onRemove: () -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val caseColor = Color(0xFF06B6D4) // Cyan
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val labelColor = Color.White.copy(alpha = 0.5f)
    
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = itemBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            // CASE header with delete
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = caseColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "CASE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = caseColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                
                Spacer(Modifier.weight(1f))
                
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove case",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            
            Spacer(Modifier.height(6.dp))
            
            // Case value input
            GlassTextField(
                value = case.caseValue,
                onValueChange = { onCaseChange(case.copy(caseValue = it)) },
                label = "When value equals",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            
            Spacer(Modifier.height(8.dp))
            
            // Arrow
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "→",
                    style = MaterialTheme.typography.titleMedium,
                    color = caseColor
                )
                Text(
                    text = "use:",
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor
                )
            }
            
            Spacer(Modifier.height(4.dp))
            
            // Result value with variable toggle
            CaseResultInput(
                currentValue = case.resultValue,
                parentVariables = parentVariables,
                onValueChange = { onCaseChange(case.copy(resultValue = it)) },
                onFocusChange = onFocusChange
            )
        }
    }
}

/**
 * Compact result value input for switch cases with Manual/Variable toggle.
 */
@Composable
private fun CaseResultInput(
    currentValue: String,
    parentVariables: List<MacroVariable>,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    var isVariableMode by remember(currentValue) {
        mutableStateOf(currentValue.startsWith("{") && currentValue.endsWith("}"))
    }
    
    val accentColor = Color(0xFF8B5CF6)
    
    Column {
        // Compact mode toggle
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !isVariableMode,
                onClick = { 
                    isVariableMode = false
                    if (currentValue.startsWith("{") && currentValue.endsWith("}")) {
                        onValueChange("")
                    }
                },
                label = { Text("Manual", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.height(28.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor
                )
            )
            
            FilterChip(
                selected = isVariableMode,
                onClick = { 
                    isVariableMode = true
                    if (!currentValue.startsWith("{")) {
                        val firstVar = parentVariables.firstOrNull()?.name ?: ""
                        if (firstVar.isNotEmpty()) {
                            onValueChange("{$firstVar}")
                        }
                    }
                },
                label = { Text("Variable", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.height(28.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor
                )
            )
        }
        
        Spacer(Modifier.height(6.dp))
        
        if (isVariableMode) {
            // Variable selector
            val selectedVarName = if (currentValue.startsWith("{") && currentValue.endsWith("}")) {
                currentValue.substring(1, currentValue.length - 1)
            } else ""
            
            VariableDropdownSelector(
                label = "Result Variable",
                selectedValue = selectedVarName,
                variables = parentVariables,
                onValueChange = { onValueChange("{$it}") }
            )
        } else {
            // Manual text input
            GlassTextField(
                value = currentValue,
                onValueChange = onValueChange,
                label = "Result Value",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
    }
}

/**
 * Dropdown selector for parent variables.
 */
@Composable
private fun VariableDropdownSelector(
    label: String,
    selectedValue: String,
    variables: List<MacroVariable>,
    onValueChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val menuBackground = Color(0xFF1A1A2E)
    val menuBorder = Brush.linearGradient(
        colors = listOf(
            Color(0xFF6366F1).copy(alpha = 0.4f),
            Color(0xFF8B5CF6).copy(alpha = 0.2f),
            Color(0xFF6366F1).copy(alpha = 0.4f)
        )
    )
    val textColor = Color.White.copy(alpha = 0.9f)
    val labelColor = Color.White.copy(alpha = 0.5f)
    
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor
        )
        Spacer(Modifier.height(4.dp))
        Box {
            GlassOutlineButton(
                text = selectedValue.ifEmpty { "Select variable" },
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            )
            
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    surface = menuBackground,
                    surfaceContainer = menuBackground
                )
            ) {
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.border(1.dp, menuBorder, RoundedCornerShape(12.dp))
                ) {
                    if (variables.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("No variables available", color = textColor.copy(alpha = 0.6f)) },
                            onClick = { expanded = false },
                            enabled = false
                        )
                    } else {
                        variables.forEach { variable ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(variable.name, color = textColor, fontWeight = FontWeight.Medium)
                                        Text(
                                            "(${variable.type.name})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textColor.copy(alpha = 0.5f)
                                        )
                                    }
                                },
                                onClick = {
                                    onValueChange(variable.name)
                                    expanded = false
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .background(Color(0xFF6366F1).copy(alpha = 0.15f), RoundedCornerShape(4.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            variable.type.name.first().toString(),
                                            color = Color(0xFF6366F1),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dropdown for selecting argument operator.
 */
@Composable
private fun OperatorDropdown(
    selectedOperator: ArgumentOperator,
    availableOperators: List<ArgumentOperator>,
    onOperatorChange: (ArgumentOperator) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val menuBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val labelColor = Color.White.copy(alpha = 0.5f)
    
    Column(modifier = modifier) {
        Text(
            text = "Operator",
            style = MaterialTheme.typography.labelSmall,
            color = labelColor
        )
        Spacer(Modifier.height(4.dp))
        Box {
            GlassOutlineButton(
                text = ArgumentOperator.displayName(selectedOperator),
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            )
            
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    surface = menuBackground,
                    surfaceContainer = menuBackground
                )
            ) {
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    availableOperators.forEach { op ->
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    ArgumentOperator.displayName(op),
                                    color = textColor,
                                    fontWeight = if (op == selectedOperator) FontWeight.Bold else FontWeight.Normal
                                ) 
                            },
                            onClick = {
                                onOperatorChange(op)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Result value input with toggle between manual and variable mode.
 */
@Composable
private fun ResultValueInput(
    currentValue: String,
    parentVariables: List<MacroVariable>,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    var isVariableMode by remember(currentValue) {
        mutableStateOf(currentValue.startsWith("{") && currentValue.endsWith("}"))
    }
    
    val accentColor = Color(0xFF8B5CF6)
    
    Column {
        // Mode toggle
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !isVariableMode,
                onClick = { 
                    isVariableMode = false
                    if (currentValue.startsWith("{") && currentValue.endsWith("}")) {
                        onValueChange("") // Clear if switching from variable mode
                    }
                },
                label = { Text("Manual") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor
                )
            )
            
            FilterChip(
                selected = isVariableMode,
                onClick = { 
                    isVariableMode = true
                    if (!currentValue.startsWith("{")) {
                        val firstVar = parentVariables.firstOrNull()?.name ?: ""
                        if (firstVar.isNotEmpty()) {
                            onValueChange("{$firstVar}")
                        }
                    }
                },
                label = { Text("Variable") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor
                )
            )
        }
        
        Spacer(Modifier.height(8.dp))
        
        if (isVariableMode) {
            // Variable selector
            val selectedVarName = if (currentValue.startsWith("{") && currentValue.endsWith("}")) {
                currentValue.substring(1, currentValue.length - 1)
            } else ""
            
            VariableDropdownSelector(
                label = "Result Variable",
                selectedValue = selectedVarName,
                variables = parentVariables,
                onValueChange = { onValueChange("{$it}") }
            )
        } else {
            // Manual text input
            GlassTextField(
                value = currentValue,
                onValueChange = onValueChange,
                label = "Result Value",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
    }
}
