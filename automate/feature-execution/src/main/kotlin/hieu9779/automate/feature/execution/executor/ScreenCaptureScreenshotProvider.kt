package hieu9779.automate.feature.execution.executor

import android.graphics.Bitmap
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import java.io.ByteArrayOutputStream

/**
 * Implementation of ScreenshotProvider that wraps ScreenCaptureClient.
 * Converts Bitmap to ByteArray (PNG format) for domain layer compatibility.
 */
class ScreenCaptureScreenshotProvider(
    private val screenCaptureClient: ScreenCaptureClient
) : ScreenshotProvider {
    
    override suspend fun capture(): ByteArray? {
        val bitmap = screenCaptureClient.captureScreen() ?: return null
        
        return try {
            ByteArrayOutputStream().use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                stream.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }
    
    override fun isAvailable(): Boolean {
        // ScreenCaptureClient checks MediaProjection availability internally
        return true
    }
}
