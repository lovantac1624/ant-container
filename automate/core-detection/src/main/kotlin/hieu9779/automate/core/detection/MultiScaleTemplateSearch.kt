package hieu9779.automate.core.detection

import hieu9779.automate.core.detection.model.GrayImage
import timber.log.Timber

/**
 * Multi-scale best-match search over grayscale images.
 *
 * Semantics (see [TemplateScalePlan] for the why):
 *  - FAST PATH: scale 1.0 is tried first; if it scores at or above
 *    [threshold] the search stops and returns that result untouched —
 *    byte-for-byte the pre-multi-scale behaviour for native templates.
 *  - MISS PATH: on a 1.0 miss (or when 1.0 is unusable, e.g. the
 *    template is larger than the search area), every remaining
 *    candidate scale is tried and the BEST-scoring result across all
 *    tried scales wins, hit or miss. A miss therefore still reports
 *    the peak score across scales (and the scale that produced it) —
 *    the number the `AutoMateVD detect … best=` log lines print.
 *
 * Cost: a hit at 1.0 costs exactly one matcher call, as before. A
 * miss costs one call per candidate scale (≤ 10). Each scale's
 * template is resized at most once per search call; scaled templates
 * are not cached across calls (pollers re-capture every attempt
 * anyway, and the optimizer scale factor can differ per capture).
 *
 * Pure over [GrayImage] / [NativeVision] so it is JVM-testable with
 * synthetic images (NativeVision falls back to its Kotlin matcher
 * when the native library is absent).
 */
object MultiScaleTemplateSearch {

    /**
     * Outcome of a multi-scale search.
     *
     * [best] is null when NO tried scale produced a score at all
     * (every scale unusable, or the matcher refused every scale) —
     * callers map that to the historical no-score not-found result.
     * [template] is the scaled template that produced [best], in
     * search-space pixels; its dimensions define the match rectangle.
     */
    data class Outcome(
        val best: NativeVision.RawMatch?,
        val scale: Float,
        val template: GrayImage?
    ) {
        val scored: Boolean get() = best != null
    }

    fun searchBest(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        template: GrayImage,
        threshold: Float
    ): Outcome {
        val candidates = TemplateScalePlan.candidates(template.width, template.height, roiW, roiH)
        if (candidates.isEmpty()) {
            Timber.w(
                "MSCALE: no usable scale for template ${template.width}x${template.height} " +
                    "in search area ${roiW}x${roiH}"
            )
            return Outcome(best = null, scale = TemplateScalePlan.NATIVE_SCALE, template = null)
        }

        var bestMatch: NativeVision.RawMatch? = null
        var bestScale = TemplateScalePlan.NATIVE_SCALE
        var bestTemplate: GrayImage? = null

        for (candidate in candidates) {
            val scaledTemplate = if (candidate.scale == TemplateScalePlan.NATIVE_SCALE) {
                template
            } else {
                NativeVision.resizeGrayscale(template, candidate.width, candidate.height)
            }
            val match = NativeVision.matchTemplateBest(
                src = src,
                roiX = roiX,
                roiY = roiY,
                roiW = roiW,
                roiH = roiH,
                tpl = scaledTemplate
            ) ?: continue

            if (bestMatch == null || match.confidence > bestMatch.confidence) {
                bestMatch = match
                bestScale = candidate.scale
                bestTemplate = scaledTemplate
            }

            // Fast path: a native-scale hit ends the search here,
            // exactly as the single-scale engine behaved.
            if (candidate.scale == TemplateScalePlan.NATIVE_SCALE && match.confidence >= threshold) {
                break
            }
        }

        if (bestScale != TemplateScalePlan.NATIVE_SCALE) {
            Timber.i(
                "MSCALE: best scale=%.2f confidence=%.3f (template %dx%d -> %dx%d)",
                bestScale,
                bestMatch?.confidence ?: 0f,
                template.width,
                template.height,
                bestTemplate?.width ?: 0,
                bestTemplate?.height ?: 0
            )
        }

        return Outcome(best = bestMatch, scale = bestScale, template = bestTemplate)
    }
}
