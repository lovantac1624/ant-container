package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editor for TapCoordinate action - supports both fixed coordinates and coordinate variable.
 */
@Composable
fun TapCoordinateEditor(
    tapX: String,
    tapY: String,
    coordinateVariable: String?,
    variables: List<MacroVariable>,
    onTapXChange: (String) -> Unit,
    onTapYChange: (String) -> Unit,
    onCoordinateVariableChange: (String?) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val gradientColors = listOf(Color(0xFF10B981), Color(0xFF059669)) // Green for coordinates
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    
    // Determine mode based on whether coordinateVariable is set
    var useVariable by remember(coordinateVariable) { 
        mutableStateOf(coordinateVariable != null) 
    }
    
    Column {
        // Mode toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Fixed coordinates chip
            FilterChip(
                selected = !useVariable,
                onClick = { 
                    useVariable = false
                    onCoordinateVariableChange(null)
                },
                label = { Text("Fixed") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = gradientColors[0].copy(alpha = 0.2f),
                    selectedLabelColor = gradientColors[0]
                )
            )
            
            // Variable chip
            FilterChip(
                selected = useVariable,
                onClick = { 
                    useVariable = true
                    // Select first coordinate variable if available
                    if (coordinateVariables.isNotEmpty() && coordinateVariable == null) {
                        onCoordinateVariableChange(coordinateVariables.first().name)
                    }
                },
                label = { Text("From Variable") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFF8B5CF6).copy(alpha = 0.2f),
                    selectedLabelColor = Color(0xFF8B5CF6)
                )
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        if (useVariable) {
            // Variable mode
            if (coordinateVariables.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF59E0B).copy(alpha = 0.1f)
                ) {
                    Text(
                        text = "⚠️ No COORDINATE variables defined. Create one in Variables tab, then use Find Template action to populate it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFF59E0B),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                VariableDropdown(
                    selectedValue = coordinateVariable ?: "",
                    variables = coordinateVariables,
                    label = "Coordinate Variable",
                    onValueChange = { onCoordinateVariableChange(it) }
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                // Info text
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF3B82F6).copy(alpha = 0.1f)
                ) {
                    Text(
                        text = "ℹ️ Coordinate will be read from the variable at runtime. Use Find Template action first to populate this variable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF3B82F6),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            // Fixed coordinates mode (original UI)
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTextField(
                    value = tapX,
                    onValueChange = { if (it.all { c -> c.isDigit() }) onTapXChange(it) },
                    label = "X",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
                Spacer(Modifier.width(8.dp))
                GlassTextField(
                    value = tapY,
                    onValueChange = { if (it.all { c -> c.isDigit() }) onTapYChange(it) },
                    label = "Y",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
                Spacer(Modifier.width(8.dp))
                
                // Styled pick location button
                Surface(
                    onClick = { onPickLocation(PickTarget.TAP_COORDINATE) },
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier
                        .size(48.dp)
                        .border(
                            width = 1.5.dp,
                            brush = Brush.linearGradient(colors = gradientColors),
                            shape = CircleShape
                        )
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        gradientColors[0].copy(alpha = 0.15f),
                                        Color.Transparent
                                    )
                                ),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            Icons.Default.GpsFixed,
                            contentDescription = "Pick Location",
                            tint = gradientColors[0],
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Editor for TapText action - text to find with search region.
 * Supports variable interpolation with ${variableName} syntax.
 */
@Composable
fun TapTextEditor(
    text: String,
    isCaseSensitive: Boolean,
    ignoreDiacritics: Boolean,
    searchRegion: Region?,
    variables: List<MacroVariable>,
    onTextChange: (String) -> Unit,
    onCaseSensitiveChange: (Boolean) -> Unit,
    onIgnoreDiacriticsChange: (Boolean) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val accentColor = Color(0xFF3B82F6)
    val variableColor = Color(0xFF8B5CF6)
    var showVariableDropdown by remember { mutableStateOf(false) }
    
    // Filter variables that can be interpolated as text (STRING, NUMBER, BOOLEAN, DROPDOWN)
    val interpolatableVariables = variables.filter { 
        it.type != VariableType.COORDINATE 
    }
    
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
        
        SearchRegionPicker(
            currentRegion = searchRegion,
            template = null,
            showTemplateAreaOption = false,
            onRegionChange = onSearchRegionChange,
            onPickRegion = onPickRegion
        )
    }
}
