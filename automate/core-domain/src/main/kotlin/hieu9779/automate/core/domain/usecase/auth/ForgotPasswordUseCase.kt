package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository

/**
 * Use case for requesting password reset
 */
class ForgotPasswordUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Request password reset email
     * 
     * @param email User's email address
     * @return Unit on success
     */
    suspend operator fun invoke(email: String): Result<Unit> {
        // Validate email
        val trimmedEmail = email.trim()
        
        if (trimmedEmail.isBlank()) {
            return Result.failure(IllegalArgumentException("Email is required"))
        }
        
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            return Result.failure(IllegalArgumentException("Invalid email format"))
        }

        return authRepository.forgotPassword(trimmedEmail)
    }
}
