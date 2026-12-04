package hieu9779.automate.core.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-logic tests for the multi-scale candidate plan: ordering,
 * skip rules (too big for the search area / below the minimum useful
 * size) and dimension de-duplication.
 */
class TemplateScalePlanTest {

    @Test
    fun nativeScaleFirstThenFallbacksInDeclaredOrder() {
        val candidates = TemplateScalePlan.candidates(
            templateWidth = 100, templateHeight = 80,
            searchWidth = 720, searchHeight = 1600
        )
        assertEquals(
            listOf(1.0f, 0.67f, 0.8f, 0.75f, 0.5f, 1.25f, 1.5f, 1.33f, 0.9f, 1.1f),
            candidates.map { it.scale }
        )
        // Candidate dims are the native dims rendered at the scale.
        assertEquals(100, candidates[0].width)
        assertEquals(67, candidates[1].width)
        assertEquals(53, candidates[1].height)
    }

    @Test
    fun oversizedAtNativeScaleIsSkippedButDownscalesRemain() {
        // The field failure: template larger than the frame at 1.0
        // produced no score at all. The plan must drop 1.0 (and every
        // upscale) yet keep the downscales that fit.
        val candidates = TemplateScalePlan.candidates(
            templateWidth = 200, templateHeight = 200,
            searchWidth = 160, searchHeight = 160
        )
        assertEquals(listOf(0.67f, 0.8f, 0.75f, 0.5f), candidates.map { it.scale })
        assertTrue(candidates.all {
            TemplateScalePlan.isUsable(it.width, it.height, 160, 160)
        })
    }

    @Test
    fun scalesBelowMinimumDimensionAreSkipped() {
        val candidates = TemplateScalePlan.candidates(
            templateWidth = 10, templateHeight = 10,
            searchWidth = 500, searchHeight = 500
        )
        // 0.67 -> 6px, 0.75 -> 7px, 0.5 -> 5px: all below the 8px floor.
        assertEquals(
            listOf(1.0f, 0.8f, 1.25f, 1.5f, 1.33f, 0.9f, 1.1f),
            candidates.map { it.scale }
        )
    }

    @Test
    fun duplicateDimensionsAreDeduplicatedKeepingEarlierScale() {
        // 12x12 template: 0.75 and 0.8 both round to 9x9; 1.33 and
        // 1.25 both round to 15x15. The earlier scale wins each time.
        val candidates = TemplateScalePlan.candidates(
            templateWidth = 12, templateHeight = 12,
            searchWidth = 500, searchHeight = 500
        )
        assertEquals(
            listOf(1.0f, 0.67f, 0.8f, 1.25f, 1.5f, 0.9f, 1.1f),
            candidates.map { it.scale }
        )
        val dims = candidates.map { it.width to it.height }
        assertEquals(dims.size, dims.toSet().size)
    }

    @Test
    fun noUsableScaleYieldsEmptyPlan() {
        val candidates = TemplateScalePlan.candidates(
            templateWidth = 2000, templateHeight = 100,
            searchWidth = 100, searchHeight = 100
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun scaledDimRoundsDownAndNeverBelowOne() {
        assertEquals(67, TemplateScalePlan.scaledDim(101, 0.67f))
        assertEquals(5, TemplateScalePlan.scaledDim(10, 0.5f))
        assertEquals(1, TemplateScalePlan.scaledDim(3, 0.1f))
    }
}
