package hieu9779.automate.core.detection.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import hieu9779.automate.core.detection.TemplateMatchingEngine
import hieu9779.automate.core.detection.TextRecognitionEngine
import hieu9779.automate.core.domain.model.BoundingBox
import hieu9779.automate.core.domain.model.MatchResult
import hieu9779.automate.core.domain.model.TextMatchResult
import hieu9779.automate.core.domain.model.TextSearchOptions
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import hieu9779.automate.core.domain.repository.VisionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.text.Normalizer

/**
 * Extension function to convert android.graphics.Rect to domain BoundingBox.
 */
fun Rect.toBoundingBox(): BoundingBox = BoundingBox(left, top, right, bottom)

/**
 * Extension function to convert domain BoundingBox to android.graphics.Rect.
 */
fun BoundingBox.toRect(): Rect = Rect(left, top, right, bottom)

class VisionRepositoryImpl(
    private val templateMatchingEngine: TemplateMatchingEngine,
    private val textRecognitionEngine: TextRecognitionEngine
) : VisionRepository {

    /**
     * Helper to decode ByteArray to Bitmap.
     */
    private fun decodeScreenshot(bytes: ByteArray?): Bitmap? {
        if (bytes == null) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    override suspend fun findTemplate(
        screenshotProvider: ScreenshotProvider,
        templateProvider: ScreenshotProvider,
        threshold: Float
    ): List<MatchResult> = withContext(Dispatchers.Default) {
        val screenshotBytes = screenshotProvider.capture()
        val templateBytes = templateProvider.capture()
        
        val bitmap = decodeScreenshot(screenshotBytes)
        val template = decodeScreenshot(templateBytes)
        
        if (bitmap == null || template == null) {
            bitmap?.recycle()
            template?.recycle()
            return@withContext emptyList()
        }
        
        try {
            val result = templateMatchingEngine.matchTemplate(
                sourceImage = bitmap,
                templateImage = template,
                templateId = null,
                threshold = threshold,
                roi = null
            )
            
            if (result.found) {
                listOf(
                    MatchResult(
                        found = true,
                        centerX = result.centerX,
                        centerY = result.centerY,
                        confidence = result.confidence,
                        boundingBox = result.boundingBox?.toBoundingBox(),
                        scale = result.scale
                    )
                )
            } else {
                emptyList()
            }
        } finally {
            bitmap.recycle()
            template.recycle()
        }
    }

    override suspend fun findText(
        screenshotProvider: ScreenshotProvider,
        text: String,
        options: TextSearchOptions,
        region: hieu9779.automate.core.domain.model.Region?
    ): List<TextMatchResult> = withContext(Dispatchers.Default) {
        val screenshotBytes = screenshotProvider.capture()
        val bitmap = decodeScreenshot(screenshotBytes)
            ?: return@withContext emptyList()
        
        try {
            findTextInternal(bitmap, text, options, region)
        } finally {
            bitmap.recycle()
        }
    }

    override suspend fun findText(
        bitmap: Bitmap,
        text: String,
        options: TextSearchOptions,
        region: hieu9779.automate.core.domain.model.Region?
    ): List<TextMatchResult> = withContext(Dispatchers.Default) {
        // Caller owns bitmap lifecycle — do not recycle here
        findTextInternal(bitmap, text, options, region)
    }
    
    /**
     * Internal implementation for findText that works with Bitmap directly.
     * Allows reuse when we already have a Bitmap.
     */
    private suspend fun findTextInternal(
        bitmap: Bitmap,
        text: String,
        options: TextSearchOptions,
        region: hieu9779.automate.core.domain.model.Region?
    ): List<TextMatchResult> {
        // Optimization: Crop the bitmap if a region is specified to speed up ML Kit processing
        val (processedBitmap, offsetX, offsetY) = if (region != null) {
            val cropRect = Rect(region.x, region.y, region.x + region.width, region.y + region.height)
            // Ensure crop is within bitmap bounds
            if (cropRect.intersect(0, 0, bitmap.width, bitmap.height)) {
                val cropped = Bitmap.createBitmap(bitmap, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
                Triple(cropped, cropRect.left, cropRect.top)
            } else {
                // Region is completely outside bitmap
                return emptyList()
            }
        } else {
            Triple(bitmap, 0, 0)
        }

        val mlText = try {
            textRecognitionEngine.process(processedBitmap)
        } finally {
            // Important: Recycle the cropped bitmap if it's a new instance to prevent memory leaks
            if (processedBitmap != bitmap) {
                processedBitmap.recycle()
            }
        }

        val results = mutableListOf<TextMatchResult>()

        Timber.d("OCR Search: Looking for '$text' in ${mlText.textBlocks.size} blocks (options: caseSensitive=${options.caseSensitive}, ignoreDiacritics=${options.ignoreDiacritics})")
        
        for (block in mlText.textBlocks) {
            for (line in block.lines) {
                val lineScore = calculateMatchScore(line.text, text, options)
                Timber.d("OCR Match: line='${line.text}' vs target='$text' -> score=$lineScore")
                if (lineScore > 0f) {
                    line.boundingBox?.let { box ->
                        // Offset back to original screen coordinates
                        val originalBox = Rect(box)
                        originalBox.offset(offsetX, offsetY)
                        
                        results.add(TextMatchResult(line.text, originalBox.toBoundingBox(), lineScore))
                    }
                }
                
                for (element in line.elements) {
                    val elementScore = calculateMatchScore(element.text, text, options)
                    if (elementScore > 0f) {
                        Timber.d("OCR Match: element='${element.text}' vs target='$text' -> score=$elementScore (MATCHED)")
                        element.boundingBox?.let { box ->
                            // Offset back to original screen coordinates
                            val originalBox = Rect(box)
                            originalBox.offset(offsetX, offsetY)
                            
                            results.add(TextMatchResult(element.text, originalBox.toBoundingBox(), elementScore))
                        }
                    }
                }
            }
        }
        
        Timber.i("OCR Search Result: Found ${results.size} matches for '$text'")
        if (results.isEmpty() && mlText.text.isNotEmpty()) {
            Timber.w("OCR Search: No match found. Full OCR text: '${mlText.text.take(500)}${if (mlText.text.length > 500) "..." else ""}'")
        }
        if (results.isNotEmpty()) {
            // Log full OCR text when matches found too (debugging coordinate issues)
            Timber.i("OCR Search: Full OCR text: '${mlText.text.take(500)}${if (mlText.text.length > 500) "..." else ""}'")
            results.forEachIndexed { i, r ->
                Timber.i("OCR Search: Match[$i]: text='${r.text}' score=${r.confidence} bounds=(${r.bounds.left},${r.bounds.top})-(${r.bounds.right},${r.bounds.bottom}) center=(${r.bounds.centerX},${r.bounds.centerY})")
            }
        }
        
        // Sort by confidence (score) descending, so best match is first
        return results.sortedByDescending { it.confidence }
    }

    override suspend fun readText(
        screenshotProvider: ScreenshotProvider,
        region: hieu9779.automate.core.domain.model.Region?
    ): String = withContext(Dispatchers.Default) {
        val screenshotBytes = screenshotProvider.capture()
        val bitmap = decodeScreenshot(screenshotBytes)
            ?: return@withContext ""
        
        try {
            readTextInternal(bitmap, region)
        } finally {
            bitmap.recycle()
        }
    }

    override suspend fun readText(
        bitmap: Bitmap,
        region: hieu9779.automate.core.domain.model.Region?
    ): String = withContext(Dispatchers.Default) {
        // Caller owns bitmap lifecycle — do not recycle here
        readTextInternal(bitmap, region)
    }
    
    /**
     * Internal implementation for readText that works with Bitmap directly.
     */
    private suspend fun readTextInternal(
        bitmap: Bitmap,
        region: hieu9779.automate.core.domain.model.Region?
    ): String {
        // Optimization: Crop the bitmap if a region is specified
        val processedBitmap = if (region != null) {
            val cropRect = Rect(region.x, region.y, region.x + region.width, region.y + region.height)
            if (cropRect.intersect(0, 0, bitmap.width, bitmap.height)) {
                Bitmap.createBitmap(bitmap, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
            } else {
                return ""
            }
        } else {
            bitmap
        }

        val mlText = try {
            textRecognitionEngine.process(processedBitmap)
        } finally {
            if (processedBitmap != bitmap) {
                processedBitmap.recycle()
            }
        }
        
        return mlText.text
    }

    private fun calculateMatchScore(found: String, target: String, options: TextSearchOptions): Float {
        var t = if (options.caseSensitive) target else target.lowercase()
        var f = if (options.caseSensitive) found else found.lowercase()
        
        if (options.ignoreDiacritics) {
            t = removeAccents(t)
            f = removeAccents(f)
        }
        
        if (options.exactMatch) {
            return if (f == t) 1.0f else 0.0f
        }

        return when {
            f == t -> 1.0f // Exact match
            // Check for whole word match (e.g. "Battery" in "Battery Saver")
            f.split(Regex("[\\s\\p{Punct}]+")).any { it == t } -> 0.9f
            f.startsWith(t) -> 0.8f // Starts with
            f.contains(t) -> 0.6f // Contains
            else -> 0.0f
        }
    }
    
    private fun removeAccents(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[đĐ]"), "d") // Handle Vietnamese specific 'đ'
    }
}
