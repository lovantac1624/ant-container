package hieu9779.automate.core.data.repository

import hieu9779.automate.core.data.local.dao.ExecutionRecordDao
import hieu9779.automate.core.data.mapper.toDomain
import hieu9779.automate.core.data.mapper.toEntity
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ExecutionRecordRepositoryImpl(
    private val executionRecordDao: ExecutionRecordDao
) : ExecutionRecordRepository {
    
    override suspend fun insertRecord(record: ExecutionRecord) {
        executionRecordDao.insert(record.toEntity())
    }
    
    override fun getAllRecords(): Flow<List<ExecutionRecord>> {
        return executionRecordDao.getAllRecords().map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override suspend fun getRecordById(recordId: String): ExecutionRecord? {
        return executionRecordDao.getRecordById(recordId)?.toDomain()
    }
    
    override fun getRecordsByMacroId(macroId: String): Flow<List<ExecutionRecord>> {
        return executionRecordDao.getRecordsByMacroId(macroId).map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override suspend fun deleteRecordsBefore(beforeTimestamp: Long): Int {
        return executionRecordDao.deleteRecordsBefore(beforeTimestamp)
    }
    
    override suspend fun deleteRecord(recordId: String) {
        executionRecordDao.deleteRecord(recordId)
    }
    
    override suspend fun getRecordCount(): Int {
        return executionRecordDao.getRecordCount()
    }
}
