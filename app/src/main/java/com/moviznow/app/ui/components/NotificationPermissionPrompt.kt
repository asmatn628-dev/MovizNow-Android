package com.moviznow.app.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.VipGold
import com.moviznow.app.ui.theme.VipGoldLight
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Triggers the contextual in-app FCM pre-permission prompt immediately at high-intent moments
 * (e.g., pending membership order, tapping Notify Me on upcoming content, or submitting a movie request)
 * instead of firing a cold system dialog on app launch.
 */
object NotificationPromptController {
    private val _pendingTrigger = MutableStateFlow<Pair<String, Long>?>(null)
    val pendingTrigger: StateFlow<Pair<String, Long>?> = _pendingTrigger

    fun requestNow(reason: String) {
        _pendingTrigger.value = reason to System.currentTimeMillis()
    }

    fun clear() {
        _pendingTrigger.value = null
    }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
fun NotificationPermissionPrompt(
    userProfile: UserProfile?,
    onEnableNotifications: () -> Unit,
    languageManager: LanguageManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val safeStorage = remember { SafeStorage.getInstance(context) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldIcon = if (isDark) Emerald500 else Emerald600
    val amberLabel = if (isDark) VipGoldLight else Color(0xFFB45309)

    var isVisible by remember { mutableStateOf(false) }
    var isGranted by remember { mutableStateOf(false) }
    var isDenied by remember { mutableStateOf(false) }
    var dismissedInSession by remember { mutableStateOf(false) }
    var prevPromptUid by remember { mutableStateOf<String?>(null) }
    var contextualReason by remember { mutableStateOf<String?>(null) }

    val triggerEvent by NotificationPromptController.pendingTrigger.collectAsState()
    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    // Check system permission status dynamically across all Android versions
    fun checkHasSystemPermission(): Boolean {
        val managerEnabled = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!managerEnabled) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        safeStorage.setItem("last_system_notif_permission_enabled", granted.toString())
        if (granted) {
            isGranted = true
            isDenied = false
            safeStorage.setItem("notifications_prompt_acknowledged", "true")
            safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
            safeStorage.removeItem("notif_prompt_snoozed_until")
            NotificationPromptController.clear()
            onEnableNotifications()
            coroutineScope.launch {
                delay(2500)
                isVisible = false
            }
        } else {
            isDenied = true
            val snoozeUntil = System.currentTimeMillis() + 24 * 3600 * 1000L
            safeStorage.setItem("notif_prompt_snoozed_until", snoozeUntil.toString())
        }
    }

    // Reset session dismissal whenever active user logs in or changes
    LaunchedEffect(userProfile?.uid) {
        val uid = userProfile?.uid
        if (prevPromptUid != uid) {
            prevPromptUid = uid
            dismissedInSession = false
            safeStorage.removeItem("notif_prompt_snoozed_until")
        }
    }

    // Re-check system notification permission whenever returning from Android App Settings
    var prevSystemPermEnabled by remember { mutableStateOf(checkHasSystemPermission()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, userProfile?.uid) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowEnabled = checkHasSystemPermission()
                val wasEnabled = prevSystemPermEnabled
                prevSystemPermEnabled = nowEnabled
                if (nowEnabled && !isGranted && (!wasEnabled || isVisible || isDenied)) {
                    isDenied = false
                    isVisible = false
                    dismissedInSession = false
                    safeStorage.setItem("last_system_notif_permission_enabled", "true")
                    safeStorage.setItem("notifications_prompt_acknowledged", "true")
                    safeStorage.removeItem("notif_prompt_snoozed_until")
                    onEnableNotifications()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Immediate intent-based trigger (Notify Me, Order Submitted, Movie Request)
    LaunchedEffect(triggerEvent) {
        val event = triggerEvent ?: return@LaunchedEffect
        NotificationPromptController.clear()
        dismissedInSession = false
        val acMap = userProfile?.notificationPreferences?.get("androidChannels") as? Map<*, *>
        val acAllFromProfile = acMap?.get("all") as? Boolean
        val isAndroidDisabled = (acAllFromProfile ?: safeStorage.isAndroidChannelEnabled("all", true)) == false
        val syncedSig = safeStorage.getItem("fcm_registry_synced_sig_v3").orEmpty()
        val syncedForCurrentUser = userProfile?.uid?.takeIf { it.isNotBlank() }?.let { uid ->
            syncedSig.contains("|$uid|")
        } ?: false
        if (checkHasSystemPermission()) {
            if (userProfile != null && !isAndroidDisabled && (acAllFromProfile != true || !syncedForCurrentUser)) {
                onEnableNotifications()
            }
            return@LaunchedEffect
        }
        contextualReason = event.first
        isDenied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        isGranted = false
        isVisible = true
    }

    // Eligibility & startup timer (1.5s settle delay — asks whenever permission is missing or blocked)
    LaunchedEffect(userProfile?.uid, userProfile?.isPendingStandardUser, userProfile?.notificationPreferences) {
        val hasPermission = checkHasSystemPermission()
        val acMap = userProfile?.notificationPreferences?.get("androidChannels") as? Map<*, *>
        val acAllFromProfile = acMap?.get("all") as? Boolean
        val isExplicitlyDisabled = (acAllFromProfile ?: safeStorage.isAndroidChannelEnabled("all", true)) == false
        val syncedSig = safeStorage.getItem("fcm_registry_synced_sig_v3").orEmpty()
        val syncedForCurrentUser = userProfile?.uid?.takeIf { it.isNotBlank() }?.let { uid ->
            syncedSig.contains("|$uid|")
        } ?: false

        // 1. If notification permission is ALREADY GRANTED at system level, sync silently if needed!
        if (hasPermission) {
            safeStorage.setItem("notifications_prompt_acknowledged", "true")
            safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
            if (userProfile != null && !isExplicitlyDisabled && (acAllFromProfile != true || !syncedForCurrentUser)) {
                onEnableNotifications()
            }
            isVisible = false
            return@LaunchedEffect
        }

        // 2. Only suppress auto-prompt if explicitly disabled inside MovizNow settings or dismissed in this session
        if (isExplicitlyDisabled || dismissedInSession) {
            isVisible = false
            return@LaunchedEffect
        }

        // Settling delay (1.5s) — let screen settle, then ask for missing/blocked notifications permission
        delay(1500)

        // Re-check after delay to prevent race condition if permission was granted in background
        if (checkHasSystemPermission()) {
            isVisible = false
            return@LaunchedEffect
        }

        if (userProfile?.isPendingStandardUser == true) {
            contextualReason = "order_pending"
        }
        isDenied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        isGranted = false
        isVisible = true
    }

    fun handleDismiss(snoozeHours: Long = 24L) {
        dismissedInSession = true
        val snoozeUntil = System.currentTimeMillis() + snoozeHours * 3600 * 1000L
        safeStorage.setItem("notif_prompt_snoozed_until", snoozeUntil.toString())
        isVisible = false
    }

    val promptTitle = when (contextualReason) {
        "order_pending", "order_submitted" -> t("Get Instant VIP Activation Alerts")
        "upcoming_subscribe" -> t("Never Miss This Release")
        "movie_request" -> t("Get Notified When Uploaded")
        else -> t("Enable VIP & Release Alerts")
    }

    val promptSubtitle = when (contextualReason) {
        "order_pending", "order_submitted" -> t("VIP Order & Membership Status")
        "upcoming_subscribe" -> t("Release Day Reminder")
        "movie_request" -> t("Request Status Alert")
        else -> if (userProfile != null && !userProfile.isGuest) t("Instant Member Notifications") else t("Release & Update Alerts")
    }

    val promptBody = when (contextualReason) {
        "order_pending", "order_submitted" -> t("Turn on notifications so we alert you the moment your membership is activated, plus expiry reminders and new 4K drops.")
        "upcoming_subscribe" -> t("Enable notifications so we ping you the second this title arrives in HD/4K on MovizNow.")
        "movie_request" -> t("Enable notifications so you get an instant alert as soon as your requested movie or series is added.")
        else -> t("Get alerted when your VIP plan activates, before membership expiry, and the moment new 4K movies & episodes drop.")
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.4f)),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Box(modifier = Modifier.padding(16.dp)) {
                if (isGranted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Emerald500.copy(alpha = 0.2f),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = emeraldIcon,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = t("Alerts Activated!"),
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = t("You will receive instant VIP, expiry, and new release alerts."),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (isDenied) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = VipGold.copy(alpha = 0.16f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = amberLabel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = t("Notifications Blocked"),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = t("Enable in Android Settings"),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = amberLabel
                                    )
                                }
                            }

                            IconButton(
                                onClick = { handleDismiss() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = t("Android blocked the alert popup. Tap Open Settings below to allow MovizNow notifications for VIP activation and new uploads."),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    openAppNotificationSettings(context)
                                    handleDismiss(snoozeHours = 2L)
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VipGold,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = t("Open Settings"), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }

                            OutlinedButton(
                                onClick = { handleDismiss() },
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(text = t("Later"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    // Contextual Value-Framed Permission Prompt (Obsidian + Emerald/Gold)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Emerald500.copy(alpha = 0.16f),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Notifications,
                                            contentDescription = null,
                                            tint = emeraldIcon,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = promptTitle,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = promptSubtitle,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = amberLabel
                                    )
                                }
                            }

                            IconButton(
                                onClick = { handleDismiss() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = promptBody,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else if (checkHasSystemPermission()) {
                                        isGranted = true
                                        safeStorage.setItem("notifications_prompt_acknowledged", "true")
                                        safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
                                        safeStorage.removeItem("notif_prompt_snoozed_until")
                                        onEnableNotifications()
                                        coroutineScope.launch {
                                            delay(2500)
                                            isVisible = false
                                        }
                                    } else {
                                        isDenied = true
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text(text = t("Turn On Alerts"), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }

                            OutlinedButton(
                                onClick = { handleDismiss() },
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(text = t("Not Now"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
