package com.xepgach.engine

/**
 * Temporal consensus gate for scans that may contain clear/score animation.
 * A fingerprint is accepted only after both enough identical frames and a
 * minimum stable duration. Frame count alone is not safe on slower devices.
 */
object ScanFrameConsensusPolicy {
    const val DEFAULT_CONFIRMATIONS = 2
    const val NEW_BATCH_CONFIRMATIONS = 4
    const val DEFAULT_MIN_STABLE_MS = 320L
    const val NEW_BATCH_MIN_STABLE_MS = 850L

    data class State(
        val fingerprint: String = "",
        val identicalFrames: Int = 0,
        val firstSeenElapsedMs: Long = 0L
    )

    data class Observation(
        val state: State,
        val accepted: Boolean,
        val stableDurationMs: Long
    )

    fun requiredIdenticalFrames(previousPieceCount: Int, currentPieceCount: Int): Int {
        return if (previousPieceCount <= 0 && currentPieceCount in 1..3) {
            NEW_BATCH_CONFIRMATIONS
        } else {
            DEFAULT_CONFIRMATIONS
        }
    }

    fun requiredStableDurationMs(previousPieceCount: Int, currentPieceCount: Int): Long {
        return if (previousPieceCount <= 0 && currentPieceCount in 1..3) {
            NEW_BATCH_MIN_STABLE_MS
        } else {
            DEFAULT_MIN_STABLE_MS
        }
    }

    fun minimumRetryCount(minStableDurationMs: Long, intervalMs: Long): Int {
        if (minStableDurationMs <= 0L) return 0
        val safeInterval = intervalMs.coerceAtLeast(1L)
        return ((minStableDurationMs + safeInterval - 1L) / safeInterval).toInt()
    }

    fun observe(
        state: State,
        fingerprint: String,
        requiredFrames: Int,
        nowElapsedMs: Long,
        minStableDurationMs: Long
    ): Observation {
        val required = requiredFrames.coerceAtLeast(1)
        val minStable = minStableDurationMs.coerceAtLeast(0L)
        val same = fingerprint.isNotEmpty() && fingerprint == state.fingerprint
        val next = if (same) {
            state.copy(identicalFrames = state.identicalFrames + 1)
        } else {
            State(
                fingerprint = fingerprint,
                identicalFrames = 1,
                firstSeenElapsedMs = nowElapsedMs.coerceAtLeast(0L)
            )
        }
        val stableDuration =
            (nowElapsedMs - next.firstSeenElapsedMs).coerceAtLeast(0L)
        return Observation(
            state = next,
            accepted = next.identicalFrames >= required && stableDuration >= minStable,
            stableDurationMs = stableDuration
        )
    }
}
