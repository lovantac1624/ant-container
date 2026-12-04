package vn.antcontainer.automate

import hieu9779.automate.core.domain.model.MacroAction
import kotlin.math.hypot

/** Kind of a recorded touch event, mirroring MotionEvent's masked actions. */
enum class RecordedTouchKind { DOWN, MOVE, UP, CANCEL }

/**
 * One observed touch event in VIRTUAL-DISPLAY FRAME coordinates (the
 * exact pixel space the executor's TapCoordinate / Swipe / LongPress
 * expect for the region: the VD frame is 720×1600 and the embedded
 * gesture dispatcher normalizes action coordinates by the session's
 * width/height). [timeMs] is on the MotionEvent clock
 * (SystemClock.uptimeMillis-based eventTime).
 */
data class RecordedTouchEvent(
    val kind: RecordedTouchKind,
    val timeMs: Long,
    val x: Int,
    val y: Int
)

/**
 * Pure converter from a stream of observed touch events to macro
 * actions, using only EXISTING action types. No Android dependencies —
 * the capture layer (VirtualDisplayWindowGestures' texture-touch hook)
 * feeds it VD-frame events and it decides what each gesture was:
 *
 * - small movement, short press  -> [MacroAction.TapCoordinate]
 * - small movement, press >= [LONG_PRESS_MIN_MS] -> [MacroAction.LongPress]
 *   with the measured hold duration
 * - movement beyond [SWIPE_MIN_DISTANCE_PX] -> [MacroAction.Swipe] from
 *   the DOWN point to the UP point with the measured duration
 * - two taps at nearly the same point, the second starting within
 *   [DOUBLE_TAP_MAX_GAP_MS] of the first ending -> one
 *   [MacroAction.DoubleTap] (the gap becomes its interval)
 * - an idle gap between gestures of at least [WAIT_MIN_GAP_MS] -> a
 *   [MacroAction.Wait] of the gap length, capped at [WAIT_MAX_MS]
 *
 * A gesture cancelled mid-way (ACTION_CANCEL) is dropped: the user
 * never completed it, so the macro must not replay it. Generated
 * actions carry delay = 0 / postDelay = 0 — the recorded timing lives
 * entirely in the inserted Waits, so replay does not double-count the
 * actions' usual default delays.
 */
object RecordedGestureConverter {

    /** Press at/above this duration (with small movement) is a long press. */
    const val LONG_PRESS_MIN_MS = 500L

    /** Max movement (px, VD frame) for a gesture to count as a tap/long-press. */
    const val TAP_MAX_MOVEMENT_PX = 24

    /** Movement beyond this (px, VD frame) classifies a gesture as a swipe. */
    const val SWIPE_MIN_DISTANCE_PX = 24

    /** Second tap must start within this gap after the first ends to merge. */
    const val DOUBLE_TAP_MAX_GAP_MS = 300L

    /** Taps farther apart than this (px, VD frame) never merge into a double tap. */
    const val DOUBLE_TAP_MAX_DISTANCE_PX = 40

    /** Idle gaps below this between gestures produce no Wait. */
    const val WAIT_MIN_GAP_MS = 300L

    /** A single inserted Wait never exceeds this. */
    const val WAIT_MAX_MS = 10_000L

    /** Swipe durations are clamped into this range for replay sanity. */
    const val SWIPE_MIN_DURATION_MS = 50L
    const val SWIPE_MAX_DURATION_MS = 10_000L

    /** One finished gesture, before double-tap merging / wait insertion. */
    private data class Gesture(
        val downTimeMs: Long,
        val upTimeMs: Long,
        val downX: Int,
        val downY: Int,
        val upX: Int,
        val upY: Int,
        val maxMovementPx: Double
    ) {
        val durationMs: Long get() = (upTimeMs - downTimeMs).coerceAtLeast(0)
        val isSwipe: Boolean get() = maxMovementPx > SWIPE_MIN_DISTANCE_PX
        val isLongPress: Boolean get() = !isSwipe && durationMs >= LONG_PRESS_MIN_MS
        val isTap: Boolean get() = !isSwipe && !isLongPress
    }

    /**
     * One single-tap step inside a converted action list: [actionIndex]
     * is the position of its [MacroAction.TapCoordinate] in
     * [ConversionResult.actions], [gestureIndex] is the position of the
     * source gesture in the extracted gesture stream (the recorder's
     * image mode keys its per-gesture frame captures by this index),
     * and ([x], [y]) is the tap point in VD frame pixels. Taps merged
     * into a DoubleTap produce NO TapStep — a double tap stays a
     * coordinate action in both recording modes.
     */
    data class TapStep(val actionIndex: Int, val gestureIndex: Int, val x: Int, val y: Int)

    /** Converted actions plus the tap-step index the image mode needs. */
    data class ConversionResult(
        val actions: List<MacroAction>,
        val tapSteps: List<TapStep>
    )

    fun convert(events: List<RecordedTouchEvent>): List<MacroAction> =
        convertWithSteps(events).actions

    fun convertWithSteps(events: List<RecordedTouchEvent>): ConversionResult {
        val gestures = extractGestures(events)
        if (gestures.isEmpty()) return ConversionResult(emptyList(), emptyList())

        val actions = mutableListOf<MacroAction>()
        val tapSteps = mutableListOf<TapStep>()
        var lastEndMs: Long? = null
        var i = 0
        while (i < gestures.size) {
            val gesture = gestures[i]
            // Double-tap merge: this tap + the next tap, close in time
            // and space, become one DoubleTap and consume the gap
            // between them (no Wait is inserted for the merged pair).
            val next = gestures.getOrNull(i + 1)
            if (gesture.isTap && next != null && next.isTap &&
                next.downTimeMs - gesture.upTimeMs in 0..DOUBLE_TAP_MAX_GAP_MS &&
                distance(gesture.downX, gesture.downY, next.downX, next.downY) <=
                DOUBLE_TAP_MAX_DISTANCE_PX
            ) {
                addWaitBefore(actions, lastEndMs, gesture.downTimeMs)
                actions += MacroAction.DoubleTap(
                    x = gesture.downX,
                    y = gesture.downY,
                    intervalMs = (next.downTimeMs - gesture.upTimeMs).coerceAtLeast(0),
                    delay = 0,
                    postDelay = 0
                )
                lastEndMs = next.upTimeMs
                i += 2
                continue
            }
            addWaitBefore(actions, lastEndMs, gesture.downTimeMs)
            if (gesture.isTap) {
                tapSteps += TapStep(
                    actionIndex = actions.size,
                    gestureIndex = i,
                    x = gesture.downX,
                    y = gesture.downY
                )
            }
            actions += when {
                gesture.isSwipe -> MacroAction.Swipe(
                    fromX = gesture.downX,
                    fromY = gesture.downY,
                    toX = gesture.upX,
                    toY = gesture.upY,
                    duration = gesture.durationMs
                        .coerceIn(SWIPE_MIN_DURATION_MS, SWIPE_MAX_DURATION_MS),
                    delay = 0,
                    postDelay = 0
                )
                gesture.isLongPress -> MacroAction.LongPress(
                    x = gesture.downX,
                    y = gesture.downY,
                    durationMs = gesture.durationMs,
                    delay = 0,
                    postDelay = 0
                )
                else -> MacroAction.TapCoordinate(
                    x = gesture.downX,
                    y = gesture.downY,
                    delay = 0,
                    postDelay = 0
                )
            }
            lastEndMs = gesture.upTimeMs
            i++
        }
        return ConversionResult(actions, tapSteps)
    }

    private fun addWaitBefore(
        actions: MutableList<MacroAction>,
        lastEndMs: Long?,
        nextDownMs: Long
    ) {
        val previousEnd = lastEndMs ?: return
        val gap = nextDownMs - previousEnd
        if (gap >= WAIT_MIN_GAP_MS) {
            actions += MacroAction.Wait(
                durationMs = gap.coerceAtMost(WAIT_MAX_MS),
                delay = 0,
                postDelay = 0
            )
        }
    }

    /**
     * Groups the flat event stream into completed gestures. A DOWN
     * starts a gesture (abandoning any unfinished one — a second DOWN
     * without an UP means the first gesture never completed), MOVE
     * points track the farthest deviation from the DOWN point, UP
     * completes the gesture, CANCEL discards it.
     */
    private fun extractGestures(events: List<RecordedTouchEvent>): List<Gesture> {
        val gestures = mutableListOf<Gesture>()
        var down: RecordedTouchEvent? = null
        var maxMovement = 0.0
        for (event in events) {
            when (event.kind) {
                RecordedTouchKind.DOWN -> {
                    down = event
                    maxMovement = 0.0
                }
                RecordedTouchKind.MOVE -> {
                    val start = down ?: continue
                    maxMovement = maxOf(
                        maxMovement,
                        distance(start.x, start.y, event.x, event.y)
                    )
                }
                RecordedTouchKind.UP -> {
                    val start = down ?: continue
                    maxMovement = maxOf(
                        maxMovement,
                        distance(start.x, start.y, event.x, event.y)
                    )
                    gestures += Gesture(
                        downTimeMs = start.timeMs,
                        upTimeMs = event.timeMs,
                        downX = start.x,
                        downY = start.y,
                        upX = event.x,
                        upY = event.y,
                        maxMovementPx = maxMovement
                    )
                    down = null
                    maxMovement = 0.0
                }
                RecordedTouchKind.CANCEL -> {
                    down = null
                    maxMovement = 0.0
                }
            }
        }
        return gestures
    }

    private fun distance(x1: Int, y1: Int, x2: Int, y2: Int): Double =
        hypot((x2 - x1).toDouble(), (y2 - y1).toDouble())
}
