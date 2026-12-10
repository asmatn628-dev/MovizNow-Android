package com.moviznow.app.ui.components.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.ResponsiveCardLayout
import com.moviznow.app.ui.components.rememberResponsiveCardLayout
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500

@Composable
fun RecentlyViewedSection(
    recentlyViewed: List<ContentItem>,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit,
    onContentClick: (String) -> Unit,
    favorites: Set<String>,
    watchLater: Set<String>,
    watched: List<String>,
    onToggleFavorite: (String) -> Unit,
    onToggleWatchLater: (String) -> Unit,
    modifier: Modifier = Modifier,
    limit: Int = 12,
    userProfile: UserProfile? = null,
    listState: LazyListState = rememberLazyListState(),
    watchedSet: Set<String> = emptySet(),
    lastOpenedContentId: String? = null,
    responsiveLayout: ResponsiveCardLayout = rememberResponsiveCardLayout()
) {
    if (recentlyViewed.isEmpty()) return

    val context = LocalContext.current
    val progressRev by PlaybackProgressStore.progressRevision.collectAsState()
    val episodeRev by PlaybackProgressStore.seriesEpisodeRevision.collectAsState()

    val displayedItems = remember(recentlyViewed, limit) {
        recentlyViewed.distinctBy { it.id }.take(limit)
    }

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        // Section Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Emerald500.copy(alpha = 0.15f))
                        .border(0.6.dp, Emerald500.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Column {
                    Text(
                        text = "Continue Watching",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Pick up right where you left off",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier
                    .size(32.dp)
                    .tvFocusTarget(
                        label = if (isVisible) "Collapse Continue Watching" else "Expand Continue Watching",
                        category = "ACTION",
                        actionHint = if (isVisible) "OK • Hide" else "OK • Show",
                        shape = androidx.compose.foundation.shape.CircleShape,
                        scaleOnFocus = 1.14f
                    )
            ) {
                Icon(
                    imageVector = if (isVisible) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isVisible) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Lazy Content Row
        if (isVisible) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                items(
                    items = displayedItems,
                    key = { it.id },
                    contentType = { "small_content_card" }
                ) { item ->
                    val (progressFraction, resumeLabel) = remember(item.id, item.type, progressRev, episodeRev) {
                        if (item.type.equals("series", ignoreCase = true)) {
                            val lastEp = PlaybackProgressStore.getLastSeriesEpisode(context, item.id)
                            if (lastEp != null) {
                                val epProgress = PlaybackProgressStore.getProgress(
                                    context,
                                    PlaybackProgressStore.episodeKey(item.id, lastEp.seasonNumber, lastEp.episodeNumber)
                                )
                                val frac = if (epProgress != null && epProgress.durationMs > 0L) {
                                    (epProgress.positionMs.toFloat() / epProgress.durationMs.toFloat()).coerceIn(0.05f, 0.98f)
                                } else null
                                frac to "S${lastEp.seasonNumber} E${lastEp.episodeNumber}"
                            } else null to null
                        } else {
                            val movieProgress = PlaybackProgressStore.getProgress(
                                context,
                                PlaybackProgressStore.movieKey(item.id)
                            )
                            if (movieProgress != null && movieProgress.durationMs > 0L) {
                                val frac = (movieProgress.positionMs.toFloat() / movieProgress.durationMs.toFloat()).coerceIn(0.05f, 0.98f)
                                val remainingMin = ((movieProgress.durationMs - movieProgress.positionMs) / 60_000L).coerceAtLeast(1L)
                                frac to "${remainingMin}m left"
                            } else null to null
                        }
                    }

                    val onItemClick = remember(item.id, onContentClick) { { onContentClick(item.id) } }
                    val onItemFav = remember(item.id, onToggleFavorite) { { onToggleFavorite(item.id) } }
                    val onItemWatchLater = remember(item.id, onToggleWatchLater) { { onToggleWatchLater(item.id) } }
                    ContentCard(
                        content = item,
                        onClick = onItemClick,
                        userProfile = userProfile,
                        isSmall = true,
                        isFavorite = favorites.contains(item.id),
                        isWatchLater = watchLater.contains(item.id),
                        isWatched = if (watchedSet.isNotEmpty()) watchedSet.contains(item.id) else watched.contains(item.id),
                        isRecentlyOpened = lastOpenedContentId == item.id,
                        onToggleFavorite = onItemFav,
                        onToggleWatchLater = onItemWatchLater,
                        playbackProgressFraction = progressFraction,
                        resumeLabel = resumeLabel,
                        responsiveLayout = responsiveLayout
                    )
                }
            }
        }
    }
}
