package com.moviznow.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.model.ReviewItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.data.util.ChunkMetaUtils
import kotlinx.coroutines.delay
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewsScreen(
    reviews: List<ReviewItem>,
    userProfile: UserProfile?,
    onAddReview: (ReviewItem) -> Unit,
    onDeleteReview: ((ReviewItem) -> Unit)? = null,
    onBackClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var selectedFilter by remember { mutableStateOf<String>("all") } // "all", "5", "4", "3", "mine"
    var showWriteDialog by remember { mutableStateOf(false) }
    var editingReview by remember { mutableStateOf<ReviewItem?>(null) }

    val myReviewIds = remember(userProfile?.reviews) {
        userProfile?.reviews?.keys?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    }

    val mergedReviews = remember(reviews, userProfile) {
        val byId = linkedMapOf<String, ReviewItem>()
        for (rev in reviews) {
            if (rev.id.isNotBlank()) byId[rev.id] = rev
        }
        if (userProfile != null && userProfile.uid.isNotBlank() && !userProfile.isGuest) {
            val ownerName = userProfile.displayName.ifBlank {
                userProfile.phone.ifBlank { userProfile.email.substringBefore('@').ifBlank { "MovizNow Member" } }
            }
            for ((revId, entry) in userProfile.reviews) {
                if (revId.isBlank() || entry.t.isBlank()) continue
                val existing = byId[revId]
                val existingTs = existing?.date ?: ""
                if (existing == null || entry.u >= existingTs) {
                    byId[revId] = ReviewItem(
                        id = revId,
                        userId = userProfile.uid,
                        userName = ownerName,
                        userEmail = userProfile.email,
                        rating = entry.r.coerceIn(1, 5),
                        comment = entry.t,
                        date = entry.u.ifBlank { existingTs },
                        city = userProfile.city.ifBlank { existing?.city }
                    )
                } else {
                    // Preserve ownership metadata when ID matches R2/GitHub no-uid JSON
                    byId[revId] = existing.copy(
                        userId = existing.userId.ifBlank { userProfile.uid },
                        userEmail = existing.userEmail.ifBlank { userProfile.email }
                    )
                }
            }
        }
        val uid = userProfile?.uid.orEmpty()
        byId.values.sortedWith(
            compareByDescending<ReviewItem> { rev ->
                uid.isNotBlank() && (myReviewIds.contains(rev.id) || rev.userId == uid)
            }.thenByDescending { it.date }
                .thenBy { it.id }
        )
    }

    // Average rating calculations
    val totalReviews = mergedReviews.size
    val averageRating = remember(mergedReviews) {
        if (mergedReviews.isEmpty()) 5.0
        else mergedReviews.map { it.rating }.average()
    }

    val ratingCounts = remember(mergedReviews) {
        val counts = mutableMapOf(5 to 0, 4 to 0, 3 to 0, 2 to 0, 1 to 0)
        mergedReviews.forEach { r ->
            val star = r.rating.coerceIn(1, 5)
            counts[star] = (counts[star] ?: 0) + 1
        }
        counts
    }

    val filteredReviews = remember(mergedReviews, selectedFilter, userProfile?.uid, myReviewIds) {
        val list = when (selectedFilter) {
            "all" -> mergedReviews
            "5" -> mergedReviews.filter { it.rating == 5 }
            "4" -> mergedReviews.filter { it.rating == 4 }
            "3" -> mergedReviews.filter { it.rating <= 3 }
            "mine" -> mergedReviews.filter { myReviewIds.contains(it.id) || (userProfile?.uid?.isNotBlank() == true && it.userId == userProfile.uid) }
            else -> mergedReviews
        }
        list.distinctBy { it.id }
    }

    val amberGold = Color(0xFFF59E0B)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(amberGold, Color(0xFFD97706))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Reviews & Ratings",
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp
                        )
                    }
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
                actions = {
                    FilledTonalButton(
                        onClick = {
                            editingReview = null
                            showWriteDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Emerald500.copy(alpha = 0.2f),
                            contentColor = Emerald500
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.tvFocusTarget(label = "Rate Us", shape = RoundedCornerShape(12.dp))
                    ) {
                        Icon(Icons.Default.RateReview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rate Us", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                ),
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Score & Breakdown Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(amberGold.copy(alpha = 0.5f), Emerald500.copy(alpha = 0.3f))
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.1f", averageRating),
                                        fontSize = 42.sp,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Column {
                                        Row {
                                            repeat(5) { i ->
                                                Icon(
                                                    imageVector = Icons.Default.Star,
                                                    contentDescription = null,
                                                    tint = if (i < averageRating.toInt()) amberGold else MaterialTheme.colorScheme.outlineVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "out of 5 stars",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = "Based on $totalReviews verified user ratings",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        // Rating Bars Breakdown
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (stars in 5 downTo 1) {
                                val count = ratingCounts[stars] ?: 0
                                val progress = if (totalReviews > 0) count.toFloat() / totalReviews else 0f
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "$stars ★",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        color = if (stars >= 4) amberGold else Emerald500,
                                        trackColor = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                    Text(
                                        text = count.toString(),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(32.dp),
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Filter Chips Row
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedFilter == "all",
                            onClick = { selectedFilter = "all" },
                            label = { Text("All Reviews ($totalReviews)") },
                            modifier = Modifier.tvFocusTarget(
                                label = "All Reviews ($totalReviews)",
                                category = "FILTER",
                                actionHint = "OK • Filter",
                                shape = RoundedCornerShape(8.dp)
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedFilter == "5",
                            onClick = { selectedFilter = "5" },
                            label = { Text("5 Stars (${ratingCounts[5] ?: 0})") },
                            modifier = Modifier.tvFocusTarget(
                                label = "5 Stars",
                                category = "FILTER",
                                actionHint = "OK • Filter",
                                shape = RoundedCornerShape(8.dp)
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedFilter == "4",
                            onClick = { selectedFilter = "4" },
                            label = { Text("4 Stars (${ratingCounts[4] ?: 0})") },
                            modifier = Modifier.tvFocusTarget(
                                label = "4 Stars",
                                category = "FILTER",
                                actionHint = "OK • Filter",
                                shape = RoundedCornerShape(8.dp)
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedFilter == "3",
                            onClick = { selectedFilter = "3" },
                            label = { Text("3★ & Below") },
                            modifier = Modifier.tvFocusTarget(
                                label = "3 Stars & Below",
                                category = "FILTER",
                                actionHint = "OK • Filter",
                                shape = RoundedCornerShape(8.dp)
                            )
                        )
                    }
                    if (userProfile?.uid?.isNotBlank() == true) {
                        item {
                            FilterChip(
                                selected = selectedFilter == "mine",
                                onClick = { selectedFilter = "mine" },
                                label = { Text("My Reviews") },
                                modifier = Modifier.tvFocusTarget(
                                    label = "My Reviews",
                                    category = "FILTER",
                                    actionHint = "OK • Filter",
                                    shape = RoundedCornerShape(8.dp)
                                )
                            )
                        }
                    }
                }
            }

            // Reviews List
            if (filteredReviews.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.RateReview, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                            Text(
                                text = "No reviews found for this filter",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else {
                items(filteredReviews, key = { it.id }) { review ->
                    val canManage = userProfile?.uid?.isNotBlank() == true &&
                        !userProfile.isGuest &&
                        (myReviewIds.contains(review.id) ||
                            review.userId == userProfile.uid ||
                            userProfile.role.equals("owner", ignoreCase = true) ||
                            userProfile.role.equals("admin", ignoreCase = true))
                    ReviewCard(
                        review = review,
                        canManage = canManage,
                        onEditClick = {
                            editingReview = review
                            showWriteDialog = true
                        },
                        onDeleteClick = if (onDeleteReview != null) {
                            { onDeleteReview(review) }
                        } else null
                    )
                }
            }
        }
    }

    // Write / Edit Review Dialog
    var userRating by remember { mutableStateOf(5) }
    var reviewText by remember { mutableStateOf("") }
    var cityInput by remember { mutableStateOf(userProfile?.city.orEmpty()) }
    var isSubmitting by remember { mutableStateOf(false) }

    LaunchedEffect(showWriteDialog, editingReview) {
        if (showWriteDialog) {
            if (editingReview != null) {
                userRating = editingReview!!.rating.coerceIn(1, 5)
                reviewText = editingReview!!.comment.ifBlank { editingReview!!.text }
                cityInput = editingReview!!.city ?: userProfile?.city.orEmpty()
            } else {
                userRating = 5
                reviewText = ""
                cityInput = userProfile?.city.orEmpty()
            }
        }
    }

    AnimatedModalDialog(
        visible = showWriteDialog,
        onDismissRequest = { if (!isSubmitting) showWriteDialog = false },
        style = ModalAnimationStyle.CONTAINER,
        dismissOnBackdropClick = !isSubmitting,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isSubmitting
        )
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val btnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
        val dialogScrollState = rememberScrollState()
        val firstStarRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { firstStarRequester.requestFocus() } catch (_: Exception) {}
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(if (isLandscape) 10.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 560.dp else 460.dp)
                    .heightIn(max = (screenHeightDp * 0.90f).dp)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(dialogScrollState)
                        .remoteStepScroll(dialogScrollState, focusRequester = firstStarRequester)
                        .padding(if (isLandscape) 16.dp else 22.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.RateReview, contentDescription = null, tint = Emerald500)
                        Text(
                            text = "Rate Your Experience",
                            style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        text = "How would you rate MovizNow?",
                        fontSize = if (isLandscape) 12.sp else 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Star picker
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        for (i in 1..5) {
                            IconButton(
                                onClick = { userRating = i },
                                modifier = Modifier
                                    .let { if (i == 1) it.focusRequester(firstStarRequester) else it }
                                    .tvFocusTarget(
                                        label = "Rate $i Star${if (i > 1) "s" else ""}",
                                        category = "RATING",
                                        actionHint = "OK • Select $i ★",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.15f
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "$i stars",
                                    tint = if (i <= userRating) amberGold else MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.size(if (isLandscape) 28.dp else 32.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = cityInput,
                        onValueChange = { cityInput = it },
                        label = { Text("Your City (e.g. Lahore, Karachi)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = "Your City",
                                category = "INPUT",
                                actionHint = "OK • Edit",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.01f
                            )
                    )

                    OutlinedTextField(
                        value = reviewText,
                        onValueChange = { if (it.length <= 400) reviewText = it },
                        label = { Text("Your Review / Feedback") },
                        placeholder = { Text("Tell us what you liked about our movies and service...") },
                        minLines = if (isLandscape) 2 else 3,
                        maxLines = if (isLandscape) 4 else 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = "Your Review",
                                category = "INPUT",
                                actionHint = "OK • Edit",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.01f
                            )
                    )
                    Text(
                        text = "${reviewText.length}/400 characters",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showWriteDialog = false },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .heightIn(min = btnHeight)
                                .tvFocusTarget(
                                    label = "Cancel",
                                    category = "BUTTON",
                                    actionHint = "OK • Cancel",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (reviewText.isBlank()) {
                                    Toast.makeText(context, "Please write a few words about your experience", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (userProfile == null || userProfile.uid.isBlank() || userProfile.isGuest) {
                                    Toast.makeText(context, "Please sign in to submit a review", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isSubmitting = true
                                val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
                                val existingReviewIds = myReviewIds + reviews.map { it.id }
                                val targetId = editingReview?.id?.takeIf { it.matches(Regex("^\\d{6}$")) }
                                    ?: run {
                                        var candidate = (100000..999999).random().toString()
                                        var attempts = 0
                                        while (existingReviewIds.contains(candidate) && attempts < 100) {
                                            candidate = (100000..999999).random().toString()
                                            attempts++
                                        }
                                        candidate
                                    }
                                val targetUid = editingReview?.userId?.ifBlank { userProfile.uid } ?: userProfile.uid
                                val newReview = ReviewItem(
                                    id = targetId,
                                    userId = targetUid,
                                    userName = editingReview?.userName?.ifBlank { null }
                                        ?: userProfile.displayName.ifBlank { "MovizNow Member" },
                                    userEmail = editingReview?.userEmail?.ifBlank { null } ?: userProfile.email,
                                    rating = userRating,
                                    comment = reviewText.trim(),
                                    date = nowIso,
                                    city = cityInput.ifBlank { null }
                                )
                                val isEditMode = editingReview != null
                                onAddReview(newReview)
                                isSubmitting = false
                                editingReview = null
                                reviewText = ""
                                showWriteDialog = false
                                Toast.makeText(
                                    context,
                                    if (isEditMode) "Review updated!" else "Thank you! Your review has been added.",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500),
                            modifier = Modifier
                                .heightIn(min = btnHeight)
                                .tvFocusTarget(
                                    label = "Submit Review",
                                    category = "BUTTON",
                                    actionHint = "OK • Submit",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Text("Submit Review", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(
    review: ReviewItem,
    canManage: Boolean = false,
    onEditClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null
) {
    val amberGold = Color(0xFFF59E0B)

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF10B981), Color(0xFF0D9488))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = review.userName.firstOrNull()?.uppercase() ?: "U",
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = review.userName,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Verified Member",
                                tint = Emerald500,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        if (!review.city.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(11.dp))
                                Text(
                                    text = review.city,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Star rating pills
                Row {
                    repeat(5) { i ->
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = if (i < review.rating) amberGold else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Text(
                text = review.comment.ifBlank { review.text },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (review.date.isNotBlank()) {
                    Text(
                        text = ChunkMetaUtils.formatLocalDate(review.date, review.date.take(10)),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (canManage) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onEditClick != null) {
                            IconButton(
                                onClick = onEditClick,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit Review",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (onDeleteClick != null) {
                            IconButton(
                                onClick = onDeleteClick,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete Review",
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
