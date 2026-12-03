package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.AuthResult
import hieu9779.automate.core.domain.repository.DeviceInfo

/**
 * Use case for user login
 */
class LoginUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Login with email and password
     * @param email User's email
     * @param password User's password
     * @param deviceInfo Current device information
     * @return Result containing AuthResult on success or exception on failure
     */
    suspend operator fun invoke(
        email: String,
        password: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult> {
        // Validate input
        if (email.isBlank()) {
            return Result.failure(IllegalArgumentException("Email cannot be empty"))
        }
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("Password cannot be empty"))
        }
        if (!isValidEmail(email)) {
            return Result.failure(IllegalArgumentException("Invalid email format"))
        }

        return authRepository.login(email.trim(), password, deviceInfo)
    }

    private fun isValidEmail(email: String): Boolean {
        return android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()
    }
}
