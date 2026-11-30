package com.xepgach

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/**
 * Overlay view rendering the detected 9x9 grid, source pieces and ordered move hints
 * inside either an embedded VirtualDisplay container or a system overlay window.
 */
@SuppressLint("ViewConstructor")
internal class XepGachOverlayView(
    context: Context,
    private val host: XepGachHost,
    private val stateProvider: () -> State
) : View(context) {

    data class State(
        val cleanCaptureActive: Boolean,
        val hasHintToShow: Boolean,
        val boardCalibrationMode: Boolean,
        val showDebugBoardState: Boolean,
        val captureFrameWidth: Int,
        val captureFrameHeight: Int,
        val detectedBoardLeft: Float,
        val detectedBoardTop: Float,
        val detectedBoardSize: Float,
        val gridSize: Int,
        val boardState: Array<IntArray>,
        val suggestedMoves: List<BestMove>,
        val currentBlocks: List<BlockShape>
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val moveColors = intArrayOf(
        Color.rgb(0, 235, 255),
        Color.rgb(255, 70, 220),
        Color.rgb(255, 210, 0)
    )

    // Preallocated to avoid per-frame DrawAllocation during onDraw().
    private val overlayLocation = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val state = stateProvider()
        if (
            state.cleanCaptureActive ||
            (!state.hasHintToShow && !state.boardCalibrationMode)
        ) {
            return
        }

        val frameWidth = state.captureFrameWidth.takeIf { it > 0 } ?: width
        val frameHeight = state.captureFrameHeight.takeIf { it > 0 } ?: height

        canvas.save()
        if (host.usesEmbeddedContainer) {
            val canvasScaleX = width.toFloat() / frameWidth.toFloat()
            val canvasScaleY = height.toFloat() / frameHeight.toFloat()
            canvas.scale(canvasScaleX, canvasScaleY)
        } else {
            getLocationOnScreen(overlayLocation)
            val ox = host.overlayOffsetX
            val oy = host.overlayOffsetY
            val viewIsPixelWindowInsideCapture =
                ox == 0f && oy == 0f &&
                    overlayLocation[0] >= 0 && overlayLocation[1] >= 0 &&
                    overlayLocation[0] + width <= frameWidth + 4 &&
                    overlayLocation[1] + height <= frameHeight + 4

            val canvasScaleX = if (ox != 0f || oy != 0f || viewIsPixelWindowInsideCapture) {
                1f
            } else {
                width.toFloat() / frameWidth.toFloat()
            }
            val canvasScaleY = if (ox != 0f || oy != 0f || viewIsPixelWindowInsideCapture) {
                1f
            } else {
                height.toFloat() / frameHeight.toFloat()
            }
            canvas.translate(ox - overlayLocation[0].toFloat(), oy - overlayLocation[1].toFloat())
            canvas.scale(canvasScaleX, canvasScaleY)
        }

        val sLeft = state.detectedBoardLeft
        val sTop = state.detectedBoardTop
        val sSize = state.detectedBoardSize
        val gridSize = state.gridSize
        val cell = sSize / gridSize

        paint.color = if (state.boardCalibrationMode) Color.CYAN else Color.WHITE
        paint.alpha = if (state.boardCalibrationMode) 230 else 75
        paint.strokeWidth = if (state.boardCalibrationMode) 5f else 3f

        for (i in 0..gridSize) {
            val p = i * cell
            canvas.drawLine(sLeft, sTop + p, sLeft + sSize, sTop + p, paint)
            canvas.drawLine(sLeft + p, sTop, sLeft + p, sTop + sSize, paint)
        }

        if (state.showDebugBoardState) {
            fillPaint.color = Color.argb(120, 255, 0, 0)
            for (r in 0 until gridSize) {
                for (c in 0 until gridSize) {
                    if (state.boardState[r][c] == 1) {
                        val x = sLeft + c * cell
                        val y = sTop + r * cell
                        canvas.drawRect(
                            x + 10,
                            y + 10,
                            x + cell - 10,
                            y + cell - 10,
                            fillPaint
                        )
                    }
                }
            }
        }

        state.suggestedMoves.forEachIndexed { moveIndex, move ->
            val block = state.currentBlocks.find { it.slotIndex == move.blockIndex }
                ?: return@forEachIndexed
            val color = moveColors[moveIndex % moveColors.size]

            fillPaint.color = Color.argb(
                82,
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
            paint.color = color
            paint.alpha = 245
            paint.strokeWidth = 5f

            var minTargetX = Float.MAX_VALUE
            var minTargetY = Float.MAX_VALUE
            var maxTargetX = -Float.MAX_VALUE
            var maxTargetY = -Float.MAX_VALUE

            val targetInset = maxOf(8f, cell * 0.16f)

            block.cells.forEach { p ->
                val x = sLeft + (move.col + p.x) * cell
                val y = sTop + (move.row + p.y) * cell

                canvas.drawRect(
                    x + targetInset,
                    y + targetInset,
                    x + cell - targetInset,
                    y + cell - targetInset,
                    fillPaint
                )
                canvas.drawRect(
                    x + targetInset,
                    y + targetInset,
                    x + cell - targetInset,
                    y + cell - targetInset,
                    paint
                )

                minTargetX = minOf(minTargetX, x)
                minTargetY = minOf(minTargetY, y)
                maxTargetX = maxOf(maxTargetX, x + cell)
                maxTargetY = maxOf(maxTargetY, y + cell)
            }

            textPaint.color = Color.WHITE
            textPaint.textSize = cell * 0.38f
            textPaint.setShadowLayer(5f, 0f, 0f, Color.BLACK)

            if (minTargetX != Float.MAX_VALUE) {
                val labelX = (minTargetX + maxTargetX) / 2f
                val labelY =
                    (minTargetY + maxTargetY) / 2f -
                        (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText("${moveIndex + 1}", labelX, labelY, textPaint)
            }

            paint.color = color
            paint.alpha = 255
            paint.strokeWidth = 6f

            var minSourceX = Float.MAX_VALUE
            var minSourceY = Float.MAX_VALUE

            block.cells.forEach { p ->
                val x = block.startX + p.x * block.cellSize
                val y = block.startY + p.y * block.cellSize

                canvas.drawRect(
                    x + 4,
                    y + 4,
                    x + block.cellSize - 4,
                    y + block.cellSize - 4,
                    paint
                )

                minSourceX = minOf(minSourceX, x)
                minSourceY = minOf(minSourceY, y)
            }

            if (minSourceX != Float.MAX_VALUE) {
                fillPaint.color = Color.argb(
                    220,
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                )
                val radius = block.cellSize * 0.30f
                val labelX = minSourceX + radius
                val labelY = minSourceY + radius
                canvas.drawCircle(labelX, labelY, radius, fillPaint)

                textPaint.color = Color.BLACK
                textPaint.textSize = block.cellSize * 0.38f
                textPaint.clearShadowLayer()
                val baseline = labelY - (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText("${moveIndex + 1}", labelX, baseline, textPaint)
            }

            textPaint.clearShadowLayer()
        }

        canvas.restore()
    }
}
