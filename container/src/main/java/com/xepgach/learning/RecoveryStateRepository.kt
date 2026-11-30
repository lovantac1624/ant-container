package com.xepgach.learning

import com.xepgach.engine.AutoLearningPolicy
import com.xepgach.engine.AutoRecoveryPolicy

/** Durable recovery state for repeated Full Auto failures on one shape/context. */
data class RecoveryState(
    val attempts: Int = 0,
    val forcedRecalibrations: Int = 0,
    val backoffUntilEpochMs: Long = 0L,
    val quarantineUntilEpochMs: Long = 0L
)

data class RecoveryUpdate(
    val action: AutoRecoveryPolicy.Action,
    val state: RecoveryState,
    val cooldownMs: Long
)

data class RecoveryAvailability(
    val state: RecoveryState,
    val blockedUntilEpochMs: Long,
    val resumedFromQuarantine: Boolean
) {
    val blocked: Boolean get() = blockedUntilEpochMs > 0L
}

class RecoveryStateRepository(
    private val store: PreviewMemoryStore
) {
    private fun prefix(key: String): String = "recovery_${key}_"

    fun load(key: String): RecoveryState {
        if (key.isEmpty()) return RecoveryState()
        val prefix = prefix(key)
        return RecoveryState(
            attempts = store.getInt("${prefix}attempts", 0).coerceAtLeast(0),
            forcedRecalibrations = store.getInt("${prefix}forced", 0).coerceAtLeast(0),
            backoffUntilEpochMs = store.getLong("${prefix}backoff", 0L).coerceAtLeast(0L),
            quarantineUntilEpochMs = store.getLong("${prefix}quarantine", 0L).coerceAtLeast(0L)
        )
    }

    fun save(key: String, state: RecoveryState) {
        if (key.isEmpty()) return
        val prefix = prefix(key)
        store.edit {
            putInt("${prefix}attempts", state.attempts.coerceAtLeast(0))
            putInt("${prefix}forced", state.forcedRecalibrations.coerceAtLeast(0))
            putLong("${prefix}backoff", state.backoffUntilEpochMs.coerceAtLeast(0L))
            putLong("${prefix}quarantine", state.quarantineUntilEpochMs.coerceAtLeast(0L))
        }
    }

    fun clear(key: String) {
        if (key.isEmpty()) return
        val prefix = prefix(key)
        store.edit {
            remove("${prefix}attempts")
            remove("${prefix}forced")
            remove("${prefix}backoff")
            remove("${prefix}quarantine")
        }
    }

    /**
     * Records a failure and persists the complete transition atomically from
     * the caller's point of view. The Android service only performs side effects
     * for FORCE_RECALIBRATION; retry arithmetic remains unit-testable here.
     */
    fun recordFailure(
        key: String,
        kind: AutoRecoveryPolicy.FailureKind,
        nowEpochMs: Long,
        retryBaseMs: Long,
        retryMaxMs: Long
    ): RecoveryUpdate {
        if (key.isEmpty()) {
            return RecoveryUpdate(
                action = AutoRecoveryPolicy.Action.BACKOFF,
                state = RecoveryState(),
                cooldownMs = retryBaseMs.coerceAtLeast(0L)
            )
        }

        val currentAvailability = availability(key, nowEpochMs)
        if (currentAvailability.blockedUntilEpochMs > nowEpochMs) {
            val activeState = currentAvailability.state
            val quarantined = activeState.quarantineUntilEpochMs > nowEpochMs
            return RecoveryUpdate(
                action = if (quarantined) {
                    AutoRecoveryPolicy.Action.QUARANTINE
                } else {
                    AutoRecoveryPolicy.Action.BACKOFF
                },
                state = activeState,
                cooldownMs = currentAvailability.blockedUntilEpochMs - nowEpochMs
            )
        }

        val active = currentAvailability.state
        var attempts = AutoRecoveryPolicy.accumulate(active.attempts, kind)
        var forced = active.forcedRecalibrations
        val cooldown = AutoLearningPolicy.retryCooldownMs(
            attempts = attempts,
            baseMs = retryBaseMs,
            maxMs = retryMaxMs
        )
        var next = active.copy(
            attempts = attempts,
            backoffUntilEpochMs = maxOf(active.backoffUntilEpochMs, nowEpochMs + cooldown),
            quarantineUntilEpochMs = 0L
        )

        val action = AutoRecoveryPolicy.decide(attempts, forced)
        when (action) {
            AutoRecoveryPolicy.Action.BACKOFF -> Unit

            AutoRecoveryPolicy.Action.FORCE_RECALIBRATION -> {
                forced += 1
                attempts = 0
                next = next.copy(
                    attempts = attempts,
                    forcedRecalibrations = forced,
                    backoffUntilEpochMs = nowEpochMs + cooldown,
                    quarantineUntilEpochMs = 0L
                )
            }

            AutoRecoveryPolicy.Action.QUARANTINE -> {
                // Keep the evidence until quarantine expires. availability()
                // then decays it to a safe retry window instead of allowing only
                // one attempt per minute forever.
                next = next.copy(
                    attempts = attempts,
                    forcedRecalibrations = forced,
                    backoffUntilEpochMs = 0L,
                    quarantineUntilEpochMs = nowEpochMs + AutoRecoveryPolicy.HARD_QUARANTINE_MS
                )
            }
        }

        save(key, next)
        return RecoveryUpdate(action = action, state = next, cooldownMs = cooldown)
    }

    /**
     * Clears expired timers. When quarantine expires, failure evidence decays
     * enough to grant a complete backoff/recalibration cycle before another
     * quarantine can happen.
     */
    fun availability(key: String, nowEpochMs: Long): RecoveryAvailability {
        val original = load(key)
        var resumed = false
        var attempts = original.attempts
        var forced = original.forcedRecalibrations
        var backoff = original.backoffUntilEpochMs.takeIf { it > nowEpochMs } ?: 0L
        var quarantine = original.quarantineUntilEpochMs

        if (quarantine in 1..nowEpochMs) {
            val resumedState = AutoRecoveryPolicy.resumeAfterQuarantine(attempts, forced)
            attempts = resumedState.attempts
            forced = resumedState.forcedRecalibrations
            quarantine = 0L
            backoff = 0L
            resumed = true
        } else if (quarantine <= nowEpochMs) {
            quarantine = 0L
        }

        val cleaned = RecoveryState(
            attempts = attempts,
            forcedRecalibrations = forced,
            backoffUntilEpochMs = backoff,
            quarantineUntilEpochMs = quarantine
        )
        if (cleaned != original) save(key, cleaned)
        return RecoveryAvailability(
            state = cleaned,
            blockedUntilEpochMs = maxOf(backoff, quarantine),
            resumedFromQuarantine = resumed
        )
    }

    /** Backward-compatible helper used by older tests and callers. */
    fun clearExpiredTimers(key: String, nowEpochMs: Long): RecoveryState {
        return availability(key, nowEpochMs).state
    }
}
