package vn.antcontainer.automate

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.sqrt

/**
 * The floating 🤖 button INSIDE one machine's Virtual Display area: the
 * entry point of the in-window AutoMate Studio ([AutoMateStudioWindow]).
 * It floats at the bottom-right of the VD area (draggable within the
 * window), is always present while the window lives, and its ring color
 * mirrors this region's runner state (grey idle, green running, amber
 * queued/paused) so a live instance is visible even with the Studio
 * closed. Tapping it toggles the Studio window. Pure UI: it owns no
 * engine, and destroying it never stops a running macro.
 */
class AutoMateStudioButton(
    context: Context,
    private val regionId: Int,
    private val onTap: () -> Unit
) {
    enum class Ring { IDLE, RUNNING, QUEUED, PAUSED }

    companion object {
        /**
         * Pure mapping from a region's runner status to the button ring.
         * Kept static and Android-free so it is JVM-unit-testable.
         */
        fun ringStateFor(status: AutoMateInstanceRegistry.Status?): Ring = when (status?.state) {
            AutoMateInstanceRegistry.State.RUNNING -> Ring.RUNNING
            AutoMateInstanceRegistry.State.QUEUED -> Ring.QUEUED
            AutoMateInstanceRegistry.State.PAUSED -> Ring.PAUSED
            else -> Ring.IDLE
        }
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)

    val view: TextView = buildButton(context)
    private var container: FrameLayout? = null
    private var studioOpen = false

    private fun buildButton(context: Context): TextView {
        val size = dp(46)
        return TextView(context).apply {
            text = "🤖"
            textSize = 20f
            gravity = Gravity.CENTER
            contentDescription = "Mở Studio AutoMate của máy $regionId"
            layoutParams = FrameLayout.LayoutParams(
                size, size, Gravity.BOTTOM or Gravity.END
            ).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) }
            background = circleBackground(Ring.IDLE)
            setOnTouchListener(dragOrTapListener)
        }
    }

    private fun circleBackground(ring: Ring) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(242, 30, 41, 59))
        setStroke(
            dp(2),
            Color.parseColor(
                when (ring) {
                    Ring.RUNNING -> "#10B981"
                    Ring.QUEUED, Ring.PAUSED -> "#F59E0B"
                    Ring.IDLE -> "#64748B"
                }
            )
        )
    }

    /** The hosting window hands over the overlay container (shared with the Studio window). */
    fun setContainer(newContainer: FrameLayout?) {
        if (container === newContainer) return
        (view.parent as? ViewGroup)?.removeView(view)
        container = newContainer
        if (newContainer != null) {
            newContainer.addView(view)
            newContainer.visibility = View.VISIBLE
            applyVisibility()
        }
    }

    /** Updates the ring from the region's latest runner status. */
    fun render(status: AutoMateInstanceRegistry.Status?) {
        view.background = circleBackground(ringStateFor(status))
    }

    /** While the Studio window is open it covers the button; hide the button. */
    fun setStudioOpen(open: Boolean) {
        studioOpen = open
        applyVisibility()
    }

    private fun applyVisibility() {
        view.visibility = if (studioOpen) View.GONE else View.VISIBLE
    }

    /** Detaches the button (host window closing). Never stops a macro. */
    fun destroy() {
        (view.parent as? ViewGroup)?.removeView(view)
        container = null
    }

    /**
     * Tap = toggle the Studio window; drag (past touch slop) = move the
     * button, clamped so it always stays fully inside the VD area. The
     * button's home position is the bottom-right corner (translation 0).
     */
    private val dragOrTapListener = object : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startTx = 0f
        private var startTy = 0f
        private var dragging = false
        private val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTx = v.translationX
                    startTy = v.translationY
                    dragging = false
                    v.isPressed = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && sqrt(dx * dx + dy * dy) > touchSlop) {
                        dragging = true
                        v.isPressed = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        val parent = v.parent as? View
                        val pw = parent?.width ?: 0
                        val ph = parent?.height ?: 0
                        var tx = startTx + dx
                        var ty = startTy + dy
                        if (pw > 0 && ph > 0) {
                            val margin = dp(10)
                            tx = tx.coerceIn(
                                -(pw - v.width - margin).toFloat(), margin.toFloat()
                            )
                            ty = ty.coerceIn(
                                -(ph - v.height - margin).toFloat(), margin.toFloat()
                            )
                        }
                        v.translationX = tx
                        v.translationY = ty
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!dragging) {
                        v.performClick()
                        onTap()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return false
        }
    }
}
