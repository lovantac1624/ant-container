package hieu9779.automate.core.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import hieu9779.automate.core.data.local.dao.ExecutionLogDao
import hieu9779.automate.core.data.local.entity.ExecutionLogEntity
import hieu9779.automate.core.domain.repository.ExecutionFailureLogger
import hieu9779.automate.core.domain.repository.FailureStopReason
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import kotlinx.coroutines.flow.Flow
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Repository for logging macro execution failures.
 * 
 * Handles:
 * - Capturing and compressing screenshots (480p, JPEG 70%)
 * - Queuing logs locally in Room database
 * - Uploading logs to server when online
 * - Cleanup of old uploaded logs
 * 
 * Logged cases:
 * - Exception/Error: crash, timeout, accessibility service unavailable
 * - System Event: accessibility disconnect, screen off, low memory, orientation change
 */
class ExecutionLogRepository(
    private val context: Context,
    private val executionLogDao: ExecutionLogDao,
    private val appVersion: String
) : ExecutionFailureLogger {
    private val screenshotDir = File(context.cacheDir, "execution_screenshots")
    
    init {
        screenshotDir.mkdirs()
    }
    
    /**
     * Log an execution failure with optional screenshot.
     * 
     * @param macroId ID of the macro that failed
     * @param macroName Name of the macro
     * @param stopReason Reason for failure (ERROR or SYSTEM_INTERRUPT)
     * @param errorMessage Human-readable error message
     * @param stackTrace Full stack trace (for exceptions)
     * @param failedActionIndex Index of the action that failed (nullable)
     * @param failedActionName Name/type of the action that failed (nullable)
     * @param totalActions Total number of actions in macro
     * @param executedActions Number of actions executed before failure
     * @param executionTimeMs Total execution time in milliseconds
     * @param screenshotProvider Provider to capture current screen (lazy evaluation)
     */
    override suspend fun logFailure(
        macroId: String,
        macroName: String,
        stopReason: FailureStopReason,
        errorMessage: String?,
        stackTrace: String?,
        failedActionIndex: Int?,
        failedActionName: String?,
        totalActions: Int,
        executedActions: Int,
        executionTimeMs: Long,
        screenshotProvider: ScreenshotProvider?,
        triggeredBy: String?,
        isImportedGroupRun: Boolean,
        currentIteration: Int?,
        totalIterations: Int?
    ) {
        try {
            val logId = UUID.randomUUID().toString()
            val timestamp = System.currentTimeMillis()
            
            // Capture and compress screenshot
            val screenshotPath = screenshotProvider?.let { provider ->
                if (provider.isAvailable()) {
                    provider.capture()?.let { bytes ->
                        compressAndSaveScreenshot(bytes, logId)
                    }
                } else null
            }
            
            val reasonName = when (stopReason) {
                FailureStopReason.ERROR -> "error"
                FailureStopReason.SYSTEM_INTERRUPT -> "system_interrupt"
                FailureStopReason.COMPLETED -> "completed"
                FailureStopReason.ITERATION_COMPLETE -> "iteration_complete"
            }

            // Create entity and save to local DB
            val entity = ExecutionLogEntity(
                id = logId,
                macroId = macroId,
                macroName = macroName,
                stopReason = reasonName,
                errorMessage = errorMessage,
                stackTrace = stackTrace?.take(5000), // Limit stack trace length
                failedActionIndex = failedActionIndex,
                failedActionName = failedActionName,
                totalActions = totalActions,
                executedActions = executedActions,
                executionTimeMs = executionTimeMs,
                deviceModel = Build.MODEL,
                androidVersion = Build.VERSION.RELEASE,
                appVersion = appVersion,
                screenshotPath = screenshotPath,
                timestamp = timestamp,
                uploaded = true,
                uploadAttempts = 0,
                triggeredBy = triggeredBy,
                isImportedGroupRun = isImportedGroupRun,
                currentIteration = currentIteration,
                totalIterations = totalIterations
            )

            executionLogDao.insert(entity)
            Timber.d("Execution failure logged: $logId ($reasonName)" +
                if (isImportedGroupRun) " [iteration $currentIteration/$totalIterations]" else "")

            cleanup()
            
        } catch (e: Exception) {
            Timber.e(e, "Failed to log execution failure")
        }
    }
    
    /**
     * Compress screenshot to 1440p height, JPEG 90% quality
     * 
     * @param imageBytes Raw image bytes (PNG/JPEG from ScreenshotProvider)
     * @param logId Unique log ID for filename
     */
    private fun compressAndSaveScreenshot(imageBytes: ByteArray, logId: String): String? {
        return try {
            // Decode to bitmap
            val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: return null
            
            // Calculate target dimensions (1440p height, maintain aspect ratio)
            val targetHeight = 1440
            val scale = targetHeight.toFloat() / bitmap.height
            val targetWidth = (bitmap.width * scale).toInt()
            
            // Resize (only downscale, never upscale)
            val resized = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
            } else {
                bitmap
            }
            
            // Compress to JPEG
            val file = File(screenshotDir, "$logId.jpg")
            FileOutputStream(file).use { out ->
                resized.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            
            // Cleanup
            if (resized != bitmap) {
                resized.recycle()
            }
            bitmap.recycle()
            
            Timber.d("Screenshot saved: ${file.length()} bytes")
            file.absolutePath
            
        } catch (e: Exception) {
            Timber.e(e, "Failed to compress/save screenshot")
            null
        }
    }
    
    /**
     * Offline mode: logs stay locally in Room DB; just clean up expired records.
     */
    suspend fun tryUploadPendingLogs() {
        cleanup()
    }
    
    /**
     * Cleanup old uploaded logs and failed uploads
     */
    private suspend fun cleanup() {
        try {
            // Delete uploaded logs older than 7 days
            val sevenDaysAgo = System.currentTimeMillis() - (7 * 24 * 60 * 60 * 1000L)
            executionLogDao.deleteOldUploadedLogs(sevenDaysAgo)
            
            // Delete logs with too many failed attempts
            executionLogDao.deleteFailedLogs()
            
            // Cleanup orphaned screenshot files
            cleanupOrphanedScreenshots()
            
        } catch (e: Exception) {
            Timber.e(e, "Failed to cleanup logs")
        }
    }
    
    /**
     * Delete screenshot files that are no longer referenced
     */
    private suspend fun cleanupOrphanedScreenshots() {
        try {
            val recentLogs = executionLogDao.getRecentLogs()
            val validPaths = recentLogs.mapNotNull { it.screenshotPath }.toSet()
            
            screenshotDir.listFiles()?.forEach { file ->
                if (file.absolutePath !in validPaths) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to cleanup orphaned screenshots")
        }
    }
    
    /**
     * Get count of pending logs (for UI indicator)
     */
    fun observePendingCount(): Flow<Int> = executionLogDao.observePendingCount()
    
    /**
     * Get pending count synchronously
     */
    suspend fun getPendingCount(): Int = executionLogDao.getPendingCount()
}
