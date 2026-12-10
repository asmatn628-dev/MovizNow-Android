package com.moviznow.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

@Composable
fun OfflineBanner(
    isOnline: Boolean,
    userProfile: UserProfile?,
    hasCache: Boolean,
    onLoginClick: () -> Unit,
    onBuyMembershipClick: () -> Unit,
    onRetryConnection: () -> Unit,
    languageManager: LanguageManager,
    modifier: Modifier = Modifier
) {
    if (isOnline) return

    val role = userProfile?.role?.lowercase().orEmpty()
    val isAuthorizedRole = userProfile != null && !userProfile.isGuest &&
            listOf("vip", "owner", "admin", "manager", "content_manager", "user_manager").contains(role)

    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    // Pulsing animation for ambient glow
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val isLandscape = screenWidthDp > screenHeightDp
    val contentMaxWidth = if (isLandscape) (screenWidthDp * 0.78f).coerceIn(480f, 620f).dp else 440.dp
    val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.115f).coerceIn(38f, 44f).dp else 50.dp
    val haloOuterSize = if (isLandscape) 80.dp else 110.dp
    val haloInnerSize = if (isLandscape) 60.dp else 80.dp
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val gateBg = MaterialTheme.colorScheme.background
    val titleColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val outlineTextColor = MaterialTheme.colorScheme.onSurface
    val blueHaloIconTint = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val amberHaloIconTint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val retryPrimaryBg = if (isDark) Emerald500 else Emerald600
    val retryPrimaryFg = if (isDark) Color.Black else Color.White

    if (!isAuthorizedRole) {
        val isLoggedIn = userProfile != null && !userProfile.isGuest

        AnimatedModalDialog(
            visible = true,
            onDismissRequest = {},
            style = ModalAnimationStyle.FULLSCREEN,
            backdropColor = gateBg,
            dismissOnBackdropClick = false,
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)
        ) {
            val gateScrollState = rememberScrollState()
            val primaryBtnRequester = remember { FocusRequester() }
            LaunchedEffect(isLoggedIn) {
                kotlinx.coroutines.delay(90L)
                runCatching { primaryBtnRequester.requestFocus() }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gateBg)
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp, vertical = if (isLandscape) 12.dp else 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = contentMaxWidth)
                        .verticalScroll(gateScrollState)
                        .remoteStepScroll(scrollState = gateScrollState, stepDp = 160.dp)
                        .padding(horizontal = 12.dp)
                ) {
                    if (!isLoggedIn) {
                        // Blue Halo for Login Gate
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(haloOuterSize)) {
                            Box(
                                modifier = Modifier
                                    .size(haloInnerSize + 10.dp)
                                    .scale(pulseScale)
                                    .clip(CircleShape)
                                    .background(Color(0xFF3B82F6).copy(alpha = 0.2f))
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF3B82F6).copy(alpha = 0.15f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.4f)),
                                modifier = Modifier.size(haloInnerSize)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Login,
                                        contentDescription = null,
                                        tint = blueHaloIconTint,
                                        modifier = Modifier.size(if (isLandscape) 28.dp else 36.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 24.dp))
                        Text(
                            text = t("Login to access offline"),
                            fontSize = if (isLandscape) 19.sp else 22.sp,
                            fontWeight = FontWeight.Black,
                            color = titleColor,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = t("Please connect to the internet and login to enjoy offline access."),
                            fontSize = 13.sp,
                            color = mutedColor,
                            textAlign = TextAlign.Center,
                            lineHeight = 19.sp,
                            modifier = Modifier.widthIn(max = 380.dp)
                        )
                        Spacer(modifier = Modifier.height(if (isLandscape) 16.dp else 32.dp))

                        val loginBtn: @Composable (Modifier) -> Unit = { btnMod ->
                            Button(
                                onClick = onLoginClick,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                                modifier = btnMod
                                    .height(actionBtnHeight)
                                    .focusRequester(primaryBtnRequester)
                                    .tvFocusTarget(
                                        label = t("Login to Access"),
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = t("Login to Access"), fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        val retryBtn: @Composable (Modifier) -> Unit = { btnMod ->
                            OutlinedButton(
                                onClick = onRetryConnection,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = outlineTextColor),
                                border = androidx.compose.foundation.BorderStroke(1.dp, outlineBorder),
                                modifier = btnMod
                                    .height(actionBtnHeight)
                                    .tvFocusTarget(
                                        label = t("Try Reconnecting"),
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = t("Try Reconnecting"), fontWeight = FontWeight.Medium)
                            }
                        }

                        if (isLandscape) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                loginBtn(Modifier.weight(1f))
                                retryBtn(Modifier.weight(1f))
                            }
                        } else {
                            loginBtn(Modifier.fillMaxWidth())
                            Spacer(modifier = Modifier.height(12.dp))
                            retryBtn(Modifier.fillMaxWidth())
                        }
                    } else {
                        // Amber Halo for VIP Upgrade Gate
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(haloOuterSize)) {
                            Box(
                                modifier = Modifier
                                    .size(haloInnerSize + 10.dp)
                                    .scale(pulseScale)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF59E0B).copy(alpha = 0.2f))
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFF59E0B).copy(alpha = 0.15f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                                modifier = Modifier.size(haloInnerSize)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.WorkspacePremium,
                                        contentDescription = null,
                                        tint = amberHaloIconTint,
                                        modifier = Modifier.size(if (isLandscape) 28.dp else 36.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 24.dp))
                        Text(
                            text = t("Buy VIP membership to access offline"),
                            fontSize = if (isLandscape) 19.sp else 22.sp,
                            fontWeight = FontWeight.Black,
                            color = titleColor,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = t("Offline Access is a premium feature exclusive to VIP members. Please connect to the internet and buy a VIP membership to enjoy uninterrupted offline access."),
                            fontSize = 13.sp,
                            color = mutedColor,
                            textAlign = TextAlign.Center,
                            lineHeight = 19.sp,
                            modifier = Modifier.widthIn(max = 420.dp)
                        )
                        Spacer(modifier = Modifier.height(if (isLandscape) 16.dp else 32.dp))

                        val buyVipBtn: @Composable (Modifier) -> Unit = { btnMod ->
                            Button(
                                onClick = onBuyMembershipClick,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                                modifier = btnMod
                                    .height(actionBtnHeight)
                                    .focusRequester(primaryBtnRequester)
                                    .tvFocusTarget(
                                        label = t("Buy VIP Membership"),
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(Icons.Default.WorkspacePremium, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = t("Buy VIP Membership"), fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        val retryBtn: @Composable (Modifier) -> Unit = { btnMod ->
                            OutlinedButton(
                                onClick = onRetryConnection,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = outlineTextColor),
                                border = androidx.compose.foundation.BorderStroke(1.dp, outlineBorder),
                                modifier = btnMod
                                    .height(actionBtnHeight)
                                    .tvFocusTarget(
                                        label = t("Try Reconnecting"),
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = t("Try Reconnecting"), fontWeight = FontWeight.Medium)
                            }
                        }

                        if (isLandscape) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                buyVipBtn(Modifier.weight(1f))
                                retryBtn(Modifier.weight(1f))
                            }
                        } else {
                            buyVipBtn(Modifier.fillMaxWidth())
                            Spacer(modifier = Modifier.height(12.dp))
                            retryBtn(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        return
    }

    if (!hasCache) {
        AnimatedModalDialog(
            visible = true,
            onDismissRequest = {},
            style = ModalAnimationStyle.FULLSCREEN,
            backdropColor = gateBg,
            dismissOnBackdropClick = false,
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)
        ) {
            val noCacheScroll = rememberScrollState()
            val retryRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(90L)
                runCatching { retryRequester.requestFocus() }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gateBg)
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp, vertical = if (isLandscape) 12.dp else 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = contentMaxWidth)
                        .verticalScroll(noCacheScroll)
                        .remoteStepScroll(scrollState = noCacheScroll, stepDp = 160.dp)
                        .padding(horizontal = 12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFEF4444).copy(alpha = 0.15f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.3f)),
                        modifier = Modifier.size(haloInnerSize)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.WifiOff,
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626),
                                modifier = Modifier.size(if (isLandscape) 28.dp else 36.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 24.dp))
                    Text(
                        text = t("No Internet Connection"),
                        fontSize = if (isLandscape) 19.sp else 22.sp,
                        fontWeight = FontWeight.Black,
                        color = titleColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = t("You are currently offline and we don't have any cached data to show you. Please connect to the internet and try again."),
                        fontSize = 13.sp,
                        color = mutedColor,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp,
                        modifier = Modifier.widthIn(max = 380.dp)
                    )
                    Spacer(modifier = Modifier.height(if (isLandscape) 16.dp else 32.dp))
                    Button(
                        onClick = onRetryConnection,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = retryPrimaryBg,
                            contentColor = retryPrimaryFg
                        ),
                        modifier = Modifier
                            .fillMaxWidth(if (isLandscape) 0.6f else 1f)
                            .height(actionBtnHeight)
                            .focusRequester(retryRequester)
                            .tvFocusTarget(
                                label = t("Try Again"),
                                category = "BUTTON",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.03f
                            )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = retryPrimaryFg)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = t("Try Again"), fontWeight = FontWeight.Bold, color = retryPrimaryFg)
                    }
                }
            }
        }
        return
    }

    // Authorized Role with Cached Catalog: Floating bottom pill
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = CircleShape,
            color = Color(0xFFEF4444),
            shadowElevation = 8.dp,
            modifier = Modifier.wrapContentSize()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WifiOff,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = t("Offline Mode"),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
