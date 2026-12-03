package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.MotionScale
import hieu9779.automate.core.ui.theme.StaggerDelay
import hieu9779.automate.core.ui.theme.TransitionSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
// PRESS ANIMATION MODIFIERS
// ============================================================================

/**
 * Adds press scale animation to any composable.
 * Scales down when pressed, returns to normal when released.
 */
fun Modifier.pressScale(
    targetScale: Float = MotionScale.CardPress,
    enabled: Boolean = true
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) targetScale else 1f,
        animationSpec = spring(
            stiffness = Spring.StiffnessHigh,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "pressScale"
    )
    
    this
        .scale(scale)
        .pointerInput(enabled) {
            if (enabled) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    }
                )
            }
        }
}

/**
 * Adds bounce animation on press.
 * Bounces back with spring physics.
 */
fun Modifier.bouncePress(
    targetScale: Float = MotionScale.ButtonPress,
    enabled: Boolean = true
): Modifier = composed {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    
    this
        .scale(scale.value)
        .pointerInput(enabled) {
            if (enabled) {
                detectTapGestures(
                    onPress = {
                        scope.launch {
                            scale.animateTo(
                                targetValue = targetScale,
                                animationSpec = spring(
                                    stiffness = Spring.StiffnessHigh
                                )
                            )
                            tryAwaitRelease()
                            scale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                    }
                )
            }
        }
}

// ============================================================================
// STAGGER ANIMATIONS
// ============================================================================

/**
 * Applies staggered fade-in animation based on index.
 */
@Composable
fun StaggeredFadeIn(
    index: Int,
    totalCount: Int,
    visible: Boolean = true,
    baseDelay: Int = StaggerDelay.Small,
    content: @Composable () -> Unit
) {
    var shouldShow by remember { mutableStateOf(false) }
    
    LaunchedEffect(visible) {
        if (visible) {
            delay(StaggerDelay.forIndex(index, baseDelay).toLong())
            shouldShow = true
        } else {
            shouldShow = false
        }
    }
    
    AnimatedVisibility(
        visible = shouldShow,
        enter = fadeIn(
            animationSpec = tween(
                durationMillis = AnimationDuration.Fast,
                easing = AnimationEasing.EaseOut
            )
        ) + slideInVertically(
            initialOffsetY = { TransitionSpec.ListItem.initialOffsetY },
            animationSpec = tween(
                durationMillis = AnimationDuration.Fast,
                easing = AnimationEasing.EaseOut
            )
        ),
        exit = fadeOut(
            animationSpec = tween(
                durationMillis = AnimationDuration.Fast,
                easing = AnimationEasing.EaseIn
            )
        )
    ) {
        content()
    }
}

/**
 * Modifier for staggered slide-up animation.
 */
fun Modifier.staggeredSlideUp(
    index: Int,
    visible: Boolean,
    baseDelay: Int = StaggerDelay.Small
): Modifier = composed {
    var animationPlayed by remember { mutableStateOf(false) }
    
    val offsetY by animateFloatAsState(
        targetValue = if (visible && animationPlayed) 0f else 30f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            delayMillis = if (animationPlayed) 0 else StaggerDelay.forIndex(index, baseDelay),
            easing = AnimationEasing.EaseOut
        ),
        label = "staggerOffset"
    )
    
    val alpha by animateFloatAsState(
        targetValue = if (visible && animationPlayed) 1f else 0f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            delayMillis = if (animationPlayed) 0 else StaggerDelay.forIndex(index, baseDelay),
            easing = AnimationEasing.EaseOut
        ),
        label = "staggerAlpha"
    )
    
    LaunchedEffect(visible) {
        if (visible && !animationPlayed) {
            delay(StaggerDelay.forIndex(index, baseDelay).toLong())
            animationPlayed = true
        }
    }
    
    this.graphicsLayer {
        translationY = offsetY
        this.alpha = alpha
    }
}

// ============================================================================
// EXPAND/COLLAPSE ANIMATIONS
// ============================================================================

/**
 * Animated expand/collapse with rotation for indicator.
 */
@Composable
fun AnimatedExpandable(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = expandVertically(
            animationSpec = tween(
                durationMillis = TransitionSpec.ExpandCollapse.duration,
                easing = AnimationEasing.EaseOut
            )
        ) + fadeIn(
            animationSpec = tween(
                durationMillis = TransitionSpec.ExpandCollapse.duration,
                easing = AnimationEasing.EaseOut
            )
        ),
        exit = shrinkVertically(
            animationSpec = tween(
                durationMillis = TransitionSpec.ExpandCollapse.duration,
                easing = AnimationEasing.EaseIn
            )
        ) + fadeOut(
            animationSpec = tween(
                durationMillis = TransitionSpec.ExpandCollapse.duration,
                easing = AnimationEasing.EaseIn
            )
        )
    ) {
        content()
    }
}

/**
 * Rotation animation for expand/collapse indicators.
 */
@Composable
fun animatedExpandRotation(expanded: Boolean): Float {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(
            durationMillis = TransitionSpec.ExpandCollapse.duration,
            easing = AnimationEasing.EaseInOut
        ),
        label = "expandRotation"
    )
    return rotation
}

// ============================================================================
// SCREEN TRANSITIONS
// ============================================================================

/**
 * Standard screen enter transition.
 */
fun screenEnterTransition(): EnterTransition {
    return slideInHorizontally(
        initialOffsetX = { TransitionSpec.ScreenEnter.initialOffsetX },
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenEnter.duration,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenEnter.duration,
            easing = AnimationEasing.EaseOut
        )
    )
}

/**
 * Standard screen exit transition.
 */
fun screenExitTransition(): ExitTransition {
    return slideOutHorizontally(
        targetOffsetX = { TransitionSpec.ScreenExit.targetOffsetX },
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenExit.duration,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenExit.duration,
            easing = AnimationEasing.EaseIn
        )
    )
}

/**
 * Pop screen enter (going back).
 */
fun screenPopEnterTransition(): EnterTransition {
    return slideInHorizontally(
        initialOffsetX = { -TransitionSpec.ScreenEnter.initialOffsetX },
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenEnter.duration,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenEnter.duration,
            easing = AnimationEasing.EaseOut
        )
    )
}

/**
 * Pop screen exit (going back).
 */
fun screenPopExitTransition(): ExitTransition {
    return slideOutHorizontally(
        targetOffsetX = { TransitionSpec.ScreenEnter.initialOffsetX },
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenExit.duration,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = TransitionSpec.ScreenExit.duration,
            easing = AnimationEasing.EaseIn
        )
    )
}

// ============================================================================
// DIALOG/MODAL TRANSITIONS
// ============================================================================

/**
 * Dialog enter transition with scale and fade.
 */
fun dialogEnterTransition(): EnterTransition {
    return scaleIn(
        initialScale = TransitionSpec.DialogOpen.initialScale,
        animationSpec = tween(
            durationMillis = TransitionSpec.DialogOpen.duration,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = TransitionSpec.DialogOpen.duration,
            easing = AnimationEasing.EaseOut
        )
    )
}

/**
 * Dialog exit transition.
 */
fun dialogExitTransition(): ExitTransition {
    return scaleOut(
        targetScale = TransitionSpec.DialogClose.targetScale,
        animationSpec = tween(
            durationMillis = TransitionSpec.DialogClose.duration,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = TransitionSpec.DialogClose.duration,
            easing = AnimationEasing.EaseIn
        )
    )
}

/**
 * Bottom sheet enter transition.
 */
fun bottomSheetEnterTransition(): EnterTransition {
    return slideInVertically(
        initialOffsetY = { it },
        animationSpec = tween(
            durationMillis = TransitionSpec.BottomSheet.enterDuration,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = TransitionSpec.BottomSheet.enterDuration,
            easing = AnimationEasing.EaseOut
        )
    )
}

/**
 * Bottom sheet exit transition.
 */
fun bottomSheetExitTransition(): ExitTransition {
    return slideOutVertically(
        targetOffsetY = { it },
        animationSpec = tween(
            durationMillis = TransitionSpec.BottomSheet.exitDuration,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = TransitionSpec.BottomSheet.exitDuration,
            easing = AnimationEasing.EaseIn
        )
    )
}

// ============================================================================
// VALUE ANIMATIONS
// ============================================================================

/**
 * Animated color with standard spec.
 */
@Composable
fun animatedColor(
    targetColor: Color,
    label: String = "color"
): Color {
    val color by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseInOut
        ),
        label = label
    )
    return color
}

/**
 * Animated elevation.
 */
@Composable
fun animatedElevation(
    targetElevation: Dp,
    label: String = "elevation"
): Dp {
    val elevation by animateDpAsState(
        targetValue = targetElevation,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseInOut
        ),
        label = label
    )
    return elevation
}

// ============================================================================
// PULSE ANIMATION
// ============================================================================

/**
 * Creates a pulsing scale animation for attention.
 */
@Composable
fun pulseScale(
    pulsing: Boolean,
    minScale: Float = 1f,
    maxScale: Float = 1.05f
): Float {
    val scale = remember { Animatable(1f) }
    
    LaunchedEffect(pulsing) {
        if (pulsing) {
            while (true) {
                scale.animateTo(
                    targetValue = maxScale,
                    animationSpec = tween(
                        durationMillis = 600,
                        easing = AnimationEasing.EaseInOut
                    )
                )
                scale.animateTo(
                    targetValue = minScale,
                    animationSpec = tween(
                        durationMillis = 600,
                        easing = AnimationEasing.EaseInOut
                    )
                )
            }
        } else {
            scale.animateTo(1f)
        }
    }
    
    return scale.value
}

// ============================================================================
// SHAKE ANIMATION
// ============================================================================

/**
 * Shake animation for error states.
 */
@Composable
fun shakeOffset(
    shake: Boolean,
    onShakeComplete: () -> Unit = {}
): Float {
    val offset = remember { Animatable(0f) }
    
    LaunchedEffect(shake) {
        if (shake) {
            repeat(3) {
                offset.animateTo(
                    targetValue = 10f,
                    animationSpec = tween(50)
                )
                offset.animateTo(
                    targetValue = -10f,
                    animationSpec = tween(50)
                )
            }
            offset.animateTo(0f, tween(50))
            onShakeComplete()
        }
    }
    
    return offset.value
}

/**
 * Modifier for shake animation.
 */
fun Modifier.shake(
    shake: Boolean,
    onShakeComplete: () -> Unit = {}
): Modifier = composed {
    val offset = shakeOffset(shake, onShakeComplete)
    this.graphicsLayer { translationX = offset }
}
