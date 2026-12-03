package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository

/**
 * Use case for removing a device from user account
 */
class RemoveDeviceUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Remove a device from current user's account
     * @param deviceId The device ID to remove
     * @return Result containing Unit on success
     */
    suspend operator fun invoke(deviceId: String): Result<Unit> {
        if (deviceId.isBlank()) {
            return Result.failure(IllegalArgumentException("Device ID cannot be empty"))
        }
        return authRepository.removeDevice(deviceId)
    }
}
