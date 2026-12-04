package vn.antcontainer.automate

import hieu9779.automate.core.domain.model.MacroAction
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android-free recording buffer for ONE region: collects the observed
 * touch events of a recording in progress and converts them to macro
 * actions on stop. Kept separate from the Android controller so the
 * buffering/counting rules are JVM-unit-testable.
 *
 * Threading: events arrive on the main thread (the VD window's touch
 * listener), stops happen on the main thread too, but every method is
 * synchronized anyway — cheap insurance against a future caller.
 */
class RecorderSession {

    enum class Phase { IDLE, RECORDING }

    private val lock = Any()
    private val events = mutableListOf<RecordedTouchEvent>()
    private var completedGestures = 0

    var phase: Phase = Phase.IDLE
        private set

    var startedAtMs: Long = 0L
        private set

    /** Number of COMPLETED gestures (DOWN..UP pairs) recorded so far. */
    val gestureCount: Int get() = synchronized(lock) { completedGestures }

    fun start(nowMs: Long) {
        synchronized(lock) {
            events.clear()
            completedGestures = 0
            startedAtMs = nowMs
            phase = Phase.RECORDING
        }
    }

    /** Observe-only feed: appends one event while recording. Never alters the touch. */
    fun onTouch(event: RecordedTouchEvent) {
        synchronized(lock) {
            if (phase != Phase.RECORDING) return
            events += event
            if (event.kind == RecordedTouchKind.UP) completedGestures++
        }
    }

    /**
     * Ends the recording and converts the buffered events. Returns an
     * empty list when nothing usable was recorded (the caller must not
     * save an empty macro in that case).
     */
    fun stopAndConvert(): List<MacroAction> = stopAndConvertWithSteps().actions

    /**
     * Same as [stopAndConvert] but also returns the converter's
     * tap-step index (image mode: which action came from which
     * gesture, and where it tapped).
     */
    fun stopAndConvertWithSteps(): RecordedGestureConverter.ConversionResult {
        val snapshot = synchronized(lock) {
            phase = Phase.IDLE
            val copy = events.toList()
            events.clear()
            completedGestures = 0
            copy
        }
        return RecordedGestureConverter.convertWithSteps(snapshot)
    }

    /** Ends the recording, discarding everything captured. */
    fun cancel() {
        synchronized(lock) {
            phase = Phase.IDLE
            events.clear()
            completedGestures = 0
        }
    }
}

/**
 * Process-wide access point between the per-window recorder controllers
 * (which own the capture + the in-window control) and the embedded
 * Studio content (which owns the "Ghi thao tác" entry point and the
 * navigation that opens a freshly saved macro in the Builder).
 *
 * Registration mirrors [AutoMateOverlayHostRegistry]: one controller
 * per region (a region is shown by exactly one window at a time), and
 * unregistration is instance-checked so a dying window never removes
 * its successor's registration.
 *
 * STANDALONE (non-VD) MODE IS DELIBERATELY NOT SUPPORTED: outside a VD
 * window there is no honest observe-only touch path — an Android
 * overlay window cannot watch touches delivered to other apps without
 * intercepting them, and the accessibility layer can only DISPATCH
 * gestures, not observe them. Recording there would require
 * intercept-and-replay, which would alter the user's touches; the
 * recorder therefore exists only where the app itself owns the touch
 * stream (its own VD windows).
 */
object AutoMateRecorderHub {

    private val controllers = ConcurrentHashMap<Int, AutoMateRecorderController>()

    fun register(regionId: Int, controller: AutoMateRecorderController) {
        controllers[regionId] = controller
    }

    fun unregister(regionId: Int, controller: AutoMateRecorderController) {
        controllers.remove(regionId, controller)
    }

    fun controllerFor(regionId: Int): AutoMateRecorderController? = controllers[regionId]

    /**
     * The last macro saved from a recording: (regionId, macroId).
     * Published by the recorder controller after the insert lands; the
     * embedded Studio for that region collects it, opens the macro in
     * the Builder, and consumes it via [consumeSavedMacro].
     */
    private val _savedMacro = MutableStateFlow<Pair<Int, String>?>(null)
    val savedMacro: StateFlow<Pair<Int, String>?> = _savedMacro.asStateFlow()

    fun publishSavedMacro(regionId: Int, macroId: String) {
        _savedMacro.value = regionId to macroId
    }

    fun consumeSavedMacro(regionId: Int, macroId: String) {
        val current = _savedMacro.value
        if (current != null && current.first == regionId && current.second == macroId) {
            _savedMacro.value = null
        }
    }
}
