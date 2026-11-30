package com.xepgach.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExactCellMemoryRepositoryTest {

    private class FakePreviewMemoryStore : PreviewMemoryStore {
        private val ints = mutableMapOf<String, Int>()
        private val longs = mutableMapOf<String, Long>()

        override fun contains(key: String): Boolean = key in ints || key in longs
        override fun getInt(key: String, defaultValue: Int): Int = ints[key] ?: defaultValue
        override fun getLong(key: String, defaultValue: Long): Long = longs[key] ?: defaultValue
        override fun edit(block: PreviewMemoryStore.Editor.() -> Unit) {
            val editor = object : PreviewMemoryStore.Editor {
                override fun putInt(key: String, value: Int): PreviewMemoryStore.Editor {
                    ints[key] = value
                    return this
                }

                override fun putLong(key: String, value: Long): PreviewMemoryStore.Editor {
                    longs[key] = value
                    return this
                }

                override fun remove(key: String): PreviewMemoryStore.Editor {
                    ints.remove(key)
                    longs.remove(key)
                    return this
                }
            }
            editor.block()
        }

        fun keyCount(): Int = ints.size + longs.size
    }

    @Test
    fun `records and looks up slot-specific and shared entries with compact single-long storage`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val now = 1_800_000_000_000L

        val saved1 = repo.recordSuccess(
            boardSizePx = 666.7f,
            shapeKey = "XXX/..X",
            slotIndex = 1,
            row = 6,
            col = 4,
            relXCells = 5.42f,
            relYCells = 8.15f,
            sourceIndex = 2,
            nowMs = now
        )
        assertNotNull(saved1)
        assertEquals(1, saved1!!.slotSuccessCount)
        assertEquals(1, saved1.sharedSuccessCount)
        assertEquals(2, store.keyCount()) // 1 slot key + 1 shared key

        // Same slot gets slot-specific match
        val slotHit = repo.lookup(
            boardSizePx = 666.7f,
            shapeKey = "XXX/..X",
            slotIndex = 1,
            row = 6,
            col = 4,
            sourceCount = 3,
            nowMs = now
        )
        assertNotNull(slotHit)
        assertTrue(slotHit!!.slotSpecific)
        assertEquals(5.42f, slotHit.relXCells, 0.015f)
        assertEquals(8.15f, slotHit.relYCells, 0.015f)
        assertEquals(2, slotHit.sourceIndex)
        assertEquals(1, slotHit.successCount)

        // Different slot falls back to shared match
        val sharedHit = repo.lookup(
            boardSizePx = 666.7f,
            shapeKey = "XXX/..X",
            slotIndex = 0,
            row = 6,
            col = 4,
            sourceCount = 3,
            nowMs = now
        )
        assertNotNull(sharedHit)
        assertFalse(sharedHit!!.slotSpecific)
        assertEquals(1, sharedHit.successCount)
    }

    @Test
    fun `smooths nearby observations and promotes Level 1 fast-lock then Level 2 blind-drop`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val now = 1_800_000_000_000L

        // Hit 1: exact coords usable, not yet fast-lock or blind
        repo.recordSuccess(666.7f, "XX/XX", 0, 2, 3, 4.10f, 3.80f, 0, now)
        val hit1 = repo.lookup(666.7f, "XX/XX", 0, 2, 3, 3, now)
        assertFalse(ExactCellMemoryRepository.canUseLevel1FastLock(hit1))
        assertFalse(ExactCellMemoryRepository.canUseLevel2BlindDrop(hit1, blindDropEnabled = true))

        // Hit 2 (within 0.45 cells): EMA merge, unlocks Level 1 fast-lock
        repo.recordSuccess(666.7f, "XX/XX", 0, 2, 3, 4.19f, 3.86f, 0, now)
        val hit2 = repo.lookup(666.7f, "XX/XX", 0, 2, 3, 3, now)
        assertNotNull(hit2)
        assertEquals(2, hit2!!.successCount)
        assertEquals(4.13f, hit2.relXCells, 0.015f)
        assertEquals(3.82f, hit2.relYCells, 0.015f)
        assertTrue(ExactCellMemoryRepository.canUseLevel1FastLock(hit2))
        assertFalse(ExactCellMemoryRepository.canUseLevel2BlindDrop(hit2, blindDropEnabled = true))

        // Hit 3: unlocks Level 2 blind drop ONLY when toggle enabled
        repo.recordSuccess(666.7f, "XX/XX", 0, 2, 3, 4.13f, 3.82f, 0, now)
        val hit3 = repo.lookup(666.7f, "XX/XX", 0, 2, 3, 3, now)
        assertEquals(3, hit3!!.successCount)
        assertTrue(ExactCellMemoryRepository.canUseLevel1FastLock(hit3))
        assertFalse(ExactCellMemoryRepository.canUseLevel2BlindDrop(hit3, blindDropEnabled = false))
        assertTrue(ExactCellMemoryRepository.canUseLevel2BlindDrop(hit3, blindDropEnabled = true))

        // Shared entry at count 3 allows Level 1 fast-lock, but NEVER Level 2 blind drop
        val sharedOtherSlot = repo.lookup(666.7f, "XX/XX", 2, 2, 3, 3, now)
        assertNotNull(sharedOtherSlot)
        assertFalse(sharedOtherSlot!!.slotSpecific)
        assertTrue(ExactCellMemoryRepository.canUseLevel1FastLock(sharedOtherSlot))
        assertFalse(ExactCellMemoryRepository.canUseLevel2BlindDrop(sharedOtherSlot, blindDropEnabled = true))
    }

    @Test
    fun `resets success count when observation shifts by more than 0_45 cells or source changes`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val now = 1_800_000_000_000L

        repo.recordSuccess(666.7f, "XXX", 1, 7, 2, 3.50f, 8.90f, 0, now)
        repo.recordSuccess(666.7f, "XXX", 1, 7, 2, 3.52f, 8.92f, 0, now)
        assertEquals(2, repo.lookup(666.7f, "XXX", 1, 7, 2, 3, now)!!.successCount)

        // Large jump (> 0.45 cells) resets count to 1
        repo.recordSuccess(666.7f, "XXX", 1, 7, 2, 3.52f, 9.60f, 0, now)
        val afterJump = repo.lookup(666.7f, "XXX", 1, 7, 2, 3, now)!!
        assertEquals(1, afterJump.successCount)
        assertEquals(9.60f, afterJump.relYCells, 0.015f)
    }

    @Test
    fun `supports extended bottom release coordinates and negative top-left margins`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val now = 1_800_000_000_000L

        val saved = repo.recordSuccess(
            boardSizePx = 666.7f,
            shapeKey = "X/X/X/X",
            slotIndex = 2,
            row = 5,
            col = 0,
            relXCells = -0.35f,
            relYCells = 11.45f,
            sourceIndex = 1,
            nowMs = now
        )
        assertNotNull(saved)

        val hit = repo.lookup(666.7f, "X/X/X/X", 2, 5, 0, 3, now)
        assertNotNull(hit)
        assertEquals(-0.35f, hit!!.relXCells, 0.015f)
        assertEquals(11.45f, hit.relYCells, 0.015f)
    }

    @Test
    fun `invalidates slot and optionally shared entry immediately on failure`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val now = 1_800_000_000_000L

        repeat(3) {
            repo.recordSuccess(666.7f, "XX/XX", 1, 4, 4, 5.0f, 5.5f, 0, now)
        }
        assertNotNull(repo.lookup(666.7f, "XX/XX", 1, 4, 4, 3, now))

        // Slot-only invalidation keeps shared fallback
        repo.invalidate(666.7f, "XX/XX", 1, 4, 4, includeShared = false)
        val fallback = repo.lookup(666.7f, "XX/XX", 1, 4, 4, 3, now)
        assertNotNull(fallback)
        assertFalse(fallback!!.slotSpecific)

        // Full invalidation wipes shared too
        repo.invalidate(666.7f, "XX/XX", 1, 4, 4, includeShared = true)
        assertNull(repo.lookup(666.7f, "XX/XX", 1, 4, 4, 3, now))
    }

    @Test
    fun `isolates different screen board sizes and expires stale entries`() {
        val store = FakePreviewMemoryStore()
        val repo = ExactCellMemoryRepository(store)
        val day0 = 1_800_000_000_000L
        val day35 = day0 + 35L * 24L * 3_600_000L

        repo.recordSuccess(666.7f, "X", 0, 0, 0, 0.5f, 1.5f, 0, day0)
        // Small calibration wobble (664px vs 666.7px) shares same 16px bucket (672)
        assertNotNull(repo.lookup(664.0f, "X", 0, 0, 0, 1, day0))
        // 1080p screen (990px) is isolated
        assertNull(repo.lookup(990.0f, "X", 0, 0, 0, 1, day0))
        // Expired after 30 days
        assertNull(repo.lookup(666.7f, "X", 0, 0, 0, 1, day35))
    }

    @Test
    fun `requiredStableFramesForPreview lowers to 1 only on clean first-frame full-hit match`() {
        assertEquals(
            1,
            ExactCellMemoryRepository.requiredStableFramesForPreview(
                baseRequiredFrames = 2,
                fastLockActive = true,
                visualAdjustmentCount = 0,
                visualSearchIndex = 0,
                occupiedHits = 4,
                pieceCellCount = 4,
                strongDifferenceHits = 3
            )
        )
        // Reverts to base when adjusted or missing occupied hits
        assertEquals(
            2,
            ExactCellMemoryRepository.requiredStableFramesForPreview(
                baseRequiredFrames = 2,
                fastLockActive = true,
                visualAdjustmentCount = 1,
                visualSearchIndex = 0,
                occupiedHits = 4,
                pieceCellCount = 4,
                strongDifferenceHits = 4
            )
        )
        assertEquals(
            3,
            ExactCellMemoryRepository.requiredStableFramesForPreview(
                baseRequiredFrames = 3,
                fastLockActive = true,
                visualAdjustmentCount = 0,
                visualSearchIndex = 0,
                occupiedHits = 6,
                pieceCellCount = 7,
                strongDifferenceHits = 6
            )
        )
    }
}
