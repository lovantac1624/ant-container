package vn.antcontainer.auto

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import hieu9779.automate.core.detection.NativeVision
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import vn.antcontainer.AutoOwnerGate
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import vn.antcontainer.virtualdisplay.WebControlDisplay

/**
 * M0 spike for the in-app auto (owner build only — this class and its
 * manifest entry live in src/owner and never reach the customer build).
 *
 * Proves the frame/input bridge on region 1 without touching the game:
 * interlock check, one [WebControlDisplay.capture], a NativeVision
 * self-test (a center crop of the frame matched against the frame itself,
 * expected confidence ~1.0), and — only when pixel coordinates are passed
 * explicitly as intent extras — one tap through the touch bridge.
 *
 * Trigger (host phone, region 1 running):
 *   adb shell am start -n vn.antcontainer.experimental/vn.antcontainer.auto.AntAutoSpikeActivity
 *   adb shell am start -n ... --ei tap_x 360 --ei tap_y 640   (optional tap)
 * Results go to logcat under tag "AntAutoSpike" and to LaunchDiagnostics.
 */
class AntAutoSpikeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tapX = intent?.getIntExtra(EXTRA_TAP_X, -1) ?: -1
        val tapY = intent?.getIntExtra(EXTRA_TAP_Y, -1) ?: -1
        Thread({ runSpike(tapX, tapY) }, "AntAutoSpike").start()
        finish()
    }

    private fun runSpike(tapX: Int, tapY: Int) {
        val summary = StringBuilder()
        fun log(message: String) {
            Log.i(TAG, message)
            if (summary.isNotEmpty()) summary.append("; ")
            summary.append(message)
        }
        try {
            log("spike start region=$REGION_ID tap=($tapX,$tapY)")

            // Interlock (design 5.3): never run on a region a buyer is
            // actually controlling, and never while regions are suspended.
            // A merely published standing session does not block.
            log(
                "gate regionLive=${AutoOwnerGate.isRegionLive(REGION_ID)}" +
                    " customerConnected=${AutoOwnerGate.isCustomerConnected(REGION_ID)}"
            )
            if (AutoOwnerGate.isCustomerConnected(REGION_ID)) {
                log("REFUSED: a Web Control customer is controlling region $REGION_ID")
                return
            }
            if (AutoOwnerGate.areRegionsSuspended()) {
                log("REFUSED: regions are suspended (backup/restore in progress)")
                return
            }

            val session = VirtualDisplayManager.getSession(REGION_ID)
            if (session == null || !session.isValid) {
                log("ABORT: no live virtual-display session for region $REGION_ID")
                return
            }
            log(
                "session displayId=${session.displayId} size=${session.width}x${session.height}" +
                    " dpi=${session.dpi} shellBacked=${session.isShellBacked}"
            )

            val display = WebControlDisplay(session)
            try {
                val width = display.captureWidth()
                val height = display.captureHeight()
                log("capture size=${width}x$height")

                val rgba = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4))
                display.setCaptureActive(true)
                var captured = false
                var captureMs = -1L
                var attempts = 0
                var lastError: Throwable? = null
                while (attempts < CAPTURE_ATTEMPTS && !captured) {
                    attempts++
                    val started = SystemClock.elapsedRealtime()
                    try {
                        captured = display.capture(rgba)
                        if (captured) captureMs = SystemClock.elapsedRealtime() - started
                    } catch (error: InterruptedException) {
                        Thread.currentThread().interrupt()
                        log("ABORT: capture interrupted")
                        return
                    } catch (error: Throwable) {
                        lastError = error
                    }
                    if (!captured) SystemClock.sleep(CAPTURE_RETRY_MS)
                }
                if (!captured) {
                    log(
                        "ABORT: capture returned no frame after $attempts attempts" +
                            (lastError?.let { " lastError=${it.javaClass.simpleName}: ${it.message}" } ?: "") +
                            " (non-shell sessions need the region presented on screen)"
                    )
                    return
                }
                log("capture ok attempts=$attempts latencyMs=$captureMs")

                rgba.rewind()
                val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                frame.copyPixelsFromBuffer(rgba)

                visionSelfTest(frame, ::log)

                if (tapX >= 0 && tapY >= 0) {
                    tap(display, tapX, tapY, width, height, ::log)
                } else {
                    log("tap skipped (no tap_x/tap_y extras)")
                }
                frame.recycle()
            } finally {
                display.release()
            }
        } catch (error: Throwable) {
            // The spike must never crash the host app.
            Log.e(TAG, "spike failed", error)
            summary.append("; FAILED ${error.javaClass.simpleName}: ${error.message}")
        } finally {
            LaunchDiagnostics.record("AntAutoSpike: $summary")
            Log.i(TAG, "spike done: $summary")
        }
    }

    /** Grayscale + self-match of a center crop; proves the lifted C engine in-app. */
    private fun visionSelfTest(frame: Bitmap, log: (String) -> Unit) {
        val loaded = NativeVision.initialize()
        log("vision nativeLoaded=${NativeVision.isNativeLoaded} initialize=$loaded")

        val grayStart = SystemClock.elapsedRealtime()
        val gray = NativeVision.bitmapToGrayscale(frame, false, false)
        val grayMs = SystemClock.elapsedRealtime() - grayStart

        val tplW = frame.width / 4
        val tplH = frame.height / 4
        val cropX = (frame.width - tplW) / 2
        val cropY = (frame.height - tplH) / 2
        val crop = Bitmap.createBitmap(frame, cropX, cropY, tplW, tplH)
        val tplGray = NativeVision.bitmapToGrayscale(crop, false, false)
        crop.recycle()

        val matchStart = SystemClock.elapsedRealtime()
        val match = NativeVision.matchTemplateBest(gray, 0, 0, gray.width, gray.height, tplGray)
        val matchMs = SystemClock.elapsedRealtime() - matchStart

        if (match == null) {
            log("vision selftest: no match returned (grayMs=$grayMs matchMs=$matchMs)")
            return
        }
        val positionOk = Math.abs(match.x - cropX) <= 1 && Math.abs(match.y - cropY) <= 1
        val verdict = if (match.confidence >= 0.99f && positionOk) "PASS" else "CHECK"
        log(
            "vision selftest $verdict confidence=${match.confidence} at=(${match.x},${match.y})" +
                " expected=($cropX,$cropY) tpl=${tplW}x$tplH grayMs=$grayMs matchMs=$matchMs"
        )
    }

    /** One tap, only at the explicitly supplied pixel point of the captured frame. */
    private fun tap(
        display: WebControlDisplay,
        tapX: Int,
        tapY: Int,
        frameWidth: Int,
        frameHeight: Int,
        log: (String) -> Unit
    ) {
        if (tapX >= frameWidth || tapY >= frameHeight) {
            log("tap REFUSED: ($tapX,$tapY) outside captured frame ${frameWidth}x$frameHeight")
            return
        }
        // Re-check the interlock immediately before touching the bridge.
        if (AutoOwnerGate.isCustomerConnected(REGION_ID) || AutoOwnerGate.areRegionsSuspended()) {
            log("tap REFUSED: interlock closed after capture")
            return
        }
        if (!display.isCurrent) {
            log("tap REFUSED: display session is no longer current")
            return
        }
        val client = display.input()
        if (client == null) {
            log("tap UNAVAILABLE: no touch bridge (region not presented in fullscreen/overlay)")
            return
        }
        val rx = (tapX + 0.5f) / frameWidth
        val ry = (tapY + 0.5f) / frameHeight
        val done = CountDownLatch(1)
        val started = SystemClock.elapsedRealtime()
        val sent = client.sendTap(rx, ry, TAP_DURATION_MS, Handler(Looper.getMainLooper())) {
            done.countDown()
        }
        val completed = done.await(TAP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        val roundTripMs = SystemClock.elapsedRealtime() - started
        log("tap sent=$sent completed=$completed at=($tapX,$tapY) norm=($rx,$ry) roundTripMs=$roundTripMs")
    }

    companion object {
        private const val TAG = "AntAutoSpike"
        private const val REGION_ID = 1
        private const val EXTRA_TAP_X = "tap_x"
        private const val EXTRA_TAP_Y = "tap_y"
        private const val CAPTURE_ATTEMPTS = 15
        private const val CAPTURE_RETRY_MS = 300L
        private const val TAP_DURATION_MS = 50L
        private const val TAP_TIMEOUT_MS = 2_000L
    }
}
