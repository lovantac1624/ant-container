package com.xepgach.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SharedLearningClientTest {

    private class InMemoryStore : SharedLearningClient.KeyValueStore {
        private val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun enqueueExactSuccess_persistsAndRestoresAcrossInstances() {
        val backingStore = InMemoryStore()
        val writer = SharedLearningClient(backingStore)

        writer.enqueueExactSuccess("shape_l3", rowDelta = -1, colDelta = 2, sourceIndex = 1)
        writer.enqueueExactSuccess("shape_l3", rowDelta = -1, colDelta = 2, sourceIndex = 1)

        val reader = SharedLearningClient(backingStore)
        val restored = reader.cachedProfile("shape_l3")
        assertNotNull(restored)
        assertEquals(-1, restored?.rowDelta)
        assertEquals(2, restored?.colDelta)
        assertEquals(1, restored?.sourceIndex)
        assertEquals(2, restored?.sampleCount)
        assertEquals(0, restored?.misplacedCount)
    }

    @Test
    fun enqueueFailure_tracksMisplacedCountsAndDecrementsUnverifiedSamples() {
        val backingStore = InMemoryStore()
        val client = SharedLearningClient(backingStore)

        client.noteAttempt(
            memoryKey = "shape_t",
            rowDelta = 0,
            colDelta = 1,
            sourceIndex = 2,
            attemptOrdinal = 1,
            sourceSlot = 0,
            targetRow = 4,
            targetCol = 4
        )
        client.enqueueExactSuccess("shape_t", rowDelta = 0, colDelta = 1, sourceIndex = 2)
        client.enqueueFailure("shape_t", misplaced = true, verified = false)

        val profile = client.cachedProfile("shape_t")
        assertNotNull(profile)
        assertEquals(0, profile?.sampleCount)
        assertEquals(1, profile?.misplacedCount)
    }

    @Test
    fun cachedProfile_ignoresCorruptJson() {
        val backingStore = InMemoryStore()
        backingStore.putString("profile_broken", "{not-valid-json")
        val client = SharedLearningClient(backingStore)

        assertNull(client.cachedProfile("broken"))
        assertNull(client.cachedProfile(""))
    }
}
