package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.billing.PlayBillingUiState
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.*
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.details.ContactSupportButtons
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700

@Composable
fun MembershipScreen(
    userProfile: UserProfile?,
    settings: AppSettings,
    trendingMovies: List<ContentItem> = emptyList(),
    playBillingState: PlayBillingUiState = PlayBillingUiState(),
    onPurchaseWithPlay: ((String) -> Unit)? = null,
    onRestorePlayPurchases: (() -> Unit)? = null,
    onSelectPlan: (String) -> Unit,
    onContentClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    val emeraldIcon = if (isDark) Emerald500 else Emerald600
    var selectedTier by remember { mutableStateOf("vip") }
    var selectedPlanId by remember { mutableStateOf("1m") }

    val currentPlans = if (selectedTier == "vip") VIP_PLANS else BASIC_PLANS
    val activePlan = remember(selectedPlanId, selectedTier) {
        ALL_MEMBERSHIP_PLANS.firstOrNull { it.id == selectedPlanId } ?: currentPlans.first()
    }

    val adminPhone = remember(settings.supportNumber) {
        settings.supportNumber.ifBlank { "03416286423" }.replace("+", "").replace("-", "")
    }

    fun openWhatsApp(plan: String, price: String) {
        val msg = "Assalam O Alaikum! I want to get the $plan plan for $price."
        com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, adminPhone, msg)
    }

    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
            .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
        contentPadding = PaddingValues(top = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {

        // 1. HERO HEADER WITH GUARANTEES RIBBON
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Ambient Top Glow Line
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color(0xFFF59E0B), Color.Transparent)
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFFF59E0B).copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WorkspacePremium,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "VIP MEMBERSHIP & PRICING",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.sp,
                                    color = Color(0xFFF59E0B)
                                )
                            }
                        }

                        Text(
                            text = "Simple, honest pricing",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )

                        Text(
                            text = "Pay per title, or join the group and get 6–7 fresh HD movies delivered every single day.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )

                        // Guarantees Ribbon
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(16.dp))
                                Text("Instant Activation", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = emeraldLabel)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Star, contentDescription = null, tint = if (isDark) Color(0xFFF59E0B) else Color(0xFFB45309), modifier = Modifier.size(16.dp))
                                Text("Daily Fresh HD", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isDark) Color(0xFFF59E0B) else Color(0xFFB45309))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFFA855F7), modifier = Modifier.size(16.dp))
                                Text("No Hidden Fees", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFA855F7))
                            }
                        }
                    }
                }
            }
        }

        // 2. INTERACTIVE MEMBERSHIP PLANS SELECTOR
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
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
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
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

                    // Plan Tier Switcher Tabs: VIP vs Basic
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
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "VIP Tier", shape = RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selectedTier == "vip") Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
                                        else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                    )
                                    .clickable {
                                        selectedTier = "vip"
                                        if (!VIP_PLANS.any { it.id == selectedPlanId }) selectedPlanId = "1m"
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = if (selectedTier == "vip") Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                    Text("VIP", fontWeight = FontWeight.Black, fontSize = 13.sp, color = if (selectedTier == "vip") Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "Basic Tier", shape = RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selectedTier == "basic") Brush.horizontalGradient(listOf(Color(0xFF0284C7), Color(0xFF2563EB)))
                                        else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                                    )
                                    .clickable {
                                        selectedTier = "basic"
                                        if (!BASIC_PLANS.any { it.id == selectedPlanId }) selectedPlanId = "basic_1m"
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.Bolt, contentDescription = null, tint = if (selectedTier == "basic") Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                    Text("Basic", fontWeight = FontWeight.Black, fontSize = 13.sp, color = if (selectedTier == "basic") Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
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
                                    .clickable { selectedPlanId = plan.id }
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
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
                                        Icon(plan.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(plan.name, fontWeight = FontWeight.Black, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                                                if (plan.headerBadge.isNotBlank()) {
                                                    Surface(shape = CircleShape, color = Color(0xFFF59E0B)) {
                                                        Text(plan.headerBadge, fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                    }
                                                }
                                            }
                                            Text(
                                                playBillingState.formattedPriceFor(plan.id) ?: "Rs. %,d".format(plan.price),
                                                fontWeight = FontWeight.Black,
                                                fontSize = 15.sp,
                                                color = emeraldLabel
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(2.dp))

                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                if (playBillingState.formattedPriceFor(plan.id) != null) "${plan.durationLabel} • Google Play"
                                                else "Rs. %,d / month".format(plan.perMonth),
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
                                                    Text(plan.saveBadge, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = emeraldLabel, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val activePlayPrice = playBillingState.formattedPriceFor(activePlan.id)
                    val displayActivePrice = activePlayPrice ?: "Rs. %,d".format(activePlan.price)

                    // Play Billing feedback banners
                    playBillingState.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFEF4444).copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                color = Color(0xFFEF4444),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }

                    playBillingState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Emerald500.copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                color = emeraldLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }

                    // Primary CTA: Play Store builds purchase strictly via Google Play Billing
                    if (BuildConfig.IS_PLAY_BUILD && onPurchaseWithPlay != null) {
                        Button(
                            onClick = { onPurchaseWithPlay(activePlan.id) },
                            enabled = !playBillingState.isBusy,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                            contentPadding = PaddingValues(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selectedTier == "vip") Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
                                    else Brush.horizontalGradient(listOf(Color(0xFF0284C7), Color(0xFF2563EB)))
                                )
                        ) {
                            if (playBillingState.isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Processing...", fontWeight = FontWeight.Black, fontSize = 14.sp, color = Color.White)
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Verified, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Subscribe on Google Play — $displayActivePrice",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    } else {
                        // Instant Action CTA Button -> Opens TopUpScreen (manual checkout + optional Play Billing)
                        Button(
                            onClick = { onSelectPlan(activePlan.id) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent
                            ),
                            contentPadding = PaddingValues(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .tvFocusTarget(
                                    label = "Subscribe Now — Rs. ${activePlan.price}",
                                    category = "BUTTON",
                                    actionHint = "OK • Subscribe",
                                    shape = RoundedCornerShape(16.dp),
                                    scaleOnFocus = 1.02f
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selectedTier == "vip") Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
                                    else Brush.horizontalGradient(listOf(Color(0xFF0284C7), Color(0xFF2563EB)))
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Subscribe Now — Rs. %,d".format(activePlan.price),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp,
                                    color = Color.White
                                )
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }

                        if (onPurchaseWithPlay != null && activePlayPrice != null) {
                            OutlinedButton(
                                onClick = { onPurchaseWithPlay(activePlan.id) },
                                enabled = !playBillingState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Text(
                                    text = if (playBillingState.isBusy) "Processing..." else "Pay with Google Play — $activePlayPrice",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = emeraldLabel
                                )
                            }
                        }
                    }

                    if (onRestorePlayPurchases != null && (BuildConfig.IS_PLAY_BUILD || playBillingState.offersByPlanId.isNotEmpty())) {
                        TextButton(
                            onClick = onRestorePlayPurchases,
                            enabled = !playBillingState.isBusy,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = "Restore Google Play Purchase",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 3. SIDE-BY-SIDE CLEAR DIFFERENCE COMPARISON TABLE
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = Emerald500.copy(alpha = 0.12f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f))
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Icon(Icons.Default.Shield, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("SIDE-BY-SIDE COMPARISON", fontSize = 10.sp, fontWeight = FontWeight.Black, color = emeraldLabel)
                        }
                    }

                    Text("Clear Difference Between Tiers", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                    Text("Choose the subscription tier that best matches your watching preferences and budget.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    // Table Layout
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            // Header Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Features", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1.5f))
                                Text("VIP", fontWeight = FontWeight.Black, fontSize = 12.sp, color = Color(0xFFF59E0B), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(0.7f))
                                Text("Basic", fontWeight = FontWeight.Black, fontSize = 12.sp, color = Color(0xFF0284C7), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(0.7f))
                            }

                            val rows = listOf(
                                Triple("All Movies & Series", true, true),
                                Triple("Full HD 1080p Streaming", true, true),
                                Triple("Titles & Description Translation", true, false),
                                Triple("Free Demanding (1 Movie/Day)\nOther movies or web series will charge extra", true, false),
                                Triple("Offline Access", true, false),
                                Triple("Priority 24/7 WhatsApp Support", true, false)
                            )

                            rows.forEachIndexed { idx, (feature, vipHas, basicHas) ->
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val parts = feature.split("\n", limit = 2)
                                    Column(modifier = Modifier.weight(1.5f)) {
                                        Text(
                                            text = parts[0],
                                            fontSize = 12.sp,
                                            fontWeight = if (!basicHas) FontWeight.Bold else FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (parts.size > 1) {
                                            Text(
                                                text = parts[1],
                                                fontSize = 10.sp,
                                                lineHeight = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Box(modifier = Modifier.weight(0.7f), contentAlignment = Alignment.Center) {
                                        if (vipHas) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Emerald500, modifier = Modifier.size(16.dp))
                                        else Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                    }
                                    Box(modifier = Modifier.weight(0.7f), contentAlignment = Alignment.Center) {
                                        if (basicHas) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Emerald500, modifier = Modifier.size(16.dp))
                                        else Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Pro Tip Box
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp))
                            Text(
                                text = "Pro-Tip: Choose VIP for unlimited HD streaming, downloads and free demanding of 1 movie per day (other movies or web series will charge extra), or select Basic for super budget-friendly daily streaming.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }

        // 4. BASIC PLANS SECTION
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Surface(shape = CircleShape, color = Color(0xFF0284C7).copy(alpha = 0.15f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("BASIC PLANS", fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color(0xFF0284C7))
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Basic Plans", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
                    Text("Full access to our entire catalog of HD movies and web series at budget-friendly prices.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }

                BASIC_PLANS.forEach { plan ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (plan.popular) 2.dp else 1.dp,
                            color = if (plan.popular) Color(0xFF0284C7) else Color(0xFF0284C7).copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = CircleShape, color = Color(0xFF0284C7).copy(alpha = 0.15f)) {
                                    Text(
                                        text = when (plan.id) {
                                            "basic_1m" -> "ENTRY LEVEL"
                                            "basic_3m" -> "QUARTERLY"
                                            "basic_6m" -> "SEMI-ANNUAL"
                                            else -> "ANNUAL PASS"
                                        },
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFF0284C7),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (plan.saveBadge.isNotBlank()) {
                                    Surface(shape = CircleShape, color = Color(0xFF0284C7)) {
                                        Text(plan.saveBadge, fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }

                            Text(plan.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                            val basicPlayPrice = playBillingState.formattedPriceFor(plan.id)
                            Text(basicPlayPrice ?: "PKR %,d".format(plan.price), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color(0xFF0284C7))
                            Text(
                                if (basicPlayPrice != null) "${plan.durationLabel} • Google Play" else "≈ PKR %,d/month".format(plan.perMonth),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(14.dp))
                                    Text("All movies & web series", fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(14.dp))
                                    Text("Full HD 1080p quality", fontSize = 12.sp)
                                }
                            }

                            val usePlayDirect = BuildConfig.IS_PLAY_BUILD && onPurchaseWithPlay != null
                            Button(
                                onClick = {
                                    if (usePlayDirect) onPurchaseWithPlay!!(plan.id) else onSelectPlan(plan.id)
                                },
                                enabled = !usePlayDirect || !playBillingState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .tvFocusTarget(
                                        label = "Join ${plan.name}",
                                        category = "BUTTON",
                                        actionHint = "OK • Join",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            ) {
                                Text(
                                    if (usePlayDirect) "Subscribe on Google Play" else "Join ${plan.name}",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. PAY PER TITLE SECTION (hidden on strict Play Store builds for Payments policy compliance)
        if (!BuildConfig.IS_PLAY_BUILD) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Emerald500.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text("Pay Per Title", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                            Text("Ideal if you just want specific movies or series on demand", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    PAY_PER_TITLE_PLANS.forEach { itemPlan ->
                        Card(
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = CircleShape, color = Emerald500.copy(alpha = 0.15f)) {
                                        Text(itemPlan.badge, fontSize = 9.sp, fontWeight = FontWeight.Black, color = emeraldLabel, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                    Icon(if (itemPlan.id == "single_movie") Icons.Default.Movie else Icons.Default.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                }

                                Text(itemPlan.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                                Text("PKR %,d".format(itemPlan.price), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = emeraldLabel)
                                Text(itemPlan.subtitle, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemPlan.features.forEach { feat ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                            Text(feat, fontSize = 12.sp)
                                        }
                                    }
                                }

                                Button(
                                    onClick = { openWhatsApp(itemPlan.name, "PKR ${itemPlan.price}") },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .tvFocusTarget(
                                            label = "Get ${itemPlan.name} on WhatsApp",
                                            category = "BUTTON",
                                            actionHint = "OK • WhatsApp",
                                            shape = RoundedCornerShape(14.dp),
                                            scaleOnFocus = 1.02f
                                        )
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Default.Chat, contentDescription = null, tint = Color(0xFF25D366), modifier = Modifier.size(16.dp))
                                        Text("Get on WhatsApp", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. VIP MEMBERSHIP PLANS SECTION
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Surface(shape = CircleShape, color = Color(0xFFE11D48).copy(alpha = 0.15f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFE11D48), modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("SAVE UP TO 44% WITH VIP PASSES", fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color(0xFFE11D48))
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("VIP Membership Plans", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
                    Text("Unlimited premium HD streaming, daily 6–7 HD movies on WhatsApp, plus free demanding of 1 movie per day (other movies or web series will charge extra).", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }

                // Explicit VIP Guarantee Box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Emerald500.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(20.dp))
                        Text(
                            text = "VIP Guarantee: Unlimited High-Speed HD Streaming & Direct Downloads",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            color = emeraldLabel
                        )
                    }
                }

                // VIP 1M, 3M, 6M, 1Y
                VIP_PLANS.filter { it.id != "2y" }.forEach { plan ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (plan.popular) 2.dp else 1.dp,
                            color = if (plan.popular) Color(0xFFF59E0B) else Emerald500.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(plan.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                                Surface(shape = CircleShape, color = Emerald500.copy(alpha = 0.15f)) {
                                    Text("VIP PASS", fontSize = 9.sp, fontWeight = FontWeight.Black, color = emeraldLabel, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }

                            val vipPlayPrice = playBillingState.formattedPriceFor(plan.id)
                            Text(vipPlayPrice ?: "PKR %,d".format(plan.price), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = emeraldLabel)
                            Text(
                                if (vipPlayPrice != null) "${plan.durationLabel} • Google Play" else "≈ PKR %,d/month".format(plan.perMonth),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                    Text("Unlimited HD Streaming & Downloads", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                    Text("Daily 6–7 HD movies", fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                    Text("Latest web series", fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.padding(top = 2.dp).size(14.dp))
                                    Text("Free demanding: 1 movie per day (other movies or series charge extra)", fontSize = 12.sp, lineHeight = 16.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                    Text("Priority WhatsApp support", fontSize = 12.sp)
                                }
                            }

                            val usePlayDirect = BuildConfig.IS_PLAY_BUILD && onPurchaseWithPlay != null
                            Button(
                                onClick = {
                                    if (usePlayDirect) onPurchaseWithPlay!!(plan.id) else onSelectPlan(plan.id)
                                },
                                enabled = !usePlayDirect || !playBillingState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (plan.popular) Color(0xFFF59E0B) else emeraldBtnBg,
                                    contentColor = if (plan.popular) Color.Black else emeraldBtnFg
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .tvFocusTarget(
                                        label = if (plan.id == "1y") "Join 1-Year VIP" else "Join ${plan.name}",
                                        category = "BUTTON",
                                        actionHint = "OK • Join",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            ) {
                                Text(
                                    text = if (usePlayDirect) {
                                        "Subscribe on Google Play"
                                    } else if (plan.id == "1y") {
                                        "Join 1-Year VIP"
                                    } else {
                                        "Join VIP Now"
                                    },
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // 2 Years VIP Mega Banner
                val plan2Y = VIP_PLANS.first { it.id == "2y" }
                val plan2YPlayPrice = playBillingState.formattedPriceFor(plan2Y.id)
                val usePlayDirect2Y = BuildConfig.IS_PLAY_BUILD && onPurchaseWithPlay != null
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFA855F7)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = Color(0xFFA855F7).copy(alpha = 0.2f)) {
                                Text("✨ UNLIMITED HD STREAMING & DOWNLOADS", fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color(0xFFA855F7), modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            Surface(shape = CircleShape, color = Color(0xFFE11D48)) {
                                Text("👑 Mega VIP • Save 44%", fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }

                        Text("2 Years VIP Pass", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(plan2YPlayPrice ?: "PKR %,d".format(plan2Y.price), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = Color(0xFFA855F7))
                            Text(
                                if (plan2YPlayPrice != null) "2 Years • Google Play" else "≈ PKR %,d/month".format(plan2Y.perMonth),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (plan2YPlayPrice == null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("PKR 7,200", fontSize = 13.sp, textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFE11D48).copy(alpha = 0.15f)) {
                                    Text("Save PKR 3,200", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color(0xFFE11D48), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                        }

                        Text(
                            text = "Includes free demanding of 1 movie per day (other movies or web series will charge extra).",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFC084FC)
                        )

                        Button(
                            onClick = {
                                if (usePlayDirect2Y) onPurchaseWithPlay!!("2y") else onSelectPlan("2y")
                            },
                            enabled = !usePlayDirect2Y || !playBillingState.isBusy,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                            contentPadding = PaddingValues(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .tvFocusTarget(
                                    label = "Join 2-Year VIP Pass",
                                    category = "BUTTON",
                                    actionHint = "OK • Join",
                                    shape = RoundedCornerShape(16.dp),
                                    scaleOnFocus = 1.02f
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.horizontalGradient(listOf(Color(0xFFE11D48), Color(0xFFA855F7), Color(0xFFF59E0B))))
                        ) {
                            Text(
                                if (usePlayDirect2Y) "Subscribe on Google Play" else "Join 2-Year VIP Pass",
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // 7. FEATURE BADGES GRID
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = Emerald500, modifier = Modifier.size(24.dp))
                        Text("Daily 6–7 Movies", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Text("Fresh HD catalog", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Tv, contentDescription = null, tint = Color(0xFFA855F7), modifier = Modifier.size(24.dp))
                        Text("Latest Series", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Text("Full releases", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.HighQuality, contentDescription = null, tint = Color(0xFF0D9488), modifier = Modifier.size(24.dp))
                        Text("1080p Quality", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Text("Zero loss", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Chat, contentDescription = null, tint = Color(0xFF25D366), modifier = Modifier.size(24.dp))
                        Text("Priority Support", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Text("WhatsApp care", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // 8. TRENDING MOVIES SECTION
        if (trendingMovies.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(20.dp))
                            Text("Trending Movies", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(trendingMovies.take(10)) { movie ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .width(110.dp)
                                    .aspectRatio(2f / 3f)
                                    .tvFocusTarget(
                                        label = movie.title,
                                        category = "CONTENT",
                                        actionHint = "OK • Open",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                    .clickable { onContentClick(movie.id) }
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    val posterRequest = remember(movie.posterUrl) {
                                        buildPosterImageRequest(context, movie.posterUrl, isSmall = true)
                                    }
                                    AsyncImage(
                                        model = posterRequest,
                                        contentDescription = movie.title,
                                        contentScale = ContentScale.Crop,
                                        filterQuality = FilterQuality.High,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 9. SUPPORT BUTTONS
        item {
            ContactSupportButtons(
                content = null,
                userProfile = userProfile
            )
        }
    }
}
