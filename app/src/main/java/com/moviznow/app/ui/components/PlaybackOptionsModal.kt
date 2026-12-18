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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.download.DownloadStatus
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.TelegramBlue
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackOptionsModal(
    title: String,
    streamUrl: String,
    candidates: List<CandidateLink> = emptyList(),
    linkName: String = "",
    linkSize: String = "",
    contentId: String = "",
    contentKey: String = "",
    posterUrl: String = "",
    sourceUrl: String = "",
    isSeries: Boolean = false,
    isZip: Boolean = false,
    isMkv: Boolean = false,
    slotScope: String = "",
    slotSeasonNumber: Int? = null,
    slotEpisodeNumber: Int? = null,
    slotLinkIndex: Int? = null,
    slotLinkId: String = "",
    slotLinkName: String = "",
    isLinkReported: Boolean = false,
    onReportLink: (() -> Unit)? = null,
    onTrackLinkOpen: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onPlayInApp: (String) -> Unit,
    onDownloadStarted: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val isLightTheme = colorScheme.background.luminance() > 0.5f
    val modalBgColor = if (isLightTheme) colorScheme.surface else Color(0xFF141418)
    val modalBorderColor = if (isLightTheme) colorScheme.outline.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f)
    val primaryTextColor = colorScheme.onSurface
    val secondaryTextColor = colorScheme.onSurfaceVariant
    val subtleSurfaceColor = if (isLightTheme) colorScheme.surfaceVariant else Color(0xFF27272A)
    val chipUnselectedBg = if (isLightTheme) colorScheme.surfaceVariant else Color(0xFF18181B)
    val chipUnselectedBorder = if (isLightTheme) colorScheme.outline.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.12f)
    val emeraldAccentText = if (isLightTheme) Color(0xFF059669) else Color(0xFF34D399)
    val mxAccentText = if (isLightTheme) Color(0xFF2563EB) else Color(0xFF60A5FA)
    val vlcAccentText = if (isLightTheme) Color(0xFFEA580C) else Color(0xFFFB923C)
    val warningAccentText = if (isLightTheme) Color(0xFFD97706) else Color(0xFFFBBF24)
    val telegramAccentText = if (isLightTheme) Color(0xFF0284C7) else TelegramBlue

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp
    val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
    val screenWidthDp = configuration.screenWidthDp.coerceAtLeast(320)

    val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.88f).coerceIn(520f, 700f).dp else 520.dp
    val modalMaxHeight = (screenHeightDp * 0.92f).dp
    val primaryBtnHeight = if (isLandscape) (screenHeightDp * 0.11f).coerceIn(38f, 44f).dp else 48.dp
    val secondaryBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 46.dp
    val utilityBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 44f).dp else 48.dp
    val compactBtnHeight = if (isLandscape) (screenHeightDp * 0.10f).coerceIn(36f, 42f).dp else 42.dp
    val sectionSpacing = if (isLandscape) 8.dp else 10.dp

    // Sort candidates: Pixeldrain first (Server 1), then FSLv2 (Server 2), then FSL (Server 3), then others
    fun isSafeStreamOrLocalUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        if (trimmed.isBlank()) return false
        if (trimmed.startsWith("file://") || trimmed.startsWith("content://")) return true
        return HubcloudExtractor.isDirectPlayableUrl(url)
    }

    val sortedCandidates = remember(candidates, streamUrl) {
        val validCandidates = candidates.filter { cand ->
            isSafeStreamOrLocalUrl(cand.url)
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
        } else if (isSafeStreamOrLocalUrl(streamUrl)) {
            listOf(CandidateLink(text = "Direct Server", url = streamUrl))
        } else {
            emptyList()
        }
        list
    }

    var selectedUrl by remember(streamUrl, sortedCandidates) {
        mutableStateOf(
            sortedCandidates.firstOrNull()?.url
                ?: if (isSafeStreamOrLocalUrl(streamUrl)) streamUrl else ""
        )
    }
    val downloadTasks by InAppDownloadManager.getInstance(context).tasks.collectAsState()
    val existingCompletedZipTask = remember(isZip, downloadTasks, contentKey, sourceUrl, selectedUrl) {
        if (!isZip) null
        else downloadTasks.firstOrNull { task ->
            task.status == DownloadStatus.COMPLETED &&
                task.isZip &&
                File(task.filePath).exists() &&
                (
                    (contentKey.isNotBlank() && task.contentKey == contentKey) ||
                        (sourceUrl.isNotBlank() && task.sourceUrl == sourceUrl) ||
                        task.streamUrl == selectedUrl
                    )
        }
    }
    var copied by remember { mutableStateOf(false) }
    var reportedLocal by remember(isLinkReported) { mutableStateOf(isLinkReported) }
    val tvFocusController = LocalTvFocusController.current
    val primaryActionFocusRequester = remember { FocusRequester() }
    val sheetScrollState = rememberScrollState()
    val effectiveTrackLinkLabel = remember(linkName, title, isZip, isMkv) {
        linkName.trim().ifBlank { title.trim() }.ifBlank {
            when {
                isZip -> "Season Zip"
                isMkv -> "Full Season"
                else -> "Stream"
            }
        }
    }

    // Request focus onto the primary player action as soon as the sheet opens so remote Up/Down works immediately
    LaunchedEffect(Unit) {
        delay(120L)
        runCatching { primaryActionFocusRequester.requestFocus() }
    }

    AnimatedModalDialog(
        visible = true,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        contentAlignment = Alignment.Center
    ) { animateAndDismiss ->
        Surface(
            shape = RoundedCornerShape(if (isLandscape) 20.dp else 22.dp),
            color = modalBgColor,
            border = BorderStroke(1.dp, modalBorderColor),
            tonalElevation = if (isLightTheme) 2.dp else 8.dp,
            shadowElevation = 20.dp,
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = if (isLandscape) 12.dp else 16.dp, vertical = if (isLandscape) 8.dp else 12.dp)
                .widthIn(max = modalMaxWidth)
                .heightIn(max = modalMaxHeight)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .remoteStepScroll(scrollState = sheetScrollState, stepDp = 160.dp)
                    .verticalScroll(sheetScrollState)
                    .padding(horizontal = if (isLandscape) 16.dp else 20.dp, vertical = if (isLandscape) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(sectionSpacing)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isZip) "Download Season Pack" else "Play Content",
                            fontSize = if (isLandscape) 16.5.sp else 18.sp,
                            fontWeight = FontWeight.Black,
                            color = primaryTextColor
                        )
                        Spacer(modifier = Modifier.height(if (isLandscape) 2.dp else 4.dp))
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
                                fontSize = if (isLandscape) 12.sp else 12.5.sp,
                                color = secondaryTextColor,
                                maxLines = if (isLandscape) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (linkSize.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF10B981).copy(alpha = if (isLightTheme) 0.14f else 0.12f))
                                        .border(1.dp, Color(0xFF10B981).copy(alpha = if (isLightTheme) 0.42f else 0.3f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = linkSize,
                                        color = emeraldAccentText,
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
                            .background(subtleSurfaceColor)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = secondaryTextColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Server Selector (Pixeldrain / FSL / Mirrors)
                if (sortedCandidates.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 6.dp)) {
                        Text(
                            text = "Select Server",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = secondaryTextColor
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
                                    color = if (isChosen) Emerald500 else chipUnselectedBg,
                                    border = if (isChosen) null else BorderStroke(1.dp, chipUnselectedBorder),
                                    modifier = Modifier.tvFocusTarget(
                                        label = label,
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isChosen) Color.White else primaryTextColor,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = if (isLandscape) 6.dp else 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                val playLabel = when {
                    isMkv -> "Play Full Season"
                    isSeries -> "Play Episode"
                    else -> "Play Movie"
                }

                @Composable
                fun PrimaryPlayButton(btnModifier: Modifier) {
                    Box(
                        modifier = btnModifier
                            .height(primaryBtnHeight)
                            .focusRequester(primaryActionFocusRequester)
                            .tvFocusTarget(
                                label = playLabel,
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(Emerald500)
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                onDismiss()
                                onPlayInApp(selectedUrl)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(if (isLandscape) 18.dp else 20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = playLabel,
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = if (isLandscape) 13.sp else 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                @Composable
                fun SystemPlayerButton(btnModifier: Modifier) {
                    Box(
                        modifier = btnModifier
                            .height(if (isLandscape) primaryBtnHeight else secondaryBtnHeight)
                            .tvFocusTarget(
                                label = "Play in Video Player",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(Emerald500.copy(alpha = if (isLightTheme) 0.12f else 0.14f))
                            .border(1.dp, Emerald500.copy(alpha = if (isLightTheme) 0.45f else 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                onDismiss()
                                launchGenericPlayer(context, selectedUrl, title)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PlayCircleOutline,
                                contentDescription = null,
                                tint = emeraldAccentText,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Play in Video Player",
                                color = emeraldAccentText,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isLandscape) 12.5.sp else 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                @Composable
                fun ExternalPlayersRow() {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // MX Player
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isLandscape) compactBtnHeight else 44.dp)
                                .tvFocusTarget(
                                    label = "MX Player",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.04f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF3B82F6).copy(alpha = if (isLightTheme) 0.11f else 0.16f))
                                .border(1.dp, Color(0xFF3B82F6).copy(alpha = if (isLightTheme) 0.42f else 0.35f), RoundedCornerShape(12.dp))
                                .clickable {
                                    onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                    onDismiss()
                                    launchMxPlayer(context, selectedUrl, title)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = mxAccentText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "MX Player",
                                    color = mxAccentText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                            }
                        }

                        // VLC Player
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isLandscape) compactBtnHeight else 44.dp)
                                .tvFocusTarget(
                                    label = "VLC Player",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.04f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF97316).copy(alpha = if (isLightTheme) 0.11f else 0.16f))
                                .border(1.dp, Color(0xFFF97316).copy(alpha = if (isLightTheme) 0.42f else 0.35f), RoundedCornerShape(12.dp))
                                .clickable {
                                    onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                    onDismiss()
                                    launchVlc(context, selectedUrl, title)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = vlcAccentText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "VLC Player",
                                    color = vlcAccentText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }
                }

                if (isZip && existingCompletedZipTask != null && onDownloadStarted != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(primaryBtnHeight)
                            .focusRequester(primaryActionFocusRequester)
                            .tvFocusTarget(
                                label = "Open Downloaded Zip Episodes",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(Emerald500)
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                onDismiss()
                                onDownloadStarted()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.FolderZip,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Open Downloaded Zip (View Episodes)",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = if (isLandscape) 12.5.sp else 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else if (!isZip) {
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PrimaryPlayButton(Modifier.weight(1f))
                            SystemPlayerButton(Modifier.weight(1f))
                        }
                    } else {
                        PrimaryPlayButton(Modifier.fillMaxWidth())
                        SystemPlayerButton(Modifier.fillMaxWidth())
                    }
                    ExternalPlayersRow()
                }

                // Report Link & Copy Link 2-Column Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(utilityBtnHeight)
                            .tvFocusTarget(
                                label = if (reportedLocal) "Link Reported" else "Report Link",
                                category = "BUTTON",
                                actionHint = if (reportedLocal) "Reported" else "OK • Report",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.04f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (reportedLocal) Color(0xFFF59E0B).copy(alpha = if (isLightTheme) 0.14f else 0.16f)
                                else subtleSurfaceColor
                            )
                            .border(
                                1.dp,
                                if (reportedLocal) Color(0xFFF59E0B).copy(alpha = if (isLightTheme) 0.45f else 0.35f)
                                else chipUnselectedBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable(enabled = !reportedLocal) {
                                if (onReportLink != null) {
                                    onReportLink.invoke()
                                } else {
                                    reportedLocal = true
                                    Toast.makeText(context, "Link reported to admin for verification", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.ReportProblem,
                                    contentDescription = null,
                                    tint = if (reportedLocal) warningAccentText else secondaryTextColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (reportedLocal) "Link Reported" else "Report Link",
                                    color = if (reportedLocal) warningAccentText else primaryTextColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                )
                            }
                            Text(
                                text = if (reportedLocal) "(Pending)" else "(if not Working)",
                                color = if (reportedLocal) warningAccentText.copy(alpha = 0.85f) else secondaryTextColor,
                                fontSize = 9.5.sp
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(utilityBtnHeight)
                            .tvFocusTarget(
                                label = "Copy Link",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.04f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(subtleSurfaceColor)
                            .border(1.dp, chipUnselectedBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                val copyUrl = HubcloudExtractor.toPixeldrainPageUrl(selectedUrl)
                                copyToClipboard(context, copyUrl)
                                copied = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (copied) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = if (copied) emeraldAccentText else primaryTextColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (copied) "Copied!" else "Copy Link",
                                color = if (copied) emeraldAccentText else primaryTextColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                val downloadGradient = remember {
                    Brush.horizontalGradient(
                        colors = listOf(Color(0xFF2563EB), Color(0xFF4F46E5))
                    )
                }

                @Composable
                fun DirectDownloadButton(btnModifier: Modifier) {
                    Box(
                        modifier = btnModifier
                            .height(if (isLandscape) primaryBtnHeight else 48.dp)
                            .then(
                                if (isZip && (existingCompletedZipTask == null || onDownloadStarted == null)) {
                                    Modifier.focusRequester(primaryActionFocusRequester)
                                } else Modifier
                            )
                            .tvFocusTarget(
                                label = if (isZip) "Download Zip" else "Download",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(downloadGradient)
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                val fallbackList = sortedCandidates
                                    .map { it.url }
                                    .filter { it.isNotBlank() && it != selectedUrl }
                                onDismiss()
                                downloadVideo(
                                    context = context,
                                    streamUrl = selectedUrl,
                                    title = title,
                                    linkName = linkName,
                                    contentId = contentId,
                                    contentKey = contentKey,
                                    posterUrl = posterUrl,
                                    sourceUrl = sourceUrl,
                                    fallbackUrls = fallbackList,
                                    isZip = isZip,
                                    isMkv = isMkv,
                                    slotScope = slotScope,
                                    slotSeasonNumber = slotSeasonNumber,
                                    slotEpisodeNumber = slotEpisodeNumber,
                                    slotLinkIndex = slotLinkIndex,
                                    slotLinkId = slotLinkId,
                                    slotLinkName = slotLinkName.ifBlank { linkName }
                                )
                                onDownloadStarted?.invoke()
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
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isZip) "Download Zip" else "Download",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = if (isLandscape) 13.sp else 14.sp
                            )
                        }
                    }
                }

                @Composable
                fun TelegramShareButton(btnModifier: Modifier) {
                    Box(
                        modifier = btnModifier
                            .height(if (isLandscape) primaryBtnHeight else compactBtnHeight)
                            .tvFocusTarget(
                                label = "Share in Telegram",
                                category = "BUTTON",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .background(TelegramBlue.copy(alpha = if (isLightTheme) 0.11f else 0.15f))
                            .border(1.dp, TelegramBlue.copy(alpha = if (isLightTheme) 0.42f else 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                onTrackLinkOpen?.invoke(effectiveTrackLinkLabel)
                                onDismiss()
                                launchTelegram(context, selectedUrl, title)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = null,
                                tint = telegramAccentText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Share in Telegram",
                                color = telegramAccentText,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isLandscape) 12.sp else 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DirectDownloadButton(Modifier.weight(1f))
                        TelegramShareButton(Modifier.weight(1f))
                    }
                } else {
                    DirectDownloadButton(Modifier.fillMaxWidth())
                    TelegramShareButton(Modifier.fillMaxWidth())
                }

                Spacer(modifier = Modifier.height(if (isLandscape) 2.dp else 4.dp))
            }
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

private fun downloadVideo(
    context: Context,
    streamUrl: String,
    title: String,
    linkName: String = "",
    contentId: String = "",
    contentKey: String = "",
    posterUrl: String = "",
    sourceUrl: String = "",
    fallbackUrls: List<String> = emptyList(),
    isZip: Boolean = false,
    isMkv: Boolean = false,
    slotScope: String = "",
    slotSeasonNumber: Int? = null,
    slotEpisodeNumber: Int? = null,
    slotLinkIndex: Int? = null,
    slotLinkId: String = "",
    slotLinkName: String = ""
) {
    try {
        val resolvedQuality = ContentFormatters.resolvePlaybackQuality(linkName)
        val safeSourceUrl = sourceUrl.trim().takeUnless {
            com.moviznow.app.data.util.CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it)
        }.orEmpty()
        val task = InAppDownloadManager.getInstance(context).enqueueDownload(
            streamUrl = streamUrl,
            title = title,
            subtitle = resolvedQuality.ifBlank { linkName },
            contentId = contentId,
            posterUrl = posterUrl,
            contentKey = contentKey,
            sourceUrl = safeSourceUrl,
            fallbackUrls = fallbackUrls,
            isZip = isZip,
            isMkv = isMkv,
            slotScope = slotScope,
            slotSeasonNumber = slotSeasonNumber,
            slotEpisodeNumber = slotEpisodeNumber,
            slotLinkIndex = slotLinkIndex,
            slotLinkId = slotLinkId,
            slotLinkName = slotLinkName
        )
        Toast.makeText(context, "High-speed download started: ${task.title}", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        try {
            val fileName = ContentFormatters.buildDownloadFileName(
                displayTitle = title,
                streamUrl = streamUrl,
                linkName = linkName,
                forceZip = isZip
            )
            val notificationTitle = ContentFormatters.formatInAppDownloadNotificationTitle(
                rawTitle = title,
                qualitySubtitle = ContentFormatters.resolvePlaybackQuality(linkName).ifBlank { linkName }
            )
            val request = DownloadManager.Request(Uri.parse(streamUrl))
                .setTitle(notificationTitle)
                .setDescription("Downloading via MovizNow")
                .setMimeType(ContentFormatters.resolveDownloadMimeType(fileName))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(context, "Download started: $fileName", Toast.LENGTH_LONG).show()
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
    val tgUrl = "https://t.me/share/url?url=${Uri.encode(streamUrl)}&text=${Uri.encode("🎬 $title — MovizNow High-Speed Direct Stream")}"
    if (!com.moviznow.app.util.ExternalAppLauncher.openTelegram(context, tgUrl)) {
        Toast.makeText(context, "Telegram not installed", Toast.LENGTH_SHORT).show()
    }
}
