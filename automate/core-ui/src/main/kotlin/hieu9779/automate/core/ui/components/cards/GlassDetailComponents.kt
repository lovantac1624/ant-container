package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * Glass Hero Section for Detail Screens
 * 
 * Features large icon with glow effect and gradient background.
 * Used at the top of detail screens for visual impact.
 */
@Composable
fun GlassHeroSection(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    isVerified: Boolean = false
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
    ) {
        // Gradient background
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            iconColor.copy(alpha = 0.3f),
                            iconColor.copy(alpha = 0.1f),
                            Color.Transparent
                        )
                    )
                )
        )
        
        // Content
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Icon with glow
            Box(contentAlignment = Alignment.Center) {
                // Glow effect
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .blur(40.dp)
                        .background(
                            color = iconColor.copy(alpha = 0.5f),
                            shape = CircleShape
                        )
                )
                
                // Icon container
                Surface(
                    modifier = Modifier.size(80.dp),
                    shape = CircleShape,
                    color = iconColor.copy(alpha = 0.2f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .border(
                                width = 2.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        iconColor.copy(alpha = 0.6f),
                                        iconColor.copy(alpha = 0.2f)
                                    )
                                ),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.md))
            
            // Title
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xxs))
            
            // Subtitle with optional verified badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                if (isVerified) {
                    Spacer(modifier = Modifier.width(Dimens.Spacing.xxs))
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Verified",
                        tint = extendedColors.warning,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            
            // Badge
            badge?.let {
                Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                Surface(
                    shape = RoundedCornerShape(Dimens.Corner.full),
                    color = extendedColors.success.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.success,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(
                            horizontal = Dimens.Spacing.sm,
                            vertical = Dimens.Spacing.xxs
                        )
                    )
                }
            }
        }
    }
}

/**
 * Glass Stats Card for displaying metrics
 * 
 * Used in a row to show statistics like rating, downloads, count.
 */
@Composable
fun GlassStatsCard(
    value: String,
    label: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "scale"
    )
    
    Surface(
        modifier = modifier
            .scale(scale)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        onClick = onClick,
                        onClickLabel = label
                    )
                } else Modifier
            ),
        shape = AppShapes.GlassCard,
        color = extendedColors.glassSurface
    ) {
        Column(
            modifier = Modifier
                .padding(Dimens.Spacing.md)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            extendedColors.glassBorder,
                            extendedColors.glassBorder.copy(alpha = 0.3f)
                        )
                    ),
                    shape = AppShapes.GlassCard
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Glass Stats Row - displays multiple stats in a horizontal layout
 */
@Composable
fun GlassStatsRow(
    stats: List<StatItem>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        stats.forEach { stat ->
            GlassStatsCard(
                value = stat.value,
                label = stat.label,
                icon = stat.icon,
                iconTint = stat.iconTint,
                onClick = stat.onClick,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Data class for stat items
 */
data class StatItem(
    val value: String,
    val label: String,
    val icon: ImageVector,
    val iconTint: Color,
    val onClick: (() -> Unit)? = null
)

/**
 * Glass Section Header for detail screens
 */
@Composable
fun GlassDetailSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        
        action?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.Corner.sm))
                    .clickable(enabled = onActionClick != null) { onActionClick?.invoke() }
                    .padding(Dimens.Spacing.xs)
            )
        }
    }
}

/**
 * Glass Tag Chip for categories and tags
 */
@Composable
fun GlassTagChip(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.then(
            if (onClick != null) {
                Modifier.clickable(onClick = onClick)
            } else Modifier
        ),
        shape = RoundedCornerShape(Dimens.Corner.full),
        color = color.copy(alpha = 0.15f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(
                horizontal = Dimens.Spacing.sm,
                vertical = Dimens.Spacing.xxs
            )
        )
    }
}

/**
 * Glass Tag Row with flow layout
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlassTagRow(
    tags: List<String>,
    modifier: Modifier = Modifier,
    tagColor: Color = MaterialTheme.colorScheme.primary,
    onTagClick: ((String) -> Unit)? = null
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        tags.forEach { tag ->
            GlassTagChip(
                text = tag,
                color = tagColor,
                onClick = if (onTagClick != null) {
                    { onTagClick(tag) }
                } else null
            )
        }
    }
}

/**
 * Glass Review Card for displaying user reviews
 */
@Composable
fun GlassReviewCard(
    userName: String,
    rating: Int,
    comment: String?,
    date: String,
    modifier: Modifier = Modifier,
    userAvatar: @Composable (() -> Unit)? = null,
    isVerifiedPurchase: Boolean = false
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.GlassCard,
        color = extendedColors.glassSurface
    ) {
        Column(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            extendedColors.glassBorder,
                            extendedColors.glassBorder.copy(alpha = 0.3f)
                        )
                    ),
                    shape = AppShapes.GlassCard
                )
                .padding(Dimens.Spacing.md)
        ) {
            // Header: User info and rating
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Avatar
                    if (userAvatar != null) {
                        userAvatar()
                        Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                    }
                    
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = userName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            
                            if (isVerifiedPurchase) {
                                Spacer(modifier = Modifier.width(Dimens.Spacing.xxs))
                                Surface(
                                    shape = RoundedCornerShape(Dimens.Corner.xs),
                                    color = extendedColors.success.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "✓ Verified",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.success,
                                        modifier = Modifier.padding(
                                            horizontal = Dimens.Spacing.xxs,
                                            vertical = 2.dp
                                        )
                                    )
                                }
                            }
                        }
                        
                        Text(
                            text = date,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                // Star rating
                Row {
                    repeat(5) { index ->
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = if (index < rating) {
                                extendedColors.warning
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            
            // Comment
            comment?.takeIf { it.isNotBlank() }?.let { text ->
                Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Glass Content Card - generic card for content sections
 */
@Composable
fun GlassContentCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.GlassCard,
        color = extendedColors.glassSurface
    ) {
        Box(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            extendedColors.glassBorder,
                            extendedColors.glassBorder.copy(alpha = 0.3f)
                        )
                    ),
                    shape = AppShapes.GlassCard
                )
                .padding(Dimens.Spacing.md)
        ) {
            content()
        }
    }
}

/**
 * Glass Expandable Description
 */
@Composable
fun GlassExpandableDescription(
    description: String,
    modifier: Modifier = Modifier,
    maxLinesCollapsed: Int = 3
) {
    var isExpanded by remember { mutableStateOf(false) }
    
    Column(modifier = modifier) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (isExpanded) Int.MAX_VALUE else maxLinesCollapsed,
            overflow = TextOverflow.Ellipsis
        )
        
        if (description.length > 150) {
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            Text(
                text = if (isExpanded) "Show less" else "Read more",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.Corner.sm))
                    .clickable { isExpanded = !isExpanded }
                    .padding(Dimens.Spacing.xxs)
            )
        }
    }
}

/**
 * Glass Macro List Item - compact item for macro listing in detail
 */
@Composable
fun GlassMacroListItem(
    name: String,
    icon: ImageVector,
    iconColor: Color,
    modifier: Modifier = Modifier,
    isMainMacro: Boolean = false,
    actionCount: Int? = null,
    onClick: (() -> Unit)? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "scale"
    )
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else Modifier
            ),
        shape = AppShapes.Small,
        color = if (isMainMacro) {
            extendedColors.glassSurface.copy(alpha = 0.8f)
        } else {
            Color.Transparent
        }
    ) {
        Row(
            modifier = Modifier
                .then(
                    if (isMainMacro) {
                        Modifier
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    )
                                ),
                                shape = AppShapes.Small
                            )
                    } else Modifier
                )
                .padding(Dimens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            Surface(
                shape = CircleShape,
                color = iconColor.copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            // Name
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isMainMacro) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            
            // Action count or main badge
            if (isMainMacro) {
                Surface(
                    shape = RoundedCornerShape(Dimens.Corner.xs),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = "★ Main",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(
                            horizontal = Dimens.Spacing.xs,
                            vertical = 2.dp
                        )
                    )
                }
            } else if (actionCount != null) {
                Text(
                    text = "$actionCount actions",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Glass Sticky Bottom CTA
 */
@Composable
fun GlassStickyBottomCTA(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(
            topStart = Dimens.Corner.xl,
            topEnd = Dimens.Corner.xl
        ),
        color = extendedColors.glassSurface,
        shadowElevation = 8.dp
    ) {
        Box(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            extendedColors.glassBorder,
                            Color.Transparent
                        )
                    ),
                    shape = RoundedCornerShape(
                        topStart = Dimens.Corner.xl,
                        topEnd = Dimens.Corner.xl
                    )
                )
                .padding(Dimens.Spacing.lg)
        ) {
            content()
        }
    }
}

/**
 * Glass Update Banner
 */
@Composable
fun GlassUpdateBanner(
    currentVersion: Int,
    newVersion: Int,
    modifier: Modifier = Modifier,
    onUpdateClick: () -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.GlassCard,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    ) {
        Row(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        )
                    ),
                    shape = AppShapes.GlassCard
                )
                .clickable(onClick = onUpdateClick)
                .padding(Dimens.Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Update Available",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "v$currentVersion → v$newVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            Surface(
                shape = RoundedCornerShape(Dimens.Corner.full),
                color = MaterialTheme.colorScheme.primary
            ) {
                Text(
                    text = "Update",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(
                        horizontal = Dimens.Spacing.md,
                        vertical = Dimens.Spacing.xs
                    )
                )
            }
        }
    }
}
