package com.xepgach

import com.xepgach.engine.BlockBotAdapter
import com.xepgach.engine.BlokieSolver

/**
 * Pure move-planning and solver-budget orchestration extracted from [XepGachSession].
 */
internal class XepGachMovePlanner(
    private val solver: BlokieSolver = BlokieSolver(),
    private val gridSize: Int = XepGachBoardEvaluator.DEFAULT_GRID_SIZE
) {
    data class SearchBudget(
        val timeBudgetMs: Long,
        val minimumSearchMs: Long,
        val stagnationMs: Long
    )

    data class PlanOutcome(
        val plan: MovePlan,
        val visitedNodes: Long,
        val evaluation: Long,
        val finalCells: Int,
        val budgetMs: Long,
        val occupiedCells: Int,
        val timedOut: Boolean,
        val stoppedEarly: Boolean
    )

    fun selectSearchBudget(pieceCount: Int, occupiedCells: Int): SearchBudget = when (pieceCount) {
        1 -> SearchBudget(SOLVER_BUDGET_ONE_PIECE_MS, 0L, 0L)
        2 -> SearchBudget(SOLVER_BUDGET_TWO_PIECES_MS, 0L, 0L)
        else -> when {
            occupiedCells >= 55 -> SearchBudget(
                SOLVER_BUDGET_CRITICAL_MS,
                300L,
                SOLVER_STAGNATION_DENSE_MS
            )
            occupiedCells >= 40 -> SearchBudget(
                SOLVER_BUDGET_DENSE_MS,
                230L,
                SOLVER_STAGNATION_DENSE_MS
            )
            else -> SearchBudget(
                SOLVER_BUDGET_NORMAL_MS,
                170L,
                SOLVER_STAGNATION_NORMAL_MS
            )
        }
    }

    fun calculateBestMovePlan(
        boardState: Array<IntArray>,
        availableBlocks: List<BlockShape>
    ): PlanOutcome? {
        val blocks = availableBlocks
            .sortedBy { it.slotIndex }
            .take(SOLVER_MAX_DEPTH)
        if (blocks.isEmpty()) return null

        val board = BlockBotAdapter.boardFromGrid(boardState)
        val pieces = blocks.map { block ->
            BlockBotAdapter.pieceFromXYCells(block.cells.map { it.x to it.y })
        }
        val occupiedCells = board.count()
        val budget = selectSearchBudget(blocks.size, occupiedCells)

        val result = solver.solve(
            initialBoard = board,
            pieces = pieces,
            timeBudgetMs = budget.timeBudgetMs,
            minimumSearchMs = budget.minimumSearchMs,
            stagnationMs = budget.stagnationMs
        ) ?: return null
        if (result.moves.size != blocks.size) return null

        val moves = result.moves.map { move ->
            val sourceBlock = blocks.getOrNull(move.pieceIndex) ?: return null
            BestMove(
                blockIndex = sourceBlock.slotIndex,
                row = move.row,
                col = move.col,
                score = (-result.evaluation)
                    .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                    .toInt()
            )
        }

        return PlanOutcome(
            plan = MovePlan(moves = moves, score = -result.evaluation),
            visitedNodes = result.visitedNodes,
            evaluation = result.evaluation,
            finalCells = result.finalBoard.count(),
            budgetMs = budget.timeBudgetMs,
            occupiedCells = occupiedCells,
            timedOut = result.timedOut,
            stoppedEarly = result.stoppedEarly
        )
    }

    fun findFallbackSingleMove(
        boardState: Array<IntArray>,
        availableBlocks: List<BlockShape>,
        isBlocked: (BestMove, BlockShape) -> Boolean = { _, _ -> false }
    ): BestMove? {
        var best: BestMove? = null
        var bestScore = Int.MIN_VALUE
        val allPieceCells = availableBlocks.map { block -> block.cells.map { it.x to it.y } }

        for (block in availableBlocks) {
            val cells = block.cells.map { it.x to it.y }
            for (row in 0 until gridSize) {
                for (col in 0 until gridSize) {
                    if (!XepGachBoardEvaluator.canPlace(boardState, cells, row, col, gridSize)) {
                        continue
                    }
                    val candidateMove = BestMove(
                        blockIndex = block.slotIndex,
                        row = row,
                        col = col,
                        score = 0
                    )
                    if (isBlocked(candidateMove, block)) {
                        continue
                    }

                    val simulated = XepGachBoardEvaluator.cloneBoard(boardState, gridSize)
                    XepGachBoardEvaluator.placeCells(simulated, cells, row, col)
                    val cleared = XepGachBoardEvaluator.clearLines(simulated, gridSize)
                    val score = cleared * 100_000 +
                        XepGachBoardEvaluator.evaluateBoardCleanliness(simulated, gridSize) +
                        XepGachBoardEvaluator.evaluateFutureMobility(simulated, allPieceCells, gridSize)

                    if (score > bestScore) {
                        bestScore = score
                        best = BestMove(
                            blockIndex = block.slotIndex,
                            row = row,
                            col = col,
                            score = score
                        )
                    }
                }
            }
        }
        return best
    }

    companion object {
        const val SOLVER_MAX_DEPTH = 3
        const val SOLVER_BUDGET_ONE_PIECE_MS = 120L
        const val SOLVER_BUDGET_TWO_PIECES_MS = 300L
        const val SOLVER_BUDGET_NORMAL_MS = 430L
        const val SOLVER_BUDGET_DENSE_MS = 560L
        const val SOLVER_BUDGET_CRITICAL_MS = 720L
        const val SOLVER_STAGNATION_NORMAL_MS = 70L
        const val SOLVER_STAGNATION_DENSE_MS = 100L
    }
}
