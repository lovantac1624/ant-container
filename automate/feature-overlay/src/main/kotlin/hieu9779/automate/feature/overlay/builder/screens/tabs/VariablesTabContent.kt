package hieu9779.automate.feature.overlay.builder.screens.tabs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import hieu9779.automate.feature.overlay.builder.components.OverlayConfirmDialog
import hieu9779.automate.feature.overlay.builder.screens.variables.GroupedVariableList
import hieu9779.automate.feature.overlay.builder.screens.variables.VariableEditor
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Variables Tab — inline variable management.
 *
 * Shows grouped variable list with edit/delete/reorder.
 * Variable editor opens as an in-place overlay.
 */
@Composable
fun VariablesTabContent(
    uiState: BuilderUiState,
    onAddVariable: (MacroVariable) -> Unit,
    onRemoveVariable: (String) -> Unit,
    onUpdateVariable: (String, MacroVariable) -> Unit,
    onReorderVariables: (Int, Int) -> Unit,
    onReorderGroups: (Int, Int) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    checkVariableUsage: (String) -> List<String>,
    modifier: Modifier = Modifier
) {
    var showAddEditor by remember { mutableStateOf(false) }
    var editingVariable by remember { mutableStateOf<MacroVariable?>(null) }
    var variableToDelete by remember { mutableStateOf<String?>(null) }
    var usageWarning by remember { mutableStateOf<List<String>>(emptyList()) }

    val existingGroups = remember(uiState.variables) {
        uiState.variables.mapNotNull { it.group }.distinct()
    }

    Box(modifier = modifier.fillMaxSize()) {
        // When editing/adding a variable → show editor full-screen-ish overlay
        if (showAddEditor || editingVariable != null) {
            VariableEditor(
                variable = editingVariable,
                existingGroups = existingGroups,
                onDismiss = {
                    showAddEditor = false
                    editingVariable = null
                },
                onConfirm = { variable ->
                    if (editingVariable != null) {
                        onUpdateVariable(editingVariable!!.name, variable)
                    } else {
                        onAddVariable(variable)
                    }
                    showAddEditor = false
                    editingVariable = null
                },
                onFocusChange = onFocusChange
            )
        } else {
            // Normal: Variable list
            Column(modifier = Modifier.fillMaxSize()) {
                if (uiState.variables.isEmpty()) {
                    // Empty state
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "No variables",
                                color = BuilderColors.textTertiary,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Variables let you store & reuse values",
                                color = BuilderColors.textDisabled,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                } else {
                    // Grouped variable list
                    GroupedVariableList(
                        variables = uiState.variables,
                        groupOrder = uiState.variableGroupOrder,
                        modifier = Modifier.weight(1f),
                        onReorderVariable = onReorderVariables,
                        onReorderGroup = onReorderGroups,
                        onEditVariable = { editingVariable = it },
                        onDeleteVariable = { variableName ->
                            val usages = checkVariableUsage(variableName)
                            if (usages.isNotEmpty()) {
                                usageWarning = usages
                                variableToDelete = variableName
                            } else {
                                onRemoveVariable(variableName)
                            }
                        },
                        onRenameGroup = onRenameGroup,
                        onDeleteGroup = onDeleteGroup,
                        onFocusChange = onFocusChange
                    )
                }
            }

            // FAB — add variable
            FloatingActionButton(
                onClick = { showAddEditor = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .size(44.dp),
                shape = RoundedCornerShape(14.dp),
                containerColor = BuilderColors.accent,
                contentColor = BuilderColors.textPrimary
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add variable",
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Delete confirmation dialog
        if (variableToDelete != null) {
            OverlayConfirmDialog(
                title = "Delete Variable",
                text = {
                    Column {
                        Text("Delete \"${variableToDelete}\"?")
                        if (usageWarning.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "This variable is used in:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            usageWarning.forEach { usage ->
                                Text("• $usage", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                },
                onConfirm = {
                    onRemoveVariable(variableToDelete!!)
                    variableToDelete = null
                    usageWarning = emptyList()
                },
                onDismiss = {
                    variableToDelete = null
                    usageWarning = emptyList()
                },
                confirmText = "Delete",
                confirmColor = MaterialTheme.colorScheme.error
            )
        }
    }
}
