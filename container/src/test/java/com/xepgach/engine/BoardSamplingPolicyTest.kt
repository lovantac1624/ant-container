package com.xepgach.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class BoardSamplingPolicyTest {

    @Test
    fun scan_returnsEmptyGridOnInvalidDimensions() {
        val result = BoardSamplingPolicy.scan(
            imageWidth = 0,
            imageHeight = 100,
            geometry = BoardSamplingPolicy.Geometry(0f, 0f, 90f)
        ) { _, _ -> 0 }

        assertEquals(81, result.ambiguousCells)
        assertEquals(9, result.cells.size)
    }

    @Test
    fun scan_detectsBrightFilledCellsOnDarkBoard() {
        val geometry = BoardSamplingPolicy.Geometry(left = 0f, top = 0f, size = 900f, gridSize = 9)
        val result = BoardSamplingPolicy.scan(
            imageWidth = 900,
            imageHeight = 900,
            geometry = geometry
        ) { x, y ->
            val col = x / 100
            val row = y / 100
            if (row == 1 && col == 2) 0x38D480 else 0x10141A
        }

        assertEquals(1, result.cells[1][2])
        assertEquals(0, result.cells[0][0])
        assertEquals(0, result.ambiguousCells)
    }
}
