package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable

/**
 * Reusable dropdown for selecting a variable from a list.
 * 
 * @param selectedValue Currently selected variable name
 * @param variables List of available variables
 * @param label Label text for the dropdown
 * @param emptyMessage Message to show when no variables are available
 * @param onValueChange Callback when a variable is selected
 */
@Composable
fun VariableDropdown(
    selectedValue: String,
    variables: List<MacroVariable>,
    label: String = "Variable",
    emptyMessage: String = "No variables defined",
    onValueChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val accentColor = Color(0xFF8B5CF6)
    val gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))
    
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        )
        Spacer(modifier = Modifier.height(6.dp))
        
        Box(modifier = Modifier.fillMaxWidth()) {
            GlassOutlineButton(
                text = selectedValue.ifEmpty { "Select Variable" },
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        if (expanded) {
            Spacer(Modifier.height(4.dp))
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
                            emptyMessage,
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        variables.forEach { variable ->
                            val isSelected = selectedValue == variable.name
                            Surface(
                                onClick = {
                                    onValueChange(variable.name)
                                    expanded = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) accentColor.copy(alpha = 0.15f) else Color.Transparent,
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
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Simple variable dropdown that uses DropdownMenu instead of Card.
 * More suitable for inline use in forms.
 */
@Composable
fun VariableDropdownMenu(
    selectedValue: String,
    variables: List<MacroVariable>,
    placeholder: String = "Select Variable",
    emptyMessage: String = "No variables available",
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
    val accentColor = Color(0xFF6366F1)
    
    Box(modifier = Modifier.fillMaxWidth()) {
        GlassOutlineButton(
            text = selectedValue.ifEmpty { placeholder },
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
                    .fillMaxWidth()
                    .border(1.dp, menuBorder, RoundedCornerShape(12.dp))
            ) {
                if (variables.isEmpty()) {
                    DropdownMenuItem(
                        text = { 
                            Text(
                                text = emptyMessage,
                                color = textColor.copy(alpha = 0.6f),
                                fontWeight = FontWeight.Medium
                            ) 
                        },
                        onClick = { expanded = false },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    variables.forEach { variable ->
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    text = variable.name,
                                    color = textColor,
                                    fontWeight = FontWeight.Medium
                                ) 
                            },
                            onClick = {
                                onValueChange(variable.name)
                                expanded = false
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(accentColor.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = variable.type.name.first().toString(),
                                        color = accentColor,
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
