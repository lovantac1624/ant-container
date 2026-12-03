package hieu9779.automate.feature.template.library.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.util.WindowSizeClass
import hieu9779.automate.core.ui.util.rememberWindowInfo

/**
 * Grid layout for displaying templates.
 * 
 * Layout:
 * - Responsive columns: 3 (compact), 4 (medium), 6 (expanded)
 * - 16.dp content padding (edges)
 * - 12.dp spacing between items
 * - Lazy loading for performance
 */
@Composable
fun TemplateGrid(
    templates: List<Template>,
    onTemplateClick: (Template) -> Unit,
    onTemplateDelete: (Template) -> Unit,
    modifier: Modifier = Modifier
) {
    val windowInfo = rememberWindowInfo()
    val gridColumns = when (windowInfo.widthSizeClass) {
        WindowSizeClass.EXPANDED -> 6
        WindowSizeClass.MEDIUM -> 4
        WindowSizeClass.COMPACT -> 3
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns),
        contentPadding = PaddingValues(Dimens.Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
        modifier = modifier
    ) {
        items(
            items = templates,
            key = { template -> template.id }
        ) { template ->
            SwipeableTemplateCard(
                template = template,
                onClick = { onTemplateClick(template) },
                onDelete = { onTemplateDelete(template) }
            )
        }
    }
}
