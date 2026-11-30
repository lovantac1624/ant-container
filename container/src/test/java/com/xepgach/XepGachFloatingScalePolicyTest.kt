package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XepGachFloatingScalePolicyTest {

    @Test
    fun fullscreenUsesNativeScale() {
        val scale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = 1080,
            containerHeightPx = 2256,
            density = 3.0f,
            unscaledWidthPx = 630,
            unscaledHeightPx = 120
        )
        assertEquals(1.0f, scale, 0.001f)
    }

    @Test
    fun resizedWindowScalesProportionallyAndFitsInsideContainer() {
        // Default windowed (~276dp wide)
        val mediumScale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = 828,
            containerHeightPx = 1840,
            density = 3.0f,
            unscaledWidthPx = 630,
            unscaledHeightPx = 120
        )
        assertEquals(276f / 360f, mediumScale, 0.005f)
        assertTrue(XepGachFloatingScalePolicy.scaledDimension(630, mediumScale) < 828)

        // Minimum resized window (~176dp wide)
        val smallScale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = 528,
            containerHeightPx = 1173,
            density = 3.0f,
            unscaledWidthPx = 630,
            unscaledHeightPx = 120
        )
        assertEquals(176f / 360f, smallScale, 0.005f)
        val scaledW = XepGachFloatingScalePolicy.scaledDimension(630, smallScale)
        assertTrue("Scaled widget ($scaledW) must fit well inside 528px window", scaledW <= 340)
    }

    @Test
    fun ultraNarrowContainerStillFitsWithinMaxWidthFraction() {
        val scale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = 300,
            containerHeightPx = 667,
            density = 3.0f,
            unscaledWidthPx = 630,
            unscaledHeightPx = 120
        )
        val scaledW = XepGachFloatingScalePolicy.scaledDimension(630, scale)
        assertTrue("Widget ($scaledW) should never exceed narrow container width (300)", scaledW <= 280)
    }

    @Test
    fun normalizedAnchorPreservesRelativePositionAcrossResizeCyclesWithoutDrift() {
        val origContainerW = 828
        val origViewW = 483
        val dragX = 276 // ~80% to the right
        val rx = XepGachFloatingScalePolicy.anchorFromPosition(dragX, origContainerW, origViewW)

        // Shrink to minimum window
        val smallX = XepGachFloatingScalePolicy.positionFromAnchor(rx, 528, 309)
        assertTrue(smallX in 0..(528 - 309))

        // Expand to fullscreen
        val fullX = XepGachFloatingScalePolicy.positionFromAnchor(rx, 1080, 630)
        assertTrue(fullX in 0..(1080 - 630))

        // Return to original window size -> exact same position (zero drift)
        val restoredX = XepGachFloatingScalePolicy.positionFromAnchor(rx, origContainerW, origViewW)
        assertEquals(dragX, restoredX)
    }

    @Test
    fun clampPositionKeepsExpandedPanelInsideBounds() {
        val clampedY = XepGachFloatingScalePolicy.clampPosition(
            posPx = 1100,
            containerSizePx = 1173,
            viewVisualSizePx = 350
        )
        assertEquals(1173 - 350, clampedY)
    }
}
