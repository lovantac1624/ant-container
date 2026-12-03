package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.flow.first

/**
 * Use case to get total template count.
 * 
 * Used for auto-generating template names (e.g., "Template 1", "Template 2").
 */
class GetTemplateCountUseCase(
    private val templateRepository: TemplateRepository
) {
    /**
     * Returns current number of templates.
     * 
     * @return Template count as Int
     */
    suspend operator fun invoke(): Int {
        return templateRepository.getAllTemplates().first().size
    }
}
