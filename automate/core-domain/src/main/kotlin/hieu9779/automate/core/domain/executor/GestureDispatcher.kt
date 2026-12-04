package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.PressKey

/**
 * Interface for dispatching gestures to the system
 */
interface GestureDispatcher {
    
    /**
     * Check if gesture dispatching is available
     */
    suspend fun isAvailable(): Boolean
    
    /**
     * Dispatch a tap gesture at the specified coordinates
     * 
     * @param x The x coordinate in pixels
     * @param y The y coordinate in pixels
     * @param durationMs The tap duration (default 50ms)
     * @return true if gesture completed successfully
     */
    suspend fun tap(x: Int, y: Int, durationMs: Long = 50): Boolean
    
    /**
     * Dispatch a swipe gesture
     * 
     * @param startX Starting x coordinate
     * @param startY Starting y coordinate
     * @param endX Ending x coordinate
     * @param endY Ending y coordinate
     * @param durationMs Swipe duration (default 300ms)
     * @return true if gesture completed successfully
     */
    suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long = 300
    ): Boolean

    /**
     * Dispatch a back button press
     * 
     * @return true if action completed successfully
     */
    suspend fun back(): Boolean

    /**
     * Dispatch a multi-point swipe path gesture
     *
     * @param waypoints Ordered list of absolute pixel coordinates (x, y) defining the path
     * @param durationMs Total gesture duration in milliseconds (min 50)
     * @return true if gesture completed successfully
     */
    suspend fun swipePath(waypoints: List<Pair<Int, Int>>, durationMs: Long = 300): Boolean

    /**
     * Write [text] to the system clipboard, then paste it into the currently
     * focused editable field by invoking ACTION_PASTE on the focused
     * accessibility node.
     *
     * @param text The text to paste
     * @return true if a focused editable field accepted the paste
     */
    suspend fun pasteFromClipboard(text: String): Boolean

    /**
     * Dispatch a hardware/system key press.
     *
     * Embedded Virtual Display dispatchers route this through the region's
     * touch bridge (`sendKeyEvent`) or ADB `keyevent -d <displayId>`, so all
     * keys work per-region. The standalone accessibility dispatcher maps
     * BACK/HOME/RECENTS to global actions, ENTER to the focused field's IME
     * action, and volume keys to AudioManager. Default returns false for
     * dispatchers that cannot send keys.
     */
    suspend fun pressKey(key: PressKey): Boolean = false
}
