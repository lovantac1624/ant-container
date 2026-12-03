package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.TransitionSpec

/**
 * Navigation transition presets for consistent navigation animations.
 * Use these with Navigation Compose or manual screen management.
 */
object NavigationTransitions {
    
    // ============================================================================
    // HORIZONTAL SLIDE (Standard forward/back navigation)
    // ============================================================================
    
    /**
     * Default enter transition for forward navigation.
     * Screen slides in from the right.
     */
    val slideInFromRight: EnterTransition = slideInHorizontally(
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
    
    /**
     * Default exit transition when navigating forward.
     * Current screen slides to the left.
     */
    val slideOutToLeft: ExitTransition = slideOutHorizontally(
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
    
    /**
     * Enter transition when navigating back.
     * Screen slides in from the left.
     */
    val slideInFromLeft: EnterTransition = slideInHorizontally(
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
    
    /**
     * Exit transition when navigating back.
     * Current screen slides to the right.
     */
    val slideOutToRight: ExitTransition = slideOutHorizontally(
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
    
    // ============================================================================
    // VERTICAL SLIDE (Bottom sheets, modals)
    // ============================================================================
    
    /**
     * Enter from bottom - for bottom sheets and modals.
     */
    val slideInFromBottom: EnterTransition = slideInVertically(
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
    
    /**
     * Exit to bottom - for dismissing bottom sheets.
     */
    val slideOutToBottom: ExitTransition = slideOutVertically(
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
    
    /**
     * Enter from top - for dropdown menus, notifications.
     */
    val slideInFromTop: EnterTransition = slideInVertically(
        initialOffsetY = { -it },
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseOut
        )
    )
    
    /**
     * Exit to top - for dismissing top overlays.
     */
    val slideOutToTop: ExitTransition = slideOutVertically(
        targetOffsetY = { -it },
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseIn
        )
    )
    
    // ============================================================================
    // SCALE (Dialogs, popups)
    // ============================================================================
    
    /**
     * Scale in from center - for dialogs.
     */
    val scaleInFromCenter: EnterTransition = scaleIn(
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
    
    /**
     * Scale out to center - for closing dialogs.
     */
    val scaleOutToCenter: ExitTransition = scaleOut(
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
    
    // ============================================================================
    // FADE ONLY (Subtle transitions)
    // ============================================================================
    
    /**
     * Simple fade in.
     */
    val fadeInOnly: EnterTransition = fadeIn(
        animationSpec = tween(
            durationMillis = AnimationDuration.Normal,
            easing = AnimationEasing.EaseInOut
        )
    )
    
    /**
     * Simple fade out.
     */
    val fadeOutOnly: ExitTransition = fadeOut(
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseInOut
        )
    )
    
    // ============================================================================
    // SHARED ELEMENT STYLE (Scale + Fade)
    // ============================================================================
    
    /**
     * Enter with slight scale - mimics shared element transition.
     */
    val expandIn: EnterTransition = scaleIn(
        initialScale = 0.92f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Medium,
            easing = AnimationEasing.EaseOut
        )
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = AnimationDuration.Medium,
            easing = AnimationEasing.EaseOut
        )
    )
    
    /**
     * Exit with slight scale - mimics shared element transition.
     */
    val shrinkOut: ExitTransition = scaleOut(
        targetScale = 0.92f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseIn
        )
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            easing = AnimationEasing.EaseIn
        )
    )
    
    // ============================================================================
    // NONE (Instant transitions)
    // ============================================================================
    
    /**
     * No animation - instant enter.
     */
    val none: EnterTransition = fadeIn(
        animationSpec = tween(durationMillis = 0)
    )
    
    /**
     * No animation - instant exit.
     */
    val noneExit: ExitTransition = fadeOut(
        animationSpec = tween(durationMillis = 0)
    )
}

/**
 * Preset transition combinations for common navigation patterns.
 */
object TransitionPresets {
    
    /**
     * Standard horizontal slide for forward/back navigation.
     */
    data class HorizontalSlide(
        val enterTransition: EnterTransition = NavigationTransitions.slideInFromRight,
        val exitTransition: ExitTransition = NavigationTransitions.slideOutToLeft,
        val popEnterTransition: EnterTransition = NavigationTransitions.slideInFromLeft,
        val popExitTransition: ExitTransition = NavigationTransitions.slideOutToRight
    )
    
    /**
     * Bottom sheet style transition.
     */
    data class BottomSheet(
        val enterTransition: EnterTransition = NavigationTransitions.slideInFromBottom,
        val exitTransition: ExitTransition = NavigationTransitions.slideOutToBottom,
        val popEnterTransition: EnterTransition = NavigationTransitions.fadeInOnly,
        val popExitTransition: ExitTransition = NavigationTransitions.slideOutToBottom
    )
    
    /**
     * Dialog style transition.
     */
    data class Dialog(
        val enterTransition: EnterTransition = NavigationTransitions.scaleInFromCenter,
        val exitTransition: ExitTransition = NavigationTransitions.scaleOutToCenter,
        val popEnterTransition: EnterTransition = NavigationTransitions.fadeInOnly,
        val popExitTransition: ExitTransition = NavigationTransitions.scaleOutToCenter
    )
    
    /**
     * Fade only transition for subtle navigation.
     */
    data class Fade(
        val enterTransition: EnterTransition = NavigationTransitions.fadeInOnly,
        val exitTransition: ExitTransition = NavigationTransitions.fadeOutOnly,
        val popEnterTransition: EnterTransition = NavigationTransitions.fadeInOnly,
        val popExitTransition: ExitTransition = NavigationTransitions.fadeOutOnly
    )
    
    /**
     * Shared element style for detail screens.
     */
    data class DetailExpand(
        val enterTransition: EnterTransition = NavigationTransitions.expandIn,
        val exitTransition: ExitTransition = NavigationTransitions.fadeOutOnly,
        val popEnterTransition: EnterTransition = NavigationTransitions.fadeInOnly,
        val popExitTransition: ExitTransition = NavigationTransitions.shrinkOut
    )
    
    /**
     * Get default transitions for Navigation Compose.
     */
    fun default() = HorizontalSlide()
}
