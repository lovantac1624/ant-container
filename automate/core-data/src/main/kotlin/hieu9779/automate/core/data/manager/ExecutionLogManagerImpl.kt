package hieu9779.automate.core.data.manager

import hieu9779.automate.core.domain.logging.ExecutionLogManager
import hieu9779.automate.core.domain.logging.LogEntry
import hieu9779.automate.core.domain.logging.LogPriority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Implementation of ExecutionLogManager that stores logs in memory.
 * Provides thread-safe log management with configurable limits.
 */
class ExecutionLogManagerImpl : ExecutionLogManager {
    
    companion object {
        private const val MAX_LOGS = 1000
        private const val LOG_RETENTION_DAYS = 7
    }
    
    private val logs = ConcurrentLinkedQueue<LogEntry>()
    private val _logsFlow = MutableStateFlow<List<LogEntry>>(emptyList())
    override val logsFlow: StateFlow<List<LogEntry>> = _logsFlow
    
    override fun addLog(priority: Int, tag: String, message: String, throwable: Throwable?) {
        val entry = LogEntry(
            timestamp = System.currentTimeMillis(),
            priority = priority,
            tag = tag,
            message = message,
            throwable = throwable
        )
        
        logs.add(entry)
        
        // Keep only recent logs
        while (logs.size > MAX_LOGS) {
            logs.poll()
        }
        
        // Update flow
        _logsFlow.value = logs.toList()
    }
    
    override fun getLogs(): List<LogEntry> {
        return logs.toList()
    }
    
    override fun getFilteredLogs(minPriority: Int, tag: String?): List<LogEntry> {
        return logs.filter { entry ->
            val priorityMatch = entry.priority >= minPriority
            val tagMatch = tag == null || entry.tag.contains(tag, ignoreCase = true)
            priorityMatch && tagMatch
        }
    }
    
    override fun clearLogs() {
        logs.clear()
        _logsFlow.value = emptyList()
    }
    
    override fun clearOldLogs() {
        val cutoffTime = System.currentTimeMillis() - (LOG_RETENTION_DAYS * 24 * 60 * 60 * 1000L)
        logs.removeIf { it.timestamp < cutoffTime }
        _logsFlow.value = logs.toList()
    }
    
    override fun exportLogs(): String {
        return buildString {
            appendLine("AutoMate Execution Logs")
            appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
            appendLine("=".repeat(80))
            appendLine()
            
            logs.forEach { entry ->
                appendLine(entry.toString())
            }
        }
    }
}
