package hieu9779.automate.core.data.local.dao

import androidx.room.*
import hieu9779.automate.core.data.local.entity.ExecutionRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExecutionRecordDao {
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: ExecutionRecordEntity)
    
    @Query("SELECT * FROM execution_records ORDER BY timestamp DESC")
    fun getAllRecords(): Flow<List<ExecutionRecordEntity>>
    
    @Query("SELECT * FROM execution_records WHERE id = :recordId")
    suspend fun getRecordById(recordId: String): ExecutionRecordEntity?
    
    @Query("SELECT * FROM execution_records WHERE macroId = :macroId ORDER BY timestamp DESC")
    fun getRecordsByMacroId(macroId: String): Flow<List<ExecutionRecordEntity>>
    
    @Query("DELETE FROM execution_records WHERE timestamp < :beforeTimestamp")
    suspend fun deleteRecordsBefore(beforeTimestamp: Long): Int
    
    @Query("DELETE FROM execution_records WHERE id = :recordId")
    suspend fun deleteRecord(recordId: String)
    
    @Query("SELECT COUNT(*) FROM execution_records")
    suspend fun getRecordCount(): Int
    
    @Query("SELECT * FROM execution_records WHERE success = 1 ORDER BY timestamp DESC LIMIT :limit")
    fun getSuccessfulRecords(limit: Int = 10): Flow<List<ExecutionRecordEntity>>
    
    @Query("SELECT * FROM execution_records WHERE success = 0 ORDER BY timestamp DESC LIMIT :limit")
    fun getFailedRecords(limit: Int = 10): Flow<List<ExecutionRecordEntity>>
}
