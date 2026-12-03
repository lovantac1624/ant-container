package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.BuilderUiState

/**
 * Main Builder Content - Thin orchestrator composable.
 *
 * Delegates to focused sub-composables for reduced recomposition scope:
 * - [ReadOnlyBanner] / [BuilderHeaderRow] / [BuilderConfigRow] → BuilderHeaderSection.kt
 * - [BuilderActionList] / [BuilderActionButtons] → BuilderActionListSection.kt
 */
@Composable
fun MainBuilderContent(
    uiState: BuilderUiState,
    templates: List<Template>,
    macros: List<Macro>,
    groups: List<MacroGroup>,
    clipboard: BuilderActionItem?,
    scrollPosition: Int,
    onScrollPositionChange: (Int) -> Unit,
    onNameChange: (String) -> Unit,
    onGroupChange: (String?) -> Unit,
    onLoopConfigChange: (LoopConfiguration) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onAddActionClick: () -> Unit,
    onEditActionClick: (BuilderActionItem) -> Unit,
    onDeleteActionClick: (String) -> Unit,
    onTestActionClick: (BuilderActionItem) -> Unit,
    onSaveClick: () -> Unit,
    onCloseClick: () -> Unit,
    onVariablesClick: () -> Unit,
    onInsertAbove: (Int) -> Unit,
    onInsertBelow: (Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onCopy: (BuilderActionItem) -> Unit,
    onPasteAbove: (Int) -> Unit,
    onPasteBelow: (Int) -> Unit,
    onReorder: (Int, Int) -> Unit = { _, _ -> },
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    isPlayingTest: Boolean = false,
    onPlayAllClick: () -> Unit = {},
    onStopTestClick: () -> Unit = {}
) {
    // Cache template/macro maps once at parent level - O(1) lookup for all children
    val templateMap: Map<String, Template> = remember(templates) {
        templates.associateBy { it.id }
    }
    val macroMap: Map<String, Macro> = remember(macros) {
        macros.associateBy { it.id }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Read-only banner for imported groups
        if (uiState.isReadOnly) {
            ReadOnlyBanner(uiState.readOnlyReason)
        }

        // Row 1: Macro Name + Group (compact)
        BuilderHeaderRow(
            macroName = uiState.macroName,
            groupId = uiState.groupId,
            groups = groups,
            isReadOnly = uiState.isReadOnly,
            onNameChange = onNameChange,
            onGroupChange = onGroupChange,
            onFocusChange = onFocusChange
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: Loop Config + Variables + Undo/Redo
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BuilderConfigRow(
                loopConfig = uiState.loopConfig,
                onLoopConfigChange = onLoopConfigChange,
                onFocusChange = onFocusChange,
                onVariablesClick = onVariablesClick
            )

            // Undo/Redo compact buttons
            if (!uiState.isReadOnly) {
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo",
                        modifier = Modifier.size(18.dp),
                        tint = if (canUndo) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Redo",
                        modifier = Modifier.size(18.dp),
                        tint = if (canRedo) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Actions List
        BuilderActionList(
            actions = uiState.actions,
            templateMap = templateMap,
            macroMap = macroMap,
            clipboard = clipboard,
            isReadOnly = uiState.isReadOnly,
            scrollPosition = scrollPosition,
            onScrollPositionChange = onScrollPositionChange,
            onEditActionClick = onEditActionClick,
            onDeleteActionClick = onDeleteActionClick,
            onTestActionClick = onTestActionClick,
            onInsertAbove = onInsertAbove,
            onInsertBelow = onInsertBelow,
            onDuplicate = onDuplicate,
            onCopy = onCopy,
            onPasteAbove = onPasteAbove,
            onPasteBelow = onPasteBelow,
            modifier = Modifier.weight(1f)
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Quick Test Panel
        if (uiState.actions.isNotEmpty()) {
            QuickTestPanel(
                isPlaying = isPlayingTest,
                onPlayAll = onPlayAllClick,
                onStop = onStopTestClick
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        // Action Buttons - Hidden for read-only imported groups
        if (!uiState.isReadOnly) {
            BuilderActionButtons(
                macroName = uiState.macroName,
                actionsNotEmpty = uiState.actions.isNotEmpty(),
                onAddActionClick = onAddActionClick,
                onSaveClick = onSaveClick
            )
        }
    }
}

/**
 * Quick Test Panel — compact row with Play All / Stop controls.
 * Provides one-tap access to run all actions for testing.
 */
@Composable
private fun QuickTestPanel(
    isPlaying: Boolean,
    onPlayAll: () -> Unit,
    onStop: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isPlaying) Color(0xFF10B981).copy(alpha = 0.15f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isPlaying) "⚡ Testing..." else "⚡ Quick Test",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (isPlaying) Color(0xFF10B981)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )

            if (isPlaying) {
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Stop,
                        contentDescription = "Stop test",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onPlayAll,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Play all actions",
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
