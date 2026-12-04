package com.moviznow.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.ui.theme.Emerald500

private fun isPlaceholderFullName(name: String?): Boolean {
    if (name.isNullOrBlank()) return true
    val trimmed = name.trim()
    if (trimmed.length < 2) return true
    if (trimmed.equals("No Name", ignoreCase = true) ||
        trimmed.equals("Member", ignoreCase = true) ||
        trimmed.equals("User", ignoreCase = true) ||
        trimmed.equals("Movie Fan", ignoreCase = true) ||
        trimmed.equals("MovizNow Member", ignoreCase = true) ||
        trimmed.equals("null", ignoreCase = true) ||
        trimmed.equals("undefined", ignoreCase = true) ||
        trimmed.startsWith("User (", ignoreCase = true)
    ) {
        return true
    }
    return trimmed.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }
}

fun hasMissingMajorProfileDetails(profile: UserProfile?): Boolean {
    if (profile == null || profile.isGuest || profile.uid.isBlank()) return false
    if (profile.requirePasswordReset) return false

    val nameMissing = isPlaceholderFullName(profile.displayName)
    val phoneDigits = profile.phone.replace(Regex("\\D"), "")
    val phoneMissing = profile.phone.isBlank() || phoneDigits.length < 10
    val cityMissing = profile.city.isBlank() || profile.city.trim().length < 2

    return nameMissing || phoneMissing || cityMissing
}

@Composable
fun CompleteProfileModal(
    visible: Boolean,
    userProfile: UserProfile?,
    onSave: (fullName: String, whatsappNumber: String, city: String, onResult: (Boolean, String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val initialName = remember(userProfile?.uid, userProfile?.displayName) {
        val raw = userProfile?.displayName?.trim().orEmpty()
        if (isPlaceholderFullName(raw)) "" else raw
    }
    val initialPhone = remember(userProfile?.uid, userProfile?.phone) {
        userProfile?.phone?.trim().orEmpty()
    }
    val existingCity = remember(userProfile?.uid, userProfile?.city) {
        userProfile?.city?.trim().orEmpty()
    }
    val isCityLocked = existingCity.length >= 2

    var fullName by remember(userProfile?.uid) { mutableStateOf(initialName) }
    var whatsappNumber by remember(userProfile?.uid) { mutableStateOf(initialPhone) }
    var city by remember(userProfile?.uid) { mutableStateOf(existingCity) }
    var errorMessage by remember(userProfile?.uid) { mutableStateOf<String?>(null) }
    var isSaving by remember(userProfile?.uid) { mutableStateOf(false) }

    LaunchedEffect(visible, userProfile?.uid, initialName, initialPhone, existingCity) {
        if (visible) {
            if (fullName.isBlank() && initialName.isNotBlank()) fullName = initialName
            if (whatsappNumber.isBlank() && initialPhone.isNotBlank()) whatsappNumber = initialPhone
            if (city.isBlank() && existingCity.isNotBlank()) city = existingCity
            errorMessage = null
            isSaving = false
        }
    }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = {
            if (!isSaving) onDismiss()
        },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(
            dismissOnBackPress = !isSaving,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        ),
        dismissOnBackdropClick = false
    ) { animateAndDismiss ->
        fun submitDetails() {
            if (isSaving) return
            val cleanName = fullName.trim()
            val cleanWhatsappInput = whatsappNumber.trim()
            val cleanDigits = cleanWhatsappInput.replace(Regex("\\D"), "")
            val cleanCity = if (isCityLocked) existingCity else city.trim()

            when {
                isPlaceholderFullName(cleanName) -> {
                    errorMessage = "Please enter your Full Name (at least 2 characters)."
                    return
                }
                cleanWhatsappInput.isBlank() || cleanDigits.length < 10 || cleanDigits.length > 15 -> {
                    errorMessage = "Please enter a valid WhatsApp number (e.g. 03001234567)."
                    return
                }
                cleanCity.length < 2 -> {
                    errorMessage = "Please enter your City name."
                    return
                }
            }

            val standardizedPhone = FirestoreRepository.standardizePhone(cleanWhatsappInput)
                .ifBlank { cleanWhatsappInput }

            errorMessage = null
            isSaving = true

            onSave(cleanName, standardizedPhone, cleanCity) { success, err ->
                isSaving = false
                if (success) {
                    Toast.makeText(context, "Profile details saved!", Toast.LENGTH_SHORT).show()
                    animateAndDismiss()
                } else {
                    errorMessage = err ?: "Could not save profile details. Please try again."
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.28f)),
            tonalElevation = 8.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .safeDrawingPadding()
                .imePadding()
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Emerald500.copy(alpha = 0.14f))
                            .border(1.dp, Emerald500.copy(alpha = 0.35f), CircleShape),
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
                            text = "Complete Your Profile",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Required for account verification & support",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!isSaving) {
                        IconButton(
                            onClick = { animateAndDismiss() },
                            modifier = Modifier
                                .size(34.dp)
                                .tvFocusTarget(
                                    label = "Close",
                                    category = "BUTTON",
                                    shape = CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Text(
                    text = "Welcome to MovizNow! Please enter your missing Full Name, WhatsApp Number, and City to complete your account details.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = errorMessage!!,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // 1. Full Name
                OutlinedTextField(
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        errorMessage = null
                    },
                    label = { Text("Full Name *") },
                    placeholder = { Text("Enter your full name") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = Emerald500
                        )
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    ),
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

                // 2. WhatsApp Number
                OutlinedTextField(
                    value = whatsappNumber,
                    onValueChange = {
                        whatsappNumber = it
                        errorMessage = null
                    },
                    label = { Text("WhatsApp Number *") },
                    placeholder = { Text("e.g. 03001234567") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Phone,
                            contentDescription = null,
                            tint = Emerald500
                        )
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = if (isCityLocked) ImeAction.Done else ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (isCityLocked) submitDetails()
                        }
                    ),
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

                // 3. City
                OutlinedTextField(
                    value = city,
                    onValueChange = {
                        if (!isCityLocked) {
                            city = it
                            errorMessage = null
                        }
                    },
                    label = { Text("City *") },
                    placeholder = { Text("e.g. Lahore, Karachi, Islamabad") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Place,
                            contentDescription = null,
                            tint = Emerald500
                        )
                    },
                    trailingIcon = {
                        if (isCityLocked) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Locked",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    singleLine = true,
                    enabled = !isSaving && !isCityLocked,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitDetails() }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { base ->
                            if (!isCityLocked) {
                                base.tvFocusTarget(
                                    label = "City",
                                    category = "INPUT",
                                    actionHint = "OK • Edit",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.01f
                                )
                            } else {
                                base
                            }
                        }
                )

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { animateAndDismiss() },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(0.38f)
                            .tvFocusTarget(
                                label = "Later",
                                category = "BUTTON",
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        Text(
                            text = "Later",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }

                    Button(
                        onClick = { submitDetails() },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(0.62f)
                            .tvFocusTarget(
                                label = "Save & Continue",
                                category = "BUTTON",
                                actionHint = "OK • Save",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.03f
                            )
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                text = "Save & Continue",
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
