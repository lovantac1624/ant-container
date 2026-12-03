package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.StaggerDelay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// ============================================================================
// LIST ITEM APPEAR ANIMATION
// ============================================================================

/**
 * State for tracking list item appearance animations.
 */
class ListAppearanceState(
    private val staggerDelayMs: Int = StaggerDelay.Small
) {
    private val appearedItems = mutableSetOf<Int>()
    
    fun shouldAnimate(index: Int): Boolean {
        return if (index !in appearedItems) {
            appearedItems.add(index)
            true
        } else {
            false
        }
    }
    
    fun getDelay(index: Int): Int {
        return StaggerDelay.forIndex(index, staggerDelayMs)
    }
    
    fun reset() {
        appearedItems.clear()
    }
}

@Composable
fun rememberListAppearanceState(
    staggerDelayMs: Int = StaggerDelay.Small
): ListAppearanceState {
    return remember { ListAppearanceState(staggerDelayMs) }
}

/**
 * Modifier for list item appearance animation.
 * Items animate in with staggered delay based on their index.
 */
fun Modifier.listItemAppear(
    index: Int,
    state: ListAppearanceState
): Modifier = composed {
    var animationPlayed by remember { mutableStateOf(!state.shouldAnimate(index)) }
    
    val alpha by animateFloatAsState(
        targetValue = if (animationPlayed) 1f else 0f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            delayMillis = if (animationPlayed) 0 else state.getDelay(index),
            easing = AnimationEasing.EaseOut
        ),
        label = "listItemAlpha"
    )
    
    val offsetY by animateFloatAsState(
        targetValue = if (animationPlayed) 0f else 20f,
        animationSpec = tween(
            durationMillis = AnimationDuration.Fast,
            delayMillis = if (animationPlayed) 0 else state.getDelay(index),
            easing = AnimationEasing.EaseOut
        ),
        label = "listItemOffset"
    )
    
    LaunchedEffect(Unit) {
        if (!animationPlayed) {
            delay(state.getDelay(index).toLong())
            animationPlayed = true
        }
    }
    
    this.graphicsLayer {
        this.alpha = alpha
        translationY = offsetY
    }
}

// ============================================================================
// SWIPE TO DISMISS
// ============================================================================

enum class SwipeDirection {
    Left,
    Right,
    Both
}

data class SwipeAction(
    val onAction: () -> Unit,
    val threshold: Float = 0.3f // 30% of width
)

/**
 * State for swipe-to-dismiss functionality.
 */
class SwipeToDismissState {
    var offsetX by mutableFloatStateOf(0f)
        private set
    
    var isDismissing by mutableStateOf(false)
        private set
    
    val progress: Float
        get() = abs(offsetX)
    
    val direction: SwipeDirection?
        get() = when {
            offsetX > 0 -> SwipeDirection.Right
            offsetX < 0 -> SwipeDirection.Left
            else -> null
        }
    
    fun onDrag(dragAmount: Float, maxOffset: Float, allowedDirection: SwipeDirection) {
        val newOffset = offsetX + dragAmount
        offsetX = when (allowedDirection) {
            SwipeDirection.Left -> newOffset.coerceIn(-maxOffset, 0f)
            SwipeDirection.Right -> newOffset.coerceIn(0f, maxOffset)
            SwipeDirection.Both -> newOffset.coerceIn(-maxOffset, maxOffset)
        }
    }
    
    suspend fun onDragEnd(
        threshold: Float,
        maxOffset: Float,
        onDismissLeft: (() -> Unit)? = null,
        onDismissRight: (() -> Unit)? = null
    ) {
        val progressPercent = abs(offsetX) / maxOffset
        
        if (progressPercent >= threshold) {
            isDismissing = true
            if (offsetX < 0) {
                onDismissLeft?.invoke()
            } else {
                onDismissRight?.invoke()
            }
        }
        
        // Reset offset
        offsetX = 0f
        isDismissing = false
    }
    
    fun reset() {
        offsetX = 0f
        isDismissing = false
    }
}

@Composable
fun rememberSwipeToDismissState(): SwipeToDismissState {
    return remember { SwipeToDismissState() }
}

/**
 * Modifier for swipe-to-dismiss functionality.
 */
fun Modifier.swipeToDismiss(
    state: SwipeToDismissState,
    direction: SwipeDirection = SwipeDirection.Both,
    threshold: Float = 0.3f,
    onDismissLeft: (() -> Unit)? = null,
    onDismissRight: (() -> Unit)? = null
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var maxWidth by remember { mutableFloatStateOf(0f) }
    
    this
        .graphicsLayer {
            maxWidth = size.width
        }
        .pointerInput(direction) {
            detectDragGesturesAfterLongPress(
                onDragStart = { /* Start drag */ },
                onDragEnd = {
                    scope.launch {
                        state.onDragEnd(
                            threshold = threshold,
                            maxOffset = maxWidth,
                            onDismissLeft = onDismissLeft,
                            onDismissRight = onDismissRight
                        )
                    }
                },
                onDragCancel = {
                    state.reset()
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    state.onDrag(dragAmount.x, maxWidth, direction)
                }
            )
        }
        .offset { IntOffset(state.offsetX.roundToInt(), 0) }
}

// ============================================================================
// DRAG TO REORDER
// ============================================================================

/**
 * State for drag-to-reorder functionality.
 */
class DragToReorderState<T>(
    private val onReorder: (from: Int, to: Int) -> Unit
) {
    var draggedItemIndex by mutableIntStateOf(-1)
        private set
    
    var dragOffset by mutableFloatStateOf(0f)
        private set
    
    var targetIndex by mutableIntStateOf(-1)
        private set
    
    val isDragging: Boolean
        get() = draggedItemIndex >= 0
    
    fun startDrag(index: Int) {
        draggedItemIndex = index
        targetIndex = index
        dragOffset = 0f
    }
    
    fun updateDrag(offsetChange: Float, itemHeight: Float, itemCount: Int) {
        dragOffset += offsetChange
        
        // Calculate target index based on drag offset
        val offsetItems = (dragOffset / itemHeight).roundToInt()
        val newTarget = (draggedItemIndex + offsetItems).coerceIn(0, itemCount - 1)
        
        if (newTarget != targetIndex && newTarget != draggedItemIndex) {
            targetIndex = newTarget
        }
    }
    
    fun endDrag() {
        if (targetIndex >= 0 && targetIndex != draggedItemIndex) {
            onReorder(draggedItemIndex, targetIndex)
        }
        
        draggedItemIndex = -1
        targetIndex = -1
        dragOffset = 0f
    }
    
    fun cancelDrag() {
        draggedItemIndex = -1
        targetIndex = -1
        dragOffset = 0f
    }
}

@Composable
fun <T> rememberDragToReorderState(
    onReorder: (from: Int, to: Int) -> Unit
): DragToReorderState<T> {
    return remember { DragToReorderState(onReorder) }
}

/**
 * Modifier for items that can be dragged to reorder.
 */
fun <T> Modifier.draggableItem(
    index: Int,
    state: DragToReorderState<T>,
    itemHeight: Float,
    itemCount: Int
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val isDragged = state.draggedItemIndex == index
    
    val scale by animateFloatAsState(
        targetValue = if (isDragged) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dragScale"
    )
    
    val elevation by animateFloatAsState(
        targetValue = if (isDragged) 8f else 0f,
        animationSpec = tween(AnimationDuration.Fast),
        label = "dragElevation"
    )
    
    // Calculate offset for non-dragged items
    val itemOffset by animateFloatAsState(
        targetValue = when {
            !state.isDragging -> 0f
            index == state.draggedItemIndex -> 0f
            state.targetIndex < state.draggedItemIndex && index >= state.targetIndex && index < state.draggedItemIndex -> itemHeight
            state.targetIndex > state.draggedItemIndex && index <= state.targetIndex && index > state.draggedItemIndex -> -itemHeight
            else -> 0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "itemOffset"
    )
    
    this
        .scale(scale)
        .graphicsLayer {
            shadowElevation = elevation
            translationY = if (isDragged) state.dragOffset else itemOffset
        }
        .pointerInput(index) {
            detectDragGesturesAfterLongPress(
                onDragStart = { state.startDrag(index) },
                onDragEnd = { state.endDrag() },
                onDragCancel = { state.cancelDrag() },
                onDrag = { change, dragAmount ->
                    change.consume()
                    state.updateDrag(dragAmount.y, itemHeight, itemCount)
                }
            )
        }
}

// ============================================================================
// SCROLL ANIMATIONS
// ============================================================================

/**
 * Calculate parallax offset based on scroll position.
 */
@Composable
fun rememberParallaxOffset(
    scrollState: LazyListState,
    itemIndex: Int,
    parallaxFactor: Float = 0.5f
): Float {
    val offset by remember {
        derivedStateOf {
            val layoutInfo = scrollState.layoutInfo
            val itemInfo = layoutInfo.visibleItemsInfo.find { it.index == itemIndex }
            if (itemInfo != null) {
                (itemInfo.offset * parallaxFactor)
            } else {
                0f
            }
        }
    }
    return offset
}

/**
 * Calculate scale based on scroll position (center items are larger).
 */
@Composable
fun rememberScrollScale(
    scrollState: LazyListState,
    itemIndex: Int,
    minScale: Float = 0.85f,
    maxScale: Float = 1f
): Float {
    val scale by remember {
        derivedStateOf {
            val layoutInfo = scrollState.layoutInfo
            val itemInfo = layoutInfo.visibleItemsInfo.find { it.index == itemIndex }
            if (itemInfo != null) {
                val center = layoutInfo.viewportEndOffset / 2f
                val itemCenter = itemInfo.offset + (itemInfo.size / 2f)
                val distanceFromCenter = abs(center - itemCenter)
                val maxDistance = layoutInfo.viewportEndOffset / 2f
                
                val normalizedDistance = (distanceFromCenter / maxDistance).coerceIn(0f, 1f)
                maxScale - (normalizedDistance * (maxScale - minScale))
            } else {
                minScale
            }
        }
    }
    return scale
}

/**
 * Calculate alpha based on scroll position (fades at edges).
 */
@Composable
fun rememberScrollAlpha(
    scrollState: LazyListState,
    itemIndex: Int,
    fadeEdgePercent: Float = 0.2f
): Float {
    val alpha by remember {
        derivedStateOf {
            val layoutInfo = scrollState.layoutInfo
            val itemInfo = layoutInfo.visibleItemsInfo.find { it.index == itemIndex }
            if (itemInfo != null) {
                val itemTop = itemInfo.offset.toFloat()
                val itemBottom = itemInfo.offset + itemInfo.size.toFloat()
                val viewportStart = 0f
                val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
                val fadeZone = layoutInfo.viewportEndOffset * fadeEdgePercent
                
                when {
                    itemTop < fadeZone -> (itemTop / fadeZone).coerceIn(0f, 1f)
                    itemBottom > viewportEnd - fadeZone -> 
                        ((viewportEnd - itemBottom) / fadeZone + 1f).coerceIn(0f, 1f)
                    else -> 1f
                }
            } else {
                0f
            }
        }
    }
    return alpha
}
