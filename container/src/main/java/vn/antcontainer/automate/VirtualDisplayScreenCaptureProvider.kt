package vn.antcontainer.automate

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import hieu9779.automate.core.detection.capture.ScreenCaptureProvider
import timber.log.Timber
import vn.antcontainer.virtualdisplay.VirtualDisplayAutoMateAccess
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Captures screenshots directly from the targeted Ant Container Virtual Display
 * (via offscreen RGBA frame grab on Shell-backed VD, or PixelCopy / TextureView fallback).
 */
class VirtualDisplayScreenCaptureProvider : ScreenCaptureProvider {

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Multi-instance capture plumbing: one single-thread executor and one
     * reusable frame buffer PER REGION. Concurrent instances on different
     * regions therefore never share a buffer (which would corrupt frames)
     * and never serialize behind each other's captures; captures for the
     * same region stay sequential, as a single engine issues them in order.
     */
    private val executors = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.ExecutorService>()
    private val buffers = java.util.concurrent.ConcurrentHashMap<Int, ByteBuffer>()
    private val bufferLocks = java.util.concurrent.ConcurrentHashMap<Int, Any>()
    private var copyThread: HandlerThread? = null
    private var copyHandler: Handler? = null

    private fun executorFor(regionId: Int): java.util.concurrent.ExecutorService =
        executors.getOrPut(regionId) {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "AutoMate-VDCapture-$regionId").apply { isDaemon = true }
            }
        }

    private fun bufferLockFor(regionId: Int): Any = bufferLocks.getOrPut(regionId) { Any() }

    override fun isCaptureActive(): Boolean {
        return VirtualDisplayTargetManager.hasLiveEffectiveTarget()
    }

    override fun captureScreenshot(callback: (Bitmap?) -> Unit) {
        // Bound instance region wins; unbound (single-run) falls back to the
        // Studio's selected region — see VirtualDisplayTargetManager.effectiveSession.
        val session = VirtualDisplayTargetManager.effectiveSession()
        if (session == null) {
            postCallback(callback, null)
            return
        }
        captureSession(session, callback)
    }

    /**
     * Captures the frame of one EXPLICIT region (used by the touch
     * recorder's image mode, which is bound to its window's region and
     * must not depend on the global effective/bound target). The
     * callback arrives off the main thread's caller context via
     * [postCallback] (posted to main), on the region's own capture
     * executor — safe to call from any thread.
     */
    fun captureForRegion(regionId: Int, callback: (Bitmap?) -> Unit) {
        val session = VirtualDisplayTargetManager.sessionForRegion(regionId)
        if (session == null) {
            postCallback(callback, null)
            return
        }
        captureSession(session, callback)
    }

    private fun captureSession(
        session: VirtualDisplayManager.Session,
        callback: (Bitmap?) -> Unit
    ) {
        executorFor(session.regionId).execute {
            val bitmap = try {
                captureSessionBitmap(session)
            } catch (t: Throwable) {
                Timber.w(t, "VD screenshot capture failed for region=${session.regionId}")
                null
            }
            postCallback(callback, bitmap)
        }
    }

    private fun captureSessionBitmap(session: VirtualDisplayManager.Session): Bitmap? {
        if (!session.isValid || session.width <= 0 || session.height <= 0) {
            return null
        }

        if (session.isShellBacked && session.supportsOffscreenFrameGrab()) {
            VirtualDisplayTargetManager.pulseOffscreenCapture(session)
            val byteCount = session.width * session.height * 4
            val buffer = synchronized(bufferLockFor(session.regionId)) {
                val existing = buffers[session.regionId]
                if (existing != null && existing.capacity() >= byteCount) {
                    existing.clear()
                    existing
                } else {
                    ByteBuffer.allocateDirect(byteCount).also { buffers[session.regionId] = it }
                }
            }
            var grabbed = session.grabLatestRgbaFrame(buffer)
            if (!grabbed) {
                try {
                    Thread.sleep(120L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
                buffer.clear()
                grabbed = session.grabLatestRgbaFrame(buffer)
            }
            if (grabbed) {
                val bitmap = Bitmap.createBitmap(session.width, session.height, Bitmap.Config.ARGB_8888)
                buffer.rewind()
                bitmap.copyPixelsFromBuffer(buffer)
                return bitmap
            }
        }

        val surface = session.surface
        if (surface != null && surface.isValid) {
            copyWithPixelCopy(surface, session.width, session.height)?.let { return it }
        }

        return copyFromTextureView(session.regionId, session.width, session.height)
    }

    private fun copyWithPixelCopy(surface: Surface, width: Int, height: Int): Bitmap? {
        val handler = getOrCreateCopyHandler()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val latch = CountDownLatch(1)
        val resultCode = AtomicInteger(PixelCopy.ERROR_UNKNOWN)
        return try {
            PixelCopy.request(surface, bitmap, { code ->
                resultCode.set(code)
                latch.countDown()
            }, handler)
            if (latch.await(700L, TimeUnit.MILLISECONDS) && resultCode.get() == PixelCopy.SUCCESS) {
                bitmap
            } else {
                bitmap.recycle()
                null
            }
        } catch (t: Throwable) {
            bitmap.recycle()
            null
        }
    }

    private fun copyFromTextureView(regionId: Int, width: Int, height: Int): Bitmap? {
        val task = FutureTask<Bitmap?> {
            val texture = VirtualDisplayAutoMateAccess.getCaptureTexture(regionId)
            if (texture != null && texture.isAvailable) {
                texture.getBitmap(width, height)
            } else {
                null
            }
        }
        if (!mainHandler.post(task)) {
            return null
        }
        return try {
            task.get(700L, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            task.cancel(false)
            null
        }
    }

    private fun getOrCreateCopyHandler(): Handler {
        synchronized(this) {
            val existing = copyHandler
            if (existing != null) {
                return existing
            }
            val thread = HandlerThread("AutoMate-PixelCopy").apply { start() }
            copyThread = thread
            return Handler(thread.looper).also { copyHandler = it }
        }
    }

    private fun postCallback(callback: (Bitmap?) -> Unit, bitmap: Bitmap?) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback(bitmap)
        } else {
            mainHandler.post { callback(bitmap) }
        }
    }
}
