package hieu9779.automate.core.data.repository

import hieu9779.automate.core.domain.repository.BillingLimits
import hieu9779.automate.core.domain.repository.BillingRepository
import hieu9779.automate.core.domain.repository.BillingStatus
import hieu9779.automate.core.domain.repository.SubscriptionPlan

/**
 * Offline stub for [BillingRepository] so local macros and templates in Ant Container
 * never block on remote subscription checks.
 */
class BillingRepositoryImpl : BillingRepository {

    private val localStatus = BillingStatus(
        tier = "pro",
        isPro = true,
        isActive = true,
        subscriptionExpiresAt = null,
        limits = BillingLimits(
            maxMacros = -1,
            maxActionsPerMacro = -1,
            maxDevices = 1
        )
    )

    override suspend fun getPlans(): Result<List<SubscriptionPlan>> =
        Result.success(listOf(SubscriptionPlan.FREE))

    override suspend fun getStatus(): Result<BillingStatus> = Result.success(localStatus)

    override suspend fun verifyPurchase(
        productId: String,
        purchaseToken: String
    ): Result<BillingStatus> = Result.success(localStatus)

    override suspend fun isProUser(): Boolean = true
}
