package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.AuthResult
import hieu9779.automate.core.domain.repository.DeviceInfo

/**
 * Use case for user registration
 */
class RegisterUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Register a new user account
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

        val passwordValidation = validatePassword(password)
        if (!passwordValidation.isValid) {
            return Result.failure(IllegalArgumentException(passwordValidation.errorMessage))
        }

        return authRepository.register(email.trim(), password, deviceInfo)
    }

    private fun isValidEmail(email: String): Boolean {
        return android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()
    }

    private fun validatePassword(password: String): PasswordValidationResult {
        val errors = mutableListOf<String>()

        if (password.length < MIN_PASSWORD_LENGTH) {
            errors.add("Password must be at least $MIN_PASSWORD_LENGTH characters")
        }
        if (!password.any { it.isUpperCase() }) {
            errors.add("Password must contain at least one uppercase letter")
        }
        if (!password.any { it.isDigit() }) {
            errors.add("Password must contain at least one number")
        }

        return PasswordValidationResult(
            isValid = errors.isEmpty(),
            errorMessage = errors.joinToString(". ")
        )
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
    }
}

/**
 * Password validation result
 */
data class PasswordValidationResult(
    val isValid: Boolean,
    val errorMessage: String = ""
)

/**
 * Password validation state for UI
 */
data class PasswordRequirements(
    val hasMinLength: Boolean = false,
    val hasUppercase: Boolean = false,
    val hasNumber: Boolean = false
) {
    val isValid: Boolean
        get() = hasMinLength && hasUppercase && hasNumber

    companion object {
        fun validate(password: String): PasswordRequirements {
            return PasswordRequirements(
                hasMinLength = password.length >= RegisterUseCase.MIN_PASSWORD_LENGTH,
                hasUppercase = password.any { it.isUpperCase() },
                hasNumber = password.any { it.isDigit() }
            )
        }
    }
}
