package hieu9779.automate.core.domain.model

/**
 * Result of a text detection/OCR operation.
 * Contains the detected text, its bounding box, and confidence score.
 */
data class TextMatchResult(
    val text: String,
    val bounds: BoundingBox,
    val confidence: Float
)
