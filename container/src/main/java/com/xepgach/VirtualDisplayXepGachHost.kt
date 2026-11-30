package com.xepgach

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.OverlayDisplayContext
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Wraps a single floating control view so it is measured at its full unscaled size
 * (never crushed/clipped by a narrow VirtualDisplay container), scaled via GPU transform
 * from pivot (0, 0), and exposes its exact scaled visual bounds to its parent FrameLayout.
 */
internal class ScaledViewWrapper(context: Context) : ViewGroup(context) {
    var uiScale: Float = 1f
        set(value) {
            val clamped = value.coerceIn(
                XepGachFloatingScalePolicy.HARD_MIN_SCALE,
                XepGachFloatingScalePolicy.MAX_SCALE
            )
            if (abs(field - clamped) > 0.002f) {
                field = clamped
                applyChildScale()
                requestLayout()
            }
        }

    val unscaledWidthPx: Int
        get() = if (childCount > 0) getChildAt(0).measuredWidth else 0

    val unscaledHeightPx: Int
        get() = if (childCount > 0) getChildAt(0).measuredHeight else 0

    init {
        clipChildren = false
        clipToPadding = false
    }

    private fun applyChildScale() {
        val child = if (childCount > 0) getChildAt(0) else return
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = uiScale
        child.scaleY = uiScale
    }

    override fun onViewAdded(child: View?) {
        super.onViewAdded(child)
        applyChildScale()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val child = if (childCount > 0) getChildAt(0) else null
        if (child == null || child.visibility == View.GONE) {
            setMeasuredDimension(0, 0)
            return
        }
        val unspec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        child.measure(unspec, unspec)
        val scaledW = XepGachFloatingScalePolicy.scaledDimension(child.measuredWidth, uiScale)
        val scaledH = XepGachFloatingScalePolicy.scaledDimension(child.measuredHeight, uiScale)
        setMeasuredDimension(scaledW, scaledH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = if (childCount > 0) getChildAt(0) else return
        if (child.visibility == View.GONE) return
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
        applyChildScale()
    }
}

/**
 * Per-region controller binding [XepGachSession] to a VirtualDisplayOverlayWindow.
 * Captures frames directly from the window's [TextureView] (zero MediaProjection
 * permission required) and injects touch/drag/hold gestures through that region's
 * isolated [VirtualDisplayTouchBridge.Client].
 */
class VirtualDisplayXepGachController @JvmOverloads constructor(
    private val context: Context,
    private val regionId: Int,
    private val overlayContainer: FrameLayout,
    private val textureView: TextureView,
    private val virtualWidth: Int,
    private val virtualHeight: Int,
    private val touchClientProvider: TouchClientProvider,
    private val stateListener: StateListener? = null,
    private val sessionProvider: SessionProvider? = null
) {
    fun interface TouchClientProvider {
        fun getTouchBridge(): VirtualDisplayTouchBridge.Client?
    }

    fun interface StateListener {
        fun onStateChanged(active: Boolean, autoPlaying: Boolean)
    }

    fun interface SessionProvider {
        fun getSession(): VirtualDisplayManager.Session?
    }

    companion object {
        private const val TAG = "XepGachVD"
        private const val FRAME_RETRY_DELAY_MS = 100L
        private const val BASE_EMERGENCY_MARGIN_DP = 6f
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val destroyed = AtomicBoolean(false)
    private val density = context.resources.displayMetrics.density
    private val baseEmergencyMarginPx = (BASE_EMERGENCY_MARGIN_DP * density).roundToInt().coerceAtLeast(4)

    private var session: XepGachSession? = null
    private var pixelBuffer: ByteBuffer? = null
    private var reusableBitmap: Bitmap? = null
    private val captureBusy = AtomicBoolean(false)
    private var floatingWrapper: ScaledViewWrapper? = null
    private var emergencyWrapper: ScaledViewWrapper? = null
    private var currentUiScale: Float = 1f

    private var hasNormalizedAnchor = false
    private var anchorRx = 0f
    private var anchorRy = 0f
    private var pendingRawX: Int? = null
    private var pendingRawY: Int? = null
    private var pendingRepositionFromAnchor = false

    private val overlayLayoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (destroyed.get()) return@OnLayoutChangeListener
        val newW = r - l
        val newH = b - t
        val oldW = or - ol
        val oldH = ob - ot
        if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH)) {
            applyContainerResize(newW, newH)
        }
    }

    private val floatingWrapperLayoutListener = View.OnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
        if (destroyed.get()) return@OnLayoutChangeListener
        val wrapper = v as? ScaledViewWrapper ?: return@OnLayoutChangeListener
        val newW = r - l
        val newH = b - t
        val oldW = or - ol
        val oldH = ob - ot
        if (newW <= 0 || newH <= 0) return@OnLayoutChangeListener
        if (newW == oldW && newH == oldH && !pendingRepositionFromAnchor && pendingRawX == null) {
            return@OnLayoutChangeListener
        }
        val cw = overlayContainer.width
        val ch = overlayContainer.height
        if (cw <= 0 || ch <= 0) return@OnLayoutChangeListener

        val desiredScale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = cw,
            containerHeightPx = ch,
            density = density,
            unscaledWidthPx = wrapper.unscaledWidthPx,
            unscaledHeightPx = wrapper.unscaledHeightPx
        )
        if (abs(desiredScale - currentUiScale) > 0.005f) {
            currentUiScale = desiredScale
            wrapper.uiScale = desiredScale
            emergencyWrapper?.uiScale = desiredScale
            updateEmergencyMargins(desiredScale)
        }

        val effW = if (wrapper.unscaledWidthPx > 0) {
            XepGachFloatingScalePolicy.scaledDimension(wrapper.unscaledWidthPx, currentUiScale)
        } else newW
        val effH = if (wrapper.unscaledHeightPx > 0) {
            XepGachFloatingScalePolicy.scaledDimension(wrapper.unscaledHeightPx, currentUiScale)
        } else newH

        when {
            !hasNormalizedAnchor && pendingRawX != null && pendingRawY != null -> {
                val clampedX = XepGachFloatingScalePolicy.clampPosition(pendingRawX ?: 0, cw, effW)
                val clampedY = XepGachFloatingScalePolicy.clampPosition(pendingRawY ?: 0, ch, effH)
                wrapper.translationX = clampedX.toFloat()
                wrapper.translationY = clampedY.toFloat()
                anchorRx = XepGachFloatingScalePolicy.anchorFromPosition(clampedX, cw, effW)
                anchorRy = XepGachFloatingScalePolicy.anchorFromPosition(clampedY, ch, effH)
                hasNormalizedAnchor = true
                pendingRawX = null
                pendingRawY = null
                pendingRepositionFromAnchor = false
            }
            hasNormalizedAnchor && pendingRepositionFromAnchor -> {
                val newX = XepGachFloatingScalePolicy.positionFromAnchor(anchorRx, cw, effW)
                val newY = XepGachFloatingScalePolicy.positionFromAnchor(anchorRy, ch, effH)
                wrapper.translationX = newX.toFloat()
                wrapper.translationY = newY.toFloat()
                pendingRepositionFromAnchor = false
            }
            else -> {
                // Floating panel expanded/collapsed in place: keep top-left steady unless clipping edge.
                val curX = wrapper.translationX.roundToInt()
                val curY = wrapper.translationY.roundToInt()
                val clampedX = XepGachFloatingScalePolicy.clampPosition(curX, cw, effW)
                val clampedY = XepGachFloatingScalePolicy.clampPosition(curY, ch, effH)
                if (clampedX != curX) wrapper.translationX = clampedX.toFloat()
                if (clampedY != curY) wrapper.translationY = clampedY.toFloat()
            }
        }
    }

    init {
        overlayContainer.addOnLayoutChangeListener(overlayLayoutListener)
    }

    private val touchDispatcher = VirtualDisplayTouchDispatcher(
        clientProvider = { touchClientProvider.getTouchBridge() },
        frameWidth = virtualWidth,
        frameHeight = virtualHeight,
        handler = mainHandler
    )

    private val host = object : XepGachHost {
        override val sessionId: String = "vd_r$regionId"
        override val gestureDispatcher: XepGachGestureDispatcher = touchDispatcher
        override val usesEmbeddedContainer: Boolean = true
        override val overlayOffsetX: Float = 0f
        override val overlayOffsetY: Float = 0f

        override fun canShowUi(): Boolean = true

        override fun currentOverlayBounds(): Rect = Rect(0, 0, virtualWidth, virtualHeight)

        override fun uiBounds(): Rect {
            val w = overlayContainer.width.takeIf { it > 0 } ?: virtualWidth
            val h = overlayContainer.height.takeIf { it > 0 } ?: virtualHeight
            return Rect(0, 0, w, h)
        }

        override fun floatingVisualWidth(floatingView: View): Int {
            val wrapperW = floatingWrapper?.width ?: 0
            if (wrapperW > 0) return wrapperW
            return XepGachFloatingScalePolicy.scaledDimension(floatingView.width, currentUiScale)
        }

        override fun floatingVisualHeight(floatingView: View): Int {
            val wrapperH = floatingWrapper?.height ?: 0
            if (wrapperH > 0) return wrapperH
            return XepGachFloatingScalePolicy.scaledDimension(floatingView.height, currentUiScale)
        }

        override fun currentFloatingX(floatingView: View): Int {
            return floatingWrapper?.translationX?.roundToInt() ?: pendingRawX ?: 0
        }

        override fun currentFloatingY(floatingView: View): Int {
            return floatingWrapper?.translationY?.roundToInt() ?: pendingRawY ?: 0
        }

        override fun isCaptureReady(): Boolean {
            if (destroyed.get()) return false
            val sess = sessionProvider?.getSession()
            if (sess != null && sess.supportsOffscreenFrameGrab()) {
                return true
            }
            return textureView.isAvailable
        }

        override fun requestNextFrame(delayMs: Long) {
            scheduleFrameGrab(delayMs)
        }

        override fun attachViews(floatingView: View?, emergencyView: View?, overlayView: View?) {
            val attachFn = Runnable {
                if (destroyed.get()) return@Runnable
                overlayContainer.visibility = View.VISIBLE
                val cw = overlayContainer.width.takeIf { it > 0 } ?: virtualWidth
                val ch = overlayContainer.height.takeIf { it > 0 } ?: virtualHeight
                currentUiScale = XepGachFloatingScalePolicy.computeScale(cw, ch, density)

                if (overlayView != null && overlayView.parent == null) {
                    overlayContainer.addView(
                        overlayView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
                if (floatingView != null && floatingView.parent == null) {
                    val wrapper = ScaledViewWrapper(context).apply {
                        uiScale = currentUiScale
                        addView(
                            floatingView,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        )
                        addOnLayoutChangeListener(floatingWrapperLayoutListener)
                    }
                    floatingWrapper = wrapper
                    val lp = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.START
                    )
                    overlayContainer.addView(wrapper, lp)
                    if (hasNormalizedAnchor) {
                        pendingRepositionFromAnchor = true
                    } else if (pendingRawX == null || pendingRawY == null) {
                        val initMargin = XepGachFloatingScalePolicy.scaledMarginPx(
                            (4f * density).roundToInt(),
                            currentUiScale
                        )
                        pendingRawX = initMargin
                        pendingRawY = initMargin
                    }
                }
                if (emergencyView != null && emergencyView.parent == null) {
                    val wrapper = ScaledViewWrapper(context).apply {
                        uiScale = currentUiScale
                        addView(
                            emergencyView,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        )
                    }
                    emergencyWrapper = wrapper
                    val margin = XepGachFloatingScalePolicy.scaledMarginPx(baseEmergencyMarginPx, currentUiScale)
                    val lp = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END
                    ).apply {
                        topMargin = margin
                        marginEnd = margin
                    }
                    overlayContainer.addView(wrapper, lp)
                }
                overlayContainer.bringToFront()
                overlayContainer.requestLayout()
                notifyState()
                if (overlayContainer.width > 0 && overlayContainer.height > 0) {
                    applyContainerResize(overlayContainer.width, overlayContainer.height)
                    LaunchDiagnostics.record(
                        "XepGachVD views attached: region=$regionId; containerSize=${overlayContainer.width}x${overlayContainer.height}; uiScale=$currentUiScale"
                    )
                } else {
                    overlayContainer.post {
                        if (!destroyed.get()) {
                            if (overlayContainer.width > 0 && overlayContainer.height > 0) {
                                applyContainerResize(overlayContainer.width, overlayContainer.height)
                            }
                            LaunchDiagnostics.record(
                                "XepGachVD views attached: region=$regionId; containerSize=${overlayContainer.width}x${overlayContainer.height}; uiScale=$currentUiScale"
                            )
                        }
                    }
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                attachFn.run()
            } else {
                mainHandler.post(attachFn)
            }
        }

        override fun updateFloatingViewPosition(floatingView: View, x: Int, y: Int) {
            val wrapper = floatingWrapper
            if (wrapper == null) {
                pendingRawX = x
                pendingRawY = y
                return
            }
            val cw = overlayContainer.width
            val ch = overlayContainer.height
            val vw = floatingVisualWidth(floatingView)
            val vh = floatingVisualHeight(floatingView)
            val clampedX = XepGachFloatingScalePolicy.clampPosition(x, cw, vw)
            val clampedY = XepGachFloatingScalePolicy.clampPosition(y, ch, vh)
            wrapper.translationX = clampedX.toFloat()
            wrapper.translationY = clampedY.toFloat()
            pendingRepositionFromAnchor = false
            if (cw > 0 && ch > 0 && vw > 0 && vh > 0) {
                anchorRx = XepGachFloatingScalePolicy.anchorFromPosition(clampedX, cw, vw)
                anchorRy = XepGachFloatingScalePolicy.anchorFromPosition(clampedY, ch, vh)
                hasNormalizedAnchor = true
                pendingRawX = null
                pendingRawY = null
            } else {
                pendingRawX = x
                pendingRawY = y
            }
        }

        override fun updateFloatingNormalizedPosition(floatingView: View, rx: Float, ry: Float) {
            anchorRx = rx.coerceIn(0f, 1f)
            anchorRy = ry.coerceIn(0f, 1f)
            hasNormalizedAnchor = true
            pendingRawX = null
            pendingRawY = null
            val wrapper = floatingWrapper ?: return
            val cw = overlayContainer.width
            val ch = overlayContainer.height
            if (cw > 0 && ch > 0) {
                val vw = floatingVisualWidth(floatingView)
                val vh = floatingVisualHeight(floatingView)
                wrapper.translationX = XepGachFloatingScalePolicy.positionFromAnchor(anchorRx, cw, vw).toFloat()
                wrapper.translationY = XepGachFloatingScalePolicy.positionFromAnchor(anchorRy, ch, vh).toFloat()
                pendingRepositionFromAnchor = (vw <= 0 || vh <= 0)
            } else {
                pendingRepositionFromAnchor = true
            }
        }

        override fun detachViews(floatingView: View?, emergencyView: View?, overlayView: View?) {
            val removeFn = Runnable {
                detachSingleView(overlayView)
                floatingWrapper?.removeOnLayoutChangeListener(floatingWrapperLayoutListener)
                detachSingleView(floatingView)
                detachSingleView(floatingWrapper)
                floatingWrapper = null
                detachSingleView(emergencyView)
                detachSingleView(emergencyWrapper)
                emergencyWrapper = null
                pendingRepositionFromAnchor = false
                overlayContainer.visibility = View.GONE
                notifyState()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                removeFn.run()
            } else {
                mainHandler.post(removeFn)
            }
        }

        override fun onStopTriggered() {
            notifyState()
        }

        override fun onExitRequested() {
            stop()
        }

        override fun onMissingAccessibility() {
            mainHandler.post {
                OverlayDisplayContext.showToast(
                    context,
                    "Touch bridge chưa kết nối cho vùng $regionId; hãy thử mở lại cửa sổ.",
                    Toast.LENGTH_SHORT
                )
            }
        }
    }

    private fun applyContainerResize(containerW: Int, containerH: Int) {
        val fWrapper = floatingWrapper
        val eWrapper = emergencyWrapper
        val newScale = XepGachFloatingScalePolicy.computeScale(
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            density = density,
            unscaledWidthPx = fWrapper?.unscaledWidthPx ?: 0,
            unscaledHeightPx = fWrapper?.unscaledHeightPx ?: 0
        )
        currentUiScale = newScale

        if (fWrapper != null) {
            fWrapper.uiScale = newScale
            val visW = if (fWrapper.unscaledWidthPx > 0) {
                XepGachFloatingScalePolicy.scaledDimension(fWrapper.unscaledWidthPx, newScale)
            } else fWrapper.width
            val visH = if (fWrapper.unscaledHeightPx > 0) {
                XepGachFloatingScalePolicy.scaledDimension(fWrapper.unscaledHeightPx, newScale)
            } else fWrapper.height

            if (hasNormalizedAnchor) {
                fWrapper.translationX = XepGachFloatingScalePolicy.positionFromAnchor(anchorRx, containerW, visW).toFloat()
                fWrapper.translationY = XepGachFloatingScalePolicy.positionFromAnchor(anchorRy, containerH, visH).toFloat()
                pendingRepositionFromAnchor = true
            } else if (pendingRawX != null && pendingRawY != null && visW > 0 && visH > 0) {
                val clampedX = XepGachFloatingScalePolicy.clampPosition(pendingRawX ?: 0, containerW, visW)
                val clampedY = XepGachFloatingScalePolicy.clampPosition(pendingRawY ?: 0, containerH, visH)
                fWrapper.translationX = clampedX.toFloat()
                fWrapper.translationY = clampedY.toFloat()
                anchorRx = XepGachFloatingScalePolicy.anchorFromPosition(clampedX, containerW, visW)
                anchorRy = XepGachFloatingScalePolicy.anchorFromPosition(clampedY, containerH, visH)
                hasNormalizedAnchor = true
                pendingRawX = null
                pendingRawY = null
            }
        }

        if (eWrapper != null) {
            eWrapper.uiScale = newScale
            updateEmergencyMargins(newScale)
        }
    }

    private fun updateEmergencyMargins(scale: Float) {
        val eWrapper = emergencyWrapper ?: return
        val lp = eWrapper.layoutParams as? FrameLayout.LayoutParams ?: return
        val margin = XepGachFloatingScalePolicy.scaledMarginPx(baseEmergencyMarginPx, scale)
        if (lp.topMargin != margin || lp.marginEnd != margin) {
            lp.topMargin = margin
            lp.marginEnd = margin
            eWrapper.layoutParams = lp
        }
    }

    private fun detachSingleView(view: View?) {
        val parent = view?.parent as? ViewGroup ?: return
        parent.removeView(view)
    }

    fun isActive(): Boolean = session?.isSessionRunning == true

    fun isAutoPlaying(): Boolean = session?.isAutoPlayActive() == true

    fun canControlAuto(): Boolean = !destroyed.get() && host.gestureDispatcher.isReady()

    fun setAutoPlaying(enabled: Boolean) {
        if (destroyed.get()) return
        if (enabled) {
            if (!canControlAuto()) return
            start()
            session?.startFullAuto()
        } else if (isAutoPlaying()) {
            session?.stopAutomationImmediately("web-control")
        }
        notifyState()
    }

    fun toggle() {
        if (destroyed.get()) return
        if (isActive()) {
            stop()
        } else {
            start()
        }
    }

    fun start() {
        if (destroyed.get() || isActive()) return
        LaunchDiagnostics.record("XepGachVD start: region=$regionId")
        val newSession = XepGachSession(context, host)
        session = newSession
        newSession.start()
        if (!newSession.isSessionRunning) {
            LaunchDiagnostics.record("XepGachVD start aborted (session not running): region=$regionId")
            session = null
            notifyState()
            return
        }
        newSession.initializeFrameGeometry(
            frameWidth = virtualWidth,
            frameHeight = virtualHeight,
            densityDpi = context.resources.displayMetrics.densityDpi
        )
        notifyState()
    }

    fun stop() {
        val current = session ?: return
        session = null
        mainHandler.removeCallbacksAndMessages(null)
        current.destroy()
        LaunchDiagnostics.record("XepGachVD stopped: region=$regionId")
        notifyState()
    }

    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        overlayContainer.removeOnLayoutChangeListener(overlayLayoutListener)
        stop()
        captureExecutor.shutdownNow()
        if (captureBusy.compareAndSet(false, true)) {
            reusableBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
        reusableBitmap = null
    }

    private fun notifyState() {
        val current = session
        stateListener?.onStateChanged(
            current?.isSessionRunning == true,
            current?.isAutoPlayActive() == true
        )
    }

    private fun scheduleFrameGrab(delayMs: Long) {
        mainHandler.postDelayed({
            if (destroyed.get()) return@postDelayed
            val activeSession = session ?: return@postDelayed
            if (!activeSession.wantsFrame()) return@postDelayed

            val shellSession = sessionProvider?.getSession()
            val useOffscreenShellGrab = shellSession != null && shellSession.supportsOffscreenFrameGrab()
            val requiredBytes = virtualWidth * virtualHeight * 4

            if (useOffscreenShellGrab) {
                if (!captureBusy.compareAndSet(false, true)) {
                    scheduleFrameGrab(FRAME_RETRY_DELAY_MS)
                    return@postDelayed
                }
                captureExecutor.execute {
                    if (destroyed.get()) {
                        captureBusy.set(false)
                        return@execute
                    }
                    try {
                        val buf = pixelBuffer?.takeIf { it.capacity() >= requiredBytes }
                            ?: ByteBuffer.allocateDirect(requiredBytes).also { pixelBuffer = it }
                        val ok = shellSession!!.grabLatestRgbaFrame(buf)
                        captureBusy.set(false)
                        if (!ok) {
                            scheduleFrameGrab(FRAME_RETRY_DELAY_MS)
                            return@execute
                        }
                        buf.rewind()
                        activeSession.onFrameCaptured(
                            buffer = buf,
                            frameWidth = virtualWidth,
                            frameHeight = virtualHeight,
                            ps = 4,
                            rs = virtualWidth * 4
                        ) {
                            // Buffer is reused synchronously on single-thread executor.
                        }
                        mainHandler.post { notifyState() }
                    } catch (error: Exception) {
                        captureBusy.set(false)
                        Log.e(TAG, "ShellVD offscreen frame dispatch error region=$regionId", error)
                        scheduleFrameGrab(FRAME_RETRY_DELAY_MS)
                    }
                }
                return@postDelayed
            }

            if (!textureView.isAvailable || !captureBusy.compareAndSet(false, true)) {
                scheduleFrameGrab(FRAME_RETRY_DELAY_MS)
                return@postDelayed
            }

            val targetBitmap = reusableBitmap
                ?.takeIf { !it.isRecycled && it.width == virtualWidth && it.height == virtualHeight }
                ?: Bitmap.createBitmap(virtualWidth, virtualHeight, Bitmap.Config.ARGB_8888)
                    .also { reusableBitmap = it }

            val bmp: Bitmap? = try {
                textureView.getBitmap(targetBitmap)
            } catch (error: Exception) {
                Log.w(TAG, "getBitmap failed region=$regionId", error)
                null
            }

            if (bmp == null) {
                captureBusy.set(false)
                scheduleFrameGrab(FRAME_RETRY_DELAY_MS)
                return@postDelayed
            }

            captureExecutor.execute {
                if (destroyed.get()) {
                    captureBusy.set(false)
                    return@execute
                }
                try {
                    val buf = pixelBuffer?.takeIf { it.capacity() >= requiredBytes }
                        ?: ByteBuffer.allocateDirect(requiredBytes).also { pixelBuffer = it }
                    buf.clear()
                    bmp.copyPixelsToBuffer(buf)
                    buf.rewind()
                    captureBusy.set(false)

                    activeSession.onFrameCaptured(
                        buffer = buf,
                        frameWidth = virtualWidth,
                        frameHeight = virtualHeight,
                        ps = 4,
                        rs = virtualWidth * 4
                    ) {
                        // Buffer is reused synchronously on single-thread executor.
                    }
                    mainHandler.post { notifyState() }
                } catch (error: Exception) {
                    captureBusy.set(false)
                    Log.e(TAG, "VD frame dispatch error region=$regionId", error)
                }
            }
        }, delayMs.coerceAtLeast(0L))
    }
}
