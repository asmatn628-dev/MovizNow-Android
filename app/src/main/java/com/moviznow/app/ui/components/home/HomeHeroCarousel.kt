package com.moviznow.app.ui.components.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.AutoMetadataEnricher
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.DEFAULT_FALLBACK_POSTER
import com.moviznow.app.ui.components.QualityPill
import com.moviznow.app.ui.components.details.OttBadge
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.CrispNumericTextStyle
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.ObsidianBg
import com.moviznow.app.ui.theme.ObsidianBorder
import com.moviznow.app.ui.theme.ObsidianSurface
import com.moviznow.app.ui.theme.Slate300
import com.moviznow.app.ui.theme.VipGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeHeroCarousel(
    featuredItems: List<ContentItem>,
    userProfile: UserProfile?,
    watchLater: Set<String>,
    onContentClick: (String) -> Unit,
    onToggleWatchLater: (String) -> Unit,
    onUnlockClick: () -> Unit = {},
    onEnrichFeaturedItems: (suspend (List<ContentItem>) -> Unit)? = null,
    initialPage: Int = 0,
    onPageChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (featuredItems.isEmpty()) return

    val context = LocalContext.current
    val config = LocalConfiguration.current
    val coroutineScope = rememberCoroutineScope()
    val isLandscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val bannerHeight = if (isLandscape) 276.dp else 340.dp
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val items = remember(featuredItems) { featuredItems.distinctBy { it.id }.take(5) }
    val featuredItemIds = remember(items) { items.map { it.id } }
    val safeInitialPage = initialPage.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitialPage, pageCount = { items.size })

    LaunchedEffect(pagerState.currentPage) {
        onPageChanged(pagerState.currentPage)
    }

    // Fetch missing cast/runtime/synopsis once from TMDB into unified app-wide storage
    LaunchedEffect(featuredItemIds) {
        if (onEnrichFeaturedItems != null) {
            onEnrichFeaturedItems(items)
        } else {
            items.forEach { item ->
                if (AutoMetadataEnricher.needsCarouselMetadataFetch(context, item)) {
                    AutoMetadataEnricher.fetchCarouselMissingMetadataOnce(context, item)
                }
            }
        }
    }

    // Pre-warm all featured slide backdrops & posters with identical HD cache keys so scrolling back never flashes
    LaunchedEffect(featuredItemIds) {
        val loader = context.imageLoader
        val appCtx = context.applicationContext
        items.forEach { rawItem ->
            val item = AutoMetadataEnricher.applyCachedEnrichment(appCtx, rawItem, updateAccessTimestamp = false)
            val rawBg = item.backdropUrl.trim().ifEmpty { item.posterUrl.trim() }
            val rawPoster = item.posterUrl.trim().ifEmpty { item.backdropUrl.trim() }
            val bg = optimizeImageUrlForHd(rawBg, 1280)
            val poster = optimizeImageUrlForHd(rawPoster, 780)
            if (bg.isNotEmpty()) {
                val bgKey = "hero_bg_${bg}_1280x720"
                loader.enqueue(
                    ImageRequest.Builder(appCtx)
                        .data(bg)
                        .size(1280, 720)
                        .scale(Scale.FILL)
                        .precision(Precision.AUTOMATIC)
                        .memoryCacheKey(bgKey)
                        .placeholderMemoryCacheKey(bgKey)
                        .diskCacheKey(bg)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .allowHardware(true)
                        .allowRgb565(false)
                        .crossfade(false)
                        .build()
                )
            }
            if (poster.isNotEmpty()) {
                val posterKey = "hero_poster_${poster}_780x1170"
                loader.enqueue(
                    ImageRequest.Builder(appCtx)
                        .data(poster)
                        .size(780, 1170)
                        .scale(Scale.FILL)
                        .precision(Precision.AUTOMATIC)
                        .memoryCacheKey(posterKey)
                        .placeholderMemoryCacheKey(posterKey)
                        .diskCacheKey(poster)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .allowHardware(true)
                        .allowRgb565(false)
                        .crossfade(false)
                        .build()
                )
            }
        }
    }

    // Gentle auto-advance every 6.5 seconds when not scrolling
    LaunchedEffect(items.size, pagerState) {
        if (items.size <= 1) return@LaunchedEffect
        while (true) {
            delay(6500L)
            if (!pagerState.isScrollInProgress) {
                val nextPage = (pagerState.currentPage + 1) % items.size
                pagerState.animateScrollToPage(nextPage)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = if (isDark) ObsidianBg else Color(0xFFF8FAFC),
            border = BorderStroke(0.6.dp, if (isDark) ObsidianBorder else Color(0xFFE4E4E7)),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(bannerHeight)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val rawItem = items[page]
                    val item = remember(rawItem) {
                        AutoMetadataEnricher.applyCachedEnrichment(context, rawItem, updateAccessTimestamp = false)
                    }
                    val canPlay = remember(
                        item.id,
                        userProfile?.uid,
                        userProfile?.role,
                        userProfile?.status,
                        userProfile?.expiryDate,
                        userProfile?.assignedContent
                    ) {
                        RoleUtils.canUserStreamContent(userProfile, item)
                    }
                    val isWatchListed = watchLater.contains(item.id)
                    val formattedTitle = remember(item.id, item.title, item.secondTitle, item.seasons.size) {
                        ContentFormatters.formatContentTitle(item)
                    }
                    val hasDedicatedBackdrop = item.backdropUrl.isNotBlank()
                    val backdropUrl = remember(item.backdropUrl, item.posterUrl) {
                        val raw = item.backdropUrl.trim().ifEmpty { item.posterUrl.trim().ifEmpty { DEFAULT_FALLBACK_POSTER } }
                        optimizeImageUrlForHd(raw, 1280)
                    }
                    val posterUrl = remember(item.posterUrl, item.backdropUrl) {
                        val raw = item.posterUrl.trim().ifEmpty { item.backdropUrl.trim().ifEmpty { DEFAULT_FALLBACK_POSTER } }
                        optimizeImageUrlForHd(raw, 780)
                    }
                    val backdropRequest = remember(backdropUrl) {
                        val bgKey = "hero_bg_${backdropUrl}_1280x720"
                        ImageRequest.Builder(context.applicationContext)
                            .data(backdropUrl)
                            .size(1280, 720)
                            .scale(Scale.FILL)
                            .precision(Precision.AUTOMATIC)
                            .memoryCacheKey(bgKey)
                            .placeholderMemoryCacheKey(bgKey)
                            .diskCacheKey(backdropUrl)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .allowHardware(true)
                            .allowRgb565(false)
                            .crossfade(false)
                            .build()
                    }
                    val posterRequest = remember(posterUrl) {
                        val posterKey = "hero_poster_${posterUrl}_780x1170"
                        ImageRequest.Builder(context.applicationContext)
                            .data(posterUrl)
                            .size(780, 1170)
                            .scale(Scale.FILL)
                            .precision(Precision.AUTOMATIC)
                            .memoryCacheKey(posterKey)
                            .placeholderMemoryCacheKey(posterKey)
                            .diskCacheKey(posterUrl)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .allowHardware(true)
                            .allowRgb565(false)
                            .crossfade(false)
                            .build()
                    }
                    val qualityBadge = remember(item.id, item.quality, item.movieLinks.size) {
                        item.quality.takeIf { it.isNotBlank() }
                            ?: if (item.movieLinks.any { it.name.contains("4K", true) || it.name.contains("2160p", true) }) "4K" else ""
                    }
                    val cleanRating = remember(item.rating) {
                        item.rating
                            .takeIf { it.isNotBlank() && it != "0" && it != "0.0" && it != "N/A" }
                            ?.replace("/10", "")?.trim().orEmpty()
                    }
                    val effectiveRuntime = remember(item.id, item.runtime) {
                        if (item.runtime.isNotBlank()) ContentFormatters.formatRuntime(item.runtime) else ""
                    }
                    val effectiveDescription = remember(item.id, item.description) {
                        item.description
                            .replace(Regex("<[^>]*>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                    }
                    val effectiveCast = remember(item.id, item.cast) {
                        item.cast.take(4)
                    }
                    val metaParts = remember(item.id, item.type, item.year, effectiveRuntime, item.languages, item.genres) {
                        buildList {
                            add(if (item.type.equals("series", ignoreCase = true)) "Series" else "Movie")
                            if (item.year > 0) add(item.year.toString())
                            if (effectiveRuntime.isNotBlank()) add(effectiveRuntime)
                            if (item.languages.isNotEmpty()) add(item.languages.take(2).joinToString("/"))
                            if (item.genres.isNotEmpty()) add(item.genres.take(2).joinToString(", "))
                        }.joinToString(" · ")
                    }

                    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
                    val metaTextColor = if (isDark) Slate300 else Color(0xFF3F3F46)
                    val scrimColor = if (isDark) ObsidianBg else Color.White

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { onContentClick(item.id) }
                    ) {
                        // Crisp Widescreen Backdrop (ambient wash only when falling back to portrait poster)
                        AsyncImage(
                            model = backdropRequest,
                            contentDescription = formattedTitle,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (hasDedicatedBackdrop) Modifier.alpha(if (isDark) 0.92f else 0.88f)
                                    else Modifier.alpha(if (isDark) 0.22f else 0.14f)
                                )
                        )

                        // Horizontal Scrim (protects left copy while keeping right poster & artwork bright)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        0.0f to scrimColor.copy(alpha = if (isDark) 0.95f else 0.96f),
                                        0.52f to scrimColor.copy(alpha = if (isDark) 0.62f else 0.70f),
                                        1.0f to scrimColor.copy(alpha = if (isDark) 0.0f else 0.10f)
                                    )
                                )
                        )

                        // Vertical Scrim (bottom metadata & top header protection)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to scrimColor.copy(alpha = if (isDark) 0.26f else 0.18f),
                                        0.38f to Color.Transparent,
                                        0.74f to scrimColor.copy(alpha = 0.88f),
                                        1.0f to scrimColor.copy(alpha = 0.98f)
                                    )
                                )
                        )

                        // Subtle Top Specular Hairline Accent
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Emerald500.copy(alpha = 0.42f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )

                        // Top Bar inside Hero: Accent + Featured Label + OTT Badge + Slide Counter
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f, fill = false),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(13.dp)
                                        .clip(CircleShape)
                                        .background(Emerald500)
                                )
                                Text(
                                    text = "FEATURED SPOTLIGHT",
                                    color = if (isDark) Color(0xFF34D399) else Emerald600,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.2.sp,
                                    maxLines = 1
                                )
                                if (item.ottPlatform.isNotBlank()) {
                                    OttBadge(
                                        platform = item.ottPlatform,
                                        isSmall = true,
                                        showName = true,
                                        showIcon = true
                                    )
                                }
                            }

                            if (items.size > 1) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isLandscape) {
                                        IconButton(
                                            onClick = {
                                                coroutineScope.launch {
                                                    val prev = (pagerState.currentPage - 1 + items.size) % items.size
                                                    pagerState.animateScrollToPage(prev)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isDark) Color.Black.copy(alpha = 0.52f) else Color.White.copy(alpha = 0.88f))
                                                .border(
                                                    0.6.dp,
                                                    if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF09090B).copy(alpha = 0.12f),
                                                    CircleShape
                                                )
                                                .tvFocusTarget(
                                                    label = "Previous Spotlight Slide",
                                                    category = "HERO",
                                                    actionHint = "OK • Prev",
                                                    shape = CircleShape,
                                                    scaleOnFocus = 1.12f
                                                )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ChevronLeft,
                                                contentDescription = "Previous slide",
                                                tint = metaTextColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isDark) Color.Black.copy(alpha = 0.52f) else Color.White.copy(alpha = 0.88f),
                                        tonalElevation = 0.dp,
                                        border = BorderStroke(
                                            0.6.dp,
                                            if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF09090B).copy(alpha = 0.12f)
                                        )
                                    ) {
                                        Text(
                                            text = "${(page + 1).toString().padStart(2, '0')} / ${items.size.toString().padStart(2, '0')}",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = metaTextColor,
                                            style = CrispNumericTextStyle,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }

                                    if (isLandscape) {
                                        IconButton(
                                            onClick = {
                                                coroutineScope.launch {
                                                    val next = (pagerState.currentPage + 1) % items.size
                                                    pagerState.animateScrollToPage(next)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isDark) Color.Black.copy(alpha = 0.52f) else Color.White.copy(alpha = 0.88f))
                                                .border(
                                                    0.6.dp,
                                                    if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF09090B).copy(alpha = 0.12f),
                                                    CircleShape
                                                )
                                                .tvFocusTarget(
                                                    label = "Next Spotlight Slide",
                                                    category = "HERO",
                                                    actionHint = "OK • Next",
                                                    shape = CircleShape,
                                                    scaleOnFocus = 1.12f
                                                )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ChevronRight,
                                                contentDescription = "Next slide",
                                                tint = metaTextColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom Metadata + CTAs (left) & Crisp Floating Portrait Poster (right)
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // IMDb + Colored Quality Badge + Typographic Meta Strip
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (cleanRating.isNotBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Star,
                                                contentDescription = null,
                                                tint = if (isDark) Color(0xFFFACC15) else Color(0xFFD97706),
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = cleanRating,
                                                color = if (isDark) Color(0xFFFACC15) else Color(0xFFB45309),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Black,
                                                style = CrispNumericTextStyle
                                            )
                                        }
                                    }

                                    if (qualityBadge.isNotBlank()) {
                                        QualityPill(
                                            qualityLabel = qualityBadge,
                                            qualityColorHex = item.qualityColor,
                                            isSmall = true
                                        )
                                    }

                                    if (metaParts.isNotBlank()) {
                                        Text(
                                            text = metaParts,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = metaTextColor,
                                            style = CrispCompactTextStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                }

                                Text(
                                    text = formattedTitle,
                                    fontSize = if (isLandscape) 19.sp else 21.sp,
                                    fontWeight = FontWeight.Black,
                                    color = titleColor,
                                    letterSpacing = (-0.3).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 24.sp
                                )

                                if (effectiveDescription.isNotBlank()) {
                                    Text(
                                        text = effectiveDescription,
                                        fontSize = 11.sp,
                                        color = metaTextColor,
                                        maxLines = if (isLandscape) 1 else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 14.5.sp
                                    )
                                }

                                if (effectiveCast.isNotEmpty()) {
                                    Text(
                                        text = "Cast: ${effectiveCast.joinToString(", ")}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = metaTextColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.height(3.dp))

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            if (canPlay) onContentClick(item.id) else onUnlockClick()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (canPlay) Emerald500 else VipGold,
                                            contentColor = Color(0xFF09090B)
                                        ),
                                        shape = RoundedCornerShape(11.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                                        modifier = Modifier
                                            .height(38.dp)
                                            .tvFocusTarget(
                                                label = if (canPlay) "Watch $formattedTitle" else "Unlock VIP",
                                                category = "HERO",
                                                actionHint = "OK • Open",
                                                shape = RoundedCornerShape(11.dp),
                                                scaleOnFocus = 1.04f
                                            )
                                    ) {
                                        Icon(
                                            imageVector = if (canPlay) Icons.Default.PlayArrow else Icons.Default.WorkspacePremium,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (canPlay) "Watch Now" else "Unlock VIP",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = { onToggleWatchLater(item.id) },
                                        border = BorderStroke(
                                            0.6.dp,
                                            when {
                                                isWatchListed -> Emerald500.copy(alpha = 0.6f)
                                                isDark -> Color.White.copy(alpha = 0.22f)
                                                else -> Color(0xFF09090B).copy(alpha = 0.16f)
                                            }
                                        ),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = when {
                                                isWatchListed -> Emerald500.copy(alpha = 0.16f)
                                                isDark -> Color.White.copy(alpha = 0.10f)
                                                else -> Color(0xFF09090B).copy(alpha = 0.06f)
                                            },
                                            contentColor = when {
                                                isWatchListed -> if (isDark) Color(0xFF6EE7B7) else Emerald600
                                                else -> titleColor
                                            }
                                        ),
                                        shape = RoundedCornerShape(11.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                                        modifier = Modifier
                                            .height(38.dp)
                                            .tvFocusTarget(
                                                label = if (isWatchListed) "Saved in Watchlist" else "Add to Watchlist",
                                                category = "HERO",
                                                actionHint = "OK • Toggle",
                                                shape = RoundedCornerShape(11.dp),
                                                scaleOnFocus = 1.04f
                                            )
                                    ) {
                                        Icon(
                                            imageVector = if (isWatchListed) Icons.Default.BookmarkAdded else Icons.Default.BookmarkAdd,
                                            contentDescription = if (isWatchListed) "Saved in Watchlist" else "Add to Watchlist",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }

                            // Crisp Floating Portrait Poster Card
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isDark) ObsidianSurface else Color.White,
                                border = BorderStroke(
                                    0.6.dp,
                                    if (isDark) Color.White.copy(alpha = 0.22f) else Color(0xFF09090B).copy(alpha = 0.12f)
                                ),
                                shadowElevation = 0.dp,
                                tonalElevation = 0.dp,
                                modifier = Modifier
                                    .width(if (isLandscape) 94.dp else 82.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onContentClick(item.id) }
                            ) {
                                AsyncImage(
                                    model = posterRequest,
                                    contentDescription = formattedTitle,
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }

        // Clickable Animated Pager Indicator Bars
        if (items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(items.size) { index ->
                    val isSelected = pagerState.currentPage == index
                    val indicatorWidth by animateDpAsState(
                        targetValue = if (isSelected) 24.dp else 8.dp,
                        animationSpec = tween(durationMillis = 220),
                        label = "heroIndicatorWidth"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(4.dp)
                            .width(indicatorWidth)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) Emerald500
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                            )
                            .clickable {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            }
                    )
                }
            }
        }
    }
}
