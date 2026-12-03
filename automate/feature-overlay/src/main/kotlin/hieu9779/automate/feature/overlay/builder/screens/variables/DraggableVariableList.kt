package hieu9779.automate.feature.overlay.builder.screens.variables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType

/**
 * Variable list with reorder buttons (up/down)
 */
@Composable
fun DraggableVariableList(
    variables: List<MacroVariable>,
    modifier: Modifier = Modifier,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onEditVariable: (MacroVariable) -> Unit,
    onDeleteVariable: (String) -> Unit
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(variables, key = { _, item -> item.name }) { index, variable ->
            ReorderableVariableCard(
                variable = variable,
                isFirst = index == 0,
                isLast = index == variables.lastIndex,
                onClick = { onEditVariable(variable) },
                onDelete = { onDeleteVariable(variable.name) },
                onMoveUp = { 
                    if (index > 0) onReorder(index, index - 1) 
                },
                onMoveDown = { 
                    if (index < variables.lastIndex) onReorder(index, index + 1) 
                }
            )
        }
    }
}

/**
 * Variable card with up/down reorder buttons
 */
@Composable
private fun ReorderableVariableCard(
    variable: MacroVariable,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val typeColor = when (variable.type) {
        VariableType.STRING -> Color(0xFF3B82F6)
        VariableType.NUMBER -> Color(0xFF10B981)
        VariableType.BOOLEAN -> Color(0xFF8B5CF6)
        VariableType.DROPDOWN -> Color(0xFFF59E0B)
        VariableType.COORDINATE -> Color(0xFF06B6D4)
        VariableType.TABLE -> Color(0xFFEC4899)
        VariableType.OBJECT -> Color(0xFF6366F1)
    }
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = itemBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Up/Down buttons
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = !isFirst,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move up",
                        tint = if (isFirst) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = !isLast,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move down",
                        tint = if (isLast) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            
            Spacer(Modifier.width(4.dp))
            
            // Type indicator
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        color = typeColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (variable.type) {
                        VariableType.STRING -> Icons.Default.TextFields
                        VariableType.NUMBER -> Icons.Default.Tag
                        VariableType.BOOLEAN -> Icons.Default.ToggleOn
                        VariableType.DROPDOWN -> Icons.AutoMirrored.Filled.List
                        VariableType.COORDINATE -> Icons.Default.GpsFixed
                        VariableType.TABLE -> Icons.Default.GridOn
                        VariableType.OBJECT -> Icons.Default.DataObject
                    },
                    contentDescription = null,
                    tint = typeColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            
            Spacer(Modifier.width(12.dp))
            
            // Variable info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    variable.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = typeColor.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = variable.type.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = typeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = when (variable.type) {
                            VariableType.DROPDOWN -> "= ${variable.initialValue}"
                            VariableType.BOOLEAN -> if (variable.initialValue.lowercase() == "true") "✓" else "✗"
                            VariableType.COORDINATE -> if (variable.initialValue == "EMPTY") "= EMPTY" else "= (${variable.initialValue})"
                            else -> "= ${variable.initialValue}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1
                    )
                }
            }
            
            // Delete button
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = Color(0xFFEF4444).copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
