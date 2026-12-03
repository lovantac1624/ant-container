package hieu9779.automate.core.ui.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher

/**
 * Interface for coordinating screen capture and overlay functionality.
 * 
 * This abstraction allows feature modules to access capture/overlay 
 * functionality without depending directly on :feature-overlay module,
 * maintaining Clean Architecture boundaries.
 * 
 * Implementations should be provided by the overlay module and registered via DI.
 */
interface CaptureCoordinator {
    
    /**
     * Check if the app has overlay permission (SYSTEM_ALERT_WINDOW).
     * 
     * @param context Android context
     * @return true if permission is granted
     */
    fun hasOverlayPermission(context: Context): Boolean
    
    /**
     * Open system settings to grant overlay permission.
     * 
     * @param context Android context (will be used to start activity)
     */
    fun openOverlaySettings(context: Context)
    
    /**
     * Request MediaProjection permission for screen capture.
     * 
     * @param activity Activity to request permission from
     * @param launcher ActivityResultLauncher to receive the result
     */
    fun requestCapturePermission(
        activity: Activity,
        launcher: ActivityResultLauncher<Intent>
    )
    
    /**
     * Start screen capture with the granted permission.
     * 
     * @param context Android context
     * @param resultCode Result code from MediaProjection permission request
     * @param data Intent data from MediaProjection permission request
     */
    fun startCapture(context: Context, resultCode: Int, data: Intent)
    
    /**
     * Start the floating overlay service.
     * 
     * @param context Android context (will be used to start service)
     */
    fun startOverlay(context: Context)
}
