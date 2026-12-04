package hieu9779.automate.core.domain.util

import hieu9779.automate.core.domain.model.Coordinate
import hieu9779.automate.core.domain.model.Region
import kotlin.math.abs

/**
 * Pure (JVM-testable) color matching used by the FindColor action and the
 * ColorVisible condition.
 *
 * Colors are packed ARGB ints (alpha ignored). A pixel matches the target
 * when EVERY RGB channel differs by at most [tolerance] (per-channel
 * absolute difference, 0-255).
 */
object ColorMatching {

    /** Parse "#RRGGBB" / "RRGGBB" / "#AARRGGBB" into (r, g, b), or null. */
    fun parseHexColor(hex: String): Triple<Int, Int, Int>? {
        val cleaned = hex.trim().removePrefix("#")
        val rgb = when (cleaned.length) {
            6 -> cleaned
            8 -> cleaned.substring(2) // drop alpha
            else -> return null
        }
        val value = rgb.toIntOrNull(16) ?: return null
        return Triple((value shr 16) and 0xFF, (value shr 8) and 0xFF, value and 0xFF)
    }

    fun channelsMatch(pixelArgb: Int, target: Triple<Int, Int, Int>, tolerance: Int): Boolean {
        val t = tolerance.coerceIn(0, 255)
        val r = (pixelArgb shr 16) and 0xFF
        val g = (pixelArgb shr 8) and 0xFF
        val b = pixelArgb and 0xFF
        return abs(r - target.first) <= t &&
            abs(g - target.second) <= t &&
            abs(b - target.third) <= t
    }

    /**
     * Scan [pixels] (row-major, [width] x [height]) in reading order and
     * return the first matching coordinate, optionally restricted to
     * [region] (clamped to the image bounds). Null when nothing matches.
     */
    fun findFirstMatch(
        pixels: IntArray,
        width: Int,
        height: Int,
        target: Triple<Int, Int, Int>,
        tolerance: Int,
        region: Region? = null
    ): Coordinate? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val x0 = (region?.x ?: 0).coerceIn(0, width - 1)
        val y0 = (region?.y ?: 0).coerceIn(0, height - 1)
        val x1 = if (region == null) width else (region.x + region.width).coerceIn(x0 + 1, width)
        val y1 = if (region == null) height else (region.y + region.height).coerceIn(y0 + 1, height)
        for (y in y0 until y1) {
            val rowOffset = y * width
            for (x in x0 until x1) {
                if (channelsMatch(pixels[rowOffset + x], target, tolerance)) {
                    return Coordinate(x, y)
                }
            }
        }
        return null
    }
}
