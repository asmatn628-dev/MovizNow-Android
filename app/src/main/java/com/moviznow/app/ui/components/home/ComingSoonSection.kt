package com.moviznow.app.ui.components.home

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.repository.TmdbItemExtraDetails
import com.moviznow.app.data.repository.TmdbRepository
import com.moviznow.app.data.repository.TmdbUpcomingItem
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.details.OttBadge
import com.moviznow.app.ui.components.details.PosterLightboxModal
import com.moviznow.app.ui.components.details.TrailerVideoPopupModal
import com.moviznow.app.ui.components.getQualityPillColors
import kotlinx.coroutines.launch

private fun normalizeClean(text: String): String {
    return text.lowercase()
        .replace(Regex("\\(\\d{4}\\)"), "")
        .replace(Regex("[^a-z0-9]"), "")
        .trim()
}

private fun isHdPrint(qualityName: String): Boolean {
    val q = qualityName.lowercase().trim()
    if (q.isBlank()) return false
    if (q.contains("cam") || q.contains("hdts") || q.contains("predvd") || q.contains("telesync") || q.contains("tc")) {
        return false
    }
    return q.contains("4k") || q.contains("1080p") || q.contains("720p") || q.contains("web-dl") || q.contains("bluray") || q.contains("hd")
}

private val CompactBubbleTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

private val RainbowBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFFFF0000), // #ff0000
        Color(0xFFEF4444), // #ef4444
        Color(0xFFF97316), // #f97316
        Color(0xFFFACC15), // #facc15
        Color(0xFF4ADE80), // #4ade80
        Color(0xFF06B6D4), // #06b6d4
        Color(0xFF3B82F6), // #3b82f6
        Color(0xFFA855F7)  // #a855f7
    )
)

private val OuterGradientBrush = Brush.linearGradient(
    colors = listOf(
        Color.Black,
        Color.White.copy(alpha = 0.20f)
    )
)

private val ComingSoonInnerShape = RoundedCornerShape(14.5.dp)
private val pillShape = RoundedCornerShape(50)

@Composable
fun ComingSoonSection(
    allContent: List<ContentItem>,
    isVisible: Boolean = true,
    onToggleVisibility: () -> Unit = {},
    onContentClick: (String) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var filterType by remember { mutableStateOf("all") } // "all", "movie", "tv"
    var isViewAllOpen by remember { mutableStateOf(false) }

    val tmdbRepository = remember { TmdbRepository() }
    var tmdbItems by remember { mutableStateOf<List<TmdbUpcomingItem>>(emptyList()) }
    var isLoadingTmdb by remember { mutableStateOf(true) }

    // Selected TMDB item for full-height details modal
    var selectedTmdbItem by remember { mutableStateOf<TmdbUpcomingItem?>(null) }
    var selectedItemExtras by remember { mutableStateOf<TmdbItemExtraDetails?>(null) }
    var isLoadingExtras by remember { mutableStateOf(false) }
    var activeTrailerKey by remember { mutableStateOf<String?>(null) }
    var activeTrailerTitle by remember { mutableStateOf("") }
    var loadingTrailerId by remember { mutableStateOf<Int?>(null) }

    // Lightbox state for clicking any image in the Coming Soon detail gallery
    var lightboxImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var lightboxInitialIndex by remember { mutableStateOf(0) }
    var isLightboxOpen by remember { mutableStateOf(false) }

    // Fetch live TMDB Coming Soon items using comingSoonService.ts algorithm + 6h cache
    LaunchedEffect(Unit) {
        isLoadingTmdb = true
        tmdbItems = tmdbRepository.fetchUpcomingCombined(context = context, filter = "all", forceRefresh = false)
        isLoadingTmdb = false
    }

    // Fetch extra details (trailer, gallery, OTT platform) when a TMDB item is clicked
    LaunchedEffect(selectedTmdbItem) {
        val item = selectedTmdbItem
        if (item != null) {
            isLoadingExtras = true
            selectedItemExtras = null
            selectedItemExtras = tmdbRepository.fetchItemExtraDetails(item.id, item.mediaType)
            isLoadingExtras = false
        }
    }

    // Direct Trailer Play helper matching UpcomingGrid.tsx handlePlayTrailer
    fun handlePlayTrailer(item: TmdbUpcomingItem) {
        if (loadingTrailerId != null) return
        coroutineScope.launch {
            loadingTrailerId = item.id
            val key = tmdbRepository.fetchTMDBTrailer(item.id, item.mediaType)
            loadingTrailerId = null
            if (!key.isNullOrBlank()) {
                activeTrailerTitle = "${item.title} - Official Trailer"
                activeTrailerKey = key
            } else {
                // Fallback to YouTube search query matching UpcomingGrid.tsx
                val searchUrl = "https://www.youtube.com/results?search_query=${Uri.encode("${item.title} trailer")}"
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)))
                } catch (_: Exception) {
                    Toast.makeText(context, "No official trailer available yet", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Build HD Library Map so items already available in HD in the catalog are excluded from Coming Soon
    val hdLibraryKeys = remember(allContent) {
        allContent.asSequence()
            .filter { item ->
                val status = item.status.lowercase()
                status != "coming_soon" && status != "upcoming" && !item.isUpcoming && isHdPrint(item.quality)
            }
            .map { normalizeClean(it.title) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    // Map of non-HD / existing library items by normalized title
    val catalogMatchMap = remember(allContent) {
        allContent.associateBy { normalizeClean(it.title) }
    }

    val filteredTmdbItems = remember(tmdbItems, filterType, hdLibraryKeys) {
        tmdbItems.filter { item ->
            val cleanTitle = normalizeClean(item.title)
            val alreadyInHd = cleanTitle.isNotBlank() && hdLibraryKeys.contains(cleanTitle)
            val matchesFilter = when (filterType) {
                "movie" -> item.mediaType == "movie"
                "tv", "series" -> item.mediaType == "tv"
                else -> true
            }
            !alreadyInHd && matchesFilter
        }
    }

    // Fallback to catalog items only if TMDB hasn't returned anything
    val fallbackCatalogItems = remember(allContent, filterType) {
        val explicit = allContent.filter {
            it.isUpcoming ||
                it.status.equals("coming_soon", ignoreCase = true) ||
                it.status.equals("upcoming", ignoreCase = true)
        }
        val pool = explicit.ifEmpty {
            allContent.sortedByDescending { it.year }.take(12)
        }
        pool.filter {
            when (filterType) {
                "movie" -> it.type.equals("movie", ignoreCase = true)
                "tv", "series" -> it.type.equals("series", ignoreCase = true)
                else -> true
            }
        }
    }

    if (!isLoadingTmdb && filteredTmdbItems.isEmpty() && fallbackCatalogItems.isEmpty()) return

    val totalCount = if (filteredTmdbItems.isNotEmpty()) filteredTmdbItems.size else fallbackCatalogItems.size
    val displayTmdbItems = remember(filteredTmdbItems) { filteredTmdbItems.take(5) }
    val pillShape = RoundedCornerShape(50)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF10B981).copy(alpha = 0.08f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    )
                )
            )
            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(vertical = 14.dp)
    ) {
        // Top Header Row: Title + Subtitle + Share + Refresh + View All + Collapse
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF10B981).copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(17.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = "Coming Soon",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Confirmed OTT & digital dates",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Share Button
                IconButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Check out the upcoming Movies & Series on MovizNow: https://moviznow.com/?collection=coming-soon")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Coming Soon"))
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share Coming Soon Link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // Refresh TMDB Data Button
                IconButton(
                    onClick = {
                        if (!isLoadingTmdb) {
                            coroutineScope.launch {
                                isLoadingTmdb = true
                                tmdbItems = tmdbRepository.fetchUpcomingCombined(
                                    context = context,
                                    filter = "all",
                                    forceRefresh = true
                                )
                                isLoadingTmdb = false
                                Toast.makeText(context, "Coming Soon updated from TMDB", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Coming Soon",
                        tint = if (isLoadingTmdb) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // View All + Collapse Button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (totalCount > 5) {
                    Box(
                        modifier = Modifier
                            .wrapContentSize()
                            .clip(pillShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant, pillShape)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), pillShape)
                            .clickable { isViewAllOpen = true }
                            .padding(horizontal = 10.dp, vertical = 4.5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "View All",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            style = CompactBubbleTextStyle
                        )
                    }
                }

                IconButton(
                    onClick = onToggleVisibility,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = if (isVisible) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isVisible) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Filter Tabs Row: All / Movies / TV Shows (Capsule Chip Bubbles)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                "all" to "All",
                "movie" to "Movies",
                "tv" to "TV Shows"
            ).forEach { (key, label) ->
                val selected = filterType == key
                Box(
                    modifier = Modifier
                        .wrapContentSize()
                        .clip(pillShape)
                        .background(
                            if (selected) Color(0xFF10B981) else MaterialTheme.colorScheme.surfaceVariant,
                            pillShape
                        )
                        .clickable {
                            filterType = key
                            if (!isVisible) onToggleVisibility()
                        }
                        .padding(horizontal = 13.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = CompactBubbleTextStyle
                    )
                }
            }
        }

        if (isVisible) {
            Column {
                Spacer(modifier = Modifier.height(4.dp))

                if (isLoadingTmdb && tmdbItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF10B981),
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                } else if (displayTmdbItems.isNotEmpty()) {
                    LazyRow(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = displayTmdbItems,
                            key = { "${it.mediaType}_${it.id}" },
                            contentType = { "tmdb_upcoming_card" }
                        ) { item ->
                            val matchedCatalog = catalogMatchMap[normalizeClean(item.title)]
                            TmdbComingSoonCard(
                                item = item,
                                catalogPrintLabel = matchedCatalog?.quality?.takeIf { it.isNotBlank() && !isHdPrint(it) },
                                catalogPrintColor = matchedCatalog?.qualityColor.orEmpty(),
                                isLoadingTrailer = loadingTrailerId == item.id,
                                onClick = { selectedTmdbItem = item },
                                onPlayTrailer = { handlePlayTrailer(item) }
                            )
                        }

                        if (filteredTmdbItems.size > 5) {
                            item(key = "coming_soon_view_all_card", contentType = "view_all_card") {
                                ComingSoonViewAllCard(
                                    totalCount = filteredTmdbItems.size,
                                    onClick = { isViewAllOpen = true }
                                )
                            }
                        }
                    }
                } else {
                    LazyRow(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = fallbackCatalogItems.take(5),
                            key = { it.id },
                            contentType = { "fallback_upcoming_card" }
                        ) { item ->
                            ComingSoonCard(
                                content = item,
                                onClick = { onContentClick(item.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Full-Screen "View All" Coming Soon Modal (matching UpcomingGrid.tsx & ComingSoonSection.tsx)
    AnimatedModalDialog(
        visible = isViewAllOpen,
        onDismissRequest = { isViewAllOpen = false },
        style = ModalAnimationStyle.FULLSCREEN,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Modal Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "Coming Soon & Digital Releases",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Confirmed OTT and digital streaming dates",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        IconButton(
                            onClick = { isViewAllOpen = false },
                            modifier = Modifier
                                .size(34.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close View All",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Filter Tabs inside View All Modal
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("all" to "All", "movie" to "Movies", "tv" to "TV Shows").forEach { (key, label) ->
                            val selected = filterType == key
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(
                                        if (selected) Color(0xFF10B981) else MaterialTheme.colorScheme.surfaceVariant,
                                        pillShape
                                    )
                                    .clickable { filterType = key }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    style = CompactBubbleTextStyle
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 145.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = filteredTmdbItems,
                            key = { "${it.mediaType}_${it.id}" },
                            contentType = { "tmdb_upcoming_grid_card" }
                        ) { item ->
                            val matchedCatalog = catalogMatchMap[normalizeClean(item.title)]
                            TmdbComingSoonCard(
                                item = item,
                                catalogPrintLabel = matchedCatalog?.quality?.takeIf { it.isNotBlank() && !isHdPrint(it) },
                                catalogPrintColor = matchedCatalog?.qualityColor.orEmpty(),
                                isLoadingTrailer = loadingTrailerId == item.id,
                                onClick = { selectedTmdbItem = item },
                                onPlayTrailer = { handlePlayTrailer(item) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

    // Full-Height Centered TMDB Coming Soon Details Modal
    var cachedSelectedTmdbItem by remember { mutableStateOf(selectedTmdbItem) }
    if (selectedTmdbItem != null) {
        cachedSelectedTmdbItem = selectedTmdbItem
    }
    val currentSelected = selectedTmdbItem ?: cachedSelectedTmdbItem
    AnimatedModalDialog(
        visible = selectedTmdbItem != null,
        onDismissRequest = { selectedTmdbItem = null },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        if (currentSelected != null) {
            val galleryList = remember(currentSelected, selectedItemExtras) {
                val urls = selectedItemExtras?.galleryUrls.orEmpty()
                if (urls.isNotEmpty()) {
                    urls
                } else {
                    listOfNotNull(
                        currentSelected.posterUrl.takeIf { it.isNotBlank() },
                        currentSelected.backdropUrl.takeIf { it.isNotBlank() }
                    ).distinct()
                }
            }
            val matchedCatalogItem = catalogMatchMap[normalizeClean(currentSelected.title)]

            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxHeight(0.88f)
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 8.dp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        // Top Full-Size Portrait Gallery Carousel (Click any image to open Full-Screen Lightbox)
                        if (galleryList.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF09090B))
                                    .padding(vertical = 14.dp)
                            ) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    itemsIndexed(galleryList) { index, imgUrl ->
                                        Box(
                                            modifier = Modifier
                                                .height(290.dp)
                                                .width(195.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp))
                                                .clickable {
                                                    lightboxImages = galleryList
                                                    lightboxInitialIndex = index
                                                    isLightboxOpen = true
                                                }
                                        ) {
                                            AsyncImage(
                                                model = imgUrl,
                                                contentDescription = "${currentSelected.title} gallery ${index + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            // Enlarge indicator badge
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(8.dp)
                                                    .wrapContentSize()
                                                    .clip(pillShape)
                                                    .background(Color.Black.copy(alpha = 0.7f), pillShape)
                                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Row(
                                                    modifier = Modifier.wrapContentSize(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Fullscreen,
                                                        contentDescription = "View Fullscreen",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "${index + 1}/${galleryList.size}",
                                                        color = Color.White,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        style = CompactBubbleTextStyle
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Details Content Section
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Badges Row (Media Type, Release Date, Rating, OTT Platform - all perfect capsule chip bubbles)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val typeColor = if (currentSelected.mediaType == "movie") Color(0xFF2563EB) else Color(0xFF9333EA)
                                Box(
                                    modifier = Modifier
                                        .wrapContentSize()
                                        .clip(pillShape)
                                        .background(typeColor, pillShape)
                                        .padding(horizontal = 8.5.dp, vertical = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (currentSelected.mediaType == "movie") "MOVIE" else "SERIES",
                                        color = Color.White,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        style = CompactBubbleTextStyle
                                    )
                                }

                                if (currentSelected.releaseDate.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .wrapContentSize()
                                            .clip(pillShape)
                                            .background(Color(0xFF10B981).copy(alpha = 0.14f), pillShape)
                                            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.4f), pillShape)
                                            .padding(horizontal = 8.5.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            modifier = Modifier.wrapContentSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CalendarMonth,
                                                contentDescription = null,
                                                tint = Color(0xFF10B981),
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = currentSelected.releaseDate,
                                                color = Color(0xFF10B981),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                style = CompactBubbleTextStyle
                                            )
                                        }
                                    }
                                }

                                if (currentSelected.rating > 0.0) {
                                    Box(
                                        modifier = Modifier
                                            .wrapContentSize()
                                            .clip(pillShape)
                                            .background(Color(0xFFF59E0B).copy(alpha = 0.15f), pillShape)
                                            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f), pillShape)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            modifier = Modifier.wrapContentSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Star,
                                                contentDescription = null,
                                                tint = Color(0xFFF59E0B),
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = String.format(java.util.Locale.US, "%.1f", currentSelected.rating),
                                                color = Color(0xFFF59E0B),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                style = CompactBubbleTextStyle
                                            )
                                        }
                                    }
                                }

                                selectedItemExtras?.ottPlatform?.takeIf { it.isNotBlank() }?.let { ott ->
                                    OttBadge(
                                        platform = ott,
                                        isSmall = false,
                                        showName = true,
                                        showIcon = false
                                    )
                                }
                            }

                            // Title
                            Text(
                                text = currentSelected.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 26.sp
                            )

                            // Genres Row (Capsule Chip Bubbles)
                            if (currentSelected.genreNames.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    currentSelected.genreNames.forEach { genre ->
                                        Box(
                                            modifier = Modifier
                                                .wrapContentSize()
                                                .clip(pillShape)
                                                .background(MaterialTheme.colorScheme.surfaceVariant, pillShape)
                                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), pillShape)
                                                .padding(horizontal = 10.dp, vertical = 3.5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = genre.trim(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                style = CompactBubbleTextStyle
                                            )
                                        }
                                    }
                                }
                            }

                            // Non-HD Available Print Notice (if in library as CAM/HDTS)
                            if (matchedCatalogItem != null) {
                                Surface(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedTmdbItem = null
                                            isViewAllOpen = false
                                            onContentClick(matchedCatalogItem.id)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Available now in ${matchedCatalogItem.quality.ifBlank { "Early Print" }}",
                                                color = Color(0xFFF59E0B),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Waiting for HD release • Tap to open current print",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = Color(0xFFF59E0B)
                                        )
                                    }
                                }
                            }

                            // Action Buttons: Watch Trailer + View Full Gallery
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val trailerKey = selectedItemExtras?.trailerYoutubeKey
                                Button(
                                    onClick = {
                                        if (!trailerKey.isNullOrBlank()) {
                                            activeTrailerTitle = "${currentSelected.title} - Official Trailer"
                                            activeTrailerKey = trailerKey
                                        } else if (!isLoadingExtras) {
                                            handlePlayTrailer(currentSelected)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF10B981),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                ) {
                                    if (isLoadingExtras) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Loading...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Watch Trailer",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                if (galleryList.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            lightboxImages = galleryList
                                            lightboxInitialIndex = 0
                                            isLightboxOpen = true
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoLibrary,
                                            contentDescription = "Open Fullscreen Gallery",
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Gallery (${galleryList.size})",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            // Overview / Synopsis
                            Text(
                                text = "Synopsis",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = currentSelected.overview.ifBlank { "No official synopsis available yet for this upcoming release." },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }

                    // Floating Close Button at Top Right
                    IconButton(
                        onClick = { selectedTmdbItem = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Details",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    // Full-Screen Gallery Lightbox when clicking any image in Coming Soon
    PosterLightboxModal(
        visible = isLightboxOpen && lightboxImages.isNotEmpty(),
        images = lightboxImages,
        initialIndex = lightboxInitialIndex,
        title = currentSelected?.title ?: "Gallery",
        onDismiss = { isLightboxOpen = false }
    )

    // Trailer Player Modal
    val ytUrl = activeTrailerKey?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
    TrailerVideoPopupModal(
        isOpen = activeTrailerKey != null,
        trailerUrl = ytUrl,
        title = activeTrailerTitle.ifBlank { "${currentSelected?.title ?: "Upcoming"} - Official Trailer" },
        onClose = { activeTrailerKey = null },
        onOpenYouTube = {
            if (ytUrl.isNotBlank()) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                } catch (_: Exception) {}
            }
        }
    )
}

@Composable
private fun TmdbComingSoonCard(
    item: TmdbUpcomingItem,
    catalogPrintLabel: String? = null,
    catalogPrintColor: String = "",
    isLoadingTrailer: Boolean = false,
    onClick: () -> Unit,
    onPlayTrailer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageRequest = remember(item.posterUrl) {
        if (item.posterUrl.isBlank()) null
        else buildPosterImageRequest(context, item.posterUrl, isSmall = false)
    }
    val surfaceColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier
            .width(142.dp)
            .drawWithCache {
                val outerCorner = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                val rainbowCorner = CornerRadius(15.5.dp.toPx(), 15.5.dp.toPx())
                val innerCorner = CornerRadius(14.5.dp.toPx(), 14.5.dp.toPx())
                val inset1 = 0.5.dp.toPx()
                val inset2 = 1.5.dp.toPx()
                val inset3 = 2.dp.toPx()
                onDrawBehind {
                    drawRoundRect(brush = OuterGradientBrush, cornerRadius = outerCorner)
                    drawRoundRect(
                        brush = RainbowBrush,
                        topLeft = Offset(inset1, inset1),
                        size = Size(size.width - inset1 * 2f, size.height - inset1 * 2f),
                        cornerRadius = rainbowCorner
                    )
                    drawRoundRect(
                        color = Color.Black,
                        topLeft = Offset(inset2, inset2),
                        size = Size(size.width - inset2 * 2f, size.height - inset2 * 2f),
                        cornerRadius = innerCorner
                    )
                    drawRoundRect(
                        color = surfaceColor,
                        topLeft = Offset(inset3, inset3),
                        size = Size(size.width - inset3 * 2f, size.height - inset3 * 2f),
                        cornerRadius = innerCorner
                    )
                }
            }
            .padding(2.dp)
            .clip(ComingSoonInnerShape)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // 2:3 Aspect Ratio Poster matching UpcomingGrid.tsx
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            // Release Date Pill at Top-Left matching UpcomingGrid.tsx
            if (item.releaseDate.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .wrapContentSize()
                        .background(Color.Black.copy(alpha = 0.78f), pillShape)
                        .border(0.8.dp, Color(0xFF10B981).copy(alpha = 0.45f), pillShape)
                        .padding(horizontal = 6.5.dp, vertical = 2.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.releaseDate,
                        color = Color(0xFF34D399),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        style = CompactBubbleTextStyle
                    )
                }
            }

            // Top-Right Stack: Type Chip Bubble + Optional Early Print Quality Bubble
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.5.dp),
                horizontalAlignment = Alignment.End
            ) {
                val typeBg = if (item.mediaType == "movie") Color(0xFF2563EB) else Color(0xFF9333EA)
                Box(
                    modifier = Modifier
                        .wrapContentSize()
                        .background(typeBg, pillShape)
                        .border(0.5.dp, Color.White.copy(alpha = 0.25f), pillShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (item.mediaType == "movie") "MOVIE" else "SERIES",
                        color = Color.White,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        style = CompactBubbleTextStyle
                    )
                }

                if (!catalogPrintLabel.isNullOrBlank()) {
                    val (qBg, qText) = remember(catalogPrintLabel, catalogPrintColor) {
                        getQualityPillColors(catalogPrintLabel, catalogPrintColor)
                    }
                    Box(
                        modifier = Modifier
                            .wrapContentSize()
                            .background(qBg, pillShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = catalogPrintLabel.trim(),
                            color = qText,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            style = CompactBubbleTextStyle
                        )
                    }
                }
            }

            // Play Trailer Floating Button at Bottom-Right of Poster
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF10B981).copy(alpha = 0.92f))
                    .clickable { onPlayTrailer() },
                contentAlignment = Alignment.Center
            ) {
                if (isLoadingTrailer) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Watch Trailer",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Info Footer matching UpcomingGrid.tsx (Title + Genre & VoteAverage Row)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.genreNames.firstOrNull() ?: if (item.mediaType == "movie") "Movie" else "Series",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (item.rating > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFEAB308),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = String.format(java.util.Locale.US, "%.1f", item.rating),
                            color = Color(0xFFEAB308),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
}

@Composable
private fun ComingSoonViewAllCard(
    totalCount: Int,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(136.dp)
            .height(248.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF10B981).copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "View All Upcoming",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "View All",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Upcoming Titles",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ComingSoonCard(
    content: ContentItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val imageRequest = remember(content.posterUrl) {
        buildPosterImageRequest(context, content.posterUrl, isSmall = false)
    }
    val surfaceColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = Modifier
            .width(142.dp)
            .drawWithCache {
                val outerCorner = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                val rainbowCorner = CornerRadius(15.5.dp.toPx(), 15.5.dp.toPx())
                val innerCorner = CornerRadius(14.5.dp.toPx(), 14.5.dp.toPx())
                val inset1 = 0.5.dp.toPx()
                val inset2 = 1.5.dp.toPx()
                val inset3 = 2.dp.toPx()
                onDrawBehind {
                    drawRoundRect(brush = OuterGradientBrush, cornerRadius = outerCorner)
                    drawRoundRect(
                        brush = RainbowBrush,
                        topLeft = Offset(inset1, inset1),
                        size = Size(size.width - inset1 * 2f, size.height - inset1 * 2f),
                        cornerRadius = rainbowCorner
                    )
                    drawRoundRect(
                        color = Color.Black,
                        topLeft = Offset(inset2, inset2),
                        size = Size(size.width - inset2 * 2f, size.height - inset2 * 2f),
                        cornerRadius = innerCorner
                    )
                    drawRoundRect(
                        color = surfaceColor,
                        topLeft = Offset(inset3, inset3),
                        size = Size(size.width - inset3 * 2f, size.height - inset3 * 2f),
                        cornerRadius = innerCorner
                    )
                }
            }
            .padding(2.dp)
            .clip(ComingSoonInnerShape)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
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
                modifier = Modifier.fillMaxSize()
            )

            val typeBg = if (content.type.equals("movie", ignoreCase = true)) Color(0xFF2563EB) else Color(0xFF9333EA)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .wrapContentSize()
                    .background(typeBg, pillShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (content.type.equals("movie", ignoreCase = true)) "MOVIE" else "SERIES",
                    color = Color.White,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    style = CompactBubbleTextStyle
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .wrapContentSize()
                    .background(Color.Black.copy(alpha = 0.78f), pillShape)
                    .border(0.8.dp, Color(0xFF10B981).copy(alpha = 0.45f), pillShape)
                    .padding(horizontal = 6.5.dp, vertical = 2.5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = content.releaseDate.ifBlank { "COMING SOON" },
                    color = Color(0xFF34D399),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    style = CompactBubbleTextStyle
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = content.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${content.year} • ${content.genres.firstOrNull() ?: "Upcoming"}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
}
