package hieu9779.automate.core.ui.util

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Utility object for screen size calculations.
 * Centralizes screen dimension logic that was previously duplicated across modules.
 */
object ScreenSizeUtils {

    @Volatile
    var screenSizeOverride: (() -> Point?)? = null

    @Volatile
    var overlayPointToTarget: ((x: Int, y: Int, context: Context) -> Pair<Int, Int>)? = null

    fun mapOverlayPointToTarget(x: Int, y: Int, context: Context): Pair<Int, Int> {
        return overlayPointToTarget?.invoke(x, y, context) ?: Pair(x, y)
    }

    /**
     * Get the real screen size including system bars.
     * This is the physical screen dimensions, not the usable area.
     *
     * @param context Android context to access WindowManager
     * @return Point containing (width, height) in pixels
     */
    fun getRealScreenSize(context: Context): Point {
        screenSizeOverride?.invoke()?.let { override ->
            if (override.x > 0 && override.y > 0) {
                return Point().apply {
                    x = override.x
                    y = override.y
                }
            }
        }
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val point = Point()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            point.set(bounds.width(), bounds.height())
        } else {
            @Suppress("DEPRECATION")
            val display = windowManager.defaultDisplay
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
            point.set(metrics.widthPixels, metrics.heightPixels)
        }
        
        return point
    }

    /**
     * Calculate scale factors to convert from bitmap coordinates to screen coordinates.
     *
     * @param bitmapWidth Width of the source bitmap
     * @param bitmapHeight Height of the source bitmap
     * @param context Android context to get screen size
     * @return Pair of (scaleX, scaleY) factors
     */
    fun getScaleFactors(bitmapWidth: Int, bitmapHeight: Int, context: Context): Pair<Float, Float> {
        val screenSize = getRealScreenSize(context)
        val scaleX = bitmapWidth.toFloat() / screenSize.x
        val scaleY = bitmapHeight.toFloat() / screenSize.y
        return Pair(scaleX, scaleY)
    }

    /**
     * Calculate scale factors to convert from screen coordinates to bitmap coordinates.
     * Inverse of getScaleFactors.
     *
     * @param bitmapWidth Width of the target bitmap
     * @param bitmapHeight Height of the target bitmap
     * @param context Android context to get screen size
     * @return Pair of (scaleX, scaleY) factors for screen-to-bitmap conversion
     */
    fun getScreenToBitmapScaleFactors(bitmapWidth: Int, bitmapHeight: Int, context: Context): Pair<Float, Float> {
        val screenSize = getRealScreenSize(context)
        val scaleX = screenSize.x.toFloat() / bitmapWidth
        val scaleY = screenSize.y.toFloat() / bitmapHeight
        return Pair(scaleX, scaleY)
    }
    
    /**
     * Scale a Region from screen coordinates to bitmap coordinates.
     * Use this when you have a region picked on screen and need to apply it to a captured bitmap.
     *
     * @param region The region in screen coordinates
     * @param bitmapWidth Width of the target bitmap
     * @param bitmapHeight Height of the target bitmap
     * @param context Android context to get screen size
     * @return Region scaled to bitmap coordinates
     */
    fun scaleRegionToBitmap(
        region: hieu9779.automate.core.domain.model.Region,
        bitmapWidth: Int,
        bitmapHeight: Int,
        context: Context
    ): hieu9779.automate.core.domain.model.Region {
        val screenSize = getRealScreenSize(context)
        val scaleX = bitmapWidth.toFloat() / screenSize.x
        val scaleY = bitmapHeight.toFloat() / screenSize.y
        return hieu9779.automate.core.domain.model.Region(
            x = (region.x * scaleX).toInt(),
            y = (region.y * scaleY).toInt(),
            width = (region.width * scaleX).toInt(),
            height = (region.height * scaleY).toInt()
        )
    }

    // ==================== CROSS-DEVICE SCALING ====================
    // Functions for scaling coordinates when macros are run on different device resolutions
    // Example: macro created on phone (1280x2560) running on LDPlayer (720x1280)

    /**
     * Scale a Region from source device screen coordinates to current device screen coordinates.
     * Use this when running macros that were created on a device with different resolution.
     *
     * @param region The region in source device screen coordinates
     * @param sourceScreenWidth Width of the source device screen (where macro was created)
     * @param sourceScreenHeight Height of the source device screen
     * @param context Android context to get current screen size
     * @return Region scaled to current device screen coordinates, or original if source is null
     */
    fun scaleRegionForDevice(
        region: hieu9779.automate.core.domain.model.Region,
        sourceScreenWidth: Int?,
        sourceScreenHeight: Int?,
        context: Context
    ): hieu9779.automate.core.domain.model.Region {
        // If no source resolution, return original (backward compatibility)
        if (sourceScreenWidth == null || sourceScreenHeight == null || 
            sourceScreenWidth <= 0 || sourceScreenHeight <= 0) {
            return region
        }
        
        val currentSize = getRealScreenSize(context)
        
        // If same resolution, no scaling needed
        if (sourceScreenWidth == currentSize.x && sourceScreenHeight == currentSize.y) {
            return region
        }
        
        val scaleX = currentSize.x.toFloat() / sourceScreenWidth
        val scaleY = currentSize.y.toFloat() / sourceScreenHeight
        
        return hieu9779.automate.core.domain.model.Region(
            x = (region.x * scaleX).toInt().coerceAtLeast(0),
            y = (region.y * scaleY).toInt().coerceAtLeast(0),
            width = (region.width * scaleX).toInt().coerceAtLeast(1),
            height = (region.height * scaleY).toInt().coerceAtLeast(1)
        )
    }

    /**
     * Scale x,y coordinates from source device to current device.
     * Use for scaling tap/click coordinates.
     *
     * @param x X coordinate in source device screen
     * @param y Y coordinate in source device screen
     * @param sourceScreenWidth Width of source device screen
     * @param sourceScreenHeight Height of source device screen
     * @param context Android context to get current screen size
     * @return Pair of (scaledX, scaledY), or original if source is null
     */
    fun scaleCoordinatesForDevice(
        x: Int,
        y: Int,
        sourceScreenWidth: Int?,
        sourceScreenHeight: Int?,
        context: Context
    ): Pair<Int, Int> {
        if (sourceScreenWidth == null || sourceScreenHeight == null ||
            sourceScreenWidth <= 0 || sourceScreenHeight <= 0) {
            return Pair(x, y)
        }
        
        val currentSize = getRealScreenSize(context)
        
        if (sourceScreenWidth == currentSize.x && sourceScreenHeight == currentSize.y) {
            return Pair(x, y)
        }
        
        val scaleX = currentSize.x.toFloat() / sourceScreenWidth
        val scaleY = currentSize.y.toFloat() / sourceScreenHeight
        
        return Pair(
            (x * scaleX).toInt().coerceIn(0, currentSize.x),
            (y * scaleY).toInt().coerceIn(0, currentSize.y)
        )
    }

    /**
     * Scale a Region from source device coordinates directly to bitmap coordinates.
     * Combines cross-device scaling with bitmap scaling in one operation.
     * 
     * Flow: source screen → current screen → bitmap
     *
     * @param region The region in source device screen coordinates
     * @param sourceScreenWidth Width of source device screen
     * @param sourceScreenHeight Height of source device screen
     * @param bitmapWidth Width of current bitmap
     * @param bitmapHeight Height of current bitmap
     * @param context Android context to get current screen size
     * @return Region scaled to bitmap coordinates with bounds validation
     */
    fun scaleRegionForDeviceToBitmap(
        region: hieu9779.automate.core.domain.model.Region,
        sourceScreenWidth: Int?,
        sourceScreenHeight: Int?,
        bitmapWidth: Int,
        bitmapHeight: Int,
        context: Context
    ): hieu9779.automate.core.domain.model.Region {
        // First: scale from source device to current device screen
        val scaledToCurrentScreen = scaleRegionForDevice(
            region, sourceScreenWidth, sourceScreenHeight, context
        )
        
        // Second: scale from current screen to bitmap
        val screenSize = getRealScreenSize(context)
        val bitmapScaleX = bitmapWidth.toFloat() / screenSize.x
        val bitmapScaleY = bitmapHeight.toFloat() / screenSize.y
        
        val scaledX = (scaledToCurrentScreen.x * bitmapScaleX).toInt().coerceIn(0, bitmapWidth - 1)
        val scaledY = (scaledToCurrentScreen.y * bitmapScaleY).toInt().coerceIn(0, bitmapHeight - 1)
        val scaledWidth = (scaledToCurrentScreen.width * bitmapScaleX).toInt()
            .coerceIn(1, bitmapWidth - scaledX)
        val scaledHeight = (scaledToCurrentScreen.height * bitmapScaleY).toInt()
            .coerceIn(1, bitmapHeight - scaledY)
        
        return hieu9779.automate.core.domain.model.Region(
            x = scaledX,
            y = scaledY,
            width = scaledWidth,
            height = scaledHeight
        )
    }
}
