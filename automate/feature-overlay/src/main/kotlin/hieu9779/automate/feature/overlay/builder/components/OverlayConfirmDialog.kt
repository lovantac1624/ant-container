package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.R as CoreUiR

/**
 * A styled confirmation dialog for the overlay builder.
 * Follows the Glass/Dark theme design system.
 *
 * @deprecated Use [hieu9779.automate.core.ui.components.dialogs.GlassConfirmDialog] instead.
 * This overlay-specific version will be removed in a future release.
 */
@Deprecated(
    message = "Use GlassConfirmDialog from core-ui instead",
    replaceWith = ReplaceWith(
        "GlassConfirmDialog(title, text, onConfirm, onDismiss, confirmText, dismissText, confirmColor)",
        "hieu9779.automate.core.ui.components.dialogs.GlassConfirmDialog"
    )
)
@Composable
fun OverlayConfirmDialog(
    title: String,
    text: @Composable () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(CoreUiR.string.action_confirm),
    dismissText: String = stringResource(CoreUiR.string.action_cancel),
    confirmColor: Color = Color(0xFF6366F1)
) {
    val dialogBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(enabled = true, onClick = {}) // Block clicks
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dialogBackground,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                Spacer(Modifier.height(16.dp))
                text()
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(dismissText, color = Color.White.copy(alpha = 0.6f))
                    }
                    TextButton(onClick = onConfirm) {
                        Text(confirmText, color = confirmColor)
                    }
                }
            }
        }
    }
}
