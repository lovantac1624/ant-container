package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Games
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.ExtendedColors
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * Category data class for category chips
 */
data class CategoryItem(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val color: Color,
    val count: Int = 0
)

/**
 * CategoryCarousel - Horizontal scrolling category chips
 * 
 * Features:
 * - Glass-styled category chips
 * - Icon + label layout
 * - Selection state with animation
 * - Horizontal scroll with LazyRow
 * 
 * @param categories List of category items
 * @param selectedCategoryId Currently selected category ID (null for "All")
 * @param onCategorySelected Callback when category is selected
 * @param modifier Modifier for the carousel
 */
@Composable
fun CategoryCarousel(
    categories: List<CategoryItem>,
    selectedCategoryId: String?,
    onCategorySelected: (String?) -> Unit,
    showAllOption: Boolean = true,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs),
        contentPadding = PaddingValues(horizontal = Dimens.Spacing.md)
    ) {
        // "All" chip
        if (showAllOption) {
            item {
                CategoryChip(
                    icon = Icons.Default.Star,
                    label = "All",
                    color = MaterialTheme.colorScheme.primary,
                    isSelected = selectedCategoryId == null,
                    onClick = { onCategorySelected(null) }
                )
            }
        }
        
        // Category chips
        items(categories, key = { it.id }) { category ->
            CategoryChip(
                icon = category.icon,
                label = category.name,
                color = category.color,
                count = category.count,
                isSelected = selectedCategoryId == category.id,
                onClick = { onCategorySelected(category.id) }
            )
        }
    }
}

/**
 * Individual category chip component
 */
@Composable
fun CategoryChip(
    icon: ImageVector,
    label: String,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    count: Int = 0,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    // Animations
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "ChipScale"
    )
    
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) {
            color.copy(alpha = 0.2f)
        } else {
            extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f)
        },
        label = "ChipBgColor"
    )
    
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            color.copy(alpha = 0.5f)
        } else {
            extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha * 0.5f)
        },
        label = "ChipBorderColor"
    )
    
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) color else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "ChipContentColor"
    )
    
    Surface(
        modifier = modifier.scale(scale),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Icon
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            
            // Label
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor
            )
            
            // Count badge (optional)
            if (count > 0) {
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) color.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Compact category chip (icon only)
 */
@Composable
fun CompactCategoryChip(
    icon: ImageVector,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "CompactChipScale"
    )
    
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) color else Color.Transparent,
        label = "CompactChipBgColor"
    )
    
    Box(
        modifier = modifier
            .scale(scale)
            .size(48.dp)
            .clip(CircleShape)
            .background(backgroundColor.copy(alpha = if (isSelected) 1f else 0.1f))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isSelected) Color.White else color,
            modifier = Modifier.size(24.dp)
        )
    }
}

/**
 * Section header for gallery sections (Featured, Popular, etc.)
 */
@Composable
fun GallerySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Spacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Section title with decorative line
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
        ) {
            // Decorative line
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.tertiary
                            )
                        )
                    )
            )
            
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        
        // Action button
        if (actionText != null && onActionClick != null) {
            Text(
                text = actionText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onActionClick)
            )
        }
    }
}

/**
 * Sort dropdown for gallery sorting options
 */
@Composable
fun GallerySortSelector(
    currentSort: String,
    onSortChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.5f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha * 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .clickable { /* Open dropdown */ }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Sort:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = Color(0xFFFFC107),
                modifier = Modifier.size(14.dp)
            )
            
            Text(
                text = currentSort,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Predefined category colors matching the design system
 */
object CategoryColors {
    val Gaming = Color(0xFFEF4444) // Red
    val Apps = Color(0xFF3B82F6) // Blue
    val Automation = Color(0xFF22C55E) // Green
    val Creative = Color(0xFF8B5CF6) // Violet
    val Productivity = Color(0xFFF59E0B) // Amber
    val Social = Color(0xFFEC4899) // Pink
    val Utility = Color(0xFF14B8A6) // Teal
    val Other = Color(0xFF6B7280) // Gray
    
    /**
     * Get color by category name
     */
    fun getColor(categoryName: String): Color {
        return when (categoryName.lowercase()) {
            "gaming", "games" -> Gaming
            "apps", "applications" -> Apps
            "automation", "auto" -> Automation
            "creative", "art" -> Creative
            "productivity", "work" -> Productivity
            "social", "communication" -> Social
            "utility", "tools" -> Utility
            else -> Other
        }
    }
}

/**
 * Predefined category icons
 */
object CategoryIcons {
    val Gaming = Icons.Default.Games
    val Apps = Icons.Default.Apps
    val Automation = Icons.Default.Build
    val Creative = Icons.Default.Palette
    val Productivity = Icons.Default.Work
    val Social = Icons.Default.Favorite
    val Utility = Icons.Default.Build
    val Other = Icons.Default.Category
    
    /**
     * Get icon by category name
     */
    fun getIcon(categoryName: String): ImageVector {
        return when (categoryName.lowercase()) {
            "gaming", "games" -> Gaming
            "apps", "applications" -> Apps
            "automation", "auto" -> Automation
            "creative", "art" -> Creative
            "productivity", "work" -> Productivity
            "social", "communication" -> Social
            "utility", "tools" -> Utility
            else -> Other
        }
    }
}
