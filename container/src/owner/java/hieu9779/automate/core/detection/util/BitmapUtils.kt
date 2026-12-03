package hieu9779.automate.core.detection.util

import android.graphics.Bitmap
import hieu9779.automate.core.detection.NativeVision
import hieu9779.automate.core.detection.model.GrayImage
import timber.log.Timber

object BitmapUtils {

    /**
     * Converts an Android Bitmap to a grayscale [GrayImage].
     *
     * @param applyEnhancement If true, applies min-max histogram normalization to standardize
     *        brightness/contrast across display settings.
     * @param applyBlur If true, applies a 3x3 Gaussian blur to smooth font rendering differences.
     */
    fun toGrayscaleImage(
        bitmap: Bitmap,
        applyEnhancement: Boolean = false,
        applyBlur: Boolean = false
    ): GrayImage {
        Timber.d(
            "GRAYSCALE_BITMAP: ${bitmap.width}x${bitmap.height}, blur=$applyBlur, enhance=$applyEnhancement"
        )
        return NativeVision.bitmapToGrayscale(
            bitmap = bitmap,
            applyNormalization = applyEnhancement,
            applyBlur = applyBlur
        )
    }

    /**
     * Safely recycles a bitmap if it's not null and not already recycled.
     */
    fun recycle(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}
