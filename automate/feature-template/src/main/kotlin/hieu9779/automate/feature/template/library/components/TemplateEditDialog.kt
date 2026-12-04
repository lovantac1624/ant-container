package hieu9779.automate.feature.template.library.components

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.components.dialogs.HostedDialog
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.feature.template.R

/**
 * Dialog for editing template details (Name, Threshold, Crop).
 */
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures

@Composable
fun TemplateEditDialog(
    template: Template,
    onDismiss: () -> Unit,
    onSave: (Template) -> Unit,
    onCrop: () -> Unit,
    onDelete: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var name by remember { mutableStateOf(template.name) }
    var threshold by remember { mutableFloatStateOf(template.threshold) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    
    if (showDeleteConfirm) {
        HostedAlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.template_delete_confirm_title)) },
            text = { Text(stringResource(R.string.template_delete_confirm_message, template.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete()
                        showDeleteConfirm = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(hieu9779.automate.core.ui.R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(hieu9779.automate.core.ui.R.string.action_cancel))
                }
            }
        )
    }
    
    HostedDialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                    })
                },
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(Dimens.Corner.md)
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                // Title Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(Dimens.Spacing.md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.template_edit_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(hieu9779.automate.core.ui.R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                Column(modifier = Modifier.padding(Dimens.Spacing.md)) {
                    // Image Preview with Crop Button
                    Box(modifier = Modifier.fillMaxWidth()) {
                        ZoomableImage(template = template)
                        
                        FloatingActionButton(
                            onClick = onCrop,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(Dimens.Spacing.xs),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ) {
                            Icon(Icons.Default.Crop, contentDescription = stringResource(R.string.template_crop))
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.md))
                    
                    // Name Field
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.template_name_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.md))
                    
                    // Threshold Slider
                    Text(
                        text = stringResource(R.string.template_threshold_label, (threshold * 100).toInt()),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = 0.1f..1.0f,
                        steps = 9
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
                    
                    // Save Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.md)
                    ) {
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                            Text(stringResource(hieu9779.automate.core.ui.R.string.action_delete))
                        }
                        
                        Button(
                            onClick = {
                                onSave(template.copy(name = name, threshold = threshold))
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                            Text(stringResource(hieu9779.automate.core.ui.R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Image with zoom and pan gestures.
 */
@Composable
private fun ZoomableImage(template: Template) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    
    AsyncImage(
        model = template.imagePath,
        contentDescription = template.name,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offsetX,
                translationY = offsetY
            )
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 3f)
                    if (scale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentScale = ContentScale.Fit
    )
}
