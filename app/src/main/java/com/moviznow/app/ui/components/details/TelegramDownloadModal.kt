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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.extractor.StreamExtractor
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.LinkSlotDescriptor
import com.moviznow.app.data.util.LinkSlotScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class TelegramPackSlotItem(
    val link: StreamLink,
    val scope: LinkSlotScope,
    val index: Int
)

private fun inferTelegramSlotFromSubtitle(
    link: StreamLink,
    subtitle: String?
): LinkSlotDescriptor {
    val sub = subtitle.orEmpty()
    val seMatch = Regex("""S(\d+)\s*E(\d+)""", RegexOption.IGNORE_CASE).find(sub)
    if (seMatch != null) {
        val sNum = seMatch.groupValues[1].toIntOrNull()
        val eNum = seMatch.groupValues[2].toIntOrNull()
        return CatalogLinkSanitizer.buildSlotDescriptor(
            scope = LinkSlotScope.EPISODE,
            link = link,
            seasonNumber = sNum,
            episodeNumber = eNum
        )
    }
    val seasonMatch = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE).find(sub)
    if (seasonMatch != null) {
        val sNum = seasonMatch.groupValues[1].toIntOrNull()
        val scope = when {
            sub.contains("zip", ignoreCase = true) || link.name.contains("zip", ignoreCase = true) -> LinkSlotScope.ZIP
            sub.contains("folder", ignoreCase = true) || link.id.equals("folder", ignoreCase = true) -> LinkSlotScope.FOLDER
            else -> LinkSlotScope.MKV
        }
        return CatalogLinkSanitizer.buildSlotDescriptor(
            scope = scope,
            link = link,
            seasonNumber = sNum
        )
    }
    val fallbackScope = when {
        link.isSample || link.id.equals("sample", ignoreCase = true) || sub.contains("sample", ignoreCase = true) -> LinkSlotScope.SAMPLE
        else -> LinkSlotScope.MOVIE
    }
    return CatalogLinkSanitizer.buildSlotDescriptor(scope = fallbackScope, link = link)
}

@Composable
fun TelegramDownloadModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    contentItem: ContentItem?,
    languageManager: LanguageManager,
    selectedLink: StreamLink? = null,
    selectedLinkSubtitle: String? = null,
    selectedSlot: LinkSlotDescriptor? = null
) {
    var cachedItem by remember { mutableStateOf(contentItem) }
    if (contentItem != null) {
        cachedItem = contentItem
    }
    var cachedSelectedLink by remember { mutableStateOf(selectedLink) }
    var cachedSelectedSubtitle by remember { mutableStateOf(selectedLinkSubtitle) }
    var cachedSelectedSlot by remember { mutableStateOf(selectedSlot) }
    if (isOpen) {
        cachedSelectedLink = selectedLink
        cachedSelectedSubtitle = selectedLinkSubtitle
        cachedSelectedSlot = selectedSlot
    }

    val activeContent = contentItem ?: cachedItem ?: return
    val activeSelectedLink = if (isOpen) selectedLink else cachedSelectedLink
    val activeSelectedSubtitle = if (isOpen) selectedLinkSubtitle else cachedSelectedSubtitle
    val activeSelectedSlot = if (isOpen) selectedSlot else cachedSelectedSlot

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    var resolvingLinkId by remember { mutableStateOf<String?>(null) }

    fun openTelegramOrBrowser(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val launched = com.moviznow.app.util.ExternalAppLauncher.openTelegram(context, trimmed)
        if (!launched) {
            Toast.makeText(
                context,
                t("Failed to resolve Telegram link"),
                Toast.LENGTH_SHORT
            ).show()
        }
        return launched
    }

    fun handleResolveAndDownload(
        id: String,
        link: StreamLink,
        slot: LinkSlotDescriptor,
        closeOnSuccess: Boolean = false
    ) {
        if (resolvingLinkId != null) return
        coroutineScope.launch {
            resolvingLinkId = id
            try {
                val resolvedTgUrl = if (
                    activeContent.id.isNotBlank() &&
                    (link.url.isBlank() || CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(link.url))
                ) {
                    StreamExtractor.resolveTelegramSlot(activeContent.id, slot)
                } else {
                    HubcloudExtractor.resolveTelegramUrl(link.url)
                }
                if (!resolvedTgUrl.isNullOrBlank()) {
                    val launched = openTelegramOrBrowser(resolvedTgUrl)
                    if (launched && closeOnSuccess) {
                        onClose()
                    }
                } else {
                    Toast.makeText(
                        context,
                        t("Failed to resolve Telegram link"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    t("An error occurred fetching Telegram link"),
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                resolvingLinkId = null
            }
        }
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val modalBg = if (isDark) Color(0xFF18181B) else Color.White
    val modalBorder = if (isDark) Color(0xFF27272A) else Color(0xFFE4E4E7)
    val headerBg = if (isDark) Color(0xFF09090B) else Color(0xFFFAFAFA)
    val cardBg = if (isDark) Color(0xFF27272A).copy(alpha = 0.55f) else Color(0xFFF4F4F5)
    val cardBgSubtle = if (isDark) Color(0xFF27272A).copy(alpha = 0.4f) else Color(0xFFFAFAFA)
    val cardBorder = if (isDark) Color(0xFF3F3F46) else Color(0xFFE4E4E7)
    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
    val mutedColor = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    val subtleColor = if (isDark) Color(0xFFD4D4D8) else Color(0xFF3F3F46)
    val dividerColor = if (isDark) Color(0xFF27272A) else Color(0xFFE4E4E7)
    val telegramAccent = if (isDark) Color(0xFF24A1DE) else Color(0xFF0284C7)
    val sizeAccent = if (isDark) Color(0xFF10B981) else Color(0xFF059669)

    AnimatedModalDialog(
        visible = isOpen && contentItem != null,
        onDismissRequest = onClose,
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = if (isDark) 0.75f else 0.65f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val closeBtnRequester = remember { FocusRequester() }
        val firstActionRequester = remember { FocusRequester() }
        val listState = rememberLazyListState()
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val screenWidthDp = configuration.screenWidthDp.coerceAtLeast(320)

        val isSingleConfirmMode = activeSelectedLink != null
        val modalMaxWidth = if (isSingleConfirmMode) {
            420.dp
        } else if (isLandscape) {
            (screenWidthDp * 0.88f).coerceIn(520f, 680f).dp
        } else {
            520.dp
        }
        val modalMaxHeight = if (isLandscape) (screenHeightDp * 0.90f).dp else (screenHeightDp * 0.86f).coerceAtMost(620f).dp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.098f).coerceIn(36f, 40f).dp else 42.dp

        LaunchedEffect(Unit) {
            delay(80)
            if (runCatching { firstActionRequester.requestFocus() }.isFailure) {
                runCatching { closeBtnRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = if (isLandscape) 12.dp else 16.dp, vertical = if (isLandscape) 8.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
                color = modalBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, modalBorder),
                shadowElevation = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = modalMaxWidth)
                    .then(
                        if (isSingleConfirmMode) Modifier.wrapContentHeight()
                        else Modifier.heightIn(max = modalMaxHeight)
                    )
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                if (activeSelectedLink != null) {
                    val singleId = "selected_${activeSelectedLink.id.ifBlank { activeSelectedLink.name.ifBlank { "tg" } }}"
                    val resolvedSingleSlot = activeSelectedSlot ?: inferTelegramSlotFromSubtitle(activeSelectedLink, activeSelectedSubtitle)
                    val isResolvingSingle = resolvingLinkId == singleId
                    val linkLabel = activeSelectedLink.name.ifBlank { "1080p HD" }
                    val sizeLabel = if (activeSelectedLink.size.isNotBlank()) {
                        "${activeSelectedLink.size} ${activeSelectedLink.unit}".trim()
                    } else ""

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = telegramAccent.copy(alpha = 0.14f),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Send,
                                            contentDescription = null,
                                            tint = telegramAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = t("Download via Telegram"),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 16.sp,
                                        color = titleColor,
                                        style = CrispCompactTextStyle
                                    )
                                    Text(
                                        text = activeContent.title,
                                        fontSize = 12.sp,
                                        color = mutedColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = animateAndDismiss,
                                enabled = !isResolvingSingle,
                                modifier = Modifier
                                    .size(34.dp)
                                    .focusRequester(closeBtnRequester)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = mutedColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cardBg,
                            border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (!activeSelectedSubtitle.isNullOrBlank()) {
                                        "$activeSelectedSubtitle • $linkLabel"
                                    } else {
                                        linkLabel
                                    },
                                    color = titleColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (sizeLabel.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = sizeLabel,
                                        color = sizeAccent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = t("Are you sure you want to download this file via Telegram?"),
                            color = subtleColor,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = animateAndDismiss,
                                enabled = !isResolvingSingle,
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = subtleColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(
                                    text = t("Cancel"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    handleResolveAndDownload(
                                        id = singleId,
                                        link = activeSelectedLink,
                                        slot = resolvedSingleSlot,
                                        closeOnSuccess = true
                                    )
                                },
                                enabled = !isResolvingSingle,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = telegramAccent),
                                modifier = Modifier
                                    .weight(1.35f)
                                    .height(44.dp)
                                    .focusRequester(firstActionRequester)
                            ) {
                                if (isResolvingSingle) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Resolving...",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = t("Open Telegram"),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Header
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(headerBg)
                                .padding(horizontal = if (isLandscape) 16.dp else 18.dp, vertical = if (isLandscape) 10.dp else 14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = telegramAccent.copy(alpha = 0.14f),
                                    modifier = Modifier.size(if (isLandscape) 34.dp else 38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null,
                                            tint = telegramAccent,
                                            modifier = Modifier.size(if (isLandscape) 18.dp else 20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = t("Telegram Download"),
                                        fontWeight = FontWeight.Black,
                                        fontSize = if (isLandscape) 15.sp else 16.sp,
                                        color = titleColor,
                                        style = CrispCompactTextStyle
                                    )
                                    Text(
                                        text = activeContent.title,
                                        fontSize = 12.sp,
                                        color = mutedColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = animateAndDismiss,
                                modifier = Modifier
                                    .size(34.dp)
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
                                    tint = mutedColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = dividerColor, thickness = 0.5.dp)

                        // Links Content
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(if (isLandscape) 12.dp else 16.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .remoteStepScroll(listState = listState, stepDp = 180.dp)
                        ) {
                            var assignedInitialFocus = false

                            // Movie Links (or Series root links)
                            val validMovieLinks = activeContent.movieLinks.filter {
                                !it.isSample && it.id != "sample" &&
                                    (CatalogLinkSanitizer.hasTelegramLinkOption(it) || CatalogLinkSanitizer.hasPlayableLink(it))
                            }
                            if (validMovieLinks.isNotEmpty()) {
                                item {
                                    Text(
                                        text = t("Movie Links"),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        color = mutedColor,
                                        letterSpacing = 1.sp
                                    )
                                }
                                itemsIndexed(validMovieLinks) { idx, link ->
                                    val id = "movie_$idx"
                                    val slot = CatalogLinkSanitizer.buildSlotDescriptor(LinkSlotScope.MOVIE, link, idx)
                                    val useInitialRequester = idx == 0 && !assignedInitialFocus
                                    if (useInitialRequester) assignedInitialFocus = true
                                    TelegramLinkCard(
                                        title = link.name.ifEmpty { "Download Link #${idx + 1}" },
                                        sizeStr = if (link.size.isNotEmpty()) "${link.size} ${link.unit}" else "",
                                        isResolving = resolvingLinkId == id,
                                        isLandscape = isLandscape,
                                        isDark = isDark,
                                        buttonHeight = actionBtnHeight,
                                        buttonModifier = if (useInitialRequester) Modifier.focusRequester(firstActionRequester) else Modifier,
                                        onDownloadClick = { handleResolveAndDownload(id, link, slot, closeOnSuccess = true) },
                                        buttonText = t("Download via Telegram")
                                    )
                                }
                            } else if (activeContent.type == "movie") {
                                item {
                                    Text(
                                        text = t("No downloadable links found for this movie."),
                                        color = Color(0xFF71717A),
                                        fontSize = 13.sp
                                    )
                                }
                            }

                            // Web Series Seasons & Episodes
                            if (activeContent.type == "series") {
                                if (activeContent.seasons.isEmpty() && validMovieLinks.isEmpty()) {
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
                                                color = titleColor
                                            )
                                        }

                                        val seasonPacks = buildList {
                                            season.seasonZipLinks.forEachIndexed { zIdx, packLink ->
                                                if (CatalogLinkSanitizer.hasTelegramLinkOption(packLink) || CatalogLinkSanitizer.hasPlayableLink(packLink)) {
                                                    add(TelegramPackSlotItem(packLink, LinkSlotScope.ZIP, zIdx))
                                                }
                                            }
                                            season.seasonMkvLinks.forEachIndexed { mIdx, packLink ->
                                                if (CatalogLinkSanitizer.hasTelegramLinkOption(packLink) || CatalogLinkSanitizer.hasPlayableLink(packLink)) {
                                                    add(TelegramPackSlotItem(packLink, LinkSlotScope.MKV, mIdx))
                                                }
                                            }
                                        }
                                        if (seasonPacks.isNotEmpty()) {
                                            itemsIndexed(seasonPacks) { pIdx, packEntry ->
                                                val packLink = packEntry.link
                                                val id = "sp_${season.seasonNumber}_${packEntry.scope.apiValue}_$pIdx"
                                                val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                                                    scope = packEntry.scope,
                                                    link = packLink,
                                                    fallbackIndex = packEntry.index,
                                                    seasonNumber = season.seasonNumber
                                                )
                                                val useInitialRequester = sIdx == 0 && pIdx == 0 && !assignedInitialFocus
                                                if (useInitialRequester) assignedInitialFocus = true
                                                TelegramLinkCard(
                                                    title = packLink.name.ifEmpty { "Season ${season.seasonNumber} Full Pack" },
                                                    sizeStr = if (packLink.size.isNotEmpty()) "${packLink.size} ${packLink.unit}" else "",
                                                    isResolving = resolvingLinkId == id,
                                                    isLandscape = isLandscape,
                                                    isDark = isDark,
                                                    buttonHeight = actionBtnHeight,
                                                    buttonModifier = if (useInitialRequester) Modifier.focusRequester(firstActionRequester) else Modifier,
                                                    onDownloadClick = { handleResolveAndDownload(id, packLink, slot, closeOnSuccess = true) },
                                                    buttonText = t("Download via Telegram")
                                                )
                                            }
                                        }

                                        itemsIndexed(season.episodes) { eIdx, episode ->
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = cardBgSubtle,
                                                border = androidx.compose.foundation.BorderStroke(0.5.dp, cardBorder),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                            ) {
                                                Column(modifier = Modifier.padding(if (isLandscape) 10.dp else 12.dp)) {
                                                    Text(
                                                        text = "Ep ${episode.episodeNumber} - ${episode.title}",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = titleColor
                                                    )
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    val epLinks = episode.links.filter {
                                                        !it.isSample && it.id != "sample" &&
                                                            (CatalogLinkSanitizer.hasTelegramLinkOption(it) || CatalogLinkSanitizer.hasPlayableLink(it))
                                                    }
                                                    if (epLinks.isNotEmpty()) {
                                                        epLinks.forEachIndexed { lIdx, l ->
                                                            val id = "se_${season.seasonNumber}_${episode.episodeNumber}_$lIdx"
                                                            val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                                                                scope = LinkSlotScope.EPISODE,
                                                                link = l,
                                                                fallbackIndex = lIdx,
                                                                seasonNumber = season.seasonNumber,
                                                                episodeNumber = episode.episodeNumber
                                                            )
                                                            val useInitialRequester = sIdx == 0 && eIdx == 0 && lIdx == 0 && !assignedInitialFocus
                                                            if (useInitialRequester) assignedInitialFocus = true
                                                            TelegramLinkCard(
                                                                title = l.name.ifEmpty { "Episode Link" },
                                                                sizeStr = if (l.size.isNotEmpty()) "${l.size} ${l.unit}" else "",
                                                                isResolving = resolvingLinkId == id,
                                                                isLandscape = isLandscape,
                                                                isDark = isDark,
                                                                buttonHeight = actionBtnHeight,
                                                                buttonModifier = if (useInitialRequester) Modifier.focusRequester(firstActionRequester) else Modifier,
                                                                onDownloadClick = { handleResolveAndDownload(id, l, slot, closeOnSuccess = true) },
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
}

@Composable
private fun TelegramLinkCard(
    title: String,
    sizeStr: String,
    isResolving: Boolean,
    isLandscape: Boolean,
    isDark: Boolean,
    buttonHeight: Dp,
    buttonModifier: Modifier = Modifier,
    onDownloadClick: () -> Unit,
    buttonText: String
) {
    val cardBg = if (isDark) Color(0xFF27272A).copy(alpha = 0.6f) else Color(0xFFF4F4F5)
    val cardBorder = if (isDark) Color(0xFF3F3F46) else Color(0xFFE4E4E7)
    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
    val mutedColor = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    val telegramAccent = if (isDark) Color(0xFF24A1DE) else Color(0xFF0284C7)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sizeStr.isNotEmpty()) {
                        Text(
                            text = sizeStr,
                            fontSize = 11.sp,
                            color = mutedColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Button(
                    onClick = onDownloadClick,
                    enabled = !isResolving,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = telegramAccent),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = buttonModifier
                        .widthIn(min = 160.dp, max = 220.dp)
                        .height(buttonHeight)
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
                            modifier = Modifier.size(15.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Resolving...", fontSize = 11.5.sp, color = Color.White, maxLines = 1)
                    } else {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = buttonText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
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
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (sizeStr.isNotEmpty()) {
                        Text(
                            text = sizeStr,
                            fontSize = 11.sp,
                            color = mutedColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onDownloadClick,
                    enabled = !isResolving,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = telegramAccent),
                    modifier = buttonModifier
                        .fillMaxWidth()
                        .height(buttonHeight)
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
}
