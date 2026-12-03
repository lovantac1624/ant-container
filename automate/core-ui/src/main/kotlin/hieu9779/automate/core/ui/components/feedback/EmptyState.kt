package hieu9779.automate.core.ui.components.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import hieu9779.automate.core.ui.components.buttons.PrimaryButton
import hieu9779.automate.core.ui.components.buttons.SecondaryButton
import hieu9779.automate.core.ui.components.buttons.TertiaryButton
import hieu9779.automate.core.ui.theme.Dimens

/**
 * Base Empty State component
 * 
 * Displays when there's no content to show. Includes:
 * - Large icon for visual indication
 * - Title text
 * - Optional description
 * - Optional action button
 * 
 * @param icon Icon to display (use Material Icons or custom)
 * @param title Main message title
 * @param description Optional description text
 * @param modifier Modifier
 * @param iconSize Size of the icon
 * @param iconTint Color of the icon
 * @param action Optional action button composable
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    iconSize: Dp = Dimens.Icon.display,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Dimens.Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = iconTint
        )
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
        
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        
        if (description != null) {
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = Dimens.Spacing.lg)
            )
        }
        
        if (action != null) {
            Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
            action()
        }
    }
}

/**
 * Full-screen empty state wrapper
 */
@Composable
fun EmptyStateFullScreen(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            icon = icon,
            title = title,
            description = description,
            action = action
        )
    }
}

// ============================================================================
// PRESET EMPTY STATES
// ============================================================================

/**
 * Empty state for no macros
 */
@Composable
fun EmptyMacros(
    modifier: Modifier = Modifier,
    onCreateClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.FolderOpen,
        title = "No Macros Yet",
        description = "Create your first macro to start automating tasks",
        modifier = modifier,
        action = if (onCreateClick != null) {
            {
                PrimaryButton(
                    text = "Create Macro",
                    onClick = onCreateClick,
                    icon = Icons.Filled.Add
                )
            }
        } else null
    )
}

/**
 * Empty state for no search results
 */
@Composable
fun EmptySearchResults(
    modifier: Modifier = Modifier,
    query: String = "",
    onClearSearch: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.SearchOff,
        title = "No Results Found",
        description = if (query.isNotEmpty()) {
            "No results for \"$query\". Try different keywords."
        } else {
            "Try adjusting your search or filters"
        },
        modifier = modifier,
        action = if (onClearSearch != null) {
            {
                TertiaryButton(
                    text = "Clear Search",
                    onClick = onClearSearch
                )
            }
        } else null
    )
}

/**
 * Empty state for no templates
 */
@Composable
fun EmptyTemplates(
    modifier: Modifier = Modifier,
    onCaptureClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.Image,
        title = "No Templates",
        description = "Capture screen elements to create image templates for your macros",
        modifier = modifier,
        action = if (onCaptureClick != null) {
            {
                PrimaryButton(
                    text = "Capture Template",
                    onClick = onCaptureClick
                )
            }
        } else null
    )
}

/**
 * Empty state for gallery with no items
 */
@Composable
fun EmptyGallery(
    modifier: Modifier = Modifier,
    onBrowseClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.Search,
        title = "Explore the Gallery",
        description = "Discover macros created by the community",
        modifier = modifier,
        action = if (onBrowseClick != null) {
            {
                PrimaryButton(
                    text = "Browse Gallery",
                    onClick = onBrowseClick
                )
            }
        } else null
    )
}

/**
 * Empty state for no reviews
 */
@Composable
fun EmptyReviews(
    modifier: Modifier = Modifier,
    onWriteReviewClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.RateReview,
        title = "No Reviews Yet",
        description = "Be the first to share your experience",
        modifier = modifier,
        iconSize = Dimens.Icon.xxl,
        action = if (onWriteReviewClick != null) {
            {
                SecondaryButton(
                    text = "Write a Review",
                    onClick = onWriteReviewClick
                )
            }
        } else null
    )
}

// ============================================================================
// ERROR STATES
// ============================================================================

/**
 * Error state for network/loading failures
 */
@Composable
fun ErrorState(
    modifier: Modifier = Modifier,
    title: String = "Something Went Wrong",
    description: String? = "We couldn't load the content. Please try again.",
    onRetryClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.Error,
        title = title,
        description = description,
        modifier = modifier,
        iconTint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
        action = if (onRetryClick != null) {
            {
                SecondaryButton(
                    text = "Try Again",
                    onClick = onRetryClick
                )
            }
        } else null
    )
}

/**
 * Offline state
 */
@Composable
fun OfflineState(
    modifier: Modifier = Modifier,
    onRetryClick: (() -> Unit)? = null
) {
    EmptyState(
        icon = Icons.Outlined.CloudOff,
        title = "You're Offline",
        description = "Check your internet connection and try again",
        modifier = modifier,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        action = if (onRetryClick != null) {
            {
                SecondaryButton(
                    text = "Retry",
                    onClick = onRetryClick
                )
            }
        } else null
    )
}

/**
 * Full-screen error state wrapper
 */
@Composable
fun ErrorStateFullScreen(
    modifier: Modifier = Modifier,
    title: String = "Something Went Wrong",
    description: String? = "We couldn't load the content. Please try again.",
    onRetryClick: (() -> Unit)? = null
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        ErrorState(
            title = title,
            description = description,
            onRetryClick = onRetryClick
        )
    }
}
