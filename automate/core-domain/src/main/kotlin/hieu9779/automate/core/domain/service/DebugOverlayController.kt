package hieu9779.automate.core.domain.service

/**
 * Controller interface for debug overlay service operations.
 * 
 * Allows feature modules to toggle debug overlay visibility without
 * depending directly on the concrete service implementation.
 * 
 * Implementation should be provided by :feature-execution module.
 */
interface DebugOverlayController {
    
    /**
     * Show the debug overlay on screen.
     * Will start the debug overlay service if not already running.
     */
    fun show()
    
    /**
     * Hide the debug overlay from screen.
     * Will stop the debug overlay service.
     */
    fun hide()
}
