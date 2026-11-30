package com.xepgach.learning

import kotlin.math.roundToInt

/**
 * Creates a coarse, privacy-preserving device/layout bucket.
 *
 * The bucket is intentionally approximate. It helps a device prefer candidates
 * learned on a similar display while still allowing cross-bucket trials when no
 * same-bucket candidate exists.
 */
object DeviceBucketPolicy {
    fun bucket(widthPx: Int, heightPx: Int, densityDpi: Int): String {
        val safeWidth = widthPx.coerceAtLeast(1)
        val safeHeight = heightPx.coerceAtLeast(1)
        val shortPx = minOf(safeWidth, safeHeight)
        val longPx = maxOf(safeWidth, safeHeight)
        val safeDpi = densityDpi.coerceAtLeast(120)

        val aspectTimes100 = (longPx.toDouble() * 100.0 / shortPx.toDouble()).roundToInt()
        val aspectBucket = ((aspectTimes100 / 5.0).roundToInt() * 5).coerceIn(100, 400)
        val dpiBucket = ((safeDpi / 80.0).roundToInt() * 80).coerceIn(160, 960)
        val shortDp = shortPx * 160.0 / safeDpi
        val sizeBucket = when {
            shortDp < 480.0 -> "S"
            shortDp < 720.0 -> "M"
            else -> "L"
        }
        return "ar${aspectBucket}_dpi${dpiBucket}_$sizeBucket"
    }
}
