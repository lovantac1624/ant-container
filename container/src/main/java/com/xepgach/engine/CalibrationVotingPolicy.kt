package com.xepgach.engine

import kotlin.math.ceil

/**
 * Weighted challenger policy for learned row/col/source calibrations.
 *
 * A new profile needs two exact observations. Replacing an established profile
 * requires progressively more votes as the stable profile accumulates evidence,
 * capped so a genuinely changed UI can still recover. Challenger observations
 * also expire, preventing two unrelated observations months apart from being
 * counted as a single confirmation sequence.
 */
object CalibrationVotingPolicy {
    const val NEW_PROFILE_CONFIRMATIONS = 3
    const val MIN_REPLACEMENT_CONFIRMATIONS = 3
    const val MAX_REPLACEMENT_CONFIRMATIONS = 9
    const val CANDIDATE_TTL_MS = 24L * 60L * 60L * 1000L

    data class Value(
        val rowDelta: Int,
        val colDelta: Int,
        val sourceIndex: Int
    )

    data class Candidate(
        val value: Value,
        val confirmations: Int,
        val lastObservedAt: Long
    )

    enum class Action {
        CONFIRM_STABLE,
        STORE_CANDIDATE,
        PROMOTE_CANDIDATE
    }

    data class Decision(
        val action: Action,
        val candidate: Candidate?,
        val promotedValue: Value? = null,
        val promotedConfirmations: Int = 0,
        val requiredConfirmations: Int = 0
    )

    fun stableSupport(
        successCount: Int,
        failureCount: Int,
        misplacedCount: Int
    ): Int {
        return (
            successCount.coerceAtLeast(0) -
                failureCount.coerceAtLeast(0) -
                misplacedCount.coerceAtLeast(0) * 2
            ).coerceAtLeast(0)
    }

    /**
     * A challenger needs a true evidence-weighted majority against the stable
     * profile, but the threshold is capped to keep recovery possible after a UI
     * or device geometry change.
     */
    fun requiredReplacementConfirmations(stableSupport: Int): Int {
        val weightedMajority = ceil((stableSupport.coerceAtLeast(0) + 1) / 2.0).toInt()
        return weightedMajority.coerceIn(
            MIN_REPLACEMENT_CONFIRMATIONS,
            MAX_REPLACEMENT_CONFIRMATIONS
        )
    }

    fun isCandidateFresh(candidate: Candidate?, nowMs: Long): Boolean {
        if (candidate == null || candidate.lastObservedAt <= 0L) return false
        val age = nowMs - candidate.lastObservedAt
        return age in 0..CANDIDATE_TTL_MS
    }

    fun decide(
        stable: Value?,
        stableSupport: Int,
        candidate: Candidate?,
        observed: Value,
        nowMs: Long = System.currentTimeMillis()
    ): Decision {
        if (stable == observed) {
            return Decision(
                action = Action.CONFIRM_STABLE,
                candidate = null,
                requiredConfirmations = 0
            )
        }

        val freshCandidate = candidate?.takeIf { isCandidateFresh(it, nowMs) }
        val nextCandidate = if (freshCandidate?.value == observed) {
            freshCandidate.copy(
                confirmations = freshCandidate.confirmations + 1,
                lastObservedAt = nowMs
            )
        } else {
            Candidate(observed, confirmations = 1, lastObservedAt = nowMs)
        }

        val required = if (stable == null) {
            NEW_PROFILE_CONFIRMATIONS
        } else {
            requiredReplacementConfirmations(stableSupport)
        }

        return if (nextCandidate.confirmations >= required) {
            Decision(
                action = Action.PROMOTE_CANDIDATE,
                candidate = null,
                promotedValue = nextCandidate.value,
                promotedConfirmations = nextCandidate.confirmations,
                requiredConfirmations = required
            )
        } else {
            Decision(
                action = Action.STORE_CANDIDATE,
                candidate = nextCandidate,
                requiredConfirmations = required
            )
        }
    }
}
