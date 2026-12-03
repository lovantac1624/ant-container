package hieu9779.automate.core.domain.usecase

import android.graphics.Bitmap
import hieu9779.automate.core.domain.model.Template

/**
 * Use case interface for saving a new template.
 * 
 * Implementation is in :core-data module because it needs Android Context
 * for file I/O operations.
 * 
 * @see hieu9779.automate.core.data.usecase.SaveTemplateUseCaseImpl
 */
interface SaveTemplateUseCase {
    /**
     * Saves a template with bitmap to storage and database.
     * 
     * @param name Template name (user-provided or auto-generated)
     * @param bitmap Cropped screenshot bitmap
     * @param groupId Optional group ID to associate the template with
     * @return Saved template with generated ID
     */
    suspend operator fun invoke(name: String, bitmap: Bitmap, groupId: String? = null): Template
}
