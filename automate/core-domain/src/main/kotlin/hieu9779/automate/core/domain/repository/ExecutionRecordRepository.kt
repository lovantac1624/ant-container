package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.ExecutionRecord
import kotlinx.coroutines.flow.Flow

interface ExecutionRecordRepository {
    suspend fun insertRecord(record: ExecutionRecord)
    fun getAllRecords(): Flow<List<ExecutionRecord>>
    suspend fun getRecordById(recordId: String): ExecutionRecord?
    fun getRecordsByMacroId(macroId: String): Flow<List<ExecutionRecord>>
    suspend fun deleteRecordsBefore(beforeTimestamp: Long): Int
    suspend fun deleteRecord(recordId: String)
    suspend fun getRecordCount(): Int
}
