package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XepGachRewardTapPlannerTest {
    private fun target(index: Int) = XepGachRewardTapPlanner.target(
        frameWidth = 1000,
        frameHeight = 2000,
        minX = -1, minY = -1, maxX = -1, maxY = -1,
        detectedCenterX = Float.NaN,
        detectedCenterY = Float.NaN,
        attempts = index
    )

    @Test fun targetsKeepLegacyFiveTapCycle() {
        assertEquals(500f, target(0).x, 0f)
        assertEquals(500f, target(1).x, 0f)
        assertEquals(400f, target(2).x, 0f)
        assertEquals(600f, target(3).x, 0f)
        assertEquals(780f, target(4).y, 0f)
        assertEquals(target(0), target(5).copy(attemptIndex = 0))
    }

    @Test fun validDetectedBoundsShiftInstructionLine() {
        val detected = XepGachRewardTapPlanner.target(
            1000, 2000, 200, 900, 800, 1400, 530f, 1100f, 0
        )
        assertTrue(detected.y >= 1240f && detected.y <= 1560f)
        assertEquals(530f, detected.centerX, 0f)
        assertEquals(1100f, detected.centerY, 0f)
    }

    @Test fun negativeAttemptsStartAtFirstTarget() {
        assertEquals(target(0), target(-12))
    }
}
