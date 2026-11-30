package com.xepgach.learning

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Local persistent learning store for [com.xepgach.XepGachSession].
 * Aggregates per-shape drag placement outcomes across sessions using Android
 * [SharedPreferences] + JSON without requiring network/Room/WorkManager dependencies.
 */
internal class SharedLearningClient(
    private val store: KeyValueStore
) {
    constructor(context: Context) : this(
        SharedPrefsKeyValueStore(
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        )
    )

    internal interface KeyValueStore {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
    }

    private class SharedPrefsKeyValueStore(
        private val prefs: SharedPreferences
    ) : KeyValueStore {
        override fun getString(key: String): String? = prefs.getString(key, null)

        override fun putString(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }
    }

    data class SharedProfile(
        val memoryKey: String,
        val rowDelta: Int = 0,
        val colDelta: Int = 0,
        val sourceIndex: Int = 0,
        val sampleCount: Int = 0,
        val misplacedCount: Int = 0,
        val updatedAtMs: Long = 0L
    ) {
        fun asPreviewMemory(): PreviewMemory = PreviewMemory(
            rowDelta = rowDelta,
            colDelta = colDelta,
            sourceIndex = sourceIndex.coerceAtLeast(0),
            successCount = sampleCount.coerceAtLeast(1),
            failureCount = 0,
            misplacedCount = misplacedCount.coerceAtLeast(0),
            lastUsedAt = updatedAtMs
        )
    }

    private data class AttemptSnapshot(
        val rowDelta: Int,
        val colDelta: Int,
        val sourceIndex: Int,
        val attemptOrdinal: Int,
        val sourceSlot: Int,
        val targetRow: Int,
        val targetCol: Int,
        val recordedAtMs: Long
    )

    private val profileCache = ConcurrentHashMap<String, SharedProfile>()
    private val lastAttempts = ConcurrentHashMap<String, AttemptSnapshot>()

    fun noteAttempt(
        memoryKey: String,
        rowDelta: Int,
        colDelta: Int,
        sourceIndex: Int,
        attemptOrdinal: Int,
        sourceSlot: Int,
        targetRow: Int,
        targetCol: Int
    ) {
        if (memoryKey.isBlank()) return
        lastAttempts[memoryKey] = AttemptSnapshot(
            rowDelta = rowDelta,
            colDelta = colDelta,
            sourceIndex = sourceIndex.coerceAtLeast(0),
            attemptOrdinal = attemptOrdinal,
            sourceSlot = sourceSlot,
            targetRow = targetRow,
            targetCol = targetCol,
            recordedAtMs = System.currentTimeMillis()
        )
    }

    fun cachedProfile(memoryKey: String): SharedProfile? {
        if (memoryKey.isBlank()) return null
        profileCache[memoryKey]?.let { return it }
        val loaded = loadProfileFromStore(memoryKey) ?: return null
        profileCache[memoryKey] = loaded
        return loaded
    }

    fun enqueueExactSuccess(
        memoryKey: String,
        rowDelta: Int,
        colDelta: Int,
        sourceIndex: Int
    ) {
        if (memoryKey.isBlank()) return
        val existing = cachedProfile(memoryKey)
        val now = System.currentTimeMillis()
        val updated = SharedProfile(
            memoryKey = memoryKey,
            rowDelta = rowDelta,
            colDelta = colDelta,
            sourceIndex = sourceIndex.coerceAtLeast(0),
            sampleCount = (existing?.sampleCount ?: 0) + 1,
            misplacedCount = existing?.misplacedCount ?: 0,
            updatedAtMs = now
        )
        persistProfile(updated)
    }

    fun enqueueFailure(
        memoryKey: String,
        misplaced: Boolean,
        verified: Boolean
    ) {
        if (memoryKey.isBlank()) return
        val existing = cachedProfile(memoryKey)
        val attempt = lastAttempts[memoryKey]
        val now = System.currentTimeMillis()
        val base = existing ?: SharedProfile(
            memoryKey = memoryKey,
            rowDelta = attempt?.rowDelta ?: 0,
            colDelta = attempt?.colDelta ?: 0,
            sourceIndex = attempt?.sourceIndex ?: 0,
            sampleCount = 0,
            misplacedCount = 0,
            updatedAtMs = now
        )
        val nextMisplaced = if (misplaced) base.misplacedCount + 1 else base.misplacedCount
        val nextSamples = if (!verified && base.sampleCount > 0) base.sampleCount - 1 else base.sampleCount
        persistProfile(
            base.copy(
                sampleCount = nextSamples.coerceAtLeast(0),
                misplacedCount = nextMisplaced,
                updatedAtMs = now
            )
        )
    }

    fun fetchLater(memoryKey: String) {
        if (memoryKey.isBlank()) return
        loadProfileFromStore(memoryKey)?.let { profileCache[memoryKey] = it }
    }

    private fun loadProfileFromStore(memoryKey: String): SharedProfile? {
        val raw = store.getString(storageKey(memoryKey)) ?: return null
        return try {
            val json = JSONObject(raw)
            val sampleCount = json.optInt(KEY_SAMPLE_COUNT, 0)
            val misplacedCount = json.optInt(KEY_MISPLACED_COUNT, 0)
            if (sampleCount <= 0 && misplacedCount <= 0) return null
            SharedProfile(
                memoryKey = memoryKey,
                rowDelta = json.optInt(KEY_ROW_DELTA, 0),
                colDelta = json.optInt(KEY_COL_DELTA, 0),
                sourceIndex = json.optInt(KEY_SOURCE_INDEX, 0),
                sampleCount = sampleCount,
                misplacedCount = misplacedCount,
                updatedAtMs = json.optLong(KEY_UPDATED_AT, 0L)
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun persistProfile(profile: SharedProfile) {
        profileCache[profile.memoryKey] = profile
        val json = JSONObject()
            .put(KEY_ROW_DELTA, profile.rowDelta)
            .put(KEY_COL_DELTA, profile.colDelta)
            .put(KEY_SOURCE_INDEX, profile.sourceIndex)
            .put(KEY_SAMPLE_COUNT, profile.sampleCount)
            .put(KEY_MISPLACED_COUNT, profile.misplacedCount)
            .put(KEY_UPDATED_AT, profile.updatedAtMs)
        store.putString(storageKey(profile.memoryKey), json.toString())
    }

    companion object {
        private const val PREFS_NAME = "xepgach_shared_learning"
        private const val KEY_PREFIX = "profile_"
        private const val KEY_ROW_DELTA = "rowDelta"
        private const val KEY_COL_DELTA = "colDelta"
        private const val KEY_SOURCE_INDEX = "sourceIndex"
        private const val KEY_SAMPLE_COUNT = "sampleCount"
        private const val KEY_MISPLACED_COUNT = "misplacedCount"
        private const val KEY_UPDATED_AT = "updatedAtMs"

        private fun storageKey(memoryKey: String): String = "$KEY_PREFIX$memoryKey"
    }
}
