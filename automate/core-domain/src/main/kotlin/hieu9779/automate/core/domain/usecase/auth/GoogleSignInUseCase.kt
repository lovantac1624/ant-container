package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.AuthResult
import hieu9779.automate.core.domain.repository.DeviceInfo

/**
 * Use case for Google Sign In
 * Handles authentication with Google ID token
 */
class GoogleSignInUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Sign in with Google
     * 
     * @param idToken Google ID token from credential manager
     * @param deviceInfo Current device information
     * @return AuthResult on success
     */
    suspend operator fun invoke(
        idToken: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult> {
        // Validate token
        if (idToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Google ID token is required"))
        }

        return authRepository.googleSignIn(idToken, deviceInfo)
    }
}
