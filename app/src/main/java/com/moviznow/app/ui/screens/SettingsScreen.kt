package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.context.AppLanguage
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.context.AppThemeMode
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    userProfile: UserProfile?,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onNavigate: (String) -> Unit,
    onSignOut: () -> Unit,
    onLoginClick: () -> Unit,
    currentThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onChangeThemeMode: (AppThemeMode) -> Unit = {},
    currentLanguage: AppLanguage = AppLanguage.EN,
    onChangeLanguage: (AppLanguage) -> Unit = {},
    appSettings: AppSettings? = null,
    onSyncCatalog: () -> Unit = {},
    isSyncingCatalog: Boolean = false,
    lastCatalogSyncTime: Long = 0L,
    lastExportedAtPkt: String = "",
    lastExportedAt: String = "",
    catalogItemCount: Int = 0,
    onUpdateProfile: ((String, String, String?, Map<String, Any>?, String?, String?, String?, (Boolean, String?) -> Unit) -> Unit)? = null,
    onBackClick: () -> Unit = { onNavigate("more") },
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    androidx.activity.compose.BackHandler(onBack = onBackClick)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val safeStorage = remember { com.moviznow.app.data.util.SafeStorage.getInstance(context) }
    val emeraldLabel = if (!isDarkTheme) Emerald700 else Emerald500
    val emeraldIcon = if (!isDarkTheme) Emerald600 else Emerald500
    val emeraldBtnBg = if (!isDarkTheme) Emerald600 else Emerald500
    val emeraldBtnFg = if (!isDarkTheme) Color.White else Color.Black
    val amberLabel = if (!isDarkTheme) Color(0xFFB45309) else Color(0xFFF59E0B)

    val currentUid = userProfile?.uid.orEmpty()
    val serverPhone = userProfile?.phone?.trim().orEmpty()
    val storedPrefillPhone = remember(currentUid, serverPhone) {
        if (serverPhone.isBlank() && currentUid.isNotBlank()) safeStorage.getPrefillPhone(currentUid) else ""
    }

    // Form fields
    var name by remember(currentUid, userProfile?.displayName) { mutableStateOf(userProfile?.displayName.orEmpty()) }
    var phone by remember(currentUid, serverPhone, storedPrefillPhone) { mutableStateOf(serverPhone.ifBlank { storedPrefillPhone }) }
    var city by remember(currentUid, userProfile?.city) { mutableStateOf(userProfile?.city.orEmpty()) }
    var showPhoneOtpModal by remember { mutableStateOf(false) }
    var pendingOtpPhone by remember { mutableStateOf("") }
    val email = userProfile?.email.orEmpty()
    val isCityLocked = userProfile?.city?.isNotBlank() == true

    fun readPrefBool(parentKey: String, childKey: String, defaultVal: Boolean, fallbackKey: String? = null): Boolean {
        val prefsMap = userProfile?.notificationPreferences ?: return defaultVal
        val section = prefsMap[parentKey]
        return when (section) {
            is Map<*, *> -> (section[childKey] as? Boolean)
                ?: (fallbackKey?.let { section[it] as? Boolean })
                ?: defaultVal
            is org.json.JSONObject -> when {
                section.has(childKey) -> section.optBoolean(childKey, defaultVal)
                fallbackKey != null && section.has(fallbackKey) -> section.optBoolean(fallbackKey, defaultVal)
                else -> defaultVal
            }
            else -> defaultVal
        }
    }

    val prefsKey = userProfile?.notificationPreferences

    // Android-only notification channels (all enabled by default; stored separately in np.ac from Web np.f)
    var androidAllChannels by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("androidChannels", "all", safeStorage.isAndroidChannelEnabled("all", true)))
    }
    var channelContent by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("androidChannels", "content", safeStorage.isAndroidChannelEnabled("content", true)))
    }
    var channelMembership by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("androidChannels", "membership", safeStorage.isAndroidChannelEnabled("membership", true)))
    }
    var channelOrders by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("androidChannels", "orders", safeStorage.isAndroidChannelEnabled("orders", true)))
    }
    var channelGeneral by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("androidChannels", "general", safeStorage.isAndroidChannelEnabled("general", true)))
    }

    // Unified Email Notifications (synced via shared np.em across Android and Web)
    var emailEnabled by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("email", "enabled", true))
    }
    var emailLoginAlerts by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("email", "loginAlerts", true))
    }
    var emailNewContent by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("email", "newContent", true))
    }
    var emailMembershipAlerts by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("email", "membershipAlerts", true, fallbackKey = "membershipExpiry"))
    }
    var emailOrders by remember(userProfile?.uid, prefsKey) {
        mutableStateOf(readPrefBool("email", "orders", true))
    }

    // Password fields
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    // Dialogs
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    // Android Device FCM Token Verification Tracking
    var androidFcmStatus by remember {
        mutableStateOf<com.moviznow.app.data.service.MovizFirebaseMessagingService.AndroidFcmCheckStatus?>(null)
    }
    var isCheckingAndroidFcm by remember { mutableStateOf(false) }
    var androidFcmNotice by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    LaunchedEffect(userProfile?.uid, userProfile?.email) {
        isCheckingAndroidFcm = true
        try {
            val uidArg = userProfile?.uid?.takeIf { it.isNotBlank() && !userProfile.isGuest }
            val emailArg = userProfile?.email?.takeIf { it.isNotBlank() }
            var status = com.moviznow.app.data.service.MovizFirebaseMessagingService.checkAndroidFcmStatus(
                context = context,
                explicitUserId = uidArg,
                explicitUserEmail = emailArg
            )
            if (status.hasPermission && androidAllChannels && !status.registryMatchesLive) {
                status = com.moviznow.app.data.service.MovizFirebaseMessagingService.verifyAndSyncAndroidFcmNow(
                    context = context,
                    explicitUserId = uidArg,
                    explicitUserEmail = emailArg
                )
            }
            androidFcmStatus = status
        } catch (_: Exception) {
        } finally {
            isCheckingAndroidFcm = false
        }
    }

    val settingsLifecycleOwner = LocalLifecycleOwner.current
    var prevSettingsNotifEnabled by remember {
        mutableStateOf(
            com.moviznow.app.data.service.MovizFirebaseMessagingService.hasSystemNotificationPermission(context)
        )
    }
    DisposableEffect(settingsLifecycleOwner, userProfile?.uid, userProfile?.email) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowEnabled = com.moviznow.app.data.service.MovizFirebaseMessagingService.hasSystemNotificationPermission(context)
                val wasEnabled = prevSettingsNotifEnabled
                prevSettingsNotifEnabled = nowEnabled
                if (nowEnabled && !wasEnabled) {
                    isCheckingAndroidFcm = true
                    androidFcmNotice = null
                    coroutineScope.launch {
                        try {
                            val uidArg = userProfile?.uid?.takeIf { it.isNotBlank() && !userProfile.isGuest }
                            val emailArg = userProfile?.email?.takeIf { it.isNotBlank() }
                            val handledOk = com.moviznow.app.data.service.MovizFirebaseMessagingService.handleNotificationEnabledTransition(
                                context = context,
                                explicitUserId = uidArg,
                                explicitUserEmail = emailArg,
                                forceHandle = true
                            )
                            val status = com.moviznow.app.data.service.MovizFirebaseMessagingService.checkAndroidFcmStatus(
                                context = context,
                                explicitUserId = uidArg,
                                explicitUserEmail = emailArg
                            )
                            androidFcmStatus = status
                            androidFcmNotice = if (handledOk && status.registryMatchesLive) {
                                true to "Notifications enabled — profile refreshed & new FCM token synced."
                            } else {
                                false to "Notifications enabled — retry syncing FCM token when online."
                            }
                        } catch (_: Exception) {
                        } finally {
                            isCheckingAndroidFcm = false
                        }
                    }
                }
            }
        }
        settingsLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { settingsLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun triggerCheckAndSyncAndroidFcm() {
        if (isCheckingAndroidFcm) return
        isCheckingAndroidFcm = true
        androidFcmNotice = null
        coroutineScope.launch {
            try {
                val uidArg = userProfile?.uid?.takeIf { it.isNotBlank() && !userProfile.isGuest }
                val emailArg = userProfile?.email?.takeIf { it.isNotBlank() }
                val status = com.moviznow.app.data.service.MovizFirebaseMessagingService.verifyAndSyncAndroidFcmNow(
                    context = context,
                    explicitUserId = uidArg,
                    explicitUserEmail = emailArg
                )
                androidFcmStatus = status
                androidFcmNotice = when {
                    !status.hasPermission -> false to "Notifications are disabled in Android app settings."
                    status.registryMatchesLive -> true to "Device FCM token verified & saved in fcm_tokens."
                    else -> false to "Could not confirm FCM token in fcm_tokens. Check internet and retry."
                }
            } catch (_: Exception) {
                androidFcmNotice = false to "Failed to check device FCM token."
            } finally {
                isCheckingAndroidFcm = false
            }
        }
    }

    val appName = appSettings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow"

    fun openAndroidChannelSystemSettings(channelId: String) {
        com.moviznow.app.data.service.MovizFirebaseMessagingService.ensureNotificationChannel(context)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            runCatching {
                val i = Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channelId)
                }
                context.startActivity(i)
            }
        }
    }

    fun openAndroidAppNotificationSettings() {
        val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    val executeSaveProfile: (String) -> Unit = { phoneToSave ->
        isSaving = true
            val androidChannelsMap = mapOf<String, Any>(
                "all" to androidAllChannels,
                "content" to channelContent,
                "membership" to channelMembership,
                "orders" to channelOrders,
                "general" to channelGeneral
            )
            safeStorage.syncAndroidChannelPrefsFromMap(androidChannelsMap)

            // Keep Web `fcm` notification preferences completely separate & untouched
            val notifMap = buildMap<String, Any> {
                userProfile?.notificationPreferences?.get("fcm")?.let { existingWebFcm ->
                    put("fcm", existingWebFcm)
                }
                put("androidChannels", androidChannelsMap)
                put(
                    "email",
                    mapOf(
                        "enabled" to emailEnabled,
                        "loginAlerts" to emailLoginAlerts,
                        "newContent" to emailNewContent,
                        "membershipAlerts" to emailMembershipAlerts,
                        "orders" to emailOrders
                    )
                )
            }

            if (onUpdateProfile != null) {
                onUpdateProfile(
                    name.trim(),
                    phoneToSave,
                    if (!isCityLocked && city.isNotBlank()) city.trim() else null,
                    notifMap,
                    if (newPassword.isNotBlank()) newPassword else null,
                    null,
                    null
                ) { success, err ->
                    isSaving = false
                    if (success) {
                        if (phoneToSave.isNotBlank() && currentUid.isNotBlank()) {
                            safeStorage.clearPrefillPhone(currentUid)
                        }
                        Toast.makeText(context, "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                        newPassword = ""
                        confirmPassword = ""
                        if (androidAllChannels) {
                            coroutineScope.launch {
                                val uidArg = userProfile?.uid?.takeIf { it.isNotBlank() && !userProfile.isGuest }
                                val emailArg = userProfile?.email?.takeIf { it.isNotBlank() }
                                androidFcmStatus = com.moviznow.app.data.service.MovizFirebaseMessagingService.verifyAndSyncAndroidFcmNow(
                                    context = context,
                                    explicitUserId = uidArg,
                                    explicitUserEmail = emailArg
                                )
                            }
                        }
                    } else {
                        Toast.makeText(context, err ?: "Failed to update profile", Toast.LENGTH_LONG).show()
                    }
                }
            } else {
                // Fallback direct repository update
                try {
                    val repo = com.moviznow.app.data.repository.FirestoreRepository(context)
                    repo.updateUserProfile(
                        displayName = name.trim(),
                        phone = phoneToSave,
                        city = if (!isCityLocked && city.isNotBlank()) city.trim() else null,
                        notificationPreferences = notifMap,
                        newPassword = if (newPassword.isNotBlank()) newPassword else null,
                        dateOfBirth = null,
                        gender = null
                    ) { success, err ->
                        isSaving = false
                        if (success) {
                            if (phoneToSave.isNotBlank() && currentUid.isNotBlank()) {
                                safeStorage.clearPrefillPhone(currentUid)
                            }
                            Toast.makeText(context, "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                            newPassword = ""
                            confirmPassword = ""
                            if (androidAllChannels) {
                                coroutineScope.launch {
                                    val uidArg = userProfile?.uid?.takeIf { it.isNotBlank() && !userProfile.isGuest }
                                    val emailArg = userProfile?.email?.takeIf { it.isNotBlank() }
                                    androidFcmStatus = com.moviznow.app.data.service.MovizFirebaseMessagingService.verifyAndSyncAndroidFcmNow(
                                        context = context,
                                        explicitUserId = uidArg,
                                        explicitUserEmail = emailArg
                                    )
                                }
                            }
                        } else {
                            Toast.makeText(context, err ?: "Failed to update profile", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (e: Exception) {
                    isSaving = false
                    Toast.makeText(context, "Profile settings saved locally", Toast.LENGTH_SHORT).show()
                }
            }
    }

    val handleSaveProfile = {
        if (name.isBlank()) {
            Toast.makeText(context, "Please enter your name", Toast.LENGTH_SHORT).show()
        } else if (newPassword.isNotBlank() && newPassword != confirmPassword) {
            Toast.makeText(context, "New passwords do not match", Toast.LENGTH_SHORT).show()
        } else if (newPassword.isNotBlank() && newPassword.length < 6) {
            Toast.makeText(context, "Password must be at least 6 characters", Toast.LENGTH_SHORT).show()
        } else {
            val trimmedPhone = phone.trim()
            val prevPhone = userProfile?.phone?.trim().orEmpty()
            val canonicalDigits: (String) -> String = { raw ->
                val d = raw.filter { it.isDigit() }
                when {
                    d.startsWith("03") && d.length == 11 -> "92${d.drop(1)}"
                    d.startsWith("3") && d.length == 10 -> "92$d"
                    d.startsWith("9203") && d.length == 13 -> "92${d.drop(3)}"
                    else -> d
                }
            }
            val isPhoneChangedOrNew = trimmedPhone.isNotBlank() &&
                canonicalDigits(trimmedPhone) != canonicalDigits(prevPhone)
            if (isPhoneChangedOrNew) {
                val fullCheck = com.moviznow.app.data.remote.WhatsAppOtpClient.validateFullWhatsAppPhone(trimmedPhone)
                if (!fullCheck.valid) {
                    Toast.makeText(
                        context,
                        fullCheck.error ?: "Enter your complete WhatsApp number with country code (e.g. +923001234567).",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    pendingOtpPhone = fullCheck.normalized
                    showPhoneOtpModal = true
                }
            } else {
                executeSaveProfile(trimmedPhone)
            }
        }
    }

    com.moviznow.app.ui.components.WhatsAppOtpModal(
        visible = showPhoneOtpModal,
        isForgotPassword = false,
        initialPhone = pendingOtpPhone.ifBlank { phone.trim() },
        title = "Verify Your New WhatsApp Number",
        subtitle = "Enter your complete WhatsApp number with country code (e.g. +923001234567) to verify via WhatsApp before saving.",
        onDismiss = { showPhoneOtpModal = false },
        onVerified = { verifiedPhone ->
            showPhoneOtpModal = false
            phone = verifiedPhone
            executeSaveProfile(verifiedPhone)
        }
    )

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
                                .background(
                                    Brush.linearGradient(
                                        listOf(Emerald500, Color(0xFF14B8A6))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Account Settings",
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.tvFocusTarget(label = "Back", shape = CircleShape)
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
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Profile Card Summary Banner
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(Emerald500.copy(alpha = 0.4f), Color(0xFF14B8A6).copy(alpha = 0.2f))
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(20.dp))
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
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surface),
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
                                            .clip(RoundedCornerShape(18.dp))
                                    )
                                } else {
                                    Text(
                                        text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Black,
                                        color = emeraldLabel
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = userProfile?.displayName?.ifBlank { "MovizNow Member" } ?: "Guest User",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = userProfile?.email?.ifBlank { userProfile.phone } ?: "Sign in to sync watchlist",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Emerald500.copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = (userProfile?.role ?: "USER").uppercase(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = emeraldLabel,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = (userProfile?.effectiveStatus ?: "PENDING").uppercase(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Profile Information Form
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Profile Information",
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // Full Name
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Full Name") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Full Name",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        // City (Locked if set)
                        OutlinedTextField(
                            value = city,
                            onValueChange = { if (!isCityLocked) city = it },
                            label = { Text("City") },
                            leadingIcon = { Icon(Icons.Default.Place, contentDescription = null) },
                            trailingIcon = {
                                if (isCityLocked) {
                                    Icon(Icons.Default.Lock, contentDescription = "Locked", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            enabled = !isCityLocked,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    if (!isCityLocked) {
                                        base.tvFocusTarget(
                                            label = "City",
                                            category = "INPUT",
                                            actionHint = "OK • Edit",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.01f
                                        )
                                    } else base
                                }
                        )
                        Text(
                            text = if (isCityLocked) "City cannot be changed once set." else "You can only set your city once.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Email Address (Read-only)
                        OutlinedTextField(
                            value = email.ifBlank { "Not configured" },
                            onValueChange = {},
                            label = { Text("Email Address") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                            trailingIcon = { Icon(Icons.Default.Lock, contentDescription = "Locked") },
                            enabled = false,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Email address cannot be changed. Contact admin on WhatsApp if needed.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // WhatsApp Number
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("WhatsApp Number") },
                            leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                            placeholder = { Text("e.g. 03001234567") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "WhatsApp Number",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )
                        Text(
                            text = "Required for order delivery and membership support.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Unified Notification Center (Android Push Channels kept separate from Web FCM + Shared Email Preferences)
            item {
                val activeChannelsCount = (if (androidAllChannels) 1 else 0) + (if (emailEnabled) 1 else 0)
                val activePushCount = if (!androidAllChannels) 0 else listOf(
                    channelContent,
                    channelMembership,
                    channelOrders,
                    channelGeneral
                ).count { it }
                val activeEmailCount = if (!emailEnabled) 0 else listOf(
                    emailLoginAlerts,
                    emailNewContent,
                    emailMembershipAlerts,
                    emailOrders
                ).count { it }
                val hasDeliverableEmail = email.isNotBlank() && !email.endsWith("@moviznow.com", ignoreCase = true)

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Notification Center Header
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Notification Center",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Manage how you receive alerts, releases, and security updates.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Emerald500.copy(alpha = 0.14f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f))
                        ) {
                            Text(
                                text = "$activeChannelsCount / 2 Channels Active",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = emeraldLabel,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // GROUP 1: PUSH NOTIFICATIONS (ANDROID CHANNELS - SEPARATE FROM WEB FCM)
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Push Notifications (Android)",
                                        category = "SWITCH",
                                        actionHint = "OK • Toggle",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        androidAllChannels = !androidAllChannels
                                        safeStorage.setAndroidChannelEnabled("all", androidAllChannels)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Color(0xFF6366F1), Color(0xFF06B6D4))
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.NotificationsActive,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            itemVerticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Push Notifications (Android)",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Emerald500.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = "$activePushCount / 4",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = emeraldLabel,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Device push alerts managed separately from Web browser push.",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                                Switch(
                                    checked = androidAllChannels,
                                    onCheckedChange = {
                                        androidAllChannels = it
                                        safeStorage.setAndroidChannelEnabled("all", it)
                                        if (it) triggerCheckAndSyncAndroidFcm()
                                    },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Emerald500)
                                )
                            }

                            // Device FCM Registration Status Banner
                            val fcmStatusSnapshot = androidFcmStatus
                            val hasSysPerm = fcmStatusSnapshot?.hasPermission
                                ?: com.moviznow.app.data.service.MovizFirebaseMessagingService.hasSystemNotificationPermission(context)
                            val isTokenVerified = fcmStatusSnapshot?.registryMatchesLive == true
                            val bannerBgTint = when {
                                !hasSysPerm -> Color(0xFFF59E0B)
                                isTokenVerified -> Emerald500
                                else -> Color(0xFFF59E0B)
                            }
                            val bannerFgTint = when {
                                !hasSysPerm -> amberLabel
                                isTokenVerified -> emeraldLabel
                                else -> amberLabel
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = bannerBgTint.copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, bannerBgTint.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (hasSysPerm && isTokenVerified) Icons.Default.CheckCircle else Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = bannerFgTint,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = when {
                                                    isCheckingAndroidFcm -> "Checking Android FCM token..."
                                                    !hasSysPerm -> "Notifications disabled in Android Settings"
                                                    isTokenVerified -> "Active — Device FCM token saved"
                                                    else -> "Permission Active — Token missing or out of sync"
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = bannerFgTint
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                if (!hasSysPerm) openAndroidAppNotificationSettings()
                                                else triggerCheckAndSyncAndroidFcm()
                                            },
                                            enabled = !isCheckingAndroidFcm,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.heightIn(min = 28.dp)
                                        ) {
                                            Text(
                                                text = when {
                                                    isCheckingAndroidFcm -> "Checking..."
                                                    !hasSysPerm -> "Open Settings"
                                                    isTokenVerified -> "Check Token"
                                                    else -> "Sync Token"
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = bannerFgTint
                                            )
                                        }
                                    }
                                    androidFcmNotice?.let { (ok, msg) ->
                                        Text(
                                            text = msg,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (ok) emeraldLabel else amberLabel
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = androidAllChannels) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    NotificationSubTile(
                                        title = "New Content Notify",
                                        desc = "Instant alerts when new HD movies, web series, or assigned titles arrive.",
                                        checked = channelContent,
                                        onCheckedChange = {
                                            channelContent = it
                                            safeStorage.setAndroidChannelEnabled("content", it)
                                        },
                                        icon = Icons.Default.Movie,
                                        iconTint = Color(0xFFA855F7),
                                        onOpenChannelSettings = {
                                            openAndroidChannelSystemSettings(
                                                com.moviznow.app.data.service.MovizFirebaseMessagingService.CHANNEL_CONTENT
                                            )
                                        }
                                    )
                                    NotificationSubTile(
                                        title = "Membership Alerts",
                                        desc = "Plan activations, renewals, and expiration alerts.",
                                        checked = channelMembership,
                                        onCheckedChange = {
                                            channelMembership = it
                                            safeStorage.setAndroidChannelEnabled("membership", it)
                                        },
                                        icon = Icons.Default.NotificationsActive,
                                        iconTint = Color(0xFFF59E0B),
                                        onOpenChannelSettings = {
                                            openAndroidChannelSystemSettings(
                                                com.moviznow.app.data.service.MovizFirebaseMessagingService.CHANNEL_MEMBERSHIP
                                            )
                                        }
                                    )
                                    NotificationSubTile(
                                        title = "Order Updates",
                                        desc = "Payment approvals, declines, and order status updates.",
                                        checked = channelOrders,
                                        onCheckedChange = {
                                            channelOrders = it
                                            safeStorage.setAndroidChannelEnabled("orders", it)
                                        },
                                        icon = Icons.Default.ShoppingBag,
                                        iconTint = Color(0xFF6366F1),
                                        onOpenChannelSettings = {
                                            openAndroidChannelSystemSettings(
                                                com.moviznow.app.data.service.MovizFirebaseMessagingService.CHANNEL_ORDERS
                                            )
                                        }
                                    )
                                    NotificationSubTile(
                                        title = "General Alerts & Updates",
                                        desc = "Announcements and general account notices.",
                                        checked = channelGeneral,
                                        onCheckedChange = {
                                            channelGeneral = it
                                            safeStorage.setAndroidChannelEnabled("general", it)
                                        },
                                        icon = Icons.Default.Notifications,
                                        iconTint = emeraldIcon,
                                        onOpenChannelSettings = {
                                            openAndroidChannelSystemSettings(
                                                com.moviznow.app.data.service.MovizFirebaseMessagingService.CHANNEL_ID
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // GROUP 2: EMAIL NOTIFICATIONS (UNIFIED ACROSS ANDROID & WEB)
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Email Notifications",
                                        category = "SWITCH",
                                        actionHint = "OK • Toggle",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { emailEnabled = !emailEnabled }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Emerald500, Color(0xFF14B8A6))
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Email,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            itemVerticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Email Notifications",
                                                fontWeight = FontWeight.Black,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Emerald500.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = "$activeEmailCount / 4",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = emeraldLabel,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (hasDeliverableEmail) {
                                                "Official notices, newsletters, and security digests delivered to $email"
                                            } else {
                                                "Official notices, newsletters, and security digests synced across Android and Web."
                                            },
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                                Switch(
                                    checked = emailEnabled,
                                    onCheckedChange = { emailEnabled = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Emerald500)
                                )
                            }

                            if (!hasDeliverableEmail) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.28f))
                                ) {
                                    Text(
                                        text = "Add a valid Gmail address via admin support to receive email notifications.",
                                        fontSize = 11.sp,
                                        color = amberLabel,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = emailEnabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    NotificationSubTile(
                                        title = "Login & Security Alerts",
                                        desc = "Security emails with timestamp and device info upon account login.",
                                        checked = emailLoginAlerts,
                                        onCheckedChange = { emailLoginAlerts = it },
                                        icon = Icons.Default.Security,
                                        iconTint = emeraldIcon
                                    )
                                    NotificationSubTile(
                                        title = "New Content Notify",
                                        desc = "Newsletters and release emails for trending movies and exclusive series.",
                                        checked = emailNewContent,
                                        onCheckedChange = { emailNewContent = it },
                                        icon = Icons.Default.Movie,
                                        iconTint = Color(0xFF14B8A6)
                                    )
                                    NotificationSubTile(
                                        title = "Membership Alerts",
                                        desc = "Official email notices when your membership plan or expiry date updates or expires.",
                                        checked = emailMembershipAlerts,
                                        onCheckedChange = { emailMembershipAlerts = it },
                                        icon = Icons.Default.NotificationsActive,
                                        iconTint = Color(0xFFF43F5E)
                                    )
                                    NotificationSubTile(
                                        title = "Order Updates",
                                        desc = "Email receipts when your membership or content orders are approved.",
                                        checked = emailOrders,
                                        onCheckedChange = { emailOrders = it },
                                        icon = Icons.Default.ShoppingBag,
                                        iconTint = Color(0xFF6366F1)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Password Security Section
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Password Management",
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it },
                            label = { Text("New Password") },
                            leadingIcon = { Icon(Icons.Default.VpnKey, contentDescription = null) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "New Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = { Text("Confirm New Password") },
                            leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Confirm New Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )
                    }
                }
            }

            // Primary Save Changes Button
            item {
                Button(
                    onClick = handleSaveProfile,
                    enabled = !isSaving,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = emeraldBtnBg,
                        contentColor = emeraldBtnFg
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .tvFocusTarget(
                            label = "Save Profile Changes",
                            category = "BUTTON",
                            actionHint = "OK • Save",
                            shape = RoundedCornerShape(16.dp),
                            scaleOnFocus = 1.02f
                        )
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(color = emeraldBtnFg, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Saving Changes...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save Profile Changes", fontWeight = FontWeight.Black, fontSize = 14.sp)
                    }
                }
            }

            // App & System Preferences
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "App & Display Preferences",
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        PreferenceItem(
                            icon = Icons.Default.DarkMode,
                            title = "Theme Display",
                            value = when (currentThemeMode) {
                                AppThemeMode.DARK -> "Dark Theme"
                                AppThemeMode.LIGHT -> "Light Theme"
                                AppThemeMode.SYSTEM -> "System Default"
                            },
                            onClick = { showThemeDialog = true }
                        )

                        PreferenceItem(
                            icon = Icons.Default.Language,
                            title = "App Language",
                            value = when (currentLanguage) {
                                AppLanguage.EN -> "English"
                                AppLanguage.UR_ROMAN -> "Roman Urdu"
                                AppLanguage.UR -> "اردو (Urdu)"
                            },
                            onClick = { showLanguageDialog = true }
                        )

                        PreferenceItem(
                            icon = Icons.Default.CloudSync,
                            title = "Content Sync",
                            value = if (isSyncingCatalog) "Syncing..." else "Sync",
                            onClick = onSyncCatalog
                        )
                        val contentVersionTimestamp = lastExportedAtPkt.ifBlank { lastExportedAt }
                        if (contentVersionTimestamp.isNotBlank()) {
                            Text(
                                text = "Updated At: $contentVersionTimestamp",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = emeraldLabel,
                                modifier = Modifier.padding(start = 30.dp, top = 2.dp)
                            )
                        }
                    }
                }
            }

            // Sign Out / Sign In Action
            item {
                if (userProfile?.isGuest == false) {
                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .tvFocusTarget(
                                label = "Sign Out of MovizNow",
                                category = "BUTTON",
                                actionHint = "OK • Sign Out",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.02f
                            )
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out of MovizNow", fontWeight = FontWeight.Bold)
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
                                label = "Sign In / Create Account",
                                category = "BUTTON",
                                actionHint = "OK • Sign In",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.02f
                            )
                    ) {
                        Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign In / Create Account", fontWeight = FontWeight.Bold)
                    }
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
                            AppThemeMode.DARK -> "Dark Theme (Recommended)"
                            AppThemeMode.LIGHT -> "Light Theme"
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

    // Language Selection Dialog
    AnimatedModalDialog(
        visible = showLanguageDialog,
        onDismissRequest = { showLanguageDialog = false },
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
        val selectedLangRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(80)
            try { selectedLangRequester.requestFocus() } catch (_: Exception) {}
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
                        text = "Select Language",
                        style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(if (isLandscape) 8.dp else 12.dp))
                    AppLanguage.values().forEach { lang ->
                        val isSelected = currentLanguage == lang
                        val langLabel = when (lang) {
                            AppLanguage.EN -> "English"
                            AppLanguage.UR_ROMAN -> "Roman Urdu"
                            AppLanguage.UR -> "اردو (Urdu)"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { if (isSelected) it.focusRequester(selectedLangRequester) else it }
                                .tvFocusTarget(
                                    label = langLabel,
                                    category = "LANGUAGE",
                                    actionHint = "OK • Select",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.02f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onChangeLanguage(lang)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = if (isLandscape) 6.dp else 10.dp, horizontal = 4.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = langLabel,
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
                            onClick = { showLanguageDialog = false },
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
}

@Composable
private fun NotificationSubTile(
    title: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconTint: Color = Emerald500,
    onOpenChannelSettings: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = title,
                category = "SWITCH",
                actionHint = "OK • Toggle",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
            .clickable { onCheckedChange(!checked) }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(iconTint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(text = desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onOpenChannelSettings != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                IconButton(
                    onClick = onOpenChannelSettings,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Android Channel Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Emerald500)
            )
        }
    }
}

@Composable
private fun PreferenceItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = "$title: $value",
                category = "PREFERENCE",
                actionHint = "OK • Open",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val prefIconTint = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Emerald600 else Emerald500
            Icon(imageVector = icon, contentDescription = null, tint = prefIconTint, modifier = Modifier.size(20.dp))
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}
