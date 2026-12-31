package com.moviznow.app.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.model.BASIC_PLANS
import com.moviznow.app.data.model.UnifiedMembershipPlan
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.model.VIP_PLANS
import com.moviznow.app.data.model.formatPkrPrice
import androidx.compose.ui.platform.LocalContext
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import com.moviznow.app.data.util.RoleUtils
import kotlinx.coroutines.delay

private const val THIRTY_HOURS_MS = 30L * 60L * 60L * 1000L

@Composable
fun MembershipReminderBanner(
    userProfile: UserProfile?,
    currentRoute: String,
    isProfileSyncing: Boolean = false,
    isPlayerActive: Boolean = false,
    hasBottomNavBar: Boolean = false,
    onNavigateToTopUp: (planId: String) -> Unit,
    onNavigateToMembership: () -> Unit,
    languageManager: LanguageManager,
    modifier: Modifier = Modifier
) {
    if (userProfile == null || userProfile.isGuest || isProfileSyncing) return

    val role = userProfile.role.lowercase().trim()
    val isStaff = RoleUtils.STAFF_ROLES.contains(role)
    if (isStaff) return

    val resolvedStatus = userProfile.effectiveStatus.lowercase().trim()
    val isStatusActive = resolvedStatus == "active"
    val isExpiredByDate = userProfile.isExpired
    val hasActiveMembership = isStatusActive && !isExpiredByDate

    if (hasActiveMembership) return

    val isTrial = role == "trial" || userProfile.trialActivated
    val isExpired = resolvedStatus == "expired" || isExpiredByDate
    val isTrialExpired = isTrial && isExpired
    val isMembershipExpired = !isTrial && isExpired
    val isPending = resolvedStatus == "pending"

    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("moviznow_safe_storage", android.content.Context.MODE_PRIVATE)
    }
    val dismissalKey = remember(userProfile.uid) {
        "membership_popup_dismissed_at_${userProfile.uid}"
    }

    fun isDismissedWithin30Hours(): Boolean {
        val lastDismissed = prefs.getLong(dismissalKey, prefs.getLong("membership_popup_dismissed_at", 0L))
        return lastDismissed > 0L && (System.currentTimeMillis() - lastDismissed) < THIRTY_HOURS_MS
    }

    fun dismissPopupFor30Hours() {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putLong(dismissalKey, now)
            .putLong("membership_popup_dismissed_at", now)
            .apply()
    }

    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    var selectedTier by remember { mutableStateOf("vip") } // "vip" or "basic"
    var isPopupOpen by remember { mutableStateOf(false) }
    var isPillReady by remember(userProfile.uid, isProfileSyncing) { mutableStateOf(false) }
    var hasDismissedInSession by remember(userProfile.uid) { mutableStateOf(isDismissedWithin30Hours()) }

    val isExcludedRoute = isPlayerActive ||
        currentRoute in listOf("membership", "top_up", "login", "admin", "admin_content", "admin_users")

    // Delay showing the floating pill and modal popup until profile sync finishes + settle delay
    LaunchedEffect(userProfile.uid, userProfile.role, resolvedStatus, isProfileSyncing, isExcludedRoute, hasDismissedInSession) {
        if (isProfileSyncing || isExcludedRoute) {
            isPillReady = false
            isPopupOpen = false
            return@LaunchedEffect
        }
        delay(3500)
        isPillReady = true
        if (!hasDismissedInSession && !isDismissedWithin30Hours()) {
            delay(4500)
            if (!hasDismissedInSession && !isDismissedWithin30Hours() && !isProfileSyncing && !isExcludedRoute) {
                isPopupOpen = true
            }
        }
    }

    val plansToShow = remember(selectedTier) {
        if (selectedTier == "vip") VIP_PLANS.take(3) else BASIC_PLANS.take(3)
    }

    // Floating Pill Trigger (shows when modal is closed, positioned cleanly above BottomNavBar)
    if (isPillReady && !isPopupOpen && !isExcludedRoute) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(bottom = if (hasBottomNavBar) 92.dp else 16.dp, end = 16.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xFFF59E0B),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .tvFocusTarget(
                        label = when {
                            isTrialExpired -> t("Trial Expired - Renew")
                            isMembershipExpired -> t("Membership Expired - Renew")
                            isPending -> t("Activate Membership")
                            else -> t("Buy Membership")
                        },
                        category = "BUTTON",
                        shape = CircleShape,
                        scaleOnFocus = 1.06f
                    )
                    .clip(CircleShape)
                    .clickable { isPopupOpen = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WorkspacePremium,
                        contentDescription = null,
                        tint = Color(0xFF09090B),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            isTrialExpired -> t("Trial Expired - Renew")
                            isMembershipExpired -> t("Membership Expired - Renew")
                            isPending -> t("Activate Membership")
                            else -> t("Buy Membership")
                        },
                        color = Color(0xFF09090B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = Color(0xFF09090B),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }

    // Modal Dialog
    AnimatedModalDialog(
        visible = isPopupOpen,
        onDismissRequest = {
            isPopupOpen = false
            hasDismissedInSession = true
            dismissPopupFor30Hours()
        },
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = 0.85f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.86f).coerceIn(520f, 660f).dp else 480.dp
        val modalMaxHeight = (screenHeightDp * 0.90f).dp
        val scrollState = rememberScrollState()
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(isPopupOpen) {
            if (isPopupOpen) {
                delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (isLandscape) 22.dp else 28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                shadowElevation = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = modalMaxWidth)
                    .heightIn(max = modalMaxHeight)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .remoteStepScroll(scrollState = scrollState, stepDp = 160.dp)
                ) {
                    Box {
                        // Ambient Header Glow
                        val glowGradient = when {
                            isTrialExpired -> listOf(Color(0xFFD97706).copy(alpha = 0.4f), Color.Transparent)
                            isMembershipExpired -> listOf(Color(0xFFE11D48).copy(alpha = 0.4f), Color.Transparent)
                            else -> listOf(Color(0xFF059669).copy(alpha = 0.4f), Color.Transparent)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isLandscape) 90.dp else 120.dp)
                                .background(Brush.verticalGradient(glowGradient))
                        )

                        // Close 'X' Button
                        IconButton(
                            onClick = {
                                isPopupOpen = false
                                hasDismissedInSession = true
                                dismissPopupFor30Hours()
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(34.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusTarget(
                                    label = t("Close"),
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = t("Close"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = if (isLandscape) 14.dp else 20.dp)
                        ) {
                            // Icon
                            val iconColor = when {
                                isTrialExpired -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
                                isMembershipExpired -> if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48)
                                else -> Emerald500
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = iconColor.copy(alpha = 0.15f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, iconColor.copy(alpha = 0.35f)),
                                modifier = Modifier.size(if (isLandscape) 44.dp else 54.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when {
                                            isTrialExpired -> Icons.Default.Schedule
                                            isMembershipExpired -> Icons.Default.Refresh
                                            else -> Icons.Default.WorkspacePremium
                                        },
                                        contentDescription = null,
                                        tint = iconColor,
                                        modifier = Modifier.size(if (isLandscape) 22.dp else 26.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 10.dp))

                            // Badge
                            Surface(
                                shape = CircleShape,
                                color = iconColor.copy(alpha = 0.15f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, iconColor.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = when {
                                        isTrialExpired -> t("Trial Expired")
                                        isMembershipExpired -> t("Membership Expired")
                                        isPending -> t("Pending Activation")
                                        else -> t("Membership Reminder")
                                    },
                                    color = iconColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 10.dp))

                            Text(
                                text = when {
                                    isTrialExpired || isMembershipExpired -> t("Renew now to continue watching")
                                    isPending -> t("Activate your account with a VIP or Basic pass")
                                    else -> t("Get a Membership Pass to unlock movies & series")
                                },
                                fontSize = if (isLandscape) 15.sp else 16.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                lineHeight = if (isLandscape) 19.sp else 21.sp
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = when {
                                    isTrialExpired -> t("Your free trial has expired. Choose a pass below to continue watching.")
                                    isMembershipExpired -> t("Your membership has expired. Choose a pass below to renew.")
                                    else -> t("Choose a VIP or Basic plan below to unlock unlimited streaming, HD playback, and downloads.")
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 15.sp
                            )

                            Spacer(modifier = Modifier.height(if (isLandscape) 10.dp else 16.dp))

                            // Tier Switcher Tabs (VIP vs Basic)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.wrapContentSize()
                            ) {
                                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = if (selectedTier == "vip") Color(0xFFF59E0B) else Color.Transparent,
                                        modifier = Modifier
                                            .tvFocusTarget(
                                                label = "VIP Plans",
                                                category = "TAB",
                                                shape = RoundedCornerShape(11.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(11.dp))
                                            .clickable { selectedTier = "vip" }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.WorkspacePremium,
                                                contentDescription = null,
                                                tint = if (selectedTier == "vip") Color(0xFF09090B) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "VIP Plans",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selectedTier == "vip") Color(0xFF09090B) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    val tabEmeraldBg = if (isDark) Emerald500 else Emerald600
                                    val tabEmeraldFg = if (isDark) Color.Black else Color.White
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = if (selectedTier == "basic") tabEmeraldBg else Color.Transparent,
                                        modifier = Modifier
                                            .tvFocusTarget(
                                                label = "Basic Plans",
                                                category = "TAB",
                                                shape = RoundedCornerShape(11.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(11.dp))
                                            .clickable { selectedTier = "basic" }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Bolt,
                                                contentDescription = null,
                                                tint = if (selectedTier == "basic") tabEmeraldFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Basic Plans",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selectedTier == "basic") tabEmeraldFg else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 12.dp))

                            Text(
                                text = if (selectedTier == "vip") {
                                    "VIP: Free demanding of 1 movie/day (other movies or series charge extra)"
                                } else {
                                    "Basic: Full HD streaming of all movies & series"
                                },
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )

                            Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 12.dp))

                            // 3 Plans Grid
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                plansToShow.forEach { plan ->
                                    PlanCardItem(
                                        plan = plan,
                                        isVip = selectedTier == "vip",
                                        onSelect = {
                                            isPopupOpen = false
                                            onNavigateToTopUp(plan.id)
                                        },
                                        languageManager = languageManager,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 18.dp))

                            // Footer Buttons
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .tvFocusTarget(
                                            label = t("View All Plans & Benefits"),
                                            category = "BUTTON",
                                            shape = RoundedCornerShape(8.dp),
                                            scaleOnFocus = 1.05f
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            isPopupOpen = false
                                            onNavigateToMembership()
                                        }
                                        .padding(vertical = 6.dp, horizontal = 8.dp)
                                ) {
                                    val ctaAmber = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                                    Icon(
                                        imageVector = Icons.Default.WorkspacePremium,
                                        contentDescription = null,
                                        tint = ctaAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = t("View All Plans & Benefits"),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ctaAmber
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = ctaAmber,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }

                                Text(
                                    text = t("Maybe Later"),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .tvFocusTarget(
                                            label = t("Maybe Later"),
                                            category = "BUTTON",
                                            shape = RoundedCornerShape(8.dp),
                                            scaleOnFocus = 1.08f
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            isPopupOpen = false
                                            hasDismissedInSession = true
                                            dismissPopupFor30Hours()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanCardItem(
    plan: UnifiedMembershipPlan,
    isVip: Boolean,
    onSelect: () -> Unit,
    languageManager: LanguageManager,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (plan.saveBadge.isNotEmpty() || plan.popular) {
        if (isVip) Color(0xFFF59E0B).copy(alpha = 0.5f) else Emerald500.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.9f else 0.7f),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        modifier = modifier
            .tvFocusTarget(
                label = "${plan.durationLabel} - ${formatPkrPrice(plan.price)}",
                category = "CARD",
                actionHint = "OK • Select",
                shape = RoundedCornerShape(16.dp),
                scaleOnFocus = 1.04f
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable { onSelect() }
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isVip) Color(0xFFF59E0B).copy(alpha = 0.2f) else Emerald500.copy(alpha = 0.2f),
                    modifier = Modifier.size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = plan.icon,
                            contentDescription = null,
                            tint = if (isVip) (if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)) else (if (isDark) Emerald500 else Emerald600),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                if (plan.saveBadge.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Emerald500.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = plan.saveBadge,
                            color = if (isDark) Emerald500 else Emerald700,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = plan.durationLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )

            Text(
                text = formatPkrPrice(plan.price),
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Rs ${plan.perMonth}/mo",
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    Text(
                        text = languageManager.getString("Select"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Default.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }
    }
}
