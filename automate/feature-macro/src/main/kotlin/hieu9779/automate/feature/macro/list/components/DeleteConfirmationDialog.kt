package hieu9779.automate.feature.macro.list.components

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import hieu9779.automate.feature.macro.R

@Composable
fun DeleteConfirmationDialog(
    macroName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Delete, contentDescription = null) },
        title = { Text(stringResource(R.string.macro_delete_confirm_title)) },
        text = {
            Text(stringResource(R.string.macro_delete_confirm_message, macroName))
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(hieu9779.automate.core.ui.R.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(hieu9779.automate.core.ui.R.string.action_cancel))
            }
        }
    )
}
