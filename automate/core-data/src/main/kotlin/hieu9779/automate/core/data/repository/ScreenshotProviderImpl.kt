package hieu9779.automate.core.data.repository

import android.graphics.Bitmap
import android.util.Log
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Implementation of ScreenshotProvider that captures screenshots from the device screen.
 * 
 * This implementation bridges the domain layer's ScreenshotProvider interface with
 * the actual screen capture functionality provided by ScreenCaptureService.
 * 
 * Uses a callback-based approach with suspendCancellableCoroutine to convert
 * the async callback to a suspend function.
 */
class ScreenshotProviderImpl(
    private val captureCallback: ((Bitmap?) -> Unit) -> Unit,
    private val isAvailableCheck: () -> Boolean
) : ScreenshotProvider {

    override suspend fun capture(): ByteArray? = suspendCancellableCoroutine { continuation ->
        try {
            captureCallback { bitmap ->
                if (bitmap != null) {
                    val byteArray = bitmapToByteArray(bitmap)
                    // Note: Don't recycle here - the callback owner manages the bitmap lifecycle
                    continuation.resume(byteArray)
                } else {
                    Log.w(TAG, "Screenshot capture returned null bitmap")
                    continuation.resume(null)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during screenshot capture", e)
            continuation.resume(null)
        }
    }

    override fun isAvailable(): Boolean = isAvailableCheck()

    /**
     * Convert Bitmap to compressed PNG byte array.
     * PNG is used for lossless quality which is important for template matching.
     */
    private fun bitmapToByteArray(bitmap: Bitmap): ByteArray {
        return ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
    }

    companion object {
        private const val TAG = "ScreenshotProviderImpl"
        
        /**
         * Create a ScreenshotProviderImpl from a static Bitmap.
         * Useful for template images stored in files.
         */
        fun fromBitmap(bitmap: Bitmap): ScreenshotProvider {
            return object : ScreenshotProvider {
                override suspend fun capture(): ByteArray {
                    return ByteArrayOutputStream().use { stream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        stream.toByteArray()
                    }
                }

                override fun isAvailable(): Boolean = true
            }
        }

        /**
         * Create a ScreenshotProviderImpl from raw byte array.
         * Useful when image data is already in byte form.
         */
        fun fromByteArray(bytes: ByteArray): ScreenshotProvider {
            return object : ScreenshotProvider {
                override suspend fun capture(): ByteArray = bytes
                override fun isAvailable(): Boolean = true
            }
        }
    }
}
