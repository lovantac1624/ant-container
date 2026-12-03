package hieu9779.automate.core.detection.util

import android.graphics.Bitmap
import hieu9779.automate.core.detection.NativeVision
import hieu9779.automate.core.detection.model.GrayImage
import timber.log.Timber
import kotlin.math.min

/**
 * Optimizes images for template matching operations.
 *
 * @param maxDetectionResolution Maximum dimension (width or height) for detection.
 *        Larger images will be downscaled to improve performance.
 */
class ImageOptimizer(
    private val maxDetectionResolution: Int = DEFAULT_MAX_DIMENSION
) {

    companion object {
        const val DEFAULT_MAX_DIMENSION = 1000
    }

    data class OptimizationResult(
        val image: GrayImage,
        val scaleFactor: Float
    )

    /**
     * Optimizes a screen capture for template matching.
     * Converts to grayscale and downscales if necessary.
     */
    fun optimizeScreenCapture(
        bitmap: Bitmap,
        applyCLAHE: Boolean = false,
        applyBlur: Boolean = true
    ): OptimizationResult {
        Timber.d("OPTIMIZER: optimizeScreenCapture called with applyCLAHE=$applyCLAHE, applyBlur=$applyBlur")
        val original = BitmapUtils.toGrayscaleImage(bitmap, applyCLAHE, applyBlur)

        val width = original.width
        val height = original.height
        val maxDimension = maxDetectionResolution.toDouble()

        if (width <= maxDimension && height <= maxDimension) {
            return OptimizationResult(original, 1.0f)
        }

        val scale = min(maxDimension / width, maxDimension / height)
        val newWidth = (width * scale).toInt().coerceAtLeast(1)
        val newHeight = (height * scale).toInt().coerceAtLeast(1)

        val resized = NativeVision.resizeGrayscale(original, newWidth, newHeight)
        return OptimizationResult(resized, scale.toFloat())
    }

    /**
     * Resizes a cached template [GrayImage] by the given scale factor.
     */
    fun resizeTemplate(templateImage: GrayImage, scaleFactor: Float): GrayImage {
        if (scaleFactor == 1.0f) {
            return templateImage
        }

        val newWidth = (templateImage.width * scaleFactor).toInt().coerceAtLeast(1)
        val newHeight = (templateImage.height * scaleFactor).toInt().coerceAtLeast(1)

        return NativeVision.resizeGrayscale(templateImage, newWidth, newHeight)
    }
}
