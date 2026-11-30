package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class XepGachBoardScannerTest {

    private fun createBuffer(width: Int, height: Int, pixelFn: (Int, Int) -> Int): ByteBuffer {
        val ps = 4
        val rs = width * ps
        val bytes = ByteArray(height * rs)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val rgb = pixelFn(x, y)
                val offset = y * rs + x * ps
                bytes[offset] = ((rgb shr 16) and 0xFF).toByte()
                bytes[offset + 1] = ((rgb shr 8) and 0xFF).toByte()
                bytes[offset + 2] = (rgb and 0xFF).toByte()
                bytes[offset + 3] = 0xFF.toByte()
            }
        }
        return ByteBuffer.wrap(bytes)
    }

    @Test
    fun readRgb_and_isBoardOccupiedPixel_handleBoundsAndColors() {
        val buf = createBuffer(10, 10) { x, y ->
            if (x == 3 && y == 4) 0x38D480 else 0x10141A
        }
        assertEquals(0x38D480, XepGachBoardScanner.readRgb(buf, 3, 4, 4, 40))
        assertTrue(XepGachBoardScanner.isBoardOccupiedPixel(buf, 3, 4, 10, 10, 4, 40))
        assertFalse(XepGachBoardScanner.isBoardOccupiedPixel(buf, 0, 0, 10, 10, 4, 40))
        assertFalse(XepGachBoardScanner.isBoardOccupiedPixel(buf, -1, 0, 10, 10, 4, 40))
    }

    @Test
    fun scanBoard_mapsBrightCellsInto9x9Grid() {
        val width = 90
        val height = 90
        val buf = createBuffer(width, height) { x, y ->
            val col = x / 10
            val row = y / 10
            if (row == 2 && col == 5) 0x38D480 else 0x10141A
        }

        val outcome = XepGachBoardScanner.scanBoard(
            buffer = buf,
            width = width,
            height = height,
            ps = 4,
            rs = width * 4,
            boardLeft = 0f,
            boardTop = 0f,
            boardSize = 90f,
            gridSize = 9
        )

        assertEquals(1, outcome.cells[2][5])
        assertEquals(0, outcome.cells[0][0])
    }
}
