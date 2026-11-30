package com.xepgach

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure layout math for scaling and positioning XepGach floating controls
 * proportionally inside a resizable VirtualDisplay container.
 */
internal object XepGachFloatingScalePolicy {

    const val REF_CONTAINER_WIDTH_DP = 360f
    const val REF_CONTAINER_HEIGHT_DP = 640f
    const val MIN_SCALE = 0.35f
    const val HARD_MIN_SCALE = 0.25f
    const val MAX_SCALE = 1.0f
    const val MAX_WIDTH_FRACTION = 0.92f
    const val MAX_HEIGHT_FRACTION = 0.90f

    fun computeScale(
        containerWidthPx: Int,
        containerHeightPx: Int,
        density: Float,
        unscaledWidthPx: Int = 0,
        unscaledHeightPx: Int = 0
    ): Float {
        if (containerWidthPx <= 0 || containerHeightPx <= 0 || density <= 0f) {
            return 1f
        }
        val widthDp = containerWidthPx / density
        val heightDp = containerHeightPx / density
        var scale = minOf(widthDp / REF_CONTAINER_WIDTH_DP, heightDp / REF_CONTAINER_HEIGHT_DP)
            .coerceIn(MIN_SCALE, MAX_SCALE)

        if (unscaledWidthPx > 0) {
            val maxFitW = (containerWidthPx * MAX_WIDTH_FRACTION) / unscaledWidthPx.toFloat()
            scale = minOf(scale, maxFitW)
        }
        if (unscaledHeightPx > 0) {
            val maxFitH = (containerHeightPx * MAX_HEIGHT_FRACTION) / unscaledHeightPx.toFloat()
            scale = minOf(scale, maxFitH)
        }
        return scale.coerceIn(HARD_MIN_SCALE, MAX_SCALE)
    }

    fun scaledDimension(unscaledPx: Int, scale: Float): Int {
        if (unscaledPx <= 0) return 0
        return ceil(unscaledPx * scale.coerceIn(HARD_MIN_SCALE, MAX_SCALE)).toInt().coerceAtLeast(1)
    }

    fun clampPosition(posPx: Int, containerSizePx: Int, viewVisualSizePx: Int): Int {
        if (containerSizePx <= 0) return posPx.coerceAtLeast(0)
        val maxPos = (containerSizePx - viewVisualSizePx.coerceAtLeast(0)).coerceAtLeast(0)
        return posPx.coerceIn(0, maxPos)
    }

    fun positionFromAnchor(anchorRatio: Float, containerSizePx: Int, viewVisualSizePx: Int): Int {
        if (containerSizePx <= 0) return 0
        val maxPos = (containerSizePx - viewVisualSizePx.coerceAtLeast(0)).coerceAtLeast(0)
        return (anchorRatio.coerceIn(0f, 1f) * maxPos.toFloat()).roundToInt().coerceIn(0, maxPos)
    }

    fun anchorFromPosition(posPx: Int, containerSizePx: Int, viewVisualSizePx: Int): Float {
        if (containerSizePx <= 0) return 0f
        val maxPos = (containerSizePx - viewVisualSizePx.coerceAtLeast(0)).coerceAtLeast(0)
        if (maxPos <= 0) return 0f
        return (posPx.toFloat() / maxPos.toFloat()).coerceIn(0f, 1f)
    }

    fun scaledMarginPx(baseMarginPx: Int, scale: Float): Int {
        return (baseMarginPx * scale.coerceIn(HARD_MIN_SCALE, MAX_SCALE)).roundToInt().coerceAtLeast(1)
    }
}
