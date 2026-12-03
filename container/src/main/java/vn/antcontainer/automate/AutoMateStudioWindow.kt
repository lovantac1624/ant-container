package vn.antcontainer.automate

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import hieu9779.automate.core.ui.theme.AutoMateTheme
import timber.log.Timber
import vn.antcontainer.LaunchDiagnostics

/**
 * The FULL AutoMate Studio as a floating window INSIDE one machine's
 * Virtual Display area (Joshua's model: "Studio AutoMate toàn bộ nằm
 * trong máy ảo như một nút nổi"). The same Compose content the
 * [AutoMateStudioActivity] renders (macro list/groups, template library,
 * builder, history — see AutoMateStudioContent) is hosted in a
 * [ComposeView] attached into the window's overlay container
 * (vdAutoMateOverlay / rfAutoMateOverlay), sized to fill most of the VD
 * area, with a ✕ chip to close it.
 *
 * The session is PINNED to this window's region: the controller installs
 * the Studio pin (VirtualDisplayTargetManager.setStudioPin) while the
 * window is open, and the content runs in embedded mode — its Run flow
 * starts this region's [AutoMateMultiRunner] instance directly and its
 * pause/resume/stop act on that instance (no system-overlay execution
 * service, no assignment step).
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
 * runner owns execution.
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
        LaunchDiagnostics.record("AutoMateVD studio window shown: region=$regionId")
    }

    fun hide() {
        showing = false
        owners?.pause()
        root?.visibility = View.GONE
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

    private companion object {
        // The exact tag ids the androidx ViewTree* setters write, so the
        // save/restore above reads/writes the same slots.
        val TAG_LIFECYCLE_OWNER: Int =
            androidx.lifecycle.runtime.R.id.view_tree_lifecycle_owner
        val TAG_VIEW_MODEL_STORE_OWNER: Int =
            androidx.lifecycle.viewmodel.R.id.view_tree_view_model_store_owner
        val TAG_SAVED_STATE_OWNER: Int =
            androidx.savedstate.R.id.view_tree_saved_state_registry_owner
        val TAG_BACK_PRESSED_DISPATCHER_OWNER: Int =
            androidx.activity.R.id.view_tree_on_back_pressed_dispatcher_owner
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
        composeView.setContent {
            // NavHost hard-requires LocalOnBackPressedDispatcherOwner and
            // throws without it. The view-tree tags above SHOULD surface
            // it through compose-ui's owners plumbing, but the local is
            // also provided explicitly here so the embedded composition
            // never depends on that plumbing alone — the value is the
            // same owners object either way.
            CompositionLocalProvider(
                LocalOnBackPressedDispatcherOwner provides windowOwners
            ) {
                AutoMateTheme {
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
                setColor(Color.parseColor("#0F172A"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
            visibility = View.GONE
        }
        rootLayout.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Close chip floating over the Studio's top-right corner.
        val closeChip = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            gravity = Gravity.CENTER
            contentDescription = "Đóng Studio AutoMate"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(242, 30, 41, 59))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                dp(30), dp(30), Gravity.TOP or Gravity.END
            ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
            setOnClickListener { onCloseRequested() }
        }
        rootLayout.addView(closeChip)
        return rootLayout
    }
}
