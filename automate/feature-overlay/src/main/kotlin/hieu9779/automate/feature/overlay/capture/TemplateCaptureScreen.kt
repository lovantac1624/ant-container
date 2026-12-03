package hieu9779.automate.feature.overlay.capture

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import hieu9779.automate.core.ui.components.CropOverlayView
import hieu9779.automate.feature.overlay.R

/**
 * Template capture screen with crop selection UI.
 * 
 * Features:
 * - Fullscreen screenshot overlay
 * - CropOverlayView for selection and resizing
 * - Cancel and Confirm FABs
 * - Template name dialog with group selection
 */
@Composable
fun TemplateCaptureScreen(
    viewModel: TemplateCaptureViewModel,
    onCancel: () -> Unit,
    onSave: (String) -> Unit
) {
    val screenshot by viewModel.screenshot.collectAsState()
    val cropRect by viewModel.cropRect.collectAsState()
    val showNameDialog by viewModel.showNameDialog.collectAsState()
    val templateName by viewModel.templateName.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val selectedGroupId by viewModel.selectedGroupId.collectAsState()
    val savedTemplateId by viewModel.savedTemplateId.collectAsState()
    val error by viewModel.error.collectAsState()
    val isQuickCaptureMode by viewModel.isQuickCaptureMode.collectAsState()
    val quickCaptureSize by viewModel.quickCaptureSize.collectAsState()
    
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    
    // Show error snackbar
    LaunchedEffect(error) {
        error?.let { msg ->
            snackbarHostState.showSnackbar(
                message = msg,
                duration = SnackbarDuration.Short
            )
            viewModel.clearError()
        }
    }
    
    // Remember CropOverlayView reference across recompositions
    val cropOverlayViewRef = remember { mutableStateOf<CropOverlayView?>(null) }
    
    Box(modifier = Modifier.fillMaxSize()) {
        // Screenshot overlay with crop UI
        screenshot?.let { bitmap ->
            AndroidView(
                factory = { context ->
                    CropOverlayView(context).apply {
                        setScreenshot(bitmap)
                        this.isQuickCaptureMode = isQuickCaptureMode
                        this.quickCaptureSize = quickCaptureSize
                        onCropRectChanged = { rect ->
                            viewModel.updateCropRect(rect)
                        }
                        cropOverlayViewRef.value = this // Store reference
                    }
                },
                update = { view ->
                    view.isQuickCaptureMode = isQuickCaptureMode
                    view.quickCaptureSize = quickCaptureSize
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        
        // Control buttons (Bottom Center)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Cancel button
            FloatingActionButton(
                onClick = onCancel,
                containerColor = MaterialTheme.colorScheme.errorContainer
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.capture_cancel))
            }
            
            Spacer(modifier = Modifier.width(24.dp))

            // Toggle Mode Button
            FloatingActionButton(
                onClick = { viewModel.toggleCaptureMode() },
                containerColor = if (isQuickCaptureMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface
            ) {
                Icon(
                    imageVector = if (isQuickCaptureMode) Icons.Default.TouchApp else Icons.Default.Crop,
                    contentDescription = "Toggle Capture Mode",
                    tint = if (isQuickCaptureMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(24.dp))
            
            // Confirm button
            FloatingActionButton(
                onClick = { viewModel.confirmCrop() },
                containerColor = if (cropRect != null && viewModel.isCropValid()) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                Icon(Icons.Default.Check, contentDescription = stringResource(R.string.capture_confirm))
            }
        }
    }
    
    // Template name dialog with group selection
    if (showNameDialog) {
        TemplateNameDialog(
            initialName = templateName,
            groups = groups,
            selectedGroupId = selectedGroupId,
            onNameChange = { viewModel.updateTemplateName(it) },
            onGroupSelect = { viewModel.selectGroup(it) },
            onSave = {
                val croppedBitmap = cropOverlayViewRef.value?.getCroppedBitmap()
                if (croppedBitmap != null) {
                    viewModel.saveTemplate(croppedBitmap)
                    viewModel.dismissNameDialog()
                } else {
                    timber.log.Timber.e("Failed to get cropped bitmap - view reference is null")
                    viewModel.dismissNameDialog()
                }
            },
            onDismiss = { viewModel.dismissNameDialog() }
        )
    }
    
    // Observe saved template ID to finish activity
    LaunchedEffect(savedTemplateId) {
        savedTemplateId?.let { templateId ->
            onSave(templateId)
        }
    }
}