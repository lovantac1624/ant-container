package hieu9779.automate.core.ui.components.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * GlassCard - A card component with frosted glass effect
 * 
 * Features:
 * - Translucent background with configurable opacity
 * - Subtle border for depth
 * - Soft shadow for elevation
 * - Press animation with scale
 * - Support for gradient backgrounds
 * 
 * @param modifier Modifier for the card
 * @param onClick Click handler, null for non-clickable cards
 * @param shape Shape of the card
 * @param enablePressAnimation Enable scale animation on press
 * @param elevation Elevation for shadow
 * @param contentPadding Padding for content inside the card
 * @param content Card content
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = AppShapes.GlassCard,
    enablePressAnimation: Boolean = true,
    elevation: Dp = Dimens.Elevation.sm,
    contentPadding: Dp = Dimens.Glass.padding,
    content: @Composable ColumnScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enablePressAnimation && onClick != null) {
            MotionScale.CardPress
        } else {
            1f
        },
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = AnimationDuration.ExtraFast,
            easing = AnimationEasing.EaseOut
        ),
        label = "GlassCardScale"
    )
    
    // Glass surface color with alpha
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    
    // Border color with alpha
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    // Shadow color based on theme
    val shadowColor = if (isDarkTheme) {
        Color.Black.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
    }
    
    Surface(
        modifier = modifier
            .scale(scale)
            .shadow(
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
            modifier = Modifier
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = ripple(
                                bounded = true,
                                color = MaterialTheme.colorScheme.primary
                            ),
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * GlassCard with gradient background
 * 
 * @param modifier Modifier for the card
 * @param onClick Click handler
 * @param gradientColors Colors for the gradient background
 * @param shape Shape of the card
 * @param content Card content
 */
@Composable
fun GradientGlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    gradientColors: List<Color> = listOf(
        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.05f)
    ),
    shape: Shape = AppShapes.GlassCard,
    elevation: Dp = Dimens.Elevation.sm,
    contentPadding: Dp = Dimens.Glass.padding,
    content: @Composable ColumnScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) MotionScale.CardPress else 1f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = AnimationDuration.ExtraFast
        ),
        label = "GradientGlassCardScale"
    )
    
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    Surface(
        modifier = modifier
            .scale(scale)
            .shadow(
                elevation = elevation,
                shape = shape,
                spotColor = Color.Black.copy(alpha = if (isDarkTheme) 0.3f else 0.1f)
            ),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(Dimens.Glass.borderWidth, borderColor),
    ) {
        Box(
            modifier = Modifier
                .background(
                    brush = Brush.linearGradient(colors = gradientColors)
                )
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = ripple(
                                bounded = true,
                                color = MaterialTheme.colorScheme.primary
                            ),
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Minimal glass card for simpler use cases
 * No press animation, lighter weight
 */
@Composable
fun SimpleGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.GlassCard,
    contentPadding: Dp = Dimens.Glass.padding,
    content: @Composable ColumnScope.() -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    val borderColor = extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    
    Surface(
        modifier = modifier,
        shape = shape,
        color = glassColor,
        border = BorderStroke(Dimens.Glass.borderWidth, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * Full-width glass card variant
 */
@Composable
fun GlassCardFullWidth(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = AppShapes.GlassCard,
    contentPadding: Dp = Dimens.Glass.padding,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}
