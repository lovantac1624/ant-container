package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import kotlin.math.abs

/**
 * GlassActionItem wrapped with lightweight swipe gestures.
 * 
 * Optimized for overlay performance:
 * - Uses simple offset animation instead of SwipeToDismissBox
 * - Minimal recomposition with graphicsLayer
 * - No spring animations that cause jank
 */
@Composable
fun SwipeableGlassActionItem(
    index: Int,
    item: BuilderActionItem,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro> = emptyMap(),
    hasClipboardContent: Boolean,
    isReadOnly: Boolean = false,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onTest: (() -> Unit)? = null,
    onInsertAbove: (() -> Unit)? = null,
    onInsertBelow: (() -> Unit)? = null,
    onDuplicate: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onPasteAbove: (() -> Unit)? = null,
    onPasteBelow: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val enableSwipeToDelete = !isReadOnly && onDelete != null
    val enableSwipeToTest = onTest != null
    
    // If no swipe actions, just render the regular GlassActionItem
    if (!enableSwipeToDelete && !enableSwipeToTest) {
        GlassActionItem(
            index = index,
            item = item,
            templateMap = templateMap,
            macroMap = macroMap,
            hasClipboardContent = hasClipboardContent,
            isReadOnly = isReadOnly,
            onClick = onClick,
            onDelete = onDelete,
            onTest = onTest,
            onInsertAbove = onInsertAbove,
            onInsertBelow = onInsertBelow,
            onDuplicate = onDuplicate,
            onCopy = onCopy,
            onPasteAbove = onPasteAbove,
            onPasteBelow = onPasteBelow,
            modifier = modifier
        )
        return
    }
    
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 80.dp.toPx() }
    var offsetX by remember { mutableFloatStateOf(0f) }
    
    Box(
        modifier = modifier.fillMaxWidth()
    ) {
        // Background indicators (only show when swiping)
        if (offsetX != 0f) {
            SwipeBackgroundSimple(
                offsetX = offsetX,
                swipeThreshold = swipeThreshold,
                enableDelete = enableSwipeToDelete,
                enableTest = enableSwipeToTest
            )
        }
        
        // Foreground content with swipe gesture
        // Use graphicsLayer for offset to avoid recomposition during swipe
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = offsetX
                }
                .pointerInput(enableSwipeToDelete, enableSwipeToTest) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                offsetX > swipeThreshold && enableSwipeToTest -> {
                                    onTest?.invoke()
                                }
                                offsetX < -swipeThreshold && enableSwipeToDelete -> {
                                    onDelete?.invoke()
                                }
                            }
                            offsetX = 0f // Reset position
                        },
                        onDragCancel = {
                            offsetX = 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            val newOffset = offsetX + dragAmount
                            // Limit swipe range and direction based on enabled actions
                            offsetX = when {
                                newOffset > 0 && enableSwipeToTest -> newOffset.coerceAtMost(swipeThreshold * 1.2f)
                                newOffset < 0 && enableSwipeToDelete -> newOffset.coerceAtLeast(-swipeThreshold * 1.2f)
                                else -> 0f
                            }
                        }
                    )
                }
        ) {
            GlassActionItem(
                index = index,
                item = item,
                templateMap = templateMap,
                macroMap = macroMap,
                hasClipboardContent = hasClipboardContent,
                isReadOnly = isReadOnly,
                onClick = onClick,
                onDelete = null, // Hide menu since we have swipe
                onTest = null,
                onInsertAbove = onInsertAbove,
                onInsertBelow = onInsertBelow,
                onDuplicate = onDuplicate,
                onCopy = onCopy,
                onPasteAbove = onPasteAbove,
                onPasteBelow = onPasteBelow
            )
        }
    }
}

/**
 * Simplified swipe background without animations.
 * Uses graphicsLayer for performance.
 */
@Composable
private fun SwipeBackgroundSimple(
    offsetX: Float,
    swipeThreshold: Float,
    enableDelete: Boolean,
    enableTest: Boolean
) {
    val progress = abs(offsetX) / swipeThreshold
    val alpha = (progress * 0.3f).coerceIn(0f, 0.3f)
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(
                color = when {
                    offsetX > 0 && enableTest -> Color(0xFF10B981)
                    offsetX < 0 && enableDelete -> Color(0xFFEF4444)
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 20.dp),
        contentAlignment = if (offsetX > 0) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        val icon = if (offsetX > 0) Icons.Default.PlayArrow else Icons.Default.Delete
        val tint = if (offsetX > 0) Color(0xFF10B981) else Color(0xFFEF4444)
        
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint.copy(alpha = (progress * 2f).coerceIn(0f, 1f)),
            modifier = Modifier.size(28.dp)
        )
    }
}
