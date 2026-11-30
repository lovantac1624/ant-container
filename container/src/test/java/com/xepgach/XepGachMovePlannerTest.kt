package com.xepgach

import android.graphics.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class XepGachMovePlannerTest {

    @Test
    fun selectsAdaptiveSearchBudgetByPieceCountAndBoardDensity() {
        val planner = XepGachMovePlanner()
        assertEquals(XepGachMovePlanner.SOLVER_BUDGET_ONE_PIECE_MS, planner.selectSearchBudget(1, 10).timeBudgetMs)
        assertEquals(XepGachMovePlanner.SOLVER_BUDGET_TWO_PIECES_MS, planner.selectSearchBudget(2, 10).timeBudgetMs)
        assertEquals(XepGachMovePlanner.SOLVER_BUDGET_NORMAL_MS, planner.selectSearchBudget(3, 20).timeBudgetMs)
        assertEquals(XepGachMovePlanner.SOLVER_BUDGET_DENSE_MS, planner.selectSearchBudget(3, 45).timeBudgetMs)
        assertEquals(XepGachMovePlanner.SOLVER_BUDGET_CRITICAL_MS, planner.selectSearchBudget(3, 60).timeBudgetMs)
    }

    @Test
    fun plansLegalMoveAndPrefersLineClearInFallback() {
        val planner = XepGachMovePlanner()
        val board = Array(9) { IntArray(9) }
        for (col in 0 until 8) {
            board[0][col] = 1
        }
        val singleCell = BlockShape(
            cells = listOf(Point(0, 0)),
            slotIndex = 0,
            startX = 0f,
            startY = 0f,
            cellSize = 50f
        )

        val plan = planner.calculateBestMovePlan(board, listOf(singleCell))
        assertNotNull(plan)
        assertEquals(1, plan!!.plan.moves.size)
        assertEquals(0, plan.plan.moves.first().row)
        assertEquals(8, plan.plan.moves.first().col)

        val fallback = planner.findFallbackSingleMove(board, listOf(singleCell))
        assertNotNull(fallback)
        assertEquals(0, fallback!!.row)
        assertEquals(8, fallback.col)

        val blockedAll = planner.findFallbackSingleMove(board, listOf(singleCell)) { _, _ -> true }
        assertNull(blockedAll)
    }
}
