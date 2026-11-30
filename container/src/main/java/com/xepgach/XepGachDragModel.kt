package com.xepgach

import android.graphics.Point
import com.xepgach.engine.DragAttemptPolicy
import kotlin.math.floor

/**
 * Pure geometry and hotspot model extracted from [XepGachSession].
 * Core logic operates on pure `(x, y)` integer pairs so it is 100% testable on JVM
 * without Android framework stubs; [Point] overloads adapt session models directly.
 */
internal object XepGachDragModel {
    const val WOODOKU_MODEL_REFERENCE_WIDTH = 3
    const val WOODOKU_MODEL_REFERENCE_HEIGHT = 3
    const val WOODOKU_MODEL_TOUCH_X_3X3_CELLS = 1.50f
    const val WOODOKU_MODEL_TOUCH_Y_3X3_CELLS = 2.50f
    const val WOODOKU_MODEL_PER_WIDTH_CELL_X = 1.00f
    const val WOODOKU_MODEL_PER_HEIGHT_CELL_Y = 1.00f
    const val WOODOKU_MODEL_MIN_TOUCH_X_CELLS = 0.25f

    private fun toCoords(cells: List<Point>): List<Pair<Int, Int>> = cells.map { it.x to it.y }

    fun isReverseLThreeShapeCoords(cells: List<Pair<Int, Int>>): Boolean {
        if (cells.size != 3) return false
        return cells.toSet() == setOf(0 to 0, 1 to 0, 0 to 1)
    }

    fun isBottomRightLFourShapeCoords(cells: List<Pair<Int, Int>>): Boolean {
        if (cells.size != 4) return false
        return cells.toSet() == setOf(0 to 0, 1 to 0, 2 to 0, 2 to 1)
    }

    fun isRightTopJFourShapeCoords(cells: List<Pair<Int, Int>>): Boolean {
        if (cells.size != 4) return false
        return cells.toSet() == setOf(2 to 0, 0 to 1, 1 to 1, 2 to 1)
    }

    fun dragShapeKeyCoords(cells: List<Pair<Int, Int>>): String {
        val normalized = cells
            .sortedWith(compareBy<Pair<Int, Int>> { it.second }.thenBy { it.first })
            .joinToString("_") { "${it.first}-${it.second}" }
        val width = cells.maxOf { it.first } - cells.minOf { it.first } + 1
        val height = cells.maxOf { it.second } - cells.minOf { it.second } + 1

        return if (isBottomRightLFourShapeCoords(cells)) {
            "shape_v9_l4_exact_release_${width}x${height}_$normalized"
        } else {
            "shape_v6_woodoku_${width}x${height}_$normalized"
        }
    }

    fun pieceCenterCellsCoords(cells: List<Pair<Int, Int>>): Pair<Float, Float> {
        val minX = cells.minOf { it.first }
        val maxX = cells.maxOf { it.first }
        val minY = cells.minOf { it.second }
        val maxY = cells.maxOf { it.second }
        return ((minX + maxX + 1f) / 2f) to ((minY + maxY + 1f) / 2f)
    }

    fun selectSourceCellCoord(cells: List<Pair<Int, Int>>): Pair<Int, Int> {
        require(cells.isNotEmpty()) { "Piece must contain at least one cell" }
        val centerX = (cells.minOf { it.first } + cells.maxOf { it.first }) / 2.0
        val centerY = (cells.minOf { it.second } + cells.maxOf { it.second }) / 2.0
        return cells.minWithOrNull(
            compareBy<Pair<Int, Int>> {
                val dx = it.first - centerX
                val dy = it.second - centerY
                dx * dx + dy * dy
            }.thenBy { it.second }.thenBy { it.first }
        ) ?: cells.first()
    }

    fun buildSourceCandidateCoords(cells: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val preferred =
            if (isBottomRightLFourShapeCoords(cells)) (2 to 1)
            else selectSourceCellCoord(cells)

        val centerX = cells.map { it.first }.average()
        val centerY = cells.map { it.second }.average()
        val ordered = cells
            .distinct()
            .sortedWith(
                compareBy<Pair<Int, Int>> {
                    val dx = it.first - centerX
                    val dy = it.second - centerY
                    dx * dx + dy * dy
                }.thenByDescending { it.second }.thenBy { it.first }
            )

        return (listOf(preferred) + ordered)
            .distinct()
            .take(3)
    }

    fun legacyPreferredDragOffsetCoords(cells: List<Pair<Int, Int>>): Pair<Float, Float> {
        val minX = cells.minOf { it.first }
        val maxX = cells.maxOf { it.first }
        val minY = cells.minOf { it.second }
        val maxY = cells.maxOf { it.second }

        val width = maxX - minX + 1
        val height = maxY - minY + 1
        val isFilledRectangle = cells.size == width * height

        return when {
            isReverseLThreeShapeCoords(cells) -> -0.50f to 0.50f
            width == 1 && height >= 2 -> -0.50f to ((height - 1) * 0.50f).coerceAtMost(2.0f)
            height == 1 && width == 2 -> -0.75f to 0.45f
            height == 1 && width >= 3 -> 0f to 0f
            isFilledRectangle && width == 2 && height == 2 -> 0f to 1.00f
            isFilledRectangle -> 0f to 0f
            else -> {
                val sourceCell = selectSourceCellCoord(cells)
                val sourceCenterX = sourceCell.first + 0.5f
                val sourceCenterY = sourceCell.second + 0.5f
                val pieceCenterX = (minX + maxX + 1f) / 2f
                val pieceCenterY = (minY + maxY + 1f) / 2f
                (sourceCenterX - pieceCenterX) to (sourceCenterY - pieceCenterY)
            }
        }
    }

    fun woodokuSizeHotspotCoords(cells: List<Pair<Int, Int>>): Pair<Float, Float> {
        val width = cells.maxOf { it.first } - cells.minOf { it.first } + 1
        val height = cells.maxOf { it.second } - cells.minOf { it.second } + 1

        val touchX = (
            WOODOKU_MODEL_TOUCH_X_3X3_CELLS +
                (width - WOODOKU_MODEL_REFERENCE_WIDTH) * WOODOKU_MODEL_PER_WIDTH_CELL_X
            ).coerceAtLeast(WOODOKU_MODEL_MIN_TOUCH_X_CELLS)
        val touchY = WOODOKU_MODEL_TOUCH_Y_3X3_CELLS +
            (height - WOODOKU_MODEL_REFERENCE_HEIGHT) * WOODOKU_MODEL_PER_HEIGHT_CELL_Y

        return touchX to touchY
    }

    fun legacyPreferredHotspotCoords(cells: List<Pair<Int, Int>>): Pair<Float, Float> {
        val center = pieceCenterCellsCoords(cells)
        val legacy = legacyPreferredDragOffsetCoords(cells)
        return (center.first + legacy.first) to (center.second + legacy.second)
    }

    fun preferredDragOffsetCoords(cells: List<Pair<Int, Int>>): Pair<Float, Float> {
        val minX = cells.minOf { it.first }
        val maxX = cells.maxOf { it.first }
        val minY = cells.minOf { it.second }
        val maxY = cells.maxOf { it.second }

        val width = maxX - minX + 1
        val height = maxY - minY + 1
        val isFilledRectangle = cells.size == width * height
        val model = woodokuSizeHotspotCoords(cells)

        return when {
            width == 1 || height == 1 -> 0f to 0f
            isReverseLThreeShapeCoords(cells) -> 0f to 0f
            isFilledRectangle && width == 2 && height == 2 -> 1.00f to 1.00f
            isRightTopJFourShapeCoords(cells) -> 0f to 1.00f
            isBottomRightLFourShapeCoords(cells) -> 0f to 1.00f
            isFilledRectangle -> 0f to 0f
            else -> {
                val legacy = legacyPreferredHotspotCoords(cells)
                (legacy.first - model.first) to (legacy.second - model.second)
            }
        }
    }

    fun releaseCellOffsetForCoords(
        cells: List<Pair<Int, Int>>,
        residual: Pair<Float, Float>
    ): Pair<Int, Int> {
        val model = woodokuSizeHotspotCoords(cells)
        val colOffset = floor((model.first + residual.first).toDouble()).toInt()
        val rowOffset = floor((model.second + residual.second).toDouble()).toInt()
        return rowOffset to colOffset
    }

    fun adaptiveDragCandidatesCoords(
        cells: List<Pair<Int, Int>>,
        learned: Pair<Float, Float>? = null,
        maxCandidates: Int = 12
    ): List<Pair<Float, Float>> {
        val model = woodokuSizeHotspotCoords(cells)
        val legacyHotspot = legacyPreferredHotspotCoords(cells)
        val legacyResidual = (legacyHotspot.first - model.first) to (legacyHotspot.second - model.second)
        val base = learned ?: preferredDragOffsetCoords(cells)

        return DragAttemptPolicy.adaptiveCandidates(
            modelX = model.first,
            modelY = model.second,
            learnedX = base.first,
            learnedY = base.second,
            legacyX = legacyResidual.first,
            legacyY = legacyResidual.second,
            maxCandidates = maxCandidates
        ).map { it.x to it.y }
    }

    // Android Point bridge overloads for XepGachSession
    fun isReverseLThreeShape(cells: List<Point>): Boolean = isReverseLThreeShapeCoords(toCoords(cells))
    fun isBottomRightLFourShape(cells: List<Point>): Boolean = isBottomRightLFourShapeCoords(toCoords(cells))
    fun isRightTopJFourShape(cells: List<Point>): Boolean = isRightTopJFourShapeCoords(toCoords(cells))
    fun dragShapeKey(cells: List<Point>): String = dragShapeKeyCoords(toCoords(cells))
    fun woodokuSizeHotspot(cells: List<Point>): Pair<Float, Float> = woodokuSizeHotspotCoords(toCoords(cells))
    fun preferredDragOffset(cells: List<Point>): Pair<Float, Float> = preferredDragOffsetCoords(toCoords(cells))
    fun releaseCellOffsetFor(cells: List<Point>, residual: Pair<Float, Float>): Pair<Int, Int> =
        releaseCellOffsetForCoords(toCoords(cells), residual)
    fun adaptiveDragCandidates(
        cells: List<Point>,
        learned: Pair<Float, Float>? = null,
        maxCandidates: Int = 12
    ): List<Pair<Float, Float>> = adaptiveDragCandidatesCoords(toCoords(cells), learned, maxCandidates)

    fun buildSourceCandidates(cells: List<Point>): List<Point> =
        buildSourceCandidateCoords(toCoords(cells)).map { (x, y) -> Point(x, y) }

    fun projectedPlacementCells(moveRow: Int, moveCol: Int, cells: List<Point>): List<Point> =
        cells.map { cell -> Point(moveCol + cell.x, moveRow + cell.y) }
}
