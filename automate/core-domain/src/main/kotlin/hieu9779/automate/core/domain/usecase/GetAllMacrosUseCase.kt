package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.repository.MacroRepository
import kotlinx.coroutines.flow.Flow

class GetAllMacrosUseCase(
    private val macroRepository: MacroRepository
) {
    operator fun invoke(): Flow<List<Macro>> {
        return macroRepository.getAllMacros()
    }
}
