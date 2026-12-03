package vn.antcontainer.auto

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import vn.antcontainer.AutoOwnerGate
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import vn.antcontainer.virtualdisplay.WebControlDisplay

/**
 * Thrown when the safety interlock (design 5.3) refuses an operation: a Web
 * Control customer is actually controlling the region, regions are suspended
 * for backup/restore, or the display session is no longer the current
 * generation. The auto must treat this as "stop now, touch nothing".
 */
class AutoInterlockException(message: String) : Exception(message)

/** Thrown when frame capture fails after all retries. */
class AutoCaptureException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The in-app driver contract (design 2.1, port of `vmos_driver.py`).
 *
 * Coordinates are pixels of the captured frame. Every operation is gated by
 * the interlock: a gate failure throws [AutoInterlockException] (fail
 * closed); a soft failure (no touch bridge presented, bridge rejected the
 * packet, completion timeout) returns false from the input operations.
 */
interface AntDriver {
    /** Current frame of the region at capture resolution. The returned
     *  bitmap is a REUSED instance owned by the driver — copy it if a frame
     *  must outlive the next [shot] call. */
    fun shot(): Bitmap

    /** Tap at frame pixel (x, y) through the touch bridge. */
    fun tap(x: Int, y: Int): Boolean

    /** Swipe: down -> interpolated moves -> up on the same bridge client. */
    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 300): Boolean

    /**
     * One forward scroll of the quest list (canonical 720x1600-frame
     * geometry; implementations may scale to the bound frame).
     */
    fun scrollList(): Boolean = swipe(360, 1250, 360, 550, 450)

    /** True when the region's virtual-display session exists and is valid.
     *  Never launches anything (design 2.1 as scoped for M1). */
    fun ensureGameRunning(): Boolean

    /** Back key through the bridge (sendKeyEvent KEYCODE_BACK). */
    fun back(): Boolean
}

/**
 * [AntDriver] backed by [WebControlDisplay] (capture) and the region's
 * `VirtualDisplayTouchBridge.Client` (input) — the exact pipeline Web
 * Control itself uses, so the auto sees and touches the game the same way
 * a human buyer does.
 */
class AntAutoDriver(
    val regionId: Int = 1,
    private val log: (String) -> Unit = {}
) : AntDriver {

    private val uiHandler = Handler(Looper.getMainLooper())
    private var session: VirtualDisplayManager.Session? = null
    private var display: WebControlDisplay? = null
    private var rgba: ByteBuffer? = null
    private var frame: Bitmap? = null

    /** Capture width of the bound session (0 until bound). */
    var frameWidth: Int = 0
        private set

    /** Capture height of the bound session (0 until bound). */
    var frameHeight: Int = 0
        private set

    // -- interlock -----------------------------------------------------------

    /**
     * Fail-closed gate, checked before every shot and every input (and again
     * after a capture, mirroring the spike). A standing published session is
     * NOT a customer; only an actually-attached controller blocks.
     */
    private fun checkGate(op: String) {
        if (AutoOwnerGate.isCustomerConnected(regionId)) {
            throw AutoInterlockException("$op refused: a Web Control customer is controlling region $regionId")
        }
        if (AutoOwnerGate.areRegionsSuspended()) {
            throw AutoInterlockException("$op refused: regions are suspended (backup/restore in progress)")
        }
        val d = display
        if (d != null && !d.isCurrent) {
            throw AutoInterlockException("$op refused: display session for region $regionId is no longer current")
        }
    }

    // -- session binding -------------------------------------------------------

    private fun bind(s: VirtualDisplayManager.Session) {
        unbind()
        val d = WebControlDisplay(s)
        val w = d.captureWidth()
        val h = d.captureHeight()
        rgba = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(w, h), 4))
        frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        frameWidth = w
        frameHeight = h
        session = s
        display = d
        d.setCaptureActive(true)
        log("driver bound region=$regionId displayId=${s.displayId} capture=${w}x$h shellBacked=${s.isShellBacked}")
    }

    private fun unbind() {
        display?.release()
        display = null
        session = null
        frame?.recycle()
        frame = null
        rgba = null
        frameWidth = 0
        frameHeight = 0
    }

    /** Releases the capture binding. The driver can be re-bound by the next call. */
    fun close() = unbind()

    override fun ensureGameRunning(): Boolean {
        checkGate("ensureGameRunning")
        val s = VirtualDisplayManager.getSession(regionId)
        if (s == null || !s.isValid) {
            if (display != null) unbind()
            return false
        }
        if (display == null || session !== s) bind(s)
        return true
    }

    /** Bound display or throw — callers go through here so nothing touches a stale session. */
    private fun requireDisplay(op: String): WebControlDisplay {
        if (!ensureGameRunning()) {
            throw AutoCaptureException("$op aborted: no live virtual-display session for region $regionId")
        }
        return display!!
    }

    // -- frame -----------------------------------------------------------------

    override fun shot(): Bitmap {
        checkGate("shot")
        val d = requireDisplay("shot")
        val buf = rgba!!
        val bmp = frame!!
        var captured = false
        var lastError: Throwable? = null
        var attempts = 0
        while (attempts < CAPTURE_ATTEMPTS && !captured) {
            attempts++
            try {
                captured = d.capture(buf)
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw AutoCaptureException("shot interrupted", error)
            } catch (error: Throwable) {
                lastError = error
            }
            if (!captured) SystemClock.sleep(CAPTURE_RETRY_MS)
        }
        if (!captured) {
            throw AutoCaptureException(
                "shot failed after $attempts attempts" +
                    (lastError?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: "") +
                    " (non-shell sessions need the region presented on screen)"
            )
        }
        // The session may have been replaced while capturing; never hand out
        // a frame from a dead generation.
        checkGate("shot(post-capture)")
        buf.rewind()
        bmp.copyPixelsFromBuffer(buf)
        return bmp
    }

    // -- input -------------------------------------------------------------------

    private fun inputClient(op: String) = requireDisplay(op).input()

    override fun tap(x: Int, y: Int): Boolean {
        checkGate("tap")
        if (frameWidth <= 0 || frameHeight <= 0 || x < 0 || y < 0 || x >= frameWidth || y >= frameHeight) {
            log("tap refused: ($x,$y) outside frame ${frameWidth}x$frameHeight")
            return false
        }
        val client = inputClient("tap")
        if (client == null || client.isClosed) {
            log("tap unavailable: no touch bridge for region $regionId (region not presented in fullscreen/overlay)")
            return false
        }
        val rx = (x + 0.5f) / frameWidth
        val ry = (y + 0.5f) / frameHeight
        val done = CountDownLatch(1)
        val sent = client.sendTap(rx, ry, TAP_DURATION_MS, uiHandler) { done.countDown() }
        if (!sent) {
            log("tap rejected by bridge at ($x,$y)")
            return false
        }
        val completed = done.await(TAP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (!completed) log("tap completion timed out at ($x,$y) (packet was sent)")
        return completed
    }

    override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        checkGate("swipe")
        if (frameWidth <= 0 || frameHeight <= 0) {
            log("swipe refused: frame size unknown (no successful bind/shot yet)")
            return false
        }
        val client = inputClient("swipe")
        if (client == null || client.isClosed) {
            log("swipe unavailable: no touch bridge for region $regionId (region not presented in fullscreen/overlay)")
            return false
        }
        fun nx(x: Int) = ((x + 0.5f) / frameWidth).coerceIn(0f, 1f)
        fun ny(y: Int) = ((y + 0.5f) / frameHeight).coerceIn(0f, 1f)
        // Strengthened profile (phase B): the phase A profile (few fast
        // steps) did not move the VN quest list at all — the game needs a
        // press-and-drag: hold briefly after touch-down so the list grabs,
        // then a dense ~14-step drag over at least ~420 ms.
        val steps = SWIPE_STEPS
        val moveMs = maxOf(durationMs, SWIPE_MIN_MOVE_MS)
        val stepMs = moveMs / steps
        try {
            client.sendTouchDown(nx(x1), ny(y1))
            SystemClock.sleep(SWIPE_HOLD_MS)
            checkGate("swipe(hold)")
            for (i in 1..steps) {
                SystemClock.sleep(stepMs)
                // A customer grabbing the region mid-gesture cancels it.
                checkGate("swipe(move $i)")
                val fx = x1 + (x2 - x1) * i / steps
                val fy = y1 + (y2 - y1) * i / steps
                client.sendTouchMove(nx(fx), ny(fy))
            }
            checkGate("swipe(up)")
            client.sendTouchUp(nx(x2), ny(y2))
        } catch (error: AutoInterlockException) {
            try {
                client.sendTouchCancel(nx(x2), ny(y2))
            } catch (ignored: Throwable) {
                // Bridge already gone; the gesture is dead either way.
            }
            throw error
        }
        // sendTouch* are fire-and-forget through the bridge executor (same
        // pattern WebControlSession.applyInput uses); give the up packet a
        // brief moment to flush before the caller reads the next frame.
        SystemClock.sleep(60)
        return true
    }

    /**
     * One forward scroll of the quest list, scaled to the bound frame from
     * the canonical 720x1600 geometry (360,1250) -> (360,550) over 450 ms.
     */
    override fun scrollList(): Boolean {
        if (frameWidth <= 0 || frameHeight <= 0) {
            log("scrollList refused: frame size unknown (no successful bind/shot yet)")
            return false
        }
        val x = 360 * frameWidth / 720
        val y1 = 1250 * frameHeight / 1600
        val y2 = 550 * frameHeight / 1600
        log("scrollList: ($x,$y1) -> ($x,$y2)")
        return swipe(x, y1, x, y2, 450)
    }

    override fun back(): Boolean {
        checkGate("back")
        val client = inputClient("back")
        if (client == null || client.isClosed) {
            log("back unavailable: no touch bridge for region $regionId")
            return false
        }
        // Single-arg sendKeyEvent is the pattern WebControlSession.applyKeyInput
        // uses for KEYCODE_BACK.
        return client.sendKeyEvent(KeyEvent.KEYCODE_BACK)
    }

    companion object {
        private const val CAPTURE_ATTEMPTS = 10
        private const val CAPTURE_RETRY_MS = 300L
        private const val TAP_DURATION_MS = 50L
        private const val TAP_TIMEOUT_MS = 2_000L
        private const val SWIPE_STEPS = 14
        private const val SWIPE_HOLD_MS = 60L
        private const val SWIPE_MIN_MOVE_MS = 420L
    }
}
