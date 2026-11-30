package com.xepgach.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostDropPolicyTest {

    @Test
    fun ambiguityReason_allowsExactDropWhenOnlyUnrelatedSlotIsAmbiguous() {
        // Reproduces live VMOS case (16:55:51): dropped slot 1, new 3-piece batch spawned with
        // slot 0 as a 1x1 block flagged PIECE_FIT_AMBIGUOUS (cov=0.83), board is clean & exact.
        val consumed = SourceConsumptionPolicy.wasConsumed(
            sourceSlot = 1,
            beforeCount = 1,
            beforeSignature = "1[0:0,1:0,2:0,3:0]",
            currentSlots = setOf(0, 1, 2),
            currentSignature = "0[0:0]|1[0:0,1:0,2:0,3:0]|2[0:0,1:0,0:1]"
        )
        assertTrue(consumed)

        val reason = PostDropPolicy.ambiguityReason(
            boardAmbiguousCells = 0,
            maxBoardAmbiguousCells = 3,
            ambiguousSlotIndices = setOf(0),
            sourceSlot = 1,
            beforePieceCount = 1,
            currentSlots = setOf(0, 1, 2),
            boardChangedFromBefore = true,
            boardExact = true,
            sourceConsumedThisFrame = consumed
        )
        assertNull(reason)
    }

    @Test
    fun ambiguityReason_allowsExactDropWhenUnrelatedSlotHasStrongUnfittedEvidence() {
        // Reproduces live VMOS case (16:54:42): dropped slot 2 (2x1), new batch spawned with
        // slots 0 & 2 cleanly fitted and slot 1 carrying strong piece evidence without fit.
        val consumed = SourceConsumptionPolicy.wasConsumed(
            sourceSlot = 2,
            beforeCount = 1,
            beforeSignature = "2[0:0,1:0]",
            currentSlots = setOf(0, 2),
            currentSignature = "0[0:0,0:1,0:2,0:3]|2[0:0,1:0,2:0,3:0]",
            strongUnfittedSlots = setOf(1)
        )
        assertTrue(consumed)

        val reason = PostDropPolicy.ambiguityReason(
            boardAmbiguousCells = 0,
            maxBoardAmbiguousCells = 3,
            ambiguousSlotIndices = setOf(1),
            sourceSlot = 2,
            beforePieceCount = 1,
            currentSlots = setOf(0, 2),
            boardChangedFromBefore = true,
            boardExact = true,
            sourceConsumedThisFrame = consumed
        )
        assertNull(reason)
    }

    @Test
    fun ambiguityReason_stillBlocksBoardAmbiguityOrNonExactBoardOrUnsettledSource() {
        // Board ambiguity always blocks even when board hash happens to match.
        assertNotNull(
            PostDropPolicy.ambiguityReason(
                boardAmbiguousCells = 3,
                maxBoardAmbiguousCells = 3,
                ambiguousSlotIndices = emptySet(),
                sourceSlot = 1,
                beforePieceCount = 2,
                currentSlots = setOf(0),
                boardChangedFromBefore = true,
                boardExact = true,
                sourceConsumedThisFrame = true
            )
        )

        // Misplaced board (boardExact=false) with an ambiguous tray slot still waits.
        assertNotNull(
            PostDropPolicy.ambiguityReason(
                boardAmbiguousCells = 0,
                maxBoardAmbiguousCells = 3,
                ambiguousSlotIndices = setOf(0),
                sourceSlot = 1,
                beforePieceCount = 2,
                currentSlots = setOf(0),
                boardChangedFromBefore = true,
                boardExact = false,
                sourceConsumedThisFrame = true
            )
        )

        // Mid-batch drop where the dropped source slot itself is ambiguous must keep waiting.
        assertNotNull(
            PostDropPolicy.ambiguityReason(
                boardAmbiguousCells = 0,
                maxBoardAmbiguousCells = 3,
                ambiguousSlotIndices = setOf(1),
                sourceSlot = 1,
                beforePieceCount = 2,
                currentSlots = setOf(0),
                boardChangedFromBefore = true,
                boardExact = true,
                sourceConsumedThisFrame = true
            )
        )

        // End-of-batch drop where the source slot is unfitted (not in currentSlots) still waits.
        assertNotNull(
            PostDropPolicy.ambiguityReason(
                boardAmbiguousCells = 0,
                maxBoardAmbiguousCells = 3,
                ambiguousSlotIndices = setOf(2),
                sourceSlot = 2,
                beforePieceCount = 1,
                currentSlots = setOf(0, 1),
                boardChangedFromBefore = true,
                boardExact = true,
                sourceConsumedThisFrame = false
            )
        )
    }

    @Test
    fun sourceConsumption_handlesMidBatchAndRejectsUnfittedSourceSlot() {
        // Mid-batch 3->2: source slot 2 cleanly empty, slot 0 fitted, slot 1 strong unfitted.
        assertTrue(
            SourceConsumptionPolicy.wasConsumed(
                sourceSlot = 2,
                beforeCount = 3,
                beforeSignature = "0[0:0]|1[0:0,1:0]|2[0:0,0:1]",
                currentSlots = setOf(0),
                currentSignature = "0[0:0]",
                strongUnfittedSlots = setOf(1)
            )
        )

        // Mid-batch 3->2: dropped slot 2 still has strong unfitted pixels -> NOT consumed.
        assertFalse(
            SourceConsumptionPolicy.wasConsumed(
                sourceSlot = 2,
                beforeCount = 3,
                beforeSignature = "0[0:0]|1[0:0,1:0]|2[0:0,0:1]",
                currentSlots = setOf(0, 1),
                currentSignature = "0[0:0]|1[0:0,1:0]",
                strongUnfittedSlots = setOf(2)
            )
        )

        // End-of-batch 1->3: two slots unfitted and remaining fitted slot matches beforeSignature -> reject.
        assertFalse(
            SourceConsumptionPolicy.wasConsumed(
                sourceSlot = 2,
                beforeCount = 1,
                beforeSignature = "2[0:0,1:0]",
                currentSlots = setOf(2),
                currentSignature = "2[0:0,1:0]",
                strongUnfittedSlots = setOf(0, 1)
            )
        )

        // End-of-batch 1->0: source slot still unfitted -> tray is NOT empty.
        assertFalse(
            SourceConsumptionPolicy.wasConsumed(
                sourceSlot = 2,
                beforeCount = 1,
                beforeSignature = "2[0:0,1:0]",
                currentSlots = emptySet(),
                currentSignature = "",
                strongUnfittedSlots = setOf(2)
            )
        )
    }

    @Test
    fun decide_acceptsExactAfterTwoStableFramesAndConfirmedSource() {
        assertEquals(
            PostDropPolicy.Decision.WAIT_FOR_STABLE_BOARD,
            PostDropPolicy.decide(
                unchangedFromBefore = false,
                boardChangedFromBefore = true,
                boardExact = true,
                sourceConsumed = false,
                stableFrames = 1,
                frameCount = 1,
                requiredStableFrames = 2,
                maxFrames = 9
            )
        )
        assertEquals(
            PostDropPolicy.Decision.ACCEPT_EXACT,
            PostDropPolicy.decide(
                unchangedFromBefore = false,
                boardChangedFromBefore = true,
                boardExact = true,
                sourceConsumed = true,
                stableFrames = 2,
                frameCount = 2,
                requiredStableFrames = 2,
                maxFrames = 9
            )
        )
    }

    @Test
    fun blankFrame_detectsAllZeroPausedFrameFromLiveHyperOsLog() {
        // Reproduces Xiaomi 22111317PG Android 14 log (20:06:34..37): classic VD paused/blanked
        // right after dropping slot 0 from a 3-piece tray on a 17-cell board, producing all zeros
        // on the 9x9 grid and 0/18759 strict evidence across all 3 tray slots.
        assertTrue(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 0,
                expectedBoardOccupiedCells = 17,
                beforeBoardOccupiedCells = 14,
                currentBlockCount = 0,
                beforePieceCount = 3,
                totalSlotEvidence = 0
            )
        )

        // End-of-batch drop where 10 occupied cells were expected to remain still catches blank frame.
        assertTrue(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 0,
                expectedBoardOccupiedCells = 10,
                beforeBoardOccupiedCells = 7,
                currentBlockCount = 0,
                beforePieceCount = 1,
                totalSlotEvidence = 0
            )
        )
    }

    @Test
    fun blankFrame_ignoresLegitimateFullClearOrVisibleBoardOrTray() {
        // Last piece in batch legitimately clearing the entire board (expected=0) must NOT be treated as blank.
        assertFalse(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 0,
                expectedBoardOccupiedCells = 0,
                beforeBoardOccupiedCells = 5,
                currentBlockCount = 0,
                beforePieceCount = 1,
                totalSlotEvidence = 0
            )
        )

        // Any tray evidence or visible board cell means the frame is rendered, not blank.
        assertFalse(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 0,
                expectedBoardOccupiedCells = 17,
                beforeBoardOccupiedCells = 14,
                currentBlockCount = 0,
                beforePieceCount = 3,
                totalSlotEvidence = 10
            )
        )
        assertFalse(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 1,
                expectedBoardOccupiedCells = 17,
                beforeBoardOccupiedCells = 14,
                currentBlockCount = 0,
                beforePieceCount = 3,
                totalSlotEvidence = 0
            )
        )
        assertFalse(
            PostDropPolicy.isBlankOrOccludedPostDropFrame(
                currentBoardOccupiedCells = 0,
                expectedBoardOccupiedCells = 17,
                beforeBoardOccupiedCells = 14,
                currentBlockCount = 1,
                beforePieceCount = 3,
                totalSlotEvidence = 0
            )
        )
    }
}
