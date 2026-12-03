package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.TransitionSpec
import kotlinx.coroutines.delay

// ============================================================================
// LOADING STATE ANIMATIONS
// ============================================================================

/**
 * Animated content switcher for loading states.
 * Smoothly transitions between loading, content, and error states.
 */
@Composable
fun <T> AnimatedLoadingContent(
    targetState: T,
    modifier: Modifier = Modifier,
    label: String = "LoadingContent",
    content: @Composable (T) -> Unit
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            fadeIn(
                animationSpec = tween(
                    durationMillis = AnimationDuration.Normal,
                    easing = AnimationEasing.EaseOut
                )
            ) + scaleIn(
                initialScale = 0.95f,
                animationSpec = tween(
                    durationMillis = AnimationDuration.Normal,
                    easing = AnimationEasing.EaseOut
                )
            ) togetherWith fadeOut(
                animationSpec = tween(
                    durationMillis = AnimationDuration.Fast,
                    easing = AnimationEasing.EaseIn
                )
            ) + scaleOut(
                targetScale = 0.95f,
                animationSpec = tween(
                    durationMillis = AnimationDuration.Fast,
                    easing = AnimationEasing.EaseIn
                )
            )
        },
        label = label
    ) { state ->
        content(state)
    }
}

// ============================================================================
// COUNTER ANIMATIONS
// ============================================================================

/**
 * Animated counter for numbers.
 * Animates value changes with roll effect.
 */
@Composable
fun AnimatedCounter(
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    AnimatedContent(
        targetState = count,
        modifier = modifier,
        transitionSpec = {
            if (targetState > initialState) {
                // Counting up - slide from bottom
                slideInVertically { -it } + fadeIn() togetherWith
                        slideOutVertically { it } + fadeOut()
            } else {
                // Counting down - slide from top
                slideInVertically { it } + fadeIn() togetherWith
                        slideOutVertically { -it } + fadeOut()
            }.using(
                androidx.compose.animation.SizeTransform(clip = false)
            )
        },
        label = "AnimatedCounter"
    ) { targetCount ->
        content(targetCount)
    }
}

// ============================================================================
// ENTRANCE ANIMATIONS
// ============================================================================

/**
 * Fade in animation on first appearance.
 */
@Composable
fun FadeInOnMount(
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    durationMillis: Int = AnimationDuration.Normal,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    
    LaunchedEffect(Unit) {
        if (delayMillis > 0) {
            delay(delayMillis.toLong())
        }
        visible = true
    }
    
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = durationMillis,
            easing = AnimationEasing.EaseOut
        ),
        label = "fadeIn"
    )
    
    Box(
        modifier = modifier.graphicsLayer { this.alpha = alpha }
    ) {
        content()
    }
}

/**
 * Scale in animation on first appearance.
 */
@Composable
fun ScaleInOnMount(
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    initialScale: Float = 0.8f,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    
    LaunchedEffect(Unit) {
        if (delayMillis > 0) {
            delay(delayMillis.toLong())
        }
        visible = true
    }
    
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else initialScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "scaleIn"
    )
    
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseOut
        ),
        label = "alphaIn"
    )
    
    Box(
        modifier = modifier
            .scale(scale)
            .graphicsLayer { this.alpha = alpha }
    ) {
        content()
    }
}

/**
 * Slide up animation on first appearance.
 */
@Composable
fun SlideUpOnMount(
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    offsetY: Float = 30f,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    
    LaunchedEffect(Unit) {
        if (delayMillis > 0) {
            delay(delayMillis.toLong())
        }
        visible = true
    }
    
    val translationY by animateFloatAsState(
        targetValue = if (visible) 0f else offsetY,
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseOut
        ),
        label = "slideUp"
    )
    
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseOut
        ),
        label = "alphaUp"
    )
    
    Box(
        modifier = modifier.graphicsLayer {
            this.translationY = translationY
            this.alpha = alpha
        }
    ) {
        content()
    }
}

// ============================================================================
// SUCCESS / ERROR ANIMATIONS
// ============================================================================

/**
 * Bouncy success animation.
 */
@Composable
fun SuccessBounce(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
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
        content()
    }
}

/**
 * Error shake animation.
 */
@Composable
fun ErrorShake(
    trigger: Boolean,
    modifier: Modifier = Modifier,
    onAnimationEnd: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val shakeOffset = remember { Animatable(0f) }
    
    LaunchedEffect(trigger) {
        if (trigger) {
            // Shake sequence
            repeat(3) {
                shakeOffset.animateTo(8f, tween(40))
                shakeOffset.animateTo(-8f, tween(40))
            }
            shakeOffset.animateTo(0f, tween(40))
            onAnimationEnd()
        }
    }
    
    Box(
        modifier = modifier.graphicsLayer {
            translationX = shakeOffset.value
        }
    ) {
        content()
    }
}

// ============================================================================
// TAB INDICATOR ANIMATION
// ============================================================================

/**
 * Animated tab indicator position.
 */
@Composable
fun rememberAnimatedTabIndicatorOffset(
    selectedTabIndex: Int,
    tabCount: Int
): Float {
    val offset by animateFloatAsState(
        targetValue = selectedTabIndex.toFloat() / tabCount.coerceAtLeast(1),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tabIndicator"
    )
    return offset
}

// ============================================================================
// TYPING ANIMATION
// ============================================================================

/**
 * Typing text animation effect.
 */
@Composable
fun rememberTypingAnimation(
    text: String,
    typingSpeed: Long = 50L
): String {
    var displayText by remember { mutableStateOf("") }
    
    LaunchedEffect(text) {
        displayText = ""
        text.forEachIndexed { index, _ ->
            delay(typingSpeed)
            displayText = text.substring(0, index + 1)
        }
    }
    
    return displayText
}

// ============================================================================
// BLINKING ANIMATION
// ============================================================================

/**
 * Blinking cursor animation.
 */
@Composable
fun rememberBlinkingAlpha(
    blinkDuration: Long = 500L
): Float {
    var alpha by remember { mutableStateOf(1f) }
    
    LaunchedEffect(Unit) {
        while (true) {
            delay(blinkDuration)
            alpha = if (alpha == 1f) 0f else 1f
        }
    }
    
    return alpha
}
