package hieu9779.automate.core.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * AutoMate Animation System
 * 
 * Defines all animation tokens for consistent motion throughout the app.
 * Based on Material Design motion principles with custom adjustments for glassmorphism.
 */

// ============================================================================
// DURATION TOKENS
// ============================================================================

object AnimationDuration {
    /** Instant - No animation */
    const val Instant = 0
    
    /** Extra Fast - 100ms - Micro-interactions like button press */
    const val ExtraFast = 100
    
    /** Fast - 150ms - Quick transitions, ripples */
    const val Fast = 150
    
    /** Normal - 300ms - Standard transitions */
    const val Normal = 300
    
    /** Medium - 400ms - Page transitions, modal open */
    const val Medium = 400
    
    /** Slow - 450ms - Complex animations */
    const val Slow = 450
    
    /** Slower - 600ms - Elaborate animations */
    const val Slower = 600
    
    /** Stagger - 50ms - Delay between staggered list items */
    const val Stagger = 50
    
    /** Shimmer - 1500ms - Skeleton loading shimmer */
    const val Shimmer = 1500
    
    /** Lottie Short - 2000ms - Short Lottie animations */
    const val LottieShort = 2000
    
    /** Lottie Long - 3000ms - Long Lottie animations */
    const val LottieLong = 3000
}

// ============================================================================
// EASING TOKENS
// ============================================================================

object AnimationEasing {
    /**
     * Linear - Constant speed, no acceleration
     * Use for: Continuous animations like shimmer
     */
    val Linear: Easing = LinearEasing
    
    /**
     * Ease Out - Fast start, slow end
     * Use for: Elements entering the screen
     */
    val EaseOut: Easing = LinearOutSlowInEasing
    
    /**
     * Ease In - Slow start, fast end
     * Use for: Elements leaving the screen
     */
    val EaseIn: Easing = FastOutLinearInEasing
    
    /**
     * Ease In Out - Slow start, fast middle, slow end
     * Use for: Elements that move within the screen
     */
    val EaseInOut: Easing = FastOutSlowInEasing
    
    /**
     * Emphasized - Custom easing for emphasis
     * Use for: Important transitions, hero animations
     */
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    
    /**
     * Emphasized Accelerate - For elements exiting with emphasis
     */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    
    /**
     * Emphasized Decelerate - For elements entering with emphasis
     */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    
    /**
     * Standard - Default Material motion
     */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    
    /**
     * Standard Accelerate
     */
    val StandardAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    
    /**
     * Standard Decelerate
     */
    val StandardDecelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    
    /**
     * Bounce - Slight overshoot and settle
     * Use for: Playful interactions
     */
    val Bounce: Easing = CubicBezierEasing(0.68f, -0.55f, 0.265f, 1.55f)
}

// ============================================================================
// SPRING TOKENS
// ============================================================================

object AnimationSpring {
    /**
     * Default Spring - Standard bouncy animation
     */
    val Default = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium
    )
    
    /**
     * Gentle Spring - Soft, subtle bounce
     * Use for: Subtle UI movements
     */
    val Gentle = spring<Float>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessLow
    )
    
    /**
     * Snappy Spring - Quick and responsive
     * Use for: Button presses, quick interactions
     */
    val Snappy = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh
    )
    
    /**
     * Bouncy Spring - Noticeable bounce effect
     * Use for: Playful animations, success states
     */
    val Bouncy = spring<Float>(
        dampingRatio = Spring.DampingRatioHighBouncy,
        stiffness = Spring.StiffnessMedium
    )
    
    /**
     * Stiff Spring - Very quick with minimal bounce
     * Use for: Precise, professional animations
     */
    val Stiff = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh
    )
    
    // Spring configurations as parameters for animated values
    object Spec {
        const val DampingRatioDefault = 0.8f
        const val StiffnessDefault = 400f
        
        const val DampingRatioGentle = 0.9f
        const val StiffnessGentle = 200f
        
        const val DampingRatioSnappy = 1f
        const val StiffnessSnappy = 800f
        
        const val DampingRatioBouncy = 0.5f
        const val StiffnessBouncy = 400f
    }
}

// ============================================================================
// TWEEN PRESETS
// ============================================================================

object AnimationTween {
    /**
     * Fast Enter - Quick entry animation
     */
    fun <T> fastEnter() = tween<T>(
        durationMillis = AnimationDuration.Fast,
        easing = AnimationEasing.EaseOut
    )
    
    /**
     * Fast Exit - Quick exit animation
     */
    fun <T> fastExit() = tween<T>(
        durationMillis = AnimationDuration.Fast,
        easing = AnimationEasing.EaseIn
    )
    
    /**
     * Normal - Standard transition
     */
    fun <T> normal() = tween<T>(
        durationMillis = AnimationDuration.Normal,
        easing = AnimationEasing.EaseInOut
    )
    
    /**
     * Emphasized Enter - Hero entry animation
     */
    fun <T> emphasizedEnter() = tween<T>(
        durationMillis = AnimationDuration.Medium,
        easing = AnimationEasing.EmphasizedDecelerate
    )
    
    /**
     * Emphasized Exit - Hero exit animation
     */
    fun <T> emphasizedExit() = tween<T>(
        durationMillis = AnimationDuration.Normal,
        easing = AnimationEasing.EmphasizedAccelerate
    )
    
    /**
     * Shimmer - Skeleton loading animation
     */
    fun <T> shimmer() = tween<T>(
        durationMillis = AnimationDuration.Shimmer,
        easing = AnimationEasing.Linear
    )
}

// ============================================================================
// MOTION SCALE VALUES
// ============================================================================

object MotionScale {
    /** Button press scale */
    const val ButtonPress = 0.95f
    
    /** Card press scale */
    const val CardPress = 0.98f
    
    /** FAB press scale */
    const val FABPress = 0.9f
    
    /** Subtle press for large items */
    const val SubtlePress = 0.99f
    
    /** Expand scale for hover effects */
    const val Expand = 1.02f
    
    /** Large expand for featured items */
    const val ExpandLarge = 1.05f
}

// ============================================================================
// STAGGER DELAY
// ============================================================================

object StaggerDelay {
    /** Micro - 30ms between items */
    const val Micro = 30
    
    /** Small - 50ms between items */
    const val Small = 50
    
    /** Medium - 75ms between items */
    const val Medium = 75
    
    /** Large - 100ms between items */
    const val Large = 100
    
    /**
     * Calculate stagger delay for an item at given index
     */
    fun forIndex(index: Int, baseDelay: Int = Small): Int = index * baseDelay
}

// ============================================================================
// TRANSITION SPECS
// ============================================================================

object TransitionSpec {
    /**
     * Screen Enter - For screens entering
     */
    object ScreenEnter {
        const val duration = AnimationDuration.Normal
        val easing = AnimationEasing.EaseOut
        const val initialOffsetX = 100 // dp
        const val initialAlpha = 0f
    }
    
    /**
     * Screen Exit - For screens exiting
     */
    object ScreenExit {
        const val duration = 250
        val easing = AnimationEasing.EaseIn
        const val targetOffsetX = -100 // dp
        const val targetAlpha = 0f
    }
    
    /**
     * Dialog Open - For dialogs appearing
     */
    object DialogOpen {
        const val duration = 200
        val easing = AnimationEasing.EaseOut
        const val initialScale = 0.9f
        const val initialAlpha = 0f
    }
    
    /**
     * Dialog Close - For dialogs closing
     */
    object DialogClose {
        const val duration = 150
        val easing = AnimationEasing.EaseIn
        const val targetScale = 0.95f
        const val targetAlpha = 0f
    }
    
    /**
     * Bottom Sheet - For bottom sheets
     */
    object BottomSheet {
        const val enterDuration = AnimationDuration.Normal
        const val exitDuration = 250
        val easing = AnimationEasing.EaseOut
    }
    
    /**
     * List Item - For list item animations
     */
    object ListItem {
        const val duration = AnimationDuration.Fast
        val easing = AnimationEasing.EaseOut
        const val initialOffsetY = 20 // dp
        const val initialAlpha = 0f
    }
    
    /**
     * Expand Collapse - For expandable sections
     */
    object ExpandCollapse {
        const val duration = AnimationDuration.Normal
        val easing = AnimationEasing.EaseInOut
    }
    
    /**
     * Fade - Simple fade transitions
     */
    object Fade {
        const val duration = AnimationDuration.Normal
        val easing = AnimationEasing.EaseInOut
    }
    
    /**
     * Crossfade - For tab/page changes
     */
    object Crossfade {
        const val duration = AnimationDuration.Normal
        val easing = AnimationEasing.EaseInOut
    }
}

// ============================================================================
// MICRO-INTERACTION SPECS
// ============================================================================

object MicroInteraction {
    /**
     * Button Press - Scale down on press
     */
    object ButtonPress {
        const val targetScale = MotionScale.ButtonPress
        const val duration = AnimationDuration.ExtraFast
    }
    
    /**
     * Switch Toggle - Toggle animation
     */
    object SwitchToggle {
        const val thumbDuration = 200
        const val trackDuration = 200
    }
    
    /**
     * Card Tap - Elevation change on tap
     */
    object CardTap {
        const val duration = AnimationDuration.Fast
        const val elevationPressed = 8 // dp
        const val elevationDefault = 4 // dp
    }
    
    /**
     * FAB Press - FAB interaction
     */
    object FABPress {
        const val targetScale = MotionScale.FABPress
        const val duration = AnimationDuration.ExtraFast
    }
    
    /**
     * Pull to Refresh - Refresh animation
     */
    object PullToRefresh {
        const val threshold = 80 // dp
        const val rotationDuration = 1000
    }
    
    /**
     * Ripple - Touch ripple effect
     */
    object Ripple {
        const val duration = 400
    }
}

// ============================================================================
// LOADING ANIMATION SPECS
// ============================================================================

object LoadingAnimation {
    /**
     * Shimmer Effect - Skeleton loading
     */
    object Shimmer {
        const val duration = AnimationDuration.Shimmer
        const val delayBetweenLoops = 500
        val easing = AnimationEasing.Linear
    }
    
    /**
     * Spinner - Circular progress
     */
    object Spinner {
        const val rotationDuration = 1000
        const val strokeWidth = 4 // dp
    }
    
    /**
     * Pulse - Pulsing dot animation
     */
    object Pulse {
        const val duration = 1000
        const val minScale = 0.8f
        const val maxScale = 1.2f
    }
    
    /**
     * Content Fade In - After loading completes
     */
    object ContentFadeIn {
        const val duration = AnimationDuration.Normal
        val easing = AnimationEasing.EaseOut
        const val staggerDelay = StaggerDelay.Small
    }
}
