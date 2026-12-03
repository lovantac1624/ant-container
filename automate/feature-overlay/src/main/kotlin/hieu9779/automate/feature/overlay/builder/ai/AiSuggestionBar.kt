package hieu9779.automate.feature.overlay.builder.ai

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.Dimens

/**
 * UI component for displaying AI suggestions in the builder.
 * Shows as a horizontal scrolling row of suggestion chips.
 */
@Composable
fun AiSuggestionBar(
    suggestions: List<AiSuggestion>,
    onSuggestionClick: (AiSuggestion) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = suggestions.isNotEmpty(),
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut()
    ) {
        Column(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = Dimens.Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "AI Suggestions",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = Dimens.Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
            ) {
                items(suggestions) { suggestion ->
                    AiSuggestionChip(
                        suggestion = suggestion,
                        onClick = { onSuggestionClick(suggestion) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AiSuggestionChip(
    suggestion: AiSuggestion,
    onClick: () -> Unit
) {
    val icon = suggestionIcon(suggestion.type)

    ElevatedSuggestionChip(
        onClick = onClick,
        label = {
            Text(
                text = suggestion.title,
                style = MaterialTheme.typography.labelMedium
            )
        },
        icon = {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

private fun suggestionIcon(type: SuggestionType): ImageVector = when (type) {
    SuggestionType.ADD_ACTION -> Icons.Default.Add
    SuggestionType.USE_TEMPLATE -> Icons.Default.CameraAlt
    SuggestionType.WRAP_IN_LOOP -> Icons.Default.Loop
    SuggestionType.ADD_ERROR_HANDLING -> Icons.Default.Shield
    SuggestionType.SCREEN_INSIGHT -> Icons.Default.Visibility
    SuggestionType.OPTIMIZE -> Icons.Default.Speed
}
