package com.xepgach

import android.util.Log
import com.xepgach.engine.VisualDragServoPolicy
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Pure visual-preview matching and extended release-cell geometry helpers extracted from [XepGachSession].
 */
internal object XepGachVisualMatcher {
    private const val TAG = "XepGach"

    fun detectVisualPreview(
        frame: VisualBoardFrame,
        baseline: Array<IntArray>,
        baselineColors: IntArray,
        block: BlockShape,
        expectedMove: BestMove,
        gridSize: Int,
        visualAlignDiffThreshold: Int,
        colorDistanceFn: (Int, Int) -> Int
    ): VisualPreviewPlacement? {
        if (baselineColors.size != gridSize * gridSize) return null

        val differences = IntArray(gridSize * gridSize)
        var addedOccupiedTotal = 0
        val emptyUnchangedDiffList = ArrayList<Int>(gridSize * gridSize)
        val addedOccupiedDiffList = ArrayList<Int>(16)

        for (row in 0 until gridSize) {
            for (col in 0 until gridSize) {
                val index = row * gridSize + col
                val diff = colorDistanceFn(baselineColors[index], frame.colors[index])
                differences[index] = diff

                if (baseline[row][col] == 0 && frame.occupied[row][col] == 1) {
                    addedOccupiedTotal++
                    addedOccupiedDiffList.add(diff)
                } else if (baseline[row][col] == 0 && frame.occupied[row][col] == 0) {
                    emptyUnchangedDiffList.add(diff)
                }
            }
        }

        val effectiveDiffThreshold = VisualDragServoPolicy.computeAdaptiveDiffThreshold(
            baseThreshold = visualAlignDiffThreshold,
            emptyUnchangedDiffs = emptyUnchangedDiffList.toIntArray(),
            addedOccupiedDiffs = addedOccupiedDiffList.toIntArray()
        )
        val diffScale = effectiveDiffThreshold.toFloat() /
            visualAlignDiffThreshold.coerceAtLeast(1).toFloat()

        var best: VisualPreviewPlacement? = null
        var lowerOneRowCandidate: VisualPreviewPlacement? = null
        var lowerTwoRowCandidate: VisualPreviewPlacement? = null
        var secondScore = Float.NEGATIVE_INFINITY

        val shapeWidth = block.cells.maxOf { it.x } + 1
        val shapeHeight = block.cells.maxOf { it.y } + 1
        val pieceCells = block.cells.map { it.x to it.y }

        for (row in 0..(gridSize - shapeHeight)) {
            for (col in 0..(gridSize - shapeWidth)) {
                if (!XepGachBoardEvaluator.canPlace(baseline, pieceCells, row, col, gridSize)) {
                    continue
                }

                var differenceSum = 0
                var strongDifferenceHits = 0
                var occupiedHits = 0

                for (cell in block.cells) {
                    val boardRow = row + cell.y
                    val boardCol = col + cell.x
                    val index = boardRow * gridSize + boardCol
                    val difference = differences[index]

                    differenceSum += difference
                    if (difference >= effectiveDiffThreshold) {
                        strongDifferenceHits++
                    }
                    if (baseline[boardRow][boardCol] == 0 && frame.occupied[boardRow][boardCol] == 1) {
                        occupiedHits++
                    }
                }

                val averageDifference = differenceSum.toFloat() / block.cells.size.toFloat()
                val outsideAdded = (addedOccupiedTotal - occupiedHits).coerceAtLeast(0)
                val distanceToExpected = abs(row - expectedMove.row) + abs(col - expectedMove.col)

                val score =
                    occupiedHits * 150f +
                        strongDifferenceHits * 42f +
                        averageDifference * 5f -
                        outsideAdded * 28f -
                        distanceToExpected * 1.5f

                val candidate = VisualPreviewPlacement(
                    row = row,
                    col = col,
                    score = score,
                    averageDifference = averageDifference,
                    occupiedHits = occupiedHits,
                    strongDifferenceHits = strongDifferenceHits
                )

                if (col == expectedMove.col) {
                    if (row == expectedMove.row + 1) {
                        lowerOneRowCandidate = candidate
                    } else if (row == expectedMove.row + 2) {
                        lowerTwoRowCandidate = candidate
                    }
                }

                val currentBest = best
                if (currentBest == null || candidate.score > currentBest.score) {
                    secondScore = currentBest?.score ?: Float.NEGATIVE_INFINITY
                    best = candidate
                } else if (candidate.score > secondScore) {
                    secondScore = candidate.score
                }
            }
        }

        val winner = best ?: return null
        val isLargePiece = block.cells.size >= 7
        val minimumStrong = when {
            block.cells.size <= 3 -> block.cells.size
            isLargePiece -> maxOf(3, ceil(block.cells.size * 0.34).toInt())
            else -> ceil(block.cells.size * 0.80).toInt()
        }
        val minimumOccupied = when {
            block.cells.size <= 3 -> block.cells.size
            isLargePiece -> maxOf(3, ceil(block.cells.size * 0.34).toInt())
            else -> block.cells.size - 1
        }

        val normalAvgFloor = (18f * diffScale).coerceAtLeast(12f)
        val exactEdgeAvgFloor = (15f * diffScale).coerceAtLeast(11f)
        val largeOnTargetAvgFloor = (12f * diffScale).coerceAtLeast(10f)
        val largeOffTargetAvgFloor = (15f * diffScale).coerceAtLeast(12f)

        val enoughSignal =
            when {
                block.cells.size <= 3 -> {
                    winner.occupiedHits >= minimumOccupied &&
                        winner.strongDifferenceHits >= minimumStrong &&
                        winner.averageDifference >= normalAvgFloor
                }
                isLargePiece -> {
                    val onTargetMatch =
                        winner.row == expectedMove.row &&
                            winner.col == expectedMove.col &&
                            winner.occupiedHits >= minimumOccupied &&
                            winner.strongDifferenceHits >= minimumStrong &&
                            winner.averageDifference >= largeOnTargetAvgFloor

                    val offTargetMinCells = maxOf(4, ceil(block.cells.size * 0.55).toInt())
                    val offTargetMatch =
                        (winner.row != expectedMove.row || winner.col != expectedMove.col) &&
                            winner.occupiedHits >= offTargetMinCells &&
                            winner.strongDifferenceHits >= offTargetMinCells &&
                            winner.averageDifference >= largeOffTargetAvgFloor

                    onTargetMatch || offTargetMatch
                }
                else -> {
                    val normalStrongMatch =
                        winner.occupiedHits >= minimumOccupied &&
                            winner.strongDifferenceHits >= minimumStrong &&
                            winner.averageDifference >= normalAvgFloor

                    val exactFullOccupiedEdgeMatch =
                        winner.row == expectedMove.row &&
                            winner.col == expectedMove.col &&
                            winner.occupiedHits == block.cells.size &&
                            winner.strongDifferenceHits >= block.cells.size - 1 &&
                            winner.averageDifference >= exactEdgeAvgFloor

                    if (exactFullOccupiedEdgeMatch && !normalStrongMatch) {
                        Log.d(
                            TAG,
                            "VISUAL_PREVIEW_EXACT_FULL_OCCUPIED_ACCEPT " +
                                "target=(${expectedMove.row},${expectedMove.col}) " +
                                "occupied=${winner.occupiedHits}/${block.cells.size} " +
                                "strong=${winner.strongDifferenceHits}/${block.cells.size} " +
                                "avg=${"%.1f".format(winner.averageDifference)}"
                        )
                    }

                    normalStrongMatch || exactFullOccupiedEdgeMatch
                }
            }

        val enoughSeparation =
            secondScore == Float.NEGATIVE_INFINITY ||
                winner.score - secondScore >= (if (isLargePiece) 35f else 10f) ||
                winner.occupiedHits == block.cells.size

        // Downward-slip guard: in Woodoku the opaque floating piece graphic is lifted ABOVE the
        // touch point while the translucent snap shadow sits on the real target row. When the snap
        // shadow drops 1 or 2 rows below expectedMove, BOTH expectedMove (bright opaque graphic)
        // and the lower placement (translucent shadow) light up, and the bright graphic often wins
        // score by 100-200 points on averageDifference alone. Detect this directly by verifying
        // that ALL non-overlapping lower protrusion cells are newly occupied with strong color diff.
        if (
            enoughSignal &&
            !isLargePiece &&
            block.cells.size >= 2 &&
            winner.row == expectedMove.row &&
            winner.col == expectedMove.col
        ) {
            val winnerFootprint = HashSet<Pair<Int, Int>>(block.cells.size * 2)
            for (cell in block.cells) {
                winnerFootprint.add((winner.row + cell.y) to (winner.col + cell.x))
            }

            fun matchesDownwardSlip(candidate: VisualPreviewPlacement?): Boolean {
                if (candidate == null) return false
                if (
                    candidate.occupiedHits < minimumOccupied ||
                    candidate.strongDifferenceHits < minimumStrong ||
                    candidate.averageDifference < maxOf(normalAvgFloor, winner.averageDifference * 0.35f)
                ) {
                    return false
                }
                var lowerOnlyCount = 0
                for (cell in block.cells) {
                    val boardRow = candidate.row + cell.y
                    val boardCol = candidate.col + cell.x
                    if ((boardRow to boardCol) in winnerFootprint) continue
                    lowerOnlyCount++
                    val index = boardRow * gridSize + boardCol
                    val newlyOccupied =
                        baseline[boardRow][boardCol] == 0 && frame.occupied[boardRow][boardCol] == 1
                    if (!newlyOccupied || differences[index] < effectiveDiffThreshold) {
                        return false
                    }
                }
                return lowerOnlyCount > 0
            }

            val slippedLower = when {
                matchesDownwardSlip(lowerOneRowCandidate) -> lowerOneRowCandidate
                matchesDownwardSlip(lowerTwoRowCandidate) -> lowerTwoRowCandidate
                else -> null
            }

            if (slippedLower != null) {
                Log.w(
                    TAG,
                    "VISUAL_PREVIEW_DOWNWARD_SLIP_GUARD " +
                        "target=(${winner.row},${winner.col}) lower=(${slippedLower.row},${slippedLower.col}) " +
                        "dRow=${slippedLower.row - winner.row} " +
                        "gap=${"%.1f".format(winner.score - slippedLower.score)} " +
                        "lowerAvg=${"%.1f".format(slippedLower.averageDifference)} " +
                        "lowerOcc=${slippedLower.occupiedHits}/${block.cells.size}"
                )
                return slippedLower
            }
        }

        Log.d(
            TAG,
            "VISUAL_PREVIEW_SCORE best=(${winner.row},${winner.col}) " +
                "score=${"%.1f".format(winner.score)} " +
                "avg=${"%.1f".format(winner.averageDifference)} " +
                "effDiff=$effectiveDiffThreshold " +
                "occupied=${winner.occupiedHits}/${block.cells.size} " +
                "strong=${winner.strongDifferenceHits}/${block.cells.size} " +
                "gap=${"%.1f".format(winner.score - secondScore)}"
        )

        return if (enoughSignal && enoughSeparation) winner else null
    }

    fun isInsideBoardReleaseCell(row: Int, col: Int, gridSize: Int): Boolean {
        return row in 0 until gridSize && col in 0 until gridSize
    }

    fun isInsideExtendedReleaseArea(row: Int, col: Int, gridSize: Int): Boolean {
        return VisualDragServoPolicy.isInsideExtendedReleaseArea(row, col, gridSize)
    }

    fun boardExtendedReleasePoint(
        row: Int,
        col: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        releaseCellCenter: Float,
        frameWidth: Int,
        frameHeight: Int
    ): Pair<Float, Float> {
        require(isInsideExtendedReleaseArea(row, col, gridSize)) {
            "Release cell outside extended area: ($row,$col)"
        }

        val cell = boardSize / gridSize.toFloat()
        val rawX = boardLeft + (col + releaseCellCenter) * cell
        val rawY = boardTop + (row + releaseCellCenter) * cell

        val safeX = rawX.coerceIn(1f, frameWidth - 2f)
        val safeY = rawY.coerceIn(1f, frameHeight - 2f)

        if (safeX != rawX || safeY != rawY) {
            Log.w(
                TAG,
                "VISUAL_ALIGN_PIXEL_CLAMP " +
                    "release=($row,$col) " +
                    "raw=(${"%.1f".format(rawX)},${"%.1f".format(rawY)}) " +
                    "safe=(${"%.1f".format(safeX)},${"%.1f".format(safeY)})"
            )
        }

        return safeX to safeY
    }

    fun visualSearchOffsets(
        baseRow: Int,
        baseCol: Int,
        block: BlockShape,
        gridSize: Int
    ): List<Pair<Int, Int>> {
        val rowPrimary = if (baseRow >= gridSize - 2) -1 else 1
        val colPrimary = if (baseCol >= gridSize - 2) -1 else 1

        val verticalFirst =
            baseRow <= 1 || baseRow >= gridSize - 2 ||
                (block.cells.maxOf { it.y } - block.cells.minOf { it.y } + 1) >= 3

        val near = if (verticalFirst) {
            listOf(
                rowPrimary to 0,
                0 to colPrimary,
                -rowPrimary to 0,
                0 to -colPrimary,
                rowPrimary to colPrimary,
                rowPrimary to -colPrimary,
                -rowPrimary to colPrimary,
                -rowPrimary to -colPrimary
            )
        } else {
            listOf(
                0 to colPrimary,
                rowPrimary to 0,
                0 to -colPrimary,
                -rowPrimary to 0,
                rowPrimary to colPrimary,
                -rowPrimary to colPrimary,
                rowPrimary to -colPrimary,
                -rowPrimary to -colPrimary
            )
        }

        val far = listOf(
            rowPrimary * 2 to 0,
            0 to colPrimary * 2,
            -rowPrimary * 2 to 0,
            0 to -colPrimary * 2,
            rowPrimary * 2 to colPrimary,
            rowPrimary * 2 to -colPrimary,
            -rowPrimary * 2 to colPrimary,
            -rowPrimary * 2 to -colPrimary,
            rowPrimary to colPrimary * 2,
            -rowPrimary to colPrimary * 2,
            rowPrimary to -colPrimary * 2,
            -rowPrimary to -colPrimary * 2
        )

        return (near + far).distinct()
    }
}
