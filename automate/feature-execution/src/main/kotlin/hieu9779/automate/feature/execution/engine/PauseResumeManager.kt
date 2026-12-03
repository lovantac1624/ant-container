package hieu9779.automate.feature.execution.engine

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Manages pause/resume state machine for macro execution.
 * 
 * Responsibilities:
 * - Track pause request state
 * - Handle pause continuation
 * - Provide suspend function for waiting during pause
 * - Support immediate cancellation during pause state
 */
class PauseResumeManager {
    
    @Volatile
    var isPauseRequested: Boolean = false
        private set
    
    private var pauseContinuation: CancellableContinuation<Unit>? = null
    
    /** Flag indicating cancellation was requested during pause */
    private val cancelledDuringPause = AtomicBoolean(false)
    
    /**
     * Request pause. Execution will pause at the next check point.
     */
    fun requestPause() {
        Timber.d("Pause requested")
        isPauseRequested = true
    }
    
    /**
     * Resume execution from paused state.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun resume() {
        Timber.d("Resume requested")
        isPauseRequested = false
        pauseContinuation?.resume(Unit) {}
        pauseContinuation = null
    }
    
    /**
     * Cancel any pending pause and reset state.
     * If currently paused, will resume the continuation with cancellation.
     */
    fun cancel() {
        Timber.d("Cancel requested - will unblock pause if active")
        cancelledDuringPause.set(true)
        isPauseRequested = false
        
        // Resume continuation with cancellation (will throw CancellationException)
        pauseContinuation?.let { continuation ->
            if (continuation.isActive) {
                continuation.cancel(CancellationException("Execution cancelled during pause"))
            }
        }
        pauseContinuation = null
    }
    
    /**
     * Reset pause state for a new execution.
     */
    fun reset() {
        isPauseRequested = false
        pauseContinuation = null
        cancelledDuringPause.set(false)
    }
    
    /**
     * Check if cancellation was requested during pause.
     */
    fun wasCancelledDuringPause(): Boolean = cancelledDuringPause.get()
    
    /**
     * Suspend execution until resume() is called.
     * Should be called when isPauseRequested is true.
     * 
     * @param onPaused Callback invoked when pause suspension begins
     * @param onResumed Callback invoked when execution resumes
     */
    suspend fun awaitResume(
        onPaused: () -> Unit = {},
        onResumed: () -> Unit = {}
    ) {
        onPaused()
        
        suspendCancellableCoroutine<Unit> { continuation ->
            pauseContinuation = continuation
            continuation.invokeOnCancellation { 
                pauseContinuation = null
            }
        }
        
        onResumed()
    }
}
