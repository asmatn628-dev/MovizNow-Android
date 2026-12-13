package com.moviznow.app.data.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

/**
 * Unified Membership Plan model for entire MovizNow app (100% unified with web membershipPlans.ts)
 */
@Serializable
data class UnifiedMembershipPlan(
    val id: String,
    val name: String,
    val durationLabel: String,
    val months: Int,
    val price: Int,
    val perMonth: Int,
    val planRole: String = "vip", // "vip" or "basic"
    val headerBadge: String = "",
    val saveBadge: String = "",
    val popular: Boolean = false,
    val subtitle: String = ""
) {
    val icon: ImageVector
        get() = when (id) {
            "1m", "basic_1m" -> Icons.Default.Bolt
            "3m", "basic_3m" -> Icons.Default.AutoAwesome
            "6m", "basic_6m" -> Icons.Default.Shield
            "1y", "basic_1y" -> Icons.Default.WorkspacePremium
            "2y" -> Icons.Default.Diamond
            else -> Icons.Default.Star
        }
}

/**
 * Single Source of Truth: Unified VIP Membership Plans
 */
val VIP_PLANS: List<UnifiedMembershipPlan> = listOf(
    UnifiedMembershipPlan(
        id = "1m",
        name = "1 Month VIP",
        durationLabel = "1 Month",
        months = 1,
        price = 300,
        perMonth = 300,
        planRole = "vip",
        headerBadge = "",
        saveBadge = "",
        popular = false,
        subtitle = "Base monthly VIP rate"
    ),
    UnifiedMembershipPlan(
        id = "3m",
        name = "3 Months VIP",
        durationLabel = "3 Months",
        months = 3,
        price = 750,
        perMonth = 250,
        planRole = "vip",
        headerBadge = "",
        saveBadge = "Save 17%",
        popular = false,
        subtitle = "Quarterly VIP pass"
    ),
    UnifiedMembershipPlan(
        id = "6m",
        name = "6 Months VIP",
        durationLabel = "6 Months",
        months = 6,
        price = 1400,
        perMonth = 233,
        planRole = "vip",
        headerBadge = "",
        saveBadge = "Save 22%",
        popular = false,
        subtitle = "Half-yearly VIP pass"
    ),
    UnifiedMembershipPlan(
        id = "1y",
        name = "1 Year VIP",
        durationLabel = "1 Year",
        months = 12,
        price = 2600,
        perMonth = 216,
        planRole = "vip",
        headerBadge = "🔥 Most Popular",
        saveBadge = "Save 28%",
        popular = true,
        subtitle = "Full-year unlimited VIP access"
    ),
    UnifiedMembershipPlan(
        id = "2y",
        name = "2 Years VIP",
        durationLabel = "2 Years",
        months = 24,
        price = 4000,
        perMonth = 166,
        planRole = "vip",
        headerBadge = "👑 Mega VIP",
        saveBadge = "Save 44%",
        popular = false,
        subtitle = "Best value 2-year mega saver"
    )
)

/**
 * Single Source of Truth: Unified Basic Membership Plans
 */
val BASIC_PLANS: List<UnifiedMembershipPlan> = listOf(
    UnifiedMembershipPlan(
        id = "basic_1m",
        name = "1 Month Basic",
        durationLabel = "1 Month",
        months = 1,
        price = 150,
        perMonth = 150,
        planRole = "basic",
        headerBadge = "",
        saveBadge = "",
        popular = true,
        subtitle = "Base monthly Basic plan"
    ),
    UnifiedMembershipPlan(
        id = "basic_3m",
        name = "3 Months Basic",
        durationLabel = "3 Months",
        months = 3,
        price = 400,
        perMonth = 133,
        planRole = "basic",
        headerBadge = "",
        saveBadge = "Save 11%",
        popular = true,
        subtitle = "Quarterly Basic pass"
    ),
    UnifiedMembershipPlan(
        id = "basic_6m",
        name = "6 Months Basic",
        durationLabel = "6 Months",
        months = 6,
        price = 750,
        perMonth = 125,
        planRole = "basic",
        headerBadge = "",
        saveBadge = "Save 17%",
        popular = false,
        subtitle = "Half-yearly Basic pass"
    ),
    UnifiedMembershipPlan(
        id = "basic_1y",
        name = "1 Year Basic",
        durationLabel = "1 Year",
        months = 12,
        price = 1300,
        perMonth = 108,
        planRole = "basic",
        headerBadge = "🔥 Best Value",
        saveBadge = "Save 17%",
        popular = false,
        subtitle = "Full-year Basic pass"
    )
)

/**
 * All Unified Membership Plans (VIP + Basic)
 */
val ALL_MEMBERSHIP_PLANS: List<UnifiedMembershipPlan> = VIP_PLANS + BASIC_PLANS

/**
 * Pay-Per-Title standard rates
 */
data class PayPerTitlePlan(
    val id: String,
    val name: String,
    val badge: String,
    val price: Int,
    val subtitle: String,
    val features: List<String>
)

val PAY_PER_TITLE_PLANS: List<PayPerTitlePlan> = listOf(
    PayPerTitlePlan(
        id = "single_movie",
        name = "Single Movie",
        badge = "Single Title",
        price = 50,
        subtitle = "one-time download",
        features = listOf(
            "Any movie in the catalog",
            "Full HD quality",
            "Delivered on WhatsApp",
            "Same-day delivery"
        )
    ),
    PayPerTitlePlan(
        id = "web_series_season",
        name = "Web Series Season",
        badge = "Full Season",
        price = 100,
        subtitle = "per complete season",
        features = listOf(
            "All episodes in one pack",
            "Pristine HD quality",
            "Price may vary by size",
            "Priority delivery"
        )
    )
)

fun getUnifiedPlanById(id: String?): UnifiedMembershipPlan? {
    if (id.isNullOrBlank()) return null
    return ALL_MEMBERSHIP_PLANS.firstOrNull { it.id == id }
}

fun formatPkrPrice(amount: Int): String {
    return "Rs. %,d".format(amount)
}

data class DecodedPlanCode(
    val type: String = "membership",
    val planRole: String = "vip",
    val months: Int = 1,
    val planName: String = "VIP (1 Month)",
    val isLifetime: Boolean = false
)

fun toCompactPlanCode(role: String, months: Int): String {
    val prefix = if (role.trim().contains("basic", ignoreCase = true)) "basic" else "vip"
    val suffix = if (months <= 0) "L" else months.coerceAtLeast(1).toString()
    return "$prefix$suffix"
}

fun decodeCompactPlanCode(code: String?): DecodedPlanCode {
    val clean = code.orEmpty().trim()
    val match = Regex("^(vip|basic)(\\d+|L)$", RegexOption.IGNORE_CASE).find(clean)
    val role = if (match?.groupValues?.getOrNull(1)?.equals("basic", ignoreCase = true) == true) "basic" else "vip"
    val suffix = match?.groupValues?.getOrNull(2).orEmpty().ifBlank { "1" }
    val isLifetime = suffix.equals("L", ignoreCase = true)
    val months = if (isLifetime) 0 else suffix.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val roleLabel = if (role == "basic") "Basic" else "VIP"
    val planName = if (isLifetime) "$roleLabel Lifetime" else "$roleLabel ($months Month${if (months > 1) "s" else ""})"
    return DecodedPlanCode(
        type = "membership",
        planRole = role,
        months = months,
        planName = planName,
        isLifetime = isLifetime
    )
}
