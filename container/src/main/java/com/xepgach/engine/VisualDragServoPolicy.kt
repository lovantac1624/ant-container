package com.xepgach.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Pure policies for precision closed-loop visual dragging in XepGach:
 * - Smoothstep interpolation (zero velocity at pickup and drop)
 * - Continuous sub-cell visual servo with oscillation bisection
 * - Extended release bounds reaching below the bottom board row
 * - Adaptive color-difference thresholding for downscaled VirtualDisplay frames
 */
internal object VisualDragServoPolicy {
    const val EXTENDED_MIN_COL = -1
    const val EXTENDED_MAX_COL_EXTRA = 0
    const val EXTENDED_MIN_ROW = -1
    // Woodoku vertical lift-offset is +2.0..+3.5 cells; allowing up to gridSize + 2
    // lets tall/large pieces reach rows 7 and 8 while still clamping inside the frame.
    const val EXTENDED_MAX_ROW_EXTRA = 2

    const val MIN_STEP_SCALE = 0.25f
    const val MIN_ADAPTIVE_DIFF_FLOOR = 12
    const val MAX_ADAPTIVE_DIFF_CEIL = 28
    const val REJECTED_POINT_RADIUS_CELLS = 0.28f

    data class RejectedReleasePoint(
        val x: Float,
        val y: Float
    )

    data class BlockedSides(
        val topBlocked: Int = 0,
        val bottomBlocked: Int = 0,
        val leftBlocked: Int = 0,
        val rightBlocked: Int = 0
    )

    data class ServoAxisState(
        val lastDelta: Int = 0,
        val stepScale: Float = 1.0f
    )

    data class ServoState(
        val rowAxis: ServoAxisState = ServoAxisState(),
        val colAxis: ServoAxisState = ServoAxisState()
    )

    data class ClampedTarget(
        val x: Float,
        val y: Float,
        val releaseRow: Int,
        val releaseCol: Int,
        val clampedToExtendedBoard: Boolean,
        val clampedToFrame: Boolean
    )

    data class ServoStepResult(
        val target: ClampedTarget,
        val nextState: ServoState,
        val rowStepCells: Float,
        val colStepCells: Float,
        val bisectedRow: Boolean,
        val bisectedCol: Boolean
    )

    /**
     * Smoothstep curve t^2 * (3 - 2t) with zero velocity at both endpoints.
     * Prevents tearing the piece off the cursor on pickup and eliminates final velocity overshoot.
     */
    fun smoothStep(t: Float): Float {
        if (!t.isFinite()) return 0f
        val clamped = t.coerceIn(0f, 1f)
        return clamped * clamped * (3f - 2f * clamped)
    }

    fun isInsideExtendedReleaseArea(row: Int, col: Int, gridSize: Int): Boolean {
        return row in EXTENDED_MIN_ROW..(gridSize + EXTENDED_MAX_ROW_EXTRA) &&
            col in EXTENDED_MIN_COL..(gridSize + EXTENDED_MAX_COL_EXTRA)
    }

    fun clampContinuousTargetPx(
        rawX: Float,
        rawY: Float,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        frameWidth: Int,
        frameHeight: Int
    ): ClampedTarget {
        val safeGrid = gridSize.coerceAtLeast(1)
        val cell = (boardSize / safeGrid.toFloat()).coerceAtLeast(1f)

        val minBoardX = boardLeft + (EXTENDED_MIN_COL + 0.1f) * cell
        val maxBoardX = boardLeft + (safeGrid + EXTENDED_MAX_COL_EXTRA + 0.9f) * cell
        val minBoardY = boardTop + (EXTENDED_MIN_ROW + 0.1f) * cell
        val maxBoardY = boardTop + (safeGrid + EXTENDED_MAX_ROW_EXTRA + 0.9f) * cell

        val safeRawX = if (rawX.isFinite()) rawX else boardLeft + boardSize * 0.5f
        val safeRawY = if (rawY.isFinite()) rawY else boardTop + boardSize * 0.5f

        val boardClampedX = safeRawX.coerceIn(minBoardX, maxBoardX)
        val boardClampedY = safeRawY.coerceIn(minBoardY, maxBoardY)
        val clampedToExtendedBoard = boardClampedX != safeRawX || boardClampedY != safeRawY

        val maxFrameX = (frameWidth - 2).coerceAtLeast(1).toFloat()
        val maxFrameY = (frameHeight - 2).coerceAtLeast(1).toFloat()
        val finalX = boardClampedX.coerceIn(1f, maxFrameX)
        val finalY = boardClampedY.coerceIn(1f, maxFrameY)
        val clampedToFrame = finalX != boardClampedX || finalY != boardClampedY

        val releaseCol = floor(((finalX - boardLeft) / cell).toDouble()).toInt()
            .coerceIn(EXTENDED_MIN_COL, safeGrid + EXTENDED_MAX_COL_EXTRA)
        val releaseRow = floor(((finalY - boardTop) / cell).toDouble()).toInt()
            .coerceIn(EXTENDED_MIN_ROW, safeGrid + EXTENDED_MAX_ROW_EXTRA)

        return ClampedTarget(
            x = finalX,
            y = finalY,
            releaseRow = releaseRow,
            releaseCol = releaseCol,
            clampedToExtendedBoard = clampedToExtendedBoard,
            clampedToFrame = clampedToFrame
        )
    }

    private fun advanceAxis(
        delta: Int,
        state: ServoAxisState
    ): Triple<Float, ServoAxisState, Boolean> {
        if (delta == 0) {
            return Triple(0f, ServoAxisState(), false)
        }
        if (abs(delta) >= 2) {
            return Triple(
                delta.toFloat(),
                ServoAxisState(lastDelta = delta, stepScale = 1.0f),
                false
            )
        }
        val signFlipped = state.lastDelta != 0 && ((delta > 0) != (state.lastDelta > 0))
        val nextScale = if (signFlipped) {
            (state.stepScale * 0.5f).coerceAtLeast(MIN_STEP_SCALE)
        } else {
            state.stepScale.coerceIn(MIN_STEP_SCALE, 1.0f)
        }
        val stepCells = delta.toFloat() * nextScale
        return Triple(
            stepCells,
            ServoAxisState(lastDelta = delta, stepScale = nextScale),
            signFlipped
        )
    }

    /**
     * Computes the next continuous sub-cell finger target from the observed
     * preview delta (targetCell - previewCell). Halves the step size on an axis
     * whenever the sign flips so snap boundaries near half-cells converge instead
     * of oscillating indefinitely.
     */
    fun computeNextTargetPx(
        currentX: Float,
        currentY: Float,
        rowDelta: Int,
        colDelta: Int,
        state: ServoState,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        frameWidth: Int,
        frameHeight: Int
    ): ServoStepResult {
        val safeGrid = gridSize.coerceAtLeast(1)
        val cell = (boardSize / safeGrid.toFloat()).coerceAtLeast(1f)

        val (rowStep, nextRowAxis, bisectedRow) = advanceAxis(rowDelta, state.rowAxis)
        val (colStep, nextColAxis, bisectedCol) = advanceAxis(colDelta, state.colAxis)

        val rawX = currentX + colStep * cell
        val rawY = currentY + rowStep * cell

        val clamped = clampContinuousTargetPx(
            rawX = rawX,
            rawY = rawY,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            gridSize = safeGrid,
            frameWidth = frameWidth,
            frameHeight = frameHeight
        )

        return ServoStepResult(
            target = clamped,
            nextState = ServoState(rowAxis = nextRowAxis, colAxis = nextColAxis),
            rowStepCells = rowStep,
            colStepCells = colStep,
            bisectedRow = bisectedRow,
            bisectedCol = bisectedCol
        )
    }

    /**
     * Adapts the color-difference threshold using unchanged empty-cell background noise
     * and newly-occupied cell signal strength. Keeps [baseThreshold] unchanged on normal
     * crisp frames, relaxes gently on quiet downscaled frames with softer preview contrast,
     * and raises on noisy frames.
     */
    fun computeAdaptiveDiffThreshold(
        baseThreshold: Int,
        emptyUnchangedDiffs: IntArray,
        addedOccupiedDiffs: IntArray
    ): Int {
        if (baseThreshold <= 0 || emptyUnchangedDiffs.isEmpty()) {
            return baseThreshold
        }
        val sortedNoise = emptyUnchangedDiffs.sortedArray()
        val p75Noise = sortedNoise[(sortedNoise.size * 3) / 4].coerceAtLeast(0)

        val minAllowed = (baseThreshold * 0.67f).toInt().coerceAtLeast(MIN_ADAPTIVE_DIFF_FLOOR)
        val maxAllowed = (baseThreshold * 1.35f).toInt().coerceAtMost(MAX_ADAPTIVE_DIFF_CEIL)
            .coerceAtLeast(baseThreshold)

        if (p75Noise >= 8) {
            return (p75Noise + 10).coerceIn(baseThreshold, maxAllowed)
        }

        if (p75Noise <= 3 && addedOccupiedDiffs.isNotEmpty()) {
            val sortedSignal = addedOccupiedDiffs.sortedArray()
            val medianSignal = sortedSignal[sortedSignal.size / 2]
            if (medianSignal in minAllowed until baseThreshold) {
                val relaxed = (p75Noise * 2 + 10).coerceIn(minAllowed, baseThreshold)
                return minOf(relaxed, medianSignal).coerceAtLeast(minAllowed)
            }
        }

        return baseThreshold
    }

    fun isNearRejectedPoint(
        x: Float,
        y: Float,
        rejectedPoints: List<RejectedReleasePoint>,
        cellPx: Float
    ): Boolean {
        if (!x.isFinite() || !y.isFinite() || rejectedPoints.isEmpty() || cellPx <= 0f) {
            return false
        }
        val radiusPx = cellPx * REJECTED_POINT_RADIUS_CELLS
        return rejectedPoints.any { point ->
            point.x.isFinite() &&
                point.y.isFinite() &&
                hypot((x - point.x).toDouble(), (y - point.y).toDouble()) <= radiusPx
        }
    }

    fun computeBlockedSides(
        board: Array<IntArray>,
        pieceCells: List<Pair<Int, Int>>,
        targetRow: Int,
        targetCol: Int,
        gridSize: Int
    ): BlockedSides {
        val occupiedByPiece = HashSet<Pair<Int, Int>>(pieceCells.size * 2)
        for ((cx, cy) in pieceCells) {
            occupiedByPiece.add((targetRow + cy) to (targetCol + cx))
        }

        fun isBlocked(r: Int, c: Int): Boolean {
            if ((r to c) in occupiedByPiece) return false
            if (r !in 0 until gridSize || c !in 0 until gridSize) return true
            val rowArr = board.getOrNull(r) ?: return true
            return (rowArr.getOrNull(c) ?: 1) != 0
        }

        var top = 0
        var bottom = 0
        var left = 0
        var right = 0
        for ((r, c) in occupiedByPiece) {
            if (isBlocked(r - 1, c)) top++
            if (isBlocked(r + 1, c)) bottom++
            if (isBlocked(r, c - 1)) left++
            if (isBlocked(r, c + 1)) right++
        }
        return BlockedSides(
            topBlocked = top,
            bottomBlocked = bottom,
            leftBlocked = left,
            rightBlocked = right
        )
    }

    /**
     * Finds the first untried sub-cell release coordinate around [anchorX],[anchorY]
     * that stays outside the rejection radius of every previously rejected release point,
     * prioritizing movement away from occupied cells or board borders adjacent to the target.
     */
    fun findSubCellEscapeTargetPx(
        anchorX: Float,
        anchorY: Float,
        rejectedPoints: List<RejectedReleasePoint>,
        blockedSides: BlockedSides,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        frameWidth: Int,
        frameHeight: Int
    ): ClampedTarget? {
        val safeGrid = gridSize.coerceAtLeast(1)
        val cell = (boardSize / safeGrid.toFloat()).coerceAtLeast(1f)
        val candidates = ArrayList<Pair<Float, Float>>(24)

        val boardRight = boardLeft + boardSize
        val boardBottom = boardTop + boardSize

        // If the rejected point lies outside the playable board (most commonly below boardBottom
        // at releaseRow >= 9), jump straight inside the board margin on the very first escape step
        // instead of wasting a retry just a few pixels outside the edge.
        if (anchorY > boardBottom) {
            val insideBottomOffsetCells = ((boardBottom - 0.25f * cell) - anchorY) / cell
            candidates.add(0f to insideBottomOffsetCells)
        } else if (anchorY < boardTop) {
            val insideTopOffsetCells = ((boardTop + 0.25f * cell) - anchorY) / cell
            candidates.add(0f to insideTopOffsetCells)
        }
        if (anchorX > boardRight) {
            val insideRightOffsetCells = ((boardRight - 0.25f * cell) - anchorX) / cell
            candidates.add(insideRightOffsetCells to 0f)
        } else if (anchorX < boardLeft) {
            val insideLeftOffsetCells = ((boardLeft + 0.25f * cell) - anchorX) / cell
            candidates.add(insideLeftOffsetCells to 0f)
        }

        // Prioritize shifting away from the more-blocked edge next (e.g. up away from occupied row).
        if (blockedSides.bottomBlocked > blockedSides.topBlocked) {
            candidates.add(0f to -0.42f)
            candidates.add(0f to -0.75f)
        } else if (blockedSides.topBlocked > blockedSides.bottomBlocked) {
            candidates.add(0f to 0.42f)
            candidates.add(0f to 0.75f)
        }
        if (blockedSides.rightBlocked > blockedSides.leftBlocked) {
            candidates.add(-0.42f to 0f)
            candidates.add(-0.75f to 0f)
        } else if (blockedSides.leftBlocked > blockedSides.rightBlocked) {
            candidates.add(0.42f to 0f)
            candidates.add(0.75f to 0f)
        }

        // Complete cardinal, diagonal, and deeper sub-cell probe ring.
        val fallbackRing = listOf(
            0f to -0.42f,
            -0.42f to 0f,
            0.42f to 0f,
            0f to 0.42f,
            -0.38f to -0.38f,
            0.38f to -0.38f,
            -0.38f to 0.38f,
            0.38f to 0.38f,
            0f to -0.78f,
            -0.78f to 0f,
            0.78f to 0f,
            0f to 0.78f
        )
        candidates.addAll(fallbackRing)

        val seenOffsets = HashSet<Pair<Float, Float>>(candidates.size * 2)
        for (offset in candidates) {
            if (!seenOffsets.add(offset)) continue
            val rawX = anchorX + offset.first * cell
            val rawY = anchorY + offset.second * cell
            val clamped = clampContinuousTargetPx(
                rawX = rawX,
                rawY = rawY,
                boardLeft = boardLeft,
                boardTop = boardTop,
                boardSize = boardSize,
                gridSize = safeGrid,
                frameWidth = frameWidth,
                frameHeight = frameHeight
            )
            if (!isNearRejectedPoint(clamped.x, clamped.y, rejectedPoints, cell)) {
                return clamped
            }
        }
        return null
    }

    /**
     * Primes the servo state after a sub-cell escape shift so if the shift slightly
     * overshoots into an adjacent preview cell, the next adjustment bisects to 0.25 cell
     * instead of jumping back onto the rejected coordinate.
     */
    fun servoStateAfterEscape(dxPx: Float, dyPx: Float): ServoState {
        val rowAxis = when {
            dyPx < -1f -> ServoAxisState(lastDelta = -1, stepScale = 0.5f)
            dyPx > 1f -> ServoAxisState(lastDelta = 1, stepScale = 0.5f)
            else -> ServoAxisState()
        }
        val colAxis = when {
            dxPx < -1f -> ServoAxisState(lastDelta = -1, stepScale = 0.5f)
            dxPx > 1f -> ServoAxisState(lastDelta = 1, stepScale = 0.5f)
            else -> ServoAxisState()
        }
        return ServoState(rowAxis = rowAxis, colAxis = colAxis)
    }

    /**
     * Computes adaptive drag duration tuned for either direct VirtualDisplay LocalSocket
     * (60fps smoothStep) or slower AccessibilityService gesture dispatch.
     */
    fun adaptiveDragDurationMs(
        distanceCells: Float,
        cellCount: Int,
        maxSpan: Int,
        retry: Boolean,
        embeddedVirtualDisplay: Boolean
    ): Long {
        val safeDist = if (distanceCells.isFinite()) distanceCells.coerceAtLeast(0f) else 4f
        val safeCells = cellCount.coerceAtLeast(1)
        val safeSpan = maxSpan.coerceAtLeast(1)
        return if (embeddedVirtualDisplay) {
            val baseMs = 220f + safeDist * 30f
            val sizePenaltyMs = (safeCells - 1) * 14f
            val spanPenaltyMs = (safeSpan - 2).coerceAtLeast(0) * 20f
            val retryPenaltyMs = if (retry) 150f else 0f
            (baseMs + sizePenaltyMs + spanPenaltyMs + retryPenaltyMs)
                .toLong()
                .coerceIn(320L, 760L)
        } else {
            val baseMs = 420f + safeDist * 72f
            val sizePenaltyMs = (safeCells - 1) * 28f
            val spanPenaltyMs = (safeSpan - 2).coerceAtLeast(0) * 45f
            val retryPenaltyMs = if (retry) 230f else 0f
            (baseMs + sizePenaltyMs + spanPenaltyMs + retryPenaltyMs)
                .toLong()
                .coerceIn(620L, 1450L)
        }
    }

    /**
     * Returns true when an exact post-drop verification (2 stable frames with expected board
     * and consumed source slot) already proves the mid-batch board is stable, allowing the
     * solver to proceed directly without a redundant multi-frame SCAN_VALIDATION cycle.
     */
    fun canSkipRedundantScanValidationAfterExactDrop(
        previousStableBlockCount: Int,
        currentBlockCount: Int,
        hasScanAmbiguity: Boolean
    ): Boolean {
        return !hasScanAmbiguity &&
            previousStableBlockCount in 2..3 &&
            currentBlockCount in 1 until previousStableBlockCount
    }

    /**
     * Builds the board state immediately after placing [pieceCells] at ([targetRow],[targetCol])
     * before any completed row, column, or 3x3 clear animation removes cells.
     */
    fun preClearBoardAfterMove(
        boardBefore: Array<IntArray>,
        pieceCells: List<Pair<Int, Int>>,
        targetRow: Int,
        targetCol: Int,
        gridSize: Int
    ): Array<IntArray>? {
        if (gridSize <= 0 || pieceCells.isEmpty()) return null
        val copy = Array(gridSize) { r ->
            IntArray(gridSize) { c -> boardBefore.getOrNull(r)?.getOrNull(c) ?: 0 }
        }
        for ((cx, cy) in pieceCells) {
            val r = targetRow + cy
            val c = targetCol + cx
            if (r !in 0 until gridSize || c !in 0 until gridSize || copy[r][c] != 0) {
                return null
            }
            copy[r][c] = 1
        }
        return copy
    }

    /**
     * Returns true when [currentBoard] matches [expectedBoard] everywhere except for:
     * 1. cells that were occupied in [preClearBoard] and are scheduled to clear to 0 (flash-out), or
     * 2. a transient floating score/combo popup cluster (rows 1..7, cols 1..7 on a 9x9 board)
     *    appearing right after a line/3x3 clear while all expected occupied cells are already in place.
     * Prevents false MISPLACED recovery while clear/score animations are still fading out.
     */
    fun isClearAnimationInProgress(
        currentBoard: Array<IntArray>,
        preClearBoard: Array<IntArray>?,
        expectedBoard: Array<IntArray>?,
        gridSize: Int
    ): Boolean {
        if (preClearBoard == null || expectedBoard == null || gridSize <= 0) return false
        var stillClearingCells = 0
        var popupCells = 0
        val popupMin = if (gridSize >= 5) 1 else 0
        val popupMax = (gridSize - 1 - popupMin).coerceAtLeast(popupMin)
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val cur = currentBoard.getOrNull(r)?.getOrNull(c) ?: 0
                val pre = preClearBoard.getOrNull(r)?.getOrNull(c) ?: 0
                val exp = expectedBoard.getOrNull(r)?.getOrNull(c) ?: 0
                if (cur == exp) continue
                if (cur == 1 && pre == 1 && exp == 0) {
                    stillClearingCells++
                } else if (
                    cur == 1 &&
                    pre == 0 &&
                    exp == 0 &&
                    r in popupMin..popupMax &&
                    c in popupMin..popupMax
                ) {
                    popupCells++
                } else {
                    return false
                }
            }
        }
        return stillClearingCells > 0 || popupCells in 1..MAX_CLEAR_POPUP_CELLS
    }

    /**
     * For a non-clearing move, every cell with `expectedBoard == 1` must be occupied if the piece
     * landed accurately. When zero expected cells are missing (`1->0 == 0`) and only a small set of
     * extra cells (`0->1`) is lit, the extra cells cannot come from a misplaced rigid piece — they
     * are transient visual overlays (e.g. a lingering floating score/combo popup from the prior move).
     */
    fun isTransientOverlayOnExactBoard(
        currentBoard: Array<IntArray>,
        expectedBoard: Array<IntArray>?,
        gridSize: Int
    ): Boolean {
        if (expectedBoard == null || gridSize <= 0) return false
        var extraOccupiedCells = 0
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val cur = currentBoard.getOrNull(r)?.getOrNull(c) ?: 0
                val exp = expectedBoard.getOrNull(r)?.getOrNull(c) ?: 0
                if (cur == exp) continue
                if (cur == 0 && exp == 1) {
                    return false
                }
                if (cur == 1 && exp == 0) {
                    extraOccupiedCells++
                }
            }
        }
        return extraOccupiedCells in 1..MAX_TRANSIENT_OVERLAY_CELLS
    }

    /**
     * Extends post-drop wait budget when a clear/score animation or transient overlay is actively
     * fading so multi-line combo banners (~2.0-2.5s) settle into ACCEPT_EXACT instead of timing out.
     */
    fun postDropMaxFrames(
        baseMaxFrames: Int,
        clearOrOverlayInProgress: Boolean
    ): Int {
        return if (clearOrOverlayInProgress) {
            maxOf(baseMaxFrames, CLEAR_ANIM_MAX_POST_DROP_FRAMES)
        } else {
            baseMaxFrames
        }
    }

    /**
     * Computes a safe screen coordinate near the bottom edge for releasing an aborted drag so
     * Woodoku's upward-lifted piece graphic clears the 9x9 board completely instead of accidentally
     * dropping onto rows 7-8 when returning to the tray piece center.
     */
    fun safeReturnToTrayPointPx(
        sourceX: Float,
        sourceY: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        frameWidth: Int,
        frameHeight: Int
    ): Pair<Float, Float> {
        val safeW = frameWidth.coerceAtLeast(100)
        val safeH = frameHeight.coerceAtLeast(100)
        val safeGrid = gridSize.coerceAtLeast(1)
        val cell = if (boardSize.isFinite() && boardSize > 0f) {
            boardSize / safeGrid.toFloat()
        } else {
            0f
        }
        val boardBottom = if (boardTop.isFinite() && boardSize.isFinite() && boardSize > 0f) {
            boardTop + boardSize
        } else {
            0f
        }
        val minSafeY = if (boardBottom > 0f && cell > 0f) {
            boardBottom + cell * 4.5f
        } else {
            safeH * 0.90f
        }
        val rawY = maxOf(
            if (sourceY.isFinite()) sourceY else minSafeY,
            minSafeY,
            safeH - 40f
        )
        val safeY = rawY.coerceIn(1f, (safeH - 8f).coerceAtLeast(1f))
        val safeX = (if (sourceX.isFinite()) sourceX else safeW * 0.5f)
            .coerceIn(1f, (safeW - 2f).coerceAtLeast(1f))
        return safeX to safeY
    }

    private const val MAX_CLEAR_POPUP_CELLS = 14
    private const val MAX_TRANSIENT_OVERLAY_CELLS = 12
    private const val CLEAR_ANIM_MAX_POST_DROP_FRAMES = 15
}
