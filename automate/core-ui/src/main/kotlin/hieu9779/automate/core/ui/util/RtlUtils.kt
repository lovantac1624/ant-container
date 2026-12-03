package hieu9779.automate.core.ui.util

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * RTL (Right-to-Left) support utilities for AutoMate.
 * Provides consistent RTL layout handling across the app.
 */

// region Layout Direction Detection

/**
 * Returns true if the current layout direction is RTL.
 */
val isRtl: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LocalLayoutDirection.current == LayoutDirection.Rtl

/**
 * Returns the current layout direction.
 */
val currentLayoutDirection: LayoutDirection
    @Composable
    @ReadOnlyComposable
    get() = LocalLayoutDirection.current

// endregion

// region Modifiers

/**
 * Modifier that mirrors the content horizontally in RTL layout.
 * Useful for icons or graphics that should flip direction.
 */
@Composable
fun Modifier.mirrorForRtl(): Modifier {
    return if (isRtl) {
        this.scale(scaleX = -1f, scaleY = 1f)
    } else {
        this
    }
}

/**
 * Modifier that prevents mirroring in RTL layout.
 * Useful for content that should maintain its original direction (e.g., logos, flags).
 */
@Composable
fun Modifier.noRtlMirror(): Modifier {
    // In Compose, content doesn't auto-mirror by default, 
    // so this is mainly for documentation purposes
    return this
}

// endregion

// region Alignment Helpers

/**
 * Returns Start alignment that resolves based on layout direction.
 */
val Alignment.Companion.StartCenter: Alignment
    @Composable
    get() = if (isRtl) CenterEnd else CenterStart

/**
 * Returns End alignment that resolves based on layout direction.
 */
val Alignment.Companion.EndCenter: Alignment
    @Composable
    get() = if (isRtl) CenterStart else CenterEnd

// endregion

// region Arrangement Helpers

/**
 * Returns Start arrangement based on layout direction.
 */
object RtlAwareArrangement {
    /**
     * Start arrangement that respects RTL.
     */
    val Start: Arrangement.Horizontal
        @Composable
        get() = if (isRtl) Arrangement.End else Arrangement.Start
    
    /**
     * End arrangement that respects RTL.
     */
    val End: Arrangement.Horizontal
        @Composable
        get() = if (isRtl) Arrangement.Start else Arrangement.End
}

// endregion

// region Padding/Spacing Helpers

/**
 * Data class representing directional values that should be RTL-aware.
 */
data class DirectionalPadding(
    val start: Dp,
    val top: Dp,
    val end: Dp,
    val bottom: Dp
) {
    /**
     * Returns padding values resolved for the current layout direction.
     */
    @Composable
    fun resolve(): ResolvedPadding {
        return if (isRtl) {
            ResolvedPadding(
                left = end,
                top = top,
                right = start,
                bottom = bottom
            )
        } else {
            ResolvedPadding(
                left = start,
                top = top,
                right = end,
                bottom = bottom
            )
        }
    }
    
    companion object {
        /**
         * Creates symmetric horizontal padding.
         */
        fun horizontal(value: Dp) = DirectionalPadding(
            start = value,
            top = 0.dp,
            end = value,
            bottom = 0.dp
        )
        
        /**
         * Creates symmetric vertical padding.
         */
        fun vertical(value: Dp) = DirectionalPadding(
            start = 0.dp,
            top = value,
            end = 0.dp,
            bottom = value
        )
        
        /**
         * Creates uniform padding.
         */
        fun all(value: Dp) = DirectionalPadding(
            start = value,
            top = value,
            end = value,
            bottom = value
        )
    }
}

/**
 * Resolved padding with absolute left/right values.
 */
data class ResolvedPadding(
    val left: Dp,
    val top: Dp,
    val right: Dp,
    val bottom: Dp
)

// endregion

// region Testing Helpers

/**
 * Composable wrapper that forces RTL layout direction.
 * Useful for testing RTL layouts.
 */
@Composable
fun ForceRtlLayout(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        content()
    }
}

/**
 * Composable wrapper that forces LTR layout direction.
 * Useful for testing LTR layouts.
 */
@Composable
fun ForceLtrLayout(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        content()
    }
}

// endregion

// region Icon Direction

/**
 * Icons that should be mirrored in RTL layouts.
 * These typically indicate direction (arrows, etc.).
 */
object MirroredIcons {
    // Add icon names here that should be mirrored
    val directionalIcons = setOf(
        "arrow_back",
        "arrow_forward",
        "keyboard_arrow_left",
        "keyboard_arrow_right",
        "chevron_left",
        "chevron_right",
        "navigate_before",
        "navigate_next",
        "first_page",
        "last_page",
        "arrow_back_ios",
        "arrow_forward_ios",
        "send",
        "reply",
        "redo",
        "undo",
        "exit_to_app",
        "open_in_new",
        "shortcut",
        "trending_flat",
        "format_indent_decrease",
        "format_indent_increase"
    )
    
    /**
     * Checks if an icon should be mirrored in RTL.
     */
    fun shouldMirror(iconName: String): Boolean {
        return directionalIcons.contains(iconName.lowercase())
    }
}

// endregion

// region Text Direction

/**
 * Determines if text is primarily RTL based on its content.
 * Useful for mixed-direction text handling.
 */
fun isRtlText(text: String): Boolean {
    if (text.isEmpty()) return false
    
    val rtlChars = text.count { char ->
        val type = Character.getDirectionality(char)
        type == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
        type == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
        type == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING ||
        type == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE
    }
    
    val ltrChars = text.count { char ->
        val type = Character.getDirectionality(char)
        type == Character.DIRECTIONALITY_LEFT_TO_RIGHT ||
        type == Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING ||
        type == Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE
    }
    
    return rtlChars > ltrChars
}

// endregion
