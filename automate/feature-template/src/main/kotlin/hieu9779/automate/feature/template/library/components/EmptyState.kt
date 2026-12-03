package hieu9779.automate.feature.template.library.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import hieu9779.automate.core.ui.components.EmptyStateType
import hieu9779.automate.core.ui.components.GlassEmptyStateIllustration
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.feature.template.R

/**
 * Empty state shown when no templates exist.
 * Uses GlassEmptyStateIllustration with animated Canvas illustration.
 */
@Composable
fun EmptyState(onCaptureClick: () -> Unit) {
    GlassEmptyStateIllustration(
        type = EmptyStateType.NO_TEMPLATES,
        modifier = Modifier.fillMaxSize(),
        title = stringResource(R.string.template_empty_title),
        subtitle = stringResource(R.string.template_empty_message),
        action = {
            Button(
                onClick = onCaptureClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                Text(stringResource(R.string.template_capture_button))
            }
        }
    )
}
