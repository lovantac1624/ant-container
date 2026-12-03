package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.repository.MacroRepository

class DeleteMacroUseCase(
    private val macroRepository: MacroRepository
) {
    suspend operator fun invoke(macro: Macro) {
        macroRepository.deleteMacro(macro)
    }
}
