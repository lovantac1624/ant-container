package com.xepgach.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DragAttemptPolicyTest {

    @Test
    fun adaptiveCandidates_prioritizesLearnedZeroLegacyAndCapsSize() {
        val candidates = DragAttemptPolicy.adaptiveCandidates(
            modelX = 4.2f,
            modelY = 5.2f,
            learnedX = 0.5f,
            learnedY = 1.0f,
            legacyX = -0.5f,
            legacyY = 0.5f,
            maxCandidates = 5
        )

        assertEquals(5, candidates.size)
        assertEquals(DragAttemptPolicy.Offset(0.5f, 1.0f), candidates[0])
        assertEquals(DragAttemptPolicy.Offset(0f, 0f), candidates[1])
    }

    @Test
    fun attemptOrder_coversDistinctPairsUpToMaxAttempts() {
        val order = DragAttemptPolicy.attemptOrder(
            totalSources = 3,
            totalTargets = 2,
            maxTotalAttempts = 4
        )
        assertEquals(4, order.size)
        assertEquals(DragAttemptPolicy.Attempt(0, 0), order.first())
        assertTrue(order.distinct().size == order.size)
    }

    @Test
    fun nextStep_advancesAccordingToAttemptOrderOrFinishes() {
        val firstAdvance = DragAttemptPolicy.nextStep(
            currentSourceIndex = 0,
            currentTargetIndex = 0,
            totalAttemptCount = 1,
            totalSources = 2,
            totalTargets = 2,
            maxTotalAttempts = 4
        )
        assertEquals(1, firstAdvance?.sourceIndex)
        assertEquals(0, firstAdvance?.targetIndex)
        assertEquals(true, firstAdvance?.switchedSource)
        assertEquals(false, firstAdvance?.switchedTarget)

        val nextTarget = DragAttemptPolicy.nextStep(
            currentSourceIndex = 1,
            currentTargetIndex = 0,
            totalAttemptCount = 2,
            totalSources = 2,
            totalTargets = 2,
            maxTotalAttempts = 4
        )
        assertEquals(0, nextTarget?.sourceIndex)
        assertEquals(1, nextTarget?.targetIndex)
        assertEquals(true, nextTarget?.switchedSource)
        assertEquals(true, nextTarget?.switchedTarget)
    }
}
