package com.moviznow.app.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.repository.ImdbRatingRepository
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.details.OttBadge

const val DEFAULT_FALLBACK_POSTER =
    "https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=600&auto=format&fit=crop&q=85"

private val TMDB_SIZE_REGEX = Regex("/t/p/(?:w\\d+|original)/")
private val UNSPLASH_W_REGEX = Regex("([?&])w=\\d+")
private val UNSPLASH_Q_REGEX = Regex("([?&])q=\\d+")
private val GOOGLE_AVATAR_SIZE_REGEX = Regex("=s\\d+(-[a-zA-Z]+)?")

fun optimizeImageUrlForHd(rawUrl: String, targetWidth: Int = 600): String {
    val clean = rawUrl.trim()
    if (clean.isEmpty()) return ""

    if (clean.contains("image.tmdb.org/t/p/", ignoreCase = true)) {
        val tmdbSize = when {
            targetWidth <= 500 -> "w500"
            targetWidth <= 850 -> "w780"
            targetWidth <= 1350 -> "w1280"
            else -> "original"
        }
        return clean.replace(TMDB_SIZE_REGEX, "/t/p/$tmdbSize/")
    }

    if (clean.contains("images.unsplash.com", ignoreCase = true)) {
        var result = if (UNSPLASH_W_REGEX.containsMatchIn(clean)) {
            clean.replace(UNSPLASH_W_REGEX, "$1w=$targetWidth")
        } else {
            val sep = if (clean.contains("?")) "&" else "?"
            "$clean${sep}w=$targetWidth"
        }
        result = if (UNSPLASH_Q_REGEX.containsMatchIn(result)) {
            result.replace(UNSPLASH_Q_REGEX, "$1q=85")
        } else {
            "$result&q=85"
        }
        if (!result.contains("auto=format", ignoreCase = true)) {
            result = "$result&auto=format"
        }
        return result
    }

    if (clean.contains("googleusercontent.com", ignoreCase = true)) {
        val avatarSize = targetWidth.coerceIn(192, 512)
        return if (GOOGLE_AVATAR_SIZE_REGEX.containsMatchIn(clean)) {
            clean.replace(GOOGLE_AVATAR_SIZE_REGEX) { match ->
                val suffix = match.groupValues.getOrElse(1) { "" }
                "=s$avatarSize$suffix"
            }
        } else {
            clean
        }
    }

    return clean
}

private val CinemaCardBorderBrush = Brush.linearGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.14f),
        Color(0xFF232836),
        Color.White.copy(alpha = 0.08f)
    )
)

private val LightCardBorderBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFFD4D4D8),
        Color(0xFFE4E4E7),
        Color(0xFFD4D4D8)
    )
)

private val RecentlyOpenedBrush = Brush.linearGradient(
    listOf(Color(0xFF10B981), Color(0xFF34D399))
)

private val PosterBottomScrimBrush = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.68f to Color.Transparent,
    1.0f to Color.Black.copy(alpha = 0.56f)
)

private val CardBadgeShape = RoundedCornerShape(6.dp)
private val CrispLineHeight = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)
private val CompactTextStyle = androidx.compose.ui.text.TextStyle(
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = CrispLineHeight
)
private val CompactNumericTextStyle = CompactTextStyle.copy(
    fontFeatureSettings = "tnum"
)

private val CardInnerShapeNormal = RoundedCornerShape(14.4.dp)
private val CardInnerShapeSmall = RoundedCornerShape(10.4.dp)

private val WatchedBadgeBg = Color(0xFF059669).copy(alpha = 0.94f)
private val ImdbBadgeBg = Color(0xFF09090B).copy(alpha = 0.88f)
private val ImdbBadgeBorder = Color(0xFFFACC15).copy(alpha = 0.45f)
private val StarYellow = Color(0xFFFACC15)
private val DraftBadgeBg = Color(0xFFF59E0B)
private val ScoBadgeBg = Color(0xFFEC4899)
private val VipGoldBadgeBg = Color(0xFF09090B).copy(alpha = 0.90f)
private val VipGoldAccent = Color(0xFFFBBF24)
private val PendingGoldBadgeBg = Color(0xFFF59E0B)
private val SeasonBadgeBg = Color(0xFF10B981)

fun buildPosterImageRequest(
    context: Context,
    posterUrl: String,
    isSmall: Boolean = false
): ImageRequest {
    val rawClean = posterUrl.trim().ifEmpty { DEFAULT_FALLBACK_POSTER }
    val optimizedUrl = optimizeImageUrlForHd(rawClean, if (isSmall) 500 else 780)
    val targetW = if (isSmall) 500 else 640
    val targetH = if (isSmall) 750 else 960
    val cacheKey = "${optimizedUrl}_${targetW}x${targetH}"
    return ImageRequest.Builder(context.applicationContext)
        .data(optimizedUrl)
        .size(targetW, targetH)
        .scale(Scale.FILL)
        .precision(Precision.AUTOMATIC)
        .memoryCacheKey(cacheKey)
        .placeholderMemoryCacheKey(cacheKey)
        .diskCacheKey(optimizedUrl)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .diskCachePolicy(CachePolicy.ENABLED)
        .allowHardware(true)
        .allowRgb565(false)
        .crossfade(false)
        .build()
}

fun getOttColor(ott: String): Pair<Color, Color> {
    val cfg = ContentFormatters.getOttBadgeConfig(ott)
    if (cfg != null) {
        return Pair(Color(cfg.primaryColorHex), Color(cfg.textColorHex))
    }
    return Pair(Color(0xFF1E293B), Color.White)
}

fun getQualityPillColors(qualityLabel: String, qualityColorHex: String): Pair<Color, Color> {
    val resolvedHex = qualityColorHex.trim().ifEmpty {
        val qLower = qualityLabel.lowercase()
        when {
            qLower.contains("v2") || qLower.contains("hdtv") -> "#10b981"
            qLower.contains("hdtc") || qLower.contains("predvd") || qLower.contains("cam") || qLower.contains("ts") -> "#ff0000"
            qLower.contains("web") || qLower.contains("bluray") || qLower.contains("hdrip") || qLower.contains("4k") -> "#00ff00"
            else -> "#10b981"
        }
    }
    val bgColor = try {
        Color(android.graphics.Color.parseColor(resolvedHex))
    } catch (_: Exception) {
        Color(0xFF10B981)
    }
    // Use black text on ultra-bright neon green (#00ff00) for crisp legibility, white text on darker/red pills
    val luminance = (0.299f * bgColor.red + 0.587f * bgColor.green + 0.114f * bgColor.blue)
    val textColor = if (luminance > 0.56f) Color(0xFF09090B) else Color.White
    return bgColor to textColor
}

@Composable
fun QualityPill(
    qualityLabel: String,
    qualityColorHex: String = "",
    isSmall: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cleanLabel = qualityLabel.trim()
    if (cleanLabel.isEmpty()) return
    val (qBgColor, qTextColor) = remember(cleanLabel, qualityColorHex) {
        getQualityPillColors(cleanLabel, qualityColorHex)
    }
    Box(
        modifier = modifier
            .wrapContentSize()
            .background(qBgColor, CardBadgeShape)
            .border(0.5.dp, qTextColor.copy(alpha = 0.22f), CardBadgeShape)
            .padding(
                horizontal = if (isSmall) 6.dp else 7.dp,
                vertical = if (isSmall) 2.5.dp else 3.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = cleanLabel,
            color = qTextColor,
            fontSize = if (isSmall) 7.5.sp else 8.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.15.sp,
            maxLines = 1,
            style = CompactTextStyle
        )
    }
}

@androidx.compose.runtime.Stable
data class ResponsiveCardLayout(
    val isLandscape: Boolean,
    val isCompactHeightLandscape: Boolean,
    val columnsPerRow: Int,
    val normalCardWidth: Dp,
    val smallCardWidth: Dp,
    val gridMinCardWidth: Dp
)

@Composable
fun rememberResponsiveCardLayout(): ResponsiveCardLayout {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val screenW = config.screenWidthDp.coerceAtLeast(320)
    val screenH = config.screenHeightDp.coerceAtLeast(280)
    return remember(isLandscape, screenW, screenH) {
        if (!isLandscape) {
            val cols = when {
                screenW >= 840 -> 4
                screenW >= 600 -> 3
                else -> 2
            }
            ResponsiveCardLayout(
                isLandscape = false,
                isCompactHeightLandscape = false,
                columnsPerRow = cols,
                normalCardWidth = 142.dp,
                smallCardWidth = 118.dp,
                gridMinCardWidth = 150.dp
            )
        } else {
            val isCompactH = screenH < 480
            // Available horizontal width between Left Header rail (58dp) and Right Footer rail (68dp) + horizontal padding (32dp)
            val availWidthDp = (screenW - 158).coerceAtLeast(320)
            // Target maximum poster height so the FULL ContentCard (2:3 poster + ~72dp footer + section header/margins) fits inside screenH
            val footerAndMarginsDp = if (isCompactH) 144 else 160
            val maxPosterHeightDp = (screenH - footerAndMarginsDp).coerceIn(135, 235)
            // 2:3 poster aspect ratio => maxCardWidth = maxPosterHeight * 2 / 3
            val maxCardWidthForHeightDp = ((maxPosterHeightDp * 2f) / 3f).toInt().coerceIn(96, 156)
            // Compute how many cards fit in a row so each card's width is <= maxCardWidthForHeightDp
            val spacingDp = 10
            val rawCols = kotlin.math.ceil(
                (availWidthDp + spacingDp).toFloat() / (maxCardWidthForHeightDp + spacingDp).toFloat()
            ).toInt()
            val cols = rawCols.coerceIn(3, 8)
            val resolvedCardWidthDp = ((availWidthDp - (cols - 1) * spacingDp) / cols)
                .coerceIn(96, maxCardWidthForHeightDp)
            val resolvedSmallWidthDp = (resolvedCardWidthDp * 0.88f).toInt().coerceIn(88, 130)

            ResponsiveCardLayout(
                isLandscape = true,
                isCompactHeightLandscape = isCompactH,
                columnsPerRow = cols,
                normalCardWidth = resolvedCardWidthDp.dp,
                smallCardWidth = resolvedSmallWidthDp.dp,
                gridMinCardWidth = (resolvedCardWidthDp - 8).coerceAtLeast(92).dp
            )
        }
    }
}

@Composable
fun ContentCard(
    content: ContentItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    userProfile: UserProfile? = null,
    selectedYear: String? = null,
    isSmall: Boolean = false,
    fillWidth: Boolean = false,
    isFavorite: Boolean = false,
    isWatchLater: Boolean = false,
    isWatched: Boolean = false,
    isRecentlyOpened: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onToggleWatchLater: (() -> Unit)? = null,
    playbackProgressFraction: Float? = null,
    resumeLabel: String? = null,
    responsiveLayout: ResponsiveCardLayout = rememberResponsiveCardLayout()
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val cardWidth: Dp = if (fillWidth) {
        Dp.Unspecified
    } else if (isSmall) {
        responsiveLayout.smallCardWidth
    } else {
        responsiveLayout.normalCardWidth
    }

    // O(1) preloaded RAM lookup for cached IMDb rating & OTT platform ONLY when missing from content
    val cachedImdb = remember(content.id, content.rating, content.ottPlatform) {
        val hasRating = content.rating.isNotBlank() && content.rating != "0" && content.rating != "0.0" && content.rating != "N/A"
        if (hasRating && content.ottPlatform.isNotBlank()) null
        else ImdbRatingRepository.getCachedRating(context, content.id)
    }

    // Calculate access & role status matching web
    val isOwnerOrAdmin = remember(userProfile?.role, userProfile?.email) {
        val role = userProfile?.role?.lowercase()?.trim() ?: ""
        val email = userProfile?.email?.lowercase()?.trim() ?: ""
        role == "owner" || role == "admin" || RoleUtils.isWhitelistedAdminEmail(email) || RoleUtils.canManageContent(userProfile, email)
    }

    val canPlay = remember(
        userProfile?.uid,
        userProfile?.role,
        userProfile?.status,
        userProfile?.expiryDate,
        userProfile?.assignedContent,
        content.id,
        content.isFree,
        content.status,
        isOwnerOrAdmin
    ) {
        if (isOwnerOrAdmin) true else RoleUtils.canUserStreamContent(userProfile, content)
    }
    val isLocked = !canPlay
    val isPending = userProfile?.effectiveStatus.equals("pending", ignoreCase = true) && !isOwnerOrAdmin
    val canSeeDraft = remember(userProfile?.role, isOwnerOrAdmin) {
        isOwnerOrAdmin || RoleUtils.canViewDrafts(userProfile)
    }

    // Watched state: O(1) from precomputed watchedSet
    val effectiveIsWatched = isWatched

    // Matching season badge: ONLY displayed when selectedYear filter matches a season (matching web ContentCard.tsx)
    val matchingSeasonBadgeText = remember(content.id, selectedYear) {
        if (selectedYear.isNullOrBlank() || !content.type.equals("series", ignoreCase = true) || content.seasons.isEmpty()) {
            null
        } else {
            val matched = content.seasons.firstOrNull { it.year?.toString() == selectedYear }
            matched?.let { "S${it.seasonNumber}" }
        }
    }

    // Pre-memoized text fields per content.id to eliminate allocations during scroll frames
    val formattedTitle = remember(content.id, content.title, content.secondTitle, content.seasons.size) {
        ContentFormatters.formatContentTitle(content)
    }

    val formattedRuntime = remember(content.id, content.runtime) {
        if (content.runtime.isNotBlank()) ContentFormatters.formatRuntime(content.runtime) else ""
    }

    val genresText = remember(content.id, content.genres) {
        if (content.genres.isNotEmpty()) content.genres.joinToString(", ") else ""
    }

    val languagesText = remember(content.id, content.languages) {
        if (content.languages.isNotEmpty()) content.languages.joinToString(", ") else ""
    }

    val qualityLabel = remember(content.id, content.quality, content.movieLinks.size) {
        content.quality.takeIf { it.isNotBlank() }
            ?: if (content.movieLinks.any { it.name.contains("4K", true) || it.name.contains("2160p", true) }) "4K" else null
    }

    val cleanRating = remember(content.rating, cachedImdb?.rating) {
        val raw = content.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" && it != "N/A" }
            ?: cachedImdb?.rating.orEmpty()
        raw.replace("/10", "").trim()
    }

    val effectiveOttPlatform = remember(content.ottPlatform, cachedImdb?.ottPlatform) {
        content.ottPlatform.takeIf { it.isNotBlank() } ?: cachedImdb?.ottPlatform.orEmpty()
    }

    val posterUrl = remember(content.posterUrl) {
        content.posterUrl.trim().ifEmpty { DEFAULT_FALLBACK_POSTER }
    }

    val imageRequest = remember(posterUrl, isSmall) {
        buildPosterImageRequest(context, posterUrl, isSmall)
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val innerShape = if (isSmall) CardInnerShapeSmall else CardInnerShapeNormal
    val outerBorderBrush = when {
        isRecentlyOpened -> RecentlyOpenedBrush
        isDark -> CinemaCardBorderBrush
        else -> LightCardBorderBrush
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outerRadiusDp = if (isSmall) 11.dp else 15.dp
    val innerRadiusDp = if (isSmall) 10.4.dp else 14.4.dp

    val cardCategory = if (content.type.equals("series", ignoreCase = true)) "SERIES" else "MOVIE"
    val cardFocusLabel = remember(formattedTitle, content.year) {
        if (content.year > 0) "$formattedTitle (${content.year})" else formattedTitle
    }

    // Sleek Obsidian card frame with true hairline border
    Box(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(cardWidth))
            .drawWithCache {
                val outerCorner = CornerRadius(outerRadiusDp.toPx(), outerRadiusDp.toPx())
                val innerCorner = CornerRadius(innerRadiusDp.toPx(), innerRadiusDp.toPx())
                val strokePx = if (isRecentlyOpened) 1.5.dp.toPx() else 0.6.dp.toPx()
                onDrawBehind {
                    drawRoundRect(
                        brush = outerBorderBrush,
                        cornerRadius = outerCorner
                    )
                    drawRoundRect(
                        color = surfaceColor,
                        topLeft = Offset(strokePx, strokePx),
                        size = Size(size.width - strokePx * 2f, size.height - strokePx * 2f),
                        cornerRadius = innerCorner
                    )
                }
            }
            .padding(if (isRecentlyOpened) 1.5.dp else 0.6.dp)
            .tvFocusTarget(
                label = cardFocusLabel,
                category = cardCategory,
                actionHint = "OK • Open",
                shape = innerShape,
                scaleOnFocus = 1.035f
            )
            .clip(innerShape)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // Poster Container (aspect-[2/3])
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = content.title,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )

                // Ultra-light edge protection only at bottom for action icons, keeping poster bright & vivid
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PosterBottomScrimBrush)
                )

                // TOP-LEFT BADGES: Watched, IMDb Rating, Draft, SCO, Pending/Restricted Lock
                val badgeShape = CardBadgeShape
                val compactTextStyle = CompactTextStyle
                val compactNumStyle = CompactNumericTextStyle

                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (isSmall) 5.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.5.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    // 1. Watched Badge
                    if (effectiveIsWatched) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(WatchedBadgeBg, badgeShape)
                                .padding(
                                    horizontal = if (isSmall) 5.5.dp else 6.5.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.wrapContentSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Watched",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isSmall) 8.5.dp else 9.5.dp)
                                )
                                Text(
                                    text = "WATCHED",
                                    color = Color.White,
                                    fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.15.sp,
                                    maxLines = 1,
                                    style = compactTextStyle
                                )
                            }
                        }
                    }

                    // 2. IMDb Rating Pill
                    if (cleanRating.isNotBlank() && cleanRating != "0" && cleanRating != "0.0" && cleanRating != "N/A") {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(ImdbBadgeBg, badgeShape)
                                .border(0.5.dp, ImdbBadgeBorder, badgeShape)
                                .padding(
                                    horizontal = if (isSmall) 5.5.dp else 6.5.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.wrapContentSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = StarYellow,
                                    modifier = Modifier.size(if (isSmall) 9.dp else 10.5.dp)
                                )
                                Text(
                                    text = cleanRating,
                                    color = StarYellow,
                                    fontSize = if (isSmall) 8.5.sp else 10.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    style = compactNumStyle
                                )
                            }
                        }
                    }

                    // 3. Draft Badge
                    if (content.status.equals("draft", ignoreCase = true) && canSeeDraft) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(DraftBadgeBg, badgeShape)
                                .padding(
                                    horizontal = if (isSmall) 5.5.dp else 6.5.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "DRAFT",
                                color = Color.White,
                                fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                style = compactTextStyle
                            )
                        }
                    }

                    // 4. Selected Content Only (SCO) Badge
                    if (content.status.equals("selected_content", ignoreCase = true) && canSeeDraft) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(ScoBadgeBg, badgeShape)
                                .padding(
                                    horizontal = if (isSmall) 5.5.dp else 6.5.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.wrapContentSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isSmall) 8.dp else 9.dp)
                                )
                                Text(
                                    text = "SCO",
                                    color = Color.White,
                                    fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    style = compactTextStyle
                                )
                            }
                        }
                    }

                    // 5. VIP / Pending Aspirational Badge
                    if (isLocked) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(if (isPending) PendingGoldBadgeBg else VipGoldBadgeBg, badgeShape)
                                .border(
                                    0.5.dp,
                                    if (isPending) Color.Transparent else VipGoldAccent.copy(alpha = 0.65f),
                                    badgeShape
                                )
                                .padding(
                                    horizontal = if (isSmall) 5.5.dp else 6.5.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.wrapContentSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = if (isPending) Color.Black else VipGoldAccent,
                                    modifier = Modifier.size(if (isSmall) 8.dp else 9.dp)
                                )
                                Text(
                                    text = if (isPending) "UNLOCK" else "VIP",
                                    color = if (isPending) Color.Black else VipGoldAccent,
                                    fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.25.sp,
                                    maxLines = 1,
                                    style = compactTextStyle
                                )
                            }
                        }
                    }
                }

                // TOP-RIGHT BADGES: Clean maximum of Quality + OTT (or Season filter badge) to keep poster art unobstructed
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (isSmall) 5.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.5.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    // 1. Quality Chip Bubble
                    if (!qualityLabel.isNullOrBlank()) {
                        QualityPill(
                            qualityLabel = qualityLabel,
                            qualityColorHex = content.qualityColor,
                            isSmall = isSmall
                        )
                    }

                    // 2. OTT Platform Chip Bubble (with crisp brand icon matching Web ContentCard)
                    if (effectiveOttPlatform.isNotBlank() && !isSmall) {
                        OttBadge(
                            platform = effectiveOttPlatform,
                            isSmall = true,
                            showName = true,
                            showIcon = true
                        )
                    }

                    // 3. Matching Season Chip Bubble (only when filtering by selectedYear)
                    if (matchingSeasonBadgeText != null) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize()
                                .background(SeasonBadgeBg, badgeShape)
                                .padding(
                                    horizontal = if (isSmall) 6.dp else 7.dp,
                                    vertical = if (isSmall) 2.5.dp else 3.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = matchingSeasonBadgeText,
                                color = Color.White,
                                fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                style = compactNumStyle
                            )
                        }
                    }
                }

                // BOTTOM-LEFT OVERLAY: Continue Watching Resume Pill (when playbackProgressFraction or resumeLabel is present)
                if (!resumeLabel.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = if (isSmall) 5.dp else 6.dp, bottom = if (playbackProgressFraction != null) 8.dp else 6.dp)
                            .background(Color(0xFF09090B).copy(alpha = 0.88f), badgeShape)
                            .border(0.5.dp, SeasonBadgeBg.copy(alpha = 0.7f), badgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.5.dp)
                    ) {
                        Text(
                            text = resumeLabel,
                            color = Color(0xFF34D399),
                            fontSize = if (isSmall) 7.5.sp else 8.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            style = compactNumStyle
                        )
                    }
                }

                // BOTTOM-RIGHT OVERLAY: Compact Favorite & Watch Later Action Icons
                if (onToggleFavorite != null || onToggleWatchLater != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(
                                start = if (isSmall) 4.dp else 6.dp,
                                end = if (isSmall) 4.dp else 6.dp,
                                bottom = if (playbackProgressFraction != null) 8.dp else if (isSmall) 4.dp else 6.dp
                            ),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (onToggleFavorite != null) {
                            Box(
                                modifier = Modifier
                                    .size(if (isSmall) 24.dp else 28.dp)
                                    .tvFocusTarget(
                                        label = if (isFavorite) "Remove Favorite • $formattedTitle" else "Add to Favorites • $formattedTitle",
                                        category = "ACTION",
                                        actionHint = "OK",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.18f
                                    )
                                    .clip(CircleShape)
                                    .background(if (isFavorite) SeasonBadgeBg else surfaceColor.copy(alpha = 0.88f))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleFavorite()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = if (isFavorite) "Remove from Favorites" else "Add to Favorites",
                                    tint = if (isFavorite) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(if (isSmall) 12.dp else 14.dp)
                                )
                            }
                        }

                        if (onToggleWatchLater != null) {
                            Box(
                                modifier = Modifier
                                    .size(if (isSmall) 24.dp else 28.dp)
                                    .tvFocusTarget(
                                        label = if (isWatchLater) "Remove Watchlist • $formattedTitle" else "Add to Watchlist • $formattedTitle",
                                        category = "ACTION",
                                        actionHint = "OK",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.18f
                                    )
                                    .clip(CircleShape)
                                    .background(if (isWatchLater) SeasonBadgeBg else surfaceColor.copy(alpha = 0.88f))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleWatchLater()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isWatchLater) Icons.Default.AccessTime else Icons.Default.Schedule,
                                    contentDescription = if (isWatchLater) "Remove from Watch Later" else "Add to Watch Later",
                                    tint = if (isWatchLater) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(if (isSmall) 12.dp else 14.dp)
                                )
                            }
                        }
                    }
                }

                // BOTTOM EDGE PROGRESS BAR (for Continue Watching)
                if (playbackProgressFraction != null && playbackProgressFraction > 0f) {
                    val clamped = playbackProgressFraction.coerceIn(0.04f, 1f)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(Color.Black.copy(alpha = 0.65f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(clamped)
                                .background(SeasonBadgeBg)
                        )
                    }
                }
            }

            // Card Footer matching web ContentCard.tsx (compact padding in landscape so full card fits vertically)
            val useCompactFooter = isSmall || responsiveLayout.isCompactHeightLandscape
            val showFullDetails = !isSmall || responsiveLayout.isLandscape
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (useCompactFooter) 7.5.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (useCompactFooter) 2.5.dp else 3.5.dp)
            ) {
                // Title: up to 3 lines on normal portrait cards, 2 lines on small/landscape cards
                Text(
                    text = formattedTitle,
                    fontSize = if (useCompactFooter) 12.sp else 14.sp,
                    lineHeight = if (useCompactFooter) 15.sp else 17.5.sp,
                    letterSpacing = (-0.15).sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (useCompactFooter) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    style = CompactTextStyle
                )

                // Type, Year & Runtime row with circular dot separator
                val typeTag = if (content.type.equals("series", ignoreCase = true)) "Series" else "Movie"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 1.dp)
                ) {
                    Text(
                        text = typeTag,
                        fontSize = if (useCompactFooter) 10.sp else 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = CompactTextStyle,
                        color = if (content.type.equals("series", ignoreCase = true)) {
                            if (isDark) Color(0xFFC084FC) else Color(0xFF9333EA)
                        } else {
                            if (isDark) Color(0xFF34D399) else Color(0xFF059669)
                        }
                    )

                    if (content.year > 0) {
                        Box(
                            modifier = Modifier
                                .size(2.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                        )
                        Text(
                            text = content.year.toString(),
                            fontSize = if (useCompactFooter) 10.sp else 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = CompactNumericTextStyle
                        )
                    }

                    if (formattedRuntime.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(2.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                        )
                        Text(
                            text = formattedRuntime,
                            fontSize = if (useCompactFooter) 10.sp else 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = CompactNumericTextStyle
                        )
                    }
                }

                // Genres & Languages section (always shown on full cards and in landscape mode)
                if (showFullDetails && (genresText.isNotEmpty() || languagesText.isNotEmpty())) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(top = if (useCompactFooter) 2.dp else 3.dp, bottom = 1.dp)
                    )

                    if (genresText.isNotEmpty()) {
                        Text(
                            text = genresText,
                            fontSize = if (useCompactFooter) 10.sp else 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = CompactTextStyle
                        )
                    }

                    if (languagesText.isNotEmpty()) {
                        Text(
                            text = languagesText,
                            fontSize = if (useCompactFooter) 10.5.sp else 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFF34D399) else Color(0xFF059669),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = CompactTextStyle
                        )
                    }
                }
            }
        }
    }
}

