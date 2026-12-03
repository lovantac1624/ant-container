package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.flow.Flow

/**
 * Use case to get templates filtered by group.
 * 
 * Supports filtering by specific group ID or getting ungrouped templates.
 */
class GetTemplatesByGroupUseCase(
    private val templateRepository: TemplateRepository
) {
    /**
     * Gets templates by group ID.
     * 
     * @param groupId Group ID to filter by, or null to get ungrouped templates
     * @return Flow emitting filtered templates
     */
    operator fun invoke(groupId: String?): Flow<List<Template>> {
        return if (groupId == null) {
            templateRepository.getUngroupedTemplates()
        } else {
            templateRepository.getTemplatesByGroup(groupId)
        }
    }
}
