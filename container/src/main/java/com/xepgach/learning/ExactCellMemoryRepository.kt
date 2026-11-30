package com.xepgach.learning

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Learned board-normalized drag target for one exact (shape, board cell) placement.
 *
 * Coordinates are stored in board cell units relative to `(boardLeft, boardTop)` so
 * small board-origin shifts scale naturally while different display resolutions remain
 * isolated by [boardBucket].
 */
data class ExactCellMemory(
    val relXCells: Float,
    val relYCells: Float,
    val sourceIndex: Int,
    val successCount: Int,
    val lastUsedAt: Long,
    val slotSpecific: Boolean
)

data class ExactCellSaveResult(
    val slotSuccessCount: Int,
    val sharedSuccessCount: Int,
    val relXCells: Float,
    val relYCells: Float
)

/**
 * Compact per-(shape, slot, row, col) coordinate memory for 1-shot dragging.
 *
 * Each entry packs `(version, relXCenti, relYCenti, sourceIndex, successCount, lastUsedHours)`
 * into a single 64-bit [Long] in [PreviewMemoryStore] so:
 * - Reads and writes are atomic per cell across concurrent VirtualDisplay windows.
 * - Storage stays ~1 key per learned cell (~50-90 KB even when densely populated).
 *
 * Tiered usage policy:
 * - Level 1 (default, safe 1-shot): use exact coordinates immediately when `successCount >= 1`;
 *   allow 1-frame preview fast-lock once `slotSpecific && successCount >= 2` (or shared `>= 3`).
 * - Level 2 (optional toggle, blind 1-shot): skip preview capture and release immediately once
 *   `slotSpecific && successCount >= 3`, relying on post-drop verification to invalidate on any miss.
 */
class ExactCellMemoryRepository(
    private val store: PreviewMemoryStore
) {
    fun lookup(
        boardSizePx: Float,
        shapeKey: String,
        slotIndex: Int,
        row: Int,
        col: Int,
        sourceCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): ExactCellMemory? {
        if (!isValidLookupParams(boardSizePx, shapeKey, row, col, sourceCount)) return null
        val bucket = boardSizeBucket(boardSizePx)

        if (slotIndex in 0..2) {
            val slotKey = slotKey(bucket, shapeKey, slotIndex, row, col)
            loadEntry(slotKey, slotSpecific = true, sourceCount = sourceCount, nowMs = nowMs)
                ?.let { return it }
        }

        val sharedKey = sharedKey(bucket, shapeKey, row, col)
        return loadEntry(sharedKey, slotSpecific = false, sourceCount = sourceCount, nowMs = nowMs)
    }

    fun recordSuccess(
        boardSizePx: Float,
        shapeKey: String,
        slotIndex: Int,
        row: Int,
        col: Int,
        relXCells: Float,
        relYCells: Float,
        sourceIndex: Int,
        nowMs: Long = System.currentTimeMillis()
    ): ExactCellSaveResult? {
        if (!isValidWriteParams(boardSizePx, shapeKey, row, col, relXCells, relYCells, sourceIndex)) {
            return null
        }
        val bucket = boardSizeBucket(boardSizePx)
        val newXCenti = (relXCells * 100f).roundToInt()
        val newYCenti = (relYCells * 100f).roundToInt()
        val hours = toEpochHours(nowMs)

        val sharedKey = sharedKey(bucket, shapeKey, row, col)
        val mergedShared = mergeAndPack(
            existingPacked = if (store.contains(sharedKey)) store.getLong(sharedKey, 0L) else null,
            newXCenti = newXCenti,
            newYCenti = newYCenti,
            sourceIndex = sourceIndex,
            hours = hours,
            nowMs = nowMs
        )

        var mergedSlot: PackedFields? = null
        val slotKey = if (slotIndex in 0..2) slotKey(bucket, shapeKey, slotIndex, row, col) else null
        if (slotKey != null) {
            mergedSlot = mergeAndPack(
                existingPacked = if (store.contains(slotKey)) store.getLong(slotKey, 0L) else null,
                newXCenti = newXCenti,
                newYCenti = newYCenti,
                sourceIndex = sourceIndex,
                hours = hours,
                nowMs = nowMs
            )
        }

        store.edit {
            putLong(sharedKey, mergedShared.packed)
            if (slotKey != null && mergedSlot != null) {
                putLong(slotKey, mergedSlot.packed)
            }
        }

        val primary = mergedSlot ?: mergedShared
        return ExactCellSaveResult(
            slotSuccessCount = mergedSlot?.successCount ?: 0,
            sharedSuccessCount = mergedShared.successCount,
            relXCells = primary.relXCenti / 100f,
            relYCells = primary.relYCenti / 100f
        )
    }

    fun invalidate(
        boardSizePx: Float,
        shapeKey: String,
        slotIndex: Int,
        row: Int,
        col: Int,
        includeShared: Boolean
    ) {
        if (!boardSizePx.isFinite() || boardSizePx <= 0f || shapeKey.isEmpty()) return
        if (row !in 0 until GRID_SIZE || col !in 0 until GRID_SIZE) return
        val bucket = boardSizeBucket(boardSizePx)
        val sKey = if (slotIndex in 0..2) slotKey(bucket, shapeKey, slotIndex, row, col) else null
        val gKey = if (includeShared) sharedKey(bucket, shapeKey, row, col) else null
        if (sKey == null && gKey == null) return

        store.edit {
            if (sKey != null) remove(sKey)
            if (gKey != null) remove(gKey)
        }
    }

    private fun loadEntry(
        key: String,
        slotSpecific: Boolean,
        sourceCount: Int,
        nowMs: Long
    ): ExactCellMemory? {
        if (!store.contains(key)) return null
        val packed = store.getLong(key, 0L)
        val unpacked = unpack(packed)
        if (unpacked == null || isExpired(unpacked.lastUsedHours, nowMs)) {
            store.edit { remove(key) }
            return null
        }
        if (unpacked.sourceIndex !in 0 until sourceCount) {
            return null
        }
        return ExactCellMemory(
            relXCells = unpacked.relXCenti / 100f,
            relYCells = unpacked.relYCenti / 100f,
            sourceIndex = unpacked.sourceIndex,
            successCount = unpacked.successCount,
            lastUsedAt = unpacked.lastUsedHours.toLong() * HOUR_MS,
            slotSpecific = slotSpecific
        )
    }

    private fun mergeAndPack(
        existingPacked: Long?,
        newXCenti: Int,
        newYCenti: Int,
        sourceIndex: Int,
        hours: Int,
        nowMs: Long
    ): PackedFields {
        val prev = existingPacked?.let { unpack(it) }?.takeIf { !isExpired(it.lastUsedHours, nowMs) }
        val mergedX: Int
        val mergedY: Int
        val nextSuccess: Int

        if (
            prev != null &&
            prev.sourceIndex == sourceIndex &&
            abs(prev.relXCenti - newXCenti) <= SAME_POINT_MERGE_MAX_CENTI &&
            abs(prev.relYCenti - newYCenti) <= SAME_POINT_MERGE_MAX_CENTI
        ) {
            mergedX = ((prev.relXCenti * 2 + newXCenti) / 3f).roundToInt()
                .coerceIn(MIN_REL_X_CENTI, MAX_REL_X_CENTI)
            mergedY = ((prev.relYCenti * 2 + newYCenti) / 3f).roundToInt()
                .coerceIn(MIN_REL_Y_CENTI, MAX_REL_Y_CENTI)
            nextSuccess = (prev.successCount + 1).coerceAtMost(MAX_SUCCESS_COUNT)
        } else {
            mergedX = newXCenti.coerceIn(MIN_REL_X_CENTI, MAX_REL_X_CENTI)
            mergedY = newYCenti.coerceIn(MIN_REL_Y_CENTI, MAX_REL_Y_CENTI)
            nextSuccess = 1
        }

        val packed = pack(
            relXCenti = mergedX,
            relYCenti = mergedY,
            sourceIndex = sourceIndex,
            successCount = nextSuccess,
            lastUsedHours = hours
        )
        return PackedFields(
            packed = packed,
            relXCenti = mergedX,
            relYCenti = mergedY,
            sourceIndex = sourceIndex,
            successCount = nextSuccess,
            lastUsedHours = hours
        )
    }

    private data class PackedFields(
        val packed: Long,
        val relXCenti: Int,
        val relYCenti: Int,
        val sourceIndex: Int,
        val successCount: Int,
        val lastUsedHours: Int
    )

    companion object {
        private const val GRID_SIZE = 9
        private const val PACK_VERSION = 1L
        private const val COORD_BIAS = 1000
        private const val MIN_REL_X_CENTI = -250
        private const val MAX_REL_X_CENTI = 1150
        private const val MIN_REL_Y_CENTI = -250
        private const val MAX_REL_Y_CENTI = 1250
        private const val MAX_SUCCESS_COUNT = 1000
        private const val SAME_POINT_MERGE_MAX_CENTI = 45
        private const val HOUR_MS = 3_600_000L
        private const val MAX_AGE_HOURS = 30 * 24 // 30 days
        private const val MAX_HOURS_FIELD = (1 shl 22) - 1

        const val LEVEL1_SLOT_FAST_LOCK_MIN_SUCCESS = 2
        const val LEVEL1_SHARED_FAST_LOCK_MIN_SUCCESS = 3
        const val LEVEL2_BLIND_DROP_MIN_SUCCESS = 3

        fun boardSizeBucket(boardSizePx: Float): Int {
            return (boardSizePx / 16f).roundToInt().coerceAtLeast(1) * 16
        }

        fun canUseLevel1FastLock(memory: ExactCellMemory?): Boolean {
            if (memory == null) return false
            return if (memory.slotSpecific) {
                memory.successCount >= LEVEL1_SLOT_FAST_LOCK_MIN_SUCCESS
            } else {
                memory.successCount >= LEVEL1_SHARED_FAST_LOCK_MIN_SUCCESS
            }
        }

        fun canUseLevel2BlindDrop(
            memory: ExactCellMemory?,
            blindDropEnabled: Boolean
        ): Boolean {
            if (!blindDropEnabled || memory == null) return false
            return memory.slotSpecific && memory.successCount >= LEVEL2_BLIND_DROP_MIN_SUCCESS
        }

        fun requiredStableFramesForPreview(
            baseRequiredFrames: Int,
            fastLockActive: Boolean,
            visualAdjustmentCount: Int,
            visualSearchIndex: Int,
            occupiedHits: Int,
            pieceCellCount: Int,
            strongDifferenceHits: Int
        ): Int {
            if (
                fastLockActive &&
                visualAdjustmentCount == 0 &&
                visualSearchIndex == 0 &&
                pieceCellCount > 0 &&
                occupiedHits >= pieceCellCount &&
                strongDifferenceHits >= ((pieceCellCount + 1) / 2).coerceAtLeast(1)
            ) {
                return 1
            }
            return baseRequiredFrames
        }

        private fun slotKey(
            bucket: Int,
            shapeKey: String,
            slotIndex: Int,
            row: Int,
            col: Int
        ): String = "s_${bucket}_${shapeKey}_k${slotIndex}_r${row}_c${col}"

        private fun sharedKey(
            bucket: Int,
            shapeKey: String,
            row: Int,
            col: Int
        ): String = "g_${bucket}_${shapeKey}_r${row}_c${col}"

        private fun isValidLookupParams(
            boardSizePx: Float,
            shapeKey: String,
            row: Int,
            col: Int,
            sourceCount: Int
        ): Boolean {
            return boardSizePx.isFinite() &&
                boardSizePx > 0f &&
                shapeKey.isNotEmpty() &&
                row in 0 until GRID_SIZE &&
                col in 0 until GRID_SIZE &&
                sourceCount > 0
        }

        private fun isValidWriteParams(
            boardSizePx: Float,
            shapeKey: String,
            row: Int,
            col: Int,
            relXCells: Float,
            relYCells: Float,
            sourceIndex: Int
        ): Boolean {
            if (!boardSizePx.isFinite() || boardSizePx <= 0f || shapeKey.isEmpty()) return false
            if (row !in 0 until GRID_SIZE || col !in 0 until GRID_SIZE) return false
            if (!relXCells.isFinite() || !relYCells.isFinite()) return false
            if (sourceIndex !in 0..2) return false
            val xCenti = (relXCells * 100f).roundToInt()
            val yCenti = (relYCells * 100f).roundToInt()
            return xCenti in MIN_REL_X_CENTI..MAX_REL_X_CENTI &&
                yCenti in MIN_REL_Y_CENTI..MAX_REL_Y_CENTI
        }

        private fun toEpochHours(nowMs: Long): Int {
            if (nowMs <= 0L) return 0
            return (nowMs / HOUR_MS).coerceIn(0L, MAX_HOURS_FIELD.toLong()).toInt()
        }

        private fun isExpired(lastUsedHours: Int, nowMs: Long): Boolean {
            if (lastUsedHours <= 0 || nowMs <= 0L) return false
            val nowHours = toEpochHours(nowMs)
            return nowHours - lastUsedHours > MAX_AGE_HOURS
        }

        private fun pack(
            relXCenti: Int,
            relYCenti: Int,
            sourceIndex: Int,
            successCount: Int,
            lastUsedHours: Int
        ): Long {
            val xBiased = (relXCenti + COORD_BIAS).toLong() and 0xFFFL
            val yBiased = (relYCenti + COORD_BIAS).toLong() and 0xFFFL
            val src = sourceIndex.toLong() and 0x7L
            val suc = successCount.toLong() and 0x3FFL
            val hrs = lastUsedHours.toLong() and 0x3FFFFFL
            return (PACK_VERSION shl 59) or
                (xBiased shl 47) or
                (yBiased shl 35) or
                (src shl 32) or
                (suc shl 22) or
                hrs
        }

        private fun unpack(packed: Long): PackedFields? {
            if (packed <= 0L) return null
            val version = (packed ushr 59) and 0xFL
            if (version != PACK_VERSION) return null
            val xBiased = ((packed ushr 47) and 0xFFFL).toInt()
            val yBiased = ((packed ushr 35) and 0xFFFL).toInt()
            val relXCenti = xBiased - COORD_BIAS
            val relYCenti = yBiased - COORD_BIAS
            val sourceIndex = ((packed ushr 32) and 0x7L).toInt()
            val successCount = ((packed ushr 22) and 0x3FFL).toInt()
            val lastUsedHours = (packed and 0x3FFFFFL).toInt()

            if (
                relXCenti !in MIN_REL_X_CENTI..MAX_REL_X_CENTI ||
                relYCenti !in MIN_REL_Y_CENTI..MAX_REL_Y_CENTI ||
                sourceIndex !in 0..2 ||
                successCount !in 1..MAX_SUCCESS_COUNT
            ) {
                return null
            }

            return PackedFields(
                packed = packed,
                relXCenti = relXCenti,
                relYCenti = relYCenti,
                sourceIndex = sourceIndex,
                successCount = successCount,
                lastUsedHours = lastUsedHours
            )
        }
    }
}
