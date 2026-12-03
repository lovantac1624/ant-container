package hieu9779.automate.feature.overlay.builder.screens.editaction.variable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.ConditionalArgument
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton
import hieu9779.automate.feature.overlay.builder.components.GlassTextField

/**
 * Editor for RunMacro action.
 * Shows target macro info and argument inputs with conditional support.
 */
@Composable
fun RunMacroEditor(
    macroId: String,
    targetMacro: Macro?,
    arguments: Map<String, String>,
    conditionalArguments: Map<String, ConditionalArgument>,
    parentVariables: List<MacroVariable>,
    onArgumentChange: (String, String) -> Unit,
    onConditionalArgumentChange: (String, ConditionalArgument?) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Column {
        // Target macro header
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = itemBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    "Run Macro:",
                    style = MaterialTheme.typography.labelMedium,
                    color = subtitleColor
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = targetMacro?.name ?: macroId,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        if (targetMacro != null) {
            Text(
                "Arguments:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = subtitleColor
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            if (targetMacro.variables.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = itemBackground,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "No variables in target macro.",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                targetMacro.variables.forEach { variable ->
                    var argValue by remember(arguments, variable.name) {
                        mutableStateOf(arguments[variable.name] ?: "")
                    }
                    val conditionalArg = conditionalArguments[variable.name]
                    
                    ArgumentInput(
                        variable = variable,
                        currentValue = argValue,
                        conditionalArgument = conditionalArg,
                        parentVariables = parentVariables,
                        onValueChange = { newValue ->
                            argValue = newValue
                            onArgumentChange(variable.name, newValue)
                        },
                        onConditionalArgumentChange = { condArg ->
                            onConditionalArgumentChange(variable.name, condArg)
                        },
                        onFocusChange = onFocusChange
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
        }
    }
}

/**
 * Input component for macro arguments.
 * Supports manual input, variable reference, and conditional mapping.
 */
@Composable
fun ArgumentInput(
    variable: MacroVariable,
    currentValue: String,
    conditionalArgument: ConditionalArgument?,
    parentVariables: List<MacroVariable>,
    onValueChange: (String) -> Unit,
    onConditionalArgumentChange: (ConditionalArgument?) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    // Determine mode: conditional has highest priority
    val hasConditions = conditionalArgument != null && conditionalArgument.conditions.isNotEmpty()
    var showConditions by remember(hasConditions) { mutableStateOf(hasConditions) }
    var isVariableMode by remember(currentValue) {
        mutableStateOf(currentValue.startsWith("{") && currentValue.endsWith("}"))
    }
    
    val accentColor = Color(0xFF3B82F6)
    val conditionalColor = Color(0xFFF59E0B)
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = itemBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = variable.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = textColor,
                    modifier = Modifier.weight(1f)
                )
                
                // Conditional toggle button
                Surface(
                    onClick = { 
                        showConditions = !showConditions
                        if (!showConditions) {
                            // Clear conditions when hiding
                            onConditionalArgumentChange(null)
                        } else if (conditionalArgument == null) {
                            // Initialize empty conditional argument
                            onConditionalArgumentChange(ConditionalArgument())
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    color = if (showConditions) conditionalColor.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.08f)
                ) {
                    Text(
                        text = if (showConditions) "✓ Conditional" else "+ Condition",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (showConditions) conditionalColor else textColor.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                
                // Toggle between manual and variable mode (only when not in conditional mode)
                if (!showConditions) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        onClick = { isVariableMode = !isVariableMode },
                        shape = RoundedCornerShape(6.dp),
                        color = accentColor.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = if (isVariableMode) "Manual" else "Variable",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            
            Spacer(Modifier.height(8.dp))
            
            if (showConditions) {
                // Conditional mode
                ConditionalArgumentEditor(
                    targetVariableName = variable.name,
                    conditionalArgument = conditionalArgument ?: ConditionalArgument(),
                    parentVariables = parentVariables,
                    onConditionalArgumentChange = onConditionalArgumentChange,
                    onFocusChange = onFocusChange
                )
            } else if (isVariableMode) {
                VariableModeInput(
                    currentValue = currentValue,
                    parentVariables = parentVariables,
                    onValueChange = onValueChange
                )
            } else {
                ManualModeInput(
                    variable = variable,
                    currentValue = currentValue,
                    onValueChange = onValueChange,
                    onFocusChange = onFocusChange
                )
            }
        }
    }
}

/**
 * Variable selection dropdown for argument input.
 */
@Composable
private fun VariableModeInput(
    currentValue: String,
    parentVariables: List<MacroVariable>,
    onValueChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedVarName = if (currentValue.startsWith("{") && currentValue.endsWith("}")) {
        currentValue.substring(1, currentValue.length - 1)
    } else ""
    
    val menuBackground = Color(0xFF1A1A2E)
    val menuBorder = Brush.linearGradient(
        colors = listOf(
            Color(0xFF6366F1).copy(alpha = 0.4f),
            Color(0xFF8B5CF6).copy(alpha = 0.2f),
            Color(0xFF6366F1).copy(alpha = 0.4f)
        )
    )
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Box(modifier = Modifier.fillMaxWidth()) {
        GlassOutlineButton(
            text = if (selectedVarName.isNotEmpty()) selectedVarName else "Select Variable",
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
                modifier = Modifier
                    .border(1.dp, menuBorder, RoundedCornerShape(12.dp))
            ) {
                if (parentVariables.isEmpty()) {
                    DropdownMenuItem(
                        text = { 
                            Text(
                                text = "No variables available",
                                color = textColor.copy(alpha = 0.6f),
                                fontWeight = FontWeight.Medium
                            ) 
                        },
                        onClick = { expanded = false },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    parentVariables.forEach { parentVar ->
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    text = parentVar.name,
                                    color = textColor,
                                    fontWeight = FontWeight.Medium
                                ) 
                            },
                            onClick = {
                                onValueChange("{${parentVar.name}}")
                                expanded = false
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(
                                            Color(0xFF6366F1).copy(alpha = 0.15f),
                                            RoundedCornerShape(6.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = parentVar.type.name.first().toString(),
                                        color = Color(0xFF6366F1),
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            },
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Manual input based on variable type.
 */
@Composable
private fun ManualModeInput(
    variable: MacroVariable,
    currentValue: String,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    when (variable.type) {
        VariableType.BOOLEAN -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = currentValue.lowercase() == "true",
                    onClick = { onValueChange("true") },
                    colors = RadioButtonDefaults.colors(
                        selectedColor = Color(0xFF10B981)
                    )
                )
                Text("True", modifier = Modifier.clickable { onValueChange("true") })
                Spacer(Modifier.width(16.dp))
                RadioButton(
                    selected = currentValue.lowercase() != "true",
                    onClick = { onValueChange("false") },
                    colors = RadioButtonDefaults.colors(
                        selectedColor = Color(0xFFEF4444)
                    )
                )
                Text("False", modifier = Modifier.clickable { onValueChange("false") })
            }
        }
        VariableType.NUMBER -> {
            GlassTextField(
                value = currentValue,
                onValueChange = {
                    if (it.all { c -> c.isDigit() || c == '.' || c == '-' }) {
                        onValueChange(it)
                    }
                },
                label = "Number Value",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                placeholder = variable.initialValue,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        VariableType.STRING -> {
            GlassTextField(
                value = currentValue,
                onValueChange = onValueChange,
                label = "Text Value",
                placeholder = variable.initialValue,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        VariableType.DROPDOWN -> {
            var expanded by remember { mutableStateOf(false) }
            Box {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = true }
                            .padding(12.dp)
                    ) {
                        Text(
                            currentValue.ifEmpty { "Select value" },
                            color = if (currentValue.isEmpty()) Color.White.copy(alpha = 0.5f) else Color.White
                        )
                        Spacer(Modifier.weight(1f))
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f)
                        )
                    }
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    variable.options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onValueChange(option)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
        VariableType.COORDINATE -> {
            // COORDINATE variables are read-only, populated by FindTemplate
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.05f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (currentValue == "EMPTY" || currentValue.isEmpty()) 
                        "EMPTY (set by Find Template)" 
                    else 
                        "($currentValue)",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        VariableType.TABLE -> {
            // TABLE variables are not supported as RunMacro arguments
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.05f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "TABLE variables cannot be passed as arguments",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        VariableType.OBJECT -> {
            GlassTextField(
                value = currentValue,
                onValueChange = onValueChange,
                label = "JSON Value",
                placeholder = variable.initialValue.ifBlank { "{}" },
                singleLine = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
    }
}
