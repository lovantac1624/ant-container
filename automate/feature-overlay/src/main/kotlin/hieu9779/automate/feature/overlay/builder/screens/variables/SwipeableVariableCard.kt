package hieu9779.automate.feature.overlay.builder.screens.variables

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.DataObject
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
 * Variable card with swipe-to-delete functionality.
 * 
 * Features:
 * - Swipe left to reveal delete action (red background)
 * - Triggers delete callback when swipe is confirmed
 * - Uses same styling as SwipeableGlassActionItem
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableVariableCard(
    variable: MacroVariable,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { dismissValue ->
            if (dismissValue == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
            }
            false // Don't auto-dismiss, let parent handle removal
        }
    )
    
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            SwipeDeleteBackground(dismissState)
        },
        enableDismissFromStartToEnd = false, // Only swipe left to delete
        enableDismissFromEndToStart = true,
        modifier = modifier
    ) {
        // Use GlassVariableCard but without the delete button (since swipe handles it)
        CompactVariableCard(
            variable = variable,
            onClick = onClick
        )
    }
}

/**
 * Compact variable card without delete button (for swipe variant).
 */
@Composable
private fun CompactVariableCard(
    variable: MacroVariable,
    onClick: () -> Unit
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
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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
                            VariableType.DROPDOWN -> 
                                "= ${variable.initialValue} (${variable.options.size} options)"
                            VariableType.BOOLEAN -> 
                                if (variable.initialValue.lowercase() == "true") "✓" else "✗"
                            VariableType.COORDINATE ->
                                if (variable.initialValue == "EMPTY") "= EMPTY" else "= (${variable.initialValue})"
                            else -> "= ${variable.initialValue}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }
            
            // Swipe hint indicator
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = null,
                tint = subtitleColor.copy(alpha = 0.5f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Red background with delete icon shown during swipe.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeDeleteBackground(dismissState: SwipeToDismissBoxState) {
    val direction = dismissState.dismissDirection
    
    val backgroundColor by animateColorAsState(
        targetValue = if (direction == SwipeToDismissBoxValue.EndToStart) {
            Color(0xFFEF4444).copy(alpha = 0.2f)
        } else {
            Color.Transparent
        },
        label = "swipeBackground"
    )
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                color = backgroundColor,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        if (direction == SwipeToDismissBoxValue.EndToStart) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Delete",
                tint = Color(0xFFEF4444),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
