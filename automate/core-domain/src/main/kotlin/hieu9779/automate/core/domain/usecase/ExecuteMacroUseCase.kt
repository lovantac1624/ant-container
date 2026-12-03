package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.model.MacroExecutionResult

class ExecuteMacroUseCase(
    private val macroEngine: MacroEngine
) {
    suspend operator fun invoke(macroId: String): MacroExecutionResult {
        return macroEngine.executeMacro(macroId)
    }
}
