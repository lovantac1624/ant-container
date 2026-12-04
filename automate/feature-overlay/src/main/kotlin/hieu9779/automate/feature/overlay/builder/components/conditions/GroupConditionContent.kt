package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.VariableOperator
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton

@Composable
fun GroupConditionContent(
    children: List<MacroCondition>,
    path: List<Int>,
    templates: List<Template>,
    variables: List<MacroVariable> = emptyList(),
    defaultPadding: Int = 50,
    onUpdate: (List<Int>, MacroCondition) -> Unit,
    onDelete: (List<Int>) -> Unit,
    onAddChild: (List<Int>, MacroCondition) -> Unit,
    onPickTemplate: (List<Int>) -> Unit,
    onPickRegion: (List<Int>, Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onCopy: ((MacroCondition) -> Unit)? = null,
    onPasteCondition: ((List<Int>) -> MacroCondition?)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        children.forEachIndexed { index, child ->
            key(index) { // Use stable key (index only) to prevent focus loss when editing
                ConditionNode(
                    condition = child,
                    path = path + index,
                    templates = templates,
                    variables = variables,
                    defaultPadding = defaultPadding,
                    onUpdate = onUpdate,
                    onDelete = onDelete,
                    onAddChild = onAddChild,
                    onPickTemplate = onPickTemplate,
                    onPickRegion = onPickRegion,
                    onFocusChange = onFocusChange,
                    onCopy = onCopy,
                    onPasteCondition = onPasteCondition
                )
            }
        }
        
        // Add Condition and Paste buttons row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                AddConditionButton(
                    onAdd = { type ->
                        val newCondition = when (type) {
                            ConditionType.TEMPLATE -> MacroCondition.TemplateVisible("", threshold = 0.8f)
                            ConditionType.TEXT_VISIBLE -> MacroCondition.TextVisible("")
                            ConditionType.COLOR_VISIBLE -> MacroCondition.ColorVisible()
                            ConditionType.OR -> MacroCondition.LogicOr(emptyList())
                            ConditionType.AND -> MacroCondition.LogicAnd(emptyList())
                            ConditionType.CHECK_VARIABLE -> MacroCondition.CheckVariable("", VariableOperator.EQUALS, "")
                            ConditionType.COMPARE_VARIABLES -> MacroCondition.CompareVariables("", VariableOperator.EQUALS, "")
                        }
                        onAddChild(path, newCondition)
                    }
                )
            }
            
            // Paste button (only show if paste callback is available)
            if (onPasteCondition != null) {
                IconButton(
                    onClick = {
                        val pastedCondition = onPasteCondition(path)
                        if (pastedCondition != null) {
                            onAddChild(path, pastedCondition)
                        }
                    },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color(0xFF8B5CF6).copy(alpha = 0.2f)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = "Paste Condition",
                        tint = Color(0xFF8B5CF6)
                    )
                }
            }
        }
    }
}

enum class ConditionType { TEMPLATE, TEXT_VISIBLE, COLOR_VISIBLE, OR, AND, CHECK_VARIABLE, COMPARE_VARIABLES }

@Composable
fun AddConditionButton(onAdd: (ConditionType) -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    
    val menuBackground = Color(0xFF1A1A2E)
    val menuBorder = Brush.linearGradient(
        colors = listOf(
            Color(0xFF6366F1).copy(alpha = 0.4f),
            Color(0xFF8B5CF6).copy(alpha = 0.2f),
            Color(0xFF6366F1).copy(alpha = 0.4f)
        )
    )
    val textColor = Color.White.copy(alpha = 0.9f)
    val iconColor = Color(0xFF6366F1)
    
    Box(modifier = Modifier.fillMaxWidth()) {
        GlassOutlineButton(
            text = "Add Condition",
            onClick = { showMenu = true },
            icon = Icons.Default.Add,
            modifier = Modifier.fillMaxWidth()
        )
        
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                surface = menuBackground,
                surfaceContainer = menuBackground
            )
        ) {
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier
                    .border(1.dp, menuBorder, RoundedCornerShape(12.dp))
            ) {
                GlassConditionMenuItem(
                    text = "Template Visible",
                    icon = Icons.Default.Image,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.TEMPLATE) }
                )
                GlassConditionMenuItem(
                    text = "Text Visible",
                    icon = Icons.Default.FindInPage,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.TEXT_VISIBLE) }
                )
                GlassConditionMenuItem(
                    text = "Color Visible",
                    icon = Icons.Default.Colorize,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.COLOR_VISIBLE) }
                )
                GlassConditionMenuItem(
                    text = "OR Group (Any)",
                    icon = Icons.AutoMirrored.Filled.CallSplit,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.OR) }
                )
                GlassConditionMenuItem(
                    text = "AND Group (All)",
                    icon = Icons.Default.Link,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.AND) }
                )
                GlassConditionMenuItem(
                    text = "Check Variable",
                    icon = Icons.Default.Edit,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.CHECK_VARIABLE) }
                )
                GlassConditionMenuItem(
                    text = "Compare Variables",
                    icon = Icons.AutoMirrored.Filled.CompareArrows,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { showMenu = false; onAdd(ConditionType.COMPARE_VARIABLES) }
                )
            }
        }
    }
}

@Composable
private fun GlassConditionMenuItem(
    text: String,
    icon: ImageVector,
    textColor: Color,
    iconColor: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { 
            Text(
                text = text, 
                color = textColor,
                fontWeight = FontWeight.Medium
            ) 
        },
        onClick = onClick,
        leadingIcon = { 
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(
                        iconColor.copy(alpha = 0.15f),
                        RoundedCornerShape(6.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon, 
                    contentDescription = null, 
                    tint = iconColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}
