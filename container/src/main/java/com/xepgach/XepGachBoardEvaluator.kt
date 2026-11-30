package com.xepgach

/**
 * Pure 9x9 board state manipulation and heuristic evaluation utilities shared by
 * [XepGachSession] and JVM unit tests.
 */
internal object XepGachBoardEvaluator {
    const val DEFAULT_GRID_SIZE = 9

    fun canPlace(
        board: Array<IntArray>,
        cells: List<Pair<Int, Int>>,
        row: Int,
        col: Int,
        gridSize: Int = DEFAULT_GRID_SIZE
    ): Boolean {
        for ((dx, dy) in cells) {
            val r = row + dy
            val c = col + dx
            if (r < 0 || r >= gridSize || c < 0 || c >= gridSize) {
                return false
            }
            if (board[r][c] == 1) {
                return false
            }
        }
        return true
    }

    fun cloneBoard(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Array<IntArray> {
        return Array(gridSize) { r ->
            board[r].clone()
        }
    }

    fun placeCells(
        board: Array<IntArray>,
        cells: List<Pair<Int, Int>>,
        row: Int,
        col: Int
    ) {
        for ((dx, dy) in cells) {
            board[row + dy][col + dx] = 1
        }
    }

    fun clearLines(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        val cellsToClear = Array(gridSize) { BooleanArray(gridSize) }
        var unitsCleared = 0

        // Rows
        for (r in 0 until gridSize) {
            if (board[r].all { it == 1 }) {
                unitsCleared++
                for (c in 0 until gridSize) cellsToClear[r][c] = true
            }
        }

        // Columns
        for (c in 0 until gridSize) {
            var full = true
            for (r in 0 until gridSize) {
                if (board[r][c] == 0) {
                    full = false
                    break
                }
            }
            if (full) {
                unitsCleared++
                for (r in 0 until gridSize) cellsToClear[r][c] = true
            }
        }

        // 3x3 subgrids
        val subgridCount = gridSize / 3
        for (blockRow in 0 until subgridCount) {
            for (blockCol in 0 until subgridCount) {
                var full = true
                for (dr in 0 until 3) {
                    for (dc in 0 until 3) {
                        if (board[blockRow * 3 + dr][blockCol * 3 + dc] == 0) {
                            full = false
                            break
                        }
                    }
                    if (!full) break
                }
                if (full) {
                    unitsCleared++
                    for (dr in 0 until 3) {
                        for (dc in 0 until 3) {
                            cellsToClear[blockRow * 3 + dr][blockCol * 3 + dc] = true
                        }
                    }
                }
            }
        }

        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (cellsToClear[r][c]) board[r][c] = 0
            }
        }
        return unitsCleared
    }

    fun countOccupied(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var count = 0
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (board[r][c] == 1) {
                    count++
                }
            }
        }
        return count
    }

    fun evaluateBoardCleanliness(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var score = 0
        val occupied = countOccupied(board, gridSize)
        val holes = countHoles(board, gridSize)
        val roughness = countRoughness(board, gridSize)
        val almostLines = countAlmostLines(board, gridSize)
        val emptyAreas = countEmptyAreas(board, gridSize)
        val emptySquares3x3 = countEmpty3x3Squares(board, gridSize)

        score -= occupied * 20
        score -= holes * 120
        score -= roughness * 25

        score += almostLines * 60
        score += emptyAreas * 30
        score += emptySquares3x3 * 250
        score += evaluateCornerSpace(board, gridSize)
        return score
    }

    fun evaluateFutureMobility(
        board: Array<IntArray>,
        pieceCells: List<List<Pair<Int, Int>>>,
        gridSize: Int = DEFAULT_GRID_SIZE
    ): Int {
        var moves = 0
        for (cells in pieceCells) {
            for (r in 0 until gridSize) {
                for (c in 0 until gridSize) {
                    if (canPlace(board, cells, r, c, gridSize)) {
                        moves++
                    }
                }
            }
        }
        return moves * 20
    }

    fun countHoles(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var holes = 0
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (board[r][c] == 0) {
                    var neighbors = 0
                    if (r > 0 && board[r - 1][c] == 1) neighbors++
                    if (r < gridSize - 1 && board[r + 1][c] == 1) neighbors++
                    if (c > 0 && board[r][c - 1] == 1) neighbors++
                    if (c < gridSize - 1 && board[r][c + 1] == 1) neighbors++
                    if (neighbors >= 3) {
                        holes++
                    }
                }
            }
        }
        return holes
    }

    fun countRoughness(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var roughness = 0
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (board[r][c] == 1) {
                    if (r > 0 && board[r - 1][c] == 0) roughness++
                    if (r < gridSize - 1 && board[r + 1][c] == 0) roughness++
                    if (c > 0 && board[r][c - 1] == 0) roughness++
                    if (c < gridSize - 1 && board[r][c + 1] == 0) roughness++
                }
            }
        }
        return roughness
    }

    fun countAlmostLines(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var count = 0
        for (r in 0 until gridSize) {
            val filled = board[r].count { it == 1 }
            if (filled == 7 || filled == 8) {
                count++
            }
        }
        for (c in 0 until gridSize) {
            var filled = 0
            for (r in 0 until gridSize) {
                if (board[r][c] == 1) {
                    filled++
                }
            }
            if (filled == 7 || filled == 8) {
                count++
            }
        }
        return count
    }

    fun countEmptyAreas(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var score = 0
        for (r in 0 until gridSize) {
            var run = 0
            for (c in 0 until gridSize) {
                if (board[r][c] == 0) {
                    run++
                    if (run >= 3) score++
                } else {
                    run = 0
                }
            }
        }
        for (c in 0 until gridSize) {
            var run = 0
            for (r in 0 until gridSize) {
                if (board[r][c] == 0) {
                    run++
                    if (run >= 3) score++
                } else {
                    run = 0
                }
            }
        }
        return score
    }

    fun countEmpty3x3Squares(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var count = 0
        val subgridCount = gridSize / 3
        for (br in 0 until subgridCount) {
            for (bc in 0 until subgridCount) {
                var empty = true
                for (r in 0 until 3) {
                    for (c in 0 until 3) {
                        if (board[br * 3 + r][bc * 3 + c] == 1) {
                            empty = false
                        }
                    }
                }
                if (empty) {
                    count++
                }
            }
        }
        return count
    }

    fun evaluateCornerSpace(board: Array<IntArray>, gridSize: Int = DEFAULT_GRID_SIZE): Int {
        var score = 0
        val corners = arrayOf(
            0 to 0,
            0 to gridSize - 1,
            gridSize - 1 to 0,
            gridSize - 1 to gridSize - 1
        )
        for ((r, c) in corners) {
            if (board[r][c] == 0) {
                score += 40
            }
        }
        return score
    }
}
