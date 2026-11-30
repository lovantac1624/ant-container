package com.xepgach.engine

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight tray-slot evidence scanner. It does not classify the shape; it
 * verifies whether enough coloured pixels exist for the full shape fitter to
 * treat an empty/rejected slot as suspicious instead of silently empty.
 */
object PieceSlotEvidencePolicy {
    data class Region(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    data class Evidence(
        val strictSamples: Int,
        val totalSamples: Int,
        val ratio: Float,
        val strong: Boolean,
        val ambiguous: Boolean
    )

    fun slotRegion(
        imageWidth: Int,
        imageHeight: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        slotIndex: Int
    ): Region {
        val safeGridSize = gridSize.coerceAtLeast(1)
        val safeSlot = slotIndex.coerceIn(0, 2)
        val boardCell = boardSize / safeGridSize.toFloat()
        val boardBottom = boardTop + boardSize
        val pieceAreaLeft = max(0f, boardLeft - boardCell * 0.22f)
        val pieceAreaRight = min(
            imageWidth.toFloat(),
            boardLeft + boardSize + boardCell * 0.22f
        )
        val slotWidth = (pieceAreaRight - pieceAreaLeft) / 3f
        val slotMargin = max(6f, boardCell * 0.08f)
        return Region(
            left = max(
                0,
                (pieceAreaLeft + safeSlot * slotWidth + slotMargin).toInt()
            ),
            top = max(0, (boardBottom + boardCell * 0.10f).toInt()),
            right = min(
                imageWidth,
                (pieceAreaLeft + (safeSlot + 1) * slotWidth - slotMargin).toInt()
            ),
            bottom = min(
                imageHeight,
                (boardBottom + boardCell * 4.65f).toInt()
            )
        )
    }

    fun scan(
        imageWidth: Int,
        imageHeight: Int,
        region: Region,
        expectedCell: Float,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): Evidence {
        if (
            imageWidth <= 0 || imageHeight <= 0 ||
            region.right <= region.left || region.bottom <= region.top
        ) {
            return Evidence(0, 0, 0f, strong = false, ambiguous = true)
        }

        val step = max(2, (expectedCell / 19f).toInt())
        var total = 0
        var strict = 0
        var y = region.top
        while (y < region.bottom) {
            var x = region.left
            while (x < region.right) {
                if (x in 0 until imageWidth && y in 0 until imageHeight) {
                    val rgb = pixelReader.rgbAt(x, y)
                    val red = (rgb shr 16) and 0xFF
                    val green = (rgb shr 8) and 0xFF
                    val blue = rgb and 0xFF
                    if (ScannerPixelPolicy.isStrictPiecePixel(red, green, blue)) strict++
                    total++
                }
                x += step
            }
            y += step
        }

        if (total <= 0) return Evidence(0, 0, 0f, strong = false, ambiguous = true)
        val strongThreshold = max(18, ceil(total * 0.008).toInt())
        val ambiguousThreshold = max(6, ceil(total * 0.003).toInt())
        val strong = strict >= strongThreshold
        val ambiguous = !strong && strict >= ambiguousThreshold
        return Evidence(
            strictSamples = strict,
            totalSamples = total,
            ratio = strict.toFloat() / total.toFloat(),
            strong = strong,
            ambiguous = ambiguous
        )
    }
}
