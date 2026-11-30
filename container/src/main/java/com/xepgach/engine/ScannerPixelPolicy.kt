package com.xepgach.engine

/** Pure RGB threshold rules shared by the board and tray scanners. */
object ScannerPixelPolicy {
    data class BoardCellDecision(
        val occupied: Boolean,
        val ambiguous: Boolean
    )

    fun isStrictPiecePixel(r: Int, g: Int, b: Int): Boolean {
        val red = r.coerceIn(0, 255)
        val green = g.coerceIn(0, 255)
        val blue = b.coerceIn(0, 255)
        val max = maxOf(red, green, blue)
        val min = minOf(red, green, blue)
        val saturation = max - min
        val brightness = (red + green + blue) / 3
        return max >= 88 && saturation >= 30 && brightness >= 42
    }

    fun isBoardOccupiedPixel(r: Int, g: Int, b: Int): Boolean {
        val red = r.coerceIn(0, 255)
        val green = g.coerceIn(0, 255)
        val blue = b.coerceIn(0, 255)
        val max = maxOf(red, green, blue)
        val min = minOf(red, green, blue)
        val saturation = max - min
        if (max < 78) return false
        if (saturation >= 24) return true
        return max >= 135 && saturation >= 10
    }

    fun classifyBoardCell(occupiedSamples: Int, sampleCount: Int = 9): BoardCellDecision {
        if (sampleCount <= 0) return BoardCellDecision(occupied = false, ambiguous = true)
        val hits = occupiedSamples.coerceIn(0, sampleCount)
        val occupiedThreshold = maxOf(1, kotlin.math.ceil(sampleCount / 3.0).toInt())
        val ambiguousLow = maxOf(1, occupiedThreshold - 1)
        return BoardCellDecision(
            occupied = hits >= occupiedThreshold,
            ambiguous = hits in ambiguousLow..occupiedThreshold
        )
    }
}
