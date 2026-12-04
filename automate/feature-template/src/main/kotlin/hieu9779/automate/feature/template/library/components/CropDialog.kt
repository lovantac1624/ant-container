package hieu9779.automate.feature.template.library.components

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import hieu9779.automate.core.ui.components.dialogs.HostedDialog
import androidx.compose.ui.window.DialogProperties
import hieu9779.automate.core.ui.components.CropOverlayView

@Composable
fun CropDialog(
    bitmap: Bitmap,
    onConfirm: (Bitmap, Rect) -> Unit,
    onDismiss: () -> Unit
) {
    // Hold reference to view to call getCroppedBitmap
    var cropView: CropOverlayView? = null

    HostedDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, // Full screen
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    CropOverlayView(context).apply {
                        setScreenshot(bitmap)
                        cropView = this
                    }
                }
            )

            // Controls
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Cancel Button (Top Left)
                FloatingActionButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.TopStart),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel")
                }

                // Confirm Button (Bottom Right)
                FloatingActionButton(
                    onClick = {
                        cropView?.let { view ->
                            val cropped = view.getCroppedBitmap()
                            val rect = view.getCropRect()
                            if (cropped != null && rect != null) {
                                onConfirm(cropped, rect)
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomEnd),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Confirm")
                }
            }
        }
    }
}
