package hieu9779.automate.feature.overlay

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import hieu9779.automate.feature.overlay.capture.MediaProjectionHandler
import hieu9779.automate.feature.overlay.capture.ScreenCaptureNotificationManager
import kotlinx.coroutines.*
import timber.log.Timber

/**
 * Foreground service that captures device screen using MediaProjection API.
 */
class ScreenCaptureService : Service() {
    
    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var mediaProjectionHandler: MediaProjectionHandler
    private lateinit var notificationManager: ScreenCaptureNotificationManager
    
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private var screenshotCallback: ((Bitmap?) -> Unit)? = null
    
    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        
        private var instance: ScreenCaptureService? = null
        
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            
            context.startForegroundService(intent)
            
            Timber.d("ScreenCaptureService start requested")
        }
        
        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenCaptureService::class.java))
            Timber.d("ScreenCaptureService stop requested")
        }

        fun isRunning(): Boolean = instance != null
        
        fun captureScreenshot(callback: (Bitmap?) -> Unit) {
            instance?.requestScreenshot(callback)
                ?: run {
                    Timber.e("ScreenCaptureService not running - cannot capture screenshot")
                    callback(null)
                }
        }
    }
    
    override fun onCreate() {
        super.onCreate()
        Timber.d("ScreenCaptureService created")
        instance = this
        
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionHandler = MediaProjectionHandler(this)
        notificationManager = ScreenCaptureNotificationManager(this)
        
        notificationManager.createNotificationChannel()
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notificationManager.createNotification()
        
        // API 29+ requires foreground service type for MediaProjection
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                ScreenCaptureNotificationManager.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(ScreenCaptureNotificationManager.NOTIFICATION_ID, notification)
        }
        
        intent?.let {
            val resultCode = it.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                it.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                it.getParcelableExtra(EXTRA_RESULT_DATA)
            }
            
            if (resultCode == Activity.RESULT_OK && data != null) {
                mediaProjectionHandler.start(resultCode, data) {
                    stopSelf()
                }
            } else {
                Timber.e("Invalid MediaProjection permission data - resultCode=$resultCode")
                stopSelf()
            }
        }
        
        return START_NOT_STICKY
    }
    
    override fun onBind(intent: Intent?): IBinder? = null
    
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Timber.d("Configuration changed: orientation=${newConfig.orientation}")
        mediaProjectionHandler.updateConfiguration()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        Timber.d("ScreenCaptureService destroyed")
        
        mediaProjectionHandler.release()
        serviceScope.cancel()
        instance = null
    }
    
    fun requestScreenshot(callback: (Bitmap?) -> Unit) {
        screenshotCallback = callback
        
        serviceScope.launch {
            try {
                // Clears stale rate-limit state from previous sessions.  Also reconnects
                // if VD/ImageReader is unexpectedly null (e.g. after release()).
                // Rotation resizing is now done immediately in updateConfiguration() so
                // no settle delay is needed here.
                mediaProjectionHandler.prepareForCapture()

                // 60 × 100 ms = 6 s total window.
                // Worst case on MIUI: grace period 25 frames (2.5 s) + 5 nulls + reconnect
                // + grace period again (2.5 s) = ~5.5 s.
                var bitmap: Bitmap? = null
                for (attempt in 1..60) {
                    bitmap = mediaProjectionHandler.captureFrame()
                    if (bitmap != null) break
                    delay(100)
                }

                withContext(Dispatchers.Main) {
                    if (bitmap != null) {
                        callback(bitmap)
                        Timber.d("Screenshot delivered: ${bitmap.width}x${bitmap.height}")
                    } else {
                        Timber.e("Failed to capture screenshot - bitmap is null after retries")
                        callback(null)
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Exception during screenshot capture")
                withContext(Dispatchers.Main) {
                    callback(null)
                }
            } finally {
                screenshotCallback = null
            }
        }
    }
}

