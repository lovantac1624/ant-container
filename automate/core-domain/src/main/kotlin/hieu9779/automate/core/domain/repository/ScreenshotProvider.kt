package hieu9779.automate.core.domain.repository

/**
 * Interface for providing screenshots without exposing Android Bitmap in the domain layer.
 * 
 * This abstraction allows lazy evaluation of screenshots - the actual capture
 * happens only when capture() is called, not when the provider is created.
 * 
 * Implementations should handle:
 * - MediaProjection screen capture
 * - Converting Bitmap to ByteArray (PNG/JPEG format)
 * - Proper resource cleanup
 */
interface ScreenshotProvider {
    /**
     * Capture the current screen and return as compressed image bytes.
     * 
     * @return ByteArray of the screenshot in PNG/JPEG format, or null if capture fails
     */
    suspend fun capture(): ByteArray?
    
    /**
     * Check if screenshot capture is currently available.
     * 
     * @return true if screen capture permission is granted and service is running
     */
    fun isAvailable(): Boolean
}
