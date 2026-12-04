package vn.antcontainer.automate

import android.content.Context
import android.graphics.Bitmap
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
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.usecase.SaveTemplateUseCase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
 * IMAGE MODE ([RecorderMode.IMAGE]): on every gesture DOWN a frame
 * capture of this region is triggered immediately (BEFORE the tap
 * lands, so the crop shows the element the user is about to tap, not
 * the screen reacting to the tap). When the gesture completes as a
 * single tap, a [TemplateCropGeometry.CROP_SIZE_PX] square around the
 * touch point is cropped from that gesture's frame and — deferred
 * until the user names the macro at save time — persisted as a
 * template named "<macro> #n"; the step becomes a TapOnTemplate with
 * the crop offset, so replay finds the element wherever it moved.
 * Non-tap gestures (swipe / long press / double tap) stay coordinate
 * actions in both modes. A step whose capture or template save fails
 * falls back to TapCoordinate and is counted; the count is surfaced
 * in the completion toast + log, never silent. Crops live only in
 * memory until save, so Huỷ discards them with zero persisted
 * orphans; if the macro insert fails AFTER templates were saved,
 * those templates are deleted again.
 *
 * [destroy] only removes the control view and unregisters from the
 * hub; a recording in progress is discarded with its window (the touch
 * stream it observed is gone with the window anyway).
 */

/** How recorded taps are turned into macro steps. */
enum class RecorderMode { COORDINATE, IMAGE }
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

    // --- Image mode state (see class doc) ---

    private var mode: RecorderMode = RecorderMode.COORDINATE
    private val captureProvider = VirtualDisplayScreenCaptureProvider()

    /** Frame capture launched at the in-progress gesture's DOWN. */
    private var inFlightFrame: CompletableDeferred<Bitmap?>? = null

    /** Completed gestures' frame captures, indexed by gesture ordinal. */
    private val gestureFrames = mutableListOf<CompletableDeferred<Bitmap?>?>()

    /** One cropped template image awaiting save, for one tap step. */
    private data class PendingCrop(
        val actionIndex: Int,
        val bitmap: Bitmap,
        val offsetX: Int,
        val offsetY: Int
    )

    /** Crops awaiting the macro name; persisted as templates only at Lưu. */
    private var pendingCrops: List<PendingCrop> = emptyList()

    /** Tap steps that already fell back to coordinates at stop time. */
    private var stopFallbacks: Int = 0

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
    fun startRecording(newMode: RecorderMode = RecorderMode.COORDINATE): Boolean {
        if (isRecording()) return false
        pendingActions = null
        discardPendingImages()
        mode = newMode
        session.start(SystemClock.uptimeMillis())
        attachControlView()
        showRecordingControls()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        LaunchDiagnostics.record("AutoMateRecorder start: region=$regionId mode=$newMode")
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
        if (mode == RecorderMode.IMAGE) trackFrameForGesture(kind)
        if (kind == RecordedTouchKind.UP) updateStatus()
    }

    /**
     * Image mode frame bookkeeping, mirroring the converter's gesture
     * grouping so [gestureFrames] stays indexed by gesture ordinal:
     * DOWN launches a capture of the region's CURRENT frame (the
     * element before the tap lands) and holds it as in-flight; UP
     * commits it to the completed gesture's slot; CANCEL — or a DOWN
     * abandoning an unfinished gesture — drops it.
     */
    private fun trackFrameForGesture(kind: RecordedTouchKind) {
        when (kind) {
            RecordedTouchKind.DOWN -> {
                val deferred = CompletableDeferred<Bitmap?>()
                inFlightFrame = deferred
                try {
                    captureProvider.captureForRegion(regionId) { bitmap ->
                        deferred.complete(bitmap)
                    }
                } catch (t: Throwable) {
                    deferred.complete(null)
                }
            }
            RecordedTouchKind.UP -> {
                gestureFrames += inFlightFrame
                inFlightFrame = null
            }
            RecordedTouchKind.CANCEL -> inFlightFrame = null
            RecordedTouchKind.MOVE -> Unit
        }
    }

    /** Drops every in-memory image artifact; nothing is persisted yet at this stage. */
    private fun discardPendingImages() {
        inFlightFrame = null
        gestureFrames.clear()
        pendingCrops.forEach { runCatching { it.bitmap.recycle() } }
        pendingCrops = emptyList()
        stopFallbacks = 0
    }

    private fun stopRecording() {
        handler.removeCallbacks(ticker)
        if (mode == RecorderMode.IMAGE) {
            stopRecordingImage()
            return
        }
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

    /**
     * Image mode stop: convert, then crop a template image for every
     * single-tap step from that gesture's DOWN-time frame. Cropping is
     * async (frame captures may still be in flight); the naming card
     * appears once the crops are ready. Steps whose frame never
     * arrived or could not be cropped fall back to TapCoordinate and
     * are counted in [stopFallbacks].
     */
    private fun stopRecordingImage() {
        val result = session.stopAndConvertWithSteps()
        val framesSnapshot = gestureFrames.toList()
        gestureFrames.clear()
        inFlightFrame = null
        LaunchDiagnostics.record(
            "AutoMateRecorder stop: region=$regionId actions=${result.actions.size} " +
                "tapSteps=${result.tapSteps.size} mode=IMAGE"
        )
        if (result.actions.isEmpty()) {
            pendingActions = null
            detachControlView()
            showToast("Chưa ghi được thao tác nào")
            return
        }
        showProcessingControls()
        scope.launch {
            val crops = mutableListOf<PendingCrop>()
            var fallbacks = 0
            // Await every gesture frame once; only tap gestures get cropped.
            val frames = HashMap<Int, Bitmap?>()
            for ((index, deferred) in framesSnapshot.withIndex()) {
                frames[index] = deferred?.let {
                    withTimeoutOrNull(FRAME_AWAIT_TIMEOUT_MS) { it.await() }
                }
            }
            for (step in result.tapSteps) {
                val frame = frames[step.gestureIndex]
                val crop = frame?.let { cropForTap(it, step.x, step.y) }
                if (crop != null) {
                    crops += crop.copy(actionIndex = step.actionIndex)
                } else {
                    fallbacks++
                }
            }
            frames.values.forEach { bmp -> bmp?.let { runCatching { it.recycle() } } }
            pendingActions = result.actions
            pendingCrops = crops
            stopFallbacks = fallbacks
            showNamingControls(result.actions.size)
        }
    }

    /** Crops the tap's template square on a worker thread; null on any failure. */
    private suspend fun cropForTap(
        frame: Bitmap,
        touchX: Int,
        touchY: Int
    ): PendingCrop? = withContext(Dispatchers.Default) {
        try {
            val window = TemplateCropGeometry.computeCropWindow(
                frameWidth = frame.width,
                frameHeight = frame.height,
                touchX = touchX,
                touchY = touchY
            )
            val bitmap = Bitmap.createBitmap(
                frame, window.left, window.top, window.width, window.height
            )
            PendingCrop(
                actionIndex = -1, // replaced by the caller with the step's action index
                bitmap = bitmap,
                offsetX = window.offsetX,
                offsetY = window.offsetY
            )
        } catch (t: Throwable) {
            null
        }
    }

    private fun showProcessingControls() {
        val layout = controlView ?: return
        layout.removeAllViews()
        layout.addView(TextView(layout.context).apply {
            text = "Đang xử lý hình…"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
        })
        statusView = null
    }

    private fun cancelRecording() {
        handler.removeCallbacks(ticker)
        session.cancel()
        pendingActions = null
        // Image mode: crops were never persisted (saving is deferred
        // to Lưu), so discarding the bitmaps leaves no orphan templates.
        discardPendingImages()
        detachControlView()
        LaunchDiagnostics.record("AutoMateRecorder cancel: region=$regionId")
    }

    private fun saveRecording(name: String) {
        val baseActions = pendingActions ?: return
        pendingActions = null
        val crops = pendingCrops
        pendingCrops = emptyList()
        val captureFallbacks = stopFallbacks
        stopFallbacks = 0
        detachControlView()
        val macroName = name.trim().ifEmpty { defaultMacroName() }
        scope.launch {
            val savedTemplates = mutableListOf<hieu9779.automate.core.domain.model.Template>()
            var fallbacks = captureFallbacks
            try {
                val koin = GlobalContext.get()
                // Image mode: persist each crop as a template named
                // after the macro ("<tên> #1", "#2", … in tap order)
                // and map its step to TapOnTemplate. A failed save
                // leaves that step a TapCoordinate (counted fallback).
                val assignments = HashMap<Int, RecordedTemplateAssignment>()
                if (crops.isNotEmpty()) {
                    val saveTemplate = koin.get<SaveTemplateUseCase>()
                    for ((index, crop) in crops.withIndex()) {
                        try {
                            val template = saveTemplate(
                                name = "$macroName #${index + 1}",
                                bitmap = crop.bitmap,
                                groupId = null
                            )
                            savedTemplates += template
                            assignments[crop.actionIndex] = RecordedTemplateAssignment(
                                templateId = template.id,
                                offsetX = crop.offsetX,
                                offsetY = crop.offsetY
                            )
                        } catch (t: Throwable) {
                            fallbacks++
                        }
                    }
                }
                val actions = RecordedTapImageMapper.applyTemplateSteps(baseActions, assignments)
                val repo = koin.get<MacroRepository>()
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
                        "actions=${actions.size} templates=${savedTemplates.size} " +
                        "fallbacks=$fallbacks name=$macroName"
                )
                if (fallbacks > 0) {
                    showToast(
                        "Đã lưu macro — $fallbacks bước không chụp được hình, giữ theo tọa độ"
                    )
                }
                AutoMateRecorderHub.publishSavedMacro(regionId, macro.id)
                onSavedShowStudio()
            } catch (t: Throwable) {
                // The macro did not land: remove any templates already
                // saved for it so they don't leak as orphans.
                if (savedTemplates.isNotEmpty()) {
                    runCatching {
                        val templateRepo = GlobalContext.get().get<TemplateRepository>()
                        savedTemplates.forEach { templateRepo.deleteTemplate(it) }
                    }
                }
                LaunchDiagnostics.record(
                    "AutoMateRecorder save failed: region=$regionId; ${t.javaClass.simpleName}"
                )
                showToast("Không lưu được bản ghi")
            } finally {
                crops.forEach { runCatching { it.bitmap.recycle() } }
            }
        }
    }

    fun destroy() {
        handler.removeCallbacks(ticker)
        session.cancel()
        pendingActions = null
        discardPendingImages()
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

        /** How long stop waits for a gesture's DOWN-time frame capture to land. */
        const val FRAME_AWAIT_TIMEOUT_MS = 1_500L
    }
}
