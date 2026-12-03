package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository

class GetExecutionByIdUseCase(
    private val executionRecordRepository: ExecutionRecordRepository
) {
    suspend operator fun invoke(recordId: String): ExecutionRecord? {
        return executionRecordRepository.getRecordById(recordId)
    }
}
