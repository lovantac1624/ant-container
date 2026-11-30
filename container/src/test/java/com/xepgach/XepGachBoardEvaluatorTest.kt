package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XepGachBoardEvaluatorTest {

    private fun emptyBoard(): Array<IntArray> = Array(9) { IntArray(9) }

    @Test
    fun canPlace_respectsBoundsAndOccupiedCells() {
        val board = emptyBoard()
        board[0][1] = 1
        val horizontalPair = listOf(0 to 0, 1 to 0)

        assertFalse(XepGachBoardEvaluator.canPlace(board, horizontalPair, row = 0, col = 0))
        assertFalse(XepGachBoardEvaluator.canPlace(board, horizontalPair, row = 0, col = 8))
        assertTrue(XepGachBoardEvaluator.canPlace(board, horizontalPair, row = 1, col = 0))
    }

    @Test
    fun clearLines_clearsRowColumnAndSubgridSimultaneously() {
        val board = emptyBoard()
        for (c in 0 until 9) board[0][c] = 1
        for (r in 0 until 9) board[r][0] = 1
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                board[r][c] = 1
            }
        }

        val cleared = XepGachBoardEvaluator.clearLines(board)
        assertEquals(3, cleared)
        assertEquals(0, XepGachBoardEvaluator.countOccupied(board))
    }

    @Test
    fun cloneBoard_doesNotMutateOriginal() {
        val board = emptyBoard()
        val copy = XepGachBoardEvaluator.cloneBoard(board)
        XepGachBoardEvaluator.placeCells(copy, listOf(0 to 0, 0 to 1), row = 2, col = 3)

        assertEquals(0, board[2][3])
        assertEquals(1, copy[2][3])
        assertEquals(1, copy[3][3])
    }

    @Test
    fun cleanliness_prefersEmptyBoardOverFragmentedBoard() {
        val clean = emptyBoard()
        val fragmented = emptyBoard()
        fragmented[4][4] = 1
        fragmented[4][6] = 1
        fragmented[3][5] = 1
        fragmented[5][5] = 1 // enclosed hole at (4, 5)

        val cleanScore = XepGachBoardEvaluator.evaluateBoardCleanliness(clean)
        val fragmentedScore = XepGachBoardEvaluator.evaluateBoardCleanliness(fragmented)
        assertTrue(cleanScore > fragmentedScore)
        assertEquals(1, XepGachBoardEvaluator.countHoles(fragmented))
    }

    @Test
    fun futureMobility_rewardsBoardThatCanStillFitPieces() {
        val sparse = emptyBoard()
        val full = Array(9) { IntArray(9) { 1 } }
        val pieces = listOf(listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1))

        assertTrue(
            XepGachBoardEvaluator.evaluateFutureMobility(sparse, pieces) >
                XepGachBoardEvaluator.evaluateFutureMobility(full, pieces)
        )
    }
}
