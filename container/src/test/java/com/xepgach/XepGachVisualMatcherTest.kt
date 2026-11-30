package com.xepgach

import android.graphics.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XepGachVisualMatcherTest {

    private fun emptyBoard(): Array<IntArray> = Array(9) { IntArray(9) }

    // Android's unit-test stub ignores Point(x, y) constructor args; assign public fields explicitly.
    private fun pt(px: Int, py: Int): Point = Point().apply {
        x = px
        y = py
    }

    @Test
    fun detectVisualPreview_findsExactPreviewPlacementWhenCellsLightUp() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x10141A }

        val frameOccupied = emptyBoard()
        val frameColors = IntArray(81) { 0x10141A }
        // Light up a 2x1 horizontal piece at (row=3, col=4) and (row=3, col=5)
        frameOccupied[3][4] = 1
        frameOccupied[3][5] = 1
        frameColors[3 * 9 + 4] = 0x38D480
        frameColors[3 * 9 + 5] = 0x38D480

        val frame = VisualBoardFrame(
            occupied = frameOccupied,
            colors = frameColors
        )
        val block = BlockShape(
            cells = listOf(Point(0, 0), Point(1, 0)),
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val expectedMove = BestMove(blockIndex = 0, row = 3, col = 4, score = 100)

        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = frame,
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = expectedMove,
            gridSize = 9,
            visualAlignDiffThreshold = 25
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            dr + dg + db
        }

        assertNotNull(placement)
        assertEquals(3, placement?.row)
        assertEquals(4, placement?.col)
    }

    @Test
    fun detectVisualPreview_rejectsMissingBaselineColors() {
        val frame = VisualBoardFrame(
            occupied = emptyBoard(),
            colors = IntArray(81)
        )
        val block = BlockShape(listOf(Point(0, 0)), 0, 0f, 0f, 40f)
        val result = XepGachVisualMatcher.detectVisualPreview(
            frame = frame,
            baseline = emptyBoard(),
            baselineColors = IntArray(10),
            block = block,
            expectedMove = BestMove(0, 0, 0, 0),
            gridSize = 9,
            visualAlignDiffThreshold = 25
        ) { _, _ -> 0 }
        assertNull(result)
    }

    @Test
    fun visualSearchOffsets_prioritizesInwardDirectionsNearBottomRightEdge() {
        val block = BlockShape(
            cells = listOf(Point(0, 0), Point(0, 1), Point(0, 2)),
            slotIndex = 1,
            startX = 200f,
            startY = 1200f,
            cellSize = 50f
        )
        val offsets = XepGachVisualMatcher.visualSearchOffsets(
            baseRow = 8,
            baseCol = 8,
            block = block,
            gridSize = 9
        )
        assertEquals(-1 to 0, offsets.first())
        assertTrue(offsets.contains(0 to -1))
    }

    @Test
    fun detectVisualPreview_detectsLargePieceOffTargetForClosedLoopServo() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x10141A }
        val frameOccupied = emptyBoard()
        val frameColors = IntArray(81) { 0x10141A }

        // 3x3 large piece (9 cells) is actually previewed at (row=1, col=1),
        // completely disjoint from solver expectedMove at (row=5, col=5).
        val cells = mutableListOf<Point>()
        for (dy in 0..2) {
            for (dx in 0..2) {
                cells.add(pt(dx, dy))
                frameOccupied[1 + dy][1 + dx] = 1
                frameColors[(1 + dy) * 9 + (1 + dx)] = 0x3AD080
            }
        }
        val block = BlockShape(
            cells = cells,
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val expectedMove = BestMove(blockIndex = 0, row = 5, col = 5, score = 100)

        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = VisualBoardFrame(occupied = frameOccupied, colors = frameColors),
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = expectedMove,
            gridSize = 9,
            visualAlignDiffThreshold = 18
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            (dr + dg + db) / 3
        }

        assertNotNull("Large piece off-target should be detected so servo can step directly", placement)
        assertEquals(1, placement?.row)
        assertEquals(1, placement?.col)
    }

    @Test
    fun detectVisualPreview_adaptsThresholdForQuietDownscaledFrame() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x202020 }
        val frameOccupied = emptyBoard()
        val frameColors = IntArray(81) { 0x202020 }

        // Soft contrast preview (delta = 14 per channel, below fixed 18) on quiet background
        frameOccupied[3][3] = 1
        frameOccupied[3][4] = 1
        frameColors[3 * 9 + 3] = 0x2E2E2E
        frameColors[3 * 9 + 4] = 0x2E2E2E

        val block = BlockShape(
            cells = listOf(pt(0, 0), pt(1, 0)),
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = VisualBoardFrame(occupied = frameOccupied, colors = frameColors),
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = BestMove(0, 3, 3, 100),
            gridSize = 9,
            visualAlignDiffThreshold = 18
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            (dr + dg + db) / 3
        }

        assertNotNull("Quiet downscaled soft-contrast preview should be detected", placement)
        assertEquals(3, placement?.row)
        assertEquals(3, placement?.col)
    }

    @Test
    fun detectVisualPreview_guardsAgainstDownwardOneRowOverlapSlip() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x10141A }
        val frameOccupied = emptyBoard()
        val frameColors = IntArray(81) { 0x10141A }

        // 2x2 piece expected at (0,0), but floating graphic covers rows 0..1 while actual
        // snap shadow is 1 row lower covering rows 1..2 -> rows 0, 1, 2 cols 0..1 all light up.
        for (r in 0..2) {
            for (c in 0..1) {
                frameOccupied[r][c] = 1
                frameColors[r * 9 + c] = 0x3AD080
            }
        }
        val block = BlockShape(
            cells = listOf(pt(0, 0), pt(1, 0), pt(0, 1), pt(1, 1)),
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = VisualBoardFrame(occupied = frameOccupied, colors = frameColors),
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = BestMove(0, 0, 0, 100),
            gridSize = 9,
            visualAlignDiffThreshold = 18
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            (dr + dg + db) / 3
        }

        assertNotNull(placement)
        // Must report row=1 so the servo nudges UP instead of releasing 1 row too low!
        assertEquals(1, placement?.row)
        assertEquals(0, placement?.col)
    }

    @Test
    fun detectVisualPreview_guardsAgainstBrightOpaqueGraphicOverDimTranslucentLowerShadow() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x10141A }
        val frameOccupied = emptyBoard()
        val frameColors = IntArray(81) { 0x10141A }

        // Observed 20m-log case: 2x2 at (0,4) where bright opaque floating wood (diff ~ 115)
        // covers rows 0..1 while translucent snap shadow (diff ~ 45) is already snapped at (1,4),
        // making score(0,4) - score(1,4) >> 45 even though row 2 cols 4..5 are clearly occupied.
        for (c in 4..5) {
            frameOccupied[0][c] = 1
            frameColors[0 * 9 + c] = 0x859098 // bright floating graphic
            frameOccupied[1][c] = 1
            frameColors[1 * 9 + c] = 0x708088 // overlap
            frameOccupied[2][c] = 1
            frameColors[2 * 9 + c] = 0x3D4147 // translucent snap shadow (diff ~ 45)
        }
        val block = BlockShape(
            cells = listOf(pt(0, 0), pt(1, 0), pt(0, 1), pt(1, 1)),
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = VisualBoardFrame(occupied = frameOccupied, colors = frameColors),
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = BestMove(0, 0, 4, 100),
            gridSize = 9,
            visualAlignDiffThreshold = 18
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            (dr + dg + db) / 3
        }

        assertNotNull(placement)
        assertEquals(1, placement?.row)
        assertEquals(4, placement?.col)
    }

    @Test
    fun detectVisualPreview_guardsAgainstTwoRowDownwardSlipWhenMiddleRowBlocked() {
        val baseline = emptyBoard()
        val baselineColors = IntArray(81) { 0x10141A }
        // Row 1 col 5 is occupied so 1x2 horizontal bar cannot snap at row 1, only row 0 or row 2
        baseline[1][5] = 1
        baselineColors[1 * 9 + 5] = 0x606060

        val frameOccupied = Array(9) { r -> baseline[r].clone() }
        val frameColors = baselineColors.clone()
        // Floating graphic hovers at (0,4..5), translucent snap shadow already dropped to (2,4..5)
        for (c in 4..5) {
            frameOccupied[0][c] = 1
            frameColors[0 * 9 + c] = 0x859098
            frameOccupied[2][c] = 1
            frameColors[2 * 9 + c] = 0x3D4147
        }
        val block = BlockShape(
            cells = listOf(pt(0, 0), pt(1, 0)),
            slotIndex = 0,
            startX = 100f,
            startY = 1200f,
            cellSize = 50f
        )
        val placement = XepGachVisualMatcher.detectVisualPreview(
            frame = VisualBoardFrame(occupied = frameOccupied, colors = frameColors),
            baseline = baseline,
            baselineColors = baselineColors,
            block = block,
            expectedMove = BestMove(0, 0, 4, 100),
            gridSize = 9,
            visualAlignDiffThreshold = 18
        ) { c1, c2 ->
            val dr = kotlin.math.abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = kotlin.math.abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = kotlin.math.abs((c1 and 0xFF) - (c2 and 0xFF))
            (dr + dg + db) / 3
        }

        assertNotNull(placement)
        assertEquals(2, placement?.row)
        assertEquals(4, placement?.col)
    }
}
