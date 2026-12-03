package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editor for ClearTable action.
 * Allows selecting a TABLE variable to clear all rows from.
 */
@Composable
fun ClearTableEditor(
    tableVariable: String,
    variables: List<MacroVariable>,
    onTableVariableChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit = {}
) {
    val tableVariables = variables.filter { it.type == VariableType.TABLE }
    val gradientColors = listOf(Color(0xFFEF4444), Color(0xFFF97316))
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val itemBackground = Color(0xFF252540)
    
    Column {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.DeleteSweep,
                contentDescription = null,
                tint = gradientColors[0],
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    "Clear Table Data",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Text(
                    "Remove all rows from a TABLE variable (schema is preserved).",
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor
                )
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // TABLE Variable selector
        Text(
            text = "Target TABLE Variable",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        if (tableVariables.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "No TABLE variables defined. Create a TABLE variable first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFF59E0B)
                    )
                }
            }
        } else {
            VariableDropdown(
                selectedValue = tableVariable,
                variables = tableVariables,
                label = "Select TABLE",
                onValueChange = onTableVariableChange
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        // Info card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.2f) }),
                    shape = RoundedCornerShape(10.dp)
                ),
            shape = RoundedCornerShape(10.dp),
            color = itemBackground
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "ℹ️ How it works",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "• Removes all rows from the selected TABLE\n• Column schema (structure) is preserved\n• Use before Find All Templates to reset results\n• Table row count becomes 0 after clearing",
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    lineHeight = MaterialTheme.typography.bodySmall.lineHeight
                )
            }
        }
    }
}
