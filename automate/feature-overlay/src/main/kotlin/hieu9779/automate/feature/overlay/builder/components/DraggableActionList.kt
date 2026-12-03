package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * State holder for drag-to-reorder functionality
 */
class ReorderableListState(
    val listState: LazyListState
) {
    var draggedItem by mutableStateOf<Int?>(null)
        private set
    
    var draggedDistance by mutableFloatStateOf(0f)
        private set
    
    var currentIndexOfDraggedItem by mutableStateOf<Int?>(null)
        private set
    
    private var initialDraggedElement: LazyListItemInfo? = null
    private var overscrollJob: Job? = null
    
    fun onDragStart(index: Int) {
        draggedItem = index
        currentIndexOfDraggedItem = index
        initialDraggedElement = listState.layoutInfo.visibleItemsInfo.find { it.index == index }
    }
    
    fun onDragEnd() {
        draggedItem = null
        draggedDistance = 0f
        currentIndexOfDraggedItem = null
        initialDraggedElement = null
        overscrollJob?.cancel()
    }
    
    fun onDrag(delta: Float, scope: kotlinx.coroutines.CoroutineScope, onMove: (Int, Int) -> Unit) {
        draggedDistance += delta
        
        initialDraggedElement?.let { initial ->
            val startOffset = initial.offset + draggedDistance
            val endOffset = initial.offset + initial.size + draggedDistance
            val middleOffset = startOffset + (endOffset - startOffset) / 2
            
            val targetItem = listState.layoutInfo.visibleItemsInfo.find { item ->
                middleOffset.toInt() in item.offset..(item.offset + item.size) &&
                item.index != currentIndexOfDraggedItem
            }
            
            if (targetItem != null) {
                val currentIndex = currentIndexOfDraggedItem
                if (currentIndex != null && currentIndex != targetItem.index) {
                    onMove(currentIndex, targetItem.index)
                    currentIndexOfDraggedItem = targetItem.index
                    // Reset drag distance relative to new position
                    draggedDistance += (currentIndex - targetItem.index) * initial.size
                }
            }
            
            // Handle overscroll (auto-scroll when dragging near edges)
            handleOverscroll(startOffset, endOffset, scope)
        }
    }
    
    private fun handleOverscroll(startOffset: Float, endOffset: Float, scope: kotlinx.coroutines.CoroutineScope) {
        val overscroll = when {
            draggedDistance > 0 -> {
                (endOffset - listState.layoutInfo.viewportEndOffset).coerceAtLeast(0f)
            }
            draggedDistance < 0 -> {
                (startOffset - listState.layoutInfo.viewportStartOffset).coerceAtMost(0f)
            }
            else -> 0f
        }
        
        if (overscroll != 0f) {
            if (overscrollJob?.isActive != true) {
                overscrollJob = scope.launch {
                    listState.animateScrollBy(overscroll)
                }
            }
        } else {
            overscrollJob?.cancel()
        }
    }
}

@Composable
fun rememberReorderableListState(
    initialFirstVisibleItemIndex: Int = 0
): ReorderableListState {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex
    )
    return remember { ReorderableListState(listState) }
}

/**
 * Draggable action list with reorder support
 */
@Composable
fun DraggableActionList(
    actions: List<BuilderActionItem>,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro> = emptyMap(),
    hasClipboardContent: Boolean,
    isReadOnly: Boolean,
    nestingDepths: List<Int> = emptyList(),
    initialFirstVisibleItemIndex: Int = 0,
    onScrollPositionChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onEditAction: (BuilderActionItem) -> Unit,
    onDeleteAction: (String) -> Unit,
    onTestAction: (BuilderActionItem) -> Unit,
    onInsertAbove: (Int) -> Unit,
    onInsertBelow: (Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onCopy: (BuilderActionItem) -> Unit,
    onPasteAbove: (Int) -> Unit,
    onPasteBelow: (Int) -> Unit
) {
    val reorderState = rememberReorderableListState(
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex
    )
    val scope = rememberCoroutineScope()

    // Save scroll position when leaving this composable
    DisposableEffect(Unit) {
        onDispose {
            onScrollPositionChange?.invoke(reorderState.listState.firstVisibleItemIndex)
        }
    }
    
    // Mutable list for UI reordering
    var items by remember(actions) { mutableStateOf(actions) }
    
    // Sync with external state
    LaunchedEffect(actions) {
        if (reorderState.draggedItem == null) {
            items = actions
        }
    }
    
    LazyColumn(
        state = reorderState.listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
            val isDragging = reorderState.draggedItem == index || reorderState.currentIndexOfDraggedItem == index
            
            val elevation by animateDpAsState(
                targetValue = if (isDragging) 8.dp else 0.dp,
                label = "elevation"
            )
            
            val offsetY = if (reorderState.currentIndexOfDraggedItem == index) {
                reorderState.draggedDistance
            } else {
                0f
            }

            // Loop nesting indentation
            val depth = nestingDepths.getOrElse(index) { 0 }
            val nestingPadding = (depth * 12).dp
            
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = nestingPadding)
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = offsetY
                    }
                    .shadow(elevation, RoundedCornerShape(10.dp))
            ) {
                DraggableActionItem(
                    index = index,
                    item = item,
                    templateMap = templateMap,                    macroMap = macroMap,                    hasClipboardContent = hasClipboardContent && !isReadOnly,
                    isReadOnly = isReadOnly,
                    isDragging = isDragging,
                    onDragStart = {
                        if (!isReadOnly) {
                            reorderState.onDragStart(index)
                        }
                    },
                    onDrag = { delta ->
                        reorderState.onDrag(delta, scope) { from, to ->
                            // Move item in local list
                            items = items.toMutableList().apply {
                                add(to, removeAt(from))
                            }
                        }
                    },
                    onDragEnd = {
                        val fromIndex = reorderState.draggedItem
                        val toIndex = reorderState.currentIndexOfDraggedItem
                        reorderState.onDragEnd()
                        
                        // Notify parent of final position change
                        if (fromIndex != null && toIndex != null && fromIndex != toIndex) {
                            onReorder(fromIndex, toIndex)
                        }
                    },
                    onClick = { onEditAction(item) },
                    onDelete = if (!isReadOnly) { { onDeleteAction(item.id) } } else null,
                    onTest = { onTestAction(item) },
                    onInsertAbove = if (!isReadOnly) { { onInsertAbove(index) } } else null,
                    onInsertBelow = if (!isReadOnly) { { onInsertBelow(index) } } else null,
                    onDuplicate = if (!isReadOnly) { { onDuplicate(item.id) } } else null,
                    onCopy = { onCopy(item) },
                    onPasteAbove = if (!isReadOnly) { { onPasteAbove(index) } } else null,
                    onPasteBelow = if (!isReadOnly) { { onPasteBelow(index) } } else null
                )
            }
        }
    }
}

/**
 * Single draggable action item with drag handle
 */
@Composable
private fun DraggableActionItem(
    index: Int,
    item: BuilderActionItem,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro>,
    hasClipboardContent: Boolean,
    isReadOnly: Boolean,
    isDragging: Boolean,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
    onTest: () -> Unit,
    onInsertAbove: (() -> Unit)?,
    onInsertBelow: (() -> Unit)?,
    onDuplicate: (() -> Unit)?,
    onCopy: () -> Unit,
    onPasteAbove: (() -> Unit)?,
    onPasteBelow: (() -> Unit)?
) {
    val backgroundColor = if (isDragging) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
    } else {
        Color.Transparent
    }
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(10.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The actual action item (drag-to-reorder disabled — too janky in overlay)
        Box(modifier = Modifier.weight(1f)) {
            SwipeableGlassActionItem(
                index = index + 1,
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
                onPasteBelow = onPasteBelow
            )
        }
    }
}
