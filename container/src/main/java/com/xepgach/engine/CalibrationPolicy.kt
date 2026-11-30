package com.xepgach.engine

/** Pure Kotlin rules for deciding whether a learned drag calibration is trustworthy. */
object CalibrationPolicy {
    const val MAX_PREVIEW_DELTA = 4
    const val MIN_SUCCESS_COUNT = 3
    const val MIN_CONFIDENCE = 0.68f
    private const val STALE_AFTER_MS = 180L * 24L * 60L * 60L * 1000L

    fun confidence(
        successCount: Int,
        failureCount: Int,
        misplacedCount: Int
    ): Float {
        val success = successCount.coerceAtLeast(0)
        val weightedFailure =
            failureCount.coerceAtLeast(0) + misplacedCount.coerceAtLeast(0) * 2
        return (success + 1f) / (success + weightedFailure + 2f)
    }

    fun shouldUseCalibration(
        successCount: Int,
        failureCount: Int,
        misplacedCount: Int,
        lastUsedAt: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        // Một hoặc hai lần đúng vẫn có thể là ngẫu nhiên hoặc do scanner trùng hợp.
        // Chỉ dùng profile sau ít nhất ba exact-placement độc lập.
        if (successCount < MIN_SUCCESS_COUNT) return false
        // Two confirmed wrong placements are enough to suspend the current
        // calibration, regardless of how old/successful it was before the UI
        // or board geometry changed.
        if (misplacedCount >= 2) return false
        if (failureCount + misplacedCount > successCount + 2) return false

        val stale = lastUsedAt > 0L && nowMs - lastUsedAt > STALE_AFTER_MS
        if (stale && successCount < 3) return false

        return confidence(successCount, failureCount, misplacedCount) >= MIN_CONFIDENCE
    }
}
