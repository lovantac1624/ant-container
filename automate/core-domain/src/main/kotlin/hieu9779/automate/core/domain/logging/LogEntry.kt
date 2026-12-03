package hieu9779.automate.core.domain.logging

import java.text.SimpleDateFormat
import java.util.*

object LogPriority {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7
}

data class LogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long,
    val priority: Int,
    val tag: String,
    val message: String,
    val throwable: Throwable? = null
) {
    fun toPriorityString(): String {
        return when (priority) {
            LogPriority.VERBOSE -> "V"
            LogPriority.DEBUG -> "D"
            LogPriority.INFO -> "I"
            LogPriority.WARN -> "W"
            LogPriority.ERROR -> "E"
            LogPriority.ASSERT -> "A"
            else -> "?"
        }
    }
    
    fun formatTimestamp(): String {
        val sdf = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }
    
    override fun toString(): String {
        val sb = StringBuilder()
        sb.append("${formatTimestamp()} ${toPriorityString()}/$tag: $message")
        throwable?.let {
            sb.append("\n${it.stackTraceToString()}")
        }
        return sb.toString()
    }
}
