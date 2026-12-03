package hieu9779.automate.core.domain.error

sealed class ExecutionError {
    data class TemplateNotFound(
        val templateName: String,
        val attemptCount: Int,
        val maxAttempts: Int
    ) : ExecutionError()
    
    data object AccessibilityServiceDisconnected : ExecutionError()
    data object ScreenOrientationChanged : ExecutionError()
    data object ScreenTurnedOff : ExecutionError()
    data object LowMemory : ExecutionError()
    
    data class TemplateMatchingFailed(
        val templateName: String,
        val reason: String
    ) : ExecutionError()
    
    data class GestureExecutionFailed(
        val actionType: String,
        val reason: String
    ) : ExecutionError()
    
    data class Unknown(val message: String) : ExecutionError()
}
