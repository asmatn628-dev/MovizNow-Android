package com.moviznow.app.ui.components

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.data.remote.WhatsAppOtpClient
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import com.moviznow.app.util.ExternalAppLauncher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WhatsAppOtpModal(
    visible: Boolean,
    isForgotPassword: Boolean,
    initialPhone: String = "",
    title: String? = null,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onVerified: (verifiedPhone: String) -> Unit,
    onFallbackAdminWhatsapp: (() -> Unit)? = null
) {
    if (!visible) return

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    val emeraldIcon = if (isDark) Emerald500 else Emerald600

    var step by remember(visible) { mutableStateOf("phone") }
    var phone by remember(visible) { mutableStateOf(initialPhone) }
    LaunchedEffect(initialPhone) {
        if (step == "phone" && phone.isBlank() && initialPhone.isNotBlank()) {
            phone = initialPhone
        }
    }
    var waMeUrl by remember(visible) { mutableStateOf("") }
    var verificationCode by remember(visible) { mutableStateOf("") }
    var verificationMessage by remember(visible) { mutableStateOf("") }
    var copiedTarget by remember(visible) { mutableStateOf<String?>(null) }
    var expiresAtMs by remember(visible) { mutableLongStateOf(0L) }
    var remainingSec by remember(visible) { mutableIntStateOf(0) }
    var isExpired by remember(visible) { mutableStateOf(false) }
    var newPassword by remember(visible) { mutableStateOf("") }
    var confirmPassword by remember(visible) { mutableStateOf("") }
    var showNewPassword by remember(visible) { mutableStateOf(false) }
    var showConfirmPassword by remember(visible) { mutableStateOf(false) }
    var cooldown by remember(visible) { mutableIntStateOf(0) }
    var loading by remember(visible) { mutableStateOf(false) }
    var checkingStatus by remember(visible) { mutableStateOf(false) }
    var verifiedHandled by remember(visible) { mutableStateOf(false) }
    var errorMsg by remember(visible) { mutableStateOf<String?>(null) }
    var infoMsg by remember(visible) { mutableStateOf<String?>(null) }

    val maxWaitMs = 10L * 60L * 1000L

    fun formatCountdown(totalSec: Int): String {
        val clamped = totalSec.coerceAtLeast(0)
        val mins = clamped / 60
        val secs = clamped % 60
        return "%02d:%02d".format(mins, secs)
    }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    LaunchedEffect(visible, step, expiresAtMs, isExpired) {
        if (!visible || step != "waiting" || expiresAtMs <= 0L || isExpired) return@LaunchedEffect
        while (step == "waiting" && !isExpired && !verifiedHandled) {
            val next = (((expiresAtMs - System.currentTimeMillis()) + 999L) / 1000L).toInt().coerceAtLeast(0)
            remainingSec = next
            if (next <= 0) {
                isExpired = true
                infoMsg = null
                errorMsg = "Verification expired after 10 minutes. Press \"Verify Again\" to generate a new code."
                break
            }
            delay(1000)
        }
    }

    fun checkStatus(manual: Boolean = false) {
        if (step != "waiting" || isExpired || checkingStatus || verifiedHandled) return
        val check = WhatsAppOtpClient.validateFullWhatsAppPhone(phone)
        if (!check.valid) return

        checkingStatus = true
        if (manual) {
            errorMsg = null
        }
        scope.launch {
            val res = if (isForgotPassword) {
                WhatsAppOtpClient.checkForgotPasswordStatus(check.normalized)
            } else {
                WhatsAppOtpClient.checkPhoneVerificationStatus(check.normalized)
            }
            checkingStatus = false
            if (!res.ok) {
                if (manual) {
                    errorMsg = res.error ?: "Could not check verification status."
                }
                return@launch
            }
            if (res.verified) {
                if (isForgotPassword) {
                    step = "reset_password"
                    errorMsg = null
                    infoMsg = "WhatsApp verified! Enter your new password below."
                } else if (!verifiedHandled) {
                    verifiedHandled = true
                    val verifiedPhone = res.phone.ifBlank { check.normalized }
                    onVerified(verifiedPhone)
                }
            } else if (res.expired) {
                isExpired = true
                remainingSec = 0
                infoMsg = null
                errorMsg = "Verification expired after 10 minutes. Press \"Verify Again\" to generate a new code."
            } else {
                if (res.expiresAtMs > 0L) {
                    val capped = minOf(res.expiresAtMs, System.currentTimeMillis() + maxWaitMs)
                    expiresAtMs = capped
                    remainingSec = (((capped - System.currentTimeMillis()) + 999L) / 1000L).toInt().coerceAtLeast(0)
                }
                if (manual) {
                    infoMsg = "Still waiting — send the verification code on WhatsApp from this same number."
                }
            }
        }
    }

    // Poll every 2.5s while waiting (stops immediately after 10 minutes or on expiry)
    LaunchedEffect(visible, step, phone, isExpired) {
        if (!visible || step != "waiting" || isExpired) return@LaunchedEffect
        while (step == "waiting" && !isExpired && !verifiedHandled) {
            delay(2500)
            if (step == "waiting" && !isExpired && !verifiedHandled && !checkingStatus) {
                checkStatus(manual = false)
            }
        }
    }

    // Also check immediately when returning from WhatsApp app
    DisposableEffect(lifecycleOwner, visible, step, phone, isExpired) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && visible && step == "waiting" && !isExpired && !verifiedHandled) {
                checkStatus(manual = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun openWhatsAppUrl(url: String) {
        if (url.isBlank()) return
        val launched = runCatching {
            ExternalAppLauncher.openWhatsAppUri(context, Uri.parse(url))
        }.getOrDefault(false)
        if (!launched) {
            infoMsg = "Tap \"Open WhatsApp to Send\" below to send the prefilled verification message."
        }
    }

    fun startVerification() {
        val check = WhatsAppOtpClient.validateFullWhatsAppPhone(phone)
        if (!check.valid) {
            errorMsg = check.error
            return
        }
        errorMsg = null
        infoMsg = null
        loading = true
        scope.launch {
            val res = if (isForgotPassword) {
                WhatsAppOtpClient.sendForgotPasswordOtp(check.normalized)
            } else {
                WhatsAppOtpClient.sendPhoneOtp(check.normalized)
            }
            loading = false
            if (res.ok) {
                phone = res.phone.ifBlank { check.normalized }
                waMeUrl = res.waMeUrl
                verificationCode = res.verificationCode
                verificationMessage = res.verificationMessage
                copiedTarget = null
                val now = System.currentTimeMillis()
                val ttlMs = if (res.expiresInSec > 0) minOf(res.expiresInSec * 1000L, maxWaitMs) else maxWaitMs
                val nextExp = if (res.expiresAtMs > 0L) minOf(res.expiresAtMs, now + maxWaitMs) else now + ttlMs
                expiresAtMs = nextExp
                remainingSec = (((nextExp - now) + 999L) / 1000L).toInt().coerceAtLeast(0)
                isExpired = false
                step = "waiting"
                cooldown = if (res.cooldownSec > 0) res.cooldownSec else 20
                infoMsg = "Copy & send the verification message from $phone within 10 minutes without editing it."
            } else {
                if (res.cooldownSec > 0) cooldown = res.cooldownSec
                errorMsg = res.error ?: "Failed to start WhatsApp verification."
            }
        }
    }

    fun copyToClipboard(text: String, target: String) {
        if (text.isBlank()) return
        clipboardManager.setText(AnnotatedString(text))
        copiedTarget = target
        scope.launch {
            delay(2000)
            if (copiedTarget == target) copiedTarget = null
        }
    }

    fun submitNewPassword() {
        if (newPassword.length < 6) {
            errorMsg = "New password must be at least 6 characters."
            return
        }
        if (newPassword != confirmPassword) {
            errorMsg = "Passwords do not match."
            return
        }
        errorMsg = null
        loading = true
        scope.launch {
            val res = WhatsAppOtpClient.resetPasswordWithOtp(phone, newPassword)
            loading = false
            if (res.ok) {
                val verifiedPhone = res.phone.ifBlank { phone }
                onVerified(verifiedPhone)
            } else {
                errorMsg = res.error ?: "Password reset failed. Please try again."
            }
        }
    }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = { /* Close only via cross button */ },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = false
        ),
        dismissOnBackdropClick = false
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isForgotPassword) Icons.Default.Key else Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = emeraldIcon
                            )
                            Text(
                                text = title ?: if (isForgotPassword) "Reset via WhatsApp" else "Verify WhatsApp Number",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                        IconButton(onClick = { if (!loading) onDismiss() }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    Text(
                        text = subtitle ?: if (isForgotPassword) {
                            "Enter your complete WhatsApp number with country code (e.g. +923001234567) to verify via WhatsApp and reset your password."
                        } else {
                            "Enter your complete WhatsApp number with country code (e.g. +923001234567) to verify via WhatsApp."
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    errorMsg?.let { err ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if ((step == "waiting" || step == "reset_password") && errorMsg == null && infoMsg != null) {
                        Surface(
                            color = Emerald500.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = emeraldIcon,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = infoMsg!!,
                                    color = emeraldLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    when (step) {
                        "phone" -> {
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it; errorMsg = null },
                                label = { Text("WhatsApp Number (with country code)") },
                                placeholder = { Text("+923001234567") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Text(
                                text = "Send the prefilled WhatsApp message from this same number without editing the code.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = emeraldLabel
                            )
                            Button(
                                onClick = { startVerification() },
                                enabled = !loading && phone.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                if (loading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = emeraldBtnFg
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Verify Number via WhatsApp", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (isForgotPassword && onFallbackAdminWhatsapp != null) {
                                OutlinedButton(
                                    onClick = onFallbackAdminWhatsapp,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Need help? Message Admin on WhatsApp", fontSize = 12.sp)
                                }
                            }
                        }

                        "waiting" -> {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isExpired) {
                                        Text(
                                            text = "Stopped waiting — 10-minute code expired",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Press Verify Again below to generate a brand new code and start a new 10-minute window.",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = emeraldIcon
                                            )
                                            Text(
                                                text = "Waiting for message from $phone...",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (verificationCode.isNotBlank()) {
                                                Surface(
                                                    color = Emerald500.copy(alpha = 0.14f),
                                                    shape = RoundedCornerShape(8.dp),
                                                    onClick = { copyToClipboard(verificationCode, "code") }
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = "Code: $verificationCode",
                                                            color = emeraldLabel,
                                                            fontFamily = FontFamily.Monospace,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.sp
                                                        )
                                                        Icon(
                                                            imageVector = if (copiedTarget == "code") Icons.Default.Check else Icons.Default.ContentCopy,
                                                            contentDescription = "Copy verification code",
                                                            tint = emeraldIcon,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = if (copiedTarget == "code") "Copied" else "Copy",
                                                            color = emeraldLabel,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 11.sp
                                                        )
                                                    }
                                                }
                                            }
                                            if (remainingSec > 0) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text(
                                                        text = formatCountdown(remainingSec),
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                        if (verificationMessage.isNotBlank()) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surface,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = "VERIFICATION MESSAGE",
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        Surface(
                                                            color = Emerald500.copy(alpha = 0.14f),
                                                            shape = RoundedCornerShape(6.dp),
                                                            onClick = { copyToClipboard(verificationMessage, "message") }
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (copiedTarget == "message") Icons.Default.Check else Icons.Default.ContentCopy,
                                                                    contentDescription = "Copy verification message",
                                                                    tint = emeraldIcon,
                                                                    modifier = Modifier.size(12.dp)
                                                                )
                                                                Text(
                                                                    text = if (copiedTarget == "message") "Copied Message" else "Copy Message",
                                                                    color = emeraldLabel,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    fontSize = 11.sp
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Text(
                                                        text = verificationMessage,
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "Do not edit the code before sending. Keep this popup open — it updates automatically.",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (isExpired) {
                                Button(
                                    onClick = { startVerification() },
                                    enabled = !loading,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(46.dp)
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = emeraldBtnFg
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (loading) "Generating new code..." else "Verify Again (Generate New Code)",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                if (waMeUrl.isNotBlank()) {
                                    Button(
                                        onClick = {
                                            val copyPayload = verificationMessage.ifBlank { verificationCode }
                                            if (copyPayload.isNotBlank()) {
                                                copyToClipboard(copyPayload, "message")
                                            }
                                            openWhatsAppUrl(waMeUrl)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = emeraldBtnBg,
                                            contentColor = emeraldBtnFg
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Copy & Send on WhatsApp", fontWeight = FontWeight.Bold)
                                    }
                                }

                                OutlinedButton(
                                    onClick = { checkStatus(manual = true) },
                                    enabled = !checkingStatus,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (checkingStatus) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (checkingStatus) "Checking..." else "I've Sent It — Check Status",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    onClick = {
                                        step = "phone"
                                        waMeUrl = ""
                                        verificationCode = ""
                                        verificationMessage = ""
                                        copiedTarget = null
                                        expiresAtMs = 0L
                                        remainingSec = 0
                                        isExpired = false
                                        errorMsg = null
                                        infoMsg = null
                                    },
                                    enabled = !loading
                                ) {
                                    Text("Change number", fontSize = 12.sp)
                                }
                                if (!isExpired) {
                                    TextButton(
                                        onClick = { startVerification() },
                                        enabled = !loading && cooldown == 0
                                    ) {
                                        Text(
                                            if (cooldown > 0) "New code in ${cooldown}s" else "Generate New Code",
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        "reset_password" -> {
                            OutlinedTextField(
                                value = newPassword,
                                onValueChange = { newPassword = it; errorMsg = null },
                                label = { Text("New Password") },
                                visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showNewPassword = !showNewPassword }) {
                                        Icon(
                                            imageVector = if (showNewPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = "Toggle password"
                                        )
                                    }
                                },
                                singleLine = true,
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it; errorMsg = null },
                                label = { Text("Confirm New Password") },
                                visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                                        Icon(
                                            imageVector = if (showConfirmPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = "Toggle confirm password"
                                        )
                                    }
                                },
                                singleLine = true,
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Button(
                                onClick = { submitNewPassword() },
                                enabled = !loading && newPassword.length >= 6,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                if (loading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = emeraldBtnFg
                                    )
                                } else {
                                    Text("Update Password", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
