package hieu9779.automate.feature.overlay.capture

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import hieu9779.automate.core.ui.components.CropOverlayView
import hieu9779.automate.core.ui.theme.Dimens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

import android.graphics.Rect

import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.TouchApp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth

@Composable
fun CaptureOverlayView(
    screenshot: Bitmap,
    quickCaptureSize: Int = 200,
    onConfirm: (Bitmap, Rect) -> Unit,
    onCancel: () -> Unit
) {
    var isQuickCaptureMode by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        var cropView by remember { mutableStateOf<CropOverlayView?>(null) }

        AndroidView(
            factory = { context ->
                CropOverlayView(context).apply {
                    setScreenshot(screenshot)
                    cropView = this
                }
            },
            update = { view ->
                view.isQuickCaptureMode = isQuickCaptureMode
                view.quickCaptureSize = quickCaptureSize
            },
            modifier = Modifier.fillMaxSize()
        )

        // Action Buttons (Bottom Center)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(Dimens.Spacing.lg),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Cancel Button
            FloatingActionButton(
                onClick = onCancel,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Icon(Icons.Default.Close, contentDescription = "Cancel")
            }

            Spacer(modifier = Modifier.width(Dimens.Spacing.lg))

            // Quick Capture Toggle
            FloatingActionButton(
                onClick = { isQuickCaptureMode = !isQuickCaptureMode },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Icon(
                    imageVector = if (isQuickCaptureMode) Icons.Default.TouchApp else Icons.Default.Crop,
                    contentDescription = if (isQuickCaptureMode) "Switch to Manual Crop" else "Switch to Quick Capture"
                )
            }

            Spacer(modifier = Modifier.width(Dimens.Spacing.lg))

            // Confirm Button
            FloatingActionButton(
                onClick = {
                    val cropped = cropView?.getCroppedBitmap()
                    val rect = cropView?.getCropRect()
                    if (cropped != null && rect != null) {
                        onConfirm(cropped, rect)
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Check, contentDescription = "Confirm")
            }
        }
    }
}
