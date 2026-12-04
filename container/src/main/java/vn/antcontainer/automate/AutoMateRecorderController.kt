package vn.antcontainer.automate

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.repository.MacroRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.OverlayDisplayContext

/**
 * Per-region touch recorder for one Virtual Display window, patterned
 * after [VirtualDisplayAutoMateController]: one instance per window,
 * bound to that window's regionId, fed observe-only by the window's
 * texture-touch hook (see VirtualDisplayWindowGestures.Host
 * .onTextureTouchEvent — the hook only READS the event after the
 * window has it; the user's touches flow to the game exactly as
 * before, recorded or not).
 *
 * While recording, a small floating control lives in the window's
 * AutoMate overlay container (the same container that hosts the
 * in-window Studio and the execution control): a status line
 * (elapsed + completed-gesture count) and a Dừng button. It is built
 * from plain Views, NOT Compose, on purpose: the window's Compose
 * lifecycle owners are the Studio's, and they pause while the Studio
 * is hidden (the 087e4af frame-clock lesson) — a plain view does not
 * depend on that clock at all, so the control can never freeze.
 *
 * On Dừng, the recorded gestures are converted; with at least one
 * action the control swaps to a name card (default "Bản ghi HH:mm")
 * and Lưu inserts a NEW macro through the MacroRepository, publishes
 * it to [AutoMateRecorderHub] (the re-shown embedded Studio opens it
 * in the Builder) and asks [onSavedShowStudio] to bring the Studio
 * back. Zero recorded actions saves nothing and just reports so.
 *
 * [destroy] only removes the control view and unregisters from the
 * hub; a recording in progress is discarded with its window (the touch
 * stream it observed is gone with the window anyway).
 */
class AutoMateRecorderController(
    private val context: Context,
    private val regionId: Int,
    private val onSavedShowStudio: () -> Unit
) {
    private val session = RecorderSession()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private var container: FrameLayout? = null
    private var controlView: LinearLayout? = null
    private var statusView: TextView? = null

    /** Actions awaiting a name after Dừng; null outside the naming phase. */
    private var pendingActions: List<MacroAction>? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (session.phase != RecorderSession.Phase.RECORDING) return
            updateStatus()
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun isRecording(): Boolean = session.phase == RecorderSession.Phase.RECORDING

    /** The hosting window hands over its AutoMate overlay container (may change / go away). */
    fun setContainer(newContainer: FrameLayout?) {
        if (container === newContainer) return
        detachControlView()
        container = newContainer
        if (isRecording() || pendingActions != null) attachControlView()
    }

    /**
     * Starts recording. Returns false when a recording is already in
     * progress for this region (the Studio entry point reports it).
     */
    fun startRecording(): Boolean {
        if (isRecording()) return false
        pendingActions = null
        session.start(SystemClock.uptimeMillis())
        attachControlView()
        showRecordingControls()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        LaunchDiagnostics.record("AutoMateRecorder start: region=$regionId")
        return true
    }

    /**
     * Observe-only touch feed from the hosting window. [actionMasked]
     * is MotionEvent's masked action; [normX]/[normY] are the touch
     * position normalized to the texture area; the VD frame size
     * ([frameWidth]×[frameHeight]) converts them into the VD pixel
     * space the executor's actions use. The FIRST pointer only is
     * recorded (v1: single-finger gestures); other pointers are
     * ignored, and nothing here ever consumes or alters the event.
     */
    fun onTextureTouchObserved(
        actionMasked: Int,
        pointerIndex: Int,
        normX: Float,
        normY: Float,
        eventTimeMs: Long,
        frameWidth: Int,
        frameHeight: Int
    ) {
        if (!isRecording() || pointerIndex != 0) return
        val kind = when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> RecordedTouchKind.DOWN
            MotionEvent.ACTION_MOVE -> RecordedTouchKind.MOVE
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> RecordedTouchKind.UP
            MotionEvent.ACTION_CANCEL -> RecordedTouchKind.CANCEL
            else -> return
        }
        if (frameWidth <= 0 || frameHeight <= 0) return
        val x = (normX.coerceIn(0f, 1f) * (frameWidth - 1)).toInt()
        val y = (normY.coerceIn(0f, 1f) * (frameHeight - 1)).toInt()
        session.onTouch(RecordedTouchEvent(kind, eventTimeMs, x, y))
        if (kind == RecordedTouchKind.UP) updateStatus()
    }

    private fun stopRecording() {
        handler.removeCallbacks(ticker)
        val actions = session.stopAndConvert()
        LaunchDiagnostics.record(
            "AutoMateRecorder stop: region=$regionId actions=${actions.size}"
        )
        if (actions.isEmpty()) {
            pendingActions = null
            detachControlView()
            showToast("Chưa ghi được thao tác nào")
            return
        }
        pendingActions = actions
        showNamingControls(actions.size)
    }

    private fun cancelRecording() {
        handler.removeCallbacks(ticker)
        session.cancel()
        pendingActions = null
        detachControlView()
        LaunchDiagnostics.record("AutoMateRecorder cancel: region=$regionId")
    }

    private fun saveRecording(name: String) {
        val actions = pendingActions ?: return
        pendingActions = null
        detachControlView()
        val macroName = name.trim().ifEmpty { defaultMacroName() }
        scope.launch {
            try {
                val repo = GlobalContext.get().get<MacroRepository>()
                val now = System.currentTimeMillis()
                val macro = Macro(
                    id = UUID.randomUUID().toString(),
                    name = macroName,
                    actions = actions,
                    isEnabled = true,
                    createdAt = now,
                    updatedAt = now
                )
                repo.insertMacro(macro)
                LaunchDiagnostics.record(
                    "AutoMateRecorder saved macro: region=$regionId id=${macro.id} " +
                        "actions=${actions.size} name=$macroName"
                )
                AutoMateRecorderHub.publishSavedMacro(regionId, macro.id)
                onSavedShowStudio()
            } catch (t: Throwable) {
                LaunchDiagnostics.record(
                    "AutoMateRecorder save failed: region=$regionId; ${t.javaClass.simpleName}"
                )
                showToast("Không lưu được bản ghi")
            }
        }
    }

    fun destroy() {
        handler.removeCallbacks(ticker)
        session.cancel()
        pendingActions = null
        detachControlView()
        container = null
        scope.cancel()
    }

    // --- Floating control (plain Views; see the class doc for why) ---

    private fun attachControlView() {
        val host = container ?: return
        if (controlView?.parent === host) return
        detachControlView()
        val density = host.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)
        val layout = LinearLayout(host.context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 26, 26, 46))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#2E2E4A"))
            }
            elevation = dp(6).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        }
        controlView = layout
        host.addView(layout)
    }

    private fun detachControlView() {
        (controlView?.parent as? ViewGroup)?.removeView(controlView)
        controlView = null
        statusView = null
    }

    private fun showRecordingControls() {
        val layout = controlView ?: return
        layout.removeAllViews()
        val density = layout.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)
        val status = TextView(layout.context).apply {
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
        }
        statusView = status
        layout.addView(status)
        val row = LinearLayout(layout.context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        row.addView(Button(layout.context).apply {
            text = "Dừng"
            setOnClickListener { stopRecording() }
        })
        row.addView(Button(layout.context).apply {
            text = "Huỷ"
            setOnClickListener { cancelRecording() }
        })
        layout.addView(row)
        updateStatus()
    }

    private fun showNamingControls(actionCount: Int) {
        val layout = controlView ?: run {
            // Container went away between Dừng and naming (window
            // switch): keep the actions pending and re-attach.
            attachControlView()
            controlView ?: return
        }
        layout.removeAllViews()
        val density = layout.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)
        layout.addView(TextView(layout.context).apply {
            text = "Đã ghi $actionCount thao tác — đặt tên macro:"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
        })
        val nameInput = EditText(layout.context).apply {
            setText(defaultMacroName())
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            hint = "Tên macro"
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                dp(220), LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(6), 0, 0) }
        }
        layout.addView(nameInput)
        val row = LinearLayout(layout.context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        row.addView(Button(layout.context).apply {
            text = "Lưu"
            setOnClickListener { saveRecording(nameInput.text?.toString().orEmpty()) }
        })
        row.addView(Button(layout.context).apply {
            text = "Huỷ"
            setOnClickListener { cancelRecording() }
        })
        layout.addView(row)
        statusView = null
    }

    private fun updateStatus() {
        val status = statusView ?: return
        val elapsedMs = (SystemClock.uptimeMillis() - session.startedAtMs).coerceAtLeast(0)
        val seconds = elapsedMs / 1000
        status.text = String.format(
            Locale.US, "⏺ Đang ghi %02d:%02d · %d thao tác",
            seconds / 60, seconds % 60, session.gestureCount
        )
    }

    private fun defaultMacroName(): String =
        "Bản ghi " + SimpleDateFormat("HH:mm", Locale.US).format(Date())

    private fun showToast(message: String) {
        try {
            OverlayDisplayContext.showToast(context, message, Toast.LENGTH_SHORT)
        } catch (t: Throwable) {
            LaunchDiagnostics.record(
                "AutoMateRecorder toast failed: region=$regionId; ${t.javaClass.simpleName}"
            )
        }
    }

    private companion object {
        const val TICK_MS = 500L
    }
}
