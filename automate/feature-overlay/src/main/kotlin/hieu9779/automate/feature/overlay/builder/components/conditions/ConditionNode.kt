package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template

@Composable
fun ConditionNode(
    condition: MacroCondition,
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = when (condition) {
                            is MacroCondition.TemplateVisible -> Icons.Default.Image
                            is MacroCondition.TextVisible -> Icons.Default.FindInPage
                            is MacroCondition.ColorVisible -> Icons.Default.Colorize
                            is MacroCondition.LogicOr -> Icons.AutoMirrored.Filled.CallSplit
                            is MacroCondition.LogicAnd -> Icons.Default.Link
                            is MacroCondition.CheckVariable -> Icons.Default.DataObject
                            is MacroCondition.CompareVariables -> Icons.AutoMirrored.Filled.CompareArrows
                        },
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (condition) {
                            is MacroCondition.TemplateVisible -> "Template Visible"
                            is MacroCondition.TextVisible -> "Text Visible"
                            is MacroCondition.ColorVisible -> "Color Visible"
                            is MacroCondition.LogicOr -> "OR Group (Any true)"
                            is MacroCondition.LogicAnd -> "AND Group (All true)"
                            is MacroCondition.CheckVariable -> "Check Variable"
                            is MacroCondition.CompareVariables -> "Compare Variables"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row {
                    if (onCopy != null) {
                        IconButton(onClick = { onCopy(condition) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy condition", modifier = Modifier.size(16.dp))
                        }
                    }
                    IconButton(onClick = { onDelete(path) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Delete condition", modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Content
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
                is MacroCondition.LogicOr -> {
                    GroupConditionContent(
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
                    GroupConditionContent(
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
                is MacroCondition.ColorVisible -> {
                    ColorVisibleConditionContent(
                        condition = condition,
                        onUpdate = { newCond -> onUpdate(path, newCond) },
                        onPickRegion = { region -> onPickRegion(path, region) },
                        onFocusChange = onFocusChange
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
