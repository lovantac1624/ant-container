package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template

/**
 * Collapsible condition node that shows a summary when collapsed.
 * Expands to show full editing controls.
 */
@Composable
fun CollapsibleConditionNode(
    condition: MacroCondition,
    path: List<Int>,
    templates: List<Template>,
    variables: List<MacroVariable> = emptyList(),
    defaultPadding: Int = 50,
    defaultExpanded: Boolean = false,
    onUpdate: (List<Int>, MacroCondition) -> Unit,
    onDelete: (List<Int>) -> Unit,
    onAddChild: (List<Int>, MacroCondition) -> Unit,
    onPickTemplate: (List<Int>) -> Unit,
    onPickRegion: (List<Int>, Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onCopy: ((MacroCondition) -> Unit)? = null,
    onPasteCondition: ((List<Int>) -> MacroCondition?)? = null
) {
    var isExpanded by remember { mutableStateOf(defaultExpanded) }
    
    val gradientColors = listOf(Color(0xFF6366F1), Color(0xFF8B5CF6))
    val cardBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    // Get condition info
    val (icon, title, summary) = remember(condition, templates, variables) {
        getConditionInfo(condition, templates, variables)
    }
    
    val iconColor = when (condition) {
        is MacroCondition.TemplateVisible -> Color(0xFF3B82F6)
        is MacroCondition.TextVisible -> Color(0xFFF59E0B)
        is MacroCondition.ColorVisible -> Color(0xFFF59E0B)
        is MacroCondition.LogicOr -> Color(0xFF8B5CF6)
        is MacroCondition.LogicAnd -> Color(0xFF10B981)
        is MacroCondition.CheckVariable -> Color(0xFFEC4899)
        is MacroCondition.CompareVariables -> Color(0xFF06B6D4)
    }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cardBackground),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column {
            // Header - always visible, clickable to expand/collapse
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                    .clickable { isExpanded = !isExpanded }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Icon with colored background
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(iconColor.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = iconColor
                    )
                }
                
                Spacer(modifier = Modifier.width(10.dp))
                
                // Title and summary
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor
                    )
                    if (!isExpanded && summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                
                // Action buttons
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onCopy != null) {
                        IconButton(
                            onClick = { onCopy(condition) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = "Copy",
                                modifier = Modifier.size(14.dp),
                                tint = subtitleColor
                            )
                        }
                    }
                    
                    IconButton(
                        onClick = { onDelete(path) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Delete",
                            modifier = Modifier.size(14.dp),
                            tint = Color(0xFFEF4444)
                        )
                    }
                    
                    // Expand/collapse arrow
                    val rotation by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        label = "expand"
                    )
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        modifier = Modifier.size(20.dp).rotate(rotation),
                        tint = gradientColors[0]
                    )
                }
            }
            
            // Expandable content
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 10.dp)
                ) {
                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    
                    // Content based on condition type
                    when (condition) {
                        is MacroCondition.TemplateVisible -> {
                            TemplateConditionContent(
                                condition = condition,
                                templates = templates,
                                defaultPadding = defaultPadding,
                                onUpdate = { newCond -> onUpdate(path, newCond) },
                                onPickTemplate = { onPickTemplate(path) },
                                onPickRegion = { region -> onPickRegion(path, region) },
                                onFocusChange = onFocusChange
                            )
                        }
                        is MacroCondition.TextVisible -> {
                            TextVisibleConditionContent(
                                condition = condition,
                                onUpdate = { newCond -> onUpdate(path, newCond) },
                                onPickRegion = { region -> onPickRegion(path, region) },
                                onFocusChange = onFocusChange
                            )
                        }
                        is MacroCondition.ColorVisible -> {
                            ColorVisibleConditionContent(
                                condition = condition,
                                onUpdate = { newCond -> onUpdate(path, newCond) },
                                onPickRegion = { region -> onPickRegion(path, region) },
                                onFocusChange = onFocusChange
                            )
                        }
                        is MacroCondition.LogicOr -> {
                            CollapsibleGroupContent(
                                children = condition.conditions,
                                path = path,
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
                        is MacroCondition.LogicAnd -> {
                            CollapsibleGroupContent(
                                children = condition.conditions,
                                path = path,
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
                        is MacroCondition.CheckVariable -> {
                            VariableConditionContent(
                                condition = condition,
                                variables = variables,
                                onUpdate = { newCond -> onUpdate(path, newCond) },
                                onFocusChange = onFocusChange
                            )
                        }
                        is MacroCondition.CompareVariables -> {
                            CompareVariablesConditionContent(
                                condition = condition,
                                variables = variables,
                                onUpdate = { newCond -> onUpdate(path, newCond) },
                                onFocusChange = onFocusChange
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Group content with collapsible children
 */
@Composable
private fun CollapsibleGroupContent(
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Visual tree connector
        children.forEachIndexed { index, child ->
            key(index) { // Use stable key (index only) to prevent focus loss when editing
                Row(modifier = Modifier.fillMaxWidth()) {
                    // Tree connector line
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .fillMaxHeight()
                            .padding(start = 6.dp)
                    ) {
                        // Vertical line
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(Color.White.copy(alpha = 0.1f))
                        )
                        // Horizontal connector
                        Box(
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .height(2.dp)
                                .width(10.dp)
                                .align(Alignment.TopStart)
                                .background(Color.White.copy(alpha = 0.1f))
                        )
                    }
                    
                    // Child condition - collapsed by default
                    CollapsibleConditionNode(
                        condition = child,
                        path = path + index,
                        templates = templates,
                        variables = variables,
                        defaultPadding = defaultPadding,
                        defaultExpanded = false, // Children collapsed by default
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
        }
        
        // Add condition and Paste buttons row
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
                            ConditionType.CHECK_VARIABLE -> MacroCondition.CheckVariable("", hieu9779.automate.core.domain.model.VariableOperator.EQUALS, "")
                            ConditionType.COMPARE_VARIABLES -> MacroCondition.CompareVariables("", hieu9779.automate.core.domain.model.VariableOperator.EQUALS, "")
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

/**
 * Get display info for a condition (icon, title, summary)
 */
private fun getConditionInfo(
    condition: MacroCondition,
    templates: List<Template>,
    variables: List<MacroVariable>
): Triple<ImageVector, String, String> {
    return when (condition) {
        is MacroCondition.TemplateVisible -> {
            val template = templates.find { it.id == condition.templateId }
            val prefix = if (condition.isInverted) "NOT " else ""
            Triple(
                Icons.Default.Image,
                "Template Visible",
                "${prefix}\"${template?.name ?: "Not selected"}\""
            )
        }
        is MacroCondition.TextVisible -> {
            Triple(
                Icons.Default.FindInPage,
                "Text Visible",
                "\"${condition.text.ifEmpty { "..." }}\""
            )
        }
        is MacroCondition.ColorVisible -> {
            val prefix = if (condition.isInverted) "NOT " else ""
            Triple(
                Icons.Default.Colorize,
                "Color Visible",
                "$prefix${condition.colorHex} ±${condition.tolerance}"
            )
        }
        is MacroCondition.LogicOr -> {
            Triple(
                Icons.AutoMirrored.Filled.CallSplit,
                "OR Group",
                "${condition.conditions.size} conditions (any true)"
            )
        }
        is MacroCondition.LogicAnd -> {
            Triple(
                Icons.Default.Link,
                "AND Group",
                "${condition.conditions.size} conditions (all true)"
            )
        }
        is MacroCondition.CheckVariable -> {
            val opSymbol = when (condition.operator) {
                hieu9779.automate.core.domain.model.VariableOperator.EQUALS -> "="
                hieu9779.automate.core.domain.model.VariableOperator.NOT_EQUALS -> "≠"
                hieu9779.automate.core.domain.model.VariableOperator.GREATER_THAN -> ">"
                hieu9779.automate.core.domain.model.VariableOperator.LESS_THAN -> "<"
                hieu9779.automate.core.domain.model.VariableOperator.GREATER_THAN_OR_EQUALS -> "≥"
                hieu9779.automate.core.domain.model.VariableOperator.LESS_THAN_OR_EQUALS -> "≤"
            }
            Triple(
                Icons.Default.DataObject,
                "Check Variable",
                "${condition.variableName} $opSymbol ${condition.targetValue}"
            )
        }
        is MacroCondition.CompareVariables -> {
            val opSymbol = when (condition.operator) {
                hieu9779.automate.core.domain.model.VariableOperator.EQUALS -> "="
                hieu9779.automate.core.domain.model.VariableOperator.NOT_EQUALS -> "≠"
                hieu9779.automate.core.domain.model.VariableOperator.GREATER_THAN -> ">"
                hieu9779.automate.core.domain.model.VariableOperator.LESS_THAN -> "<"
                hieu9779.automate.core.domain.model.VariableOperator.GREATER_THAN_OR_EQUALS -> "≥"
                hieu9779.automate.core.domain.model.VariableOperator.LESS_THAN_OR_EQUALS -> "≤"
            }
            Triple(
                Icons.AutoMirrored.Filled.CompareArrows,
                "Compare Variables",
                "${condition.leftVariable} $opSymbol ${condition.rightVariable}"
            )
        }
    }
}
