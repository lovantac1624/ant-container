package hieu9779.automate.core.data.usecase

import android.content.Context
import android.graphics.Bitmap
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.usecase.SaveTemplateUseCase
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Implementation of SaveTemplateUseCase.
 * 
 * Steps:
 * 1. Generate unique template ID
 * 2. Save cropped bitmap to internal storage as PNG
 * 3. Insert template entity to Room database
 * 
 * File location: /data/data/hieu9779.automate/files/templates/{id}.png
 * 
 * Note: Located in :core-data (not :core-domain) because it needs Android Context.
 */
class SaveTemplateUseCaseImpl(
    private val templateRepository: TemplateRepository,
    private val settingsRepository: SettingsRepository,
    private val context: Context
) : SaveTemplateUseCase {
    /**
     * Saves a template with bitmap to storage and database.
     * 
     * @param name Template name (user-provided or auto-generated)
     * @param bitmap Cropped screenshot bitmap
     * @param groupId Optional group ID to associate the template with
     * @return Saved template with generated ID
     */
    override suspend operator fun invoke(name: String, bitmap: Bitmap, groupId: String?): Template {
        // Generate unique ID
        val templateId = UUID.randomUUID().toString()
        val fileName = "$templateId.png"
        
        // Save bitmap to internal storage
        val templatesDir = File(context.filesDir, "templates")
        templatesDir.mkdirs()
        val imageFile = File(templatesDir, fileName)
        
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        
        // Get default threshold from settings
        val defaultThreshold = settingsRepository.defaultMatchThreshold.first()
        
        // Create template entity
        val template = Template(
            id = templateId,
            name = name,
            imagePath = imageFile.absolutePath,
            width = bitmap.width,
            height = bitmap.height,
            threshold = defaultThreshold,
            groupId = groupId,
            createdAt = System.currentTimeMillis()
        )
        
        // Insert to database
        templateRepository.insertTemplate(template)
        
        return template
    }
}
