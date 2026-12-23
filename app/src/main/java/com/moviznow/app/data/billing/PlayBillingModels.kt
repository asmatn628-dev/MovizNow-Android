package com.moviznow.app.data.billing

/**
 * Canonical Google Play Subscription IDs and Base Plan IDs.
 * Must stay strictly in sync with backend api/_playBillingHelpers.ts.
 *
 * Play Console rules:
 * - Product IDs allow lowercase letters, digits, underscores, and periods.
 * - Base plan IDs allow lowercase letters, digits, and hyphens only (no underscores).
 */
object PlaySubscriptionCatalog {
    const val PRODUCT_VIP = "moviznow_vip"
    const val PRODUCT_BASIC = "moviznow_basic"

    val ALL_PRODUCT_IDS: List<String> = listOf(PRODUCT_VIP, PRODUCT_BASIC)

    data class PlayTarget(
        val planId: String,
        val productId: String,
        val basePlanId: String
    )

    val TARGETS: List<PlayTarget> = listOf(
        PlayTarget("1m", PRODUCT_VIP, "vip-1m"),
        PlayTarget("3m", PRODUCT_VIP, "vip-3m"),
        PlayTarget("6m", PRODUCT_VIP, "vip-6m"),
        PlayTarget("1y", PRODUCT_VIP, "vip-1y"),
        PlayTarget("2y", PRODUCT_VIP, "vip-2y"),
        PlayTarget("basic_1m", PRODUCT_BASIC, "basic-1m"),
        PlayTarget("basic_3m", PRODUCT_BASIC, "basic-3m"),
        PlayTarget("basic_6m", PRODUCT_BASIC, "basic-6m"),
        PlayTarget("basic_1y", PRODUCT_BASIC, "basic-1year"),
    )

    fun targetForPlanId(planId: String?): PlayTarget? {
        val clean = planId?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return TARGETS.firstOrNull { it.planId == clean }
    }

    fun planIdForProductAndBasePlan(productId: String, basePlanId: String?): String? {
        val p = productId.trim().lowercase()
        val b = basePlanId?.trim()?.lowercase().orEmpty()
        if (b.isNotEmpty()) {
            TARGETS.firstOrNull { it.productId == p && it.basePlanId == b }?.let { return it.planId }
        }
        return when (p) {
            PRODUCT_VIP -> "1m"
            PRODUCT_BASIC -> "basic_1m"
            else -> null
        }
    }
}

data class PlayOfferInfo(
    val planId: String,
    val productId: String,
    val basePlanId: String,
    val formattedPrice: String,
    val offerToken: String,
    val billingPeriod: String = ""
)

data class PlayBillingUiState(
    val isConnected: Boolean = false,
    val isLoadingProducts: Boolean = false,
    val isPurchasing: Boolean = false,
    val isVerifying: Boolean = false,
    val isRestoring: Boolean = false,
    val offersByPlanId: Map<String, PlayOfferInfo> = emptyMap(),
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val isBusy: Boolean
        get() = isPurchasing || isVerifying || isRestoring

    fun formattedPriceFor(planId: String): String? = offersByPlanId[planId]?.formattedPrice
}
