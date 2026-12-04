package vn.antcontainer.automate

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import hieu9779.automate.core.domain.executor.GestureDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import vn.antcontainer.adb.LocalAdbClient
import vn.antcontainer.virtualdisplay.VirtualDisplayAutoMateAccess
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Dispatches AutoMate gestures directly into the targeted Virtual Display using
 * [VirtualDisplayTouchBridge.Client] (when visible) and [LocalAdbClient] `-d <displayId>`
 * (when minimized / offscreen fallback).
 *
 * The target session is resolved per call via
 * [VirtualDisplayTargetManager.effectiveSession]: a multi-instance run bound
 * to a region always gestures into ITS region, regardless of the Studio's
 * currently selected region; unbound runs keep the legacy selected target.
 */
class VirtualDisplayGestureDispatcher(
    private val context: Context
) : GestureDispatcher {

    companion object {
        private const val STEP_MS = 16L
        private const val DIAG_INTERVAL_MS = 5_000L

        @Volatile
        private var lastFailureDiagMs: Long = 0L

        @JvmStatic
        fun interpolateWaypoints(
            waypoints: List<Pair<Int, Int>>,
            durationMs: Long,
            stepMs: Long = STEP_MS
        ): List<Pair<Float, Float>> {
            if (waypoints.size < 2) {
                return emptyList()
            }
            val safeDuration = durationMs.coerceAtLeast(50L)
            val safeStep = stepMs.coerceAtLeast(4L)
            val stepCount = (safeDuration / safeStep).toInt().coerceIn(2, 180)

            val segmentLengths = FloatArray(waypoints.size - 1)
            var totalLength = 0f
            for (i in 0 until waypoints.size - 1) {
                val dx = (waypoints[i + 1].first - waypoints[i].first).toFloat()
                val dy = (waypoints[i + 1].second - waypoints[i].second).toFloat()
                val len = hypot(dx, dy)
                segmentLengths[i] = len
                totalLength += len
            }

            if (totalLength <= 0.001f) {
                val fx = waypoints.first().first.toFloat()
                val fy = waypoints.first().second.toFloat()
                return List(stepCount + 1) { fx to fy }
            }

            val result = ArrayList<Pair<Float, Float>>(stepCount + 1)
            for (step in 0..stepCount) {
                if (step == 0) {
                    result.add(waypoints.first().first.toFloat() to waypoints.first().second.toFloat())
                    continue
                }
                if (step == stepCount) {
                    result.add(waypoints.last().first.toFloat() to waypoints.last().second.toFloat())
                    continue
                }
                val targetDist = totalLength * (step.toFloat() / stepCount.toFloat())
                var accumulated = 0f
                var sampled = waypoints.last().first.toFloat() to waypoints.last().second.toFloat()
                for (i in segmentLengths.indices) {
                    val segLen = segmentLengths[i]
                    if (accumulated + segLen >= targetDist && segLen > 0f) {
                        val t = ((targetDist - accumulated) / segLen).coerceIn(0f, 1f)
                        val p0 = waypoints[i]
                        val p1 = waypoints[i + 1]
                        val ix = p0.first + (p1.first - p0.first) * t
                        val iy = p0.second + (p1.second - p0.second) * t
                        sampled = ix to iy
                        break
                    }
                    accumulated += segLen
                }
                result.add(sampled)
            }
            return result
        }
    }

    override suspend fun isAvailable(): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        if (bridge != null && bridge.isConnected) {
            return true
        }
        if (LocalAdbClient.getInstance().isConnected()) {
            return true
        }
        bridge?.connectAsync()
        return false
    }

    /** Throttled field diagnostics for dispatch failures (see RoutableGestureDispatcher). */
    private fun diagFailure(message: String) {
        val now = System.currentTimeMillis()
        if (now - lastFailureDiagMs < DIAG_INTERVAL_MS) return
        lastFailureDiagMs = now
        vn.antcontainer.LaunchDiagnostics.record(message)
    }

    override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession()
        if (session == null) {
            diagFailure(
                "AutoMateVD tap FAILED: region resolved but its VD session is gone"
            )
            return false
        }
        val (vx, vy) = clampPoint(x, y, session)
        val (rx, ry) = normalizePoint(vx.toFloat(), vy.toFloat(), session)
        val hold = durationMs.coerceIn(15L, 5_000L)

        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        val minimized = VirtualDisplayAutoMateAccess.isWindowMinimized(session.regionId)
        val adbConnected = LocalAdbClient.getInstance().isConnected()

        if ((!minimized || !adbConnected) && bridge != null && bridge.isConnected) {
            var downSent = false
            try {
                bridge.sendTouchDown(rx, ry)
                downSent = true
                delay(hold)
                bridge.sendTouchUp(rx, ry)
                return true
            } catch (e: CancellationException) {
                if (downSent) {
                    bridge.sendTouchCancel(rx, ry)
                }
                throw e
            }
        }

        if (adbConnected) {
            if (hold <= 150L) {
                LocalAdbClient.getInstance().tap(session.displayId, vx, vy)
            } else {
                LocalAdbClient.getInstance().swipe(session.displayId, vx, vy, vx, vy, hold.toInt())
            }
            delay(hold)
            return true
        }

        diagFailure(
            "AutoMateVD tap FAILED: region=${session.regionId} display=${session.displayId} " +
                "bridge=${if (bridge == null) "null" else "disconnected"} adb=false minimized=$minimized"
        )
        bridge?.connectAsync()
        return false
    }

    override suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long
    ): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        val minimized = VirtualDisplayAutoMateAccess.isWindowMinimized(session.regionId)
        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        val adbConnected = LocalAdbClient.getInstance().isConnected()

        if ((!minimized || !adbConnected) && bridge != null && bridge.isConnected) {
            return swipePath(listOf(startX to startY, endX to endY), durationMs)
        }

        if (adbConnected) {
            val (sx, sy) = clampPoint(startX, startY, session)
            val (ex, ey) = clampPoint(endX, endY, session)
            val safeDuration = durationMs.coerceAtLeast(50L)
            LocalAdbClient.getInstance().swipe(session.displayId, sx, sy, ex, ey, safeDuration.toInt())
            delay(safeDuration)
            return true
        }

        bridge?.connectAsync()
        return false
    }

    override suspend fun back(): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        if (bridge != null && bridge.isConnected) {
            return bridge.sendKeyEvent(KeyEvent.KEYCODE_BACK)
        }
        if (LocalAdbClient.getInstance().isConnected()) {
            LocalAdbClient.getInstance().keyevent(session.displayId, KeyEvent.KEYCODE_BACK)
            return true
        }
        bridge?.connectAsync()
        return false
    }

    /**
     * PressKey inside the virtual display: the same generic key path Back
     * uses — touch bridge `sendKeyEvent(keyCode)` when connected, otherwise
     * ADB `keyevent -d <displayId>` — so every key lands in THIS region's
     * display only.
     */
    override suspend fun pressKey(key: hieu9779.automate.core.domain.model.PressKey): Boolean {
        val keyCode = when (key) {
            hieu9779.automate.core.domain.model.PressKey.HOME -> KeyEvent.KEYCODE_HOME
            hieu9779.automate.core.domain.model.PressKey.ENTER -> KeyEvent.KEYCODE_ENTER
            hieu9779.automate.core.domain.model.PressKey.RECENTS -> KeyEvent.KEYCODE_APP_SWITCH
            hieu9779.automate.core.domain.model.PressKey.BACK -> KeyEvent.KEYCODE_BACK
            hieu9779.automate.core.domain.model.PressKey.VOLUME_UP -> KeyEvent.KEYCODE_VOLUME_UP
            hieu9779.automate.core.domain.model.PressKey.VOLUME_DOWN -> KeyEvent.KEYCODE_VOLUME_DOWN
        }
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        if (bridge != null && bridge.isConnected) {
            return bridge.sendKeyEvent(keyCode)
        }
        if (LocalAdbClient.getInstance().isConnected()) {
            LocalAdbClient.getInstance().keyevent(session.displayId, keyCode)
            return true
        }
        bridge?.connectAsync()
        return false
    }

    override suspend fun swipePath(waypoints: List<Pair<Int, Int>>, durationMs: Long): Boolean {
        if (waypoints.size < 2) {
            return false
        }
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        val minimized = VirtualDisplayAutoMateAccess.isWindowMinimized(session.regionId)
        val adbConnected = LocalAdbClient.getInstance().isConnected()

        if ((!minimized || !adbConnected) && bridge != null && bridge.isConnected) {
            val samples = interpolateWaypoints(waypoints, durationMs, STEP_MS)
            if (samples.size < 2) {
                return false
            }
            val safeDuration = durationMs.coerceAtLeast(50L)
            val stepDelay = (safeDuration / (samples.size - 1).coerceAtLeast(1)).coerceAtLeast(4L)
            val firstNorm = normalizePoint(samples.first().first, samples.first().second, session)
            var lastNorm = firstNorm
            var downSent = false
            try {
                bridge.sendTouchDown(firstNorm.first, firstNorm.second)
                downSent = true
                for (i in 1 until samples.size) {
                    delay(stepDelay)
                    val norm = normalizePoint(samples[i].first, samples[i].second, session)
                    bridge.sendTouchMove(norm.first, norm.second)
                    lastNorm = norm
                }
                bridge.sendTouchUp(lastNorm.first, lastNorm.second)
                return true
            } catch (e: CancellationException) {
                if (downSent) {
                    bridge.sendTouchCancel(lastNorm.first, lastNorm.second)
                }
                throw e
            }
        }

        if (adbConnected) {
            val safeDuration = durationMs.coerceAtLeast(50L)
            val segments = waypoints.size - 1
            val segDuration = (safeDuration / segments).coerceAtLeast(30L)
            for (i in 0 until segments) {
                val (sx, sy) = clampPoint(waypoints[i].first, waypoints[i].second, session)
                val (ex, ey) = clampPoint(waypoints[i + 1].first, waypoints[i + 1].second, session)
                LocalAdbClient.getInstance().swipe(session.displayId, sx, sy, ex, ey, segDuration.toInt())
                delay(segDuration)
            }
            return true
        }

        bridge?.connectAsync()
        return false
    }

    override suspend fun pasteFromClipboard(text: String): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession() ?: return false
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("automate_text", text))
        } catch (_: Throwable) {
            // Best-effort host clipboard mirror
        }

        val bridge = VirtualDisplayAutoMateAccess.getTouchBridge(session.regionId)
        if (bridge != null && bridge.isConnected) {
            return bridge.sendText(text, false)
        }
        if (LocalAdbClient.getInstance().isConnected()) {
            LocalAdbClient.getInstance().inputText(session.displayId, text, false)
            return true
        }
        bridge?.connectAsync()
        return false
    }

    private fun clampPoint(x: Int, y: Int, session: VirtualDisplayManager.Session): Pair<Int, Int> {
        val maxX = (session.width - 1).coerceAtLeast(0)
        val maxY = (session.height - 1).coerceAtLeast(0)
        return Pair(x.coerceIn(0, maxX), y.coerceIn(0, maxY))
    }

    private fun normalizePoint(
        x: Float,
        y: Float,
        session: VirtualDisplayManager.Session
    ): Pair<Float, Float> {
        val w = session.width.coerceAtLeast(1).toFloat()
        val h = session.height.coerceAtLeast(1).toFloat()
        return Pair(
            (x / w).coerceIn(0f, 1f),
            (y / h).coerceIn(0f, 1f)
        )
    }
}
