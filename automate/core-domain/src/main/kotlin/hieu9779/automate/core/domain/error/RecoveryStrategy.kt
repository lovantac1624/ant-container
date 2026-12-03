package hieu9779.automate.core.domain.error

sealed class RecoveryStrategy {
    data object Retry : RecoveryStrategy()
    data object Pause : RecoveryStrategy()
    data object Skip : RecoveryStrategy()
    data object Stop : RecoveryStrategy()
    data class RetryWithDelay(val delayMs: Long) : RecoveryStrategy()
}
