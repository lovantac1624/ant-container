package com.xepgach.engine

/** Pure Kotlin helpers shared by Full Auto learning. */
object AutoLearningPolicy {
    fun cumulativeDelta(
        appliedDelta: Int,
        currentReleaseCell: Int,
        baseReleaseCell: Int
    ): Int {
        return (appliedDelta + currentReleaseCell - baseReleaseCell)
            .coerceIn(
                -CalibrationPolicy.MAX_PREVIEW_DELTA,
                CalibrationPolicy.MAX_PREVIEW_DELTA
            )
    }

    fun sourceOrder(sourceCount: Int, preferredIndex: Int?): List<Int> {
        if (sourceCount <= 0) return emptyList()
        val all = (0 until sourceCount).toList()
        if (preferredIndex == null) return all
        val preferred = preferredIndex.coerceIn(0, sourceCount - 1)
        return listOf(preferred) + all.filter { it != preferred }
    }

    fun retryCooldownMs(
        attempts: Int,
        baseMs: Long,
        maxMs: Long
    ): Long {
        val exponent = (attempts.coerceAtLeast(1) - 1).coerceIn(0, 3)
        val multiplier = 1L shl exponent
        return (baseMs * multiplier).coerceAtMost(maxMs)
    }
}
