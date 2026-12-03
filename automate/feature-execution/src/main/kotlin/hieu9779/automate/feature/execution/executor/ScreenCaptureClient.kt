package hieu9779.automate.feature.execution.executor

import android.graphics.Bitmap
import hieu9779.automate.core.detection.capture.ScreenCaptureRegistry
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

interface ScreenCaptureClient {
    suspend fun captureScreen(): Bitmap?
}

/**
 * Real implementation of ScreenCaptureClient that uses ScreenCaptureRegistry.
 * 
 * @param screenCaptureRegistry Injected registry for screen capture operations
 */
class RealScreenCaptureClient(
    private val screenCaptureRegistry: ScreenCaptureRegistry
) : ScreenCaptureClient {
    
    override suspend fun captureScreen(): Bitmap? {
        if (!screenCaptureRegistry.isCaptureActive()) {
            return null
        }
        
        return suspendCoroutine { continuation ->
            screenCaptureRegistry.captureScreenshot { bitmap ->
                continuation.resume(bitmap)
            }
        }
    }
}
