package com.xepgach.engine

/** Pure key and wake-up rules for durable Full Auto recovery. */
object RecoveryKeyPolicy {
    fun key(
        shapeKey: String,
        contextKey: String,
        sourceSlotIndex: Int? = null
    ): String {
        val base = contextKey.ifEmpty { shapeKey }.ifEmpty { "unknown-shape" }
        return if (sourceSlotIndex != null && sourceSlotIndex in 0..2) {
            "${base}__slot$sourceSlotIndex"
        } else {
            base
        }
    }

    fun combinedBlockedUntil(contextBlockedUntil: Long, sourceBlockedUntil: Long): Long =
        maxOf(contextBlockedUntil, sourceBlockedUntil)

    fun mergeNextWakeup(currentWakeup: Long, candidateBlockedUntil: Long, nowEpochMs: Long): Long {
        if (candidateBlockedUntil <= nowEpochMs) return currentWakeup
        return if (currentWakeup <= nowEpochMs) {
            candidateBlockedUntil
        } else {
            minOf(currentWakeup, candidateBlockedUntil)
        }
    }

    fun recoveryAwareDelayMs(
        defaultMs: Long,
        nextWakeupEpochMs: Long,
        nowEpochMs: Long,
        maxDelayMs: Long = 60_000L
    ): Long {
        val remaining = nextWakeupEpochMs - nowEpochMs
        if (remaining <= 0L) return defaultMs.coerceAtLeast(0L)
        return maxOf(
            defaultMs.coerceAtLeast(0L),
            (remaining + 80L).coerceAtMost(maxDelayMs.coerceAtLeast(0L))
        )
    }
}
