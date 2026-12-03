package hieu9779.automate.feature.execution.debug

import android.content.Context
import android.content.Intent
import hieu9779.automate.core.domain.service.DebugOverlayController

/**
 * Implementation of DebugOverlayController that controls the DebugOverlayService.
 * 
 * This allows other modules (like :feature-settings) to toggle the debug overlay
 * without directly depending on the service class.
 */
class DebugOverlayControllerImpl(
    private val context: Context
) : DebugOverlayController {
    
    override fun show() {
        val intent = Intent(context, DebugOverlayService::class.java).apply {
            action = DebugOverlayService.ACTION_SHOW
        }
        context.startService(intent)
    }
    
    override fun hide() {
        val intent = Intent(context, DebugOverlayService::class.java).apply {
            action = DebugOverlayService.ACTION_HIDE
        }
        context.startService(intent)
    }
}
