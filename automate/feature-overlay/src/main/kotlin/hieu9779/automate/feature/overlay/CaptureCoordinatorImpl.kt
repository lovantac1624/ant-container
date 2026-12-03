package hieu9779.automate.feature.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import hieu9779.automate.core.ui.capture.CaptureCoordinator

/**
 * Implementation of CaptureCoordinator that delegates to 
 * OverlayPermissionHelper and ScreenCaptureManager.
 * 
 * This allows other modules to access capture/overlay functionality
 * through the interface without direct dependency on :feature-overlay.
 */
class CaptureCoordinatorImpl : CaptureCoordinator {
    
    override fun hasOverlayPermission(context: Context): Boolean {
        return OverlayPermissionHelper.hasOverlayPermission(context)
    }
    
    override fun openOverlaySettings(context: Context) {
        OverlayPermissionHelper.openOverlaySettings(context)
    }
    
    override fun requestCapturePermission(
        activity: Activity,
        launcher: ActivityResultLauncher<Intent>
    ) {
        ScreenCaptureManager.requestPermission(activity, launcher)
    }
    
    override fun startCapture(context: Context, resultCode: Int, data: Intent) {
        ScreenCaptureManager.startCapture(context, resultCode, data)
    }
    
    override fun startOverlay(context: Context) {
        OverlayPermissionHelper.startOverlay(context)
    }
}
