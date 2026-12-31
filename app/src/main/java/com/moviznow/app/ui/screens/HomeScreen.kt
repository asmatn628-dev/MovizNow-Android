package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.*
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.rememberResponsiveCardLayout
import com.moviznow.app.ui.components.home.*
import com.moviznow.app.ui.theme.BadgeImdb
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import com.moviznow.app.ui.theme.Zinc800
import com.moviznow.app.ui.theme.Zinc900

import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import coil.imageLoader
import com.moviznow.app.data.repository.TmdbRepository
import com.moviznow.app.data.repository.TmdbUpcomingItem
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Stable
class HomeUiState {
    val listState = LazyListState()
    val recentlyViewedListState = LazyListState()
    val trendingListState = LazyListState()
    val newlyAddedListState = LazyListState()
    val curatedListState = LazyListState()
    val comingSoonListState = LazyListState()
    val collectionModalGridState = LazyGridState()
    val collectionsGridModalState = LazyGridState()

    // Change-detection baselines persisted across tab switches & Details overlays (matching web Home.tsx)
    var isHomeContentSettled: Boolean = false
    var prevContentIds: Set<String> = emptySet()
    var prevCatalogOrderKey: String? = null
    var prevTrendingKey: String? = null
    var prevNewlyAddedKey: String? = null
    var prevCuratedKey: String? = null
    var lastHandledContentChangeVersion: Long = 0L

    var search by mutableStateOf("")
    var sort by mutableStateOf("default")
    var selectedType by mutableStateOf("")
    var selectedGenre by mutableStateOf("")
    var selectedLanguage by mutableStateOf("")
    var selectedQuality by mutableStateOf("")
    var selectedYear by mutableStateOf("")
    var selectedOttPlatform by mutableStateOf("")
    var selectedResolution by mutableStateOf("")

    var showCatalogFilters by mutableStateOf(false)
    var isRecentlyViewedVisible by mutableStateOf(true)
    var isTrendingVisible by mutableStateOf(true)
    var isNewlyAddedVisible by mutableStateOf(true)
    var isCuratedVisible by mutableStateOf(true)
    var isComingSoonVisible by mutableStateOf(true)

    var activeModalCollection by mutableStateOf<CollectionItem?>(null)
    var collectionModalSortOrder by mutableStateOf("default")
    var isCollectionsGridModalOpen by mutableStateOf(false)
    var isVersionModalOpen by mutableStateOf(false)
    var pendingHomeView by mutableStateOf<String?>(null)
    var pendingCollectionId by mutableStateOf<String?>(null)

    var currentPage by mutableIntStateOf(1)
    var heroCurrentPage by mutableIntStateOf(0)
    var lastOpenedContentId by mutableStateOf<String?>(null)
    var lastSyncedHeaderQuery by mutableStateOf("")

    // Hoisted Coming Soon state so scrolling past ComingSoonSection never resets it or flashes a spinner
    var comingSoonFilterType by mutableStateOf("all")
    var comingSoonItems by mutableStateOf<List<TmdbUpcomingItem>>(emptyList())
    var isComingSoonLoading by mutableStateOf(true)
    var comingSoonError by mutableStateOf<String?>(null)
    var comingSoonLoadedFilter by mutableStateOf<String?>(null)
    var comingSoonLibraryIndex by mutableStateOf(ComingSoonLibraryIndex())
    var comingSoonIndexedContent by mutableStateOf<List<ContentItem>?>(null)

    val hasActiveFilters: Boolean
        get() = search.isNotBlank() ||
                (sort.isNotBlank() && sort != "default") ||
                selectedType.isNotBlank() ||
                selectedGenre.isNotBlank() ||
                selectedLanguage.isNotBlank() ||
                selectedQuality.isNotBlank() ||
                selectedYear.isNotBlank() ||
                selectedOttPlatform.isNotBlank() ||
                selectedResolution.isNotBlank()

    fun clearAll() {
        search = ""
        sort = "default"
        selectedType = ""
        selectedGenre = ""
        selectedLanguage = ""
        selectedQuality = ""
        selectedYear = ""
        selectedOttPlatform = ""
        selectedResolution = ""
        currentPage = 1
    }
}

@Composable
fun HomeScreen(
    allContent: List<ContentItem>,
    userProfile: UserProfile?,
    scrollingText: String = "",
    isRefreshing: Boolean = false,
    isProfileSyncing: Boolean = false,
    searchQuery: String = "",
    genres: List<GenreItem> = emptyList(),
    languages: List<LanguageItem> = emptyList(),
    qualities: List<QualityItem> = emptyList(),
    collections: List<CollectionItem> = emptyList(),
    favorites: Set<String> = emptySet(),
    watchLater: Set<String> = emptySet(),
    watched: Set<String> = emptySet(),
    recentlyViewedIds: List<String> = emptyList(),
    onContentClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onToggleWatchLater: (String) -> Unit = {},
    onRefresh: () -> Unit = {},
    onNavigateToMembership: () -> Unit = {},
    onNavigateToReviews: () -> Unit = {},
    onNavigate: (String) -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    onSubmitMovieRequest: ((String, String, String, (Boolean, String?) -> Unit) -> Unit)? = null,
    onClearBackStack: () -> Unit = {},
    reviews: List<ReviewItem> = emptyList(),
    lastExportedAtPkt: String = "",
    newContentAddedVersion: Long = 0L,
    homeUiState: HomeUiState = remember { HomeUiState() },
    onEnrichHeroItems: (suspend (List<ContentItem>) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    var showEmptyRequestDialog by remember { mutableStateOf(false) }
    var emptyRequestTitle by remember { mutableStateOf("") }
    var emptyRequestType by remember { mutableStateOf("movie") }
    var emptyRequestSubmitting by remember { mutableStateOf(false) }

    val effectiveUserStatus = userProfile?.effectiveStatus?.lowercase()?.trim()
    val statusPrefs = remember(context) {
        context.getSharedPreferences("moviznow_safe_storage", android.content.Context.MODE_PRIVATE)
    }
    val statusBannerDismissKey = remember(userProfile?.uid) {
        "account_status_banner_dismissed_at_${userProfile?.uid.orEmpty()}"
    }
    fun isStatusBannerDismissedWithin30Hours(): Boolean {
        val lastDismissed = statusPrefs.getLong(statusBannerDismissKey, statusPrefs.getLong("account_status_banner_dismissed_at", 0L))
        return lastDismissed > 0L && (System.currentTimeMillis() - lastDismissed) < 30L * 60L * 60L * 1000L
    }
    var showAccountStatusAlert by remember(userProfile?.uid, isProfileSyncing) { mutableStateOf(false) }
    fun dismissAccountStatusBannerFor30Hours() {
        showAccountStatusAlert = false
        val now = System.currentTimeMillis()
        statusPrefs.edit()
            .putLong(statusBannerDismissKey, now)
            .putLong("account_status_banner_dismissed_at", now)
            .apply()
    }
    LaunchedEffect(userProfile?.uid, effectiveUserStatus, isProfileSyncing) {
        if (isProfileSyncing || userProfile == null || (effectiveUserStatus != "pending" && effectiveUserStatus != "expired") || isStatusBannerDismissedWithin30Hours()) {
            showAccountStatusAlert = false
            return@LaunchedEffect
        }
        delay(5000)
        if (!isProfileSyncing && !isStatusBannerDismissedWithin30Hours()) {
            showAccountStatusAlert = true
        }
    }

    // Only sync top bar search query when the header search query itself changes
    LaunchedEffect(searchQuery) {
        if (homeUiState.lastSyncedHeaderQuery != searchQuery) {
            homeUiState.lastSyncedHeaderQuery = searchQuery
            homeUiState.search = searchQuery
            homeUiState.currentPage = 1
        }
    }

    val search = homeUiState.search
    val sort = homeUiState.sort
    val selectedType = homeUiState.selectedType
    val selectedGenre = homeUiState.selectedGenre
    val selectedLanguage = homeUiState.selectedLanguage
    val selectedQuality = homeUiState.selectedQuality
    val selectedYear = homeUiState.selectedYear
    val selectedOttPlatform = homeUiState.selectedOttPlatform
    val selectedResolution = homeUiState.selectedResolution
    val currentPage = homeUiState.currentPage
    val responsiveCardLayout = rememberResponsiveCardLayout()
    val columnsPerRow = responsiveCardLayout.columnsPerRow
    val itemsPerPage = remember(columnsPerRow, responsiveCardLayout.isLandscape) {
        if (responsiveCardLayout.isLandscape) {
            (columnsPerRow * 4).coerceAtLeast(16)
        } else if (columnsPerRow > 2) {
            columnsPerRow * 6
        } else {
            18
        }
    }

    val handleContentOpen = remember(onContentClick, homeUiState) {
        { id: String ->
            homeUiState.lastOpenedContentId = id
            onContentClick(id)
        }
    }

    // Permitted Content List matching web Home.tsx permittedContentList
    val permittedContentList = remember(allContent, userProfile) {
        allContent.filter { RoleUtils.isContentPermittedForUser(userProfile, it) }
    }

    // Content Map for fast O(1) lookups
    val contentMap = remember(permittedContentList) {
        permittedContentList.associateBy { it.id }
    }

    // Precompute O(1) watched Set including episode watch entries ("contentId,season,episode")
    val watchedList = remember(userProfile?.watched) {
        userProfile?.watched ?: emptyList()
    }
    val watchedSet = remember(watched, watchedList) {
        val set = HashSet<String>(watched.size + watchedList.size)
        watched.forEach { w ->
            set.add(w)
            val base = w.substringBefore(",")
            if (base.isNotEmpty()) set.add(base)
        }
        watchedList.forEach { w ->
            set.add(w)
            val base = w.substringBefore(",")
            if (base.isNotEmpty()) set.add(base)
        }
        set
    }

    // Recently viewed items with assigned/accessible first
    val recentlyViewedItems = remember(recentlyViewedIds, contentMap, userProfile) {
        RoleUtils.sortAccessibleFirst(recentlyViewedIds.mapNotNull { contentMap[it] }, userProfile)
    }

    // Unique Years for dropdown
    val uniqueYears = remember(permittedContentList) {
        permittedContentList.map { it.year }.filter { it > 1900 }.distinct().sortedDescending()
    }

    // Check active filters flag
    val hasActiveFilters = remember(
        search, sort, selectedType, selectedGenre,
        selectedLanguage, selectedQuality, selectedYear,
        selectedOttPlatform, selectedResolution
    ) {
        search.isNotBlank() ||
                (sort.isNotBlank() && sort != "default") ||
                selectedType.isNotBlank() ||
                selectedGenre.isNotBlank() ||
                selectedLanguage.isNotBlank() ||
                selectedQuality.isNotBlank() ||
                selectedYear.isNotBlank() ||
                selectedOttPlatform.isNotBlank() ||
                selectedResolution.isNotBlank()
    }

    fun clearAllFilters() {
        homeUiState.search = ""
        homeUiState.sort = "default"
        homeUiState.selectedType = ""
        homeUiState.selectedGenre = ""
        homeUiState.selectedLanguage = ""
        homeUiState.selectedQuality = ""
        homeUiState.selectedYear = ""
        homeUiState.selectedOttPlatform = ""
        homeUiState.selectedResolution = ""
        homeUiState.currentPage = 1
    }

    // Filter & Sort Items (assigned & accessible always shown first for non-subscribed roles)
    val filteredContent = remember(
        permittedContentList, search, sort, selectedType, selectedGenre,
        selectedLanguage, selectedQuality, selectedYear,
        selectedOttPlatform, selectedResolution, userProfile
    ) {
        val q = search.trim().lowercase()
        val genreName = genres.find { it.id == selectedGenre }?.name?.lowercase() ?: selectedGenre.lowercase()
        val langName = languages.find { it.id == selectedLanguage }?.name?.lowercase() ?: selectedLanguage.lowercase()
        val qualityName = qualities.find { it.id == selectedQuality }?.name?.lowercase() ?: selectedQuality.lowercase()

        var result = permittedContentList.filter { item ->
            // Type filter
            if (selectedType.isNotBlank() && item.type != selectedType) return@filter false

            // Search query filter
            if (q.isNotBlank()) {
                val matchesTitle = item.title.lowercase().contains(q) || item.secondTitle.lowercase().contains(q)
                val matchesCast = item.cast.any { it.lowercase().contains(q) }
                val matchesGenre = item.genres.any { it.lowercase().contains(q) }
                val matchesYear = item.year.toString().contains(q)
                val matchesDesc = item.description.lowercase().contains(q)
                if (!matchesTitle && !matchesCast && !matchesGenre && !matchesYear && !matchesDesc) {
                    return@filter false
                }
            }

            // Genre filter
            if (selectedGenre.isNotBlank()) {
                val matches = item.genres.any { it.lowercase().contains(genreName) }
                if (!matches) return@filter false
            }

            // Language filter
            if (selectedLanguage.isNotBlank()) {
                val matches = item.languages.any { it.lowercase().contains(langName) }
                if (!matches) return@filter false
            }

            // Quality filter
            if (selectedQuality.isNotBlank()) {
                val matches = item.quality.lowercase().contains(qualityName) ||
                        item.movieLinks.any { it.name.lowercase().contains(qualityName) }
                if (!matches) return@filter false
            }

            // Year filter
            if (selectedYear.isNotBlank()) {
                if (item.year.toString() != selectedYear) return@filter false
            }

            // OTT Platform filter
            if (selectedOttPlatform.isNotBlank()) {
                val matches = item.ottPlatform.equals(selectedOttPlatform, ignoreCase = true)
                if (!matches) return@filter false
            }

            // Resolution filter
            if (selectedResolution.isNotBlank()) {
                val resLow = selectedResolution.lowercase()
                val matches = item.movieLinks.any { it.name.lowercase().contains(resLow) } ||
                        item.quality.lowercase().contains(resLow)
                if (!matches) return@filter false
            }

            true
        }

        // Apply sort, then prioritize assigned & accessible content first
        result = when (sort) {
            "reverse" -> result.reversed()
            "newest" -> result.sortedByDescending { it.order }
            "year" -> result.sortedByDescending { it.year }
            "az" -> result.sortedBy { it.title.lowercase() }
            else -> result
        }

        RoleUtils.sortAccessibleFirst(result, userProfile)
    }

    // Reset page to 1 when filters shrink total pages below currentPage
    LaunchedEffect(filteredContent.size) {
        if (homeUiState.currentPage > 1 && (homeUiState.currentPage - 1) * itemsPerPage >= filteredContent.size) {
            homeUiState.currentPage = 1
        }
    }

    // Scroll position on Page 2+ is preserved in homeUiState.listState when returning from Movie Details;
    // scrolling to top only occurs when explicitly switching pages via Prev / Next / Go to Home buttons.

    val coroutineScope = rememberCoroutineScope()

    // Trending Collection matching web Home.tsx
    val trendingCollection = remember(collections, permittedContentList) {
        val found = collections.find { c ->
            (c.id == "71aWpZf98jb7zG6gtmgwG0" ||
             c.id == "7R6Mc6ofAVfe5XSK3PMR" ||
             c.id == "trending" ||
             c.title.equals("trending", ignoreCase = true) ||
             c.title.equals("trending now", ignoreCase = true)) &&
             c.contentIds.size >= 2
        }
        if (found != null) return@remember found.copy(description = "")

        val topIds = permittedContentList.take(20).map { it.id }
        if (topIds.size >= 2) {
            CollectionItem(
                id = "scroll_trending",
                title = "Trending Now",
                description = "",
                contentIds = topIds,
                order = 9999
            )
        } else null
    }

    // Newly Added Collection matching web Home.tsx
    val newlyAddedCollection = remember(collections, permittedContentList) {
        val found = collections.find { c ->
            (c.id == "99gpp9l0t5nhv" ||
             c.id == "aWpZf98jb7zG6gtmgwG0" ||
             c.id == "newly_added" ||
             c.title.equals("newly added", ignoreCase = true)) &&
             c.contentIds.size >= 2
        }
        if (found != null) return@remember found.copy(description = "")

        val latestSorted = permittedContentList.sortedByDescending { it.order }
            .take(20)
            .map { it.id }
        if (latestSorted.size >= 2) {
            CollectionItem(
                id = "scroll_newly_added",
                title = "Newly Added",
                description = "",
                contentIds = latestSorted,
                order = 9998
            )
        } else null
    }

    // Curated Collections (excludes trending & newly added system collections)
    val otherCollections = remember(collections) {
        collections.filter { c ->
            c.id != "71aWpZf98jb7zG6gtmgwG0" &&
            c.id != "7R6Mc6ofAVfe5XSK3PMR" &&
            c.id != "99gpp9l0t5nhv" &&
            c.id != "aWpZf98jb7zG6gtmgwG0" &&
            c.id != "trending" &&
            c.id != "newly_added" &&
            c.id != "scroll_trending" &&
            c.id != "scroll_newly_added" &&
            !c.title.equals("trending", ignoreCase = true) &&
            !c.title.equals("trending now", ignoreCase = true) &&
            !c.title.equals("newly added", ignoreCase = true) &&
            c.contentIds.isNotEmpty()
        }.sortedBy { it.order }
    }

    // Handle deep-link or notification requests targeting Home views & collections
    LaunchedEffect(
        homeUiState.pendingHomeView,
        homeUiState.pendingCollectionId,
        trendingCollection,
        newlyAddedCollection,
        collections
    ) {
        val reqView = homeUiState.pendingHomeView
        val reqColId = homeUiState.pendingCollectionId

        when {
            reqView == "trending" && trendingCollection != null -> {
                homeUiState.isCollectionsGridModalOpen = false
                if (homeUiState.activeModalCollection?.id != trendingCollection.id) {
                    homeUiState.collectionModalSortOrder = "default"
                }
                homeUiState.activeModalCollection = trendingCollection
                homeUiState.collectionModalGridState.scrollToItem(0)
                homeUiState.pendingHomeView = null
            }
            reqView == "newly_added" && newlyAddedCollection != null -> {
                homeUiState.isCollectionsGridModalOpen = false
                if (homeUiState.activeModalCollection?.id != newlyAddedCollection.id) {
                    homeUiState.collectionModalSortOrder = "default"
                }
                homeUiState.activeModalCollection = newlyAddedCollection
                homeUiState.collectionModalGridState.scrollToItem(0)
                homeUiState.pendingHomeView = null
            }
            reqView == "all_collections" -> {
                homeUiState.activeModalCollection = null
                homeUiState.isCollectionsGridModalOpen = true
                homeUiState.pendingHomeView = null
            }
            reqView == "coming_soon" -> {
                homeUiState.clearAll()
                homeUiState.activeModalCollection = null
                homeUiState.isCollectionsGridModalOpen = false
                homeUiState.isComingSoonVisible = true
                homeUiState.pendingHomeView = null
                homeUiState.listState.animateScrollToItem(4)
            }
            !reqColId.isNullOrBlank() -> {
                val cleanColId = reqColId.trim()
                val matched = when {
                    cleanColId.equals("tr", ignoreCase = true) ||
                    cleanColId.equals("trending", ignoreCase = true) ||
                    cleanColId.equals("scroll_trending", ignoreCase = true) ||
                    cleanColId == trendingCollection?.id -> trendingCollection

                    cleanColId.equals("na", ignoreCase = true) ||
                    cleanColId.equals("newly_added", ignoreCase = true) ||
                    cleanColId.equals("newly-added", ignoreCase = true) ||
                    cleanColId.equals("scroll_newly_added", ignoreCase = true) ||
                    cleanColId == newlyAddedCollection?.id -> newlyAddedCollection

                    else -> collections.firstOrNull {
                        it.id.equals(cleanColId, ignoreCase = true) ||
                        it.title.equals(cleanColId, ignoreCase = true) ||
                        it.title.replace(" ", "-").equals(cleanColId, ignoreCase = true)
                    }
                }
                if (matched != null) {
                    homeUiState.isCollectionsGridModalOpen = false
                    if (homeUiState.activeModalCollection?.id != matched.id) {
                        homeUiState.collectionModalSortOrder = "default"
                    }
                    homeUiState.activeModalCollection = matched
                    homeUiState.collectionModalGridState.scrollToItem(0)
                    homeUiState.pendingCollectionId = null
                }
            }
        }
    }

    // Matching Collections for current search
    val matchingCollections = remember(search, otherCollections, trendingCollection, newlyAddedCollection) {
        if (search.isBlank()) emptyList()
        else {
            val q = search.trim().lowercase()
            val list = mutableListOf<CollectionItem>()
            if ("trending".contains(q) || "trending now".contains(q)) {
                trendingCollection?.let { list.add(it) }
            }
            if ("newly added".contains(q) || "new".contains(q) || "recent".contains(q)) {
                newlyAddedCollection?.let { list.add(it) }
            }
            otherCollections.filterTo(list) {
                it.title.lowercase().contains(q) || it.description.lowercase().contains(q)
            }
            list.distinctBy { it.id }
        }
    }

    // Trending Now items with assigned/accessible-first prioritization
    val trendingItems = remember(trendingCollection, contentMap, userProfile) {
        val raw = trendingCollection?.contentIds?.distinct()?.mapNotNull { contentMap[it] } ?: emptyList()
        RoleUtils.sortAccessibleFirst(raw, userProfile)
    }

    // Newly Added items with assigned/accessible-first prioritization
    val newlyAddedItems = remember(newlyAddedCollection, contentMap, userProfile) {
        val raw = newlyAddedCollection?.contentIds?.distinct()?.mapNotNull { contentMap[it] } ?: emptyList()
        RoleUtils.sortAccessibleFirst(raw, userProfile)
    }

    // -------------------------------------------------------------------------
    // Auto-scroll on content & collection changes (unified with web Home.tsx)
    // -------------------------------------------------------------------------

    // 1. Catalog / Library content change detector (new items added or top catalog order changed)
    val trendingKey = remember(trendingItems) { trendingItems.joinToString(",") { it.id } }
    val newlyAddedKey = remember(newlyAddedItems) { newlyAddedItems.joinToString(",") { it.id } }
    val curatedKey = remember(otherCollections) {
        otherCollections.joinToString(";") { col -> "${col.id}:${col.contentIds.joinToString("-")}" }
    }

    LaunchedEffect(allContent, newContentAddedVersion) {
        if (allContent.isEmpty()) return@LaunchedEffect

        if (!homeUiState.isHomeContentSettled) {
            homeUiState.prevContentIds = allContent.mapTo(HashSet(allContent.size)) { it.id }
            homeUiState.prevCatalogOrderKey = allContent.take(30).joinToString(",") { it.id }
            homeUiState.lastHandledContentChangeVersion = newContentAddedVersion
            homeUiState.isHomeContentSettled = true
            return@LaunchedEffect
        }

        val prevIds = homeUiState.prevContentIds
        val addedItems = allContent.filter { it.id !in prevIds }
        val currentCatalogOrderKey = allContent.take(30).joinToString(",") { it.id }
        val catalogOrderChanged = homeUiState.prevCatalogOrderKey != null &&
                homeUiState.prevCatalogOrderKey != currentCatalogOrderKey
        val versionSignaled = newContentAddedVersion > homeUiState.lastHandledContentChangeVersion

        homeUiState.prevContentIds = allContent.mapTo(HashSet(allContent.size)) { it.id }
        homeUiState.prevCatalogOrderKey = currentCatalogOrderKey
        homeUiState.lastHandledContentChangeVersion = newContentAddedVersion

        if (addedItems.isNotEmpty() || catalogOrderChanged || versionSignaled) {
            if (homeUiState.currentPage == 1) {
                launch { homeUiState.listState.scrollToIndexSafely(0) }
            }
            // Reset horizontal rows whose own key did not separately change (avoids competing animations)
            if (homeUiState.prevTrendingKey == null || homeUiState.prevTrendingKey == trendingKey) {
                launch { homeUiState.trendingListState.scrollToIndexSafely(0) }
            }
            if (homeUiState.prevNewlyAddedKey == null || homeUiState.prevNewlyAddedKey == newlyAddedKey) {
                launch { homeUiState.newlyAddedListState.scrollToIndexSafely(0) }
            }
            if (homeUiState.prevCuratedKey == null || homeUiState.prevCuratedKey == curatedKey) {
                launch { homeUiState.curatedListState.scrollToIndexSafely(0) }
            }
        }
    }

    // 2. Trending row change detector (matching web Home.tsx trendingKey effect)
    LaunchedEffect(trendingKey) {
        if (trendingKey.isEmpty()) return@LaunchedEffect
        if (homeUiState.prevTrendingKey == null) {
            homeUiState.prevTrendingKey = trendingKey
            return@LaunchedEffect
        }
        if (homeUiState.prevTrendingKey != trendingKey) {
            val prevIds = homeUiState.prevTrendingKey!!.split(",").toSet()
            val firstAddedIdx = trendingItems.indexOfFirst { it.id !in prevIds }
            val targetIdx = if (firstAddedIdx in 0 until minOf(5, trendingItems.size)) firstAddedIdx else 0
            homeUiState.prevTrendingKey = trendingKey
            homeUiState.trendingListState.scrollToIndexSafely(targetIdx)
        }
    }

    // 3. Newly Added row change detector (matching web Home.tsx newlyAddedKey effect)
    LaunchedEffect(newlyAddedKey) {
        if (newlyAddedKey.isEmpty()) return@LaunchedEffect
        if (homeUiState.prevNewlyAddedKey == null) {
            homeUiState.prevNewlyAddedKey = newlyAddedKey
            return@LaunchedEffect
        }
        if (homeUiState.prevNewlyAddedKey != newlyAddedKey) {
            val prevIds = homeUiState.prevNewlyAddedKey!!.split(",").toSet()
            val firstAddedIdx = newlyAddedItems.indexOfFirst { it.id !in prevIds }
            val targetIdx = if (firstAddedIdx in 0 until minOf(5, newlyAddedItems.size)) firstAddedIdx else 0
            homeUiState.prevNewlyAddedKey = newlyAddedKey
            homeUiState.newlyAddedListState.scrollToIndexSafely(targetIdx)
        }
    }

    // 4. Curated Collections row change detector (matching web Home.tsx curatedKey effect)
    LaunchedEffect(curatedKey) {
        if (curatedKey.isEmpty()) return@LaunchedEffect
        if (homeUiState.prevCuratedKey == null) {
            homeUiState.prevCuratedKey = curatedKey
            return@LaunchedEffect
        }
        if (homeUiState.prevCuratedKey != curatedKey) {
            val prevColIds = homeUiState.prevCuratedKey!!
                .split(";")
                .mapNotNull { entry -> entry.substringBefore(':', "").takeIf { it.isNotEmpty() } }
                .toSet()
            val firstAddedColIdx = otherCollections.indexOfFirst { it.id !in prevColIds }
            val targetIdx = if (firstAddedColIdx >= 0) firstAddedColIdx else 0
            homeUiState.prevCuratedKey = curatedKey
            launch { homeUiState.curatedListState.scrollToIndexSafely(targetIdx) }
            if (homeUiState.isCollectionsGridModalOpen) {
                launch { homeUiState.collectionsGridModalState.scrollToIndexSafely(targetIdx) }
            }
        }
    }

    // 5. Keep open CollectionModal synchronized & auto-scroll when its items change
    LaunchedEffect(trendingCollection, newlyAddedCollection, collections, contentMap, homeUiState.activeModalCollection?.id) {
        val currentModal = homeUiState.activeModalCollection ?: return@LaunchedEffect
        val freshModal = when {
            trendingCollection != null && (currentModal.id == trendingCollection.id || currentModal.id == "scroll_trending") -> trendingCollection
            newlyAddedCollection != null && (currentModal.id == newlyAddedCollection.id || currentModal.id == "scroll_newly_added") -> newlyAddedCollection
            else -> collections.firstOrNull { it.id == currentModal.id }
        } ?: return@LaunchedEffect

        if (freshModal.contentIds != currentModal.contentIds || freshModal.title != currentModal.title) {
            val oldIds = currentModal.contentIds.toSet()
            val freshVisibleItems = RoleUtils.sortAccessibleFirst(
                freshModal.contentIds.mapNotNull { contentMap[it] },
                userProfile
            )
            val firstAddedIdx = freshVisibleItems.indexOfFirst { it.id !in oldIds }
            homeUiState.activeModalCollection = freshModal
            val targetIdx = if (firstAddedIdx >= 0) firstAddedIdx else 0
            homeUiState.collectionModalGridState.scrollToIndexSafely(targetIdx)
        }
    }

    // Paginated sublist
    val totalPages = maxOf(1, (filteredContent.size + itemsPerPage - 1) / itemsPerPage)
    val paginatedItems = remember(filteredContent, currentPage, itemsPerPage) {
        val start = (currentPage - 1) * itemsPerPage
        filteredContent.drop(start).take(itemsPerPage)
    }

    val gridRows = remember(paginatedItems, columnsPerRow) {
        paginatedItems.chunked(columnsPerRow)
    }

    val rowKeyToIndex = remember(gridRows) {
        HashMap<String, Int>(gridRows.size).apply {
            gridRows.forEachIndexed { idx, row ->
                put("grid_row_${row.first().id}_${row.size}", idx)
            }
        }
    }

    val tmdbRepository = remember { TmdbRepository() }

    // Pre-index library titles for Coming Soon off the UI thread once per catalog update
    LaunchedEffect(allContent) {
        if (homeUiState.comingSoonIndexedContent !== allContent) {
            val builtIndex = withContext(Dispatchers.Default) {
                buildComingSoonLibraryIndex(allContent)
            }
            homeUiState.comingSoonLibraryIndex = builtIndex
            homeUiState.comingSoonIndexedContent = allContent
        }
    }

    val isPendingStandardUser = userProfile?.isPendingStandardUser == true

    // Load TMDB Coming Soon items above LazyColumn so scrolling never triggers re-fetch or height jumps
    LaunchedEffect(homeUiState.comingSoonFilterType) {
        val targetFilter = homeUiState.comingSoonFilterType
        if (homeUiState.comingSoonLoadedFilter == targetFilter &&
            (homeUiState.comingSoonItems.isNotEmpty() || homeUiState.comingSoonError != null)
        ) {
            homeUiState.isComingSoonLoading = false
            return@LaunchedEffect
        }
        if (homeUiState.comingSoonItems.isEmpty()) {
            homeUiState.isComingSoonLoading = true
        }
        homeUiState.comingSoonError = null
        val result = tmdbRepository.fetchUpcomingCombinedWithStatus(
            context = context,
            filter = targetFilter,
            forceRefresh = false
        )
        homeUiState.comingSoonItems = result.items
        homeUiState.comingSoonError = result.error
        homeUiState.comingSoonLoadedFilter = targetFilter
        homeUiState.isComingSoonLoading = false
    }

    // Pre-warm horizontal carousel posters so scrolling onto/off carousels never flickers
    LaunchedEffect(
        recentlyViewedItems,
        trendingItems,
        newlyAddedItems,
        otherCollections,
        homeUiState.comingSoonItems,
        contentMap
    ) {
        val loader = context.imageLoader
        val appCtx = context.applicationContext
        recentlyViewedItems.take(6).forEach { item ->
            if (item.posterUrl.isNotBlank()) {
                loader.enqueue(buildPosterImageRequest(appCtx, item.posterUrl, isSmall = true))
            }
        }
        trendingItems.take(5).forEach { item ->
            if (item.posterUrl.isNotBlank()) {
                loader.enqueue(buildPosterImageRequest(appCtx, item.posterUrl, isSmall = false))
            }
        }
        newlyAddedItems.take(5).forEach { item ->
            if (item.posterUrl.isNotBlank()) {
                loader.enqueue(buildPosterImageRequest(appCtx, item.posterUrl, isSmall = false))
            }
        }
        otherCollections.take(6).forEach { col ->
            val url = col.contentIds.firstNotNullOfOrNull { contentMap[it]?.posterUrl?.takeIf { p -> p.isNotBlank() } }
            if (!url.isNullOrBlank()) {
                loader.enqueue(buildPosterImageRequest(appCtx, url, isSmall = false))
            }
        }
        homeUiState.comingSoonItems.take(5).forEach { item ->
            if (item.posterUrl.isNotBlank()) {
                loader.enqueue(buildPosterImageRequest(appCtx, item.posterUrl, isSmall = false))
            }
        }
    }

    // Bidirectional lookahead poster prefetching ahead of visible grid rows during vertical scrolling
    LaunchedEffect(homeUiState.listState, gridRows, rowKeyToIndex) {
        if (gridRows.isEmpty()) return@LaunchedEffect
        val loader = context.imageLoader
        val appCtx = context.applicationContext
        val prefetchedUrls = HashSet<String>(48)

        // Warm first 4 rows immediately
        for (idx in 0 until minOf(4, gridRows.size)) {
            gridRows[idx].forEach { item ->
                val url = item.posterUrl.trim()
                if (url.isNotEmpty() && prefetchedUrls.add(url)) {
                    loader.enqueue(buildPosterImageRequest(appCtx, url, isSmall = false))
                }
            }
        }

        snapshotFlow {
            val visible = homeUiState.listState.layoutInfo.visibleItemsInfo
            var minRow = Int.MAX_VALUE
            var maxRow = -1
            for (i in visible.indices) {
                val key = visible[i].key as? String ?: continue
                val rowIdx = rowKeyToIndex[key]
                if (rowIdx != null) {
                    if (rowIdx < minRow) minRow = rowIdx
                    if (rowIdx > maxRow) maxRow = rowIdx
                }
            }
            if (maxRow >= 0) minRow to maxRow else -1 to -1
        }
            .distinctUntilChanged()
            .collectLatest { (firstVisibleRow, lastVisibleRow) ->
                if (lastVisibleRow >= 0) {
                    delay(80)
                    val downStart = (lastVisibleRow + 1).coerceAtMost(gridRows.lastIndex)
                    val downEnd = (lastVisibleRow + 3).coerceAtMost(gridRows.lastIndex)
                    for (idx in downStart..downEnd) {
                        gridRows[idx].forEach { item ->
                            val url = item.posterUrl.trim()
                            if (url.isNotEmpty() && prefetchedUrls.add(url)) {
                                loader.enqueue(buildPosterImageRequest(appCtx, url, isSmall = false))
                            }
                        }
                    }
                    if (firstVisibleRow > 0) {
                        val upStart = (firstVisibleRow - 2).coerceAtLeast(0)
                        val upEnd = (firstVisibleRow - 1).coerceAtLeast(0)
                        for (idx in upStart..upEnd) {
                            gridRows[idx].forEach { item ->
                                val url = item.posterUrl.trim()
                                if (url.isNotEmpty() && prefetchedUrls.add(url)) {
                                    loader.enqueue(buildPosterImageRequest(appCtx, url, isSmall = false))
                                }
                            }
                        }
                    }
                }
            }
    }

    val featuredHeroItems = remember(trendingItems, newlyAddedItems, permittedContentList) {
        (trendingItems + newlyAddedItems + permittedContentList)
            .distinctBy { it.id }
            .filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
            .take(5)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Continuous Scrolling Marquee Announcement Banner (fixed at top, decoupled from scroll view)
        if (scrollingText.isNotBlank()) {
            ScrollingBanner(
                text = scrollingText
            )
        }

        LazyColumn(
            state = homeUiState.listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .remoteStepScroll(listState = homeUiState.listState),
            contentPadding = PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // User Welcome Banner (with role color, status, expiry + top-up, refresh & quick Upgrade CTA)
            item(key = "home_welcome_banner", contentType = "welcome_banner") {
                val onNavigateToTopUp = remember(onNavigate) { { onNavigate("top_up") } }
                UserWelcomeBanner(
                    userProfile = userProfile,
                    onRefresh = onRefresh,
                    isRefreshing = isRefreshing,
                    isProfileSyncing = isProfileSyncing,
                    onNavigateToMembership = onNavigateToMembership,
                    onNavigateToTopUp = onNavigateToTopUp
                )
            }

            // Persistent Quick-Search Pill Bar (instant access to global search without hunting header icon)
            item(key = "home_quick_search_bar", contentType = "quick_search") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 0.dp,
                    border = androidx.compose.foundation.BorderStroke(
                        0.6.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .tvFocusTarget(
                            label = "Search Movies & Series",
                            category = "SEARCH",
                            actionHint = "OK • Search",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.02f
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (onOpenSearch != null) {
                                onOpenSearch()
                            } else {
                                homeUiState.showCatalogFilters = true
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = Emerald500,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = if (search.isNotBlank()) "Searching: \"$search\"" else "Search movies, series, 4K, actors, OTT...",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (search.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (search.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    homeUiState.search = ""
                                    homeUiState.currentPage = 1
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear Search",
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Non-Blocking Pending VIP Activation Card (lets pending users browse posters, qualities & trailers while pushing upgrade)
            if (isPendingStandardUser) {
                item(key = "home_pending_vip_banner", contentType = "pending_banner") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            0.8.dp,
                            Color(0xFFF59E0B).copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                    val pendingAmber = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFF59E0B).copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = "VIP Activation",
                                            tint = pendingAmber,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Browse Free • Activate VIP to Stream",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = pendingAmber
                                        )
                                        Text(
                                            text = "Preview the full 4K library and trailers below. Activate a plan or order via WhatsApp to unlock instant playback.",
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            lineHeight = 16.sp
                                        )
                                    }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onNavigateToMembership,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .tvFocusTarget(
                                            label = "Activate VIP Plan",
                                            category = "BUTTON",
                                            actionHint = "OK • Plans",
                                            shape = RoundedCornerShape(10.dp),
                                            scaleOnFocus = 1.04f
                                        )
                                ) {
                                    Text(
                                        text = "Activate VIP",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        val userDetails = if (userProfile != null && !userProfile.isGuest) {
                                            "\n\nMy Details:\nName: ${userProfile.displayName.ifBlank { "N/A" }}\nEmail: ${userProfile.email.ifBlank { "N/A" }}\nPhone: ${userProfile.phone.ifBlank { "N/A" }}"
                                        } else ""
                                        val msg = "Hi, my MovizNow account is pending. I want to subscribe to a membership or order content.$userDetails"
                                        com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, "923416286423", msg)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF25D366).copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .tvFocusTarget(
                                            label = "Order via WhatsApp",
                                            category = "BUTTON",
                                            actionHint = "OK • WhatsApp",
                                            shape = RoundedCornerShape(10.dp),
                                            scaleOnFocus = 1.04f
                                        )
                                ) {
                                    Text(
                                        text = "WhatsApp Pay",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF25D366)
                                    )
                                }

                                TextButton(
                                    onClick = onRefresh,
                                    enabled = !isRefreshing,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text(
                                        text = if (isRefreshing) "..." else "Refresh",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (showAccountStatusAlert && !isProfileSyncing && userProfile != null && !userProfile.isGuest) {
            if (effectiveUserStatus == "pending") {
                item(key = "home_pending_alert", contentType = "alert") {
                    Surface(
                        color = Color(0xFFD97706).copy(alpha = 0.15f),
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFFD97706).copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val alertAmber = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFD97706).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = alertAmber, modifier = Modifier.size(20.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Account Pending Approval", fontWeight = FontWeight.Bold, color = alertAmber, fontSize = 13.5.sp)
                                Text("Your subscription request is being reviewed by the team. Access will unlock shortly.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                            }
                            IconButton(
                                onClick = { dismissAccountStatusBannerFor30Hours() },
                                modifier = Modifier
                                    .size(28.dp)
                                    .tvFocusTarget(
                                        label = "Dismiss Pending Alert",
                                        category = "BUTTON",
                                        actionHint = "OK • Dismiss",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.1f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = alertAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            } else if (effectiveUserStatus == "expired") {
                item(key = "home_expired_alert", contentType = "alert") {
                    Surface(
                        color = Color(0xFFDC2626).copy(alpha = 0.15f),
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFFDC2626).copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val expiredRed = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFDC2626).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = expiredRed, modifier = Modifier.size(20.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Subscription Expired", fontWeight = FontWeight.Bold, color = expiredRed, fontSize = 13.5.sp)
                                Text("Your plan has ended. Renew your plan to continue high-speed streaming.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                            }
                            Button(
                                onClick = onNavigateToMembership,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.tvFocusTarget(
                                    label = "Renew Subscription",
                                    category = "BUTTON",
                                    actionHint = "OK • Renew",
                                    shape = RoundedCornerShape(8.dp),
                                    scaleOnFocus = 1.06f
                                )
                            ) {
                                Text("Renew", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { dismissAccountStatusBannerFor30Hours() },
                                modifier = Modifier
                                    .size(28.dp)
                                    .tvFocusTarget(
                                        label = "Dismiss Expired Alert",
                                        category = "BUTTON",
                                        actionHint = "OK • Dismiss",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.1f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = expiredRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Category Chips (All Catalog, Movies, Series, Filters)
        item(key = "home_category_chips", contentType = "chips") {
            HomeCategoryChips(
                selectedType = selectedType,
                hasActiveFilters = hasActiveFilters,
                showCatalogFilters = homeUiState.showCatalogFilters,
                onSelectCategory = { type ->
                    homeUiState.selectedType = type
                    homeUiState.currentPage = 1
                },
                onToggleFilters = { homeUiState.showCatalogFilters = !homeUiState.showCatalogFilters },
                onClearFilters = { clearAllFilters() }
            )
        }

        // 6. Home Filters Bar (Always visible if search or active filters, or toggled)
        item(key = "home_filters_bar", contentType = "filters") {
            AnimatedVisibility(
                visible = homeUiState.showCatalogFilters || hasActiveFilters,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                HomeFilters(
                    search = search,
                    onSearchChange = {
                        homeUiState.search = it
                        homeUiState.currentPage = 1
                    },
                    sort = sort,
                    onSortChange = {
                        homeUiState.sort = it
                        homeUiState.currentPage = 1
                    },
                    selectedType = selectedType,
                    onTypeChange = {
                        homeUiState.selectedType = it
                        homeUiState.currentPage = 1
                    },
                    selectedGenre = selectedGenre,
                    onGenreChange = {
                        homeUiState.selectedGenre = it
                        homeUiState.currentPage = 1
                    },
                    selectedLanguage = selectedLanguage,
                    onLanguageChange = {
                        homeUiState.selectedLanguage = it
                        homeUiState.currentPage = 1
                    },
                    selectedQuality = selectedQuality,
                    onQualityChange = {
                        homeUiState.selectedQuality = it
                        homeUiState.currentPage = 1
                    },
                    selectedYear = selectedYear,
                    onYearChange = {
                        homeUiState.selectedYear = it
                        homeUiState.currentPage = 1
                    },
                    selectedOttPlatform = selectedOttPlatform,
                    onOttPlatformChange = {
                        homeUiState.selectedOttPlatform = it
                        homeUiState.currentPage = 1
                    },
                    selectedResolution = selectedResolution,
                    onResolutionChange = {
                        homeUiState.selectedResolution = it
                        homeUiState.currentPage = 1
                    },
                    genres = genres,
                    languages = languages,
                    qualities = qualities,
                    uniqueYears = uniqueYears,
                    hasActiveFilters = hasActiveFilters,
                    onClearFilters = { clearAllFilters() },
                    hideSearchInput = true
                )
            }
        }

        // 7. Search Matching Collection Banner
        if (matchingCollections.isNotEmpty()) {
            item(key = "home_matching_collections", contentType = "matching_collections") {
                val matchPurpleIcon = if (isDark) Color(0xFFC084FC) else Color(0xFF7E22CE)
                val matchPurpleText = if (isDark) Color(0xFFE9D5FF) else Color(0xFF6B21A8)
                matchingCollections.forEach { matchCol ->
                    Surface(
                        color = Color(0xFF9333EA).copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFF9333EA).copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .tvFocusTarget(
                                label = "Collection: ${matchCol.title}",
                                category = "COLLECTION",
                                actionHint = "OK • Open",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.02f
                            )
                            .clickable {
                                if (homeUiState.activeModalCollection?.id != matchCol.id) {
                                    homeUiState.collectionModalSortOrder = "default"
                                    coroutineScope.launch { homeUiState.collectionModalGridState.scrollToItem(0) }
                                }
                                homeUiState.activeModalCollection = matchCol
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = matchPurpleIcon, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Matching Collection: ${matchCol.title}", fontWeight = FontWeight.Bold, color = matchPurpleText, fontSize = 12.5.sp)
                                Text("Tap to explore collection.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            }
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = matchPurpleIcon, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // 8. Editorial Content Sections (Only shown on Page 1 when not actively filtering)
        if (!hasActiveFilters && currentPage == 1) {
            // 0. Featured Hero Carousel (Top 5 Trending / Newly Added highlights)
            if (featuredHeroItems.isNotEmpty()) {
                item(key = "home_hero_carousel", contentType = "hero_carousel") {
                    HomeHeroCarousel(
                        featuredItems = featuredHeroItems,
                        userProfile = userProfile,
                        watchLater = watchLater,
                        onContentClick = handleContentOpen,
                        onToggleWatchLater = onToggleWatchLater,
                        onUnlockClick = {
                            if (userProfile != null && !userProfile.isGuest) {
                                onNavigate("top_up")
                            } else {
                                onNavigateToMembership()
                            }
                        },
                        onEnrichFeaturedItems = onEnrichHeroItems,
                        initialPage = homeUiState.heroCurrentPage,
                        onPageChanged = { homeUiState.heroCurrentPage = it }
                    )
                }
            }

            // A. Continue Watching (Recently Viewed with Progress Bars)
            if (recentlyViewedItems.isNotEmpty()) {
                item(key = "home_recently_viewed", contentType = "editorial_row") {
                    RecentlyViewedSection(
                        recentlyViewed = recentlyViewedItems,
                        isVisible = homeUiState.isRecentlyViewedVisible,
                        onToggleVisibility = { homeUiState.isRecentlyViewedVisible = !homeUiState.isRecentlyViewedVisible },
                        onContentClick = handleContentOpen,
                        favorites = favorites,
                        watchLater = watchLater,
                        watched = watchedList,
                        onToggleFavorite = onToggleFavorite,
                        onToggleWatchLater = onToggleWatchLater,
                        userProfile = userProfile,
                        listState = homeUiState.recentlyViewedListState,
                        watchedSet = watchedSet,
                        lastOpenedContentId = homeUiState.lastOpenedContentId,
                        responsiveLayout = responsiveCardLayout
                    )
                }
            }

            // B. Trending Now Row
            if (trendingCollection != null && trendingItems.isNotEmpty()) {
                item(key = "home_trending_row", contentType = "editorial_row") {
                    CollectionRow(
                        title = trendingCollection.title,
                        description = null,
                        icon = Icons.Default.TrendingUp,
                        iconTint = Color(0xFFEC4899),
                        iconBackground = Color(0xFFEC4899).copy(alpha = 0.15f),
                        items = trendingItems,
                        isVisible = homeUiState.isTrendingVisible,
                        onToggleVisibility = { homeUiState.isTrendingVisible = !homeUiState.isTrendingVisible },
                        onContentClick = handleContentOpen,
                        favorites = favorites,
                        watchLater = watchLater,
                        watched = watchedList,
                        onToggleFavorite = onToggleFavorite,
                        onToggleWatchLater = onToggleWatchLater,
                        userProfile = userProfile,
                        scrollKey = "scroll_trending",
                        listState = homeUiState.trendingListState,
                        watchedSet = watchedSet,
                        lastOpenedContentId = homeUiState.lastOpenedContentId,
                        responsiveLayout = responsiveCardLayout,
                        onViewAllClick = {
                            if (homeUiState.activeModalCollection?.id != trendingCollection.id) {
                                homeUiState.collectionModalSortOrder = "default"
                                coroutineScope.launch { homeUiState.collectionModalGridState.scrollToItem(0) }
                            }
                            homeUiState.activeModalCollection = trendingCollection
                        }
                    )
                }
            }

            // C. Newly Added Row
            if (newlyAddedCollection != null && newlyAddedItems.isNotEmpty()) {
                item(key = "home_newly_added_row", contentType = "editorial_row") {
                    CollectionRow(
                        title = newlyAddedCollection.title,
                        description = null,
                        icon = Icons.Default.ElectricBolt,
                        iconTint = Color(0xFF06B6D4),
                        iconBackground = Color(0xFF06B6D4).copy(alpha = 0.15f),
                        items = newlyAddedItems,
                        isVisible = homeUiState.isNewlyAddedVisible,
                        onToggleVisibility = { homeUiState.isNewlyAddedVisible = !homeUiState.isNewlyAddedVisible },
                        onContentClick = handleContentOpen,
                        favorites = favorites,
                        watchLater = watchLater,
                        watched = watchedList,
                        onToggleFavorite = onToggleFavorite,
                        onToggleWatchLater = onToggleWatchLater,
                        userProfile = userProfile,
                        scrollKey = "scroll_newly_added",
                        listState = homeUiState.newlyAddedListState,
                        watchedSet = watchedSet,
                        lastOpenedContentId = homeUiState.lastOpenedContentId,
                        responsiveLayout = responsiveCardLayout,
                        onViewAllClick = {
                            if (homeUiState.activeModalCollection?.id != newlyAddedCollection.id) {
                                homeUiState.collectionModalSortOrder = "default"
                                coroutineScope.launch { homeUiState.collectionModalGridState.scrollToItem(0) }
                            }
                            homeUiState.activeModalCollection = newlyAddedCollection
                        }
                    )
                }
            }

            // D. Curated Collections Overview (only displayed when custom collections exist)
            if (otherCollections.isNotEmpty()) {
                item(key = "home_curated_collections", contentType = "curated_row") {
                    CuratedCollectionsOverview(
                        collections = otherCollections,
                        contentMap = contentMap,
                        isVisible = homeUiState.isCuratedVisible,
                        onToggleVisibility = { homeUiState.isCuratedVisible = !homeUiState.isCuratedVisible },
                        onSelectCollection = { col ->
                            if (homeUiState.activeModalCollection?.id != col.id) {
                                homeUiState.collectionModalSortOrder = "default"
                                coroutineScope.launch { homeUiState.collectionModalGridState.scrollToItem(0) }
                            }
                            homeUiState.activeModalCollection = col
                        },
                        onViewAll = { homeUiState.isCollectionsGridModalOpen = true },
                        listState = homeUiState.curatedListState
                    )
                }
            }

            // E. Coming Soon Section
            item(key = "home_coming_soon", contentType = "coming_soon_row") {
                ComingSoonSection(
                    allContent = allContent,
                    isVisible = homeUiState.isComingSoonVisible,
                    onToggleVisibility = { homeUiState.isComingSoonVisible = !homeUiState.isComingSoonVisible },
                    onContentClick = handleContentOpen,
                    listState = homeUiState.comingSoonListState,
                    filterType = homeUiState.comingSoonFilterType,
                    onFilterTypeChange = { nextFilter ->
                        homeUiState.comingSoonFilterType = nextFilter
                    },
                    tmdbItems = homeUiState.comingSoonItems,
                    isLoadingTmdb = homeUiState.isComingSoonLoading,
                    tmdbError = homeUiState.comingSoonError,
                    libraryIndex = homeUiState.comingSoonLibraryIndex,
                    onRefreshTmdb = {
                        if (!homeUiState.isComingSoonLoading) {
                            coroutineScope.launch {
                                homeUiState.isComingSoonLoading = true
                                homeUiState.comingSoonError = null
                                val activeFilter = homeUiState.comingSoonFilterType
                                val result = tmdbRepository.fetchUpcomingCombinedWithStatus(
                                    context = context,
                                    filter = activeFilter,
                                    forceRefresh = true
                                )
                                homeUiState.comingSoonItems = result.items
                                homeUiState.comingSoonError = result.error
                                homeUiState.comingSoonLoadedFilter = activeFilter
                                homeUiState.isComingSoonLoading = false
                                if (result.error == null) {
                                    Toast.makeText(context, "Coming Soon updated from TMDB", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    onUpdateTmdbItemOtt = { itemId, mediaType, ottPlatform ->
                        homeUiState.comingSoonItems = homeUiState.comingSoonItems.map { existing ->
                            if (existing.id == itemId && existing.mediaType == mediaType) {
                                existing.copy(ottPlatform = ottPlatform)
                            } else existing
                        }
                    },
                    responsiveLayout = responsiveCardLayout
                )
            }
        }

        // 9. Main Catalog Grid Header (with Go to Home button on Page 2+)
        item(key = "home_catalog_grid_header", contentType = "grid_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            hasActiveFilters -> "Search & Filter Results"
                            currentPage > 1 -> "All Movies & Series • Page $currentPage"
                            else -> "All Movies & Series"
                        },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (currentPage > 1) {
                        Button(
                            onClick = {
                                clearAllFilters()
                                homeUiState.currentPage = 1
                                coroutineScope.launch {
                                    homeUiState.listState.animateScrollToItem(0)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = emeraldBtnBg,
                                contentColor = emeraldBtnFg
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .tvFocusTarget(
                                    label = "Go to Home (Page 1)",
                                    category = "BUTTON",
                                    actionHint = "OK • Go Home",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.06f
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChevronLeft,
                                contentDescription = "Go to Home",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Go to Home",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    if (hasActiveFilters) {
                        TextButton(
                            onClick = { clearAllFilters() },
                            modifier = Modifier.tvFocusTarget(
                                label = "Reset Filters",
                                category = "FILTER",
                                actionHint = "OK • Reset",
                                shape = RoundedCornerShape(10.dp),
                                scaleOnFocus = 1.06f
                            )
                        ) {
                            Text("Reset Filters", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }

        // 10. Catalog Grid Items
        if (paginatedItems.isEmpty()) {
            item(key = "home_empty_grid", contentType = "empty_state") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("No titles found", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            text = "Can't find what you want? Request it and we'll notify you as soon as it's uploaded.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (onSubmitMovieRequest != null && userProfile != null && !userProfile.isGuest) {
                                Button(
                                    onClick = {
                                        emptyRequestTitle = search.trim()
                                        emptyRequestType = if (selectedType == "series") "series" else "movie"
                                        showEmptyRequestDialog = true
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFF59E0B),
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.tvFocusTarget(
                                        label = "Request This Title",
                                        category = "ACTION",
                                        actionHint = "OK • Request",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Request Title", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                            OutlinedButton(
                                onClick = { clearAllFilters() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.tvFocusTarget(
                                    label = "Clear All Filters",
                                    category = "FILTER",
                                    actionHint = "OK • Clear",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.05f
                                )
                            ) {
                                Text("Reset Filters")
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = gridRows,
                key = { row -> "grid_row_${row.first().id}_${row.size}" },
                contentType = { "catalog_grid_row" }
            ) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { item ->
                        key(item.id) {
                            val onItemClick = remember(item.id, handleContentOpen) { { handleContentOpen(item.id) } }
                            val onItemFav = remember(item.id, onToggleFavorite) { { onToggleFavorite(item.id) } }
                            val onItemWatchLater = remember(item.id, onToggleWatchLater) { { onToggleWatchLater(item.id) } }
                            Box(modifier = Modifier.weight(1f)) {
                                ContentCard(
                                    content = item,
                                    onClick = onItemClick,
                                    fillWidth = true,
                                    userProfile = userProfile,
                                    selectedYear = selectedYear.takeIf { it.isNotBlank() },
                                    isFavorite = favorites.contains(item.id),
                                    isWatchLater = watchLater.contains(item.id),
                                    isWatched = watchedSet.contains(item.id),
                                    isRecentlyOpened = homeUiState.lastOpenedContentId == item.id,
                                    onToggleFavorite = onItemFav,
                                    onToggleWatchLater = onItemWatchLater,
                                    responsiveLayout = responsiveCardLayout
                                )
                            }
                        }
                    }
                    if (row.size < columnsPerRow) {
                        repeat(columnsPerRow - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 11. Pagination Controls
        if (totalPages > 1) {
            item(key = "home_pagination_controls", contentType = "pagination") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Previous Button
                    OutlinedButton(
                        onClick = {
                            if (homeUiState.currentPage > 1) {
                                homeUiState.currentPage -= 1
                                if (homeUiState.currentPage > 1) {
                                    onClearBackStack()
                                }
                                coroutineScope.launch {
                                    homeUiState.listState.animateScrollToItem(0)
                                }
                            }
                        },
                        enabled = currentPage > 1,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.tvFocusTarget(
                            label = "Previous Page (${(currentPage - 1).coerceAtLeast(1)})",
                            category = "PAGE",
                            actionHint = "OK • Prev",
                            shape = RoundedCornerShape(10.dp),
                            scaleOnFocus = 1.07f
                        )
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Prev", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "Page $currentPage",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    // Next Button
                    Button(
                        onClick = {
                            if (homeUiState.currentPage < totalPages) {
                                homeUiState.currentPage += 1
                                onClearBackStack()
                                coroutineScope.launch {
                                    homeUiState.listState.animateScrollToItem(0)
                                }
                            }
                        },
                        enabled = currentPage < totalPages,
                        colors = ButtonDefaults.buttonColors(containerColor = emeraldBtnBg, contentColor = emeraldBtnFg),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.tvFocusTarget(
                            label = "Next Page (${currentPage + 1})",
                            category = "PAGE",
                            actionHint = "OK • Next",
                            shape = RoundedCornerShape(10.dp),
                            scaleOnFocus = 1.07f
                        )
                    ) {
                        Text("Next", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 12. Unified Support, WhatsApp Channels, Reviews & Version Footer (matching web Home.tsx)
        item(key = "home_support_footer", contentType = "footer") {
            val avgRating = remember(reviews) {
                if (reviews.isNotEmpty()) {
                    String.format(java.util.Locale.US, "%.1f", reviews.map { it.rating }.average())
                } else {
                    "0.0"
                }
            }
            val reviewCount = reviews.size

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Need help or want to renew membership + WhatsApp direct link
                Text(
                    text = "Need help or want to renew membership?",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "WhatsApp: +923416286423",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = emeraldLabel,
                    modifier = Modifier
                        .tvFocusTarget(
                            label = "WhatsApp Support",
                            category = "LINK",
                            actionHint = "OK • Open",
                            shape = RoundedCornerShape(8.dp),
                            scaleOnFocus = 1.06f
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val userDetails = if (userProfile != null && !userProfile.isGuest) {
                                "\n\nMy Details:\nName: ${userProfile.displayName.ifBlank { "N/A" }}\nEmail: ${userProfile.email.ifBlank { "N/A" }}\nPhone: ${userProfile.phone.ifBlank { "N/A" }}"
                            } else ""
                            val msg = "Hi, I need help with MovizNow.$userDetails"
                            com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, "923416286423", msg)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )

                // 2. Join our WhatsApp Channel button + For Updates / For Clips pills
                Surface(
                    color = Color(0xFF25D366),
                    shape = RoundedCornerShape(50),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .tvFocusTarget(
                            label = "Join our WhatsApp Channel",
                            category = "LINK",
                            actionHint = "OK • Open",
                            shape = RoundedCornerShape(50),
                            scaleOnFocus = 1.05f
                        )
                        .clickable {
                            com.moviznow.app.util.ExternalAppLauncher.openUrl(context, "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Message,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Join our WhatsApp Channel",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Emerald500.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .tvFocusTarget(
                                label = "For Updates",
                                category = "LINK",
                                actionHint = "OK • Open",
                                shape = RoundedCornerShape(50),
                                scaleOnFocus = 1.06f
                            )
                            .clickable {
                                com.moviznow.app.util.ExternalAppLauncher.openUrl(context, "https://whatsapp.com/channel/0029VbBU43bHFxOwOghfmD1I")
                            }
                    ) {
                        Text(
                            text = "For Updates",
                            color = emeraldLabel,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }

                    Surface(
                        color = Color(0xFFA855F7).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFA855F7).copy(alpha = 0.35f)),
                        modifier = Modifier
                            .tvFocusTarget(
                                label = "For Clips",
                                category = "LINK",
                                actionHint = "OK • Open",
                                shape = RoundedCornerShape(50),
                                scaleOnFocus = 1.06f
                            )
                            .clickable {
                                com.moviznow.app.util.ExternalAppLauncher.openUrl(context, "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ")
                            }
                    ) {
                        Text(
                            text = "For Clips",
                            color = Color(0xFFA855F7),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                }

                // 3. Reviews Summary Block (Clickable -> Reviews Screen)
                Column(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .tvFocusTarget(
                            label = "User Reviews ($avgRating ★)",
                            category = "BUTTON",
                            actionHint = "OK • Open",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.05f
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onNavigateToReviews() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = avgRating,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(5) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFFACC15),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Based on $reviewCount reviews",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 4. Legal & Info Links Row: About • Contact • Terms of Service • Privacy Policy (single line)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        "About" to "about",
                        "Contact" to "contact",
                        "Terms of Service" to "terms",
                        "Privacy Policy" to "privacy"
                    ).forEachIndexed { idx, (label, route) ->
                        if (idx > 0) {
                            Text(
                                text = "•",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .tvFocusTarget(
                                    label = label,
                                    category = "LINK",
                                    actionHint = "OK • Open",
                                    shape = RoundedCornerShape(6.dp),
                                    scaleOnFocus = 1.08f
                                )
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onNavigate(route) }
                                .padding(horizontal = 3.dp, vertical = 2.dp)
                        )
                    }
                }

                // 5. Version Pill Button + Last Updated Timestamp (on next line below version)
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .tvFocusTarget(
                                label = "App Version v${com.moviznow.app.BuildConfig.VERSION_NAME}",
                                category = "BUTTON",
                                actionHint = "OK • Info",
                                shape = RoundedCornerShape(8.dp),
                                scaleOnFocus = 1.06f
                            )
                            .clickable { homeUiState.isVersionModalOpen = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Version Info",
                                tint = Emerald500,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "v${com.moviznow.app.BuildConfig.VERSION_NAME}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (lastExportedAtPkt.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Emerald500)
                                )
                                Text(
                                    text = "Updated: $lastExportedAtPkt",
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

    VersionInfoModal(
        isOpen = homeUiState.isVersionModalOpen,
        onClose = { homeUiState.isVersionModalOpen = false }
    )

    if (showEmptyRequestDialog && onSubmitMovieRequest != null) {
        AlertDialog(
            onDismissRequest = { if (!emptyRequestSubmitting) showEmptyRequestDialog = false },
            title = {
                Text(
                    text = "Request Movie or Series",
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Submit a request and we'll send you a push notification as soon as it's uploaded.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = emptyRequestTitle,
                        onValueChange = { emptyRequestTitle = it },
                        label = { Text("Title Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("movie" to "Movie", "series" to "Web Series").forEach { (typeVal, label) ->
                            FilterChip(
                                selected = emptyRequestType == typeVal,
                                onClick = { emptyRequestType = typeVal },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = emptyRequestTitle.isNotBlank() && !emptyRequestSubmitting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = emeraldBtnBg,
                        contentColor = emeraldBtnFg
                    ),
                    onClick = {
                        emptyRequestSubmitting = true
                        onSubmitMovieRequest(emptyRequestTitle.trim(), emptyRequestType, "") { ok, err ->
                            emptyRequestSubmitting = false
                            if (ok) {
                                showEmptyRequestDialog = false
                                Toast.makeText(context, "Request submitted! We'll alert you once added.", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, err ?: "Unable to submit request", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) {
                    Text(if (emptyRequestSubmitting) "Sending..." else "Submit Request", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !emptyRequestSubmitting,
                    onClick = { showEmptyRequestDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private suspend fun LazyListState.scrollToIndexSafely(targetIndex: Int = 0) {
    val safeIndex = targetIndex.coerceAtLeast(0)
    // Yield one frame so Compose finishes key-anchored layout adjustments after list mutations
    withFrameNanos { }
    val total = layoutInfo.totalItemsCount
    val clamped = if (total > 0) safeIndex.coerceAtMost(total - 1) else 0
    if (layoutInfo.visibleItemsInfo.isNotEmpty()) {
        animateScrollToItem(clamped, 0)
    } else {
        scrollToItem(clamped, 0)
    }
}

private suspend fun LazyGridState.scrollToIndexSafely(targetIndex: Int = 0) {
    val safeIndex = targetIndex.coerceAtLeast(0)
    // Yield one frame so Compose finishes key-anchored layout adjustments after grid mutations
    withFrameNanos { }
    val total = layoutInfo.totalItemsCount
    val clamped = if (total > 0) safeIndex.coerceAtMost(total - 1) else 0
    if (layoutInfo.visibleItemsInfo.isNotEmpty()) {
        animateScrollToItem(clamped, 0)
    } else {
        scrollToItem(clamped, 0)
    }
}
