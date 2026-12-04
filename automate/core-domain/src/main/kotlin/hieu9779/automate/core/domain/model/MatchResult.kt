package hieu9779.automate.core.domain.model

/**
 * Result of a template matching operation.
 * Contains match status, location, confidence, and bounding box.
 */
data class MatchResult(
    val found: Boolean,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val confidence: Float = 0f,
    val boundingBox: BoundingBox? = null,
    /** Appearance scale of the winning match (see detection MatchResult). */
    val scale: Float = 1.0f
) {
    companion object {
        /**
         * Create a not-found result.
         */
        fun notFound() = MatchResult(found = false)

        /**
         * Create a found result with location and confidence.
         */
        fun found(
            centerX: Int,
            centerY: Int,
            confidence: Float,
            boundingBox: BoundingBox,
            scale: Float = 1.0f
        ) = MatchResult(
            found = true,
            centerX = centerX,
            centerY = centerY,
            confidence = confidence,
            boundingBox = boundingBox,
            scale = scale
        )
    }
}
