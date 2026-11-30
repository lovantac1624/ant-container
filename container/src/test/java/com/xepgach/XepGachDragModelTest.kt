package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XepGachDragModelTest {

    @Test
    fun detectsKnownSpecialShapesAndGeneratesStableKeys() {
        val reverseL3 = listOf(0 to 0, 1 to 0, 0 to 1)
        assertTrue(XepGachDragModel.isReverseLThreeShapeCoords(reverseL3))
        assertFalse(XepGachDragModel.isBottomRightLFourShapeCoords(reverseL3))
        assertTrue(XepGachDragModel.dragShapeKeyCoords(reverseL3).startsWith("shape_v6_woodoku_2x2_"))

        val bottomRightL4 = listOf(0 to 0, 1 to 0, 2 to 0, 2 to 1)
        assertTrue(XepGachDragModel.isBottomRightLFourShapeCoords(bottomRightL4))
        assertTrue(XepGachDragModel.dragShapeKeyCoords(bottomRightL4).startsWith("shape_v9_l4_exact_release_3x2_"))

        val rightTopJ4 = listOf(2 to 0, 0 to 1, 1 to 1, 2 to 1)
        assertTrue(XepGachDragModel.isRightTopJFourShapeCoords(rightTopJ4))
        assertEquals(0f to 1.00f, XepGachDragModel.preferredDragOffsetCoords(rightTopJ4))
    }

    @Test
    fun woodokuHotspotAndReleaseOffsetFollowWidthHeightModel() {
        val square2x2 = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)
        val hotspot = XepGachDragModel.woodokuSizeHotspotCoords(square2x2)
        assertEquals(0.5f, hotspot.first, 0.001f)
        assertEquals(1.5f, hotspot.second, 0.001f)

        val residual = XepGachDragModel.preferredDragOffsetCoords(square2x2)
        assertEquals(1.0f to 1.0f, residual)

        val releaseOffset = XepGachDragModel.releaseCellOffsetForCoords(square2x2, residual)
        assertEquals(2 to 1, releaseOffset)
    }

    @Test
    fun buildSourceCandidatesPrioritizesPreferredCellAndCapsAtThree() {
        val bottomRightL4 = listOf(0 to 0, 1 to 0, 2 to 0, 2 to 1)
        val candidates = XepGachDragModel.buildSourceCandidateCoords(bottomRightL4)
        assertEquals(3, candidates.size)
        assertEquals(2 to 1, candidates.first())
    }
}
