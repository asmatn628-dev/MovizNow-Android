package com.moviznow.app.ui.components

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.moviznow.app.data.context.AppLanguage
import com.moviznow.app.data.context.AppThemeMode
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.util.RoleUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileMenu(
    userProfile: UserProfile?,
    onDismiss: () -> Unit,
    onNavigate: (String) -> Unit,
    currentThemeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    currentLanguage: AppLanguage,
    onChangeLanguage: (AppLanguage) -> Unit,
    isRefreshingData: Boolean,
    onRefreshAppData: () -> Unit,
    onSubmitMovieRequest: (String, String, String?, (Boolean, String?) -> Unit) -> Unit,
    onSignOut: () -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var isHapticsEnabled by remember { mutableStateOf(true) }
    var showRequestDialog by remember { mutableStateOf(false) }

    val isGuest = remember(userProfile) { RoleUtils.isGuestUser(userProfile) }
    val role = if (isGuest) "guest" else (userProfile?.role ?: "user")
    val status = if (isGuest) "active" else RoleUtils.getEffectiveStatus(userProfile)

    val roleBadgeColor = when (role.lowercase()) {
        "admin" -> Color(0xFFA855F7)
        "owner", "vip" -> Color(0xFFF59E0B)
        "basic" -> Color(0xFF0284C7)
        "manager" -> Emerald500
        "content_manager" -> Color(0xFF3B82F6)
        "trial" -> Color(0xFFEAB308)
        else -> Color(0xFF71717A)
    }

    val statusBadgeColor = when (status.lowercase()) {
        "active" -> Emerald500
        "expired", "suspended" -> Color(0xFFEF4444)
        "pending" -> Color(0xFFF59E0B)
        else -> Color(0xFF71717A)
    }

    val profileListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val closeFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(90L)
        runCatching { closeFocusRequester.requestFocus() }
    }

    AnimatedModalDialog(
        visible = true,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        contentAlignment = Alignment.Center
    ) { animateAndDismiss ->
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
            ),
            tonalElevation = 6.dp,
            shadowElevation = 20.dp,
            modifier = modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .widthIn(max = 520.dp)
                .fillMaxHeight(0.95f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Profile & Quick Menu",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = animateAndDismiss,
                        modifier = Modifier
                            .size(34.dp)
                            .focusRequester(closeFocusRequester)
                            .tvFocusTarget(
                                label = "Close",
                                category = "BUTTON",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    thickness = 0.5.dp
                )

                LazyColumn(
                    state = profileListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .remoteStepScroll(listState = profileListState, stepDp = 220.dp)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
            // Profile Header Summary Banner
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(Emerald500.copy(alpha = 0.4f), Color(0xFF14B8A6).copy(alpha = 0.2f))
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Emerald500, Color(0xFF14B8A6), Color(0xFF06B6D4))
                                        )
                                    )
                                    .padding(2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (userProfile != null && userProfile.photoUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = userProfile.photoUrl,
                                            contentDescription = "Avatar",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 20.sp,
                                            color = Emerald500
                                        )
                                    }
                                }

                                // Status Dot
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .align(Alignment.BottomEnd)
                                        .clip(CircleShape)
                                        .background(statusBadgeColor)
                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userProfile?.displayName?.ifBlank { "Guest User" } ?: "Guest User",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = userProfile?.email?.ifBlank { userProfile.phone } ?: "Guest Mode",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = roleBadgeColor.copy(alpha = 0.15f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, roleBadgeColor.copy(alpha = 0.3f))
                                    ) {
                                        Text(
                                            text = (if (isGuest) "GUEST" else RoleUtils.getRoleDisplayLabel(role, false)).uppercase(),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            color = roleBadgeColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (!isGuest) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = statusBadgeColor.copy(alpha = 0.15f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, statusBadgeColor.copy(alpha = 0.3f))
                                        ) {
                                            Text(
                                                text = status.uppercase(),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                color = statusBadgeColor,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Guest CTA
                        if (isGuest) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Emerald500.copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "Login to Access All Features",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.sp,
                                        color = Emerald500
                                    )
                                    Text(
                                        text = "Sign in to unlock full movies, requests, and sync favorites across devices.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                    Button(
                                        onClick = {
                                            onDismiss()
                                            onLoginClick()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(36.dp)
                                    ) {
                                        Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sign In / Register", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        } else if (!userProfile?.expiryDate.isNullOrBlank()) {
                            // Member Expiry Row with Top-Up button
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("Expiry:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = formatExpiry(userProfile!!.expiryDate),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Button(
                                    onClick = {
                                        onDismiss()
                                        onNavigate("top_up")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(12.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Top-Up", fontSize = 11.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }

                        // Movie Requests section with (+) button
                        if (userProfile != null && !userProfile.isGuest) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "MOVIE REQUESTS",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "${userProfile.movieRequests.size} / 3",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Emerald500.copy(alpha = 0.15f),
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        IconButton(
                                            onClick = { showRequestDialog = true },
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = "New Request", tint = Emerald500, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }

                                if (userProfile.movieRequests.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        userProfile.movieRequests.take(3).forEach { req ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${req.title} ${if (req.type == "series") "(Series)" else if (!req.year.isNullOrBlank()) "(${req.year})" else ""}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = when (req.status) {
                                                        "added" -> Emerald500.copy(alpha = 0.15f)
                                                        "rejected" -> Color(0xFFEF4444).copy(alpha = 0.15f)
                                                        else -> Color(0xFFF59E0B).copy(alpha = 0.15f)
                                                    }
                                                ) {
                                                    Text(
                                                        text = req.status.uppercase(),
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = when (req.status) {
                                                            "added" -> Emerald500
                                                            "rejected" -> Color(0xFFEF4444)
                                                            else -> Color(0xFFF59E0B)
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Navigation Section
            item {
                SectionCard(title = "Navigation") {
                    MenuLinkItem(
                        icon = Icons.Default.Home,
                        title = "Home",
                        onClick = {
                            onDismiss()
                            onNavigate("home")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Movie,
                        title = "Movies",
                        onClick = {
                            onDismiss()
                            onNavigate("home")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Tv,
                        title = "Web Series",
                        onClick = {
                            onDismiss()
                            onNavigate("home")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.PlayCircle,
                        title = "Free Movies",
                        onClick = {
                            onDismiss()
                            onNavigate("free")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.CardGiftcard,
                        title = "Membership Plans",
                        onClick = {
                            onDismiss()
                            onNavigate("membership")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Star,
                        title = "Reviews & Ratings",
                        onClick = {
                            onDismiss()
                            onNavigate("reviews")
                        }
                    )
                }
            }

            // Saved Section
            item {
                SectionCard(title = "Saved") {
                    MenuLinkItem(
                        icon = Icons.Default.Bookmark,
                        title = "Watch Later",
                        onClick = {
                            onDismiss()
                            onNavigate("watch_later")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Favorite,
                        title = "Favorites",
                        onClick = {
                            onDismiss()
                            onNavigate("favorites")
                        }
                    )
                }
            }

            // Quick Preferences (Theme, Language, Haptics)
            item {
                SectionCard(title = "Preferences") {
                    // Theme Switcher Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Theme", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            ThemeButton(
                                icon = Icons.Default.LightMode,
                                isSelected = currentThemeMode == AppThemeMode.LIGHT,
                                onClick = { onChangeThemeMode(AppThemeMode.LIGHT) }
                            )
                            ThemeButton(
                                icon = Icons.Default.DarkMode,
                                isSelected = currentThemeMode == AppThemeMode.DARK,
                                onClick = { onChangeThemeMode(AppThemeMode.DARK) }
                            )
                            ThemeButton(
                                icon = Icons.Default.Devices,
                                isSelected = currentThemeMode == AppThemeMode.SYSTEM,
                                onClick = { onChangeThemeMode(AppThemeMode.SYSTEM) }
                            )
                        }
                    }

                    // Language Switcher Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Language", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f))
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            LangButton(
                                text = "EN",
                                isSelected = currentLanguage == AppLanguage.EN,
                                onClick = { onChangeLanguage(AppLanguage.EN) }
                            )
                            LangButton(
                                text = "Roman",
                                isSelected = currentLanguage == AppLanguage.UR_ROMAN,
                                onClick = { onChangeLanguage(AppLanguage.UR_ROMAN) }
                            )
                            LangButton(
                                text = "اردو",
                                isSelected = currentLanguage == AppLanguage.UR,
                                onClick = { onChangeLanguage(AppLanguage.UR) }
                            )
                        }
                    }

                    // Haptics Switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Haptics", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Switch(
                            checked = isHapticsEnabled,
                            onCheckedChange = {
                                isHapticsEnabled = it
                                if (it) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Emerald500
                            ),
                            modifier = Modifier.height(24.dp)
                        )
                    }
                }
            }

            // App & Account Section
            item {
                SectionCard(title = "App & Account") {
                    MenuLinkItem(
                        icon = Icons.Default.Info,
                        title = "About MovizNow",
                        onClick = {
                            onDismiss()
                            onNavigate("about")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Phone,
                        title = "Contact Support",
                        onClick = {
                            onDismiss()
                            onNavigate("contact")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Description,
                        title = "Terms of Service",
                        onClick = {
                            onDismiss()
                            onNavigate("terms")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Security,
                        title = "Privacy Policy",
                        onClick = {
                            onDismiss()
                            onNavigate("privacy")
                        }
                    )
                    MenuLinkItem(
                        icon = Icons.Default.Settings,
                        title = "Account Settings",
                        onClick = {
                            onDismiss()
                            onNavigate("account_settings")
                        }
                    )
                }
            }

            // Bottom Actions: Refresh App Data & Sign Out
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Refresh App Data Button
                    OutlinedButton(
                        onClick = {
                            if (!isRefreshingData) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRefreshAppData()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Emerald500),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .tvFocusTarget(
                                label = "Refresh App Data & Sync",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                    ) {
                        if (isRefreshingData) {
                            CircularProgressIndicator(
                                color = Emerald500,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Refreshing App Data...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Refresh App Data & Sync", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Sign Out / Sign In Button
                    if (userProfile != null && !userProfile.isGuest) {
                        Button(
                            onClick = {
                                onDismiss()
                                onSignOut()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFEF4444).copy(alpha = 0.15f),
                                contentColor = Color(0xFFEF4444)
                            ),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .tvFocusTarget(
                                    label = "Sign Out",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign Out", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    } else {
                        Button(
                            onClick = {
                                onDismiss()
                                onLoginClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .tvFocusTarget(
                                    label = "Sign In / Register",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign In / Register", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
            }
        }
    }

    // Movie / Series Request Dialog
    var reqTitle by remember { mutableStateOf("") }
    var reqType by remember { mutableStateOf("movie") }
    var reqYear by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }

    AnimatedModalDialog(
        visible = showRequestDialog,
        onDismissRequest = { if (!isSubmitting) showRequestDialog = false },
        style = ModalAnimationStyle.CONTAINER,
        dismissOnBackdropClick = !isSubmitting,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isSubmitting
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 460.dp)
                    .wrapContentHeight()
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (reqType == "series") "Request Series" else "Request Movie",
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(onClick = { showRequestDialog = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    Text(
                        text = "Tell us what you want to watch. We will add high quality links within 24 hours.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Type Toggle (Movie vs Series)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = { reqType = "movie" },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (reqType == "movie") Emerald500 else Color.Transparent,
                                contentColor = if (reqType == "movie") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Movie", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { reqType = "series" },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (reqType == "series") Emerald500 else Color.Transparent,
                                contentColor = if (reqType == "series") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Series", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    // Title Input
                    OutlinedTextField(
                        value = reqTitle,
                        onValueChange = { reqTitle = it },
                        label = { Text("Title") },
                        placeholder = { Text("e.g. Inception, Avatar...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Year Input (if movie)
                    if (reqType == "movie") {
                        OutlinedTextField(
                            value = reqYear,
                            onValueChange = { reqYear = it },
                            label = { Text("Year (Optional)") },
                            placeholder = { Text("e.g. 2024") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showRequestDialog = false },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                if (reqTitle.isBlank()) {
                                    Toast.makeText(context, "Please enter a title", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isSubmitting = true
                                onSubmitMovieRequest(reqTitle.trim(), reqType, reqYear.ifBlank { null }) { success, err ->
                                    isSubmitting = false
                                    if (success) {
                                        Toast.makeText(context, "Request submitted successfully!", Toast.LENGTH_SHORT).show()
                                        showRequestDialog = false
                                    } else {
                                        Toast.makeText(context, err ?: "Failed to submit request", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Submit", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title.uppercase(),
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp)
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = content
            )
        }
    }
}

@Composable
private fun MenuLinkItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = title,
                category = "BUTTON",
                shape = RoundedCornerShape(10.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Emerald500, modifier = Modifier.size(18.dp))
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ThemeButton(
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
        modifier = Modifier
            .size(32.dp)
            .tvFocusTarget(
                label = "Theme Option",
                category = "TAB",
                shape = RoundedCornerShape(8.dp),
                scaleOnFocus = 1.1f
            )
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun LangButton(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
        modifier = Modifier
            .tvFocusTarget(
                label = "Language $text",
                category = "TAB",
                shape = RoundedCornerShape(8.dp),
                scaleOnFocus = 1.1f
            )
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Black else FontWeight.Medium,
            color = if (isSelected) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatExpiry(raw: String): String {
    if (raw.equals("Lifetime", ignoreCase = true)) return "Lifetime"
    return try {
        val clean = raw.split("T")[0]
        val parts = clean.split("-")
        if (parts.size == 3) {
            val y = parts[0].toInt()
            val m = parts[1].toInt() - 1
            val d = parts[2].toInt()
            val cal = java.util.Calendar.getInstance().apply { set(y, m, d) }
            SimpleDateFormat("MMM dd, yyyy", Locale.US).format(cal.time)
        } else {
            raw
        }
    } catch (e: Exception) {
        raw
    }
}
