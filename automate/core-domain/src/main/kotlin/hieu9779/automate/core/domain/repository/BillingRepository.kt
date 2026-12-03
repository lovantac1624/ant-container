package hieu9779.automate.core.domain.repository

/**
 * Repository interface for billing/subscription operations
 * Backend: n8n workflows (30, 31, 32)
 */
interface BillingRepository {

    /**
     * Get available subscription plans
     * Endpoint: GET /automate/billing/plans
     */
    suspend fun getPlans(): Result<List<SubscriptionPlan>>

    /**
     * Get current billing/subscription status
     * Endpoint: GET /automate/billing/status
     */
    suspend fun getStatus(): Result<BillingStatus>

    /**
     * Verify a purchase with backend
     * Endpoint: POST /automate/billing/verify
     */
    suspend fun verifyPurchase(
        productId: String,
        purchaseToken: String
    ): Result<BillingStatus>

    /**
     * Check if user has active Pro subscription
     */
    suspend fun isProUser(): Boolean
}

/**
 * Billing status from backend
 */
data class BillingStatus(
    val tier: String,           // "free" or "pro"
    val isPro: Boolean,
    val isActive: Boolean,
    val subscriptionExpiresAt: String?,
    val limits: BillingLimits?
)

data class BillingLimits(
    val maxMacros: Int,
    val maxActionsPerMacro: Int,
    val maxDevices: Int
)

/**
 * Subscription plan type
 */
enum class PlanType {
    FREE,
    PRO_MONTHLY,
    PRO_YEARLY;
    
    companion object {
        fun fromId(id: String): PlanType = when (id) {
            "pro" -> PRO_MONTHLY
            "pro_yearly" -> PRO_YEARLY
            else -> FREE
        }
    }
}

/**
 * Subscription plan for display
 */
data class SubscriptionPlan(
    val id: String,             // "free", "pro", "pro_yearly"
    val name: String,           // "Free", "Pro", "Pro Yearly"
    val price: Double,          // 0, 4.99, 39.99
    val period: String?,        // "month", "year", null
    val features: List<String>,
    val isCurrentPlan: Boolean = false
) {
    val priceDisplay: String
        get() = if (price == 0.0) "Free" else "$${"%.2f".format(price)}"
    
    val periodDisplay: String?
        get() = period?.let { "/$it" }

    companion object {
        val FREE = SubscriptionPlan(
            id = "free",
            name = "Free",
            price = 0.0,
            period = null,
            features = listOf(
                "5 macros",
                "10 actions per macro",
                "1 device",
                "Basic support"
            )
        )
    }
}
