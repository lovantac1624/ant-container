package hieu9779.automate.core.data.repository

import hieu9779.automate.core.domain.repository.AuthException
import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.AuthResult
import hieu9779.automate.core.domain.repository.DeviceInfo
import hieu9779.automate.core.domain.repository.DeviceItem
import hieu9779.automate.core.domain.repository.UserLimits
import hieu9779.automate.core.domain.repository.UserProfile

/**
 * Offline stub for [AuthRepository] used when AutoMate is embedded into Ant Container
 * without cloud authentication or backend network modules.
 */
class AuthRepositoryImpl : AuthRepository {

    override suspend fun register(
        email: String,
        password: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult> = Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun login(
        email: String,
        password: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult> = Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun googleSignIn(
        idToken: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult> = Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun logout(): Result<Unit> = Result.success(Unit)

    override suspend fun refreshToken(): Result<AuthResult> =
        Result.failure(AuthException.NotAuthenticated())

    override suspend fun forgotPassword(email: String): Result<Unit> =
        Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun resetPassword(token: String, newPassword: String): Result<Unit> =
        Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): Result<Unit> = Result.failure(AuthException.Unknown("Offline mode"))

    override suspend fun getProfile(): Result<UserProfile> =
        Result.failure(AuthException.NotAuthenticated())

    override suspend fun updateProfile(
        displayName: String?,
        avatarUrl: String?
    ): Result<UserProfile> = Result.failure(AuthException.NotAuthenticated())

    override fun isLoggedIn(): Boolean = false

    override fun getCurrentUserId(): String? = null

    override suspend fun getUserLimits(): UserLimits = UserLimits.PRO

    override suspend fun getDevices(): Result<List<DeviceItem>> = Result.success(emptyList())

    override suspend fun removeDevice(deviceId: String): Result<Unit> = Result.success(Unit)
}
