package com.xepgach.engine

/** Escalation policy for repeated failures on the same shape/context. */
object AutoRecoveryPolicy {
    const val FAILURES_BEFORE_RECALIBRATION = 5
    const val MAX_FORCED_RECALIBRATIONS = 2
    const val HARD_QUARANTINE_MS = 45_000L
    const val POST_QUARANTINE_ATTEMPTS = 2

    enum class FailureKind(val weight: Int) {
        RELEASE_NOT_ACCEPTED(1),
        VISUAL_ALIGNMENT_FAILED(1),
        AMBIGUOUS_SCAN(1),
        SOURCE_UNCONFIRMED(1),
        UNSTABLE_BOARD(1),
        MISPLACED(2)
    }

    enum class Action {
        BACKOFF,
        FORCE_RECALIBRATION,
        QUARANTINE
    }

    data class ResumeState(
        val attempts: Int,
        val forcedRecalibrations: Int
    )

    fun accumulate(currentAttempts: Int, kind: FailureKind): Int {
        return (currentAttempts.coerceAtLeast(0) + kind.weight).coerceAtMost(1000)
    }

    fun decide(attempts: Int, forcedRecalibrations: Int): Action {
        if (attempts < FAILURES_BEFORE_RECALIBRATION) return Action.BACKOFF
        return if (forcedRecalibrations < MAX_FORCED_RECALIBRATIONS) {
            Action.FORCE_RECALIBRATION
        } else {
            Action.QUARANTINE
        }
    }

    /**
     * A finished quarantine grants a real recovery window instead of allowing
     * only one attempt before immediately entering quarantine again.
     */
    fun resumeAfterQuarantine(
        attempts: Int,
        forcedRecalibrations: Int
    ): ResumeState {
        return ResumeState(
            attempts = minOf(attempts.coerceAtLeast(0), POST_QUARANTINE_ATTEMPTS),
            forcedRecalibrations = (forcedRecalibrations - 1).coerceAtLeast(0)
        )
    }
}
