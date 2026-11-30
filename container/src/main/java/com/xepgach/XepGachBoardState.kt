package com.xepgach

/**
 * Pure board-state operations kept separate from Android screenshots/gestures.
 * The session remains responsible for the current frame and diagnostics.
 */
internal object XepGachBoardState {
    fun hash(board: Array<IntArray>): String =
        board.joinToString("|") { row -> row.joinToString("") }

    /** Returns null on a move the live board cannot accept; never mutates [board]. */
    fun simulateMove(
        board: Array<IntArray>,
        cells: List<Pair<Int, Int>>,
        row: Int,
        col: Int,
        gridSize: Int = XepGachBoardEvaluator.DEFAULT_GRID_SIZE
    ): Array<IntArray>? {
        if (!XepGachBoardEvaluator.canPlace(board, cells, row, col, gridSize)) return null
        val next = XepGachBoardEvaluator.cloneBoard(board, gridSize)
        XepGachBoardEvaluator.placeCells(next, cells, row, col)
        XepGachBoardEvaluator.clearLines(next, gridSize)
        return next
    }

    fun mismatchSummary(
        expected: Array<IntArray>,
        actual: Array<IntArray>,
        gridSize: Int = XepGachBoardEvaluator.DEFAULT_GRID_SIZE,
        maxExamples: Int = 18
    ): String {
        val differences = mutableListOf<String>()
        var count = 0
        for (row in 0 until gridSize) {
            for (col in 0 until gridSize) {
                val wanted = expected[row][col]
                val current = actual[row][col]
                if (wanted != current) {
                    count++
                    if (differences.size < maxExamples) {
                        differences.add("($row,$col):$wanted->$current")
                    }
                }
            }
        }
        return if (count == 0) "none" else differences.joinToString(",") +
            if (count > maxExamples) ",... total=$count" else ""
    }
}
