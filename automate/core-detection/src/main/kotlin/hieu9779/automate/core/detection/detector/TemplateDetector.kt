package hieu9779.automate.core.detection.detector

import android.graphics.Bitmap
import hieu9779.automate.core.detection.model.MatchResult
import hieu9779.automate.core.domain.model.Region

interface TemplateDetector {
    /**
     * Match template image against source image.
     *
     * Multi-scale: scale 1.0 is tried first and a hit returns exactly
     * the native-scale result; on a miss, additional template scales
     * are swept (see TemplateScalePlan) and the best score across
     * scales wins. The returned MatchResult carries the winning
     * `scale` (also on a miss, where it is the scale of the peak
     * score) so callers can scale stored within-template offsets.
     *
     * @param sourceImage The screen capture to search in
     * @param templateImage The template to find
     * @param threshold Match confidence threshold (0.0-1.0, default 0.8)
     * @param roi Optional region of interest to search within
     * @return MatchResult with found status and coordinates
     */
    suspend fun matchTemplate(
        sourceImage: Bitmap,
        templateImage: Bitmap,
        templateId: String? = null,
        threshold: Float = 0.8f,
        roi: Region? = null
    ): MatchResult

    /**
     * Find ALL occurrences of a template in the source image using NMS.
     *
     * Multi-scale: a single winning scale is chosen via the best-match
     * sweep (same rules as [matchTemplate]) and all occurrences are
     * found at that scale only; every returned MatchResult carries it.
     *
     * @param sourceImage The screen capture to search in
     * @param templateImage The template to find
     * @param templateId Optional template ID for caching
     * @param threshold Match confidence threshold (0.0-1.0, default 0.8)
     * @param roi Optional region of interest to search within
     * @param maxResults Maximum number of matches to return
     * @param minDistance Minimum pixel distance between matches (NMS suppression radius)
     * @return List of MatchResult for all found matches
     */
    suspend fun matchAllTemplates(
        sourceImage: Bitmap,
        templateImage: Bitmap,
        templateId: String? = null,
        threshold: Float = 0.8f,
        roi: Region? = null,
        maxResults: Int = 50,
        minDistance: Int = 10
    ): List<MatchResult>
}
