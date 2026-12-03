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
 */
object AutoMateOverlayHostRegistry : OverlayHostProvider {

    private val containers = ConcurrentHashMap<Int, WeakReference<FrameLayout>>()
    private val listeners = ConcurrentHashMap<Int, MutableSet<() -> Unit>>()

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
    }

    override fun removeListener(regionId: Int, listener: () -> Unit) {
        listeners[regionId]?.remove(listener)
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

    private fun notifyListeners(regionId: Int) {
        // Copy: a listener may unregister itself while being notified.
        listeners[regionId]?.toList()?.forEach { it() }
    }
}
