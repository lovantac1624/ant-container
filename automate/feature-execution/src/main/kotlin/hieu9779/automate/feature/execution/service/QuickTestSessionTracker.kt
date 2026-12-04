package hieu9779.automate.feature.execution.service

import hieu9779.automate.core.domain.model.ExecutionState

/**
 * Pure end-of-run detection for a Quick Test session in
 * [ExecutionOverlayService]. Android-free so the state machine is
 * JVM-unit-testable; the service feeds it the engine's
 * [ExecutionState] emissions while a quick-test session is live.
 *
 * A quick-test session ends when the run it started reaches a terminal
 * state AFTER having actually executed:
 * - [ExecutionState.Completed] → [EndReason.FINISHED]
 * - [ExecutionState.Failed] → [EndReason.FAILED]
 * - [ExecutionState.Idle] after executing → [EndReason.STOPPED] (the
 *   engine's stop() lands on Idle; this is the control's Stop button)
 *
 * Terminal states seen WITHOUT a preceding executing state are
 * ignored: the engine's StateFlow replays its last value to a new
 * collector, and a Completed/Failed left over from an earlier,
 * unrelated run must not end a fresh session before it starts. Each
 * end is reported exactly once; [reset] re-arms the tracker for the
 * next session.
 */
class QuickTestSessionTracker {

    /** Why a quick-test run ended, as printed in diagnostics lines. */
    enum class EndReason(val wire: String) {
        FINISHED("finished"),
        FAILED("failed"),
        STOPPED("stopped"),

        /**
         * The session's service was destroyed before any run ended
         * (the control's Kill button, or an external stop): reported
         * by the service's teardown path, never returned by [onState].
         */
        KILLED("killed")
    }

    private var sawExecuting = false

    /**
     * Feeds one engine state; returns the session's [EndReason] at the
     * moment the run ends, or null while the session should continue.
     */
    fun onState(state: ExecutionState): EndReason? {
        return when (state) {
            is ExecutionState.Running,
            is ExecutionState.Paused,
            is ExecutionState.LoopDelaying -> {
                sawExecuting = true
                null
            }
            is ExecutionState.Completed -> endIfExecuting(EndReason.FINISHED)
            is ExecutionState.Failed -> endIfExecuting(EndReason.FAILED)
            ExecutionState.Idle -> endIfExecuting(EndReason.STOPPED)
        }
    }

    private fun endIfExecuting(reason: EndReason): EndReason? {
        if (!sawExecuting) return null
        sawExecuting = false
        return reason
    }

    /** Re-arms the tracker (a new quick-test session is starting). */
    fun reset() {
        sawExecuting = false
    }
}
