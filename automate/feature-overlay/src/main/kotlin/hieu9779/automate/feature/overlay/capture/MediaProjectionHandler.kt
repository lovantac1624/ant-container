package hieu9779.automate.feature.overlay.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import timber.log.Timber
import java.nio.ByteBuffer

class MediaProjectionHandler(private val context: Context) {

    private val mediaProjectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    // Track consecutive null frames to detect dead surface
    private var consecutiveNullFrames = 0
    private val NULL_FRAME_THRESHOLD = 5
    private var isRecreating = false

    // The previous ImageReader is kept alive for one full recreate cycle before closing.
    // Closing it immediately after setSurface(new) abandons its BufferQueue while the
    // system server may still be processing the setSurface() Binder call asynchronously.
    // The system server (PID of SurfaceFlinger/VD service) attempts dequeueBuffer on the
    // old surface, gets 10+ "BufferQueue abandoned" errors, enters error recovery, and
    // stops delivering frames to the new surface entirely.  Keeping the old surface alive
    // one extra cycle lets those in-flight writes complete cleanly.
    private var staleImageReader: ImageReader? = null

    // Reconnection rate-limiting to prevent rapid reconnect loops
    private var lastReconnectTimeMs = 0L
    private var reconnectCount = 0
    // 1.5 s cooldown: grace (1 s) + threshold nulls (0.5 s) = 1.5 s minimum between reconnects
    private val RECONNECT_COOLDOWN_MS = 1500L
    private val MAX_RECONNECTS_BEFORE_PAUSE = 3
    private val RECONNECT_PAUSE_MS = 10000L
    private var postReconnectGracePeriod = false
    private var postReconnectFrameCount = 0
    // MIUI/Xiaomi VirtualDisplay surfaces need 2-3 s to produce valid frames after
    // recreation following a screen rotation. 25 grace frames × 100 ms = 2.5 s of
    // stabilisation tolerance (empirically determined on MIUI 14).
    private val POST_RECONNECT_GRACE_FRAMES = 25

    init {
        updateScreenMetrics()
    }

    fun start(resultCode: Int, data: Intent, onStop: () -> Unit) {
        try {
            if (mediaProjection != null) {
                Timber.w("MediaProjection already active, ignoring start request")
                return
            }

            mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
            
            mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    Timber.d("MediaProjection stopped by system")
                    release()
                    onStop()
                }
            }, null)
            
            createVirtualDisplay()
            Timber.d("Screen capture started: ${screenWidth}x$screenHeight @ ${screenDensity}dpi")
            
        } catch (e: Exception) {
            Timber.e(e, "Failed to start screen capture")
            onStop()
        }
    }

    fun updateConfiguration() {
        updateScreenMetrics()
        // Reconnect immediately so the VD is already running at the new dimensions well
        // before the user triggers a capture.  Deferring the resize to capture time leaves
        // the VD throttled by MIUI's background SmartPower policy, which silences frame
        // delivery as soon as the UID is considered "invisible" (≈20 s after the activity
        // moves to background).  Calling resize()+setSurface() here, while the process is
        // still in the active foreground-service window, avoids that race entirely.
        consecutiveNullFrames = 0
        reconnectCount = 0
        lastReconnectTimeMs = 0L
        postReconnectGracePeriod = false
        postReconnectFrameCount = 0
        recreateVirtualDisplay()
        Timber.d("updateConfiguration: metrics=${screenWidth}x${screenHeight}, VD recreated immediately")
    }

    /**
     * Call this at the very start of [ScreenCaptureService.requestScreenshot], before the
     * retry loop begins.  Clears stale rate-limit state from previous sessions, and
     * reconnects if the VD or ImageReader is unexpectedly null.
     */
    fun prepareForCapture() {
        reconnectCount = 0
        lastReconnectTimeMs = 0L
        consecutiveNullFrames = 0

        if (virtualDisplay == null || imageReader == null) {
            Timber.d("prepareForCapture: VD or ImageReader is null, reconnecting")
            doReconnect()
        } else {
            postReconnectGracePeriod = false
            postReconnectFrameCount = 0
        }
    }

    private fun doReconnect() {
        isRecreating = true
        try {
            recreateVirtualDisplay()
            consecutiveNullFrames = 0
            // Do NOT touch lastReconnectTimeMs here — the first auto-reconnect from captureFrame
            // needs timeSinceLastReconnect to be large (pass cooldown).  We only set it inside
            // the auto-reconnect path so the clock starts from the first mid-capture reconnect.
            postReconnectGracePeriod = true
            postReconnectFrameCount = 0
        } catch (e: Exception) {
            Timber.e(e, "doReconnect failed")
        } finally {
            isRecreating = false
        }
    }

    fun captureFrame(): Bitmap? {
        val image = imageReader?.acquireLatestImage()
        if (image == null) {
            // During grace period after reconnect, don't count toward threshold
            if (postReconnectGracePeriod) {
                postReconnectFrameCount++
                Timber.d("Post-reconnect grace period, skipping null frame $postReconnectFrameCount/$POST_RECONNECT_GRACE_FRAMES")
                if (postReconnectFrameCount >= POST_RECONNECT_GRACE_FRAMES) {
                    postReconnectGracePeriod = false
                    postReconnectFrameCount = 0
                }
                return null
            }
            
            consecutiveNullFrames++
            Timber.w("No image available from ImageReader (consecutive: $consecutiveNullFrames)")
            
            // Auto-reconnect when surface appears dead, with rate limiting.
            // prepareForCapture() handles the "already dead on entry" case and resets all
            // rate-limit state, so the first mid-capture reconnect is never blocked.
            if (consecutiveNullFrames >= NULL_FRAME_THRESHOLD && !isRecreating) {
                val now = System.currentTimeMillis()
                val timeSinceLastReconnect = now - lastReconnectTimeMs
                
                // Check if we've hit the rapid reconnect limit
                if (reconnectCount >= MAX_RECONNECTS_BEFORE_PAUSE) {
                    if (timeSinceLastReconnect < RECONNECT_PAUSE_MS) {
                        Timber.w("Too many reconnects ($reconnectCount), pausing for ${RECONNECT_PAUSE_MS}ms (${timeSinceLastReconnect}ms since last)")
                        return null
                    }
                    // Reset reconnect counter after pause period
                    reconnectCount = 0
                }
                
                // Enforce minimum cooldown between reconnections
                if (timeSinceLastReconnect < RECONNECT_COOLDOWN_MS) {
                    Timber.d("Reconnect cooldown active, ${RECONNECT_COOLDOWN_MS - timeSinceLastReconnect}ms remaining")
                    return null
                }

                Timber.w("Surface appears dead after $consecutiveNullFrames consecutive null frames, reconnecting VirtualDisplay (attempt ${reconnectCount + 1})")
                isRecreating = true
                try {
                    recreateVirtualDisplay()
                    consecutiveNullFrames = 0
                    lastReconnectTimeMs = System.currentTimeMillis()
                    reconnectCount++
                    // Enter grace period — let the new surface stabilize
                    postReconnectGracePeriod = true
                    postReconnectFrameCount = 0
                } catch (e: Exception) {
                    Timber.e(e, "Failed to reconnect VirtualDisplay")
                } finally {
                    isRecreating = false
                }
            }
            return null
        }
        
        // Reset all counters on successful frame
        consecutiveNullFrames = 0
        postReconnectGracePeriod = false
        postReconnectFrameCount = 0
        // Reset reconnect counter after sustained successful frames
        if (reconnectCount > 0) {
            reconnectCount = 0
            Timber.d("Surface stable, reset reconnect counter")
        }
        
        return try {
            image.use {
                val planes = it.planes
                val buffer: ByteBuffer = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * screenWidth
                
                // Create bitmap from buffer
                val bitmap = Bitmap.createBitmap(
                    screenWidth + rowPadding / pixelStride,
                    screenHeight,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)
                
                // Crop to exact screen size (remove row padding)
                val croppedBitmap = if (rowPadding > 0) {
                    Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight).also {
                        bitmap.recycle()
                    }
                } else {
                    bitmap
                }
                
                // Downscale if too large (memory optimization)
                downscaleIfNeeded(croppedBitmap)
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to create bitmap from Image")
            null
        }
    }

    fun release() {
        virtualDisplay?.release()
        virtualDisplay = null
        Timber.d("VirtualDisplay released")
        
        imageReader?.close()
        imageReader = null
        staleImageReader?.close()
        staleImageReader = null

        mediaProjection?.stop()
        mediaProjection = null
        
        consecutiveNullFrames = 0
        isRecreating = false
        reconnectCount = 0
        lastReconnectTimeMs = 0L
        postReconnectGracePeriod = false
        postReconnectFrameCount = 0
        
        Timber.d("All MediaProjection resources released")
    }

    private fun createVirtualDisplay() {
        imageReader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            4
        )
        
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "AutoMateScreenCapture",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
        
        Timber.d("VirtualDisplay created")
    }

    private fun recreateVirtualDisplay() {
        if (mediaProjection == null) {
            Timber.e("recreateVirtualDisplay: mediaProjection is null")
            return
        }

        try {
            val oldImageReader = imageReader

            // Close the reader from two cycles ago (prevStale), NOT the one we're
            // replacing right now (oldImageReader).  This ensures the old BufferQueue
            // is still alive while the system server asynchronously processes
            // setSurface() — a Binder call that may be queued behind in-flight frame
            // writes.  If we close oldImageReader immediately, the system server gets
            // "BufferQueue has been abandoned" errors on every pending write, enters
            // error recovery, and stops delivering frames to the new surface.
            val prevStale = staleImageReader

            if (virtualDisplay != null) {
                // Resize BEFORE swapping the surface.
                // Android N+ requires setSurface(non-null) dimensions to match the
                // current VD size; resize first, then create matching ImageReader.
                virtualDisplay?.resize(screenWidth, screenHeight, screenDensity)
                imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 4)
                virtualDisplay?.setSurface(imageReader?.surface)
                staleImageReader = oldImageReader   // will be closed on next recreate or release()
                prevStale?.close()                  // safe to close now — two cycles old
                Timber.i("VirtualDisplay resized+surface swapped ${screenWidth}x${screenHeight}")
            } else {
                // First-time creation or after an explicit release().
                imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 4)
                virtualDisplay = mediaProjection?.createVirtualDisplay(
                    "AutoMateScreenCapture",
                    screenWidth,
                    screenHeight,
                    screenDensity,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader?.surface,
                    null,
                    null
                )
                staleImageReader = oldImageReader
                prevStale?.close()
                Timber.i("VirtualDisplay created ${screenWidth}x${screenHeight}")
            }

        } catch (e: Exception) {
            Timber.e(e, "Error recreating VirtualDisplay")
        }
    }

    @Suppress("DEPRECATION")
    private fun updateScreenMetrics() {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30+ (Android 11+): Use modern WindowMetrics API
            val windowMetrics = windowManager.currentWindowMetrics
            val bounds = windowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
        } else {
            // API 28-29 (Android 9-10): Use deprecated DisplayMetrics
            val display = windowManager.defaultDisplay
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
        }
        
        screenDensity = context.resources.displayMetrics.densityDpi
        
        Timber.d("Screen metrics updated: ${screenWidth}x$screenHeight @ ${screenDensity}dpi")
    }

    private fun downscaleIfNeeded(bitmap: Bitmap): Bitmap {
        val maxDimension = 1920
        
        return if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
            val scale = maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height)
            val scaledWidth = (bitmap.width * scale).toInt()
            val scaledHeight = (bitmap.height * scale).toInt()
            
            Timber.d("Downscaling ${bitmap.width}x${bitmap.height} → ${scaledWidth}x${scaledHeight}")
            
            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
            bitmap.recycle()
            
            // Ensure ARGB_8888 config - some emulators return HARDWARE config after scaling
            // which causes ML Kit OCR to fail
            if (scaledBitmap.config != Bitmap.Config.ARGB_8888) {
                Timber.w("Scaled bitmap has ${scaledBitmap.config} config, converting to ARGB_8888")
                scaledBitmap.copy(Bitmap.Config.ARGB_8888, false)?.also {
                    scaledBitmap.recycle()
                } ?: scaledBitmap
            } else {
                scaledBitmap
            }
        } else {
            bitmap
        }
    }
}
