package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import kotlinx.coroutines.flow.Flow

class GetExecutionHistoryUseCase(
    private val executionRecordRepository: ExecutionRecordRepository
) {
    operator fun invoke(): Flow<List<ExecutionRecord>> {
        return executionRecordRepository.getAllRecords()
    }
}
