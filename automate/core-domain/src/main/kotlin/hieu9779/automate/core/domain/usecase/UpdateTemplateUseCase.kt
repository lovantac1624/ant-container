package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository

class UpdateTemplateUseCase(
    private val repository: TemplateRepository
) {
    suspend operator fun invoke(template: Template) {
        repository.insertTemplate(template)
    }
}
