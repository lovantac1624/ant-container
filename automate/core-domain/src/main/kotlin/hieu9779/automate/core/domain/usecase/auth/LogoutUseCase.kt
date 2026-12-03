package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository

/**
 * Use case for user logout
 */
class LogoutUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Logout current user session
     * @return Result containing Unit on success or exception on failure
     */
    suspend operator fun invoke(): Result<Unit> {
        return authRepository.logout()
    }
}
