package hieu9779.automate.core.detection.capture

import android.graphics.Bitmap

/**
 * Interface for providers that can capture screenshots.
 * Implemented by ScreenCaptureManager in :feature-overlay.
 */
interface ScreenCaptureProvider {
    fun isCaptureActive(): Boolean
    fun captureScreenshot(callback: (Bitmap?) -> Unit)
}

/**
 * Registry interface for screen capture operations.
 * Allows decoupled access to screenshot functionality across modules.
 */
interface ScreenCaptureRegistry {
    fun register(provider: ScreenCaptureProvider)
    fun isCaptureActive(): Boolean
    fun captureScreenshot(callback: (Bitmap?) -> Unit)
}

/**
 * Default implementation of ScreenCaptureRegistry.
 * Manages a single ScreenCaptureProvider instance.
 */
class ScreenCaptureRegistryImpl : ScreenCaptureRegistry {
    private var provider: ScreenCaptureProvider? = null

    override fun register(provider: ScreenCaptureProvider) {
        this.provider = provider
    }

    override fun isCaptureActive(): Boolean = provider?.isCaptureActive() ?: false

    override fun captureScreenshot(callback: (Bitmap?) -> Unit) {
        provider?.captureScreenshot(callback) ?: callback(null)
    }
}