package com.xepgach.engine

import kotlin.math.floor

/** Pure Kotlin planning for drag release candidates and source/target retry order. */
object DragAttemptPolicy {
    data class Offset(val x: Float, val y: Float)

    data class Attempt(val sourceIndex: Int, val targetIndex: Int)

    data class RetryStep(
        val sourceIndex: Int,
        val targetIndex: Int,
        val totalAttemptCount: Int,
        val switchedSource: Boolean,
        val switchedTarget: Boolean
    )

    fun adaptiveCandidates(
        modelX: Float,
        modelY: Float,
        learnedX: Float,
        learnedY: Float,
        legacyX: Float,
        legacyY: Float,
        maxCandidates: Int
    ): List<Offset> {
        val raw = mutableListOf<Offset>()

        fun add(x: Float, y: Float) {
            raw += Offset(
                x = x.coerceIn(-3.0f, 3.0f),
                y = y.coerceIn(-2.0f, 4.0f)
            )
        }

        add(learnedX, learnedY)
        add(0f, 0f)
        add(legacyX, legacyY)

        val ySteps = listOf(0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f, -0.5f, -1f, -1.5f)
        val xSteps = listOf(0f, -0.5f, 0.5f, -1f, 1f, -1.5f, 1.5f, -2f, 2f)
        for (dy in ySteps) {
            for (dx in xSteps) {
                add(learnedX + dx, learnedY + dy)
            }
        }

        val seenReleaseCells = HashSet<String>()
        val result = mutableListOf<Offset>()
        for (candidate in raw) {
            val releaseRow = floor((modelY + candidate.y).toDouble()).toInt()
            val releaseCol = floor((modelX + candidate.x).toDouble()).toInt()
            if (seenReleaseCells.add("${releaseRow}_$releaseCol")) {
                result += candidate
            }
            if (result.size >= maxCandidates) break
        }
        return result
    }

    /**
     * Builds a bounded retry order that covers all nearby targets while still
     * trying an alternative touch point early. For 12 targets, 3 sources and
     * 24 gestures the order is:
     *
     * - source 0 + source 1 on targets 0..5,
     * - source 0 on targets 6..11,
     * - source 2 on targets 0..5.
     *
     * This visits all 12 release cells and does not postpone every alternative
     * source until after 12 failed gestures.
     */
    fun attemptOrder(
        totalSources: Int,
        totalTargets: Int,
        maxTotalAttempts: Int
    ): List<Attempt> {
        if (totalSources <= 0 || totalTargets <= 0 || maxTotalAttempts <= 0) {
            return emptyList()
        }

        val result = mutableListOf<Attempt>()
        fun add(source: Int, target: Int) {
            if (
                source in 0 until totalSources &&
                target in 0 until totalTargets &&
                result.size < maxTotalAttempts &&
                Attempt(source, target) !in result
            ) {
                result += Attempt(source, target)
            }
        }

        val earlyTargets = minOf(6, totalTargets)

        // Try the preferred and first alternative touch points early.
        for (target in 0 until earlyTargets) {
            add(0, target)
            if (totalSources >= 2) add(1, target)
        }

        // Ensure every target is visited with the preferred source.
        for (target in earlyTargets until totalTargets) {
            add(0, target)
        }

        // Spend remaining budget on the third source near the learned target,
        // then complete the second-source pass if capacity remains.
        if (totalSources >= 3) {
            for (target in 0 until totalTargets) add(2, target)
        }
        if (totalSources >= 2) {
            for (target in earlyTargets until totalTargets) add(1, target)
        }
        for (source in 3 until totalSources) {
            for (target in 0 until totalTargets) add(source, target)
        }

        return result
    }

    fun nextStep(
        currentSourceIndex: Int,
        currentTargetIndex: Int,
        totalAttemptCount: Int,
        totalSources: Int,
        totalTargets: Int,
        maxTotalAttempts: Int
    ): RetryStep? {
        val order = attemptOrder(totalSources, totalTargets, maxTotalAttempts)
        // totalAttemptCount is one-based and already includes the current attempt.
        val next = order.getOrNull(totalAttemptCount) ?: return null
        return RetryStep(
            sourceIndex = next.sourceIndex,
            targetIndex = next.targetIndex,
            totalAttemptCount = totalAttemptCount + 1,
            switchedSource = next.sourceIndex != currentSourceIndex,
            switchedTarget = next.targetIndex != currentTargetIndex
        )
    }
}
