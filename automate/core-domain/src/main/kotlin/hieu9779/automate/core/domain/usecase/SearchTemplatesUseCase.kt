package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.flow.Flow

/**
 * Use case to search templates by name query.
 * 
 * Uses LIKE query in TemplateDao for case-insensitive matching.
 * Empty query returns all templates.
 */
class SearchTemplatesUseCase(
    private val templateRepository: TemplateRepository
) {
    /**
     * Searches templates by name.
     * 
     * @param query Search query string (empty returns all)
     * @return Flow emitting filtered templates
     */
    operator fun invoke(query: String): Flow<List<Template>> {
        return templateRepository.searchTemplates(query)
    }
}
