package hieu9779.automate.feature.overlay.builder.screens.editaction.variable

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.CoordinateOperation
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editor for SetCoordinate action.
 * Allows building a COORDINATE from X and Y sources (fixed value or NUMBER variable).
 * Supports arithmetic operations on each coordinate.
 */
@Composable
fun SetCoordinateEditor(
    variableName: String,
    xValue: String,
    yValue: String,
    xVariable: String?,
    yVariable: String?,
    // X arithmetic
    xOperation: CoordinateOperation,
    xOffsetValue: String,
    xOffsetVariable: String?,
    useXOffsetVariable: Boolean,
    // Y arithmetic
    yOperation: CoordinateOperation,
    yOffsetValue: String,
    yOffsetVariable: String?,
    useYOffsetVariable: Boolean,
    variables: List<MacroVariable>,
    onVariableNameChange: (String) -> Unit,
    onXValueChange: (String) -> Unit,
    onYValueChange: (String) -> Unit,
    onXVariableChange: (String?) -> Unit,
    onYVariableChange: (String?) -> Unit,
    // X arithmetic callbacks
    onXOperationChange: (CoordinateOperation) -> Unit,
    onXOffsetValueChange: (String) -> Unit,
    onXOffsetVariableChange: (String?) -> Unit,
    onUseXOffsetVariableChange: (Boolean) -> Unit,
    // Y arithmetic callbacks
    onYOperationChange: (CoordinateOperation) -> Unit,
    onYOffsetValueChange: (String) -> Unit,
    onYOffsetVariableChange: (String?) -> Unit,
    onUseYOffsetVariableChange: (Boolean) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    val numberVariables = variables.filter { it.type == VariableType.NUMBER }
    
    val accentColor = Color(0xFF8B5CF6)
    
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Target COORDINATE variable
        VariableDropdown(
            selectedValue = variableName,
            variables = coordinateVariables,
            label = "Target Coordinate Variable",
            onValueChange = onVariableNameChange
        )
        
        if (coordinateVariables.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⚠️ No COORDINATE variables defined. Create one in Variables tab first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B),
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        
        // X Source with arithmetic
        CoordinateSourceInput(
            label = "X Value",
            fixedValue = xValue,
            variableValue = xVariable,
            operation = xOperation,
            offsetValue = xOffsetValue,
            offsetVariable = xOffsetVariable,
            useOffsetVariable = useXOffsetVariable,
            numberVariables = numberVariables,
            onFixedValueChange = { 
                onXValueChange(it)
                onXVariableChange(null)
            },
            onVariableChange = onXVariableChange,
            onOperationChange = onXOperationChange,
            onOffsetValueChange = onXOffsetValueChange,
            onOffsetVariableChange = onXOffsetVariableChange,
            onUseOffsetVariableChange = onUseXOffsetVariableChange,
            onFocusChange = onFocusChange,
            accentColor = accentColor
        )
        
        // Y Source with arithmetic
        CoordinateSourceInput(
            label = "Y Value",
            fixedValue = yValue,
            variableValue = yVariable,
            operation = yOperation,
            offsetValue = yOffsetValue,
            offsetVariable = yOffsetVariable,
            useOffsetVariable = useYOffsetVariable,
            numberVariables = numberVariables,
            onFixedValueChange = { 
                onYValueChange(it)
                onYVariableChange(null)
            },
            onVariableChange = onYVariableChange,
            onOperationChange = onYOperationChange,
            onOffsetValueChange = onYOffsetValueChange,
            onOffsetVariableChange = onYOffsetVariableChange,
            onUseOffsetVariableChange = onUseYOffsetVariableChange,
            onFocusChange = onFocusChange,
            accentColor = accentColor
        )
    }
}

/**
 * Input for a single coordinate component (X or Y).
 * Allows choosing between fixed value or variable, and optional arithmetic operation.
 */
@Composable
private fun CoordinateSourceInput(
    label: String,
    fixedValue: String,
    variableValue: String?,
    operation: CoordinateOperation,
    offsetValue: String,
    offsetVariable: String?,
    useOffsetVariable: Boolean,
    numberVariables: List<MacroVariable>,
    onFixedValueChange: (String) -> Unit,
    onVariableChange: (String?) -> Unit,
    onOperationChange: (CoordinateOperation) -> Unit,
    onOffsetValueChange: (String) -> Unit,
    onOffsetVariableChange: (String?) -> Unit,
    onUseOffsetVariableChange: (Boolean) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    accentColor: Color
) {
    var useVariable by remember(variableValue) { mutableStateOf(variableValue != null) }
    
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.7f)
        )
        
        Spacer(Modifier.height(4.dp))
        
        // Toggle: Fixed vs Variable for base value
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !useVariable,
                onClick = { 
                    useVariable = false
                    onVariableChange(null)
                },
                label = { Text("Fixed", style = MaterialTheme.typography.labelSmall) }
            )
            FilterChip(
                selected = useVariable,
                onClick = { 
                    useVariable = true
                },
                label = { Text("Variable", style = MaterialTheme.typography.labelSmall) },
                enabled = numberVariables.isNotEmpty()
            )
        }
        
        Spacer(Modifier.height(4.dp))
        
        // Base value input
        if (useVariable) {
            if (numberVariables.isEmpty()) {
                Text(
                    text = "No NUMBER variables available",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B)
                )
            } else {
                VariableDropdown(
                    selectedValue = variableValue ?: "",
                    variables = numberVariables,
                    label = "Source Variable",
                    onValueChange = { onVariableChange(it) }
                )
            }
        } else {
            GlassTextField(
                value = fixedValue,
                onValueChange = onFixedValueChange,
                label = "Value",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        
        Spacer(Modifier.height(8.dp))
        
        // Operation selection
        Text(
            text = "Operation",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.5f)
        )
        
        Spacer(Modifier.height(4.dp))
        
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CoordinateOperation.entries.forEach { op ->
                FilterChip(
                    selected = operation == op,
                    onClick = { onOperationChange(op) },
                    label = { 
                        Text(
                            text = when (op) {
                                CoordinateOperation.NONE -> "None"
                                CoordinateOperation.ADD -> "+"
                                CoordinateOperation.SUBTRACT -> "-"
                                CoordinateOperation.MULTIPLY -> "×"
                                CoordinateOperation.DIVIDE -> "÷"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }
        
        // Offset input (only when operation is not NONE)
        if (operation != CoordinateOperation.NONE) {
            Spacer(Modifier.height(8.dp))
            
            // Toggle: Fixed vs Variable for offset
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !useOffsetVariable,
                    onClick = { 
                        onUseOffsetVariableChange(false)
                        onOffsetVariableChange(null)
                    },
                    label = { Text("Fixed Offset", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = useOffsetVariable,
                    onClick = { 
                        onUseOffsetVariableChange(true)
                    },
                    label = { Text("Variable Offset", style = MaterialTheme.typography.labelSmall) },
                    enabled = numberVariables.isNotEmpty()
                )
            }
            
            Spacer(Modifier.height(4.dp))
            
            if (useOffsetVariable) {
                VariableDropdown(
                    selectedValue = offsetVariable ?: "",
                    variables = numberVariables,
                    label = "Offset Variable",
                    onValueChange = { onOffsetVariableChange(it) }
                )
            } else {
                GlassTextField(
                    value = offsetValue,
                    onValueChange = onOffsetValueChange,
                    label = "Offset Value",
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
            }
            
            // Preview formula
            val baseStr = if (useVariable) "[$variableValue]" else fixedValue
            val offsetStr = if (useOffsetVariable) "[$offsetVariable]" else offsetValue
            val opSymbol = when (operation) {
                CoordinateOperation.ADD -> "+"
                CoordinateOperation.SUBTRACT -> "-"
                CoordinateOperation.MULTIPLY -> "×"
                CoordinateOperation.DIVIDE -> "÷"
                CoordinateOperation.NONE -> ""
            }
            
            Spacer(Modifier.height(4.dp))
            
            Text(
                text = "= $baseStr $opSymbol $offsetStr",
                style = MaterialTheme.typography.bodySmall,
                color = accentColor.copy(alpha = 0.8f)
            )
        }
    }
}
