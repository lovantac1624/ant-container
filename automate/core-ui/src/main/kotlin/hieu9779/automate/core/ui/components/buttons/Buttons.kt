package hieu9779.automate.core.ui.components.buttons

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.ExtendedColors
import hieu9779.automate.core.ui.theme.MotionScale

// ============================================================================
// PRIMARY BUTTON - Gradient filled button for main CTAs
// ============================================================================

/**
 * Primary Button with gradient background
 * 
 * Use for primary actions like "Save", "Create", "Import"
 * 
 * @param text Button text
 * @param onClick Click handler
 * @param modifier Modifier
 * @param enabled Whether button is enabled
 * @param loading Show loading indicator
 * @param icon Optional leading icon
 * @param gradientColors Custom gradient colors
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    gradientColors: List<Color> = listOf(
        ExtendedColors.GradientPrimaryStart,
        ExtendedColors.GradientPrimaryEnd
    ),
    shape: Shape = AppShapes.ButtonPrimary,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = Dimens.Spacing.lg,
        vertical = Dimens.Spacing.sm
    )
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) MotionScale.ButtonPress else 1f,
        animationSpec = tween(
            durationMillis = AnimationDuration.ExtraFast,
            easing = AnimationEasing.EaseOut
        ),
        label = "PrimaryButtonScale"
    )
    
    val alpha = if (enabled) 1f else 0.5f
    
    Box(
        modifier = modifier
            .scale(scale)
            .shadow(
                elevation = if (enabled) Dimens.Elevation.sm else 0.dp,
                shape = shape,
                spotColor = gradientColors.first().copy(alpha = 0.3f)
            )
            .clip(shape)
            .background(
                brush = Brush.linearGradient(colors = gradientColors),
                alpha = alpha
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick
            )
            .defaultMinSize(
                minWidth = Dimens.Component.buttonMedium,
                minHeight = Dimens.Component.buttonMedium
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Large Primary Button for hero CTAs
 */
@Composable
fun PrimaryButtonLarge(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    PrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier.height(Dimens.Component.buttonLarge),
        enabled = enabled,
        loading = loading,
        icon = icon,
        contentPadding = PaddingValues(
            horizontal = Dimens.Spacing.xl,
            vertical = Dimens.Spacing.md
        )
    )
}

/**
 * Small Primary Button for compact spaces
 */
@Composable
fun PrimaryButtonSmall(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    PrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier.height(Dimens.Component.buttonSmall),
        enabled = enabled,
        icon = icon,
        contentPadding = PaddingValues(
            horizontal = Dimens.Spacing.md,
            vertical = Dimens.Spacing.xs
        )
    )
}

// ============================================================================
// SECONDARY BUTTON - Outlined button for secondary actions
// ============================================================================

/**
 * Secondary Button with outline
 * 
 * Use for secondary actions like "Cancel", "Back", "Skip"
 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) MotionScale.ButtonPress else 1f,
        animationSpec = tween(
            durationMillis = AnimationDuration.ExtraFast
        ),
        label = "SecondaryButtonScale"
    )
    
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = Dimens.Component.buttonMedium),
        enabled = enabled && !loading,
        shape = AppShapes.ButtonSecondary,
        interactionSource = interactionSource,
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary
        )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp
            )
        } else {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

// ============================================================================
// TERTIARY BUTTON - Text button for less prominent actions
// ============================================================================

/**
 * Tertiary Button (Text button)
 * 
 * Use for less prominent actions like "Learn more", "Skip for now"
 */
@Composable
fun TertiaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = contentColor
        )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
    }
}

// ============================================================================
// SUCCESS BUTTON - Green gradient for success actions
// ============================================================================

/**
 * Success Button with green gradient
 * 
 * Use for positive actions like "Confirm", "Complete", "Run"
 */
@Composable
fun SuccessButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    PrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        loading = loading,
        icon = icon,
        gradientColors = listOf(
            ExtendedColors.GradientSuccessStart,
            ExtendedColors.GradientSuccessEnd
        )
    )
}

// ============================================================================
// DANGER BUTTON - For destructive actions
// ============================================================================

/**
 * Danger Button for destructive actions
 * 
 * Use for actions like "Delete", "Remove", "Clear"
 */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    val isDarkTheme = AutoMateTheme.isDarkTheme
    val errorColor = MaterialTheme.colorScheme.error
    
    PrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        loading = loading,
        icon = icon,
        gradientColors = listOf(
            errorColor,
            errorColor.copy(red = errorColor.red * 0.8f)
        )
    )
}

// ============================================================================
// ICON BUTTON - Circular icon button
// ============================================================================

/**
 * Icon Button with glass effect
 * 
 * Use for action icons like play, pause, settings
 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    size: Dp = Dimens.Component.buttonMedium
) {
    val extendedColors = AutoMateTheme.extendedColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) MotionScale.ButtonPress else 1f,
        animationSpec = tween(AnimationDuration.ExtraFast),
        label = "IconButtonScale"
    )
    
    val alpha = if (enabled) 1f else 0.5f
    
    Box(
        modifier = modifier
            .scale(scale)
            .size(size)
            .clip(AppShapes.ButtonIcon)
            .background(
                extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * alpha)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(size * 0.5f),
            tint = tint.copy(alpha = alpha)
        )
    }
}

// ============================================================================
// FLOATING ACTION BUTTON
// ============================================================================

/**
 * Gradient FAB
 */
@Composable
fun GradientFAB(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    gradientColors: List<Color> = listOf(
        ExtendedColors.GradientPrimaryStart,
        ExtendedColors.GradientPrimaryEnd
    )
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.FABPress else 1f,
        animationSpec = tween(AnimationDuration.ExtraFast),
        label = "FABScale"
    )
    
    Box(
        modifier = modifier
            .scale(scale)
            .size(Dimens.Component.fabMedium)
            .shadow(
                elevation = Dimens.Elevation.md,
                shape = AppShapes.FAB,
                spotColor = gradientColors.first().copy(alpha = 0.4f)
            )
            .clip(AppShapes.FAB)
            .background(brush = Brush.linearGradient(colors = gradientColors))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(Dimens.Icon.md),
            tint = Color.White
        )
    }
}

/**
 * Extended FAB with text
 */
@Composable
fun ExtendedGradientFAB(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    gradientColors: List<Color> = listOf(
        ExtendedColors.GradientPrimaryStart,
        ExtendedColors.GradientPrimaryEnd
    )
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.FABPress else 1f,
        animationSpec = tween(AnimationDuration.ExtraFast),
        label = "ExtendedFABScale"
    )
    
    Box(
        modifier = modifier
            .scale(scale)
            .height(Dimens.Component.fabMedium)
            .shadow(
                elevation = Dimens.Elevation.md,
                shape = AppShapes.FABExtended,
                spotColor = gradientColors.first().copy(alpha = 0.4f)
            )
            .clip(AppShapes.FABExtended)
            .background(brush = Brush.linearGradient(colors = gradientColors))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.Spacing.md),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(Dimens.Icon.md),
                tint = Color.White
            )
            Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}
