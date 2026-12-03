package hieu9779.automate.feature.overlay.builder.screens.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import hieu9779.automate.feature.overlay.builder.components.DraggableActionList
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Actions Tab — the heart of the builder.
 *
 * Shows: action list with loop nesting indicators, drag-to-reorder,
 * swipe to delete, context menus, quick test panel, and FAB to add.
 */
@Composable
fun ActionsTabContent(
    uiState: BuilderUiState,
    templates: List<Template>,
    macros: List<Macro>,
    clipboard: BuilderActionItem?,
    scrollPosition: Int,
    onScrollPositionChange: (Int) -> Unit,
    onAddActionClick: () -> Unit,
    onEditActionClick: (BuilderActionItem) -> Unit,
    onDeleteActionClick: (String) -> Unit,
    onTestActionClick: (BuilderActionItem) -> Unit,
    onInsertAbove: (Int) -> Unit,
    onInsertBelow: (Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onCopy: (BuilderActionItem) -> Unit,
    onPasteAbove: (Int) -> Unit,
    onPasteBelow: (Int) -> Unit,
    onReorder: (Int, Int) -> Unit,
    isPlayingTest: Boolean,
    onPlayAllClick: () -> Unit,
    onStopTestClick: () -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Cache template/macro maps once at parent level
    val templateMap = remember(templates) { templates.associateBy { it.id } }
    val macroMap = remember(macros) { macros.associateBy { it.id } }

    // Compute loop nesting depths for visual indicators
    val nestingDepths = remember(uiState.actions) {
        computeLoopNesting(uiState.actions)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Read-only banner
        if (uiState.isReadOnly) {
            Surface(
                color = BuilderColors.warningDim,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = uiState.readOnlyReason ?: "Read-only",
                    color = BuilderColors.warning,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Empty state
        if (uiState.actions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No actions yet",
                        color = BuilderColors.textTertiary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tap + to add your first action",
                        color = BuilderColors.textDisabled,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else {
            // Action list (no drag reorder — tap for edit, context menu for actions)
            DraggableActionList(
                actions = uiState.actions,
                templateMap = templateMap,
                macroMap = macroMap,
                hasClipboardContent = clipboard != null,
                isReadOnly = uiState.isReadOnly,
                nestingDepths = nestingDepths,
                initialFirstVisibleItemIndex = scrollPosition,
                onScrollPositionChange = onScrollPositionChange,
                modifier = Modifier.weight(1f),
                onReorder = onReorder,
                onEditAction = onEditActionClick,
                onDeleteAction = onDeleteActionClick,
                onTestAction = onTestActionClick,
                onInsertAbove = onInsertAbove,
                onInsertBelow = onInsertBelow,
                onDuplicate = onDuplicate,
                onCopy = onCopy,
                onPasteAbove = onPasteAbove,
                onPasteBelow = onPasteBelow
            )
        }

        // Bottom bar: Quick Test + Add button in one row
        if (uiState.actions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Quick test strip (takes available space)
                Box(modifier = Modifier.weight(1f)) {
                    QuickTestStrip(
                        isPlaying = isPlayingTest,
                        onPlayAll = onPlayAllClick,
                        onStop = onStopTestClick
                    )
                }

                // Add action button — inline, no overlap
                if (!uiState.isReadOnly) {
                    Spacer(Modifier.width(8.dp))
                    FloatingActionButton(
                        onClick = onAddActionClick,
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        containerColor = BuilderColors.accent,
                        contentColor = BuilderColors.textPrimary
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Add action",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else if (!uiState.isReadOnly) {
            // Empty state: show add button at bottom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                FloatingActionButton(
                    onClick = onAddActionClick,
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    containerColor = BuilderColors.accent,
                    contentColor = BuilderColors.textPrimary
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Add action",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * Compact quick-test strip at the bottom of the actions tab.
 */
@Composable
private fun QuickTestStrip(
    isPlaying: Boolean,
    onPlayAll: () -> Unit,
    onStop: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isPlaying) BuilderColors.successDim else BuilderColors.surface.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isPlaying) "⚡ Testing..." else "⚡ Quick Test",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (isPlaying) BuilderColors.success else BuilderColors.textSecondary,
                modifier = Modifier.weight(1f)
            )

            if (isPlaying) {
                IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.Stop,
                        contentDescription = "Stop",
                        tint = BuilderColors.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(onClick = onPlayAll, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Play all",
                        tint = BuilderColors.success,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Computes nesting depth for each action based on LoopStart/LoopEnd pairs.
 * Returns a list of integers, one per action, representing nesting level (0 = top-level).
 */
internal fun computeLoopNesting(actions: List<BuilderActionItem>): List<Int> {
    val depths = mutableListOf<Int>()
    var currentDepth = 0

    for (item in actions) {
        when (item.action) {
            is MacroAction.LoopEnd -> {
                // LoopEnd decreases depth, but render it at the decremented level
                currentDepth = (currentDepth - 1).coerceAtLeast(0)
                depths.add(currentDepth)
            }
            is MacroAction.LoopStart, is MacroAction.LoopTable -> {
                // Render LoopStart at current level, then increase depth for contents
                depths.add(currentDepth)
                currentDepth++
            }
            else -> {
                depths.add(currentDepth)
            }
        }
    }
    return depths
}
