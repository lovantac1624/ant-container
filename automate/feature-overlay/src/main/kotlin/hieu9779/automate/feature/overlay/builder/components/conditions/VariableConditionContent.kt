package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableOperator
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton

@Composable
fun VariableConditionContent(
    condition: MacroCondition.CheckVariable,
    variables: List<MacroVariable>,
    onUpdate: (MacroCondition.CheckVariable) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val accentColor = Color(0xFF8B5CF6)
    val gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))
    
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Variable Name
        var expanded by remember { mutableStateOf(false) }
        
        Text(
            "Variable",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        
        Box(modifier = Modifier.fillMaxWidth()) {
            GlassOutlineButton(
                text = condition.variableName.ifEmpty { "Select Variable" },
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (expanded) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.3f) }),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(4.dp)) {
                    if (variables.isEmpty()) {
                        Text(
                            "No variables defined",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        variables.forEach { variable ->
                            Surface(
                                onClick = {
                                    onUpdate(condition.copy(variableName = variable.name))
                                    expanded = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (condition.variableName == variable.name)
                                    accentColor.copy(alpha = 0.15f) else Color.Transparent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(accentColor.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.List,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = accentColor
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        variable.name,
                                        fontWeight = if (condition.variableName == variable.name)
                                            FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Determine variable type
        val selectedVariable = variables.find { it.name == condition.variableName }
        val isBoolean = selectedVariable?.type == VariableType.BOOLEAN
        val isCoordinate = selectedVariable?.type == VariableType.COORDINATE

        // Operator
        var operatorExpanded by remember { mutableStateOf(false) }
        
        Text(
            "Condition",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        
        Box(modifier = Modifier.fillMaxWidth()) {
            GlassOutlineButton(
                text = getFriendlyOperatorName(condition.operator),
                onClick = { operatorExpanded = !operatorExpanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (operatorExpanded) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.3f) }),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(4.dp)) {
                    VariableOperator.entries
                        .filter { op -> 
                            if (isBoolean || isCoordinate) {
                                op == VariableOperator.EQUALS || op == VariableOperator.NOT_EQUALS
                            } else {
                                true
                            }
                        }
                        .forEach { op ->
                            Surface(
                                onClick = {
                                    onUpdate(condition.copy(operator = op))
                                    operatorExpanded = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (condition.operator == op)
                                    accentColor.copy(alpha = 0.15f) else Color.Transparent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    getFriendlyOperatorName(op),
                                    modifier = Modifier.padding(12.dp),
                                    fontWeight = if (condition.operator == op)
                                        FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                }
            }
        }
        
        // Auto-correct operator if switching to boolean or coordinate
        LaunchedEffect(isBoolean, isCoordinate) {
            if ((isBoolean || isCoordinate) && condition.operator != VariableOperator.EQUALS && condition.operator != VariableOperator.NOT_EQUALS) {
                onUpdate(condition.copy(operator = VariableOperator.EQUALS))
            }
        }

        // Target Value
        Text(
            "Target Value",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        
        if (isBoolean) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    RadioButton(
                        selected = condition.targetValue.lowercase() == "true",
                        onClick = { onUpdate(condition.copy(targetValue = "true")) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF10B981))
                    )
                    Text("True", modifier = Modifier.clickable { onUpdate(condition.copy(targetValue = "true")) })
                    Spacer(Modifier.width(24.dp))
                    RadioButton(
                        selected = condition.targetValue.lowercase() != "true",
                        onClick = { onUpdate(condition.copy(targetValue = "false")) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xFFEF4444))
                    )
                    Text("False", modifier = Modifier.clickable { onUpdate(condition.copy(targetValue = "false")) })
                }
            }
        } else if (isCoordinate) {
            // Coordinate variables can only check EMPTY or NOT_EMPTY (i.e., found or not found)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    RadioButton(
                        selected = condition.targetValue.equals("EMPTY", ignoreCase = true),
                        onClick = { onUpdate(condition.copy(targetValue = "EMPTY")) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xFFEF4444))
                    )
                    Text(
                        "Not Found", 
                        modifier = Modifier.clickable { onUpdate(condition.copy(targetValue = "EMPTY")) },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.width(24.dp))
                    RadioButton(
                        selected = !condition.targetValue.equals("EMPTY", ignoreCase = true),
                        onClick = { onUpdate(condition.copy(targetValue = "NOT_EMPTY")) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF10B981))
                    )
                    Text(
                        "Found", 
                        modifier = Modifier.clickable { onUpdate(condition.copy(targetValue = "NOT_EMPTY")) },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            GlassTextField(
                value = condition.targetValue,
                onValueChange = { onUpdate(condition.copy(targetValue = it)) },
                label = "Value to compare",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }

        // Skip on Pass Checkbox
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = condition.skipOnPass,
                onCheckedChange = { isChecked ->
                    onUpdate(condition.copy(skipOnPass = isChecked))
                }
            )
            Text(
                text = "Skip action if condition passes",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

fun getFriendlyOperatorName(op: VariableOperator): String {
    return when (op) {
        VariableOperator.EQUALS -> "Is equal to (=)"
        VariableOperator.NOT_EQUALS -> "Is not equal to (≠)"
        VariableOperator.GREATER_THAN -> "Is greater than (>)"
        VariableOperator.LESS_THAN -> "Is less than (<)"
        VariableOperator.GREATER_THAN_OR_EQUALS -> "Is greater or equal (≥)"
        VariableOperator.LESS_THAN_OR_EQUALS -> "Is less or equal (≤)"
    }
}
