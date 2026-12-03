package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Gradient button for primary actions.
 * Optimized for overlay performance by removing scale animations.
 *
 * @deprecated Use [hieu9779.automate.core.ui.components.buttons.PrimaryButton] from core-ui instead.
 * The core-ui version supports loading states, press animations, and theme tokens.
 */
@Deprecated(
    message = "Use PrimaryButton from core-ui instead",
    replaceWith = ReplaceWith(
        "PrimaryButton(text = text, onClick = onClick, modifier = modifier, leadingIcon = icon, enabled = enabled)",
        "hieu9779.automate.core.ui.components.buttons.PrimaryButton"
    )
)
@Composable
fun GradientActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    gradientColors: List<Color> = listOf(
        Color(0xFF3B82F6),
        Color(0xFF8B5CF6)
    )
) {
    val interactionSource = remember { MutableInteractionSource() }
    val buttonColors = if (enabled) gradientColors else listOf(Color.Gray, Color.Gray.copy(alpha = 0.7f))
    
    // Cache the brush to avoid recreation on each recomposition
    val backgroundBrush = remember(buttonColors) {
        Brush.horizontalGradient(colors = buttonColors)
    }
    val spotColor = remember(gradientColors) { gradientColors.first().copy(alpha = 0.3f) }
    
    Box(
        modifier = modifier
            .shadow(
                elevation = if (enabled) 4.dp else 0.dp,
                shape = RoundedCornerShape(12.dp),
                spotColor = spotColor
            )
            .clip(RoundedCornerShape(12.dp))
            .background(brush = backgroundBrush)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// Cache static gradient colors for outline button to avoid recreation
private val outlineGradientEnabled = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))
private val outlineGradientDisabled = listOf(Color.Gray, Color.Gray)

/**
 * Secondary button with outline style.
 * Optimized for overlay performance by removing scale animations.
 *
 * @deprecated Use [hieu9779.automate.core.ui.components.buttons.SecondaryButton] from core-ui instead.
 * The core-ui version supports loading states, press animations, and theme tokens.
 */
@Deprecated(
    message = "Use SecondaryButton from core-ui instead",
    replaceWith = ReplaceWith(
        "SecondaryButton(text = text, onClick = onClick, modifier = modifier, leadingIcon = icon, enabled = enabled)",
        "hieu9779.automate.core.ui.components.buttons.SecondaryButton"
    )
)
@Composable
fun GlassOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    
    // Cache brushes based on enabled state
    val borderBrush = remember(enabled) {
        Brush.horizontalGradient(colors = if (enabled) outlineGradientEnabled else outlineGradientDisabled)
    }
    val bgColor = if (enabled)
        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
    else
        Color.Gray.copy(alpha = 0.1f)
    
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = 1.5.dp,
                brush = borderBrush,
                shape = RoundedCornerShape(12.dp)
            )
            .background(color = bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.primary else Color.Gray,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = if (enabled) MaterialTheme.colorScheme.primary else Color.Gray,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
