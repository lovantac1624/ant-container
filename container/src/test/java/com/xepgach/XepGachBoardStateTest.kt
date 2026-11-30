package com.xepgach

import org.junit.Assert.*
import org.junit.Test

class XepGachBoardStateTest {
    private fun empty() = Array(9) { IntArray(9) }

    @Test fun simulatedPlacementDoesNotChangeOriginal() {
        val original = empty()
        val result = XepGachBoardState.simulateMove(original, listOf(0 to 0, 1 to 0), 4, 4)!!
        assertEquals(0, original[4][4])
        assertEquals(1, result[4][4])
        assertEquals(1, result[4][5])
    }

    @Test fun invalidMoveReturnsNullWithoutChangingBoard() {
        val original = empty()
        original[0][0] = 1
        assertNull(XepGachBoardState.simulateMove(original, listOf(0 to 0), 0, 0))
        assertNull(XepGachBoardState.simulateMove(original, listOf(0 to 0), 9, 0))
        assertEquals(1, original[0][0])
    }

    @Test fun simulatedMoveClearsCompletedRow() {
        val board = empty()
        for (col in 0..7) board[2][col] = 1
        val result = XepGachBoardState.simulateMove(board, listOf(0 to 0), 2, 8)!!
        assertEquals(0, result[2].sum())
        assertEquals(8, board[2].sum())
    }

    @Test fun boardHashKeepsLegacyFormat() {
        val board = empty()
        board[0][1] = 1
        assertTrue(XepGachBoardState.hash(board).startsWith("010000000|000000000"))
    }

    @Test fun mismatchSummaryTruncatesOnlyAfterConfiguredNumber() {
        val expected = empty()
        val actual = empty()
        assertEquals("none", XepGachBoardState.mismatchSummary(expected, actual))
        for (col in 0 until 9) actual[0][col] = 1
        val summary = XepGachBoardState.mismatchSummary(expected, actual, maxExamples = 2)
        assertEquals("(0,0):0->1,(0,1):0->1,... total=9", summary)
    }
}
