package hieu9779.automate.feature.execution.debug

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.debug.DebugStateManager
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import timber.log.Timber

class DebugOverlayHelper(
    private val context: Context,
    private val debugStateManager: DebugStateManager
) {

    fun showSearchRegion(roi: Region?, screenWidth: Int = 0, screenHeight: Int = 0) {
        if (!debugStateManager.isDebugModeEnabled.value) return
        
        try {
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            // If ROI is null, it means full screen search
            val rect = if (roi != null) {
                // ROI is in percentage (0.0 - 1.0)
                Rect(
                    (roi.x * screenSize.x).toInt(),
                    (roi.y * screenSize.y).toInt(),
                    ((roi.x + roi.width) * screenSize.x).toInt(),
                    ((roi.y + roi.height) * screenSize.y).toInt()
                )
            } else {
                Rect(0, 0, screenSize.x, screenSize.y)
            }

            val intent = Intent(context, DebugOverlayService::class.java).apply {
                action = DebugOverlayService.ACTION_SHOW_SEARCH_REGION
                putExtra(DebugOverlayService.EXTRA_X, rect.left)
                putExtra(DebugOverlayService.EXTRA_Y, rect.top)
                putExtra(DebugOverlayService.EXTRA_WIDTH, rect.width())
                putExtra(DebugOverlayService.EXTRA_HEIGHT, rect.height())
            }
            context.startService(intent)
        } catch (e: Exception) {
            Timber.w(e, "Failed to show search region overlay")
        }
    }

    fun showMatch(
        matchRect: Rect, 
        confidence: Float, 
        screenBitmapWidth: Int, 
        screenBitmapHeight: Int,
        isAction: Boolean
    ) {
        if (!debugStateManager.isDebugModeEnabled.value) return

        try {
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val scaleX = screenSize.x.toFloat() / screenBitmapWidth
            val scaleY = screenSize.y.toFloat() / screenBitmapHeight

            val scaledRect = Rect(
                (matchRect.left * scaleX).toInt(),
                (matchRect.top * scaleY).toInt(),
                (matchRect.right * scaleX).toInt(),
                (matchRect.bottom * scaleY).toInt()
            )

            val color = if (isAction) Color.GREEN else Color.BLUE

            val intent = Intent(context, DebugOverlayService::class.java).apply {
                action = DebugOverlayService.ACTION_HIGHLIGHT_REGION
                putExtra(DebugOverlayService.EXTRA_X, scaledRect.left)
                putExtra(DebugOverlayService.EXTRA_Y, scaledRect.top)
                putExtra(DebugOverlayService.EXTRA_WIDTH, scaledRect.width())
                putExtra(DebugOverlayService.EXTRA_HEIGHT, scaledRect.height())
                putExtra(DebugOverlayService.EXTRA_CONFIDENCE, confidence)
                putExtra(DebugOverlayService.EXTRA_COLOR, color)
            }
            context.startService(intent)
        } catch (e: Exception) {
            Timber.w(e, "Failed to show match overlay")
        }
    }
    
    /**
     * Show a "not found" indicator in debug overlay.
     */
    fun showNotFound() {
        if (!debugStateManager.isDebugModeEnabled.value) return
        
        try {
            val intent = Intent(context, DebugOverlayService::class.java).apply {
                action = DebugOverlayService.ACTION_SHOW_NOT_FOUND
            }
            context.startService(intent)
        } catch (e: Exception) {
            Timber.w(e, "Failed to show not found overlay")
        }
    }
}
