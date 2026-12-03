package hieu9779.automate.feature.macro.list.components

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
import hieu9779.automate.feature.macro.R

@Composable
fun EmptyState(
    onCreateMacro: () -> Unit
) {
    GlassEmptyStateIllustration(
        type = EmptyStateType.NO_MACROS,
        modifier = Modifier.fillMaxSize(),
        title = stringResource(R.string.macro_empty_title),
        subtitle = stringResource(R.string.macro_empty_message),
        action = {
            Button(
                onClick = onCreateMacro,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                Text(stringResource(R.string.macro_create_button))
            }
        }
    )
}
