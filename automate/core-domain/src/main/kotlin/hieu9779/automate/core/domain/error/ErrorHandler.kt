package hieu9779.automate.core.domain.error

class ErrorHandler {
    
    fun getRecoveryStrategy(error: ExecutionError): RecoveryStrategy {
        return when (error) {
            is ExecutionError.TemplateNotFound -> {
                if (error.attemptCount < error.maxAttempts) {
                    RecoveryStrategy.RetryWithDelay(500)
                } else {
                    RecoveryStrategy.Stop
                }
            }
            ExecutionError.AccessibilityServiceDisconnected -> {
                RecoveryStrategy.Pause // Wait for user to re-enable
            }
            ExecutionError.ScreenOrientationChanged -> {
                RecoveryStrategy.Pause // Wait for orientation to stabilize
            }
            ExecutionError.ScreenTurnedOff -> {
                RecoveryStrategy.Pause // Wait for screen to turn back on
            }
            ExecutionError.LowMemory -> {
                RecoveryStrategy.Pause // Wait for memory to free up
            }
            is ExecutionError.TemplateMatchingFailed -> {
                RecoveryStrategy.Stop // Cannot proceed without template
            }
            is ExecutionError.GestureExecutionFailed -> {
                RecoveryStrategy.RetryWithDelay(1000)
            }
            is ExecutionError.Unknown -> {
                RecoveryStrategy.Stop
            }
        }
    }
    
    fun getUserFriendlyMessage(error: ExecutionError): String {
        return when (error) {
            is ExecutionError.TemplateNotFound -> {
                """
                Template "${error.templateName}" not found after ${error.attemptCount} attempts.
                
                Troubleshooting:
                • Make sure the target screen content is visible
                • Re-capture the template if screen appearance changed
                • Check if the app is in the correct state
                """.trimIndent()
            }
            ExecutionError.AccessibilityServiceDisconnected -> {
                """
                Accessibility Service is not enabled.
                
                Please enable AutoMate in:
                Settings → Accessibility → AutoMate
                """.trimIndent()
            }
            ExecutionError.ScreenOrientationChanged -> {
                """
                Screen orientation changed during execution.
                
                Execution paused. Resume when orientation is stable.
                """.trimIndent()
            }
            ExecutionError.ScreenTurnedOff -> {
                """
                Screen was turned off during execution.
                
                Turn on the screen to resume execution.
                """.trimIndent()
            }
            ExecutionError.LowMemory -> {
                """
                Low memory detected.
                
                Close some apps to free up memory, then resume.
                """.trimIndent()
            }
            is ExecutionError.TemplateMatchingFailed -> {
                """
                Template matching failed: ${error.reason}
                
                • Template: ${error.templateName}
                • Check if template quality is good
                • Re-capture template with better clarity
                """.trimIndent()
            }
            is ExecutionError.GestureExecutionFailed -> {
                """
                Gesture execution failed: ${error.reason}
                
                • Action type: ${error.actionType}
                • Check if Accessibility Service is enabled
                """.trimIndent()
            }
            is ExecutionError.Unknown -> {
                "An unexpected error occurred: ${error.message}"
            }
        }
    }
}
