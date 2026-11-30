package com.xepgach

import com.xepgach.engine.BoardOverlayMaskPolicy
import com.xepgach.engine.BoardSamplingPolicy
import java.nio.ByteBuffer

/** Screenshot sampling with shared right-edge floating-icon overlay masking. */
internal object XepGachBoardFrameSampler {
    fun captureVisualBoardFrame(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int
    ): VisualBoardFrame {
        val colors = IntArray(gridSize * gridSize)
        val occupied = Array(gridSize) { IntArray(gridSize) }
        if (width <= 0 || height <= 0 || boardSize <= 0f || gridSize <= 0) {
            return VisualBoardFrame(colors = colors, occupied = occupied)
        }
        val geometry = BoardSamplingPolicy.Geometry(
            left = boardLeft,
            top = boardTop,
            size = boardSize,
            gridSize = gridSize
        )
        val pixelReader = BoardSamplingPolicy.PixelReader { x, y ->
            XepGachPopupDetector.pixelRgb(buffer, x, y, width, height, ps, rs)
        }
        val overlayMask = BoardOverlayMaskPolicy.detectRightEdgeIconMask(
            imageWidth = width,
            imageHeight = height,
            geometry = geometry,
            pixelReader = pixelReader
        )

        for (row in 0 until gridSize) {
            for (col in 0 until gridSize) {
                val evaluation = BoardOverlayMaskPolicy.evaluateCell(
                    imageWidth = width,
                    imageHeight = height,
                    geometry = geometry,
                    row = row,
                    col = col,
                    overlayMask = overlayMask,
                    pixelReader = pixelReader
                )
                colors[row * gridSize + col] = evaluation.representativeRgb
                occupied[row][col] = if (evaluation.occupied) 1 else 0
            }
        }
        return VisualBoardFrame(colors = colors, occupied = occupied)
    }

    fun captureBoardCellColors(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int
    ): IntArray = captureVisualBoardFrame(
        buffer, width, height, ps, rs, boardLeft, boardTop, boardSize, gridSize
    ).colors

    fun captureBoardOccupancy(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int
    ): Array<IntArray> = captureVisualBoardFrame(
        buffer, width, height, ps, rs, boardLeft, boardTop, boardSize, gridSize
    ).occupied
}
