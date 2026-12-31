package com.moviznow.app.ui.components

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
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

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val emeraldBtnBg = if (isDark) Emerald500 else Color(0xFF059669)
    val emeraldBtnFg = if (isDark) Color.Black else Color.White

    val roleBadgeColor = when (role.lowercase()) {
        "admin" -> if (isDark) Color(0xFFC084FC) else Color(0xFF7E22CE)
        "owner", "vip" -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        "basic" -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)
        "manager" -> emeraldAccent
        "content_manager" -> if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
        "trial" -> if (isDark) Color(0xFFFACC15) else Color(0xFFA16207)
        else -> if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    }

    val statusBadgeColor = when (status.lowercase()) {
        "active" -> emeraldAccent
        "expired", "suspended" -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
        "pending" -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        else -> if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    }

    val profileListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val closeFocusRequester = remember { FocusRequester() }
    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val isLandscape = screenWidthDp > screenHeightDp
    val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.88f).coerceIn(520f, 700f).dp else 520.dp
    val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
    val compactBtnHeight = if (isLandscape) 32.dp else 36.dp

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
                0.6.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            ),
            tonalElevation = 0.dp,
            shadowElevation = 20.dp,
            modifier = modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = if (isLandscape) 6.dp else 10.dp)
                .widthIn(max = modalMaxWidth)
                .fillMaxHeight(if (isLandscape) 0.94f else 0.95f)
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
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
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
                                    if (userProfile != null && userProfile.photoURL.isNotBlank()) {
                                        val avatarReq = remember(userProfile.photoURL) {
                                            val hdUrl = optimizeImageUrlForHd(userProfile.photoURL, 256)
                                            ImageRequest.Builder(context.applicationContext)
                                                .data(hdUrl)
                                                .size(256, 256)
                                                .scale(Scale.FILL)
                                                .precision(Precision.AUTOMATIC)
                                                .memoryCachePolicy(CachePolicy.ENABLED)
                                                .diskCachePolicy(CachePolicy.ENABLED)
                                                .allowHardware(true)
                                                .allowRgb565(false)
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = avatarReq,
                                            contentDescription = "Avatar",
                                            contentScale = ContentScale.Crop,
                                            filterQuality = FilterQuality.High,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 20.sp,
                                            color = emeraldAccent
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
                                        color = emeraldAccent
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
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = emeraldBtnBg,
                                            contentColor = emeraldBtnFg
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(compactBtnHeight)
                                            .tvFocusTarget(
                                                label = "Sign In / Register",
                                                category = "BUTTON",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.03f
                                            )
                                    ) {
                                        Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sign In / Register", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        } else if (userProfile != null && !userProfile.isGuest) {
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
                                        text = formatExpiry(userProfile.expiryDate),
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
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .height(30.dp)
                                        .tvFocusTarget(
                                            label = "Top-Up",
                                            category = "BUTTON",
                                            shape = RoundedCornerShape(8.dp),
                                            scaleOnFocus = 1.06f
                                        )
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
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        IconButton(
                                            onClick = { showRequestDialog = true },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .tvFocusTarget(
                                                    label = "New Movie Request",
                                                    category = "BUTTON",
                                                    shape = RoundedCornerShape(6.dp),
                                                    scaleOnFocus = 1.12f
                                                )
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
                val navItems = remember {
                    listOf(
                        Triple(Icons.Default.Home, "Home", "home"),
                        Triple(Icons.Default.Movie, "Movies", "home"),
                        Triple(Icons.Default.Tv, "Web Series", "home"),
                        Triple(Icons.Default.PlayCircle, "Free Movies", "free"),
                        Triple(Icons.Default.CardGiftcard, "Membership Plans", "membership"),
                        Triple(Icons.Default.Star, "Reviews & Ratings", "reviews")
                    )
                }
                SectionCard(title = "Navigation") {
                    if (isLandscape) {
                        navItems.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (icon, title, route) ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        MenuLinkItem(
                                            icon = icon,
                                            title = title,
                                            onClick = {
                                                onDismiss()
                                                onNavigate(route)
                                            }
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        navItems.forEach { (icon, title, route) ->
                            MenuLinkItem(
                                icon = icon,
                                title = title,
                                onClick = {
                                    onDismiss()
                                    onNavigate(route)
                                }
                            )
                        }
                    }
                }
            }

            // Saved Section
            item {
                SectionCard(title = "Saved") {
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                MenuLinkItem(
                                    icon = Icons.Default.Bookmark,
                                    title = "Watch Later",
                                    onClick = {
                                        onDismiss()
                                        onNavigate("watch_later")
                                    }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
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
                    } else {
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
                            .tvFocusTarget(
                                label = "Haptics ${if (isHapticsEnabled) "Enabled" else "Disabled"}",
                                category = "SWITCH",
                                actionHint = "OK • Toggle",
                                shape = RoundedCornerShape(10.dp),
                                scaleOnFocus = 1.02f
                            )
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val next = !isHapticsEnabled
                                isHapticsEnabled = next
                                if (next) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Haptics", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Switch(
                            checked = isHapticsEnabled,
                            onCheckedChange = null,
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
                val appAccountItems = remember {
                    listOf(
                        Triple(Icons.Default.Info, "About MovizNow", "about"),
                        Triple(Icons.Default.Phone, "Contact Support", "contact"),
                        Triple(Icons.Default.Description, "Terms of Service", "terms"),
                        Triple(Icons.Default.Security, "Privacy Policy", "privacy"),
                        Triple(Icons.Default.Settings, "Account Settings", "account_settings")
                    )
                }
                SectionCard(title = "App & Account") {
                    if (isLandscape) {
                        appAccountItems.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (icon, title, route) ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        MenuLinkItem(
                                            icon = icon,
                                            title = title,
                                            onClick = {
                                                onDismiss()
                                                onNavigate(route)
                                            }
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        appAccountItems.forEach { (icon, title, route) ->
                            MenuLinkItem(
                                icon = icon,
                                title = title,
                                onClick = {
                                    onDismiss()
                                    onNavigate(route)
                                }
                            )
                        }
                    }
                }
            }

            // Bottom Actions: Refresh App Data & Sign Out
            item {
                val refreshBtn: @Composable (Modifier) -> Unit = { btnMod ->
                    OutlinedButton(
                        onClick = {
                            if (!isRefreshingData) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRefreshAppData()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = emeraldAccent),
                        border = androidx.compose.foundation.BorderStroke(1.dp, emeraldAccent.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = btnMod
                            .height(actionBtnHeight)
                            .tvFocusTarget(
                                label = "Refresh App Data & Sync",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                    ) {
                        if (isRefreshingData) {
                            CircularProgressIndicator(
                                color = emeraldAccent,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Refreshing App Data...", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Refresh App Data & Sync", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                val authBtn: @Composable (Modifier) -> Unit = { btnMod ->
                    if (userProfile != null && !userProfile.isGuest) {
                        val signOutTint = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
                        Button(
                            onClick = {
                                onDismiss()
                                onSignOut()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = signOutTint.copy(alpha = 0.14f),
                                contentColor = signOutTint
                            ),
                            border = androidx.compose.foundation.BorderStroke(1.dp, signOutTint.copy(alpha = 0.4f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = btnMod
                                .height(actionBtnHeight)
                                .tvFocusTarget(
                                    label = "Sign Out",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign Out", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Button(
                            onClick = {
                                onDismiss()
                                onLoginClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = emeraldBtnBg,
                                contentColor = emeraldBtnFg
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = btnMod
                                .height(actionBtnHeight)
                                .tvFocusTarget(
                                    label = "Sign In / Register",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign In / Register", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        refreshBtn(Modifier.weight(1f))
                        authBtn(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        refreshBtn(Modifier.fillMaxWidth())
                        authBtn(Modifier.fillMaxWidth())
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
        val reqScrollState = rememberScrollState()
        val reqCloseRequester = remember { FocusRequester() }
        LaunchedEffect(showRequestDialog) {
            if (showRequestDialog) {
                kotlinx.coroutines.delay(90L)
                runCatching { reqCloseRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = if (isLandscape) 540.dp else 460.dp)
                    .heightIn(max = (screenHeightDp * 0.90f).dp)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(reqScrollState)
                        .remoteStepScroll(scrollState = reqScrollState, stepDp = 160.dp)
                        .padding(if (isLandscape) 16.dp else 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (reqType == "series") "Request Series" else "Request Movie",
                            fontWeight = FontWeight.Black,
                            fontSize = if (isLandscape) 16.sp else 17.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(
                            onClick = { showRequestDialog = false },
                            modifier = Modifier
                                .size(34.dp)
                                .focusRequester(reqCloseRequester)
                                .tvFocusTarget(
                                    label = "Close Request Dialog",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { reqType = "movie" },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (reqType == "movie") emeraldBtnBg else Color.Transparent,
                                contentColor = if (reqType == "movie") emeraldBtnFg else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isLandscape) 36.dp else 40.dp)
                                .tvFocusTarget(
                                    label = "Movie Type",
                                    category = "TAB",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Text("Movie", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { reqType = "series" },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (reqType == "series") emeraldBtnBg else Color.Transparent,
                                contentColor = if (reqType == "series") emeraldBtnFg else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isLandscape) 36.dp else 40.dp)
                                .tvFocusTarget(
                                    label = "Series Type",
                                    category = "TAB",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Text("Series", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    if (isLandscape && reqType == "movie") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = reqTitle,
                                onValueChange = { reqTitle = it },
                                label = { Text("Title") },
                                placeholder = { Text("e.g. Inception, Avatar...") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(2f)
                                    .tvFocusTarget(
                                        label = "Title Input",
                                        category = "INPUT",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            )
                            OutlinedTextField(
                                value = reqYear,
                                onValueChange = { reqYear = it },
                                label = { Text("Year (Optional)") },
                                placeholder = { Text("e.g. 2024") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(
                                        label = "Year Input",
                                        category = "INPUT",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            )
                        }
                    } else {
                        // Title Input
                        OutlinedTextField(
                            value = reqTitle,
                            onValueChange = { reqTitle = it },
                            label = { Text("Title") },
                            placeholder = { Text("e.g. Inception, Avatar...") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Title Input",
                                    category = "INPUT",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.02f
                                )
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Year Input",
                                        category = "INPUT",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            )
                        }
                    }

                    // Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showRequestDialog = false },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(actionBtnHeight)
                                .tvFocusTarget(
                                    label = "Cancel",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = emeraldBtnBg,
                                contentColor = emeraldBtnFg
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(actionBtnHeight)
                                .tvFocusTarget(
                                    label = "Submit Request",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(color = emeraldBtnFg, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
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

private fun formatExpiry(raw: String?): String {
    if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return "No Expiry"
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
