package hieu9779.automate.feature.overlay.builder.screens.editaction.variable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.VariableOperation
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editor for SetVariable action.
 * Supports different operations based on variable type (SET, ADD, SUBTRACT, MULTIPLY, DIVIDE, EXTRACT_X, EXTRACT_Y).
 */
@Composable
fun SetVariableEditor(
    variableName: String,
    operation: VariableOperation,
    value: String,
    sourceVariable: String?,
    useVariableValue: Boolean,
    variables: List<MacroVariable>,
    onVariableNameChange: (String) -> Unit,
    onOperationChange: (VariableOperation) -> Unit,
    onValueChange: (String) -> Unit,
    onSourceVariableChange: (String?) -> Unit,
    onUseVariableValueChange: (Boolean) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val selectedVariable = variables.find { it.name == variableName }
    val isNumber = selectedVariable?.type == VariableType.NUMBER
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    val numberVariables = variables.filter { it.type == VariableType.NUMBER && it.name != variableName }
    val hasCoordinateVariables = coordinateVariables.isNotEmpty()
    
    // Available operations based on variable type
    val availableOperations = when {
        isNumber && hasCoordinateVariables -> listOf(
            VariableOperation.SET, 
            VariableOperation.ADD, 
            VariableOperation.SUBTRACT,
            VariableOperation.MULTIPLY,
            VariableOperation.DIVIDE,
            VariableOperation.EXTRACT_X,
            VariableOperation.EXTRACT_Y
        )
        isNumber -> listOf(
            VariableOperation.SET, 
            VariableOperation.ADD, 
            VariableOperation.SUBTRACT,
            VariableOperation.MULTIPLY,
            VariableOperation.DIVIDE
        )
        else -> listOf(VariableOperation.SET)
    }
    
    Column {
        VariableDropdown(
            selectedValue = variableName,
            variables = variables,
            label = "Variable",
            onValueChange = onVariableNameChange
        )
        
        Spacer(Modifier.height(8.dp))
        
        // Operation chips
        Text("Operation", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            availableOperations.forEach { op ->
                FilterChip(
                    selected = operation == op,
                    onClick = { 
                        onOperationChange(op)
                        // Clear source variable if not extract operation
                        if (op != VariableOperation.EXTRACT_X && op != VariableOperation.EXTRACT_Y) {
                            onSourceVariableChange(null)
                        }
                    },
                    label = {
                        Text(
                            when (op) {
                                VariableOperation.SET -> "Set"
                                VariableOperation.ADD -> "+"
                                VariableOperation.SUBTRACT -> "-"
                                VariableOperation.MULTIPLY -> "×"
                                VariableOperation.DIVIDE -> "÷"
                                VariableOperation.EXTRACT_X -> "X←"
                                VariableOperation.EXTRACT_Y -> "Y←"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }
        
        // Reset operation only if selected variable's TYPE changed and current operation is not available
        val selectedVariableType = selectedVariable?.type
        LaunchedEffect(selectedVariableType) {
            if (selectedVariable != null && 
                !availableOperations.contains(operation)
            ) {
                onOperationChange(VariableOperation.SET)
            }
        }
        
        Spacer(Modifier.height(8.dp))
        
        // Show different input based on operation
        when (operation) {
            VariableOperation.EXTRACT_X, VariableOperation.EXTRACT_Y -> {
                // Show source COORDINATE variable dropdown
                Text(
                    text = if (operation == VariableOperation.EXTRACT_X) 
                        "Extract X from:" else "Extract Y from:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(4.dp))
                VariableDropdown(
                    selectedValue = sourceVariable ?: "",
                    variables = coordinateVariables,
                    label = "Source Coordinate",
                    onValueChange = { onSourceVariableChange(it) }
                )
            }
            VariableOperation.ADD, VariableOperation.SUBTRACT, 
            VariableOperation.MULTIPLY, VariableOperation.DIVIDE -> {
                // Arithmetic operations - can use fixed value OR variable
                val opLabel = when (operation) {
                    VariableOperation.ADD -> "Add"
                    VariableOperation.SUBTRACT -> "Subtract"
                    VariableOperation.MULTIPLY -> "Multiply by"
                    VariableOperation.DIVIDE -> "Divide by"
                    else -> "Value"
                }
                
                Text(
                    text = opLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(4.dp))
                
                // Fixed/Variable toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !useVariableValue,
                        onClick = { 
                            onUseVariableValueChange(false)
                            onSourceVariableChange(null)
                        },
                        label = { Text("Fixed", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = useVariableValue,
                        onClick = { onUseVariableValueChange(true) },
                        label = { Text("Variable", style = MaterialTheme.typography.labelSmall) },
                        enabled = numberVariables.isNotEmpty()
                    )
                }
                
                Spacer(Modifier.height(4.dp))
                
                if (useVariableValue) {
                    if (numberVariables.isEmpty()) {
                        Text(
                            text = "No other NUMBER variables available",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFF59E0B)
                        )
                    } else {
                        VariableDropdown(
                            selectedValue = sourceVariable ?: "",
                            variables = numberVariables,
                            label = "Source Variable",
                            onValueChange = { onSourceVariableChange(it) }
                        )
                    }
                } else {
                    GlassTextField(
                        value = value,
                        onValueChange = { newValue ->
                            // Filter to only allow numbers and decimal point
                            val filtered = newValue.filter { it.isDigit() || it == '.' || it == '-' }
                            onValueChange(filtered)
                        },
                        label = "Value",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onFocusChange(it.isFocused) }
                    )
                }
            }
            else -> {
                // SET operation - value input based on type
                if (selectedVariable?.type == VariableType.BOOLEAN) {
                    BooleanValueInput(
                        value = value,
                        onValueChange = onValueChange
                    )
                } else {
                    GlassTextField(
                        value = value,
                        onValueChange = onValueChange,
                        label = "Value",
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onFocusChange(it.isFocused) }
                    )
                }
            }
        }
    }
}

/**
 * Boolean value input with radio buttons.
 */
@Composable
private fun BooleanValueInput(
    value: String,
    onValueChange: (String) -> Unit
) {
    Text(
        "Value",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color.White.copy(alpha = 0.6f)
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF252540),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(8.dp)
        ) {
            RadioButton(
                selected = value.lowercase() == "true",
                onClick = { onValueChange("true") },
                colors = RadioButtonDefaults.colors(
                    selectedColor = Color(0xFF10B981)
                )
            )
            Text(
                "True", 
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.clickable { onValueChange("true") }
            )
            Spacer(Modifier.width(24.dp))
            RadioButton(
                selected = value.lowercase() != "true",
                onClick = { onValueChange("false") },
                colors = RadioButtonDefaults.colors(
                    selectedColor = Color(0xFFEF4444)
                )
            )
            Text(
                "False", 
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.clickable { onValueChange("false") }
            )
        }
    }
}

/**
 * Editor for ReadText action (OCR).
 * Allows selecting target variable and search region.
 */
@Composable
fun ReadTextEditor(
    variableName: String,
    searchRegion: Region?,
    variables: List<MacroVariable>,
    onVariableNameChange: (String) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column {
        VariableDropdown(
            selectedValue = variableName,
            variables = variables,
            label = "Target Variable",
            onValueChange = onVariableNameChange
        )
        
        Spacer(modifier = Modifier.height(8.dp))
        
        GlassTextField(
            value = variableName,
            onValueChange = onVariableNameChange,
            label = "Variable Name",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(modifier = Modifier.height(12.dp))
        
        SearchRegionPicker(
            currentRegion = searchRegion,
            template = null,
            showTemplateAreaOption = false,
            onRegionChange = onSearchRegionChange,
            onPickRegion = onPickRegion
        )
    }
}

/**
 * Editor for PasteVariable action.
 * Lets the user pick which variable's value gets pasted into the currently
 * focused field. Only scalar-valued variable types make sense as pasted
 * text, so the dropdown is filtered accordingly.
 */
@Composable
fun PasteVariableEditor(
    variableName: String,
    variables: List<MacroVariable>,
    onVariableNameChange: (String) -> Unit
) {
    val scalarVariables = variables.filter {
        it.type == VariableType.STRING ||
            it.type == VariableType.NUMBER ||
            it.type == VariableType.BOOLEAN ||
            it.type == VariableType.DROPDOWN
    }

    Column {
        VariableDropdown(
            selectedValue = variableName,
            variables = scalarVariables,
            label = "Variable to Paste",
            emptyMessage = "No text/number/boolean/dropdown variables defined",
            onValueChange = onVariableNameChange
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Pastes this variable's value into the currently focused field. " +
                "Add a Tap action before this one to focus the target field first.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
