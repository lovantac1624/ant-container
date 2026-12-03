package hieu9779.automate.core.domain.repository

/**
 * Repository interface for authentication operations
 */
interface AuthRepository {
    
    /**
     * Register a new user account
     * Also registers the current device
     */
    suspend fun register(
        email: String,
        password: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult>

    /**
     * Login with email and password
     * Registers device if new, validates device limit
     */
    suspend fun login(
        email: String,
        password: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult>

    /**
     * Sign in with Google
     * Creates account if new user, logs in if existing
     */
    suspend fun googleSignIn(
        idToken: String,
        deviceInfo: DeviceInfo
    ): Result<AuthResult>

    /**
     * Logout current session
     */
    suspend fun logout(): Result<Unit>

    /**
     * Refresh access token using refresh token
     */
    suspend fun refreshToken(): Result<AuthResult>

    /**
     * Request password reset email
     */
    suspend fun forgotPassword(email: String): Result<Unit>

    /**
     * Reset password using token from email
     */
    suspend fun resetPassword(token: String, newPassword: String): Result<Unit>

    /**
     * Change password (requires current password)
     */
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit>

    /**
     * Get current user profile
     */
    suspend fun getProfile(): Result<UserProfile>

    /**
     * Update user profile (display name, avatar)
     */
    suspend fun updateProfile(
        displayName: String?,
        avatarUrl: String?
    ): Result<UserProfile>

    /**
     * Check if user is logged in
     */
    fun isLoggedIn(): Boolean

    /**
     * Get current user ID
     */
    fun getCurrentUserId(): String?

    /**
     * Get current user's limits
     */
    suspend fun getUserLimits(): UserLimits?

    /**
     * Get all devices for current user
     */
    suspend fun getDevices(): Result<List<DeviceItem>>

    /**
     * Remove a device from user account
     */
    suspend fun removeDevice(deviceId: String): Result<Unit>
}

/**
 * Authentication result after login/register
 */
data class AuthResult(
    val userId: String,
    val email: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: Long? = null,
    val profile: UserProfile? = null,
    val limits: UserLimits? = null,
    val needsEmailConfirmation: Boolean = false
) {
    val isAuthenticated: Boolean
        get() = accessToken != null && !needsEmailConfirmation
}

/**
 * Device information for login/register
 */
data class DeviceInfo(
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String
)

/**
 * User profile data
 */
data class UserProfile(
    val id: String,
    val email: String,
    val displayName: String?,
    val avatarUrl: String?,
    val tier: UserTier,
    val limits: UserLimits
)

/**
 * User subscription tier
 */
enum class UserTier {
    FREE,
    PRO;

    companion object {
        fun fromString(value: String): UserTier {
            return when (value.lowercase()) {
                "pro" -> PRO
                else -> FREE
            }
        }
    }
}

/**
 * User resource limits based on tier
 */
data class UserLimits(
    val maxMacros: Int,      // -1 = unlimited
    val maxTemplates: Int,   // -1 = unlimited
    val maxDevices: Int
) {
    companion object {
        val FREE = UserLimits(
            maxMacros = 3,
            maxTemplates = 5,
            maxDevices = 1
        )

        val PRO = UserLimits(
            maxMacros = -1,  // Unlimited
            maxTemplates = -1,  // Unlimited
            maxDevices = 2
        )
    }

    /**
     * Check if macros limit allows creating more
     */
    fun canCreateMacro(currentCount: Int): Boolean {
        return maxMacros == -1 || currentCount < maxMacros
    }

    /**
     * Check if templates limit allows creating more
     */
    fun canCreateTemplate(currentCount: Int): Boolean {
        return maxTemplates == -1 || currentCount < maxTemplates
    }
}

/**
 * Device item in user's device list
 */
data class DeviceItem(
    val id: String,
    val deviceId: String,
    val deviceName: String?,
    val deviceModel: String?,
    val lastActiveAt: Long?,
    val isCurrentDevice: Boolean
)

/**
 * Auth-related exceptions
 */
sealed class AuthException(message: String) : Exception(message) {
    /**
     * Invalid email or password
     */
    class InvalidCredentials : AuthException("Invalid email or password")

    /**
     * Email already registered
     */
    class EmailAlreadyExists : AuthException("Email already registered")

    /**
     * User not found
     */
    class UserNotFound : AuthException("User not found")

    /**
     * Too many requests - rate limited
     */
    class TooManyRequests : AuthException("Too many requests. Please try again later.")

    /**
     * Invalid or expired token
     */
    class InvalidToken : AuthException("Invalid or expired token")

    /**
     * Password is too weak
     */
    class WeakPassword : AuthException("Password is too weak")

    /**
     * Device limit exceeded - need to remove a device
     */
    class DeviceLimitExceeded(
        val devices: List<DeviceItem>,
        val maxDevices: Int
    ) : AuthException("Device limit exceeded. Maximum $maxDevices devices allowed.")

    /**
     * Session expired - need to login again
     */
    class SessionExpired : AuthException("Session expired. Please login again.")

    /**
     * Network error
     */
    class NetworkError(cause: Throwable?) : AuthException("Network error: ${cause?.message}")

    /**
     * User not authenticated
     */
    class NotAuthenticated : AuthException("User not authenticated")

    /**
     * Unknown error
     */
    class Unknown(message: String?) : AuthException(message ?: "Unknown error")
}
