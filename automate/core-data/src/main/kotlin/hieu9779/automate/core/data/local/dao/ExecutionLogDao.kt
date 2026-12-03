package hieu9779.automate.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import hieu9779.automate.core.data.local.entity.ExecutionLogEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO for execution failure logs.
 * Handles local queue before uploading to server.
 */
@Dao
interface ExecutionLogDao {
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ExecutionLogEntity)
    
    @Update
    suspend fun update(log: ExecutionLogEntity)
    
    /**
     * Get all logs that haven't been uploaded yet.
     * Ordered by timestamp (oldest first).
     */
    @Query("SELECT * FROM execution_logs WHERE uploaded = 0 ORDER BY timestamp ASC")
    suspend fun getPendingLogs(): List<ExecutionLogEntity>
    
    /**
     * Get count of pending logs
     */
    @Query("SELECT COUNT(*) FROM execution_logs WHERE uploaded = 0")
    suspend fun getPendingCount(): Int
    
    /**
     * Observe pending logs count
     */
    @Query("SELECT COUNT(*) FROM execution_logs WHERE uploaded = 0")
    fun observePendingCount(): Flow<Int>
    
    /**
     * Mark a log as uploaded
     */
    @Query("UPDATE execution_logs SET uploaded = 1 WHERE id = :id")
    suspend fun markAsUploaded(id: String)
    
    /**
     * Increment upload attempt counter
     */
    @Query("UPDATE execution_logs SET upload_attempts = upload_attempts + 1 WHERE id = :id")
    suspend fun incrementUploadAttempt(id: String)
    
    /**
     * Delete logs that have been uploaded (cleanup)
     * Keep logs for 7 days after upload for debugging
     */
    @Query("DELETE FROM execution_logs WHERE uploaded = 1 AND timestamp < :olderThan")
    suspend fun deleteOldUploadedLogs(olderThan: Long)
    
    /**
     * Delete logs with too many failed upload attempts (> 10)
     */
    @Query("DELETE FROM execution_logs WHERE upload_attempts > 10")
    suspend fun deleteFailedLogs()
    
    /**
     * Get all logs (for debugging)
     */
    @Query("SELECT * FROM execution_logs ORDER BY timestamp DESC LIMIT 100")
    suspend fun getRecentLogs(): List<ExecutionLogEntity>
}
