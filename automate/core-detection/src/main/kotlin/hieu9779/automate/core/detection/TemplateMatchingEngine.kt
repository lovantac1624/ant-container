package hieu9779.automate.core.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.DisplayMetrics
import hieu9779.automate.core.detection.cache.TemplateCache
import hieu9779.automate.core.detection.detector.TemplateDetector
import hieu9779.automate.core.detection.model.GrayImage
import hieu9779.automate.core.detection.model.MatchResult
import hieu9779.automate.core.detection.util.BitmapUtils
import hieu9779.automate.core.detection.util.ImageOptimizer
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.ceil
import kotlin.system.measureTimeMillis

/**
 * Template matching engine implementing normalized cross-correlation (TM_CCOEFF_NORMED)
 * via the lightweight native C11 FFT + integral-image vision library.
 */
class TemplateMatchingEngine(
    private val context: Context,
    private val templateCache: TemplateCache,
    private val imageOptimizer: ImageOptimizer,
    private val settingsRepository: SettingsRepository,
    private val analyticsTracker: AnalyticsTracker? = null
) : TemplateDetector {

    private val displayMetrics: DisplayMetrics = context.resources.displayMetrics
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        scope.launch {
            settingsRepository.contrastEnhancementEnabled
                .distinctUntilChanged()
                .collect { enabled ->
                    val cacheSize = templateCache.size()
                    Timber.i("ENHANCE_SETTING: Changed to enabled=$enabled, clearing cache (was $cacheSize items)")
                    templateCache.clear()
                }
        }
    }

    private fun getAdjustedThreshold(baseThreshold: Float): Float {
        val densityDpi = displayMetrics.densityDpi

        val adjustment = when {
            densityDpi >= DisplayMetrics.DENSITY_XXXHIGH -> -0.05f
            densityDpi >= DisplayMetrics.DENSITY_XXHIGH -> -0.03f
            densityDpi >= DisplayMetrics.DENSITY_XHIGH -> 0f
            else -> 0.02f
        }

        val adjustedThreshold = (baseThreshold + adjustment).coerceIn(0.7f, 1.0f)
        Timber.d("THRESHOLD: base=$baseThreshold, densityDpi=$densityDpi, adjustment=$adjustment, final=$adjustedThreshold")
        return adjustedThreshold
    }

    private data class ScaledRoi(val x: Int, val y: Int, val width: Int, val height: Int)

    private fun computeScaledRoi(
        sourceBitmap: Bitmap,
        optimized: GrayImage,
        scaleFactor: Float,
        roi: Region?
    ): ScaledRoi? {
        if (roi == null) {
            return ScaledRoi(0, 0, optimized.width, optimized.height)
        }

        val scaledX = (roi.x * scaleFactor).toInt().coerceAtLeast(0)
        val scaledY = (roi.y * scaleFactor).toInt().coerceAtLeast(0)
        val maxW = optimized.width - scaledX
        val maxH = optimized.height - scaledY

        val roiRightEdge = roi.x + roi.width
        val roiBotEdge = roi.y + roi.height

        val scaledW = if (roiRightEdge >= sourceBitmap.width - 2) {
            maxW
        } else {
            ceil(roi.width * scaleFactor).toInt().coerceIn(1, maxW)
        }

        val scaledH = if (roiBotEdge >= sourceBitmap.height - 2) {
            maxH
        } else {
            ceil(roi.height * scaleFactor).toInt().coerceIn(1, maxH)
        }

        if (scaledW <= 0 || scaledH <= 0 || scaledX >= optimized.width || scaledY >= optimized.height) {
            Timber.w(
                "ROI invalid after scaling: ($scaledX, $scaledY) ${scaledW}x${scaledH}, source: ${optimized.width}x${optimized.height}"
            )
            return null
        }

        return ScaledRoi(scaledX, scaledY, scaledW, scaledH)
    }

    private fun prepareTemplateImage(
        templateImage: Bitmap,
        templateId: String?,
        useEnhancement: Boolean,
        scaleFactor: Float
    ): GrayImage {
        val originalGray = if (templateId != null) {
            val cached = templateCache.get(templateId)
            if (cached != null) {
                Timber.d("TEMPLATE: Using cached template for id=$templateId")
                cached
            } else {
                Timber.d("TEMPLATE: Processing new template id=$templateId with enhance=$useEnhancement, blur=true")
                BitmapUtils.toGrayscaleImage(
                    bitmap = templateImage,
                    applyEnhancement = useEnhancement,
                    applyBlur = true
                ).also {
                    templateCache.put(templateId, it)
                }
            }
        } else {
            BitmapUtils.toGrayscaleImage(
                bitmap = templateImage,
                applyEnhancement = useEnhancement,
                applyBlur = true
            )
        }

        return imageOptimizer.resizeTemplate(originalGray, scaleFactor)
    }

    override suspend fun matchTemplate(
        sourceImage: Bitmap,
        templateImage: Bitmap,
        templateId: String?,
        threshold: Float,
        roi: Region?
    ): MatchResult = withContext(Dispatchers.Default) {
        val adjustedThreshold = getAdjustedThreshold(threshold)
        val useEnhancement = settingsRepository.contrastEnhancementEnabled.first()

        try {
            var matchResult = MatchResult.notFound()

            val matchTime = measureTimeMillis {
                val sourceOptimization = imageOptimizer.optimizeScreenCapture(
                    bitmap = sourceImage,
                    applyCLAHE = useEnhancement,
                    applyBlur = true
                )
                val optimizedSource = sourceOptimization.image
                val scaleFactor = sourceOptimization.scaleFactor

                val scaledRoi = computeScaledRoi(sourceImage, optimizedSource, scaleFactor, roi)
                    ?: return@measureTimeMillis

                val tplGray = prepareTemplateImage(templateImage, templateId, useEnhancement, scaleFactor)

                if (tplGray.width > scaledRoi.width || tplGray.height > scaledRoi.height) {
                    Timber.w(
                        "Template larger than search area (after scaling): Search ${scaledRoi.width}x${scaledRoi.height}, Template ${tplGray.width}x${tplGray.height}"
                    )
                    return@measureTimeMillis
                }

                val best = NativeVision.matchTemplateBest(
                    src = optimizedSource,
                    roiX = scaledRoi.x,
                    roiY = scaledRoi.y,
                    roiW = scaledRoi.width,
                    roiH = scaledRoi.height,
                    tpl = tplGray
                ) ?: return@measureTimeMillis

                Timber.i(
                    "MATCH: confidence=%.3f, threshold=%.3f, enhancement=$useEnhancement, templateId=$templateId",
                    best.confidence,
                    adjustedThreshold
                )

                if (best.confidence >= adjustedThreshold) {
                    val scaledCenterX = best.x + tplGray.width / 2.0
                    val scaledCenterY = best.y + tplGray.height / 2.0

                    val roiOffsetX = roi?.x ?: 0
                    val roiOffsetY = roi?.y ?: 0

                    val centerX = (scaledCenterX / scaleFactor).toInt() + roiOffsetX
                    val centerY = (scaledCenterY / scaleFactor).toInt() + roiOffsetY

                    matchResult = MatchResult(
                        found = true,
                        confidence = best.confidence,
                        centerX = centerX,
                        centerY = centerY,
                        boundingBox = Rect(
                            centerX - templateImage.width / 2,
                            centerY - templateImage.height / 2,
                            centerX + templateImage.width / 2,
                            centerY + templateImage.height / 2
                        )
                    )
                } else {
                    // Miss: keep the peak score in the result so callers
                    // can log `best=` — the single most diagnostic number
                    // for a failed search (near-miss vs totally absent).
                    // Consumers gate on `found`, so this changes no
                    // behaviour; previously the score was discarded here.
                    matchResult = MatchResult(found = false, confidence = best.confidence)
                }
            }

            Timber.d("Match template finished in ${matchTime}ms. Found: ${matchResult.found} (${matchResult.confidence})")

            if (System.currentTimeMillis() % 10 == 0L) {
                analyticsTracker?.logEvent(
                    AnalyticsEvents.DETECTION_PERFORMANCE,
                    mapOf(
                        AnalyticsParams.METHOD to "template",
                        AnalyticsParams.DURATION_MS to matchTime,
                        AnalyticsParams.SUCCESS to matchResult.found,
                        AnalyticsParams.CONFIDENCE to matchResult.confidence,
                        AnalyticsParams.RESOLUTION to "${sourceImage.width}x${sourceImage.height}"
                    )
                )
            }

            matchResult
        } catch (e: Exception) {
            Timber.e(e, "Error matching template")
            MatchResult.notFound()
        }
    }

    override suspend fun matchAllTemplates(
        sourceImage: Bitmap,
        templateImage: Bitmap,
        templateId: String?,
        threshold: Float,
        roi: Region?,
        maxResults: Int,
        minDistance: Int
    ): List<MatchResult> = withContext(Dispatchers.Default) {
        val adjustedThreshold = getAdjustedThreshold(threshold)
        val useEnhancement = settingsRepository.contrastEnhancementEnabled.first()

        try {
            val results = mutableListOf<MatchResult>()

            val matchTime = measureTimeMillis {
                val sourceOptimization = imageOptimizer.optimizeScreenCapture(
                    bitmap = sourceImage,
                    applyCLAHE = useEnhancement,
                    applyBlur = true
                )
                val optimizedSource = sourceOptimization.image
                val scaleFactor = sourceOptimization.scaleFactor

                val scaledRoi = computeScaledRoi(sourceImage, optimizedSource, scaleFactor, roi)
                    ?: return@measureTimeMillis

                val tplGray = prepareTemplateImage(templateImage, templateId, useEnhancement, scaleFactor)

                if (tplGray.width > scaledRoi.width || tplGray.height > scaledRoi.height) {
                    Timber.w("MATCH_ALL: Template larger than search area")
                    return@measureTimeMillis
                }

                val blankRadiusX = (tplGray.width / 2 + (minDistance * scaleFactor).toInt()).coerceAtLeast(1)
                val blankRadiusY = (tplGray.height / 2 + (minDistance * scaleFactor).toInt()).coerceAtLeast(1)

                val matches = NativeVision.matchTemplateAll(
                    src = optimizedSource,
                    roiX = scaledRoi.x,
                    roiY = scaledRoi.y,
                    roiW = scaledRoi.width,
                    roiH = scaledRoi.height,
                    tpl = tplGray,
                    threshold = adjustedThreshold,
                    maxResults = maxResults,
                    blankRadiusX = blankRadiusX,
                    blankRadiusY = blankRadiusY
                )

                val roiOffsetX = roi?.x ?: 0
                val roiOffsetY = roi?.y ?: 0

                for (match in matches) {
                    val scaledCenterX = match.x + tplGray.width / 2.0
                    val scaledCenterY = match.y + tplGray.height / 2.0
                    val centerX = (scaledCenterX / scaleFactor).toInt() + roiOffsetX
                    val centerY = (scaledCenterY / scaleFactor).toInt() + roiOffsetY

                    results.add(
                        MatchResult(
                            found = true,
                            confidence = match.confidence,
                            centerX = centerX,
                            centerY = centerY,
                            boundingBox = Rect(
                                centerX - templateImage.width / 2,
                                centerY - templateImage.height / 2,
                                centerX + templateImage.width / 2,
                                centerY + templateImage.height / 2
                            )
                        )
                    )
                }
            }

            Timber.i("MATCH_ALL: Finished in ${matchTime}ms. Found ${results.size} matches")
            results
        } catch (e: Exception) {
            Timber.e(e, "Error in matchAllTemplates")
            emptyList()
        }
    }
}
