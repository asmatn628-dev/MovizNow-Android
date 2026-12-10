package com.moviznow.app.ui.components.details

import android.content.Context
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import coil.compose.AsyncImage
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.TrailerItem
import com.moviznow.app.data.util.AutoMetadataEnricher
import com.moviznow.app.data.util.FetchedMediaData
import com.moviznow.app.data.util.TmdbSearchCandidate
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaModal(
    isOpen: Boolean,
    content: ContentItem,
    onClose: () -> Unit,
    onApply: (ContentItem, List<String>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember {
        context.getSharedPreferences("moviznow_media_modal_prefs", Context.MODE_PRIVATE)
    }

    var imdbId by remember(content.id) {
        mutableStateOf(
            content.imdbId.ifBlank {
                Regex("""tt\d+""").find(content.imdbUrl)?.value.orEmpty()
            }
        )
    }
    var title by remember(content.id) { mutableStateOf(content.title) }
    var secondTitle by remember(content.id) { mutableStateOf(content.secondTitle) }
    var year by remember(content.id) {
        mutableStateOf(if (content.year > 0) content.year.toString() else "")
    }
    var filterType by remember(content.id) {
        mutableStateOf(
            when {
                content.type.equals("series", ignoreCase = true) -> "tv"
                content.type.equals("movie", ignoreCase = true) -> "movie"
                else -> "all"
            }
        )
    }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fetchedData by remember { mutableStateOf<FetchedMediaData?>(null) }
    var searchResults by remember { mutableStateOf<List<TmdbSearchCandidate>?>(null) }

    val selectedFields = remember { mutableStateMapOf<String, Boolean>() }
    val selectedSeasons = remember { mutableStateListOf<Int>() }

    var includeEpisodeDescriptions by remember {
        mutableStateOf(prefs.getBoolean("includeEpisodeDescriptions", true))
    }
    var includeEpisodeReleaseDates by remember {
        mutableStateOf(prefs.getBoolean("includeEpisodeReleaseDates", true))
    }
    var addUpcomingEpisodes by remember {
        mutableStateOf(prefs.getBoolean("addUpcomingEpisodes", false))
    }

    fun populateDefaultsForFetchedData(data: FetchedMediaData) {
        selectedFields.clear()
        selectedFields["title"] = data.title.isNotBlank()
        selectedFields["secondTitle"] = true
        selectedFields["type"] = data.type.isNotBlank()
        selectedFields["year"] = data.year.isNotBlank()
        selectedFields["releaseDate"] = data.releaseDate.isNotBlank()
        selectedFields["country"] = data.country.isNotBlank()
        selectedFields["runtime"] = data.runtime.isNotBlank()
        selectedFields["ottPlatform"] = data.ottPlatform.isNotBlank()
        selectedFields["imdbRating"] = data.imdbRating.isNotBlank()
        selectedFields["imdbLink"] = data.imdbLink.isNotBlank()
        selectedFields["trailerUrl"] = data.trailerUrl.isNotBlank()
        selectedFields["description"] = data.description.isNotBlank()
        selectedFields["cast"] = data.cast.isNotEmpty()
        selectedFields["genres"] = data.genres.isNotEmpty()
        selectedFields["posterUrl"] = data.posterUrl.isNotBlank() && data.posterUrl != content.posterUrl

        selectedSeasons.clear()
        val librarySeasonNumbers = content.seasons.map { it.seasonNumber }.toSet()
        data.seasons.forEach { s ->
            if (librarySeasonNumbers.contains(s.seasonNumber)) {
                selectedSeasons.add(s.seasonNumber)
            }
        }
    }

    suspend fun loadFullDetails(tmdbId: Int, type: String) {
        loading = true
        error = null
        searchResults = null
        try {
            val details = AutoMetadataEnricher.fetchFullMediaDetails(
                context = context,
                tmdbId = tmdbId,
                type = type,
                searchTitle = title,
                searchSecondTitle = secondTitle,
                contentIdForCache = content.id
            )
            if (details != null) {
                fetchedData = details
                populateDefaultsForFetchedData(details)
            } else {
                error = "Failed to load details from TMDB for ID: $tmdbId"
            }
        } catch (e: Exception) {
            error = e.message ?: "Error fetching full details"
        } finally {
            loading = false
        }
    }

    fun triggerSearch() {
        scope.launch {
            loading = true
            error = null
            fetchedData = null
            searchResults = null

            val effectiveForceType = if (filterType == "all") null else filterType
            try {
                val idTrimmed = imdbId.trim()
                if (idTrimmed.isNotEmpty()) {
                    val isNumeric = idTrimmed.all { it.isDigit() }
                    if (isNumeric) {
                        val tmdbIdInt = idTrimmed.toIntOrNull() ?: 0
                        val tryTypes = when (effectiveForceType) {
                            "movie" -> listOf("movie")
                            "tv", "series" -> listOf("tv")
                            else -> listOf("movie", "tv")
                        }
                        var loaded = false
                        for (tp in tryTypes) {
                            val check = AutoMetadataEnricher.fetchTmdbJson("$tp/$tmdbIdInt")
                            if (check != null && check.optInt("id", 0) > 0) {
                                loadFullDetails(tmdbIdInt, tp)
                                loaded = true
                                break
                            }
                        }
                        if (loaded) return@launch
                    } else {
                        val cleanTt = Regex("""tt\d+""").find(idTrimmed)?.value ?: idTrimmed
                        val found = AutoMetadataEnricher.findTMDBByImdb(cleanTt, effectiveForceType)
                        if (found != null) {
                            loadFullDetails(found.id, found.type)
                            return@launch
                        }
                    }
                }

                if (title.isNotBlank() || secondTitle.isNotBlank()) {
                    val results = AutoMetadataEnricher.searchTMDBByTitle(
                        searchTitle = title.trim(),
                        searchYear = year.trim(),
                        forceType = effectiveForceType,
                        searchSecondTitle = secondTitle.trim()
                    )
                    if (results.size == 1) {
                        loadFullDetails(results.first().id, results.first().type)
                    } else if (results.isNotEmpty()) {
                        searchResults = results
                    } else {
                        error = "No movie or series found matching '$title'."
                    }
                } else {
                    error = "Please provide either a TMDB/IMDb ID or a Title."
                }
            } catch (e: Exception) {
                error = e.message ?: "Failed to fetch metadata."
            } finally {
                loading = false
            }
        }
    }

    // Auto-fetch when modal opens
    LaunchedEffect(content.id) {
        if (imdbId.isNotBlank() || title.isNotBlank() || secondTitle.isNotBlank()) {
            triggerSearch()
        }
    }

    val filteredSearchResults = remember(searchResults, filterType, title, secondTitle, year) {
        val list = searchResults ?: emptyList()
        val byType = if (filterType == "all") list else list.filter { it.type == filterType }
        AutoMetadataEnricher.rankTMDBResults(byType, title, year, filterType, secondTitle)
    }

    fun handleApplyClick() {
        val data = fetchedData ?: return
        var updated = content

        if (selectedFields["title"] == true && data.title.isNotBlank()) {
            updated = updated.copy(title = data.title)
        }
        if (selectedFields["secondTitle"] == true) {
            updated = updated.copy(secondTitle = data.secondTitle)
        }
        if (selectedFields["type"] == true && data.type.isNotBlank()) {
            updated = updated.copy(type = data.type)
        }
        if (selectedFields["year"] == true) {
            data.year.toIntOrNull()?.let { y ->
                if (y > 0) updated = updated.copy(year = y)
            }
        }
        if (selectedFields["releaseDate"] == true && data.releaseDate.isNotBlank()) {
            updated = updated.copy(releaseDate = data.releaseDate)
        }
        if (selectedFields["country"] == true && data.country.isNotBlank()) {
            updated = updated.copy(country = data.country)
        }
        if (selectedFields["runtime"] == true && data.runtime.isNotBlank()) {
            updated = updated.copy(runtime = data.runtime)
        }
        if (selectedFields["ottPlatform"] == true && data.ottPlatform.isNotBlank()) {
            updated = updated.copy(ottPlatform = data.ottPlatform)
        }
        if (selectedFields["imdbRating"] == true && data.imdbRating.isNotBlank()) {
            updated = updated.copy(rating = data.imdbRating.removeSuffix("/10").trim())
        }
        if (selectedFields["imdbLink"] == true && data.imdbLink.isNotBlank()) {
            updated = updated.copy(
                imdbUrl = data.imdbLink,
                imdbId = data.imdbId.ifBlank { updated.imdbId }
            )
        }
        if (selectedFields["trailerUrl"] == true && data.trailerUrl.isNotBlank()) {
            updated = updated.copy(trailerUrl = data.trailerUrl)
        }
        if (selectedFields["description"] == true && data.description.isNotBlank()) {
            updated = updated.copy(description = data.description)
        }
        if (selectedFields["cast"] == true && data.cast.isNotEmpty()) {
            updated = updated.copy(cast = data.cast)
        }
        if (selectedFields["genres"] == true && data.genres.isNotEmpty()) {
            updated = updated.copy(genres = data.genres)
        }
        if (selectedFields["posterUrl"] == true && data.posterUrl.isNotBlank()) {
            updated = updated.copy(posterUrl = data.posterUrl)
        }
        if (data.backdropUrl.isNotBlank() && updated.backdropUrl.isBlank()) {
            updated = updated.copy(backdropUrl = data.backdropUrl)
        }

        if (data.seasons.isNotEmpty() && selectedSeasons.isNotEmpty()) {
            val chosenSeasons = data.seasons.filter { selectedSeasons.contains(it.seasonNumber) }
            val mergedSeasons = AutoMetadataEnricher.mergeFetchedSeasonsIntoContent(
                content = updated,
                fetchedSeasons = chosenSeasons,
                includeDescriptions = includeEpisodeDescriptions,
                includeReleaseDates = includeEpisodeReleaseDates,
                addUpcomingEpisodes = addUpcomingEpisodes
            )
            val updatedTrailers = updated.trailers.toMutableList()
            if (updated.trailerUrl.isNotBlank() && updatedTrailers.none { it.url == updated.trailerUrl }) {
                updatedTrailers.add(0, TrailerItem(id = "main", url = updated.trailerUrl, title = "Official Trailer"))
            }
            mergedSeasons.forEach { s ->
                if (s.trailerUrl.isNotBlank() && updatedTrailers.none { it.url == s.trailerUrl }) {
                    updatedTrailers.add(
                        TrailerItem(
                            id = "season-trailer-${s.seasonNumber}",
                            url = s.trailerUrl,
                            title = "Season ${s.seasonNumber} Trailer",
                            seasonNumber = s.seasonNumber
                        )
                    )
                }
            }
            updated = updated.copy(
                seasons = mergedSeasons,
                trailers = updatedTrailers
            )
        }

        onApply(updated, data.galleryImages)
        onClose()
    }

    AnimatedModalDialog(
        visible = isOpen,
        onDismissRequest = onClose,
        style = ModalAnimationStyle.FULLSCREEN,
        backdropColor = Color.Black.copy(alpha = 0.82f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 40.dp
        val bodyScrollState = rememberScrollState()
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(isOpen) {
            if (isOpen) {
                kotlinx.coroutines.delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = if (isLandscape) 8.dp else 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 860.dp else 640.dp)
                    .fillMaxHeight(if (isLandscape) 0.96f else 0.92f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF09090B))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                    .clickable(enabled = false) {}
            ) {
                // 1. Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = if (isLandscape) 10.dp else 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Master Fetch (Media Details)",
                            color = Color.White,
                            fontSize = if (isLandscape) 15.sp else 16.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    IconButton(
                        onClick = animateAndDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .focusRequester(closeFocusRequester)
                            .tvFocusTarget(
                                label = "Close Master Fetch",
                                category = "BUTTON",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                            .clip(CircleShape)
                            .background(Color(0xFF27272A))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFA1A1AA),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // 2. Search Controls Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141418))
                        .padding(if (isLandscape) 10.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp)
                ) {
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = imdbId,
                                onValueChange = { imdbId = it },
                                placeholder = { Text("TMDB / IMDb ID", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .tvFocusTarget(label = "IMDb/TMDB ID", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            OutlinedTextField(
                                value = year,
                                onValueChange = { year = it },
                                placeholder = { Text("Year", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(0.6f)
                                    .tvFocusTarget(label = "Year", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                placeholder = { Text("Primary Title", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .tvFocusTarget(label = "Primary Title", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            OutlinedTextField(
                                value = secondTitle,
                                onValueChange = { secondTitle = it },
                                placeholder = { Text("2nd Title", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "2nd Title", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            Button(
                                onClick = { triggerSearch() },
                                enabled = !loading,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF059669),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(actionBtnHeight)
                                    .tvFocusTarget(label = "Fetch Details", category = "BUTTON", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.04f)
                            ) {
                                if (loading) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                                } else {
                                    Icon(imageVector = Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Fetch", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            if (fetchedData != null) {
                                Button(
                                    onClick = { handleApplyClick() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0891B2),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(actionBtnHeight)
                                        .tvFocusTarget(label = "Apply Fetched Data", category = "BUTTON", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.04f)
                                ) {
                                    Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Apply", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = imdbId,
                                onValueChange = { imdbId = it },
                                placeholder = { Text("TMDB or IMDb ID (tt...)", fontSize = 11.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .tvFocusTarget(label = "IMDb/TMDB ID", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            OutlinedTextField(
                                value = year,
                                onValueChange = { year = it },
                                placeholder = { Text("Year", fontSize = 11.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(0.7f)
                                    .tvFocusTarget(label = "Year", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                placeholder = { Text("Primary Title", fontSize = 11.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "Primary Title", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                            OutlinedTextField(
                                value = secondTitle,
                                onValueChange = { secondTitle = it },
                                placeholder = { Text("2nd Title", fontSize = 11.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "2nd Title", category = "INPUT", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { triggerSearch() },
                                enabled = !loading,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF059669),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier.tvFocusTarget(label = "Fetch Details", category = "BUTTON", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.04f)
                            ) {
                                if (loading) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(15.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fetch", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }

                            if (fetchedData != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { handleApplyClick() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0891B2),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    modifier = Modifier.tvFocusTarget(label = "Apply Fetched Data", category = "BUTTON", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.04f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Save,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Apply", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // 3. Body Content (Scrollable)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(bodyScrollState)
                        .remoteStepScroll(scrollState = bodyScrollState, stepDp = 180.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (error != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFEF4444).copy(alpha = 0.12f))
                                .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = error.orEmpty(),
                                color = Color(0xFFF87171),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (loading && fetchedData == null && searchResults == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color(0xFF10B981))
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Fetching details from TMDB, OMDb & KinoCheck...",
                                    color = Color(0xFFA1A1AA),
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }

                    // Search Results List
                    if (searchResults != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SEARCH RESULTS (${filteredSearchResults.size})",
                                color = Color(0xFFA1A1AA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("all" to "All", "movie" to "Movie", "tv" to "Series").forEach { (key, label) ->
                                    val active = filterType == key
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(label = "Filter $label", category = "CHIP", shape = RoundedCornerShape(50), scaleOnFocus = 1.06f)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (active) Color(0xFF10B981) else Color(0xFF27272A))
                                            .clickable { filterType = key }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = label.uppercase(),
                                            color = if (active) Color.Black else Color(0xFFD4D4D8),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        filteredSearchResults.forEach { cand ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(label = cand.title, category = "RESULT", shape = RoundedCornerShape(14.dp), scaleOnFocus = 1.02f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF18181B))
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
                                    .clickable {
                                        scope.launch {
                                            loadFullDetails(cand.id, cand.type)
                                        }
                                    }
                                    .padding(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(46.dp)
                                            .height(68.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF27272A)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (cand.posterPath.isNotBlank()) {
                                            AsyncImage(
                                                model = "https://image.tmdb.org/t/p/w342${cand.posterPath}",
                                                contentDescription = cand.title,
                                                contentScale = ContentScale.Crop,
                                                filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Movie,
                                                contentDescription = null,
                                                tint = Color(0xFF71717A),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cand.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        if (cand.type == "movie") Color(0xFF3B82F6).copy(alpha = 0.25f)
                                                        else Color(0xFFA855F7).copy(alpha = 0.25f)
                                                    )
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = if (cand.type == "movie") "Movie" else "Series",
                                                    color = if (cand.type == "movie") Color(0xFF93C5FD) else Color(0xFFD8B4FE),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            if (cand.year.isNotBlank()) {
                                                Text(
                                                    text = cand.year,
                                                    color = Color(0xFFA1A1AA),
                                                    fontSize = 11.5.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Fetched Details View
                    val data = fetchedData
                    if (data != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "FETCHED FIELDS",
                                color = Color(0xFFA1A1AA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            // Swap Titles button
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(label = "Swap Titles", category = "BUTTON", shape = RoundedCornerShape(8.dp), scaleOnFocus = 1.06f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF10B981).copy(alpha = 0.14f))
                                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        fetchedData = data.copy(
                                            title = data.secondTitle,
                                            secondTitle = data.title
                                        )
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.SwapVert,
                                        contentDescription = "Swap Titles",
                                        tint = Color(0xFF34D399),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Swap Titles",
                                        color = Color(0xFF34D399),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Poster + Core Fields
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            if (data.posterUrl.isNotBlank()) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(104.dp)
                                ) {
                                    AsyncImage(
                                        model = data.posterUrl,
                                        contentDescription = "Poster",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .tvFocusTarget(label = "Poster Toggle", category = "CHECKBOX", shape = RoundedCornerShape(8.dp), scaleOnFocus = 1.05f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                selectedFields["posterUrl"] = !(selectedFields["posterUrl"] ?: false)
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Checkbox(
                                            checked = selectedFields["posterUrl"] == true,
                                            onCheckedChange = null,
                                            colors = CheckboxDefaults.colors(checkedColor = Color(0xFF10B981)),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Poster",
                                            color = Color(0xFFD4D4D8),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val fieldsList = listOf(
                                    Triple("title", "Title", data.title),
                                    Triple("secondTitle", "2nd Title", data.secondTitle),
                                    Triple("type", "Type", data.type),
                                    Triple("year", "Year", data.year),
                                    Triple("releaseDate", "Release Date", data.releaseDate),
                                    Triple("country", "Country", data.country),
                                    Triple("runtime", "Runtime", data.runtime),
                                    Triple("ottPlatform", "OTT Platform", data.ottPlatform),
                                    Triple("imdbRating", "IMDb Rating", data.imdbRating),
                                    Triple("imdbLink", "IMDb Link", data.imdbLink),
                                    Triple("trailerUrl", "Trailer URL", data.trailerUrl)
                                )

                                fieldsList.forEach { (key, label, value) ->
                                    if (value.isNotBlank() || key == "secondTitle") {
                                        FetchedFieldCheckboxRow(
                                            label = label,
                                            value = value,
                                            badge = if (key == "trailerUrl" && data.trailerSource != null) {
                                                when (data.trailerSource) {
                                                    "kinocheck" -> "By KinoCheck"
                                                    "tmdb" -> "By TMDB"
                                                    else -> "By YouTube"
                                                }
                                            } else null,
                                            checked = selectedFields[key] == true,
                                            onCheckedChange = { selectedFields[key] = it }
                                        )
                                    }
                                }
                            }
                        }

                        if (data.description.isNotBlank()) {
                            FetchedFieldCheckboxRow(
                                label = "Synopsis",
                                value = data.description,
                                checked = selectedFields["description"] == true,
                                onCheckedChange = { selectedFields["description"] = it }
                            )
                        }

                        if (data.cast.isNotEmpty()) {
                            FetchedFieldCheckboxRow(
                                label = "Cast",
                                value = data.cast.joinToString(", "),
                                checked = selectedFields["cast"] == true,
                                onCheckedChange = { selectedFields["cast"] = it }
                            )
                        }

                        if (data.genres.isNotEmpty()) {
                            FetchedFieldCheckboxRow(
                                label = "Genres",
                                value = data.genres.joinToString(", "),
                                checked = selectedFields["genres"] == true,
                                onCheckedChange = { selectedFields["genres"] = it }
                            )
                        }

                        // Seasons & Episodes Section for Series
                        if (data.seasons.isNotEmpty()) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                            Text(
                                text = "Select Seasons & Episode Options:",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OptionToggleChip(
                                    label = "Include Release Dates",
                                    checked = includeEpisodeReleaseDates,
                                    onCheckedChange = {
                                        includeEpisodeReleaseDates = it
                                        prefs.edit().putBoolean("includeEpisodeReleaseDates", it).apply()
                                    }
                                )
                                OptionToggleChip(
                                    label = "Include Descriptions",
                                    checked = includeEpisodeDescriptions,
                                    onCheckedChange = {
                                        includeEpisodeDescriptions = it
                                        prefs.edit().putBoolean("includeEpisodeDescriptions", it).apply()
                                    }
                                )
                                OptionToggleChip(
                                    label = "Add Upcoming Episodes",
                                    checked = addUpcomingEpisodes,
                                    onCheckedChange = {
                                        addUpcomingEpisodes = it
                                        prefs.edit().putBoolean("addUpcomingEpisodes", it).apply()
                                    }
                                )
                            }

                            data.seasons.forEach { s ->
                                val isSeasonChecked = selectedSeasons.contains(s.seasonNumber)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF141418))
                                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tvFocusTarget(label = "Season ${s.seasonNumber}", category = "CHECKBOX", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                if (isSeasonChecked) selectedSeasons.remove(s.seasonNumber)
                                                else selectedSeasons.add(s.seasonNumber)
                                            }
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = isSeasonChecked,
                                                onCheckedChange = null,
                                                colors = CheckboxDefaults.colors(checkedColor = Color(0xFF10B981)),
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Season ${s.seasonNumber}",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp
                                            )
                                        }
                                        Text(
                                            text = buildString {
                                                if (s.year != "N/A" && s.year.isNotBlank()) append("${s.year} • ")
                                                append("${s.episodes.size} Episodes")
                                            },
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 11.5.sp
                                        )
                                    }

                                    if (isSeasonChecked && s.episodes.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 160.dp)
                                                .verticalScroll(rememberScrollState()),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            s.episodes.forEach { ep ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color(0xFF18181B))
                                                        .padding(8.dp),
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Text(
                                                        text = "${ep.episodeNumber}.",
                                                        color = Color(0xFF71717A),
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(24.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = ep.title,
                                                            color = Color(0xFFE4E4E7),
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (ep.description.isNotBlank()) {
                                                            Text(
                                                                text = ep.description,
                                                                color = Color(0xFF71717A),
                                                                fontSize = 10.5.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    if (ep.duration.isNotBlank()) {
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = ep.duration,
                                                            color = Color(0xFFA1A1AA),
                                                            fontSize = 10.5.sp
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
                }
            }
        }
    }
}

@Composable
private fun FetchedFieldCheckboxRow(
    label: String,
    value: String,
    badge: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(label = label, category = "CHECKBOX", shape = RoundedCornerShape(10.dp), scaleOnFocus = 1.02f)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF141418))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(checkedColor = Color(0xFF10B981)),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label.uppercase(),
                    color = Color(0xFF71717A),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!badge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF10B981).copy(alpha = 0.15f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = badge,
                            color = Color(0xFF34D399),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            if (value.isNotBlank()) {
                Text(
                    text = value,
                    color = Color.White,
                    fontSize = 12.5.sp
                )
            } else {
                Text(
                    text = "None",
                    color = Color(0xFF52525B),
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic
                )
            }
        }
    }
}

@Composable
private fun OptionToggleChip(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .tvFocusTarget(label = label, category = "CHIP", shape = RoundedCornerShape(8.dp), scaleOnFocus = 1.04f)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (checked) Color(0xFF10B981).copy(alpha = 0.16f)
                else Color(0xFF18181B)
            )
            .border(
                1.dp,
                if (checked) Color(0xFF10B981).copy(alpha = 0.45f)
                else Color.White.copy(alpha = 0.12f),
                RoundedCornerShape(8.dp)
            )
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color(0xFF34D399),
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                color = if (checked) Color(0xFF34D399) else Color(0xFFA1A1AA),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
