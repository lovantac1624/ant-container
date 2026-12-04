package hieu9779.automate.core.detection.model

import android.graphics.Rect

data class MatchResult(
    val found: Boolean,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val confidence: Float = 0f,
    val boundingBox: Rect? = null,
    /**
     * Appearance scale of the winning match: the factor the template
     * had to be resized by (relative to its native size) to match the
     * frame — 1.0 for native-scale templates. On a miss, this is the
     * scale that produced the peak [confidence] score across all tried
     * scales (1.0 when no scale produced a score). Consumers that
     * apply a stored within-template offset (TapOnTemplate offsetX/Y)
     * must multiply that offset by this factor.
     */
    val scale: Float = 1.0f
) {
    companion object {
        fun notFound() = MatchResult(found = false)

        fun found(
            centerX: Int,
            centerY: Int,
            confidence: Float,
            boundingBox: Rect,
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
