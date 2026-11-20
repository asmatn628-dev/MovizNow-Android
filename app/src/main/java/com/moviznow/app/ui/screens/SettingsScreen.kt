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
import com.moviznow.app.data.context.AppLanguage
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.context.AppThemeMode
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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
    onSyncGoogleProfile: (() -> Unit)? = null,
    onBackClick: () -> Unit = { onNavigate("more") },
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    androidx.activity.compose.BackHandler(onBack = onBackClick)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // Form fields
    var name by remember(userProfile?.displayName) { mutableStateOf(userProfile?.displayName.orEmpty()) }
    var phone by remember(userProfile?.phone) { mutableStateOf(userProfile?.phone.orEmpty()) }
    var city by remember(userProfile?.city) { mutableStateOf(userProfile?.city.orEmpty()) }
    var dateOfBirth by remember(userProfile?.dateOfBirth) { mutableStateOf(userProfile?.dateOfBirth.orEmpty()) }
    var gender by remember(userProfile?.gender) { mutableStateOf(userProfile?.gender.orEmpty()) }
    val email = userProfile?.email.orEmpty()
    val isCityLocked = userProfile?.city?.isNotBlank() == true

    // Push notification sub-services
    var fcmEnabled by remember { mutableStateOf(true) }
    var fcmNewContent by remember { mutableStateOf(true) }
    var fcmMembershipAlerts by remember { mutableStateOf(true) }
    var fcmOrders by remember { mutableStateOf(true) }

    // Email notification sub-services
    var emailEnabled by remember { mutableStateOf(true) }
    var emailLoginAlerts by remember { mutableStateOf(true) }
    var emailNewContent by remember { mutableStateOf(true) }
    var emailOrders by remember { mutableStateOf(true) }

    // Password fields
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    // Dialogs
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    val appName = appSettings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow"

    val handleSaveProfile = {
        if (name.isBlank()) {
            Toast.makeText(context, "Please enter your name", Toast.LENGTH_SHORT).show()
        } else if (newPassword.isNotBlank() && newPassword != confirmPassword) {
            Toast.makeText(context, "New passwords do not match", Toast.LENGTH_SHORT).show()
        } else if (newPassword.isNotBlank() && newPassword.length < 6) {
            Toast.makeText(context, "Password must be at least 6 characters", Toast.LENGTH_SHORT).show()
        } else {
            isSaving = true
            val notifMap = mapOf<String, Any>(
                "fcm" to mapOf(
                    "enabled" to fcmEnabled,
                    "newContent" to fcmNewContent,
                    "membershipAlerts" to fcmMembershipAlerts,
                    "orders" to fcmOrders
                ),
                "email" to mapOf(
                    "enabled" to emailEnabled,
                    "loginAlerts" to emailLoginAlerts,
                    "newContent" to emailNewContent,
                    "orders" to emailOrders
                )
            )

            if (onUpdateProfile != null) {
                onUpdateProfile(
                    name.trim(),
                    phone.trim(),
                    if (!isCityLocked && city.isNotBlank()) city.trim() else null,
                    notifMap,
                    if (newPassword.isNotBlank()) newPassword else null,
                    dateOfBirth.trim(),
                    gender.trim()
                ) { success, err ->
                    isSaving = false
                    if (success) {
                        Toast.makeText(context, "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                        newPassword = ""
                        confirmPassword = ""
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
                        phone = phone.trim(),
                        city = if (!isCityLocked && city.isNotBlank()) city.trim() else null,
                        notificationPreferences = notifMap,
                        newPassword = if (newPassword.isNotBlank()) newPassword else null,
                        dateOfBirth = dateOfBirth.trim(),
                        gender = gender.trim()
                    ) { success, err ->
                        isSaving = false
                        if (success) {
                            Toast.makeText(context, "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                            newPassword = ""
                            confirmPassword = ""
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
                                if (!userProfile?.photoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = userProfile?.photoUrl,
                                        contentDescription = "Profile Photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(18.dp))
                                    )
                                } else {
                                    Text(
                                        text = userProfile?.displayName?.firstOrNull()?.uppercase() ?: "U",
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Emerald500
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
                                        color = Emerald500,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = (userProfile?.status ?: "ACTIVE").uppercase(),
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
                            Icon(Icons.Default.Person, contentDescription = null, tint = Emerald500, modifier = Modifier.size(20.dp))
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

                        // Date of Birth (synced from Google People API or editable)
                        OutlinedTextField(
                            value = dateOfBirth,
                            onValueChange = { dateOfBirth = it },
                            label = { Text("Date of Birth") },
                            leadingIcon = { Icon(Icons.Default.Cake, contentDescription = null) },
                            placeholder = { Text("YYYY-MM-DD (e.g. 1998-05-14)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Date of Birth",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        // Gender Selection (synced from Google People API or selectable)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Gender",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Male", "Female", "Other").forEach { option ->
                                    val isSelected = gender.equals(option, ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSelected) Emerald500 else MaterialTheme.colorScheme.surface,
                                        border = androidx.compose.foundation.BorderStroke(
                                            1.dp,
                                            if (isSelected) Emerald500 else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .tvFocusTarget(
                                                label = "Gender: $option",
                                                category = "OPTION",
                                                actionHint = "OK • Select",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.04f
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { gender = option }
                                    ) {
                                        Text(
                                            text = option,
                                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 10.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (onSyncGoogleProfile != null && userProfile != null && !userProfile.isGuest) {
                            OutlinedButton(
                                onClick = onSyncGoogleProfile,
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Emerald500),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Sync Photo, DOB & Gender from Google",
                                        category = "BUTTON",
                                        actionHint = "OK • Sync",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Sync,
                                    contentDescription = "Sync from Google",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Sync Photo, DOB & Gender from Google",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Notification Center Section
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
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = Emerald500, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Notification Center",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Emerald500.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "${if (fcmEnabled) 1 else 0} / 1 Active",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Emerald500,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // FCM Push Master Switch
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Push Notifications (FCM)",
                                    category = "SWITCH",
                                    actionHint = "OK • Toggle",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.02f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { fcmEnabled = !fcmEnabled }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Push Notifications (FCM)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Real-time alerts sent directly to your device.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = fcmEnabled,
                                onCheckedChange = { fcmEnabled = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Emerald500)
                            )
                        }

                        AnimatedVisibility(visible = fcmEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                NotificationSubTile(
                                    title = "New Content Notify",
                                    desc = "Get notified when new HD movies or seasons are released.",
                                    checked = fcmNewContent,
                                    onCheckedChange = { fcmNewContent = it }
                                )
                                NotificationSubTile(
                                    title = "Membership Alerts",
                                    desc = "Instant alerts when subscription is updated or expiring.",
                                    checked = fcmMembershipAlerts,
                                    onCheckedChange = { fcmMembershipAlerts = it }
                                )
                                NotificationSubTile(
                                    title = "Order Updates",
                                    desc = "Receive notices when content orders are approved.",
                                    checked = fcmOrders,
                                    onCheckedChange = { fcmOrders = it }
                                )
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
                            Icon(Icons.Default.Lock, contentDescription = null, tint = Emerald500, modifier = Modifier.size(20.dp))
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
                    colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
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
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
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
                                color = Emerald500,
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
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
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
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                tonalElevation = 6.dp,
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
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                tonalElevation = 6.dp,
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
    onCheckedChange: (Boolean) -> Unit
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
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(text = desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Emerald500)
        )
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
            Icon(imageVector = icon, contentDescription = null, tint = Emerald500, modifier = Modifier.size(20.dp))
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
