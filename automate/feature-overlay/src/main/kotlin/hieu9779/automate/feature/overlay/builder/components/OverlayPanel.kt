package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Direction from which a panel slides in.
 */
enum class PanelDirection {
    /** Slide from right edge */
    RIGHT,
    /** Slide from bottom edge */
    BOTTOM
}

/**
 * A sliding overlay panel that animates in from right or bottom.
 * The scrim layer behind it dims the content underneath.
 *
 * @param visible Whether the panel is currently shown
 * @param direction Where the panel slides from
 * @param onDismiss Called when the user taps scrim or swipes to dismiss
 * @param fraction How much of the parent the panel occupies (0f..1f)
 * @param content Panel content
 */
@Composable
fun OverlayPanel(
    visible: Boolean,
    direction: PanelDirection = PanelDirection.RIGHT,
    onDismiss: () -> Unit,
    fraction: Float = 1f,
    content: @Composable BoxScope.() -> Unit
) {
    val animSpec = tween<Float>(durationMillis = 280)
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = animSpec,
        label = "panel_slide"
    )

    // Don't compose anything when fully hidden
    if (progress == 0f && !visible) return

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress * 0.6f }
                .background(BuilderColors.scrim)
                .then(
                    if (visible) Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
                    else Modifier
                )
        )

        // Panel
        when (direction) {
            PanelDirection.RIGHT -> RightPanel(progress, fraction, onDismiss, content)
            PanelDirection.BOTTOM -> BottomPanel(progress, fraction, onDismiss, content)
        }
    }
}

@Composable
private fun BoxScope.RightPanel(
    progress: Float,
    fraction: Float,
    onDismiss: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(fraction)
            .align(Alignment.CenterEnd)
            .graphicsLayer {
                val totalWidth = size.width
                translationX = totalWidth * (1f - progress)
            }
            .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
            .background(BuilderColors.panelBackground)
            .pointerInput(Unit) {
                var totalDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDragX = 0f },
                    onDragEnd = {
                        if (totalDragX > 80f) onDismiss()
                    },
                    onDragCancel = { totalDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        totalDragX += dragAmount
                    }
                )
            },
        content = content
    )
}

@Composable
private fun BoxScope.BottomPanel(
    progress: Float,
    fraction: Float,
    onDismiss: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(fraction)
            .align(Alignment.BottomCenter)
            .graphicsLayer {
                val totalHeight = size.height
                translationY = totalHeight * (1f - progress)
            }
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(BuilderColors.panelBackground),
        content = content
    )
}
