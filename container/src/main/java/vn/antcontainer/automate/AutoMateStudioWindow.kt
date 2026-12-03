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
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import hieu9779.automate.core.ui.theme.AutoMateTheme
import timber.log.Timber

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
 * owners installed manually — see [StudioWindowOwners]. The views stay
 * attached while closed (visibility GONE + lifecycle CREATED), so the
 * Studio's navigation state survives close/reopen within the window's
 * lifetime; [destroy] tears everything down. Hiding/destroying this
 * window NEVER stops a running macro — the runner owns execution.
 */
class AutoMateStudioWindow(
    private val regionId: Int,
    private val onCloseRequested: () -> Unit
) {
    private var container: FrameLayout? = null
    private var root: FrameLayout? = null
    private var owners: StudioWindowOwners? = null
    private var showing = false

    fun setContainer(newContainer: FrameLayout?) {
        if (container === newContainer) return
        val currentRoot = root
        if (currentRoot != null) {
            (currentRoot.parent as? ViewGroup)?.removeView(currentRoot)
            if (newContainer != null) {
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
        if (rootView.parent == null) {
            host.addView(rootView, rootLayoutParams(host))
        }
        host.visibility = View.VISIBLE
        rootView.visibility = View.VISIBLE
        showing = true
        owners?.resume()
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
        owners?.destroy()
        owners = null
        container = null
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
        windowOwners.create()
        composeView.setContent {
            AutoMateTheme {
                AutoMateStudioContent(
                    onExitStudio = onCloseRequested,
                    pinnedRegionId = regionId,
                    embedded = true
                )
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
