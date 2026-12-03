package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * Glass-styled Template Card
 * 
 * Displays a template thumbnail with glassmorphism styling.
 * Used in template grid and selection contexts.
 * 
 * @param imagePath Path to the template image
 * @param name Template display name
 * @param onClick Click callback
 * @param modifier Modifier for the card
 * @param isSelected Whether the template is selected (multi-select mode)
 * @param onLongClick Long press callback for selection mode
 * @param dimensions Optional dimension text (e.g., "64x64")
 */
@Composable
fun GlassTemplateCard(
    imagePath: String?,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    dimensions: String? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = when {
            isPressed -> MotionScale.CardPress
            isSelected -> 0.98f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "scale"
    )
    
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            extendedColors.glassBorder
        },
        label = "border"
    )
    
    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .scale(scale)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = { onClick() },
                    onLongPress = { onLongClick?.invoke() }
                )
            },
        shape = AppShapes.TemplateCard,
        color = extendedColors.glassSurface
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            borderColor,
                            borderColor.copy(alpha = 0.3f)
                        )
                    ),
                    shape = AppShapes.TemplateCard
                )
        ) {
            Column {
                // Image area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // Placeholder icon - actual image loading done by feature module wrapper
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(32.dp)
                    )
                    
                    // Selection checkmark
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .padding(Dimens.Spacing.xs)
                                        .size(20.dp)
                                )
                            }
                        }
                    }
                }
                
                // Name area
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extendedColors.glassSurface)
                        .padding(Dimens.Spacing.xs),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    
                    dimensions?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

/**
 * Large Template Preview Card
 * 
 * Full-size preview for template detail or editing context.
 */
@Composable
fun LargeGlassTemplateCard(
    imagePath: String?,
    name: String,
    modifier: Modifier = Modifier,
    dimensions: String? = null,
    onClick: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onMoreOptions: (() -> Unit)? = null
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
        ) {
            // Image preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Placeholder icon - actual image loading done by feature module wrapper
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(64.dp)
                )
            }
            
            // Info row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    dimensions?.let {
                        Spacer(modifier = Modifier.height(Dimens.Spacing.xxs))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                // Actions
                Row {
                    onDelete?.let {
                        IconButton(onClick = it) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    
                    onMoreOptions?.let {
                        IconButton(onClick = it) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Template Grid component with glass styling
 */
@Composable
fun GlassTemplateGrid(
    templates: List<TemplateGridItem>,
    onTemplateClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    isSelectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onTemplateLongClick: ((String) -> Unit)? = null
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier,
        contentPadding = PaddingValues(Dimens.Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
    ) {
        items(
            items = templates,
            key = { it.id }
        ) { template ->
            GlassTemplateCard(
                imagePath = template.imagePath,
                name = template.name,
                onClick = { onTemplateClick(template.id) },
                isSelected = selectedIds.contains(template.id),
                onLongClick = onTemplateLongClick?.let { { it(template.id) } },
                dimensions = template.dimensions
            )
        }
    }
}

/**
 * Data class for template grid items
 */
data class TemplateGridItem(
    val id: String,
    val name: String,
    val imagePath: String?,
    val dimensions: String? = null
)

/**
 * Template Carousel - horizontal scrolling list of templates
 */
@Composable
fun GlassTemplateCarousel(
    templates: List<TemplateGridItem>,
    onTemplateClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    onSeeAllClick: (() -> Unit)? = null
) {
    Column(modifier = modifier) {
        // Header
        if (title != null || onSeeAllClick != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.Spacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                title?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                
                onSeeAllClick?.let {
                    Text(
                        text = "See all",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.Corner.sm))
                            .clickable(onClick = it)
                            .padding(Dimens.Spacing.xs)
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
        }
        
        // Carousel
        LazyRow(
            contentPadding = PaddingValues(horizontal = Dimens.Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
        ) {
            items(
                items = templates,
                key = { it.id }
            ) { template ->
                GlassTemplateCard(
                    imagePath = template.imagePath,
                    name = template.name,
                    onClick = { onTemplateClick(template.id) },
                    dimensions = template.dimensions,
                    modifier = Modifier.size(Dimens.Card.templateCardWidth)
                )
            }
        }
    }
}

/**
 * Template Selection Bar - appears when in selection mode
 */
@Composable
fun TemplateSelectionBar(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(
            topStart = Dimens.Corner.lg,
            topEnd = Dimens.Corner.lg
        ),
        color = extendedColors.glassSurface,
        shadowElevation = 8.dp
    ) {
        Row(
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
                        topStart = Dimens.Corner.lg,
                        topEnd = Dimens.Corner.lg
                    )
                )
                .padding(Dimens.Spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$selectedCount selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)) {
                // Clear selection
                Surface(
                    shape = RoundedCornerShape(Dimens.Corner.full),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clickable(onClick = onClearSelection)
                ) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            horizontal = Dimens.Spacing.md,
                            vertical = Dimens.Spacing.xs
                        )
                    )
                }
                
                // Delete button
                Surface(
                    shape = RoundedCornerShape(Dimens.Corner.full),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.clickable(onClick = onDeleteSelected)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(
                            horizontal = Dimens.Spacing.md,
                            vertical = Dimens.Spacing.xs
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(Dimens.Spacing.xxs))
                        Text(
                            text = "Delete",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

/**
 * Empty Templates State
 */
@Composable
fun EmptyTemplatesState(
    modifier: Modifier = Modifier,
    title: String = "No templates yet",
    description: String = "Capture screenshots to create templates for your macros",
    action: (@Composable () -> Unit)? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Dimens.Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Icon
        Surface(
            shape = CircleShape,
            color = extendedColors.glassSurface,
            modifier = Modifier.size(80.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                extendedColors.glassBorder,
                                extendedColors.glassBorder.copy(alpha = 0.3f)
                            )
                        ),
                        shape = CircleShape
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
        
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        
        Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
        
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        
        action?.let {
            Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
            it()
        }
    }
}
