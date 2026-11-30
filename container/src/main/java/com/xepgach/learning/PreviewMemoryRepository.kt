package com.xepgach.learning

import com.xepgach.engine.CalibrationPolicy
import com.xepgach.engine.CalibrationVotingPolicy
import kotlin.math.roundToInt

data class SubCellOffset(
    val xCells: Float,
    val yCells: Float,
    val samples: Int
)

data class PreviewMemory(
    val rowDelta: Int,
    val colDelta: Int,
    val sourceIndex: Int,
    val successCount: Int,
    val failureCount: Int,
    val misplacedCount: Int,
    val lastUsedAt: Long
) {
    val confidence: Float
        get() = CalibrationPolicy.confidence(
            successCount = successCount,
            failureCount = failureCount,
            misplacedCount = misplacedCount
        )

    val isTrusted: Boolean
        get() = CalibrationPolicy.shouldUseCalibration(
            successCount = successCount,
            failureCount = failureCount,
            misplacedCount = misplacedCount,
            lastUsedAt = lastUsedAt
        )
}

data class PreviewSaveResult(
    val successCount: Int,
    val failureCount: Int,
    val confidence: Float,
    val promoted: Boolean,
    val pendingConfirmations: Int,
    val requiredConfirmations: Int
)

data class PreviewFailureResult(
    val failureCount: Int,
    val misplacedCount: Int,
    val historicalFailureCount: Int,
    val historicalMisplacedCount: Int
)

/**
 * Persistence and voting for visual drag calibration.
 *
 * The repository is Android-independent. Production uses a SharedPreferences
 * adapter while unit tests use an in-memory store. New candidates expire after
 * 24 hours and replacing an established profile requires evidence proportional
 * to the stable profile's proven support.
 */
class PreviewMemoryRepository(
    private val store: PreviewMemoryStore
) {
    private fun stableValue(memoryKey: String): CalibrationVotingPolicy.Value? {
        val rowKey = "${memoryKey}_preview_row"
        if (!store.contains(rowKey)) return null
        return CalibrationVotingPolicy.Value(
            rowDelta = store.getInt(rowKey, 0),
            colDelta = store.getInt("${memoryKey}_preview_col", 0),
            sourceIndex = store.getInt("${memoryKey}_preview_source", 0)
        )
    }

    private fun stableSuccess(memoryKey: String): Int {
        val key = "${memoryKey}_preview_success"
        // Migration from V2.2-V2.4: an existing profile without counters is one
        // prior exact observation. The next exact success promotes it to two.
        return if (store.contains(key)) store.getInt(key, 0).coerceAtLeast(0) else 1
    }

    private fun stableFailure(memoryKey: String): Int =
        store.getInt("${memoryKey}_preview_failure", 0).coerceAtLeast(0)

    private fun stableMisplaced(memoryKey: String): Int =
        store.getInt("${memoryKey}_preview_misplaced", 0).coerceAtLeast(0)

    private fun candidate(
        memoryKey: String,
        nowMs: Long
    ): CalibrationVotingPolicy.Candidate? {
        val rowKey = "${memoryKey}_candidate_row"
        if (!store.contains(rowKey)) return null

        val result = CalibrationVotingPolicy.Candidate(
            value = CalibrationVotingPolicy.Value(
                rowDelta = store.getInt(rowKey, 0),
                colDelta = store.getInt("${memoryKey}_candidate_col", 0),
                sourceIndex = store.getInt("${memoryKey}_candidate_source", 0)
            ),
            confirmations = store.getInt("${memoryKey}_candidate_count", 0)
                .coerceAtLeast(0),
            lastObservedAt = store.getLong("${memoryKey}_candidate_last", 0L)
        )

        if (!CalibrationVotingPolicy.isCandidateFresh(result, nowMs)) {
            store.edit { removeCandidate(memoryKey) }
            return null
        }
        return result
    }

    fun load(memoryKey: String): PreviewMemory? {
        if (memoryKey.isEmpty()) return null
        val stable = stableValue(memoryKey) ?: return null
        if (
            kotlin.math.abs(stable.rowDelta) > CalibrationPolicy.MAX_PREVIEW_DELTA ||
            kotlin.math.abs(stable.colDelta) > CalibrationPolicy.MAX_PREVIEW_DELTA ||
            stable.sourceIndex !in 0..2
        ) {
            clearCalibration(memoryKey)
            return null
        }

        return PreviewMemory(
            rowDelta = stable.rowDelta,
            colDelta = stable.colDelta,
            sourceIndex = stable.sourceIndex,
            successCount = stableSuccess(memoryKey),
            failureCount = stableFailure(memoryKey),
            misplacedCount = stableMisplaced(memoryKey),
            lastUsedAt = store.getLong("${memoryKey}_preview_last", 0L)
        )
    }

    fun saveSuccess(
        memoryKey: String,
        rowDelta: Int,
        colDelta: Int,
        sourceIndex: Int,
        nowMs: Long = System.currentTimeMillis()
    ): PreviewSaveResult? {
        if (memoryKey.isEmpty()) return null
        if (
            kotlin.math.abs(rowDelta) > CalibrationPolicy.MAX_PREVIEW_DELTA ||
            kotlin.math.abs(colDelta) > CalibrationPolicy.MAX_PREVIEW_DELTA ||
            sourceIndex !in 0..2
        ) return null

        val observed = CalibrationVotingPolicy.Value(rowDelta, colDelta, sourceIndex)
        val stable = stableValue(memoryKey)
        val successBefore = if (stable == null) 0 else stableSuccess(memoryKey)
        val failureBefore = if (stable == null) 0 else stableFailure(memoryKey)
        val misplacedBefore = if (stable == null) 0 else stableMisplaced(memoryKey)
        val stableSupport = CalibrationVotingPolicy.stableSupport(
            successCount = successBefore,
            failureCount = failureBefore,
            misplacedCount = misplacedBefore
        )
        val decision = CalibrationVotingPolicy.decide(
            stable = stable,
            stableSupport = stableSupport,
            candidate = candidate(memoryKey, nowMs),
            observed = observed,
            nowMs = nowMs
        )
        val historySuccess = store.getInt("${memoryKey}_history_success", 0) + 1

        return when (decision.action) {
            CalibrationVotingPolicy.Action.CONFIRM_STABLE -> {
                val success = successBefore + 1
                val failure = (failureBefore - 1).coerceAtLeast(0)
                val misplaced = (misplacedBefore - 1).coerceAtLeast(0)
                store.edit {
                    putInt("${memoryKey}_history_success", historySuccess)
                    putInt("${memoryKey}_preview_success", success)
                    putInt("${memoryKey}_preview_failure", failure)
                    putInt("${memoryKey}_preview_misplaced", misplaced)
                    putLong("${memoryKey}_preview_last", nowMs)
                    removeCandidate(memoryKey)
                }
                PreviewSaveResult(
                    successCount = success,
                    failureCount = failure,
                    confidence = CalibrationPolicy.confidence(success, failure, misplaced),
                    promoted = false,
                    pendingConfirmations = 0,
                    requiredConfirmations = 0
                )
            }

            CalibrationVotingPolicy.Action.STORE_CANDIDATE -> {
                val pending = requireNotNull(decision.candidate)
                store.edit {
                    putInt("${memoryKey}_history_success", historySuccess)
                    putInt("${memoryKey}_candidate_row", pending.value.rowDelta)
                    putInt("${memoryKey}_candidate_col", pending.value.colDelta)
                    putInt("${memoryKey}_candidate_source", pending.value.sourceIndex)
                    putInt("${memoryKey}_candidate_count", pending.confirmations)
                    putLong("${memoryKey}_candidate_last", pending.lastObservedAt)
                }
                val current = load(memoryKey)
                PreviewSaveResult(
                    successCount = current?.successCount ?: 0,
                    failureCount = current?.failureCount ?: 0,
                    confidence = current?.confidence ?: 0f,
                    promoted = false,
                    pendingConfirmations = pending.confirmations,
                    requiredConfirmations = decision.requiredConfirmations
                )
            }

            CalibrationVotingPolicy.Action.PROMOTE_CANDIDATE -> {
                val promoted = requireNotNull(decision.promotedValue)
                val success = decision.promotedConfirmations.coerceAtLeast(
                    CalibrationPolicy.MIN_SUCCESS_COUNT
                )
                store.edit {
                    putInt("${memoryKey}_history_success", historySuccess)
                    putInt("${memoryKey}_preview_row", promoted.rowDelta)
                    putInt("${memoryKey}_preview_col", promoted.colDelta)
                    putInt("${memoryKey}_preview_source", promoted.sourceIndex)
                    putInt("${memoryKey}_preview_success", success)
                    putInt("${memoryKey}_preview_failure", 0)
                    putInt("${memoryKey}_preview_misplaced", 0)
                    putLong("${memoryKey}_preview_last", nowMs)
                    removeCandidate(memoryKey)
                }
                PreviewSaveResult(
                    successCount = success,
                    failureCount = 0,
                    confidence = CalibrationPolicy.confidence(success, 0, 0),
                    promoted = true,
                    pendingConfirmations = 0,
                    requiredConfirmations = decision.requiredConfirmations
                )
            }
        }
    }

    fun recordFailure(
        memoryKey: String,
        misplaced: Boolean,
        affectCalibration: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): PreviewFailureResult? {
        if (memoryKey.isEmpty()) return null
        val hasStable = affectCalibration && stableValue(memoryKey) != null
        val failure = if (hasStable) stableFailure(memoryKey) + 1 else 0
        val misplacedCount = if (hasStable) {
            stableMisplaced(memoryKey) + if (misplaced) 1 else 0
        } else {
            0
        }
        val historicalFailure = store.getInt("${memoryKey}_history_failure", 0) + 1
        val historicalMisplaced =
            store.getInt("${memoryKey}_history_misplaced", 0) + if (misplaced) 1 else 0

        store.edit {
            putInt("${memoryKey}_history_failure", historicalFailure)
            putInt("${memoryKey}_history_misplaced", historicalMisplaced)
            if (hasStable) {
                putInt("${memoryKey}_preview_failure", failure)
                putInt("${memoryKey}_preview_misplaced", misplacedCount)
                putLong("${memoryKey}_preview_last", nowMs)
            }
            // Challenger confirmations must be consecutive exact placements.
            if (affectCalibration) removeCandidate(memoryKey)
            if (misplaced) removeSubCell(memoryKey)
        }

        return PreviewFailureResult(
            failureCount = failure,
            misplacedCount = misplacedCount,
            historicalFailureCount = historicalFailure,
            historicalMisplacedCount = historicalMisplaced
        )
    }

    fun loadSubCellOffset(memoryKey: String): SubCellOffset? {
        if (memoryKey.isEmpty()) return null
        val samples = store.getInt("${memoryKey}_sub_n", 0)
        if (samples <= 0) return null
        val xCenti = store.getInt("${memoryKey}_sub_x_c", 0)
        val yCenti = store.getInt("${memoryKey}_sub_y_c", 0)
        if (xCenti !in -MAX_SUBCELL_CENTI..MAX_SUBCELL_CENTI ||
            yCenti !in -MAX_SUBCELL_CENTI..MAX_SUBCELL_CENTI
        ) {
            clearSubCellOffset(memoryKey)
            return null
        }
        return SubCellOffset(
            xCells = xCenti / 100f,
            yCells = yCenti / 100f,
            samples = samples
        )
    }

    fun saveSubCellOffset(
        memoryKey: String,
        xCells: Float,
        yCells: Float
    ): SubCellOffset? {
        if (memoryKey.isEmpty() || !xCells.isFinite() || !yCells.isFinite()) return null
        val newXCenti = (xCells * 100f).roundToInt().coerceIn(-MAX_SUBCELL_CENTI, MAX_SUBCELL_CENTI)
        val newYCenti = (yCells * 100f).roundToInt().coerceIn(-MAX_SUBCELL_CENTI, MAX_SUBCELL_CENTI)
        val prevSamples = store.getInt("${memoryKey}_sub_n", 0).coerceAtLeast(0)
        val mergedX: Int
        val mergedY: Int
        if (prevSamples == 0) {
            mergedX = newXCenti
            mergedY = newYCenti
        } else {
            val prevX = store.getInt("${memoryKey}_sub_x_c", 0)
            val prevY = store.getInt("${memoryKey}_sub_y_c", 0)
            mergedX = ((prevX * 2 + newXCenti) / 3f).roundToInt().coerceIn(-MAX_SUBCELL_CENTI, MAX_SUBCELL_CENTI)
            mergedY = ((prevY * 2 + newYCenti) / 3f).roundToInt().coerceIn(-MAX_SUBCELL_CENTI, MAX_SUBCELL_CENTI)
        }
        val nextSamples = (prevSamples + 1).coerceAtMost(999)
        store.edit {
            putInt("${memoryKey}_sub_x_c", mergedX)
            putInt("${memoryKey}_sub_y_c", mergedY)
            putInt("${memoryKey}_sub_n", nextSamples)
        }
        return SubCellOffset(
            xCells = mergedX / 100f,
            yCells = mergedY / 100f,
            samples = nextSamples
        )
    }

    fun clearSubCellOffset(memoryKey: String) {
        if (memoryKey.isEmpty()) return
        store.edit { removeSubCell(memoryKey) }
    }

    fun clearCalibration(memoryKey: String) {
        if (memoryKey.isEmpty()) return
        store.edit {
            remove("${memoryKey}_preview_row")
            remove("${memoryKey}_preview_col")
            remove("${memoryKey}_preview_source")
            remove("${memoryKey}_preview_success")
            remove("${memoryKey}_preview_failure")
            remove("${memoryKey}_preview_misplaced")
            remove("${memoryKey}_preview_last")
            removeCandidate(memoryKey)
            removeSubCell(memoryKey)
        }
    }

    private fun PreviewMemoryStore.Editor.removeSubCell(memoryKey: String) {
        remove("${memoryKey}_sub_x_c")
        remove("${memoryKey}_sub_y_c")
        remove("${memoryKey}_sub_n")
    }

    private fun PreviewMemoryStore.Editor.removeCandidate(memoryKey: String) {
        remove("${memoryKey}_candidate_row")
        remove("${memoryKey}_candidate_col")
        remove("${memoryKey}_candidate_source")
        remove("${memoryKey}_candidate_count")
        remove("${memoryKey}_candidate_last")
    }

    companion object {
        private const val MAX_SUBCELL_CENTI = 48
    }
}
