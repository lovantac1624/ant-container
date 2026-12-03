package hieu9779.automate.core.ui.components.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

/**
 * GlassSurface - A surface component with frosted glass effect
 * 
 * Use this for larger container areas that need the glass effect,
 * such as bottom sheets, dialogs, or background panels.
 * 
 * @param modifier Modifier for the surface
 * @param shape Shape of the surface
 * @param elevation Elevation for shadow
 * @param contentAlignment Content alignment within the surface
 * @param content Surface content
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.GlassSurface,
    elevation: Dp = Dimens.Elevation.md,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    val shadowColor = if (isDarkTheme) {
        Color.Black.copy(alpha = 0.4f)
    } else {
        Color.Black.copy(alpha = 0.1f)
    }
    
    Surface(
        modifier = modifier.shadow(
            elevation = elevation,
            shape = shape,
            spotColor = shadowColor,
            ambientColor = shadowColor
        ),
        shape = shape,
        color = glassColor,
        border = BorderStroke(Dimens.Glass.borderWidth, borderColor),
    ) {
        Box(
            contentAlignment = contentAlignment,
            content = content
        )
    }
}

/**
 * GlassBackground - A full-screen background with subtle gradient
 * 
 * Use this as the root background for screens that want the glassmorphism look.
 * It provides a subtle gradient that enhances the glass cards on top.
 * 
 * @param modifier Modifier for the background
 * @param content Screen content
 */
@Composable
fun GlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val gradientColors = if (isDarkTheme) {
        listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
        )
    } else {
        listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.03f),
        )
    }
    
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(colors = gradientColors)
            ),
        content = content
    )
}

/**
 * GlassPanel - A panel with glass effect for side panels or sections
 * 
 * @param modifier Modifier for the panel
 * @param shape Shape of the panel
 * @param content Panel content
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Medium,
    contentPadding: Dp = Dimens.Spacing.md,
    content: @Composable BoxScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    val glassColor = extendedColors.glassSurface.copy(
        alpha = extendedColors.glassAlpha * 0.8f // Slightly more transparent
    )
    val borderColor = extendedColors.glassBorder.copy(
        alpha = extendedColors.glassBorderAlpha * 0.5f
    )
    
    Surface(
        modifier = modifier,
        shape = shape,
        color = glassColor,
        border = BorderStroke(Dimens.Glass.borderWidth, borderColor),
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * GlassOverlay - A semi-transparent overlay for modals and dialogs
 * 
 * @param modifier Modifier for the overlay
 * @param alpha Opacity of the overlay
 * @param onClick Click handler for dismissing
 * @param content Overlay content
 */
@Composable
fun GlassOverlay(
    modifier: Modifier = Modifier,
    alpha: Float = 0.5f,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val overlayColor = if (isDarkTheme) {
        Color.Black.copy(alpha = alpha)
    } else {
        Color.Black.copy(alpha = alpha * 0.8f)
    }
    
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(overlayColor)
            .then(
                if (onClick != null) {
                    Modifier.noRippleClickable(onClick)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * GlassTopSection - A glass surface for top sections (e.g., headers)
 * with bottom rounded corners
 */
@Composable
fun GlassTopSection(
    modifier: Modifier = Modifier,
    elevation: Dp = Dimens.Elevation.sm,
    contentPadding: Dp = Dimens.Spacing.md,
    content: @Composable BoxScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = elevation,
                shape = AppShapes.BottomBar,
                clip = false
            ),
        shape = hieu9779.automate.core.ui.theme.bottomRoundedShape(16),
        color = glassColor,
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * GlassBottomSection - A glass surface for bottom sections
 * with top rounded corners (for bottom sheets, bottom bars)
 */
@Composable
fun GlassBottomSection(
    modifier: Modifier = Modifier,
    elevation: Dp = Dimens.Elevation.md,
    contentPadding: Dp = Dimens.Spacing.md,
    content: @Composable BoxScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = elevation,
                shape = AppShapes.BottomBar,
                clip = false,
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.3f) else Color.Black.copy(alpha = 0.1f)
            ),
        shape = AppShapes.BottomBar,
        color = glassColor,
        border = BorderStroke(
            width = Dimens.Glass.borderWidth,
            brush = Brush.verticalGradient(
                colors = listOf(borderColor, Color.Transparent)
            )
        ),
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

// ============================================================================
// HELPER MODIFIERS
// ============================================================================

/**
 * Clickable without ripple effect
 */
@Composable
private fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier {
    return this.then(
        Modifier.background(Color.Transparent)
    ).then(
        clickable(
            indication = null,
            interactionSource = remember { MutableInteractionSource() },
            onClick = onClick
        )
    )
}
