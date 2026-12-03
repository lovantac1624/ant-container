package hieu9779.automate.feature.overlay.builder.screens.variables

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType

/**
 * Glass-styled variable card displaying variable info with type indicator.
 * Used in the Variables list screen.
 */
@Composable
fun GlassVariableCard(
    variable: MacroVariable,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val typeColor = when (variable.type) {
        VariableType.STRING -> Color(0xFF3B82F6)  // Blue
        VariableType.NUMBER -> Color(0xFF10B981)  // Green
        VariableType.BOOLEAN -> Color(0xFF8B5CF6)  // Purple
        VariableType.DROPDOWN -> Color(0xFFF59E0B)  // Amber
        VariableType.COORDINATE -> Color(0xFF06B6D4)  // Cyan
        VariableType.TABLE -> Color(0xFFEC4899)  // Pink
        VariableType.OBJECT -> Color(0xFF6366F1) // Indigo
    }
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = itemBackground,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(typeColor.copy(alpha = 0.3f), Color.Transparent)
                ),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Type indicator
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(typeColor.copy(alpha = 0.15f)),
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
                            VariableType.DROPDOWN -> "= ${variable.initialValue} (${variable.options.size} options)"
                            VariableType.BOOLEAN -> if (variable.initialValue.lowercase() == "true") "✓" else "✗"
                            VariableType.COORDINATE -> if (variable.initialValue == "EMPTY") "= EMPTY" else "= (${variable.initialValue})"
                            else -> "= ${variable.initialValue}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }
            
            // Delete button
            Surface(
                onClick = onDelete,
                shape = CircleShape,
                color = Color(0xFFEF4444).copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
