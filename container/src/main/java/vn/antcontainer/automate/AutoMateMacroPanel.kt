package vn.antcontainer.automate

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.repository.MacroRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import timber.log.Timber

/**
 * In-window AutoMate macro panel: lives INSIDE one machine's Virtual
 * Display window (and, via the same class, inside fullscreen), following
 * the Xep Gach floating-panel pattern of a view attached into the window's
 * overlay container. It lists the shared macro library; tapping a macro
 * runs it on THIS panel's region through [AutoMateMultiRunner]'s
 * per-region instance machinery (RegionBinding — capture stays confined
 * to this region's own VD frame). There is NO assignment step: the panel
 * never reads or writes [AutoMateRegionAssignments].
 *
 * The panel is pure UI: it owns no engine, and destroying it never stops
 * a running macro (the runner owns execution).
 */
class AutoMateMacroPanel(
    private val context: Context,
    private val regionId: Int,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        /** User tapped a macro that is not this region's active one: run it here. */
        fun onRunMacro(macroId: String)

        /** User tapped the region's active macro row: stop it. */
        fun onStopMacro()

        /** User tapped the panel's close button. */
        fun onClose()
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)

    val root: LinearLayout = buildRoot()

    private lateinit var statusText: TextView
    private lateinit var rowsContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var emptyText: TextView

    private var scope: CoroutineScope? = null
    private var macros: List<Macro> = emptyList()
    private var macrosLoaded = false
    private var status: AutoMateInstanceRegistry.Status? = null
    private var lastRenderSignature: String? = null

    private fun buildRoot(): LinearLayout {
        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 30, 41, 59))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            setPadding(dp(10), dp(8), dp(10), dp(10))
            isClickable = true
        }

        // Header: title + close.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🤖 AutoMate — Máy $regionId"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener { callbacks.onClose() }
        }
        header.addView(title)
        header.addView(close)
        rootLayout.addView(header)

        statusText = TextView(context).apply {
            text = "⏸ Chưa chạy"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(0, dp(2), 0, dp(6))
        }
        rootLayout.addView(statusText)

        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#334155"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
            )
        }
        rootLayout.addView(divider)

        rowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView = ScrollView(context).apply {
            addView(rowsContainer)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        rootLayout.addView(scrollView)

        emptyText = TextView(context).apply {
            text = "Chưa có macro nào.\nNhấn giữ 🤖 để mở Studio tạo macro."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(2))
            visibility = View.GONE
        }
        rootLayout.addView(emptyText)
        return rootLayout
    }

    /** Attaches the panel into [container] (top-start) and starts observing. */
    fun show(container: FrameLayout) {
        if (root.parent == null) {
            val containerWidth = container.width
            val width = if (containerWidth > 0) {
                minOf(dp(270), containerWidth - dp(12)).coerceAtLeast(dp(160))
            } else {
                dp(270)
            }
            val lp = FrameLayout.LayoutParams(
                width, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            )
            lp.setMargins(dp(6), dp(6), dp(6), dp(6))
            container.addView(root, lp)
        }
        container.visibility = View.VISIBLE
        root.visibility = View.VISIBLE
        startObserving()
    }

    /** Detaches the panel view and stops observing. Never stops a macro. */
    fun hide() {
        stopObserving()
        (root.parent as? ViewGroup)?.let { parent ->
            parent.removeView(root)
            if (parent is FrameLayout && parent.childCount == 0) {
                parent.visibility = View.GONE
            }
        }
        root.visibility = View.GONE
        lastRenderSignature = null
    }

    fun isShowing(): Boolean = root.parent != null && root.visibility == View.VISIBLE

    /** Full teardown (window closing). Never stops a macro. */
    fun destroy() {
        hide()
    }

    private fun startObserving() {
        if (scope != null) return
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = newScope
        newScope.launch {
            try {
                val repo = GlobalContext.get().get<MacroRepository>()
                repo.getAllMacros().collect { list ->
                    macros = list
                    macrosLoaded = true
                    render()
                }
            } catch (t: Throwable) {
                Timber.w(t, "AutoMateMacroPanel: macro list unavailable region=$regionId")
                macrosLoaded = true
                render()
            }
        }
        newScope.launch {
            AutoMateMultiRunner.statuses.collect { statuses ->
                status = statuses[regionId]
                render()
            }
        }
    }

    private fun stopObserving() {
        scope?.cancel()
        scope = null
    }

    private fun macroName(macroId: String?): String =
        macros.firstOrNull { it.id == macroId }?.name ?: macroId ?: ""

    private fun render() {
        val currentStatus = status
        statusText.text = when (currentStatus?.state) {
            AutoMateInstanceRegistry.State.RUNNING ->
                "▶ Đang chạy: ${macroName(currentStatus.macroId)}"
            AutoMateInstanceRegistry.State.QUEUED ->
                "⏳ Đang chờ: ${macroName(currentStatus.macroId)}"
            AutoMateInstanceRegistry.State.FAILED ->
                "✖ Lỗi: ${currentStatus.detail.ifBlank { macroName(currentStatus.macroId) }}"
            AutoMateInstanceRegistry.State.SKIPPED ->
                "⏸ ${currentStatus.detail.ifBlank { "Bị bỏ qua" }}"
            AutoMateInstanceRegistry.State.COMPLETED ->
                "✔ Vừa chạy xong: ${macroName(currentStatus.macroId)}"
            AutoMateInstanceRegistry.State.STOPPED ->
                "⏸ Đã dừng"
            null -> "⏸ Chưa chạy"
        }
        statusText.setTextColor(
            when (currentStatus?.state) {
                AutoMateInstanceRegistry.State.RUNNING -> Color.parseColor("#10B981")
                AutoMateInstanceRegistry.State.QUEUED -> Color.parseColor("#F59E0B")
                AutoMateInstanceRegistry.State.FAILED -> Color.parseColor("#EF4444")
                else -> Color.parseColor("#94A3B8")
            }
        )

        val signature = buildString {
            append(macrosLoaded).append('|')
            macros.forEach { append(it.id).append(':').append(it.name).append(',') }
            append('|').append(currentStatus?.macroId).append(':').append(currentStatus?.state)
        }
        if (signature == lastRenderSignature) return
        lastRenderSignature = signature

        rowsContainer.removeAllViews()
        if (!macrosLoaded) {
            rowsContainer.addView(rowLabel("Đang tải macro…", "#94A3B8", null))
        } else if (macros.isEmpty()) {
            emptyText.visibility = View.VISIBLE
        } else {
            emptyText.visibility = View.GONE
            for (macro in macros) {
                rowsContainer.addView(buildRow(macro, currentStatus))
            }
        }
        clampScrollHeight()
    }

    private fun rowLabel(text: String, colorHex: String, onClick: (() -> Unit)?): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(Color.parseColor(colorHex))
            textSize = 12f
            setPadding(dp(8), dp(8), dp(8), dp(8))
            if (onClick != null) setOnClickListener { onClick() }
        }

    private fun buildRow(macro: Macro, currentStatus: AutoMateInstanceRegistry.Status?): View {
        val rowState = AutoMatePanelLogic.rowStateFor(currentStatus, macro.id)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            val active = rowState == AutoMatePanelLogic.RowState.RUNNING_THIS ||
                rowState == AutoMatePanelLogic.RowState.QUEUED_THIS
            if (active) {
                background = GradientDrawable().apply {
                    setColor(Color.argb(46, 16, 185, 129))
                    cornerRadius = dp(8).toFloat()
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val name = TextView(context).apply {
            text = macro.name.ifBlank { macro.id }
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val action = TextView(context).apply {
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
            when (rowState) {
                AutoMatePanelLogic.RowState.RUNNING_THIS -> {
                    text = "■ Dừng"
                    setTextColor(Color.parseColor("#EF4444"))
                }
                AutoMatePanelLogic.RowState.QUEUED_THIS -> {
                    text = "■ Đang chờ"
                    setTextColor(Color.parseColor("#F59E0B"))
                }
                else -> {
                    text = "▶ Chạy"
                    setTextColor(Color.parseColor("#10B981"))
                }
            }
        }
        row.addView(name)
        row.addView(action)
        row.setOnClickListener {
            when (rowState) {
                AutoMatePanelLogic.RowState.RUNNING_THIS,
                AutoMatePanelLogic.RowState.QUEUED_THIS -> callbacks.onStopMacro()
                else -> callbacks.onRunMacro(macro.id)
            }
        }
        return row
    }

    /** Caps the scroll area so a long macro list cannot cover the whole window. */
    private fun clampScrollHeight() {
        val maxHeight = dp(300)
        rowsContainer.measure(
            View.MeasureSpec.makeMeasureSpec(root.width.coerceAtLeast(dp(200)), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val target = minOf(rowsContainer.measuredHeight, maxHeight)
        val lp = scrollView.layoutParams
        if (lp.height != target) {
            lp.height = target
            scrollView.layoutParams = lp
        }
    }
}
