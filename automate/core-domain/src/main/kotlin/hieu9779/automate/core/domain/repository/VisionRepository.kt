package hieu9779.automate.core.domain.repository

import android.graphics.Bitmap
import hieu9779.automate.core.domain.model.MatchResult
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.TextMatchResult
import hieu9779.automate.core.domain.model.TextSearchOptions

/**
 * Repository interface for computer vision operations.
 * Uses ScreenshotProvider abstraction to avoid Android Bitmap dependency in domain layer.
 */
interface VisionRepository {
    /**
     * Find a template image in a screenshot.
     * 
     * @param screenshotProvider Provider for the screenshot to search in
     * @param templateProvider Provider for the template image to find
     * @param threshold Minimum confidence threshold (0.0 to 1.0)
     * @return List of match results, empty if no matches found
     */
    suspend fun findTemplate(
        screenshotProvider: ScreenshotProvider,
        templateProvider: ScreenshotProvider,
        threshold: Float
    ): List<MatchResult>

    /**
     * Find text in a screenshot using OCR.
     * 
     * @param screenshotProvider Provider for the screenshot to search in
     * @param text Text to search for
     * @param options Search options (case sensitivity, partial match, etc.)
     * @param region Optional region to limit search area
     * @return List of text match results
     */
    suspend fun findText(
        screenshotProvider: ScreenshotProvider,
        text: String,
        options: TextSearchOptions,
        region: Region? = null
    ): List<TextMatchResult>

    /**
     * Find text in a bitmap using OCR.
     * Avoids the PNG encode/decode round-trip when a Bitmap is already available.
     *
     * @param bitmap The bitmap to search in (caller owns lifecycle)
     * @param text Text to search for
     * @param options Search options (case sensitivity, partial match, etc.)
     * @param region Optional region to limit search area
     * @return List of text match results
     */
    suspend fun findText(
        bitmap: Bitmap,
        text: String,
        options: TextSearchOptions,
        region: Region? = null
    ): List<TextMatchResult>

    /**
     * Read all text from a screenshot using OCR.
     * 
     * @param screenshotProvider Provider for the screenshot to read
     * @param region Optional region to limit reading area
     * @return Extracted text string
     */
    suspend fun readText(
        screenshotProvider: ScreenshotProvider,
        region: Region? = null
    ): String

    /**
     * Read all text from a bitmap using OCR.
     * Avoids the PNG encode/decode round-trip when a Bitmap is already available.
     *
     * @param bitmap The bitmap to read (caller owns lifecycle)
     * @param region Optional region to limit reading area
     * @return Extracted text string
     */
    suspend fun readText(
        bitmap: Bitmap,
        region: Region? = null
    ): String
}
