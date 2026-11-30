package com.xepgach

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/** Synthetic 90x90 RGBx frame: check frame sampling after moving it out of Session. */
class XepGachBoardFrameSamplerTest {
    @Test
    fun readsColorsAndOccupancyFromEachBoardCell() {
        val width = 90
        val height = 90
        val pixelStride = 4
        val rowStride = width * pixelStride
        val frame = ByteBuffer.allocate(rowStride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val light = y in 30 until 40 && x in 40 until 50
                val offset = y * rowStride + x * pixelStride
                frame.put(offset, (if (light) 0x38 else 0x10).toByte())
                frame.put(offset + 1, (if (light) 0xD4 else 0x14).toByte())
                frame.put(offset + 2, (if (light) 0x80 else 0x1A).toByte())
            }
        }

        val colors = XepGachBoardFrameSampler.captureBoardCellColors(
            frame, width, height, pixelStride, rowStride, 0f, 0f, 90f, 9
        )
        val occupied = XepGachBoardFrameSampler.captureBoardOccupancy(
            frame, width, height, pixelStride, rowStride, 0f, 0f, 90f, 9
        )
        assertEquals(81, colors.size)
        assertEquals(0x38D480, colors[3 * 9 + 4])
        assertEquals(0x10141A, colors[0])
        assertEquals(1, occupied[3][4])
        assertEquals(0, occupied[0][0])
    }
}
