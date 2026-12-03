package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

/**
 * Pure Kotlin data class representing a rectangular bounding box.
 * This replaces android.graphics.Rect to keep the domain layer free of Android dependencies.
 * 
 * Uses left/top/right/bottom coordinates (same as android.graphics.Rect).
 */
@Serializable
data class BoundingBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    /**
     * Width of the bounding box.
     */
    val width: Int
        get() = right - left

    /**
     * Height of the bounding box.
     */
    val height: Int
        get() = bottom - top

    /**
     * X coordinate of the center point.
     */
    val centerX: Int
        get() = (left + right) / 2

    /**
     * Y coordinate of the center point.
     */
    val centerY: Int
        get() = (top + bottom) / 2

    /**
     * Check if the bounding box contains a point.
     */
    fun contains(x: Int, y: Int): Boolean {
        return x >= left && x < right && y >= top && y < bottom
    }

    /**
     * Check if this bounding box intersects with another.
     */
    fun intersects(other: BoundingBox): Boolean {
        return left < other.right && right > other.left &&
                top < other.bottom && bottom > other.top
    }

    /**
     * Check if this bounding box is empty (has no area).
     */
    fun isEmpty(): Boolean {
        return left >= right || top >= bottom
    }

    companion object {
        /**
         * Create an empty bounding box.
         */
        val EMPTY = BoundingBox(0, 0, 0, 0)

        /**
         * Create a bounding box from x, y, width, height.
         */
        fun fromXYWH(x: Int, y: Int, width: Int, height: Int): BoundingBox {
            return BoundingBox(x, y, x + width, y + height)
        }
    }
}
