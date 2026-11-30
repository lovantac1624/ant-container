package com.xepgach

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import vn.antcontainer.AntAutoClickService
import kotlin.coroutines.resume
import kotlin.math.hypot

/**
 * Facade delegating XepGach Accessibility gestures to [AntAutoClickService]
 * so users only need to enable Ant Container's single AccessibilityService.
 */
object BlockBotAccessibilityService {
    private const val TAG = "XepGachA11y"
    private const val HOLD_PATH_EPSILON_PX = 2f

    @Volatile
    private var activeStroke: GestureDescription.StrokeDescription? = null

    @Volatile
    private var activeX = 0f

    @Volatile
    private var activeY = 0f

    @Volatile
    private var emergencyCancelRequested = false

    init {
        AntAutoClickService.setExternalInterruptListener {
            onHostServiceInterrupted()
        }
    }

    private fun hostService(): AccessibilityService? = AntAutoClickService.getInstance()

    private fun clearActiveDrag() {
        activeStroke = null
        activeX = 0f
        activeY = 0f
    }

    fun onHostServiceInterrupted() {
        emergencyCancelRequested = true
        clearActiveDrag()
    }

    fun isReady(): Boolean = hostService() != null

    fun hasHeldDrag(): Boolean = activeStroke != null

    fun requestEmergencyCancel() {
        emergencyCancelRequested = true
        val stroke = activeStroke ?: return
        val service = hostService()
        if (service == null) {
            clearActiveDrag()
            return
        }
        try {
            val path = Path().apply {
                moveTo(activeX, activeY)
                lineTo(activeX, activeY + 1f)
            }
            val release = stroke.continueStroke(path, 0L, 60L, false)
            service.dispatchGesture(
                GestureDescription.Builder().addStroke(release).build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                    }
                },
                null
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.w(TAG, "ACCESSIBILITY_EMERGENCY_CANCEL_FALLBACK", error)
        }
    }

    fun performTap(
        x: Float,
        y: Float,
        durationMs: Long = 90L,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val service = hostService() ?: return false
        if (!x.isFinite() || !y.isFinite() || activeStroke != null) {
            return false
        }
        emergencyCancelRequested = false

        val tapPath = Path().apply {
            moveTo(x, y)
            lineTo(x, y + HOLD_PATH_EPSILON_PX)
        }
        val tapStroke = GestureDescription.StrokeDescription(
            tapPath,
            0L,
            durationMs.coerceIn(50L, 250L),
            false
        )
        val gesture = GestureDescription.Builder().addStroke(tapStroke).build()

        return try {
            service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        onCompleted()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            Log.e(TAG, "ACCESSIBILITY_TAP_ERROR", error)
            false
        }
    }

    fun performPopupPress(
        x: Float,
        y: Float,
        durationMs: Long = 420L,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val service = hostService() ?: return false
        if (!x.isFinite() || !y.isFinite() || activeStroke != null) {
            return false
        }
        emergencyCancelRequested = false

        val pressPath = Path().apply {
            moveTo(x, y)
            lineTo(x + 3f, y + 2f)
            lineTo(x - 2f, y + 4f)
            lineTo(x, y + 1f)
        }
        val stroke = GestureDescription.StrokeDescription(
            pressPath,
            0L,
            durationMs.coerceIn(280L, 650L),
            false
        )
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return try {
            service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        onCompleted()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            Log.e(TAG, "ACCESSIBILITY_POPUP_PRESS_ERROR", error)
            false
        }
    }

    fun beginDragAndHold(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        holdMs: Long,
        durationMs: Long,
        destinationHoldMs: Long,
        onHoldingAtTarget: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val service = hostService() ?: return false
        emergencyCancelRequested = false

        if (
            !startX.isFinite() ||
            !startY.isFinite() ||
            !endX.isFinite() ||
            !endY.isFinite() ||
            activeStroke != null
        ) {
            return false
        }

        val sourceHoldPath = Path().apply {
            moveTo(startX, startY)
            lineTo(startX, startY + HOLD_PATH_EPSILON_PX)
        }
        val sourceHoldStroke = GestureDescription.StrokeDescription(
            sourceHoldPath,
            0L,
            holdMs.coerceIn(180L, 600L),
            true
        )
        val sourceGesture = GestureDescription.Builder()
            .addStroke(sourceHoldStroke)
            .build()

        return try {
            service.dispatchGesture(
                sourceGesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (emergencyCancelRequested) {
                            clearActiveDrag()
                            onCancelled()
                            return
                        }
                        dispatchMoveThenHold(
                            service = service,
                            previousStroke = sourceHoldStroke,
                            fromX = startX,
                            fromY = startY + HOLD_PATH_EPSILON_PX,
                            toX = endX,
                            toY = endY,
                            moveDurationMs = durationMs,
                            holdDurationMs = destinationHoldMs,
                            onHolding = onHoldingAtTarget,
                            onCancelled = onCancelled
                        )
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_SOURCE_HOLD_ERROR", error)
            false
        }
    }

    fun moveHeldDrag(
        endX: Float,
        endY: Float,
        durationMs: Long,
        holdMs: Long,
        onHoldingAtTarget: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val service = hostService() ?: return false
        if (emergencyCancelRequested) return false
        val previousStroke = activeStroke ?: return false
        val fromX = activeX
        val fromY = activeY
        if (!endX.isFinite() || !endY.isFinite()) return false

        return dispatchMoveThenHold(
            service = service,
            previousStroke = previousStroke,
            fromX = fromX,
            fromY = fromY,
            toX = endX,
            toY = endY,
            moveDurationMs = durationMs,
            holdDurationMs = holdMs,
            onHolding = onHoldingAtTarget,
            onCancelled = onCancelled
        )
    }

    fun releaseHeldDrag(
        holdMs: Long,
        releaseNudgeXOverridePx: Float? = null,
        releaseNudgeYOverridePx: Float? = null,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val service = hostService() ?: return false
        val previousStroke = activeStroke ?: return false
        val x = activeX
        val y = activeY

        val releaseNudgeX = releaseNudgeXOverridePx ?: 0f
        val releaseNudgeY = releaseNudgeYOverridePx ?: run {
            if (y >= service.resources.displayMetrics.heightPixels * 0.55f) {
                -HOLD_PATH_EPSILON_PX
            } else {
                HOLD_PATH_EPSILON_PX
            }
        }

        val releasePath = Path().apply {
            moveTo(x, y)
            lineTo(x + releaseNudgeX, y + releaseNudgeY)
        }

        val releaseStroke = try {
            previousStroke.continueStroke(
                releasePath,
                0L,
                holdMs.coerceIn(60L, 350L),
                false
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_RELEASE_CONTINUE_ERROR", error)
            onCancelled()
            return false
        }

        val gesture = GestureDescription.Builder().addStroke(releaseStroke).build()
        val started = try {
            service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                        onCompleted()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_RELEASE_ERROR", error)
            false
        }

        if (!started) {
            clearActiveDrag()
            onCancelled()
        }
        return started
    }

    private fun dispatchMoveThenHold(
        service: AccessibilityService,
        previousStroke: GestureDescription.StrokeDescription,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        moveDurationMs: Long,
        holdDurationMs: Long,
        onHolding: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val movePath = Path().apply {
            moveTo(fromX, fromY)
            val dx = toX - fromX
            val dy = toY - fromY
            val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            val segments = (distance / 90f).toInt().coerceIn(4, 12)
            for (index in 1 until segments) {
                val t = index.toFloat() / segments.toFloat()
                lineTo(fromX + dx * t, fromY + dy * t)
            }
            lineTo(toX, toY)
        }

        val moveStroke = try {
            previousStroke.continueStroke(
                movePath,
                0L,
                moveDurationMs.coerceIn(120L, 1800L),
                true
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_MOVE_CONTINUE_ERROR", error)
            onCancelled()
            return false
        }

        val moveGesture = GestureDescription.Builder().addStroke(moveStroke).build()
        val started = try {
            service.dispatchGesture(
                moveGesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (emergencyCancelRequested) {
                            clearActiveDrag()
                            onCancelled()
                            return
                        }
                        dispatchHoldAt(
                            service = service,
                            previousStroke = moveStroke,
                            x = toX,
                            y = toY,
                            holdDurationMs = holdDurationMs,
                            onHolding = onHolding,
                            onCancelled = onCancelled
                        )
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_MOVE_ERROR", error)
            false
        }

        if (!started) {
            clearActiveDrag()
            onCancelled()
        }
        return started
    }

    private fun dispatchHoldAt(
        service: AccessibilityService,
        previousStroke: GestureDescription.StrokeDescription,
        x: Float,
        y: Float,
        holdDurationMs: Long,
        onHolding: () -> Unit,
        onCancelled: () -> Unit
    ) {
        val holdPath = Path().apply {
            moveTo(x, y)
            lineTo(x, y + HOLD_PATH_EPSILON_PX)
        }
        val holdStroke = try {
            previousStroke.continueStroke(
                holdPath,
                0L,
                holdDurationMs.coerceIn(100L, 500L),
                true
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_TARGET_HOLD_CONTINUE_ERROR", error)
            onCancelled()
            return
        }

        val holdGesture = GestureDescription.Builder().addStroke(holdStroke).build()
        val started = try {
            service.dispatchGesture(
                holdGesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        activeStroke = holdStroke
                        activeX = x
                        activeY = y + HOLD_PATH_EPSILON_PX
                        if (emergencyCancelRequested) {
                            releaseHeldDrag(
                                holdMs = 60L,
                                onCompleted = onCancelled,
                                onCancelled = onCancelled
                            )
                            return
                        }
                        onHolding()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        clearActiveDrag()
                        onCancelled()
                    }
                },
                null
            )
        } catch (error: Exception) {
            clearActiveDrag()
            Log.e(TAG, "ACCESSIBILITY_TARGET_HOLD_ERROR", error)
            false
        }

        if (!started) {
            clearActiveDrag()
            onCancelled()
        }
    }

    suspend fun awaitTap(x: Float, y: Float, durationMs: Long = 90L): Boolean =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { requestEmergencyCancel() }
            val started = performTap(
                x = x,
                y = y,
                durationMs = durationMs,
                onCompleted = { if (cont.isActive) cont.resume(true) },
                onCancelled = { if (cont.isActive) cont.resume(false) }
            )
            if (!started && cont.isActive) {
                cont.resume(false)
            }
        }

    suspend fun awaitDragAndHold(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        holdMs: Long,
        durationMs: Long,
        destinationHoldMs: Long
    ): Boolean = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { requestEmergencyCancel() }
        val started = beginDragAndHold(
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            holdMs = holdMs,
            durationMs = durationMs,
            destinationHoldMs = destinationHoldMs,
            onHoldingAtTarget = { if (cont.isActive) cont.resume(true) },
            onCancelled = { if (cont.isActive) cont.resume(false) }
        )
        if (!started && cont.isActive) {
            cont.resume(false)
        }
    }

    suspend fun awaitMoveHeldDrag(
        endX: Float,
        endY: Float,
        durationMs: Long,
        holdMs: Long
    ): Boolean = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { requestEmergencyCancel() }
        val started = moveHeldDrag(
            endX = endX,
            endY = endY,
            durationMs = durationMs,
            holdMs = holdMs,
            onHoldingAtTarget = { if (cont.isActive) cont.resume(true) },
            onCancelled = { if (cont.isActive) cont.resume(false) }
        )
        if (!started && cont.isActive) {
            cont.resume(false)
        }
    }

    suspend fun awaitReleaseHeldDrag(
        holdMs: Long,
        releaseNudgeXOverridePx: Float? = null,
        releaseNudgeYOverridePx: Float? = null
    ): Boolean = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { requestEmergencyCancel() }
        val started = releaseHeldDrag(
            holdMs = holdMs,
            releaseNudgeXOverridePx = releaseNudgeXOverridePx,
            releaseNudgeYOverridePx = releaseNudgeYOverridePx,
            onCompleted = { if (cont.isActive) cont.resume(true) },
            onCancelled = { if (cont.isActive) cont.resume(false) }
        )
        if (!started && cont.isActive) {
            cont.resume(false)
        }
    }
}
