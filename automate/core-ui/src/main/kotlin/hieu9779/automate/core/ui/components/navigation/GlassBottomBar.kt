package hieu9779.automate.core.ui.components.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationSpring
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

// ============================================================================
// GLASS BOTTOM BAR
// ============================================================================

/**
 * Navigation item data for GlassBottomBar
 */
data class GlassBottomBarItem(
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
    val label: String,
    val route: String,
    val badge: Int? = null // Optional badge count
)

/**
 * Glass Bottom Navigation Bar
 * 
 * Features:
 * - Frosted glass background effect
 * - Animated selection indicator
 * - Icon scale animation on selection
 * - Badge support
 * - Safe area padding for gesture navigation
 * 
 * @param items List of navigation items
 * @param selectedRoute Currently selected route
 * @param onItemSelected Callback when item is selected
 * @param modifier Modifier
 */
@Composable
fun GlassBottomBar(
    items: List<GlassBottomBarItem>,
    selectedRoute: String,
    onItemSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val backgroundColor = extendedColors.glassSurface.copy(
        alpha = if (isDarkTheme) 0.75f else 0.85f
    )
    
    val borderColor = extendedColors.glassBorder.copy(
        alpha = extendedColors.glassBorderAlpha
    )
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .drawBehind {
                // Top border with gradient
                val borderHeight = 1.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            borderColor.copy(alpha = 0f),
                            borderColor,
                            borderColor,
                            borderColor.copy(alpha = 0f)
                        )
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = borderHeight
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.Component.bottomBarHeight)
                .padding(horizontal = Dimens.Spacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                GlassBottomBarItemView(
                    item = item,
                    isSelected = item.route == selectedRoute,
                    onClick = { onItemSelected(item.route) }
                )
            }
        }
        
        // Navigation bar safe area padding
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        )
    }
}

/**
 * Individual bottom bar item view
 */
@Composable
private fun RowScope.GlassBottomBarItemView(
    item: GlassBottomBarItem,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    
    // Animations
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.1f else 1f,
        animationSpec = spring(
            dampingRatio = AnimationSpring.Spec.DampingRatioDefault,
            stiffness = AnimationSpring.Spec.StiffnessDefault
        ),
        label = "BottomBarItemScale"
    )
    
    val iconColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "BottomBarItemColor"
    )
    
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "BottomBarLabelColor"
    )
    
    val indicatorWidth by animateDpAsState(
        targetValue = if (isSelected) 48.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = AnimationSpring.Spec.DampingRatioDefault,
            stiffness = AnimationSpring.Spec.StiffnessDefault
        ),
        label = "BottomBarIndicatorWidth"
    )
    
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 40.dp),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = Dimens.Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Selection indicator + Icon container
        Box(
            contentAlignment = Alignment.Center
        ) {
            // Selection indicator pill
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(width = indicatorWidth, height = 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        )
                )
            }
            
            // Icon with badge
            Box(
                modifier = Modifier.scale(scale),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) item.selectedIcon else item.icon,
                    contentDescription = item.label,
                    tint = iconColor,
                    modifier = Modifier.size(Dimens.Icon.md)
                )
                
                // Badge
                if (item.badge != null && item.badge > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 8.dp, y = (-4).dp)
                            .size(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.error),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (item.badge > 9) "9+" else item.badge.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onError,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.xxs))
        
        // Label
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

// ============================================================================
// COMPACT BOTTOM BAR (Icon Only)
// ============================================================================

/**
 * Compact Glass Bottom Bar with icons only
 */
@Composable
fun CompactGlassBottomBar(
    items: List<GlassBottomBarItem>,
    selectedRoute: String,
    onItemSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val backgroundColor = extendedColors.glassSurface.copy(
        alpha = if (isDarkTheme) 0.75f else 0.85f
    )
    
    val borderColor = extendedColors.glassBorder.copy(
        alpha = extendedColors.glassBorderAlpha
    )
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .drawBehind {
                val borderHeight = 1.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            borderColor.copy(alpha = 0f),
                            borderColor,
                            borderColor,
                            borderColor.copy(alpha = 0f)
                        )
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = borderHeight
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = Dimens.Spacing.md),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                CompactBottomBarItemView(
                    item = item,
                    isSelected = item.route == selectedRoute,
                    onClick = { onItemSelected(item.route) }
                )
            }
        }
        
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        )
    }
}

@Composable
private fun RowScope.CompactBottomBarItemView(
    item: GlassBottomBarItem,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.15f else 1f,
        animationSpec = spring(
            dampingRatio = AnimationSpring.Spec.DampingRatioDefault,
            stiffness = AnimationSpring.Spec.StiffnessDefault
        ),
        label = "CompactBottomBarItemScale"
    )
    
    val iconColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "CompactBottomBarItemColor"
    )
    
    Box(
        modifier = Modifier
            .weight(1f)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 28.dp),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(Dimens.Spacing.sm),
        contentAlignment = Alignment.Center
    ) {
        // Selection dot indicator
        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 12.dp)
                    .size(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        
        // Icon with badge
        Box(
            modifier = Modifier.scale(scale),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isSelected) item.selectedIcon else item.icon,
                contentDescription = item.label,
                tint = iconColor,
                modifier = Modifier.size(Dimens.Icon.md)
            )
            
            if (item.badge != null && item.badge > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .size(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.error)
                )
            }
        }
    }
}
