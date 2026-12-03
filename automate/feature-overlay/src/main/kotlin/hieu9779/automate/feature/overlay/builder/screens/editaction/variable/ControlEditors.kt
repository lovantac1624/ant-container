package hieu9779.automate.feature.overlay.builder.screens.editaction.variable

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField

/**
 * Editor for LoopStart action.
 * Shows loop ID and allows configuring max loop count.
 */
@Composable
fun LoopStartEditor(
    loopId: String,
    maxLoopCount: String,
    onMaxLoopCountChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFFA855F7))
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Column {
        Text(
            "Loop Start",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
        
        // Loop ID card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.3f) }),
                    shape = RoundedCornerShape(10.dp)
                ),
            shape = RoundedCornerShape(10.dp),
            color = itemBackground
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Loop ID",
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor
                    )
                    Text(
                        text = loopId,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = textColor
                    )
                }
                
                Surface(
                    onClick = { clipboardManager.setText(AnnotatedString(loopId)) },
                    shape = RoundedCornerShape(8.dp),
                    color = gradientColors[0].copy(alpha = 0.15f)
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "Copy ID",
                        tint = gradientColors[0],
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }
            }
        }
        
        Spacer(Modifier.height(8.dp))
        
        GlassTextField(
            value = maxLoopCount,
            onValueChange = { if (it.all { c -> c.isDigit() }) onMaxLoopCountChange(it) },
            label = "Max Loop Count",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

/**
 * Editor for LoopEnd action.
 * Allows specifying which LoopStart to jump back to.
 */
@Composable
fun LoopEndEditor(
    loopStartId: String,
    onLoopStartIdChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Column {
        Text(
            "Loop End",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
        Text(
            "Jumps back to Loop Start if conditions are met.",
            style = MaterialTheme.typography.bodySmall,
            color = subtitleColor
        )
        
        Spacer(Modifier.height(12.dp))
        
        GlassTextField(
            value = loopStartId,
            onValueChange = onLoopStartIdChange,
            label = "Target Loop ID",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

/**
 * Editor for EndMacro action.
 * Shows info that macro will stop with SUCCESS result.
 */
@Composable
fun EndMacroEditor() {
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = itemBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "This action will stop the macro execution immediately.",
                style = MaterialTheme.typography.bodyMedium,
                color = textColor
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xFF10B981).copy(alpha = 0.15f)
            ) {
                Text(
                    text = "Result: SUCCESS",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF10B981),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Editor for GoBack action.
 * Shows info about system back button simulation.
 */
@Composable
fun GoBackEditor() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF252540),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            "Simulates pressing the system back button.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.padding(16.dp)
        )
    }
}

/**
 * Editor for LoopTable action.
 * Allows selecting a TABLE variable and optional index variable.
 */
@Composable
fun LoopTableEditor(
    loopId: String,
    tableVariable: String,
    indexVariable: String,
    variables: List<MacroVariable>,
    onTableVariableChange: (String) -> Unit,
    onIndexVariableChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val tableColor = Color(0xFFEC4899) // Pink for TABLE
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    // Filter TABLE variables
    val tableVariables = variables.filter { it.type == VariableType.TABLE }
    
    Column {
        Text(
            "Loop Table",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
        Text(
            "Iterate through each row of a TABLE variable.",
            style = MaterialTheme.typography.bodySmall,
            color = subtitleColor
        )
        
        Spacer(Modifier.height(12.dp))
        
        // Loop ID card (read-only)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(colors = listOf(tableColor.copy(alpha = 0.3f), tableColor.copy(alpha = 0.5f))),
                    shape = RoundedCornerShape(10.dp)
                ),
            shape = RoundedCornerShape(10.dp),
            color = itemBackground
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Loop ID",
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor
                    )
                    Text(
                        text = loopId,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = textColor
                    )
                }
                
                Surface(
                    onClick = { clipboardManager.setText(AnnotatedString(loopId)) },
                    shape = RoundedCornerShape(8.dp),
                    color = tableColor.copy(alpha = 0.15f)
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "Copy ID",
                        tint = tableColor,
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }
            }
        }
        
        Spacer(Modifier.height(16.dp))
        
        // Table variable selector
        Text(
            "Table Variable",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = subtitleColor
        )
        Spacer(Modifier.height(8.dp))
        
        if (tableVariables.isEmpty()) {
            // No TABLE variables
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tableColor.copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        Icons.Default.GridOn,
                        contentDescription = null,
                        tint = tableColor.copy(alpha = 0.5f),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "No TABLE variables defined.\nAdd a TABLE variable first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }
        } else {
            // Dropdown for TABLE variable selection
            var expanded by remember { mutableStateOf(false) }
            
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = itemBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = true }
                            .padding(12.dp)
                    ) {
                        Icon(
                            Icons.Default.GridOn,
                            contentDescription = null,
                            tint = tableColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        
                        val selectedVar = tableVariables.find { it.name == tableVariable }
                        if (selectedVar != null) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    selectedVar.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                                Text(
                                    "${selectedVar.tableSchema?.columns?.size ?: 0} columns, ${selectedVar.tableRows.size} rows",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = subtitleColor
                                )
                            }
                        } else {
                            Text(
                                "Select a TABLE variable",
                                style = MaterialTheme.typography.bodyMedium,
                                color = subtitleColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = subtitleColor
                        )
                    }
                    
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        tableVariables.forEach { variable ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            variable.name,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            "${variable.tableSchema?.columns?.size ?: 0} columns, ${variable.tableRows.size} rows",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = subtitleColor
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.GridOn,
                                        contentDescription = null,
                                        tint = tableColor
                                    )
                                },
                                onClick = {
                                    onTableVariableChange(variable.name)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
        
        Spacer(Modifier.height(16.dp))
        
        // Index variable (optional)
        GlassTextField(
            value = indexVariable,
            onValueChange = onIndexVariableChange,
            label = "Index Variable (Optional)",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        
        Text(
            "A variable to store the current row index (0-based).",
            style = MaterialTheme.typography.bodySmall,
            color = subtitleColor,
            modifier = Modifier.padding(top = 4.dp)
        )
        
        // Usage hint
        Spacer(Modifier.height(16.dp))
        
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tableColor.copy(alpha = 0.1f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    "Usage Syntax",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tableColor
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Access current row values using:\n\${$tableVariable.columnName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor
                )
            }
        }
    }
}
