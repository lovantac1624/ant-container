package com.xepgach

import android.graphics.Point

internal data class BlockShape(
    val cells: List<Point>,
    val slotIndex: Int,
    val startX: Float,
    val startY: Float,
    val cellSize: Float
)

internal data class BestMove(
    val blockIndex: Int,
    val row: Int,
    val col: Int,
    val score: Int
)

internal data class MovePlan(
    val moves: List<BestMove>,
    val score: Long
)

internal data class DragCoordinates(
    val sourceX: Float,
    val sourceY: Float,
    val targetX: Float,
    val targetY: Float,
    val releaseRow: Int,
    val releaseCol: Int,
    val rawReleaseRow: Int,
    val rawReleaseCol: Int,
    val wasClampedInsideBoard: Boolean,
    val hotspotX: Float,
    val hotspotY: Float
)

internal data class VisualBoardFrame(
    val colors: IntArray,
    val occupied: Array<IntArray>
)

internal data class VisualPreviewPlacement(
    val row: Int,
    val col: Int,
    val score: Float,
    val averageDifference: Float,
    val occupiedHits: Int,
    val strongDifferenceHits: Int
)

