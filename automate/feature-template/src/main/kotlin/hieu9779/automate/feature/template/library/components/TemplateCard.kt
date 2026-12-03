package hieu9779.automate.feature.template.library.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.ui.theme.Dimens

/**
 * Template card component for grid display.
 * 
 * Layout:
 * - Square aspect ratio (1:1)
 * - Template image fills top area (Coil AsyncImage)
 * - Template name at bottom (1 line, ellipsis)
 * - 2dp elevation
 */
@Composable
fun TemplateCard(
    template: Template,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.aspectRatio(1f), // Square card
        elevation = CardDefaults.cardElevation(defaultElevation = Dimens.Elevation.xs),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        )
    ) {
        Column {
            // Template Image
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(template.imagePath)
                    .crossfade(true) // Smooth image loading
                    .build(),
                contentDescription = template.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f), // Fill remaining space
                contentScale = ContentScale.Crop // Fill entire area
            )
            
            // Template Name
            Text(
                text = template.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                    .padding(Dimens.Spacing.xs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
