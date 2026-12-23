package com.moviznow.app.ui.components.details

import android.content.Intent
import com.moviznow.app.BuildConfig
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.UpcomingSubscriptionManager
import com.moviznow.app.ui.components.tvFocusTarget

private val SeasonBorderLeftColor = Color(0xFF10B981).copy(alpha = 0.45f)
private val SeasonBorderRightColor = Color(0xFF06B6D4).copy(alpha = 0.45f)

private val SeasonCardBorderBrush = Brush.horizontalGradient(
    colors = listOf(
        SeasonBorderLeftColor,
        Color(0xFF14B8A6).copy(alpha = 0.38f),
        SeasonBorderRightColor
    )
)

private enum class SeasonCardChrome {
    FULL,
    TOP_CAP,
    NONE
}

private fun Modifier.seasonCardSegmentBorder(
    isTop: Boolean = false,
    isBottom: Boolean = false,
    cornerRadiusDp: Dp = 22.dp,
    strokeWidthDp: Dp = 1.dp
): Modifier = drawWithContent {
    drawContent()
    val strokePx = strokeWidthDp.toPx()
    val halfStroke = strokePx / 2f
    val r = cornerRadiusDp.toPx()

    if (isTop && isBottom) {
        return@drawWithContent
    }

    val path = Path()
    when {
        isTop -> {
            path.moveTo(halfStroke, size.height)
            path.lineTo(halfStroke, r)
            path.arcTo(
                rect = Rect(halfStroke, halfStroke, 2f * r - halfStroke, 2f * r - halfStroke),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            path.lineTo(size.width - r, halfStroke)
            path.arcTo(
                rect = Rect(size.width - 2f * r + halfStroke, halfStroke, size.width - halfStroke, 2f * r - halfStroke),
                startAngleDegrees = 270f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            path.lineTo(size.width - halfStroke, size.height)
            drawPath(path = path, brush = SeasonCardBorderBrush, style = Stroke(width = strokePx))
        }
        isBottom -> {
            path.moveTo(halfStroke, 0f)
            path.lineTo(halfStroke, size.height - r)
            path.arcTo(
                rect = Rect(halfStroke, size.height - 2f * r + halfStroke, 2f * r - halfStroke, size.height - halfStroke),
                startAngleDegrees = 180f,
                sweepAngleDegrees = -90f,
                forceMoveTo = false
            )
            path.lineTo(size.width - r, size.height - halfStroke)
            path.arcTo(
                rect = Rect(size.width - 2f * r + halfStroke, size.height - 2f * r + halfStroke, size.width - halfStroke, size.height - halfStroke),
                startAngleDegrees = 90f,
                sweepAngleDegrees = -90f,
                forceMoveTo = false
            )
            path.lineTo(size.width - halfStroke, 0f)
            drawPath(path = path, brush = SeasonCardBorderBrush, style = Stroke(width = strokePx))
        }
        else -> {
            drawLine(
                color = SeasonBorderLeftColor,
                start = Offset(halfStroke, 0f),
                end = Offset(halfStroke, size.height),
                strokeWidth = strokePx
            )
            drawLine(
                color = SeasonBorderRightColor,
                start = Offset(size.width - halfStroke, 0f),
                end = Offset(size.width - halfStroke, size.height),
                strokeWidth = strokePx
            )
        }
    }
}

private val ComingSoonBannerBrush = Brush.horizontalGradient(
    listOf(
        Color(0xFFF59E0B).copy(alpha = 0.12f),
        Color(0xFFF97316).copy(alpha = 0.12f)
    )
)

private val PlayActiveBrush = Brush.horizontalGradient(
    listOf(Color(0xFF10B981), Color(0xFF0D9488))
)

private val DownloadActiveBrush = Brush.horizontalGradient(
    listOf(Color(0xFF0891B2), Color(0xFF2563EB))
)

private fun parseLinkSizeToMB(sizeStr: String, unit: String): Double {
    val value = sizeStr.trim().toDoubleOrNull() ?: 0.0
    if (value <= 0.0) return Double.MAX_VALUE
    return if (unit.equals("GB", ignoreCase = true)) value * 1000.0 else value
}

fun sortStreamLinksBySize(links: List<StreamLink>): List<StreamLink> {
    return links.sortedBy { parseLinkSizeToMB(it.size, it.unit) }
}

fun LazyListScope.seasonProgressItems(
    content: ContentItem,
    sortedSeasons: List<SeasonItem>,
    selectedSeasonNumber: Int,
    onSelectSeason: (Int) -> Unit,
    seasonTabsListState: LazyListState,
    watchedEpisodeIds: Set<String>,
    expandedEpisodeKeys: Set<String>,
    onToggleEpisodeDescription: (String) -> Unit,
    extractingLinkId: String? = null,
    isLandscape: Boolean,
    availableWidthDp: Int,
    onToggleEpisodeWatched: (String) -> Unit,
    onToggleSeasonWatched: ((List<String>, Boolean) -> Unit)? = null,
    onPlayEpisode: (Int, EpisodeItem, StreamLink) -> Unit,
    onDownloadEpisode: (Int, EpisodeItem, StreamLink) -> Unit = onPlayEpisode,
    onTelegramEpisode: (Int, EpisodeItem, StreamLink) -> Unit = onPlayEpisode,
    onPlaySeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    onDownloadSeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    onDownloadSeasonZip: ((SeasonItem, StreamLink) -> Unit)? = onDownloadSeasonPack,
    onPlaySeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = onPlaySeasonPack,
    onDownloadSeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = onDownloadSeasonPack,
    onTelegramSeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    isSeasonAccessible: (SeasonItem) -> Boolean = { true },
    cartItems: List<com.moviznow.app.data.model.OrderItemRecord> = emptyList(),
    seasonFee: Int = 100,
    onAddToCart: ((com.moviznow.app.data.model.OrderItemRecord) -> Unit)? = null,
    onNavigateToCart: (() -> Unit)? = null,
    onNavigateToMembership: (() -> Unit)? = null,
    topSpacing: Dp = 0.dp
) {
    if (sortedSeasons.isEmpty()) return
    val currentSeason = sortedSeasons.find { it.seasonNumber == selectedSeasonNumber } ?: sortedSeasons.first()
    val seasonAccessible = isSeasonAccessible(currentSeason)
    val hasSeasonPackLinks = currentSeason.seasonZipLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) } ||
        currentSeason.seasonMkvLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) }
    val hasEpisodes = currentSeason.episodes.isNotEmpty()

    item(key = "seasons_header_${content.id}", contentType = "seasons_header") {
        Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = topSpacing)) {
            SeasonHeaderAndSummaryCard(
                content = content,
                sortedSeasons = sortedSeasons,
                currentSeason = currentSeason,
                selectedSeasonNumber = currentSeason.seasonNumber,
                onSelectSeason = onSelectSeason,
                seasonTabsListState = seasonTabsListState,
                watchedEpisodeIds = watchedEpisodeIds,
                extractingLinkId = extractingLinkId,
                isLandscape = isLandscape,
                availableWidthDp = availableWidthDp,
                onToggleEpisodeWatched = onToggleEpisodeWatched,
                onToggleSeasonWatched = onToggleSeasonWatched,
                onDownloadSeasonZip = onDownloadSeasonZip,
                onPlaySeasonMkv = onPlaySeasonMkv,
                onDownloadSeasonMkv = onDownloadSeasonMkv,
                onTelegramSeasonPack = onTelegramSeasonPack,
                isSeasonAccessible = isSeasonAccessible,
                cartItems = cartItems,
                seasonFee = seasonFee,
                onAddToCart = onAddToCart,
                onNavigateToCart = onNavigateToCart,
                onNavigateToMembership = onNavigateToMembership,
                cardChrome = if (hasEpisodes) SeasonCardChrome.TOP_CAP else SeasonCardChrome.FULL
            )
        }
    }

    if (hasEpisodes) {
        val episodeColumns = if (isLandscape && availableWidthDp >= 780 && currentSeason.episodes.size > 1) 2 else 1
        val episodeRows = currentSeason.episodes.chunked(episodeColumns)

        itemsIndexed(
            items = episodeRows,
            key = { rowIdx, rowEpisodes ->
                "ep_row_${content.id}_s${currentSeason.seasonNumber}_${rowEpisodes.first().episodeNumber}_$rowIdx"
            },
            contentType = { _, _ -> "episode_row" }
        ) { rowIdx, rowEpisodes ->
            val isLastRow = rowIdx == episodeRows.lastIndex
            val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .then(
                        if (isLastRow) {
                            Modifier.clip(
                                RoundedCornerShape(
                                    topStart = 0.dp,
                                    topEnd = 0.dp,
                                    bottomStart = 22.dp,
                                    bottomEnd = 22.dp
                                )
                            )
                        } else Modifier
                    )
                    .background(surfaceColor)
                    .seasonCardSegmentBorder(
                        isTop = false,
                        isBottom = isLastRow
                    )
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        bottom = if (isLastRow) 16.dp else 10.dp
                    )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    rowEpisodes.forEach { episode ->
                        val epKey = "${content.id}_s${currentSeason.seasonNumber}_e${episode.episodeNumber}"
                        val isWatched = watchedEpisodeIds.contains(epKey)
                        val isExpanded = expandedEpisodeKeys.contains(epKey)

                        EpisodeItemRow(
                            contentId = content.id,
                            seasonNumber = currentSeason.seasonNumber,
                            episode = episode,
                            isWatched = isWatched,
                            isSeasonAccessible = seasonAccessible,
                            hasSeasonPackLinks = hasSeasonPackLinks,
                            extractingLinkId = extractingLinkId,
                            isMultiColumnEpisodeGrid = episodeColumns > 1,
                            isLandscape = isLandscape,
                            availableWidthDp = availableWidthDp,
                            isDescriptionExpanded = isExpanded,
                            onToggleDescription = { onToggleEpisodeDescription(epKey) },
                            onToggleWatched = { onToggleEpisodeWatched(epKey) },
                            onPlay = { link -> onPlayEpisode(currentSeason.seasonNumber, episode, link) },
                            onDownload = { link -> onDownloadEpisode(currentSeason.seasonNumber, episode, link) },
                            onTelegram = { link -> onTelegramEpisode(currentSeason.seasonNumber, episode, link) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (episodeColumns > 1 && rowEpisodes.size < episodeColumns) {
                        repeat(episodeColumns - rowEpisodes.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeasonProgressCard(
    content: ContentItem,
    watchedEpisodeIds: Set<String>,
    extractingLinkId: String? = null,
    onToggleEpisodeWatched: (String) -> Unit,
    onToggleSeasonWatched: ((List<String>, Boolean) -> Unit)? = null,
    onPlayEpisode: (Int, EpisodeItem, StreamLink) -> Unit,
    onDownloadEpisode: (Int, EpisodeItem, StreamLink) -> Unit = onPlayEpisode,
    onTelegramEpisode: (Int, EpisodeItem, StreamLink) -> Unit = onPlayEpisode,
    onPlaySeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    onDownloadSeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    onDownloadSeasonZip: ((SeasonItem, StreamLink) -> Unit)? = onDownloadSeasonPack,
    onPlaySeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = onPlaySeasonPack,
    onDownloadSeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = onDownloadSeasonPack,
    onTelegramSeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    isSeasonAccessible: (SeasonItem) -> Boolean = { true },
    cartItems: List<com.moviznow.app.data.model.OrderItemRecord> = emptyList(),
    seasonFee: Int = 100,
    onAddToCart: ((com.moviznow.app.data.model.OrderItemRecord) -> Unit)? = null,
    onNavigateToCart: (() -> Unit)? = null,
    onNavigateToMembership: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (content.seasons.isEmpty()) return
    val context = LocalContext.current

    val accessibleSeasonKey = content.seasons
        .filter { isSeasonAccessible(it) }
        .joinToString(",") { it.seasonNumber.toString() }

    // Sort accessible seasons first, then by seasonNumber ascending (matching web MovieDetails.tsx lines 4273-4279)
    val sortedSeasons = remember(content.seasons, content.id, accessibleSeasonKey) {
        content.seasons.sortedWith { a, b ->
            val aAcc = isSeasonAccessible(a)
            val bAcc = isSeasonAccessible(b)
            if (aAcc && !bAcc) -1
            else if (!aAcc && bAcc) 1
            else a.seasonNumber.compareTo(b.seasonNumber)
        }
    }

    fun seasonHasLinks(s: SeasonItem): Boolean {
        return CatalogLinkSanitizer.seasonHasPlayableLinks(s)
    }

    var hasUserSelectedSeason by rememberSaveable(content.id) { mutableStateOf(false) }

    var selectedSeasonNumber by rememberSaveable(content.id) {
        val lastEp = com.moviznow.app.data.util.PlaybackProgressStore.getLastSeriesEpisode(context, content.id)
        val initial = lastEp?.seasonNumber?.takeIf { sNum ->
            sortedSeasons.any { it.seasonNumber == sNum && isSeasonAccessible(it) }
        } ?: sortedSeasons.firstOrNull { isSeasonAccessible(it) && seasonHasLinks(it) }?.seasonNumber
            ?: sortedSeasons.firstOrNull { isSeasonAccessible(it) }?.seasonNumber
            ?: sortedSeasons.firstOrNull { seasonHasLinks(it) }?.seasonNumber
            ?: sortedSeasons.first().seasonNumber
        mutableIntStateOf(initial)
    }

    // Re-promote and auto-select the first accessible season whenever assignedContent/profile updates asynchronously,
    // unless the user manually picked a specific season tab.
    LaunchedEffect(content.id, accessibleSeasonKey) {
        if (hasUserSelectedSeason) return@LaunchedEffect
        val currentIsAccessible = sortedSeasons.any { it.seasonNumber == selectedSeasonNumber && isSeasonAccessible(it) }
        if (!currentIsAccessible) {
            val firstAccessible = sortedSeasons.firstOrNull { isSeasonAccessible(it) && seasonHasLinks(it) }
                ?: sortedSeasons.firstOrNull { isSeasonAccessible(it) }
            if (firstAccessible != null) {
                val lastEp = com.moviznow.app.data.util.PlaybackProgressStore.getLastSeriesEpisode(context, content.id)
                val preferred = lastEp?.seasonNumber?.takeIf { sNum ->
                    sortedSeasons.any { it.seasonNumber == sNum && isSeasonAccessible(it) }
                } ?: firstAccessible.seasonNumber
                selectedSeasonNumber = preferred
            }
        }
    }

    val currentSeason = sortedSeasons.find { it.seasonNumber == selectedSeasonNumber } ?: sortedSeasons.first()
    val seasonAccessible = isSeasonAccessible(currentSeason)
    val hasSeasonPackLinks = remember(currentSeason.seasonZipLinks, currentSeason.seasonMkvLinks) {
        currentSeason.seasonZipLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) } ||
            currentSeason.seasonMkvLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) }
    }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp
    val availableWidthDp = if (isLandscape) (configuration.screenWidthDp - 58).coerceAtLeast(320) else configuration.screenWidthDp
    val seasonTabsListState = rememberLazyListState()

    val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val hasEpisodes = currentSeason.episodes.isNotEmpty()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .border(1.dp, SeasonCardBorderBrush, RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            SeasonHeaderAndSummaryCard(
                content = content,
                sortedSeasons = sortedSeasons,
                currentSeason = currentSeason,
                selectedSeasonNumber = currentSeason.seasonNumber,
                onSelectSeason = { seasonNum ->
                    hasUserSelectedSeason = true
                    selectedSeasonNumber = seasonNum
                },
                seasonTabsListState = seasonTabsListState,
                watchedEpisodeIds = watchedEpisodeIds,
                extractingLinkId = extractingLinkId,
                isLandscape = isLandscape,
                availableWidthDp = availableWidthDp,
                onToggleEpisodeWatched = onToggleEpisodeWatched,
                onToggleSeasonWatched = onToggleSeasonWatched,
                onDownloadSeasonZip = onDownloadSeasonZip,
                onPlaySeasonMkv = onPlaySeasonMkv,
                onDownloadSeasonMkv = onDownloadSeasonMkv,
                onTelegramSeasonPack = onTelegramSeasonPack,
                isSeasonAccessible = isSeasonAccessible,
                cartItems = cartItems,
                seasonFee = seasonFee,
                onAddToCart = onAddToCart,
                onNavigateToCart = onNavigateToCart,
                onNavigateToMembership = onNavigateToMembership,
                cardChrome = SeasonCardChrome.NONE
            )

            if (hasEpisodes) {
                Spacer(modifier = Modifier.height(10.dp))
                val episodeColumns = if (isLandscape && availableWidthDp >= 780 && currentSeason.episodes.size > 1) 2 else 1
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    currentSeason.episodes.chunked(episodeColumns).forEach { rowEpisodes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            rowEpisodes.forEach { episode ->
                                val epKey = "${content.id}_s${currentSeason.seasonNumber}_e${episode.episodeNumber}"
                                val isWatched = watchedEpisodeIds.contains(epKey)

                                EpisodeItemRow(
                                    contentId = content.id,
                                    seasonNumber = currentSeason.seasonNumber,
                                    episode = episode,
                                    isWatched = isWatched,
                                    isSeasonAccessible = seasonAccessible,
                                    hasSeasonPackLinks = hasSeasonPackLinks,
                                    extractingLinkId = extractingLinkId,
                                    isMultiColumnEpisodeGrid = episodeColumns > 1,
                                    isLandscape = isLandscape,
                                    availableWidthDp = availableWidthDp,
                                    onToggleWatched = { onToggleEpisodeWatched(epKey) },
                                    onPlay = { link -> onPlayEpisode(currentSeason.seasonNumber, episode, link) },
                                    onDownload = { link -> onDownloadEpisode(currentSeason.seasonNumber, episode, link) },
                                    onTelegram = { link -> onTelegramEpisode(currentSeason.seasonNumber, episode, link) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (episodeColumns > 1 && rowEpisodes.size < episodeColumns) {
                                repeat(episodeColumns - rowEpisodes.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonHeaderAndSummaryCard(
    content: ContentItem,
    sortedSeasons: List<SeasonItem>,
    currentSeason: SeasonItem,
    selectedSeasonNumber: Int,
    onSelectSeason: (Int) -> Unit,
    seasonTabsListState: LazyListState,
    watchedEpisodeIds: Set<String>,
    extractingLinkId: String? = null,
    isLandscape: Boolean,
    availableWidthDp: Int,
    onToggleEpisodeWatched: (String) -> Unit,
    onToggleSeasonWatched: ((List<String>, Boolean) -> Unit)? = null,
    onDownloadSeasonZip: ((SeasonItem, StreamLink) -> Unit)? = null,
    onPlaySeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = null,
    onDownloadSeasonMkv: ((SeasonItem, StreamLink) -> Unit)? = null,
    onTelegramSeasonPack: ((SeasonItem, StreamLink) -> Unit)? = null,
    isSeasonAccessible: (SeasonItem) -> Boolean = { true },
    cartItems: List<com.moviznow.app.data.model.OrderItemRecord> = emptyList(),
    seasonFee: Int = 100,
    onAddToCart: ((com.moviznow.app.data.model.OrderItemRecord) -> Unit)? = null,
    onNavigateToCart: (() -> Unit)? = null,
    onNavigateToMembership: (() -> Unit)? = null,
    cardChrome: SeasonCardChrome = SeasonCardChrome.FULL,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val seasonAccessible = isSeasonAccessible(currentSeason)

    // Calculate watched percentage for current season
    val totalEpisodes = currentSeason.episodes.size
    val seasonEpisodeKeys = remember(content.id, currentSeason.seasonNumber, currentSeason.episodes) {
        currentSeason.episodes.map { ep ->
            "${content.id}_s${currentSeason.seasonNumber}_e${ep.episodeNumber}"
        }
    }
    val watchedCount = remember(seasonEpisodeKeys, watchedEpisodeIds) {
        seasonEpisodeKeys.count { watchedEpisodeIds.contains(it) }
    }
    val isAllSeasonWatched = totalEpisodes > 0 && watchedCount == totalEpisodes
    val progressFraction = if (totalEpisodes > 0) watchedCount.toFloat() / totalEpisodes.toFloat() else 0f
    val percentageInt = (progressFraction * 100).toInt()

    val hasSeasonPackLinks = remember(currentSeason.seasonZipLinks, currentSeason.seasonMkvLinks) {
        currentSeason.seasonZipLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) } ||
            currentSeason.seasonMkvLinks.any { CatalogLinkSanitizer.hasPlayableLink(it) }
    }
    val isSeasonUpcoming = remember(currentSeason, hasSeasonPackLinks) {
        val hasSeasonLinks = hasSeasonPackLinks ||
            currentSeason.episodes.any { ep -> ep.links.any { CatalogLinkSanitizer.hasPlayableLink(it) } }
        if (hasSeasonLinks) {
            false
        } else {
            currentSeason.isUpcoming || currentSeason.episodes.isEmpty() || currentSeason.episodes.all { ep -> ContentFormatters.isFutureAirDate(ep.airDate) }
        }
    }

    var isSeasonSubscribed by remember(content.id, currentSeason.seasonNumber) {
        mutableStateOf(
            UpcomingSubscriptionManager.isSubscribed(
                context,
                content.id,
                currentSeason.seasonNumber,
                null
            )
        )
    }

    val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline
    val isDark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val emeraldSolidBg = if (isDark) Color(0xFF10B981) else Color(0xFF059669)
    val emeraldOnSolid = if (isDark) Color.Black else Color.White
    val amberAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val redAccent = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val whatsappAccent = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)

    val boxChromeModifier = when (cardChrome) {
        SeasonCardChrome.FULL -> Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .border(1.dp, SeasonCardBorderBrush, RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 16.dp)
        SeasonCardChrome.TOP_CAP -> Modifier
            .clip(
                RoundedCornerShape(
                    topStart = 22.dp,
                    topEnd = 22.dp,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp
                )
            )
            .background(surfaceColor)
            .seasonCardSegmentBorder(isTop = true, isBottom = false)
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 10.dp)
        SeasonCardChrome.NONE -> Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(boxChromeModifier)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Section Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = null,
                        tint = emeraldAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Seasons & Episodes",
                        color = onSurfaceColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                }

                if (isSeasonUpcoming) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF59E0B).copy(alpha = 0.15f))
                            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "✨ Coming Soon",
                            color = amberAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else if (!seasonAccessible) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFEF4444).copy(alpha = 0.15f))
                            .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = redAccent,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Restricted",
                                color = redAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. Season Tabs Horizontal Row
            LazyRow(
                state = seasonTabsListState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(
                    items = sortedSeasons,
                    key = { "season_tab_${it.seasonNumber}" }
                ) { season ->
                    val isSelected = season.seasonNumber == selectedSeasonNumber
                    val accessible = isSeasonAccessible(season)
                    Box(
                        modifier = Modifier
                            .tvFocusTarget(label = "Season ${season.seasonNumber}", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) emeraldSolidBg
                                else surfaceVariantColor
                            )
                            .border(
                                1.dp,
                                if (isSelected) emeraldSolidBg
                                else if (!accessible) Color(0xFFEF4444).copy(alpha = 0.35f)
                                else outlineColor.copy(alpha = 0.3f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectSeason(season.seasonNumber) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!accessible) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Locked",
                                    tint = if (isSelected) emeraldOnSolid else redAccent,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = buildString {
                                    append("Season ${season.seasonNumber}")
                                    if (!season.title.equals("Season ${season.seasonNumber}", true) && season.title.isNotBlank()) {
                                        append(" - ${season.title}")
                                    }
                                    if (season.year != null && season.year > 0) {
                                        append(" (${season.year})")
                                    }
                                },
                                color = if (isSelected) emeraldOnSolid else onSurfaceColor,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 3. Restricted Season Actions Banner (Always show Add to Cart for restricted individual seasons regardless of role or status)
            if (!seasonAccessible) {
                val finalSeasonPrice = if (content.status.equals("selected_content", ignoreCase = true)) seasonFee * 2 else seasonFee
                val resolvedSeasonId = currentSeason.id.ifBlank { "s${currentSeason.seasonNumber}" }
                val isSeasonInCart = cartItems.any { item ->
                    item.contentId == content.id &&
                        item.type == "season" &&
                        (item.seasonNumber == currentSeason.seasonNumber || (!item.seasonId.isNullOrBlank() && item.seasonId == resolvedSeasonId))
                }
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.08f))
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!BuildConfig.IS_PLAY_BUILD && (onAddToCart != null || onNavigateToCart != null)) {
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(
                                        label = if (isSeasonInCart) "View Cart" else "Add to Cart (Rs $finalSeasonPrice)",
                                        category = "BUTTON",
                                        actionHint = "OK • Cart",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSeasonInCart) emeraldSolidBg else emeraldSolidBg.copy(alpha = 0.16f))
                                    .border(1.dp, if (isSeasonInCart) emeraldSolidBg else emeraldSolidBg.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (isSeasonInCart) {
                                            onNavigateToCart?.invoke()
                                        } else if (onAddToCart != null) {
                                            val seasonTitle = buildString {
                                                append("${content.title} - Season ${currentSeason.seasonNumber}")
                                                if (currentSeason.title.isNotBlank() && !currentSeason.title.equals("Season ${currentSeason.seasonNumber}", true)) {
                                                    append(" (${currentSeason.title})")
                                                }
                                            }
                                            onAddToCart(
                                                com.moviznow.app.data.model.OrderItemRecord(
                                                    contentId = content.id,
                                                    title = seasonTitle,
                                                    type = "season",
                                                    seasonNumber = currentSeason.seasonNumber,
                                                    seasonId = resolvedSeasonId,
                                                    price = finalSeasonPrice
                                                )
                                            )
                                        } else {
                                            onNavigateToCart?.invoke()
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.ShoppingCart,
                                        contentDescription = null,
                                        tint = if (isSeasonInCart) emeraldOnSolid else emeraldAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isSeasonInCart) "View Cart" else "Add to Cart (Rs $finalSeasonPrice)",
                                        color = if (isSeasonInCart) emeraldOnSolid else emeraldAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (onNavigateToMembership != null) {
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(
                                        label = "Get Membership",
                                        category = "BUTTON",
                                        actionHint = "OK • Membership",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .clickable { onNavigateToMembership() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = null,
                                        tint = amberAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Get Membership",
                                        color = amberAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // WhatsApp Admin button
                        Box(
                            modifier = Modifier
                                .tvFocusTarget(
                                    label = "Contact Admin",
                                    category = "BUTTON",
                                    actionHint = "OK • WhatsApp",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.05f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF25D366).copy(alpha = 0.16f))
                                .border(1.dp, Color(0xFF25D366).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .clickable {
                                    val msg = "Hello Admin, I want to access ${content.title} - Season ${currentSeason.seasonNumber}"
                                    com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, "923416286423", msg)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Contact Admin",
                                color = whatsappAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 4. Full Season Zip & Full Season MKV Links (Matching web MovieDetails.tsx lines 4369-4572)
            val seasonZipLinks = remember(currentSeason.seasonZipLinks) {
                sortStreamLinksBySize(currentSeason.seasonZipLinks.filter { CatalogLinkSanitizer.hasPlayableLink(it) }).map {
                    if (it.name.isBlank() || it.name == "Standard") it.copy(name = "Full Season Zip") else it
                }
            }
            val seasonMkvLinks = remember(currentSeason.seasonMkvLinks) {
                sortStreamLinksBySize(currentSeason.seasonMkvLinks.filter { CatalogLinkSanitizer.hasPlayableLink(it) }).map {
                    if (it.name.isBlank() || it.name == "Standard") it.copy(name = "Full Season MKV") else it
                }
            }

            val packColumns = if (!isLandscape) 1 else when {
                availableWidthDp >= 1020 -> 3
                availableWidthDp >= 660 -> 2
                else -> 1
            }

            if (isLandscape && availableWidthDp >= 660 && seasonZipLinks.isNotEmpty() && seasonMkvLinks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "FULL SEASON ZIP",
                            color = onSurfaceVariantColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        )
                        seasonZipLinks.forEach { packLink ->
                            val linkKey = "season_zip_${currentSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}"
                            StreamLinkActionCard(
                                link = packLink,
                                isLocked = !seasonAccessible,
                                isExtracting = extractingLinkId == linkKey,
                                showPlayButton = false,
                                onPlay = { onDownloadSeasonZip?.invoke(currentSeason, packLink) },
                                onDownload = { onDownloadSeasonZip?.invoke(currentSeason, packLink) },
                                onTelegram = { onTelegramSeasonPack?.invoke(currentSeason, packLink) }
                            )
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "FULL SEASON MKV",
                            color = emeraldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        )
                        seasonMkvLinks.forEach { packLink ->
                            val linkKey = "season_mkv_${currentSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}"
                            StreamLinkActionCard(
                                link = packLink,
                                isLocked = !seasonAccessible,
                                isExtracting = extractingLinkId == linkKey,
                                showPlayButton = true,
                                onPlay = { onPlaySeasonMkv?.invoke(currentSeason, packLink) },
                                onDownload = { onDownloadSeasonMkv?.invoke(currentSeason, packLink) },
                                onTelegram = { onTelegramSeasonPack?.invoke(currentSeason, packLink) }
                            )
                        }
                    }
                }
            } else {
                if (seasonZipLinks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "FULL SEASON ZIP",
                            color = onSurfaceVariantColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        )
                        val cols = packColumns.coerceAtMost(seasonZipLinks.size.coerceAtLeast(1))
                        seasonZipLinks.chunked(cols).forEach { rowLinks ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowLinks.forEach { packLink ->
                                    val linkKey = "season_zip_${currentSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}"
                                    StreamLinkActionCard(
                                        link = packLink,
                                        isLocked = !seasonAccessible,
                                        isExtracting = extractingLinkId == linkKey,
                                        showPlayButton = false,
                                        onPlay = { onDownloadSeasonZip?.invoke(currentSeason, packLink) },
                                        onDownload = { onDownloadSeasonZip?.invoke(currentSeason, packLink) },
                                        onTelegram = { onTelegramSeasonPack?.invoke(currentSeason, packLink) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                if (seasonMkvLinks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "FULL SEASON MKV",
                            color = emeraldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        )
                        val cols = packColumns.coerceAtMost(seasonMkvLinks.size.coerceAtLeast(1))
                        seasonMkvLinks.chunked(cols).forEach { rowLinks ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowLinks.forEach { packLink ->
                                    val linkKey = "season_mkv_${currentSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}"
                                    StreamLinkActionCard(
                                        link = packLink,
                                        isLocked = !seasonAccessible,
                                        isExtracting = extractingLinkId == linkKey,
                                        showPlayButton = true,
                                        onPlay = { onPlaySeasonMkv?.invoke(currentSeason, packLink) },
                                        onDownload = { onDownloadSeasonMkv?.invoke(currentSeason, packLink) },
                                        onTelegram = { onTelegramSeasonPack?.invoke(currentSeason, packLink) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Season Progress Bar & "Mark All Season as Watched" Button (Matching web MovieDetails.tsx lines 4588-4643)
            if (totalEpisodes > 0) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(surfaceVariantColor.copy(alpha = 0.65f))
                        .border(1.dp, outlineColor.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "SEASON ${currentSeason.seasonNumber} PROGRESS",
                                        color = emeraldAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp
                                    )
                                    if (percentageInt == 100) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(emeraldSolidBg.copy(alpha = 0.15f))
                                                .border(1.dp, emeraldSolidBg.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "✨ Completed",
                                                color = emeraldAccent,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "$watchedCount / $totalEpisodes Episodes Watched",
                                    color = onSurfaceColor,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(surfaceColor)
                                        .border(1.dp, outlineColor.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "$percentageInt%",
                                        color = emeraldAccent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .tvFocusTarget(label = "Mark Season Watched", shape = RoundedCornerShape(10.dp))
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isAllSeasonWatched) emeraldSolidBg
                                            else surfaceColor
                                        )
                                        .border(
                                            1.dp,
                                            if (isAllSeasonWatched) emeraldSolidBg
                                            else outlineColor.copy(alpha = 0.3f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            if (onToggleSeasonWatched != null) {
                                                onToggleSeasonWatched(seasonEpisodeKeys, isAllSeasonWatched)
                                            } else {
                                                seasonEpisodeKeys.forEach { key ->
                                                    val currentlyWatched = watchedEpisodeIds.contains(key)
                                                    if (isAllSeasonWatched && currentlyWatched) {
                                                        onToggleEpisodeWatched(key)
                                                    } else if (!isAllSeasonWatched && !currentlyWatched) {
                                                        onToggleEpisodeWatched(key)
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isAllSeasonWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                                            contentDescription = "Mark Season Watched",
                                            tint = if (isAllSeasonWatched) emeraldOnSolid else onSurfaceColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isAllSeasonWatched) "Unwatch All" else "Mark All",
                                            color = if (isAllSeasonWatched) emeraldOnSolid else onSurfaceColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        LinearProgressIndicator(
                            progress = { progressFraction },
                            color = emeraldSolidBg,
                            trackColor = outlineColor.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }

            // 6. Episodes List or Upcoming Season Card
            if (currentSeason.episodes.isEmpty() && !hasSeasonPackLinks) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ComingSoonBannerBrush)
                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "✨ Season ${currentSeason.seasonNumber} Coming Soon",
                                color = amberAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Get notified as soon as episodes are added.",
                                color = onSurfaceVariantColor,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .tvFocusTarget(
                                    label = if (isSeasonSubscribed) "Subscribed" else "Notify Me",
                                    category = "BUTTON",
                                    actionHint = "OK • Toggle",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.05f
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSeasonSubscribed) emeraldSolidBg.copy(alpha = 0.2f)
                                    else Color(0xFFF59E0B)
                                )
                                .clickable {
                                    isSeasonSubscribed = UpcomingSubscriptionManager.toggleSubscription(
                                        context,
                                        content.id,
                                        currentSeason.seasonNumber,
                                        null
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isSeasonSubscribed) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                    contentDescription = "Notify",
                                    tint = if (isSeasonSubscribed) emeraldAccent else Color.Black,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isSeasonSubscribed) "Subscribed" else "Notify Me",
                                    color = if (isSeasonSubscribed) emeraldAccent else Color.Black,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (currentSeason.episodes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "EPISODES",
                    color = onSurfaceVariantColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpisodeItemRow(
    contentId: String,
    seasonNumber: Int,
    episode: EpisodeItem,
    isWatched: Boolean,
    isSeasonAccessible: Boolean = true,
    hasSeasonPackLinks: Boolean = false,
    extractingLinkId: String? = null,
    isMultiColumnEpisodeGrid: Boolean = false,
    isLandscape: Boolean? = null,
    availableWidthDp: Int? = null,
    isDescriptionExpanded: Boolean? = null,
    onToggleDescription: (() -> Unit)? = null,
    onToggleWatched: () -> Unit,
    onPlay: (StreamLink) -> Unit,
    onDownload: (StreamLink) -> Unit = onPlay,
    onTelegram: (StreamLink) -> Unit = onPlay,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline
    val isDark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val emeraldSolidBg = if (isDark) Color(0xFF10B981) else Color(0xFF059669)
    val emeraldOnSolid = if (isDark) Color.Black else Color.White
    val amberAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)

    var localDescriptionExpanded by rememberSaveable(contentId, seasonNumber, episode.episodeNumber) {
        mutableStateOf(false)
    }
    val resolvedDescriptionExpanded = isDescriptionExpanded ?: localDescriptionExpanded
    val toggleDescription: () -> Unit = {
        if (onToggleDescription != null) {
            onToggleDescription()
        } else {
            localDescriptionExpanded = !localDescriptionExpanded
        }
    }

    var isSubscribed by remember(contentId, seasonNumber, episode.episodeNumber) {
        mutableStateOf(
            UpcomingSubscriptionManager.isSubscribed(
                context,
                contentId,
                seasonNumber,
                episode.episodeNumber
            )
        )
    }

    val validSortedLinks = remember(episode.links) {
        sortStreamLinksBySize(episode.links.filter { CatalogLinkSanitizer.hasPlayableLink(it) })
    }

    val isEpisodeFuture = remember(episode.airDate) { ContentFormatters.isFutureAirDate(episode.airDate) }
    val isUpcomingEpisode = validSortedLinks.isEmpty() && (isEpisodeFuture || (!hasSeasonPackLinks && episode.isUpcoming && episode.airDate.isBlank()))
    val formattedDuration = remember(episode.duration) {
        ContentFormatters.formatRuntime(episode.duration)
    }
    val formattedAirDate = remember(episode.airDate) {
        ContentFormatters.formatReleaseDate(episode.airDate)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(surfaceVariantColor.copy(alpha = 0.55f))
            .border(
                1.dp,
                if (isWatched) Color(0xFF10B981).copy(alpha = 0.45f)
                else outlineColor.copy(alpha = 0.25f),
                RoundedCornerShape(16.dp)
            )
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Row: E{num} + Title + Chevron on Left, AirDate/Duration/Watched on Right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // E{num} Badge matching web MovieDetails.tsx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(emeraldSolidBg.copy(alpha = 0.14f))
                            .border(1.dp, emeraldSolidBg.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "E${episode.episodeNumber}",
                            color = emeraldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = episode.title.ifBlank { "Episode ${episode.episodeNumber}" },
                                color = if (isWatched) onSurfaceVariantColor else onSurfaceColor,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (episode.description.isNotBlank()) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (resolvedDescriptionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle description",
                                    tint = onSurfaceVariantColor,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .tvFocusTarget(
                                            label = "Episode ${episode.episodeNumber} Description",
                                            category = "BUTTON",
                                            actionHint = "OK • Expand",
                                            shape = RoundedCornerShape(6.dp),
                                            scaleOnFocus = 1.1f
                                        )
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { toggleDescription() }
                                )
                            }
                        }

                        // Metadata badges under episode title: Air Date, Duration, Coming Soon
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            if (isUpcomingEpisode) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFFF59E0B).copy(alpha = 0.15f))
                                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "✨ Coming Soon",
                                        color = amberAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (formattedAirDate.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        tint = if (isUpcomingEpisode) amberAccent else onSurfaceVariantColor,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (isUpcomingEpisode) "Expected: $formattedAirDate" else formattedAirDate,
                                        color = if (isUpcomingEpisode) amberAccent else onSurfaceVariantColor,
                                        fontSize = 11.sp,
                                        fontWeight = if (isUpcomingEpisode) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }

                            if (formattedDuration.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = onSurfaceVariantColor,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = formattedDuration,
                                        color = onSurfaceVariantColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Watched Toggle Button on Top-Right
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .tvFocusTarget(
                            label = if (isWatched) "Mark Episode ${episode.episodeNumber} Unwatched" else "Mark Episode ${episode.episodeNumber} Watched",
                            category = "BUTTON",
                            actionHint = "OK • Toggle",
                            shape = RoundedCornerShape(10.dp),
                            scaleOnFocus = 1.08f
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isWatched) emeraldSolidBg
                            else surfaceColor
                        )
                        .border(
                            1.dp,
                            if (isWatched) emeraldSolidBg
                            else outlineColor.copy(alpha = 0.3f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onToggleWatched() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                        contentDescription = if (isWatched) "Watched" else "Mark as Watched",
                        tint = if (isWatched) emeraldOnSolid else onSurfaceVariantColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Expandable Episode Description (no AnimatedVisibility inside LazyColumn item to prevent scroll-recycle height flicker)
            if (resolvedDescriptionExpanded && episode.description.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(surfaceColor.copy(alpha = 0.85f))
                        .border(1.dp, outlineColor.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = episode.description,
                        color = onSurfaceVariantColor,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            // Episode Links or Coming Soon Notify Row (Always visible, matching web MovieDetails.tsx lines 4739-4887)
            if (validSortedLinks.isNotEmpty()) {
                val resolvedIsLandscape: Boolean
                val resolvedAvailableWidthDp: Int
                if (isLandscape != null && availableWidthDp != null) {
                    resolvedIsLandscape = isLandscape
                    resolvedAvailableWidthDp = availableWidthDp
                } else {
                    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                    resolvedIsLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                        configuration.screenWidthDp > configuration.screenHeightDp
                    resolvedAvailableWidthDp = if (resolvedIsLandscape) (configuration.screenWidthDp - 58).coerceAtLeast(320) else configuration.screenWidthDp
                }
                val linkColumns = if (!resolvedIsLandscape || isMultiColumnEpisodeGrid) {
                    1
                } else {
                    when {
                        resolvedAvailableWidthDp >= 1020 -> 3
                        resolvedAvailableWidthDp >= 660 -> 2
                        else -> 1
                    }.coerceAtMost(validSortedLinks.size.coerceAtLeast(1))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    validSortedLinks.chunked(linkColumns).forEach { rowLinks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowLinks.forEach { link ->
                                val linkKey = "ep_${seasonNumber}_${episode.episodeNumber}_${link.id}"
                                StreamLinkActionCard(
                                    link = link,
                                    isLocked = !isSeasonAccessible,
                                    isExtracting = extractingLinkId == linkKey,
                                    onPlay = { onPlay(link) },
                                    onDownload = { onDownload(link) },
                                    onTelegram = { onTelegram(link) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else if (!hasSeasonPackLinks || isEpisodeFuture) {
                Spacer(modifier = Modifier.height(10.dp))
                // Coming Soon Episode Card with Notify Me button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ComingSoonBannerBrush)
                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "✨ Coming Soon",
                                color = amberAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (formattedAirDate.isNotBlank()) "Expected Air Date: $formattedAirDate" else "Air Date TBA",
                                color = onSurfaceVariantColor,
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .tvFocusTarget(
                                    label = if (isSubscribed) "Subscribed" else "Notify Me",
                                    category = "BUTTON",
                                    actionHint = "OK • Toggle",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.05f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSubscribed) emeraldSolidBg.copy(alpha = 0.2f)
                                    else Color(0xFFF59E0B)
                                )
                                .clickable {
                                    isSubscribed = UpcomingSubscriptionManager.toggleSubscription(
                                        context,
                                        contentId,
                                        seasonNumber,
                                        episode.episodeNumber
                                    )
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isSubscribed) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                    contentDescription = "Notify",
                                    tint = if (isSubscribed) emeraldAccent else Color.Black,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isSubscribed) "Subscribed" else "Notify Me",
                                    color = if (isSubscribed) emeraldAccent else Color.Black,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StreamLinkActionCard(
    link: StreamLink,
    isLocked: Boolean,
    isExtracting: Boolean = false,
    showPlayButton: Boolean = true,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onTelegram: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val isDark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val redAccent = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val amberAccent = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)

    val isHubcloud = remember(link.url, link.hasTelegram) {
        CatalogLinkSanitizer.hasTelegramLinkOption(link) ||
            link.url.lowercase().let {
                it.contains("pixeldrain") || it.contains("tg://") || it.contains("t.me")
            }
    }

    val cardBrush = remember(isDark) {
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFF18181B),
                    Color(0xFF18181B),
                    Color(0xFF064E3B).copy(alpha = 0.22f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White,
                    Color(0xFFFAFAFA),
                    Color(0xFF10B981).copy(alpha = 0.06f)
                )
            )
        }
    }
    val cardBorderColor = if (isDark) Color(0xFF27272A) else Color(0xFFE4E4E7)
    val titleBadgeBg = if (isDark) Color(0xFF27272A).copy(alpha = 0.92f) else Color(0xFFE4E4E7).copy(alpha = 0.85f)
    val titleBadgeBorder = if (isDark) Color(0xFF3F3F46).copy(alpha = 0.65f) else Color(0xFFD4D4D8).copy(alpha = 0.7f)
    val titleBadgeTextColor = if (isDark) Color(0xFFF4F4F5) else Color(0xFF18181B)

    val actionBrush = remember(isLocked, showPlayButton, surfaceVariantColor) {
        when {
            isLocked -> Brush.horizontalGradient(listOf(surfaceVariantColor, surfaceVariantColor))
            showPlayButton -> PlayActiveBrush
            else -> DownloadActiveBrush
        }
    }
    val actionBorderColor = when {
        isLocked -> Color(0xFFEF4444).copy(alpha = 0.35f)
        showPlayButton -> Color(0xFF34D399).copy(alpha = 0.35f)
        else -> Color(0xFF22D3EE).copy(alpha = 0.35f)
    }

    val primaryActionLabel = when {
        isLocked -> "Locked"
        showPlayButton -> "Play & Download"
        else -> "Download"
    }

    val triggerPrimaryAction = {
        if (showPlayButton) onPlay() else onDownload()
    }

    val linkDisplayTitle = link.name.ifBlank { "1080p" }
    val sizeDisplay = if (link.size.isNotBlank()) "${link.size} ${link.unit}".trim() else ""

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isPortraitScreen = configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenWidthDp <= configuration.screenHeightDp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isLocked) Modifier.alpha(0.82f) else Modifier)
            .tvFocusTarget(
                label = linkDisplayTitle,
                category = "BUTTON",
                actionHint = if (isLocked) "OK • Unlock" else "OK • $primaryActionLabel",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(12.dp))
            .background(cardBrush)
            .border(1.dp, cardBorderColor, RoundedCornerShape(12.dp))
            .clickable(enabled = !isExtracting) { triggerPrimaryAction() }
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        val showActionButton = maxWidth >= 360.dp && (!isPortraitScreen || configuration.screenWidthDp >= 600)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Left: Title Pill (uses remaining space cleanly without cutting off right-side badges)
            Box(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(titleBadgeBg)
                        .border(1.dp, titleBadgeBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = linkDisplayTitle,
                        color = titleBadgeTextColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = if (showActionButton) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Play & Download (or Download) Pill / Loading Spinner / Lock on the left side of Size
            if (showActionButton) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(actionBrush)
                        .border(1.dp, actionBorderColor, RoundedCornerShape(8.dp))
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isExtracting) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Icon(
                                imageVector = when {
                                    isLocked -> Icons.Default.Lock
                                    showPlayButton -> Icons.Default.PlayArrow
                                    else -> Icons.Default.Download
                                },
                                contentDescription = primaryActionLabel,
                                tint = if (isLocked) redAccent else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = primaryActionLabel,
                            color = if (isLocked) redAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else if (isExtracting) {
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = emeraldAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(17.dp)
                    )
                }
            } else if (isLocked && !isHubcloud) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(surfaceVariantColor)
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Locked",
                        tint = redAccent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (sizeDisplay.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF10B981).copy(alpha = if (isDark) 0.14f else 0.11f))
                        .border(1.dp, emeraldAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = sizeDisplay,
                        color = emeraldAccent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (isHubcloud) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .tvFocusTarget(label = "Telegram", shape = RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isLocked) surfaceVariantColor
                            else Color(0xFF24A1DE).copy(alpha = if (isDark) 0.14f else 0.10f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isLocked) amberAccent.copy(alpha = 0.38f) else Color(0xFF24A1DE).copy(alpha = 0.35f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onTelegram() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.Send,
                        contentDescription = "Telegram",
                        tint = if (isLocked) amberAccent else Color(0xFF24A1DE),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
