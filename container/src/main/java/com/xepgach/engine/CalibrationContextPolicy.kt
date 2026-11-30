package com.xepgach.engine

/** Produces stable context tags for exact edges, near edges, corners and center. */
object CalibrationContextPolicy {
    fun edgeTag(
        row: Int,
        col: Int,
        width: Int,
        height: Int,
        gridSize: Int,
        nearDistance: Int = 1
    ): String {
        require(width > 0 && height > 0 && gridSize > 0)

        val topGap = row.coerceAtLeast(0)
        val leftGap = col.coerceAtLeast(0)
        val bottomGap = (gridSize - (row + height)).coerceAtLeast(0)
        val rightGap = (gridSize - (col + width)).coerceAtLeast(0)

        val exact = buildList {
            if (topGap == 0) add("T")
            if (bottomGap == 0) add("B")
            if (leftGap == 0) add("L")
            if (rightGap == 0) add("R")
        }
        if (exact.isNotEmpty()) return exact.joinToString("")

        val near = buildList {
            if (topGap in 1..nearDistance) add("NT")
            if (bottomGap in 1..nearDistance) add("NB")
            if (leftGap in 1..nearDistance) add("NL")
            if (rightGap in 1..nearDistance) add("NR")
        }
        return if (near.isEmpty()) "C" else near.joinToString("_")
    }
}
