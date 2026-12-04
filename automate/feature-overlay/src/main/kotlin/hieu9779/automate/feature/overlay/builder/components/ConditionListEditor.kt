package hieu9779.automate.feature.overlay.builder.components

import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableOperator
import hieu9779.automate.feature.overlay.builder.components.conditions.ConditionNode
import hieu9779.automate.feature.overlay.builder.components.conditions.AddConditionButton
import hieu9779.automate.feature.overlay.builder.components.conditions.ConditionType
import hieu9779.automate.feature.overlay.builder.utils.ConditionTreeHelper

@Composable
fun ConditionListEditor(
    conditions: List<MacroCondition>,
    templates: List<Template>,
    variables: List<MacroVariable> = emptyList(),
    defaultPadding: Int = 50,
    onConditionsChanged: (List<MacroCondition>) -> Unit,
    onPickTemplate: (path: List<Int>) -> Unit,
    onPickRegion: (path: List<Int>, currentRegion: Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit = {},
    onCopyCondition: ((MacroCondition) -> Unit)? = null,
    onPasteCondition: (() -> List<MacroCondition>)? = null,
    onGetCopiedCondition: (() -> MacroCondition?)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Conditions (Skip if failed)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )

        if (conditions.isEmpty()) {
            Text(
                text = "No conditions. Action will always run.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        conditions.forEachIndexed { index, condition ->
            // Use stable key (index only) to prevent focus loss when editing
            key(index) {
                ConditionNode(
                    condition = condition,
                    path = listOf(index),
                    templates = templates,
                    variables = variables,
                    defaultPadding = defaultPadding,
                    onUpdate = { path, newCondition ->
                        Log.d("ConditionDebug", "ConditionListEditor onUpdate: path=$path, newCondition=$newCondition")
                        val updatedList = ConditionTreeHelper.updateCondition(conditions, path, newCondition)
                        Log.d("ConditionDebug", "ConditionListEditor calling onConditionsChanged with ${updatedList.size} conditions")
                        onConditionsChanged(updatedList)
                    },
                    onDelete = { path ->
                        onConditionsChanged(ConditionTreeHelper.removeCondition(conditions, path))
                    },
                    onAddChild = { path, newChild ->
                        onConditionsChanged(ConditionTreeHelper.addCondition(conditions, path, newChild))
                    },
                    onPickTemplate = onPickTemplate,
                    onPickRegion = onPickRegion,
                    onFocusChange = onFocusChange,
                    onCopy = onCopyCondition,
                    onPasteCondition = if (onGetCopiedCondition != null) { _ ->
                        // Get the copied condition for pasting into groups
                        onGetCopiedCondition()
                    } else null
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
                            ConditionType.TEMPLATE -> MacroCondition.TemplateVisible("", threshold = null)
                            ConditionType.TEXT_VISIBLE -> MacroCondition.TextVisible("")
                            ConditionType.COLOR_VISIBLE -> MacroCondition.ColorVisible()
                            ConditionType.OR -> MacroCondition.LogicOr(emptyList())
                            ConditionType.AND -> MacroCondition.LogicAnd(emptyList())
                            ConditionType.CHECK_VARIABLE -> MacroCondition.CheckVariable("", VariableOperator.EQUALS, "")
                            ConditionType.COMPARE_VARIABLES -> MacroCondition.CompareVariables("", VariableOperator.EQUALS, "")
                        }
                        onConditionsChanged(conditions + newCondition)
                    }
                )
            }
            
            // Paste button (only show if paste callback is available)
            if (onPasteCondition != null) {
                IconButton(
                    onClick = { onConditionsChanged(onPasteCondition()) },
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