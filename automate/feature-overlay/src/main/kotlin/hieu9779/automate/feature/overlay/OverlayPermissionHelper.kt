package hieu9779.automate.feature.overlay

import android.content.Context

/**
 * Wrapper for overlay and permission utilities.
 * Provides access to core functionality without direct dependency on :app module.
 */
object OverlayPermissionHelper {
    
    private var hasOverlayPermissionFunc: ((Context) -> Boolean)? = null
    private var openOverlaySettingsFunc: ((Context) -> Unit)? = null
    private var startOverlayFunc: ((Context) -> Unit)? = null
    
    /**
     * Initialize helper with function references from app module.
     * Should be called from MainActivity or Application class.
     */
    fun initialize(
        hasOverlayPermission: (Context) -> Boolean,
        openOverlaySettings: (Context) -> Unit,
        startOverlay: (Context) -> Unit
    ) {
        hasOverlayPermissionFunc = hasOverlayPermission
        openOverlaySettingsFunc = openOverlaySettings
        startOverlayFunc = startOverlay
    }
    
    fun hasOverlayPermission(context: Context): Boolean {
        return hasOverlayPermissionFunc?.invoke(context) ?: false
    }
    
    fun openOverlaySettings(context: Context) {
        openOverlaySettingsFunc?.invoke(context)
    }
    
    fun startOverlay(context: Context) {
        startOverlayFunc?.invoke(context)
    }
}
