package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository

/**
 * Use case for changing password
 */
class ChangePasswordUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Change user's password
     * 
     * @param currentPassword Current password for verification
     * @param newPassword New password to set
     * @return Unit on success
     */
    suspend operator fun invoke(
        currentPassword: String,
        newPassword: String
    ): Result<Unit> {
        // Validate current password
        if (currentPassword.isBlank()) {
            return Result.failure(IllegalArgumentException("Current password is required"))
        }

        // Validate new password requirements
        val requirements = PasswordRequirements.validate(newPassword)
        if (!requirements.isValid) {
            return Result.failure(IllegalArgumentException(
                "Password must be at least 8 characters with 1 uppercase letter and 1 number"
            ))
        }

        // Check passwords are different
        if (currentPassword == newPassword) {
            return Result.failure(IllegalArgumentException(
                "New password must be different from current password"
            ))
        }

        return authRepository.changePassword(currentPassword, newPassword)
    }
}
