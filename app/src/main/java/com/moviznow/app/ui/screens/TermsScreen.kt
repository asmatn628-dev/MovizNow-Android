package com.moviznow.app.ui.screens

import androidx.compose.foundation.background
import com.moviznow.app.BuildConfig
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.LocalTvFocusController
import com.moviznow.app.ui.components.details.ContactSupportButtons
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermsScreen(
    onBackClick: () -> Unit,
    userProfile: UserProfile? = null,
    settings: AppSettings? = null,
    modifier: Modifier = Modifier
) {
    val appName = settings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow"
    val listState = rememberLazyListState()
    val listFocusRequester = remember { FocusRequester() }
    val tvFocusController = LocalTvFocusController.current

    LaunchedEffect(tvFocusController.isRemoteMode) {
        if (tvFocusController.isRemoteMode) {
            runCatching { listFocusRequester.requestFocus() }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF3B82F6).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Gavel,
                                contentDescription = null,
                                tint = Color(0xFF3B82F6),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Terms of Service",
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .focusProperties { down = listFocusRequester }
                            .tvFocusTarget(label = "Back", shape = CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                ),
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .remoteStepScroll(
                    listState = listState,
                    stepDp = 180.dp,
                    isReadingPage = true,
                    focusRequester = listFocusRequester
                ),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Header
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF3B82F6).copy(alpha = 0.5f), Color(0xFF6366F1).copy(alpha = 0.3f))
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF3B82F6).copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.3f))
                        ) {
                            Text(
                                text = "LEGAL AGREEMENT",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFF3B82F6),
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }

                        Text(
                            text = "Terms of Service",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Please review our terms of service before using $appName.",
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 8 Terms Sections
            item {
                TermsSectionCard(
                    icon = Icons.Default.CheckCircle,
                    iconTint = Emerald500,
                    title = "1. Acceptance of Terms",
                    body = "By downloading, accessing, or using the $appName Android application, you agree to be bound by these Terms of Service and our Privacy Policy. If you do not agree with any part of these terms, you must discontinue the use of our services immediately."
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Group,
                    iconTint = Color(0xFF3B82F6),
                    title = "2. User Accounts & Eligibility",
                    body = "To access premium features, you must register an account using a valid email address or authorized mobile number:\n\n• You agree to provide accurate and truthful information.\n• You may not share or resell your VIP or Basic membership account credentials to third parties.\n• We reserve the right to suspend accounts that violate safety guidelines or abuse system resources."
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Payment,
                    iconTint = Color(0xFF9333EA),
                    title = "3. Membership Plans & Payments",
                    body = if (BuildConfig.IS_PLAY_BUILD) {
                        "$appName offers free trial access and premium (Basic / VIP) subscription passes through Google Play Billing:\n\n• Secure Google Play Checkout: All subscriptions are processed and managed directly by Google Play.\n• Manage Anytime: View, renew, or cancel your subscription from Google Play Store Subscriptions.\n• Pricing: Localized prices are displayed inside Google Play before you confirm."
                    } else {
                        "$appName offers free trial access, pay-per-title purchases, and premium (Basic / VIP) subscription plans:\n\n• Manual Payment Verification: Payments via EasyPaisa, JazzCash, NayaPay, or SadaPay are verified automatically or manually by our admin team.\n• No Hidden Recurring Charges: We never automatically deduct payments from your accounts without your manual submission.\n• Pricing: Plan prices are listed in Pakistani Rupees (PKR)."
                    }
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Refresh,
                    iconTint = Color(0xFFF59E0B),
                    title = "4. Refund & Cancellation Policy",
                    body = if (BuildConfig.IS_PLAY_BUILD) {
                        "Because digital streaming permissions are granted immediately upon confirmation:\n\n• Google Play manages cancellations and refund requests according to Google Play's refund policy.\n• If you need help syncing an active Google Play pass, use Restore Google Play Purchase on the Membership screen or contact support."
                    } else {
                        "Because digital streaming permissions are granted immediately upon order approval:\n\n• Completed and approved membership orders are generally non-refundable once activated.\n• If you made a duplicate payment error, contact our WhatsApp support team within 24 hours with your transaction proof for an immediate adjustment.\n• You can cancel any pending order at any time directly from Previous Orders."
                    }
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Balance,
                    iconTint = Color(0xFFF43F5E),
                    title = "5. Content Availability & DMCA Notice",
                    body = "$appName acts as a media indexer and delivery platform. While we strive to maintain complete uptime and pristine 1080p links, titles and links may be updated periodically. For copyright notifications, contact our support team."
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Block,
                    iconTint = Color(0xFFEF4444),
                    title = "6. User Conduct & Acceptable Use",
                    body = "Users agree not to scrape, reverse-engineer, or attempt to compromise app infrastructure or API endpoints. Respectful, professional communication is required in all WhatsApp support interactions."
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.Security,
                    iconTint = Color(0xFF10B981),
                    title = "7. Limitation of Liability",
                    body = "$appName provides streaming services on an 'as is' and 'as available' basis. We are not liable for external third-party ISP outages, mobile network carrier throttling, or player incompatibility."
                )
            }

            item {
                TermsSectionCard(
                    icon = Icons.Default.SupportAgent,
                    iconTint = Color(0xFF14B8A6),
                    title = "8. Changes to Terms & Contact",
                    body = "We may update these terms periodically to reflect new platform capabilities. If you have questions about these Terms of Service, contact us on WhatsApp anytime."
                )
            }

            // Bottom support
            item {
                ContactSupportButtons(
                    content = null,
                    userProfile = userProfile,
                    modifier = Modifier.fillMaxWidth(),
                    upFocusRequester = listFocusRequester
                )
            }
        }
    }
}

@Composable
private fun TermsSectionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    body: String
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(iconTint.copy(alpha = 0.25f), Color.Transparent))),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconTint.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = title,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = body,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }
    }
}
