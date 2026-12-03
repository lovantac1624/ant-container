package hieu9779.automate.core.ui.window

import android.view.ViewGroup

/**
 * Host hook that lets an [OverlayWindowManager] attach its overlay view
 * INSIDE an app-owned container — in the container app, one region's
 * Virtual Display window — instead of the system WindowManager.
 *
 * The vendored overlay code cannot know about the host app's windows, so
 * the host app implements this interface and installs it in [OverlayHosts]
 * at startup (the same static-hook pattern as
 * ScreenCaptureManager.overrideProvider). When no provider is installed,
 * every overlay uses the system WindowManager exactly as before.
 *
 * All callbacks are invoked on the main thread: registrations originate
 * from UI code and [OverlayWindowManager] consumes them from service /
 * Compose callbacks, which are also main-thread.
 */
interface OverlayHostProvider {

    /**
     * The container currently hosting overlays for [regionId], or null
     * when that region has no live window right now. The overlay view is
     * attached into this container; while it is null the overlay stays
     * detached (hidden) and re-attaches when a container appears.
     */
    fun containerFor(regionId: Int): ViewGroup?

    /**
     * Registers [listener] to be invoked whenever the container for
     * [regionId] is registered, replaced or removed, so a hosted overlay
     * can follow its region's window across close / recreate /
     * windowed↔fullscreen transitions.
     */
    fun addListener(regionId: Int, listener: () -> Unit)

    /** Removes a listener previously added with [addListener]. */
    fun removeListener(regionId: Int, listener: () -> Unit)

    /**
     * The density FACTOR (dp→px scale) overlay UI hosted for [regionId]
     * must render with inside a container [widthPx] wide, so the hosted
     * UI stays proportional to the surface it belongs to (for a Virtual
     * Display: the VD's own logical scale), or null to keep the ambient
     * host density. The font scale is NOT part of this value — it always
     * comes from the ambient density so the user's font-size setting is
     * preserved.
     */
    fun densityFactorFor(regionId: Int, widthPx: Int): Float?

    /**
     * Registers [listener] to be invoked whenever the hosted overlay
     * for [regionId] starts or stops needing its host window to be
     * FOCUSABLE (see [onFocusNeededChanged]). The current need is
     * replayed to the listener as soon as it registers, so a window
     * created while a panel is already open grants focus immediately.
     */
    fun addFocusNeededListener(regionId: Int, listener: (Boolean) -> Unit)

    /** Removes a listener previously added with [addFocusNeededListener]. */
    fun removeFocusNeededListener(regionId: Int, listener: (Boolean) -> Unit)

    /**
     * Called by the hosted overlay (via [OverlayWindowManager]) when
     * its need for a focusable host window changes: true while an
     * expanded panel with text fields (the runtime variable panel) is
     * presented — the host window must then accept key/IME focus so the
     * soft keyboard can open — and false when the panel collapses or
     * the hosting session ends, so the host restores its previous focus
     * behaviour. The provider forwards the value to the listeners
     * registered for [regionId] and remembers it for late registrants.
     * System-WindowManager overlays never call this: their own window
     * params already carry focus.
     */
    fun onFocusNeededChanged(regionId: Int, needed: Boolean)
}

/**
 * Process-wide slot for the app's [OverlayHostProvider]. Null in the
 * standalone app (no in-app hosts exist there), which keeps every
 * overlay on the system WindowManager.
 */
object OverlayHosts {

    @Volatile
    var provider: OverlayHostProvider? = null
}
