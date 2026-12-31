package com.moviznow.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.R
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.model.InAppNotification
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.CrispNumericTextStyle
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import com.moviznow.app.ui.theme.ObsidianBg
import com.moviznow.app.ui.theme.VipGold

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

@Composable
fun AppHeader(
    userProfile: UserProfile?,
    notifications: List<InAppNotification>,
    onMarkNotificationsRead: () -> Unit,
    onNotificationClick: (InAppNotification) -> Unit,
    onSearchClick: () -> Unit,
    isSearchActive: Boolean = false,
    hasActiveFilter: Boolean = false,
    onClearFilters: (() -> Unit)? = null,
    onProfileClick: () -> Unit,
    onNavigate: (String) -> Unit,
    onLoginClick: () -> Unit,
    cartItemCount: Int = 0,
    showCartButton: Boolean = true,
    onCartClick: () -> Unit,
    showBackButton: Boolean = false,
    onBackClick: () -> Unit = {},
    isDarkTheme: Boolean = true,
    onToggleTheme: (() -> Unit)? = null,
    languageManager: LanguageManager,
    headerText: String = "MovizNow",
    isVertical: Boolean = false,
    modifier: Modifier = Modifier
) {
    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)
    val emeraldBtnBg = if (isDarkTheme) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDarkTheme) Color.Black else Color.White
    val emeraldLabel = if (isDarkTheme) Emerald500 else Emerald700
    val emeraldIcon = if (isDarkTheme) Emerald500 else Emerald600
    val isGuest = userProfile == null || userProfile.isGuest
    val profileFocusLabel = if (!isGuest && !userProfile?.displayName.isNullOrBlank()) {
        "Profile • ${userProfile?.displayName}"
    } else {
        "Profile & Account Menu"
    }

    val context = LocalContext.current
    val avatarRequest = remember(userProfile?.photoURL) {
        val rawUrl = userProfile?.photoURL?.trim().orEmpty()
        if (rawUrl.isEmpty()) null
        else {
            val hdUrl = optimizeImageUrlForHd(rawUrl, 256)
            ImageRequest.Builder(context.applicationContext)
                .data(hdUrl)
                .size(128, 128)
                .scale(Scale.FILL)
                .precision(Precision.AUTOMATIC)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .allowHardware(true)
                .allowRgb565(false)
                .crossfade(false)
                .build()
        }
    }

    if (isVertical) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = modifier.fillMaxHeight()
        ) {
            Row(modifier = Modifier.fillMaxHeight()) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Vertical + WindowInsetsSides.Start
                            )
                        )
                        .width(58.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top group: Back Button + Logo
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBackClick,
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(
                                        label = t("Back"),
                                        category = "HEADER",
                                        actionHint = "OK • Back",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = t("Back"),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isDarkTheme) ObsidianBg else Color.White,
                            border = androidx.compose.foundation.BorderStroke(0.6.dp, Emerald500.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .size(36.dp)
                                .tvFocusTarget(
                                    label = "$headerText Home",
                                    category = "HEADER",
                                    actionHint = "OK • Home",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.1f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onNavigate("home") }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Image(
                                    painter = painterResource(
                                        id = if (isDarkTheme) R.drawable.ic_moviznow_logo_dark else R.drawable.ic_moviznow_logo_light
                                    ),
                                    contentDescription = "MovizNow Logo",
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Bottom/Action group: Search, Clear Filter, Admin, Notifications, Cart, Login, Profile
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Search Toggle Button
                        Surface(
                            shape = CircleShape,
                            color = if (hasActiveFilter || isSearchActive) Emerald500.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (hasActiveFilter) androidx.compose.foundation.BorderStroke(0.8.dp, Emerald500) else null,
                            modifier = Modifier.size(36.dp)
                        ) {
                            IconButton(
                                onClick = onSearchClick,
                                modifier = Modifier.tvFocusTarget(
                                    label = t("Search and Filters"),
                                    category = "HEADER",
                                    actionHint = "OK • Search",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = t("Search and Filters"),
                                    tint = if (hasActiveFilter || isSearchActive) Emerald500 else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (hasActiveFilter && onClearFilters != null) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFEF4444).copy(alpha = 0.15f),
                                border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFFEF4444).copy(alpha = 0.45f)),
                                modifier = Modifier.size(36.dp)
                            ) {
                                IconButton(
                                    onClick = onClearFilters,
                                    modifier = Modifier.tvFocusTarget(
                                        label = t("Clear Filters"),
                                        category = "HEADER",
                                        actionHint = "OK • Reset",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = t("Clear Filters"),
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (onToggleTheme != null) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(36.dp)
                            ) {
                                IconButton(
                                    onClick = onToggleTheme,
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (isDarkTheme) t("Light Mode") else t("Dark Mode"),
                                        category = "HEADER",
                                        actionHint = "OK • Theme",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = if (isDarkTheme) t("Switch to Light Mode") else t("Switch to Dark Mode"),
                                        tint = if (isDarkTheme) VipGold else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        AdminButtons(
                            userProfile = userProfile,
                            onNavigate = onNavigate,
                            isVertical = true
                        )

                        NotificationMenu(
                            userProfile = userProfile,
                            notifications = notifications,
                            onMarkRead = onMarkNotificationsRead,
                            onNotificationClick = onNotificationClick,
                            languageManager = languageManager
                        )

                        // Cart Button (only shown when at least one content item is restricted)
                        if (showCartButton) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(36.dp)
                            ) {
                                IconButton(
                                    onClick = onCartClick,
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (cartItemCount > 0) "${t("Cart")} ($cartItemCount)" else t("Cart"),
                                        category = "HEADER",
                                        actionHint = "OK • Open",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.ShoppingBag,
                                            contentDescription = t("Cart"),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        if (cartItemCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = 5.dp, y = (-5).dp)
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(emeraldBtnBg),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = cartItemCount.toString(),
                                                    color = emeraldBtnFg,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Black,
                                                    style = CrispNumericTextStyle
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (isGuest) {
                            Surface(
                                shape = CircleShape,
                                color = emeraldBtnBg,
                                modifier = Modifier.size(36.dp)
                            ) {
                                IconButton(
                                    onClick = onLoginClick,
                                    modifier = Modifier.tvFocusTarget(
                                        label = t("Login"),
                                        category = "HEADER",
                                        actionHint = "OK • Sign In",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Login,
                                        contentDescription = t("Login"),
                                        tint = emeraldBtnFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        // User Profile Avatar Menu
                        Surface(
                            shape = CircleShape,
                            color = if (!isGuest) Emerald500.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (!isGuest) androidx.compose.foundation.BorderStroke(1.dp, Emerald500) else null,
                            modifier = Modifier.size(36.dp)
                        ) {
                            IconButton(
                                onClick = onProfileClick,
                                modifier = Modifier.tvFocusTarget(
                                    label = profileFocusLabel,
                                    category = "HEADER",
                                    actionHint = "OK • Menu",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                            ) {
                                if (avatarRequest != null) {
                                    AsyncImage(
                                        model = avatarRequest,
                                        contentDescription = "User Avatar",
                                        contentScale = ContentScale.Crop,
                                        filterQuality = FilterQuality.High,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                    )
                                } else if (!isGuest) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 13.sp,
                                            color = emeraldLabel
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = "Account",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                VerticalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                    thickness = 0.5.dp,
                    modifier = Modifier.fillMaxHeight()
                )
            }
        }
        return
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Back Button & Branding Logo
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(36.dp)
                            .padding(end = 4.dp)
                            .tvFocusTarget(
                                label = t("Back"),
                                category = "HEADER",
                                actionHint = "OK • Back",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = t("Back"),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .tvFocusTarget(
                            label = "$headerText Home",
                            category = "HEADER",
                            actionHint = "OK • Home",
                            shape = RoundedCornerShape(12.dp),
                            scaleOnFocus = 1.05f
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onNavigate("home") }
                        .padding(vertical = 2.dp, horizontal = 2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isDarkTheme) ObsidianBg else Color.White,
                        border = androidx.compose.foundation.BorderStroke(0.6.dp, Emerald500.copy(alpha = 0.45f)),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Image(
                                painter = painterResource(
                                    id = if (isDarkTheme) R.drawable.ic_moviznow_logo_dark else R.drawable.ic_moviznow_logo_light
                                ),
                                contentDescription = "MovizNow Logo",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = headerText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = emeraldLabel,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1
                    )
                }
            }

            // Right: Action Buttons Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Search Toggle Button
                Surface(
                    shape = CircleShape,
                    color = if (hasActiveFilter || isSearchActive) Emerald500.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (hasActiveFilter) androidx.compose.foundation.BorderStroke(0.8.dp, emeraldIcon) else null,
                    modifier = Modifier.size(36.dp)
                ) {
                    IconButton(
                        onClick = onSearchClick,
                        modifier = Modifier.tvFocusTarget(
                            label = t("Search and Filters"),
                            category = "HEADER",
                            actionHint = "OK • Search",
                            shape = CircleShape,
                            scaleOnFocus = 1.12f
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = t("Search and Filters"),
                            tint = if (hasActiveFilter || isSearchActive) emeraldIcon else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Clear Filters Button (shown when filter is active)
                if (hasActiveFilter && onClearFilters != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFEF4444).copy(alpha = 0.15f),
                        border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFFEF4444).copy(alpha = 0.45f)),
                        modifier = Modifier.size(36.dp)
                    ) {
                        IconButton(
                            onClick = onClearFilters,
                            modifier = Modifier.tvFocusTarget(
                                label = t("Clear Filters"),
                                category = "HEADER",
                                actionHint = "OK • Reset",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = t("Clear Filters"),
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Theme Toggle Button (Light / Obsidian Dark)
                if (onToggleTheme != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(36.dp)
                    ) {
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.tvFocusTarget(
                                label = if (isDarkTheme) t("Light Mode") else t("Dark Mode"),
                                category = "HEADER",
                                actionHint = "OK • Theme",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (isDarkTheme) t("Switch to Light Mode") else t("Switch to Dark Mode"),
                                tint = if (isDarkTheme) VipGold else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Admin Buttons (Role-based shortcuts)
                AdminButtons(
                    userProfile = userProfile,
                    onNavigate = onNavigate
                )

                // Notification Bell Menu
                NotificationMenu(
                    userProfile = userProfile,
                    notifications = notifications,
                    onMarkRead = onMarkNotificationsRead,
                    onNotificationClick = onNotificationClick,
                    languageManager = languageManager
                )

                // Cart Button (only shown when at least one content item is restricted)
                if (showCartButton) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(36.dp)
                    ) {
                        IconButton(
                            onClick = onCartClick,
                            modifier = Modifier.tvFocusTarget(
                                label = if (cartItemCount > 0) "${t("Cart")} ($cartItemCount)" else t("Cart"),
                                category = "HEADER",
                                actionHint = "OK • Open",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ShoppingBag,
                                    contentDescription = t("Cart"),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                                if (cartItemCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 5.dp, y = (-5).dp)
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(emeraldBtnBg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cartItemCount.toString(),
                                            color = emeraldBtnFg,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Black,
                                            style = CrispNumericTextStyle
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isGuest) {
                    Surface(
                        shape = CircleShape,
                        color = emeraldBtnBg,
                        modifier = Modifier
                            .tvFocusTarget(
                                label = t("Login"),
                                category = "HEADER",
                                actionHint = "OK • Sign In",
                                shape = CircleShape,
                                scaleOnFocus = 1.08f
                            )
                            .clip(CircleShape)
                            .clickable { onLoginClick() }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Login,
                                contentDescription = null,
                                tint = emeraldBtnFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = t("Login"),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = emeraldBtnFg,
                                style = CrispCompactTextStyle
                            )
                        }
                    }
                }

                // User Profile Avatar Menu
                Surface(
                    shape = CircleShape,
                    color = if (!isGuest) Emerald500.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (!isGuest) androidx.compose.foundation.BorderStroke(1.dp, Emerald500) else null,
                    modifier = Modifier.size(36.dp)
                ) {
                    IconButton(
                        onClick = onProfileClick,
                        modifier = Modifier.tvFocusTarget(
                            label = profileFocusLabel,
                            category = "HEADER",
                            actionHint = "OK • Menu",
                            shape = CircleShape,
                            scaleOnFocus = 1.12f
                        )
                    ) {
                        if (avatarRequest != null) {
                            AsyncImage(
                                model = avatarRequest,
                                contentDescription = "User Avatar",
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                            )
                        } else if (!isGuest) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp,
                                    color = Emerald500
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Account",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
            thickness = 0.5.dp
        )
        }
    }
}
