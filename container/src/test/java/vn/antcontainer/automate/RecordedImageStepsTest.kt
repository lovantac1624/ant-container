package vn.antcontainer.automate

import hieu9779.automate.core.domain.model.MacroAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordedImageStepsTest {

    // --- TemplateCropGeometry ---

    @Test
    fun cropCenteredOnTouchPointHasZeroOffset() {
        val window = TemplateCropGeometry.computeCropWindow(
            frameWidth = 720, frameHeight = 1600, touchX = 360, touchY = 800
        )
        assertEquals(300, window.left)
        assertEquals(740, window.top)
        assertEquals(120, window.width)
        assertEquals(120, window.height)
        assertEquals(0, window.offsetX)
        assertEquals(0, window.offsetY)
    }

    @Test
    fun cropNearCornerShiftsInsideFrameAndOffsetCompensates() {
        val window = TemplateCropGeometry.computeCropWindow(
            frameWidth = 720, frameHeight = 1600, touchX = 10, touchY = 20
        )
        // Window shifted to the corner, kept full-size…
        assertEquals(0, window.left)
        assertEquals(0, window.top)
        assertEquals(120, window.width)
        assertEquals(120, window.height)
        // …and the offset points from the crop center (60,60) back to the touch.
        assertEquals(10 - 60, window.offsetX)
        assertEquals(20 - 60, window.offsetY)
    }

    @Test
    fun cropNearFarEdgeShiftsInsideFrame() {
        val window = TemplateCropGeometry.computeCropWindow(
            frameWidth = 720, frameHeight = 1600, touchX = 715, touchY = 1590
        )
        assertEquals(720 - 120, window.left)
        assertEquals(1600 - 120, window.top)
        assertEquals(715 - (600 + 60), window.offsetX)
        assertEquals(1590 - (1480 + 60), window.offsetY)
    }

    @Test
    fun frameSmallerThanCropSpansWholeFrame() {
        val window = TemplateCropGeometry.computeCropWindow(
            frameWidth = 100, frameHeight = 90, touchX = 30, touchY = 40
        )
        assertEquals(0, window.left)
        assertEquals(0, window.top)
        assertEquals(100, window.width)
        assertEquals(90, window.height)
        assertEquals(30 - 50, window.offsetX)
        assertEquals(40 - 45, window.offsetY)
    }

    // --- RecordedTapImageMapper ---

    private fun tap(x: Int, y: Int) = MacroAction.TapCoordinate(x = x, y = y, delay = 0, postDelay = 0)

    @Test
    fun assignedTapBecomesTapOnTemplateWithOffsetAndZeroDelays() {
        val actions = listOf(
            tap(100, 200),
            MacroAction.Wait(durationMs = 500, delay = 0, postDelay = 0)
        )
        val mapped = RecordedTapImageMapper.applyTemplateSteps(
            actions,
            mapOf(0 to RecordedTemplateAssignment("tpl-1", offsetX = -12, offsetY = 7))
        )
        val step = mapped[0] as MacroAction.TapOnTemplate
        assertEquals("tpl-1", step.templateId)
        assertEquals(-12, step.offsetX)
        assertEquals(7, step.offsetY)
        assertEquals(0L, step.delay)
        assertEquals(0L, step.postDelay)
        assertTrue(mapped[1] is MacroAction.Wait)
    }

    @Test
    fun unassignedTapFallsBackToCoordinate() {
        val actions = listOf(tap(100, 200), tap(300, 400))
        val mapped = RecordedTapImageMapper.applyTemplateSteps(
            actions,
            mapOf(1 to RecordedTemplateAssignment("tpl-2", offsetX = 0, offsetY = 0))
        )
        assertTrue(mapped[0] is MacroAction.TapCoordinate)
        assertTrue(mapped[1] is MacroAction.TapOnTemplate)
    }

    @Test
    fun nonTapActionsAreNeverReplaced() {
        val swipe = MacroAction.Swipe(
            fromX = 0, fromY = 0, toX = 50, toY = 50, duration = 200, delay = 0, postDelay = 0
        )
        val mapped = RecordedTapImageMapper.applyTemplateSteps(
            listOf(swipe),
            mapOf(0 to RecordedTemplateAssignment("tpl-x", offsetX = 0, offsetY = 0))
        )
        assertTrue(mapped.single() is MacroAction.Swipe)
    }

    // --- Converter tap-step index (the bridge between the two) ---

    private fun down(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.DOWN, t, x, y)
    private fun up(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.UP, t, x, y)

    @Test
    fun tapStepsPointAtTapCoordinateActionsAndGestures() {
        val result = RecordedGestureConverter.convertWithSteps(
            listOf(
                down(0, 100, 100), up(80, 100, 100),          // gesture 0: tap
                down(2_000, 300, 300), up(2_900, 301, 300),   // gesture 1: long press
                down(4_000, 500, 500), up(4_080, 500, 500)    // gesture 2: tap
            )
        )
        assertEquals(2, result.tapSteps.size)
        val first = result.tapSteps[0]
        assertEquals(0, first.gestureIndex)
        assertTrue(result.actions[first.actionIndex] is MacroAction.TapCoordinate)
        assertEquals(100, first.x)
        val second = result.tapSteps[1]
        assertEquals(2, second.gestureIndex)
        assertTrue(result.actions[second.actionIndex] is MacroAction.TapCoordinate)
        assertEquals(500, second.x)
    }

    @Test
    fun mergedDoubleTapProducesNoTapStep() {
        val result = RecordedGestureConverter.convertWithSteps(
            listOf(
                down(0, 100, 100), up(70, 100, 100),
                down(200, 102, 100), up(270, 102, 100)
            )
        )
        assertTrue(result.tapSteps.isEmpty())
        assertTrue(result.actions.single() is MacroAction.DoubleTap)
    }
}
