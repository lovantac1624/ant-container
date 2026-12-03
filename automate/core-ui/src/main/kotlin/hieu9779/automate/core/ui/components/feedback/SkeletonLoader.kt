package hieu9779.automate.core.ui.components.feedback

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

/**
 * Base Skeleton Loader with shimmer effect
 * 
 * Creates a placeholder with animated shimmer gradient that indicates loading state.
 * 
 * @param modifier Modifier for the skeleton
 * @param shape Shape of the skeleton
 */
@Composable
fun SkeletonLoader(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Skeleton
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    val shimmerColors = listOf(
        extendedColors.shimmerBase,
        extendedColors.shimmerHighlight,
        extendedColors.shimmerBase,
    )
    
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnimation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = AnimationDuration.Shimmer,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerTranslate"
    )
    
    val brush = Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translateAnimation - 500f, 0f),
        end = Offset(translateAnimation, 0f)
    )
    
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

/**
 * Skeleton for text lines
 */
@Composable
fun SkeletonText(
    modifier: Modifier = Modifier,
    width: Dp = 100.dp,
    height: Dp = 16.dp
) {
    SkeletonLoader(
        modifier = modifier
            .width(width)
            .height(height),
        shape = AppShapes.SkeletonText
    )
}

/**
 * Skeleton for circular avatars
 */
@Composable
fun SkeletonAvatar(
    modifier: Modifier = Modifier,
    size: Dp = Dimens.Component.avatarMedium
) {
    SkeletonLoader(
        modifier = modifier.size(size),
        shape = CircleShape
    )
}

/**
 * Skeleton for rectangular images
 */
@Composable
fun SkeletonImage(
    modifier: Modifier = Modifier,
    width: Dp = 120.dp,
    height: Dp = 80.dp,
    shape: Shape = AppShapes.Image
) {
    SkeletonLoader(
        modifier = modifier
            .width(width)
            .height(height),
        shape = shape
    )
}

/**
 * Skeleton for icon placeholders
 */
@Composable
fun SkeletonIcon(
    modifier: Modifier = Modifier,
    size: Dp = Dimens.Icon.md
) {
    SkeletonLoader(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(4.dp)
    )
}

// ============================================================================
// COMPONENT SKELETONS
// ============================================================================

/**
 * Skeleton placeholder for GlassMacroCard
 * Matches the layout of the actual GlassMacroCard component with glass styling
 */
@Composable
fun SkeletonMacroCard(
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(AppShapes.MacroCard)
            .background(extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f))
            .padding(Dimens.Spacing.md)
    ) {
        Column {
            // Top row: Icon, Name, Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Icon skeleton (48x48 rounded)
                SkeletonLoader(
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(12.dp)
                )
                
                Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
                
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    // Title skeleton
                    SkeletonText(
                        width = 140.dp,
                        height = 18.dp
                    )
                    
                    Spacer(modifier = Modifier.height(6.dp))
                    
                    // Subtitle skeleton (action count + modified time)
                    SkeletonText(
                        width = 120.dp,
                        height = 14.dp
                    )
                }
                
                // Action buttons skeleton
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xxs)
                ) {
                    SkeletonIcon(size = 24.dp)
                    SkeletonIcon(size = 24.dp)
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Divider skeleton
            SkeletonLoader(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp),
                shape = RoundedCornerShape(0.dp)
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Bottom row: Progress, Status, Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // Progress bar skeleton
                    SkeletonLoader(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        shape = RoundedCornerShape(2.dp)
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                    
                    // Status text skeleton
                    SkeletonText(
                        width = 80.dp,
                        height = 12.dp
                    )
                }
                
                Spacer(modifier = Modifier.width(Dimens.Spacing.md))
                
                // Toggle skeleton
                SkeletonLoader(
                    modifier = Modifier
                        .width(48.dp)
                        .height(24.dp),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }
    }
}

/**
 * Skeleton placeholder for GlassGalleryCard
 * Matches the layout of the actual GlassGalleryCard component with glass styling
 */
@Composable
fun SkeletonGalleryCard(
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Column(
        modifier = modifier
            .width(Dimens.Card.galleryCardWidth)
            .clip(AppShapes.GalleryCard)
            .background(extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f))
    ) {
        // Image/Preview skeleton with category badge overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
        ) {
            SkeletonLoader(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp
                )
            )
            
            // Category badge skeleton
            SkeletonLoader(
                modifier = Modifier
                    .padding(8.dp)
                    .align(Alignment.BottomStart)
                    .width(50.dp)
                    .height(20.dp),
                shape = RoundedCornerShape(6.dp)
            )
        }
        
        Column(
            modifier = Modifier.padding(Dimens.Spacing.sm)
        ) {
            // Title skeleton
            SkeletonText(
                width = 120.dp,
                height = 16.dp
            )
            
            Spacer(modifier = Modifier.height(4.dp))
            
            // Description skeleton (2 lines)
            SkeletonText(
                width = 140.dp,
                height = 12.dp
            )
            Spacer(modifier = Modifier.height(2.dp))
            SkeletonText(
                width = 100.dp,
                height = 12.dp
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Stats row skeleton (rating, downloads, macros)
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonLoader(
                    modifier = Modifier.size(12.dp),
                    shape = CircleShape
                )
                SkeletonText(width = 20.dp, height = 10.dp)
                SkeletonText(width = 8.dp, height = 8.dp) // dot
                SkeletonText(width = 24.dp, height = 10.dp)
                SkeletonText(width = 8.dp, height = 8.dp) // dot
                SkeletonText(width = 16.dp, height = 10.dp)
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Author row skeleton
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
            ) {
                SkeletonAvatar(size = 20.dp)
                SkeletonText(
                    width = 70.dp,
                    height = 12.dp
                )
            }
        }
    }
}

/**
 * Skeleton for FeaturedGlassGalleryCard (large hero card)
 */
@Composable
fun SkeletonFeaturedGalleryCard(
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f))
    ) {
        // Content skeleton (left side)
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(Dimens.Spacing.md)
                .fillMaxWidth(0.6f)
        ) {
            // Featured badge skeleton
            SkeletonLoader(
                modifier = Modifier
                    .width(60.dp)
                    .height(20.dp),
                shape = RoundedCornerShape(6.dp)
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Title skeleton
            SkeletonText(width = 150.dp, height = 22.dp)
            
            Spacer(modifier = Modifier.height(6.dp))
            
            // Description skeleton
            SkeletonText(width = 180.dp, height = 14.dp)
            Spacer(modifier = Modifier.height(2.dp))
            SkeletonText(width = 140.dp, height = 14.dp)
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Stats row skeleton
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.md)
            ) {
                SkeletonText(width = 40.dp, height = 16.dp)
                SkeletonText(width = 40.dp, height = 16.dp)
                SkeletonText(width = 60.dp, height = 16.dp)
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
            
            // Author skeleton
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
            ) {
                SkeletonAvatar(size = 20.dp)
                SkeletonText(width = 80.dp, height = 12.dp)
            }
        }
        
        // Preview image skeleton (right side)
        SkeletonLoader(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(120.dp),
            shape = RoundedCornerShape(16.dp)
        )
    }
}

/**
 * Skeleton for CategoryChip
 */
@Composable
fun SkeletonCategoryChip(
    modifier: Modifier = Modifier
) {
    SkeletonLoader(
        modifier = modifier
            .width(80.dp)
            .height(36.dp),
        shape = RoundedCornerShape(12.dp)
    )
}

/**
 * Skeleton for CategoryCarousel (multiple chips)
 */
@Composable
fun SkeletonCategoryCarousel(
    modifier: Modifier = Modifier,
    chipCount: Int = 5
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        repeat(chipCount) { index ->
            SkeletonCategoryChip(
                modifier = Modifier.width(if (index == 0) 60.dp else 80.dp)
            )
        }
    }
}

/**
 * Skeleton placeholder for TemplateCard
 */
@Composable
fun SkeletonTemplateCard(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(Dimens.Card.templateCardWidth)
            .clip(AppShapes.TemplateCard)
            .background(AutoMateTheme.extendedColors.shimmerBase.copy(alpha = 0.3f))
    ) {
        // Image skeleton
        SkeletonLoader(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp),
            shape = RoundedCornerShape(
                topStart = 12.dp,
                topEnd = 12.dp,
                bottomStart = 0.dp,
                bottomEnd = 0.dp
            )
        )
        
        Column(
            modifier = Modifier.padding(Dimens.Spacing.xs)
        ) {
            // Name skeleton
            SkeletonText(
                width = 80.dp,
                height = 14.dp
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.xxs))
            
            // Size skeleton
            SkeletonText(
                width = 50.dp,
                height = 10.dp
            )
        }
    }
}

/**
 * Skeleton placeholder for GlassGroupHeader
 * Matches the layout of the actual GlassGroupHeader component with glass styling
 */
@Composable
fun SkeletonGroupHeader(
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f))
            .padding(horizontal = Dimens.Spacing.sm, vertical = Dimens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Expand icon skeleton
        SkeletonIcon(size = 24.dp)
        
        Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
        
        // Group icon skeleton (circular)
        SkeletonLoader(
            modifier = Modifier.size(36.dp),
            shape = CircleShape
        )
        
        Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
        
        // Group name and info column
        Column(modifier = Modifier.weight(1f)) {
            // Group name skeleton
            SkeletonText(
                width = 120.dp,
                height = 16.dp
            )
            
            Spacer(modifier = Modifier.height(4.dp))
            
            // Optional: imported badge skeleton
            SkeletonText(
                width = 80.dp,
                height = 12.dp
            )
        }
        
        // Macro count badge skeleton
        SkeletonLoader(
            modifier = Modifier
                .width(36.dp)
                .height(24.dp),
            shape = RoundedCornerShape(12.dp)
        )
        
        Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
        
        // Menu icon skeleton
        SkeletonIcon(size = 20.dp)
    }
}

/**
 * Skeleton placeholder for Settings item
 */
@Composable
fun SkeletonSettingsItem(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = Dimens.Spacing.md,
                vertical = Dimens.Spacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Icon skeleton
        SkeletonIcon(size = 24.dp)
        
        Spacer(modifier = Modifier.width(Dimens.Spacing.md))
        
        // Text skeleton
        SkeletonText(
            width = 140.dp,
            height = 16.dp
        )
        
        Spacer(modifier = Modifier.weight(1f))
        
        // Action skeleton (chevron or toggle)
        SkeletonIcon(size = 20.dp)
    }
}

/**
 * Skeleton placeholder for Stats Card
 */
@Composable
fun SkeletonStatsCard(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .size(Dimens.Card.statsCardWidth, Dimens.Card.statsCardHeight)
            .clip(AppShapes.StatsCard)
            .background(AutoMateTheme.extendedColors.shimmerBase.copy(alpha = 0.3f))
            .padding(Dimens.Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Icon skeleton
        SkeletonIcon(size = 24.dp)
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
        
        // Value skeleton
        SkeletonText(
            width = 40.dp,
            height = 18.dp
        )
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.xxs))
        
        // Label skeleton
        SkeletonText(
            width = 50.dp,
            height = 12.dp
        )
    }
}

// ============================================================================
// LIST SKELETONS
// ============================================================================

/**
 * Multiple skeleton macro cards in a column
 */
@Composable
fun SkeletonMacroList(
    modifier: Modifier = Modifier,
    count: Int = 5
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        repeat(count) {
            SkeletonMacroCard()
        }
    }
}

/**
 * Multiple skeleton gallery cards in a row (for horizontal scroll)
 */
@Composable
fun SkeletonGalleryRow(
    modifier: Modifier = Modifier,
    count: Int = 3
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        repeat(count) {
            SkeletonGalleryCard()
        }
    }
}

/**
 * Multiple skeleton template cards in a grid pattern
 */
@Composable
fun SkeletonTemplateGrid(
    modifier: Modifier = Modifier,
    columns: Int = 3,
    rows: Int = 2
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        repeat(rows) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
            ) {
                repeat(columns) {
                    SkeletonTemplateCard()
                }
            }
        }
    }
}

/**
 * Skeleton for stats row (4 cards)
 */
@Composable
fun SkeletonStatsRow(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        repeat(4) {
            SkeletonStatsCard()
        }
    }
}
