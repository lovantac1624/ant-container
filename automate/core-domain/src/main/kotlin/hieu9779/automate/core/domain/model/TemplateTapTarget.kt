package hieu9779.automate.core.domain.model

import kotlin.math.roundToInt

/**
 * Pure geometry for TapOnTemplate's tap point.
 *
 * A TapOnTemplate action stores an offset (offsetX/offsetY) relative
 * to the template match centre, authored in the template's NATIVE
 * frame — e.g. the recorder's image mode stores touchPoint −
 * cropCentre for edge-clamped crops, so replay taps the exact
 * recorded point rather than the crop centre.
 *
 * With multi-scale matching, a match can win at a non-native scale:
 * the element (and the template rectangle around the centre) appears
 * at `matchScale` × its native size in the current frame, so the
 * offset must be scaled by the same factor to keep pointing at the
 * corresponding spot inside the element. At scale 1.0 the offset is
 * applied unchanged.
 */
object TemplateTapTarget {

    /** [offset] (native-frame px) expressed in the matched frame. */
    fun scaledOffset(offset: Int, matchScale: Float): Int =
        (offset * matchScale).roundToInt()

    /** Absolute tap point for a match centred at ([centerX], [centerY]). */
    fun point(
        centerX: Int,
        centerY: Int,
        offsetX: Int,
        offsetY: Int,
        matchScale: Float
    ): Pair<Int, Int> =
        (centerX + scaledOffset(offsetX, matchScale)) to (centerY + scaledOffset(offsetY, matchScale))
}
