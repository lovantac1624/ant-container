package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ============================================================================
// HERO SECTION WITH GLOW EFFECT
// ============================================================================

/**
 * Hero section with icon glow effect for detail screens.
 * Creates a visually striking header with animated glow behind the icon.
 */
@Composable
fun GlassHeroWithGlow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        color.copy(alpha = 0.15f),
                        extendedColors.glassSurface.copy(alpha = 0f)
                    )
                )
            )
            .padding(Dimens.Spacing.xl),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Icon with glow effect
            Box(
                contentAlignment = Alignment.Center
            ) {
                // Glow layers (multiple blurred circles)
                GlowEffect(
                    color = color,
                    size = 120.dp,
                    blurRadius = 40.dp
                )
                GlowEffect(
                    color = color,
                    size = 100.dp,
                    blurRadius = 25.dp
                )
                GlowEffect(
                    color = color,
                    size = 80.dp,
                    blurRadius = 15.dp
                )
                
                // Main icon container
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(color),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
            
            // Title
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Subtitle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                badge?.invoke()
            }
        }
    }
}

@Composable
private fun GlowEffect(
    color: Color,
    size: Dp,
    blurRadius: Dp
) {
    Canvas(
        modifier = Modifier
            .size(size)
            .blur(blurRadius)
    ) {
        drawCircle(
            color = color.copy(alpha = 0.4f),
            radius = this.size.minDimension / 2
        )
    }
}

// ============================================================================
// EXPANDABLE DESCRIPTION
// ============================================================================

/**
 * Expandable text component for long descriptions.
 * Shows a truncated preview with "Read more" button.
 */
@Composable
fun ExpandableDescription(
    text: String,
    modifier: Modifier = Modifier,
    collapsedMaxLines: Int = 3,
    expandText: String = "Read more",
    collapseText: String = "Show less"
) {
    var isExpanded by remember { mutableStateOf(false) }
    var hasOverflow by remember { mutableStateOf(false) }
    
    val rotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "expandRotation"
    )
    
    Column(
        modifier = modifier.animateContentSize(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (isExpanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { textLayoutResult ->
                if (!isExpanded) {
                    hasOverflow = textLayoutResult.hasVisualOverflow
                }
            }
        )
        
        if (hasOverflow || isExpanded) {
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            TextButton(
                onClick = { isExpanded = !isExpanded },
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(
                    text = if (isExpanded) collapseText else expandText,
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.size(Dimens.Spacing.xxs))
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(rotation)
                )
            }
        }
    }
}

// ============================================================================
// PARALLAX SCROLL CONTAINER
// ============================================================================

/**
 * Parallax scroll effect container.
 * The header moves at a slower rate than the content for depth effect.
 */
@Composable
fun ParallaxScrollContainer(
    headerContent: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    headerHeight: Dp = 200.dp,
    parallaxRatio: Float = 0.5f,
    content: @Composable () -> Unit
) {
    var scrollOffset by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val headerHeightPx = with(LocalDensity.current) { headerHeight.toPx() }
    
    val draggableState = rememberDraggableState { delta ->
        scrollOffset = (scrollOffset - delta).coerceAtLeast(0f)
    }
    
    Box(
        modifier = modifier
            .fillMaxSize()
            .draggable(
                orientation = Orientation.Vertical,
                state = draggableState
            )
    ) {
        // Parallax header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .graphicsLayer {
                    // Move header at parallax rate
                    translationY = -scrollOffset * parallaxRatio
                    // Fade out as scrolling
                    alpha = 1f - (scrollOffset / headerHeightPx).coerceIn(0f, 1f)
                },
            content = headerContent
        )
        
        // Main content
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, (headerHeightPx - scrollOffset).coerceAtLeast(0f).roundToInt()) }
        ) {
            content()
        }
    }
}

// ============================================================================
// STATS CARDS ROW
// ============================================================================

/**
 * Horizontal row of stat cards for detail screens.
 */
@Composable
fun StatsCardsRow(
    stats: List<StatItem>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        stats.forEach { stat ->
            GlassStatCard(
                stat = stat,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// StatItem is defined in GlassDetailComponents.kt - use that instead

@Composable
fun GlassStatCard(
    stat: StatItem,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    GlassSurface(
        modifier = modifier,
        shape = AppShapes.GlassCard
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = stat.icon,
                contentDescription = null,
                tint = if (stat.iconTint != Color.Unspecified) {
                    stat.iconTint
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(20.dp)
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            Text(
                text = stat.value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Text(
                text = stat.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ============================================================================
// REVIEW CARD
// ============================================================================

/**
 * Glass-styled review card for displaying user reviews.
 */
@Composable
fun GlassReviewCard(
    authorName: String,
    rating: Float,
    reviewText: String,
    timeAgo: String,
    modifier: Modifier = Modifier
) {
    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.GlassCard
    ) {
        Column(
            modifier = Modifier.padding(Dimens.Spacing.md)
        ) {
            // Header: Author + Rating
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = authorName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                // Star rating
                Row {
                    repeat(5) { index ->
                        val filled = index < rating
                        Text(
                            text = "★",
                            color = if (filled) {
                                Color(0xFFFFC107)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Review text
            Text(
                text = reviewText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Time ago
            Text(
                text = timeAgo,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
