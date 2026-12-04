package hieu9779.automate.feature.template.library.components

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Template
import androidx.compose.ui.res.stringResource
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.feature.template.R

/**
 * Template card with swipe-to-delete functionality.
 * 
 * Features:
 * - Swipe left to reveal delete action
 * - Red background with delete icon
 * - Confirmation dialog before deletion
 * - Only supports EndToStart swipe (left)
 */
@Composable
fun SwipeableTemplateCard(
    template: Template,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { dismissValue ->
            if (dismissValue == SwipeToDismissBoxValue.EndToStart) {
                showDeleteDialog = true
                false // Don't auto-dismiss, show dialog first
            } else {
                false
            }
        }
    )
    
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            DeleteBackground(dismissState)
        },
        enableDismissFromStartToEnd = false // Only allow swipe left
    ) {
        TemplateCard(
            template = template,
            onClick = onClick
        )
    }
    
    // Delete Confirmation Dialog
    if (showDeleteDialog) {
        HostedAlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.template_delete_confirm_title)) },
            text = { Text(stringResource(R.string.template_delete_confirm_message, template.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete()
                        showDeleteDialog = false
                    }
                ) {
                    Text(stringResource(hieu9779.automate.core.ui.R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(hieu9779.automate.core.ui.R.string.action_cancel))
                }
            }
        )
    }
}

/**
 * Red background with delete icon shown during swipe.
 */
@Composable
private fun DeleteBackground(dismissState: SwipeToDismissBoxState) {
    Card(
        modifier = Modifier.fillMaxSize(),
        shape = CardDefaults.shape, // Match TemplateCard shape
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterEnd
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Delete",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(Dimens.Spacing.md)
            )
        }
    }
}
