package com.xepgach

import android.util.Log
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pixel-level modal popup detectors (score reward animation and winner/challenge-again screen)
 * extracted from [XepGachSession] to keep the session coordinator concise.
 */
internal object XepGachPopupDetector {
    private const val TAG = "XepGach"
    private const val REWARD_POPUP_RING_ANGLE_BINS = 40
    private const val REWARD_POPUP_MIN_RING_HITS = 17
    private const val REWARD_POPUP_MIN_QUADRANT_HITS = 2
    private const val REWARD_POPUP_MIN_BBOX_GREEN_PIXELS = 1400

    data class ScoreRewardResult(
        val detected: Boolean,
        val centerX: Float = Float.NaN,
        val centerY: Float = Float.NaN,
        val minX: Int = -1,
        val minY: Int = -1,
        val maxX: Int = -1,
        val maxY: Int = -1
    )

    data class WinnerPopupResult(
        val tapX: Float,
        val tapY: Float,
        val highConfidence: Boolean,
        val isLoseScreen: Boolean = false
    )

    data class TipGiveUpPopupResult(
        val tapX: Float,
        val tapY: Float,
        val highConfidence: Boolean
    )

    fun pixelRgb(
        buffer: ByteBuffer,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        val offset = y * rs + x * ps
        if (offset < 0 || offset + 2 >= buffer.limit()) return 0

        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        return (r shl 16) or (g shl 8) or b
    }

    private fun isRewardPopupGreen(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return green >= 90 &&
            green - red >= 28 &&
            green - blue >= 14 &&
            green * 100 >= red * 128 &&
            green * 100 >= blue * 112
    }

    /**
     * Detect the animated green reward ring without OCR.
     *
     * The ring is centred around the middle of the 9x9 board. Normal green
     * blocks may hit a few angles, but the reward ring covers most directions
     * and all four quadrants.
     */
    fun detectScoreRewardPopup(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        detectedBoardLeft: Float,
        detectedBoardTop: Float,
        detectedBoardSize: Float
    ): ScoreRewardResult {
        if (width < 240 || height < 400) return ScoreRewardResult(detected = false)

        val geometryLooksValid =
            detectedBoardSize > 0f &&
                detectedBoardLeft.isFinite() &&
                detectedBoardTop.isFinite() &&
                detectedBoardLeft + detectedBoardSize > 0f &&
                detectedBoardTop + detectedBoardSize > 0f

        val boardLeft =
            if (geometryLooksValid) detectedBoardLeft
            else width * 0.03f
        val boardTop =
            if (geometryLooksValid) detectedBoardTop
            else height * 0.14f
        val boardSize =
            if (geometryLooksValid) detectedBoardSize
            else width * 0.94f

        val baseCenterX = boardLeft + boardSize * 0.50f
        val baseCenterY = boardTop + boardSize * 0.50f

        val centerOffsets = arrayOf(
            0.00f to 0.00f,
            0.00f to -0.12f,
            0.00f to -0.08f,
            0.00f to -0.04f,
            0.00f to 0.04f,
            0.00f to 0.08f,
            -0.06f to 0.00f,
            0.06f to 0.00f,
            -0.04f to -0.06f,
            0.04f to -0.06f
        )
        val radiusFactors = floatArrayOf(0.135f, 0.165f, 0.195f, 0.225f, 0.255f, 0.285f, 0.315f)

        var bestHits = 0
        var bestQuadrants = intArrayOf(0, 0, 0, 0)
        var bestCenterX = baseCenterX
        var bestCenterY = baseCenterY

        for ((offsetXFactor, offsetYFactor) in centerOffsets) {
            val centerX = baseCenterX + boardSize * offsetXFactor
            val centerY = baseCenterY + boardSize * offsetYFactor

            var angleHits = 0
            val quadrantHits = intArrayOf(0, 0, 0, 0)

            for (angleIndex in 0 until REWARD_POPUP_RING_ANGLE_BINS) {
                val radians =
                    2.0 * Math.PI *
                        angleIndex.toDouble() /
                        REWARD_POPUP_RING_ANGLE_BINS.toDouble()

                var hit = false

                for (radiusFactor in radiusFactors) {
                    val radius = boardSize * radiusFactor
                    val sampleX = (centerX + cos(radians).toFloat() * radius).toInt()
                    val sampleY = (centerY + sin(radians).toFloat() * radius).toInt()

                    val sampleStep = maxOf(2, (boardSize / 300f).toInt())
                    var matchedSample = false
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            val rgb = pixelRgb(
                                buffer,
                                sampleX + dx * sampleStep,
                                sampleY + dy * sampleStep,
                                width,
                                height,
                                ps,
                                rs
                            )
                            if (isRewardPopupGreen(rgb)) {
                                matchedSample = true
                                break
                            }
                        }
                        if (matchedSample) break
                    }
                    if (matchedSample) {
                        hit = true
                        break
                    }
                }

                if (hit) {
                    angleHits++
                    val quadrant =
                        (angleIndex * 4 / REWARD_POPUP_RING_ANGLE_BINS)
                            .coerceIn(0, 3)
                    quadrantHits[quadrant]++
                }
            }

            if (angleHits > bestHits) {
                bestHits = angleHits
                bestQuadrants = quadrantHits
                bestCenterX = centerX
                bestCenterY = centerY
            }
        }

        val allQuadrantsPresent = bestQuadrants.all { it >= REWARD_POPUP_MIN_QUADRANT_HITS }
        val ringDetected = bestHits >= REWARD_POPUP_MIN_RING_HITS && allQuadrantsPresent

        val roiLeft = (width * 0.18f).toInt()
        val roiRight = (width * 0.82f).toInt().coerceAtMost(width - 1)
        val roiTop = (height * 0.18f).toInt()
        val roiBottom = (height * 0.62f).toInt().coerceAtMost(height - 1)
        var greenCount = 0
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        val quadrantHitsBbox = intArrayOf(0, 0, 0, 0)
        val roiCenterX = (roiLeft + roiRight) / 2
        val roiCenterY = (roiTop + roiBottom) / 2
        val stride = 2
        for (y in roiTop..roiBottom step stride) {
            for (x in roiLeft..roiRight step stride) {
                val rgb = pixelRgb(buffer, x, y, width, height, ps, rs)
                if (isRewardPopupGreen(rgb)) {
                    greenCount++
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                    val quadrant = when {
                        x < roiCenterX && y < roiCenterY -> 0
                        x >= roiCenterX && y < roiCenterY -> 1
                        x < roiCenterX && y >= roiCenterY -> 2
                        else -> 3
                    }
                    quadrantHitsBbox[quadrant]++
                }
            }
        }
        val bboxWidth = if (maxX >= minX) maxX - minX + 1 else 0
        val bboxHeight = if (maxY >= minY) maxY - minY + 1 else 0
        val bboxCenterX = if (bboxWidth > 0) (minX + maxX) / 2f else 0f
        val bboxCenterY = if (bboxHeight > 0) (minY + maxY) / 2f else 0f
        val bboxAspect =
            if (bboxHeight > 0) bboxWidth.toFloat() / bboxHeight.toFloat()
            else 0f

        val bboxDetected =
            greenCount >= REWARD_POPUP_MIN_BBOX_GREEN_PIXELS &&
                bboxWidth in ((width * 0.30f).toInt()..(width * 0.68f).toInt()) &&
                bboxHeight in ((height * 0.16f).toInt()..(height * 0.36f).toInt()) &&
                bboxAspect in 0.62f..1.38f &&
                abs(bboxCenterX - width * 0.5f) <= width * 0.14f &&
                bboxCenterY in (height * 0.24f)..(height * 0.56f) &&
                quadrantHitsBbox.all { it > 45 } &&
                bestHits >= 8

        val detected = ringDetected || bboxDetected

        Log.d(
            TAG,
            "REWARD_POPUP_PROBE detected=$detected " +
                "ringHits=$bestHits/$REWARD_POPUP_RING_ANGLE_BINS " +
                "quadrants=${bestQuadrants.joinToString(",")} " +
                "center=(${"%.1f".format(bestCenterX)},${"%.1f".format(bestCenterY)}) " +
                "bboxGreen=$greenCount bbox=${bboxWidth}x${bboxHeight} " +
                "bboxAspect=${"%.2f".format(bboxAspect)} " +
                "bboxQ=${quadrantHitsBbox.joinToString(",")}"
        )

        if (!detected) return ScoreRewardResult(detected = false)

        return ScoreRewardResult(
            detected = true,
            centerX = if (bboxWidth > 0) bboxCenterX else bestCenterX,
            centerY = if (bboxHeight > 0) bboxCenterY else bestCenterY,
            minX = if (bboxWidth > 0) minX else -1,
            minY = if (bboxWidth > 0) minY else -1,
            maxX = if (bboxWidth > 0) maxX else -1,
            maxY = if (bboxWidth > 0) maxY else -1
        )
    }

    private fun isWinnerPopupOrange(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return red >= 145 &&
            green in 85..210 &&
            blue <= 135 &&
            red >= green + 12 &&
            red >= blue + 55
    }

    private fun isWinnerPopupGreen(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return green >= 105 &&
            red in 35..185 &&
            blue <= 135 &&
            green >= red + 8 &&
            green >= blue + 15
    }

    private fun isWinnerPopupGold(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return red >= 150 &&
            green >= 108 &&
            blue <= 110 &&
            red >= green - 10
    }

    private fun isTipPopupRed(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return red >= 150 &&
            green <= 140 &&
            blue <= 135 &&
            red >= green + 50 &&
            red >= blue + 55
    }

    private fun isLoseBannerSilver(rgb: Int): Boolean {
        val red = (rgb shr 16) and 0xFF
        val green = (rgb shr 8) and 0xFF
        val blue = rgb and 0xFF

        return red >= 140 &&
            green >= 140 &&
            blue >= 135 &&
            abs(red - blue) <= 30 &&
            abs(red - green) <= 25
    }

    /**
     * Detects the "Tip: Insufficient space. Use items to continue with the challenge." modal
     * and returns the center of the left red "Give Up" button.
     *
     * Requires both horizontally aligned solid pill buttons (red left + orange right in y=50..68%)
     * AND a dark modal card interior (y=37..54%, darkRatio >= 0.72) so normal red/orange board
     * blocks never trigger a false positive.
     */
    fun detectTipGiveUpPopup(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): TipGiveUpPopupResult? {
        if (width < 240 || height < 400) return null

        val buttonTop = (height * 0.50f).toInt()
        val buttonBottom = (height * 0.68f).toInt().coerceAtMost(height - 1)
        val leftLeft = (width * 0.06f).toInt()
        val leftRight = (width * 0.48f).toInt().coerceAtMost(width - 1)
        val rightLeft = (width * 0.52f).toInt()
        val rightRight = (width * 0.94f).toInt().coerceAtMost(width - 1)

        var redCount = 0
        var redMinX = width
        var redMinY = height
        var redMaxX = -1
        var redMaxY = -1
        for (y in buttonTop..buttonBottom) {
            for (x in leftLeft..leftRight) {
                val rgb = pixelRgb(buffer, x, y, width, height, ps, rs)
                if (isTipPopupRed(rgb)) {
                    redCount++
                    if (x < redMinX) redMinX = x
                    if (y < redMinY) redMinY = y
                    if (x > redMaxX) redMaxX = x
                    if (y > redMaxY) redMaxY = y
                }
            }
        }

        val minPillPixels = maxOf(300, (width * height * 0.0045f).toInt())
        if (redCount < minPillPixels) return null

        var orangeCount = 0
        var orangeMinX = width
        var orangeMinY = height
        var orangeMaxX = -1
        var orangeMaxY = -1
        for (y in buttonTop..buttonBottom) {
            for (x in rightLeft..rightRight) {
                val rgb = pixelRgb(buffer, x, y, width, height, ps, rs)
                if (isWinnerPopupOrange(rgb)) {
                    orangeCount++
                    if (x < orangeMinX) orangeMinX = x
                    if (y < orangeMinY) orangeMinY = y
                    if (x > orangeMaxX) orangeMaxX = x
                    if (y > orangeMaxY) orangeMaxY = y
                }
            }
        }
        if (orangeCount < minPillPixels) return null

        val redWidth = redMaxX - redMinX + 1
        val redHeight = redMaxY - redMinY + 1
        val orangeWidth = orangeMaxX - orangeMinX + 1
        val orangeHeight = orangeMaxY - orangeMinY + 1
        val redAspect = redWidth.toFloat() / redHeight.coerceAtLeast(1).toFloat()
        val orangeAspect = orangeWidth.toFloat() / orangeHeight.coerceAtLeast(1).toFloat()
        val redFill = redCount.toFloat() / (redWidth * redHeight).coerceAtLeast(1).toFloat()
        val orangeFill = orangeCount.toFloat() / (orangeWidth * orangeHeight).coerceAtLeast(1).toFloat()
        val redCenterY = (redMinY + redMaxY) / 2f
        val orangeCenterY = (orangeMinY + orangeMaxY) / 2f

        val redLooksLikeButton =
            redWidth in (width * 0.22f).toInt()..(width * 0.44f).toInt() &&
                redHeight in (height * 0.024f).toInt()..(height * 0.075f).toInt() &&
                redAspect >= 2.2f &&
                redFill >= 0.55f

        val orangeLooksLikeButton =
            orangeWidth in (width * 0.22f).toInt()..(width * 0.44f).toInt() &&
                orangeHeight in (height * 0.024f).toInt()..(height * 0.075f).toInt() &&
                orangeAspect >= 2.2f &&
                orangeFill >= 0.55f

        val alignedPair =
            abs(redCenterY - orangeCenterY) <= height * 0.025f &&
                abs(redWidth - orangeWidth) <= width * 0.08f &&
                abs(redHeight - orangeHeight) <= height * 0.020f

        if (!redLooksLikeButton || !orangeLooksLikeButton || !alignedPair) return null

        val cardLeft = (width * 0.12f).toInt()
        val cardRight = (width * 0.88f).toInt().coerceAtMost(width - 1)
        val cardTop = (height * 0.37f).toInt()
        val cardBottom = (height * 0.54f).toInt().coerceAtMost(height - 1)
        var cardSamples = 0
        var darkSamples = 0
        for (y in cardTop..cardBottom step 4) {
            for (x in cardLeft..cardRight step 4) {
                val rgb = pixelRgb(buffer, x, y, width, height, ps, rs)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                cardSamples++
                if (r < 55 && g < 65 && b < 65) {
                    darkSamples++
                }
            }
        }
        val darkRatio = if (cardSamples > 0) darkSamples.toFloat() / cardSamples.toFloat() else 0f
        val detected = darkRatio >= 0.72f

        Log.d(
            TAG,
            "TIP_GIVEUP_POPUP_PROBE detected=$detected " +
                "red=$redCount bbox=${redWidth}x${redHeight} fill=${"%.2f".format(redFill)} " +
                "orange=$orangeCount bbox=${orangeWidth}x${orangeHeight} fill=${"%.2f".format(orangeFill)} " +
                "darkRatio=${"%.2f".format(darkRatio)}"
        )

        if (!detected) return null

        return TipGiveUpPopupResult(
            tapX = (redMinX + redMaxX) / 2f,
            tapY = (redMinY + redMaxY) / 2f,
            highConfidence = true
        )
    }

    private data class PillCluster(
        val rawCount: Int,
        val count: Int,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    ) {
        val width: Int get() = if (maxX >= minX) maxX - minX + 1 else 0
        val height: Int get() = if (maxY >= minY) maxY - minY + 1 else 0
        val centerX: Float get() = (minX + maxX) / 2f
        val centerY: Float get() = (minY + maxY) / 2f
        val aspect: Float get() = width.toFloat() / height.coerceAtLeast(1).toFloat()
        val fill: Float get() = count.toFloat() / (width * height).coerceAtLeast(1).toFloat()
    }

    /**
     * Finds the densest contiguous pill-button cluster inside the given ROI, ignoring stray
     * confetti/sparkles or dimmed board/tray blocks at unrelated rows/columns so bounding-box
     * geometry and tap coordinates stay locked onto the real button.
     */
    private fun findDominantPillCluster(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        roiLeft: Int,
        roiRight: Int,
        roiTop: Int,
        roiBottom: Int,
        predicate: (Int) -> Boolean
    ): PillCluster {
        val rowSpan = roiBottom - roiTop + 1
        val colSpan = roiRight - roiLeft + 1
        if (rowSpan <= 0 || colSpan <= 0) {
            return PillCluster(0, 0, width, height, -1, -1)
        }

        val rowCounts = IntArray(rowSpan)
        var rawCount = 0
        var peakRowCount = 0
        for (y in roiTop..roiBottom) {
            var rCount = 0
            for (x in roiLeft..roiRight) {
                if (predicate(pixelRgb(buffer, x, y, width, height, ps, rs))) {
                    rCount++
                }
            }
            rowCounts[y - roiTop] = rCount
            rawCount += rCount
            if (rCount > peakRowCount) peakRowCount = rCount
        }
        if (rawCount == 0 || peakRowCount == 0) {
            return PillCluster(0, 0, width, height, -1, -1)
        }

        // Keep contiguous vertical bands whose rows carry meaningful horizontal pill density.
        val rowThreshold = maxOf(6, (peakRowCount * 0.25f).toInt())
        var bestStart = -1
        var bestEnd = -1
        var bestSum = 0
        var idx = 0
        while (idx < rowSpan) {
            if (rowCounts[idx] < rowThreshold) {
                idx++
                continue
            }
            val runStart = idx
            var runEnd = idx
            var runSum = 0
            var gap = 0
            while (idx < rowSpan) {
                if (rowCounts[idx] >= rowThreshold) {
                    runSum += rowCounts[idx]
                    runEnd = idx
                    gap = 0
                    idx++
                } else if (gap == 0 && idx + 1 < rowSpan && rowCounts[idx + 1] >= rowThreshold) {
                    // Bridge a single sparse scanline artifact without merging distant background blocks.
                    runSum += rowCounts[idx]
                    gap = 1
                    idx++
                } else {
                    break
                }
            }
            if (runSum > bestSum) {
                bestSum = runSum
                bestStart = runStart
                bestEnd = runEnd
            }
        }
        if (bestStart < 0 || bestEnd < bestStart) {
            return PillCluster(rawCount, 0, width, height, -1, -1)
        }

        val bandTop = roiTop + bestStart
        val bandBottom = roiTop + bestEnd
        val bandHeight = bandBottom - bandTop + 1

        // Trim sparse horizontal outlier columns inside the winning vertical band.
        val colCounts = IntArray(colSpan)
        var peakColCount = 0
        for (y in bandTop..bandBottom) {
            for (x in roiLeft..roiRight) {
                if (predicate(pixelRgb(buffer, x, y, width, height, ps, rs))) {
                    val cIdx = x - roiLeft
                    val next = colCounts[cIdx] + 1
                    colCounts[cIdx] = next
                    if (next > peakColCount) peakColCount = next
                }
            }
        }
        val colThreshold = maxOf(2, (minOf(bandHeight, peakColCount) * 0.20f).toInt())
        var bestColStart = -1
        var bestColEnd = -1
        var bestColSum = 0
        var cIdx = 0
        while (cIdx < colSpan) {
            if (colCounts[cIdx] < colThreshold) {
                cIdx++
                continue
            }
            val runStart = cIdx
            var runEnd = cIdx
            var runSum = 0
            var gap = 0
            while (cIdx < colSpan) {
                if (colCounts[cIdx] >= colThreshold) {
                    runSum += colCounts[cIdx]
                    runEnd = cIdx
                    gap = 0
                    cIdx++
                } else if (gap < 2 && cIdx + 1 < colSpan && colCounts[cIdx + 1] >= colThreshold) {
                    runSum += colCounts[cIdx]
                    gap++
                    cIdx++
                } else {
                    break
                }
            }
            if (runSum > bestColSum) {
                bestColSum = runSum
                bestColStart = runStart
                bestColEnd = runEnd
            }
        }
        if (bestColStart < 0 || bestColEnd < bestColStart) {
            return PillCluster(rawCount, 0, width, height, -1, -1)
        }

        return PillCluster(
            rawCount = rawCount,
            count = bestColSum,
            minX = roiLeft + bestColStart,
            minY = bandTop,
            maxX = roiLeft + bestColEnd,
            maxY = bandBottom
        )
    }

    fun detectWinnerChallengeAgainPopup(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): WinnerPopupResult? {
        if (width < 240 || height < 400) return null

        val rightLeft = (width * 0.50f).toInt()
        val rightRight = (width * 0.93f).toInt().coerceAtMost(width - 1)
        val leftLeft = (width * 0.04f).toInt()
        val leftRight = (width * 0.47f).toInt().coerceAtMost(width - 1)
        val buttonTop = (height * 0.60f).toInt()
        val buttonBottom = (height * 0.82f).toInt().coerceAtMost(height - 1)

        val orange = findDominantPillCluster(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            roiLeft = rightLeft,
            roiRight = rightRight,
            roiTop = buttonTop,
            roiBottom = buttonBottom,
            predicate = ::isWinnerPopupOrange
        )
        val green = findDominantPillCluster(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            roiLeft = leftLeft,
            roiRight = leftRight,
            roiTop = buttonTop,
            roiBottom = buttonBottom,
            predicate = ::isWinnerPopupGreen
        )

        val titleLeft = (width * 0.18f).toInt()
        val titleRight = (width * 0.82f).toInt().coerceAtMost(width - 1)
        val titleTop = (height * 0.08f).toInt()
        val titleBottom = (height * 0.42f).toInt().coerceAtMost(height - 1)
        var goldCount = 0
        for (y in titleTop..titleBottom step 2) {
            for (x in titleLeft..titleRight step 2) {
                val rgb = pixelRgb(buffer, x, y, width, height, ps, rs)
                if (isWinnerPopupGold(rgb)) {
                    goldCount++
                }
            }
        }

        val framePixels = width.toFloat() * height.toFloat()
        val minButtonPixels = maxOf(180, (framePixels * 0.0012f).toInt())
        val minGoldPixels = maxOf(120, (framePixels * 0.00055f).toInt())
        val minHighConfButtonPixels = maxOf(300, (framePixels * 0.0040f).toInt())
        val minHighConfGoldPixels = maxOf(240, (framePixels * 0.0010f).toInt())

        val orangeButtonLooksValid =
            orange.count >= minButtonPixels &&
                orange.width >= (width * 0.09f).toInt() &&
                orange.height >= (height * 0.015f).toInt()

        val greenButtonLooksValid =
            green.count >= minButtonPixels &&
                green.width >= (width * 0.09f).toInt() &&
                green.height >= (height * 0.015f).toInt()

        val winnerDetected =
            orangeButtonLooksValid &&
                (
                    (greenButtonLooksValid && goldCount >= minGoldPixels) ||
                        goldCount >= maxOf(minGoldPixels * 2, minHighConfGoldPixels)
                )

        // WINNER and LOSE screens share the green "Back" (left) + orange "Challenge Again" (right)
        // pill-button pair at y=60..82%. Thresholds are scaled strictly to frame area so both
        // 720x1600 VirtualDisplay and 1080x2400 native screens classify reliably.
        val minDualPillPixels = maxOf(300, (framePixels * 0.0042f).toInt())
        val dualAlignedPillButtons =
            orange.count >= minDualPillPixels &&
                green.count >= minDualPillPixels &&
                orange.width in (width * 0.22f).toInt()..(width * 0.44f).toInt() &&
                green.width in (width * 0.22f).toInt()..(width * 0.44f).toInt() &&
                orange.height in (height * 0.024f).toInt()..(height * 0.075f).toInt() &&
                green.height in (height * 0.024f).toInt()..(height * 0.075f).toInt() &&
                orange.aspect >= 2.1f &&
                green.aspect >= 2.1f &&
                orange.fill >= 0.48f &&
                green.fill >= 0.48f &&
                abs(orange.centerY - green.centerY) <= height * 0.025f &&
                abs(orange.width - green.width) <= width * 0.08f &&
                abs(orange.height - green.height) <= height * 0.020f

        var silverRatio = 0f
        if (dualAlignedPillButtons && !winnerDetected) {
            val bannerLeft = (width * 0.20f).toInt()
            val bannerRight = (width * 0.80f).toInt().coerceAtMost(width - 1)
            val bannerTop = (height * 0.34f).toInt()
            val bannerBottom = (height * 0.44f).toInt().coerceAtMost(height - 1)
            var total = 0
            var silver = 0
            for (y in bannerTop..bannerBottom step 4) {
                for (x in bannerLeft..bannerRight step 4) {
                    total++
                    if (isLoseBannerSilver(pixelRgb(buffer, x, y, width, height, ps, rs))) {
                        silver++
                    }
                }
            }
            if (total > 0) silverRatio = silver.toFloat() / total.toFloat()
        }

        val loseDetected = dualAlignedPillButtons && silverRatio >= 0.04f
        val detected = winnerDetected || loseDetected

        val highConfidence =
            loseDetected ||
                (winnerDetected && dualAlignedPillButtons) || (
                    winnerDetected &&
                        orange.count >= minHighConfButtonPixels &&
                        green.count >= minHighConfButtonPixels &&
                        goldCount >= minHighConfGoldPixels &&
                        orange.width >= (width * 0.22f).toInt() &&
                        green.width >= (width * 0.22f).toInt()
                )

        Log.d(
            TAG,
            "WINNER_POPUP_PROBE detected=$detected lose=$loseDetected dualPill=$dualAlignedPillButtons " +
                "orange=${orange.count}(raw=${orange.rawCount}) bbox=${orange.width}x${orange.height} " +
                "fill=${"%.2f".format(orange.fill)} " +
                "green=${green.count}(raw=${green.rawCount}) bbox=${green.width}x${green.height} " +
                "fill=${"%.2f".format(green.fill)} " +
                "gold=$goldCount silver=${"%.3f".format(silverRatio)} " +
                "tap=(${"%.1f".format(orange.centerX)},${"%.1f".format(orange.centerY)}) " +
                "highConfidence=$highConfidence"
        )

        if (!detected) return null

        return WinnerPopupResult(
            tapX = orange.centerX,
            tapY = orange.centerY,
            highConfidence = highConfidence,
            isLoseScreen = loseDetected && !winnerDetected
        )
    }
}
