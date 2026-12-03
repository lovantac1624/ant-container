package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.ExtendedColors
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * GlassGalleryCard - Modern glassmorphism gallery card component
 * 
 * Features:
 * - Large preview area with gradient fallback
 * - Category badge overlay
 * - Author avatar with name
 * - Stats row (rating, downloads, macro count)
 * - Press animation with scale
 * - Featured badge support
 * 
 * @param name Group name
 * @param description Short description
 * @param authorName Author's display name
 * @param categoryName Category label
 * @param categoryColor Category accent color
 * @param rating Average rating (0-5)
 * @param ratingCount Number of ratings
 * @param downloadCount Number of downloads
 * @param macroCount Number of macros in group
 * @param templateCount Number of templates in group
 * @param isFeatured Whether this is a featured group
 * @param previewImage Optional preview image composable
 * @param onClick Click handler
 * @param modifier Modifier for the card
 */
@Composable
fun GlassGalleryCard(
    name: String,
    description: String?,
    authorName: String,
    categoryName: String,
    categoryColor: Color = MaterialTheme.colorScheme.primary,
    rating: Float = 0f,
    ratingCount: Int = 0,
    downloadCount: Int = 0,
    macroCount: Int = 0,
    templateCount: Int = 0,
    isFeatured: Boolean = false,
    previewImage: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    // Press animation
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "GalleryCardScale"
    )
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    Surface(
        modifier = modifier
            .width(Dimens.Card.galleryCardWidth)
            .scale(scale)
            .shadow(
                elevation = Dimens.Elevation.sm,
                shape = AppShapes.GalleryCard,
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.3f)
                           else categoryColor.copy(alpha = 0.15f)
            ),
        shape = AppShapes.GalleryCard,
        color = glassColor
    ) {
        Column(
            modifier = Modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
        ) {
            // Preview Image / Gradient Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            ) {
                // Background gradient fallback
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    categoryColor.copy(alpha = 0.8f),
                                    categoryColor.copy(alpha = 0.4f)
                                )
                            )
                        )
                )
                
                // Preview image if provided
                previewImage?.invoke()
                
                // Category Badge (bottom-left overlay)
                CategoryBadge(
                    categoryName = categoryName,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                )
                
                // Featured Badge (top-right overlay)
                if (isFeatured) {
                    FeaturedBadge(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
            }
            
            // Content Area
            Column(
                modifier = Modifier.padding(Dimens.Spacing.sm)
            ) {
                // Group Name
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                
                // Description
                if (!description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                
                // Stats Row
                StatsRow(
                    rating = rating,
                    ratingCount = ratingCount,
                    downloadCount = downloadCount,
                    macroCount = macroCount
                )
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                
                // Author Row
                AuthorRow(authorName = authorName)
            }
        }
    }
}

/**
 * Category badge overlay component
 */
@Composable
private fun CategoryBadge(
    categoryName: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.6f)
    ) {
        Text(
            text = categoryName,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Featured badge component
 */
@Composable
private fun FeaturedBadge(
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = "Featured",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}

/**
 * Stats row showing rating and downloads
 */
@Composable
private fun StatsRow(
    rating: Float,
    ratingCount: Int,
    downloadCount: Int,
    macroCount: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Rating
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = Color(0xFFFFC107), // Amber
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = if (ratingCount > 0) String.format("%.1f", rating) else "-",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        
        // Separator
        Text(
            text = "•",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        
        // Downloads
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = formatCount(downloadCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        
        // Separator
        Text(
            text = "•",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        
        // Macro count
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = macroCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Author row with avatar placeholder
 */
@Composable
private fun AuthorRow(
    authorName: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        // Avatar placeholder
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = authorName.take(1).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        
        Text(
            text = "by @$authorName",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Format large numbers for display (e.g., 1234 -> 1.2K)
 */
private fun formatCount(count: Int): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}

/**
 * Large Featured Gallery Card for carousel/hero sections
 */
@Composable
fun FeaturedGlassGalleryCard(
    name: String,
    description: String?,
    authorName: String,
    categoryName: String,
    categoryColor: Color = MaterialTheme.colorScheme.primary,
    rating: Float = 0f,
    ratingCount: Int = 0,
    downloadCount: Int = 0,
    macroCount: Int = 0,
    previewImage: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "FeaturedCardScale"
    )
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .scale(scale)
            .shadow(
                elevation = Dimens.Elevation.md,
                shape = RoundedCornerShape(20.dp),
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.4f)
                           else categoryColor.copy(alpha = 0.2f)
            ),
        shape = RoundedCornerShape(20.dp),
        color = glassColor
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
        ) {
            // Background gradient
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                categoryColor.copy(alpha = 0.3f),
                                categoryColor.copy(alpha = 0.1f)
                            )
                        )
                    )
            )
            
            // Preview image area (right side)
            previewImage?.let {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 16.dp)
                        .size(120.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    categoryColor.copy(alpha = 0.6f),
                                    categoryColor.copy(alpha = 0.3f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
            
            // Content (left side)
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(Dimens.Spacing.md)
                    .fillMaxWidth(0.6f)
            ) {
                // Featured badge
                FeaturedBadge()
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                
                // Name
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                
                // Description
                if (!description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
                
                // Stats
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Rating
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (ratingCount > 0) String.format("%.1f", rating) else "-",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    
                    // Downloads
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = formatCount(downloadCount),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    
                    // Macros
                    Text(
                        text = "$macroCount macros",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                
                // Author
                AuthorRow(authorName = authorName)
            }
        }
    }
}

/**
 * Compact Gallery Card for grid layouts
 */
@Composable
fun CompactGlassGalleryCard(
    name: String,
    categoryColor: Color = MaterialTheme.colorScheme.primary,
    rating: Float = 0f,
    downloadCount: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "CompactGalleryScale"
    )
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    
    Surface(
        modifier = modifier
            .size(120.dp)
            .scale(scale),
        shape = RoundedCornerShape(12.dp),
        color = glassColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
        ) {
            // Top gradient area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                categoryColor.copy(alpha = 0.7f),
                                categoryColor.copy(alpha = 0.4f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            
            // Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing.xs)
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFC107),
                        modifier = Modifier.size(10.dp)
                    )
                    Text(
                        text = if (rating > 0) String.format("%.1f", rating) else "-",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${formatCount(downloadCount)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
