package hieu9779.automate.core.domain.logging

import kotlinx.coroutines.flow.StateFlow

/**
 * Interface for managing execution logs.
 * Implementations handle log storage, filtering, and export.
 */
interface ExecutionLogManager {
    
    /**
     * Observable list of log entries.
     */
    val logsFlow: StateFlow<List<LogEntry>>
    
    /**
     * Add a new log entry.
     * 
     * @param priority Log priority level (see LogPriority)
     * @param tag Log tag for categorization
     * @param message Log message
     * @param throwable Optional throwable for error logs
     */
    fun addLog(priority: Int, tag: String, message: String, throwable: Throwable? = null)
    
    /**
     * Get all logs.
     */
    fun getLogs(): List<LogEntry>
    
    /**
     * Get filtered logs by priority and/or tag.
     * 
     * @param minPriority Minimum priority level to include
     * @param tag Optional tag filter (case-insensitive contains match)
     */
    fun getFilteredLogs(minPriority: Int = LogPriority.VERBOSE, tag: String? = null): List<LogEntry>
    
    /**
     * Clear all logs.
     */
    fun clearLogs()
    
    /**
     * Clear logs older than retention period.
     */
    fun clearOldLogs()
    
    /**
     * Export logs as a formatted string.
     */
    fun exportLogs(): String
}
