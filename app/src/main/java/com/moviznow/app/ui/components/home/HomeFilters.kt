package com.moviznow.app.ui.components.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.GenreItem
import com.moviznow.app.data.model.LanguageItem
import com.moviznow.app.data.model.QualityItem
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

val POPULAR_OTTS = listOf(
    "Netflix",
    "Prime Video",
    "Disney+ Hotstar",
    "JioCinema",
    "SonyLIV",
    "Zee5",
    "Apple TV+",
    "HBO Max",
    "Hulu",
    "Paramount+",
    "Peacock"
)

val RESOLUTION_TAGS = listOf("4K UHD", "1080p", "720p", "480p")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeFilters(
    search: String,
    onSearchChange: (String) -> Unit,
    sort: String,
    onSortChange: (String) -> Unit,
    selectedType: String,
    onTypeChange: (String) -> Unit,
    selectedGenre: String,
    onGenreChange: (String) -> Unit,
    selectedLanguage: String,
    onLanguageChange: (String) -> Unit,
    selectedQuality: String,
    onQualityChange: (String) -> Unit,
    selectedYear: String,
    onYearChange: (String) -> Unit,
    selectedOttPlatform: String,
    onOttPlatformChange: (String) -> Unit,
    selectedResolution: String,
    onResolutionChange: (String) -> Unit,
    genres: List<GenreItem>,
    languages: List<LanguageItem>,
    qualities: List<QualityItem>,
    uniqueYears: List<Int>,
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
    autoFocusSearch: Boolean = false,
    hideSearchInput: Boolean = false,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var showAdvanced by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val activeEmerald = if (isDark) Emerald500 else Emerald600
    val clearRed = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)

    LaunchedEffect(autoFocusSearch, hideSearchInput) {
        if (autoFocusSearch && !hideSearchInput) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Search Bar (hidden on Home when quick search bar is rendered above)
        if (!hideSearchInput) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = "Search movies, series, cast...",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.tvFocusTarget(
                                label = "Clear Search",
                                category = "BUTTON",
                                shape = CircleShape
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = Emerald500,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .tvFocusTarget(
                        label = "Search Movies, Series, Cast",
                        category = "SEARCH",
                        actionHint = "OK • Search",
                        shape = RoundedCornerShape(14.dp),
                        scaleOnFocus = 1.01f
                    )
            )
        }

        // 2. Horizontal Scrollable Dropdowns Row
        val scrollState = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Clear All Filters Button (if active)
            if (hasActiveFilters) {
                Surface(
                    color = clearRed.copy(alpha = 0.13f),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(0.6.dp, clearRed.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .tvFocusTarget(
                            label = "Clear All Filters",
                            category = "FILTER",
                            actionHint = "OK • Clear",
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(onClick = onClearFilters)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = clearRed,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Clear",
                            color = clearRed,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Advanced Filters Toggle Button
            val isAdvancedActive = showAdvanced || selectedOttPlatform.isNotEmpty() || selectedResolution.isNotEmpty()
            Surface(
                color = if (isAdvancedActive) activeEmerald.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(
                    0.6.dp,
                    if (isAdvancedActive) activeEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .tvFocusTarget(
                        label = "Advanced Filters",
                        category = "FILTER",
                        actionHint = "OK • Toggle",
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { showAdvanced = !showAdvanced }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = if (isAdvancedActive) activeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Advanced Filters",
                        color = if (isAdvancedActive) activeEmerald else MaterialTheme.colorScheme.onSurface,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (selectedOttPlatform.isNotEmpty() || selectedResolution.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activeEmerald)
                        )
                    }
                }
            }

            // Sort Dropdown
            FilterDropdownMenu(
                label = when (sort) {
                    "reverse" -> "Reverse Order"
                    "newest" -> "Recently Added"
                    "year" -> "Release Year"
                    "az" -> "A-Z"
                    else -> "Default Order"
                },
                options = listOf(
                    "default" to "Default Order",
                    "reverse" to "Reverse Order",
                    "newest" to "Recently Added",
                    "year" to "Release Year",
                    "az" to "A-Z"
                ),
                selectedKey = sort,
                activeAccent = activeEmerald,
                onSelect = onSortChange
            )

            // Types Dropdown
            FilterDropdownMenu(
                label = when (selectedType) {
                    "movie" -> "Movies"
                    "series" -> "Series"
                    else -> "All Types"
                },
                options = listOf(
                    "" to "All Types",
                    "movie" to "Movies",
                    "series" to "Series"
                ),
                selectedKey = selectedType,
                activeAccent = activeEmerald,
                onSelect = onTypeChange
            )

            // Genres Dropdown
            val genreOptions = listOf("" to "All Genres") + genres.map { it.id to it.name }
            FilterDropdownMenu(
                label = genres.find { it.id == selectedGenre }?.name ?: "All Genres",
                options = genreOptions,
                selectedKey = selectedGenre,
                activeAccent = activeEmerald,
                onSelect = onGenreChange
            )

            // Languages Dropdown
            val langOptions = listOf("" to "All Languages") + languages.map { it.id to it.name }
            FilterDropdownMenu(
                label = languages.find { it.id == selectedLanguage }?.name ?: "All Languages",
                options = langOptions,
                selectedKey = selectedLanguage,
                activeAccent = activeEmerald,
                onSelect = onLanguageChange
            )

            // Qualities Dropdown
            val qualityOptions = listOf("" to "All Qualities") + qualities.map { it.id to it.name }
            FilterDropdownMenu(
                label = qualities.find { it.id == selectedQuality }?.name ?: "All Qualities",
                options = qualityOptions,
                selectedKey = selectedQuality,
                activeAccent = activeEmerald,
                onSelect = onQualityChange
            )

            // Years Dropdown
            val yearOptions = listOf("" to "All Years") + uniqueYears.map { it.toString() to it.toString() }
            FilterDropdownMenu(
                label = if (selectedYear.isNotEmpty()) selectedYear else "All Years",
                options = yearOptions,
                selectedKey = selectedYear,
                activeAccent = activeEmerald,
                onSelect = onYearChange
            )
        }

        // 3. Advanced Filter Expansion Panel (OTT platforms & Print Resolution)
        AnimatedVisibility(
            visible = showAdvanced,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // OTT Platforms
                    Text(
                        text = "OTT PLATFORMS",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.8.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SelectableTag(
                            label = "All",
                            isSelected = selectedOttPlatform.isEmpty(),
                            onClick = { onOttPlatformChange("") }
                        )
                        POPULAR_OTTS.forEach { ott ->
                            SelectableTag(
                                label = ott,
                                isSelected = selectedOttPlatform.equals(ott, ignoreCase = true),
                                onClick = {
                                    if (selectedOttPlatform.equals(ott, ignoreCase = true)) {
                                        onOttPlatformChange("")
                                    } else {
                                        onOttPlatformChange(ott)
                                    }
                                }
                            )
                        }
                    }

                    // Print Resolutions
                    Text(
                        text = "PRINT RESOLUTION",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.8.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SelectableTag(
                            label = "Any",
                            isSelected = selectedResolution.isEmpty(),
                            onClick = { onResolutionChange("") }
                        )
                        RESOLUTION_TAGS.forEach { res ->
                            SelectableTag(
                                label = res,
                                isSelected = selectedResolution.equals(res, ignoreCase = true),
                                onClick = {
                                    if (selectedResolution.equals(res, ignoreCase = true)) {
                                        onResolutionChange("")
                                    } else {
                                        onResolutionChange(res)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterDropdownMenu(
    label: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    activeAccent: Color = Emerald600,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val isSelected = selectedKey.isNotEmpty() && selectedKey != "default"

    Box {
        Surface(
            color = if (isSelected) activeAccent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(
                0.6.dp,
                if (isSelected) activeAccent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            ),
            modifier = Modifier
                .tvFocusTarget(
                    label = "Filter: $label",
                    category = "FILTER",
                    actionHint = "OK • Open Menu",
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (isSelected) activeAccent else MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (isSelected) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 280.dp)
        ) {
            options.forEach { (key, display) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = display,
                            fontWeight = if (key == selectedKey) FontWeight.Bold else FontWeight.Normal,
                            color = if (key == selectedKey) activeAccent else MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onSelect(key)
                        expanded = false
                    },
                    modifier = Modifier.tvFocusTarget(
                        label = display,
                        category = "FILTER",
                        actionHint = "OK • Select",
                        shape = RoundedCornerShape(8.dp)
                    )
                )
            }
        }
    }
}

@Composable
private fun SelectableTag(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val pillShape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .wrapContentSize()
            .tvFocusTarget(
                label = label,
                category = "FILTER",
                actionHint = if (isSelected) "SELECTED" else "OK • Filter",
                shape = pillShape,
                scaleOnFocus = 1.06f
            )
            .clip(pillShape)
            .background(
                if (isSelected) Emerald600
                else MaterialTheme.colorScheme.surface,
                pillShape
            )
            .border(
                0.6.dp,
                if (isSelected) Emerald600
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                pillShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 4.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.trim(),
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            style = CrispCompactTextStyle
        )
    }
}

