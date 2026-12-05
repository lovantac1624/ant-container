package hieu9779.automate.core.ui.components.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

// ============================================================================
// GLASS TOP BAR
// ============================================================================

/**
 * Glass Top App Bar with frosted glass effect
 * 
 * Features:
 * - Transparent/translucent background with blur effect simulation
 * - Gradient border at bottom
 * - Smooth elevation transition on scroll
 * - Support for navigation icon, title, and actions
 * 
 * @param title Title text
 * @param modifier Modifier
 * @param navigationIcon Optional navigation icon (back, close, etc.)
 * @param onNavigationClick Click handler for navigation icon
 * @param actions Composable row for action icons
 * @param isScrolled Whether content is scrolled (shows more opacity)
 * @param subtitle Optional subtitle text
 */
@Composable
fun GlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: ImageVector? = null,
    onNavigationClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    isScrolled: Boolean = false,
    subtitle: String? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    // Animate background alpha based on scroll state
    val backgroundAlpha by animateColorAsState(
        targetValue = if (isScrolled) {
            extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.85f else 0.92f)
        } else {
            extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.6f else 0.7f)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TopBarBackgroundAlpha"
    )
    
    // Animate elevation based on scroll state
    val elevation by animateDpAsState(
        targetValue = if (isScrolled) Dimens.Elevation.sm else 0.dp,
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TopBarElevation"
    )
    
    val borderColor = extendedColors.glassBorder.copy(
        alpha = if (isScrolled) extendedColors.glassBorderAlpha else extendedColors.glassBorderAlpha * 0.5f
    )
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundAlpha)
            .drawBehind {
                // Draw bottom border with gradient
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
                    start = Offset(0f, size.height - borderHeight),
                    end = Offset(size.width, size.height - borderHeight),
                    strokeWidth = borderHeight
                )
            }
    ) {
        // Status bar padding
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        )
        
        // Main content row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.Component.topBarHeight)
                .padding(horizontal = Dimens.Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Navigation icon
            if (navigationIcon != null && onNavigationClick != null) {
                IconButton(onClick = onNavigationClick) {
                    Icon(
                        imageVector = navigationIcon,
                        contentDescription = "Navigate",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
            }
            
            // Title and subtitle
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = Dimens.Spacing.xs),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            
            // Actions — padded at the end by the host's top-bar end
            // inset (LocalTopBarEndInset): a host that floats its own
            // affordance over the top-right corner of this row (the
            // in-VD Studio window's ✕ close chip) reserves that
            // footprint here so the last action never sits under it.
            Row(
                modifier = Modifier.padding(end = LocalTopBarEndInset.current),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }
    }
}

/**
 * Glass Top Bar with back navigation
 */
@Composable
fun GlassTopBarWithBack(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    isScrolled: Boolean = false,
    subtitle: String? = null
) {
    GlassTopBar(
        title = title,
        modifier = modifier,
        navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
        onNavigationClick = onBackClick,
        actions = actions,
        isScrolled = isScrolled,
        subtitle = subtitle
    )
}

/**
 * Glass Top Bar with close (X) navigation
 */
@Composable
fun GlassTopBarWithClose(
    title: String,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    isScrolled: Boolean = false,
    subtitle: String? = null
) {
    GlassTopBar(
        title = title,
        modifier = modifier,
        navigationIcon = Icons.Default.Close,
        onNavigationClick = onCloseClick,
        actions = actions,
        isScrolled = isScrolled,
        subtitle = subtitle
    )
}

// ============================================================================
// LARGE TOP BAR (Collapsible)
// ============================================================================

/**
 * Large Glass Top Bar with collapsible title
 * 
 * @param title Title text
 * @param modifier Modifier
 * @param navigationIcon Optional navigation icon
 * @param onNavigationClick Click handler for navigation icon
 * @param actions Composable row for action icons
 * @param scrollProgress Progress of collapse (0 = expanded, 1 = collapsed)
 */
@Composable
fun LargeGlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: ImageVector? = null,
    onNavigationClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    scrollProgress: Float = 0f
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val expandedHeight = Dimens.Component.topBarLargeHeight
    val collapsedHeight = Dimens.Component.topBarHeight
    
    // Interpolate height based on scroll progress
    val currentHeight by animateDpAsState(
        targetValue = expandedHeight - ((expandedHeight - collapsedHeight) * scrollProgress.coerceIn(0f, 1f)),
        animationSpec = tween(durationMillis = 0), // Instant, controlled by scroll
        label = "LargeTopBarHeight"
    )
    
    val backgroundAlpha = extendedColors.glassSurface.copy(
        alpha = (if (isDarkTheme) 0.6f else 0.7f) + (scrollProgress * 0.25f)
    )
    
    val borderColor = extendedColors.glassBorder.copy(
        alpha = extendedColors.glassBorderAlpha * (0.5f + scrollProgress * 0.5f)
    )
    
    // Title text size interpolation
    val titleStyle = if (scrollProgress < 0.5f) {
        MaterialTheme.typography.headlineMedium
    } else {
        MaterialTheme.typography.titleLarge
    }
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundAlpha)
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
                    start = Offset(0f, size.height - borderHeight),
                    end = Offset(size.width, size.height - borderHeight),
                    strokeWidth = borderHeight
                )
            }
    ) {
        // Status bar padding
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        )
        
        // Top row with navigation and actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.Component.topBarHeight)
                .padding(horizontal = Dimens.Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (navigationIcon != null && onNavigationClick != null) {
                IconButton(onClick = onNavigationClick) {
                    Icon(
                        imageVector = navigationIcon,
                        contentDescription = "Navigate",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
            }
            
            // Show title in toolbar when collapsed
            if (scrollProgress > 0.7f) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = Dimens.Spacing.xs)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }
        
        // Large title (shown when expanded)
        if (scrollProgress < 0.7f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = Dimens.Spacing.lg,
                        end = Dimens.Spacing.lg,
                        bottom = Dimens.Spacing.md
                    )
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ============================================================================
// SEARCH TOP BAR
// ============================================================================

/**
 * Glass Top Bar with integrated search field
 */
@Composable
fun SearchGlassTopBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search...",
    onBackClick: (() -> Unit)? = null,
    onClearClick: (() -> Unit)? = null,
    isScrolled: Boolean = false
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val backgroundAlpha = extendedColors.glassSurface.copy(
        alpha = if (isScrolled) (if (isDarkTheme) 0.85f else 0.92f) else (if (isDarkTheme) 0.6f else 0.7f)
    )
    
    val borderColor = extendedColors.glassBorder.copy(
        alpha = if (isScrolled) extendedColors.glassBorderAlpha else extendedColors.glassBorderAlpha * 0.5f
    )
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundAlpha)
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
                    start = Offset(0f, size.height - borderHeight),
                    end = Offset(size.width, size.height - borderHeight),
                    strokeWidth = borderHeight
                )
            }
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        )
        
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.Component.topBarHeight)
                .padding(horizontal = Dimens.Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBackClick != null) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            
            // Search icon
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = if (onBackClick == null) Dimens.Spacing.md else 0.dp)
                    .size(Dimens.Icon.md)
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            // Search input field
            androidx.compose.foundation.text.BasicTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                singleLine = true,
                decorationBox = { innerTextField ->
                    Box {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        innerTextField()
                    }
                }
            )
            
            // Clear button
            if (searchQuery.isNotEmpty() && onClearClick != null) {
                IconButton(onClick = onClearClick) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// ============================================================================
// TOP BAR ACTION HELPERS
// ============================================================================

/**
 * Standard action icon button for top bar
 */
@Composable
fun TopBarAction(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f)
        )
    }
}

/**
 * Search action for top bar
 */
@Composable
fun TopBarSearchAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopBarAction(
        icon = Icons.Default.Search,
        contentDescription = "Search",
        onClick = onClick,
        modifier = modifier
    )
}

/**
 * More options (overflow menu) action for top bar
 */
@Composable
fun TopBarMoreAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopBarAction(
        icon = Icons.Default.MoreVert,
        contentDescription = "More options",
        onClick = onClick,
        modifier = modifier
    )
}
