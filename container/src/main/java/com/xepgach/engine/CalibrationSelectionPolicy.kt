package com.xepgach.engine

import kotlin.math.ln

/**
 * Chooses between a context-specific calibration and a shape-wide fallback.
 *
 * Context is more relevant, but must not automatically beat a much stronger
 * and newer shape profile. The score intentionally rewards proven exact
 * placements, penalises failures/misplacements, and slowly discounts stale
 * observations.
 */
object CalibrationSelectionPolicy {
    data class Evidence(
        val successCount: Int,
        val failureCount: Int,
        val misplacedCount: Int,
        val lastUsedAt: Long,
        val confidence: Float
    )

    enum class Choice { CONTEXT, SHAPE, NONE }

    private const val CONTEXT_BONUS = 0.18
    private const val MAX_AGE_PENALTY = 0.22
    private const val AGE_PENALTY_WINDOW_MS = 120L * 24L * 60L * 60L * 1000L

    fun score(
        evidence: Evidence,
        contextSpecific: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val success = evidence.successCount.coerceAtLeast(0)
        val failure = evidence.failureCount.coerceAtLeast(0)
        val misplaced = evidence.misplacedCount.coerceAtLeast(0)
        val support = (success - failure - misplaced * 2).coerceAtLeast(0)
        val supportBonus = ln(1.0 + support.toDouble()) * 0.12
        val age = if (evidence.lastUsedAt <= 0L) AGE_PENALTY_WINDOW_MS else {
            (nowMs - evidence.lastUsedAt).coerceAtLeast(0L)
        }
        val agePenalty = (age.toDouble() / AGE_PENALTY_WINDOW_MS)
            .coerceIn(0.0, 1.0) * MAX_AGE_PENALTY
        val mistakePenalty = failure * 0.035 + misplaced * 0.11

        return evidence.confidence.toDouble() +
            supportBonus +
            (if (contextSpecific) CONTEXT_BONUS else 0.0) -
            agePenalty -
            mistakePenalty
    }

    fun choose(
        context: Evidence?,
        shape: Evidence?,
        nowMs: Long = System.currentTimeMillis()
    ): Choice {
        if (context == null && shape == null) return Choice.NONE
        if (context != null && shape == null) return Choice.CONTEXT
        if (context == null && shape != null) return Choice.SHAPE

        val contextScore = score(requireNotNull(context), true, nowMs)
        val shapeScore = score(requireNotNull(shape), false, nowMs)
        return if (contextScore >= shapeScore) Choice.CONTEXT else Choice.SHAPE
    }
}
