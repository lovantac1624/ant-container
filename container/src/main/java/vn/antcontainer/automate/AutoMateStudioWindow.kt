package vn.antcontainer.automate

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import hieu9779.automate.core.ui.components.dialogs.LocalInCompositionDialogs
import hieu9779.automate.core.ui.components.navigation.LocalTopBarEndInset
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.ThemeMode
import java.util.Locale
import timber.log.Timber
import vn.antcontainer.LaunchDiagnostics

/**
 * The FULL AutoMate Studio as a floating window INSIDE one machine's
 * Virtual Display area (Joshua's model: "Studio AutoMate toàn bộ nằm
 * trong máy ảo như một nút nổi"). The shared Compose content
 * (macro list/groups, template library,
 * builder, history — see AutoMateStudioContent) is hosted in a
 * [ComposeView] attached into the window's overlay container
 * (vdAutoMateOverlay / rfAutoMateOverlay), sized to fill most of the VD
 * area, with a ✕ chip to close it. The chip shares the top-bar row at
 * the window's top-right corner (see [closeChipTopMarginDp]): the
 * content reserves the chip's footprint at the end of its top bars
 * (see [closeChipEndInsetDp], plumbed via LocalTopBarEndInset), so the
 * chip never covers a live action — overlaid without the reservation,
 * it sat exactly on the Builder top bar's Play All button.
 *
 * The session is PINNED to this window's region: the controller installs
 * the Studio pin (VirtualDisplayTargetManager.setStudioPin) while the
 * window is open, and the content runs in embedded mode — no pinned bar
 * and no multi-instance bar (the machine is implicit here), and its Run
 * flow starts the macro through the original ExecutionOverlayService
 * with the macro's own native floating control hosted inside this same
 * VD window (in this very container, at the same VD-proportional scale;
 * pause/resume/stop live there); the window hides on a successful
 * start. The run stays on this machine's VD frame via the target
 * manager's execution lease (installed from the execution service's
 * host-region report) — not via this window's pin, which hiding the
 * window clears.
 *
 * Compose hosting outside an activity needs the androidx view-tree
 * owners installed manually — see [StudioWindowOwners]. The owners —
 * lifecycle, view-model store, saved state AND the back-press
 * dispatcher owner (navigation-compose's NavHost hard-requires
 * LocalOnBackPressedDispatcherOwner, which a ComponentActivity normally
 * supplies; the content additionally gets that local from an explicit
 * CompositionLocalProvider in buildRoot, so it never depends on
 * compose-ui's view-tree plumbing alone) — are
 * installed BOTH on the ComposeView and on the host layout's root view
 * (vdRootLayout / rfRootLayout): when a ComposeView attaches, Compose's
 * window-recomposer lookup (WindowRecomposer.getWindowRecomposer) walks
 * UP from the ComposeView to the window's root view and resolves the
 * ViewTreeLifecycleOwner THERE — a lookup that only sees tags on the
 * root view itself or above it, never the tags on the ComposeView below
 * it. Installing only on the ComposeView (the first version) therefore
 * crashed the whole app on open inside a VD window with
 * "ViewTreeLifecycleOwner not found from ... vdRootLayout"; in
 * ComposeOverlayService the same pattern worked only because there the
 * ComposeView IS the window root. The views stay attached while closed
 * (visibility GONE + lifecycle CREATED), so the Studio's navigation
 * state survives close/reopen within the window's lifetime; [destroy]
 * tears everything down and restores the root view's previous tags.
 * Hiding/destroying this window NEVER stops a running macro — the
 * runner / execution service owns execution.
 *
 * Proportional rendering ("tỉ lệ với màn ảo"): the embedded content
 * does NOT compose with the host display's density. The window's root
 * fills the VD overlay container, which on a high-density host is only
 * a few hundred px wide — at host density the Studio would lay out on
 * a tiny dp canvas and render oversized and cramped. Instead the
 * composition is wrapped in a LocalDensity provider whose density is
 * derived from the ComposeView's laid-out width (see
 * [studioVdDensity]): the Studio always lays out on the VD's own
 * 360dp-wide logical canvas and scales uniformly as the window is
 * resized / maximized / moved between the windowed and fullscreen
 * hosts.
 *
 * Frame-clock coupling (why [hide] must not always pause the owners):
 * the window's Compose recomposer resolves its lifecycle at the
 * window's ROOT view — i.e. at these owners, not at each ComposeView —
 * and compose-ui pauses that recomposer's composition frame clock
 * while the lifecycle is below STARTED (ON_STOP →
 * pauseCompositionFrameClock). Snapshot recomposition keeps applying,
 * but every withFrameNanos-driven animation in EVERY composition of
 * the window freezes. A run's floating control lives in this same
 * window while the Studio is hidden; pausing the owners for the
 * hidden Studio therefore froze the control's AnimatedVisibility
 * expand transition at size zero — its strip (and the Play button in
 * it) never appeared even though taps toggled its state. So while a
 * hosted control is present ([setHostedControlPresent]) the owners
 * stay RESUMED with the Studio hidden, and pause again only once the
 * control is gone.
 */
class AutoMateStudioWindow(
    private val regionId: Int,
    private val onCloseRequested: () -> Unit
) {
    private var container: FrameLayout? = null
    private var root: FrameLayout? = null
    private var owners: StudioWindowOwners? = null
    private var showing = false

    /**
     * True while a run's execution control is hosted in this window
     * (fed by the controller from AutoMateOverlayHostRegistry). While
     * present, the owners must stay RESUMED even with the Studio
     * hidden — see the class doc's frame-clock note.
     */
    private var hostedControlPresent = false

    /**
     * Laid-out width (px) of the Studio ComposeView, fed by its layout
     * listener and read by the composition: the embedded content
     * composes with the density derived from it (see [studioVdDensity])
     * so the Studio always lays out on the VD's own 360dp-wide logical
     * canvas and scales uniformly with the window. 0 until the first
     * measurement, which makes the composition fall back to the host
     * density for the very first frame.
     */
    private var vdContentWidthPx by mutableStateOf(0)

    /** Guards the one-shot global-layout listener that logs "shown". */
    private var shownLogPending = false

    /**
     * The host root view currently carrying this window's owner tags,
     * plus the tag values it held before (restored on [destroy] / on a
     * move to another host, so a reused root — the fullscreen layout is
     * reused across region switches — never leaks a destroyed
     * LifecycleOwner and never loses tags another component set).
     * Nothing else in the app installs view-tree owners under these
     * roots today (Xep Gach and the VD windows are pure Views; the
     * vendored Compose overlay services host their own windows), so the
     * saved values are normally null — the save/restore is defensive.
     */
    private var taggedRoot: View? = null
    private var savedRootLifecycleOwner: Any? = null
    private var savedRootViewModelStoreOwner: Any? = null
    private var savedRootSavedStateOwner: Any? = null
    private var savedRootBackPressedOwner: Any? = null

    fun setContainer(newContainer: FrameLayout?) {
        if (container === newContainer) return
        val currentRoot = root
        if (currentRoot != null) {
            (currentRoot.parent as? ViewGroup)?.removeView(currentRoot)
            if (newContainer != null) {
                // The ComposeView re-attaches during addView: the new
                // host root must already carry the owners by then.
                installOwnersOnHostRoot(newContainer)
                newContainer.addView(currentRoot, rootLayoutParams(newContainer))
                newContainer.visibility = View.VISIBLE
            }
        }
        container = newContainer
    }

    fun isShowing(): Boolean = showing && root?.parent != null

    fun show() {
        val host = container ?: run {
            Timber.w("AutoMateStudioWindow: no container region=$regionId")
            return
        }
        val rootView = root ?: buildRoot(host).also { root = it }
        // BEFORE the ComposeView attaches (addView below): Compose's
        // window-recomposer lookup resolves the lifecycle owner at the
        // host root view, so the root must already carry our owners.
        installOwnersOnHostRoot(host)
        if (rootView.parent == null) {
            host.addView(rootView, rootLayoutParams(host))
        }
        host.visibility = View.VISIBLE
        rootView.visibility = View.VISIBLE
        showing = true
        owners?.resume()
        recordShownWhenLaidOut(rootView)
    }

    /**
     * Records the "studio window shown" line once the window has
     * actually been laid out, including the density scale the Studio
     * composes with (see [studioVdDensity]) so a field log check can
     * confirm the proportional rendering, not just the open. Deferred
     * to the next global layout because at [show] time the ComposeView
     * may not have been measured yet (first open, host switch) and its
     * width — the input of the scale — would still be 0 or stale.
     */
    private fun recordShownWhenLaidOut(rootView: View) {
        if (shownLogPending) return
        shownLogPending = true
        rootView.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    val observer = rootView.viewTreeObserver
                    if (observer.isAlive) {
                        observer.removeOnGlobalLayoutListener(this)
                    }
                    shownLogPending = false
                    if (!showing) return
                    val scale = if (vdContentWidthPx > 0) {
                        " scale=" + String.format(
                            Locale.US, "%.2f",
                            vdContentWidthPx / VD_LOGICAL_WIDTH_DP
                        )
                    } else {
                        ""
                    }
                    LaunchDiagnostics.record(
                        "AutoMateVD studio window shown: region=$regionId$scale"
                    )
                }
            }
        )
    }

    fun hide() {
        showing = false
        if (shouldPauseOwnersOnHide(hostedControlPresent)) {
            owners?.pause()
        } else {
            // A run's floating control is hosted in this window: the
            // owners ARE the window's composition lifecycle, so
            // pausing them would freeze the control's animations
            // (its expanding strip) for the whole run. They pause
            // when the control goes away — see
            // setHostedControlPresent.
            LaunchDiagnostics.record(
                "AutoMateVD studio owners kept running for hosted control: region=$regionId"
            )
        }
        root?.visibility = View.GONE
    }

    /**
     * Feeds the hosted-control presence for this window (the registry
     * replays the current value on subscription, so this also fires
     * for a window created mid-run). While the Studio is showing the
     * owners are RESUMED anyway; while it is hidden, a present
     * control resumes them (its animations need the window's frame
     * clock) and the control's departure pauses them again, back to
     * the hidden Studio's quiesced state.
     */
    fun setHostedControlPresent(present: Boolean) {
        if (hostedControlPresent == present) return
        hostedControlPresent = present
        when (ownersActionOnPresenceChange(showing, present)) {
            OwnersGateAction.RESUME -> {
                LaunchDiagnostics.record(
                    "AutoMateVD studio owners resumed for hosted control: region=$regionId"
                )
                owners?.resume()
            }
            OwnersGateAction.PAUSE -> {
                LaunchDiagnostics.record(
                    "AutoMateVD studio owners paused (hosted control gone): region=$regionId"
                )
                owners?.pause()
            }
            OwnersGateAction.NONE -> Unit
        }
    }

    /** Full teardown (host window closing). Never stops a macro. */
    fun destroy() {
        hide()
        (root?.parent as? ViewGroup)?.removeView(root)
        root = null
        restoreOwnersOnHostRoot()
        owners?.destroy()
        owners = null
        container = null
    }

    /**
     * The root of the host layout containing [container]: walk up while
     * the parent is a View, stopping below the activity content parent
     * (android.R.id.content). Yields vdRootLayout for a WindowManager VD
     * window (topmost view; its parent is not a View) and rfRootLayout
     * for the fullscreen activity — exactly the view Compose's
     * getContentChild walk lands on in each host.
     */
    private fun hostRootOf(container: View): View {
        var view = container
        while (true) {
            val parent = view.parent as? View ?: return view
            if (parent.id == android.R.id.content) return view
            view = parent
        }
    }

    /**
     * Installs this window's [owners] as the view-tree owner tags of the
     * host root view, saving whatever tags the root held before.
     * Idempotent for the same root; moving to a different root restores
     * the previous root first. No-op until the owners exist (first
     * [buildRoot]) — [show] builds the root before calling this.
     */
    private fun installOwnersOnHostRoot(container: View) {
        val windowOwners = owners ?: return
        val rootView = hostRootOf(container)
        if (taggedRoot === rootView) return
        restoreOwnersOnHostRoot()
        savedRootLifecycleOwner = rootView.getTag(TAG_LIFECYCLE_OWNER)
        savedRootViewModelStoreOwner = rootView.getTag(TAG_VIEW_MODEL_STORE_OWNER)
        savedRootSavedStateOwner = rootView.getTag(TAG_SAVED_STATE_OWNER)
        savedRootBackPressedOwner = rootView.getTag(TAG_BACK_PRESSED_DISPATCHER_OWNER)
        rootView.setViewTreeLifecycleOwner(windowOwners)
        rootView.setViewTreeViewModelStoreOwner(windowOwners)
        rootView.setViewTreeSavedStateRegistryOwner(windowOwners)
        rootView.setViewTreeOnBackPressedDispatcherOwner(windowOwners)
        taggedRoot = rootView
    }

    /**
     * Puts the host root's saved tags back. Each tag is restored only
     * while it still holds THIS window's owners — tags another component
     * installed in the meantime are never clobbered.
     */
    private fun restoreOwnersOnHostRoot() {
        val rootView = taggedRoot ?: return
        taggedRoot = null
        val windowOwners = owners ?: return
        if (rootView.getTag(TAG_LIFECYCLE_OWNER) === windowOwners) {
            rootView.setTag(TAG_LIFECYCLE_OWNER, savedRootLifecycleOwner)
        }
        if (rootView.getTag(TAG_VIEW_MODEL_STORE_OWNER) === windowOwners) {
            rootView.setTag(TAG_VIEW_MODEL_STORE_OWNER, savedRootViewModelStoreOwner)
        }
        if (rootView.getTag(TAG_SAVED_STATE_OWNER) === windowOwners) {
            rootView.setTag(TAG_SAVED_STATE_OWNER, savedRootSavedStateOwner)
        }
        if (rootView.getTag(TAG_BACK_PRESSED_DISPATCHER_OWNER) === windowOwners) {
            rootView.setTag(TAG_BACK_PRESSED_DISPATCHER_OWNER, savedRootBackPressedOwner)
        }
        savedRootLifecycleOwner = null
        savedRootViewModelStoreOwner = null
        savedRootSavedStateOwner = null
        savedRootBackPressedOwner = null
    }

    /** What a hosted-control presence change should do to the owners. */
    enum class OwnersGateAction { RESUME, PAUSE, NONE }

    companion object {
        // The exact tag ids the androidx ViewTree* setters write, so the
        // save/restore above reads/writes the same slots.
        private val TAG_LIFECYCLE_OWNER: Int =
            androidx.lifecycle.runtime.R.id.view_tree_lifecycle_owner
        private val TAG_VIEW_MODEL_STORE_OWNER: Int =
            androidx.lifecycle.viewmodel.R.id.view_tree_view_model_store_owner
        private val TAG_SAVED_STATE_OWNER: Int =
            androidx.savedstate.R.id.view_tree_saved_state_registry_owner
        private val TAG_BACK_PRESSED_DISPATCHER_OWNER: Int =
            androidx.activity.R.id.view_tree_on_back_pressed_dispatcher_owner

        /**
         * Pure hide rule: hiding the Studio pauses its owners ONLY
         * while no run's control is hosted in the window — a hosted
         * control shares the window's composition frame clock, which
         * a paused (below-STARTED) lifecycle stops. Kept static and
         * Android-free so the rule is JVM-unit-testable.
         */
        fun shouldPauseOwnersOnHide(hostedControlPresent: Boolean): Boolean =
            !hostedControlPresent

        /**
         * Pure presence-change rule: while the Studio is showing, its
         * owners are RESUMED regardless (NONE); while it is hidden, a
         * hosted control needs them RESUMED and its departure lets
         * them PAUSE back to the quiesced state.
         */
        fun ownersActionOnPresenceChange(
            showing: Boolean,
            present: Boolean
        ): OwnersGateAction = when {
            showing -> OwnersGateAction.NONE
            present -> OwnersGateAction.RESUME
            else -> OwnersGateAction.PAUSE
        }

        /** Diameter (dp) of the ✕ close chip in the window's top-right corner. */
        const val CLOSE_CHIP_SIZE_DP: Int = 30

        /** Size (dp) of the ✕ glyph inside the close chip. */
        const val CLOSE_CHIP_GLYPH_SIZE_DP: Int = 14

        /** Gap (dp) between the close chip and the window's top/right edges. */
        const val CLOSE_CHIP_MARGIN_DP: Int = 8

        /**
         * Height (dp) of the Studio screens' top-bar row, which the
         * close chip shares: GlassTopBar's row is
         * Dimens.Component.topBarHeight (64dp) and the Builder's
         * material3 TopAppBar defaults to the same 64dp, so one
         * constant aligns the chip with both.
         */
        const val STUDIO_TOP_BAR_HEIGHT_DP: Int = 64

        /**
         * Top margin (dp) of the close chip: it centres the chip on
         * the top-bar row — (topBarHeight − chipSize) / 2 — so the ✕
         * sits ON the same row as the top bars' actions (the Builder's
         * Play All / Stop Test among them), at the window's top-right
         * corner. An earlier fix reserved a whole band above the
         * content for the chip (field report 2026-12-04: the chip
         * covered the Play button); the owner then asked for the chip
         * on the Play row itself instead of alone in that band
         * (2026-12-05: "cho nút X cùng hàng với nút play đi"), which
         * the end inset below makes safe.
         */
        fun closeChipTopMarginDp(): Int =
            (STUDIO_TOP_BAR_HEIGHT_DP - CLOSE_CHIP_SIZE_DP) / 2

        /**
         * End inset (dp) the Studio content reserves at the end of
         * its top bars for the close chip (provided to the composition
         * as LocalTopBarEndInset): the chip's full footprint measured
         * from the window's right edge (end margin + size) plus one
         * margin of gap, so the last top-bar action always ends
         * before the chip begins.
         */
        fun closeChipEndInsetDp(): Int =
            CLOSE_CHIP_SIZE_DP + 2 * CLOSE_CHIP_MARGIN_DP
    }

    private fun rootLayoutParams(host: FrameLayout): FrameLayout.LayoutParams {
        val density = host.resources.displayMetrics.density
        val margin = (6 * density).toInt()
        return FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ).apply { setMargins(margin, margin, margin, margin) }
    }

    private fun buildRoot(host: FrameLayout): FrameLayout {
        val context = host.context
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)

        val windowOwners = StudioWindowOwners()
        owners = windowOwners

        val composeView = ComposeView(context)
        // Same owner-install pattern the Compose overlay services use
        // (see ComposeOverlayService / ExecutionOverlayService).
        composeView.setViewTreeLifecycleOwner(windowOwners)
        composeView.setViewTreeViewModelStoreOwner(windowOwners)
        composeView.setViewTreeSavedStateRegistryOwner(windowOwners)
        composeView.setViewTreeOnBackPressedDispatcherOwner(windowOwners)
        windowOwners.create()
        // Track the ComposeView's real width (px) live — window resize,
        // maximize/restore and window↔fullscreen host switches all
        // re-layout the view — and feed it to the composition below,
        // which derives the VD-proportional density from it. Only
        // positive widths are kept: a zero-size layout pass (e.g. while
        // hidden) must not snap the Studio back to the host density.
        composeView.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left
            if (width > 0 && width != vdContentWidthPx) {
                vdContentWidthPx = width
            }
        }
        composeView.setContent {
            // NavHost hard-requires LocalOnBackPressedDispatcherOwner and
            // throws without it. The view-tree tags above SHOULD surface
            // it through compose-ui's owners plumbing, but the local is
            // also provided explicitly here so the embedded composition
            // never depends on that plumbing alone — the value is the
            // same owners object either way.
            //
            // LocalDensity is the VD-proportional density (see
            // studioVdDensity): reading vdContentWidthPx here makes the
            // whole Studio recompose at the new scale whenever the
            // window's size changes. LocalDensity.current outside the
            // provider is the ComposeView's ambient (host) density —
            // the fallback before the first measurement, and the source
            // of the fontScale that must be preserved.
            val hostDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalOnBackPressedDispatcherOwner provides windowOwners,
                LocalDensity provides studioVdDensity(vdContentWidthPx, hostDensity),
                // This window's context is a WindowContext of type
                // TYPE_APPLICATION_OVERLAY (2038): a platform Dialog
                // shown from it defaults to TYPE_APPLICATION (2) and
                // Android 13 kills the process with "Window type
                // mismatch" (field crash 2026-12-04). Embedded dialogs
                // therefore render in-composition — see
                // AutoMateEmbeddedRunPolicy.dialogMode and
                // LocalInCompositionDialogs.
                LocalInCompositionDialogs provides
                    (AutoMateEmbeddedRunPolicy.dialogMode(embedded = true) ==
                        AutoMateEmbeddedRunPolicy.DialogMode.IN_COMPOSITION),
                // The ✕ close chip (a native view added below) floats
                // over this composition's top-right corner, on the
                // top-bar row: every Studio top bar reserves this
                // inset at the end of its actions so none of them can
                // sit under the chip (see closeChipEndInsetDp).
                LocalTopBarEndInset provides closeChipEndInsetDp().dp
            ) {
                // The Studio is always dark (user request 2026-12-04),
                // matching the standalone AutoMate app's dark builder:
                // background #10101C, surfaces #1A1A2E.
                AutoMateTheme(themeMode = ThemeMode.Dark) {
                    AutoMateStudioContent(
                        onExitStudio = onCloseRequested,
                        pinnedRegionId = regionId,
                        embedded = true
                    )
                }
            }
        }

        val rootLayout = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#10101C"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#2E2E4A"))
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
            visibility = View.GONE
        }
        // The ComposeView fills the whole window root: the close chip
        // no longer needs a band above it, because it shares the
        // top-bar row and the content reserves the chip's footprint
        // at the end of its top bars (see the LocalTopBarEndInset
        // provider in the composition above).
        rootLayout.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Close chip on the top-bar row at the Studio's top-right
        // corner (never over a live action — the content reserves its
        // footprint, see above).
        val closeChip = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
            contentDescription = "Đóng Studio AutoMate"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(242, 26, 26, 46))
                setStroke(dp(1), Color.parseColor("#2E2E4A"))
            }
            elevation = dp(6).toFloat()
            setOnClickListener { onCloseRequested() }
        }
        // The chip's geometry constants are CONTENT dp (see the
        // companion): it must be laid out with the same
        // VD-proportional scale the composition uses (see
        // studioVdDensity), not the host display's density, or its
        // size/position would drift from the top-bar row it shares
        // and from the end inset the content reserves for it. The
        // scale derives from the ComposeView's measured width and
        // falls back to the host density before the first
        // measurement — exactly like the composition itself — and is
        // recomputed whenever the ComposeView's bounds change
        // (window resize / maximize / window↔fullscreen host switch).
        fun layoutCloseChip(widthPx: Int) {
            val scale = if (widthPx > 0) {
                widthPx / VD_LOGICAL_WIDTH_DP
            } else {
                density
            }
            fun sd(value: Int): Int = (value * scale).toInt().coerceAtLeast(1)
            closeChip.layoutParams = FrameLayout.LayoutParams(
                sd(CLOSE_CHIP_SIZE_DP), sd(CLOSE_CHIP_SIZE_DP),
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(
                    sd(CLOSE_CHIP_MARGIN_DP), sd(closeChipTopMarginDp()),
                    sd(CLOSE_CHIP_MARGIN_DP), sd(CLOSE_CHIP_MARGIN_DP)
                )
            }
            closeChip.setTextSize(
                android.util.TypedValue.COMPLEX_UNIT_PX,
                CLOSE_CHIP_GLYPH_SIZE_DP * scale
            )
        }
        layoutCloseChip(composeView.width)
        composeView.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            layoutCloseChip(right - left)
        }
        rootLayout.addView(closeChip)
        return rootLayout
    }
}
