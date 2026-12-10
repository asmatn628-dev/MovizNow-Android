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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.graphics.drawscope.Stroke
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
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.repository.TmdbItemExtraDetails
import com.moviznow.app.data.repository.TmdbRepository
import com.moviznow.app.data.repository.TmdbUpcomingItem
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import com.moviznow.app.ui.components.QualityPill
import com.moviznow.app.ui.components.ResponsiveCardLayout
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.rememberResponsiveCardLayout
import com.moviznow.app.ui.components.details.OttBadge
import com.moviznow.app.ui.components.details.PosterLightboxModal
import com.moviznow.app.ui.components.details.TrailerVideoPopupModal
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

@Immutable
data class ComingSoonLibraryMatchInfo(
    val year: Int,
    val sequelTag: String?
)

@Immutable
data class ComingSoonLibraryIndex(
    val hdLibraryMap: Map<String, List<ComingSoonLibraryMatchInfo>> = emptyMap(),
    val catalogMatchMap: Map<String, ContentItem> = emptyMap()
)

fun buildComingSoonLibraryIndex(allContent: List<ContentItem>): ComingSoonLibraryIndex {
    val hdMap = HashMap<String, MutableList<ComingSoonLibraryMatchInfo>>()
    val matchMap = HashMap<String, ContentItem>()

    fun addHdTitle(title: String, year: Int) {
        val clean = normalizeClean(title)
        if (clean.isBlank()) return
        val info = ComingSoonLibraryMatchInfo(year = year, sequelTag = extractSequelTag(title))
        hdMap.getOrPut(clean) { mutableListOf() }.add(info)
    }

    for (c in allContent) {
        val hasLinks = hasContentLinks(c)
        if (hasLinks && isContentHdPrint(c)) {
            if (c.title.isNotBlank()) addHdTitle(c.title, c.year)
            if (c.secondTitle.isNotBlank()) addHdTitle(c.secondTitle, c.year)
        }

        if (c.status.equals("coming_soon", ignoreCase = true) ||
            c.status.equals("upcoming", ignoreCase = true) ||
            c.isUpcoming
        ) continue

        if (c.title.isNotBlank()) {
            val cleanTitle = normalizeClean(c.title)
            if (cleanTitle.isNotBlank() && !matchMap.containsKey(cleanTitle)) {
                matchMap[cleanTitle] = c
            }
        }
        if (c.secondTitle.isNotBlank()) {
            val cleanSecond = normalizeClean(c.secondTitle)
            if (cleanSecond.isNotBlank() && !matchMap.containsKey(cleanSecond)) {
                matchMap[cleanSecond] = c
            }
        }
    }

    return ComingSoonLibraryIndex(
        hdLibraryMap = hdMap,
        catalogMatchMap = matchMap
    )
}

private val PART_ONE_REGEX = Regex("""\bpart\s*one\b""", RegexOption.IGNORE_CASE)
private val PART_TWO_REGEX = Regex("""\bpart\s*two\b""", RegexOption.IGNORE_CASE)
private val PART_THREE_REGEX = Regex("""\bpart\s*three\b""", RegexOption.IGNORE_CASE)
private val PART_FOUR_REGEX = Regex("""\bpart\s*four\b""", RegexOption.IGNORE_CASE)
private val PART_FIVE_REGEX = Regex("""\bpart\s*five\b""", RegexOption.IGNORE_CASE)
private val CHAPTER_ONE_REGEX = Regex("""\bchapter\s*one\b""", RegexOption.IGNORE_CASE)
private val CHAPTER_TWO_REGEX = Regex("""\bchapter\s*two\b""", RegexOption.IGNORE_CASE)
private val CHAPTER_THREE_REGEX = Regex("""\bchapter\s*three\b""", RegexOption.IGNORE_CASE)
private val CHAPTER_FOUR_REGEX = Regex("""\bchapter\s*four\b""", RegexOption.IGNORE_CASE)
private val CHAPTER_FIVE_REGEX = Regex("""\bchapter\s*five\b""", RegexOption.IGNORE_CASE)
private val ROMAN_8_REGEX = Regex("""\b(viii|8th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_7_REGEX = Regex("""\b(vii|7th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_6_REGEX = Regex("""\b(vi|6th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_4_REGEX = Regex("""\b(iv|4th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_5_REGEX = Regex("""\b(v|5th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_3_REGEX = Regex("""\b(iii|3rd)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_2_REGEX = Regex("""\b(ii|2nd)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_9_REGEX = Regex("""\b(ix|9th)\b""", RegexOption.IGNORE_CASE)
private val ROMAN_10_REGEX = Regex("""\b(x|10th)\b""", RegexOption.IGNORE_CASE)
private val SEQUEL_PART_REGEX = Regex("""\b(?:part|chapter|volume|vol)\s*(\d+)\b""", RegexOption.IGNORE_CASE)
private val SEQUEL_NUM_REGEX = Regex("""\b(\d+)\b""")
private val ARTICLE_REGEX = Regex("""\b(a|an|the)\b""", RegexOption.IGNORE_CASE)
private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]""")

private fun isHdPrint(str: String?): Boolean {
    if (str.isNullOrBlank()) return false
    val s = str.lowercase(Locale.US)
    val isHd = s.contains("web-dl") ||
        s.contains("webdl") ||
        s.contains("hdrip") ||
        s.contains("bluray") ||
        s.contains("blu-ray") ||
        s.contains("webrip") ||
        s.contains("brrip") ||
        s.contains("1080p") ||
        s.contains("2160p") ||
        s.contains("4k")
    val isLow = s.contains("cam") ||
        s.contains("hdcam") ||
        s.contains("predvd") ||
        s.contains("telesync") ||
        s.contains("hdts") ||
        s.contains("hdtc")
    return isHd && !isLow
}

private fun normalizeNumerals(str: String): String {
    return str.lowercase(Locale.US)
        .replace(PART_ONE_REGEX, "part 1")
        .replace(PART_TWO_REGEX, "part 2")
        .replace(PART_THREE_REGEX, "part 3")
        .replace(PART_FOUR_REGEX, "part 4")
        .replace(PART_FIVE_REGEX, "part 5")
        .replace(CHAPTER_ONE_REGEX, "chapter 1")
        .replace(CHAPTER_TWO_REGEX, "chapter 2")
        .replace(CHAPTER_THREE_REGEX, "chapter 3")
        .replace(CHAPTER_FOUR_REGEX, "chapter 4")
        .replace(CHAPTER_FIVE_REGEX, "chapter 5")
        .replace(ROMAN_8_REGEX, "8")
        .replace(ROMAN_7_REGEX, "7")
        .replace(ROMAN_6_REGEX, "6")
        .replace(ROMAN_4_REGEX, "4")
        .replace(ROMAN_5_REGEX, "5")
        .replace(ROMAN_3_REGEX, "3")
        .replace(ROMAN_2_REGEX, "2")
        .replace(ROMAN_9_REGEX, "9")
        .replace(ROMAN_10_REGEX, "10")
}

private fun extractSequelTag(str: String): String? {
    val norm = normalizeNumerals(str)
    val partMatch = SEQUEL_PART_REGEX.find(norm)
    if (partMatch != null) return "part${partMatch.groupValues[1]}"
    val numMatch = SEQUEL_NUM_REGEX.find(norm)
    if (numMatch != null) {
        val raw = numMatch.groupValues[1]
        val parsed = raw.toIntOrNull()
        if (raw.length < 4 || (parsed != null && parsed < 1900)) {
            return raw
        }
    }
    return null
}

private fun normalizeClean(str: String): String {
    return normalizeNumerals(str)
        .lowercase(Locale.US)
        .replace("&", " and ")
        .replace(ARTICLE_REGEX, " ")
        .replace(NON_ALNUM_REGEX, "")
}

private fun hasContentLinks(item: ContentItem): Boolean {
    if (item.movieLinks.any { it.url.isNotBlank() }) return true
    return item.seasons.any { season ->
        season.seasonZipLinks.any { it.url.isNotBlank() } ||
            season.seasonMkvLinks.any { it.url.isNotBlank() } ||
            season.episodes.any { ep -> ep.links.any { it.url.isNotBlank() } }
    }
}

private fun isContentHdPrint(item: ContentItem): Boolean {
    if (isHdPrint(item.quality)) return true
    if (item.movieLinks.any { isHdPrint(it.name) }) return true
    return item.seasons.any { season ->
        season.seasonZipLinks.any { isHdPrint(it.name) } ||
            season.seasonMkvLinks.any { isHdPrint(it.name) } ||
            season.episodes.any { ep -> ep.links.any { isHdPrint(it.name) } }
    }
}

private fun getDaysUntilRelease(dateStr: String): String? {
    if (dateStr.isBlank()) return null
    return try {
        val clean = dateStr.trim().substringBefore('T')
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val targetDate = sdf.parse(clean) ?: return null
        val todayStr = sdf.format(Date())
        val todayDate = sdf.parse(todayStr) ?: return null
        val diffDays = ((targetDate.time - todayDate.time) / (1000L * 60L * 60L * 24L)).toInt()
        when {
            diffDays > 1 -> "$diffDays days left"
            diffDays == 1 -> "Tomorrow"
            diffDays == 0 -> "Releasing Today"
            else -> null
        }
    } catch (_: Exception) {
        null
    }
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

private val ComingSoonInnerShape = RoundedCornerShape(14.5.dp)
private val pillShape = RoundedCornerShape(50)

@Composable
fun ComingSoonSection(
    allContent: List<ContentItem>,
    isVisible: Boolean = true,
    onToggleVisibility: () -> Unit = {},
    onContentClick: (String) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    filterType: String = "all",
    onFilterTypeChange: (String) -> Unit = {},
    tmdbItems: List<TmdbUpcomingItem> = emptyList(),
    isLoadingTmdb: Boolean = false,
    tmdbError: String? = null,
    libraryIndex: ComingSoonLibraryIndex? = null,
    onRefreshTmdb: () -> Unit = {},
    onUpdateTmdbItemOtt: (Int, String, String) -> Unit = { _, _, _ -> },
    responsiveLayout: ResponsiveCardLayout = rememberResponsiveCardLayout(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isViewAllOpen by remember { mutableStateOf(false) }

    val tmdbRepository = remember { TmdbRepository() }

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

    // Fetch extra details (trailer, gallery, OTT platform) when a TMDB item is clicked
    LaunchedEffect(selectedTmdbItem?.id, selectedTmdbItem?.mediaType) {
        val item = selectedTmdbItem
        if (item != null) {
            isLoadingExtras = true
            selectedItemExtras = null
            val extras = tmdbRepository.fetchItemExtraDetails(item.id, item.mediaType)
            selectedItemExtras = extras
            if (!extras.ottPlatform.isNullOrBlank()) {
                onUpdateTmdbItemOtt(item.id, item.mediaType, extras.ottPlatform)
                selectedTmdbItem = selectedTmdbItem?.let { current ->
                    if (current.id == item.id && current.mediaType == item.mediaType) {
                        current.copy(ottPlatform = extras.ottPlatform)
                    } else current
                }
            }
            isLoadingExtras = false
        }
    }

    // Direct Trailer Play helper matching ComingSoonSection.tsx handlePlayTrailer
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
                val typeLabel = if (item.mediaType == "tv") "Series" else "Movie"
                val searchUrl = "https://www.youtube.com/results?search_query=${Uri.encode("${item.title} $typeLabel official trailer")}"
                if (!com.moviznow.app.util.ExternalAppLauncher.openYouTube(context, searchUrl)) {
                    Toast.makeText(context, "No official trailer available yet", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val effectiveIndex = libraryIndex ?: remember(allContent) {
        buildComingSoonLibraryIndex(allContent)
    }
    val hdLibraryMap = effectiveIndex.hdLibraryMap
    val catalogMatchMap = effectiveIndex.catalogMatchMap

    fun findCatalogMatch(item: TmdbUpcomingItem): ContentItem? {
        val titles = listOf(item.title, item.originalTitle).filter { it.isNotBlank() }
        val itemYear = item.releaseDate.substringBefore('-').toIntOrNull()
        for (t in titles) {
            val clean = normalizeClean(t)
            val candidate = catalogMatchMap[clean] ?: continue
            val itemTag = extractSequelTag(t)
            val candTag = extractSequelTag(candidate.title)
            if (itemTag != candTag && (itemTag != null || candTag != null)) continue
            if (candidate.year > 1900 && itemYear != null && abs(candidate.year - itemYear) > 1) continue
            return candidate
        }
        return null
    }

    // Filter out items already available in HD print in our library (exact parity with Web ComingSoonSection.tsx)
    val filteredTmdbItems = remember(tmdbItems, filterType, hdLibraryMap) {
        tmdbItems.filter { item ->
            val matchesFilter = when (filterType) {
                "movie" -> item.mediaType == "movie"
                "tv", "series" -> item.mediaType == "tv"
                else -> true
            }
            if (!matchesFilter) return@filter false
            if (hdLibraryMap.isEmpty()) return@filter true

            val titlesToCheck = listOf(item.title, item.originalTitle).filter { it.isNotBlank() }
            val itemYear = item.releaseDate.substringBefore('-').toIntOrNull()
            for (t in titlesToCheck) {
                val clean = normalizeClean(t)
                val matches = if (clean.isNotBlank()) hdLibraryMap[clean] else null
                if (!matches.isNullOrEmpty()) {
                    val itemTag = extractSequelTag(t)
                    val isTrueMatch = matches.any { m ->
                        if (itemTag != m.sequelTag && (itemTag != null || m.sequelTag != null)) {
                            return@any false
                        }
                        if (m.year > 1900 && itemYear != null && abs(m.year - itemYear) > 1) {
                            return@any false
                        }
                        true
                    }
                    if (isTrueMatch) return@filter false
                }
            }
            true
        }
    }

    val totalCount = filteredTmdbItems.size
    val displayTmdbItems = remember(filteredTmdbItems) { filteredTmdbItems.take(5) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF10B981).copy(alpha = 0.08f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .border(0.6.dp, Color(0xFF10B981).copy(alpha = 0.28f), RoundedCornerShape(20.dp))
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
                    modifier = Modifier
                        .size(28.dp)
                        .tvFocusTarget(
                            label = "Share Coming Soon",
                            category = "BUTTON",
                            actionHint = "OK • Share",
                            shape = CircleShape,
                            scaleOnFocus = 1.15f
                        )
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
                            onRefreshTmdb()
                        }
                    },
                    modifier = Modifier
                        .size(28.dp)
                        .tvFocusTarget(
                            label = "Refresh Coming Soon",
                            category = "ACTION",
                            actionHint = "OK • Refresh",
                            shape = CircleShape,
                            scaleOnFocus = 1.15f
                        )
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
                            .tvFocusTarget(
                                label = "View All Coming Soon ($totalCount)",
                                category = "COLLECTION",
                                actionHint = "OK • View All",
                                shape = pillShape,
                                scaleOnFocus = 1.08f
                            )
                            .clip(pillShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant, pillShape)
                            .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), pillShape)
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
                        .tvFocusTarget(
                            label = if (isVisible) "Collapse Coming Soon" else "Expand Coming Soon",
                            category = "BUTTON",
                            actionHint = if (isVisible) "OK • Hide" else "OK • Show",
                            shape = RoundedCornerShape(8.dp),
                            scaleOnFocus = 1.12f
                        )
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
                        .tvFocusTarget(
                            label = "Coming Soon • $label",
                            category = "TAB",
                            actionHint = if (selected) "SELECTED" else "OK • Filter",
                            shape = pillShape,
                            scaleOnFocus = 1.08f
                        )
                        .clip(pillShape)
                        .background(
                            if (selected) Color(0xFF10B981) else MaterialTheme.colorScheme.surfaceVariant,
                            pillShape
                        )
                        .clickable {
                            onFilterTypeChange(key)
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

                if (isLoadingTmdb && displayTmdbItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(262.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF10B981),
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                } else if (tmdbError != null && displayTmdbItems.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = tmdbError ?: "Failed to fetch upcoming titles from TMDB.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = {
                                if (!isLoadingTmdb) {
                                    onRefreshTmdb()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.6.dp, Color(0xFF10B981).copy(alpha = 0.45f)),
                            modifier = Modifier.tvFocusTarget(
                                label = "Try Again",
                                category = "BUTTON",
                                actionHint = "OK • Retry",
                                shape = RoundedCornerShape(10.dp)
                            )
                        ) {
                            Text(
                                text = "Try Again",
                                color = Color(0xFF10B981),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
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
                            val matchedCatalog = remember(item.id, item.mediaType, catalogMatchMap) {
                                findCatalogMatch(item)
                            }
                            TmdbComingSoonCard(
                                item = item,
                                catalogPrintLabel = matchedCatalog?.quality?.takeIf { it.isNotBlank() && !isHdPrint(it) },
                                catalogPrintColor = matchedCatalog?.qualityColor.orEmpty(),
                                isLoadingTrailer = loadingTrailerId == item.id,
                                onClick = { selectedTmdbItem = item },
                                onPlayTrailer = { handlePlayTrailer(item) },
                                responsiveLayout = responsiveLayout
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
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "All upcoming digital titles in this category are already available in HD print in our library!",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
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
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val closeViewAllRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { closeViewAllRequester.requestFocus() } catch (_: Exception) {}
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(if (isLandscape) 8.dp else 12.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Modal Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = if (isLandscape) 10.dp else 14.dp),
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
                                .focusRequester(closeViewAllRequester)
                                .tvFocusTarget(
                                    label = "Close View All",
                                    category = "BUTTON",
                                    actionHint = "OK • Close",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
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
                                    .tvFocusTarget(
                                        label = "Coming Soon • $label",
                                        category = "TAB",
                                        actionHint = if (selected) "SELECTED" else "OK • Filter",
                                        shape = pillShape,
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(pillShape)
                                    .background(
                                        if (selected) Color(0xFF10B981) else MaterialTheme.colorScheme.surfaceVariant,
                                        pillShape
                                    )
                                    .clickable { onFilterTypeChange(key) }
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

                    if (isLoadingTmdb && filteredTmdbItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF10B981),
                                modifier = Modifier.size(32.dp),
                                strokeWidth = 3.dp
                            )
                        }
                    } else if (filteredTmdbItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tmdbError ?: "All upcoming digital titles in this category are already available in HD print in our library!",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        val viewAllGridState = rememberLazyGridState()
                        LazyVerticalGrid(
                            state = viewAllGridState,
                            columns = GridCells.Fixed(responsiveLayout.columnsPerRow),
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f)
                                .remoteStepScroll(viewAllGridState),
                            contentPadding = PaddingValues(if (isLandscape) 12.dp else 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = filteredTmdbItems,
                                key = { "${it.mediaType}_${it.id}" },
                                contentType = { "tmdb_upcoming_grid_card" }
                            ) { item ->
                                val matchedCatalog = remember(item.id, item.mediaType, catalogMatchMap) {
                                    findCatalogMatch(item)
                                }
                                TmdbComingSoonCard(
                                    item = item,
                                    catalogPrintLabel = matchedCatalog?.quality?.takeIf { it.isNotBlank() && !isHdPrint(it) },
                                    catalogPrintColor = matchedCatalog?.qualityColor.orEmpty(),
                                    isLoadingTrailer = loadingTrailerId == item.id,
                                    onClick = { selectedTmdbItem = item },
                                    onPlayTrailer = { handlePlayTrailer(item) },
                                    responsiveLayout = responsiveLayout,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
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
            val matchedCatalogItem = remember(currentSelected, allContent) {
                findCatalogMatch(currentSelected)?.takeIf { !isContentHdPrint(it) }
            }

            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp
            val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
            val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.11f).coerceIn(38f, 44f).dp else 44.dp
            val galleryCardHeight = if (isLandscape) (screenHeightDp * 0.42f).coerceIn(140f, 195f).dp else 290.dp
            val galleryCardWidth = if (isLandscape) (galleryCardHeight * 0.67f) else 195.dp
            val detailsScrollState = rememberScrollState()
            val detailsCloseRequester = remember { FocusRequester() }
            LaunchedEffect(currentSelected.id) {
                delay(80)
                try { detailsCloseRequester.requestFocus() } catch (_: Exception) {}
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(if (isLandscape) 8.dp else 12.dp),
                contentAlignment = Alignment.Center
            ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(if (isLandscape) 0.94f else 0.95f)
                    .widthIn(max = if (isLandscape) 820.dp else 560.dp)
                    .fillMaxHeight(if (isLandscape) 0.94f else 0.88f)
                    .clickable(enabled = false) {},
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                tonalElevation = 0.dp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(detailsScrollState)
                            .remoteStepScroll(detailsScrollState, focusRequester = detailsCloseRequester)
                    ) {
                        // Top Full-Size Portrait Gallery Carousel (Click any image to open Full-Screen Lightbox)
                        if (galleryList.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF09090B))
                                    .padding(vertical = if (isLandscape) 10.dp else 14.dp)
                            ) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    itemsIndexed(galleryList) { index, imgUrl ->
                                        Box(
                                            modifier = Modifier
                                                .height(galleryCardHeight)
                                                .width(galleryCardWidth)
                                                .tvFocusTarget(
                                                    label = "${currentSelected.title} Poster ${index + 1}",
                                                    category = "GALLERY",
                                                    actionHint = "OK • Fullscreen",
                                                    shape = RoundedCornerShape(14.dp),
                                                    scaleOnFocus = 1.03f
                                                )
                                                .clip(RoundedCornerShape(14.dp))
                                                .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                                .clickable {
                                                    lightboxImages = galleryList
                                                    lightboxInitialIndex = index
                                                    isLightboxOpen = true
                                                }
                                        ) {
                                            val galleryRequest = remember(imgUrl) {
                                                val hdUrl = optimizeImageUrlForHd(imgUrl, 780)
                                                ImageRequest.Builder(context.applicationContext)
                                                    .data(hdUrl)
                                                    .size(640, 960)
                                                    .scale(Scale.FILL)
                                                    .precision(Precision.AUTOMATIC)
                                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                                    .diskCachePolicy(CachePolicy.ENABLED)
                                                    .allowHardware(true)
                                                    .allowRgb565(false)
                                                    .crossfade(false)
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = galleryRequest,
                                                contentDescription = "${currentSelected.title} gallery ${index + 1}",
                                                contentScale = ContentScale.Crop,
                                                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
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
                                            .border(0.6.dp, Color(0xFF10B981).copy(alpha = 0.4f), pillShape)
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
                                            .border(0.6.dp, Color(0xFFF59E0B).copy(alpha = 0.4f), pillShape)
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
                                        showIcon = true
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
                                                .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), pillShape)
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
                                    border = BorderStroke(0.6.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusTarget(
                                            label = "Open Early Print • ${matchedCatalogItem.title}",
                                            category = "CONTENT",
                                            actionHint = "OK • Open Print",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.02f
                                        )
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
                                        .height(actionBtnHeight)
                                        .tvFocusTarget(
                                            label = "Watch Trailer",
                                            category = "ACTION",
                                            actionHint = "OK • Play Trailer",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.03f
                                        )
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
                                        modifier = Modifier
                                            .height(actionBtnHeight)
                                            .tvFocusTarget(
                                                label = "Gallery (${galleryList.size})",
                                                category = "GALLERY",
                                                actionHint = "OK • Open Gallery",
                                                shape = RoundedCornerShape(12.dp),
                                                scaleOnFocus = 1.03f
                                            )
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
                            .focusRequester(detailsCloseRequester)
                            .tvFocusTarget(
                                label = "Close Details",
                                category = "BUTTON",
                                actionHint = "OK • Close",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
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
    }

    // Full-Screen Gallery Lightbox when clicking any image in Coming Soon
    PosterLightboxModal(
        visible = isLightboxOpen && lightboxImages.isNotEmpty(),
        images = lightboxImages,
        initialIndex = lightboxInitialIndex,
        title = currentSelected?.title ?: "Gallery",
        contentId = currentSelected?.id?.toString().orEmpty(),
        posterUrl = currentSelected?.posterUrl.orEmpty(),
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
                com.moviznow.app.util.ExternalAppLauncher.openYouTube(context, ytUrl)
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
    responsiveLayout: ResponsiveCardLayout = rememberResponsiveCardLayout(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageRequest = remember(item.posterUrl) {
        if (item.posterUrl.isBlank()) null
        else buildPosterImageRequest(context, item.posterUrl, isSmall = false)
    }
    val daysLeft = remember(item.releaseDate, item.hasOttDate) {
        if (item.hasOttDate && item.releaseDate.isNotBlank()) getDaysUntilRelease(item.releaseDate) else null
    }
    val surfaceColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = Modifier
            .width(responsiveLayout.normalCardWidth)
            .then(modifier)
            .drawWithCache {
                val strokePx = 1.25.dp.toPx()
                val halfStroke = strokePx * 0.5f
                val insetPx = 1.5.dp.toPx()
                val rainbowCorner = CornerRadius(15.25.dp.toPx(), 15.25.dp.toPx())
                val innerCorner = CornerRadius(14.5.dp.toPx(), 14.5.dp.toPx())
                val borderStroke = Stroke(width = strokePx)
                onDrawBehind {
                    drawRoundRect(
                        color = surfaceColor,
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(size.width - insetPx * 2f, size.height - insetPx * 2f),
                        cornerRadius = innerCorner
                    )
                    drawRoundRect(
                        brush = RainbowBrush,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = rainbowCorner,
                        style = borderStroke
                    )
                }
            }
            .padding(2.dp)
            .tvFocusTarget(
                label = item.title,
                category = if (item.mediaType == "movie") "UPCOMING MOVIE" else "UPCOMING SERIES",
                actionHint = "OK • Details",
                shape = ComingSoonInnerShape,
                scaleOnFocus = 1.04f
            )
            .clip(ComingSoonInnerShape)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // 2:3 Aspect Ratio Poster matching ComingSoonSection.tsx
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
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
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

                // Release Date & Countdown Pill at Top-Left
                val dateLabel = item.releaseDate.ifBlank { "OTT TBA" }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .wrapContentSize()
                        .background(Color.Black.copy(alpha = 0.82f), pillShape)
                        .border(0.6.dp, Color(0xFF10B981).copy(alpha = 0.5f), pillShape)
                        .padding(horizontal = 6.5.dp, vertical = 2.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (daysLeft != null) "$dateLabel • $daysLeft" else dateLabel,
                        color = Color(0xFF34D399),
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = CompactBubbleTextStyle
                    )
                }

                // Top-Right Stack: Type Chip Bubble + Optional OTT Brand Bubble + Optional Early Print Quality Bubble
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

                    if (!item.ottPlatform.isNullOrBlank()) {
                        OttBadge(
                            platform = item.ottPlatform,
                            isSmall = true,
                            showName = true,
                            showIcon = true
                        )
                    }

                    if (!catalogPrintLabel.isNullOrBlank()) {
                        QualityPill(
                            qualityLabel = catalogPrintLabel,
                            qualityColorHex = catalogPrintColor,
                            isSmall = true
                        )
                    }
                }

                // Play Trailer Floating Button at Bottom-Right of Poster
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .tvFocusTarget(
                            label = "Watch Trailer • ${item.title}",
                            category = "ACTION",
                            actionHint = "OK • Play",
                            shape = CircleShape,
                            scaleOnFocus = 1.18f
                        )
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

            // Info Footer matching ComingSoonSection.tsx (Title + Genre & VoteAverage Row)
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
                        text = item.genreNames.take(2).joinToString(" • ").ifBlank {
                            if (item.mediaType == "movie") "Movie" else "Series"
                        },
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
                                text = String.format(Locale.US, "%.1f", item.rating),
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
            .tvFocusTarget(
                label = "View All Upcoming ($totalCount)",
                category = "COLLECTION",
                actionHint = "OK • View All",
                shape = RoundedCornerShape(16.dp),
                scaleOnFocus = 1.04f
            )
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(0.6.dp, Color(0xFF10B981).copy(alpha = 0.4f))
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
                text = "$totalCount Upcoming Titles",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
