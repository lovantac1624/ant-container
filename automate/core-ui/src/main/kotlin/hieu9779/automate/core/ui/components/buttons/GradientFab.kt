package hieu9779.automate.core.ui.components.buttons

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import kotlinx.coroutines.launch

/**
 * Gradient Floating Action Button with glassmorphism styling.
 * 
 * Features:
 * - Primary gradient background
 * - Press animation with scale
 * - Optional extended mode with text
 * - Elevation shadow with colored tint
 */
@Composable
fun GradientFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String = "Action",
    extended: Boolean = false,
    text: String = "",
    size: Dp = 56.dp,
    elevation: Dp = 8.dp
) {
    val extendedColors = AutoMateTheme.extendedColors
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    // Animate scale on press
    LaunchedEffect(isPressed) {
        if (isPressed) {
            scale.animateTo(
                0.92f,
                spring(stiffness = Spring.StiffnessHigh)
            )
        } else {
            scale.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }
    
    val gradient = Brush.linearGradient(
        colors = listOf(
            extendedColors.gradientPrimaryStart,
            extendedColors.gradientPrimaryEnd
        )
    )
    
    val shape = if (extended && text.isNotEmpty()) {
        RoundedCornerShape(28.dp)
    } else {
        CircleShape
    }
    
    Box(
        modifier = modifier
            .scale(scale.value)
            .shadow(
                elevation = elevation,
                shape = shape,
                spotColor = extendedColors.gradientPrimaryStart.copy(alpha = 0.3f),
                ambientColor = extendedColors.gradientPrimaryEnd.copy(alpha = 0.2f)
            )
            .clip(shape)
            .background(gradient)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = {
                    scope.launch {
                        scale.animateTo(
                            0.9f,
                            spring(stiffness = Spring.StiffnessHigh)
                        )
                        scale.animateTo(
                            1f,
                            spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                    onClick()
                }
            )
            .then(
                if (extended && text.isNotEmpty()) {
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                } else {
                    Modifier.size(size)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (extended && text.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Mini Gradient FAB for secondary actions
 */
@Composable
fun MiniGradientFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String = "Action"
) {
    GradientFab(
        onClick = onClick,
        icon = icon,
        modifier = modifier,
        contentDescription = contentDescription,
        size = 40.dp,
        elevation = 4.dp
    )
}

/**
 * Large Gradient FAB for primary actions
 */
@Composable
fun LargeGradientFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String = "Action"
) {
    GradientFab(
        onClick = onClick,
        icon = icon,
        modifier = modifier,
        contentDescription = contentDescription,
        size = 72.dp,
        elevation = 12.dp
    )
}

/**
 * Extended Gradient FAB with text label
 */
@Composable
fun ExtendedGradientFab(
    onClick: () -> Unit,
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    contentDescription: String = text
) {
    GradientFab(
        onClick = onClick,
        icon = icon,
        modifier = modifier,
        contentDescription = contentDescription,
        extended = true,
        text = text
    )
}
