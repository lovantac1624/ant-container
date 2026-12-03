package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository

class GetTemplateByIdUseCase(
    private val repository: TemplateRepository
) {
    suspend operator fun invoke(id: String): Template? {
        return repository.getTemplateById(id)
    }
}
