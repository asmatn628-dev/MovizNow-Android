package com.moviznow.app.ui.components.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.CrispNumericTextStyle
import com.moviznow.app.util.RoleUtils
import kotlinx.coroutines.delay
import java.util.Locale

private val CompactBannerTextStyle = CrispCompactTextStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserWelcomeBanner(
    userProfile: UserProfile?,
    onRefresh: () -> Unit,
    isRefreshing: Boolean = false,
    isProfileSyncing: Boolean = false,
    onNavigateToMembership: (() -> Unit)? = null,
    onNavigateToTopUp: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val authUser = remember(userProfile) {
        try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Exception) {
            null
        }
    }

    val displayName = remember(userProfile, authUser) {
        when {
            !userProfile?.displayName.isNullOrBlank() -> userProfile!!.displayName.trim()
            !authUser?.displayName.isNullOrBlank() -> authUser!!.displayName!!.trim()
            !userProfile?.email.isNullOrBlank() -> userProfile!!.email.substringBefore("@").trim()
            !authUser?.email.isNullOrBlank() -> authUser!!.email!!.substringBefore("@").trim()
            !userProfile?.phone.isNullOrBlank() -> userProfile!!.phone.trim()
            else -> "Member"
        }
    }

    val role = remember(userProfile) {
        userProfile?.role?.lowercase(Locale.ROOT)?.trim()?.ifBlank { "user" } ?: "user"
    }

    val roleLabel = remember(role, isProfileSyncing) {
        if (isProfileSyncing && (role == "user" || role == "guest")) "SYNCING..."
        else RoleUtils.getRoleDisplayLabel(role, false).uppercase(Locale.ROOT)
    }

    val effectiveStatus = remember(userProfile, isProfileSyncing) {
        if (isProfileSyncing) (userProfile?.status?.lowercase(Locale.ROOT)?.trim()?.ifBlank { "pending" } ?: "pending")
        else RoleUtils.getEffectiveStatus(userProfile)
    }

    val statusLabel = remember(effectiveStatus, isProfileSyncing) {
        if (isProfileSyncing) "Syncing"
        else effectiveStatus.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    // Expiry date (formatted DD-MM-YYYY or "Lifetime" or "N/A" for logged-in user)
    val expiryText = remember(userProfile?.expiryDate, isProfileSyncing) {
        if (isProfileSyncing && userProfile?.expiryDate.isNullOrBlank()) "..."
        else RoleUtils.formatExpiryDisplay(userProfile?.expiryDate, isGuest = false)
    }

    // Role colors matching UserWelcomeBanner.tsx
    val (roleBg, roleFg, roleBorder) = when {
        role == "admin" -> Triple(
            Color(0xFFA855F7).copy(alpha = 0.12f),
            if (isDark) Color(0xFFC084FC) else Color(0xFF9333EA),
            Color(0xFFA855F7).copy(alpha = 0.35f)
        )
        role == "owner" || role == "vip" -> Triple(
            Color(0xFFF59E0B).copy(alpha = 0.12f),
            if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
            Color(0xFFF59E0B).copy(alpha = 0.35f)
        )
        role == "basic" -> Triple(
            Color(0xFF0EA5E9).copy(alpha = 0.12f),
            if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
            Color(0xFF0EA5E9).copy(alpha = 0.35f)
        )
        role == "manager" -> Triple(
            Color(0xFF10B981).copy(alpha = 0.12f),
            if (isDark) Color(0xFF34D399) else Color(0xFF059669),
            Color(0xFF10B981).copy(alpha = 0.35f)
        )
        role == "content_manager" -> Triple(
            Color(0xFF3B82F6).copy(alpha = 0.12f),
            if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB),
            Color(0xFF3B82F6).copy(alpha = 0.35f)
        )
        role == "selected_content" -> Triple(
            Color(0xFFEC4899).copy(alpha = 0.12f),
            if (isDark) Color(0xFFF472B6) else Color(0xFFDB2777),
            Color(0xFFEC4899).copy(alpha = 0.35f)
        )
        role == "trial" -> Triple(
            Color(0xFFEAB308).copy(alpha = 0.12f),
            if (isDark) Color(0xFFFACC15) else Color(0xFFCA8A04),
            Color(0xFFEAB308).copy(alpha = 0.35f)
        )
        else -> Triple(
            Color(0xFF71717A).copy(alpha = 0.12f),
            if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B),
            Color(0xFF71717A).copy(alpha = 0.3f)
        )
    }

    // Status colors matching UserWelcomeBanner.tsx
    val (statusBg, statusFg, statusBorder, statusDot) = when (effectiveStatus) {
        "active" -> Quad(
            Color(0xFF10B981).copy(alpha = 0.12f),
            if (isDark) Color(0xFF34D399) else Color(0xFF059669),
            Color(0xFF10B981).copy(alpha = 0.35f),
            Color(0xFF10B981)
        )
        "expired", "suspended" -> Quad(
            Color(0xFFEF4444).copy(alpha = 0.12f),
            if (isDark) Color(0xFFF87171) else Color(0xFFDC2626),
            Color(0xFFEF4444).copy(alpha = 0.35f),
            Color(0xFFEF4444)
        )
        "pending" -> Quad(
            Color(0xFFF59E0B).copy(alpha = 0.12f),
            if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
            Color(0xFFF59E0B).copy(alpha = 0.35f),
            Color(0xFFF59E0B)
        )
        else -> Quad(
            Color(0xFF71717A).copy(alpha = 0.12f),
            if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B),
            Color(0xFF71717A).copy(alpha = 0.3f),
            Color(0xFF9CA3AF)
        )
    }

    val welcomeAccentColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val pillBgColor = if (isDark) Color(0xFF171B24) else Color(0xFFF4F4F5)
    val pillBorderColor = if (isDark) Color(0xFF282F3D) else Color(0xFFE4E4E7)
    val bottomDividerColor = if (isDark) Color(0xFF1E2430) else Color(0xFFE4E4E7)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 2.dp)
    ) {
        // Line 1: Welcome [Full Name] isolated into its own composable so 38ms ticks never recompose the banner
        WelcomeTypewriterTitle(
            displayName = displayName,
            welcomeAccentColor = welcomeAccentColor
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Line 2: Role Badge, Status Badge, Beautified Expiry Date Pill, Upgrade CTA & Unified Refresh Button (matched with Web)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 1. Role Pill
            Surface(
                color = roleBg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, roleBorder),
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Text(
                    text = roleLabel,
                    color = roleFg,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp,
                    style = CompactBannerTextStyle,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            // 2. Status Pill
            Surface(
                color = statusBg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, statusBorder),
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusDot)
                    )
                    Text(
                        text = statusLabel,
                        color = statusFg,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.35.sp,
                        style = CompactBannerTextStyle
                    )
                }
            }

            val showUpgradeCta = onNavigateToMembership != null &&
                !isProfileSyncing &&
                (effectiveStatus == "pending" || effectiveStatus == "expired" || role == "user" || role == "trial" || role == "basic")
            val showTopUpPlus = onNavigateToTopUp != null && !showUpgradeCta

            // 3. Beautified Expiry Date Pill (+ Top-Up Button when CTA is not already shown)
            Surface(
                color = pillBgColor,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, pillBorderColor),
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(
                        start = 10.dp,
                        end = if (showTopUpPlus) 5.dp else 10.dp,
                        top = 5.dp,
                        bottom = 5.dp
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = welcomeAccentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Expiry:",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        style = CompactBannerTextStyle
                    )
                    val isLifetime = expiryText.equals("Lifetime", ignoreCase = true)
                    val expiryValueColor = when {
                        isLifetime -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
                        effectiveStatus == "expired" -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isLifetime) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = expiryValueColor,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = expiryText,
                            fontSize = 11.5.sp,
                            color = expiryValueColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = if (isLifetime) FontFamily.Default else FontFamily.Monospace,
                            style = if (isLifetime) CompactBannerTextStyle else CrispNumericTextStyle
                        )
                    }
                    if (showTopUpPlus) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .tvFocusTarget(
                                    label = "Top Up",
                                    category = "BUTTON",
                                    actionHint = "OK • Top Up",
                                    shape = RoundedCornerShape(5.dp),
                                    scaleOnFocus = 1.15f
                                )
                                .clip(RoundedCornerShape(5.dp))
                                .background(welcomeAccentColor)
                                .clickable { onNavigateToTopUp() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Open Top Up",
                                tint = if (isDark) Color.Black else Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }

            // 4. Inline VIP / Upgrade CTA Pill (unified translucent style with Web)
            if (showUpgradeCta) {
                val isExpiredCta = effectiveStatus == "expired"
                val ctaBg = if (isExpiredCta) {
                    Color(0xFFEF4444).copy(alpha = 0.12f)
                } else {
                    Color(0xFFF59E0B).copy(alpha = if (isDark) 0.16f else 0.14f)
                }
                val ctaFg = if (isExpiredCta) {
                    if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
                } else {
                    if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                }
                val ctaBorder = if (isExpiredCta) {
                    Color(0xFFEF4444).copy(alpha = 0.32f)
                } else {
                    Color(0xFFF59E0B).copy(alpha = 0.38f)
                }
                val ctaLabel = when (effectiveStatus) {
                    "expired" -> "Renew VIP"
                    "pending" -> "Activate VIP"
                    else -> "Go VIP"
                }

                Surface(
                    color = ctaBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, ctaBorder),
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .tvFocusTarget(
                            label = ctaLabel,
                            category = "BUTTON",
                            actionHint = "OK • Plans",
                            shape = RoundedCornerShape(8.dp),
                            scaleOnFocus = 1.06f
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateToMembership?.invoke() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = null,
                            tint = ctaFg,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = ctaLabel.uppercase(Locale.ROOT),
                            color = ctaFg,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.45.sp,
                            style = CompactBannerTextStyle
                        )
                    }
                }
            }

            // 5. Unified HeaderRefreshButton matching HeaderRefreshButton.tsx
            Surface(
                color = if (isRefreshing) welcomeAccentColor.copy(alpha = 0.16f) else pillBgColor,
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    if (isRefreshing) welcomeAccentColor.copy(alpha = 0.55f) else pillBorderColor
                ),
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .size(28.dp)
                    .tvFocusTarget(
                        label = if (isRefreshing) "Refreshing App Data..." else "Refresh App Data",
                        category = "ACTION",
                        actionHint = "OK • Sync",
                        shape = CircleShape,
                        scaleOnFocus = 1.18f
                    )
                    .clip(CircleShape)
                    .clickable(enabled = !isRefreshing) { onRefresh() }
                    .testTag("welcome_banner_refresh_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val rotationAngle = if (isRefreshing) {
                        val infiniteTransition = rememberInfiniteTransition(label = "WelcomeRefreshSpin")
                        val spin by infiniteTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 900, easing = LinearEasing)
                            ),
                            label = "RefreshRotation"
                        )
                        spin
                    } else 0f

                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh App Data",
                        tint = if (isRefreshing) welcomeAccentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(15.dp)
                            .then(
                                if (isRefreshing) Modifier.rotate(rotationAngle) else Modifier
                            )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(
            color = bottomDividerColor,
            thickness = 0.5.dp
        )
    }
}

@Composable
private fun WelcomeTypewriterTitle(
    displayName: String,
    welcomeAccentColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
    ) {
        Text(
            text = "Welcome ",
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            letterSpacing = (-0.2).sp
        )
        Text(
            text = displayName,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = welcomeAccentColor,
            letterSpacing = (-0.2).sp
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
