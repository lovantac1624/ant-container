package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.repository.TemplateRepository

/**
 * Use case to delete a template by ID.
 * 
 * This will:
 * 1. Fetch the template from database
 * 2. Delete the image file from internal storage (if exists)
 * 3. Delete the template record from database
 * 
 * Note: Repository implementation handles file deletion.
 */
class DeleteTemplateUseCase(
    private val templateRepository: TemplateRepository
) {
    /**
     * Deletes a template by ID.
     * 
     * @param templateId The unique template identifier
     */
    suspend operator fun invoke(templateId: String) {
        val template = templateRepository.getTemplateById(templateId)
        template?.let {
            templateRepository.deleteTemplate(it)
        }
    }
}
