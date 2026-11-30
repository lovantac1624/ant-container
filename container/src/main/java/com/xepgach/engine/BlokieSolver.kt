package com.xepgach.engine

import java.util.concurrent.CancellationException
import kotlin.math.min

/**
 * Pure Kotlin port of the core Blokie search/evaluation logic.
 *
 * The 9x9 board uses two Long values exactly like the C++ engine:
 * - a: rows 0..5 (54 bits)
 * - b: rows 6..8 (27 bits)
 */
data class BitBoard(val a: Long, val b: Long) {
    fun isEmpty(): Boolean = (a or b) == 0L
    fun count(): Int = java.lang.Long.bitCount(a) + java.lang.Long.bitCount(b)

    fun at(row: Int, col: Int): Boolean {
        require(row in 0..8 && col in 0..8)
        val bit = if (row <= 5) 1L shl (row * 9 + col) else 1L shl ((row - 6) * 9 + col)
        return if (row <= 5) (a and bit) != 0L else (b and bit) != 0L
    }

    fun withCellToggled(row: Int, col: Int): BitBoard {
        val bit = if (row <= 5) 1L shl (row * 9 + col) else 1L shl ((row - 6) * 9 + col)
        return if (row <= 5) copy(a = a xor bit) else copy(b = b xor bit)
    }

    infix fun or(other: BitBoard) = BitBoard(a or other.a, b or other.b)
    infix fun and(other: BitBoard) = BitBoard(a and other.a, b and other.b)
    fun minus(other: BitBoard) = BitBoard(a and other.a.inv(), b and other.b.inv())
    fun andNot(other: BitBoard) = minus(other)
    fun intersects(other: BitBoard): Boolean = ((a and other.a) or (b and other.b)) != 0L
    fun invMasked() = BitBoard(a.inv() and ALLOWED_A, b.inv() and ALLOWED_B)

    fun shiftRight() = BitBoard(
        (a and RIGHT_COLUMN_A.inv()) shl 1,
        (b and RIGHT_COLUMN_B.inv()) shl 1
    )

    fun shiftLeft() = BitBoard(
        (a and LEFT_COLUMN_A.inv()) ushr 1,
        (b and LEFT_COLUMN_B.inv()) ushr 1
    )

    fun shiftDown() = BitBoard(
        (a shl 9) and ALLOWED_A,
        ((b shl 9) or ((a and ROW_5) ushr 45)) and ALLOWED_B
    )

    fun shiftUp() = BitBoard(
        (a ushr 9) or ((b and ROW_0) shl 45),
        b ushr 9
    )

    companion object {
        const val ROW_0 = 0x1FFL
        const val TOP_LEFT_CUBE = 0x7L or (0x7L shl 9) or (0x7L shl 18)
        const val ALLOWED_A = 0x3FFFFFFFFFFFFFL
        const val ALLOWED_B = 0x7FFFFFFL
        const val RIGHT_COLUMN_B = (1L shl 8) or (1L shl 17) or (1L shl 26)
        const val RIGHT_COLUMN_A = RIGHT_COLUMN_B or (1L shl 35) or (1L shl 44) or (1L shl 53)
        const val LEFT_COLUMN_A = RIGHT_COLUMN_A ushr 8
        const val LEFT_COLUMN_B = RIGHT_COLUMN_B ushr 8
        const val ROW_5 = ROW_0 shl (5 * 9)

        fun empty() = BitBoard(0L, 0L)
        fun full() = BitBoard(ALLOWED_A, ALLOWED_B)

        fun row(row: Int): BitBoard {
            require(row in 0..8)
            return if (row <= 5) BitBoard(ROW_0 shl (row * 9), 0L)
            else BitBoard(0L, ROW_0 shl ((row - 6) * 9))
        }

        fun column(col: Int): BitBoard {
            require(col in 0..8)
            val shift = 8 - col
            return BitBoard(RIGHT_COLUMN_A ushr shift, RIGHT_COLUMN_B ushr shift)
        }

        fun cube(cubeRow: Int, cubeCol: Int): BitBoard {
            require(cubeRow in 0..2 && cubeCol in 0..2)
            return if (cubeRow < 2) {
                BitBoard(TOP_LEFT_CUBE shl (3 * cubeCol + 27 * cubeRow), 0L)
            } else {
                BitBoard(0L, TOP_LEFT_CUBE shl (3 * cubeCol))
            }
        }

        fun fromCells(cells: Iterable<Cell>): BitBoard {
            var a = 0L
            var b = 0L
            for (cell in cells) {
                require(cell.row in 0..8 && cell.col in 0..8)
                if (cell.row <= 5) a = a or (1L shl (cell.row * 9 + cell.col))
                else b = b or (1L shl ((cell.row - 6) * 9 + cell.col))
            }
            return BitBoard(a, b)
        }
    }
}

data class Cell(val row: Int, val col: Int)

@ConsistentCopyVisibility
data class Piece private constructor(val cells: List<Cell>) {
    val height: Int = (cells.maxOfOrNull { it.row } ?: -1) + 1
    val width: Int = (cells.maxOfOrNull { it.col } ?: -1) + 1
    val count: Int = cells.size

    /** 25-bit normalized shape signature, used to skip equivalent piece orders. */
    val signature: Int = cells.fold(0) { result, cell ->
        result or (1 shl (cell.row * 5 + cell.col))
    }

    fun placements(): List<PiecePlacement> {
        if (cells.isEmpty()) return emptyList()
        val result = ArrayList<PiecePlacement>((10 - height) * (10 - width))
        for (row in 0..(9 - height)) {
            for (col in 0..(9 - width)) {
                var a = 0L
                var b = 0L
                for (cell in cells) {
                    val targetRow = cell.row + row
                    val targetCol = cell.col + col
                    if (targetRow <= 5) {
                        a = a or (1L shl (targetRow * 9 + targetCol))
                    } else {
                        b = b or (1L shl ((targetRow - 6) * 9 + targetCol))
                    }
                }
                result += PiecePlacement(row, col, BitBoard(a, b))
            }
        }
        return result
    }

    companion object {
        fun fromGrid(grid: BooleanArray, side: Int = 5): Piece {
            require(grid.size == side * side)
            val selected = buildList {
                for (row in 0 until side) {
                    for (col in 0 until side) {
                        if (grid[row * side + col]) add(Cell(row, col))
                    }
                }
            }
            if (selected.isEmpty()) return Piece(emptyList())
            val minRow = selected.minOf { it.row }
            val minCol = selected.minOf { it.col }
            return Piece(selected.map { Cell(it.row - minRow, it.col - minCol) })
        }

        fun of(vararg cells: Cell): Piece {
            if (cells.isEmpty()) return Piece(emptyList())
            val minRow = cells.minOf { it.row }
            val minCol = cells.minOf { it.col }
            return Piece(cells.map { Cell(it.row - minRow, it.col - minCol) }.distinct())
        }
    }
}

data class PiecePlacement(val row: Int, val col: Int, val mask: BitBoard)

data class PlannedMove(
    val pieceIndex: Int,
    val row: Int,
    val col: Int,
    val placement: BitBoard,
    val boardBefore: BitBoard,
    val boardAfter: BitBoard,
    val clearedCells: Int
)

data class SolveResult(
    val moves: List<PlannedMove>,
    val finalBoard: BitBoard,
    val evaluation: Long,
    val visitedNodes: Long,
    val timedOut: Boolean = false,
    val stoppedEarly: Boolean = false
)

/** Allocation-free open-addressing set for a pair of Long values. */
private class LongPairHashSet(initialCapacity: Int = 256) {
    private var capacity = 1
    private var mask = 0
    private var size = 0
    private var used = ByteArray(0)
    private var first = LongArray(0)
    private var second = LongArray(0)

    init {
        while (capacity < initialCapacity) capacity = capacity shl 1
        allocate(capacity)
    }

    private fun allocate(newCapacity: Int) {
        capacity = newCapacity
        mask = capacity - 1
        used = ByteArray(capacity)
        first = LongArray(capacity)
        second = LongArray(capacity)
        size = 0
    }

    fun add(a: Long, b: Long): Boolean {
        if ((size + 1) * 10 >= capacity * 7) resize(capacity shl 1)
        var index = mix64(a xor java.lang.Long.rotateLeft(b, 23)).toInt() and mask
        while (used[index].toInt() != 0) {
            if (first[index] == a && second[index] == b) return false
            index = (index + 1) and mask
        }
        used[index] = 1
        first[index] = a
        second[index] = b
        size++
        return true
    }

    private fun resize(newCapacity: Int) {
        val oldUsed = used
        val oldFirst = first
        val oldSecond = second
        allocate(newCapacity)
        for (index in oldUsed.indices) {
            if (oldUsed[index].toInt() != 0) add(oldFirst[index], oldSecond[index])
        }
    }

    private fun mix64(value: Long): Long {
        var z = value
        z = (z xor (z ushr 33)) * -49064778989728563L
        z = (z xor (z ushr 33)) * -4265267296055464877L
        return z xor (z ushr 33)
    }
}

private class CandidateBuffer(capacity: Int) {
    val pieceIndex = IntArray(capacity)
    val placementIndex = IntArray(capacity)
    val nextA = LongArray(capacity)
    val nextB = LongArray(capacity)
    val clearedCells = IntArray(capacity)
    val priority = LongArray(capacity)
    var size: Int = 0

    fun clear() {
        size = 0
    }

    fun add(
        piece: Int,
        placement: Int,
        boardA: Long,
        boardB: Long,
        cleared: Int,
        rank: Long
    ) {
        val index = size++
        pieceIndex[index] = piece
        placementIndex[index] = placement
        nextA[index] = boardA
        nextB[index] = boardB
        clearedCells[index] = cleared
        priority[index] = rank
    }

    /** Small arrays (<=243 items), so insertion sort is faster and allocation-free. */
    fun sortDescending() {
        for (i in 1 until size) {
            val p = pieceIndex[i]
            val placement = placementIndex[i]
            val a = nextA[i]
            val b = nextB[i]
            val cleared = clearedCells[i]
            val rank = priority[i]
            var j = i - 1
            while (j >= 0 && priority[j] < rank) {
                pieceIndex[j + 1] = pieceIndex[j]
                placementIndex[j + 1] = placementIndex[j]
                nextA[j + 1] = nextA[j]
                nextB[j + 1] = nextB[j]
                clearedCells[j + 1] = clearedCells[j]
                priority[j + 1] = priority[j]
                j--
            }
            pieceIndex[j + 1] = p
            placementIndex[j + 1] = placement
            nextA[j + 1] = a
            nextB[j + 1] = b
            clearedCells[j + 1] = cleared
            priority[j + 1] = rank
        }
    }
}

class BlokieSolver {
    private val lineA = LongArray(27)
    private val lineB = LongArray(27)
    private val cubeA = LongArray(9)
    private val cubeB = LongArray(9)
    private val rowA = LongArray(9)
    private val rowB = LongArray(9)
    private val columnA = LongArray(9)
    private val columnB = LongArray(9)

    init {
        var index = 0
        repeat(9) { row ->
            val mask = BitBoard.row(row)
            rowA[row] = mask.a
            rowB[row] = mask.b
            lineA[index] = mask.a
            lineB[index] = mask.b
            index++
        }
        repeat(9) { column ->
            val mask = BitBoard.column(column)
            columnA[column] = mask.a
            columnB[column] = mask.b
            lineA[index] = mask.a
            lineB[index] = mask.b
            index++
        }
        repeat(3) { cubeRow ->
            repeat(3) { cubeColumn ->
                val mask = BitBoard.cube(cubeRow, cubeColumn)
                val cubeIndex = cubeRow * 3 + cubeColumn
                cubeA[cubeIndex] = mask.a
                cubeB[cubeIndex] = mask.b
                lineA[index] = mask.a
                lineB[index] = mask.b
                index++
            }
        }
    }

    private data class IndexedPiece(
        val originalIndex: Int,
        val piece: Piece,
        val placements: List<PiecePlacement>
    )

    @Volatile
    private var cancelled = false

    @Volatile
    var lastTimedOut: Boolean = false
        private set

    @Volatile
    var lastStoppedEarly: Boolean = false
        private set

    fun cancel() {
        cancelled = true
    }

    /**
     * Searches every piece order and legal placement while avoiding repeated states.
     *
     * [timeBudgetMs] is the hard limit. When a complete plan has already been found,
     * [minimumSearchMs] and [stagnationMs] allow a safe early exit after the best score
     * has not improved for a while. Pass 0 for any limit to disable it.
     */
    fun solve(
        initialBoard: BitBoard,
        pieces: List<Piece>,
        timeBudgetMs: Long = 0L,
        minimumSearchMs: Long = 0L,
        stagnationMs: Long = 0L
    ): SolveResult? {
        cancelled = false
        lastTimedOut = false
        lastStoppedEarly = false

        val active = pieces.mapIndexedNotNull { index, piece ->
            if (piece.count == 0) null else IndexedPiece(index, piece, piece.placements())
        }
        if (active.isEmpty()) return null

        val startNanos = System.nanoTime()
        val hardDeadlineNanos = if (timeBudgetMs > 0L) {
            startNanos + timeBudgetMs * 1_000_000L
        } else {
            Long.MAX_VALUE
        }
        val minimumSearchNanos = minimumSearchMs.coerceAtLeast(0L) * 1_000_000L
        val stagnationNanos = stagnationMs.coerceAtLeast(0L) * 1_000_000L
        var lastImprovementNanos = startNanos

        var bestScore = Long.MAX_VALUE
        var bestFinalCount = Int.MAX_VALUE
        var bestMoves: List<PlannedMove>? = null
        var bestBoardA = 0L
        var bestBoardB = 0L
        var visited = 0L

        val fullMask = (1 shl active.size) - 1
        val seenStates = Array(1 shl active.size) { LongPairHashSet(256) }
        val maximumCandidates = active.sumOf { it.placements.size }.coerceAtLeast(1)
        val candidateBuffers = Array(active.size) { CandidateBuffer(maximumCandidates) }

        val pathPiece = IntArray(active.size)
        val pathPlacement = IntArray(active.size)
        val pathBeforeA = LongArray(active.size)
        val pathBeforeB = LongArray(active.size)
        val pathAfterA = LongArray(active.size)
        val pathAfterB = LongArray(active.size)
        val pathCleared = IntArray(active.size)

        fun shouldStop(now: Long = System.nanoTime()): Boolean {
            if (hardDeadlineNanos != Long.MAX_VALUE && now >= hardDeadlineNanos) {
                lastTimedOut = true
                return true
            }
            if (
                bestMoves != null &&
                minimumSearchNanos > 0L &&
                stagnationNanos > 0L &&
                now - startNanos >= minimumSearchNanos &&
                now - lastImprovementNanos >= stagnationNanos
            ) {
                lastStoppedEarly = true
                return true
            }
            return false
        }

        fun legalPlacementCount(boardA: Long, boardB: Long, pieceIndex: Int): Int {
            var count = 0
            for (placement in active[pieceIndex].placements) {
                if (((boardA and placement.mask.a) or (boardB and placement.mask.b)) == 0L) count++
            }
            return count
        }

        fun saveBest(depth: Int, boardA: Long, boardB: Long, score: Long) {
            val finalCount = bitCount(boardA, boardB)
            if (score > bestScore || (score == bestScore && finalCount >= bestFinalCount)) return

            bestScore = score
            bestFinalCount = finalCount
            bestBoardA = boardA
            bestBoardB = boardB
            val moves = ArrayList<PlannedMove>(depth)
            for (index in 0 until depth) {
                val pieceIndex = pathPiece[index]
                val placement = active[pieceIndex].placements[pathPlacement[index]]
                moves += PlannedMove(
                    pieceIndex = active[pieceIndex].originalIndex,
                    row = placement.row,
                    col = placement.col,
                    placement = placement.mask,
                    boardBefore = BitBoard(pathBeforeA[index], pathBeforeB[index]),
                    boardAfter = BitBoard(pathAfterA[index], pathAfterB[index]),
                    clearedCells = pathCleared[index]
                )
            }
            bestMoves = moves
            lastImprovementNanos = System.nanoTime()
        }

        fun search(depth: Int, boardA: Long, boardB: Long, remainingMask: Int) {
            if (cancelled) throw CancellationException("Solver cancelled")
            if ((visited and 0x1FFL) == 0L && shouldStop()) return

            if (remainingMask == 0) {
                // Use best+1 as the cutoff. Cutting exactly at bestScore would make a
                // worse state look tied and could incorrectly win the secondary cell-count tie-break.
                val evaluationLimit = if (bestScore == Long.MAX_VALUE) {
                    Long.MAX_VALUE
                } else {
                    bestScore + 1L
                }
                val score = evaluateRaw(boardA, boardB, evaluationLimit)
                saveBest(depth, boardA, boardB, score)
                return
            }

            if (!seenStates[remainingMask].add(boardA, boardB)) return

            val buffer = candidateBuffers[depth]
            buffer.clear()
            val boardCount = bitCount(boardA, boardB)
            val legalCounts = IntArray(active.size)
            for (pieceIndex in active.indices) {
                if ((remainingMask and (1 shl pieceIndex)) != 0) {
                    legalCounts[pieceIndex] = legalPlacementCount(boardA, boardB, pieceIndex)
                }
            }

            val seenSignatures = IntArray(active.size)
            var seenSignatureCount = 0

            for (pieceIndex in active.indices) {
                if ((remainingMask and (1 shl pieceIndex)) == 0) continue

                val signature = active[pieceIndex].piece.signature
                var duplicateShape = false
                for (signatureIndex in 0 until seenSignatureCount) {
                    if (seenSignatures[signatureIndex] == signature) {
                        duplicateShape = true
                        break
                    }
                }
                if (duplicateShape) continue
                seenSignatures[seenSignatureCount++] = signature

                val indexedPiece = active[pieceIndex]
                val nextRemaining = remainingMask and (1 shl pieceIndex).inv()
                val constrainedBonus = (82 - legalCounts[pieceIndex]).coerceAtLeast(0)

                for (placementIndex in indexedPiece.placements.indices) {
                    val placement = indexedPiece.placements[placementIndex]
                    if (((boardA and placement.mask.a) or (boardB and placement.mask.b)) != 0L) continue

                    val addedA = boardA or placement.mask.a
                    val addedB = boardB or placement.mask.b
                    var clearA = 0L
                    var clearB = 0L
                    var clearedUnits = 0
                    for (lineIndex in lineA.indices) {
                        val maskA = lineA[lineIndex]
                        val maskB = lineB[lineIndex]
                        if ((addedA and maskA) == maskA && (addedB and maskB) == maskB) {
                            clearA = clearA or maskA
                            clearB = clearB or maskB
                            clearedUnits++
                        }
                    }
                    val nextA = addedA and clearA.inv()
                    val nextB = addedB and clearB.inv()
                    val nextCount = bitCount(nextA, nextB)
                    val clearedCells = boardCount + indexedPiece.piece.count - nextCount

                    var futureMobility = 0
                    var anyFutureMove = nextRemaining == 0
                    if (nextRemaining != 0) {
                        for (futurePiece in active.indices) {
                            if ((nextRemaining and (1 shl futurePiece)) == 0) continue
                            val legal = legalPlacementCount(nextA, nextB, futurePiece)
                            futureMobility += legal
                            if (legal > 0) anyFutureMove = true
                        }
                    }
                    if (!anyFutureMove) continue

                    var rank = clearedCells.toLong() * 2_000_000L
                    rank += clearedUnits.toLong() * 350_000L
                    rank += constrainedBonus.toLong() * 10_000L
                    rank += futureMobility.toLong() * 250L
                    rank -= nextCount.toLong() * 100L
                    if (depth == 0) {
                        // Root ordering has the biggest effect under a time budget.
                        rank -= evaluateRaw(nextA, nextB, 8_000_000L) / 8L
                    }

                    buffer.add(
                        piece = pieceIndex,
                        placement = placementIndex,
                        boardA = nextA,
                        boardB = nextB,
                        cleared = clearedCells,
                        rank = rank
                    )
                }
            }

            buffer.sortDescending()

            for (candidateIndex in 0 until buffer.size) {
                if ((visited and 0x1FFL) == 0L && shouldStop()) return

                val pieceIndex = buffer.pieceIndex[candidateIndex]
                val placementIndex = buffer.placementIndex[candidateIndex]
                val nextRemaining = remainingMask and (1 shl pieceIndex).inv()

                pathPiece[depth] = pieceIndex
                pathPlacement[depth] = placementIndex
                pathBeforeA[depth] = boardA
                pathBeforeB[depth] = boardB
                pathAfterA[depth] = buffer.nextA[candidateIndex]
                pathAfterB[depth] = buffer.nextB[candidateIndex]
                pathCleared[depth] = buffer.clearedCells[candidateIndex]

                visited++
                search(
                    depth + 1,
                    buffer.nextA[candidateIndex],
                    buffer.nextB[candidateIndex],
                    nextRemaining
                )

                if (lastTimedOut || lastStoppedEarly || cancelled) return
            }
        }

        search(0, initialBoard.a, initialBoard.b, fullMask)

        val moves = bestMoves ?: return null
        return SolveResult(
            moves = moves,
            finalBoard = BitBoard(bestBoardA, bestBoardB),
            evaluation = bestScore,
            visitedNodes = visited,
            timedOut = lastTimedOut,
            stoppedEarly = lastStoppedEarly
        )
    }

    fun clearCompleted(board: BitBoard): BitBoard {
        var clearA = 0L
        var clearB = 0L
        for (index in lineA.indices) {
            val maskA = lineA[index]
            val maskB = lineB[index]
            if ((board.a and maskA) == maskA && (board.b and maskB) == maskB) {
                clearA = clearA or maskA
                clearB = clearB or maskB
            }
        }
        return BitBoard(board.a and clearA.inv(), board.b and clearB.inv())
    }

    /** Port of GameState::simpleEvalImpl and the trained default weights. */
    fun evaluate(board: BitBoard, max: Long = Long.MAX_VALUE): Long {
        return evaluateRaw(board.a, board.b, max)
    }

    private fun evaluateRaw(boardA: Long, boardB: Long, max: Long): Long {
        var result = 0L

        for (r in 0..2) {
            for (c in 0..2) {
                val index = r * 3 + c
                val occupiedA = cubeA[index] and boardA
                val occupiedB = cubeB[index] and boardB
                if ((occupiedA or occupiedB) != 0L) {
                    val count = bitCount(occupiedA, occupiedB)
                    when {
                        r == 1 && c == 1 -> {
                            result += 204L
                            result += count * 1607L
                        }
                        r == 1 || c == 1 -> {
                            result += 1358L
                            result += count * 2000L
                        }
                        else -> {
                            result += 908L
                            result += count * 3067L
                        }
                    }
                }
            }
        }
        if (result >= max) return max

        val openA = boardA.inv() and BitBoard.ALLOWED_A
        val openB = boardB.inv() and BitBoard.ALLOWED_B

        val shiftLeftA = (openA and BitBoard.LEFT_COLUMN_A.inv()) ushr 1
        val shiftLeftB = (openB and BitBoard.LEFT_COLUMN_B.inv()) ushr 1
        val shiftRightA = (openA and BitBoard.RIGHT_COLUMN_A.inv()) shl 1
        val shiftRightB = (openB and BitBoard.RIGHT_COLUMN_B.inv()) shl 1
        val shiftDownA = (openA shl 9) and BitBoard.ALLOWED_A
        val shiftDownB = ((openB shl 9) or ((openA and BitBoard.ROW_5) ushr 45)) and BitBoard.ALLOWED_B
        val shiftUpA = (openA ushr 9) or ((openB and BitBoard.ROW_0) shl 45)
        val shiftUpB = openB ushr 9

        val blockedRightA = openA and shiftLeftA.inv()
        val blockedRightB = openB and shiftLeftB.inv()
        val blockedLeftA = openA and shiftRightA.inv()
        val blockedLeftB = openB and shiftRightB.inv()
        val blockedUpA = openA and shiftDownA.inv()
        val blockedUpB = openB and shiftDownB.inv()
        val blockedDownA = openA and shiftUpA.inv()
        val blockedDownB = openB and shiftUpB.inv()

        val edgesA = rowA[0] or rowA[8] or columnA[0] or columnA[8]
        val edgesB = rowB[0] or rowB[8] or columnB[0] or columnB[8]

        val horizontalSquashedA = blockedRightA and blockedLeftA
        val horizontalSquashedB = blockedRightB and blockedLeftB
        result += bitCount(horizontalSquashedA and edgesA.inv(), horizontalSquashedB and edgesB.inv()) * 524L
        result += bitCount(horizontalSquashedA and edgesA, horizontalSquashedB and edgesB) * 3386L

        val verticalSquashedA = blockedUpA and blockedDownA
        val verticalSquashedB = blockedUpB and blockedDownB
        result += bitCount(verticalSquashedA and edgesA.inv(), verticalSquashedB and edgesB.inv()) * 524L
        result += bitCount(verticalSquashedA and edgesA, verticalSquashedB and edgesB) * 3386L

        var excludedA = rowA[0] or columnA[0]
        var excludedB = rowB[0] or columnB[0]
        result += bitCount(
            blockedUpA and blockedLeftA and excludedA.inv(),
            blockedUpB and blockedLeftB and excludedB.inv()
        ) * 6540L

        excludedA = rowA[0] or columnA[8]
        excludedB = rowB[0] or columnB[8]
        result += bitCount(
            blockedUpA and blockedRightA and excludedA.inv(),
            blockedUpB and blockedRightB and excludedB.inv()
        ) * 6540L

        excludedA = rowA[8] or columnA[0]
        excludedB = rowB[8] or columnB[0]
        result += bitCount(
            blockedDownA and blockedLeftA and excludedA.inv(),
            blockedDownB and blockedLeftB and excludedB.inv()
        ) * 6540L

        excludedA = rowA[8] or columnA[8]
        excludedB = rowB[8] or columnB[8]
        result += bitCount(
            blockedDownA and blockedRightA and excludedA.inv(),
            blockedDownB and blockedRightB and excludedB.inv()
        ) * 6540L

        var alignedA = rowA[3] or rowA[6]
        var alignedB = rowB[3] or rowB[6]
        result += bitCount(blockedUpA and alignedA.inv(), blockedUpB and alignedB.inv()) * 4450L
        result += bitCount(blockedUpA and alignedA, blockedUpB and alignedB) * 1776L

        alignedA = rowA[2] or rowA[5]
        alignedB = rowB[2] or rowB[5]
        result += bitCount(blockedDownA and alignedA.inv(), blockedDownB and alignedB.inv()) * 4450L
        result += bitCount(blockedDownA and alignedA, blockedDownB and alignedB) * 1776L

        alignedA = columnA[3] or columnA[6]
        alignedB = columnB[3] or columnB[6]
        result += bitCount(blockedLeftA and alignedA.inv(), blockedLeftB and alignedB.inv()) * 4450L
        result += bitCount(blockedLeftA and alignedA, blockedLeftB and alignedB) * 1776L

        alignedA = columnA[2] or columnA[5]
        alignedB = columnB[2] or columnB[5]
        result += bitCount(blockedRightA and alignedA.inv(), blockedRightB and alignedB.inv()) * 4450L
        result += bitCount(blockedRightA and alignedA, blockedRightB and alignedB) * 1776L
        if (result >= max) return max

        val openLeftA = shiftRightA
        val openLeftB = shiftRightB
        val open2LeftA = (openLeftA and BitBoard.RIGHT_COLUMN_A.inv()) shl 1
        val open2LeftB = (openLeftB and BitBoard.RIGHT_COLUMN_B.inv()) shl 1
        val openRightA = shiftLeftA
        val openRightB = shiftLeftB
        val open2RightA = (openRightA and BitBoard.LEFT_COLUMN_A.inv()) ushr 1
        val open2RightB = (openRightB and BitBoard.LEFT_COLUMN_B.inv()) ushr 1
        val openUpA = shiftDownA
        val openUpB = shiftDownB
        val open2UpA = (openUpA shl 9) and BitBoard.ALLOWED_A
        val open2UpB = ((openUpB shl 9) or ((openUpA and BitBoard.ROW_5) ushr 45)) and BitBoard.ALLOWED_B
        val openDownA = shiftUpA
        val openDownB = shiftUpB
        val open2DownA = (openDownA ushr 9) or ((openDownB and BitBoard.ROW_0) shl 45)
        val open2DownB = openDownB ushr 9

        val openUpLeftA = (openUpA and BitBoard.RIGHT_COLUMN_A.inv()) shl 1
        val openUpLeftB = (openUpB and BitBoard.RIGHT_COLUMN_B.inv()) shl 1
        val openDownLeftA = (openDownA and BitBoard.RIGHT_COLUMN_A.inv()) shl 1
        val openDownLeftB = (openDownB and BitBoard.RIGHT_COLUMN_B.inv()) shl 1
        val openUpRightA = (openUpA and BitBoard.LEFT_COLUMN_A.inv()) ushr 1
        val openUpRightB = (openUpB and BitBoard.LEFT_COLUMN_B.inv()) ushr 1
        val openDownRightA = (openDownA and BitBoard.LEFT_COLUMN_A.inv()) ushr 1
        val openDownRightB = (openDownB and BitBoard.LEFT_COLUMN_B.inv()) ushr 1

        val horizontal3A =
            (openA and openLeftA and openRightA) or
                (openA and openLeftA and open2LeftA) or
                (openA and openRightA and open2RightA)
        val horizontal3B =
            (openB and openLeftB and openRightB) or
                (openB and openLeftB and open2LeftB) or
                (openB and openRightB and open2RightB)
        result += bitCount(openA and horizontal3A.inv(), openB and horizontal3B.inv()) * 2665L

        val vertical3A =
            (openA and openUpA and openDownA) or
                (openA and openUpA and open2UpA) or
                (openA and openDownA and open2DownA)
        val vertical3B =
            (openB and openUpB and openDownB) or
                (openB and openUpB and open2UpB) or
                (openB and openDownB and open2DownB)
        result += bitCount(openA and vertical3A.inv(), openB and vertical3B.inv()) * 2665L
        if (result >= max) return max

        fun empty(a: Long, b: Long): Boolean = (a or b) == 0L

        if (empty(
                openA and openLeftA and open2LeftA and openRightA and open2RightA,
                openB and openLeftB and open2LeftB and openRightB and open2RightB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and open2UpA and openDownA and open2DownA,
                openB and openUpB and open2UpB and openDownB and open2DownB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and open2UpA and openRightA and open2RightA,
                openB and openUpB and open2UpB and openRightB and open2RightB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and open2UpA and openLeftA and open2LeftA,
                openB and openUpB and open2UpB and openLeftB and open2LeftB
            )
        ) result += 18185L
        if (empty(
                openA and openDownA and open2DownA and openRightA and open2RightA,
                openB and openDownB and open2DownB and openRightB and open2RightB
            )
        ) result += 18185L
        if (empty(
                openA and openDownA and open2DownA and openLeftA and open2LeftA,
                openB and openDownB and open2DownB and openLeftB and open2LeftB
            )
        ) result += 18185L
        if (empty(
                openA and openLeftA and openRightA and openDownA and open2DownA,
                openB and openLeftB and openRightB and openDownB and open2DownB
            )
        ) result += 18185L
        if (empty(
                openA and openLeftA and openRightA and openUpA and open2UpA,
                openB and openLeftB and openRightB and openUpB and open2UpB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and openDownA and openLeftA and open2LeftA,
                openB and openUpB and openDownB and openLeftB and open2LeftB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and openDownA and openRightA and open2RightA,
                openB and openUpB and openDownB and openRightB and open2RightB
            )
        ) result += 18185L
        if (empty(
                openA and openLeftA and openRightA and openUpA and openDownA,
                openB and openLeftB and openRightB and openUpB and openDownB
            )
        ) result += 18185L
        if (empty(openA and openDownLeftA and openUpRightA, openB and openDownLeftB and openUpRightB)) {
            result += 18185L
        }
        if (empty(openA and openUpLeftA and openDownRightA, openB and openUpLeftB and openDownRightB)) {
            result += 18185L
        }
        if (empty(
                openA and openUpA and openDownA and openUpRightA and openDownRightA,
                openB and openUpB and openDownB and openUpRightB and openDownRightB
            )
        ) result += 18185L
        if (empty(
                openA and openUpA and openDownA and openUpLeftA and openDownLeftA,
                openB and openUpB and openDownB and openUpLeftB and openDownLeftB
            )
        ) result += 18185L
        if (empty(
                openA and openLeftA and openRightA and openUpLeftA and openUpRightA,
                openB and openLeftB and openRightB and openUpLeftB and openUpRightB
            )
        ) result += 18185L
        if (empty(
                openA and openLeftA and openRightA and openDownLeftA and openDownRightA,
                openB and openLeftB and openRightB and openDownLeftB and openDownRightB
            )
        ) result += 18185L

        return min(result, max)
    }

    private fun bitCount(a: Long, b: Long): Int {
        return java.lang.Long.bitCount(a) + java.lang.Long.bitCount(b)
    }
}
