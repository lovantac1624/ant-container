package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.repository.MacroRepository
import java.util.UUID

/**
 * Use case for duplicating (cloning) an existing macro.
 * Creates a full copy with new ID, appended "(Copy)" name, and fresh timestamps.
 * Respects tier-based macro limits.
 */
class DuplicateMacroUseCase(
    private val macroRepository: MacroRepository,
    private val limitCheckerUseCase: LimitCheckerUseCase
) {
    suspend operator fun invoke(macroId: String): DuplicateResult {
        // 1. Check tier limit
        if (!limitCheckerUseCase.canCreateMacro()) {
            return DuplicateResult.LimitReached
        }

        // 2. Load source macro
        val source = macroRepository.getMacroById(macroId)
            ?: return DuplicateResult.NotFound

        // 3. Create clone with new ID, name, and timestamps
        val now = System.currentTimeMillis()
        val clone = source.copy(
            id = UUID.randomUUID().toString(),
            name = "${source.name} (Copy)",
            isEnabled = true,
            createdAt = now,
            updatedAt = now
        )

        // 4. Insert clone
        macroRepository.insertMacro(clone)
        return DuplicateResult.Success(clone)
    }
}

sealed class DuplicateResult {
    data class Success(val macro: Macro) : DuplicateResult()
    object LimitReached : DuplicateResult()
    object NotFound : DuplicateResult()
}
