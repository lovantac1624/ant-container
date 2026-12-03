package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editor for FindTextToCoordinate action.
 * Similar to TapTextEditor but with variable selector for storing the coordinate result.
 * Supports variable interpolation in text with ${variableName} syntax.
 */
@Composable
fun FindTextToCoordEditor(
    text: String,
    variableName: String,
    isCaseSensitive: Boolean,
    ignoreDiacritics: Boolean,
    timeout: Long,
    searchRegion: Region?,
    variables: List<MacroVariable>,
    onTextChange: (String) -> Unit,
    onVariableNameChange: (String) -> Unit,
    onCaseSensitiveChange: (Boolean) -> Unit,
    onIgnoreDiacriticsChange: (Boolean) -> Unit,
    onTimeoutChange: (Long) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val accentColor = Color(0xFF06B6D4)  // Cyan color for this action type
    val variableColor = Color(0xFF8B5CF6)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    var showVariableDropdown by remember { mutableStateOf(false) }
    
    // Filter variables that can be interpolated as text (STRING, NUMBER, BOOLEAN, DROPDOWN)
    val interpolatableVariables = variables.filter { 
        it.type != VariableType.COORDINATE 
    }
    
    // Filter to only COORDINATE type variables for result storage
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    
    Column {
        // Text field with Insert Variable button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassTextField(
                value = text,
                onValueChange = onTextChange,
                label = "Text to find",
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            
            // Insert Variable button
            Box {
                Surface(
                    onClick = { showVariableDropdown = true },
                    shape = RoundedCornerShape(8.dp),
                    color = variableColor.copy(alpha = 0.15f),
                    modifier = Modifier
                        .height(56.dp)
                        .border(
                            width = 1.dp,
                            color = variableColor.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(8.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "\${x}",
                            color = variableColor,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                
                DropdownMenu(
                    expanded = showVariableDropdown,
                    onDismissRequest = { showVariableDropdown = false }
                ) {
                    if (interpolatableVariables.isEmpty()) {
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    "No variables available",
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                ) 
                            },
                            onClick = { showVariableDropdown = false },
                            enabled = false
                        )
                    } else {
                        interpolatableVariables.forEach { variable ->
                            DropdownMenuItem(
                                text = { 
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = variable.name,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "(${variable.type.name})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                        )
                                    }
                                },
                                onClick = {
                                    // Insert variable placeholder at end of text
                                    val newText = "$text\${${variable.name}}"
                                    onTextChange(newText)
                                    showVariableDropdown = false
                                }
                            )
                        }
                    }
                }
            }
        }
        
        // Helper text if text contains variables
        if (text.contains("\${")) {
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = variableColor.copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "ℹ️ Variables will be resolved at runtime",
                    style = MaterialTheme.typography.bodySmall,
                    color = variableColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        
        Spacer(Modifier.height(12.dp))
        
        // Styled checkboxes
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = isCaseSensitive,
                        onCheckedChange = onCaseSensitiveChange,
                        colors = CheckboxDefaults.colors(
                            checkedColor = accentColor,
                            checkmarkColor = Color.White
                        )
                    )
                    Text(
                        "Case Sensitive",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = ignoreDiacritics,
                        onCheckedChange = onIgnoreDiacriticsChange,
                        colors = CheckboxDefaults.colors(
                            checkedColor = accentColor,
                            checkmarkColor = Color.White
                        )
                    )
                    Text(
                        "Ignore Accents (Vietnamese)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // Variable selector (COORDINATE type only)
        Text(
            text = "Store Result In",
            style = MaterialTheme.typography.labelMedium,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        if (coordinateVariables.isEmpty()) {
            // No coordinate variables - show warning
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f)
            ) {
                Text(
                    text = "⚠️ No COORDINATE variables defined. Create one in Variables tab first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B),
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            VariableDropdown(
                selectedValue = variableName,
                variables = coordinateVariables,
                label = "Target Variable",
                onValueChange = onVariableNameChange
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // Timeout setting
        Text(
            text = "Search Timeout",
            style = MaterialTheme.typography.labelMedium,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        GlassTextField(
            value = timeout.toString(),
            onValueChange = { value ->
                value.toLongOrNull()?.let { onTimeoutChange(it) }
            },
            label = "Timeout (ms)",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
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
