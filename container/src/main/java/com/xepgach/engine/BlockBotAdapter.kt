package com.xepgach.engine

/** Conversion helpers used by the screen-capture app. */
object BlockBotAdapter {
    fun boardFromGrid(grid: Array<IntArray>): BitBoard {
        require(grid.size == 9 && grid.all { it.size == 9 }) { "Board must be 9x9" }
        val cells = buildList {
            for (row in 0..8) {
                for (col in 0..8) {
                    if (grid[row][col] != 0) add(Cell(row, col))
                }
            }
        }
        return BitBoard.fromCells(cells)
    }

    fun boardFromGrid(grid: Array<BooleanArray>): BitBoard {
        require(grid.size == 9 && grid.all { it.size == 9 }) { "Board must be 9x9" }
        val cells = buildList {
            for (row in 0..8) {
                for (col in 0..8) {
                    if (grid[row][col]) add(Cell(row, col))
                }
            }
        }
        return BitBoard.fromCells(cells)
    }

    /**
     * Converts normalized piece cells where x is the column and y is the row.
     * Diagonal pieces are supported; cells do not need to be 4-way connected.
     */
    fun pieceFromXYCells(cells: Iterable<Pair<Int, Int>>): Piece {
        return Piece.of(*cells.map { (x, y) -> Cell(row = y, col = x) }.toList().toTypedArray())
    }

    fun piecesFromGrids(grids: Array<Array<BooleanArray>>): List<Piece> {
        require(grids.size == 3) { "Expected exactly 3 piece slots" }
        return grids.map { grid ->
            require(grid.size == 5 && grid.all { it.size == 5 }) { "Each piece grid must be 5x5" }
            val flat = BooleanArray(25)
            for (row in 0..4) {
                for (col in 0..4) flat[row * 5 + col] = grid[row][col]
            }
            Piece.fromGrid(flat)
        }
    }
}
