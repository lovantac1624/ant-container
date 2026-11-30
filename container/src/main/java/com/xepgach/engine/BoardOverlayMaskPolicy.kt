package com.xepgach.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Pure detector and cell evaluator for transient fixed-edge in-game floating icons
 * (e.g. event/chest badge with red notification circle and countdown timer overlapping
 * the right edge of the 9x9 board).
 *
 * Layer 1: Detects the red notification badge cluster along the right edge of the board
 * and masks the measured icon+timer bounding boxes so only unoccluded cell pixels are sampled.
 * Layer 2: Badge-less fallback on partial/right-edge cells that detects a clean dark empty-board
 * strip opposite a localized overlay, plus uniform-half color extraction for occupied edge cells.
 */
object BoardOverlayMaskPolicy {
    private val MASK_GRID_FRACS = floatArrayOf(0.14f, 0.32f, 0.50f, 0.68f, 0.86f)
    private val SPLIT_GRID_FRACS = floatArrayOf(0.16f, 0.32f, 0.50f, 0.68f, 0.84f)
    private const val MAX_RED_BADGE_SAMPLES = 512

    data class RectBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

        fun intersects(otherLeft: Float, otherTop: Float, otherRight: Float, otherBottom: Float): Boolean {
            return left <= otherRight && right >= otherLeft && top <= otherBottom && bottom >= otherTop
        }
    }

    data class OverlayMask(
        val badgeCenterX: Float,
        val badgeCenterY: Float,
        val upperBox: RectBounds,
        val lowerBox: RectBounds
    ) {
        fun contains(x: Int, y: Int): Boolean {
            val fx = x.toFloat()
            val fy = y.toFloat()
            return upperBox.contains(fx, fy) || lowerBox.contains(fx, fy)
        }

        fun intersectsCell(cellLeft: Float, cellTop: Float, cellSize: Float): Boolean {
            val cellRight = cellLeft + cellSize
            val cellBottom = cellTop + cellSize
            return upperBox.intersects(cellLeft, cellTop, cellRight, cellBottom) ||
                lowerBox.intersects(cellLeft, cellTop, cellRight, cellBottom)
        }
    }

    data class CellEvaluation(
        val occupied: Boolean,
        val ambiguous: Boolean,
        val hits: Int,
        val sampleCount: Int,
        val representativeRgb: Int,
        val maskedSamples: Int = 0,
        val splitFiltered: Boolean = false
    )

    fun isBadgeRedPixel(r: Int, g: Int, b: Int): Boolean {
        return r >= 115 && (r - g) >= 70 && (r - b) >= 80 && g <= 75 && b <= 60
    }

    fun isCleanEmptyBoardPixel(r: Int, g: Int, b: Int): Boolean {
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        return mx <= 72 && (mx - mn) <= 22
    }

    fun detectRightEdgeIconMask(
        imageWidth: Int,
        imageHeight: Int,
        geometry: BoardSamplingPolicy.Geometry,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): OverlayMask? {
        val gridSize = geometry.gridSize.coerceAtLeast(1)
        if (imageWidth <= 0 || imageHeight <= 0 || geometry.size <= 0f) return null
        val cell = geometry.size / gridSize.toFloat()
        if (cell < 8f) return null

        val boardRight = geometry.left + geometry.size
        val step = max(1, (cell * 0.08f + 0.5f).toInt())
        val x0 = max(0, (boardRight - cell * 0.75f).toInt())
        val x1 = min(imageWidth - 1, (boardRight + cell * 0.30f).toInt())
        val y0 = max(0, geometry.top.toInt())
        val y1 = min(imageHeight - 1, (geometry.top + geometry.size).toInt())
        if (x0 > x1 || y0 > y1) return null

        val redX = IntArray(MAX_RED_BADGE_SAMPLES)
        val redY = IntArray(MAX_RED_BADGE_SAMPLES)
        var redCount = 0

        var y = y0
        while (y <= y1 && redCount < MAX_RED_BADGE_SAMPLES) {
            var x = x0
            while (x <= x1 && redCount < MAX_RED_BADGE_SAMPLES) {
                val rgb = pixelReader.rgbAt(x, y)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                if (isBadgeRedPixel(r, g, b)) {
                    redX[redCount] = x
                    redY[redCount] = y
                    redCount++
                }
                x += step
            }
            y += step
        }

        if (redCount < 8) return null

        val radius = cell * 0.48f
        val samplesPerCell = cell / step.toFloat()
        val minHits = max(8, (0.12f * samplesPerCell * samplesPerCell).toInt())

        var bestCount = 0
        var bestAnchorIndex = -1
        for (i in 0 until redCount) {
            val cx = redX[i]
            val cy = redY[i]
            var count = 0
            for (j in 0 until redCount) {
                if (abs(redX[j] - cx) <= radius && abs(redY[j] - cy) <= radius) {
                    count++
                }
            }
            if (count > bestCount) {
                bestCount = count
                bestAnchorIndex = i
            }
        }

        if (bestCount < minHits || bestAnchorIndex < 0) return null

        val anchorX = redX[bestAnchorIndex]
        val anchorY = redY[bestAnchorIndex]
        var sumX = 0L
        var sumY = 0L
        var clusterCount = 0
        for (j in 0 until redCount) {
            if (abs(redX[j] - anchorX) <= radius && abs(redY[j] - anchorY) <= radius) {
                sumX += redX[j]
                sumY += redY[j]
                clusterCount++
            }
        }
        if (clusterCount < minHits) return null

        val bx = sumX.toFloat() / clusterCount.toFloat()
        val by = sumY.toFloat() / clusterCount.toFloat()
        if (bx < boardRight - cell * 0.55f) return null

        // Two-box geometry measured against the in-game right-edge chest icon + red badge + timer.
        val upperBox = RectBounds(
            left = bx - cell * 0.55f,
            top = by - cell * 0.50f,
            right = bx + cell * 0.45f,
            bottom = by + cell * 0.15f
        )
        val lowerBox = RectBounds(
            left = bx - cell * 0.88f,
            top = by + cell * 0.05f,
            right = bx + cell * 0.45f,
            bottom = by + cell * 0.74f
        )
        return OverlayMask(
            badgeCenterX = bx,
            badgeCenterY = by,
            upperBox = upperBox,
            lowerBox = lowerBox
        )
    }

    fun evaluateCell(
        imageWidth: Int,
        imageHeight: Int,
        geometry: BoardSamplingPolicy.Geometry,
        row: Int,
        col: Int,
        overlayMask: OverlayMask?,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): CellEvaluation {
        val gridSize = geometry.gridSize.coerceAtLeast(1)
        val cellSize = geometry.size / gridSize.toFloat()
        val cellLeft = geometry.left + col * cellSize
        val cellTop = geometry.top + row * cellSize

        if (overlayMask != null && overlayMask.intersectsCell(cellLeft, cellTop, cellSize)) {
            val maskedEval = evaluateMaskedCell(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                cellLeft = cellLeft,
                cellTop = cellTop,
                cellSize = cellSize,
                overlayMask = overlayMask,
                pixelReader = pixelReader
            )
            if (maskedEval != null) {
                return maskedEval
            }
        }

        val centerX = (cellLeft + cellSize * 0.5f).toInt()
        val centerY = (cellTop + cellSize * 0.5f).toInt()
        val occOffset = max(1, (cellSize * 0.20f).toInt())
        val colorOffset = (cellSize * 0.16f).toInt()

        var occupiedSamples = 0
        for (dy in -1..1) {
            for (dx in -1..1) {
                val px = centerX + dx * occOffset
                val py = centerY + dy * occOffset
                if (px !in 0 until imageWidth || py !in 0 until imageHeight) continue
                val rgb = pixelReader.rgbAt(px, py)
                if (isOccupiedPacked(rgb)) {
                    occupiedSamples++
                }
            }
        }

        var colorRed = 0L
        var colorGreen = 0L
        var colorBlue = 0L
        var colorCount = 0
        for (dy in -1..1) {
            for (dx in -1..1) {
                val px = (centerX + dx * colorOffset).coerceIn(0, imageWidth - 1)
                val py = (centerY + dy * colorOffset).coerceIn(0, imageHeight - 1)
                val rgb = pixelReader.rgbAt(px, py)
                colorRed += (rgb shr 16) and 0xFF
                colorGreen += (rgb shr 8) and 0xFF
                colorBlue += rgb and 0xFF
                colorCount++
            }
        }
        val standardRgb = packAverageRgb(colorRed, colorGreen, colorBlue, colorCount)

        // Badge-less fallback for partial-overlay cells (1..8/9 hits) or right-edge column cells.
        if (occupiedSamples in 1..8 || col == gridSize - 1) {
            val fallback = evaluatePartialOverlayFallback(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                cellLeft = cellLeft,
                cellTop = cellTop,
                cellSize = cellSize,
                isRightEdge = col == gridSize - 1,
                stdOccupiedHits = occupiedSamples,
                pixelReader = pixelReader
            )
            if (fallback != null) {
                return fallback
            }
        }

        val decision = ScannerPixelPolicy.classifyBoardCell(
            occupiedSamples = occupiedSamples,
            sampleCount = 9
        )
        return CellEvaluation(
            occupied = decision.occupied,
            ambiguous = decision.ambiguous,
            hits = occupiedSamples,
            sampleCount = 9,
            representativeRgb = standardRgb
        )
    }

    private fun evaluateMaskedCell(
        imageWidth: Int,
        imageHeight: Int,
        cellLeft: Float,
        cellTop: Float,
        cellSize: Float,
        overlayMask: OverlayMask,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): CellEvaluation? {
        val unmaskedRgbs = IntArray(25)
        val unmaskedOcc = BooleanArray(25)
        var unmaskedCount = 0
        var maskedCount = 0
        var occCount = 0

        for (fy in MASK_GRID_FRACS) {
            val py = (cellTop + fy * cellSize).toInt()
            if (py !in 0 until imageHeight) continue
            for (fx in MASK_GRID_FRACS) {
                val px = (cellLeft + fx * cellSize).toInt()
                if (px !in 0 until imageWidth) continue
                if (overlayMask.contains(px, py)) {
                    maskedCount++
                } else {
                    val rgb = pixelReader.rgbAt(px, py)
                    val occ = isOccupiedPacked(rgb)
                    unmaskedRgbs[unmaskedCount] = rgb
                    unmaskedOcc[unmaskedCount] = occ
                    unmaskedCount++
                    if (occ) occCount++
                }
            }
        }

        if (maskedCount == 0 || unmaskedCount < 3) return null

        val threshold = max(1, ceil(unmaskedCount * 0.45).toInt())
        val occupied = occCount >= threshold
        val ambiguous = unmaskedCount >= 6 && occCount in max(1, threshold - 1)..threshold

        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var matchCount = 0
        for (i in 0 until unmaskedCount) {
            if (unmaskedOcc[i] == occupied) {
                val rgb = unmaskedRgbs[i]
                rSum += (rgb shr 16) and 0xFF
                gSum += (rgb shr 8) and 0xFF
                bSum += rgb and 0xFF
                matchCount++
            }
        }
        val repRgb = if (matchCount >= 2) {
            packAverageRgb(rSum, gSum, bSum, matchCount)
        } else {
            averageRgbArray(unmaskedRgbs, unmaskedCount)
        }

        return CellEvaluation(
            occupied = occupied,
            ambiguous = ambiguous,
            hits = occCount,
            sampleCount = unmaskedCount,
            representativeRgb = repRgb,
            maskedSamples = maskedCount
        )
    }

    private fun evaluatePartialOverlayFallback(
        imageWidth: Int,
        imageHeight: Int,
        cellLeft: Float,
        cellTop: Float,
        cellSize: Float,
        isRightEdge: Boolean,
        stdOccupiedHits: Int,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): CellEvaluation? {
        val gridRgb = IntArray(25)
        val gridOcc = BooleanArray(25)
        val gridEmpty = BooleanArray(25)

        for (iy in 0 until 5) {
            val py = (cellTop + SPLIT_GRID_FRACS[iy] * cellSize).toInt().coerceIn(0, imageHeight - 1)
            for (ix in 0 until 5) {
                val px = (cellLeft + SPLIT_GRID_FRACS[ix] * cellSize).toInt().coerceIn(0, imageWidth - 1)
                val idx = iy * 5 + ix
                val rgb = pixelReader.rgbAt(px, py)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                gridRgb[idx] = rgb
                gridOcc[idx] = ScannerPixelPolicy.isBoardOccupiedPixel(r, g, b)
                gridEmpty[idx] = isCleanEmptyBoardPixel(r, g, b)
            }
        }

        var topOcc = 0
        var topEmpty = 0
        var botOcc = 0
        var botEmpty = 0
        var leftOcc = 0
        var leftEmpty = 0
        var rightOcc = 0
        var rightEmpty = 0

        for (iy in 0 until 5) {
            for (ix in 0 until 5) {
                val idx = iy * 5 + ix
                val occ = gridOcc[idx]
                val emp = gridEmpty[idx]
                if (iy <= 1) {
                    if (occ) topOcc++
                    if (emp) topEmpty++
                }
                if (iy >= 3) {
                    if (occ) botOcc++
                    if (emp) botEmpty++
                }
                if (ix <= 1) {
                    if (occ) leftOcc++
                    if (emp) leftEmpty++
                }
                if (ix >= 3) {
                    if (occ) rightOcc++
                    if (emp) rightEmpty++
                }
            }
        }

        // If an entire 40% edge strip is spotless empty board while the opposite strip is bright,
        // this cell is empty with a localized floating icon overlapping the opposite side.
        if (topEmpty >= 8 && topOcc <= 1 && botOcc >= 3) {
            return CellEvaluation(
                occupied = false,
                ambiguous = false,
                hits = 0,
                sampleCount = 10,
                representativeRgb = averageStripCleanEmpty(gridRgb, gridEmpty, stripKind = 0),
                splitFiltered = true
            )
        }
        if (botEmpty >= 8 && botOcc <= 1 && topOcc >= 3) {
            return CellEvaluation(
                occupied = false,
                ambiguous = false,
                hits = 0,
                sampleCount = 10,
                representativeRgb = averageStripCleanEmpty(gridRgb, gridEmpty, stripKind = 1),
                splitFiltered = true
            )
        }
        if (leftEmpty >= 8 && leftOcc <= 1 && rightOcc >= 3) {
            return CellEvaluation(
                occupied = false,
                ambiguous = false,
                hits = 0,
                sampleCount = 10,
                representativeRgb = averageStripCleanEmpty(gridRgb, gridEmpty, stripKind = 2),
                splitFiltered = true
            )
        }
        if (rightEmpty >= 8 && rightOcc <= 1 && leftOcc >= 3) {
            return CellEvaluation(
                occupied = false,
                ambiguous = false,
                hits = 0,
                sampleCount = 10,
                representativeRgb = averageStripCleanEmpty(gridRgb, gridEmpty, stripKind = 3),
                splitFiltered = true
            )
        }

        // Badge-less timer/icon overlapping one half of an occupied right-edge block:
        // prefer the color-uniform tile half so baseline/post-drop color diffs stay stable.
        if (isRightEdge && stdOccupiedHits >= 3) {
            val topSpread = stripRgbSpread(gridRgb, isBottom = false)
            val botSpread = stripRgbSpread(gridRgb, isBottom = true)
            if (topSpread > 85f && botSpread < 55f && botOcc >= 8) {
                return CellEvaluation(
                    occupied = true,
                    ambiguous = false,
                    hits = botOcc,
                    sampleCount = 10,
                    representativeRgb = averageHalfStripRgb(gridRgb, isBottom = true),
                    splitFiltered = true
                )
            }
            if (botSpread > 85f && topSpread < 55f && topOcc >= 8) {
                return CellEvaluation(
                    occupied = true,
                    ambiguous = false,
                    hits = topOcc,
                    sampleCount = 10,
                    representativeRgb = averageHalfStripRgb(gridRgb, isBottom = false),
                    splitFiltered = true
                )
            }
        }

        return null
    }

    private fun isOccupiedPacked(rgb: Int): Boolean {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return ScannerPixelPolicy.isBoardOccupiedPixel(r, g, b)
    }

    private fun packAverageRgb(rSum: Long, gSum: Long, bSum: Long, count: Int): Int {
        if (count <= 0) return 0
        val r = (rSum / count).toInt().coerceIn(0, 255)
        val g = (gSum / count).toInt().coerceIn(0, 255)
        val b = (bSum / count).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun averageRgbArray(rgbs: IntArray, count: Int): Int {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        for (i in 0 until count) {
            val rgb = rgbs[i]
            rSum += (rgb shr 16) and 0xFF
            gSum += (rgb shr 8) and 0xFF
            bSum += rgb and 0xFF
        }
        return packAverageRgb(rSum, gSum, bSum, count)
    }

    private fun averageStripCleanEmpty(
        gridRgb: IntArray,
        gridEmpty: BooleanArray,
        stripKind: Int
    ): Int {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0
        var fallbackR = 0L
        var fallbackG = 0L
        var fallbackB = 0L
        var fallbackCount = 0

        for (iy in 0 until 5) {
            for (ix in 0 until 5) {
                val inStrip = when (stripKind) {
                    0 -> iy <= 1
                    1 -> iy >= 3
                    2 -> ix <= 1
                    else -> ix >= 3
                }
                if (!inStrip) continue
                val idx = iy * 5 + ix
                val rgb = gridRgb[idx]
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                fallbackR += r
                fallbackG += g
                fallbackB += b
                fallbackCount++
                if (gridEmpty[idx]) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
        }
        return if (count > 0) {
            packAverageRgb(rSum, gSum, bSum, count)
        } else {
            packAverageRgb(fallbackR, fallbackG, fallbackB, fallbackCount)
        }
    }

    private fun averageHalfStripRgb(gridRgb: IntArray, isBottom: Boolean): Int {
        val rowRange = if (isBottom) 3..4 else 0..1
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0
        for (iy in rowRange) {
            for (ix in 0 until 5) {
                val rgb = gridRgb[iy * 5 + ix]
                rSum += (rgb shr 16) and 0xFF
                gSum += (rgb shr 8) and 0xFF
                bSum += rgb and 0xFF
                count++
            }
        }
        return packAverageRgb(rSum, gSum, bSum, count)
    }

    private fun stripRgbSpread(gridRgb: IntArray, isBottom: Boolean): Float {
        val rowRange = if (isBottom) 3..4 else 0..1
        var rSum = 0f
        var gSum = 0f
        var bSum = 0f
        for (iy in rowRange) {
            for (ix in 0 until 5) {
                val rgb = gridRgb[iy * 5 + ix]
                rSum += (rgb shr 16) and 0xFF
                gSum += (rgb shr 8) and 0xFF
                bSum += rgb and 0xFF
            }
        }
        val mr = rSum / 10f
        val mg = gSum / 10f
        val mb = bSum / 10f
        var distSum = 0f
        for (iy in rowRange) {
            for (ix in 0 until 5) {
                val rgb = gridRgb[iy * 5 + ix]
                distSum += abs(((rgb shr 16) and 0xFF) - mr) +
                    abs(((rgb shr 8) and 0xFF) - mg) +
                    abs((rgb and 0xFF) - mb)
            }
        }
        return distSum / 10f
    }
}
