package com.moviznow.app.ui.screens

import android.content.Intent
import com.moviznow.app.BuildConfig
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Recommend
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.moviznow.app.ui.components.LocalTvFocusController
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.download.DownloadedMediaMatcher
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.extractor.StreamExtractor
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.ExtractionResult
import com.moviznow.app.data.model.InAppPlaybackSession
import com.moviznow.app.data.model.PlayerQualityOption
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.model.TrailerItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.repository.ImdbRatingRepository
import com.moviznow.app.data.repository.Play4uRepository
import com.moviznow.app.data.util.AutoMetadataEnricher
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.LinkSlotDescriptor
import com.moviznow.app.data.util.LinkSlotScope
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.data.util.UpcomingSubscriptionManager
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.ExtractionErrorDialog
import com.moviznow.app.ui.components.FailedExtractionInfo
import com.moviznow.app.ui.components.PlaybackOptionsModal
import com.moviznow.app.ui.components.details.ContactSupportButtons
import com.moviznow.app.ui.components.details.DetailsHeroBanner
import com.moviznow.app.ui.components.details.MovieSpecificationsCard
import com.moviznow.app.ui.components.details.PosterLightboxModal
import com.moviznow.app.ui.components.details.SharePreviewModal
import com.moviznow.app.ui.components.details.StreamLinkActionCard
import com.moviznow.app.ui.components.details.TelegramDownloadModal
import com.moviznow.app.ui.components.details.TrailerVideoPopupModal
import com.moviznow.app.ui.components.details.seasonProgressItems
import com.moviznow.app.ui.components.details.sortStreamLinksBySize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private const val EXTRACTION_CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutes
private val streamExtractionCache = ConcurrentHashMap<String, Pair<Long, ExtractionResult>>()

private data class SharePreviewConfig(
    val isOpen: Boolean = false,
    val title: String = "Share Content",
    val contentTitle: String = "",
    val posterUrl: String? = null,
    val text: String = "",
    val shareSubject: String = ""
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieDetailsScreen(
    content: ContentItem,
    recommended: List<ContentItem>,
    userProfile: UserProfile? = null,
    isFavorite: Boolean,
    isWatchLater: Boolean,
    isWatched: Boolean,
    watchedEpisodeIds: Set<String> = emptySet(),
    favoritesSet: Set<String> = emptySet(),
    watchLaterSet: Set<String> = emptySet(),
    listState: LazyListState = rememberLazyListState(),
    initialSelectedSeasonNumber: Int? = null,
    onSelectedSeasonChanged: ((Int) -> Unit)? = null,
    onBackClick: () -> Unit,
    onHomeClick: () -> Unit = onBackClick,
    onToggleFavorite: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onToggleWatched: () -> Unit,
    onToggleEpisodeWatched: (String) -> Unit = {},
    onToggleFavoriteItem: ((String) -> Unit)? = null,
    onToggleWatchLaterItem: ((String) -> Unit)? = null,
    onFilterClick: ((filterType: String, value: String) -> Unit)? = null,
    onStreamLinkClick: (StreamLink) -> Unit,
    onPlayInAppDirectly: ((url: String, title: String) -> Unit)? = null,
    onPlaySessionInApp: ((InAppPlaybackSession) -> Unit)? = null,
    onPlayFuInApp: ((url: String, title: String) -> Unit)? = null,
    onRecommendedClick: (String) -> Unit,
    onLoginPrompt: () -> Unit = {},
    cartItems: List<com.moviznow.app.data.model.OrderItemRecord> = emptyList(),
    movieFee: Int = 50,
    seasonFee: Int = 100,
    onAddToCart: (com.moviznow.app.data.model.OrderItemRecord) -> Unit = {},
    onNavigateToMembership: () -> Unit = {},
    onNavigateToCart: () -> Unit = {},
    onNavigateToContact: () -> Unit = {},
    onNavigateToReviews: () -> Unit = {},
    onNavigateToFavorites: (() -> Unit)? = null,
    onNavigateToWatchLater: (() -> Unit)? = null,
    onNavigateToDownloads: () -> Unit = {},
    onToggleUpcomingSubscription: ((String) -> Unit)? = null,
    onContentUpdated: (ContentItem) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White

    // Instant cached lookup on Frame 1 (5-day IMDb/OTT + 3-day TMDB/MovieDetails cache)
    val initialCachedMeta = remember(content.id) {
        ImdbRatingRepository.getCachedRating(context, content.id)
    }

    var currentContent by remember(content.id) {
        val enrichedFromCache = AutoMetadataEnricher.applyCachedEnrichment(context, content)
        val mergedRating = enrichedFromCache.rating.ifBlank { initialCachedMeta?.rating.orEmpty() }
        val mergedOtt = enrichedFromCache.ottPlatform.ifBlank { initialCachedMeta?.ottPlatform.orEmpty() }
        val mergedImdbId = enrichedFromCache.imdbId.ifBlank { initialCachedMeta?.imdbId.orEmpty() }
        val mergedImdbUrl = enrichedFromCache.imdbUrl.ifBlank {
            if (mergedImdbId.isNotBlank()) "https://www.imdb.com/title/$mergedImdbId" else ""
        }
        mutableStateOf(
            if (
                mergedRating != enrichedFromCache.rating ||
                mergedOtt != enrichedFromCache.ottPlatform ||
                mergedImdbId != enrichedFromCache.imdbId ||
                mergedImdbUrl != enrichedFromCache.imdbUrl
            ) {
                enrichedFromCache.copy(
                    rating = mergedRating,
                    ottPlatform = mergedOtt,
                    imdbId = mergedImdbId,
                    imdbUrl = mergedImdbUrl
                )
            } else {
                enrichedFromCache
            }
        )
    }
    var imdbRating by remember(content.id) {
        mutableStateOf(currentContent.rating.ifBlank { initialCachedMeta?.rating.orEmpty() })
    }

    LaunchedEffect(content) {
        val enrichedFromCache = AutoMetadataEnricher.applyCachedEnrichment(context, content)
        val cachedMeta = ImdbRatingRepository.getCachedRating(context, content.id)
        val mergedRating = enrichedFromCache.rating.ifBlank { cachedMeta?.rating.orEmpty() }
        val mergedOtt = enrichedFromCache.ottPlatform.ifBlank { cachedMeta?.ottPlatform.orEmpty() }
        val mergedImdbId = enrichedFromCache.imdbId.ifBlank { cachedMeta?.imdbId.orEmpty() }
        val mergedImdbUrl = enrichedFromCache.imdbUrl.ifBlank {
            if (mergedImdbId.isNotBlank()) "https://www.imdb.com/title/$mergedImdbId" else ""
        }
        val updatedContent = enrichedFromCache.copy(
            rating = mergedRating,
            ottPlatform = mergedOtt,
            imdbId = mergedImdbId,
            imdbUrl = mergedImdbUrl
        )
        if (updatedContent != currentContent) {
            currentContent = updatedContent
            if (mergedRating.isNotBlank() && mergedRating != imdbRating) {
                imdbRating = mergedRating
            }
        }
    }
    var play4uUrl by remember(content.id) { mutableStateOf<String?>(null) }
    var fetchingImdb by remember(content.id) { mutableStateOf(false) }
    var isEnriching by remember(content.id) { mutableStateOf(false) }
    var galleryImages by remember(content.id) {
        val cachedGallery = AutoMetadataEnricher.getCachedGalleryImages(context, content.id).orEmpty()
        mutableStateOf(
            if (cachedGallery.isNotEmpty()) {
                cachedGallery
            } else {
                listOfNotNull(
                    currentContent.posterUrl.takeIf { it.isNotBlank() },
                    currentContent.backdropUrl.takeIf { it.isNotBlank() && it != currentContent.posterUrl }
                )
            }
        )
    }

    val settingsManager = remember {
        (context.applicationContext as? com.moviznow.app.MovizNowApp)?.settingsManager
            ?: com.moviznow.app.data.context.SettingsManager(context)
    }
    val appSettings by settingsManager.settings.collectAsState()
    val langMgr = remember {
        (context.applicationContext as? com.moviznow.app.MovizNowApp)?.languageManager
            ?: com.moviznow.app.data.context.LanguageManager(context)
    }

    // Modal & Extraction states
    var showPosterLightbox by remember { mutableStateOf(false) }
    var sharePreviewConfig by remember {
        mutableStateOf(
            SharePreviewConfig(
                isOpen = false,
                title = "Share Content",
                contentTitle = "",
                posterUrl = null,
                text = "",
                shareSubject = ""
            )
        )
    }
    var isConSharing by remember { mutableStateOf(false) }
    var showTrailerPopup by remember { mutableStateOf(false) }
    var showTrailerSelectionModal by remember { mutableStateOf(false) }
    var activeTrailerUrl by remember(content.id) { mutableStateOf(currentContent.trailerUrl) }
    var activeTrailerTitle by remember(content.id) { mutableStateOf(currentContent.title) }
    var showTelegramDownloadModal by remember { mutableStateOf(false) }
    var selectedTelegramLink by remember { mutableStateOf<StreamLink?>(null) }
    var selectedTelegramSubtitle by remember { mutableStateOf<String?>(null) }
    var selectedTelegramSlot by remember { mutableStateOf<LinkSlotDescriptor?>(null) }

    var showPlaybackModal by remember { mutableStateOf(false) }
    var activePlaybackTitle by remember { mutableStateOf("") }
    var activePlaybackUrl by remember { mutableStateOf("") }
    var activePlaybackSourceUrl by remember { mutableStateOf("") }
    var activePlaybackLinkName by remember { mutableStateOf("") }
    var activePlaybackRawLinkName by remember { mutableStateOf("") }
    var activePlaybackLinkSize by remember { mutableStateOf("") }
    var activeCandidates by remember { mutableStateOf<List<CandidateLink>>(emptyList()) }
    var activePlaybackContentKey by remember { mutableStateOf("") }
    var activePlaybackLinkId by remember { mutableStateOf("") }
    var activePlaybackSeasonNumber by remember { mutableStateOf<Int?>(null) }
    var activePlaybackEpisode by remember { mutableStateOf<EpisodeItem?>(null) }
    var activePlaybackQualityOptions by remember { mutableStateOf<List<PlayerQualityOption>>(emptyList()) }
    var activePlaybackIsZip by remember { mutableStateOf(false) }
    var activePlaybackIsMkv by remember { mutableStateOf(false) }
    var activePlaybackSlotScope by remember { mutableStateOf("") }
    var activePlaybackLinkIndex by remember { mutableStateOf<Int?>(null) }
    var extractingLinkId by remember { mutableStateOf<String?>(null) }
    var isDirectPlaying by remember { mutableStateOf(false) }
    var showExtractionErrorDialog by remember { mutableStateOf(false) }
    var failedExtractionInfo by remember { mutableStateOf<FailedExtractionInfo?>(null) }
    val firestoreRepo = remember {
        (context.applicationContext as? com.moviznow.app.MovizNowApp)?.firestoreRepository
    }

    fun isLinkReported(
        linkId: String,
        linkUrl: String,
        linkName: String = "",
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): Boolean {
        val cleanUrl = linkUrl.trim()
        val cleanId = linkId.trim()
        val contentIdTrimmed = currentContent.id.trim()
        val expectedClid = com.moviznow.app.data.util.ClickHistoryUtils.formatReportedLinkClid(
            contentId = contentIdTrimmed,
            linkName = linkName.ifBlank { "Link" },
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
        val pending = com.moviznow.app.data.util.SafeStorage.getInstance(context).getPendingReportedLinks().orEmpty()
        return (userProfile?.reported_links.orEmpty() + pending).any { r ->
            if (!r.status.equals("pending", ignoreCase = true)) return@any false
            val matchesClid = r.clid.isNotBlank() && linkName.isNotBlank() && r.clid.trim().equals(expectedClid, ignoreCase = true)
            val sameContent = r.contentId.isBlank() || contentIdTrimmed.isBlank() || r.contentId.trim() == contentIdTrimmed
            val matchesLegacy = sameContent && (
                (r.linkId.isNotBlank() && cleanId.isNotBlank() && cleanId != "unknown" && cleanId != "sample" && r.linkId.trim() == cleanId) ||
                    (cleanUrl.isNotBlank() && r.linkUrl.orEmpty().trim() == cleanUrl)
                )
            matchesClid || matchesLegacy
        }
    }

    // Locked Content Dialog state
    var showLockedDialog by remember { mutableStateOf(false) }
    var lockedDialogTitle by remember { mutableStateOf("") }
    var lockedDialogMessage by remember { mutableStateOf("") }
    var lockedDialogActionLabel by remember { mutableStateOf("") }
    var lockedDialogActionType by remember { mutableStateOf(RoleUtils.ActionType.NONE) }

    // Role & Access evaluation matching web MovieDetails.tsx
    val isGuest = remember(userProfile) { com.moviznow.app.util.RoleUtils.isGuestUser(userProfile) }
    val canPlay = remember(userProfile, currentContent) {
        RoleUtils.canUserStreamContent(userProfile, currentContent)
    }
    val canTranslate = remember(userProfile) {
        RoleUtils.canUserUseAiTranslation(userProfile)
    }

    // ContentShareModal availability: hidden until Status is Active of any role and conshare == true (not pending or expired)
    val canConShare = remember(userProfile) {
        if (userProfile == null) false
        else {
            val status = userProfile.effectiveStatus.lowercase().trim()
            status == "active" && userProfile.conshare
        }
    }

    // Valid movie links & upcoming detection matching web MovieDetails.tsx
    val validMovieLinks = remember(currentContent.movieLinks) {
        sortStreamLinksBySize(
            currentContent.movieLinks.filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
        )
    }
    val isSeriesContent = remember(currentContent.type, currentContent.seasons) {
        currentContent.type.equals("series", ignoreCase = true) || currentContent.seasons.isNotEmpty()
    }
    val hasAnyLinks = remember(validMovieLinks, currentContent.seasons) {
        validMovieLinks.isNotEmpty() || currentContent.seasons.any { s ->
            CatalogLinkSanitizer.seasonHasPlayableLinks(s)
        }
    }
    val isFutureRelease = remember(currentContent.releaseDate) {
        ContentFormatters.isFutureAirDate(currentContent.releaseDate)
    }
    val isUpcomingContent = remember(currentContent.isUpcoming, currentContent.status, hasAnyLinks, isFutureRelease, currentContent.releaseDate) {
        if (hasAnyLinks) {
            false
        } else if (!isFutureRelease && currentContent.releaseDate.isNotBlank()) {
            false
        } else {
            currentContent.isUpcoming ||
                    currentContent.status.equals("upcoming", ignoreCase = true) ||
                    currentContent.status.equals("coming_soon", ignoreCase = true) ||
                    isFutureRelease
        }
    }

    var isSubscribedUpcoming by remember(currentContent.id, userProfile?.upcomingSubscriptions) {
        mutableStateOf(
            UpcomingSubscriptionManager.isSubscribed(context, currentContent.id, null, null) ||
                    (userProfile?.upcomingSubscriptions?.contains(currentContent.id) == true)
        )
    }

    fun handleToggleUpcomingSubscription() {
        val newLocalState = UpcomingSubscriptionManager.toggleSubscription(
            context,
            currentContent.id,
            null,
            null
        )
        isSubscribedUpcoming = newLocalState
        onToggleUpcomingSubscription?.invoke(currentContent.id)
        Toast.makeText(
            context,
            if (newLocalState) "Subscribed! We'll notify you when ${currentContent.title} is available."
            else "Removed from Coming Soon notifications",
            Toast.LENGTH_SHORT
        ).show()
    }

    // Collect all trailers (content trailers + main trailerUrl + season trailers) matching web MovieDetails.tsx lines 2107-2122
    val allTrailers = remember(currentContent.trailers, currentContent.trailerUrl, currentContent.seasons) {
        val list = mutableListOf<TrailerItem>()
        currentContent.trailers.filter { it.url.isNotBlank() }.forEach { list.add(it) }
        if (currentContent.trailerUrl.isNotBlank() && list.none { it.url == currentContent.trailerUrl }) {
            list.add(0, TrailerItem(id = "main", url = currentContent.trailerUrl, title = "Official Trailer"))
        }
        currentContent.seasons.forEach { season ->
            if (season.trailerUrl.isNotBlank() && list.none { it.url == season.trailerUrl }) {
                list.add(
                    TrailerItem(
                        id = "season_${season.seasonNumber}",
                        url = season.trailerUrl,
                        title = "Season ${season.seasonNumber} Trailer",
                        seasonNumber = season.seasonNumber
                    )
                )
            }
        }
        list
    }

    val sampleLinkUrl = remember(currentContent.sampleUrl, currentContent.movieLinks) {
        val rawSample = currentContent.sampleUrl.ifBlank {
            currentContent.movieLinks.firstOrNull { it.isSample || it.id == "sample" }?.url.orEmpty()
        }.trim()
        rawSample.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
    }
    val hasPlayableSample = remember(currentContent) {
        CatalogLinkSanitizer.contentHasPlayableSample(currentContent)
    }

    // Unified Non-blocking Background Missing Details Enrichment:
    // Uses TMDB API key from tmdbClient.ts + multi-title/yearless search + OMDb + KinoCheck + 3-day cache
    LaunchedEffect(content.id) {
        ImdbRatingRepository.touchImdbOttUsage(context, content.id)

        // Step 1: If IMDb rating, OTT, or IMDb ID is missing, start silent OMDb check
        if (
            imdbRating.isBlank() ||
            currentContent.ottPlatform.isBlank() ||
            (currentContent.imdbId.isBlank() && currentContent.imdbUrl.isBlank())
        ) {
            val result = withContext(Dispatchers.IO) {
                ImdbRatingRepository.fetchRating(
                    context = context,
                    contentId = currentContent.id,
                    imdbId = currentContent.imdbId.ifBlank { currentContent.imdbUrl },
                    title = currentContent.title,
                    year = currentContent.year
                )
            }
            if (result != null) {
                if (result.rating.isNotBlank() && result.rating != imdbRating) {
                    imdbRating = result.rating
                }
                val updatedRating = currentContent.rating.ifBlank { result.rating }
                val updatedOtt = currentContent.ottPlatform.ifBlank { result.ottPlatform.orEmpty() }
                val updatedImdbId = currentContent.imdbId.ifBlank { result.imdbId.orEmpty() }
                val updatedImdbUrl = currentContent.imdbUrl.ifBlank {
                    if (updatedImdbId.isNotBlank()) "https://www.imdb.com/title/$updatedImdbId" else ""
                }
                if (
                    updatedRating != currentContent.rating ||
                    updatedOtt != currentContent.ottPlatform ||
                    updatedImdbId != currentContent.imdbId ||
                    updatedImdbUrl != currentContent.imdbUrl
                ) {
                    val updatedStep1 = currentContent.copy(
                        rating = updatedRating,
                        ottPlatform = updatedOtt,
                        imdbId = updatedImdbId,
                        imdbUrl = updatedImdbUrl
                    )
                    currentContent = updatedStep1
                    onContentUpdated(updatedStep1)
                }
            }
        }

        // Step 2: Silent TMDB + KinoCheck + OMDb + Series Seasons/Upcoming Episodes enrichment
        val needsMeta = AutoMetadataEnricher.needsEnrichment(currentContent)
        val needsGallery = galleryImages.size <= 2
        if (needsMeta || needsGallery) {
            val enriched = withContext(Dispatchers.IO) {
                AutoMetadataEnricher.enrichContentItem(context, currentContent)
            }
            val updatedGallery = withContext(Dispatchers.IO) {
                AutoMetadataEnricher.getCachedGalleryImages(context, currentContent.id).orEmpty()
            }

            if (updatedGallery.isNotEmpty() && updatedGallery != galleryImages) {
                galleryImages = updatedGallery
            }
            if (enriched != currentContent) {
                currentContent = enriched
                if (enriched.rating.isNotBlank() && enriched.rating != imdbRating) {
                    imdbRating = enriched.rating
                }
                onContentUpdated(enriched)
            }
        }
    }

    // Check Play4U availability as soon as an IMDb ID is present (or after background IMDb fetch finishes)
    val resolvedImdbId = remember(currentContent.imdbId, currentContent.imdbUrl) {
        Play4uRepository.extractImdbId(currentContent.imdbId, currentContent.imdbUrl)
    }
    LaunchedEffect(content.id, resolvedImdbId) {
        if (resolvedImdbId.isNullOrBlank()) {
            play4uUrl = null
        } else {
            play4uUrl = Play4uRepository.getCachedAvailability(resolvedImdbId)
            play4uUrl = Play4uRepository.checkAvailability(resolvedImdbId)
        }
    }

    var lockedDialogSeasonNumber by remember { mutableStateOf<Int?>(null) }
    val isUserStatusActive = remember(userProfile?.status, userProfile?.expiryDate) {
        userProfile != null && userProfile.effectiveStatus.equals("active", ignoreCase = true) && !userProfile.isExpired
    }

    // Access check helper
    fun verifyAccess(link: StreamLink? = null, seasonNumber: Int? = null): Boolean {
        val eligibility = RoleUtils.checkEligibility(
            profile = userProfile,
            content = currentContent,
            link = link,
            seasonNumber = seasonNumber
        )
        if (eligibility.isEligible) return true

        lockedDialogTitle = eligibility.title
        lockedDialogMessage = eligibility.message
        lockedDialogActionLabel = eligibility.actionLabel
        lockedDialogActionType = eligibility.actionType
        lockedDialogSeasonNumber = seasonNumber
        showLockedDialog = true
        return false
    }

    // Unified Play / Download handler with R2 slot extraction, 10-minute cache, and per-link spinner
    fun handleLinkAction(
        link: StreamLink,
        label: String,
        linkKey: String,
        seasonNumber: Int? = null,
        episode: EpisodeItem? = null,
        isZip: Boolean = false,
        isMkv: Boolean = false,
        slotIndex: Int? = null
    ) {
        if (!verifyAccess(link = link, seasonNumber = seasonNumber)) return

        if (!CatalogLinkSanitizer.hasPlayableLink(link)) {
            Toast.makeText(context, "Stream link is unavailable", Toast.LENGTH_SHORT).show()
            return
        }

        val rawUrl = link.url.trim()
        val safeSourceUrl = rawUrl.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
        val slotScopeEnum = when {
            link.isSample || link.id.equals("sample", ignoreCase = true) -> LinkSlotScope.SAMPLE
            link.id.equals("folder", ignoreCase = true) -> LinkSlotScope.FOLDER
            episode != null && seasonNumber != null -> LinkSlotScope.EPISODE
            isZip && seasonNumber != null -> LinkSlotScope.ZIP
            isMkv && seasonNumber != null -> LinkSlotScope.MKV
            else -> LinkSlotScope.MOVIE
        }

        val resolvedOrigIndex = slotIndex ?: link.linkIndex ?: when (slotScopeEnum) {
            LinkSlotScope.EPISODE -> episode?.links?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.ZIP -> currentContent.seasons.firstOrNull { it.seasonNumber == seasonNumber }?.seasonZipLinks?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.MKV -> currentContent.seasons.firstOrNull { it.seasonNumber == seasonNumber }?.seasonMkvLinks?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.MOVIE -> currentContent.movieLinks.indexOf(link).takeIf { it >= 0 }
            else -> null
        } ?: 0

        val slot = CatalogLinkSanitizer.buildSlotDescriptor(
            scope = slotScopeEnum,
            link = link,
            fallbackIndex = resolvedOrigIndex,
            seasonNumber = seasonNumber,
            episodeNumber = episode?.episodeNumber
        )
        val slotCacheKey = slot.cacheKey(currentContent.id)
        val sizeDisplay = if (link.size.isNotBlank()) "${link.size} ${link.unit}".trim() else ""
        val resolvedQuality = ContentFormatters.resolvePlaybackQuality(link.name, currentContent.quality)
        val stableLinkId = link.id.ifBlank { "${slot.scope.apiValue}_${slot.linkIndex ?: 0}" }

        val contentKey = when {
            episode != null && seasonNumber != null ->
                PlaybackProgressStore.episodeKey(currentContent.id, seasonNumber, episode.episodeNumber)
            seasonNumber != null ->
                PlaybackProgressStore.seasonPackKey(currentContent.id, seasonNumber)
            link.isSample || link.id == "sample" ->
                "sample_${currentContent.id}"
            else ->
                PlaybackProgressStore.movieKey(currentContent.id)
        }

        val siblingLinks: List<StreamLink> = when {
            episode != null -> sortStreamLinksBySize(episode.links.filter { CatalogLinkSanitizer.hasPlayableLink(it) && !it.isSample && it.id != "sample" })
                .ifEmpty { listOf(link) }
            isMkv && seasonNumber != null -> {
                val matchedSeason = currentContent.seasons.firstOrNull { it.seasonNumber == seasonNumber }
                sortStreamLinksBySize(
                    matchedSeason?.seasonMkvLinks.orEmpty().filter { CatalogLinkSanitizer.hasPlayableLink(it) && !it.isSample && it.id != "sample" }
                ).ifEmpty { listOf(link) }
            }
            seasonNumber != null || link.isSample || link.id == "sample" -> listOf(link)
            else -> validMovieLinks.ifEmpty { listOf(link) }
        }

        val siblingOriginalList: List<StreamLink> = when {
            episode != null -> episode.links
            isMkv && seasonNumber != null -> currentContent.seasons.firstOrNull { it.seasonNumber == seasonNumber }?.seasonMkvLinks.orEmpty()
            isZip && seasonNumber != null -> currentContent.seasons.firstOrNull { it.seasonNumber == seasonNumber }?.seasonZipLinks.orEmpty()
            else -> currentContent.movieLinks
        }

        fun buildQualityOptions(
            activeResult: ExtractionResult?,
            localSources: List<com.moviznow.app.data.download.LocalMediaSource>
        ): List<PlayerQualityOption> {
            val onlineOpts = siblingLinks.mapIndexed { idx, lk ->
                val lkSafeRaw = lk.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                val lkOrigIdx = siblingOriginalList.indexOf(lk).takeIf { it >= 0 } ?: idx
                val lkSlot = CatalogLinkSanitizer.buildSlotDescriptor(
                    scope = slotScopeEnum,
                    link = lk,
                    fallbackIndex = lkOrigIdx,
                    seasonNumber = seasonNumber,
                    episodeNumber = episode?.episodeNumber
                )
                val lkSlotKey = lkSlot.cacheKey(currentContent.id)
                val lkStableId = lk.id.ifBlank { "${lkSlot.scope.apiValue}_${lkSlot.linkIndex ?: idx}" }
                val cached = if (lkStableId == stableLinkId && activeResult != null) activeResult
                else StreamExtractor.getCachedSlotExtraction(currentContent.id, lkSlot)
                    ?: streamExtractionCache[lkSlotKey]?.second
                    ?: if (lkSafeRaw.isNotBlank()) StreamExtractor.getCachedExtraction(lkSafeRaw) ?: streamExtractionCache[lkSafeRaw]?.second else null
                val qName = ContentFormatters.resolvePlaybackQuality(lk.name, currentContent.quality)
                    .ifBlank { lk.name.ifBlank { "Standard" } }
                val sz = if (lk.size.isNotBlank()) "${lk.size} ${lk.unit}".trim() else ""
                PlayerQualityOption(
                    id = lkStableId,
                    label = lk.name.ifBlank { qName },
                    qualityName = qName,
                    sizeText = sz,
                    rawUrl = lkSafeRaw,
                    resolvedUrl = cached?.directUrl,
                    candidates = cached?.candidates.orEmpty(),
                    slotScope = lkSlot.scope.apiValue,
                    seasonNumber = lkSlot.seasonNumber,
                    episodeNumber = lkSlot.episodeNumber,
                    linkIndex = lkSlot.linkIndex
                )
            }
            return DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(onlineOpts, localSources)
        }

        fun openModalWith(
            result: ExtractionResult?,
            localSources: List<com.moviznow.app.data.download.LocalMediaSource>,
            localDirectUri: String? = null
        ) {
            activePlaybackTitle = label
            activePlaybackLinkName = resolvedQuality
            activePlaybackRawLinkName = link.name.trim().ifBlank { resolvedQuality }
            activePlaybackLinkSize = sizeDisplay
            activePlaybackUrl = localDirectUri
                ?: (if (result != null) StreamExtractor.pickBestStreamUrl(result, safeSourceUrl) else safeSourceUrl)
            activePlaybackSourceUrl = safeSourceUrl
            activeCandidates = if (localDirectUri != null) emptyList() else result?.candidates.orEmpty()
            activePlaybackContentKey = contentKey
            activePlaybackLinkId = stableLinkId
            activePlaybackSeasonNumber = seasonNumber
            activePlaybackEpisode = episode
            activePlaybackIsZip = isZip
            activePlaybackIsMkv = isMkv
            activePlaybackSlotScope = slot.scope.apiValue
            activePlaybackLinkIndex = slot.linkIndex
            activePlaybackQualityOptions = buildQualityOptions(result, localSources)
            showPlaybackModal = true
        }

        val canCrossMatchLocal = !isZip && !isMkv && !link.isSample && link.id != "sample"
        val now = System.currentTimeMillis()
        val cachedEntry = (
            streamExtractionCache[slotCacheKey]?.takeIf { (now - it.first) < EXTRACTION_CACHE_TTL_MS }?.second
                ?: StreamExtractor.getCachedSlotExtraction(currentContent.id, slot)
                ?: if (safeSourceUrl.isNotBlank()) {
                    streamExtractionCache[safeSourceUrl]?.takeIf { (now - it.first) < EXTRACTION_CACHE_TTL_MS }?.second
                        ?: StreamExtractor.getCachedExtraction(safeSourceUrl)
                } else null
            )?.takeIf { StreamExtractor.hasValidExtractedStream(it, if (safeSourceUrl.isNotBlank()) safeSourceUrl else "") }

        scope.launch {
            val localSources = if (canCrossMatchLocal) {
                if (episode != null && seasonNumber != null) {
                    DownloadedMediaMatcher.findLocalSourcesForEpisode(context, currentContent, seasonNumber, episode)
                } else if (seasonNumber == null) {
                    DownloadedMediaMatcher.findLocalSourcesForMovie(context, currentContent)
                } else {
                    emptyList()
                }
            } else emptyList()

            val matchingReadyLocal = localSources.firstOrNull { src ->
                !src.fileUri.isNullOrBlank() &&
                    DownloadedMediaMatcher.doesSourceMatchLink(src, safeSourceUrl, resolvedQuality)
            }

            if (matchingReadyLocal?.fileUri != null) {
                openModalWith(cachedEntry, localSources, localDirectUri = matchingReadyLocal.fileUri)
                return@launch
            }

            if (safeSourceUrl.isNotBlank() && !HubcloudExtractor.isExtractablePageUrl(safeSourceUrl)) {
                openModalWith(cachedEntry ?: ExtractionResult(originalUrl = safeSourceUrl, isSuccess = true, directUrl = safeSourceUrl), localSources)
                return@launch
            }

            if (cachedEntry != null) {
                openModalWith(cachedEntry, localSources)
                return@launch
            }

            extractingLinkId = linkKey
            val result = withContext(Dispatchers.IO) {
                StreamExtractor.extractCatalogSlot(currentContent.id, slot)
            }
            extractingLinkId = null

            if (StreamExtractor.hasValidExtractedStream(result, "")) {
                streamExtractionCache[slotCacheKey] = System.currentTimeMillis() to result
                openModalWith(result, localSources)
            } else {
                failedExtractionInfo = FailedExtractionInfo(
                    content = currentContent,
                    linkId = stableLinkId,
                    linkName = link.name.ifBlank { resolvedQuality },
                    linkUrl = safeSourceUrl,
                    linkSize = sizeDisplay,
                    seasonNumber = seasonNumber,
                    episodeNumber = episode?.episodeNumber,
                    episodeTitle = episode?.title.orEmpty(),
                    formattedTitle = label,
                    failureReason = result.failureReason,
                    errorMessage = result.errorMessage.orEmpty()
                )
                showExtractionErrorDialog = true
            }
        }
    }

    val accessibleSeasonNumbers = remember(currentContent.id, currentContent.seasons, userProfile) {
        if (currentContent.type.equals("series", ignoreCase = true)) {
            currentContent.seasons
                .filter { RoleUtils.isSeasonAccessible(it, userProfile, currentContent) }
                .map { it.seasonNumber }
                .toSet()
        } else null
    }
    val sortedRecommended = remember(recommended, userProfile) {
        RoleUtils.sortAccessibleFirst(recommended.distinctBy { it.id }, userProfile)
    }

    fun buildQualityOptionsForLinks(
        links: List<StreamLink>,
        activeLinkId: String,
        activeResult: ExtractionResult?,
        activeResolvedUrl: String?,
        slotScope: LinkSlotScope = LinkSlotScope.MOVIE,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        originalLinks: List<StreamLink> = emptyList()
    ): List<PlayerQualityOption> {
        val sortedLinks = sortStreamLinksBySize(links.filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) })
        return sortedLinks.mapIndexed { idx, lk ->
            val lkSafeRaw = lk.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
            val origIdx = originalLinks.indexOf(lk).takeIf { it >= 0 } ?: idx
            val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                scope = slotScope,
                link = lk,
                fallbackIndex = origIdx,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber
            )
            val lkSlotKey = slot.cacheKey(currentContent.id)
            val lkStableId = lk.id.ifBlank { "${slot.scope.apiValue}_${slot.linkIndex ?: idx}" }
            val cached = if (lkStableId == activeLinkId && activeResult != null) activeResult
            else StreamExtractor.getCachedSlotExtraction(currentContent.id, slot)
                ?: streamExtractionCache[lkSlotKey]?.second
                ?: if (lkSafeRaw.isNotBlank()) StreamExtractor.getCachedExtraction(lkSafeRaw) ?: streamExtractionCache[lkSafeRaw]?.second else null
            val qName = ContentFormatters.resolvePlaybackQuality(lk.name, currentContent.quality)
                .ifBlank { lk.name.ifBlank { "Standard" } }
            val sz = if (lk.size.isNotBlank()) "${lk.size} ${lk.unit}".trim() else ""
            val resolved = if (lkStableId == activeLinkId && !activeResolvedUrl.isNullOrBlank()) activeResolvedUrl else cached?.directUrl
            PlayerQualityOption(
                id = lkStableId,
                label = lk.name.ifBlank { qName },
                qualityName = qName,
                sizeText = sz,
                rawUrl = lkSafeRaw,
                resolvedUrl = resolved,
                candidates = cached?.candidates.orEmpty(),
                slotScope = slot.scope.apiValue,
                seasonNumber = slot.seasonNumber,
                episodeNumber = slot.episodeNumber,
                linkIndex = slot.linkIndex
            )
        }
    }

    fun handleDirectHeroPlay() {
        if (isDirectPlaying) return
        val isSeriesContent = currentContent.type.equals("series", ignoreCase = true)

        if (isSeriesContent) {
            val startPair = PlaybackProgressStore.resolveStartEpisodeForSeries(
                context = context,
                content = currentContent
            ) { s -> RoleUtils.isSeasonAccessible(s, userProfile, currentContent) }

            if (startPair == null) {
                // Prefer playable Full Season MKV packs before falling back to ZIP packs
                val accessibleMkvSeason = currentContent.seasons
                    .filter { s -> RoleUtils.isSeasonAccessible(s, userProfile, currentContent) }
                    .sortedBy { it.seasonNumber }
                    .firstOrNull { s ->
                        s.seasonMkvLinks.any { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
                    }
                if (accessibleMkvSeason != null) {
                    val mkvLinks = sortStreamLinksBySize(
                        accessibleMkvSeason.seasonMkvLinks.filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
                    )
                    val packLink = PlaybackProgressStore.pickBestLinkForQuality(
                        context = context,
                        contentId = currentContent.id,
                        links = mkvLinks,
                        defaultContentQuality = currentContent.quality
                    ) ?: mkvLinks.firstOrNull()
                    if (packLink != null) {
                        val origIdx = accessibleMkvSeason.seasonMkvLinks.indexOf(packLink).takeIf { it >= 0 }
                        handleLinkAction(
                            link = packLink,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = packLink,
                                seasonNumber = accessibleMkvSeason.seasonNumber
                            ),
                            linkKey = "season_mkv_${accessibleMkvSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}",
                            seasonNumber = accessibleMkvSeason.seasonNumber,
                            isZip = false,
                            isMkv = true,
                            slotIndex = origIdx
                        )
                        return
                    }
                }

                val accessibleZipSeason = currentContent.seasons
                    .filter { s -> RoleUtils.isSeasonAccessible(s, userProfile, currentContent) }
                    .sortedBy { it.seasonNumber }
                    .firstOrNull { s ->
                        s.seasonZipLinks.any { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
                    }
                if (accessibleZipSeason != null) {
                    val zipLinks = sortStreamLinksBySize(
                        accessibleZipSeason.seasonZipLinks.filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
                    )
                    val packLink = zipLinks.firstOrNull()
                    if (packLink != null) {
                        val origIdx = accessibleZipSeason.seasonZipLinks.indexOf(packLink).takeIf { it >= 0 }
                        handleLinkAction(
                            link = packLink,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = packLink,
                                seasonNumber = accessibleZipSeason.seasonNumber
                            ),
                            linkKey = "season_zip_${accessibleZipSeason.seasonNumber}_${packLink.id.ifBlank { packLink.name }}",
                            seasonNumber = accessibleZipSeason.seasonNumber,
                            isZip = true,
                            isMkv = false,
                            slotIndex = origIdx
                        )
                        return
                    }
                }

                // Check if content/seasons exist (episodes or season packs) but user lacks access
                val firstAnySeason = currentContent.seasons.firstOrNull { s ->
                    s.seasonMkvLinks.any { !it.isSample && CatalogLinkSanitizer.hasPlayableLink(it) } ||
                            s.seasonZipLinks.any { !it.isSample && CatalogLinkSanitizer.hasPlayableLink(it) } ||
                            s.episodes.any { ep -> ep.links.any { !it.isSample && CatalogLinkSanitizer.hasPlayableLink(it) } }
                }
                if (firstAnySeason != null && !verifyAccess(seasonNumber = firstAnySeason.seasonNumber)) {
                    return
                }
                if (validMovieLinks.isNotEmpty()) {
                    val fallbackMovieLink = validMovieLinks.first()
                    val origIdx = currentContent.movieLinks.indexOf(fallbackMovieLink).takeIf { it >= 0 }
                    handleLinkAction(
                        link = fallbackMovieLink,
                        label = ContentFormatters.formatPlaybackTitle(content = currentContent, link = fallbackMovieLink),
                        linkKey = "movie_${fallbackMovieLink.id}",
                        slotIndex = origIdx
                    )
                    return
                }
                Toast.makeText(context, "No playable episodes available yet", Toast.LENGTH_SHORT).show()
                return
            }

            val (chosenSeason, chosenEp) = startPair
            val epLinks = sortStreamLinksBySize(chosenEp.links.filter { !it.isSample && CatalogLinkSanitizer.hasPlayableLink(it) })
            val chosenLink = PlaybackProgressStore.pickBestLinkForQuality(
                context = context,
                contentId = currentContent.id,
                links = epLinks,
                defaultContentQuality = currentContent.quality
            ) ?: epLinks.firstOrNull()

            if (chosenLink != null && !verifyAccess(link = chosenLink, seasonNumber = chosenSeason.seasonNumber)) return
            if (chosenLink == null && !verifyAccess(seasonNumber = chosenSeason.seasonNumber)) return

            scope.launch {
                val localSources = DownloadedMediaMatcher.findLocalSourcesForEpisode(
                    context = context,
                    content = currentContent,
                    seasonNumber = chosenSeason.seasonNumber,
                    episode = chosenEp
                )
                val bestLocal = DownloadedMediaMatcher.pickBestDownloadedSource(
                    sources = localSources,
                    context = context,
                    contentId = currentContent.id
                )

                if (bestLocal?.fileUri != null) {
                    val mergedOptions = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(
                        onlineOptions = buildQualityOptionsForLinks(
                            links = epLinks,
                            activeLinkId = chosenLink?.id.orEmpty(),
                            activeResult = null,
                            activeResolvedUrl = null,
                            slotScope = LinkSlotScope.EPISODE,
                            seasonNumber = chosenSeason.seasonNumber,
                            episodeNumber = chosenEp.episodeNumber,
                            originalLinks = chosenEp.links
                        ),
                        localSources = localSources
                    )
                    val matchedOpt = mergedOptions.firstOrNull {
                        it.resolvedUrl == bestLocal.fileUri ||
                            (it.isDownloaded && it.qualityName.equals(bestLocal.qualityName, ignoreCase = true))
                    }
                    val offlineQuality = bestLocal.qualityName.ifBlank { currentContent.quality }
                    val playbackTitle = ContentFormatters.formatSeriesEpisodePlaybackTitle(
                        seriesTitle = currentContent.title,
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber,
                        episodeTitle = chosenEp.title,
                        quality = offlineQuality
                    )
                    val contentKey = PlaybackProgressStore.episodeKey(
                        currentContent.id,
                        chosenSeason.seasonNumber,
                        chosenEp.episodeNumber
                    )
                    PlaybackProgressStore.saveLastSeriesEpisode(
                        context = context,
                        contentId = currentContent.id,
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber
                    )
                    val session = InAppPlaybackSession(
                        contentKey = contentKey,
                        content = currentContent,
                        seasonNumber = chosenSeason.seasonNumber,
                        episode = chosenEp,
                        title = playbackTitle,
                        streamUrl = bestLocal.fileUri,
                        selectedLinkId = matchedOpt?.id ?: "local_${bestLocal.id}",
                        selectedQualityLabel = offlineQuality,
                        qualityOptions = mergedOptions,
                        candidates = emptyList(),
                        accessibleSeasonNumbers = accessibleSeasonNumbers
                    )
                    val linkLabel = com.moviznow.app.data.util.ClickHistoryUtils.buildReportedLinkTag(
                        linkName = offlineQuality,
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber
                    )
                    firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, linkLabel)
                    if (onPlaySessionInApp != null) {
                        onPlaySessionInApp(session)
                    } else if (onPlayInAppDirectly != null) {
                        onPlayInAppDirectly(bestLocal.fileUri, playbackTitle)
                    }
                    return@launch
                }

                if (chosenLink == null || !CatalogLinkSanitizer.hasPlayableLink(chosenLink)) {
                    Toast.makeText(context, "Episode stream is unavailable", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val epOrigIdx = chosenEp.links.indexOf(chosenLink).takeIf { it >= 0 } ?: 0
                val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                    scope = LinkSlotScope.EPISODE,
                    link = chosenLink,
                    fallbackIndex = epOrigIdx,
                    seasonNumber = chosenSeason.seasonNumber,
                    episodeNumber = chosenEp.episodeNumber
                )
                val slotCacheKey = slot.cacheKey(currentContent.id)
                val chosenStableId = chosenLink.id.ifBlank { "${slot.scope.apiValue}_${slot.linkIndex ?: epOrigIdx}" }
                val rawUrl = chosenLink.url.trim()
                val safeRawUrl = rawUrl.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                val resolvedQuality = ContentFormatters.resolvePlaybackQuality(chosenLink.name, currentContent.quality)
                val playbackTitle = ContentFormatters.formatPlaybackTitle(
                    content = currentContent,
                    link = chosenLink,
                    seasonNumber = chosenSeason.seasonNumber,
                    episode = chosenEp
                )
                val contentKey = PlaybackProgressStore.episodeKey(
                    currentContent.id,
                    chosenSeason.seasonNumber,
                    chosenEp.episodeNumber
                )

                fun launchDirectSeries(result: ExtractionResult?) {
                    val sortedCands = if (result != null) StreamExtractor.sortStreamCandidates(result.candidates) else emptyList()
                    val streamUrl = if (result != null) StreamExtractor.pickBestStreamUrl(result, safeRawUrl) else safeRawUrl
                    PlaybackProgressStore.saveLastSeriesEpisode(
                        context = context,
                        contentId = currentContent.id,
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber
                    )
                    PlaybackProgressStore.savePreferredQuality(
                        context = context,
                        contentId = currentContent.id,
                        qualityName = resolvedQuality,
                        linkId = chosenStableId
                    )
                    val mergedOptions = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(
                        onlineOptions = buildQualityOptionsForLinks(
                            links = epLinks,
                            activeLinkId = chosenStableId,
                            activeResult = result,
                            activeResolvedUrl = streamUrl,
                            slotScope = LinkSlotScope.EPISODE,
                            seasonNumber = chosenSeason.seasonNumber,
                            episodeNumber = chosenEp.episodeNumber,
                            originalLinks = chosenEp.links
                        ),
                        localSources = localSources
                    )
                    val session = InAppPlaybackSession(
                        contentKey = contentKey,
                        content = currentContent,
                        seasonNumber = chosenSeason.seasonNumber,
                        episode = chosenEp,
                        title = playbackTitle,
                        streamUrl = streamUrl,
                        selectedLinkId = chosenStableId,
                        selectedQualityLabel = resolvedQuality,
                        qualityOptions = mergedOptions,
                        candidates = sortedCands,
                        accessibleSeasonNumbers = accessibleSeasonNumbers
                    )
                    val linkLabel = com.moviznow.app.data.util.ClickHistoryUtils.buildReportedLinkTag(
                        linkName = resolvedQuality,
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber
                    )
                    firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, linkLabel)
                    if (onPlaySessionInApp != null) {
                        onPlaySessionInApp(session)
                    } else if (onPlayInAppDirectly != null) {
                        onPlayInAppDirectly(streamUrl, playbackTitle)
                    }
                }

                val cached = (
                    streamExtractionCache[slotCacheKey]?.takeIf { System.currentTimeMillis() - it.first < EXTRACTION_CACHE_TTL_MS }?.second
                        ?: StreamExtractor.getCachedSlotExtraction(currentContent.id, slot)
                        ?: if (safeRawUrl.isNotBlank()) {
                            StreamExtractor.getCachedExtraction(safeRawUrl)
                                ?: streamExtractionCache[safeRawUrl]?.takeIf { System.currentTimeMillis() - it.first < EXTRACTION_CACHE_TTL_MS }?.second
                        } else null
                    )?.takeIf { StreamExtractor.hasValidExtractedStream(it, safeRawUrl) }

                if (safeRawUrl.isNotBlank() && !HubcloudExtractor.isExtractablePageUrl(safeRawUrl)) {
                    launchDirectSeries(cached ?: ExtractionResult(originalUrl = safeRawUrl, isSuccess = true, directUrl = safeRawUrl))
                    return@launch
                }

                if (cached != null) {
                    launchDirectSeries(cached)
                    return@launch
                }

                isDirectPlaying = true
                val result = withContext(Dispatchers.IO) { StreamExtractor.extractCatalogSlot(currentContent.id, slot) }
                isDirectPlaying = false
                if (StreamExtractor.hasValidExtractedStream(result, "")) {
                    streamExtractionCache[slotCacheKey] = System.currentTimeMillis() to result
                    launchDirectSeries(result)
                } else {
                    failedExtractionInfo = FailedExtractionInfo(
                        content = currentContent,
                        linkId = chosenStableId,
                        linkName = chosenLink.name.ifBlank { resolvedQuality },
                        linkUrl = safeRawUrl,
                        linkSize = if (chosenLink.size.isNotBlank()) "${chosenLink.size} ${chosenLink.unit}".trim() else "",
                        seasonNumber = chosenSeason.seasonNumber,
                        episodeNumber = chosenEp.episodeNumber,
                        episodeTitle = chosenEp.title,
                        formattedTitle = playbackTitle,
                        failureReason = result.failureReason,
                        errorMessage = result.errorMessage.orEmpty()
                    )
                    showExtractionErrorDialog = true
                }
            }
        } else {
            val chosenLink = PlaybackProgressStore.pickBestLinkForQuality(
                context = context,
                contentId = currentContent.id,
                links = validMovieLinks,
                defaultContentQuality = currentContent.quality
            ) ?: validMovieLinks.firstOrNull()

            if (chosenLink != null && !verifyAccess(link = chosenLink)) return
            if (chosenLink == null && !verifyAccess()) return

            scope.launch {
                val localSources = DownloadedMediaMatcher.findLocalSourcesForMovie(context, currentContent)
                val bestLocal = DownloadedMediaMatcher.pickBestDownloadedSource(
                    sources = localSources,
                    context = context,
                    contentId = currentContent.id
                )

                if (bestLocal?.fileUri != null) {
                    val mergedOptions = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(
                        onlineOptions = buildQualityOptionsForLinks(
                            links = validMovieLinks,
                            activeLinkId = chosenLink?.id.orEmpty(),
                            activeResult = null,
                            activeResolvedUrl = null,
                            slotScope = LinkSlotScope.MOVIE,
                            originalLinks = currentContent.movieLinks
                        ),
                        localSources = localSources
                    )
                    val matchedOpt = mergedOptions.firstOrNull {
                        it.resolvedUrl == bestLocal.fileUri ||
                            (it.isDownloaded && it.qualityName.equals(bestLocal.qualityName, ignoreCase = true))
                    }
                    val offlineQuality = bestLocal.qualityName.ifBlank { currentContent.quality }
                    val playbackTitle = ContentFormatters.formatMoviePlaybackTitle(
                        title = currentContent.title,
                        year = currentContent.year,
                        quality = offlineQuality
                    )
                    val contentKey = PlaybackProgressStore.movieKey(currentContent.id)
                    val session = InAppPlaybackSession(
                        contentKey = contentKey,
                        content = currentContent,
                        title = playbackTitle,
                        streamUrl = bestLocal.fileUri,
                        selectedLinkId = matchedOpt?.id ?: "local_${bestLocal.id}",
                        selectedQualityLabel = offlineQuality,
                        qualityOptions = mergedOptions,
                        candidates = emptyList()
                    )
                    firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, offlineQuality.ifBlank { "Offline" })
                    if (onPlaySessionInApp != null) {
                        onPlaySessionInApp(session)
                    } else if (onPlayInAppDirectly != null) {
                        onPlayInAppDirectly(bestLocal.fileUri, playbackTitle)
                    }
                    return@launch
                }

                if (chosenLink == null || !CatalogLinkSanitizer.hasPlayableLink(chosenLink)) {
                    Toast.makeText(context, "No stream links available yet", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val movieOrigIdx = currentContent.movieLinks.indexOf(chosenLink).takeIf { it >= 0 } ?: 0
                val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                    scope = LinkSlotScope.MOVIE,
                    link = chosenLink,
                    fallbackIndex = movieOrigIdx
                )
                val slotCacheKey = slot.cacheKey(currentContent.id)
                val chosenStableId = chosenLink.id.ifBlank { "${slot.scope.apiValue}_${slot.linkIndex ?: movieOrigIdx}" }
                val rawUrl = chosenLink.url.trim()
                val safeRawUrl = rawUrl.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                val resolvedQuality = ContentFormatters.resolvePlaybackQuality(chosenLink.name, currentContent.quality)
                val playbackTitle = ContentFormatters.formatPlaybackTitle(content = currentContent, link = chosenLink)
                val contentKey = PlaybackProgressStore.movieKey(currentContent.id)

                fun launchDirectMovie(result: ExtractionResult?) {
                    val sortedCands = if (result != null) StreamExtractor.sortStreamCandidates(result.candidates) else emptyList()
                    val streamUrl = if (result != null) StreamExtractor.pickBestStreamUrl(result, safeRawUrl) else safeRawUrl
                    PlaybackProgressStore.savePreferredQuality(
                        context = context,
                        contentId = currentContent.id,
                        qualityName = resolvedQuality,
                        linkId = chosenStableId
                    )
                    val mergedOptions = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(
                        onlineOptions = buildQualityOptionsForLinks(
                            links = validMovieLinks,
                            activeLinkId = chosenStableId,
                            activeResult = result,
                            activeResolvedUrl = streamUrl,
                            slotScope = LinkSlotScope.MOVIE,
                            originalLinks = currentContent.movieLinks
                        ),
                        localSources = localSources
                    )
                    val session = InAppPlaybackSession(
                        contentKey = contentKey,
                        content = currentContent,
                        title = playbackTitle,
                        streamUrl = streamUrl,
                        selectedLinkId = chosenStableId,
                        selectedQualityLabel = resolvedQuality,
                        qualityOptions = mergedOptions,
                        candidates = sortedCands
                    )
                    val linkLabel = chosenLink.name.trim().ifBlank { resolvedQuality }.ifBlank { "Stream" }
                    firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, linkLabel)
                    if (onPlaySessionInApp != null) {
                        onPlaySessionInApp(session)
                    } else if (onPlayInAppDirectly != null) {
                        onPlayInAppDirectly(streamUrl, playbackTitle)
                    }
                }

                val cached = (
                    streamExtractionCache[slotCacheKey]?.takeIf { System.currentTimeMillis() - it.first < EXTRACTION_CACHE_TTL_MS }?.second
                        ?: StreamExtractor.getCachedSlotExtraction(currentContent.id, slot)
                        ?: if (safeRawUrl.isNotBlank()) {
                            StreamExtractor.getCachedExtraction(safeRawUrl)
                                ?: streamExtractionCache[safeRawUrl]?.takeIf { System.currentTimeMillis() - it.first < EXTRACTION_CACHE_TTL_MS }?.second
                        } else null
                    )?.takeIf { StreamExtractor.hasValidExtractedStream(it, safeRawUrl) }

                if (safeRawUrl.isNotBlank() && !HubcloudExtractor.isExtractablePageUrl(safeRawUrl)) {
                    launchDirectMovie(cached ?: ExtractionResult(originalUrl = safeRawUrl, isSuccess = true, directUrl = safeRawUrl))
                    return@launch
                }

                if (cached != null) {
                    launchDirectMovie(cached)
                    return@launch
                }

                isDirectPlaying = true
                val result = withContext(Dispatchers.IO) { StreamExtractor.extractCatalogSlot(currentContent.id, slot) }
                isDirectPlaying = false
                if (StreamExtractor.hasValidExtractedStream(result, "")) {
                    streamExtractionCache[slotCacheKey] = System.currentTimeMillis() to result
                    launchDirectMovie(result)
                } else {
                    failedExtractionInfo = FailedExtractionInfo(
                        content = currentContent,
                        linkId = chosenStableId,
                        linkName = chosenLink.name.ifBlank { resolvedQuality },
                        linkUrl = safeRawUrl,
                        linkSize = if (chosenLink.size.isNotBlank()) "${chosenLink.size} ${chosenLink.unit}".trim() else "",
                        formattedTitle = playbackTitle,
                        failureReason = result.failureReason,
                        errorMessage = result.errorMessage.orEmpty()
                    )
                    showExtractionErrorDialog = true
                }
            }
        }
    }

    fun handleTelegramLink(
        link: StreamLink,
        seasonNumber: Int? = null,
        subtitle: String? = null,
        episodeNumber: Int? = null,
        fallbackScope: LinkSlotScope? = null,
        slotIndex: Int? = null
    ) {
        if (!verifyAccess(link = link, seasonNumber = seasonNumber)) return
        val tgName = com.moviznow.app.data.util.ClickHistoryUtils.buildReportedLinkTag(
            linkName = link.name.trim().takeIf { it.isNotBlank() } ?: "Telegram",
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
        firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, tgName)
        val resolvedScope = fallbackScope ?: when {
            episodeNumber != null && seasonNumber != null -> LinkSlotScope.EPISODE
            seasonNumber != null && (subtitle.orEmpty().contains("zip", true) || link.name.contains("zip", true)) -> LinkSlotScope.ZIP
            seasonNumber != null && link.id.equals("folder", true) -> LinkSlotScope.FOLDER
            seasonNumber != null -> LinkSlotScope.MKV
            link.isSample || link.id.equals("sample", true) -> LinkSlotScope.SAMPLE
            else -> LinkSlotScope.MOVIE
        }
        val origIdx = slotIndex ?: link.linkIndex ?: when (resolvedScope) {
            LinkSlotScope.EPISODE -> currentContent.seasons
                .firstOrNull { it.seasonNumber == seasonNumber }
                ?.episodes?.firstOrNull { it.episodeNumber == episodeNumber }
                ?.links?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.ZIP -> currentContent.seasons
                .firstOrNull { it.seasonNumber == seasonNumber }
                ?.seasonZipLinks?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.MKV -> currentContent.seasons
                .firstOrNull { it.seasonNumber == seasonNumber }
                ?.seasonMkvLinks?.indexOf(link)?.takeIf { it >= 0 }
            LinkSlotScope.MOVIE -> currentContent.movieLinks.indexOf(link).takeIf { it >= 0 }
            else -> null
        } ?: 0
        selectedTelegramSlot = CatalogLinkSanitizer.buildSlotDescriptor(
            scope = resolvedScope,
            link = link,
            fallbackIndex = origIdx,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
        selectedTelegramLink = link
        selectedTelegramSubtitle = subtitle
        showTelegramDownloadModal = true
    }

    fun handleTrailerClick() {
        if (allTrailers.size > 1) {
            showTrailerSelectionModal = true
        } else if (allTrailers.isNotEmpty()) {
            val first = allTrailers.first()
            activeTrailerUrl = first.url
            activeTrailerTitle = if (first.title.isBlank() || first.title.equals(currentContent.title, ignoreCase = true)) {
                currentContent.title
            } else {
                "${currentContent.title} - ${first.title}"
            }
            showTrailerPopup = true
        } else if (currentContent.trailerUrl.isNotBlank()) {
            activeTrailerUrl = currentContent.trailerUrl
            activeTrailerTitle = currentContent.title
            showTrailerPopup = true
        } else {
            Toast.makeText(context, "Trailer not available", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleShare() {
        val titleFormatted = ContentFormatters.formatContentTitle(currentContent)
        val yearPart = if (currentContent.year > 0) " (${currentContent.year})" else ""
        val contentTitle = "$titleFormatted$yearPart"
        val contentQuality = currentContent.quality.ifBlank { "N/A" }
        val contentLangs = currentContent.languages.joinToString(", ").ifBlank { "N/A" }
        val contentGenres = currentContent.genres.joinToString(", ").ifBlank { "N/A" }

        val snFormatted = run {
            var sn = appSettings.supportNumber.ifBlank { "3416286423" }
            if (sn.startsWith("92")) sn = "0" + sn.substring(2)
            else if (!sn.startsWith("0")) sn = "0" + sn
            sn
        }

        val displayHost = com.moviznow.app.util.MovizNowDomains.displayHost
        val escapedHost = Regex.escape(com.moviznow.app.util.MovizNowDomains.host)
        val baseText = "🎬 $contentTitle\n\n" +
                "🗣️ Language: $contentLangs\n" +
                "🎭 Genre: $contentGenres\n" +
                "🖨️ Print Quality: $contentQuality\n\n" +
                "🔗 Watch here: $displayHost/${currentContent.id}\n" +
                "📞 WhatsApp: $snFormatted"

        val sanitizedText = baseText
            .replace(Regex("https?://(?:(?:www\\.)?moviznow\\.com|$escapedHost)/([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE), "$displayHost/$1")
            .trim()

        sharePreviewConfig = SharePreviewConfig(
            isOpen = true,
            title = "Share Content",
            contentTitle = contentTitle,
            posterUrl = currentContent.posterUrl.ifBlank { null },
            text = sanitizedText,
            shareSubject = contentTitle
        )
    }

    val tvFocusController = LocalTvFocusController.current
    val initialFocusRequester = remember(currentContent.id) { FocusRequester() }
    // Non-snapshot holder avoids recomposing the entire MovieDetailsScreen when focus shifts during scroll
    val detailsHasFocusRef = remember(currentContent.id) { BooleanArray(1) }

    LaunchedEffect(currentContent.id, tvFocusController.isRemoteMode) {
        if (tvFocusController.isRemoteMode && !detailsHasFocusRef[0]) {
            delay(120)
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    // Hoisted above LazyColumn so scrolling up/down NEVER disposes or resets the selected season
    val accessibleSeasonKey = remember(currentContent.id, currentContent.seasons, userProfile) {
        currentContent.seasons
            .filter { RoleUtils.isSeasonAccessible(it, userProfile, currentContent) }
            .joinToString(",") { it.seasonNumber.toString() }
    }
    val sortedSeasons = remember(currentContent.id, currentContent.seasons, accessibleSeasonKey) {
        currentContent.seasons.sortedWith { a, b ->
            val aAcc = RoleUtils.isSeasonAccessible(a, userProfile, currentContent)
            val bAcc = RoleUtils.isSeasonAccessible(b, userProfile, currentContent)
            if (aAcc && !bAcc) -1
            else if (!aAcc && bAcc) 1
            else a.seasonNumber.compareTo(b.seasonNumber)
        }
    }

    fun seasonHasLinks(s: com.moviznow.app.data.model.SeasonItem): Boolean {
        return CatalogLinkSanitizer.seasonHasPlayableLinks(s)
    }

    var hasUserSelectedSeason by rememberSaveable(currentContent.id) {
        mutableStateOf(initialSelectedSeasonNumber != null)
    }

    var selectedSeasonNumber by rememberSaveable(currentContent.id) {
        val validInitial = initialSelectedSeasonNumber?.takeIf { sNum ->
            sortedSeasons.any { it.seasonNumber == sNum }
        }
        val initial = validInitial ?: if (sortedSeasons.isEmpty()) {
            1
        } else {
            val lastEp = PlaybackProgressStore.getLastSeriesEpisode(context, currentContent.id)
            lastEp?.seasonNumber?.takeIf { sNum ->
                sortedSeasons.any { it.seasonNumber == sNum && RoleUtils.isSeasonAccessible(it, userProfile, currentContent) }
            } ?: sortedSeasons.firstOrNull {
                RoleUtils.isSeasonAccessible(it, userProfile, currentContent) && seasonHasLinks(it)
            }?.seasonNumber
                ?: sortedSeasons.firstOrNull {
                    RoleUtils.isSeasonAccessible(it, userProfile, currentContent)
                }?.seasonNumber
                ?: sortedSeasons.firstOrNull { seasonHasLinks(it) }?.seasonNumber
                ?: sortedSeasons.first().seasonNumber
        }
        mutableIntStateOf(initial)
    }

    // Only auto-promote to an accessible season when profile/permissions load asynchronously
    // AND the user has not explicitly picked a season tab.
    LaunchedEffect(currentContent.id, accessibleSeasonKey) {
        if (hasUserSelectedSeason || sortedSeasons.isEmpty()) return@LaunchedEffect
        val currentIsAccessible = sortedSeasons.any {
            it.seasonNumber == selectedSeasonNumber && RoleUtils.isSeasonAccessible(it, userProfile, currentContent)
        }
        if (!currentIsAccessible) {
            val firstAccessible = sortedSeasons.firstOrNull {
                RoleUtils.isSeasonAccessible(it, userProfile, currentContent) && seasonHasLinks(it)
            } ?: sortedSeasons.firstOrNull {
                RoleUtils.isSeasonAccessible(it, userProfile, currentContent)
            }
            if (firstAccessible != null) {
                val lastEp = PlaybackProgressStore.getLastSeriesEpisode(context, currentContent.id)
                val preferred = lastEp?.seasonNumber?.takeIf { sNum ->
                    sortedSeasons.any { it.seasonNumber == sNum && RoleUtils.isSeasonAccessible(it, userProfile, currentContent) }
                } ?: firstAccessible.seasonNumber
                selectedSeasonNumber = preferred
                onSelectedSeasonChanged?.invoke(preferred)
            }
        }
    }

    var expandedEpisodeKeysList by rememberSaveable(currentContent.id) {
        mutableStateOf(emptyList<String>())
    }
    val expandedEpisodeKeysSet = remember(expandedEpisodeKeysList) {
        expandedEpisodeKeysList.toSet()
    }
    val seasonTabsListState = rememberLazyListState()
    val recommendedRowState = rememberLazyListState()

    val cardLayout = com.moviznow.app.ui.components.rememberResponsiveCardLayout()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = cardLayout.isLandscape
    val availableWidthDp = if (isLandscape) (configuration.screenWidthDp - 58).coerceAtLeast(320) else configuration.screenWidthDp
    val stepScrollDp = if (isLandscape) {
        (configuration.screenHeightDp * 0.42f).coerceIn(130f, 220f).dp
    } else {
        180.dp
    }

    val sectionGapDp = if (isLandscape) 12.dp else 14.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onFocusChanged { detailsHasFocusRef[0] = it.hasFocus }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .remoteStepScroll(listState = listState, stepDp = stepScrollDp, isReadingPage = false),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // 1. Hero Banner Section
            item(key = "hero_${currentContent.id}", contentType = "hero") {
                val primaryTrailerUrl = allTrailers.firstOrNull()?.url ?: currentContent.trailerUrl
                val isYt = primaryTrailerUrl.contains("youtube.com", true) || primaryTrailerUrl.contains("youtu.be", true)
                val episodeRevision by PlaybackProgressStore.seriesEpisodeRevision.collectAsState()
                val lastSavedEp = remember(currentContent.id, showPlaybackModal, isDirectPlaying, episodeRevision, accessibleSeasonNumbers) {
                    if (currentContent.type.equals("series", ignoreCase = true)) {
                        PlaybackProgressStore.getLastSeriesEpisode(context, currentContent.id)?.takeIf { saved ->
                            accessibleSeasonNumbers == null || accessibleSeasonNumbers.contains(saved.seasonNumber)
                        }
                    } else null
                }
                val heroPlayLabel = remember(lastSavedEp, currentContent.type, accessibleSeasonNumbers) {
                    if (currentContent.type.equals("series", ignoreCase = true)) {
                        if (lastSavedEp != null) {
                            val sStr = lastSavedEp.seasonNumber.toString().padStart(2, '0')
                            val eStr = lastSavedEp.episodeNumber.toString().padStart(2, '0')
                            "Play S${sStr}E${eStr}"
                        } else if (accessibleSeasonNumbers != null && accessibleSeasonNumbers.isNotEmpty() &&
                            accessibleSeasonNumbers.size < currentContent.seasons.size
                        ) {
                            val firstAccPair = PlaybackProgressStore.resolveStartEpisodeForSeries(
                                context = context,
                                content = currentContent
                            ) { s -> accessibleSeasonNumbers.contains(s.seasonNumber) }
                            firstAccPair?.let { (s, e) ->
                                val sStr = s.seasonNumber.toString().padStart(2, '0')
                                val eStr = e.episodeNumber.toString().padStart(2, '0')
                                "Play S${sStr}E${eStr}"
                            }
                        } else null
                    } else null
                }
                DetailsHeroBanner(
                    content = currentContent,
                    imdbRating = imdbRating,
                    isFavorite = isFavorite,
                    isWatchLater = isWatchLater,
                    isWatched = isWatched,
                    isUpcomingContent = isUpcomingContent,
                    isSubscribedUpcoming = isSubscribedUpcoming,
                    hasTrailer = allTrailers.isNotEmpty() || currentContent.trailerUrl.isNotBlank(),
                    isYouTubeTrailer = isYt,
                    hasPlayableMovieLink = hasAnyLinks,
                    isDirectPlaying = isDirectPlaying,
                    playButtonLabel = heroPlayLabel,
                    hasPlay4uLink = !play4uUrl.isNullOrBlank(),
                    onBack = onBackClick,
                    onHome = onHomeClick,
                    onPlayClick = { handleDirectHeroPlay() },
                    onPlay4uClick = play4uUrl?.let { targetUrl ->
                        {
                            if (verifyAccess()) {
                                val titleFormatted = ContentFormatters.formatContentTitle(currentContent)
                                onPlayFuInApp?.invoke(targetUrl, titleFormatted)
                            }
                        }
                    },
                    onTrailerClick = { handleTrailerClick() },
                    onPosterClick = { showPosterLightbox = true },
                    onToggleFavorite = {
                        onToggleFavorite()
                        Toast.makeText(
                            context,
                            if (!isFavorite) "Added to Favorites ♥" else "Removed from Favorites",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleWatchLater = {
                        onToggleWatchLater()
                        Toast.makeText(
                            context,
                            if (!isWatchLater) "Saved to Watch Later ⏱" else "Removed from Watch Later",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleWatched = {
                        onToggleWatched()
                        Toast.makeText(
                            context,
                            if (!isWatched) "Marked as Watched ✓" else "Marked as Unwatched",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onShareClick = { handleShare() },
                    canConShare = canConShare,
                    isConSharing = isConSharing,
                    onConShareClick = {
                        if (!isConSharing) {
                            isConSharing = true
                            scope.launch {
                                try {
                                    val text = com.moviznow.app.data.util.DirectContentShareManager.buildShareText(
                                        content = currentContent,
                                        userProfile = userProfile
                                    )
                                    com.moviznow.app.data.util.DirectContentShareManager.executeShareOrCopy(
                                        context = context,
                                        title = currentContent.title,
                                        text = text
                                    )
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Share failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                                } finally {
                                    isConSharing = false
                                }
                            }
                        }
                    },
                    onToggleUpcomingSubscribe = { handleToggleUpcomingSubscription() },
                    onSampleClick = if (hasPlayableSample) {
                        {
                            val sampleLink = currentContent.movieLinks.firstOrNull { it.isSample || it.id == "sample" }
                                ?: StreamLink(id = "sample", name = "Sample", url = sampleLinkUrl, isSample = true, hasLink = true)
                            handleLinkAction(
                                link = sampleLink,
                                label = ContentFormatters.formatPlaybackTitle(
                                    content = currentContent,
                                    link = sampleLink.copy(name = sampleLink.name.ifBlank { "Sample" })
                                ),
                                linkKey = "sample_${currentContent.id}"
                            )
                        }
                    } else null,
                    onImdbClick = if (currentContent.imdbUrl.isNotBlank() || currentContent.imdbId.isNotBlank()) {
                        {
                            val targetUrl = currentContent.imdbUrl.ifBlank {
                                "https://www.imdb.com/title/${currentContent.imdbId}"
                            }
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {}
                        }
                    } else null,
                    onReviewsClick = onNavigateToReviews,
                    onNavigateToFavorites = onNavigateToFavorites,
                    onNavigateToWatchLater = onNavigateToWatchLater,
                    initialFocusRequester = initialFocusRequester
                )
            }

            // 2. Access Restricted / Sign-In Required Banner (Matching web MovieDetails.tsx lines 3541-3821)
            if (!canPlay) {
                item(key = "access_banner_${currentContent.id}", contentType = "access_banner") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = sectionGapDp)) {
                        if (isGuest) {
                            // Emerald Sign-In Required Banner for Guests
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF10B981).copy(alpha = 0.12f))
                                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                    .padding(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF10B981).copy(alpha = 0.2f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                                tint = Color(0xFF10B981),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Sign in required",
                                                color = Color(0xFF059669),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            )
                                            Text(
                                                text = "Please sign in to play or download content.",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Button(
                                        onClick = onLoginPrompt,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = emeraldBtnBg,
                                            contentColor = emeraldBtnFg
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        modifier = Modifier.tvFocusTarget(
                                            label = "Log In",
                                            category = "BUTTON",
                                            actionHint = "OK • Log In",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.05f
                                        )
                                    ) {
                                        Text("Log In", fontWeight = FontWeight.Black, fontSize = 13.sp)
                                    }
                                }
                            }
                        } else {
                            // Logged-in User Access Restricted Banner with WhatsApp Admin + Cart + Membership
                            val prompt = remember(userProfile, currentContent) {
                                RoleUtils.checkEligibility(userProfile, currentContent)
                            }
                            val isSCO = currentContent.status.equals("selected_content", ignoreCase = true)
                            val finalMoviePrice = if (isSCO) movieFee * 2 else movieFee
                            val isMovieInCart = cartItems.any { it.contentId == currentContent.id && it.type == "movie" }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFFEF4444).copy(alpha = 0.1f))
                                    .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                    .padding(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFEF4444).copy(alpha = 0.2f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                                tint = Color(0xFFEF4444),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Access Restricted",
                                                color = Color(0xFFEF4444),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            )
                                            Text(
                                                text = prompt.message,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp
                                            )
                                        }
                                    }

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        // Contact Admin WhatsApp button
                                        Box(
                                            modifier = Modifier
                                                .tvFocusTarget(
                                                    label = "Contact Admin (03416286423)",
                                                    category = "BUTTON",
                                                    actionHint = "OK • WhatsApp",
                                                    shape = RoundedCornerShape(10.dp),
                                                    scaleOnFocus = 1.05f
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFF25D366))
                                                .clickable {
                                                    val msg = "Hello Admin, I want to purchase/access ${currentContent.title} (${currentContent.year}). My email is ${userProfile?.email ?: ""}"
                                                    com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, "923416286423", msg)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = "Contact Admin (03416286423)",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp
                                            )
                                        }

                                        // Always show Add to Cart / View Cart button for restricted movies regardless of role or status (non-Play builds only)
                                        if (!BuildConfig.IS_PLAY_BUILD && !isSeriesContent) {
                                            Box(
                                                modifier = Modifier
                                                    .tvFocusTarget(
                                                        label = if (isMovieInCart) "View Cart" else "Add to Cart (Rs $finalMoviePrice)",
                                                        category = "BUTTON",
                                                        actionHint = "OK • Cart",
                                                        shape = RoundedCornerShape(10.dp),
                                                        scaleOnFocus = 1.05f
                                                    )
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (isMovieInCart) Color(0xFF10B981) else Color(0xFF10B981).copy(alpha = 0.16f))
                                                    .border(1.dp, if (isMovieInCart) Color(0xFF10B981) else Color(0xFF10B981).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        if (isMovieInCart) {
                                                            onNavigateToCart()
                                                        } else {
                                                            onAddToCart(
                                                                com.moviznow.app.data.model.OrderItemRecord(
                                                                    contentId = currentContent.id,
                                                                    title = currentContent.title,
                                                                    type = "movie",
                                                                    price = finalMoviePrice
                                                                )
                                                            )
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Default.ShoppingCart,
                                                        contentDescription = null,
                                                        tint = if (isMovieInCart) Color.White else Color(0xFF10B981),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        text = if (isMovieInCart) "View Cart" else "Add to Cart (Rs $finalMoviePrice)",
                                                        color = if (isMovieInCart) Color.White else Color(0xFF10B981),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.5.sp
                                                    )
                                                }
                                            }
                                        }

                                        // Get Membership / Renew Now button (hidden when status is active or for SCO)
                                        if (!isUserStatusActive && !isSCO) {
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
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Default.Star,
                                                        contentDescription = null,
                                                        tint = Color(0xFFD97706),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        text = "Get Membership",
                                                        color = Color(0xFFD97706),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.5.sp
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (!BuildConfig.IS_PLAY_BUILD && isSeriesContent) {
                                        Text(
                                            text = "Scroll down to add specific seasons to your cart.",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Movie / Series Specifications Card (with clickable Genre, Language, Quality filters)
            item(key = "specs_${currentContent.id}", contentType = "specs") {
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = sectionGapDp)) {
                    MovieSpecificationsCard(
                        content = currentContent,
                        imdbRating = imdbRating,
                        fetchingImdb = fetchingImdb,
                        isEnriching = isEnriching,
                        canTranslate = canTranslate,
                        onFilterClick = onFilterClick,
                        onUpgradeForTranslate = onNavigateToMembership
                    )
                }
            }

            // 5. Series Seasons & Episodes (lazy per-episode items prevent scroll-time jank & flicker)
            if (isSeriesContent && sortedSeasons.isNotEmpty()) {
                seasonProgressItems(
                    content = currentContent,
                    sortedSeasons = sortedSeasons,
                    selectedSeasonNumber = selectedSeasonNumber,
                    onSelectSeason = { seasonNum ->
                        hasUserSelectedSeason = true
                        selectedSeasonNumber = seasonNum
                        onSelectedSeasonChanged?.invoke(seasonNum)
                    },
                    seasonTabsListState = seasonTabsListState,
                    watchedEpisodeIds = watchedEpisodeIds,
                    expandedEpisodeKeys = expandedEpisodeKeysSet,
                    onToggleEpisodeDescription = { epKey ->
                        expandedEpisodeKeysList = if (expandedEpisodeKeysSet.contains(epKey)) {
                            expandedEpisodeKeysList - epKey
                        } else {
                            expandedEpisodeKeysList + epKey
                        }
                    },
                    extractingLinkId = extractingLinkId,
                    isLandscape = isLandscape,
                    availableWidthDp = availableWidthDp,
                    onToggleEpisodeWatched = onToggleEpisodeWatched,
                    onPlayEpisode = { sNum, ep, link ->
                        val origIdx = ep.links.indexOf(link).takeIf { it >= 0 }
                        handleLinkAction(
                            link = link,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = link,
                                seasonNumber = sNum,
                                episode = ep
                            ),
                            linkKey = "ep_${sNum}_${ep.episodeNumber}_${link.id}",
                            seasonNumber = sNum,
                            episode = ep,
                            slotIndex = origIdx
                        )
                    },
                    onDownloadEpisode = { sNum, ep, link ->
                        val origIdx = ep.links.indexOf(link).takeIf { it >= 0 }
                        handleLinkAction(
                            link = link,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = link,
                                seasonNumber = sNum,
                                episode = ep
                            ),
                            linkKey = "ep_${sNum}_${ep.episodeNumber}_${link.id}",
                            seasonNumber = sNum,
                            episode = ep,
                            slotIndex = origIdx
                        )
                    },
                    onTelegramEpisode = { sNum, ep, link ->
                        val origIdx = ep.links.indexOf(link).takeIf { it >= 0 }
                        handleTelegramLink(
                            link = link,
                            seasonNumber = sNum,
                            subtitle = "S$sNum E${ep.episodeNumber}",
                            episodeNumber = ep.episodeNumber,
                            fallbackScope = LinkSlotScope.EPISODE,
                            slotIndex = origIdx
                        )
                    },
                    onDownloadSeasonZip = { season, packLink ->
                        val origIdx = season.seasonZipLinks.indexOf(packLink).takeIf { it >= 0 }
                        handleLinkAction(
                            link = packLink,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = packLink,
                                seasonNumber = season.seasonNumber
                            ),
                            linkKey = "season_zip_${season.seasonNumber}_${packLink.id.ifBlank { packLink.name }}",
                            seasonNumber = season.seasonNumber,
                            isZip = true,
                            isMkv = false,
                            slotIndex = origIdx
                        )
                    },
                    onPlaySeasonMkv = { season, packLink ->
                        val origIdx = season.seasonMkvLinks.indexOf(packLink).takeIf { it >= 0 }
                        handleLinkAction(
                            link = packLink,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = packLink,
                                seasonNumber = season.seasonNumber
                            ),
                            linkKey = "season_mkv_${season.seasonNumber}_${packLink.id.ifBlank { packLink.name }}",
                            seasonNumber = season.seasonNumber,
                            isZip = false,
                            isMkv = true,
                            slotIndex = origIdx
                        )
                    },
                    onDownloadSeasonMkv = { season, packLink ->
                        val origIdx = season.seasonMkvLinks.indexOf(packLink).takeIf { it >= 0 }
                        handleLinkAction(
                            link = packLink,
                            label = ContentFormatters.formatPlaybackTitle(
                                content = currentContent,
                                link = packLink,
                                seasonNumber = season.seasonNumber
                            ),
                            linkKey = "season_mkv_${season.seasonNumber}_${packLink.id.ifBlank { packLink.name }}",
                            seasonNumber = season.seasonNumber,
                            isZip = false,
                            isMkv = true,
                            slotIndex = origIdx
                        )
                    },
                    onTelegramSeasonPack = { season, packLink ->
                        val zipIdx = season.seasonZipLinks.indexOf(packLink).takeIf { it >= 0 }
                        val mkvIdx = season.seasonMkvLinks.indexOf(packLink).takeIf { it >= 0 }
                        val inferredScope = when {
                            packLink.id.equals("folder", ignoreCase = true) -> LinkSlotScope.FOLDER
                            zipIdx != null -> LinkSlotScope.ZIP
                            else -> LinkSlotScope.MKV
                        }
                        handleTelegramLink(
                            link = packLink,
                            seasonNumber = season.seasonNumber,
                            subtitle = "Season ${season.seasonNumber} Pack",
                            fallbackScope = inferredScope,
                            slotIndex = zipIdx ?: mkvIdx
                        )
                    },
                    isSeasonAccessible = { season ->
                        RoleUtils.isSeasonAccessible(season, userProfile, currentContent)
                    },
                    cartItems = cartItems,
                    seasonFee = seasonFee,
                    onAddToCart = if (BuildConfig.IS_PLAY_BUILD) null else onAddToCart,
                    onNavigateToCart = if (BuildConfig.IS_PLAY_BUILD) null else onNavigateToCart,
                    onNavigateToMembership = if (isUserStatusActive || currentContent.status.equals("selected_content", ignoreCase = true)) null else onNavigateToMembership,
                    topSpacing = sectionGapDp
                )
            }

            if (validMovieLinks.isNotEmpty() || (!hasAnyLinks && currentContent.seasons.isEmpty())) {
                item(key = "movie_links_${currentContent.id}", contentType = "movie_links") {
                    val linksCardBorder = remember {
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF10B981).copy(alpha = 0.45f),
                                Color(0xFF14B8A6).copy(alpha = 0.35f),
                                Color(0xFF06B6D4).copy(alpha = 0.45f)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = sectionGapDp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, linksCardBorder, RoundedCornerShape(22.dp))
                            .padding(18.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CloudDownload,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isSeriesContent) {
                                        if (validMovieLinks.isNotEmpty()) "Series Download & Play Links" else "Seasons & Episodes"
                                    } else {
                                        "Download & Play Links"
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            if (validMovieLinks.isNotEmpty()) {
                                val movieLinkColumns = if (!isLandscape) {
                                    1
                                } else {
                                    when {
                                        availableWidthDp >= 1020 -> 3
                                        availableWidthDp >= 660 -> 2
                                        else -> 1
                                    }.coerceAtMost(validMovieLinks.size.coerceAtLeast(1))
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    validMovieLinks.chunked(movieLinkColumns).forEach { rowLinks ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            rowLinks.forEach { link ->
                                                val linkKey = "movie_${link.id}"
                                                val origIdx = currentContent.movieLinks.indexOf(link).takeIf { it >= 0 }
                                                StreamLinkActionCard(
                                                    link = link,
                                                    isLocked = !canPlay,
                                                    isExtracting = extractingLinkId == linkKey,
                                                    onPlay = {
                                                        handleLinkAction(
                                                            link = link,
                                                            label = ContentFormatters.formatPlaybackTitle(
                                                                content = currentContent,
                                                                link = link
                                                            ),
                                                            linkKey = linkKey,
                                                            slotIndex = origIdx
                                                        )
                                                    },
                                                    onDownload = {
                                                        handleLinkAction(
                                                            link = link,
                                                            label = ContentFormatters.formatPlaybackTitle(
                                                                content = currentContent,
                                                                link = link
                                                            ),
                                                            linkKey = linkKey,
                                                            slotIndex = origIdx
                                                        )
                                                    },
                                                    onTelegram = {
                                                        handleTelegramLink(
                                                            link = link,
                                                            fallbackScope = LinkSlotScope.MOVIE,
                                                            slotIndex = origIdx
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                // Coming Soon Card when movie/series has no links yet (Matching web MovieDetails.tsx lines 4215-4268)
                                val formattedExpected = remember(currentContent.releaseDate) {
                                    ContentFormatters.formatReleaseDate(currentContent.releaseDate)
                                }
                                val comingSoonBrush = remember {
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFFF59E0B).copy(alpha = 0.12f),
                                            Color(0xFFF97316).copy(alpha = 0.12f)
                                        )
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(comingSoonBrush)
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
                                                text = "✨ Coming Soon",
                                                color = Color(0xFFD97706),
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = if (formattedExpected.isNotBlank()) {
                                                    "Expected Release Date: $formattedExpected"
                                                } else {
                                                    "Release Date TBA — Subscribe to get notified when available!"
                                                },
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Box(
                                            modifier = Modifier
                                                .tvFocusTarget(
                                                    label = if (isSubscribedUpcoming) "Subscribed" else "Notify Me",
                                                    category = "BUTTON",
                                                    actionHint = "OK • Toggle",
                                                    shape = RoundedCornerShape(12.dp),
                                                    scaleOnFocus = 1.05f
                                                )
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (isSubscribedUpcoming) Color(0xFF10B981).copy(alpha = 0.2f)
                                                    else Color(0xFFF59E0B)
                                                )
                                                .clickable { handleToggleUpcomingSubscription() }
                                                .padding(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = if (isSubscribedUpcoming) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                                    contentDescription = "Notify Me",
                                                    tint = if (isSubscribedUpcoming) Color(0xFF10B981) else Color.Black,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = if (isSubscribedUpcoming) "Subscribed" else "Notify Me",
                                                    color = if (isSubscribedUpcoming) Color(0xFF10B981) else Color.Black,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Black
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. Contact Support & Community Channels
            item(key = "support_${currentContent.id}", contentType = "support") {
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = sectionGapDp)) {
                    ContactSupportButtons(
                        content = currentContent,
                        userProfile = userProfile
                    )
                }
            }

            // 7. Recommended For You Carousel (assigned & accessible first)
            if (sortedRecommended.isNotEmpty()) {
                item(key = "recommended_${currentContent.id}", contentType = "recommended") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = sectionGapDp + 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Recommend,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Recommended For You",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        LazyRow(
                            state = recommendedRowState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 12.dp)
                        ) {
                            items(
                                items = sortedRecommended,
                                key = { it.id },
                                contentType = { "recommended_card" }
                            ) { item ->
                                ContentCard(
                                    content = item,
                                    onClick = { onRecommendedClick(item.id) },
                                    userProfile = userProfile,
                                    isFavorite = favoritesSet.contains(item.id),
                                    isWatchLater = watchLaterSet.contains(item.id),
                                    isWatched = watchedEpisodeIds.contains(item.id),
                                    onToggleFavorite = {
                                        onToggleFavoriteItem?.invoke(item.id)
                                    },
                                    onToggleWatchLater = {
                                        onToggleWatchLaterItem?.invoke(item.id)
                                    },
                                    modifier = Modifier.width(cardLayout.normalCardWidth)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Modals (kept mounted via `visible` so both opening AND closing animations play cleanly)
        PosterLightboxModal(
            visible = showPosterLightbox,
            images = galleryImages,
            title = currentContent.title,
            contentId = currentContent.id,
            posterUrl = currentContent.posterUrl,
            onDismiss = { showPosterLightbox = false }
        )

        SharePreviewModal(
            visible = sharePreviewConfig.isOpen,
            content = currentContent,
            title = sharePreviewConfig.title,
            contentTitle = sharePreviewConfig.contentTitle,
            posterUrl = sharePreviewConfig.posterUrl,
            shareText = sharePreviewConfig.text,
            shareSubject = sharePreviewConfig.shareSubject,
            themeColor = "cyan",
            onDismiss = {
                sharePreviewConfig = sharePreviewConfig.copy(isOpen = false)
            }
        )

        if (showPlaybackModal) {
            PlaybackOptionsModal(
                title = activePlaybackTitle,
                streamUrl = activePlaybackUrl,
                candidates = activeCandidates,
                linkName = activePlaybackLinkName,
                linkSize = activePlaybackLinkSize,
                contentId = currentContent.id,
                contentKey = activePlaybackContentKey,
                posterUrl = currentContent.posterUrl,
                sourceUrl = activePlaybackSourceUrl,
                isSeries = currentContent.type.equals("series", ignoreCase = true),
                isZip = activePlaybackIsZip,
                isMkv = activePlaybackIsMkv,
                slotScope = activePlaybackSlotScope,
                slotSeasonNumber = activePlaybackSeasonNumber,
                slotEpisodeNumber = activePlaybackEpisode?.episodeNumber,
                slotLinkIndex = activePlaybackLinkIndex,
                slotLinkId = activePlaybackLinkId,
                slotLinkName = activePlaybackRawLinkName,
                isLinkReported = isLinkReported(
                    linkId = activePlaybackLinkId,
                    linkUrl = activePlaybackSourceUrl,
                    linkName = activePlaybackLinkName,
                    seasonNumber = activePlaybackSeasonNumber,
                    episodeNumber = activePlaybackEpisode?.episodeNumber
                ),
                onReportLink = {
                    if (userProfile == null || userProfile.isGuest) {
                        showPlaybackModal = false
                        onLoginPrompt()
                    } else {
                        scope.launch {
                            val safeReportUrl = activePlaybackSourceUrl
                                .ifBlank { activePlaybackUrl }
                                .takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }
                                .orEmpty()
                            val (_, msg) = firestoreRepo?.reportBrokenLink(
                                content = currentContent,
                                linkId = activePlaybackLinkId,
                                linkName = activePlaybackLinkName.ifBlank { "Link" },
                                linkUrl = safeReportUrl,
                                seasonNumber = activePlaybackSeasonNumber,
                                episodeNumber = activePlaybackEpisode?.episodeNumber
                            ) ?: (false to "Unable to submit report right now")
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onTrackLinkOpen = { linkLabel ->
                    val resolvedLabel = com.moviznow.app.data.util.ClickHistoryUtils.buildReportedLinkTag(
                        linkName = linkLabel,
                        seasonNumber = activePlaybackSeasonNumber,
                        episodeNumber = activePlaybackEpisode?.episodeNumber
                    )
                    firestoreRepo?.recordLinkOpen(currentContent.id, currentContent.title, resolvedLabel)
                },
                onDismiss = { showPlaybackModal = false },
                onDownloadStarted = onNavigateToDownloads,
                onPlayInApp = { url ->
                    PlaybackProgressStore.savePreferredQuality(
                        context = context,
                        contentId = currentContent.id,
                        qualityName = activePlaybackLinkName,
                        linkId = activePlaybackLinkId
                    )
                    if (activePlaybackSeasonNumber != null && activePlaybackEpisode != null) {
                        PlaybackProgressStore.saveLastSeriesEpisode(
                            context = context,
                            contentId = currentContent.id,
                            seasonNumber = activePlaybackSeasonNumber!!,
                            episodeNumber = activePlaybackEpisode!!.episodeNumber
                        )
                    }
                    val updatedOptions = activePlaybackQualityOptions.map { opt ->
                        if (opt.id == activePlaybackLinkId) {
                            opt.copy(resolvedUrl = url, candidates = activeCandidates)
                        } else opt
                    }
                    val session = InAppPlaybackSession(
                        contentKey = activePlaybackContentKey.ifBlank {
                            PlaybackProgressStore.movieKey(currentContent.id)
                        },
                        content = currentContent,
                        seasonNumber = activePlaybackSeasonNumber,
                        episode = activePlaybackEpisode,
                        title = activePlaybackTitle,
                        streamUrl = url,
                        selectedLinkId = activePlaybackLinkId,
                        selectedQualityLabel = activePlaybackLinkName,
                        qualityOptions = updatedOptions,
                        candidates = activeCandidates,
                        accessibleSeasonNumbers = accessibleSeasonNumbers,
                        isFullSeasonMkv = activePlaybackIsMkv
                    )
                    if (onPlaySessionInApp != null) {
                        onPlaySessionInApp(session)
                    } else if (onPlayInAppDirectly != null) {
                        onPlayInAppDirectly(url, activePlaybackTitle)
                    } else {
                        onStreamLinkClick(StreamLink(id = "selected", name = activePlaybackLinkName.ifBlank { "Stream" }, url = url))
                    }
                }
            )
        }

        // Multi-Trailer Selection Modal (Matching web MovieDetails.tsx lines 5365-5422)
        AnimatedModalDialog(
            visible = showTrailerSelectionModal,
            onDismissRequest = { showTrailerSelectionModal = false },
            style = ModalAnimationStyle.CONTAINER,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp
            val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
            val trailerScrollState = rememberScrollState()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(if (isLandscape) 10.dp else 16.dp),
                contentAlignment = Alignment.Center
            ) {
                val firstTrailerRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    delay(80)
                    try { firstTrailerRequester.requestFocus() } catch (_: Exception) {}
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = if (isLandscape) 600.dp else 460.dp)
                        .heightIn(max = (screenHeightDp * 0.88f).dp)
                        .clip(RoundedCornerShape(if (isLandscape) 18.dp else 22.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(if (isLandscape) 18.dp else 22.dp))
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(if (isLandscape) 16.dp else 20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(trailerScrollState)
                            .remoteStepScroll(trailerScrollState, focusRequester = firstTrailerRequester),
                        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Videocam,
                                    contentDescription = null,
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Select Trailer",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = if (isLandscape) 16.sp else 17.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            IconButton(
                                onClick = { showTrailerSelectionModal = false },
                                modifier = Modifier
                                    .size(32.dp)
                                    .tvFocusTarget(
                                        label = "Close Trailer Modal",
                                        category = "DIALOG",
                                        actionHint = "OK • Close",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.1f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        val rows = if (isLandscape && allTrailers.size > 1) {
                            allTrailers.chunked(2)
                        } else {
                            allTrailers.map { listOf(it) }
                        }

                        rows.forEachIndexed { rowIdx, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEachIndexed { colIdx, trailer ->
                                    val globalIdx = if (isLandscape && allTrailers.size > 1) rowIdx * 2 + colIdx else rowIdx
                                    val isYt = trailer.url.contains("youtube.com", true) || trailer.url.contains("youtu.be", true)
                                    val trailerLabel = trailer.title.ifBlank { "Official Trailer" }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .let { if (globalIdx == 0) it.focusRequester(firstTrailerRequester) else it }
                                            .tvFocusTarget(
                                                label = trailerLabel,
                                                category = "TRAILER",
                                                actionHint = "OK • Watch",
                                                shape = RoundedCornerShape(14.dp),
                                                scaleOnFocus = 1.02f
                                            )
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                            .clickable {
                                                showTrailerSelectionModal = false
                                                activeTrailerUrl = trailer.url
                                                activeTrailerTitle = "${currentContent.title} - ${trailer.title}"
                                                showTrailerPopup = true
                                            }
                                            .padding(horizontal = 12.dp, vertical = if (isLandscape) 10.dp else 12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(if (isLandscape) 30.dp else 34.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isYt) Color(0xFFEF4444).copy(alpha = 0.2f)
                                                            else Color(0xFF10B981).copy(alpha = 0.2f)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.PlayArrow,
                                                        contentDescription = null,
                                                        tint = if (isYt) Color(0xFFEF4444) else Color(0xFF10B981),
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = trailerLabel,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontSize = if (isLandscape) 12.5.sp else 13.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Watch",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                if (isLandscape && allTrailers.size > 1 && rowItems.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        TrailerVideoPopupModal(
            isOpen = showTrailerPopup,
                trailerUrl = activeTrailerUrl,
                sampleUrl = sampleLinkUrl.takeIf { it.isNotBlank() && !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) },
                title = activeTrailerTitle,
                imdbId = resolvedImdbId.orEmpty(),
                movieYear = currentContent.year,
                trailers = allTrailers,
                onSelectTrailer = { selected ->
                    activeTrailerUrl = selected.url
                    activeTrailerTitle = "${currentContent.title} - ${selected.title.ifBlank { "Trailer" }}"
                },
                onClose = { showTrailerPopup = false },
                onOpenYouTube = {
                    val target = com.moviznow.app.ui.components.details.extractYouTubeVideoId(activeTrailerUrl) ?: activeTrailerUrl
                    if (!com.moviznow.app.util.ExternalAppLauncher.openYouTube(context, target)) {
                        Toast.makeText(context, "Cannot open YouTube", Toast.LENGTH_SHORT).show()
                    }
                }
        )

        // Locked Content Modal
        AnimatedModalDialog(
            visible = showLockedDialog,
            onDismissRequest = { showLockedDialog = false },
            style = ModalAnimationStyle.CONTAINER,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp
            val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
            val btnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
            val lockedScrollState = rememberScrollState()
            val actionBtnRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                delay(80)
                try { actionBtnRequester.requestFocus() } catch (_: Exception) {}
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(if (isLandscape) 10.dp else 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = if (isLandscape) 500.dp else 420.dp)
                        .heightIn(max = (screenHeightDp * 0.88f).dp)
                        .clip(RoundedCornerShape(if (isLandscape) 20.dp else 24.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(if (isLandscape) 20.dp else 24.dp))
                        .pointerInput(Unit) { detectTapGestures {} }
                        .padding(if (isLandscape) 16.dp else 22.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(lockedScrollState)
                            .remoteStepScroll(lockedScrollState, focusRequester = actionBtnRequester)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(if (isLandscape) 28.dp else 34.dp)
                        )
                        Text(
                            text = lockedDialogTitle.ifBlank { "Content Locked" },
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isLandscape) 16.sp else 18.sp
                        )
                        Text(
                            text = lockedDialogMessage,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = if (isLandscape) 13.sp else 14.sp,
                            lineHeight = if (isLandscape) 18.sp else 20.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val isGuestOrUnauth = userProfile == null || userProfile.isGuest
                        val isSCO = currentContent.status.equals("selected_content", ignoreCase = true)
                        val lockedTargetSeason = remember(lockedDialogSeasonNumber, currentContent.seasons) {
                            lockedDialogSeasonNumber?.let { sNum ->
                                currentContent.seasons.firstOrNull { it.seasonNumber == sNum }
                            }
                        }
                        val lockedCartCandidate = remember(currentContent.id, isSeriesContent, lockedTargetSeason, movieFee, seasonFee) {
                            if (BuildConfig.IS_PLAY_BUILD) null
                            else if (!isSeriesContent) {
                                val price = if (isSCO) movieFee * 2 else movieFee
                                com.moviznow.app.data.model.OrderItemRecord(
                                    contentId = currentContent.id,
                                    title = currentContent.title,
                                    type = "movie",
                                    price = price
                                )
                            } else if (lockedTargetSeason != null) {
                                val price = if (isSCO) seasonFee * 2 else seasonFee
                                val sId = lockedTargetSeason.id.ifBlank { "s${lockedTargetSeason.seasonNumber}" }
                                val sTitle = buildString {
                                    append("${currentContent.title} - Season ${lockedTargetSeason.seasonNumber}")
                                    if (lockedTargetSeason.title.isNotBlank() && !lockedTargetSeason.title.equals("Season ${lockedTargetSeason.seasonNumber}", true)) {
                                        append(" (${lockedTargetSeason.title})")
                                    }
                                }
                                com.moviznow.app.data.model.OrderItemRecord(
                                    contentId = currentContent.id,
                                    title = sTitle,
                                    type = "season",
                                    seasonNumber = lockedTargetSeason.seasonNumber,
                                    seasonId = sId,
                                    price = price
                                )
                            } else null
                        }
                        val isLockedCandidateInCart = remember(lockedCartCandidate, cartItems) {
                            val cand = lockedCartCandidate ?: return@remember false
                            cartItems.any { item ->
                                item.contentId == cand.contentId &&
                                    item.type == cand.type &&
                                    (cand.type == "movie" || item.seasonNumber == cand.seasonNumber || (!item.seasonId.isNullOrBlank() && item.seasonId == cand.seasonId))
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { showLockedDialog = false },
                                modifier = Modifier
                                    .heightIn(min = btnHeight)
                                    .tvFocusTarget(
                                        label = "Close",
                                        category = "DIALOG",
                                        actionHint = "OK • Close",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.05f
                                    )
                            ) {
                                Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            if (!BuildConfig.IS_PLAY_BUILD && !isGuestOrUnauth && lockedCartCandidate != null) {
                                Button(
                                    onClick = {
                                        showLockedDialog = false
                                        if (isLockedCandidateInCart) {
                                            onNavigateToCart()
                                        } else {
                                            onAddToCart(lockedCartCandidate)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = btnHeight)
                                        .focusRequester(actionBtnRequester)
                                        .tvFocusTarget(
                                            label = if (isLockedCandidateInCart) "View Cart" else "Add to Cart (Rs ${lockedCartCandidate.price})",
                                            category = "DIALOG",
                                            actionHint = "OK • Cart",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.05f
                                        )
                                ) {
                                    Text(
                                        text = if (isLockedCandidateInCart) "View Cart" else "Add to Cart (Rs ${lockedCartCandidate.price})",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            val showPrimaryAction = !(isUserStatusActive && lockedDialogActionType == RoleUtils.ActionType.MEMBERSHIP)
                            if (showPrimaryAction) {
                                Button(
                                    onClick = {
                                        showLockedDialog = false
                                        when (lockedDialogActionType) {
                                            RoleUtils.ActionType.LOGIN -> onLoginPrompt()
                                            RoleUtils.ActionType.MEMBERSHIP -> onNavigateToMembership()
                                            RoleUtils.ActionType.CART -> onNavigateToCart()
                                            RoleUtils.ActionType.CONTACT -> onNavigateToContact()
                                            RoleUtils.ActionType.NONE -> {}
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (!isGuestOrUnauth && lockedCartCandidate != null) Color(0xFFF59E0B) else emeraldBtnBg,
                                        contentColor = if (!isGuestOrUnauth && lockedCartCandidate != null) Color.Black else emeraldBtnFg
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = btnHeight)
                                        .let { if (isGuestOrUnauth || lockedCartCandidate == null) it.focusRequester(actionBtnRequester) else it }
                                        .tvFocusTarget(
                                            label = lockedDialogActionLabel.ifBlank { "OK" },
                                            category = "DIALOG",
                                            actionHint = "OK • Select",
                                            shape = RoundedCornerShape(12.dp),
                                            scaleOnFocus = 1.05f
                                        )
                                ) {
                                    Text(
                                        text = lockedDialogActionLabel.ifBlank { "OK" },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Extraction Error Modal: shown when Pixeldrain, FSL & FSL2 are missing after link extraction
        ExtractionErrorDialog(
            visible = showExtractionErrorDialog,
            failedInfo = failedExtractionInfo,
            fallbackContent = currentContent,
            userProfile = userProfile,
            supportNumber = appSettings.supportNumber,
            languageManager = langMgr,
            firestoreRepo = firestoreRepo,
            onLoginPrompt = onLoginPrompt,
            onDismiss = { showExtractionErrorDialog = false }
        )

        TelegramDownloadModal(
            isOpen = showTelegramDownloadModal,
            onClose = {
                showTelegramDownloadModal = false
                selectedTelegramLink = null
                selectedTelegramSubtitle = null
                selectedTelegramSlot = null
            },
            contentItem = currentContent,
            languageManager = langMgr,
            selectedLink = selectedTelegramLink,
            selectedLinkSubtitle = selectedTelegramSubtitle,
            selectedSlot = selectedTelegramSlot
        )
    }
}
