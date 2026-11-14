package com.moviznow.app.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.ui.theme.Emerald500
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    var isVisible by remember { mutableStateOf(false) }
    var isGranted by remember { mutableStateOf(false) }
    var isDenied by remember { mutableStateOf(false) }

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
        if (granted) {
            isGranted = true
            isDenied = false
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
            val snoozeUntil = System.currentTimeMillis() + 24 * 3600 * 1000L
            safeStorage.setItem("notif_prompt_snoozed_until", snoozeUntil.toString())
        }
    }

    // Eligibility & 7.5s startup timer
    LaunchedEffect(userProfile) {
        val hasPermission = checkHasSystemPermission()

        // 1. If notification permission is ALREADY GRANTED at system level, never prompt!
        if (hasPermission) {
            safeStorage.setItem("notifications_prompt_acknowledged", "true")
            safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
            if (userProfile != null && userProfile.notification != "yes" && userProfile.isFcmDisabled != true) {
                onEnableNotifications()
            }
            isVisible = false
            return@LaunchedEffect
        }

        // 2. If user already acknowledged or explicitly disabled notifications in settings, do not prompt
        val isAlreadyAcknowledged = safeStorage.getItem("notifications_prompt_acknowledged") == "true"
        val isExplicitlyDisabled = userProfile?.notification == "no" || userProfile?.isFcmDisabled == true
        if (isAlreadyAcknowledged || isExplicitlyDisabled) {
            isVisible = false
            return@LaunchedEffect
        }

        // 3. Check snooze timer (e.g. user previously tapped Maybe Later)
        val snoozedUntilStr = safeStorage.getItem("notif_prompt_snoozed_until")
        val snoozedUntil = snoozedUntilStr?.toLongOrNull() ?: 0L
        if (System.currentTimeMillis() < snoozedUntil) {
            isVisible = false
            return@LaunchedEffect
        }

        // Settling delay (7.5s)
        delay(7500)

        // Re-check after delay to prevent race condition if permission was granted in background
        if (checkHasSystemPermission()) {
            isVisible = false
            return@LaunchedEffect
        }

        isVisible = true
    }

    fun handleDismiss(snoozeHours: Long = 24L) {
        val snoozeUntil = System.currentTimeMillis() + snoozeHours * 3600 * 1000L
        safeStorage.setItem("notif_prompt_snoozed_until", snoozeUntil.toString())
        isVisible = false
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
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            shadowElevation = 16.dp,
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
                                    tint = Emerald500,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = t("Notifications Enabled! 🔔"),
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = t("You will receive instant movie and series alerts."),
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
                                    color = Color(0xFFF59E0B).copy(alpha = 0.15f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFF59E0B),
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
                                        text = t("Permission Required"),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = Color(0xFFF59E0B)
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
                            text = t("Notification permissions are currently disabled in Android settings. Enable notifications to stay updated on new content."),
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
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        isGranted = true
                                        safeStorage.setItem("notifications_prompt_acknowledged", "true")
                                        safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
                                        safeStorage.removeItem("notif_prompt_snoozed_until")
                                        onEnableNotifications()
                                        coroutineScope.launch {
                                            delay(2500)
                                            isVisible = false
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text(text = t("Retry Activation"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }

                            OutlinedButton(
                                onClick = { handleDismiss() },
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(text = t("Dismiss"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    // Standard Permission Prompt
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF3B82F6).copy(alpha = 0.15f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Notifications,
                                            contentDescription = null,
                                            tint = Color(0xFF3B82F6),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = t("Enable Push Notifications 🔔"),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (userProfile != null && !userProfile.isGuest) t("Device Alert Registration") else t("Guest Device Alert"),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = Color(0xFF3B82F6)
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
                            text = t("Never miss new movies, series episodes, or fresh download links! Enable notifications to receive instant updates."),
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
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        isGranted = true
                                        safeStorage.setItem("notifications_prompt_acknowledged", "true")
                                        safeStorage.setItem("fcm_auto_registered_${userProfile?.uid ?: "guest"}", "true")
                                        safeStorage.removeItem("notif_prompt_snoozed_until")
                                        onEnableNotifications()
                                        coroutineScope.launch {
                                            delay(2500)
                                            isVisible = false
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text(text = t("Allow Notifications"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }

                            OutlinedButton(
                                onClick = { handleDismiss() },
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text(text = t("Maybe Later"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
