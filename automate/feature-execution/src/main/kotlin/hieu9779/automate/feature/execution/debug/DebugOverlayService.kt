package hieu9779.automate.feature.execution.debug

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.IBinder
import android.view.WindowManager
import android.widget.FrameLayout
import timber.log.Timber

class DebugOverlayService : Service() {
    
    private var overlayView: DebugOverlayView? = null
    private val windowManager: WindowManager by lazy {
        getSystemService(WINDOW_SERVICE) as WindowManager
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> showOverlay()
            ACTION_HIDE -> hideOverlay()
            ACTION_HIGHLIGHT_REGION -> {
                val x = intent.getIntExtra(EXTRA_X, 0)
                val y = intent.getIntExtra(EXTRA_Y, 0)
                val width = intent.getIntExtra(EXTRA_WIDTH, 0)
                val height = intent.getIntExtra(EXTRA_HEIGHT, 0)
                val confidence = intent.getFloatExtra(EXTRA_CONFIDENCE, 0f)
                val color = intent.getIntExtra(EXTRA_COLOR, Color.GREEN)
                
                highlightRegion(x, y, width, height, confidence, color)
            }
            ACTION_SHOW_SEARCH_REGION -> {
                val x = intent.getIntExtra(EXTRA_X, 0)
                val y = intent.getIntExtra(EXTRA_Y, 0)
                val width = intent.getIntExtra(EXTRA_WIDTH, 0)
                val height = intent.getIntExtra(EXTRA_HEIGHT, 0)
                
                showSearchRegion(x, y, width, height)
            }
            ACTION_SHOW_ACTION_INFO -> {
                val actionType = intent.getStringExtra(EXTRA_ACTION_TYPE) ?: ""
                val coordinates = intent.getStringExtra(EXTRA_COORDINATES) ?: ""
                
                showActionInfo(actionType, coordinates)
            }
            ACTION_SHOW_NOT_FOUND -> {
                showNotFound()
            }
        }
        
        return START_STICKY
    }
    
    private fun showOverlay() {
        if (overlayView != null) return
        
        overlayView = DebugOverlayView(this).apply {
            // Ensure view extends into system bar areas
            systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            x = 0
            y = 0
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        
        windowManager.addView(overlayView, params)
        Timber.d("Debug overlay shown")
    }
    
    private fun hideOverlay() {
        overlayView?.let {
            windowManager.removeView(it)
            overlayView = null
        }
    }
    
    private fun highlightRegion(x: Int, y: Int, width: Int, height: Int, confidence: Float, color: Int) {
        overlayView?.highlightRegion(x, y, width, height, confidence, color)
    }
    
    private fun showSearchRegion(x: Int, y: Int, width: Int, height: Int) {
        overlayView?.showSearchRegion(x, y, width, height)
    }
    
    private fun showActionInfo(actionType: String, coordinates: String) {
        overlayView?.showActionInfo(actionType, coordinates)
    }
    
    private fun showNotFound() {
        overlayView?.showNotFound()
    }
    
    override fun onBind(intent: Intent?): IBinder? = null
    
    companion object {
        const val ACTION_SHOW = "show"
        const val ACTION_HIDE = "hide"
        const val ACTION_HIGHLIGHT_REGION = "highlight_region"
        const val ACTION_SHOW_SEARCH_REGION = "show_search_region"
        const val ACTION_SHOW_ACTION_INFO = "show_action_info"
        const val ACTION_SHOW_NOT_FOUND = "show_not_found"
        
        const val EXTRA_X = "x"
        const val EXTRA_Y = "y"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_CONFIDENCE = "confidence"
        const val EXTRA_ACTION_TYPE = "action_type"
        const val EXTRA_COORDINATES = "coordinates"
        const val EXTRA_COLOR = "color"
        const val EXTRA_TYPE = "type"
        
        const val TYPE_MATCH = 1
        const val TYPE_SEARCH_REGION = 2
    }
}

class DebugOverlayView(context: Context) : FrameLayout(context) {
    
    private var highlightRect: RectF? = null
    private var searchRegionRect: RectF? = null
    private var highlightConfidence: Float = 0f
    private var actionInfo: String = ""
    private var highlightColor: Int = Color.GREEN
    
    private val paint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        color = Color.GREEN
        alpha = 200
    }
    
    private val searchRegionPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.YELLOW
        alpha = 150
        pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }
    
    private val textPaint = Paint().apply {
        textSize = 48f
        color = Color.WHITE
        style = Paint.Style.FILL
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    
    init {
        setWillNotDraw(false)
    }
    
    fun highlightRegion(x: Int, y: Int, width: Int, height: Int, confidence: Float, color: Int) {
        highlightRect = RectF(
            x.toFloat(),
            y.toFloat(),
            (x + width).toFloat(),
            (y + height).toFloat()
        )
        highlightConfidence = confidence
        highlightColor = color
        paint.color = color
        invalidate()
        
        // Auto-clear after 50ms for realtime effect
        postDelayed({
            highlightRect = null
            invalidate()
        }, 50)
    }
    
    fun showSearchRegion(x: Int, y: Int, width: Int, height: Int) {
        searchRegionRect = RectF(
            x.toFloat(),
            y.toFloat(),
            (x + width).toFloat(),
            (y + height).toFloat()
        )
        invalidate()
        
        // Auto-clear after 50ms
        postDelayed({
            searchRegionRect = null
            invalidate()
        }, 50)
    }
    
    fun showActionInfo(actionType: String, coordinates: String) {
        actionInfo = "$actionType @ $coordinates"
        invalidate()
        
        postDelayed({
            actionInfo = ""
            invalidate()
        }, 3000)
    }
    
    fun showNotFound() {
        actionInfo = "❌ Template NOT FOUND"
        invalidate()
        
        postDelayed({
            actionInfo = ""
            invalidate()
        }, 1500)
    }
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        // Draw search region
        searchRegionRect?.let { rect ->
            canvas.drawRect(rect, searchRegionPaint)
        }
        
        // Draw highlighted region
        highlightRect?.let { rect ->
            paint.color = highlightColor
            canvas.drawRect(rect, paint)
            
            // Draw confidence text
            val confidenceText = String.format("%.2f%%", highlightConfidence * 100)
            canvas.drawText(
                confidenceText,
                rect.left + 10,
                rect.top - 10,
                textPaint
            )
        }
        
        // Draw action info
        if (actionInfo.isNotEmpty()) {
            canvas.drawText(
                actionInfo,
                50f,
                100f,
                textPaint
            )
        }
    }
}
