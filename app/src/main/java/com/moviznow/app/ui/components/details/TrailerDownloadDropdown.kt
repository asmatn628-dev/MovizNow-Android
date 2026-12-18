package com.moviznow.app.ui.components.details

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle

@Composable
fun TrailerDownloadDropdown(
    trailerUrl: String,
    sampleUrl: String? = null,
    hasSample: Boolean = false,
    onDownloadSample: (() -> Unit)? = null,
    title: String = "",
    onDownloadStarted: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val modalBg = if (isDark) Color(0xFF18181B) else Color.White
    val modalBorder = if (isDark) Color.White.copy(alpha = 0.15f) else Color(0xFFE4E4E7)
    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
    val mutedColor = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    val closeBtnBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFF4F4F5)
    val emeraldAccent = if (isDark) Color(0xFF10B981) else Color(0xFF059669)
    val directSafeSampleUrl = sampleUrl?.trim()?.takeIf {
        it.isNotBlank() && !com.moviznow.app.data.util.CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it)
    }

    if (trailerUrl.isBlank() && directSafeSampleUrl == null && !(hasSample && onDownloadSample != null)) return

    // Trigger icon button
    Box(
        modifier = modifier
            .size(38.dp)
            .tvFocusTarget(
                label = "Download Trailer",
                category = "BUTTON",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.08f
            )
            .clip(RoundedCornerShape(12.dp))
            .background(if (isDark) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.92f))
            .border(1.dp, if (isDark) Color.White.copy(alpha = 0.2f) else Color(0xFFD4D4D8), RoundedCornerShape(12.dp))
            .clickable { showDialog = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Download,
            contentDescription = "Download Trailer",
            tint = emeraldAccent,
            modifier = Modifier.size(18.dp)
        )
    }

    AnimatedModalDialog(
        visible = showDialog,
        onDismissRequest = { showDialog = false },
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = if (isDark) 0.82f else 0.65f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.78f).coerceIn(480f, 620f).dp else 460.dp
        val modalMaxHeight = (screenHeightDp * 0.90f).dp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
        val scrollState = rememberScrollState()
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(showDialog) {
            if (showDialog) {
                kotlinx.coroutines.delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = modalMaxWidth)
                    .heightIn(max = modalMaxHeight)
                    .clip(RoundedCornerShape(24.dp))
                    .background(modalBg)
                    .border(1.dp, modalBorder, RoundedCornerShape(24.dp))
                    .clickable(enabled = false) {}
                    .padding(if (isLandscape) 16.dp else 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .remoteStepScroll(scrollState = scrollState, stepDp = 150.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(emeraldAccent.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    tint = emeraldAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Trailer & Downloads",
                                color = titleColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                style = CrispCompactTextStyle
                            )
                        }

                        IconButton(
                            onClick = { showDialog = false },
                            modifier = Modifier
                                .size(32.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusTarget(
                                    label = "Close Trailer Downloads",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                                .clip(CircleShape)
                                .background(closeBtnBg)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = mutedColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 16.dp))

                    // Option 1: Clean Cobalt Download (No ads, direct)
                    DownloadOptionRow(
                        icon = Icons.Default.AutoAwesome,
                        iconTint = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
                        isDark = isDark,
                        title = "Fast Clean Download",
                        subtitle = "Cobalt video downloader (No ads, 1080p)",
                        badge = "Clean",
                        onClick = {
                            copyLink(context, trailerUrl)
                            openBrowserUrl(context, "https://cobalt.tools/")
                            showDialog = false
                        }
                    )

                    Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 10.dp))

                    // Option 2: YouTube Watch / Stream
                    DownloadOptionRow(
                        icon = Icons.Default.PlayArrow,
                        iconTint = if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626),
                        isDark = isDark,
                        title = "Watch Trailer on YouTube",
                        subtitle = "Official high-definition stream",
                        badge = "HD",
                        onClick = {
                            openBrowserUrl(context, trailerUrl)
                            showDialog = false
                        }
                    )

                    // Option 3: Sample Video Download (if available)
                    if (directSafeSampleUrl != null || (hasSample && onDownloadSample != null)) {
                        Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 10.dp))
                        DownloadOptionRow(
                            icon = Icons.Default.Movie,
                            iconTint = emeraldAccent,
                            isDark = isDark,
                            title = "Download Sample Clip",
                            subtitle = "Direct video sample download",
                            badge = "Sample",
                            onClick = {
                                if (onDownloadSample != null) {
                                    onDownloadSample()
                                } else if (directSafeSampleUrl != null) {
                                    val sampleTitle = if (title.isNotBlank()) "${title.trim()} - Sample" else "MovizNow Sample"
                                    downloadFile(context, directSafeSampleUrl, sampleTitle)
                                    onDownloadStarted?.invoke()
                                }
                                showDialog = false
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 16.dp))

                    // 1-Click Copy Trailer Link
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(actionBtnHeight)
                            .tvFocusTarget(
                                label = "Copy Trailer Link",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFFF4F4F5))
                            .border(1.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFE4E4E7), RoundedCornerShape(12.dp))
                            .clickable {
                                copyLink(context, trailerUrl)
                                Toast.makeText(context, "Trailer link copied", Toast.LENGTH_SHORT).show()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = emeraldAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Copy Trailer Link",
                                color = titleColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = CrispCompactTextStyle
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    isDark: Boolean,
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit
) {
    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
    val subtitleColor = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    val rowBg = if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFFFAFAFA)
    val rowBorder = if (isDark) Color.White.copy(alpha = 0.1f) else Color(0xFFE4E4E7)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = title,
                category = "OPTION",
                shape = RoundedCornerShape(14.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .border(0.8.dp, rowBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(iconTint.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        color = titleColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = CrispCompactTextStyle
                    )
                    Text(
                        text = subtitle,
                        color = subtitleColor,
                        fontSize = 11.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .background(iconTint.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(0.6.dp, iconTint.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    color = iconTint,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    style = CrispCompactTextStyle
                )
            }
        }
    }
}

private fun copyLink(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("MovizNow Trailer Link", url)
    clipboard.setPrimaryClip(clip)
}

private fun openBrowserUrl(context: Context, url: String) {
    com.moviznow.app.util.ExternalAppLauncher.openUrl(context, url)
}

private fun downloadFile(context: Context, url: String, fileName: String) {
    try {
        val task = com.moviznow.app.data.download.InAppDownloadManager.getInstance(context).enqueueDownload(
            streamUrl = url,
            title = fileName,
            subtitle = "Trailer / Sample"
        )
        Toast.makeText(context, "High-speed download started: ${task.title}", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        try {
            val safeFileName = ContentFormatters.buildDownloadFileName(
                displayTitle = fileName,
                streamUrl = url
            )
            val notificationTitle = ContentFormatters.formatInAppDownloadNotificationTitle(
                rawTitle = fileName,
                qualitySubtitle = "Trailer / Sample"
            )
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(notificationTitle)
                setDescription("Downloading with MovizNow")
                setMimeType(ContentFormatters.resolveDownloadMimeType(safeFileName))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFileName)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(context, "Download started: $safeFileName", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            openBrowserUrl(context, url)
        }
    }
}
