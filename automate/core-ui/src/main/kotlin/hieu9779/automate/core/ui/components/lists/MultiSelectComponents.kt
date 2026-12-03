package hieu9779.automate.core.ui.components.lists

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import kotlinx.coroutines.launch

// ============================================================================
// MULTI-SELECT STATE
// ============================================================================

/**
 * State holder for multi-select functionality.
 */
class MultiSelectState<T> {
    var isSelectionMode by mutableStateOf(false)
        private set
    
    private val _selectedItems = mutableStateListOf<T>()
    val selectedItems: List<T> get() = _selectedItems.toList()
    
    val selectedCount: Int
        get() = _selectedItems.size
    
    val hasSelection: Boolean
        get() = _selectedItems.isNotEmpty()
    
    fun enterSelectionMode() {
        isSelectionMode = true
    }
    
    fun exitSelectionMode() {
        isSelectionMode = false
        _selectedItems.clear()
    }
    
    fun toggleSelection(item: T) {
        if (_selectedItems.contains(item)) {
            _selectedItems.remove(item)
        } else {
            _selectedItems.add(item)
        }
        
        // Exit selection mode if no items selected
        if (_selectedItems.isEmpty()) {
            isSelectionMode = false
        }
    }
    
    fun selectAll(items: List<T>) {
        _selectedItems.clear()
        _selectedItems.addAll(items)
    }
    
    fun clearSelection() {
        _selectedItems.clear()
    }
    
    fun isSelected(item: T): Boolean = _selectedItems.contains(item)
}

@Composable
fun <T> rememberMultiSelectState(): MultiSelectState<T> {
    return remember { MultiSelectState() }
}

// ============================================================================
// SELECTABLE ITEM WRAPPER
// ============================================================================

/**
 * Wrapper that makes any item selectable with checkbox overlay.
 */
@Composable
fun <T> SelectableItem(
    item: T,
    multiSelectState: MultiSelectState<T>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isSelected = multiSelectState.isSelected(item)
    val haptic = LocalHapticFeedback.current
    
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "selectScale"
    )
    
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        label = "borderColor"
    )
    
    Box(
        modifier = modifier
            .scale(scale)
            .clip(AppShapes.GlassCard)
            .border(
                width = 2.dp,
                color = borderColor,
                shape = AppShapes.GlassCard
            )
            .clickable(
                onClick = {
                    if (multiSelectState.isSelectionMode) {
                        multiSelectState.toggleSelection(item)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else {
                        onClick()
                    }
                }
            )
    ) {
        content()
        
        // Selection checkbox overlay
        AnimatedVisibility(
            visible = multiSelectState.isSelectionMode,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(Dimens.Spacing.sm),
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            SelectionCheckbox(
                isSelected = isSelected,
                onClick = {
                    multiSelectState.toggleSelection(item)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            )
        }
    }
}

@Composable
private fun SelectionCheckbox(
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
        },
        label = "checkboxBg"
    )
    
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = isSelected,
            enter = scaleIn(),
            exit = scaleOut()
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        
        AnimatedVisibility(
            visible = !isSelected,
            enter = scaleIn(),
            exit = scaleOut()
        ) {
            Icon(
                imageVector = Icons.Outlined.Circle,
                contentDescription = "Not selected",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ============================================================================
// BATCH OPERATIONS BAR
// ============================================================================

data class BatchAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val destructive: Boolean = false
)

/**
 * Bottom bar showing batch operations when items are selected.
 */
@Composable
fun <T> BatchOperationsBar(
    multiSelectState: MultiSelectState<T>,
    actions: List<BatchAction>,
    onSelectAll: () -> Unit,
    totalItemCount: Int,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    AnimatedVisibility(
        visible = multiSelectState.isSelectionMode,
        modifier = modifier,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
    ) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing.md)
            ) {
                // Selection info row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { multiSelectState.exitSelectionMode() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel selection"
                            )
                        }
                        
                        Text(
                            text = "${multiSelectState.selectedCount} selected",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    
                    // Select all button
                    IconButton(
                        onClick = onSelectAll,
                        enabled = multiSelectState.selectedCount < totalItemCount
                    ) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = "Select all"
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
                
                // Action buttons row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    actions.forEach { action ->
                        BatchActionButton(
                            action = action,
                            enabled = multiSelectState.hasSelection
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchActionButton(
    action: BatchAction,
    enabled: Boolean
) {
    val color = if (action.destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = action.onClick)
            .padding(Dimens.Spacing.sm)
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = action.label,
            tint = if (enabled) color else color.copy(alpha = 0.38f),
            modifier = Modifier.size(24.dp)
        )
        
        Spacer(modifier = Modifier.height(4.dp))
        
        Text(
            text = action.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            }
        )
    }
}

// ============================================================================
// MULTI-SELECT FAB
// ============================================================================

/**
 * FAB that enters multi-select mode on long press.
 */
@Composable
fun <T> MultiSelectFab(
    multiSelectState: MultiSelectState<T>,
    normalIcon: ImageVector,
    normalOnClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Action"
) {
    val haptic = LocalHapticFeedback.current
    
    AnimatedVisibility(
        visible = !multiSelectState.isSelectionMode,
        modifier = modifier,
        enter = scaleIn() + fadeIn(),
        exit = scaleOut() + fadeOut()
    ) {
        FloatingActionButton(
            onClick = normalOnClick,
            containerColor = MaterialTheme.colorScheme.primary
        ) {
            Icon(
                imageVector = normalIcon,
                contentDescription = contentDescription
            )
        }
    }
}

// ============================================================================
// DELETE CONFIRMATION
// ============================================================================

/**
 * Confirmation dialog for batch delete operations.
 */
@Composable
fun BatchDeleteConfirmation(
    visible: Boolean,
    itemCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    itemTypeName: String = "items"
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            GlassSurface(
                modifier = Modifier
                    .padding(Dimens.Spacing.xl)
                    .clickable(enabled = false, onClick = {}),
                shape = AppShapes.GlassCard
            ) {
                Column(
                    modifier = Modifier.padding(Dimens.Spacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp)
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.md))
                    
                    Text(
                        text = "Delete $itemCount $itemTypeName?",
                        style = MaterialTheme.typography.titleLarge
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
                    
                    Text(
                        text = "This action cannot be undone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.lg))
                    
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.md)
                    ) {
                        Surface(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "Cancel",
                                modifier = Modifier.padding(
                                    horizontal = Dimens.Spacing.lg,
                                    vertical = Dimens.Spacing.sm
                                )
                            )
                        }
                        
                        Surface(
                            onClick = onConfirm,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.error
                        ) {
                            Text(
                                text = "Delete",
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(
                                    horizontal = Dimens.Spacing.lg,
                                    vertical = Dimens.Spacing.sm
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
