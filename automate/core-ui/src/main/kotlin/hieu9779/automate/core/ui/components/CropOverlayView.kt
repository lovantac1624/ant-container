package hieu9779.automate.core.ui.components

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import timber.log.Timber
import kotlin.math.sqrt

/**
 * Custom view for template crop selection with resizable handles.
 * 
 * Features:
 * - Displays screenshot as background
 * - Drag to create initial selection rectangle
 * - 8 resize handles (4 corners + 4 edges)
 * - Move entire selection by dragging inside
 * - Dim overlay outside crop area
 * - Minimum size validation (50x50px)
 * 
 * Usage:
 *   val cropView = CropOverlayView(context)
 *   cropView.setScreenshot(bitmap)
 *   cropView.onCropRectChanged = { rect -> /* handle change */ }
 *   val cropped = cropView.getCroppedBitmap()
 */
class CropOverlayView(context: Context) : View(context) {
    
    private var screenshot: Bitmap? = null
    private var cropRect: RectF? = null
    
    // Paint for bitmap rendering (with filter for better quality)
    private val bitmapPaint = Paint().apply {
        isFilterBitmap = true // Enable bilinear filtering for smoother scaling
        isAntiAlias = true
        isDither = true // Better color rendering
    }
    
    // Paint objects
    private val paint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
        isAntiAlias = true
    }
    
    private val dimPaint = Paint().apply {
        color = Color.parseColor("#AA000000") // 67% transparent black
        style = Paint.Style.FILL
    }
    
    private val handlePaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    
    private val handleStrokePaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }
    
    // Constants
    private val MIN_CROP_SIZE = 50f
    private val HANDLE_RADIUS = 30f
    
    // Touch handling state
    private var isDragging = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var activeHandle: Handle? = null
    
    // Callback for crop rect changes
    var onCropRectChanged: ((Rect?) -> Unit)? = null
    
    /**
     * Handle types for resize operations.
     */
    enum class Handle {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
        TOP, BOTTOM, LEFT, RIGHT,
        INSIDE // Dragging entire crop rect
    }
    
    private var imageDrawRect: RectF? = null

    /**
     * Sets the screenshot bitmap to display as background.
     */
    fun setScreenshot(bitmap: Bitmap) {
        screenshot = bitmap
        invalidate()
        Timber.d("Screenshot set: ${bitmap.width}x${bitmap.height}")
    }
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        // Draw screenshot background with filtering for better quality
        screenshot?.let { bitmap ->
            // Calculate scale to fit (FitCenter) to preserve aspect ratio
            val viewWidth = width.toFloat()
            val viewHeight = height.toFloat()
            val bitmapWidth = bitmap.width.toFloat()
            val bitmapHeight = bitmap.height.toFloat()
            
            val scale = kotlin.math.min(viewWidth / bitmapWidth, viewHeight / bitmapHeight)
            
            val scaledWidth = bitmapWidth * scale
            val scaledHeight = bitmapHeight * scale
            
            val left = (viewWidth - scaledWidth) / 2
            val top = (viewHeight - scaledHeight) / 2
            
            val destRect = RectF(left, top, left + scaledWidth, top + scaledHeight)
            imageDrawRect = destRect
            
            canvas.drawBitmap(bitmap, null, destRect, bitmapPaint)
        }
        
        // Draw crop overlay
        cropRect?.let { rect ->
            // Dim area outside crop
            canvas.drawRect(0f, 0f, width.toFloat(), rect.top, dimPaint) // Top
            canvas.drawRect(0f, rect.bottom, width.toFloat(), height.toFloat(), dimPaint) // Bottom
            canvas.drawRect(0f, rect.top, rect.left, rect.bottom, dimPaint) // Left
            canvas.drawRect(rect.right, rect.top, width.toFloat(), rect.bottom, dimPaint) // Right
            
            // Draw crop rectangle border
            canvas.drawRect(rect, paint)
            
            // Draw corner handles
            drawHandle(canvas, rect.left, rect.top)
            drawHandle(canvas, rect.right, rect.top)
            drawHandle(canvas, rect.left, rect.bottom)
            drawHandle(canvas, rect.right, rect.bottom)
            
            // Draw edge handles
            drawHandle(canvas, rect.centerX(), rect.top)
            drawHandle(canvas, rect.centerX(), rect.bottom)
            drawHandle(canvas, rect.left, rect.centerY())
            drawHandle(canvas, rect.right, rect.centerY())
        }
    }
    
    /**
     * Draws a resize handle at the specified position.
     */
    private fun drawHandle(canvas: Canvas, x: Float, y: Float) {
        canvas.drawCircle(x, y, HANDLE_RADIUS, handlePaint)
        canvas.drawCircle(x, y, HANDLE_RADIUS, handleStrokePaint)
    }
    
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (gestureDetector.onTouchEvent(event)) {
            return true
        }

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.x
                dragStartY = event.y
                
                cropRect?.let { rect ->
                    activeHandle = detectHandle(event.x, event.y, rect)
                }
                
                if (activeHandle == null && cropRect == null) {
                    if (!isQuickCaptureMode) {
                        // Start new crop selection ONLY in Manual Mode and within image bounds
                        val bounds = imageDrawRect
                        if (bounds != null && bounds.contains(event.x, event.y)) {
                            cropRect = RectF(event.x, event.y, event.x, event.y)
                            activeHandle = Handle.BOTTOM_RIGHT
                            Timber.d("Starting new crop selection")
                        }
                    }
                } else if (activeHandle == null && isQuickCaptureMode) {
                    // In Quick Mode, if we touch outside existing rect, do nothing (wait for tap)
                    // If we touch inside/handle, we allow adjustment below
                }
                
                // Only start dragging if we have an active handle (resize/move) 
                // OR if we just started a new selection in Manual Mode
                if (activeHandle != null) {
                    isDragging = true
                }
                return true
            }
            
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && cropRect != null) {
                    val rect = cropRect!!
                    
                    when (activeHandle) {
                        Handle.TOP_LEFT -> {
                            rect.left = event.x.coerceAtMost(rect.right - MIN_CROP_SIZE)
                            rect.top = event.y.coerceAtMost(rect.bottom - MIN_CROP_SIZE)
                        }
                        Handle.TOP_RIGHT -> {
                            rect.right = event.x.coerceAtLeast(rect.left + MIN_CROP_SIZE)
                            rect.top = event.y.coerceAtMost(rect.bottom - MIN_CROP_SIZE)
                        }
                        Handle.BOTTOM_LEFT -> {
                            rect.left = event.x.coerceAtMost(rect.right - MIN_CROP_SIZE)
                            rect.bottom = event.y.coerceAtLeast(rect.top + MIN_CROP_SIZE)
                        }
                        Handle.BOTTOM_RIGHT -> {
                            rect.right = event.x.coerceAtLeast(rect.left + MIN_CROP_SIZE)
                            rect.bottom = event.y.coerceAtLeast(rect.top + MIN_CROP_SIZE)
                        }
                        Handle.TOP -> {
                            rect.top = event.y.coerceAtMost(rect.bottom - MIN_CROP_SIZE)
                        }
                        Handle.BOTTOM -> {
                            rect.bottom = event.y.coerceAtLeast(rect.top + MIN_CROP_SIZE)
                        }
                        Handle.LEFT -> {
                            rect.left = event.x.coerceAtMost(rect.right - MIN_CROP_SIZE)
                        }
                        Handle.RIGHT -> {
                            rect.right = event.x.coerceAtLeast(rect.left + MIN_CROP_SIZE)
                        }
                        Handle.INSIDE -> {
                            val dx = event.x - dragStartX
                            val dy = event.y - dragStartY
                            rect.offset(dx, dy)
                            dragStartX = event.x
                            dragStartY = event.y
                        }
                        null -> {}
                    }
                    
                    // Constrain to image bounds (not screen bounds)
                    val bounds = imageDrawRect ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
                    rect.left = rect.left.coerceIn(bounds.left, bounds.right - MIN_CROP_SIZE)
                    rect.right = rect.right.coerceIn(bounds.left + MIN_CROP_SIZE, bounds.right)
                    rect.top = rect.top.coerceIn(bounds.top, bounds.bottom - MIN_CROP_SIZE)
                    rect.bottom = rect.bottom.coerceIn(bounds.top + MIN_CROP_SIZE, bounds.bottom)
                    
                    invalidate()
                    notifyCropRectChanged()
                }
                return true
            }
            
            MotionEvent.ACTION_UP -> {
                isDragging = false
                activeHandle = null
                Timber.d("Touch ended, crop rect: $cropRect")
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    
    /**
     * Detects which handle (if any) was touched.
     * 
     * Priority order:
     * 1. Corner handles (TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT)
     * 2. Edge handles (TOP, BOTTOM, LEFT, RIGHT)
     * 3. Inside handle (move entire rect)
     * 4. null (outside crop area)
     */
    private fun detectHandle(x: Float, y: Float, rect: RectF): Handle? {
        val touchRadius = HANDLE_RADIUS * 1.5f
        
        // Check corner handles first (priority)
        if (distance(x, y, rect.left, rect.top) < touchRadius) {
            Timber.d("Handle detected: TOP_LEFT")
            return Handle.TOP_LEFT
        }
        if (distance(x, y, rect.right, rect.top) < touchRadius) {
            Timber.d("Handle detected: TOP_RIGHT")
            return Handle.TOP_RIGHT
        }
        if (distance(x, y, rect.left, rect.bottom) < touchRadius) {
            Timber.d("Handle detected: BOTTOM_LEFT")
            return Handle.BOTTOM_LEFT
        }
        if (distance(x, y, rect.right, rect.bottom) < touchRadius) {
            Timber.d("Handle detected: BOTTOM_RIGHT")
            return Handle.BOTTOM_RIGHT
        }
        
        // Check edge handles
        if (distance(x, y, rect.centerX(), rect.top) < touchRadius) {
            Timber.d("Handle detected: TOP")
            return Handle.TOP
        }
        if (distance(x, y, rect.centerX(), rect.bottom) < touchRadius) {
            Timber.d("Handle detected: BOTTOM")
            return Handle.BOTTOM
        }
        if (distance(x, y, rect.left, rect.centerY()) < touchRadius) {
            Timber.d("Handle detected: LEFT")
            return Handle.LEFT
        }
        if (distance(x, y, rect.right, rect.centerY()) < touchRadius) {
            Timber.d("Handle detected: RIGHT")
            return Handle.RIGHT
        }
        
        // Check if inside crop rect (move entire rect)
        if (rect.contains(x, y)) {
            Timber.d("Handle detected: INSIDE")
            return Handle.INSIDE
        }
        
        Timber.d("No handle detected")
        return null
    }
    
    /**
     * Calculates distance between two points.
     */
    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2
        val dy = y1 - y2
        return sqrt(dx * dx + dy * dy)
    }
    
    /**
     * Notifies listener of crop rect changes.
     */
    private fun notifyCropRectChanged() {
        val rect = cropRect?.let {
            Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
        }
        onCropRectChanged?.invoke(rect)
    }
    
    /**
     * Returns the crop rectangle in the original bitmap's coordinate system.
     */
    fun getCropRect(): Rect? {
        val screenshot = this.screenshot ?: return null
        val rect = this.cropRect ?: return null
        val drawRect = this.imageDrawRect ?: return null
        
        // Calculate scale factor (Bitmap size vs Drawn size)
        val scaleX = screenshot.width.toFloat() / drawRect.width()
        val scaleY = screenshot.height.toFloat() / drawRect.height()
        
        // Map crop rect from View coordinates to Bitmap coordinates
        val relativeLeft = rect.left - drawRect.left
        val relativeTop = rect.top - drawRect.top
        val relativeRight = rect.right - drawRect.left
        val relativeBottom = rect.bottom - drawRect.top
        
        val bitmapRect = Rect(
            (relativeLeft * scaleX).toInt(),
            (relativeTop * scaleY).toInt(),
            (relativeRight * scaleX).toInt(),
            (relativeBottom * scaleY).toInt()
        )
        
        // Ensure bitmap rect is within bounds
        return Rect(
            bitmapRect.left.coerceIn(0, screenshot.width),
            bitmapRect.top.coerceIn(0, screenshot.height),
            bitmapRect.right.coerceIn(0, screenshot.width),
            bitmapRect.bottom.coerceIn(0, screenshot.height)
        )
    }

    /**
     * Returns the cropped bitmap from the current selection.
     * 
     * Handles scaling from View coordinates to Bitmap coordinates.
     * 
     * @return Cropped bitmap, or null if no screenshot or crop rect
     */
    fun getCroppedBitmap(): Bitmap? {
        val screenshot = this.screenshot ?: return null
        val safeRect = getCropRect() ?: return null
        
        // Validate size
        if (safeRect.width() <= 0 || safeRect.height() <= 0) {
            Timber.w("Invalid crop size: ${safeRect.width()}x${safeRect.height()}")
            return null
        }
        
        // Create cropped bitmap
        return try {
            Bitmap.createBitmap(
                screenshot,
                safeRect.left,
                safeRect.top,
                safeRect.width(),
                safeRect.height()
            )
        } catch (e: Exception) {
            Timber.e(e, "Failed to crop bitmap")
            null
        }
    }
    
    // Quick Capture State
    var isQuickCaptureMode: Boolean = false
        set(value) {
            field = value
            // Update visual feedback (e.g. border color)
            paint.color = if (value) Color.GREEN else Color.WHITE
            handlePaint.color = if (value) Color.GREEN else Color.WHITE
            handleStrokePaint.color = if (value) Color.GREEN else Color.WHITE
            invalidate()
        }
    
    var quickCaptureSize: Int = 100

    private val gestureDetector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (isQuickCaptureMode) {
                handleQuickCaptureTap(e.x, e.y)
                return true
            }
            return false
        }
    })

    private fun handleQuickCaptureTap(x: Float, y: Float) {
        val halfSize = quickCaptureSize / 2f
        
        // Use image bounds instead of screen bounds
        val bounds = imageDrawRect ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
        
        // Only allow tap inside image area
        if (!bounds.contains(x, y)) {
            return
        }
        
        var left = x - halfSize
        var top = y - halfSize
        var right = x + halfSize
        var bottom = y + halfSize
        
        // Constrain to image bounds
        if (left < bounds.left) {
            left = bounds.left
            right = bounds.left + quickCaptureSize
        }
        if (top < bounds.top) {
            top = bounds.top
            bottom = bounds.top + quickCaptureSize
        }
        if (right > bounds.right) {
            right = bounds.right
            left = bounds.right - quickCaptureSize
        }
        if (bottom > bounds.bottom) {
            bottom = bounds.bottom
            top = bounds.bottom - quickCaptureSize
        }
        
        val newRect = RectF(left, top, right, bottom)
        cropRect = newRect
        invalidate()
        notifyCropRectChanged()
    }
}
