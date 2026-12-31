package com.moviznow.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.billing.PlayBillingUiState
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.*
import com.moviznow.app.ui.components.payment.PaymentVerificationForm
import com.moviznow.app.ui.components.payment.PreviousOrders
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700

@Composable
fun TopUpScreen(
    userProfile: UserProfile?,
    settings: AppSettings,
    initialPlanId: String? = null,
    playBillingState: PlayBillingUiState = PlayBillingUiState(),
    onPurchaseWithPlay: ((String) -> Unit)? = null,
    onRestorePlayPurchases: (() -> Unit)? = null,
    onBackClick: () -> Unit,
    onNavigateHome: () -> Unit,
    onSubmitOrder: (OrderRecord, (Boolean, String?) -> Unit) -> Unit,
    onCancelOrder: (String) -> Unit,
    onClearCart: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    var selectedTier by remember(initialPlanId) { mutableStateOf(if (initialPlanId?.startsWith("basic") == true) "basic" else "vip") }
    var selectedPlanId by remember(initialPlanId) { mutableStateOf(initialPlanId ?: "1m") }

    val currentPlans = if (selectedTier == "vip") VIP_PLANS else BASIC_PLANS
    val activePlan = remember(selectedPlanId, selectedTier) {
        ALL_MEMBERSHIP_PLANS.firstOrNull { it.id == selectedPlanId } ?: currentPlans.first()
    }

    // Pending Order Check (only 1 pending membership order allowed at a time)
    val pendingMembershipOrder = remember(userProfile?.orders) {
        userProfile?.orders?.firstOrNull {
            it.status.equals("pending", ignoreCase = true) && it.type.equals("membership", ignoreCase = true)
        }
    }

    var completedOrder by remember { mutableStateOf<OrderRecord?>(null) }

    // Immediately dismiss the "Order Submitted" banner if the order is cancelled or no longer pending
    LaunchedEffect(userProfile?.orders, completedOrder?.id) {
        val currentCompletedId = completedOrder?.id ?: return@LaunchedEffect
        val matched = userProfile?.orders.orEmpty().firstOrNull { it.id == currentCompletedId }
        if (matched != null && !matched.status.equals("pending", ignoreCase = true)) {
            completedOrder = null
        }
    }

    val isExpired = userProfile?.status == "expired"
    val actionText = if (isExpired && userProfile?.role == "user") "Renew" else "Top Up"

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier.tvFocusTarget(label = "Back", shape = CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Emerald500, Color(0xFF0D9488)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Text(
                            text = "Top Up Membership",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
            contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Gradient Banner
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF059669), // Emerald600
                                    Color(0xFF0D9488), // Teal600
                                    Color(0xFF0E7490)  // Cyan700
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.18f)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WorkspacePremium,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "MEMBERSHIP PLANS",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color.White
                                )
                            }
                        }

                        Text(
                            text = "$actionText Your Subscription",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )

                        Text(
                            text = if (BuildConfig.IS_PLAY_BUILD) {
                                "Select your plan duration and activate your membership instantly with Google Play."
                            } else {
                                "Select your plan duration, send payment, and submit proof for admin verification and approval."
                            },
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // 2. Order Submitted Card (shown immediately after submitting until cancelled/processed)
            if (completedOrder != null) {
                item {
                    LaunchedEffect(completedOrder?.id) {
                        listState.animateScrollToItem(0)
                    }
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.12f)),
                        border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF59E0B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFF59E0B).copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = "⏳ PENDING ADMIN APPROVAL",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.sp,
                                    color = Color(0xFFD97706),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }

                            Text(
                                text = "Order Submitted Successfully!",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = "Your payment proof for ${activePlan.name} has been received. Admin has been notified and will approve your membership shortly.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Order #${completedOrder!!.id}",
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Rs. %,d".format(completedOrder!!.amount),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp,
                                        color = emeraldLabel
                                    )
                                }
                            }

                            Button(
                                onClick = onNavigateHome,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Back to Home",
                                        category = "BUTTON",
                                        actionHint = "OK • Home",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            ) {
                                Text("Back to Home", fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }

            // 3. Pending Order Active Alert
            if (pendingMembershipOrder != null && completedOrder == null) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.12f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text(
                                    text = "Pending Order Active",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Color(0xFFF59E0B)
                                )
                                Text(
                                    text = "Order #${pendingMembershipOrder.id} (${pendingMembershipOrder.planName.ifBlank { "Membership" }}) is pending admin review. Only 1 pending membership order can be placed at a time until it is approved, declined, or cancelled in Previous Orders below.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 4. Interactive Membership Plans Selector Card (hidden when a pending membership order exists)
            if (completedOrder == null && pendingMembershipOrder == null) {
                item {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            // Header
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        imageVector = Icons.Default.WorkspacePremium,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Membership Plans",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = Emerald500.copy(alpha = 0.12f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f))
                                ) {
                                    Text(
                                        text = activePlan.name,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp,
                                        color = emeraldLabel,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // Tier Switcher Tabs: VIP vs Basic
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // VIP Tab
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvFocusTarget(
                                                label = "VIP Plans Tab",
                                                category = "TAB",
                                                actionHint = "OK • Select",
                                                shape = RoundedCornerShape(12.dp),
                                                scaleOnFocus = 1.02f
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (selectedTier == "vip") {
                                                    Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
                                                } else {
                                                    Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                                }
                                            )
                                            .clickable {
                                                selectedTier = "vip"
                                                if (!VIP_PLANS.any { it.id == selectedPlanId }) {
                                                    selectedPlanId = "1m"
                                                }
                                            }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.WorkspacePremium,
                                                contentDescription = null,
                                                tint = if (selectedTier == "vip") Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "VIP",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.sp,
                                                color = if (selectedTier == "vip") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Basic Tab
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvFocusTarget(
                                                label = "Basic Plans Tab",
                                                category = "TAB",
                                                actionHint = "OK • Select",
                                                shape = RoundedCornerShape(12.dp),
                                                scaleOnFocus = 1.02f
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (selectedTier == "basic") {
                                                    Brush.horizontalGradient(listOf(Color(0xFF0284C7), Color(0xFF2563EB)))
                                                } else {
                                                    Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                                }
                                            )
                                            .clickable {
                                                selectedTier = "basic"
                                                if (!BASIC_PLANS.any { it.id == selectedPlanId }) {
                                                    selectedPlanId = "basic_1m"
                                                }
                                            }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(
                                                imageVector = Icons.Default.Bolt,
                                                contentDescription = null,
                                                tint = if (selectedTier == "basic") Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Basic",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.sp,
                                                color = if (selectedTier == "basic") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            // Tier Summary Callout
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selectedTier == "vip") Color(0xFFF59E0B).copy(alpha = 0.12f) else Color(0xFF0284C7).copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (selectedTier == "vip") Color(0xFFF59E0B).copy(alpha = 0.3f) else Color(0xFF0284C7).copy(alpha = 0.3f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (selectedTier == "vip") {
                                        "VIP includes unlimited HD streaming, downloads & free demanding of 1 movie per day (other movies or web series will charge extra)."
                                    } else {
                                        "Basic includes full HD 1080p streaming of all movies & web series (no free demanding, offline access, or translation)."
                                    },
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }

                            // Plan Items List
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                currentPlans.forEach { plan ->
                                    val isSelected = plan.id == activePlan.id
                                    val is2Y = plan.id == "2y"
                                    val is1Y = plan.id == "1y"

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvFocusTarget(
                                                label = "${plan.name} - ${playBillingState.formattedPriceFor(plan.id) ?: "Rs. ${plan.price}"}",
                                                category = "PLAN",
                                                actionHint = "OK • Select",
                                                shape = RoundedCornerShape(18.dp),
                                                scaleOnFocus = 1.02f
                                            )
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(
                                                if (isSelected) {
                                                    if (is2Y) Color(0xFF581C87).copy(alpha = 0.2f)
                                                    else if (is1Y) Color(0xFFF59E0B).copy(alpha = 0.15f)
                                                    else Emerald500.copy(alpha = 0.12f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                                }
                                            )
                                            .border(
                                                width = if (isSelected) 2.dp else 1.dp,
                                                color = if (isSelected) {
                                                    if (is2Y) Color(0xFFA855F7)
                                                    else if (is1Y) Color(0xFFF59E0B)
                                                    else Emerald500
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                },
                                                shape = RoundedCornerShape(18.dp)
                                            )
                                            .clickable {
                                                selectedPlanId = plan.id
                                            }
                                            .padding(14.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            // Icon Box
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (is2Y) Brush.linearGradient(listOf(Color(0xFFE11D48), Color(0xFFA855F7), Color(0xFFF59E0B)))
                                                        else if (is1Y) Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
                                                        else if (selectedTier == "basic") Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF2563EB)))
                                                        else Brush.linearGradient(listOf(Color(0xFF059669), Color(0xFF0D9488)))
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = plan.icon,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }

                                            // Plan Details
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .padding(end = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = plan.name,
                                                            modifier = Modifier.weight(1f, fill = false),
                                                            fontWeight = FontWeight.Black,
                                                            fontSize = 14.sp,
                                                            maxLines = 1,
                                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        if (plan.headerBadge.isNotBlank()) {
                                                            Surface(
                                                                shape = CircleShape,
                                                                color = Color(0xFFF59E0B)
                                                            ) {
                                                                Text(
                                                                    text = plan.headerBadge,
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Black,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                    color = Color.White,
                                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                    }

                                                    val cardPlayPrice = playBillingState.formattedPriceFor(plan.id)
                                                    Text(
                                                        text = cardPlayPrice ?: "Rs. %,d".format(plan.price),
                                                        fontWeight = FontWeight.Black,
                                                        fontSize = 15.sp,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        color = emeraldLabel
                                                    )
                                                }

                                                Spacer(modifier = Modifier.height(2.dp))

                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    val cardPlayPrice = playBillingState.formattedPriceFor(plan.id)
                                                    Text(
                                                        text = if (cardPlayPrice != null) "${plan.durationLabel} • Google Play" else "Rs. %,d / month".format(plan.perMonth),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    if (plan.saveBadge.isNotBlank()) {
                                                        Surface(
                                                            shape = RoundedCornerShape(4.dp),
                                                            color = Emerald500.copy(alpha = 0.15f),
                                                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f))
                                                        ) {
                                                            Text(
                                                                text = plan.saveBadge,
                                                                fontSize = 9.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                color = emeraldLabel,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Total Amount Divider & Summary
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Amount",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = playBillingState.formattedPriceFor(activePlan.id) ?: "Rs. %,d".format(activePlan.price),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                    color = emeraldLabel
                                )
                            }
                        }
                    }
                }

                // 5. Google Play Subscription Checkout (mandatory on IS_PLAY_BUILD, optional when offers load)
                if (onPurchaseWithPlay != null && (BuildConfig.IS_PLAY_BUILD || playBillingState.offersByPlanId.containsKey(activePlan.id))) {
                    item {
                        val playPrice = playBillingState.formattedPriceFor(activePlan.id)
                            ?: "Rs. %,d".format(activePlan.price)
                        Card(
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.Verified, contentDescription = null, tint = Emerald500, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Google Play Instant Subscription",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "Instant activation via Google Play. Manage or cancel anytime from Play Store Subscriptions.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                playBillingState.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                                    Text(text = err, fontSize = 12.sp, color = Color(0xFFEF4444))
                                }
                                playBillingState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                                    Text(text = msg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = emeraldLabel)
                                }

                                Button(
                                    onClick = { onPurchaseWithPlay(activePlan.id) },
                                    enabled = !playBillingState.isBusy,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    if (playBillingState.isBusy) {
                                        CircularProgressIndicator(
                                            color = emeraldBtnFg,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Processing...", fontWeight = FontWeight.Bold)
                                    } else {
                                        Text(
                                            text = "Subscribe with Google Play — $playPrice",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.sp
                                        )
                                    }
                                }

                                if (onRestorePlayPurchases != null) {
                                    TextButton(
                                        onClick = onRestorePlayPurchases,
                                        enabled = !playBillingState.isBusy,
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    ) {
                                        Text("Restore Purchase", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Embedded Manual Payment Verification Form (hidden on strict Play Store builds)
                if (!BuildConfig.IS_PLAY_BUILD) {
                    item {
                        PaymentVerificationForm(
                            orderType = "membership",
                            amount = activePlan.price,
                            userProfile = userProfile,
                            settings = settings,
                            planName = activePlan.name,
                            planRole = activePlan.planRole,
                            months = activePlan.months,
                            onOrderCompleted = { order ->
                                completedOrder = order
                                onClearCart()
                            },
                            onSubmitOrder = onSubmitOrder
                        )
                    }
                }
            }

            // 6. Previous Orders Accordion
            item {
                PreviousOrders(
                    orders = userProfile?.orders.orEmpty(),
                    userProfile = userProfile,
                    settings = settings,
                    onCancelOrder = { cancelledOrderId ->
                        if (completedOrder?.id == cancelledOrderId) {
                            completedOrder = null
                        }
                        onCancelOrder(cancelledOrderId)
                    }
                )
            }
        }
    }
}
