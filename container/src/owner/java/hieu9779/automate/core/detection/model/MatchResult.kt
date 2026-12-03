package hieu9779.automate.core.detection.model

import android.graphics.Rect

data class MatchResult(
    val found: Boolean,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val confidence: Float = 0f,
    val boundingBox: Rect? = null
) {
    companion object {
        fun notFound() = MatchResult(found = false)
        
        fun found(
            centerX: Int,
            centerY: Int,
            confidence: Float,
            boundingBox: Rect
        ) = MatchResult(
            found = true,
            centerX = centerX,
            centerY = centerY,
            confidence = confidence,
            boundingBox = boundingBox
        )
    }
}
