package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.feature.overlay.R
import hieu9779.automate.feature.overlay.builder.components.OverlayConfirmDialog
import hieu9779.automate.feature.overlay.builder.screens.variables.GroupedVariableList
import hieu9779.automate.feature.overlay.builder.screens.variables.VariableEditor
import hieu9779.automate.core.ui.R as CoreUiR

/**
 * Main Variables management screen.
 * Shows list of variables and handles navigation to editor.
 * Supports variable grouping with expand/collapse.
 */
@Composable
fun VariablesContent(
    variables: List<MacroVariable>,
    variableGroupOrder: List<String>,
    onBack: () -> Unit,
    onAddVariable: (MacroVariable) -> Unit,
    onRemoveVariable: (String) -> Unit,
    onUpdateVariable: (String, MacroVariable) -> Unit,
    onReorderVariables: (Int, Int) -> Unit,
    onReorderGroups: (Int, Int) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    checkUsage: (String) -> List<String> = { emptyList() }
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingVariable by remember { mutableStateOf<MacroVariable?>(null) }
    var variableToDelete by remember { mutableStateOf<String?>(null) }
    var usageWarning by remember { mutableStateOf<List<String>>(emptyList()) }
    
    // Extract existing groups from variables
    val existingGroups = remember(variables) {
        variables.mapNotNull { it.group }.distinct()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showAddDialog || editingVariable != null) {
            VariableEditor(
                variable = editingVariable,
                existingGroups = existingGroups,
                onDismiss = { 
                    showAddDialog = false
                    editingVariable = null
                },
                onConfirm = { variable ->
                    if (editingVariable != null) {
                        onUpdateVariable(editingVariable!!.name, variable)
                    } else {
                        onAddVariable(variable)
                    }
                    showAddDialog = false
                    editingVariable = null
                },
                onFocusChange = onFocusChange
            )
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack, 
                            contentDescription = stringResource(CoreUiR.string.action_back),
                            tint = Color.White.copy(alpha = 0.9f)
                        )
                    }
                    Text(
                        stringResource(R.string.variables_title), 
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(
                            Icons.Default.Add, 
                            contentDescription = stringResource(R.string.variables_add),
                            tint = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

                // Variables list with grouping and reorder
                GroupedVariableList(
                    variables = variables,
                    groupOrder = variableGroupOrder,
                    modifier = Modifier.weight(1f),
                    onReorderVariable = onReorderVariables,
                    onReorderGroup = onReorderGroups,
                    onEditVariable = { editingVariable = it },
                    onDeleteVariable = { variableName ->
                        val usages = checkUsage(variableName)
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

        // Delete confirmation dialog
        if (variableToDelete != null) {
            OverlayConfirmDialog(
                title = stringResource(R.string.variables_delete_title),
                text = {
                    Column {
                        Text(stringResource(R.string.variables_delete_message, variableToDelete ?: ""))
                        if (usageWarning.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.variables_delete_warning),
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
                },
                onDismiss = { variableToDelete = null },
                confirmText = stringResource(CoreUiR.string.action_delete),
                confirmColor = MaterialTheme.colorScheme.error
            )
        }
    }
}
