package com.moviznow.app.ui.components.details

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TelegramDownloadModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    contentItem: ContentItem?,
    languageManager: LanguageManager
) {
    var cachedItem by remember { mutableStateOf(contentItem) }
    if (contentItem != null) {
        cachedItem = contentItem
    }
    val activeContent = contentItem ?: cachedItem ?: return

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    var resolvingLinkId by remember { mutableStateOf<String?>(null) }

    fun isHubcloudLink(url: String): Boolean {
        val l = url.lowercase()
        return l.contains("hubcloud") || l.contains("hubcould") || l.contains("hubdrive") ||
                l.contains("moviesdrive") || l.contains("skymovies") || l.contains("mdrive") ||
                l.contains("filmygo") || l.contains("t.me") || l.contains("telegram")
    }

    fun openTelegramOrBrowser(url: String) {
        try {
            val uri = Uri.parse(url)
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Could not open link: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleResolveAndDownload(id: String, link: StreamLink) {
        coroutineScope.launch {
            resolvingLinkId = id
            try {
                // If link is already tg:// or t.me, open directly
                if (link.url.startsWith("tg://") || link.url.contains("t.me/")) {
                    openTelegramOrBrowser(link.url)
                    resolvingLinkId = null
                    return@launch
                }

                // Resolve Hubcloud stream/download link
                val extraction = HubcloudExtractor.extract(link.url)
                val targetUrl = extraction.directUrl ?: link.url
                openTelegramOrBrowser(targetUrl)
            } catch (e: Exception) {
                // Fallback to original url
                openTelegramOrBrowser(link.url)
            } finally {
                resolvingLinkId = null
            }
        }
    }

    AnimatedModalDialog(
        visible = isOpen && contentItem != null,
        onDismissRequest = onClose,
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = 0.75f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val closeBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { closeBtnRequester.requestFocus() } catch (_: Exception) {}
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF18181B),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF27272A)),
                shadowElevation = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .heightIn(max = 620.dp)
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF09090B))
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF24A1DE).copy(alpha = 0.15f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        tint = Color(0xFF24A1DE),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = t("Telegram Download"),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = Color.White
                                )
                                Text(
                                    text = activeContent.title,
                                    fontSize = 12.sp,
                                    color = Color(0xFFA1A1AA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = animateAndDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .focusRequester(closeBtnRequester)
                                .tvFocusTarget(
                                    label = "Close Telegram Download",
                                    category = "DIALOG",
                                    actionHint = "OK • Close",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.08f
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color(0xFFA1A1AA),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFF27272A), thickness = 0.5.dp)

                    // Links Content
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        // Movie Links
                        if (activeContent.type == "movie") {
                            val validMovieLinks = activeContent.movieLinks.filter { isHubcloudLink(it.url) || it.url.isNotEmpty() }
                            if (validMovieLinks.isNotEmpty()) {
                                item {
                                    Text(
                                        text = t("Movie Links"),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFFA1A1AA),
                                        letterSpacing = 1.sp
                                    )
                                }
                                itemsIndexed(validMovieLinks) { idx, link ->
                                    val id = "movie_$idx"
                                    TelegramLinkCard(
                                        title = link.name.ifEmpty { "Download Link #${idx + 1}" },
                                        sizeStr = if (link.size.isNotEmpty()) "${link.size} ${link.unit}" else "",
                                        isResolving = resolvingLinkId == id,
                                        onDownloadClick = { handleResolveAndDownload(id, link) },
                                        buttonText = t("Download via Telegram")
                                    )
                                }
                            } else {
                                item {
                                    Text(
                                        text = t("No downloadable links found for this movie."),
                                        color = Color(0xFF71717A),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }

                        // Web Series Seasons & Episodes
                        if (activeContent.type == "series") {
                            if (activeContent.seasons.isEmpty()) {
                                item {
                                    Text(
                                        text = t("No season links available."),
                                        color = Color(0xFF71717A),
                                        fontSize = 13.sp
                                    )
                                }
                            } else {
                                activeContent.seasons.forEachIndexed { sIdx, season ->
                                    item {
                                        Text(
                                            text = "${t("Season")} ${season.seasonNumber}: ${season.title}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color.White
                                        )
                                    }

                                    itemsIndexed(season.episodes) { eIdx, episode ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color(0xFF27272A).copy(alpha = 0.4f),
                                            border = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0xFF3F3F46)),
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Text(
                                                    text = "Ep ${episode.episodeNumber} - ${episode.title}",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                val epLinks = episode.links.filter { isHubcloudLink(it.url) || it.url.isNotEmpty() }
                                                if (epLinks.isNotEmpty()) {
                                                    epLinks.forEachIndexed { lIdx, l ->
                                                        val id = "se_${season.seasonNumber}_${episode.episodeNumber}_$lIdx"
                                                        TelegramLinkCard(
                                                            title = l.name.ifEmpty { "Episode Link" },
                                                            sizeStr = if (l.size.isNotEmpty()) "${l.size} ${l.unit}" else "",
                                                            isResolving = resolvingLinkId == id,
                                                            onDownloadClick = { handleResolveAndDownload(id, l) },
                                                            buttonText = t("Download via Telegram")
                                                        )
                                                        Spacer(modifier = Modifier.height(6.dp))
                                                    }
                                                } else {
                                                    Text(text = t("No links available"), fontSize = 11.sp, color = Color(0xFF71717A))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelegramLinkCard(
    title: String,
    sizeStr: String,
    isResolving: Boolean,
    onDownloadClick: () -> Unit,
    buttonText: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF27272A).copy(alpha = 0.6f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3F3F46)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (sizeStr.isNotEmpty()) {
                    Text(
                        text = sizeStr,
                        fontSize = 11.sp,
                        color = Color(0xFFA1A1AA),
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = onDownloadClick,
                enabled = !isResolving,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF24A1DE)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .tvFocusTarget(
                        label = "$buttonText ($title)",
                        category = "DOWNLOAD",
                        actionHint = "OK • Download",
                        shape = RoundedCornerShape(10.dp),
                        scaleOnFocus = 1.03f
                    )
            ) {
                if (isResolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Resolving...", fontSize = 12.sp, color = Color.White)
                } else {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = buttonText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}
