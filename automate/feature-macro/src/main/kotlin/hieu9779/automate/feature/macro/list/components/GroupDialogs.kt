package hieu9779.automate.feature.macro.list.components

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.feature.macro.R
import hieu9779.automate.core.ui.R as CoreUiR

@Composable
fun AddGroupDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, icon: String, color: Long, description: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("Folder") }
    var color by remember { mutableLongStateOf(GroupColors.defaultColor) }
    var description by remember { mutableStateOf("") }
    var showIconPicker by remember { mutableStateOf(false) }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_add_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Name field
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.group_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                
                // Icon selector
                Text(
                    text = stringResource(R.string.group_icon_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(GroupColors.toComposeColor(color))
                            .clickable { showIconPicker = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = GroupIcons.getIcon(icon),
                            contentDescription = icon,
                            tint = androidx.compose.ui.graphics.Color.White
                        )
                    }
                    TextButton(onClick = { showIconPicker = true }) {
                        Text(stringResource(R.string.group_change_icon))
                    }
                }
                
                // Color selector
                Text(
                    text = stringResource(R.string.group_color_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ColorPickerPalette(
                    selectedColor = color,
                    onColorSelected = { color = it }
                )
                
                // Description field (optional)
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.group_description_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, icon, color, description) },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(CoreUiR.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        }
    )
    
    if (showIconPicker) {
        IconPickerDialog(
            selectedIcon = icon,
            onIconSelected = { 
                icon = it
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
    }
}

@Composable
fun EditGroupDialog(
    group: MacroGroup,
    macroCount: Int = 0,
    templateCount: Int = 0,
    onDismiss: () -> Unit,
    onSave: (MacroGroup) -> Unit,
    onDelete: (deleteContents: Boolean) -> Unit
) {
    var name by remember { mutableStateOf(group.name) }
    var icon by remember { mutableStateOf(group.icon) }
    var color by remember { mutableLongStateOf(group.color) }
    var description by remember { mutableStateOf(group.description) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_edit_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Name field
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.group_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                
                // Icon selector
                Text(
                    text = stringResource(R.string.group_icon_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(GroupColors.toComposeColor(color))
                            .clickable { showIconPicker = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = GroupIcons.getIcon(icon),
                            contentDescription = icon,
                            tint = androidx.compose.ui.graphics.Color.White
                        )
                    }
                    TextButton(onClick = { showIconPicker = true }) {
                        Text(stringResource(R.string.group_change_icon))
                    }
                }
                
                // Color selector
                Text(
                    text = stringResource(R.string.group_color_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ColorPickerPalette(
                    selectedColor = color,
                    onColorSelected = { color = it }
                )
                
                // Description field
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.group_description_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                
                // Delete button
                TextButton(
                    onClick = { showDeleteConfirmation = true },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(CoreUiR.string.action_delete))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(group.copy(
                        name = name,
                        icon = icon,
                        color = color,
                        description = description
                    ))
                },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(CoreUiR.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        }
    )
    
    if (showIconPicker) {
        IconPickerDialog(
            selectedIcon = icon,
            onIconSelected = { 
                icon = it
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
    }
    
    if (showDeleteConfirmation) {
        DeleteGroupConfirmationDialog(
            groupName = group.name,
            macroCount = macroCount,
            templateCount = templateCount,
            onDismiss = { showDeleteConfirmation = false },
            onConfirm = { deleteContents ->
                showDeleteConfirmation = false
                onDelete(deleteContents)
            }
        )
    }
}

/**
 * Enhanced delete confirmation dialog with cascade options
 * See: US-1.4 in GROUP-SHARING-USER-STORIES.md
 */
@Composable
fun DeleteGroupConfirmationDialog(
    groupName: String,
    macroCount: Int,
    templateCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (deleteContents: Boolean) -> Unit
) {
    var deleteContents by remember { mutableStateOf(false) }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_delete_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Show group contents summary
                if (macroCount > 0 || templateCount > 0) {
                    Text(
                        text = stringResource(R.string.group_delete_contains, groupName),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    
                    if (macroCount > 0) {
                        Text(
                            text = stringResource(R.string.group_delete_macro_count, macroCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (templateCount > 0) {
                        Text(
                            text = stringResource(R.string.group_delete_template_count, templateCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Text(
                        text = stringResource(R.string.group_delete_message),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    
                    // Radio options
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { deleteContents = false }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = !deleteContents,
                                onClick = { deleteContents = false }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.group_delete_option_move),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { deleteContents = true }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = deleteContents,
                                onClick = { deleteContents = true }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.group_delete_option_delete_all),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                } else {
                    Text(
                        text = "This group is empty and will be deleted.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(deleteContents) },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(CoreUiR.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        }
    )
}

/**
 * Confirmation dialog for deleting an imported group.
 * Imported groups always delete everything (macros, templates, images).
 */
@Composable
fun DeleteImportedGroupDialog(
    groupName: String,
    macroCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_delete_imported_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.group_delete_imported_message, groupName),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (macroCount > 0) {
                    Text(
                        text = stringResource(R.string.group_delete_imported_contents, macroCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = stringResource(R.string.group_delete_imported_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(CoreUiR.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(CoreUiR.string.action_cancel))
            }
        }
    )
}
