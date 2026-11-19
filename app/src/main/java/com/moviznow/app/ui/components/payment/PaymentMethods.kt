package com.moviznow.app.ui.components.payment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.context.BankAccount
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500

fun parseHexColor(hexStr: String?, fallback: Color = Emerald500): Color {
    if (hexStr.isNullOrBlank()) return fallback
    val c = hexStr.trim().lowercase()
    if (c == "white") return Color.White
    if (c == "black") return Color.Black
    val clean = c.removePrefix("#")
    return try {
        when (clean.length) {
            3 -> {
                val r = clean.substring(0, 1).repeat(2).toInt(16)
                val g = clean.substring(1, 2).repeat(2).toInt(16)
                val b = clean.substring(2, 3).repeat(2).toInt(16)
                Color(r, g, b)
            }
            6 -> {
                val r = clean.substring(0, 2).toInt(16)
                val g = clean.substring(2, 4).toInt(16)
                val b = clean.substring(4, 6).toInt(16)
                Color(r, g, b)
            }
            8 -> {
                val a = clean.substring(0, 2).toInt(16)
                val r = clean.substring(2, 4).toInt(16)
                val g = clean.substring(4, 6).toInt(16)
                val b = clean.substring(6, 8).toInt(16)
                Color(r, g, b, a)
            }
            else -> fallback
        }
    } catch (e: Exception) {
        fallback
    }
}

/**
 * Exact port of web `isLightColor(colorStr?: string): boolean` from PaymentMethods.tsx
 */
fun isLightColorStr(colorStr: String?): Boolean {
    if (colorStr.isNullOrBlank()) return false
    val c = colorStr.trim().lowercase()
    if (c == "#fff" || c == "#ffffff" || c == "white") return true
    if (c.startsWith("#") && (c.length == 4 || c.length == 7)) {
        var hex = c.substring(1)
        if (hex.length == 3) {
            hex = hex.map { "$it$it" }.joinToString("")
        }
        val r = hex.substring(0, 2).toIntOrNull(16)
        val g = hex.substring(2, 4).toIntOrNull(16)
        val b = hex.substring(4, 6).toIntOrNull(16)
        if (r != null && g != null && b != null) {
            val yiq = (r * 299 + g * 587 + b * 114) / 1000.0
            return yiq >= 180.0
        }
    }
    return false
}

fun isIBANNumber(value: String): Boolean {
    val clean = value.replace("\\s".toRegex(), "")
    return clean.matches(Regex("^[A-Z]{2}[0-9]{2}[A-Z0-9]{4,30}$", RegexOption.IGNORE_CASE))
}

@Composable
fun PaymentMethods(
    settings: AppSettings,
    selectedBankId: String?,
    onSelectBank: (BankAccount) -> Unit,
    modifier: Modifier = Modifier,
    onCopiedFeedback: () -> Unit = {}
) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    val accounts = remember(settings.bankAccounts) {
        if (settings.bankAccounts.isNotEmpty()) settings.bankAccounts else AppSettings().bankAccounts
    }

    val currentBank = remember(selectedBankId, accounts) {
        accounts.firstOrNull { it.id == selectedBankId } ?: accounts.firstOrNull()
    }

    // Custom Payment Details Fallback
    if (settings.paymentDetails.isNotBlank()) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = settings.paymentDetails,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(16.dp)
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Bank Selection Buttons Grid (matches PaymentMethods.tsx 2-column grid)
        accounts.chunked(2).forEach { rowAccounts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowAccounts.forEach { bank ->
                    val isSelected = bank.id == currentBank?.id
                    val isAuto = bank.allowAutoApproval

                    val baseBgColorStr = bank.labelColor.ifBlank { bank.color }.ifBlank { "#10b981" }
                    val isBgLight = isLightColorStr(baseBgColorStr)

                    // Calculate contrasting text color exactly like PaymentMethods.tsx
                    var textColorStr = bank.textColor.trim()
                    if (textColorStr.isEmpty() || (isBgLight && isLightColorStr(textColorStr))) {
                        textColorStr = if (isBgLight) "#000000" else "#ffffff"
                    } else if (!isBgLight && !isLightColorStr(textColorStr) &&
                        (textColorStr.equals("#000000", ignoreCase = true) || textColorStr.equals("#000", ignoreCase = true))
                    ) {
                        textColorStr = "#ffffff"
                    }

                    val baseBgColor = parseHexColor(baseBgColorStr, Emerald500)
                    val textColor = parseHexColor(textColorStr, if (isBgLight) Color.Black else Color.White)
                    val badgeTextColor = if (isBgLight) Color.Black else Color.White
                    val badgeBgColor = if (isAuto) {
                        if (isBgLight) Color.Black.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.20f)
                    } else {
                        if (isBgLight) Color.Black.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.30f)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (isSelected) 1f else 0.88f)
                            .tvFocusTarget(
                                label = bank.name,
                                category = "PAYMENT",
                                actionHint = "OK • Select Bank",
                                shape = RoundedCornerShape(16.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(baseBgColor)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) Emerald500 else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                onSelectBank(bank)
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                if (bank.iconUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = bank.iconUrl,
                                        contentDescription = bank.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = bank.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            if (isAuto) {
                                Surface(
                                    color = badgeBgColor,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Bolt,
                                            contentDescription = null,
                                            tint = badgeTextColor,
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(
                                            text = "Auto",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 9.sp,
                                            color = badgeTextColor
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    color = badgeBgColor,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Manual",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        color = badgeTextColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowAccounts.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Selected Bank Details Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Header: Account Title
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "ACCOUNT TITLE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currentBank?.accountTitle?.ifBlank { settings.accountTitle }?.ifBlank { "Asmat Ullah" }
                                ?: settings.accountTitle.ifBlank { "Asmat Ullah" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Emerald500.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Emerald500,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Account Number / IBAN with Copy Button
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val rawNumber = currentBank?.accountNumber?.ifBlank { settings.accountNumber }?.ifBlank { "03416286423" }
                        ?: settings.accountNumber.ifBlank { "03416286423" }
                    val isIban = isIBANNumber(rawNumber)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isIban) "IBAN NUMBER" else "ACCOUNT NUMBER",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!currentBank?.name.isNullOrBlank()) {
                            Text(
                                text = currentBank!!.name.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Black,
                                color = Emerald500
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = rawNumber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = Emerald500,
                                modifier = Modifier.weight(1f)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(rawNumber))
                                    copied = true
                                    onCopiedFeedback()
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (copied) Emerald500 else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (copied) Color.White else MaterialTheme.colorScheme.onSurface
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .tvFocusTarget(
                                        label = "Copy Account Number",
                                        category = "BUTTON",
                                        actionHint = "OK • Copy",
                                        shape = RoundedCornerShape(8.dp),
                                        scaleOnFocus = 1.04f
                                    )
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (copied) "Copied" else "Copy",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Verification Capability Indicator footer
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (currentBank?.allowAutoApproval != false) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "⚡ Instant AI Auto-Approval Supported",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Emerald500
                            )
                        }
                        Text(
                            text = "Verified via Bank API",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Manual Admin Review Required",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Manual verification",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
