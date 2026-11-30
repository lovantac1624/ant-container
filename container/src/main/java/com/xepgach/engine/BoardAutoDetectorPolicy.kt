package com.xepgach.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Android-independent detector for the real 9x9 board rectangle.
 * Runtime and fixture tests use exactly the same edge/profile fitting code.
 */
object BoardAutoDetectorPolicy {
    private const val GRID_SIZE = 9
    private const val VERTICAL_MIN_SCORE = 30f
    private const val HORIZONTAL_SEED_MIN_SCORE = 48f
    private const val HORIZONTAL_MIN_SCORE = 78f

    fun interface PixelReader {
        /** Packed RGB: 0xRRGGBB. */
        fun rgb(x: Int, y: Int): Int
    }

    data class Geometry(
        val left: Float,
        val top: Float,
        val size: Float,
        val cell: Float,
        val verticalScore: Float,
        val horizontalScore: Float,
        val seedScore: Float?
    )

    private data class AxisFit(val start: Float, val cell: Float, val score: Float)

    fun detect(width: Int, height: Int, pixelReader: PixelReader): Geometry? {
        if (width < 200 || height < 400) return null

        val horizontalSeedProfile = buildHorizontalEdgeProfile(
            width = width,
            height = height,
            left = width * 0.015f,
            right = width * 0.985f,
            reader = pixelReader
        )
        val horizontalSeed = fitGridAxis(
            profile = horizontalSeedProfile,
            startMin = (height * 0.13f).toInt(),
            startMax = (height * 0.44f).toInt(),
            cellMin = width * 0.082f,
            cellMax = width * 0.116f,
            endLimit = (height * 0.82f).toInt(),
            minScore = HORIZONTAL_SEED_MIN_SCORE
        )

        val verticalSearchTop = if (horizontalSeed != null) {
            (horizontalSeed.start + horizontalSeed.cell * 0.15f).toInt()
        } else {
            (height * 0.16f).toInt()
        }
        val verticalSearchBottom = if (horizontalSeed != null) {
            (horizontalSeed.start + horizontalSeed.cell * 8.85f).toInt()
        } else {
            (height * 0.72f).toInt()
        }

        val verticalProfile = buildVerticalEdgeProfile(
            width,
            height,
            verticalSearchTop,
            verticalSearchBottom,
            pixelReader
        )
        val verticalCellMin = if (horizontalSeed != null) {
            max(width * 0.080f, horizontalSeed.cell * 0.91f)
        } else width * 0.080f
        val verticalCellMax = if (horizontalSeed != null) {
            min(width * 0.118f, horizontalSeed.cell * 1.09f)
        } else width * 0.118f

        var verticalFit = fitGridAxis(
            profile = verticalProfile,
            startMin = 0,
            startMax = (width * 0.19f).toInt(),
            cellMin = verticalCellMin,
            cellMax = verticalCellMax,
            endLimit = width,
            minScore = VERTICAL_MIN_SCORE
        )

        if (verticalFit == null && horizontalSeed != null) {
            val wideProfile = buildVerticalEdgeProfile(
                width,
                height,
                (height * 0.14f).toInt(),
                (height * 0.74f).toInt(),
                pixelReader
            )
            verticalFit = fitGridAxis(
                profile = wideProfile,
                startMin = 0,
                startMax = (width * 0.19f).toInt(),
                cellMin = width * 0.080f,
                cellMax = width * 0.118f,
                endLimit = width,
                minScore = VERTICAL_MIN_SCORE
            )
        }

        if (verticalFit == null) {
            val relaxedProfile = buildVerticalEdgeProfile(
                width,
                height,
                (height * 0.13f).toInt(),
                (height * 0.76f).toInt(),
                pixelReader
            )
            verticalFit = fitGridAxis(
                profile = relaxedProfile,
                startMin = 0,
                startMax = (width * 0.20f).toInt(),
                cellMin = width * 0.078f,
                cellMax = width * 0.120f,
                endLimit = width,
                minScore = 8f
            )
        }
        verticalFit ?: return null

        val horizontalProfile = buildHorizontalEdgeProfile(
            width,
            height,
            verticalFit.start,
            verticalFit.start + verticalFit.cell * GRID_SIZE,
            pixelReader
        )
        val verticalPresence = buildVerticalGridPresenceProfile(
            width,
            height,
            verticalFit,
            pixelReader
        )
        val horizontalFit = fitHorizontalBoardAxis(
            horizontalProfile = horizontalProfile,
            verticalGridPresence = verticalPresence,
            startMin = (height * 0.13f).toInt(),
            startMax = (height * 0.44f).toInt(),
            cellMin = verticalFit.cell * 0.91f,
            cellMax = verticalFit.cell * 1.09f,
            endLimit = (height * 0.82f).toInt()
        ) ?: return null

        val relativeCellDifference =
            abs(verticalFit.cell - horizontalFit.cell) / max(verticalFit.cell, horizontalFit.cell)
        if (relativeCellDifference > 0.11f) return null

        val cell = (verticalFit.cell + horizontalFit.cell) / 2f
        val size = cell * GRID_SIZE
        val left = verticalFit.start + (verticalFit.cell * GRID_SIZE - size) / 2f
        val top = horizontalFit.start + (horizontalFit.cell * GRID_SIZE - size) / 2f
        // The real game board is almost full-width and ends around the
        // lower-middle of the portrait frame. The older broad gate accepted
        // score panels and popup grids (for example a 0.80×width grid or a
        // correct-size grid starting near 0.27×height). Reject those instead
        // of permanently locking a false rectangle on the first capture.
        val sizeRatio = size / width.toFloat()
        val topRatio = top / height.toFloat()
        val bottomRatio = (top + size) / height.toFloat()
        val valid =
            sizeRatio in 0.84f..1.01f &&
                left >= -width * 0.03f &&
                left + size <= width * 1.03f &&
                topRatio in 0.10f..0.22f &&
                bottomRatio in 0.56f..0.635f
        if (!valid) return null

        return Geometry(
            left = left,
            top = top,
            size = size,
            cell = cell,
            verticalScore = verticalFit.score,
            horizontalScore = horizontalFit.score,
            seedScore = horizontalSeed?.score
        )
    }

    private fun buildVerticalEdgeProfile(
        width: Int,
        height: Int,
        requestedTop: Int,
        requestedBottom: Int,
        reader: PixelReader
    ): IntArray {
        val profile = IntArray(width)
        val top = requestedTop.coerceIn(4, height - 8)
        val bottom = requestedBottom.coerceIn(top + 4, height - 4)
        val bands = 7
        val bandHeight = max(4, (bottom - top) / bands)
        for (x in 4 until width - 4) {
            val means = IntArray(bands)
            for (band in 0 until bands) {
                val from = top + band * bandHeight
                val to = if (band == bands - 1) bottom else min(bottom, from + bandHeight)
                val step = max(2, (to - from) / 24)
                var sum = 0
                var count = 0
                var y = from
                while (y < to) {
                    sum += verticalLineContrast(x, y, width, height, reader)
                    count++
                    y += step
                }
                means[band] = if (count == 0) 0 else sum / count
            }
            means.sort()
            var sum = 0
            for (index in 2 until bands) sum += means[index]
            profile[x] = sum / (bands - 2)
        }
        return profile
    }

    private fun buildHorizontalEdgeProfile(
        width: Int,
        height: Int,
        left: Float,
        right: Float,
        reader: PixelReader
    ): IntArray {
        val profile = IntArray(height)
        val searchLeft = (left - width * 0.006f).toInt().coerceIn(4, width - 8)
        val searchRight = (right + width * 0.006f).toInt().coerceIn(searchLeft + 4, width - 4)
        val bands = 7
        val bandWidth = max(4, (searchRight - searchLeft) / bands)
        for (y in 4 until height - 4) {
            val means = IntArray(bands)
            for (band in 0 until bands) {
                val from = searchLeft + band * bandWidth
                val to = if (band == bands - 1) searchRight else min(searchRight, from + bandWidth)
                val step = max(2, (to - from) / 24)
                var sum = 0
                var count = 0
                var x = from
                while (x < to) {
                    sum += horizontalLineContrast(x, y, width, height, reader)
                    count++
                    x += step
                }
                means[band] = if (count == 0) 0 else sum / count
            }
            means.sort()
            var sum = 0
            for (index in 2 until bands) sum += means[index]
            profile[y] = sum / (bands - 2)
        }
        return profile
    }

    private fun buildVerticalGridPresenceProfile(
        width: Int,
        height: Int,
        axis: AxisFit,
        reader: PixelReader
    ): IntArray {
        val profile = IntArray(height)
        for (y in 4 until height - 4) {
            var sum = 0
            for (line in 0..GRID_SIZE) {
                val centerX = round(axis.start + line * axis.cell).toInt()
                var peak = 0
                for (dx in -3..3) {
                    peak = max(peak, verticalLineContrast(centerX + dx, y, width, height, reader))
                }
                sum += peak
            }
            profile[y] = sum / (GRID_SIZE + 1)
        }
        return profile
    }

    private fun fitHorizontalBoardAxis(
        horizontalProfile: IntArray,
        verticalGridPresence: IntArray,
        startMin: Int,
        startMax: Int,
        cellMin: Float,
        cellMax: Float,
        endLimit: Int
    ): AxisFit? {
        if (horizontalProfile.isEmpty() || verticalGridPresence.isEmpty() || cellMin <= 0f || cellMax < cellMin) return null
        var bestStart = 0f
        var bestCell = 0f
        var bestScore = Float.NEGATIVE_INFINITY
        var bestInside = 0f
        var bestBelow = 0f
        var cell = cellMin
        while (cell <= cellMax + 0.001f) {
            val maximumStart = min(startMax, floor(endLimit - GRID_SIZE * cell).toInt())
            var start = startMin
            while (start <= maximumStart) {
                var lineScore = 0f
                for (line in 0..GRID_SIZE) {
                    val weight = if (line == 0 || line == GRID_SIZE) 1.20f else 1f
                    lineScore += localProfilePeak(horizontalProfile, start + line * cell, 3) * weight
                }
                var betweenScore = 0f
                for (gap in 0 until GRID_SIZE) {
                    betweenScore += localProfilePeak(horizontalProfile, start + (gap + 0.5f) * cell, 1)
                }
                val end = start + GRID_SIZE * cell
                val inside = averageProfileRange(verticalGridPresence, start + cell * 0.18f, end - cell * 0.18f, max(2, (cell / 5f).toInt()))
                val above = averageProfileRange(verticalGridPresence, start - cell * 0.85f, start - cell * 0.15f, max(2, (cell / 6f).toInt()))
                val below = averageProfileRange(verticalGridPresence, end + cell * 0.15f, end + cell * 0.85f, max(2, (cell / 6f).toInt()))
                val continuity = inside * 3.4f - above * 0.95f - below * 1.85f
                val raw = lineScore - betweenScore * 0.30f + continuity +
                    max(0f, inside - below) * 2.2f + max(0f, inside - above) * 0.9f
                val score = raw - (if (inside > 1f && below > inside * 0.90f) 500f else 0f) -
                    (if (inside < 3.2f) 500f else 0f)
                if (score > bestScore) {
                    bestScore = score
                    bestStart = start.toFloat()
                    bestCell = cell
                    bestInside = inside
                    bestBelow = below
                }
                start++
            }
            cell += 0.5f
        }
        val bottomContinues = bestInside > 1f && bestBelow > bestInside * 0.90f
        val weak = bestInside < 3.2f
        return if (bestScore >= HORIZONTAL_MIN_SCORE && !bottomContinues && !weak) {
            AxisFit(bestStart, bestCell, bestScore)
        } else null
    }

    private fun fitGridAxis(
        profile: IntArray,
        startMin: Int,
        startMax: Int,
        cellMin: Float,
        cellMax: Float,
        endLimit: Int,
        minScore: Float
    ): AxisFit? {
        if (profile.isEmpty() || cellMin <= 0f || cellMax < cellMin) return null
        var bestStart = 0f
        var bestCell = 0f
        var bestScore = Float.NEGATIVE_INFINITY
        var bestLineMin = Float.POSITIVE_INFINITY
        var bestLineAverage = 0f
        var cell = cellMin
        while (cell <= cellMax + 0.001f) {
            val maximumStart = min(startMax, floor(endLimit - GRID_SIZE * cell).toInt())
            var start = startMin
            while (start <= maximumStart) {
                var lineScore = 0f
                var lineMin = Float.POSITIVE_INFINITY
                for (line in 0..GRID_SIZE) {
                    val peak = localProfilePeak(profile, start + line * cell, 3)
                    val weight = if (line == 0 || line == GRID_SIZE) 1.12f else 1f
                    lineScore += peak * weight
                    lineMin = min(lineMin, peak)
                }
                var betweenScore = 0f
                for (gap in 0 until GRID_SIZE) {
                    betweenScore += localProfilePeak(profile, start + (gap + 0.5f) * cell, 1)
                }
                val average = lineScore / (GRID_SIZE + 1f)
                val score = lineScore - betweenScore * 0.28f + min(lineMin, average) * 2f
                if (score > bestScore) {
                    bestScore = score
                    bestStart = start.toFloat()
                    bestCell = cell
                    bestLineMin = lineMin
                    bestLineAverage = average
                }
                start++
            }
            cell += 0.5f
        }
        val enoughLines = bestLineAverage >= 1.2f && bestLineMin >= 0f
        return if (bestScore >= minScore && enoughLines) AxisFit(bestStart, bestCell, bestScore) else null
    }

    private fun averageProfileRange(profile: IntArray, from: Float, to: Float, step: Int): Float {
        if (profile.isEmpty() || to < from) return 0f
        val safeFrom = ceil(from).toInt().coerceIn(0, profile.lastIndex)
        val safeTo = floor(to).toInt().coerceIn(0, profile.lastIndex)
        if (safeTo < safeFrom) return 0f
        var sum = 0L
        var count = 0
        var index = safeFrom
        val safeStep = max(1, step)
        while (index <= safeTo) {
            sum += profile[index]
            count++
            index += safeStep
        }
        return if (count == 0) 0f else sum.toFloat() / count
    }

    private fun localProfilePeak(profile: IntArray, center: Float, radius: Int): Float {
        val rounded = round(center).toInt()
        val from = (rounded - radius).coerceAtLeast(0)
        val to = (rounded + radius).coerceAtMost(profile.lastIndex)
        var peak = 0
        for (index in from..to) peak = max(peak, profile[index])
        return peak.toFloat()
    }

    private fun verticalLineContrast(x: Int, y: Int, width: Int, height: Int, reader: PixelReader): Int {
        val center = luminance(x, y, width, height, reader)
        val left2 = luminance(x - 2, y, width, height, reader)
        val right2 = luminance(x + 2, y, width, height, reader)
        val left4 = luminance(x - 4, y, width, height, reader)
        val right4 = luminance(x + 4, y, width, height, reader)
        return max(max(abs(center - left2), abs(center - right2)), max(abs(left2 - right2), abs(left4 - right4) / 2)).coerceAtMost(96)
    }

    private fun horizontalLineContrast(x: Int, y: Int, width: Int, height: Int, reader: PixelReader): Int {
        val center = luminance(x, y, width, height, reader)
        val up2 = luminance(x, y - 2, width, height, reader)
        val down2 = luminance(x, y + 2, width, height, reader)
        val up4 = luminance(x, y - 4, width, height, reader)
        val down4 = luminance(x, y + 4, width, height, reader)
        return max(max(abs(center - up2), abs(center - down2)), max(abs(up2 - down2), abs(up4 - down4) / 2)).coerceAtMost(96)
    }

    private fun luminance(x: Int, y: Int, width: Int, height: Int, reader: PixelReader): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        val rgb = reader.rgb(x, y)
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        return (r * 77 + g * 150 + b * 29) ushr 8
    }
}
