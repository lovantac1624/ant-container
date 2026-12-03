package hieu9779.automate.feature.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import androidx.activity.result.ActivityResultLauncher
import hieu9779.automate.core.detection.capture.ScreenCaptureProvider
import hieu9779.automate.core.detection.capture.ScreenCaptureRegistry
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber

/**
 * Utility for managing ScreenCaptureService lifecycle.
 * 
 * Provides clean API for MediaProjection permission request and screenshot capture.
 * 
 * Usage Flow:
 *   1. Request permission: requestPermission(activity, launcher)
 *   2. On permission granted: startCapture(context, resultCode, data)
 *   3. Capture screenshot: captureScreenshot { bitmap -> ... }
 *   4. Stop service: stopCapture(context)
 */
object ScreenCaptureManager : ScreenCaptureProvider, KoinComponent {
    
    private val screenCaptureRegistry: ScreenCaptureRegistry by inject()
    
    private var isRegistered = false

    @Volatile
    var overrideProvider: ScreenCaptureProvider? = null
    
    /**
     * Ensures this manager is registered with the ScreenCaptureRegistry.
     * Called automatically when needed, but can be called explicitly during app init.
     */
    fun ensureRegistered() {
        if (!isRegistered) {
            screenCaptureRegistry.register(this)
            isRegistered = true
            Timber.d("ScreenCaptureManager registered with ScreenCaptureRegistry")
        }
    }

    /**
     * Request MediaProjection permission from user.
     * Shows system dialog with "Start now" / "Cancel" options.
     * 
     * @param activity Activity context (required for permission request)
     * @param launcher ActivityResultLauncher registered with StartActivityForResult contract
     */
    fun requestPermission(
        activity: Activity,
        launcher: ActivityResultLauncher<Intent>
    ) {
        ensureRegistered()
        
        val mediaProjectionManager = activity.getSystemService(
            Context.MEDIA_PROJECTION_SERVICE
        ) as MediaProjectionManager
        
        val intent = mediaProjectionManager.createScreenCaptureIntent()
        launcher.launch(intent)
        
        Timber.d("MediaProjection permission requested")
    }
    
    /**
     * Start screen capture service after permission granted.
     * 
     * @param context Application or Activity context
     * @param resultCode Result code from ActivityResult (should be Activity.RESULT_OK)
     * @param data Intent data from ActivityResult containing MediaProjection token
     */
    fun startCapture(context: Context, resultCode: Int, data: Intent?) {
        ensureRegistered()
        
        if (isCaptureActive()) {
            Timber.w("Screen capture service already running")
            return
        }
        
        if (data == null) {
            Timber.e("MediaProjection data is null - permission denied?")
            return
        }
        
        ScreenCaptureService.start(context, resultCode, data)
        
        Timber.d("Screen capture service started")
    }
    
    /**
     * Stop screen capture service and release MediaProjection resources.
     */
    fun stopCapture(context: Context) {
        if (!ScreenCaptureService.isRunning()) {
            Timber.w("Screen capture service not running")
            return
        }
        
        ScreenCaptureService.stop(context)
        
        Timber.d("Screen capture service stopped")
    }
    

    
    /**
     * Check if capture service is currently running and ready.
     */
    override fun isCaptureActive(): Boolean {
        val ext = overrideProvider
        if (ext != null && ext.isCaptureActive()) {
            return true
        }
        return ScreenCaptureService.isRunning()
    }
    
    /**
     * Request a single screenshot capture.
     * 
     * @param callback Function to receive captured Bitmap (or null if failed)
     */
    override fun captureScreenshot(callback: (Bitmap?) -> Unit) {
        val ext = overrideProvider
        if (ext != null && ext.isCaptureActive()) {
            ext.captureScreenshot(callback)
            return
        }
        if (!ScreenCaptureService.isRunning()) {
            Timber.w("Cannot capture screenshot: Service not running")
            callback(null)
            return
        }
        
        ScreenCaptureService.captureScreenshot(callback)
    }
}
