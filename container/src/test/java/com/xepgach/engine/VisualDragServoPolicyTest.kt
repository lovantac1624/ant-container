package com.xepgach.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualDragServoPolicyTest {

    @Test
    fun smoothStep_endpointsAndMonotonicity() {
        assertEquals(0f, VisualDragServoPolicy.smoothStep(-0.5f), 1e-5f)
        assertEquals(0f, VisualDragServoPolicy.smoothStep(0f), 1e-5f)
        assertEquals(0.5f, VisualDragServoPolicy.smoothStep(0.5f), 1e-5f)
        assertEquals(1f, VisualDragServoPolicy.smoothStep(1f), 1e-5f)
        assertEquals(1f, VisualDragServoPolicy.smoothStep(1.5f), 1e-5f)
        assertEquals(0f, VisualDragServoPolicy.smoothStep(Float.NaN), 1e-5f)

        var prev = -1f
        for (i in 0..20) {
            val t = i / 20f
            val v = VisualDragServoPolicy.smoothStep(t)
            assertTrue("smoothStep must be monotonic at t=$t", v >= prev)
            prev = v
        }
        // Zero-velocity start & end: first 10% moves less than linear 0.10, last 10% also moves less
        assertTrue(VisualDragServoPolicy.smoothStep(0.1f) < 0.05f)
        assertTrue(VisualDragServoPolicy.smoothStep(0.9f) > 0.95f)
    }

    @Test
    fun isInsideExtendedReleaseArea_allowsRowsBelowBottomForLiftOffset() {
        assertTrue(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = 10, col = 4, gridSize = 9))
        assertTrue(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = 11, col = 4, gridSize = 9))
        assertFalse(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = 12, col = 4, gridSize = 9))
        assertFalse(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = -2, col = 4, gridSize = 9))
        assertTrue(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = 4, col = 9, gridSize = 9))
        assertFalse(VisualDragServoPolicy.isInsideExtendedReleaseArea(row = 4, col = 10, gridSize = 9))
    }

    @Test
    fun computeNextTargetPx_bisectsOnSignFlipAndPreservesSubCellCoordinates() {
        val boardLeft = 45f
        val boardTop = 270f
        val boardSize = 630f // cell = 70px
        val cell = 70f
        var x = boardLeft + 4.5f * cell // 360f
        var y = boardTop + 4.5f * cell  // 585f
        var state = VisualDragServoPolicy.ServoState()

        // Step 1: preview is 1 row above target -> +1.0 cell down
        val step1 = VisualDragServoPolicy.computeNextTargetPx(
            currentX = x, currentY = y,
            rowDelta = 1, colDelta = 0,
            state = state,
            boardLeft = boardLeft, boardTop = boardTop, boardSize = boardSize,
            gridSize = 9, frameWidth = 720, frameHeight = 1600
        )
        assertFalse(step1.bisectedRow)
        assertEquals(1.0f, step1.rowStepCells, 1e-4f)
        assertEquals(y + cell, step1.target.y, 1e-3f)
        x = step1.target.x
        y = step1.target.y
        state = step1.nextState

        // Step 2: overshot by 1 row (delta flips to -1) -> bisect to -0.5 cell
        val step2 = VisualDragServoPolicy.computeNextTargetPx(
            currentX = x, currentY = y,
            rowDelta = -1, colDelta = 0,
            state = state,
            boardLeft = boardLeft, boardTop = boardTop, boardSize = boardSize,
            gridSize = 9, frameWidth = 720, frameHeight = 1600
        )
        assertTrue(step2.bisectedRow)
        assertEquals(-0.5f, step2.rowStepCells, 1e-4f)
        assertEquals(y - 0.5f * cell, step2.target.y, 1e-3f)
        x = step2.target.x
        y = step2.target.y
        state = step2.nextState

        // Step 3: flips again to +1 -> bisect to +0.25 cell
        val step3 = VisualDragServoPolicy.computeNextTargetPx(
            currentX = x, currentY = y,
            rowDelta = 1, colDelta = 0,
            state = state,
            boardLeft = boardLeft, boardTop = boardTop, boardSize = boardSize,
            gridSize = 9, frameWidth = 720, frameHeight = 1600
        )
        assertTrue(step3.bisectedRow)
        assertEquals(0.25f, step3.rowStepCells, 1e-4f)
        assertEquals(y + 0.25f * cell, step3.target.y, 1e-3f)
    }

    @Test
    fun clampContinuousTargetPx_reachesRow11InsideTallFrameAndClampsOnShortFrame() {
        val boardLeft = 45f
        val boardTop = 270f
        val boardSize = 630f // cell = 70px -> row 11 center = 270 + 11.5 * 70 = 1075px
        val tall = VisualDragServoPolicy.clampContinuousTargetPx(
            rawX = 360f, rawY = 1075f,
            boardLeft = boardLeft, boardTop = boardTop, boardSize = boardSize,
            gridSize = 9, frameWidth = 720, frameHeight = 1600
        )
        assertEquals(1075f, tall.y, 1e-3f)
        assertEquals(11, tall.releaseRow)
        assertFalse(tall.clampedToFrame)

        val shortFrame = VisualDragServoPolicy.clampContinuousTargetPx(
            rawX = 360f, rawY = 1075f,
            boardLeft = boardLeft, boardTop = boardTop, boardSize = boardSize,
            gridSize = 9, frameWidth = 720, frameHeight = 1000
        )
        assertEquals(998f, shortFrame.y, 1e-3f)
        assertTrue(shortFrame.clampedToFrame)
    }

    @Test
    fun computeAdaptiveDiffThreshold_relaxesOnQuietSoftFrameAndRaisesOnNoise() {
        // Normal crisp frame: unchanged
        val normal = VisualDragServoPolicy.computeAdaptiveDiffThreshold(
            baseThreshold = 18,
            emptyUnchangedDiffs = IntArray(40) { 1 },
            addedOccupiedDiffs = intArrayOf(38, 42, 40)
        )
        assertEquals(18, normal)

        // Quiet downscaled VirtualDisplay frame with soft preview contrast (~14)
        val soft = VisualDragServoPolicy.computeAdaptiveDiffThreshold(
            baseThreshold = 18,
            emptyUnchangedDiffs = IntArray(40) { 1 },
            addedOccupiedDiffs = intArrayOf(13, 14, 15)
        )
        assertEquals(12, soft)

        // Noisy / flashing frame: raised above base
        val noisy = VisualDragServoPolicy.computeAdaptiveDiffThreshold(
            baseThreshold = 18,
            emptyUnchangedDiffs = IntArray(40) { 11 },
            addedOccupiedDiffs = intArrayOf(22, 24)
        )
        assertEquals(21, noisy)
    }

    @Test
    fun findSubCellEscapeTargetPx_shiftsUpAwayFromBlockedBottomAndNeverRepeatsRejectedPoint() {
        val board = Array(9) { IntArray(9) }
        // Bottom row 8 occupied under a 2x3 T-piece at (5,4)
        for (c in 4..8) board[8][c] = 1
        val pieceCells = listOf(1 to 0, 0 to 1, 1 to 1, 1 to 2)
        val blocked = VisualDragServoPolicy.computeBlockedSides(
            board = board,
            pieceCells = pieceCells,
            targetRow = 5,
            targetCol = 4,
            gridSize = 9
        )
        assertTrue("Bottom side should detect occupied row 8", blocked.bottomBlocked > blocked.topBlocked)

        val boardLeft = 26.7f
        val boardTop = 286.7f
        val boardSize = 666.7f // cell ~ 74.08px
        val cell = boardSize / 9f
        val rejected = mutableListOf(VisualDragServoPolicy.RejectedReleasePoint(360.0f, 916.3f))

        val firstEscape = VisualDragServoPolicy.findSubCellEscapeTargetPx(
            anchorX = 360.0f,
            anchorY = 916.3f,
            rejectedPoints = rejected,
            blockedSides = blocked,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            gridSize = 9,
            frameWidth = 720,
            frameHeight = 1600
        )
        assertTrue("First escape should exist", firstEscape != null)
        // Must shift UP (smaller Y) by ~0.42 cell away from blocked bottom
        assertTrue("First escape must shift UP", firstEscape!!.y < 916.3f - 0.35f * cell)
        assertFalse(VisualDragServoPolicy.isNearRejectedPoint(firstEscape.x, firstEscape.y, rejected, cell))

        // If first escape is also rejected, second escape must pick a different coordinate
        rejected.add(VisualDragServoPolicy.RejectedReleasePoint(firstEscape.x, firstEscape.y))
        val secondEscape = VisualDragServoPolicy.findSubCellEscapeTargetPx(
            anchorX = 360.0f,
            anchorY = 916.3f,
            rejectedPoints = rejected,
            blockedSides = blocked,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            gridSize = 9,
            frameWidth = 720,
            frameHeight = 1600
        )
        assertTrue("Second escape should exist", secondEscape != null)
        assertFalse(VisualDragServoPolicy.isNearRejectedPoint(secondEscape!!.x, secondEscape.y, rejected, cell))

        // Primed servo state after upward escape must bisect if preview shifts 1 row up (delta = +1)
        val primed = VisualDragServoPolicy.servoStateAfterEscape(
            dxPx = firstEscape.x - 360.0f,
            dyPx = firstEscape.y - 916.3f
        )
        val backStep = VisualDragServoPolicy.computeNextTargetPx(
            currentX = firstEscape.x,
            currentY = firstEscape.y,
            rowDelta = 1,
            colDelta = 0,
            state = primed,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            gridSize = 9,
            frameWidth = 720,
            frameHeight = 1600
        )
        assertTrue("Reversing after upward escape should bisect to 0.25 cell", backStep.bisectedRow)
        assertEquals(0.25f, backStep.rowStepCells, 1e-4f)
    }

    @Test
    fun adaptiveDragDurationMs_virtualDisplayFasterThanAccessibilityAndSlowerOnRetry() {
        val vdFirst = VisualDragServoPolicy.adaptiveDragDurationMs(
            distanceCells = 6f,
            cellCount = 4,
            maxSpan = 3,
            retry = false,
            embeddedVirtualDisplay = true
        )
        val vdRetry = VisualDragServoPolicy.adaptiveDragDurationMs(
            distanceCells = 6f,
            cellCount = 4,
            maxSpan = 3,
            retry = true,
            embeddedVirtualDisplay = true
        )
        val a11yFirst = VisualDragServoPolicy.adaptiveDragDurationMs(
            distanceCells = 6f,
            cellCount = 4,
            maxSpan = 3,
            retry = false,
            embeddedVirtualDisplay = false
        )
        assertTrue("VD drag should stay in [320, 760]ms", vdFirst in 320L..760L)
        assertTrue("VD retry should be slower than VD first attempt", vdRetry > vdFirst)
        assertTrue("VD drag should be substantially faster than Accessibility drag", vdFirst < a11yFirst - 350L)
    }

    @Test
    fun canSkipRedundantScanValidationAfterExactDrop_onlyAllowsCleanMidBatchTransitions() {
        assertTrue(
            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                previousStableBlockCount = 3,
                currentBlockCount = 2,
                hasScanAmbiguity = false
            )
        )
        assertTrue(
            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                previousStableBlockCount = 2,
                currentBlockCount = 1,
                hasScanAmbiguity = false
            )
        )
        // Must NOT skip when tray becomes empty, when a new 3-piece batch spawns, or when scan is ambiguous
        assertFalse(
            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                previousStableBlockCount = 1,
                currentBlockCount = 0,
                hasScanAmbiguity = false
            )
        )
        assertFalse(
            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                previousStableBlockCount = 1,
                currentBlockCount = 3,
                hasScanAmbiguity = false
            )
        )
        assertFalse(
            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                previousStableBlockCount = 3,
                currentBlockCount = 2,
                hasScanAmbiguity = true
            )
        )
    }

    @Test
    fun isClearAnimationInProgress_distinguishesClearingFlashFromGenuineMisplacement() {
        val before = Array(9) { IntArray(9) }
        // Fill 3x3 bottom-right box except (8,8)
        for (r in 6..8) {
            for (c in 6..8) {
                if (!(r == 8 && c == 8)) before[r][c] = 1
            }
        }
        // Placing 1x1 at (8,8) completes the 3x3 box
        val preClear = VisualDragServoPolicy.preClearBoardAfterMove(
            boardBefore = before,
            pieceCells = listOf(0 to 0),
            targetRow = 8,
            targetCol = 8,
            gridSize = 9
        )
        val expected = Array(9) { IntArray(9) } // all 9 cells cleared to 0

        // Full 9-cell flash still lit: must detect clear animation in progress
        assertTrue(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = preClear!!,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Partial fade-out (4 of 9 cells still lit): still clear animation in progress
        val partialFade = Array(9) { IntArray(9) }
        partialFade[6][6] = 1
        partialFade[6][7] = 1
        partialFade[7][6] = 1
        partialFade[8][8] = 1
        assertTrue(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = partialFade,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Once all 9 cells cleared to expected: animation finished -> false
        assertFalse(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = expected,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Genuine misplacement (unexpected cell at (5,8) lit outside center banner): must NOT be clear animation
        val misplaced = Array(9) { r -> before[r].clone() }
        misplaced[5][8] = 1
        assertFalse(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = misplaced,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Transient floating "+100" score banner in center (rows 4..5, cols 4..6) after bottom-right clear
        val centerScoreBanner = Array(9) { IntArray(9) }
        centerScoreBanner[4][5] = 1
        centerScoreBanner[5][4] = 1
        centerScoreBanner[5][5] = 1
        centerScoreBanner[5][6] = 1
        assertTrue(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = centerScoreBanner,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Observed 20m-log case: floating combo/score cluster reaching row 7 (rows 6..7, cols 3..5)
        val row7ComboPopup = Array(9) { IntArray(9) }
        row7ComboPopup[6][4] = 1
        row7ComboPopup[6][5] = 1
        row7ComboPopup[7][3] = 1
        row7ComboPopup[7][4] = 1
        row7ComboPopup[7][5] = 1
        assertTrue(
            VisualDragServoPolicy.isClearAnimationInProgress(
                currentBoard = row7ComboPopup,
                preClearBoard = preClear,
                expectedBoard = expected,
                gridSize = 9
            )
        )
    }

    @Test
    fun isTransientOverlayOnExactBoard_protectsNonClearingMoveFromLingeringPopupButNotRealMisplace() {
        val expected = Array(9) { IntArray(9) }
        expected[2][2] = 1
        expected[2][3] = 1

        // Exact match -> false (no overlay)
        assertFalse(
            VisualDragServoPolicy.isTransientOverlayOnExactBoard(
                currentBoard = Array(9) { r -> expected[r].clone() },
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // All expected cells present + lingering row-5 floating popup (0->1 only) -> true
        val withOverlay = Array(9) { r -> expected[r].clone() }
        for (c in 1..4) withOverlay[5][c] = 1
        assertTrue(
            VisualDragServoPolicy.isTransientOverlayOnExactBoard(
                currentBoard = withOverlay,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Missing expected cell (1->0) + extra cell (0->1) = real misplaced piece -> false
        val misplaced = Array(9) { IntArray(9) }
        misplaced[3][2] = 1
        misplaced[3][3] = 1
        assertFalse(
            VisualDragServoPolicy.isTransientOverlayOnExactBoard(
                currentBoard = misplaced,
                expectedBoard = expected,
                gridSize = 9
            )
        )

        // Post-drop budget extends to >= 15 when clear/overlay animation is active
        assertTrue(VisualDragServoPolicy.postDropMaxFrames(9, clearOrOverlayInProgress = true) >= 15)
        assertEquals(9, VisualDragServoPolicy.postDropMaxFrames(9, clearOrOverlayInProgress = false))
    }

    @Test
    fun safeReturnToTrayPointPx_pullsFarBelowBoardBottomSoLiftedPieceCannotDropOnBoard() {
        val (rx, ry) = VisualDragServoPolicy.safeReturnToTrayPointPx(
            sourceX = 113.1f,
            sourceY = 1015.1f,
            boardTop = 286.7f,
            boardSize = 666.7f, // boardBottom = 953.4, cell = 74.08
            gridSize = 9,
            frameWidth = 720,
            frameHeight = 1600
        )
        assertEquals(113.1f, rx, 0.1f)
        // Must stay at least 4.5 cells below boardBottom (near bottom edge ~1560px)
        assertTrue("Return Y ($ry) must be far below boardBottom (953.4)", ry >= 1500f && ry <= 1592f)
    }

    @Test
    fun findSubCellEscapeTargetPx_jumpsDirectlyInsideBoardWhenRejectedBelowBoardBottom() {
        val boardLeft = 26.7f
        val boardTop = 286.7f
        val boardSize = 666.7f // boardBottom = 953.4f, cell = 74.08f
        val boardBottom = boardTop + boardSize
        val rejected = listOf(VisualDragServoPolicy.RejectedReleasePoint(63.7f, 990.4f))
        val blocked = VisualDragServoPolicy.BlockedSides(topBlocked = 0, bottomBlocked = 4, leftBlocked = 1, rightBlocked = 0)

        val firstEscape = VisualDragServoPolicy.findSubCellEscapeTargetPx(
            anchorX = 63.7f,
            anchorY = 990.4f,
            rejectedPoints = rejected,
            blockedSides = blocked,
            boardLeft = boardLeft,
            boardTop = boardTop,
            boardSize = boardSize,
            gridSize = 9,
            frameWidth = 720,
            frameHeight = 1600
        )
        assertTrue("First escape from below boardBottom should exist", firstEscape != null)
        assertTrue(
            "First escape must land clearly inside boardBottom (${boardBottom}f), got ${firstEscape!!.y}",
            firstEscape.y < boardBottom - 10f
        )
    }

    @Test
    fun previewMemoryRepository_subCellOffsetSavesEmaAndClearsOnMisplaced() {
        val ints = mutableMapOf<String, Int>()
        val longs = mutableMapOf<String, Long>()
        val store = object : com.xepgach.learning.PreviewMemoryStore {
            override fun contains(key: String): Boolean = key in ints || key in longs
            override fun getInt(key: String, defaultValue: Int): Int = ints[key] ?: defaultValue
            override fun getLong(key: String, defaultValue: Long): Long = longs[key] ?: defaultValue
            override fun edit(block: com.xepgach.learning.PreviewMemoryStore.Editor.() -> Unit) {
                val editor = object : com.xepgach.learning.PreviewMemoryStore.Editor {
                    override fun putInt(key: String, value: Int) = apply { ints[key] = value }
                    override fun putLong(key: String, value: Long) = apply { longs[key] = value }
                    override fun remove(key: String) = apply { ints.remove(key); longs.remove(key) }
                }
                editor.block()
            }
        }
        val repo = com.xepgach.learning.PreviewMemoryRepository(store)
        val key = "shape_v6_woodoku_2x3_test__M_B"

        assertEquals(null, repo.loadSubCellOffset(key))
        val first = repo.saveSubCellOffset(key, xCells = 0.0f, yCells = -0.42f)
        assertEquals(-0.42f, first!!.yCells, 0.01f)
        assertEquals(1, first.samples)

        // Second observation at -0.30 -> EMA = (2 * -42 + -30) / 3 = -38 -> -0.38
        val second = repo.saveSubCellOffset(key, xCells = 0.0f, yCells = -0.30f)
        assertEquals(-0.38f, second!!.yCells, 0.01f)
        assertEquals(2, second.samples)

        val loaded = repo.loadSubCellOffset(key)
        assertEquals(-0.38f, loaded!!.yCells, 0.01f)

        // Misplaced failure must wipe the sub-cell offset immediately
        repo.recordFailure(key, misplaced = true)
        assertEquals(null, repo.loadSubCellOffset(key))
    }
}
