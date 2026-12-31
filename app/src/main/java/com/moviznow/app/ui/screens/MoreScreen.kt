package com.moviznow.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.context.AppThemeMode
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import com.moviznow.app.util.RoleUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    userProfile: UserProfile?,
    currentThemeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    onOpenAccountSettings: () -> Unit,
    onNavigate: (String) -> Unit,
    onSignOut: () -> Unit,
    onLoginClick: () -> Unit,
    onSyncCatalog: () -> Unit,
    isSyncingCatalog: Boolean,
    catalogItemCount: Int,
    lastExportedAtPkt: String = "",
    lastExportedAt: String = "",
    appSettings: AppSettings? = null,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    val emeraldIcon = if (isDark) Emerald500 else Emerald600

    var showThemeDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var isClearingCache by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 1. Profile Summary Card (Clickable -> Opens Account Settings)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = Brush.horizontalGradient(
                        listOf(Emerald500.copy(alpha = 0.4f), Color(0xFF14B8A6).copy(alpha = 0.2f))
                    )
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusTarget(
                        label = "Account Settings",
                        category = "MENU",
                        actionHint = "OK • Open",
                        shape = RoundedCornerShape(24.dp),
                        scaleOnFocus = 1.02f
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onOpenAccountSettings)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Avatar circle with Initial
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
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
                                .clip(CircleShape)
                                .background(Color(0xFF1E293B)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!userProfile?.photoURL.isNullOrBlank()) {
                                val avatarReq = remember(userProfile?.photoURL) {
                                    val hdUrl = optimizeImageUrlForHd(userProfile?.photoURL.orEmpty(), 256)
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
                                    contentDescription = "Profile Photo",
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            } else {
                                Text(
                                    text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                    color = emeraldLabel
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = userProfile?.displayName?.ifBlank { "Guest User" } ?: "Guest User",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = userProfile?.email?.ifBlank { userProfile.phone } ?: "Sign in to sync watchlist",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val isGuest = remember(userProfile) { RoleUtils.isGuestUser(userProfile) }
                        val effectiveStatus = remember(userProfile, isGuest) {
                            if (isGuest) "active" else RoleUtils.getEffectiveStatus(userProfile)
                        }
                        val pillColor = when {
                            isGuest -> emeraldLabel
                            effectiveStatus == "expired" -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
                            effectiveStatus == "pending" -> if (isDark) Color(0xFFF59E0B) else Color(0xFFB45309)
                            else -> emeraldLabel
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = pillColor.copy(alpha = 0.15f),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = when {
                                    isGuest -> "GUEST USER"
                                    effectiveStatus == "expired" -> "EXPIRED (${userProfile?.role?.uppercase()} MEMBER)"
                                    userProfile?.role.equals("vip", ignoreCase = true) -> "VIP MEMBER"
                                    userProfile?.role.equals("basic", ignoreCase = true) -> "BASIC MEMBER"
                                    userProfile?.role.equals("owner", ignoreCase = true) -> "OWNER"
                                    userProfile?.role.equals("admin", ignoreCase = true) -> "ADMIN"
                                    else -> "${userProfile?.role?.uppercase()} MEMBER"
                                },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = pillColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Open Account Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Preferences Section
        item {
            HubSection(title = "Preferences") {
                HubMenuItem(
                    icon = Icons.Default.DarkMode,
                    iconTint = emeraldIcon,
                    title = "Theme Mode",
                    subtitle = when (currentThemeMode) {
                        AppThemeMode.DARK -> "Dark Cinema Mode"
                        AppThemeMode.LIGHT -> "Light Cinema Mode"
                        AppThemeMode.SYSTEM -> "System Default"
                    },
                    onClick = { showThemeDialog = true }
                )
                HubMenuItem(
                    icon = Icons.Default.CleaningServices,
                    iconTint = emeraldIcon,
                    title = "Clear Cached Media",
                    subtitle = "Free up device storage",
                    onClick = { showClearCacheDialog = true }
                )
            }
        }

        // 3. Updates & Remote Sync Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "UPDATES & REMOTE SYNC",
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Emerald500.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = "OTA SYNC",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = emeraldLabel,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // App Version Item with [Check] button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Emerald500.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SystemUpdate,
                                        contentDescription = null,
                                        tint = Emerald500,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "App Version v${BuildConfig.VERSION_NAME}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Build ${BuildConfig.VERSION_CODE}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Movie Catalog Item with [Sync Now] button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Emerald500.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudSync,
                                        contentDescription = null,
                                        tint = Emerald500,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Movie Catalog",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val contentVersionTimestamp = lastExportedAtPkt.ifBlank { lastExportedAt }
                                    Text(
                                        text = if (contentVersionTimestamp.isNotBlank()) "Updated At: $contentVersionTimestamp" else "Bundled Offline Asset",
                                        fontSize = 11.sp,
                                        color = if (contentVersionTimestamp.isNotBlank()) emeraldLabel else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (contentVersionTimestamp.isNotBlank()) FontWeight.Medium else FontWeight.Normal
                                    )
                                }
                            }

                            Button(
                                onClick = onSyncCatalog,
                                enabled = !isSyncingCatalog,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .tvFocusTarget(
                                        label = "Sync Movie Catalog",
                                        category = "ACTION",
                                        actionHint = "OK • Sync",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.06f
                                    )
                            ) {
                                if (isSyncingCatalog) {
                                    CircularProgressIndicator(color = emeraldBtnFg, modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Sync Now", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Features & Services Section
        item {
            HubSection(title = "Features & Services") {
                HubMenuItem(
                    icon = Icons.Default.PlayCircle,
                    iconTint = Emerald500,
                    title = "Free Movies & Shows",
                    subtitle = "Stream free titles & PKR 50 HD catalog",
                    onClick = { onNavigate("free") }
                )
                HubMenuItem(
                    icon = Icons.Default.CardMembership,
                    iconTint = Emerald500,
                    title = "Membership Plans",
                    subtitle = "Upgrade to VIP or Lifetime",
                    onClick = { onNavigate("membership") }
                )
                HubMenuItem(
                    icon = Icons.Default.ShoppingCart,
                    iconTint = Emerald500,
                    title = "Top-Up & Checkout",
                    subtitle = "Verify manual payment receipts",
                    onClick = { onNavigate("top_up") }
                )
                HubMenuItem(
                    icon = Icons.Default.Star,
                    iconTint = Emerald500,
                    title = "Reviews & Ratings",
                    subtitle = "Community feedback",
                    onClick = { onNavigate("reviews") }
                )
            }
        }

        // 5. Support & Legal Section
        item {
            HubSection(title = "Support & Legal") {
                HubMenuItem(
                    icon = Icons.Default.HeadsetMic,
                    iconTint = Emerald500,
                    title = "Contact Support",
                    subtitle = "WhatsApp, Telegram & FAQs",
                    onClick = { onNavigate("contact") }
                )
                HubMenuItem(
                    icon = Icons.Default.Info,
                    iconTint = Emerald500,
                    title = "About MovizNow",
                    subtitle = "Version ${BuildConfig.VERSION_NAME}",
                    onClick = { onNavigate("about") }
                )
                HubMenuItem(
                    icon = Icons.Default.Gavel,
                    iconTint = Emerald500,
                    title = "Terms of Service",
                    subtitle = "Usage rules and disclaimer",
                    onClick = { onNavigate("terms") }
                )
                HubMenuItem(
                    icon = Icons.Default.Security,
                    iconTint = Emerald500,
                    title = "Privacy Policy",
                    subtitle = "Data security standards",
                    onClick = { onNavigate("privacy") }
                )
            }
        }

        // 6. Sign Out / Sign In Action Button
        item {
            if (userProfile != null && !userProfile.isGuest) {
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .tvFocusTarget(
                            label = "Sign Out",
                            category = "ACTION",
                            actionHint = "OK • Sign Out",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.03f
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Logout,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Sign Out",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEF4444)
                    )
                }
            } else {
                Button(
                    onClick = onLoginClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = emeraldBtnBg,
                        contentColor = emeraldBtnFg
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .tvFocusTarget(
                            label = "Sign In / Register",
                            category = "ACTION",
                            actionHint = "OK • Sign In",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.03f
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Login,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Sign In / Register",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Theme Selection Dialog
    AnimatedModalDialog(
        visible = showThemeDialog,
        onDismissRequest = { showThemeDialog = false },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val dialogMaxWidth = if (isLandscape) 480.dp else 400.dp
        val dialogMaxHeight = (screenHeightDp * 0.90f).dp
        val dialogScroll = rememberScrollState()
        val selectedThemeRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(80)
            try { selectedThemeRequester.requestFocus() } catch (_: Exception) {}
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = dialogMaxWidth)
                    .heightIn(max = dialogMaxHeight)
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(dialogScroll)
                        .remoteStepScroll(scrollState = dialogScroll, stepDp = 140.dp)
                        .padding(if (isLandscape) 16.dp else 22.dp)
                ) {
                    Text(
                        text = "Select Theme Mode",
                        style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(if (isLandscape) 8.dp else 12.dp))
                    AppThemeMode.values().forEach { mode ->
                        val isSelected = currentThemeMode == mode
                        val modeLabel = when (mode) {
                            AppThemeMode.DARK -> "Dark Cinema Mode (Recommended)"
                            AppThemeMode.LIGHT -> "Light Cinema Mode"
                            AppThemeMode.SYSTEM -> "System Default"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { if (isSelected) it.focusRequester(selectedThemeRequester) else it }
                                .tvFocusTarget(
                                    label = modeLabel,
                                    category = "THEME",
                                    actionHint = "OK • Select",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.02f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onChangeThemeMode(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = if (isLandscape) 6.dp else 10.dp, horizontal = 4.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = modeLabel,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { showThemeDialog = false },
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .tvFocusTarget(
                                    label = "Cancel",
                                    category = "DIALOG",
                                    actionHint = "OK • Cancel",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.05f
                                )
                        ) { Text("Cancel") }
                    }
                }
            }
        }
    }

    // Clear Cache Confirmation Dialog
    AnimatedModalDialog(
        visible = showClearCacheDialog,
        onDismissRequest = { if (!isClearingCache) showClearCacheDialog = false },
        style = ModalAnimationStyle.CONTAINER,
        dismissOnBackdropClick = !isClearingCache,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isClearingCache
        )
    ) {
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val dialogMaxWidth = if (isLandscape) 480.dp else 400.dp
        val dialogMaxHeight = (screenHeightDp * 0.90f).dp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 42.dp
        val dialogScroll = rememberScrollState()
        val clearBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(80)
            try { clearBtnRequester.requestFocus() } catch (_: Exception) {}
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = dialogMaxWidth)
                    .heightIn(max = dialogMaxHeight)
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(dialogScroll)
                        .remoteStepScroll(scrollState = dialogScroll, stepDp = 140.dp)
                        .padding(if (isLandscape) 16.dp else 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CleaningServices,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(if (isLandscape) 26.dp else 30.dp)
                    )
                    Text(
                        text = "Clear Cached Media?",
                        style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "This will remove temporarily cached movie posters, thumbnails, and temporary files to free up device storage space. All content links will reload fresh on next view.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showClearCacheDialog = false },
                            enabled = !isClearingCache,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(actionBtnHeight)
                                .then(if (isLandscape) Modifier.weight(1f) else Modifier)
                                .tvFocusTarget(
                                    label = "Cancel",
                                    category = "DIALOG",
                                    actionHint = "OK • Cancel",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.04f
                                )
                        ) {
                            Text("Cancel", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                isClearingCache = true
                                coroutineScope.launch {
                                    withContext(Dispatchers.IO) {
                                        try {
                                            val imageLoader = Coil.imageLoader(context)
                                            imageLoader.memoryCache?.clear()
                                            imageLoader.diskCache?.clear()
                                            context.cacheDir.deleteRecursively()
                                        } catch (_: Exception) {}
                                    }
                                    isClearingCache = false
                                    showClearCacheDialog = false
                                    Toast.makeText(context, "Storage cache cleared successfully!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = emeraldBtnBg,
                                contentColor = emeraldBtnFg
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(actionBtnHeight)
                                .then(if (isLandscape) Modifier.weight(1f) else Modifier)
                                .focusRequester(clearBtnRequester)
                                .tvFocusTarget(
                                    label = "Clear Storage",
                                    category = "DIALOG",
                                    actionHint = "OK • Clear",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.04f
                                )
                        ) {
                            if (isClearingCache) {
                                CircularProgressIndicator(color = emeraldBtnFg, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Clear Storage", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun HubSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title.uppercase(),
            fontWeight = FontWeight.Black,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp)
        )
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
private fun HubMenuItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = title,
                category = "MENU",
                actionHint = "OK • Open",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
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

            Column {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp)
        )
    }
}
