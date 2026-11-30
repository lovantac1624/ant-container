package com.xepgach

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import vn.antcontainer.R

/**
 * Manages the floating control widget and emergency Pause/Exit overlay for [XepGachSession].
 */
internal class XepGachFloatingPanel(
    private val context: Context,
    private val host: XepGachHost,
    private val versionName: String,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onStartClicked()
        fun onTogglePlayMode()
        fun onToggleOneShotMode()
        fun onToggleCalibration()
        fun onMoveCalibration(dx: Float, dy: Float)
        fun onSaveCalibration()
        fun onCancelCalibration()
        fun onStopClicked(source: String)
        fun onExitClicked(source: String)
    }

    var floatingView: View? = null
        private set
    var emergencyView: View? = null
        private set

    private var statusText: TextView? = null
    private var controlDetailsView: View? = null
    private var controlToggleButton: Button? = null
    private var boardEditButton: Button? = null
    private var boardCalibrationPanel: View? = null
    private var playModeButton: Button? = null
    private var oneShotModeButton: Button? = null

    @SuppressLint("ClickableViewAccessibility")
    fun createViews(autoDragMode: Boolean, blindOneShotMode: Boolean = false) {
        floatingView = LayoutInflater.from(context)
            .inflate(R.layout.xepgach_floating_widget, FrameLayout(context), false)
        statusText = floatingView?.findViewById(R.id.txt_status)
        floatingView?.findViewById<TextView>(R.id.txt_version)?.text =
            "XG\nv${versionName.substringBefore('-')}"
        controlDetailsView = floatingView?.findViewById(R.id.control_details)
        controlToggleButton = floatingView?.findViewById(R.id.btn_toggle_panel)
        boardEditButton = floatingView?.findViewById(R.id.btn_edit_board)
        boardCalibrationPanel = floatingView?.findViewById(R.id.board_calibration_panel)
        playModeButton = floatingView?.findViewById(R.id.btn_play_mode)
        oneShotModeButton = floatingView?.findViewById(R.id.btn_one_shot_mode)

        refreshPlayModeButton(autoDragMode)
        refreshOneShotModeButton(blindOneShotMode)
        setControlDetailsExpanded(false)
        updateStatus("Sẵn sàng")

        bindFloatingButtons()
        bindFloatingDragHandle()
        createEmergencyControl()
    }

    private fun bindFloatingButtons() {
        floatingView?.findViewById<Button>(R.id.btn_start)?.setOnClickListener {
            callbacks.onStartClicked()
        }
        controlToggleButton?.setOnClickListener {
            val expanded = controlDetailsView?.visibility != View.VISIBLE
            setControlDetailsExpanded(expanded)
        }
        playModeButton?.setOnClickListener {
            callbacks.onTogglePlayMode()
        }
        oneShotModeButton?.setOnClickListener {
            callbacks.onToggleOneShotMode()
        }
        boardEditButton?.setOnClickListener {
            callbacks.onToggleCalibration()
        }
        floatingView?.findViewById<Button>(R.id.btn_board_up)?.setOnClickListener {
            callbacks.onMoveCalibration(0f, -1f)
        }
        floatingView?.findViewById<Button>(R.id.btn_board_down)?.setOnClickListener {
            callbacks.onMoveCalibration(0f, 1f)
        }
        floatingView?.findViewById<Button>(R.id.btn_board_left)?.setOnClickListener {
            callbacks.onMoveCalibration(-1f, 0f)
        }
        floatingView?.findViewById<Button>(R.id.btn_board_right)?.setOnClickListener {
            callbacks.onMoveCalibration(1f, 0f)
        }
        floatingView?.findViewById<Button>(R.id.btn_board_save)?.setOnClickListener {
            callbacks.onSaveCalibration()
        }
        floatingView?.findViewById<Button>(R.id.btn_board_cancel)?.setOnClickListener {
            callbacks.onCancelCalibration()
        }
        floatingView?.findViewById<Button>(R.id.btn_stop)?.setOnClickListener {
            callbacks.onStopClicked("floating_stop")
        }
        floatingView?.findViewById<Button>(R.id.btn_exit)?.setOnClickListener {
            callbacks.onExitClicked("floating_exit")
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindFloatingDragHandle() {
        val floatingPrefs = context.getSharedPreferences(
            "xepgach_floating_control_v26_${host.sessionId}",
            Context.MODE_PRIVATE
        )
        val defaultX = if (host.usesEmbeddedContainer) 4 else 8
        val defaultY = if (host.usesEmbeddedContainer) 4 else 72
        var floatingX = floatingPrefs.getInt("x", defaultX)
        var floatingY = floatingPrefs.getInt("y", defaultY)

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val dragTouchListener = object : View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var initialX = 0
            private var initialY = 0
            private var dragging = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        val root = floatingView
                        if (host.usesEmbeddedContainer && root != null) {
                            floatingX = host.currentFloatingX(root)
                            floatingY = host.currentFloatingY(root)
                        }
                        initialX = floatingX
                        initialY = floatingY
                        dragging = false
                        v.isPressed = true
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!dragging && (dx * dx + dy * dy) > touchSlop * touchSlop) {
                            dragging = true
                            v.isPressed = false
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (dragging) {
                            val bounds = host.uiBounds()
                            val root = floatingView
                            val viewW = if (root != null) host.floatingVisualWidth(root) else 0
                            val viewH = if (root != null) host.floatingVisualHeight(root) else 0
                            val maxX = (bounds.width() - viewW).coerceAtLeast(0)
                            val maxY = (bounds.height() - viewH).coerceAtLeast(0)
                            floatingX = (initialX + dx.toInt()).coerceIn(0, maxX)
                            floatingY = (initialY + dy.toInt()).coerceIn(0, maxY)
                            if (root != null) {
                                host.updateFloatingViewPosition(root, floatingX, floatingY)
                            }
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP -> {
                        v.isPressed = false
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) {
                            val editor = floatingPrefs.edit()
                                .putInt("x", floatingX)
                                .putInt("y", floatingY)
                            val root = floatingView
                            if (host.usesEmbeddedContainer && root != null) {
                                val bounds = host.uiBounds()
                                val rx = XepGachFloatingScalePolicy.anchorFromPosition(
                                    floatingX,
                                    bounds.width(),
                                    host.floatingVisualWidth(root)
                                )
                                val ry = XepGachFloatingScalePolicy.anchorFromPosition(
                                    floatingY,
                                    bounds.height(),
                                    host.floatingVisualHeight(root)
                                )
                                editor.putFloat("rx", rx).putFloat("ry", ry)
                            }
                            editor.apply()
                        } else {
                            v.performClick()
                        }
                        dragging = false
                        return true
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        dragging = false
                        return true
                    }
                }
                return false
            }
        }

        floatingView?.findViewById<TextView>(R.id.txt_drag_handle)?.setOnTouchListener(dragTouchListener)
        statusText?.setOnTouchListener(dragTouchListener)

        floatingView?.let { view ->
            if (host.usesEmbeddedContainer && floatingPrefs.contains("rx") && floatingPrefs.contains("ry")) {
                val savedRx = floatingPrefs.getFloat("rx", 0f).coerceIn(0f, 1f)
                val savedRy = floatingPrefs.getFloat("ry", 0f).coerceIn(0f, 1f)
                host.updateFloatingNormalizedPosition(view, savedRx, savedRy)
            } else {
                host.updateFloatingViewPosition(view, floatingX, floatingY)
            }
            if (!host.usesEmbeddedContainer) {
                view.post {
                    val bounds = host.uiBounds()
                    val maxX = (bounds.width() - view.width).coerceAtLeast(0)
                    val maxY = (bounds.height() - view.height).coerceAtLeast(0)
                    val newX = floatingX.coerceIn(0, maxX)
                    val newY = floatingY.coerceIn(0, maxY)
                    if (newX != floatingX || newY != floatingY) {
                        floatingX = newX
                        floatingY = newY
                        host.updateFloatingViewPosition(view, newX, newY)
                    }
                }
            }
        }
    }

    private fun createEmergencyControl() {
        emergencyView = LayoutInflater.from(context)
            .inflate(R.layout.xepgach_emergency_control, FrameLayout(context), false)

        emergencyView?.findViewById<Button>(R.id.btn_emergency_stop)?.setOnClickListener {
            callbacks.onStopClicked("emergency_overlay")
        }
        emergencyView?.findViewById<Button>(R.id.btn_emergency_exit)?.setOnClickListener {
            callbacks.onExitClicked("emergency_overlay")
        }
        emergencyView?.visibility = View.GONE
    }

    fun updateStatus(message: String) {
        statusText?.post { statusText?.text = message }
    }

    fun setControlDetailsExpanded(expanded: Boolean) {
        controlDetailsView?.visibility = if (expanded) View.VISIBLE else View.GONE
        controlToggleButton?.text = if (expanded) "⌃" else "⋮"
    }

    fun refreshPlayModeButton(autoDragMode: Boolean) {
        playModeButton?.text =
            if (autoDragMode) "Chế độ: Full Auto" else "Chế độ: Gợi ý"
        playModeButton?.setBackgroundColor(
            if (autoDragMode) Color.rgb(156, 39, 176) else Color.rgb(0, 121, 107)
        )
    }

    fun refreshOneShotModeButton(blindOneShotMode: Boolean) {
        oneShotModeButton?.text =
            if (blindOneShotMode) "1-Shot: Nhả mù (M2)" else "1-Shot: An toàn (M1)"
        oneShotModeButton?.setBackgroundColor(
            if (blindOneShotMode) Color.rgb(230, 81, 0) else Color.rgb(21, 101, 192)
        )
    }

    fun setCalibrationUi(editing: Boolean) {
        boardCalibrationPanel?.visibility = if (editing) View.VISIBLE else View.GONE
        boardEditButton?.text = if (editing) "Đang sửa" else "Sửa 9x9"
    }

    fun clearRefs() {
        emergencyView = null
        floatingView = null
        statusText = null
        controlDetailsView = null
        controlToggleButton = null
        boardEditButton = null
        boardCalibrationPanel = null
        playModeButton = null
        oneShotModeButton = null
    }
}
