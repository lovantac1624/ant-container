package hieu9779.automate.core.detection.model

/**
 * Lightweight 8-bit single-channel grayscale image replacing OpenCV Mat.
 * Backed by a managed ByteArray so native memory leaks cannot occur.
 */
class GrayImage(
    val width: Int,
    val height: Int,
    val data: ByteArray
) {
    init {
        require(width > 0 && height > 0) { "Invalid GrayImage dimensions: ${width}x${height}" }
        require(data.size == width * height) {
            "GrayImage buffer size ${data.size} != ${width}x${height}"
        }
    }

    fun copy(): GrayImage = GrayImage(width, height, data.copyOf())
}
