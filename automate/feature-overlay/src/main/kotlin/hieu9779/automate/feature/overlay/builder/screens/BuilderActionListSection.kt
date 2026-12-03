package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.R
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.components.SwipeableGlassActionItem
import hieu9779.automate.feature.overlay.builder.components.GlassOutlineButton
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.core.ui.components.feedback.rememberHaptic

// ============================================================================
// BUILDER ACTION LIST SECTION
// Extracted from MainBuilderContent to reduce recomposition scope.
// Contains: BuilderActionList, ActionListItem, BuilderActionButtons
// ============================================================================

/**
 * Action list section with scroll management and empty state.
 * Only recomposes when actions, clipboard, or scroll state changes.
 */
@Composable
internal fun BuilderActionList(
    actions: List<BuilderActionItem>,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro>,
    clipboard: BuilderActionItem?,
    isReadOnly: Boolean,
    scrollPosition: Int,
    onScrollPositionChange: (Int) -> Unit,
    onEditActionClick: (BuilderActionItem) -> Unit,
    onDeleteActionClick: (String) -> Unit,
    onTestActionClick: (BuilderActionItem) -> Unit,
    onInsertAbove: (Int) -> Unit,
    onInsertBelow: (Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onCopy: (BuilderActionItem) -> Unit,
    onPasteAbove: (Int) -> Unit,
    onPasteBelow: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Text(
        text = stringResource(R.string.builder_actions_count, actions.size),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary
    )

    // Restore scroll position from ViewModel
    val scrollState = rememberScrollState(initial = scrollPosition)

    // Scroll to saved position when first composed
    LaunchedEffect(Unit) {
        if (scrollPosition > 0) {
            scrollState.scrollTo(scrollPosition)
        }
    }

    // Save scroll position when leaving this screen (on dispose)
    DisposableEffect(Unit) {
        onDispose {
            onScrollPositionChange(scrollState.value)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                RoundedCornerShape(8.dp)
            )
            .padding(4.dp)
            .verticalScroll(scrollState)
    ) {
        if (actions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.builder_no_actions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // Use key() to help Compose skip recomposition for unchanged items
            // This is critical for overlay performance
            actions.forEachIndexed { index, item ->
                key(item.id) { // Stable key prevents unnecessary recomposition
                    ActionListItem(
                        index = index,
                        item = item,
                        templateMap = templateMap,
                        macroMap = macroMap,
                        hasClipboardContent = clipboard != null,
                        isReadOnly = isReadOnly,
                        onEditActionClick = onEditActionClick,
                        onDeleteActionClick = onDeleteActionClick,
                        onTestActionClick = onTestActionClick,
                        onInsertAbove = onInsertAbove,
                        onInsertBelow = onInsertBelow,
                        onDuplicate = onDuplicate,
                        onCopy = onCopy,
                        onPasteAbove = onPasteAbove,
                        onPasteBelow = onPasteBelow
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}

/**
 * Wrapper component with stable callback references to prevent recomposition.
 * Uses item.id as stable key instead of item object reference.
 */
@Composable
private fun ActionListItem(
    index: Int,
    item: BuilderActionItem,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro>,
    hasClipboardContent: Boolean,
    isReadOnly: Boolean = false,
    onEditActionClick: (BuilderActionItem) -> Unit,
    onDeleteActionClick: (String) -> Unit,
    onTestActionClick: (BuilderActionItem) -> Unit,
    onInsertAbove: (Int) -> Unit,
    onInsertBelow: (Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onCopy: (BuilderActionItem) -> Unit,
    onPasteAbove: (Int) -> Unit,
    onPasteBelow: (Int) -> Unit
) {
    // Use rememberUpdatedState for callbacks that need latest item reference
    val currentItem = rememberUpdatedState(item)
    val currentIndex = rememberUpdatedState(index)

    // Stable lambda references - only use item.id as key (immutable)
    val onDelete = remember { { onDeleteActionClick(currentItem.value.id) } }
    val onTest = remember { { onTestActionClick(currentItem.value) } }
    val onInsertAboveCallback = remember { { onInsertAbove(currentIndex.value) } }
    val onInsertBelowCallback = remember { { onInsertBelow(currentIndex.value) } }
    val onDuplicateCallback = remember { { onDuplicate(currentItem.value.id) } }
    val onCopyCallback = remember { { onCopy(currentItem.value) } }
    val onPasteAboveCallback = remember { { onPasteAbove(currentIndex.value) } }
    val onPasteBelowCallback = remember { { onPasteBelow(currentIndex.value) } }
    val onEditCallback = remember { { onEditActionClick(currentItem.value) } }

    // Use SwipeableGlassActionItem for swipe-to-delete/test
    SwipeableGlassActionItem(
        index = index + 1,
        item = item,
        templateMap = templateMap,
        macroMap = macroMap,
        hasClipboardContent = hasClipboardContent && !isReadOnly,
        isReadOnly = isReadOnly,
        onClick = onEditCallback,
        onDelete = if (!isReadOnly) onDelete else null,
        onTest = onTest,
        onInsertAbove = if (!isReadOnly) onInsertAboveCallback else null,
        onInsertBelow = if (!isReadOnly) onInsertBelowCallback else null,
        onDuplicate = if (!isReadOnly) onDuplicateCallback else null,
        onCopy = onCopyCallback,
        onPasteAbove = if (!isReadOnly) onPasteAboveCallback else null,
        onPasteBelow = if (!isReadOnly) onPasteBelowCallback else null
    )
}

/**
 * Action buttons row: Add Action + Save.
 * Only recomposes when macroName or actions emptiness changes.
 */
@Composable
internal fun BuilderActionButtons(
    macroName: String,
    actionsNotEmpty: Boolean,
    onAddActionClick: () -> Unit,
    onSaveClick: () -> Unit
) {
    val haptic = rememberHaptic()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GlassOutlineButton(
            text = stringResource(R.string.builder_add_action),
            onClick = onAddActionClick,
            icon = Icons.Default.Add,
            modifier = Modifier.weight(1f)
        )

        GradientActionButton(
            text = stringResource(hieu9779.automate.core.ui.R.string.action_save),
            onClick = { haptic.confirm(); onSaveClick() },
            icon = Icons.Default.Check,
            enabled = macroName.isNotBlank() && actionsNotEmpty,
            modifier = Modifier.weight(1f)
        )
    }
}
