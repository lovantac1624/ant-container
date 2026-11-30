package com.xepgach

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.nio.ByteBuffer

/**
 * Foreground MediaProjection service hosting [XepGachSession] for fullscreen or
 * native Android Freeform windows (with optional [EXTRA_WINDOW_BOUNDS] crop).
 */
class ScreenCaptureService : Service() {

    companion object {
        private const val TAG = "ScreenCaptureService"

        const val ACTION_START_CAPTURE = "com.xepgach.action.START_CAPTURE"
        const val ACTION_STOP_AUTOMATION = "com.xepgach.action.STOP_AUTOMATION"
        const val ACTION_EXIT_SERVICE = "com.xepgach.action.EXIT_SERVICE"
        const val EXTRA_RESULT_CODE = "RESULT_CODE"
        const val EXTRA_DATA_INTENT = "DATA_INTENT"
        const val EXTRA_REGION_ID = "REGION_ID"
        const val EXTRA_WINDOW_BOUNDS = "WINDOW_BOUNDS"

        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "XepGachScreenCaptureChannel"

        @Volatile
        var isRunning: Boolean = false
            private set

        @JvmStatic
        fun isActive(): Boolean = isRunning

        @JvmStatic
        fun stop(context: Context) {
            context.startService(
                Intent(context, ScreenCaptureService::class.java).apply {
                    action = ACTION_EXIT_SERVICE
                }
            )
        }
    }

    private var windowManager: WindowManager? = null
    private var overlayWindowContext: Context? = null
    private val viewLayoutParams = mutableMapOf<View, WindowManager.LayoutParams>()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var projectionCallbackRegistered = false

    private var handlerThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var serviceDestroying = false

    private var targetRegionId: String = "screen"
    private var targetWindowBounds: Rect? = null
    private var cropBuffer: ByteBuffer? = null
    private var rowCopyArray: ByteArray? = null

    private var session: XepGachSession? = null

    private val mediaProjectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.w(TAG, "MEDIA_PROJECTION_STOPPED_BY_SYSTEM")
            mainHandler.post {
                if (serviceDestroying) return@post
                session?.updateStatusMessage("Quyền chụp màn hình đã dừng; bật lại để dùng tiếp")
                stopScreenCapture()
                stopSelf()
            }
        }
    }

    private fun buildHost(sessionId: String): XepGachHost {
        val physicalDispatcher = PhysicalAccessibilityDispatcher(
            context = this,
            offsetXProvider = { targetWindowBounds?.left?.toFloat() ?: 0f },
            offsetYProvider = { targetWindowBounds?.top?.toFloat() ?: 0f }
        )

        return object : XepGachHost {
            override val sessionId: String = sessionId
            override val gestureDispatcher: XepGachGestureDispatcher = physicalDispatcher
            override val usesEmbeddedContainer: Boolean = false
            override val overlayOffsetX: Float
                get() = targetWindowBounds?.left?.toFloat() ?: 0f
            override val overlayOffsetY: Float
                get() = targetWindowBounds?.top?.toFloat() ?: 0f

            override fun canShowUi(): Boolean = Settings.canDrawOverlays(this@ScreenCaptureService)

            override fun currentOverlayBounds(): Rect {
                val screenBounds = screenBounds()
                val rawTarget = targetWindowBounds ?: return screenBounds
                val intersected = Rect(rawTarget)
                return if (intersected.intersect(screenBounds) && intersected.width() >= 100 && intersected.height() >= 100) {
                    intersected
                } else {
                    screenBounds
                }
            }

            override fun uiBounds(): Rect = screenBounds()

            override fun isCaptureReady(): Boolean = mediaProjection != null && virtualDisplay != null

            override fun requestNextFrame(delayMs: Long) {
                // ImageReader pushes frames continuously on backgroundHandler.
            }

            override fun attachViews(floatingView: View?, emergencyView: View?, overlayView: View?) {
                val manager = windowManager ?: return
                overlayView?.let { view ->
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        overlayWindowType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                            WindowManager.LayoutParams.FLAG_SECURE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                        x = 0
                        y = 0
                        alpha = 0.8f
                        applyDisplayCutoutAndInsets(this)
                    }
                    viewLayoutParams[view] = params
                    manager.addView(view, params)
                }

                floatingView?.let { view ->
                    val prefs = getSharedPreferences("xepgach_floating_control_v26_$sessionId", Context.MODE_PRIVATE)
                    val defaultX = targetWindowBounds?.left?.plus(8) ?: 8
                    val defaultY = targetWindowBounds?.top?.plus(72) ?: 72
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        overlayWindowType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                        x = prefs.getInt("x", defaultX)
                        y = prefs.getInt("y", defaultY)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    viewLayoutParams[view] = params
                    manager.addView(view, params)
                }

                emergencyView?.let { view ->
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        overlayWindowType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_SECURE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.END
                        x = 6
                        y = 64
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    viewLayoutParams[view] = params
                    manager.addView(view, params)
                }
            }

            override fun updateFloatingViewPosition(floatingView: View, x: Int, y: Int) {
                val params = viewLayoutParams[floatingView] ?: return
                params.x = x
                params.y = y
                try {
                    windowManager?.updateViewLayout(floatingView, params)
                } catch (error: IllegalArgumentException) {
                    Log.w(TAG, "Không thể cập nhật vị trí nút nổi", error)
                }
            }

            override fun detachViews(floatingView: View?, emergencyView: View?, overlayView: View?) {
                val manager = windowManager
                listOfNotNull(emergencyView, floatingView, overlayView).forEach { view ->
                    viewLayoutParams.remove(view)
                    try {
                        manager?.removeViewImmediate(view)
                    } catch (error: Exception) {
                        Log.w(TAG, "Không thể remove view", error)
                    }
                }
            }

            override fun onStopTriggered() = Unit

            override fun onExitRequested() {
                if (!serviceDestroying) {
                    stopScreenCapture()
                    stopSelf()
                }
            }

            override fun onMissingAccessibility() {
                physicalDispatcher.openAccessibilitySettings()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForegroundNotification()

        if (!Settings.canDrawOverlays(this)) {
            Log.e(TAG, "OVERLAY_ERROR permission_missing")
            stopSelf()
            return
        }

        try {
            initOverlayWindowManager()
            isRunning = true
        } catch (error: Exception) {
            Log.e(TAG, "OVERLAY_ERROR create_failed", error)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_AUTOMATION -> {
                session?.stopAutomationImmediately("notification")
                return START_NOT_STICKY
            }

            ACTION_EXIT_SERVICE -> {
                session?.exitServiceImmediately("notification")
                stopScreenCapture()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_CAPTURE -> Unit

            else -> {
                Log.w(TAG, "SERVICE_START_IGNORED action=${intent?.action}")
                return START_NOT_STICKY
            }
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.e(TAG, "MEDIA_PROJECTION_ERROR missing_result_data")
            stopSelf()
            return START_NOT_STICKY
        }

        targetRegionId = intent.getStringExtra(EXTRA_REGION_ID)?.takeIf { it.isNotBlank() } ?: "screen"
        targetWindowBounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_WINDOW_BOUNDS, Rect::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_WINDOW_BOUNDS)
        }

        session?.destroy()
        val newSession = XepGachSession(this, buildHost(targetRegionId))
        session = newSession
        newSession.start()

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            stopScreenCapture()
            mediaProjection = manager.getMediaProjection(resultCode, data)
            setupCapturePipeline(newSession)
            if (virtualDisplay == null) {
                throw IllegalStateException("VirtualDisplay was not created")
            }
        } catch (error: Exception) {
            Log.e(TAG, "MEDIA_PROJECTION_ERROR setup_failed", error)
            session?.updateStatusMessage("Không khởi tạo được chụp màn hình: ${error.javaClass.simpleName}")
            stopSelf()
        }

        return START_NOT_STICKY
    }

    @Synchronized
    private fun setupCapturePipeline(activeSession: XepGachSession) {
        val projection = mediaProjection ?: return
        val fullBounds = screenBounds()
        val screenW = fullBounds.width().coerceAtLeast(1)
        val screenH = fullBounds.height().coerceAtLeast(1)
        val densityDpi = resources.displayMetrics.densityDpi

        val crop = targetWindowBounds?.let { Rect(it) }
        val activeBounds = if (crop != null && crop.intersect(fullBounds) && crop.width() >= 100 && crop.height() >= 100) {
            crop
        } else {
            null
        }
        targetWindowBounds = activeBounds

        activeSession.initializeFrameGeometry(
            frameWidth = activeBounds?.width() ?: screenW,
            frameHeight = activeBounds?.height() ?: screenH,
            densityDpi = densityDpi
        )

        handlerThread = HandlerThread("XepGachCaptureThread").apply { start() }
        backgroundHandler = Handler(handlerThread!!.looper)

        if (!projectionCallbackRegistered) {
            projection.registerCallback(mediaProjectionCallback, mainHandler)
            projectionCallbackRegistered = true
        }

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = try {
                reader.acquireLatestImage()
            } catch (e: Exception) {
                Log.e(TAG, "acquireLatestImage failed", e)
                null
            } ?: return@setOnImageAvailableListener

            if (!activeSession.wantsFrame()) {
                image.close()
                return@setOnImageAvailableListener
            }

            val plane = image.planes[0]
            val bounds = targetWindowBounds
            if (bounds == null) {
                activeSession.onFrameCaptured(
                    buffer = plane.buffer,
                    frameWidth = image.width,
                    frameHeight = image.height,
                    ps = plane.pixelStride,
                    rs = plane.rowStride
                ) {
                    image.close()
                }
            } else {
                val cropped = try {
                    cropImageRegion(plane.buffer, image.width, image.height, plane.pixelStride, plane.rowStride, bounds)
                } finally {
                    image.close()
                }
                if (cropped != null) {
                    activeSession.onFrameCaptured(
                        buffer = cropped.first,
                        frameWidth = cropped.second,
                        frameHeight = cropped.third,
                        ps = 4,
                        rs = cropped.second * 4
                    ) {}
                }
            }
        }, backgroundHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "XepGachScreenCapture",
            screenW,
            screenH,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun cropImageRegion(
        src: ByteBuffer,
        imgW: Int,
        imgH: Int,
        ps: Int,
        rs: Int,
        bounds: Rect
    ): Triple<ByteBuffer, Int, Int>? {
        val left = bounds.left.coerceIn(0, (imgW - 1).coerceAtLeast(0))
        val top = bounds.top.coerceIn(0, (imgH - 1).coerceAtLeast(0))
        val cropW = bounds.width().coerceAtMost(imgW - left)
        val cropH = bounds.height().coerceAtMost(imgH - top)
        if (cropW <= 0 || cropH <= 0) return null

        val outRowBytes = cropW * 4
        val totalBytes = outRowBytes * cropH
        val dst = cropBuffer?.takeIf { it.capacity() >= totalBytes }
            ?: ByteBuffer.allocateDirect(totalBytes).also { cropBuffer = it }
        dst.clear()

        if (ps == 4) {
            val rowTmp = rowCopyArray?.takeIf { it.size >= outRowBytes }
                ?: ByteArray(outRowBytes).also { rowCopyArray = it }
            val dup = src.duplicate()
            for (y in 0 until cropH) {
                val srcOffset = (top + y) * rs + left * 4
                if (srcOffset + outRowBytes > dup.limit()) break
                dup.position(srcOffset)
                dup.get(rowTmp, 0, outRowBytes)
                dst.put(rowTmp, 0, outRowBytes)
            }
        } else {
            val dup = src.duplicate()
            for (y in 0 until cropH) {
                val rowBase = (top + y) * rs + left * ps
                for (x in 0 until cropW) {
                    val idx = rowBase + x * ps
                    if (idx + 3 >= dup.limit()) break
                    dst.put(dup.get(idx))
                    dst.put(dup.get(idx + 1))
                    dst.put(dup.get(idx + 2))
                    dst.put(dup.get(idx + 3))
                }
            }
        }
        dst.rewind()
        return Triple(dst, cropW, cropH)
    }

    @Synchronized
    private fun stopScreenCapture() {
        try {
            imageReader?.setOnImageAvailableListener(null, null)
        } catch (_: Exception) {
        }
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        imageReader = null

        try {
            handlerThread?.quitSafely()
        } catch (_: Exception) {
        }
        handlerThread = null
        backgroundHandler = null
    }

    private fun initOverlayWindowManager() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val displayManager = getSystemService(DisplayManager::class.java)
                val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                val visualContext = if (display != null) createDisplayContext(display) else this
                overlayWindowContext = visualContext.createWindowContext(
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
                windowManager = overlayWindowContext?.getSystemService(WindowManager::class.java)
            } catch (error: Exception) {
                Log.w(TAG, "WindowContext overlay không khả dụng", error)
                overlayWindowContext = null
            }
        }
        if (windowManager == null) {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        }
        checkNotNull(windowManager) { "WindowManager unavailable" }
    }

    private fun screenBounds(): Rect {
        val manager = windowManager
            ?: return Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.maximumWindowMetrics.bounds
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            manager.defaultDisplay.getRealMetrics(metrics)
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE

    private fun applyDisplayCutoutAndInsets(params: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.setFitInsetsTypes(0)
            params.setFitInsetsSides(0)
            params.setFitInsetsIgnoringVisibility(true)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Xếp Gạch Assistant",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundNotification() {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP_AUTOMATION
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val exitIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_EXIT_SERVICE
        }
        val exitPendingIntent = PendingIntent.getService(
            this,
            102,
            exitIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Tạm dừng",
            stopPendingIntent
        ).build()
        val exitAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Thoát",
            exitPendingIntent
        ).build()

        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Xếp Gạch Assistant")
            .setContentText("Đang chạy hỗ trợ Xếp Gạch")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(stopAction)
            .addAction(exitAction)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        serviceDestroying = true
        isRunning = false
        session?.destroy()
        session = null
        stopScreenCapture()

        val projection = mediaProjection
        if (projection != null && projectionCallbackRegistered) {
            try {
                projection.unregisterCallback(mediaProjectionCallback)
            } catch (error: Exception) {
                Log.w(TAG, "Không thể unregister MediaProjection callback", error)
            }
            projectionCallbackRegistered = false
        }
        try {
            projection?.stop()
        } catch (error: Exception) {
            Log.w(TAG, "MediaProjection stop failed", error)
        }
        mediaProjection = null
        viewLayoutParams.clear()
        overlayWindowContext = null
        windowManager = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        super.onDestroy()
    }
}
