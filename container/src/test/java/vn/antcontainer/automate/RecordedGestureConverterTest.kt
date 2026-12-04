package vn.antcontainer.automate

import hieu9779.automate.core.domain.model.MacroAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordedGestureConverterTest {

    private fun down(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.DOWN, t, x, y)
    private fun move(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.MOVE, t, x, y)
    private fun up(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.UP, t, x, y)
    private fun cancel(t: Long, x: Int, y: Int) = RecordedTouchEvent(RecordedTouchKind.CANCEL, t, x, y)

    @Test
    fun emptyInputProducesNoActions() {
        assertTrue(RecordedGestureConverter.convert(emptyList()).isEmpty())
    }

    @Test
    fun singleTapBecomesTapCoordinateWithExactCoordinates() {
        val actions = RecordedGestureConverter.convert(
            listOf(down(1_000, 321, 987), up(1_080, 322, 988))
        )
        assertEquals(1, actions.size)
        val tap = actions.single() as MacroAction.TapCoordinate
        assertEquals(321, tap.x)
        assertEquals(987, tap.y)
        // Recorded timing lives in Waits, not in action delays.
        assertEquals(0L, tap.delay)
        assertEquals(0L, tap.postDelay)
    }

    @Test
    fun longPressIsClassifiedByDurationWithMeasuredHold() {
        val actions = RecordedGestureConverter.convert(
            listOf(down(0, 100, 200), up(750, 101, 200))
        )
        val press = actions.single() as MacroAction.LongPress
        assertEquals(100, press.x)
        assertEquals(200, press.y)
        assertEquals(750L, press.durationMs)
    }

    @Test
    fun pressJustBelowLongPressThresholdStaysTap() {
        val actions = RecordedGestureConverter.convert(
            listOf(down(0, 10, 10), up(RecordedGestureConverter.LONG_PRESS_MIN_MS - 1, 10, 10))
        )
        assertTrue(actions.single() is MacroAction.TapCoordinate)
    }

    @Test
    fun swipeIsClassifiedByMovementWithMeasuredDuration() {
        val actions = RecordedGestureConverter.convert(
            listOf(
                down(0, 100, 800),
                move(120, 100, 600),
                up(240, 100, 400)
            )
        )
        val swipe = actions.single() as MacroAction.Swipe
        assertEquals(100, swipe.fromX)
        assertEquals(800, swipe.fromY)
        assertEquals(100, swipe.toX)
        assertEquals(400, swipe.toY)
        assertEquals(240L, swipe.duration)
    }

    @Test
    fun longSwipeLikeMovementIsNotALongPress() {
        // Held for a second but moved far: a swipe, not a long press.
        val actions = RecordedGestureConverter.convert(
            listOf(down(0, 0, 0), move(500, 200, 0), up(1_000, 300, 0))
        )
        assertTrue(actions.single() is MacroAction.Swipe)
    }

    @Test
    fun waitInsertedOnlyAboveThreshold() {
        // Distant second point so the pair cannot merge as a double tap.
        val below = RecordedGestureConverter.convert(
            listOf(
                down(0, 10, 10), up(50, 10, 10),
                down(50 + RecordedGestureConverter.WAIT_MIN_GAP_MS - 1, 300, 300),
                up(400, 300, 300)
            )
        )
        assertEquals(2, below.size)
        assertTrue(below.all { it is MacroAction.TapCoordinate })

        val above = RecordedGestureConverter.convert(
            listOf(
                down(0, 10, 10), up(50, 10, 10),
                down(50 + RecordedGestureConverter.WAIT_MIN_GAP_MS, 20, 20),
                up(900, 20, 20)
            )
        )
        assertEquals(3, above.size)
        val wait = above[1] as MacroAction.Wait
        assertEquals(RecordedGestureConverter.WAIT_MIN_GAP_MS, wait.durationMs)
    }

    @Test
    fun waitIsCapped() {
        val actions = RecordedGestureConverter.convert(
            listOf(
                down(0, 10, 10), up(50, 10, 10),
                down(60_000, 20, 20), up(60_050, 20, 20)
            )
        )
        val wait = actions[1] as MacroAction.Wait
        assertEquals(RecordedGestureConverter.WAIT_MAX_MS, wait.durationMs)
    }

    @Test
    fun twoQuickTapsAtSamePointMergeIntoDoubleTap() {
        val actions = RecordedGestureConverter.convert(
            listOf(
                down(0, 100, 100), up(60, 100, 100),
                down(200, 105, 98), up(260, 105, 98)
            )
        )
        val doubleTap = actions.single() as MacroAction.DoubleTap
        assertEquals(100, doubleTap.x)
        assertEquals(100, doubleTap.y)
        assertEquals(140L, doubleTap.intervalMs)
    }

    @Test
    fun twoSlowOrDistantTapsDoNotMerge() {
        val slow = RecordedGestureConverter.convert(
            listOf(
                down(0, 100, 100), up(60, 100, 100),
                down(60 + RecordedGestureConverter.DOUBLE_TAP_MAX_GAP_MS + 50, 100, 100),
                up(500, 100, 100)
            )
        )
        // Gap > double-tap window AND >= wait threshold: tap, wait, tap.
        assertEquals(3, slow.size)
        assertTrue(slow[0] is MacroAction.TapCoordinate)
        assertTrue(slow[1] is MacroAction.Wait)
        assertTrue(slow[2] is MacroAction.TapCoordinate)

        val distant = RecordedGestureConverter.convert(
            listOf(
                down(0, 100, 100), up(60, 100, 100),
                down(150, 400, 400), up(210, 400, 400)
            )
        )
        assertEquals(2, distant.size)
        assertTrue(distant.all { it is MacroAction.TapCoordinate })
    }

    @Test
    fun cancelledGestureIsDropped() {
        val actions = RecordedGestureConverter.convert(
            listOf(
                down(0, 10, 10), move(50, 300, 300), cancel(80, 300, 300),
                down(200, 50, 50), up(260, 50, 50)
            )
        )
        val tap = actions.single() as MacroAction.TapCoordinate
        assertEquals(50, tap.x)
    }

    @Test
    fun unfinishedGestureAtStreamEndIsDropped() {
        val actions = RecordedGestureConverter.convert(
            listOf(down(0, 10, 10), move(50, 12, 12))
        )
        assertTrue(actions.isEmpty())
    }

    @Test
    fun sessionBuffersAndCountsCompletedGestures() {
        val session = RecorderSession()
        session.start(0)
        session.onTouch(down(0, 10, 10))
        session.onTouch(up(60, 10, 10))
        session.onTouch(down(500, 30, 30))
        assertEquals(1, session.gestureCount)
        session.onTouch(up(560, 30, 30))
        assertEquals(2, session.gestureCount)
        val actions = session.stopAndConvert()
        assertEquals(2, actions.filterIsInstance<MacroAction.TapCoordinate>().size)
        assertEquals(RecorderSession.Phase.IDLE, session.phase)
        // After stop, stray events are ignored.
        session.onTouch(down(1_000, 1, 1))
        assertEquals(0, session.gestureCount)
    }
}
