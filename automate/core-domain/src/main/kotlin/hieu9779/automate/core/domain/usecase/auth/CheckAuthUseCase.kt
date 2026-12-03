package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository

/**
 * Use case for checking authentication state
 */
class CheckAuthUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Check if user is logged in
     * @return true if user has valid authentication
     */
    operator fun invoke(): Boolean {
        return authRepository.isLoggedIn()
    }
}
