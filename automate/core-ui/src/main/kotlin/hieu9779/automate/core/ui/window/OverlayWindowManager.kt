package hieu9779.automate.core.ui.window

import android.content.Context
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import timber.log.Timber
import kotlin.math.abs

class OverlayWindowManager(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefsName: String = "overlay_prefs"
) {
    private var overlayParams: WindowManager.LayoutParams? = null
    private var overlayView: View? = null
    
    // Trash View
    private var trashView: View? = null
    private var trashIconView: View? = null
    private var trashParams: WindowManager.LayoutParams? = null
    private var isTrashVisible = false
    
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }

    fun setTrashView(view: View, iconView: View? = null) {
        trashView = view
        trashIconView = iconView ?: view
        trashParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
    }

    private fun showTrash() {
        if (trashView != null && !isTrashVisible) {
            try {
                windowManager.addView(trashView, trashParams)
                isTrashVisible = true
            } catch (e: Exception) {
                Timber.e(e, "Failed to show trash view")
            }
        }
    }

    private fun hideTrash() {
        if (trashView != null && isTrashVisible) {
            try {
                windowManager.removeView(trashView)
                isTrashVisible = false
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide trash view")
            }
        }
    }

    private fun isOverTrash(x: Int, y: Int, viewWidth: Int, viewHeight: Int): Boolean {
        if (!isTrashVisible || trashView == null) return false
        
        // Simple check: is the center of the view in the bottom 15% of the screen?
        val screenHeight = context.resources.displayMetrics.heightPixels
        val viewCenterY = y + viewHeight / 2
        
        return viewCenterY > screenHeight * 0.85
    }

    fun addView(view: View, x: Int? = null, y: Int? = null, isCentered: Boolean = false) {
        if (overlayView != null) {
            Timber.w("Overlay view already added")
            return
        }
        
        overlayView = view
        overlayParams = createLayoutParams(x ?: getSavedX(), y ?: getSavedY())
        
        if (isCentered) {
            overlayParams?.gravity = Gravity.CENTER
            overlayParams?.x = 0
            overlayParams?.y = 0
        }

        try {
            windowManager.addView(view, overlayParams)
            Timber.d("Overlay view added to WindowManager")
        } catch (e: Exception) {
            Timber.e(e, "Failed to add overlay view")
        }
    }

    fun removeView() {
        overlayView?.let {
            try {
                windowManager.removeView(it)
                Timber.d("Overlay view removed from WindowManager")
            } catch (e: Exception) {
                Timber.e(e, "Failed to remove overlay view")
            }
            overlayView = null
            overlayParams = null
        }
    }

    fun updateViewLayout() {
        if (overlayView != null && overlayParams != null) {
            windowManager.updateViewLayout(overlayView, overlayParams)
        }
    }

    fun setFullScreen(isFullScreen: Boolean) {
        overlayParams?.let { params ->
            if (isFullScreen) {
                params.width = WindowManager.LayoutParams.MATCH_PARENT
                params.height = WindowManager.LayoutParams.MATCH_PARENT
                params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                // Reset position for fullscreen
                params.x = 0
                params.y = 0
            } else {
                params.width = WindowManager.LayoutParams.WRAP_CONTENT
                params.height = WindowManager.LayoutParams.WRAP_CONTENT
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                // Restore saved position
                params.x = getSavedX()
                params.y = getSavedY()
            }
            updateViewLayout()
        }
    }

    fun setInputMode(enableInput: Boolean) {
        overlayParams?.let { params ->
            if (enableInput) {
                // Remove FLAG_NOT_FOCUSABLE to allow keyboard input
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            } else {
                // Add FLAG_NOT_FOCUSABLE back
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            }
            updateViewLayout()
        }
    }

    private fun createLayoutParams(x: Int, y: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or 
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or 
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT // Better performance than RGBA_8888
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    fun setCentered(isCentered: Boolean) {
        overlayParams?.let { params ->
            if (isCentered) {
                params.gravity = Gravity.CENTER
                params.x = 0
                params.y = 0
            } else {
                params.gravity = Gravity.TOP or Gravity.START
                params.x = getSavedX()
                params.y = getSavedY()
            }
            updateViewLayout()
        }
    }

    fun makeDraggable(view: View, onClick: () -> Unit = {}, onDismiss: () -> Unit = {}) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false
        val touchSlop = 10

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = overlayParams?.x ?: 0
                    initialY = overlayParams?.y ?: 0
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    showTrash()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - initialTouchX
                    val deltaY = event.rawY - initialTouchY
                    
                    if (abs(deltaX) > touchSlop || abs(deltaY) > touchSlop) {
                        isDragging = true
                    }
                    
                    if (isDragging) {
                        overlayParams?.x = initialX + deltaX.toInt()
                        overlayParams?.y = initialY + deltaY.toInt()
                        updateViewLayout()
                        
                        // Check intersection with trash
                        if (isOverTrash(overlayParams!!.x, overlayParams!!.y, view.width, view.height)) {
                            view.alpha = 0.5f // Dim view to indicate deletion
                            trashIconView?.animate()?.scaleX(1.2f)?.scaleY(1.2f)?.setDuration(100)?.start()
                        } else {
                            view.alpha = 1.0f
                            trashIconView?.animate()?.scaleX(1.0f)?.scaleY(1.0f)?.setDuration(100)?.start()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val wasOverTrash = isDragging && isOverTrash(overlayParams!!.x, overlayParams!!.y, view.width, view.height)
                    
                    hideTrash()
                    view.alpha = 1.0f
                    trashIconView?.scaleX = 1.0f
                    trashIconView?.scaleY = 1.0f
                    
                    if (isDragging) {
                        if (wasOverTrash) {
                            onDismiss()
                        } else {
                            snapToEdge()
                            savePosition()
                        }
                    } else {
                        onClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun move(deltaX: Int, deltaY: Int) {
        overlayParams?.let {
            it.x += deltaX
            it.y += deltaY
            updateViewLayout()
        }
    }

    fun snapToEdge() {
        val displayMetrics = context.resources.displayMetrics
        val screenWidth = displayMetrics.widthPixels
        val currentX = overlayParams?.x ?: 0
        val viewWidth = overlayView?.width ?: 0
        
        val targetX = if (currentX < screenWidth / 2) {
            0
        } else {
            screenWidth - viewWidth
        }
        
        overlayParams?.x = targetX
        updateViewLayout()
    }

    fun savePosition() {
        overlayParams?.let { params ->
            prefs.edit()
                .putInt("overlay_x", params.x)
                .putInt("overlay_y", params.y)
                .apply()
        }
    }

    private fun getSavedX(): Int = prefs.getInt("overlay_x", 0)
    private fun getSavedY(): Int = prefs.getInt("overlay_y", 100)

    fun updateLayout(width: Int, height: Int) {
        overlayParams?.let { params ->
            params.width = width
            params.height = height
            try {
                windowManager.updateViewLayout(overlayView, params)
            } catch (e: Exception) {
                Timber.e(e, "Failed to update overlay layout")
            }
        }
    }

    fun getWindowX(): Int {
        return overlayParams?.x ?: 0
    }

    fun getWindowY(): Int {
        return overlayParams?.y ?: 0
    }

    fun setLayoutNoLimits(enabled: Boolean) {
        overlayParams?.let { params ->
            if (enabled) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            } else {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
            }
            updateViewLayout()
        }
    }

    enum class WindowMode {
        COLLAPSED,
        EXPANDED
    }

    fun setWindowMode(mode: WindowMode) {
        overlayParams?.let { params ->
            when (mode) {
                WindowMode.COLLAPSED -> {
                    params.width = WindowManager.LayoutParams.WRAP_CONTENT
                    params.height = WindowManager.LayoutParams.WRAP_CONTENT
                    params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                    params.gravity = Gravity.TOP or Gravity.START
                    params.x = getSavedX()
                    params.y = getSavedY()
                }
                WindowMode.EXPANDED -> {
                    // Expanded mode for dialog input
                    params.width = WindowManager.LayoutParams.MATCH_PARENT
                    params.height = WindowManager.LayoutParams.WRAP_CONTENT
                    // Allow focus for input
                    params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                            WindowManager.LayoutParams.FLAG_DIM_BEHIND
                    params.dimAmount = 0.5f
                    params.gravity = Gravity.CENTER
                    params.x = 0
                    params.y = 0
                }
            }
            updateViewLayout()
        }
    }
}
