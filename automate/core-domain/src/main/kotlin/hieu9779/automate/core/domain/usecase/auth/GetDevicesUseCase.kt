package hieu9779.automate.core.domain.usecase.auth

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.DeviceItem

/**
 * Use case for getting user's devices
 */
class GetDevicesUseCase(
    private val authRepository: AuthRepository
) {
    /**
     * Get all devices registered to current user
     * @return Result containing list of DeviceItem on success
     */
    suspend operator fun invoke(): Result<List<DeviceItem>> {
        return authRepository.getDevices()
    }
}
