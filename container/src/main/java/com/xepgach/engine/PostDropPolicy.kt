package com.xepgach.engine

/** Pure state machine for verification after a drag has been released. */
object PostDropPolicy {
    enum class Decision {
        WAIT_FOR_ACCEPT,
        WAIT_FOR_STABLE_BOARD,
        WAIT_FOR_SOURCE_CONSUMPTION,
        RELEASE_NOT_ACCEPTED,
        ACCEPT_EXACT,
        ACCEPT_MISMATCH,
        RESCAN_SOURCE_UNCONFIRMED,
        RESCAN_UNSTABLE
    }

    /**
     * Detects a transiently blank/black/paused VirtualDisplay frame during post-drop verification
     * (all 81 board cells read 0, all 3 tray slots read 0 fitted blocks and 0 strict evidence pixels)
     * when the game board was expected to still contain occupied cells or remaining tray pieces.
     *
     * Treating such frames as a drop mismatch would wrongly invalidate learned exact-cell memory
     * and penalize preview memory when the underlying game simply paused/blanked its surface.
     */
    fun isBlankOrOccludedPostDropFrame(
        currentBoardOccupiedCells: Int,
        expectedBoardOccupiedCells: Int,
        beforeBoardOccupiedCells: Int,
        currentBlockCount: Int,
        beforePieceCount: Int,
        totalSlotEvidence: Int
    ): Boolean {
        if (currentBoardOccupiedCells != 0 || currentBlockCount != 0 || totalSlotEvidence != 0) {
            return false
        }
        if (expectedBoardOccupiedCells <= 0 && beforeBoardOccupiedCells <= 0) {
            return false
        }
        return beforePieceCount >= 2 || expectedBoardOccupiedCells >= 6
    }

    /**
     * Returns an ambiguity blocking reason for post-drop verification, or null when the
     * frame is clear enough to evaluate via [decide].
     *
     * Board ambiguity always blocks. Tray-slot ambiguity only blocks if it affects the
     * dropped source slot or if the board/source-consumption evidence does not already
     * prove an exact placement; unrelated tray slots are still re-validated by the next
     * pre-move scan before planning another move.
     */
    fun ambiguityReason(
        boardAmbiguousCells: Int,
        maxBoardAmbiguousCells: Int,
        ambiguousSlotIndices: Set<Int>,
        sourceSlot: Int,
        beforePieceCount: Int,
        currentSlots: Set<Int>,
        boardChangedFromBefore: Boolean,
        boardExact: Boolean,
        sourceConsumedThisFrame: Boolean
    ): String? {
        if (boardAmbiguousCells >= maxBoardAmbiguousCells) {
            return "post-drop board có $boardAmbiguousCells ô sát ngưỡng"
        }
        if (ambiguousSlotIndices.isEmpty()) {
            return null
        }
        val sourceSlotUnsettled =
            sourceSlot in ambiguousSlotIndices &&
                (beforePieceCount >= 2 || sourceSlot !in currentSlots)
        if (boardChangedFromBefore && boardExact && sourceConsumedThisFrame && !sourceSlotUnsettled) {
            return null
        }
        return "post-drop có ${ambiguousSlotIndices.size} slot mảnh chưa chắc chắn"
    }

    fun decide(
        unchangedFromBefore: Boolean,
        boardChangedFromBefore: Boolean,
        boardExact: Boolean,
        sourceConsumed: Boolean,
        stableFrames: Int,
        frameCount: Int,
        requiredStableFrames: Int,
        maxFrames: Int
    ): Decision {
        if (unchangedFromBefore) {
            return if (frameCount < maxFrames) {
                Decision.WAIT_FOR_ACCEPT
            } else {
                Decision.RELEASE_NOT_ACCEPTED
            }
        }

        // The tray can update before the board animation starts. In that case
        // the full fingerprint changed, but the old board must not be accepted
        // as a misplaced final state. Wait for an actual board transition.
        if (!boardChangedFromBefore) {
            return if (frameCount < maxFrames) {
                Decision.WAIT_FOR_STABLE_BOARD
            } else {
                Decision.RESCAN_UNSTABLE
            }
        }

        if (stableFrames < requiredStableFrames) {
            return if (frameCount < maxFrames) {
                Decision.WAIT_FOR_STABLE_BOARD
            } else {
                Decision.RESCAN_UNSTABLE
            }
        }

        if (!sourceConsumed) {
            return if (frameCount < maxFrames) {
                Decision.WAIT_FOR_SOURCE_CONSUMPTION
            } else {
                Decision.RESCAN_SOURCE_UNCONFIRMED
            }
        }

        return if (boardExact) {
            Decision.ACCEPT_EXACT
        } else {
            Decision.ACCEPT_MISMATCH
        }
    }
}
