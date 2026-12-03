package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.repository.MacroRepository

class GetMacroByIdUseCase(
    private val macroRepository: MacroRepository
) {
    suspend operator fun invoke(macroId: String): Macro? {
        return macroRepository.getMacroById(macroId)
    }
}
