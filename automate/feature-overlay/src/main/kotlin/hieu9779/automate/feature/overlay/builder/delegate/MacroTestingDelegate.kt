package hieu9779.automate.feature.overlay.builder.delegate

import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Delegate for macro testing and execution.
 * Handles: testAction, playAllActions, stopTest.
 */
class MacroTestingDelegate(
    private val uiState: MutableStateFlow<BuilderUiState>,
    private val actionExecutor: ActionExecutor,
    private val macroExecutionEngine: MacroEngine,
    private val toastMessage: MutableSharedFlow<String>,
    private val scope: CoroutineScope
) {
    private var testJob: Job? = null
    
    private val _isPlayingTest = MutableStateFlow(false)
    val isPlayingTest: StateFlow<Boolean> = _isPlayingTest.asStateFlow()
    
    /**
     * Test a single action.
     */
    fun testAction(item: BuilderActionItem) {
        scope.launch {
            uiState.update { it.copy(isTesting = true) }
            try {
                actionExecutor.executeAction(item.action)
            } catch (e: Exception) {
                Timber.e(e, "Test action failed")
                toastMessage.emit("Test error: ${e.message}")
            } finally {
                uiState.update { it.copy(isTesting = false) }
            }
        }
    }
    
    /**
     * Play all actions as a test macro.
     */
    fun playAllActions() {
        if (_isPlayingTest.value) return
        
        val state = uiState.value
        val actions = state.actions.map { it.action }
        if (actions.isEmpty()) return
        
        _isPlayingTest.value = true
        
        // Create a temporary macro
        val tempMacro = Macro(
            id = "temp_test_macro",
            name = "Test Macro",
            actions = actions,
            variables = state.variables,
            loopConfig = state.loopConfig,
            isEnabled = true,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        
        testJob = scope.launch {
            try {
                // Give UI time to minimize/hide before starting execution
                delay(800)
                
                Timber.d("Starting test execution for macro: ${tempMacro.name}")
                val result = macroExecutionEngine.executeMacro(tempMacro)
                Timber.d("Test execution finished with result: $result")
                
                if (!result.success) {
                    val errorMessage = result.errorMessage ?: "Unknown error"
                    toastMessage.emit("Test failed: $errorMessage")
                }
            } catch (e: Exception) {
                Timber.e(e, "Test execution failed")
                toastMessage.emit("Test error: ${e.message}")
            } finally {
                Timber.d("Test execution finally block - resetting state")
                _isPlayingTest.value = false
                testJob = null
            }
        }
    }
    
    /**
     * Stop the currently running test.
     */
    fun stopTest() {
        scope.launch {
            macroExecutionEngine.stop()
            testJob?.cancelAndJoin()
            _isPlayingTest.value = false
            testJob = null
        }
    }
}
