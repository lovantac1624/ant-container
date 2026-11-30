package com.xepgach

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import com.xepgach.engine.VisualDragServoPolicy
import vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge

/**
 * Abstracts touch/gesture injection so XepGach runs seamlessly over either
 * [BlockBotAccessibilityService] (fullscreen / freeform native window) or
 * [VirtualDisplayTouchBridge.Client] (isolated per-region virtual display).
 */
internal interface XepGachGestureDispatcher {
    fun isReady(): Boolean
    fun hasHeldDrag(): Boolean
    fun requestEmergencyCancel()

    fun performTap(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean

    fun performPopupPress(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean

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
    ): Boolean

    fun moveHeldDrag(
        endX: Float,
        endY: Float,
        durationMs: Long,
        holdMs: Long,
        onHoldingAtTarget: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean

    fun releaseHeldDrag(
        holdMs: Long,
        releaseNudgeXOverridePx: Float? = null,
        releaseNudgeYOverridePx: Float? = null,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean
}

/**
 * Host environment abstraction decoupling [XepGachSession] from MediaProjection /
 * WindowManager vs VirtualDisplay TextureView containers.
 */
internal interface XepGachHost {
    val sessionId: String
    val gestureDispatcher: XepGachGestureDispatcher
    val usesEmbeddedContainer: Boolean
    val overlayOffsetX: Float
    val overlayOffsetY: Float

    fun canShowUi(): Boolean
    fun currentOverlayBounds(): Rect
    fun uiBounds(): Rect = currentOverlayBounds()
    fun isCaptureReady(): Boolean
    fun requestNextFrame(delayMs: Long)
    fun attachViews(floatingView: View?, emergencyView: View?, overlayView: View?)
    fun updateFloatingViewPosition(floatingView: View, x: Int, y: Int)
    fun detachViews(floatingView: View?, emergencyView: View?, overlayView: View?)
    fun onStopTriggered()
    fun onExitRequested()

    fun floatingVisualWidth(floatingView: View): Int = floatingView.width
    fun floatingVisualHeight(floatingView: View): Int = floatingView.height
    fun currentFloatingX(floatingView: View): Int = 0
    fun currentFloatingY(floatingView: View): Int = 0
    fun updateFloatingNormalizedPosition(floatingView: View, rx: Float, ry: Float) {
        val bounds = uiBounds()
        val x = XepGachFloatingScalePolicy.positionFromAnchor(rx, bounds.width(), floatingVisualWidth(floatingView))
        val y = XepGachFloatingScalePolicy.positionFromAnchor(ry, bounds.height(), floatingVisualHeight(floatingView))
        updateFloatingViewPosition(floatingView, x, y)
    }

    fun onMissingAccessibility() {
        // Default: subclasses can open Accessibility Settings if needed.
    }
}

/**
 * Physical-screen gesture dispatcher backed by Ant Container's AccessibilityService.
 * Adds [offsetX]/[offsetY] when targeting a cropped native Freeform window.
 */
internal class PhysicalAccessibilityDispatcher(
    private val context: Context,
    private val offsetXProvider: () -> Float = { 0f },
    private val offsetYProvider: () -> Float = { 0f }
) : XepGachGestureDispatcher {

    override fun isReady(): Boolean = BlockBotAccessibilityService.isReady()

    override fun hasHeldDrag(): Boolean = BlockBotAccessibilityService.hasHeldDrag()

    override fun requestEmergencyCancel() {
        BlockBotAccessibilityService.requestEmergencyCancel()
    }

    override fun performTap(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean = BlockBotAccessibilityService.performTap(
        x = x + offsetXProvider(),
        y = y + offsetYProvider(),
        durationMs = durationMs,
        onCompleted = onCompleted,
        onCancelled = onCancelled
    )

    override fun performPopupPress(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean = BlockBotAccessibilityService.performPopupPress(
        x = x + offsetXProvider(),
        y = y + offsetYProvider(),
        durationMs = durationMs,
        onCompleted = onCompleted,
        onCancelled = onCancelled
    )

    override fun beginDragAndHold(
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
        val ox = offsetXProvider()
        val oy = offsetYProvider()
        return BlockBotAccessibilityService.beginDragAndHold(
            startX = startX + ox,
            startY = startY + oy,
            endX = endX + ox,
            endY = endY + oy,
            holdMs = holdMs,
            durationMs = durationMs,
            destinationHoldMs = destinationHoldMs,
            onHoldingAtTarget = onHoldingAtTarget,
            onCancelled = onCancelled
        )
    }

    override fun moveHeldDrag(
        endX: Float,
        endY: Float,
        durationMs: Long,
        holdMs: Long,
        onHoldingAtTarget: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean = BlockBotAccessibilityService.moveHeldDrag(
        endX = endX + offsetXProvider(),
        endY = endY + offsetYProvider(),
        durationMs = durationMs,
        holdMs = holdMs,
        onHoldingAtTarget = onHoldingAtTarget,
        onCancelled = onCancelled
    )

    override fun releaseHeldDrag(
        holdMs: Long,
        releaseNudgeXOverridePx: Float?,
        releaseNudgeYOverridePx: Float?,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean = BlockBotAccessibilityService.releaseHeldDrag(
        holdMs = holdMs,
        releaseNudgeXOverridePx = releaseNudgeXOverridePx,
        releaseNudgeYOverridePx = releaseNudgeYOverridePx,
        onCompleted = onCompleted,
        onCancelled = onCancelled
    )

    fun openAccessibilitySettings() {
        try {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (error: Exception) {
            Log.w("XepGachHost", "Không mở được cài đặt Trợ năng", error)
        }
    }
}

/**
 * Per-window VirtualDisplay touch dispatcher over [VirtualDisplayTouchBridge.Client].
 * Supports concurrent multi-window drags with normalized [0f..1f] coordinates
 * and requires neither AccessibilityService nor MediaProjection.
 */
internal class VirtualDisplayTouchDispatcher(
    private val clientProvider: () -> VirtualDisplayTouchBridge.Client?,
    private val frameWidth: Int,
    private val frameHeight: Int,
    private val handler: Handler = Handler(Looper.getMainLooper())
) : XepGachGestureDispatcher {

    companion object {
        private const val TAG = "XepGachVDTouch"
        private const val MOVE_FRAME_INTERVAL_MS = 16L
        private const val HOLD_EPSILON_PX = 2f
    }

    private var holding = false
    private var activeX = 0f
    private var activeY = 0f
    private var sequenceId = 0
    private var cancelCallback: (() -> Unit)? = null

    private fun toRx(px: Float): Float =
        (px / frameWidth.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    private fun toRy(py: Float): Float =
        (py / frameHeight.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    override fun isReady(): Boolean = clientProvider() != null

    override fun hasHeldDrag(): Boolean = holding

    override fun requestEmergencyCancel() {
        sequenceId++
        handler.removeCallbacksAndMessages(null)
        val wasHolding = holding
        holding = false
        val cb = cancelCallback
        cancelCallback = null
        if (wasHolding) {
            clientProvider()?.sendTouchCancel(toRx(activeX), toRy(activeY))
        }
        cb?.invoke()
    }

    override fun performTap(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val client = clientProvider() ?: return false
        if (!x.isFinite() || !y.isFinite() || holding) return false
        val seq = ++sequenceId
        val dur = durationMs.coerceIn(50L, 250L)
        client.sendTouchDown(toRx(x), toRy(y))
        handler.postDelayed({
            if (seq != sequenceId) {
                onCancelled()
                return@postDelayed
            }
            clientProvider()?.sendTouchUp(toRx(x), toRy(y + 1f))
            onCompleted()
        }, dur)
        return true
    }

    override fun performPopupPress(
        x: Float,
        y: Float,
        durationMs: Long,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val client = clientProvider() ?: return false
        if (!x.isFinite() || !y.isFinite() || holding) return false
        val seq = ++sequenceId
        val dur = durationMs.coerceIn(280L, 650L)
        client.sendTouchDown(toRx(x), toRy(y))
        handler.postDelayed({
            if (seq == sequenceId) clientProvider()?.sendTouchMove(toRx(x + 3f), toRy(y + 2f))
        }, dur / 3)
        handler.postDelayed({
            if (seq == sequenceId) clientProvider()?.sendTouchMove(toRx(x - 2f), toRy(y + 4f))
        }, (dur * 2) / 3)
        handler.postDelayed({
            if (seq != sequenceId) {
                onCancelled()
                return@postDelayed
            }
            clientProvider()?.sendTouchUp(toRx(x), toRy(y + 1f))
            onCompleted()
        }, dur)
        return true
    }

    override fun beginDragAndHold(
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
        val client = clientProvider() ?: return false
        if (
            !startX.isFinite() || !startY.isFinite() ||
            !endX.isFinite() || !endY.isFinite() ||
            holding
        ) {
            return false
        }

        val seq = ++sequenceId
        holding = true
        activeX = startX
        activeY = startY
        cancelCallback = onCancelled

        client.sendTouchDown(toRx(startX), toRy(startY))
        val clampedSourceHold = holdMs.coerceIn(140L, 600L)
        handler.postDelayed({
            if (seq != sequenceId || !holding) return@postDelayed
            clientProvider()?.sendTouchMove(toRx(startX), toRy(startY + HOLD_EPSILON_PX))
            activeX = startX
            activeY = startY + HOLD_EPSILON_PX
            interpolateMoveAndHold(
                seq = seq,
                fromX = activeX,
                fromY = activeY,
                toX = endX,
                toY = endY,
                moveDurationMs = durationMs.coerceIn(120L, 1800L),
                holdDurationMs = destinationHoldMs.coerceIn(80L, 500L),
                onHolding = onHoldingAtTarget,
                onCancelled = onCancelled
            )
        }, clampedSourceHold)

        return true
    }

    override fun moveHeldDrag(
        endX: Float,
        endY: Float,
        durationMs: Long,
        holdMs: Long,
        onHoldingAtTarget: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        if (clientProvider() == null || !holding) return false
        if (!endX.isFinite() || !endY.isFinite()) return false
        val seq = ++sequenceId
        cancelCallback = onCancelled
        interpolateMoveAndHold(
            seq = seq,
            fromX = activeX,
            fromY = activeY,
            toX = endX,
            toY = endY,
            moveDurationMs = durationMs.coerceIn(120L, 1800L),
            holdDurationMs = holdMs.coerceIn(80L, 500L),
            onHolding = onHoldingAtTarget,
            onCancelled = onCancelled
        )
        return true
    }

    override fun releaseHeldDrag(
        holdMs: Long,
        releaseNudgeXOverridePx: Float?,
        releaseNudgeYOverridePx: Float?,
        onCompleted: () -> Unit,
        onCancelled: () -> Unit
    ): Boolean {
        val client = clientProvider()
        if (client == null || !holding) return false
        val seq = ++sequenceId
        val x = activeX
        val y = activeY
        val nudgeX = releaseNudgeXOverridePx ?: 0f
        val nudgeY = releaseNudgeYOverridePx ?: 0f
        val clampedHold = holdMs.coerceIn(40L, 350L)
        cancelCallback = onCancelled

        handler.postDelayed({
            if (seq != sequenceId || !holding) return@postDelayed
            val currentClient = clientProvider()
            holding = false
            cancelCallback = null
            if (currentClient == null) {
                Log.w(TAG, "Client disconnected before release")
                onCancelled()
                return@postDelayed
            }
            val finalX = x + nudgeX
            val finalY = y + nudgeY
            if (nudgeX != 0f || nudgeY != 0f) {
                currentClient.sendTouchMove(toRx(finalX), toRy(finalY))
            }
            currentClient.sendTouchUp(toRx(finalX), toRy(finalY))
            activeX = 0f
            activeY = 0f
            onCompleted()
        }, clampedHold)
        return true
    }

    private fun interpolateMoveAndHold(
        seq: Int,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        moveDurationMs: Long,
        holdDurationMs: Long,
        onHolding: () -> Unit,
        onCancelled: () -> Unit
    ) {
        val startMs = SystemClock.uptimeMillis()
        val dx = toX - fromX
        val dy = toY - fromY

        val stepRunnable = object : Runnable {
            override fun run() {
                if (seq != sequenceId || !holding) return
                val currentClient = clientProvider()
                if (currentClient == null) {
                    holding = false
                    cancelCallback = null
                    onCancelled()
                    return
                }
                val elapsed = SystemClock.uptimeMillis() - startMs
                val t = (elapsed.toFloat() / moveDurationMs.toFloat()).coerceIn(0f, 1f)
                val eased = VisualDragServoPolicy.smoothStep(t)
                val cx = fromX + dx * eased
                val cy = fromY + dy * eased
                currentClient.sendTouchMove(toRx(cx), toRy(cy))
                activeX = cx
                activeY = cy

                if (t < 1f) {
                    handler.postDelayed(this, MOVE_FRAME_INTERVAL_MS)
                } else {
                    activeX = toX
                    activeY = toY
                    handler.postDelayed({
                        if (seq != sequenceId || !holding) return@postDelayed
                        activeX = toX
                        activeY = toY
                        cancelCallback = null
                        onHolding()
                    }, holdDurationMs)
                }
            }
        }
        handler.postDelayed(stepRunnable, MOVE_FRAME_INTERVAL_MS)
    }
}
