package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.repository.ExecutionRecordRepository

class DeleteOldExecutionRecordsUseCase(
    private val executionRecordRepository: ExecutionRecordRepository
) {
    suspend operator fun invoke(retentionDays: Int = 30): Int {
        val cutoffTimestamp = System.currentTimeMillis() - (retentionDays * 24 * 60 * 60 * 1000L)
        return executionRecordRepository.deleteRecordsBefore(cutoffTimestamp)
    }
}
