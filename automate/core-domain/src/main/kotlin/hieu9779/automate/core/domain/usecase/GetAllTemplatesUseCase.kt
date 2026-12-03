package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.flow.Flow

/**
 * Use case to retrieve all templates ordered by creation date (newest first).
 * 
 * This use case wraps the repository call to enforce business logic separation
 * and provide a clear API for the presentation layer.
 */
class GetAllTemplatesUseCase(
    private val templateRepository: TemplateRepository
) {
    /**
     * Retrieves all templates as a Flow.
     * 
     * @return Flow emitting list of templates ordered by createdAt DESC
     */
    operator fun invoke(): Flow<List<Template>> {
        return templateRepository.getAllTemplates()
    }
}
