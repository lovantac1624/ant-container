package hieu9779.automate.core.detection.model

/**
 * Search region of interest. Lifted from AutoMate's core-domain model
 * (x, y, width, height in source-image pixels), minus the serialization
 * annotation so the vision core stays dependency-free.
 */
data class Region(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)
