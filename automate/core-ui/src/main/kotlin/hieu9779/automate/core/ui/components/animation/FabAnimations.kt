package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.MotionScale
import hieu9779.automate.core.ui.theme.StaggerDelay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// EXPANDABLE FAB
// ============================================================================

data class FabMenuItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit
)

/**
 * Expandable FAB with multiple actions.
 * Shows/hides menu items with staggered animation.
 */
@Composable
fun ExpandableFab(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    mainIcon: ImageVector,
    expandedIcon: ImageVector,
    menuItems: List<FabMenuItem>,
    modifier: Modifier = Modifier,
    mainIconContentDescription: String = "Actions"
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    // Rotation animation for main FAB
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "fabRotation"
    )
    
    // Scale animation for press feedback
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Bottom
    ) {
        // Menu items
        menuItems.forEachIndexed { index, item ->
            val reverseIndex = menuItems.size - 1 - index
            
            AnimatedVisibility(
                visible = expanded,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = tween(
                        durationMillis = AnimationDuration.Fast,
                        delayMillis = StaggerDelay.forIndex(reverseIndex, StaggerDelay.Small),
                        easing = AnimationEasing.EaseOut
                    )
                ) + fadeIn(
                    animationSpec = tween(
                        durationMillis = AnimationDuration.Fast,
                        delayMillis = StaggerDelay.forIndex(reverseIndex, StaggerDelay.Small),
                        easing = AnimationEasing.EaseOut
                    )
                ) + scaleIn(
                    initialScale = 0.5f,
                    animationSpec = tween(
                        durationMillis = AnimationDuration.Fast,
                        delayMillis = StaggerDelay.forIndex(reverseIndex, StaggerDelay.Small),
                        easing = AnimationEasing.EaseOut
                    )
                ),
                exit = slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = tween(
                        durationMillis = AnimationDuration.ExtraFast,
                        easing = AnimationEasing.EaseIn
                    )
                ) + fadeOut(
                    animationSpec = tween(
                        durationMillis = AnimationDuration.ExtraFast
                    )
                ) + scaleOut(
                    targetScale = 0.5f,
                    animationSpec = tween(
                        durationMillis = AnimationDuration.ExtraFast
                    )
                )
            ) {
                FabMenuItemRow(
                    item = item,
                    onClick = {
                        item.onClick()
                        onExpandedChange(false)
                    }
                )
            }
            
            if (expanded) {
                Spacer(modifier = Modifier.height(Dimens.Spacing.md))
            }
        }
        
        // Main FAB
        FloatingActionButton(
            onClick = {
                scope.launch {
                    // Press animation
                    scale.animateTo(
                        MotionScale.FABPress,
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
                onExpandedChange(!expanded)
            },
            modifier = Modifier.scale(scale.value),
            containerColor = MaterialTheme.colorScheme.primary
        ) {
            Icon(
                imageVector = if (expanded) expandedIcon else mainIcon,
                contentDescription = mainIconContentDescription,
                modifier = Modifier.rotate(rotation)
            )
        }
    }
}

@Composable
private fun FabMenuItemRow(
    item: FabMenuItem,
    onClick: () -> Unit
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Label
        Box(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .background(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            extendedColors.glassSurface.copy(alpha = 0.9f),
                            extendedColors.glassSurface.copy(alpha = 0.8f)
                        )
                    )
                )
                .padding(horizontal = Dimens.Spacing.md, vertical = Dimens.Spacing.sm)
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        
        Spacer(modifier = Modifier.width(Dimens.Spacing.md))
        
        // Mini FAB
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.label,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ============================================================================
// ANIMATED FAB
// ============================================================================

/**
 * FAB with entrance animation.
 */
@Composable
fun AnimatedFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    contentDescription: String = "Action"
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = scaleIn(
            initialScale = 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeIn(),
        exit = scaleOut(
            targetScale = 0f,
            animationSpec = tween(AnimationDuration.Fast)
        ) + fadeOut()
    ) {
        val scale = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        
        FloatingActionButton(
            onClick = {
                scope.launch {
                    scale.animateTo(
                        MotionScale.FABPress,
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
            },
            modifier = Modifier.scale(scale.value)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription
            )
        }
    }
}

// ============================================================================
// SCROLLING FAB
// ============================================================================

/**
 * FAB that hides when scrolling down and shows when scrolling up.
 */
@Composable
fun ScrollAwareFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    isScrollingUp: Boolean = true,
    extended: Boolean = false,
    text: String = "",
    contentDescription: String = "Action"
) {
    val visible by remember(isScrollingUp) { mutableStateOf(isScrollingUp) }
    
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = slideInVertically(
            initialOffsetY = { it * 2 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeIn(),
        exit = slideOutVertically(
            targetOffsetY = { it * 2 },
            animationSpec = tween(AnimationDuration.Fast)
        ) + fadeOut()
    ) {
        if (extended && text.isNotEmpty()) {
            ExtendedAnimatedFab(
                onClick = onClick,
                icon = icon,
                text = text,
                contentDescription = contentDescription
            )
        } else {
            AnimatedFab(
                onClick = onClick,
                icon = icon,
                contentDescription = contentDescription
            )
        }
    }
}

@Composable
private fun ExtendedAnimatedFab(
    onClick: () -> Unit,
    icon: ImageVector,
    text: String,
    contentDescription: String
) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    
    androidx.compose.material3.ExtendedFloatingActionButton(
        onClick = {
            scope.launch {
                scale.animateTo(
                    MotionScale.FABPress,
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
        },
        modifier = Modifier.scale(scale.value),
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription
            )
        },
        text = {
            Text(text = text)
        }
    )
}

// ============================================================================
// PULSING FAB
// ============================================================================

/**
 * FAB with pulsing animation to draw attention.
 */
@Composable
fun PulsingFab(
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false,
    contentDescription: String = "Action"
) {
    val scale = pulseScale(pulsing = pulsing)
    val pressScale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    
    FloatingActionButton(
        onClick = {
            scope.launch {
                pressScale.animateTo(
                    MotionScale.FABPress,
                    spring(stiffness = Spring.StiffnessHigh)
                )
                pressScale.animateTo(
                    1f,
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
            onClick()
        },
        modifier = modifier.scale(scale * pressScale.value)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription
        )
    }
}

// ============================================================================
// MORPHING FAB
// ============================================================================

/**
 * FAB that morphs between two states with different icons/colors.
 */
@Composable
fun MorphingFab(
    state: Boolean,
    onStateChange: (Boolean) -> Unit,
    primaryIcon: ImageVector,
    secondaryIcon: ImageVector,
    modifier: Modifier = Modifier,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    contentDescription: String = "Toggle"
) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    
    val containerColor by animateFloatAsState(
        targetValue = if (state) 1f else 0f,
        animationSpec = tween(AnimationDuration.Normal),
        label = "fabColor"
    )
    
    val rotation by animateFloatAsState(
        targetValue = if (state) 180f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "fabRotation"
    )
    
    FloatingActionButton(
        onClick = {
            scope.launch {
                scale.animateTo(
                    MotionScale.FABPress,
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
            onStateChange(!state)
        },
        modifier = modifier.scale(scale.value),
        containerColor = lerp(primaryColor, secondaryColor, containerColor)
    ) {
        Icon(
            imageVector = if (state) secondaryIcon else primaryIcon,
            contentDescription = contentDescription,
            modifier = Modifier.rotate(rotation)
        )
    }
}

// Color lerp helper
private fun lerp(start: Color, end: Color, fraction: Float): Color {
    return Color(
        red = start.red + (end.red - start.red) * fraction,
        green = start.green + (end.green - start.green) * fraction,
        blue = start.blue + (end.blue - start.blue) * fraction,
        alpha = start.alpha + (end.alpha - start.alpha) * fraction
    )
}
