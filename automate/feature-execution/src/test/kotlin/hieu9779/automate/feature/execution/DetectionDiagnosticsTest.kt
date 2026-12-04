package hieu9779.automate.feature.execution

import hieu9779.automate.core.domain.executor.DetectionStats
import hieu9779.automate.core.domain.logging.DetectLogLines
import hieu9779.automate.core.domain.logging.DetectThrottle
import hieu9779.automate.core.domain.model.TemplateTapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-logic tests for the `AutoMateVD detect …` diagnostics lines:
 * formatting (found / not-found with best score) and the condition
 * throttle (log on outcome change, otherwise at most once per interval).
 */
class DetectionDiagnosticsTest {

    @Test
    fun tapOnTemplateFoundLineCarriesCoordsConfAndTapResult() {
        val line = DetectLogLines.tapOnTemplate(
            templateName = "Play Button",
            templateId = "12345678-abcd",
            found = true,
            x = 360,
            y = 800,
            confidence = 0.93f,
            threshold = 0.80f,
            elapsedMs = 123,
            tapOk = true
        )
        assertEquals(
            "AutoMateVD detect tap_on_template template='Play Button' id=12345678 " +
                "FOUND at (360,800) conf=0.93 threshold=0.80 in 123ms tap=ok",
            line
        )
    }

    @Test
    fun tapOnTemplateMissLineCarriesBestScore() {
        val line = DetectLogLines.tapOnTemplate(
            templateName = null,
            templateId = "abcdef01-2345",
            found = false,
            confidence = 0.42f,
            threshold = 0.80f,
            elapsedMs = 87
        )
        assertTrue(line.contains("NOT FOUND"))
        assertTrue(line.contains("best=0.42"))
        assertTrue(line.contains("id=abcdef01"))
    }

    @Test
    fun tapOnTemplateMissWithoutScorePrintsBestNotAvailable() {
        val line = DetectLogLines.tapOnTemplate(
            templateName = "X",
            templateId = "id",
            found = false,
            confidence = 0f,
            threshold = 0.8f,
            elapsedMs = 5
        )
        assertTrue(line.contains("best=n/a"))
    }

    @Test
    fun findTemplateMissLineNamesVariableAndEmpty() {
        val line = DetectLogLines.findTemplate(
            templateName = "Chest",
            templateId = "deadbeef-1",
            variableName = "chestPos",
            found = false,
            confidence = 0.77f,
            threshold = 0.85f,
            elapsedMs = 250
        )
        assertTrue(line.contains("find_template"))
        assertTrue(line.contains("best=0.77"))
        assertTrue(line.contains("-> var='chestPos' (EMPTY)"))
    }

    @Test
    fun findAllTemplatesLineCarriesCountAndFirstMatch() {
        val line = DetectLogLines.findAllTemplates(
            templateName = "Coin",
            templateId = "cafebabe-2",
            tableVariable = "coins",
            count = 3,
            firstX = 10,
            firstY = 20,
            firstConfidence = 0.99f,
            threshold = 0.8f,
            elapsedMs = 300
        )
        assertTrue(line.contains("count=3"))
        assertTrue(line.contains("first=(10,20) conf=0.99"))
        assertTrue(line.contains("-> table='coins'"))
    }

    @Test
    fun textLinesClipLongSearchText() {
        val longText = "A".repeat(100)
        val line = DetectLogLines.tapText(
            text = longText,
            found = false,
            elapsedMs = 5000,
            timeoutMs = 5000
        )
        assertTrue(line.contains("NOT FOUND after 5000ms"))
        assertFalse(line.contains(longText))
        assertTrue(line.contains("…"))
    }

    @Test
    fun findColorLines() {
        val found = DetectLogLines.findColor("#FF0000", "pos", found = true, x = 5, y = 6, tolerance = 10, elapsedMs = 50)
        assertTrue(found.contains("find_color color=#FF0000 tol=10 FOUND at (5,6)"))
        val miss = DetectLogLines.findColor("#FF0000", "pos", found = false, tolerance = 10, elapsedMs = 50)
        assertTrue(miss.contains("NOT FOUND"))
        assertTrue(miss.contains("(EMPTY)"))
    }

    @Test
    fun conditionTemplateLineCarriesResultFoundAndBest() {
        val line = DetectLogLines.conditionTemplate(
            templateName = "Gate",
            templateId = "00112233-44",
            result = false,
            found = false,
            confidence = 0.31f,
            threshold = 0.8f,
            inverted = false,
            skipOnPass = true
        )
        assertTrue(line.contains("condition template_visible"))
        assertTrue(line.contains("result=false found=false"))
        assertTrue(line.contains("best=0.31"))
        assertTrue(line.contains("skipOnPass=true"))
    }

    @Test
    fun summaryLineFormat() {
        val line = DetectLogLines.summary("12345678-xxxx", regionId = 1, searches = 10, found = 7, missed = 3, elapsedMs = 4200)
        assertEquals(
            "AutoMateVD detect summary: macro=12345678 region=1 searches=10 found=7 missed=3 in 4200ms",
            line
        )
        val unbound = DetectLogLines.summary("12345678-xxxx", regionId = null, searches = 1, found = 1, missed = 0, elapsedMs = 1)
        assertTrue(unbound.contains("region=-"))
    }

    @Test
    fun throttleLogsFirstThenSuppressesUntilChangeOrInterval() {
        var now = 0L
        val throttle = DetectThrottle(intervalMs = 5_000) { now }

        assertTrue(throttle.shouldLog("k", true)) // first sighting
        now = 1_000
        assertFalse(throttle.shouldLog("k", true)) // same outcome, inside interval
        now = 2_000
        assertTrue(throttle.shouldLog("k", false)) // outcome change logs immediately
        now = 3_000
        assertFalse(throttle.shouldLog("k", false))
        now = 7_500
        assertTrue(throttle.shouldLog("k", false)) // interval elapsed since last log at 2000
        // Keys are independent
        assertTrue(throttle.shouldLog("other", false))
    }

    @Test
    fun tapOnTemplateFoundLineCarriesWinningScale() {
        val line = DetectLogLines.tapOnTemplate(
            templateName = "Play Button",
            templateId = "12345678-abcd",
            found = true,
            x = 360,
            y = 800,
            confidence = 0.93f,
            threshold = 0.80f,
            elapsedMs = 123,
            tapOk = true,
            scale = 0.67f
        )
        assertEquals(
            "AutoMateVD detect tap_on_template template='Play Button' id=12345678 " +
                "FOUND at (360,800) conf=0.93 scale=0.67 threshold=0.80 in 123ms tap=ok",
            line
        )
    }

    @Test
    fun tapOnTemplateMissLineCarriesBestScoreAndItsScale() {
        val line = DetectLogLines.tapOnTemplate(
            templateName = null,
            templateId = "abcdef01-2345",
            found = false,
            confidence = 0.57f,
            threshold = 0.80f,
            elapsedMs = 87,
            scale = 0.67f
        )
        assertTrue(line.contains("NOT FOUND"))
        assertTrue(line.contains("best=0.57 scale=0.67"))
    }

    @Test
    fun missWithoutScoreOmitsScale() {
        // best=n/a means no scale produced a score — there is no
        // winning scale to report.
        val line = DetectLogLines.tapOnTemplate(
            templateName = "X",
            templateId = "id",
            found = false,
            confidence = 0f,
            threshold = 0.8f,
            elapsedMs = 5,
            scale = 1.0f
        )
        assertTrue(line.contains("best=n/a"))
        assertFalse(line.contains("scale="))
    }

    @Test
    fun findTemplateLinesCarryScale() {
        val found = DetectLogLines.findTemplate(
            templateName = "Chest",
            templateId = "deadbeef-1",
            variableName = "chestPos",
            found = true,
            x = 10,
            y = 20,
            confidence = 0.91f,
            threshold = 0.85f,
            elapsedMs = 250,
            scale = 0.5f
        )
        assertTrue(found.contains("conf=0.91 scale=0.50"))
        val miss = DetectLogLines.findTemplate(
            templateName = "Chest",
            templateId = "deadbeef-1",
            variableName = "chestPos",
            found = false,
            confidence = 0.77f,
            threshold = 0.85f,
            elapsedMs = 250,
            scale = 0.75f
        )
        assertTrue(miss.contains("best=0.77 scale=0.75"))
    }

    @Test
    fun findAllTemplatesLineCarriesSharedScaleOnlyWhenMatchesExist() {
        val line = DetectLogLines.findAllTemplates(
            templateName = "Coin",
            templateId = "cafebabe-2",
            tableVariable = "coins",
            count = 3,
            firstX = 10,
            firstY = 20,
            firstConfidence = 0.99f,
            threshold = 0.8f,
            elapsedMs = 300,
            scale = 0.67f
        )
        assertTrue(line.contains("count=3"))
        assertTrue(line.contains("scale=0.67"))
        val empty = DetectLogLines.findAllTemplates(
            templateName = "Coin",
            templateId = "cafebabe-2",
            tableVariable = "coins",
            count = 0,
            threshold = 0.8f,
            elapsedMs = 300,
            scale = 0.67f
        )
        assertTrue(empty.contains("count=0"))
        assertFalse(empty.contains("scale="))
    }

    @Test
    fun conditionTemplateLineCarriesScaleOfBestScore() {
        val line = DetectLogLines.conditionTemplate(
            templateName = "Gate",
            templateId = "00112233-44",
            result = false,
            found = false,
            confidence = 0.57f,
            threshold = 0.8f,
            inverted = false,
            skipOnPass = true,
            scale = 0.67f
        )
        assertTrue(line.contains("best=0.57 scale=0.67"))
    }

    @Test
    fun customSwipeAnchorLines() {
        val found = DetectLogLines.customSwipeAnchor(
            templateName = "Joystick",
            templateId = "99887766-55",
            found = true,
            x = 200,
            y = 900,
            confidence = 0.95f,
            threshold = 0.8f,
            elapsedMs = 140,
            scale = 0.8f
        )
        assertEquals(
            "AutoMateVD detect custom_swipe_anchor template='Joystick' id=99887766 " +
                "FOUND at (200,900) conf=0.95 scale=0.80 threshold=0.80 in 140ms",
            found
        )
        val miss = DetectLogLines.customSwipeAnchor(
            templateName = "Joystick",
            templateId = "99887766-55",
            found = false,
            confidence = 0.31f,
            threshold = 0.8f,
            elapsedMs = 140,
            scale = 1.25f
        )
        assertTrue(miss.contains("NOT FOUND"))
        assertTrue(miss.contains("best=0.31 scale=1.25"))
    }

    @Test
    fun tapTargetAppliesOffsetUnchangedAtNativeScale() {
        val (x, y) = TemplateTapTarget.point(
            centerX = 360, centerY = 800,
            offsetX = 12, offsetY = -30,
            matchScale = 1.0f
        )
        assertEquals(372, x)
        assertEquals(770, y)
    }

    @Test
    fun tapTargetScalesOffsetByWinningScale() {
        // Recorder-style offset (60, -45) authored at native scale;
        // the match won at 0.67, so the tap must use (40, -30).
        val (x, y) = TemplateTapTarget.point(
            centerX = 100, centerY = 100,
            offsetX = 60, offsetY = -45,
            matchScale = 0.67f
        )
        assertEquals(140, x)
        assertEquals(70, y)
        // Upscale: offset grows with the element.
        assertEquals(15, TemplateTapTarget.scaledOffset(10, 1.5f))
        // Zero offset stays on the centre at any scale.
        val (cx, cy) = TemplateTapTarget.point(50, 60, 0, 0, 0.5f)
        assertEquals(50, cx)
        assertEquals(60, cy)
    }

    @Test
    fun detectionStatsCountsSearches() {
        val stats = DetectionStats()
        stats.record(true)
        stats.record(true)
        stats.record(false)
        assertEquals(3, stats.searches)
        assertEquals(2, stats.found)
        assertEquals(1, stats.missed)
    }
}
