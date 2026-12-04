package hieu9779.automate.core.ui.window

import android.content.Context
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber
import java.util.Locale
import kotlin.math.abs

/**
 * Owns the single overlay view of a Compose overlay service: its
 * position, size, window mode (collapsed / expanded) and drag physics.
 *
 * By default the view is hosted by the system [WindowManager]
 * (TYPE_APPLICATION_OVERLAY) — the historical behaviour, unchanged.
 * When [setHostRegion] selects a region, the SAME view is instead
 * hosted inside the app-owned container that [OverlayHosts]' provider
 * supplies for that region (in the container app: that region's Virtual
 * Display window). Nothing is added to the system WindowManager in that
 * mode; position is applied as FrameLayout size + translation inside
 * the container, clamped to the container's bounds, and the published
 * [inAppDensityFactor] lets the hosted composition render at the
 * container's own proportional scale. If the region's container goes
 * away (window closed / host recreated) the view detaches and hides;
 * it re-attaches when a container for the region registers again.
 * While the view is expanded in-app (the variable panel with its text
 * fields), the manager additionally asks the host — through
 * [OverlayHostProvider.onFocusNeededChanged] — to make its window
 * focusable, so the soft keyboard can open; collapsing the panel, removing
 * the view or switching hosts revokes the ask (see [OverlayFocusNeed]).
 *
 * All methods are main-thread, like the service / Compose call sites
 * that drive this class.
 */
class OverlayWindowManager(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefsName: String = "overlay_prefs"
) {
    private var overlayParams: WindowManager.LayoutParams? = null
    private var overlayView: View? = null

    // ---- In-app hosting state (all unused while hostRegionId == null) ----

    /** Region whose container hosts the view, or null for the system WindowManager. */
    private var hostRegionId: Int? = null

    /** The container the view is currently attached into (in-app mode). */
    private var attachedContainer: ViewGroup? = null

    /** True while the view is added to the system WindowManager. */
    private var attachedToSystem = false

    /** True while the current window mode is the expanded (panel) mode. */
    private var expandedMode = false

    /** Region the host-change listener is registered for, if any. */
    private var hostListenerRegion: Int? = null

    /** True while [viewLayoutListener] is registered on the overlay view. */
    private var viewListenerAttached = false

    /** Guards the one-shot "execution control hosted" log per attach. */
    private var hostLogPending = false

    /**
     * Tracks whether the host window must currently be focusable for
     * this overlay (its expanded variable panel is presented). Only
     * meaningful in-app; system overlays carry focus in their own
     * window params and never publish.
     */
    private val focusNeed = OverlayFocusNeed()

    private val _inAppDensityFactor = MutableStateFlow<Float?>(null)

    /**
     * Density factor the hosted composition must render with while
     * in-app hosted (see [OverlayHostProvider.densityFactorFor]); null
     * while system-hosted or detached, meaning "use the ambient
     * density". Updated on every in-app layout pass, so the hosted UI
     * tracks the container's size live.
     */
    val inAppDensityFactor: StateFlow<Float?> = _inAppDensityFactor

    private val hostChangeListener: () -> Unit = { onHostContainerChanged() }

    private val containerLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (hostRegionId != null) applyInAppLayout()
    }

    private val viewLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (hostRegionId != null) applyInAppLayout()
    }

    private fun isInApp(): Boolean = hostRegionId != null

    /**
     * Selects where the overlay view lives: a region's in-app container
     * ([regionId] != null, resolved through [OverlayHosts]) or the
     * system WindowManager (null). An already-attached view is moved to
     * the new host; selecting the current host is a no-op, so plain
     * system starts never disturb an existing system overlay.
     */
    fun setHostRegion(regionId: Int?) {
        if (hostRegionId == regionId) return
        OverlayDiagnostics.report(
            "AutoMateVD execution control host selected: " +
                if (regionId != null) "in-window region=$regionId" else "system"
        )
        // Leaving a region (or in-app hosting altogether) ends that
        // region's focus grant: the panel that asked for it no longer
        // lives in that window.
        endFocusNeedSession(hostRegionId)
        val view = overlayView
        if (view != null) detachView(view)
        unregisterHostListener()
        hostRegionId = regionId
        if (regionId != null) {
            OverlayHosts.provider?.addListener(regionId, hostChangeListener)
            hostListenerRegion = regionId
        }
        if (view != null) {
            if (regionId != null) {
                attachInApp(view)
            } else {
                try {
                    windowManager.addView(view, overlayParams)
                    attachedToSystem = true
                } catch (e: Exception) {
                    Timber.e(e, "Failed to add overlay view")
                }
            }
        }
    }

    private fun unregisterHostListener() {
        val region = hostListenerRegion ?: return
        hostListenerRegion = null
        OverlayHosts.provider?.removeListener(region, hostChangeListener)
    }

    /**
     * Publishes the focus need implied by the current expanded state
     * to the host of the current region. A no-op while system-hosted:
     * the system overlay's EXPANDED window params already allow focus.
     */
    private fun syncFocusNeed() {
        val region = hostRegionId ?: return
        focusNeed.onExpandedChanged(expandedMode)?.let {
            OverlayDiagnostics.report(
                "AutoMateVD execution control focus need published: region=$region needed=$it"
            )
            OverlayHosts.provider?.onFocusNeededChanged(region, it)
        }
    }

    /**
     * Revokes any outstanding focus grant for [region] (the overlay is
     * going away or moving to a different host). Deliberately NOT
     * called when the region's container is merely replaced (window
     * close / recreate): the need survives and the provider replays it
     * to the successor window's listener.
     */
    private fun endFocusNeedSession(region: Int?) {
        if (region == null) return
        focusNeed.onSessionEnded()?.let {
            OverlayHosts.provider?.onFocusNeededChanged(region, it)
        }
    }

    /** The region's container was registered / replaced / removed: follow it. */
    private fun onHostContainerChanged() {
        val view = overlayView ?: return
        if (hostRegionId == null) return
        detachView(view)
        attachInApp(view)
    }

    /**
     * Attaches [view] into the current container for the host region.
     * With no live container the view stays detached (hidden) until the
     * host listener fires again — it never falls back to the system
     * WindowManager.
     */
    private fun attachInApp(view: View) {
        val region = hostRegionId ?: return
        val container = OverlayHosts.provider?.containerFor(region)
        if (container == null) {
            attachedContainer = null
            _inAppDensityFactor.value = null
            OverlayDiagnostics.report(
                "AutoMateVD execution control attach deferred: host=in-window region=$region (no live container)"
            )
            return
        }
        if (view.parent !== container) {
            (view.parent as? ViewGroup)?.removeView(view)
            container.addView(view)
        }
        if (attachedContainer !== container) {
            attachedContainer?.removeOnLayoutChangeListener(containerLayoutListener)
            attachedContainer = container
            container.addOnLayoutChangeListener(containerLayoutListener)
        }
        if (!viewListenerAttached) {
            view.addOnLayoutChangeListener(viewLayoutListener)
            viewListenerAttached = true
        }
        // Above the Studio window if both live in the same container —
        // the Studio auto-hides on Run, so the control stays reachable.
        view.bringToFront()
        hostLogPending = true
        applyInAppLayout()
    }

    /** Detaches [view] from whichever host currently holds it. */
    private fun detachView(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        if (attachedToSystem) {
            try {
                windowManager.removeView(view)
            } catch (e: Exception) {
                Timber.e(e, "Failed to remove overlay view")
            }
            attachedToSystem = false
        }
        attachedContainer?.removeOnLayoutChangeListener(containerLayoutListener)
        attachedContainer = null
        if (viewListenerAttached) {
            view.removeOnLayoutChangeListener(viewLayoutListener)
            viewListenerAttached = false
        }
        _inAppDensityFactor.value = null
    }

    /**
     * Applies [overlayParams] to the in-app hosted view: FrameLayout
     * size plus translation, clamped to the container's bounds (the
     * collapsed position is also written back into the params, so a
     * drag that hits an edge responds immediately when it reverses and
     * a container shrink pulls the view back inside).
     *
     * Expanded mode FILLS the container (MATCH_PARENT × MATCH_PARENT),
     * mirroring what the system overlay effectively does: there the
     * window's height is WRAP_CONTENT, but the panel content is a
     * near-full-height bottom sheet built on fillMaxSize /
     * fillMaxHeight(0.95f), so the window grows to the full display
     * height. A WRAP_CONTENT-height frame inside a FrameLayout host
     * cannot offer that contract — the sheet would have to size itself
     * against a wrap-content bound — so the in-app frame takes the
     * container's full height and the sheet lays itself out inside it
     * (bottom-aligned, 95% height), exactly as on the system overlay.
     * The view carries no background, so the strip above the sheet
     * stays transparent. (An earlier revision used a floating card
     * here; in the field the variable panel then never appeared —
     * see the git history of this function.)
     *
     * Collapsed mode restores the button exactly: its own frame size
     * from the params, its translation from the params, no background.
     * One subtlety: on the expand→collapse transition pass the view is
     * still MEASURED at its expanded size, so the write-back clamp
     * (which derives the allowed range from the measured size) must
     * not run until a layout pass measures the view at its collapsed
     * size — otherwise it would clamp the saved position against the
     * card's width and destroy it (the button "reappearing" at the
     * left edge). [setFrameSize] reports whether it just changed the
     * frame; the write-back is deferred to the layout pass that
     * follows the change.
     */
    private fun applyInAppLayout() {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        val container = attachedContainer ?: return
        val containerWidth = container.width
        val containerHeight = container.height

        if (expandedMode) {
            setFrameSize(
                view,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            if (view.background != null) view.background = null
            if (view.translationX != 0f) view.translationX = 0f
            // The frame now fills the container, so once it is laid
            // out view.height == containerHeight and this yields 0;
            // on the transition pass (the view is still measured at
            // its collapsed height) it yields the same provisional
            // centering the card used, corrected by the layout
            // listeners on the pass that follows.
            val ty = expandedCardTranslationY(
                params.gravity, params.y, containerHeight, view.height
            )
            if (view.translationY != ty) view.translationY = ty
        } else {
            val frameChanged = setFrameSize(view, params.width, params.height)
            if (view.background != null) view.background = null
            if (containerWidth > 0 && containerHeight > 0) {
                if (!frameChanged && view.width > 0 && view.height > 0) {
                    params.x = params.x.coerceIn(0, (containerWidth - view.width).coerceAtLeast(0))
                    params.y = params.y.coerceIn(0, (containerHeight - view.height).coerceAtLeast(0))
                }
                val tx = params.x.coerceIn(0, containerWidth).toFloat()
                val ty = params.y.coerceIn(0, containerHeight).toFloat()
                if (view.translationX != tx) view.translationX = tx
                if (view.translationY != ty) view.translationY = ty
            }
        }

        val region = hostRegionId
        val factor = if (region != null && containerWidth > 0) {
            OverlayHosts.provider?.densityFactorFor(region, containerWidth)
        } else {
            null
        }
        _inAppDensityFactor.value = factor
        if (hostLogPending && factor != null) {
            hostLogPending = false
            val scaleText = String.format(Locale.US, "%.2f", factor)
            Timber.i(
                "AutoMateVD execution control hosted: region=%d scale=%s",
                region ?: -1,
                scaleText
            )
            // Mirror to the app diagnostics log: the Timber line goes
            // to the AutoMate execution-log store, which field
            // investigations never see.
            OverlayDiagnostics.report(
                "AutoMateVD execution control attached: host=in-window region=${region ?: -1} scale=$scaleText"
            )
        }
    }

    /** Resizes the in-app view's frame; returns true when the size actually changed. */
    private fun setFrameSize(view: View, width: Int, height: Int): Boolean {
        val current = view.layoutParams as? FrameLayout.LayoutParams
        if (current != null && current.width == width && current.height == height) return false
        view.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.START)
        return true
    }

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

        if (isInApp()) {
            attachInApp(view)
        } else {
            try {
                windowManager.addView(view, overlayParams)
                attachedToSystem = true
                Timber.d("Overlay view added to WindowManager")
                OverlayDiagnostics.report(
                    "AutoMateVD execution control attached: host=system"
                )
            } catch (e: Exception) {
                Timber.e(e, "Failed to add overlay view")
                OverlayDiagnostics.report(
                    "AutoMateVD execution control attach FAILED: host=system (${e.javaClass.simpleName}: ${e.message})"
                )
            }
        }
    }

    fun removeView() {
        // The overlay (and with it the variable panel) is gone: the
        // host window's focus grant ends here, whatever state the
        // panel was left in.
        endFocusNeedSession(hostRegionId)
        if (overlayView != null) {
            OverlayDiagnostics.report(
                "AutoMateVD execution control detached: " +
                    if (isInApp()) "host=in-window region=$hostRegionId" else "host=system"
            )
        }
        overlayView?.let {
            if (isInApp() || attachedContainer != null) {
                unregisterHostListener()
                detachView(it)
            } else {
                try {
                    windowManager.removeView(it)
                    Timber.d("Overlay view removed from WindowManager")
                } catch (e: Exception) {
                    Timber.e(e, "Failed to remove overlay view")
                }
                attachedToSystem = false
            }
            overlayView = null
            overlayParams = null
        }
    }

    fun updateViewLayout() {
        if (overlayView != null && overlayParams != null) {
            if (isInApp()) {
                applyInAppLayout()
            } else {
                windowManager.updateViewLayout(overlayView, overlayParams)
            }
        }
    }

    fun setFullScreen(isFullScreen: Boolean) {
        val wasExpanded = expandedMode
        expandedMode = isFullScreen
        if (expandedMode != wasExpanded) {
            OverlayDiagnostics.report(
                "AutoMateVD execution control window mode: " +
                    (if (isFullScreen) "EXPANDED (fullscreen)" else "COLLAPSED (fullscreen off)") +
                    if (isInApp()) " host=in-window region=$hostRegionId" else " host=system"
            )
        }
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
        syncFocusNeed()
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
        if (isInApp()) {
            // Snap against the hosting container's edges, not the host screen.
            val container = attachedContainer ?: return
            val containerWidth = container.width
            if (containerWidth <= 0) return
            val currentX = overlayParams?.x ?: 0
            val viewWidth = overlayView?.width ?: 0
            val targetX = if (currentX < containerWidth / 2) {
                0
            } else {
                (containerWidth - viewWidth).coerceAtLeast(0)
            }
            overlayParams?.x = targetX
            updateViewLayout()
            return
        }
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
        val wasExpanded = expandedMode
        expandedMode = mode == WindowMode.EXPANDED
        if (expandedMode != wasExpanded) {
            OverlayDiagnostics.report(
                "AutoMateVD execution control window mode: $mode " +
                    if (isInApp()) "host=in-window region=$hostRegionId" else "host=system"
            )
        }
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
        // EXPANDED is the runtime variable panel (its text fields need
        // a focusable host window); COLLAPSED hands focus back.
        syncFocusNeed()
    }
}
