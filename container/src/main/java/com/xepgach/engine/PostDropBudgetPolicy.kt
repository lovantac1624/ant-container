package com.xepgach.engine

/** Adaptive verification budget after a drag is released. */
object PostDropBudgetPolicy {
    const val BASE_MAX_FRAMES = 5
    const val PROGRESS_MAX_FRAMES = 9

    /**
     * Keep the short budget when the board never changed (likely rejected drop).
     * Once the game shows any accepted-board progress or source-consumption
     * evidence, allow slower clear animations to settle before declaring failure.
     */
    fun maxFrames(
        unchangedFromBefore: Boolean,
        sourceConsumedThisFrame: Boolean,
        stableFrames: Int
    ): Int {
        return if (!unchangedFromBefore || sourceConsumedThisFrame || stableFrames > 0) {
            PROGRESS_MAX_FRAMES
        } else {
            BASE_MAX_FRAMES
        }
    }
}
