package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.R
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.model.WhitelistedPhoneRecord
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Zinc800
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URLEncoder

enum class LoginStep {
    SOCIAL,
    IDENTIFIER,
    PASSWORD,
    CREATE_PASSWORD,
    RESET_PASSWORD
}

fun maskEmail(email: String?): String {
    if (email.isNullOrBlank() || !email.contains("@") || email.endsWith("@moviznow.com")) return ""
    val clean = email.trim().lowercase()
    val parts = clean.split("@")
    val local = parts.firstOrNull().orEmpty()
    val domain = parts.getOrElse(1) { "" }
    if (local.length <= 2) {
        return "${local.firstOrNull() ?: '*'}***@$domain"
    }
    val first = local.take(2)
    val last = local.takeLast(2)
    return "$first***$last@$domain"
}

@Composable
fun LoginScreen(
    firestoreRepo: FirestoreRepository,
    userProfile: UserProfile?,
    appSettings: AppSettings?,
    onGoogleSignInClick: () -> Unit,
    onLoginSuccess: () -> Unit,
    isDarkTheme: Boolean = true,
    onToggleTheme: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var currentStep by remember {
        mutableStateOf(
            if (userProfile?.requirePasswordReset == true) LoginStep.RESET_PASSWORD else LoginStep.SOCIAL
        )
    }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var unauthorizedPhone by remember { mutableStateOf<String?>(null) }
    var isGoogleAccountNotice by remember { mutableStateOf(false) }

    val repoAuthError by firestoreRepo.authErrorMessage.collectAsState()
    LaunchedEffect(repoAuthError) {
        if (!repoAuthError.isNullOrBlank()) {
            errorMessage = repoAuthError
            unauthorizedPhone = null
            isLoading = false
        }
    }

    // Form inputs
    var identifier by remember { mutableStateOf("") } // WhatsApp number
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var optionalEmail by remember { mutableStateOf("") }
    var emailWarningShown by remember { mutableStateOf(false) }

    // Visibility toggles
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var showNewPassword by remember { mutableStateOf(false) }

    // Resolved phone user
    var resolvedRecord by remember { mutableStateOf<WhitelistedPhoneRecord?>(null) }

    // Password reset state
    var wrongPasswordCount by remember { mutableIntStateOf(0) }
    var resetEmailSentTo by remember { mutableStateOf<String?>(null) }
    var resetCooldown by remember { mutableIntStateOf(0) }
    var isWhatsAppResetModalOpen by remember { mutableStateOf(false) }

    // Countdown timer for reset cooldown
    LaunchedEffect(resetCooldown) {
        if (resetCooldown > 0) {
            delay(1000)
            resetCooldown -= 1
        }
    }

    // Force reset step if required
    LaunchedEffect(userProfile?.requirePasswordReset) {
        if (userProfile?.requirePasswordReset == true && currentStep != LoginStep.RESET_PASSWORD) {
            currentStep = LoginStep.RESET_PASSWORD
        }
    }

    // Back handling within login steps
    BackHandler(enabled = currentStep != LoginStep.SOCIAL) {
        firestoreRepo.clearAuthError()
        when (currentStep) {
            LoginStep.IDENTIFIER -> {
                errorMessage = null
                unauthorizedPhone = null
                currentStep = LoginStep.SOCIAL
            }
            LoginStep.PASSWORD, LoginStep.CREATE_PASSWORD -> {
                errorMessage = null
                currentStep = LoginStep.IDENTIFIER
            }
            LoginStep.RESET_PASSWORD -> {
                firestoreRepo.signOut()
                currentStep = LoginStep.SOCIAL
            }
            LoginStep.SOCIAL -> {}
        }
    }

    fun handleIdentifierNext() {
        val trimmed = identifier.trim()
        if (trimmed.isBlank()) {
            errorMessage = "Please enter your WhatsApp number"
            return
        }

        val phoneDigits = trimmed.replace(Regex("\\D"), "")
        if (trimmed.contains("@") || phoneDigits.length < 7) {
            errorMessage = "Please enter a valid WhatsApp number"
            return
        }

        firestoreRepo.clearAuthError()
        errorMessage = null
        unauthorizedPhone = null
        isGoogleAccountNotice = false
        isLoading = true

        coroutineScope.launch {
            val standardized = FirestoreRepository.standardizePhone(trimmed)
            val record = try {
                firestoreRepo.getWhitelistedPhoneRecord(standardized.ifBlank { trimmed })
            } catch (e: Exception) {
                isLoading = false
                errorMessage = if (FirestoreRepository.isQuotaExceededException(e)) {
                    FirestoreRepository.QUOTA_EXCEEDED_ERROR_MESSAGE
                } else {
                    e.localizedMessage ?: "Failed to check WhatsApp number"
                }
                return@launch
            }
            resolvedRecord = record

            if (!record.isWhitelisted) {
                isLoading = false
                unauthorizedPhone = standardized.ifBlank { trimmed }
                return@launch
            }

            // Number is whitelisted
            identifier = standardized.ifBlank { trimmed }

            val phoneUser = record.phoneUser
            val hasPassword = phoneUser?.hasPassword == true
            val isGoogle = phoneUser?.isGoogleUser == true || phoneUser?.provider == "google.com"

            if (hasPassword) {
                isLoading = false
                currentStep = LoginStep.PASSWORD
                return@launch
            }

            if (isGoogle) {
                isLoading = false
                isGoogleAccountNotice = true
                return@launch
            }

            // Whitelisted user without password -> Create/Set Password step
            isLoading = false
            displayName = phoneUser?.displayName.orEmpty()
            optionalEmail = if (phoneUser?.email?.endsWith("@moviznow.com") == false) phoneUser.email else ""
            password = ""
            confirmPassword = ""
            currentStep = LoginStep.CREATE_PASSWORD
        }
    }

    fun handlePasswordLogin() {
        if (password.isBlank()) {
            errorMessage = "Please enter your password"
            return
        }

        firestoreRepo.clearAuthError()
        errorMessage = null
        isLoading = true

        firestoreRepo.signInWithPhoneOrEmailPassword(identifier, password) { success, error ->
            isLoading = false
            if (success) {
                wrongPasswordCount = 0
                onLoginSuccess()
            } else {
                val isQuotaErr = error == FirestoreRepository.QUOTA_EXCEEDED_ERROR_MESSAGE ||
                    FirestoreRepository.isQuotaExceededException(error?.let { Throwable(it) })
                if (!isQuotaErr) {
                    wrongPasswordCount += 1
                }
                errorMessage = error ?: "Incorrect password. Please check your credentials or reset your password."
            }
        }
    }

    fun handleCreatePasswordSubmit() {
        if (password.length < 6) {
            errorMessage = "Password must be at least 6 characters"
            return
        }
        if (confirmPassword.isBlank()) {
            errorMessage = "Please confirm your password"
            return
        }
        if (password != confirmPassword) {
            errorMessage = "Passwords do not match"
            return
        }

        val hasExistingName = resolvedRecord?.phoneUser?.displayName?.isNotBlank() == true &&
                resolvedRecord?.phoneUser?.displayName != "Movie Fan" &&
                resolvedRecord?.phoneUser?.displayName?.startsWith("User (") != true

        if (!hasExistingName && displayName.trim().length < 2) {
            errorMessage = "Please enter your Full Name (minimum 2 characters)"
            return
        }

        val hasExistingEmail = resolvedRecord?.phoneUser?.email?.isNotBlank() == true &&
                resolvedRecord?.phoneUser?.email?.endsWith("@moviznow.com") != true

        if (!hasExistingEmail && optionalEmail.isBlank() && !emailWarningShown) {
            emailWarningShown = true
            return
        }

        errorMessage = null
        isLoading = true

        firestoreRepo.signUpWithPhoneAndPassword(
            phone = identifier,
            password = password,
            displayName = displayName,
            optionalEmail = optionalEmail.ifBlank { null }
        ) { success, error ->
            isLoading = false
            if (success) {
                Toast.makeText(context, "Password configured successfully!", Toast.LENGTH_SHORT).show()
                onLoginSuccess()
            } else {
                errorMessage = error ?: "Failed to set password"
            }
        }
    }

    fun handleForgotPasswordClick() {
        val targetEmail = if (resolvedRecord?.phoneUser?.email?.endsWith("@moviznow.com") == false &&
            resolvedRecord?.phoneUser?.email?.contains("@") == true
        ) {
            resolvedRecord?.phoneUser?.email
        } else null

        if (!targetEmail.isNullOrBlank()) {
            if (resetCooldown > 0) return
            isLoading = true
            firestoreRepo.sendPasswordResetEmail(targetEmail) { success, error ->
                isLoading = false
                if (success) {
                    resetEmailSentTo = maskEmail(targetEmail).ifBlank { targetEmail }
                    resetCooldown = 60
                } else {
                    errorMessage = error ?: "Failed to send password reset email"
                }
            }
        } else {
            // WhatsApp / Phone account without email -> Show WhatsApp Admin reset modal
            isWhatsAppResetModalOpen = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Ambient background subtle gradient
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Emerald500.copy(alpha = 0.08f),
                            Color.Transparent,
                            Emerald500.copy(alpha = 0.04f)
                        )
                    )
                )
        )

        // Top Navigation Bar (Back button on sub-steps + Theme Toggle on top-right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (currentStep != LoginStep.SOCIAL && currentStep != LoginStep.RESET_PASSWORD) {
                IconButton(
                    onClick = {
                        errorMessage = null
                        unauthorizedPhone = null
                        when (currentStep) {
                            LoginStep.IDENTIFIER -> currentStep = LoginStep.SOCIAL
                            LoginStep.PASSWORD, LoginStep.CREATE_PASSWORD -> currentStep = LoginStep.IDENTIFIER
                            else -> currentStep = LoginStep.SOCIAL
                        }
                    },
                    modifier = Modifier.tvFocusTarget(
                        label = "Back",
                        category = "BUTTON",
                        shape = CircleShape,
                        scaleOnFocus = 1.12f
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(40.dp))
            }

            if (onToggleTheme != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.tvFocusTarget(
                            label = if (isDarkTheme) "Light Mode" else "Dark Mode",
                            category = "BUTTON",
                            shape = CircleShape,
                            scaleOnFocus = 1.12f
                        )
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = if (isDarkTheme) "Switch to Light Mode" else "Switch to Dark Mode",
                            tint = if (isDarkTheme) Color(0xFFFBBF24) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false)
                .systemBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) {
            // Header Logo & Branding (Centered Vertically with Form)
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(20.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(
                                id = if (isDarkSurface) R.drawable.ic_moviznow_logo_dark else R.drawable.ic_moviznow_logo_light
                            ),
                            contentDescription = "MovizNow Logo",
                            modifier = Modifier.size(54.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = appSettings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Emerald500
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = when (currentStep) {
                            LoginStep.SOCIAL -> "Cinema in 4K. Anywhere."
                            LoginStep.IDENTIFIER -> "WhatsApp Login"
                            LoginStep.PASSWORD -> "Enter Password"
                            LoginStep.CREATE_PASSWORD -> "Set Up Password"
                            LoginStep.RESET_PASSWORD -> "Password Restored"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = when (currentStep) {
                            LoginStep.SOCIAL -> "Sign in to explore the full 4K catalog, trailers & instant VIP activation"
                            LoginStep.IDENTIFIER -> "Enter your WhatsApp number"
                            LoginStep.PASSWORD -> "Log in to continue streaming"
                            LoginStep.CREATE_PASSWORD -> "Create a password for your account"
                            LoginStep.RESET_PASSWORD -> "Your password was reset by Admin"
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Error Message Banner
            if (!errorMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = errorMessage.orEmpty(),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Account Linked to Google Notice
            if (isGoogleAccountNotice) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Account Linked to Google",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "This account is registered with Google. Tap below to sign in directly:",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onGoogleSignInClick,
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Continue with Google",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Text("Continue with Google", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Unregistered WhatsApp Number Notice with Instant Google & Activation CTA
            if (!unauthorizedPhone.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "New WhatsApp Number ($unauthorizedPhone)",
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309),
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Sign in instantly with Google to browse the catalog right away, or request WhatsApp number activation from Admin.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )

                            Button(
                                onClick = onGoogleSignInClick,
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Use Google",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Text("Continue with Google (Instant)", fontWeight = FontWeight.ExtraBold)
                            }

                            if (appSettings?.isAdminContactEnabled != false) {
                                OutlinedButton(
                                    onClick = {
                                        var supportPhone = appSettings?.supportNumber ?: "3416286423"
                                        if (supportPhone.startsWith("92")) supportPhone = supportPhone.substring(2)
                                        if (supportPhone.startsWith("0")) supportPhone = supportPhone.substring(1)
                                        val adminPhone = "92$supportPhone"
                                        val message = "Assalam O Alaikum! Admin,\n\nI want to activate my MovizNow account.\nPhone: $unauthorizedPhone"
                                        com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, adminPhone, message)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusTarget(
                                            label = "Request WhatsApp Activation",
                                            category = "BUTTON",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.03f
                                        )
                                ) {
                                    Text("Request WhatsApp Activation", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // ==========================================
            // STEP 1: SOCIAL (Entry Choice + Value Showcase)
            // ==========================================
            if (currentStep == LoginStep.SOCIAL) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Paid Membership Value Highlights Card
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val vipAmber = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = vipAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "INCLUDED WITH MOVIZNOW VIP",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp,
                                        color = vipAmber
                                    )
                                }

                                listOf(
                                    Icons.Default.HighQuality to "4K HDR, Dual Audio & Ad-Free In-App Player",
                                    Icons.Default.Download to "High-Speed Offline Downloads & Season ZIPs",
                                    Icons.Default.NotificationsActive to "Instant Alerts for New Releases & Requests"
                                ).forEach { (icon, text) ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = Emerald500,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = text,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        // Google Sign-In Button
                        Button(
                            onClick = onGoogleSignInClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .tvFocusTarget(
                                    label = "Continue with Google",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(imageVector = Icons.Default.Login, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Continue with Google (Fastest)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        }

                        // WhatsApp Number Button
                        if (appSettings?.isPhoneLoginEnabled != false) {
                            OutlinedButton(
                                onClick = {
                                    errorMessage = null
                                    unauthorizedPhone = null
                                    currentStep = LoginStep.IDENTIFIER
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .tvFocusTarget(
                                        label = "Continue with WhatsApp Number",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Phone,
                                    contentDescription = null,
                                    tint = Emerald500,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Login with WhatsApp Number",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                            }
                        }

                        Text(
                            text = "Browse full catalog & trailers free after sign-in • Syncs Watchlist across Android & Web",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                        )
                    }
                }
            }

            // ==========================================
            // STEP 2: IDENTIFIER (WhatsApp Number)
            // ==========================================
            if (currentStep == LoginStep.IDENTIFIER) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = {
                                identifier = it
                                errorMessage = null
                                unauthorizedPhone = null
                            },
                            label = { Text("WhatsApp Number") },
                            placeholder = { Text("03111234567") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Phone,
                                    contentDescription = null,
                                    tint = Emerald500
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(onNext = { handleIdentifierNext() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "WhatsApp Number",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        Text(
                            text = "Country code +92 will be added automatically if missing.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = { handleIdentifierNext() },
                            enabled = !isLoading && identifier.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .tvFocusTarget(
                                    label = "Next",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Text("Next", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }

            // ==========================================
            // STEP 3: PASSWORD (Sign In)
            // ==========================================
            if (currentStep == LoginStep.PASSWORD) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // User Account Header Card
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(Emerald500.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = Emerald500,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Welcome back,",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = resolvedRecord?.phoneUser?.displayName ?: identifier,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Password Reset Sent Confirmation
                        if (!resetEmailSentTo.isNullOrBlank()) {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = Emerald500.copy(alpha = 0.15f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = Emerald500, modifier = Modifier.size(16.dp))
                                        Text("Password reset link sent!", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Emerald500)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "A reset link has been dispatched to $resetEmailSentTo. Please check your inbox and spam folder.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Password Input Field
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                errorMessage = null
                            },
                            label = { Text("Password") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = Emerald500)
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPassword = !showPassword },
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (showPassword) "Hide Password" else "Show Password",
                                        category = "BUTTON",
                                        shape = CircleShape
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { handlePasswordLogin() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        // Forgot Password Link
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { handleForgotPasswordClick() },
                                enabled = resetCooldown == 0,
                                modifier = Modifier.tvFocusTarget(
                                    label = "Forgot Password",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.04f
                                )
                            ) {
                                Text(
                                    text = if (resetCooldown > 0) "Send again in ${resetCooldown}s" else "Forgot Password?",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Emerald500
                                )
                            }
                        }

                        // Login Button
                        Button(
                            onClick = { handlePasswordLogin() },
                            enabled = !isLoading && password.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .tvFocusTarget(
                                    label = "Login",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Text("Login", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }

                        // Wrong Password Assistance Card
                        if (wrongPasswordCount > 0) {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Need help accessing your account?",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    OutlinedButton(
                                        onClick = { handleForgotPasswordClick() },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvFocusTarget(
                                                label = "Reset Password",
                                                category = "BUTTON",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.03f
                                            )
                                    ) {
                                        Text("Reset Password", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ==========================================
            // STEP 4: CREATE / SET PASSWORD
            // ==========================================
            if (currentStep == LoginStep.CREATE_PASSWORD) {
                val hasExistingName = resolvedRecord?.phoneUser?.displayName?.isNotBlank() == true &&
                        resolvedRecord?.phoneUser?.displayName != "Movie Fan" &&
                        resolvedRecord?.phoneUser?.displayName?.startsWith("User (") != true

                val hasExistingEmail = resolvedRecord?.phoneUser?.email?.isNotBlank() == true &&
                        resolvedRecord?.phoneUser?.email?.endsWith("@moviznow.com") != true

                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Full Name (Only if missing from account)
                        if (!hasExistingName) {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = {
                                    displayName = it
                                    errorMessage = null
                                },
                                label = { Text("Full Name") },
                                placeholder = { Text("Your full name") },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = Emerald500)
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Full Name",
                                        category = "INPUT",
                                        actionHint = "OK • Edit",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.01f
                                    )
                            )
                        }

                        // Optional Email (Only if missing from account)
                        if (!hasExistingEmail) {
                            OutlinedTextField(
                                value = optionalEmail,
                                onValueChange = {
                                    optionalEmail = it
                                    emailWarningShown = false
                                    errorMessage = null
                                },
                                label = { Text("Email (Optional for Recovery)") },
                                placeholder = { Text("you@example.com") },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Default.Email, contentDescription = null, tint = Emerald500)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Email",
                                        category = "INPUT",
                                        actionHint = "OK • Edit",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.01f
                                    )
                            )

                            if (emailWarningShown) {
                                Text(
                                    text = "It's highly recommended to provide an email for account recovery. Press Create Password again to proceed without an email.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Password Field
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                errorMessage = null
                            },
                            label = { Text("Password (min 6 characters)") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = Emerald500)
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPassword = !showPassword },
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (showPassword) "Hide Password" else "Show Password",
                                        category = "BUTTON",
                                        shape = CircleShape
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        // Confirm Password Field
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = {
                                confirmPassword = it
                                errorMessage = null
                            },
                            label = { Text("Confirm Password") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = Emerald500)
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showConfirmPassword = !showConfirmPassword },
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (showConfirmPassword) "Hide Confirm Password" else "Show Confirm Password",
                                        category = "BUTTON",
                                        shape = CircleShape
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (showConfirmPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showConfirmPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { handleCreatePasswordSubmit() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "Confirm Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        Button(
                            onClick = { handleCreatePasswordSubmit() },
                            enabled = !isLoading && password.isNotBlank() && confirmPassword.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .tvFocusTarget(
                                    label = "Create Password",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Text(
                                    text = if (resolvedRecord?.uid != null) "Set Password & Log In" else "Create Password",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // STEP 5: FORCE PASSWORD RESET
            // ==========================================
            if (currentStep == LoginStep.RESET_PASSWORD) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = {
                                newPassword = it
                                errorMessage = null
                            },
                            label = { Text("New Password (min 6 characters)") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Lock, contentDescription = null, tint = Emerald500)
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showNewPassword = !showNewPassword },
                                    modifier = Modifier.tvFocusTarget(
                                        label = if (showNewPassword) "Hide New Password" else "Show New Password",
                                        category = "BUTTON",
                                        shape = CircleShape
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (showNewPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = null
                                    )
                                }
                            },
                            visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = "New Password",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                        )

                        Button(
                            onClick = {
                                if (newPassword.length < 6) {
                                    errorMessage = "New password must be at least 6 characters"
                                    return@Button
                                }
                                isLoading = true
                                firestoreRepo.updateForcePasswordReset(newPassword) { success, err ->
                                    isLoading = false
                                    if (success) {
                                        Toast.makeText(context, "Password updated successfully!", Toast.LENGTH_SHORT).show()
                                        onLoginSuccess()
                                    } else {
                                        errorMessage = err ?: "Failed to update password"
                                    }
                                }
                            },
                            enabled = !isLoading && newPassword.length >= 6,
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .tvFocusTarget(
                                    label = "Update Password",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            } else {
                                Text("Update Password", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // ==========================================
    // WHATSAPP ADMIN PASSWORD RESET MODAL
    // ==========================================
    AnimatedModalDialog(
        visible = isWhatsAppResetModalOpen,
        onDismissRequest = { isWhatsAppResetModalOpen = false },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val btnHeight = if (isLandscape) (screenHeightDp * 0.11f).coerceIn(38f, 44f).dp else 44.dp
        val modalScrollState = rememberScrollState()
        val waBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { waBtnRequester.requestFocus() } catch (_: Exception) {}
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(if (isLandscape) 10.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 580.dp else 440.dp)
                    .heightIn(max = (screenHeightDp * 0.90f).dp)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(modalScrollState)
                        .remoteStepScroll(modalScrollState, focusRequester = waBtnRequester)
                        .padding(if (isLandscape) 16.dp else 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reset WhatsApp Password",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(
                            onClick = { isWhatsAppResetModalOpen = false },
                            modifier = Modifier.tvFocusTarget(
                                label = "Close",
                                category = "BUTTON",
                                actionHint = "OK • Close",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    // Account details card
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Account:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = resolvedRecord?.phoneUser?.displayName ?: identifier,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("WhatsApp Number:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(text = identifier, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text(
                        text = "For WhatsApp and phone accounts, password resets are processed directly through Admin to guarantee account security.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    // 3-Step Guidance
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = Emerald500.copy(alpha = 0.12f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Simple 3-Step Reset:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Emerald500)
                            Text("1. Click below to message Admin on WhatsApp.", fontSize = 11.sp)
                            Text("2. Admin will provide a temporary password.", fontSize = 11.sp)
                            Text("3. Log in with the temporary password to set your new password.", fontSize = 11.sp)
                        }
                    }

                    val onMessageAdminClick: () -> Unit = {
                        var supportPhone = appSettings?.supportNumber ?: "3416286423"
                        if (supportPhone.startsWith("92")) supportPhone = supportPhone.substring(2)
                        if (supportPhone.startsWith("0")) supportPhone = supportPhone.substring(1)
                        val adminPhone = "92$supportPhone"
                        val contactName = resolvedRecord?.phoneUser?.displayName ?: identifier
                        val message = "Assalam O Alaikum! Admin,\n\nName: $contactName\nPhone: $identifier\nRole: ${resolvedRecord?.phoneUser?.role ?: "User"}\n\nI forgot my password for MovizNow and need help resetting it."
                        com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, adminPhone, message)
                    }

                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onMessageAdminClick,
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = btnHeight)
                                    .focusRequester(waBtnRequester)
                                    .tvFocusTarget(
                                        label = "Message Admin on WhatsApp",
                                        category = "BUTTON",
                                        actionHint = "OK • WhatsApp",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Icon(imageVector = Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Message Admin", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = { isWhatsAppResetModalOpen = false },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = btnHeight)
                                    .tvFocusTarget(
                                        label = "I Have My Temporary Password",
                                        category = "BUTTON",
                                        actionHint = "OK • Continue",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                            ) {
                                Text("Have Temp Password", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    } else {
                        // Message Admin Button
                        Button(
                            onClick = onMessageAdminClick,
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = btnHeight)
                                .focusRequester(waBtnRequester)
                                .tvFocusTarget(
                                    label = "Message Admin on WhatsApp",
                                    category = "BUTTON",
                                    actionHint = "OK • WhatsApp",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(imageVector = Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Message Admin on WhatsApp", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }

                        // Dismiss to password step
                        OutlinedButton(
                            onClick = { isWhatsAppResetModalOpen = false },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = btnHeight)
                                .tvFocusTarget(
                                    label = "I Have My Temporary Password",
                                    category = "BUTTON",
                                    actionHint = "OK • Continue",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Text("I Have My Temporary Password", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
