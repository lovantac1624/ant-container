package vn.antcontainer.automate

import android.widget.FrameLayout
import androidx.compose.ui.unit.Density
import hieu9779.automate.core.ui.window.OverlayHostProvider
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * The per-region in-app overlay hosts: regionId → the overlay container
 * of that region's currently live Virtual Display window
 * (vdAutoMateOverlay in the windowed host, rfAutoMateOverlay in the
 * fullscreen activity — the same containers that host the in-window
 * Studio). Fed by [VirtualDisplayAutoMateController.setPanelContainer]
 * / [VirtualDisplayAutoMateController.destroy] and installed as
 * [hieu9779.automate.core.ui.window.OverlayHosts.provider] by
 * [AutoMateHostBridge], so the vendored ExecutionOverlayService can
 * host a run's floating control inside the run's own machine window
 * instead of the system overlay.
 *
 * One container per region: a region is shown by exactly one window at
 * a time, and a registration replaces the previous one (windowed ↔
 * fullscreen switches recreate the controller and re-register).
 * Registrations are weak — a window that dies without unregistering
 * can never leak, and its stale container simply stops being returned
 * once collected. Listeners are notified synchronously on the calling
 * (main) thread.
 *
 * The registry also forwards the hosted overlay's focus need (the
 * variable panel asking for a focusable window so its text fields can
 * open the soft keyboard) to the window that registered the region's
 * container, remembering the last value so a recreated window replays
 * it on subscription.
 *
 * It also tracks hosted-control PRESENCE per region: whether an
 * [hieu9779.automate.core.ui.window.OverlayWindowManager] currently
 * holds a host-change listener for the region, which happens exactly
 * while a run's execution control has selected that region's window
 * as its host (the manager is the only addListener caller). Presence
 * matters because the hosting window's view-tree lifecycle owner is
 * the Studio's (see AutoMateStudioWindow): pausing it for a hidden
 * Studio also pauses the window recomposer's composition frame
 * clock, which freezes every animation of any OTHER composition in
 * the window — the hosted control's expanding strip never grew, so
 * its Play button never appeared. Windows subscribe to presence to
 * keep their owners running while a control is hosted.
 */
object AutoMateOverlayHostRegistry : OverlayHostProvider {

    private val containers = ConcurrentHashMap<Int, WeakReference<FrameLayout>>()
    private val listeners = ConcurrentHashMap<Int, MutableSet<() -> Unit>>()
    private val focusListeners = ConcurrentHashMap<Int, MutableSet<(Boolean) -> Unit>>()
    private val controlListeners = ConcurrentHashMap<Int, MutableSet<(Boolean) -> Unit>>()

    /** Last focus need published per region, replayed to late-registering windows. */
    private val focusNeededStates = ConcurrentHashMap<Int, Boolean>()

    /** Last hosted-control presence per region, replayed to late-registering windows. */
    private val controlPresentStates = ConcurrentHashMap<Int, Boolean>()

    /** Called by the per-window controller when its window hands over its overlay container. */
    fun register(regionId: Int, container: FrameLayout) {
        containers[regionId] = WeakReference(container)
        notifyListeners(regionId)
    }

    /**
     * Called when a window goes away. Removes the registration ONLY if
     * it still points at [container] — a newer window for the same
     * region (a windowed↔fullscreen switch creates the new host before
     * the old one is destroyed) must not lose its registration to the
     * old host's teardown.
     */
    fun unregister(regionId: Int, container: FrameLayout) {
        val current = containers[regionId]
        if (current != null && current.get() === container) {
            containers.remove(regionId, current)
            notifyListeners(regionId)
        }
    }

    override fun containerFor(regionId: Int): FrameLayout? =
        containers[regionId]?.get()

    override fun addListener(regionId: Int, listener: () -> Unit) {
        listeners.computeIfAbsent(regionId) {
            ConcurrentHashMap.newKeySet()
        }.add(listener)
        updateControlPresence(regionId)
    }

    override fun removeListener(regionId: Int, listener: () -> Unit) {
        listeners[regionId]?.remove(listener)
        updateControlPresence(regionId)
    }

    /**
     * Recomputes whether a run's execution control is currently
     * hosted for [regionId] (an OverlayWindowManager holds a
     * host-change listener for it) and, on a transition, remembers
     * the value and forwards it to the region's presence subscribers.
     */
    private fun updateControlPresence(regionId: Int) {
        val present = listeners[regionId]?.isNotEmpty() == true
        val previous = controlPresentStates.put(regionId, present)
        if (previous == present) return
        // Recorded in the app diagnostics log so a field check can
        // follow the frame-clock chain end to end: this transition is
        // what keeps the hosting window's lifecycle owners running
        // (or lets them pause) while its Studio is hidden.
        vn.antcontainer.LaunchDiagnostics.record(
            "AutoMateVD hosted control presence: region=$regionId present=$present"
        )
        // Copy: a listener may unregister itself while being notified.
        controlListeners[regionId]?.toList()?.forEach { it(present) }
    }

    /**
     * Subscribes [listener] to the hosted-control presence of
     * [regionId] and immediately replays the last known value (false
     * when no control was ever hosted): a window created while a
     * run's control is already hosted must keep its lifecycle owners
     * running from the start, not wait for the next transition.
     */
    fun addControlPresentListener(regionId: Int, listener: (Boolean) -> Unit) {
        controlListeners.computeIfAbsent(regionId) {
            ConcurrentHashMap.newKeySet()
        }.add(listener)
        listener(controlPresentStates[regionId] ?: false)
    }

    fun removeControlPresentListener(regionId: Int, listener: (Boolean) -> Unit) {
        controlListeners[regionId]?.remove(listener)
    }

    /**
     * The VD-proportional density factor for a container [widthPx]
     * wide — the exact [studioVdDensity] math the in-window Studio
     * composes with (the VD's 360dp logical canvas), so the execution
     * control and the Studio always share one scale.
     */
    override fun densityFactorFor(regionId: Int, widthPx: Int): Float? {
        if (widthPx <= 0) return null
        return studioVdDensity(widthPx, Density(1f, 1f)).density
    }

    /**
     * Subscribes [listener] to the focus need of [regionId]'s hosted
     * overlay and immediately replays the last published need (false
     * when none was ever published): a window created while a run's
     * variable panel is already open must grant focus right away, not
     * wait for the next expand/collapse transition.
     */
    override fun addFocusNeededListener(regionId: Int, listener: (Boolean) -> Unit) {
        focusListeners.computeIfAbsent(regionId) {
            ConcurrentHashMap.newKeySet()
        }.add(listener)
        listener(focusNeededStates[regionId] ?: false)
    }

    override fun removeFocusNeededListener(regionId: Int, listener: (Boolean) -> Unit) {
        focusListeners[regionId]?.remove(listener)
    }

    /**
     * Records and forwards a focus-need change from the hosted
     * overlay. The value is remembered even while no window is
     * listening (its window was closed mid-run), so the successor
     * window picks it up on registration via [addFocusNeededListener].
     */
    override fun onFocusNeededChanged(regionId: Int, needed: Boolean) {
        focusNeededStates[regionId] = needed
        // Recorded in the app diagnostics log so a field check can
        // tell the overlay's focus publish apart from the hosting
        // window's grant ("window focus granted for variable panel"):
        // if this line appears without the grant, the window side of
        // the chain is at fault, and vice versa.
        vn.antcontainer.LaunchDiagnostics.record(
            "AutoMateVD focus need received: region=$regionId needed=$needed " +
                "listeners=${focusListeners[regionId]?.size ?: 0}"
        )
        // Copy: a listener may unregister itself while being notified.
        focusListeners[regionId]?.toList()?.forEach { it(needed) }
    }

    private fun notifyListeners(regionId: Int) {
        // Copy: a listener may unregister itself while being notified.
        listeners[regionId]?.toList()?.forEach { it() }
    }
}
