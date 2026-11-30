package com.xepgach.engine

import android.graphics.Point
import com.xepgach.BestMove
import com.xepgach.BlockShape
import com.xepgach.XepGachBoardFrameSampler
import com.xepgach.XepGachVisualMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class BoardOverlayMaskPolicyTest {
    private val emptyGreen = 0x202821 // (32, 40, 33) measured empty board green
    private val yellowTile = 0xBB9339 // (187, 147, 57) measured yellow tile
    private val blueTile = 0x265479 // (38, 84, 121) measured blue tile
    private val orangeTile = 0xC57A35 // (197, 122, 53) measured orange tile
    private val badgeRed = 0xB82014 // (184, 32, 20) measured red notification badge
    private val iconGold = 0xE6C67A // (230, 198, 122) measured chest icon gold
    private val timerWhite = 0xE8ECEF // (232, 236, 239) measured white timer digit
    private val timerDark = 0x1B252E // (27, 37, 46) measured dark timer outline

    private fun makeBoardFrame(
        cellSize: Int = 40,
        rightMargin: Int = 20,
        occupied: Map<Pair<Int, Int>, Int>,
        drawIcon: Boolean,
        drawRedBadge: Boolean
    ): Triple<Int, Int, IntArray> {
        val boardSize = cellSize * 9
        val width = boardSize + rightMargin
        val height = boardSize
        val pixels = IntArray(width * height) { emptyGreen }

        for ((pos, color) in occupied) {
            val (row, col) = pos
            val x0 = col * cellSize + 2
            val x1 = (col + 1) * cellSize - 2
            val y0 = row * cellSize + 2
            val y1 = (row + 1) * cellSize - 2
            for (y in y0 until y1) {
                for (x in x0 until x1) {
                    pixels[y * width + x] = color
                }
            }
        }

        if (drawIcon) {
            // Reproduces measured geometry of the fixed right-edge event icon across (6,8) & (7,8):
            // icon chest spans x in [8.05*cell .. 9.05*cell], y in [6.36*cell .. 7.20*cell]
            // countdown text "56:51" spans y in [7.14*cell .. 7.42*cell]
            // red badge "1" disk centered at (8.78*cell, 6.78*cell), radius 0.34*cell
            val iconLeft = (8.08f * cellSize).toInt()
            val iconRight = (9.08f * cellSize).toInt().coerceAtMost(width - 1)
            val iconTop = (6.40f * cellSize).toInt()
            val iconBottom = (7.16f * cellSize).toInt()
            for (y in iconTop..iconBottom) {
                for (x in iconLeft..iconRight) {
                    // Upper-left of icon is rounded, leaving top-left corner of (6,8) uncovered
                    val relX = (x - 8f * cellSize) / cellSize
                    val relY = (y - 6f * cellSize) / cellSize
                    if (relY < 0.65f && relX < 0.35f) continue
                    pixels[y * width + x] = if ((x + y) % 5 == 0) 0x7A4E22 else iconGold
                }
            }
            val timerTop = (7.12f * cellSize).toInt()
            val timerBottom = (7.40f * cellSize).toInt()
            for (y in timerTop..timerBottom) {
                for (x in iconLeft until (9.00f * cellSize).toInt()) {
                    pixels[y * width + x] = if (((x / 3) + (y / 2)) % 2 == 0) timerWhite else timerDark
                }
            }
            if (drawRedBadge) {
                val bx = 8.78f * cellSize
                val by = 6.78f * cellSize
                val rad = 0.34f * cellSize
                for (y in (by - rad).toInt()..(by + rad).toInt()) {
                    if (y !in 0 until height) continue
                    for (x in (bx - rad).toInt()..(bx + rad).toInt()) {
                        if (x !in 0 until width) continue
                        val dx = x - bx
                        val dy = y - by
                        if (dx * dx + dy * dy <= rad * rad) {
                            pixels[y * width + x] = badgeRed
                        }
                    }
                }
            }
        }

        return Triple(width, height, pixels)
    }

    private fun toRgbaBuffer(width: Int, height: Int, pixels: IntArray): ByteBuffer {
        val buf = ByteBuffer.allocate(width * height * 4)
        for (rgb in pixels) {
            buf.put(((rgb shr 16) and 0xFF).toByte())
            buf.put(((rgb shr 8) and 0xFF).toByte())
            buf.put((rgb and 0xFF).toByte())
            buf.put(0xFF.toByte())
        }
        buf.rewind()
        return buf
    }

    private fun colorDistance(a: Int, b: Int): Int {
        val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return (dr + dg + db) / 3
    }

    @Test
    fun detectsRedBadgeIconAndClassifiesEmpty68AndBlue78Correctly() {
        val occupied = mapOf(
            (6 to 6) to yellowTile,
            (6 to 7) to yellowTile,
            (7 to 6) to yellowTile,
            (7 to 7) to yellowTile,
            (7 to 8) to blueTile,
            (8 to 6) to blueTile,
            (8 to 7) to blueTile,
            (8 to 8) to blueTile
        )
        val (w, h, pixels) = makeBoardFrame(occupied = occupied, drawIcon = true, drawRedBadge = true)
        val geometry = BoardSamplingPolicy.Geometry(left = 0f, top = 0f, size = 360f, gridSize = 9)
        val reader = BoardSamplingPolicy.PixelReader { x, y -> pixels[y * w + x] }

        val mask = BoardOverlayMaskPolicy.detectRightEdgeIconMask(w, h, geometry, reader)
        assertNotNull(mask)

        val scan = BoardSamplingPolicy.scan(w, h, geometry, reader)
        assertTrue(scan.overlayMaskDetected)
        assertEquals(0, scan.ambiguousCells)
        assertEquals(0, scan.cells[6][8])
        assertEquals(1, scan.cells[7][8])
        assertEquals(1, scan.cells[8][8])
        assertEquals(1, scan.cells[6][7])
    }

    @Test
    fun badgelessFallbackStillClassifiesEmpty68AndStabilizesBlue78Color() {
        val occupied = mapOf(
            (6 to 7) to yellowTile,
            (7 to 8) to blueTile,
            (8 to 8) to blueTile
        )
        val (w, h, pixels) = makeBoardFrame(occupied = occupied, drawIcon = true, drawRedBadge = false)
        val geometry = BoardSamplingPolicy.Geometry(left = 0f, top = 0f, size = 360f, gridSize = 9)
        val reader = BoardSamplingPolicy.PixelReader { x, y -> pixels[y * w + x] }

        assertNull(BoardOverlayMaskPolicy.detectRightEdgeIconMask(w, h, geometry, reader))

        val scan = BoardSamplingPolicy.scan(w, h, geometry, reader)
        assertEquals(0, scan.ambiguousCells)
        assertEquals(0, scan.cells[6][8])
        assertEquals(1, scan.cells[7][8])

        val eval78 = BoardOverlayMaskPolicy.evaluateCell(w, h, geometry, 7, 8, null, reader)
        assertTrue(eval78.occupied)
        assertTrue(
            "Expected clean blue tile color on (7,8), got dist=${colorDistance(eval78.representativeRgb, blueTile)}",
            colorDistance(eval78.representativeRgb, blueTile) <= 10
        )
    }

    @Test
    fun emptyCell78UnderTimerAndOccupiedCell68UnderIconBothClassifyCorrectly() {
        val occupied = mapOf((6 to 8) to yellowTile)
        for (withBadge in listOf(true, false)) {
            val (w, h, pixels) = makeBoardFrame(
                occupied = occupied,
                drawIcon = true,
                drawRedBadge = withBadge
            )
            val geometry = BoardSamplingPolicy.Geometry(left = 0f, top = 0f, size = 360f, gridSize = 9)
            val reader = BoardSamplingPolicy.PixelReader { x, y -> pixels[y * w + x] }

            val scan = BoardSamplingPolicy.scan(w, h, geometry, reader)
            assertEquals("withBadge=$withBadge ambiguous", 0, scan.ambiguousCells)
            assertEquals("withBadge=$withBadge (6,8) occupied", 1, scan.cells[6][8])
            assertEquals("withBadge=$withBadge (7,8) empty", 0, scan.cells[7][8])
        }
    }

    @Test
    fun cleanBoardWithOrangeBlocksOnRightEdgeDoesNotTriggerFalseOverlayMask() {
        val occupied = mapOf(
            (5 to 8) to orangeTile,
            (6 to 8) to orangeTile,
            (7 to 8) to orangeTile,
            (8 to 8) to orangeTile
        )
        val (w, h, pixels) = makeBoardFrame(occupied = occupied, drawIcon = false, drawRedBadge = false)
        val geometry = BoardSamplingPolicy.Geometry(left = 0f, top = 0f, size = 360f, gridSize = 9)
        val reader = BoardSamplingPolicy.PixelReader { x, y -> pixels[y * w + x] }

        assertNull(BoardOverlayMaskPolicy.detectRightEdgeIconMask(w, h, geometry, reader))
        val scan = BoardSamplingPolicy.scan(w, h, geometry, reader)
        assertFalse(scan.overlayMaskDetected)
        assertEquals(0, scan.overlayFilteredCells)
        assertEquals(0, scan.ambiguousCells)
        assertEquals(1, scan.cells[6][8])
        assertEquals(1, scan.cells[7][8])
    }

    @Test
    fun suddenIconPopupMidDragDoesNotBreakVisualPreviewMatching() {
        val baseOccupied = mapOf(
            (7 to 8) to blueTile,
            (8 to 8) to blueTile
        )
        val (w, h, basePixels) = makeBoardFrame(
            occupied = baseOccupied,
            drawIcon = false,
            drawRedBadge = false
        )
        val baseBuf = toRgbaBuffer(w, h, basePixels)
        val baselineFrame = XepGachBoardFrameSampler.captureVisualBoardFrame(
            baseBuf, w, h, 4, w * 4, 0f, 0f, 360f, 9
        )

        // During drag, piece lands at (2,3)-(2,4) AND the event icon suddenly pops up over (6,8) & (7,8).
        val midDragOccupied = baseOccupied + mapOf(
            (2 to 3) to yellowTile,
            (2 to 4) to yellowTile
        )
        val (_, _, midDragPixels) = makeBoardFrame(
            occupied = midDragOccupied,
            drawIcon = true,
            drawRedBadge = true
        )
        val midDragBuf = toRgbaBuffer(w, h, midDragPixels)
        val midDragFrame = XepGachBoardFrameSampler.captureVisualBoardFrame(
            midDragBuf, w, h, 4, w * 4, 0f, 0f, 360f, 9
        )

        assertEquals(0, midDragFrame.occupied[6][8])
        assertEquals(1, midDragFrame.occupied[7][8])
        assertTrue(colorDistance(baselineFrame.colors[6 * 9 + 8], midDragFrame.colors[6 * 9 + 8]) <= 10)
        assertTrue(colorDistance(baselineFrame.colors[7 * 9 + 8], midDragFrame.colors[7 * 9 + 8]) <= 10)

        val block = BlockShape(
            cells = listOf(
                Point().apply { x = 0; y = 0 },
                Point().apply { x = 1; y = 0 }
            ),
            slotIndex = 0,
            startX = 100f,
            startY = 500f,
            cellSize = 20f
        )
        val expectedMove = BestMove(blockIndex = 0, row = 2, col = 3, score = 100)
        val preview = XepGachVisualMatcher.detectVisualPreview(
            frame = midDragFrame,
            baseline = baselineFrame.occupied,
            baselineColors = baselineFrame.colors,
            block = block,
            expectedMove = expectedMove,
            gridSize = 9,
            visualAlignDiffThreshold = 18,
            colorDistanceFn = ::colorDistance
        )
        assertNotNull(preview)
        assertEquals(2, preview?.row)
        assertEquals(3, preview?.col)
    }
}
