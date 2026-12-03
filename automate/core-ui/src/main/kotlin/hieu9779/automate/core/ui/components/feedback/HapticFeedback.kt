package hieu9779.automate.core.ui.components.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

// ============================================================================
// HAPTIC FEEDBACK UTILITY
// ============================================================================

/**
 * Predefined haptic effect types for consistent feedback across the app.
 *
 * Usage:
 * ```
 * val haptic = rememberHaptic()
 * Button(onClick = { haptic.confirm(); doSomething() })
 * ```
 */
object HapticEffect {
    /** Light tick — toggles, selections, checkbox changes */
    val Tick = HapticFeedbackType.TextHandleMove

    /** Confirm — save, publish, run success */
    val Confirm = HapticFeedbackType.LongPress

    /** Warning — delete confirmation, destructive actions */
    val Warning = HapticFeedbackType.LongPress
}

/**
 * Performer class wrapping [HapticFeedback] with semantic methods.
 *
 * Provides named haptic methods (tick, confirm, warning) instead of
 * requiring callers to know [HapticFeedbackType] constants.
 */
class HapticFeedbackPerformer(private val haptic: HapticFeedback) {

    /** Light tick for toggles, selections, minor state changes */
    fun tick() = haptic.performHapticFeedback(HapticEffect.Tick)

    /** Confirmation haptic for save, publish, run */
    fun confirm() = haptic.performHapticFeedback(HapticEffect.Confirm)

    /** Warning haptic for delete, destructive actions */
    fun warning() = haptic.performHapticFeedback(HapticEffect.Warning)
}

/**
 * Remember a [HapticFeedbackPerformer] scoped to the current composition.
 *
 * Example:
 * ```kotlin
 * @Composable
 * fun MyScreen() {
 *     val haptic = rememberHaptic()
 *
 *     Button(onClick = {
 *         haptic.confirm()
 *         viewModel.saveMacro()
 *     }) { Text("Save") }
 * }
 * ```
 */
@Composable
fun rememberHaptic(): HapticFeedbackPerformer {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) { HapticFeedbackPerformer(haptic) }
}
