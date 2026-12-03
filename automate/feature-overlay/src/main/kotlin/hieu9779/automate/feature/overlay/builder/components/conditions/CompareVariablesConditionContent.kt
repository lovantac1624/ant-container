package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableOperator
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton

/**
 * UI component for editing CompareVariables condition.
 * Allows comparing two variables of the same type.
 */
@Composable
fun CompareVariablesConditionContent(
    condition: MacroCondition.CompareVariables,
    variables: List<MacroVariable>,
    onUpdate: (MacroCondition.CompareVariables) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val accentColor = Color(0xFF06B6D4) // Cyan for Compare Variables
    val gradientColors = listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6))
    
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Left Variable
        var leftExpanded by remember { mutableStateOf(false) }
        
        Text(
            "Left Variable",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        
        Box(modifier = Modifier.fillMaxWidth()) {
            GlassOutlineButton(
                text = condition.leftVariable.ifEmpty { "Select Variable" },
                onClick = { leftExpanded = !leftExpanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (leftExpanded) {
            VariableDropdown(
                variables = variables,
                selectedName = condition.leftVariable,
                excludeName = null, // Don't exclude anything for left
                accentColor = accentColor,
                gradientColors = gradientColors,
                onSelect = { name ->
                    // When changing left variable, reset right if types don't match
                    val newLeftType = variables.find { it.name == name }?.type
                    val currentRightType = variables.find { it.name == condition.rightVariable }?.type
                    
                    val newRight = if (newLeftType != currentRightType) "" else condition.rightVariable
                    onUpdate(condition.copy(leftVariable = name, rightVariable = newRight))
                    leftExpanded = false
                }
            )
        }

        // Determine left variable type for operator filtering
        val leftVariable = variables.find { it.name == condition.leftVariable }
        val leftType = leftVariable?.type
        val isBooleanOrCoordinate = leftType == VariableType.BOOLEAN || leftType == VariableType.COORDINATE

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
                            if (isBooleanOrCoordinate) {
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
        
        // Auto-correct operator if switching to boolean or coordinate type
        LaunchedEffect(isBooleanOrCoordinate) {
            if (isBooleanOrCoordinate && condition.operator != VariableOperator.EQUALS && condition.operator != VariableOperator.NOT_EQUALS) {
                onUpdate(condition.copy(operator = VariableOperator.EQUALS))
            }
        }

        // Right Variable
        var rightExpanded by remember { mutableStateOf(false) }
        
        Text(
            "Right Variable",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        
        // Filter right variables: same type as left, exclude left variable itself
        val compatibleVariables = variables.filter { 
            it.type == leftType && it.name != condition.leftVariable 
        }
        
        Box(modifier = Modifier.fillMaxWidth()) {
            GlassOutlineButton(
                text = condition.rightVariable.ifEmpty { "Select Variable" },
                onClick = { rightExpanded = !rightExpanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (rightExpanded) {
            if (leftType == null) {
                // No left variable selected yet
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
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Select left variable first",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFF59E0B)
                        )
                    }
                }
            } else if (compatibleVariables.isEmpty()) {
                // No compatible variables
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
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "No other ${leftType.name.lowercase()} variables available",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFF59E0B)
                        )
                    }
                }
            } else {
                VariableDropdown(
                    variables = compatibleVariables,
                    selectedName = condition.rightVariable,
                    excludeName = condition.leftVariable,
                    accentColor = accentColor,
                    gradientColors = gradientColors,
                    onSelect = { name ->
                        onUpdate(condition.copy(rightVariable = name))
                        rightExpanded = false
                    }
                )
            }
        }
        
        // Show type info badge when both variables selected
        if (leftType != null && condition.rightVariable.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accentColor.copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Type: ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = accentColor.copy(alpha = 0.2f)
                    ) {
                        Text(
                            leftType.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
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

@Composable
private fun VariableDropdown(
    variables: List<MacroVariable>,
    selectedName: String,
    excludeName: String?,
    accentColor: Color,
    gradientColors: List<Color>,
    onSelect: (String) -> Unit
) {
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
            val filteredVariables = if (excludeName != null) {
                variables.filter { it.name != excludeName }
            } else {
                variables
            }
            
            if (filteredVariables.isEmpty()) {
                Text(
                    "No variables available",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                filteredVariables.forEach { variable ->
                    Surface(
                        onClick = { onSelect(variable.name) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selectedName == variable.name)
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
                            Column {
                                Text(
                                    variable.name,
                                    fontWeight = if (selectedName == variable.name)
                                        FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    variable.type.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
