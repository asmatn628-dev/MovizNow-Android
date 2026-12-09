package com.moviznow.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.GenreItem
import com.moviznow.app.data.model.LanguageItem
import com.moviznow.app.data.model.QualityItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.home.HomeFilters
import com.moviznow.app.ui.screens.HomeUiState
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

@Composable
fun GlobalSearchPopup(
    isOpen: Boolean,
    isHomeScreen: Boolean,
    allContent: List<ContentItem>,
    genres: List<GenreItem>,
    languages: List<LanguageItem>,
    qualities: List<QualityItem>,
    userProfile: UserProfile?,
    favorites: Set<String>,
    watchLater: Set<String>,
    watched: Set<String>,
    homeUiState: HomeUiState,
    onContentClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleWatchLater: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val search = homeUiState.search
    val sort = homeUiState.sort
    val selectedType = homeUiState.selectedType
    val selectedGenre = homeUiState.selectedGenre
    val selectedLanguage = homeUiState.selectedLanguage
    val selectedQuality = homeUiState.selectedQuality
    val selectedYear = homeUiState.selectedYear
    val selectedOttPlatform = homeUiState.selectedOttPlatform
    val selectedResolution = homeUiState.selectedResolution

    val uniqueYears = remember(allContent) {
        allContent.map { it.year }.filter { it > 1900 }.distinct().sortedDescending()
    }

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

    val filteredResults = remember(
        allContent, search, sort, selectedType, selectedGenre,
        selectedLanguage, selectedQuality, selectedYear,
        selectedOttPlatform, selectedResolution, genres, languages, qualities, userProfile
    ) {
        val q = search.trim().lowercase()
        val genreName = genres.find { it.id == selectedGenre }?.name?.lowercase() ?: selectedGenre.lowercase()
        val langName = languages.find { it.id == selectedLanguage }?.name?.lowercase() ?: selectedLanguage.lowercase()
        val qualityName = qualities.find { it.id == selectedQuality }?.name?.lowercase() ?: selectedQuality.lowercase()

        var result = allContent.filter { item ->
            if (!RoleUtils.isContentPermittedForUser(userProfile, item)) return@filter false
            if (selectedType.isNotBlank() && item.type != selectedType) return@filter false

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

            if (selectedGenre.isNotBlank()) {
                val matches = item.genres.any { it.lowercase().contains(genreName) }
                if (!matches) return@filter false
            }

            if (selectedLanguage.isNotBlank()) {
                val matches = item.languages.any { it.lowercase().contains(langName) }
                if (!matches) return@filter false
            }

            if (selectedQuality.isNotBlank()) {
                val matches = item.quality.lowercase().contains(qualityName) ||
                        item.movieLinks.any { it.name.lowercase().contains(qualityName) }
                if (!matches) return@filter false
            }

            if (selectedYear.isNotBlank()) {
                if (item.year.toString() != selectedYear) return@filter false
            }

            if (selectedOttPlatform.isNotBlank()) {
                val matches = item.ottPlatform.equals(selectedOttPlatform, ignoreCase = true)
                if (!matches) return@filter false
            }

            if (selectedResolution.isNotBlank()) {
                val resLow = selectedResolution.lowercase()
                val matches = item.movieLinks.any { it.name.lowercase().contains(resLow) } ||
                        item.quality.lowercase().contains(resLow)
                if (!matches) return@filter false
            }

            true
        }

        result = when (sort) {
            "reverse" -> result.reversed()
            "newest" -> result.sortedByDescending { it.order }
            "year" -> result.sortedByDescending { it.year }
            "az" -> result.sortedBy { it.title.lowercase() }
            else -> result
        }

        RoleUtils.sortAccessibleFirst(result, userProfile)
    }

    val displayedResults = remember(filteredResults, hasActiveFilters) {
        if (hasActiveFilters) filteredResults.take(80) else filteredResults.take(30)
    }

    val responsiveCardLayout = rememberResponsiveCardLayout()
    val columnsPerRow = responsiveCardLayout.columnsPerRow
    val homeCardRows = remember(displayedResults, isHomeScreen, columnsPerRow) {
        if (isHomeScreen) displayedResults.chunked(columnsPerRow) else emptyList()
    }

    val configuration = LocalConfiguration.current
    val screenHeightDp = configuration.screenHeightDp
    val popupMaxHeight = (screenHeightDp * 0.92f).coerceAtMost(640f).dp
    val compactListState = rememberLazyListState()
    val homeResultsListState = rememberLazyListState()

    AnimatedModalOverlay(
        visible = isOpen,
        onBackdropClick = onDismiss,
        style = ModalAnimationStyle.POPOVER,
        backdropColor = Color.Black.copy(alpha = 0.62f),
        contentAlignment = Alignment.TopCenter,
        modifier = modifier.testTag("global_search_popup_overlay")
    ) { animateAndDismiss ->
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .heightIn(max = popupMaxHeight)
                .pointerInput(Unit) { detectTapGestures {} }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 8.dp)
            ) {
                // 1. Search Text Field + All Filter Options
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
                    autoFocusSearch = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                // 2. Popup Results Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (hasActiveFilters) {
                            "Results"
                        } else {
                            "Quick Browse"
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Emerald500
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasActiveFilters) {
                            Text(
                                text = "Reset",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFEF4444),
                                modifier = Modifier
                                    .tvFocusTarget(
                                        label = "Reset Filters",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(6.dp),
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { clearAllFilters() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .tvFocusTarget(
                                    label = "Close Search Popup",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(8.dp),
                                    scaleOnFocus = 1.08f
                                )
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { animateAndDismiss() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Search Popup",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Close",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // 3. Results List inside Popup
                if (displayedResults.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SearchOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "No matching titles found",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Try a different keyword or clear active filters.",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (!isHomeScreen) {
                    // NOT IN HOME SCREEN: Compact 1-line minimal items:
                    // Left side: minimal poster
                    // Line 1: only 1 line of title
                    // Line 2: quality + languages
                    LazyColumn(
                        state = compactListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .remoteStepScroll(listState = compactListState, stepDp = 180.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = displayedResults,
                            key = { item -> "popup_compact_${item.id}" }
                        ) { item ->
                            MinimalSearchResultRow(
                                item = item,
                                onClick = {
                                    onDismiss()
                                    onContentClick(item.id)
                                }
                            )
                        }
                    }
                } else {
                    // IN HOME SCREEN: 2-column ContentCard results in popup
                    LazyColumn(
                        state = homeResultsListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .remoteStepScroll(listState = homeResultsListState, stepDp = 220.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = homeCardRows,
                            key = { row -> "popup_home_row_${row.first().id}" }
                        ) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                row.forEach { item ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        ContentCard(
                                            content = item,
                                            onClick = {
                                                onDismiss()
                                                onContentClick(item.id)
                                            },
                                            fillWidth = true,
                                            isSmall = true,
                                            userProfile = userProfile,
                                            selectedYear = selectedYear.takeIf { it.isNotBlank() },
                                            isFavorite = favorites.contains(item.id),
                                            isWatchLater = watchLater.contains(item.id),
                                            isWatched = watched.contains(item.id),
                                            onToggleFavorite = { onToggleFavorite(item.id) },
                                            onToggleWatchLater = { onToggleWatchLater(item.id) }
                                        )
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
                }
            }
        }
    }
}

@Composable
private fun MinimalSearchResultRow(
    item: ContentItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current

    val qualityText = remember(item.quality, item.movieLinks, item.type) {
        item.quality.trim().ifEmpty {
            item.movieLinks.firstOrNull()?.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (item.type == "series") "Series HD" else "HD"
        }
    }

    val languagesText = remember(item.languages) {
        item.languages.filter { it.isNotBlank() }.joinToString(", ").ifEmpty { "Multi Audio" }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = item.title,
                category = "CARD",
                actionHint = "OK • Open",
                shape = RoundedCornerShape(10.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("search_popup_item_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Left side: Minimal Poster
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.posterUrl)
                    .crossfade(true)
                    .size(120, 180)
                    .build(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(36.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )

            // Right side: 2 lines (Line 1 = 1 line of title, Line 2 = quality + languages)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // First Line: Only 1 line of Title
                Text(
                    text = item.title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Second Line: Quality + Languages
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val (qBgColor, qTextColor) = remember(qualityText, item.qualityColor) {
                        getQualityPillColors(qualityText, item.qualityColor)
                    }
                    Surface(
                        color = qBgColor,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = qualityText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = qTextColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }

                    Text(
                        text = languagesText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Emerald500,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
