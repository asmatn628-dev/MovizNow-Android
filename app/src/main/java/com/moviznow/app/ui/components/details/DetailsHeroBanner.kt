package com.moviznow.app.ui.components.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.CrispNumericTextStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsHeroBanner(
    content: ContentItem,
    imdbRating: String,
    isFavorite: Boolean,
    isWatchLater: Boolean,
    isWatched: Boolean,
    isUpcomingContent: Boolean = false,
    isSubscribedUpcoming: Boolean = false,
    hasTrailer: Boolean = content.trailerUrl.isNotBlank() || content.trailers.isNotEmpty(),
    isYouTubeTrailer: Boolean = content.trailerUrl.contains("youtube.com", true) || content.trailerUrl.contains("youtu.be", true),
    hasPlayableMovieLink: Boolean = true,
    isDirectPlaying: Boolean = false,
    playButtonLabel: String? = null,
    hasPlay4uLink: Boolean = false,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onPlayClick: () -> Unit,
    onPlay4uClick: (() -> Unit)? = null,
    onTrailerClick: () -> Unit,
    onPosterClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onToggleWatched: () -> Unit,
    onShareClick: () -> Unit,
    canConShare: Boolean = false,
    isConSharing: Boolean = false,
    onConShareClick: (() -> Unit)? = null,
    onToggleUpcomingSubscribe: (() -> Unit)? = null,
    onSampleClick: (() -> Unit)? = null,
    onImdbClick: (() -> Unit)? = null,
    onReviewsClick: (() -> Unit)? = null,
    onNavigateToFavorites: (() -> Unit)? = null,
    onNavigateToWatchLater: (() -> Unit)? = null,
    initialFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp
    val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
    val screenWidthDp = configuration.screenWidthDp.coerceAtLeast(480)

    val posterWidth = if (isLandscape) {
        (screenHeightDp * 0.29f).coerceIn(94f, 154f).dp
    } else {
        124.dp
    }
    val backdropHeight = if (isLandscape) {
        (screenHeightDp * 0.86f).coerceIn(250f, 410f).dp
    } else {
        460.dp
    }
    val primaryBtnHeight = if (isLandscape) {
        (screenHeightDp * 0.112f).coerceIn(38f, 46f).dp
    } else {
        48.dp
    }
    val secondaryBtnHeight = if (isLandscape) {
        (screenHeightDp * 0.095f).coerceIn(32f, 38f).dp
    } else {
        38.dp
    }
    val actionPillHeight = if (isLandscape) {
        (screenHeightDp * 0.10f).coerceIn(34f, 40f).dp
    } else {
        40.dp
    }
    val titleFontSize = if (isLandscape) {
        (screenHeightDp * 0.052f).coerceIn(17f, 22f).sp
    } else {
        20.sp
    }
    val titleLineHeight = if (isLandscape) {
        (screenHeightDp * 0.064f).coerceIn(21f, 27f).sp
    } else {
        25.sp
    }

    val displayTitle = remember(content.id, content.title, content.secondTitle, content.seasons.size) {
        ContentFormatters.formatContentTitle(content)
    }
    val backdrop = remember(content.backdropUrl, content.posterUrl) {
        content.backdropUrl.ifBlank { content.posterUrl }
    }

    val backdropRequest = remember(backdrop) {
        val cleanBackdrop = optimizeImageUrlForHd(backdrop.trim(), 1280)
        val cacheKey = "${cleanBackdrop}_1280x720"
        ImageRequest.Builder(context.applicationContext)
            .data(cleanBackdrop)
            .size(1280, 720)
            .scale(Scale.FILL)
            .precision(Precision.AUTOMATIC)
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(cacheKey)
            .diskCacheKey(cleanBackdrop)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .allowHardware(true)
            .allowRgb565(false)
            .crossfade(false)
            .build()
    }

    val posterRequest = remember(content.posterUrl) {
        // Share ContentCard's exact HD RAM cache key so the poster renders on Frame 0 with zero flash
        buildPosterImageRequest(context, content.posterUrl, isSmall = false)
    }

    val themeBg = androidx.compose.material3.MaterialTheme.colorScheme.background
    val isDark = themeBg.luminance() < 0.5f
    val backdropScrimBrush = remember(themeBg) {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.45f),
                Color(0xFF042F2E).copy(alpha = 0.35f),
                themeBg.copy(alpha = 0.92f),
                themeBg
            )
        )
    }

    val hasSample = onSampleClick != null
    val hasImdb = onImdbClick != null && (content.imdbId.isNotBlank() || content.imdbUrl.isNotBlank())
    val hasReviews = onReviewsClick != null

    @Composable
    fun PrimaryActionsRow() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Upcoming Notify Me button (if content is upcoming)
            if (isUpcomingContent && onToggleUpcomingSubscribe != null) {
                val notifyBrush = if (isSubscribedUpcoming) {
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF10B981).copy(alpha = 0.2f),
                            Color(0xFF059669).copy(alpha = 0.2f)
                        )
                    )
                } else {
                    Brush.horizontalGradient(
                        listOf(Color(0xFFF59E0B), Color(0xFFF97316))
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(primaryBtnHeight)
                        .tvFocusTarget(label = "Notify Me", shape = RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(notifyBrush)
                        .then(
                            if (isSubscribedUpcoming) {
                                Modifier.border(
                                    0.6.dp,
                                    Color(0xFF10B981).copy(alpha = 0.45f),
                                    RoundedCornerShape(12.dp)
                                )
                            } else Modifier
                        )
                        .clickable { onToggleUpcomingSubscribe() },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val subscribedTint = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
                        Icon(
                            imageVector = if (isSubscribedUpcoming) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                            contentDescription = "Notify Me",
                            tint = if (isSubscribedUpcoming) subscribedTint else Color.Black,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isSubscribedUpcoming) "Subscribed" else "Notify Me",
                            color = if (isSubscribedUpcoming) subscribedTint else Color.Black,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2. Play Movie / Play Series button (shown when playable links exist)
            if (hasPlayableMovieLink) {
                val playGradient = remember {
                    Brush.horizontalGradient(
                        colors = listOf(Color(0xFF10B981), Color(0xFF0D9488))
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.05f)
                        .height(primaryBtnHeight)
                        .then(
                            if (initialFocusRequester != null) {
                                Modifier.focusRequester(initialFocusRequester)
                            } else Modifier
                        )
                        .tvFocusTarget(label = "Play", shape = RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(playGradient)
                        .clickable(enabled = !isDirectPlaying) { onPlayClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        if (isDirectPlaying) {
                            androidx.compose.material3.CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Starting…",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = playButtonLabel?.takeIf { it.isNotBlank() }
                                    ?: if (content.type.equals("series", ignoreCase = true)) "Play Series" else "Play Movie",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 2b. Yellow Play button for PlayerFU (when IMDb play4u link is available)
            if (hasPlay4uLink && onPlay4uClick != null) {
                val play4uYellowBrush = remember {
                    Brush.horizontalGradient(
                        colors = listOf(Color(0xFFFACC15), Color(0xFFEAB308))
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(0.75f)
                        .height(primaryBtnHeight)
                        .tvFocusTarget(label = "Play4u", shape = RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(play4uYellowBrush)
                        .clickable { onPlay4uClick() }
                        .testTag("playfu_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play in PlayerFU",
                            tint = Color.Black,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Play",
                            color = Color.Black,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 3. Watch Trailer button (Red gradient for YouTube, Emerald-Teal for direct video)
            if (hasTrailer) {
                val trailerBrush = remember(isYouTubeTrailer) {
                    if (isYouTubeTrailer) {
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFFDC2626), Color(0xFFE11D48))
                        )
                    } else {
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF10B981), Color(0xFF0D9488))
                        )
                    }
                }
                val trailerTextColor = Color.White
                Box(
                    modifier = Modifier
                        .weight(1.05f)
                        .height(primaryBtnHeight)
                        .tvFocusTarget(label = "Watch Trailer", shape = RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(trailerBrush)
                        .clickable { onTrailerClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Watch Trailer",
                            tint = trailerTextColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Watch Trailer",
                            color = trailerTextColor,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun SecondaryAndUtilityActionsSection() {
        if (hasSample || hasImdb || hasReviews) {
            Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasSample && onSampleClick != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(secondaryBtnHeight)
                            .tvFocusTarget(label = "Sample", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
                            .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable { onSampleClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Sample",
                                tint = if (isDark) Color(0xFF10B981) else Color(0xFF059669),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Sample",
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (hasImdb && onImdbClick != null) {
                    val imdbGradient = remember {
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFFFACC15), Color(0xFFF59E0B))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(secondaryBtnHeight)
                            .tvFocusTarget(label = "IMDb", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(imdbGradient)
                            .clickable { onImdbClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "IMDb",
                                color = Color.Black,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open IMDb",
                                tint = Color.Black,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                if (hasReviews && onReviewsClick != null) {
                    Box(
                        modifier = Modifier
                            .weight(1.3f)
                            .height(secondaryBtnHeight)
                            .tvFocusTarget(label = "Reviews", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
                            .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable { onReviewsClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Reviews",
                                tint = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Check Reviews",
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 8.dp))

        // 4 Action Buttons Row: Watched, Watch Later, Favorite, Share
        val activeGreenBg = if (isDark) Color(0xFF10B981) else Color(0xFF059669)
        val activeGreenFg = if (isDark) Color.Black else Color.White
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Mark as Watched
            ActionPill(
                icon = if (isWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                label = if (isWatched) "Watched" else "Mark Watched",
                active = isWatched,
                activeBgColor = activeGreenBg,
                activeContentColor = activeGreenFg,
                pillHeight = actionPillHeight,
                onClick = onToggleWatched,
                modifier = Modifier.weight(1f)
            )

            // 2. Watch Later
            ActionPill(
                icon = Icons.Default.AccessTime,
                label = if (isWatchLater) "Saved" else "Watch Later",
                active = isWatchLater,
                activeBgColor = activeGreenBg,
                activeContentColor = activeGreenFg,
                pillHeight = actionPillHeight,
                onClick = onToggleWatchLater,
                modifier = Modifier.weight(1f)
            )

            // 3. Favorite
            ActionPill(
                icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                label = if (isFavorite) "Favorited" else "Favorite",
                active = isFavorite,
                activeBgColor = Color(0xFFEF4444),
                activeContentColor = Color.White,
                pillHeight = actionPillHeight,
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f)
            )

            // 4. Share
            ActionPill(
                icon = Icons.Default.Share,
                label = "Share",
                active = false,
                activeBgColor = activeGreenBg,
                activeContentColor = activeGreenFg,
                customIconTint = if (isDark) Color(0xFF22D3EE) else Color(0xFF0E7490),
                pillHeight = actionPillHeight,
                onClick = onShareClick,
                modifier = Modifier.weight(0.85f)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(themeBg)
    ) {
        // Backdrop Image at Top
        if (backdrop.isNotBlank()) {
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(backdropHeight)
                    .align(Alignment.TopCenter)
            )
        }

        // Multi-tier gradient overlay scrim matching web MovieDetails.tsx
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(backdropHeight)
                .align(Alignment.TopCenter)
                .background(backdropScrimBrush)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp)
                .padding(
                    top = if (isLandscape) 10.dp else 14.dp,
                    bottom = if (isLandscape) 8.dp else 12.dp
                )
        ) {
            // Top Navigation Bar: Back & Home Pills + Share Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                // Back Pill
                Box(
                    modifier = Modifier
                        .then(
                            if (initialFocusRequester != null && !hasPlayableMovieLink) {
                                Modifier.focusRequester(initialFocusRequester)
                            } else Modifier
                        )
                        .tvFocusTarget(label = "Back", shape = RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable { onBack() }
                        .padding(horizontal = 14.dp, vertical = if (isLandscape) 6.dp else 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Back",
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Right Area: Home Pill + Share button (horizontal in landscape, vertical in portrait)
                if (isLandscape) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (canConShare && onConShareClick != null) {
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(label = "Share", shape = RoundedCornerShape(50))
                                    .clip(RoundedCornerShape(50))
                                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                    .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable(enabled = !isConSharing) { onConShareClick() }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isConSharing) {
                                        androidx.compose.material3.CircularProgressIndicator(
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Sharing...",
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = "Share",
                                            tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Share",
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .tvFocusTarget(label = "Home", shape = RoundedCornerShape(50))
                                .clip(RoundedCornerShape(50))
                                .background(androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .clickable { onHome() }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Home,
                                    contentDescription = "Home",
                                    tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Home",
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Home Pill
                        Box(
                            modifier = Modifier
                                .tvFocusTarget(label = "Home", shape = RoundedCornerShape(50))
                                .clip(RoundedCornerShape(50))
                                .background(androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .clickable { onHome() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Home,
                                    contentDescription = "Home",
                                    tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Home",
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (canConShare && onConShareClick != null) {
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(label = "Share", shape = RoundedCornerShape(50))
                                    .clip(RoundedCornerShape(50))
                                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                    .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable(enabled = !isConSharing) { onConShareClick() }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isConSharing) {
                                        androidx.compose.material3.CircularProgressIndicator(
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Sharing...",
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = "Share",
                                            tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Share",
                                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isLandscape) 10.dp else 18.dp))

            // Main Hero Row: Poster on Left + Metadata, Title (& Action Buttons in Landscape) on Right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = if (isLandscape) Alignment.CenterVertically else Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 16.dp else 14.dp)
            ) {
                // Left Column: Poster + "Click Poster to View More" button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(posterWidth)
                ) {
                    val glowBrush = remember {
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF10B981).copy(alpha = 0.65f),
                                Color(0xFF14B8A6).copy(alpha = 0.55f),
                                Color(0xFF06B6D4).copy(alpha = 0.65f)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .tvFocusTarget(label = "Poster", shape = RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, glowBrush, RoundedCornerShape(16.dp))
                            .clickable { onPosterClick() }
                    ) {
                        AsyncImage(
                            model = posterRequest,
                            contentDescription = content.title,
                            contentScale = ContentScale.Crop,
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isLandscape) 5.dp else 6.dp))

                    // "Poster Gallery" button matching web MovieDetails.tsx
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(label = "Poster Gallery", shape = RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
                            .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable { onPosterClick() }
                            .padding(horizontal = 6.dp, vertical = if (isLandscape) 4.dp else 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = null,
                                tint = if (isDark) Color(0xFF10B981) else Color(0xFF059669),
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Poster Gallery",
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = CrispCompactTextStyle
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Icon(
                                imageVector = Icons.Default.OpenInFull,
                                contentDescription = null,
                                tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(9.dp)
                            )
                        }
                    }
                }

                // Right Column: Badges + Formatted Title (+ Action Rows in Landscape)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp)
                ) {
                    // Badges FlowRow: Perfect Capsule Chip Bubbles with exact label text
                    val pillShape = RoundedCornerShape(6.dp)
                    val compactBadgeTextStyle = CrispCompactTextStyle
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // MOVIE / SERIES Type Chip Bubble
                        val isSeriesType = content.type.equals("series", ignoreCase = true)
                        val typeBgColor = if (isSeriesType) Color(0xFF9333EA) else Color(0xFF2563EB)
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .clip(pillShape)
                                .background(typeBgColor, pillShape)
                                .border(0.5.dp, Color.White.copy(alpha = 0.25f), pillShape)
                                .padding(horizontal = 8.5.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSeriesType) "SERIES" else "MOVIE",
                                color = Color.White,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                style = compactBadgeTextStyle
                            )
                        }

                        // Year Chip Bubble
                        if (content.year > 0) {
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant, pillShape)
                                    .border(0.6.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), pillShape)
                                    .padding(horizontal = 8.5.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${content.year}",
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    style = CrispNumericTextStyle
                                )
                            }
                        }

                        // Coming Soon Chip Bubble + Expected Date
                        if (isUpcomingContent) {
                            val expectedDate = remember(content.releaseDate) {
                                ContentFormatters.formatReleaseDate(content.releaseDate)
                            }
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(
                                        if (isDark) {
                                            Brush.horizontalGradient(
                                                listOf(
                                                    Color(0xFFF59E0B).copy(alpha = 0.22f),
                                                    Color(0xFFF97316).copy(alpha = 0.22f)
                                                )
                                            )
                                        } else {
                                            Brush.horizontalGradient(
                                                listOf(
                                                    Color(0xFFFEF3C7),
                                                    Color(0xFFFFEDD5)
                                                )
                                            )
                                        },
                                        pillShape
                                    )
                                    .border(0.6.dp, Color(0xFFF59E0B).copy(alpha = if (isDark) 0.5f else 0.6f), pillShape)
                                    .padding(horizontal = 8.5.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (expectedDate.isNotBlank()) "✨ Coming Soon • $expectedDate" else "✨ Coming Soon",
                                    color = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309),
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    style = compactBadgeTextStyle
                                )
                            }
                        }

                        // Quality Chip Bubble (Exact label + exact color from catalog JSON)
                        if (content.quality.isNotBlank()) {
                            val (qBgColor, qTextColor) = remember(content.quality, content.qualityColor) {
                                com.moviznow.app.ui.components.getQualityPillColors(content.quality, content.qualityColor)
                            }
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(qBgColor, pillShape)
                                    .border(0.5.dp, qTextColor.copy(alpha = 0.28f), pillShape)
                                    .padding(horizontal = 8.5.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = content.quality.trim(),
                                    color = qTextColor,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    style = compactBadgeTextStyle
                                )
                            }
                        }

                        // IMDb Rating Chip Bubble
                        if (imdbRating.isNotBlank()) {
                            val imdbAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(
                                        if (isDark) Color(0xFFF59E0B).copy(alpha = 0.16f) else Color(0xFFFEF3C7),
                                        pillShape
                                    )
                                    .border(0.6.dp, Color(0xFFF59E0B).copy(alpha = if (isDark) 0.45f else 0.6f), pillShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier.wrapContentSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = null,
                                        tint = imdbAccent,
                                        modifier = Modifier.size(10.5.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = imdbRating.trim(),
                                        color = imdbAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        style = CrispNumericTextStyle
                                    )
                                }
                            }
                        }

                        // OTT Chip Bubble with Crisp Vector Icon
                        if (content.ottPlatform.isNotBlank()) {
                            OttBadge(
                                platform = content.ottPlatform,
                                isSmall = false,
                                showName = true,
                                showIcon = true
                            )
                        }
                    }

                    // Title
                    Text(
                        text = displayTitle,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                        fontSize = titleFontSize,
                        fontWeight = FontWeight.Black,
                        lineHeight = titleLineHeight,
                        maxLines = if (isLandscape) 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    // In Landscape Mode, place the Action Buttons inside the Right Column beside the Poster
                    // so the entire Hero Banner fits comfortably within the landscape viewport height
                    if (isLandscape) {
                        Spacer(modifier = Modifier.height(2.dp))
                        PrimaryActionsRow()
                        SecondaryAndUtilityActionsSection()
                    }
                }
            }

            if (!isLandscape) {
                Spacer(modifier = Modifier.height(14.dp))
                PrimaryActionsRow()
                SecondaryAndUtilityActionsSection()
            }
        }
    }
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    activeBgColor: Color,
    activeContentColor: Color,
    customIconTint: Color? = null,
    pillHeight: androidx.compose.ui.unit.Dp = 40.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val inactiveBg = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val inactiveBorder = androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val inactiveContent = androidx.compose.material3.MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .height(pillHeight)
            .tvFocusTarget(label = label, shape = RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (active) activeBgColor
                else inactiveBg
            )
            .border(
                0.6.dp,
                if (active) activeBgColor
                else inactiveBorder,
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeContentColor else (customIconTint ?: inactiveContent),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                color = if (active) activeContentColor else inactiveContent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
