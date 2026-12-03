package hieu9779.automate.feature.template.library.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.feature.template.R

/**
 * Horizontal scrollable filter chips for filtering templates by group.
 * 
 * Chips:
 * - "All" - shows all templates (selectedGroupId = null)
 * - "Uncategorized" - shows templates without a group (selectedGroupId = "uncategorized")
 * - One chip per group
 */
@Composable
fun GroupFilterChips(
    groups: List<MacroGroup>,
    selectedGroupId: String?,
    onGroupSelected: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = Dimens.Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        // "All" chip - selected when no filter
        FilterChip(
            selected = selectedGroupId == null,
            onClick = { onGroupSelected(null) },
            label = {
                Text(
                    text = stringResource(R.string.template_filter_all),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        )
        
        // "Uncategorized" chip
        FilterChip(
            selected = selectedGroupId == "uncategorized",
            onClick = { onGroupSelected("uncategorized") },
            label = {
                Text(
                    text = stringResource(R.string.template_filter_uncategorized),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        )
        
        // Group chips
        groups.forEach { group ->
            FilterChip(
                selected = selectedGroupId == group.id,
                onClick = { onGroupSelected(group.id) },
                label = {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            )
        }
    }
}
