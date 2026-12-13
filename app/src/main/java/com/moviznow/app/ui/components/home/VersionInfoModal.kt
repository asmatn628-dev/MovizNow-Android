package com.moviznow.app.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.moviznow.app.BuildConfig
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun VersionInfoModal(
    isOpen: Boolean,
    onClose: () -> Unit
) {
    val (buildDateTime, localTzLabel) = remember {
        val raw = BuildConfig.PRODUCTION_BUILD_TIME_PKT.replace(Regex("\\s*\\(PKT\\)\\s*", RegexOption.IGNORE_CASE), "").trim()
        val pktTz = TimeZone.getTimeZone("Asia/Karachi")
        val parsedDate: Date? = listOf(
            "MMM dd, yyyy, hh:mm a",
            "MMM d, yyyy, h:mm a",
            "MMM dd, yyyy HH:mm",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        ).firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = if (pattern.endsWith("'Z'")) TimeZone.getTimeZone("UTC") else pktTz
                }.parse(raw)
            }.getOrNull()
        }
        val localTz = TimeZone.getDefault()
        if (parsedDate != null) {
            val outFmt = SimpleDateFormat("MMM dd, yyyy, hh:mm a", Locale.US).apply {
                timeZone = localTz
            }
            val tzShort = if (localTz.id == "Asia/Karachi") "PKT"
            else localTz.getDisplayName(localTz.inDaylightTime(parsedDate), TimeZone.SHORT, Locale.US)
                .takeIf { !it.isNullOrBlank() } ?: "LOCAL"
            outFmt.format(parsedDate) to tzShort
        } else {
            raw.ifBlank { "Production Build" } to "PKT"
        }
    }

    val versionName = BuildConfig.VERSION_NAME.ifEmpty { "1.0.0" }
    val parts = versionName.split(".")
    val major = parts.getOrNull(0) ?: "1"
    val minor = parts.getOrNull(1) ?: "0"
    val patch = parts.getOrNull(2) ?: "0"

    AnimatedModalDialog(
        visible = isOpen,
        onDismissRequest = onClose,
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        backdropColor = Color.Black.copy(alpha = 0.72f),
        dismissOnBackdropClick = true
    ) { animateAndDismiss ->
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.84f).coerceIn(520f, 660f).dp else 460.dp
        val modalMaxHeight = (screenHeightDp * 0.90f).dp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
        val scrollState = rememberScrollState()
        val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val emeraldAccent = if (isDark) Emerald400 else Emerald600
        val indigoAccent = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
        val indigoNumColor = if (isDark) Color(0xFF6366F1) else Color(0xFF4338CA)
        val skyAccent = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
        val skyNumColor = if (isDark) Color(0xFF0284C7) else Color(0xFF0369A1)
        val amberAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        val amberNumColor = if (isDark) Color(0xFFD97706) else Color(0xFF92400E)
        val primaryBtnBg = if (isDark) Emerald500 else Emerald600
        val primaryBtnFg = if (isDark) Color.Black else Color.White

        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .safeDrawingPadding()
                .widthIn(max = modalMaxWidth)
                .heightIn(max = modalMaxHeight),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .remoteStepScroll(scrollState = scrollState, stepDp = 160.dp)
                    .padding(if (isLandscape) 16.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Emerald500.copy(alpha = 0.15f))
                                .border(1.dp, Emerald500.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = emeraldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Version Info",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = emeraldAccent.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, emeraldAccent.copy(alpha = 0.4f))
                                ) {
                                    Text(
                                        text = "v$versionName",
                                        color = emeraldAccent,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Major.Minor.Patch",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    IconButton(
                        onClick = animateAndDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .tvFocusTarget(
                                label = "Close Version Info",
                                category = "BUTTON",
                                actionHint = "OK • Close",
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // PKT Production Build Date & Time Banner (baked at build time in Asia/Karachi PKT)
                Surface(
                    color = Emerald500.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = emeraldAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Column {
                                Text(
                                    text = "Production Build:",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = buildDateTime.ifBlank { "PKT Build" },
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = emeraldAccent
                                )
                            }
                        }
                        Surface(
                            color = emeraldAccent.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = localTzLabel,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = emeraldAccent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Breakdown Numbers
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("MAJOR", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = indigoAccent)
                            Text(major, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = indigoNumColor)
                        }
                        Text(".", fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.outline)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("MINOR", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = skyAccent)
                            Text(minor, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = skyNumColor)
                        }
                        Text(".", fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.outline)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("PATCH", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = amberAccent)
                            Text(patch, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, color = amberNumColor)
                        }
                    }
                }

                // Explanations
                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            VersionTierCard(
                                title = "Major ($major)",
                                description = "Core architecture, unified layout integration & major features.",
                                icon = Icons.Default.Layers,
                                accent = indigoAccent
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            VersionTierCard(
                                title = "Minor ($minor)",
                                description = "Catalog sync improvements, streaming links & OTT categories.",
                                icon = Icons.Default.Build,
                                accent = skyAccent
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            VersionTierCard(
                                title = "Patch ($patch)",
                                description = "Bug fixes, memory optimizations & fast offline caching.",
                                icon = Icons.Default.Schedule,
                                accent = amberAccent
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        VersionTierCard(
                            title = "Major ($major)",
                            description = "Core application architecture, unified web layout integration, and major feature updates.",
                            icon = Icons.Default.Layers,
                            accent = indigoAccent
                        )
                        VersionTierCard(
                            title = "Minor ($minor)",
                            description = "Catalog sync improvements, enhanced streaming links, and newly added OTT categories.",
                            icon = Icons.Default.Build,
                            accent = skyAccent
                        )
                        VersionTierCard(
                            title = "Patch ($patch)",
                            description = "Bug fixes, memory optimizations, and fast offline asset caching.",
                            icon = Icons.Default.Schedule,
                            accent = amberAccent
                        )
                    }
                }

                val gotItFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(80L)
                    runCatching { gotItFocusRequester.requestFocus() }
                }

                Button(
                    onClick = animateAndDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryBtnBg,
                        contentColor = primaryBtnFg
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth(if (isLandscape) 0.5f else 1f)
                        .align(Alignment.CenterHorizontally)
                        .height(actionBtnHeight)
                        .focusRequester(gotItFocusRequester)
                        .tvFocusTarget(
                            label = "Got It",
                            category = "BUTTON",
                            actionHint = "OK • Close",
                            shape = RoundedCornerShape(12.dp),
                            scaleOnFocus = 1.03f
                        )
                ) {
                    Text("Got It", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun VersionTierCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = accent)
                Text(description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 15.sp)
            }
        }
    }
}
