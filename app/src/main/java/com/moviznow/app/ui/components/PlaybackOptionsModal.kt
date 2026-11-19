package com.moviznow.app.ui.components

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.TelegramBlue
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackOptionsModal(
    title: String,
    streamUrl: String,
    candidates: List<CandidateLink> = emptyList(),
    linkName: String = "",
    linkSize: String = "",
    isSeries: Boolean = false,
    isZip: Boolean = false,
    isMkv: Boolean = false,
    isLinkReported: Boolean = false,
    onReportLink: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onPlayInApp: (String) -> Unit
) {
    val context = LocalContext.current

    // Sort candidates: Pixeldrain first (Server 1), then FSLv2 (Server 2), then FSL (Server 3), then others
    val sortedCandidates = remember(candidates, streamUrl) {
        val validCandidates = candidates.filterNot { cand ->
            com.moviznow.app.data.extractor.HubcloudExtractor.isNonStreamableUrl(cand.url)
        }
        val list = if (validCandidates.isNotEmpty()) {
            validCandidates.sortedBy { cand ->
                val t = cand.text.lowercase()
                val u = cand.url.lowercase()
                when {
                    t.contains("pixeldrain") || t.contains("pixelserver") || u.contains("pixeldrain") -> 0
                    t.contains("fslv2") || t.contains("fsl v2") || u.contains("fslv2") -> 1
                    t.contains("fsl") || u.contains("fsl") || u.contains("r2.cloudflarestorage") || u.contains("r2.dev") -> 2
                    else -> 3
                }
            }
        } else if (streamUrl.isNotBlank() && !com.moviznow.app.data.extractor.HubcloudExtractor.isNonStreamableUrl(streamUrl)) {
            listOf(CandidateLink(text = "Direct Server", url = streamUrl))
        } else {
            emptyList()
        }
        list
    }

    var selectedUrl by remember(streamUrl, sortedCandidates) {
        mutableStateOf(sortedCandidates.firstOrNull()?.url ?: streamUrl)
    }
    var copied by remember { mutableStateOf(false) }
    var reportedLocal by remember(isLinkReported) { mutableStateOf(isLinkReported) }
    val tvFocusController = LocalTvFocusController.current
    val primaryActionFocusRequester = remember { FocusRequester() }
    val sheetScrollState = rememberScrollState()

    // Request focus onto the primary player action as soon as the sheet opens so remote Up/Down works immediately
    LaunchedEffect(Unit) {
        delay(120L)
        runCatching { primaryActionFocusRequester.requestFocus() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141418),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                        tvFocusController.onRemoteKeyEvent(native.keyCode)
                        if (isKeyboardBackKeyEvent(native) && native.repeatCount == 0) {
                            onDismiss()
                            return@onPreviewKeyEvent true
                        }
                    } else if (native.action == android.view.KeyEvent.ACTION_UP && isKeyboardBackKeyEvent(native)) {
                        return@onPreviewKeyEvent true
                    }
                    false
                }
                .remoteStepScroll(scrollState = sheetScrollState, stepDp = 160.dp)
                .verticalScroll(sheetScrollState)
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row matching web MovieDetails.tsx lines 5147-5166
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isZip) "Download Season Pack" else "Play Content",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(title)
                                val resolvedLink = ContentFormatters.resolvePlaybackQuality(linkName)
                                if (resolvedLink.isNotBlank() && !title.contains(resolvedLink, ignoreCase = true)) {
                                    append(" - $resolvedLink")
                                }
                            },
                            fontSize = 12.5.sp,
                            color = Color(0xFFA1A1AA),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (linkSize.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF10B981).copy(alpha = 0.12f))
                                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = linkSize,
                                    color = Color(0xFF34D399),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(34.dp)
                        .tvFocusTarget(
                            label = "Close",
                            category = "BUTTON",
                            shape = CircleShape,
                            scaleOnFocus = 1.12f
                        )
                        .clip(CircleShape)
                        .background(Color(0xFF27272A))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color(0xFFA1A1AA),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Server Selector (Pixeldrain / FSL / Mirrors) matching web MovieDetails.tsx lines 5169-5190
            if (sortedCandidates.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Select Server",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFA1A1AA)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(sortedCandidates) { index, cand ->
                            val isChosen = selectedUrl == cand.url
                            val label = remember(cand.text, cand.url, index) {
                                val lower = (cand.text + " " + cand.url).lowercase()
                                val typeLabel = when {
                                    lower.contains("pixeldrain") || lower.contains("pixelserver") -> "Pixeldrain"
                                    lower.contains("fslv2") || lower.contains("fsl v2") -> "FSLv2"
                                    lower.contains("fsl") || lower.contains("r2.cloudflarestorage") || lower.contains("r2.dev") -> "FSL"
                                    cand.text.isNotBlank() -> cand.text
                                    else -> "Direct"
                                }
                                "Server ${index + 1} ($typeLabel)"
                            }
                            Surface(
                                onClick = { selectedUrl = cand.url },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChosen) Emerald500 else Color(0xFF18181B),
                                border = if (isChosen) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier.tvFocusTarget(
                                    label = label,
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.05f
                                )
                            ) {
                                Text(
                                    text = label,
                                    color = if (isChosen) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (!isZip) {
                // 1. Primary Play Movie / Episode in MovizNow Player
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .focusRequester(primaryActionFocusRequester)
                        .tvFocusTarget(
                            label = when {
                                isMkv -> "Play Full Season"
                                isSeries -> "Play Episode"
                                else -> "Play Movie"
                            },
                            category = "BUTTON",
                            shape = RoundedCornerShape(12.dp),
                            scaleOnFocus = 1.03f
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(Emerald500)
                        .clickable {
                            onDismiss()
                            onPlayInApp(selectedUrl)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isMkv -> "Play Full Season"
                                isSeries -> "Play Episode"
                                else -> "Play Movie"
                            },
                            color = Color.Black,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.5.sp
                        )
                    }
                }

            // 2. Play in Video Player (System Chooser)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .tvFocusTarget(
                        label = "Play in Video Player",
                        category = "BUTTON",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.03f
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .background(Emerald500.copy(alpha = 0.14f))
                    .border(1.dp, Emerald500.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .clickable {
                        onDismiss()
                        launchGenericPlayer(context, selectedUrl, title)
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleOutline,
                        contentDescription = null,
                        tint = Color(0xFF34D399),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Play in Video Player",
                        color = Color(0xFF34D399),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    )
                }
            }

            // 3. MX Player & VLC Player 2-Column Row (Matching web MovieDetails.tsx lines 5212-5234)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // MX Player
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .tvFocusTarget(
                            label = "MX Player",
                            category = "BUTTON",
                            shape = RoundedCornerShape(12.dp),
                            scaleOnFocus = 1.04f
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF3B82F6).copy(alpha = 0.16f))
                        .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable {
                            onDismiss()
                            launchMxPlayer(context, selectedUrl, title)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "MX Player",
                            color = Color(0xFF60A5FA),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }

                    // VLC Player
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .tvFocusTarget(
                                label = "VLC Player",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.04f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF97316).copy(alpha = 0.16f))
                            .border(1.dp, Color(0xFFF97316).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                launchVlc(context, selectedUrl, title)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFFFB923C),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "VLC Player",
                                color = Color(0xFFFB923C),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }

            // 4. Report Link & Copy Link 2-Column Row (Matching web MovieDetails.tsx lines 5236-5276)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Report Link (if not Working)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .then(
                            if (!reportedLocal) {
                                Modifier.tvFocusTarget(
                                    label = "Report Link",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.04f
                                )
                            } else Modifier
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (reportedLocal) Color(0xFFF59E0B).copy(alpha = 0.16f)
                            else Color(0xFF27272A)
                        )
                        .border(
                            1.dp,
                            if (reportedLocal) Color(0xFFF59E0B).copy(alpha = 0.35f)
                            else Color.White.copy(alpha = 0.1f),
                            RoundedCornerShape(12.dp)
                        )
                        .clickable(enabled = !reportedLocal) {
                            reportedLocal = true
                            onReportLink?.invoke()
                            Toast.makeText(context, "Link reported to admin for verification", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.ReportProblem,
                                contentDescription = null,
                                tint = if (reportedLocal) Color(0xFFFBBF24) else Color(0xFFA1A1AA),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (reportedLocal) "Link Reported" else "Report Link",
                                color = if (reportedLocal) Color(0xFFFBBF24) else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                        }
                        Text(
                            text = if (reportedLocal) "(Pending)" else "(if not Working)",
                            color = if (reportedLocal) Color(0xFFFBBF24).copy(alpha = 0.8f) else Color(0xFF71717A),
                            fontSize = 9.5.sp
                        )
                    }
                }

                // Copy Link
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .tvFocusTarget(
                            label = "Copy Link",
                            category = "BUTTON",
                            shape = RoundedCornerShape(12.dp),
                            scaleOnFocus = 1.04f
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF27272A))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                        .clickable {
                            copyToClipboard(context, selectedUrl)
                            copied = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (copied) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = if (copied) Color(0xFF34D399) else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copied) "Copied!" else "Copy Link",
                            color = if (copied) Color(0xFF34D399) else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }

            // 5. Direct Download Button (Matching web MovieDetails.tsx lines 5278-5295)
            val downloadGradient = remember {
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFF2563EB), Color(0xFF4F46E5))
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .then(if (isZip) Modifier.focusRequester(primaryActionFocusRequester) else Modifier)
                    .tvFocusTarget(
                        label = if (isZip) "Download Zip" else "Download",
                        category = "BUTTON",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.03f
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .background(downloadGradient)
                    .clickable {
                        onDismiss()
                        downloadVideo(context, selectedUrl, title, linkName)
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isZip) "Download Zip" else "Download",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp
                    )
                }
            }

            // 6. Open in Telegram Option
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .tvFocusTarget(
                        label = "Share / Open in Telegram",
                        category = "BUTTON",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.03f
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .background(TelegramBlue.copy(alpha = 0.15f))
                    .border(1.dp, TelegramBlue.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .clickable {
                        onDismiss()
                        launchTelegram(context, selectedUrl, title)
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = null,
                        tint = TelegramBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Share / Open in Telegram",
                        color = TelegramBlue,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private fun launchVlc(context: Context, streamUrl: String, title: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage("org.videolan.vlc")
            setDataAndTypeAndNormalize(Uri.parse(streamUrl), "video/*")
            putExtra("title", title)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "VLC not installed. Opening in system player...", Toast.LENGTH_SHORT).show()
        launchGenericPlayer(context, streamUrl, title)
    }
}

private fun launchMxPlayer(context: Context, streamUrl: String, title: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage("com.mxtech.videoplayer.ad")
            setDataAndTypeAndNormalize(Uri.parse(streamUrl), "video/*")
            putExtra("title", title)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            val proIntent = Intent(Intent.ACTION_VIEW).apply {
                setPackage("com.mxtech.videoplayer.pro")
                setDataAndTypeAndNormalize(Uri.parse(streamUrl), "video/*")
                putExtra("title", title)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(proIntent)
        } catch (e2: Exception) {
            Toast.makeText(context, "MX Player not installed. Opening in system player...", Toast.LENGTH_SHORT).show()
            launchGenericPlayer(context, streamUrl, title)
        }
    }
}

private fun launchGenericPlayer(context: Context, streamUrl: String, title: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), "video/*")
            putExtra(Intent.EXTRA_TITLE, title)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(Intent.createChooser(intent, "Play with...").apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    } catch (e: Exception) {
        Toast.makeText(context, "Could not open player: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun downloadVideo(context: Context, streamUrl: String, title: String, linkName: String = "") {
    try {
        val fileName = ContentFormatters.buildDownloadFileName(
            displayTitle = title,
            streamUrl = streamUrl,
            linkName = linkName
        )
        val request = DownloadManager.Request(Uri.parse(streamUrl))
            .setTitle(title)
            .setDescription("Downloading via MovizNow")
            .setMimeType(ContentFormatters.resolveDownloadMimeType(fileName))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.enqueue(request)
        Toast.makeText(context, "Download started: $fileName", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        try {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(streamUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(browserIntent)
        } catch (_: Exception) {
            Toast.makeText(context, "Failed to start download: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("MovizNow Stream URL", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "Stream link copied to clipboard!", Toast.LENGTH_SHORT).show()
}

private fun launchTelegram(context: Context, streamUrl: String, title: String) {
    try {
        val telegramIntent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("https://t.me/share/url?url=${Uri.encode(streamUrl)}&text=${Uri.encode("🎬 $title — MovizNow High-Speed Direct Stream")}")
            setPackage("org.telegram.messenger")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(telegramIntent)
    } catch (e: Exception) {
        try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/share/url?url=${Uri.encode(streamUrl)}&text=${Uri.encode("🎬 $title — MovizNow High-Speed Direct Stream")}"))
            webIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(webIntent)
        } catch (e2: Exception) {
            Toast.makeText(context, "Telegram not installed", Toast.LENGTH_SHORT).show()
        }
    }
}
