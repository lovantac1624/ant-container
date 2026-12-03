package hieu9779.automate.feature.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

import hieu9779.automate.core.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first

/**
 * Helper class for saving templates with ROI information.
 * 
 * Note: Does NOT show Toast messages - caller is responsible for UI feedback.
 */
class TemplateSaver(
    private val context: Context,
    private val templateRepository: TemplateRepository,
    private val settingsRepository: SettingsRepository
) {
    /**
     * Saves a template asynchronously with callbacks for success/error.
     * 
     * @param scope CoroutineScope to launch the save operation
     * @param bitmap The cropped bitmap to save
     * @param roi Region of interest (original screen coordinates)
     * @param onSuccess Callback with saved Template
     * @param onError Callback on failure
     */
    fun saveTemplate(
        scope: CoroutineScope,
        bitmap: Bitmap,
        roi: Rect,
        onSuccess: (Template) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        scope.launch {
            saveTemplateInternal(bitmap, roi)
                .onSuccess { onSuccess(it) }
                .onFailure { onError(it) }
        }
    }
    
    /**
     * Saves a template and returns Result.
     * Use this for suspend contexts where you want to handle result directly.
     */
    suspend fun saveTemplateSuspend(
        bitmap: Bitmap,
        roi: Rect
    ): Result<Template> = saveTemplateInternal(bitmap, roi)
    
    private suspend fun saveTemplateInternal(
        bitmap: Bitmap,
        roi: Rect
    ): Result<Template> = runCatching {
        // Generate filename
        val filename = "template_${System.currentTimeMillis()}.png"
        val templatesDir = File(context.filesDir, "templates")
        templatesDir.mkdirs()
        val file = File(templatesDir, filename)
        
        // Save bitmap to file
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        
        // Get default threshold
        val defaultThreshold = settingsRepository.defaultMatchThreshold.first()
        Timber.d("Saving template with default threshold: $defaultThreshold")
        
        // Create template entity
        val template = Template(
            id = UUID.randomUUID().toString(),
            name = "Template ${System.currentTimeMillis()}", // Auto-generated name
            imagePath = file.absolutePath,
            width = bitmap.width,
            height = bitmap.height,
            threshold = defaultThreshold,
            roiX = roi.left,
            roiY = roi.top,
            roiWidth = roi.width(),
            roiHeight = roi.height(),
            createdAt = System.currentTimeMillis()
        )
        
        // Save to database
        templateRepository.insertTemplate(template)
        
        Timber.d("Template saved: ${template.id}")
        template
    }
}
