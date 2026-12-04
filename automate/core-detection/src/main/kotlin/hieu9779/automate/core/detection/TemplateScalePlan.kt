package hieu9779.automate.core.detection

/**
 * Pure scale plan for multi-scale template matching.
 *
 * Why this exists: templates are usually captured on the device the
 * macro was authored on. Macros migrated from another emulator /
 * device (e.g. LDPlayer at 1080×2400) carry templates rendered ~1.5×
 * larger than the same element on a 720×1600 virtual display, and
 * normalized cross-correlation is scale-sensitive: at scale 1.0 such a
 * template either scores far below threshold (field log: best=0.57 vs
 * threshold 0.80) or is larger than the search frame entirely and
 * produces no score at all (field log: best=n/a). Trying a small set
 * of additional template scales on a 1.0 miss rescues those macros
 * without touching the field-proven native-scale path.
 *
 * All dimensions here are in the SEARCH space (the optimized source
 * image the matcher actually runs on); a candidate's scale is the
 * template's appearance scale relative to that space: the winning
 * scale is (size the element appears at) / (native template size).
 */
object TemplateScalePlan {

    /** The native appearance scale — always tried first. */
    const val NATIVE_SCALE = 1.0f

    /**
     * A scaled template smaller than this on either axis carries too
     * little structure for a trustworthy NCC score (and the native
     * matcher degenerates), so such scales are skipped.
     */
    const val MIN_SCALED_DIM_PX = 8

    /**
     * Fallback scales tried, in order, only when scale 1.0 misses.
     *
     * Order rationale: migrated templates are almost always LARGER
     * than the element on the current (smaller) screen, so downscales
     * come first, most common migration ratios first:
     *  - 0.67 ≈ 1080→720 (LDPlayer / phone FHD+ macros on the 720-wide VD)
     *  - 0.80 = 900→720 (LDPlayer 900×1600 preset)
     *  - 0.75 = 960→720 / 1440→1080 class ratios
     *  - 0.50 = 1440→720 (QHD captures)
     * Upscales follow (macros authored on a smaller screen than the
     * target): 1.25, 1.5 (720→1080), 1.33 ≈ 540→720 / 720→960.
     * Near-native refinements 0.9 / 1.1 go last: they are the least
     * likely to turn a miss into a hit and the most ambiguous.
     */
    val FALLBACK_SCALES: List<Float> = listOf(
        0.67f, 0.80f, 0.75f, 0.50f,
        1.25f, 1.50f, 1.33f,
        0.90f, 1.10f
    )

    /** One scale to try: its factor and the template size it produces. */
    data class Candidate(
        val scale: Float,
        val width: Int,
        val height: Int
    )

    /** Pixel size of a [nativeDim]-sized axis rendered at [scale]. */
    fun scaledDim(nativeDim: Int, scale: Float): Int =
        (nativeDim * scale).toInt().coerceAtLeast(1)

    /**
     * Whether a template of [width]×[height] can be searched inside a
     * [searchWidth]×[searchHeight] area: big enough to be meaningful,
     * small enough to fit.
     */
    fun isUsable(width: Int, height: Int, searchWidth: Int, searchHeight: Int): Boolean =
        width >= MIN_SCALED_DIM_PX && height >= MIN_SCALED_DIM_PX &&
            width <= searchWidth && height <= searchHeight

    /**
     * Ordered candidates for a template of [templateWidth]×[templateHeight]
     * (search-space pixels at scale 1.0) inside a
     * [searchWidth]×[searchHeight] area.
     *
     * Scale 1.0 is always first when usable. Scales that are unusable
     * (too small / larger than the search area) are skipped — this is
     * what makes an oversized-at-1.0 template findable at a downscale.
     * Scales producing identical pixel dimensions are de-duplicated,
     * keeping the earlier (higher-priority) scale.
     */
    fun candidates(
        templateWidth: Int,
        templateHeight: Int,
        searchWidth: Int,
        searchHeight: Int
    ): List<Candidate> {
        val result = ArrayList<Candidate>(FALLBACK_SCALES.size + 1)
        val seenDims = HashSet<Long>()
        for (scale in listOf(NATIVE_SCALE) + FALLBACK_SCALES) {
            val w = scaledDim(templateWidth, scale)
            val h = scaledDim(templateHeight, scale)
            if (!isUsable(w, h, searchWidth, searchHeight)) continue
            val key = (w.toLong() shl 32) or (h.toLong() and 0xFFFF_FFFFL)
            if (!seenDims.add(key)) continue
            result.add(Candidate(scale, w, h))
        }
        return result
    }
}
