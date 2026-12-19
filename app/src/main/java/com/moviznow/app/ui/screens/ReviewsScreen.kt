package com.moviznow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ReviewItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.ReviewFilterOption
import com.moviznow.app.data.util.ReviewSortMode
import com.moviznow.app.data.util.ReviewSummaryStats
import com.moviznow.app.data.util.ReviewsViewUtils
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.VipGold
import com.moviznow.app.ui.theme.VipGoldLight
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class AvatarTone(
    val bg: Color,
    val fg: Color,
    val border: Color
)

@Composable
private fun avatarTones(isDark: Boolean): List<AvatarTone> = remember(isDark) {
    if (isDark) {
        listOf(
            AvatarTone(Color(0xFF10B981).copy(alpha = 0.14f), Color(0xFF6EE7B7), Color(0xFF10B981).copy(alpha = 0.30f)),
            AvatarTone(Color(0xFF14B8A6).copy(alpha = 0.14f), Color(0xFF5EEAD4), Color(0xFF14B8A6).copy(alpha = 0.30f)),
            AvatarTone(Color(0xFF0EA5E9).copy(alpha = 0.14f), Color(0xFF7DD3FC), Color(0xFF0EA5E9).copy(alpha = 0.30f)),
            AvatarTone(Color(0xFFF59E0B).copy(alpha = 0.14f), Color(0xFFFCD34D), Color(0xFFF59E0B).copy(alpha = 0.30f)),
            AvatarTone(Color(0xFF71717A).copy(alpha = 0.18f), Color(0xFFD4D4D8), Color(0xFF71717A).copy(alpha = 0.32f))
        )
    } else {
        listOf(
            AvatarTone(Color(0xFF10B981).copy(alpha = 0.12f), Color(0xFF047857), Color(0xFF10B981).copy(alpha = 0.25f)),
            AvatarTone(Color(0xFF14B8A6).copy(alpha = 0.12f), Color(0xFF0F766E), Color(0xFF14B8A6).copy(alpha = 0.25f)),
            AvatarTone(Color(0xFF0EA5E9).copy(alpha = 0.12f), Color(0xFF0369A1), Color(0xFF0EA5E9).copy(alpha = 0.25f)),
            AvatarTone(Color(0xFFF59E0B).copy(alpha = 0.12f), Color(0xFFB45309), Color(0xFFF59E0B).copy(alpha = 0.25f)),
            AvatarTone(Color(0xFF71717A).copy(alpha = 0.12f), Color(0xFF3F3F46), Color(0xFF71717A).copy(alpha = 0.25f))
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReviewsScreen(
    reviews: List<ReviewItem>,
    userProfile: UserProfile?,
    onAddReview: (ReviewItem) -> Unit,
    onDeleteReview: ((ReviewItem) -> Unit)? = null,
    onBackClick: () -> Unit = {},
    appName: String = "MovizNow",
    onLoginClick: (() -> Unit)? = null,
    scheduledDeleteIds: Set<String> = emptySet(),
    supportNumber: String = "3416286423",
    isAdminContactEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldText = if (isDark) Emerald400 else Emerald600
    val cardBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.28f else 0.18f)
    val cardSurface = MaterialTheme.colorScheme.surface
    val listState = rememberLazyListState()
    val railScrollState = rememberScrollState()

    val isSignedIn = userProfile != null && userProfile.uid.isNotBlank() && !userProfile.isGuest
    val isAdminOrOwner = isSignedIn && (
        userProfile?.role.equals("admin", ignoreCase = true) ||
            userProfile?.role.equals("owner", ignoreCase = true)
        )

    // Filter, search, sort & pagination state
    var filterOption by remember { mutableStateOf(ReviewFilterOption.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(ReviewSortMode.NEWEST) }
    var visibleLimit by remember { mutableIntStateOf(ReviewsViewUtils.INITIAL_VISIBLE_COUNT) }

    // Composer state
    var composerRating by remember { mutableIntStateOf(5) }
    var composerText by remember { mutableStateOf("") }
    var composerCity by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    var submitSuccess by remember { mutableStateOf<String?>(null) }

    // Inline edit state
    var editingReviewId by remember { mutableStateOf<String?>(null) }
    var editingReviewText by remember { mutableStateOf("") }
    var editingReviewRating by remember { mutableIntStateOf(5) }

    // Delete confirmation dialog state
    var reviewToDelete by remember { mutableStateOf<ReviewItem?>(null) }

    // Reset visible limit when filter/search/sort changes
    LaunchedEffect(filterOption, searchQuery, sortMode) {
        visibleLimit = ReviewsViewUtils.INITIAL_VISIBLE_COUNT
    }

    // Auto-clear success notice after 5 seconds (matching Web)
    LaunchedEffect(submitSuccess) {
        if (submitSuccess != null) {
            delay(5000L)
            submitSuccess = null
        }
    }

    val mergedReviews = remember(reviews, userProfile, scheduledDeleteIds) {
        ReviewsViewUtils.mergeReviewsWithUserProfile(
            reviews = reviews,
            userProfile = userProfile,
            scheduledDeleteIds = scheduledDeleteIds
        )
    }

    val summary = remember(mergedReviews) {
        ReviewsViewUtils.computeReviewSummaryStats(mergedReviews)
    }

    val myReviewsCount = remember(mergedReviews, userProfile) {
        maxOf(
            ReviewsViewUtils.countUserReviews(mergedReviews, userProfile),
            userProfile?.reviews?.size ?: 0
        )
    }

    val reachedMaxReviews = isSignedIn && myReviewsCount >= ReviewsViewUtils.MAX_REVIEWS_PER_USER

    val filteredReviews = remember(mergedReviews, filterOption, searchQuery, sortMode, userProfile) {
        ReviewsViewUtils.filterAndSortReviews(
            reviews = mergedReviews,
            filter = filterOption,
            searchQuery = searchQuery,
            sortMode = sortMode,
            userProfile = userProfile
        )
    }

    val visibleReviews = remember(filteredReviews, visibleLimit) {
        filteredReviews.take(visibleLimit)
    }
    val hasMoreReviews = filteredReviews.size > visibleLimit
    val hasActiveFilter = filterOption != ReviewFilterOption.ALL || searchQuery.trim().isNotEmpty()
    val resolvedAppName = appName.ifBlank { "MovizNow" }
    val tones = avatarTones(isDark)

    fun submitComposerReview() {
        submitError = null
        submitSuccess = null
        val profile = userProfile
        if (profile == null || profile.uid.isBlank() || profile.isGuest) {
            onLoginClick?.invoke()
            return
        }
        val cleanText = composerText.trim()
        if (cleanText.isEmpty() || submitting) return

        if (myReviewsCount >= ReviewsViewUtils.MAX_REVIEWS_PER_USER) {
            submitError = "You have submitted the maximum allowed 3 reviews per account. Thank you for your feedback!"
            return
        }

        submitting = true
        val existingIds = (profile.reviews.keys + mergedReviews.map { it.id }).toSet()
        val reviewId = ReviewsViewUtils.generateAlphanumericReviewId(existingIds)
        val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
        val resolvedCity = profile.city.ifBlank { composerCity.trim() }.ifBlank { null }
        val newReview = ReviewItem(
            id = reviewId,
            userId = profile.uid,
            userName = profile.displayName.ifBlank {
                profile.phone.ifBlank {
                    profile.email.substringBefore('@').ifBlank { "User" }
                }
            },
            userEmail = profile.email,
            rating = composerRating.coerceIn(1, 5),
            comment = cleanText,
            date = nowIso,
            city = resolvedCity
        )

        onAddReview(newReview)
        composerText = ""
        composerRating = 5
        composerCity = ""
        submitting = false
        submitSuccess = "Your review has been submitted!"
    }

    fun saveInlineEdit(review: ReviewItem) {
        val profile = userProfile ?: return
        val trimmed = editingReviewText.trim()
        if (trimmed.isEmpty() || profile.uid.isBlank() || profile.isGuest) return

        submitError = null
        val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
        val updated = review.copy(
            userId = review.userId.ifBlank { profile.uid },
            userName = profile.displayName.ifBlank { review.userName.ifBlank { "User" } },
            userEmail = review.userEmail.ifBlank { profile.email },
            city = profile.city.ifBlank { review.city },
            rating = editingReviewRating.coerceIn(1, 5),
            comment = trimmed,
            date = nowIso
        )
        onAddReview(updated)
        editingReviewId = null
        editingReviewText = ""
        editingReviewRating = 5
        submitSuccess = "Your review has been updated!"
    }

    val summarySection: @Composable () -> Unit = {
        ReviewsSummaryCard(
            appName = resolvedAppName,
            summary = summary,
            filterOption = filterOption,
            onToggleStarFilter = { star ->
                val target = ReviewsViewUtils.exactStarFilter(star)
                filterOption = if (filterOption == target) ReviewFilterOption.ALL else target
            },
            emeraldText = emeraldText,
            cardSurface = cardSurface,
            cardBorderColor = cardBorderColor,
            isDark = isDark
        )
    }

    val composerSection: @Composable () -> Unit = {
        when {
            !isSignedIn -> {
                GuestReviewPromptCard(
                    onLoginClick = onLoginClick,
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor
                )
            }

            reachedMaxReviews -> {
                MaxReviewsBanner(emeraldText = emeraldText, isDark = isDark)
            }

            else -> {
                ReviewComposerCard(
                    myReviewsCount = myReviewsCount,
                    rating = composerRating,
                    onRatingChange = { composerRating = it },
                    showCityInput = userProfile?.city.isNullOrBlank(),
                    city = composerCity,
                    onCityChange = { composerCity = it },
                    text = composerText,
                    onTextChange = { if (it.length <= ReviewsViewUtils.MAX_REVIEW_LENGTH) composerText = it },
                    submitting = submitting,
                    submitError = submitError,
                    submitSuccess = submitSuccess,
                    onDismissError = { submitError = null },
                    onDismissSuccess = { submitSuccess = null },
                    onSubmit = ::submitComposerReview,
                    emeraldText = emeraldText,
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor,
                    isDark = isDark
                )
            }
        }
    }

    val scheduledDeleteSection: @Composable () -> Unit = {
        val sortedPendingIds = remember(scheduledDeleteIds) { scheduledDeleteIds.sorted() }
        if (sortedPendingIds.isNotEmpty()) {
            ScheduledDeleteReviewsBanner(
                pendingIds = sortedPendingIds,
                isDark = isDark,
                isAdminContactEnabled = isAdminContactEnabled,
                onContactAdmin = {
                    val formattedIds = sortedPendingIds.joinToString(", ") { "#$it" }
                    val msg = buildString {
                        append("Assalam O Alaikum! Admin,\n\n")
                        append("Name: ${userProfile?.displayName?.takeIf { it.isNotBlank() } ?: "Unknown"}\n")
                        append("Email: ${userProfile?.email?.takeIf { it.isNotBlank() } ?: "N/A"}\n")
                        append("Phone: ${userProfile?.phone?.takeIf { it.isNotBlank() } ?: "N/A"}\n\n")
                        append("Please delete my review immediately ($formattedIds).")
                    }
                    val adminPhone = supportNumber.ifBlank { "3416286423" }
                    if (!com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, adminPhone, msg)) {
                        val digits = adminPhone.replace(Regex("[^0-9]"), "")
                        val fallbackPhone = when {
                            digits.startsWith("0") -> "92" + digits.substring(1)
                            !digits.startsWith("92") && digits.length == 10 -> "92$digits"
                            else -> digits.ifBlank { "923416286423" }
                        }
                        com.moviznow.app.util.ExternalAppLauncher.openUrl(
                            context,
                            "https://api.whatsapp.com/send?phone=$fallbackPhone"
                        )
                    }
                }
            )
        }
    }

    val topLevelFeedback: @Composable () -> Unit = {
        if ((!isSignedIn || reachedMaxReviews) && (submitError != null || submitSuccess != null)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                submitError?.let { err ->
                    FeedbackBanner(
                        message = err,
                        isError = true,
                        onDismiss = { submitError = null },
                        isDark = isDark
                    )
                }
                submitSuccess?.let { msg ->
                    FeedbackBanner(
                        message = msg,
                        isError = false,
                        onDismiss = { submitSuccess = null },
                        isDark = isDark
                    )
                }
            }
        }
    }

    val toolbarSection: @Composable () -> Unit = {
        ReviewsToolbar(
            summary = summary,
            myReviewsCount = myReviewsCount,
            isSignedIn = isSignedIn,
            filterOption = filterOption,
            onFilterChange = { filterOption = it },
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            sortMode = sortMode,
            onCycleSort = {
                sortMode = when (sortMode) {
                    ReviewSortMode.NEWEST -> ReviewSortMode.HIGHEST
                    ReviewSortMode.HIGHEST -> ReviewSortMode.LOWEST
                    ReviewSortMode.LOWEST -> ReviewSortMode.NEWEST
                }
            },
            visibleCount = visibleReviews.size,
            totalFilteredCount = filteredReviews.size,
            hasActiveFilter = hasActiveFilter,
            onClearFilters = {
                filterOption = ReviewFilterOption.ALL
                searchQuery = ""
            },
            emeraldText = emeraldText,
            cardSurface = cardSurface,
            cardBorderColor = cardBorderColor
        )
    }

    val buildCard: @Composable (ReviewItem, Modifier) -> Unit = { review, cardModifier ->
        val isMyReview = ReviewsViewUtils.isReviewOwnedByUser(review, userProfile)
        val canEdit = isMyReview && ReviewsViewUtils.isUserDocReviewId(review.id) && editingReviewId != review.id
        val canDelete = onDeleteReview != null && (isAdminOrOwner || isMyReview)
        val tone = tones[ReviewsViewUtils.getAvatarToneIndex(review.userName.ifBlank { review.id }, tones.size)]

        ReviewCard(
            review = review,
            avatarTone = tone,
            isMyReview = isMyReview,
            canEdit = canEdit,
            canDelete = canDelete,
            isEditing = editingReviewId == review.id,
            editingText = editingReviewText,
            editingRating = editingReviewRating,
            onEditingTextChange = {
                if (it.length <= ReviewsViewUtils.MAX_REVIEW_LENGTH) editingReviewText = it
            },
            onEditingRatingChange = { editingReviewRating = it },
            onStartEdit = {
                editingReviewId = review.id
                editingReviewText = ReviewsViewUtils.getReviewBody(review)
                editingReviewRating = review.rating.coerceIn(1, 5)
            },
            onCancelEdit = {
                editingReviewId = null
                editingReviewText = ""
                editingReviewRating = 5
            },
            onSaveEdit = { saveInlineEdit(review) },
            onDeleteClick = { reviewToDelete = review },
            emeraldText = emeraldText,
            cardSurface = cardSurface,
            cardBorderColor = cardBorderColor,
            isDark = isDark,
            modifier = cardModifier
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "User Reviews",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.tvFocusTarget(label = "Back", shape = CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
                ),
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val isTwoColumnLayout = maxWidth >= 840.dp
            val useTwoColCards = if (isTwoColumnLayout) {
                (maxWidth - 360.dp - 64.dp) >= 540.dp
            } else {
                maxWidth >= 640.dp
            }

            if (isTwoColumnLayout) {
                // Wide / Tablet / TV Two-Column Workspace: Sticky Left Rail | Reviews Feed
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .width(356.dp)
                            .fillMaxHeight()
                            .verticalScroll(railScrollState)
                            .padding(top = 12.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        summarySection()
                        composerSection()
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if ((!isSignedIn || reachedMaxReviews) && (submitError != null || submitSuccess != null)) {
                            item(key = "top_feedback") { topLevelFeedback() }
                        }

                        if (scheduledDeleteIds.isNotEmpty()) {
                            item(key = "scheduled_delete_notice") { scheduledDeleteSection() }
                        }

                        item(key = "toolbar") { toolbarSection() }

                        if (filteredReviews.isEmpty()) {
                            item(key = "empty_state") {
                                EmptyReviewsCard(
                                    hasActiveFilter = hasActiveFilter,
                                    onClearFilters = {
                                        filterOption = ReviewFilterOption.ALL
                                        searchQuery = ""
                                    },
                                    cardSurface = cardSurface,
                                    cardBorderColor = cardBorderColor
                                )
                            }
                        } else if (useTwoColCards) {
                            val pairs = visibleReviews.chunked(2)
                            items(
                                items = pairs,
                                key = { pair -> pair.joinToString("-") { it.id } }
                            ) { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    buildCard(pair[0], Modifier.weight(1f))
                                    if (pair.size > 1) {
                                        buildCard(pair[1], Modifier.weight(1f))
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            items(visibleReviews, key = { it.id }) { review ->
                                buildCard(review, Modifier.fillMaxWidth())
                            }
                        }

                        if (hasMoreReviews) {
                            item(key = "show_more") {
                                ShowAllReviewsButton(
                                    totalCount = filteredReviews.size,
                                    onClick = { visibleLimit = filteredReviews.size },
                                    cardSurface = cardSurface,
                                    cardBorderColor = cardBorderColor
                                )
                            }
                        }
                    }
                }
            } else {
                // Compact / Mobile Single-Column Feed matching Web mobile layout
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "summary") { summarySection() }
                    item(key = "composer") { composerSection() }

                    if ((!isSignedIn || reachedMaxReviews) && (submitError != null || submitSuccess != null)) {
                        item(key = "top_feedback") { topLevelFeedback() }
                    }

                    if (scheduledDeleteIds.isNotEmpty()) {
                        item(key = "scheduled_delete_notice") { scheduledDeleteSection() }
                    }

                    item(key = "toolbar") { toolbarSection() }

                    if (filteredReviews.isEmpty()) {
                        item(key = "empty_state") {
                            EmptyReviewsCard(
                                hasActiveFilter = hasActiveFilter,
                                onClearFilters = {
                                    filterOption = ReviewFilterOption.ALL
                                    searchQuery = ""
                                },
                                cardSurface = cardSurface,
                                cardBorderColor = cardBorderColor
                            )
                        }
                    } else if (useTwoColCards) {
                        val pairs = visibleReviews.chunked(2)
                        items(
                            items = pairs,
                            key = { pair -> pair.joinToString("-") { it.id } }
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                buildCard(pair[0], Modifier.weight(1f))
                                if (pair.size > 1) {
                                    buildCard(pair[1], Modifier.weight(1f))
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(visibleReviews, key = { it.id }) { review ->
                            buildCard(review, Modifier.fillMaxWidth())
                        }
                    }

                    if (hasMoreReviews) {
                        item(key = "show_more") {
                            ShowAllReviewsButton(
                                totalCount = filteredReviews.size,
                                onClick = { visibleLimit = filteredReviews.size },
                                cardSurface = cardSurface,
                                cardBorderColor = cardBorderColor
                            )
                        }
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog (matching Web ConfirmModal)
    val pendingDelete = reviewToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { reviewToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "Delete Review",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to delete this review? This action cannot be undone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editingReviewId == pendingDelete.id) {
                            editingReviewId = null
                            editingReviewText = ""
                            editingReviewRating = 5
                        }
                        reviewToDelete = null
                        onDeleteReview?.invoke(pendingDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.tvFocusTarget(
                        label = "Delete",
                        shape = RoundedCornerShape(10.dp)
                    )
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { reviewToDelete = null },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.tvFocusTarget(
                        label = "Cancel",
                        shape = RoundedCornerShape(10.dp)
                    )
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun ReviewsSummaryCard(
    appName: String,
    summary: ReviewSummaryStats,
    filterOption: ReviewFilterOption,
    onToggleStarFilter: (Int) -> Unit,
    emeraldText: Color,
    cardSurface: Color,
    cardBorderColor: Color,
    isDark: Boolean
) {
    val activeExactStar = ReviewsViewUtils.filterOptionToExactStar(filterOption)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Reviews & Ratings",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = emeraldText
                )
                Text(
                    text = "User Reviews",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = "See what others are saying about $appName",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }

            HorizontalDivider(color = cardBorderColor)

            // Big average score + stars
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = summary.averageFormatted,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    lineHeight = 46.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        val filledStars = summary.average.roundToInt()
                        for (star in 1..5) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = if (star <= filledStars) VipGold else MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = "Based on ${summary.total} ${if (summary.total == 1) "review" else "reviews"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // Interactive Rating Distribution Bars
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (num in 5 downTo 1) {
                    val count = summary.ratingCounts[num] ?: 0
                    val fraction = if (summary.total > 0) count.toFloat() / summary.total.toFloat() else 0f
                    val isActiveBar = activeExactStar == num
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isActiveBar) VipGold.copy(alpha = if (isDark) 0.18f else 0.14f)
                                else Color.Transparent
                            )
                            .clickable { onToggleStarFilter(num) }
                            .tvFocusTarget(
                                label = "Filter $num star reviews ($count)",
                                shape = RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = num.toString(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isActiveBar) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(12.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = VipGold,
                            modifier = Modifier.size(12.dp)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isDark) Color.White.copy(alpha = 0.08f)
                                    else Color.Black.copy(alpha = 0.07f)
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (num >= 4) VipGoldLight else Emerald500)
                            )
                        }
                        Text(
                            text = count.toString(),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(28.dp)
                        )
                    }
                }
            }

            // Inline community stats strip
            if (summary.total > 0) {
                HorizontalDivider(color = cardBorderColor)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CommunityStatCell(
                        value = "${summary.positiveSharePct}%",
                        label = "4–5 Stars",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(cardBorderColor)
                    )
                    CommunityStatCell(
                        value = summary.uniqueReviewersCount.toString(),
                        label = "Members",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(cardBorderColor)
                    )
                    CommunityStatCell(
                        value = summary.uniqueCitiesCount.toString(),
                        label = "Cities",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CommunityStatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GuestReviewPromptCard(
    onLoginClick: (() -> Unit)?,
    cardSurface: Color,
    cardBorderColor: Color
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Write a Review",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Log in to your account to share your feedback and review!",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 19.sp
            )
            if (onLoginClick != null) {
                Button(
                    onClick = onLoginClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Emerald600,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .tvFocusTarget(
                            label = "Log In to Review",
                            shape = RoundedCornerShape(12.dp)
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.ChatBubbleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Log In to Review", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun MaxReviewsBanner(
    emeraldText: Color,
    isDark: Boolean
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Emerald500.copy(alpha = if (isDark) 0.12f else 0.10f),
        border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = emeraldText,
                modifier = Modifier
                    .size(18.dp)
                    .padding(top = 1.dp)
            )
            Text(
                text = "You have submitted the maximum allowed 3 reviews per account. Thank you for your feedback!",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = emeraldText,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun FeedbackBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    isDark: Boolean
) {
    val accent = if (isError) Color(0xFFEF4444) else Emerald500
    val textColor = if (isError) {
        if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    } else {
        if (isDark) Color(0xFF6EE7B7) else Color(0xFF047857)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = message,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss",
                    tint = textColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun ScheduledDeleteReviewsBanner(
    pendingIds: List<String>,
    isDark: Boolean,
    isAdminContactEnabled: Boolean,
    onContactAdmin: () -> Unit
) {
    val accent = Color(0xFFF59E0B)
    val titleColor = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E)
    val bodyColor = if (isDark) Color(0xFFFCD34D).copy(alpha = 0.88f) else Color(0xFFB45309)
    val idsLabel = pendingIds.joinToString(", ") { "#$it" }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = if (isDark) 0.12f else 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(top = 1.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = if (pendingIds.size == 1) {
                            "Your review is scheduled for deletion and will be permanently removed in the next update."
                        } else {
                            "Your deleted reviews are scheduled for deletion and will be permanently removed in the next update."
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                        lineHeight = 18.sp
                    )
                    Text(
                        text = "Want it deleted immediately? Contact Admin. ($idsLabel)",
                        fontSize = 11.5.sp,
                        color = bodyColor,
                        lineHeight = 16.sp
                    )
                }
            }

            if (isAdminContactEnabled) {
                Button(
                    onClick = onContactAdmin,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF128C7E),
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .tvFocusTarget(
                            label = "Contact Admin",
                            shape = RoundedCornerShape(10.dp)
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.SupportAgent,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Contact Admin",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewComposerCard(
    myReviewsCount: Int,
    rating: Int,
    onRatingChange: (Int) -> Unit,
    showCityInput: Boolean,
    city: String,
    onCityChange: (String) -> Unit,
    text: String,
    onTextChange: (String) -> Unit,
    submitting: Boolean,
    submitError: String?,
    submitSuccess: String?,
    onDismissError: () -> Unit,
    onDismissSuccess: () -> Unit,
    onSubmit: () -> Unit,
    emeraldText: Color,
    cardSurface: Color,
    cardBorderColor: Color,
    isDark: Boolean
) {
    val isRtlText = ReviewsViewUtils.containsArabicOrUrduScript(text)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Write a Review",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$myReviewsCount/${ReviewsViewUtils.MAX_REVIEWS_PER_USER} used",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            submitError?.let {
                FeedbackBanner(message = it, isError = true, onDismiss = onDismissError, isDark = isDark)
            }
            submitSuccess?.let {
                FeedbackBanner(message = it, isError = false, onDismiss = onDismissSuccess, isDark = isDark)
            }

            // Star Rating Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Overall Rating",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$rating/5 · ${ReviewsViewUtils.RATING_LABELS[rating] ?: ""}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) VipGoldLight else Color(0xFFB45309),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (star in 1..5) {
                        val selected = star <= rating
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) VipGold.copy(alpha = if (isDark) 0.12f else 0.10f) else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) VipGold.copy(alpha = 0.45f) else cardBorderColor
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clickable(enabled = !submitting) { onRatingChange(star) }
                                .tvFocusTarget(
                                    label = "Rate $star out of 5 stars",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.06f
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Rate $star stars",
                                    tint = if (selected) VipGold else MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Optional City Input (only when profile has no city)
            if (showCityInput) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Your City (Optional)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = city,
                        onValueChange = onCityChange,
                        placeholder = {
                            Text("Lahore, Karachi, Islamabad...", fontSize = 13.sp)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Place,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        singleLine = true,
                        enabled = !submitting,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Emerald500,
                            unfocusedBorderColor = cardBorderColor,
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = "Your City",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.01f
                            )
                    )
                }
            }

            // Quick Starter Prompts
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (prompt in ReviewsViewUtils.QUICK_REVIEW_PROMPTS) {
                    val alreadyAdded = text.lowercase().contains(prompt.lowercase())
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (alreadyAdded) {
                            Emerald500.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.background
                        },
                        border = BorderStroke(
                            1.dp,
                            if (alreadyAdded) Emerald500.copy(alpha = 0.35f) else cardBorderColor
                        ),
                        modifier = Modifier
                            .clickable(enabled = !submitting && !alreadyAdded) {
                                onTextChange(
                                    ReviewsViewUtils.appendQuickReviewPrompt(
                                        text,
                                        prompt,
                                        ReviewsViewUtils.MAX_REVIEW_LENGTH
                                    )
                                )
                            }
                            .tvFocusTarget(
                                label = prompt,
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        Text(
                            text = if (alreadyAdded) "✓ $prompt" else "+ $prompt",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (alreadyAdded) emeraldText else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Review Text Input
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Review Text",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${text.length}/${ReviewsViewUtils.MAX_REVIEW_LENGTH}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }

                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isRtlText) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = onTextChange,
                        placeholder = {
                            Text("Share your experience...", fontSize = 14.sp)
                        },
                        minLines = 3,
                        maxLines = 6,
                        enabled = !submitting,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Emerald500,
                            unfocusedBorderColor = cardBorderColor,
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = "Review Text",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.01f
                            )
                    )
                }
            }

            Button(
                onClick = onSubmit,
                enabled = !submitting && text.trim().isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Emerald600,
                    contentColor = Color.White,
                    disabledContainerColor = Emerald600.copy(alpha = 0.45f),
                    disabledContentColor = Color.White.copy(alpha = 0.85f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .tvFocusTarget(
                        label = "Submit Review",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.02f
                    )
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Submitting...", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Submit Review", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ReviewsToolbar(
    summary: ReviewSummaryStats,
    myReviewsCount: Int,
    isSignedIn: Boolean,
    filterOption: ReviewFilterOption,
    onFilterChange: (ReviewFilterOption) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sortMode: ReviewSortMode,
    onCycleSort: () -> Unit,
    visibleCount: Int,
    totalFilteredCount: Int,
    hasActiveFilter: Boolean,
    onClearFilters: () -> Unit,
    emeraldText: Color,
    cardSurface: Color,
    cardBorderColor: Color
) {
    val activeLowExactStar = when (filterOption) {
        ReviewFilterOption.THREE -> 3
        ReviewFilterOption.TWO -> 2
        ReviewFilterOption.ONE -> 1
        else -> null
    }

    val sortLabel = when (sortMode) {
        ReviewSortMode.NEWEST -> "Newest"
        ReviewSortMode.HIGHEST -> "Top Rated"
        ReviewSortMode.LOWEST -> "Lowest"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Filter Chips Row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                ReviewFilterChipItem(
                    label = "All (${summary.total})",
                    selected = filterOption == ReviewFilterOption.ALL,
                    onClick = { onFilterChange(ReviewFilterOption.ALL) },
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor
                )
            }
            item {
                ReviewFilterChipItem(
                    label = "5 ★ (${summary.ratingCounts[5] ?: 0})",
                    selected = filterOption == ReviewFilterOption.FIVE,
                    onClick = { onFilterChange(ReviewFilterOption.FIVE) },
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor
                )
            }
            item {
                ReviewFilterChipItem(
                    label = "4 ★ (${summary.ratingCounts[4] ?: 0})",
                    selected = filterOption == ReviewFilterOption.FOUR,
                    onClick = { onFilterChange(ReviewFilterOption.FOUR) },
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor
                )
            }
            item {
                ReviewFilterChipItem(
                    label = "≤ 3 ★ (${summary.lowRatingCount})",
                    selected = filterOption == ReviewFilterOption.THREE_OR_LESS,
                    onClick = { onFilterChange(ReviewFilterOption.THREE_OR_LESS) },
                    cardSurface = cardSurface,
                    cardBorderColor = cardBorderColor
                )
            }
            if (isSignedIn) {
                item {
                    ReviewFilterChipItem(
                        label = "My Reviews ($myReviewsCount)",
                        selected = filterOption == ReviewFilterOption.MINE,
                        onClick = { onFilterChange(ReviewFilterOption.MINE) },
                        cardSurface = cardSurface,
                        cardBorderColor = cardBorderColor
                    )
                }
            }
            if (activeLowExactStar != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Emerald600,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clickable { onFilterChange(ReviewFilterOption.ALL) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "$activeLowExactStar ★",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear star filter",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        // Search + Sort Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text("Search reviews...", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.sp),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Emerald500,
                    unfocusedBorderColor = cardBorderColor,
                    focusedContainerColor = cardSurface,
                    unfocusedContainerColor = cardSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .tvFocusTarget(
                        label = "Search reviews",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.01f
                    )
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cardSurface,
                border = BorderStroke(1.dp, cardBorderColor),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onCycleSort)
                    .tvFocusTarget(
                        label = "Sort reviews: $sortLabel",
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapVert,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = sortLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }

        // Quiet count / clear row
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Showing $visibleCount of $totalFilteredCount ${if (totalFilteredCount == 1) "review" else "reviews"}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                if (hasActiveFilter) {
                    Text(
                        text = "Clear filters",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = emeraldText,
                        modifier = Modifier
                            .clickable(onClick = onClearFilters)
                            .padding(vertical = 2.dp, horizontal = 4.dp)
                    )
                }
            }
            HorizontalDivider(color = cardBorderColor)
        }
    }
}

@Composable
private fun ReviewFilterChipItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    cardSurface: Color,
    cardBorderColor: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Emerald600 else cardSurface,
        border = BorderStroke(1.dp, if (selected) Emerald600 else cardBorderColor),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clickable(onClick = onClick)
            .tvFocusTarget(
                label = label,
                category = "FILTER",
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ReviewCard(
    review: ReviewItem,
    avatarTone: AvatarTone,
    isMyReview: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    isEditing: Boolean,
    editingText: String,
    editingRating: Int,
    onEditingTextChange: (String) -> Unit,
    onEditingRatingChange: (Int) -> Unit,
    onStartEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onDeleteClick: () -> Unit,
    emeraldText: Color,
    cardSurface: Color,
    cardBorderColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val bodyText = ReviewsViewUtils.getReviewBody(review)
    val initials = ReviewsViewUtils.getReviewerInitials(review.userName)
    val showCity = ReviewsViewUtils.shouldShowCitySeparately(review.city, review.userName)
    val relativeDate = ReviewsViewUtils.formatRelativeReviewDate(review.date)
    val isRtlName = ReviewsViewUtils.containsArabicOrUrduScript(review.userName)
    val isRtlBody = ReviewsViewUtils.containsArabicOrUrduScript(if (isEditing) editingText else bodyText)

    val containerColor = if (isMyReview) {
        Emerald500.copy(alpha = if (isDark) 0.10f else 0.06f)
    } else {
        cardSurface
    }
    val borderColor = if (isMyReview) {
        Emerald500.copy(alpha = 0.42f)
    } else {
        cardBorderColor
    }

    val metaParts = buildList {
        if (showCity && !review.city.isNullOrBlank()) add(review.city.trim())
        if (relativeDate.isNotBlank()) add(relativeDate)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(avatarTone.bg)
                            .border(1.dp, avatarTone.border, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initials,
                            color = avatarTone.fg,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isRtlName) 14.sp else 12.sp
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f, fill = false)) {
                                CompositionLocalProvider(
                                    LocalLayoutDirection provides if (isRtlName) LayoutDirection.Rtl else LayoutDirection.Ltr
                                ) {
                                    Text(
                                        text = review.userName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = "Verified Member",
                                tint = emeraldText,
                                modifier = Modifier.size(13.dp)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (metaParts.isNotEmpty()) {
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isMyReview) {
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = "·",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "My Review",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = emeraldText,
                                    maxLines = 1
                                )
                                Text(
                                    text = "· #${review.id}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Compact Stars
                Row(
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    val clampedRating = review.rating.coerceIn(1, 5)
                    for (star in 1..5) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = if (star <= clampedRating) VipGold else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Body OR Inline Editor
            if (isEditing) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (star in 1..5) {
                            IconButton(
                                onClick = { onEditingRatingChange(star) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(label = "Set $star stars", shape = RoundedCornerShape(8.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Set $star stars",
                                    tint = if (star <= editingRating) VipGold else MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "$editingRating/5",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) VipGoldLight else Color(0xFFB45309),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }

                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtlBody) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        OutlinedTextField(
                            value = editingText,
                            onValueChange = onEditingTextChange,
                            minLines = 3,
                            maxLines = 5,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Emerald500,
                                unfocusedBorderColor = cardBorderColor,
                                focusedContainerColor = MaterialTheme.colorScheme.background,
                                unfocusedContainerColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${editingText.length}/${ReviewsViewUtils.MAX_REVIEW_LENGTH}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onCancelEdit,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = onSaveEdit,
                                enabled = editingText.trim().isNotEmpty(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald600,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isRtlBody) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    Text(
                        text = bodyText,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Own / Admin Action Footer
            if ((canEdit || canDelete) && !isEditing) {
                HorizontalDivider(color = cardBorderColor.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canEdit) {
                        TextButton(
                            onClick = onStartEdit,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .tvFocusTarget(label = "Edit review", shape = RoundedCornerShape(8.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Edit",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (canDelete) {
                        TextButton(
                            onClick = onDeleteClick,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .tvFocusTarget(label = "Delete review", shape = RoundedCornerShape(8.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = null,
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Delete",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFEF4444)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowAllReviewsButton(
    totalCount: Int,
    onClick: () -> Unit,
    cardSurface: Color,
    cardBorderColor: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = cardSurface,
            border = BorderStroke(1.dp, cardBorderColor),
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clickable(onClick = onClick)
                .tvFocusTarget(
                    label = "Show all $totalCount reviews",
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Show all $totalCount reviews",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyReviewsCard(
    hasActiveFilter: Boolean,
    onClearFilters: () -> Unit,
    cardSurface: Color,
    cardBorderColor: Color
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ChatBubbleOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = if (hasActiveFilter) "No matching reviews" else "No reviews yet. Be the first to review!",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (hasActiveFilter) {
                Text(
                    text = "Try another star rating or clear your search.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onClearFilters,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Emerald600,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .heightIn(min = 40.dp)
                ) {
                    Text("Show all reviews", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
