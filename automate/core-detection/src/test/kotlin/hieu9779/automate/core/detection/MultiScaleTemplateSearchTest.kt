package hieu9779.automate.core.detection

import hieu9779.automate.core.detection.model.GrayImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Synthetic-image tests for the multi-scale search, running on
 * NativeVision's pure-Kotlin fallback matcher (no native library on
 * the JVM). Patterns are seeded random noise: an exact (or exactly
 * resized) copy scores ~1.0 at the right scale/position and stays
 * far below threshold everywhere else.
 */
class MultiScaleTemplateSearchTest {

    private fun randomImage(width: Int, height: Int, seed: Int): GrayImage {
        val rnd = Random(seed)
        val data = ByteArray(width * height) { rnd.nextInt(256).toByte() }
        return GrayImage(width, height, data)
    }

    private fun paste(dst: GrayImage, src: GrayImage, atX: Int, atY: Int) {
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                dst.data[(atY + y) * dst.width + (atX + x)] = src.data[y * src.width + x]
            }
        }
    }

    @Test
    fun nativeScaleHitReturnsScaleOneAndExactPosition() {
        val source = randomImage(128, 96, seed = 1)
        val template = randomImage(40, 30, seed = 2)
        paste(source, template, atX = 50, atY = 40)

        val outcome = MultiScaleTemplateSearch.searchBest(
            src = source, roiX = 0, roiY = 0, roiW = 128, roiH = 96,
            template = template, threshold = 0.8f
        )

        assertTrue(outcome.scored)
        assertEquals(1.0f, outcome.scale)
        assertTrue("conf=${outcome.best!!.confidence}", outcome.best!!.confidence >= 0.99f)
        assertEquals(50, outcome.best!!.x)
        assertEquals(40, outcome.best!!.y)
        assertEquals(40, outcome.template!!.width)
        assertEquals(30, outcome.template!!.height)
    }

    @Test
    fun downscaledCopyIsFoundAtHalfScale() {
        val source = randomImage(128, 96, seed = 3)
        val template = randomImage(56, 40, seed = 4)
        // The element appears at half the template's native size —
        // the migrated-macro situation. The embedded copy is produced
        // by the same resize the search applies, so it must score ~1.
        val embedded = NativeVision.resizeGrayscale(template, 28, 20)
        paste(source, embedded, atX = 30, atY = 25)

        val outcome = MultiScaleTemplateSearch.searchBest(
            src = source, roiX = 0, roiY = 0, roiW = 128, roiH = 96,
            template = template, threshold = 0.8f
        )

        assertTrue(outcome.scored)
        assertEquals(0.5f, outcome.scale)
        assertTrue("conf=${outcome.best!!.confidence}", outcome.best!!.confidence >= 0.99f)
        assertEquals(30, outcome.best!!.x)
        assertEquals(25, outcome.best!!.y)
        // Winning template carries the SCALED dimensions — the match
        // rectangle (and centre) is derived from these, in frame px.
        assertEquals(28, outcome.template!!.width)
        assertEquals(20, outcome.template!!.height)
    }

    @Test
    fun templateLargerThanFrameBecomesFindableAtDownscale() {
        val source = randomImage(160, 120, seed = 5)
        val template = randomImage(200, 150, seed = 6)
        // At 1.0 the template (200x150) cannot fit the 160x120 frame
        // at all — the old engine returned a no-score miss here.
        val embedded = NativeVision.resizeGrayscale(template, 134, 100) // 0.67x
        paste(source, embedded, atX = 10, atY = 8)

        val outcome = MultiScaleTemplateSearch.searchBest(
            src = source, roiX = 0, roiY = 0, roiW = 160, roiH = 120,
            template = template, threshold = 0.8f
        )

        assertTrue(outcome.scored)
        assertEquals(0.67f, outcome.scale)
        assertTrue("conf=${outcome.best!!.confidence}", outcome.best!!.confidence >= 0.99f)
        assertEquals(10, outcome.best!!.x)
        assertEquals(8, outcome.best!!.y)
    }

    @Test
    fun absentPatternReportsBestScoreAcrossScales() {
        val source = randomImage(128, 96, seed = 7)
        val template = randomImage(40, 30, seed = 8) // never pasted

        val outcome = MultiScaleTemplateSearch.searchBest(
            src = source, roiX = 0, roiY = 0, roiW = 128, roiH = 96,
            template = template, threshold = 0.8f
        )

        // A miss still reports the peak score and the scale that
        // produced it (the detect log's best=/scale=), below threshold.
        assertTrue(outcome.scored)
        assertNotNull(outcome.template)
        assertTrue(outcome.best!!.confidence < 0.8f)
        val plannedScales = TemplateScalePlan.candidates(40, 30, 128, 96).map { it.scale }
        assertTrue(outcome.scale in plannedScales)
    }

    @Test
    fun noUsableScaleProducesNoScore() {
        val source = randomImage(100, 80, seed = 9)
        val template = randomImage(400, 300, seed = 10) // too big at every scale

        val outcome = MultiScaleTemplateSearch.searchBest(
            src = source, roiX = 0, roiY = 0, roiW = 100, roiH = 80,
            template = template, threshold = 0.8f
        )

        assertFalse(outcome.scored)
        assertNull(outcome.best)
        assertNull(outcome.template)
    }
}
