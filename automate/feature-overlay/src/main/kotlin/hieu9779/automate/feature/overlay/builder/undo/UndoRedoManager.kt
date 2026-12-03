package hieu9779.automate.feature.overlay.builder.undo

import hieu9779.automate.feature.overlay.builder.BuilderUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ============================================================================
// UNDO/REDO MANAGER
// ============================================================================

/**
 * Snapshot-based Undo/Redo manager for the Builder.
 *
 * Since [BuilderUiState] is an immutable data class, we store snapshots
 * of the entire state before each mutation. This is simpler and more
 * reliable than a command-pattern approach because:
 * - No need to define inverse operations for each command
 * - Naturally handles compound operations
 * - Data classes are cheap to copy
 *
 * Usage in delegates:
 * ```kotlin
 * fun addAction(action: MacroAction) {
 *     undoManager.checkpoint(uiState.value)
 *     uiState.update { ... }
 * }
 * ```
 *
 * @param maxStackSize Maximum number of undo snapshots to retain
 */
class UndoRedoManager(
    private val maxStackSize: Int = 50
) {
    private val undoStack = ArrayDeque<BuilderUiState>()
    private val redoStack = ArrayDeque<BuilderUiState>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    /**
     * Capture the current state before a mutation.
     * Call this BEFORE modifying [MutableStateFlow.update].
     */
    fun checkpoint(currentState: BuilderUiState) {
        undoStack.addLast(currentState)
        if (undoStack.size > maxStackSize) {
            undoStack.removeFirst()
        }
        // New mutation invalidates the redo stack
        redoStack.clear()
        updateFlags()
    }

    /**
     * Undo the last operation by restoring the previous state.
     *
     * @param currentState The state to push onto the redo stack
     * @return The previous state to restore, or null if nothing to undo
     */
    fun undo(currentState: BuilderUiState): BuilderUiState? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentState)
        val previousState = undoStack.removeLast()
        updateFlags()
        return previousState
    }

    /**
     * Redo the last undone operation.
     *
     * @param currentState The state to push onto the undo stack
     * @return The re-applied state, or null if nothing to redo
     */
    fun redo(currentState: BuilderUiState): BuilderUiState? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentState)
        val nextState = redoStack.removeLast()
        updateFlags()
        return nextState
    }

    /**
     * Clear all undo/redo history.
     * Call when loading a new macro or resetting the builder.
     */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
        updateFlags()
    }

    /** Current undo stack depth (for debugging/testing) */
    val undoDepth: Int get() = undoStack.size

    /** Current redo stack depth (for debugging/testing) */
    val redoDepth: Int get() = redoStack.size

    private fun updateFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }
}
