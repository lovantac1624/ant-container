package com.xepgach

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Explicit session lifecycle phases replacing scattered boolean flags.
 */
internal sealed interface XepGachSessionPhase {
    data object Idle : XepGachSessionPhase
    data object Calibrating : XepGachSessionPhase
    data object Scanning : XepGachSessionPhase
    data class Dragging(val slotIndex: Int) : XepGachSessionPhase
    data class DismissingPopup(val label: String) : XepGachSessionPhase
    data object Stopped : XepGachSessionPhase
    data object Destroyed : XepGachSessionPhase
}

/**
 * Structured coroutine scheduler owning cancel-on-replace auto-loop and capture-timeout jobs.
 * Cancelling [close] terminates all pending timers cleanly without Handler leaks.
 */
internal class XepGachCoroutineScheduler(
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _phase = MutableStateFlow<XepGachSessionPhase>(XepGachSessionPhase.Idle)
    val phase: StateFlow<XepGachSessionPhase> = _phase.asStateFlow()

    private var autoLoopJob: Job? = null
    private var captureTimeoutJob: Job? = null
    private var nextCaptureJob: Job? = null

    fun transitionTo(next: XepGachSessionPhase) {
        _phase.value = next
    }

    fun scheduleAutoLoop(
        delayMs: Long,
        shouldContinue: () -> Boolean,
        isBusy: () -> Boolean,
        busyRetryDelayMs: Long = 250L,
        onReady: () -> Unit
    ) {
        autoLoopJob?.cancel()
        autoLoopJob = scope.launch {
            if (delayMs > 0L) {
                delay(delayMs)
            }
            while (shouldContinue()) {
                if (!isBusy()) {
                    onReady()
                    return@launch
                }
                delay(busyRetryDelayMs)
            }
        }
    }

    fun cancelAutoLoop() {
        autoLoopJob?.cancel()
        autoLoopJob = null
    }

    fun scheduleCaptureDispatch(
        dispatchDelayMs: Long,
        timeoutMs: Long,
        onDispatch: () -> Boolean,
        onTimeout: () -> Unit
    ) {
        cancelCaptureTimers()
        nextCaptureJob = scope.launch {
            if (dispatchDelayMs > 0L) {
                delay(dispatchDelayMs)
            }
            if (!onDispatch()) {
                return@launch
            }
            captureTimeoutJob = scope.launch {
                delay(timeoutMs)
                onTimeout()
            }
        }
    }

    fun cancelCaptureTimeout() {
        captureTimeoutJob?.cancel()
        captureTimeoutJob = null
    }

    fun cancelCaptureTimers() {
        nextCaptureJob?.cancel()
        nextCaptureJob = null
        captureTimeoutJob?.cancel()
        captureTimeoutJob = null
    }

    fun cancelAllPending() {
        cancelAutoLoop()
        cancelCaptureTimers()
    }

    fun close() {
        cancelAllPending()
        _phase.value = XepGachSessionPhase.Destroyed
        scope.cancel()
    }
}
