package com.moviznow.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald700

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(
    onBackClick: () -> Unit,
    userProfile: UserProfile? = null,
    settings: AppSettings? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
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
                                .background(Emerald500.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Privacy Policy",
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
                            listOf(Emerald500.copy(alpha = 0.5f), Color(0xFF14B8A6).copy(alpha = 0.3f))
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
                            color = Emerald500.copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
                        ) {
                            Text(
                                text = "UPDATED FOR 2027",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = emeraldLabel,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }

                        Text(
                            text = "Privacy Policy",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Your privacy and trust are our top priorities at $appName.",
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 8 Policy Sections
            item {
                PolicySectionCard(
                    icon = Icons.Default.Visibility,
                    iconTint = Emerald500,
                    title = "1. Information We Collect",
                    body = "When you create an account, log in, or interact with $appName, we collect only the necessary information to provide you with seamless media streaming:\n\n• Account Information: Display Name, Email address, Profile photo, and WhatsApp phone number.\n• Usage & Preferences: Watchlist, Favorites, language choice, and playback status.\n• Device Details: Android OS version, model, and display metrics for optimized streaming."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.Payment,
                    iconTint = Color(0xFF3B82F6),
                    title = "2. Payment Verification Information",
                    body = "When you purchase a VIP or Basic membership:\n\n• We collect transaction reference IDs, sender name/title, and timestamp to verify payments against bank alerts.\n• We do NOT collect, store, or process credit card numbers or banking passwords.\n• Payment screenshots submitted during order creation are used solely for optical verification and are purged or minimized to protect your privacy."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.VpnKey,
                    iconTint = Color(0xFF9333EA),
                    title = "3. Google OAuth & Services",
                    body = "If you sign in using Google Sign-In:\n\n• We only access your basic public profile information (name, email, avatar) provided by Google.\n• We strictly adhere to Google API Services User Data Policy. Your Google account data is never sold or used for behavioral advertising."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.Storage,
                    iconTint = Color(0xFFF59E0B),
                    title = "4. Local Storage & Client Caching",
                    body = "$appName utilizes secure Android internal storage and Room/DataStore caches on your device. This allows instant offline app loading, fast video stream metadata retrieval, and seamless state persistence between app sessions."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.Notifications,
                    iconTint = Color(0xFFF43F5E),
                    title = "5. Push Notifications & Communications",
                    body = "With your permission, we may send FCM device notifications regarding:\n\n• New high-definition movie and series uploads.\n• Critical membership renewal and expiration warnings.\n• Order approval and activation notifications."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.Lock,
                    iconTint = Color(0xFF10B981),
                    title = "6. Data Security & Storage",
                    body = "All communication with $appName is protected using industry-standard TLS encryption. Your cloud profile is guarded behind zero-trust Firestore security rules, ensuring only authenticated users can access their personal data."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.Delete,
                    iconTint = Color(0xFFEF4444),
                    title = "7. User Rights & Account Deletion",
                    body = "You retain full control over your personal data. You can update your display name, phone number, and notification preferences at any time in Account Settings. To request complete account deletion, contact our support team via WhatsApp."
                )
            }

            item {
                PolicySectionCard(
                    icon = Icons.Default.SupportAgent,
                    iconTint = Color(0xFF14B8A6),
                    title = "8. Contacting Our Data Protection Team",
                    body = "If you have questions, concerns, or requests regarding this Privacy Policy or your data, our team is readily reachable on WhatsApp 24/7."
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
private fun PolicySectionCard(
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
