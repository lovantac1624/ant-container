package hieu9779.automate.feature.execution.gesture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Path
import android.view.accessibility.AccessibilityNodeInfo
import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.feature.execution.service.AccessibilityHostBridge
import kotlinx.coroutines.delay
import timber.log.Timber

class AccessibilityGestureDispatcher : GestureDispatcher {
    
    companion object {
        /** Max retry attempts when a gesture is cancelled by the system */
        private const val GESTURE_MAX_RETRIES = 3
        /** Delay between retries in ms — gives the system time to settle */
        private const val GESTURE_RETRY_DELAY_MS = 150L
    }
    
    override suspend fun isAvailable(): Boolean {
        return AccessibilityHostBridge.isConnected()
    }
    
    override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }
        
        // Ensure coordinates are positive
        val safeX = x.coerceAtLeast(0)
        val safeY = y.coerceAtLeast(0)
        
        val path = Path().apply {
            moveTo(safeX.toFloat(), safeY.toFloat())
        }
        
        val gestureBuilder = GestureDescription.Builder()
        val strokeDescription = GestureDescription.StrokeDescription(
            path,
            0,
            durationMs
        )
        gestureBuilder.addStroke(strokeDescription)
        
        val gesture = gestureBuilder.build()
        
        Timber.d("Dispatching tap at ($safeX, $safeY) duration=${durationMs}ms")
        
        return dispatchWithRetry(service, gesture, "tap($safeX,$safeY)")
    }
    
    override suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long
    ): Boolean {
        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }
        
        val path = Path().apply {
            moveTo(startX.toFloat(), startY.toFloat())
            lineTo(endX.toFloat(), endY.toFloat())
        }
        
        val gestureBuilder = GestureDescription.Builder()
        val strokeDescription = GestureDescription.StrokeDescription(
            path,
            0,
            durationMs
        )
        gestureBuilder.addStroke(strokeDescription)
        
        val gesture = gestureBuilder.build()
        
        Timber.d("Dispatching swipe from ($startX, $startY) to ($endX, $endY) duration=${durationMs}ms")
        
        return dispatchWithRetry(service, gesture, "swipe($startX,$startY)->($endX,$endY)")
    }

    override suspend fun swipePath(waypoints: List<Pair<Int, Int>>, durationMs: Long): Boolean {
        if (waypoints.size < 2) {
            Timber.w("swipePath requires at least 2 waypoints, got ${waypoints.size}")
            return false
        }

        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }

        val safeDuration = durationMs.coerceAtLeast(50L)

        val path = Path().apply {
            val first = waypoints.first()
            moveTo(first.first.toFloat().coerceAtLeast(0f), first.second.toFloat().coerceAtLeast(0f))
            for (i in 1 until waypoints.size) {
                val wp = waypoints[i]
                lineTo(wp.first.toFloat().coerceAtLeast(0f), wp.second.toFloat().coerceAtLeast(0f))
            }
        }

        val gestureBuilder = GestureDescription.Builder()
        val strokeDescription = GestureDescription.StrokeDescription(path, 0, safeDuration)
        gestureBuilder.addStroke(strokeDescription)
        val gesture = gestureBuilder.build()

        Timber.d("Dispatching swipePath with ${waypoints.size} waypoints, duration=${safeDuration}ms")
        return dispatchWithRetry(service, gesture, "swipePath(${waypoints.size}pts)")
    }

    override suspend fun back(): Boolean {
        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }

        Timber.d("Dispatching BACK action")
        // Global actions rarely fail, but retry anyway for consistency
        for (attempt in 1..GESTURE_MAX_RETRIES) {
            val success = service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            if (success) return true
            Timber.w("BACK action failed (attempt $attempt/$GESTURE_MAX_RETRIES)")
            if (attempt < GESTURE_MAX_RETRIES) delay(GESTURE_RETRY_DELAY_MS)
        }
        return false
    }

    /**
     * Standalone key dispatch. Accessibility services cannot inject raw key
     * events, so keys map to the closest supported mechanism:
     * - BACK / HOME / RECENTS: the matching GLOBAL_ACTION_* (same path GoBack uses)
     * - ENTER: ACTION_IME_ENTER on the focused input node (API 30+)
     * - VOLUME_UP / VOLUME_DOWN: AudioManager stream-volume adjustment
     */
    override suspend fun pressKey(key: hieu9779.automate.core.domain.model.PressKey): Boolean {
        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }
        return when (key) {
            hieu9779.automate.core.domain.model.PressKey.BACK ->
                performGlobalActionWithRetry(service, AccessibilityService.GLOBAL_ACTION_BACK, "BACK")
            hieu9779.automate.core.domain.model.PressKey.HOME ->
                performGlobalActionWithRetry(service, AccessibilityService.GLOBAL_ACTION_HOME, "HOME")
            hieu9779.automate.core.domain.model.PressKey.RECENTS ->
                performGlobalActionWithRetry(service, AccessibilityService.GLOBAL_ACTION_RECENTS, "RECENTS")
            hieu9779.automate.core.domain.model.PressKey.ENTER -> {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                    Timber.w("pressKey ENTER: ACTION_IME_ENTER requires API 30+")
                    false
                } else {
                    val rootNode = service.rootInActiveWindow
                    val focusedNode = rootNode?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    if (focusedNode == null) {
                        Timber.w("pressKey ENTER: no focused input field")
                        rootNode?.recycle()
                        false
                    } else {
                        try {
                            focusedNode.performAction(
                                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                            )
                        } finally {
                            focusedNode.recycle()
                            if (rootNode != null && rootNode !== focusedNode) rootNode.recycle()
                        }
                    }
                }
            }
            hieu9779.automate.core.domain.model.PressKey.VOLUME_UP,
            hieu9779.automate.core.domain.model.PressKey.VOLUME_DOWN -> {
                val audioManager = service.getSystemService(android.media.AudioManager::class.java)
                if (audioManager == null) {
                    false
                } else {
                    val direction = if (key == hieu9779.automate.core.domain.model.PressKey.VOLUME_UP) {
                        android.media.AudioManager.ADJUST_RAISE
                    } else {
                        android.media.AudioManager.ADJUST_LOWER
                    }
                    audioManager.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        direction,
                        0
                    )
                    true
                }
            }
        }
    }

    private suspend fun performGlobalActionWithRetry(
        service: AccessibilityService,
        globalAction: Int,
        label: String
    ): Boolean {
        for (attempt in 1..GESTURE_MAX_RETRIES) {
            if (service.performGlobalAction(globalAction)) return true
            Timber.w("$label global action failed (attempt $attempt/$GESTURE_MAX_RETRIES)")
            if (attempt < GESTURE_MAX_RETRIES) delay(GESTURE_RETRY_DELAY_MS)
        }
        return false
    }

    override suspend fun pasteFromClipboard(text: String): Boolean {
        val service = AccessibilityHostBridge.getInstance()
        if (service == null) {
            Timber.e("AccessibilityService not connected")
            return false
        }

        val rootNode = service.rootInActiveWindow
        val focusedNode = rootNode?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focusedNode == null) {
            Timber.w("pasteFromClipboard: no focused input field")
            rootNode?.recycle()
            return false
        }

        val clipboardManager = service.getSystemService(ClipboardManager::class.java)
        val clipData = ClipData.newPlainText("automate_paste", text)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            clipData.description.extras = android.os.PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboardManager.setPrimaryClip(clipData)

        return try {
            val pasted = focusedNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (!pasted) {
                Timber.w("pasteFromClipboard: ACTION_PASTE rejected by focused node")
            }
            pasted
        } finally {
            focusedNode.recycle()
            // Recycle root node only if it's not the same reference as focusedNode
            if (rootNode != null && rootNode !== focusedNode) {
                rootNode.recycle()
            }
        }
    }

    /**
     * Dispatch a gesture with automatic retry on cancellation.
     * Android may cancel gestures when the system is busy, another gesture is in progress,
     * or the overlay is intercepting touches. A short retry usually succeeds.
     */
    private suspend fun dispatchWithRetry(
        service: AccessibilityService,
        gesture: GestureDescription,
        label: String
    ): Boolean {
        for (attempt in 1..GESTURE_MAX_RETRIES) {
            val success = AccessibilityHostBridge.dispatchGestureSuspend(service, gesture)
            if (success) return true
            Timber.w("Gesture cancelled: $label (attempt $attempt/$GESTURE_MAX_RETRIES)")
            if (attempt < GESTURE_MAX_RETRIES) {
                delay(GESTURE_RETRY_DELAY_MS)
            }
        }
        Timber.e("Gesture failed after $GESTURE_MAX_RETRIES retries: $label")
        return false
    }
}
