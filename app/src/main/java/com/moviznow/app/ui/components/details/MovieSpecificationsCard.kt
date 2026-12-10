package com.moviznow.app.ui.components.details

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieSpecificationsCard(
    content: ContentItem,
    imdbRating: String = content.rating,
    fetchingImdb: Boolean = false,
    isEnriching: Boolean = false,
    canTranslate: Boolean = true,
    onFilterClick: ((filterType: String, value: String) -> Unit)? = null,
    onUpgradeForTranslate: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val translationService = remember(context) {
        com.moviznow.app.data.service.TranslationService.getInstance(context)
    }

    var isExpandedSynopsis by rememberSaveable(content.id) { mutableStateOf(false) }
    var translationMode by rememberSaveable(content.id) { mutableStateOf("original") } // "original", "urdu", "roman"
    var urduSynopsis by rememberSaveable(content.id, content.description) {
        mutableStateOf(
            if (content.description.isNotBlank()) {
                translationService.getCachedTranslation(content.description, "Urdu")
            } else null
        )
    }
    var romanSynopsis by rememberSaveable(content.id, content.description) {
        mutableStateOf(
            if (content.description.isNotBlank()) {
                translationService.getCachedTranslation(content.description, "Roman Urdu")
            } else null
        )
    }
    var pendingTargetMode by remember(content.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(content.id, content.description, canTranslate) {
        if (canTranslate && content.description.isNotBlank()) {
            translationService.prefetchSynopsis(content.description)
        }
    }

    val formattedRuntime = remember(content.runtime) {
        ContentFormatters.formatRuntime(content.runtime)
    }

    val formattedReleaseDate = remember(content.releaseDate) {
        ContentFormatters.formatReleaseDate(content.releaseDate)
    }

    val countries = remember(content.country) {
        content.country.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    val isSeries = content.type.equals("series", ignoreCase = true)

    val cardBorderBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF06B6D4).copy(alpha = 0.45f),
                Color(0xFF8B5CF6).copy(alpha = 0.35f),
                Color(0xFFEC4899).copy(alpha = 0.45f)
            )
        )
    }

    val isDark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldAccent = if (isDark) Color(0xFF10B981) else Color(0xFF059669)
    val amberAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)

    val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceColor)
            .border(1.dp, cardBorderBrush, RoundedCornerShape(22.dp))
            .padding(18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Header Row: MOVIE/SERIES SPECIFICATIONS + Title (Year) & IMDb Rating Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = emeraldAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isSeries) "SERIES SPECIFICATIONS" else "MOVIE SPECIFICATIONS",
                            color = emeraldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                        if (isEnriching || fetchingImdb) {
                            Spacer(modifier = Modifier.width(8.dp))
                            CircularProgressIndicator(
                                color = emeraldAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(content.title)
                            if (content.year > 0) append(" (${content.year})")
                        },
                        color = onSurfaceColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 21.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // IMDb Rating Badge on top-right
                if (imdbRating.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFEAB308).copy(alpha = 0.14f))
                            .border(1.dp, Color(0xFFEAB308).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "IMDb",
                                color = amberAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = amberAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = imdbRating,
                                color = onSurfaceColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = outlineColor.copy(alpha = 0.2f))
            Spacer(modifier = Modifier.height(14.dp))

            // 2. Top 3-Column Grid: Release Date, Runtime (for movies), Single Country
    val showRelease = formattedReleaseDate.isNotBlank()
            val showRuntime = !isSeries && formattedRuntime.isNotBlank()
            val showSingleCountry = countries.size == 1

            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp
            val useTwoColumnSpecs = isLandscape && configuration.screenWidthDp >= 560 &&
                (content.description.isNotBlank() || content.cast.isNotEmpty())

            @Composable
            fun SpecsLeftColumnContent() {
                if (showRelease || showRuntime || showSingleCountry) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showRelease) {
                            SpecGridBox(
                                icon = Icons.Default.CalendarToday,
                                label = "Release Date",
                                value = formattedReleaseDate,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (showRuntime) {
                            SpecGridBox(
                                icon = Icons.Default.Schedule,
                                label = "Runtime",
                                value = formattedRuntime,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (showSingleCountry) {
                            SpecGridBox(
                                icon = Icons.Default.Public,
                                label = "Country",
                                value = countries.first(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Key-Value Rows matching web MovieDetails.tsx lines 3905-4020
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Multi-country row
                    if (countries.size > 1) {
                        SpecRowContainer(
                            icon = Icons.Default.Public,
                            label = "Country"
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                countries.forEach { c ->
                                    SpecChip(text = c)
                                }
                            }
                        }
                    }

                    // OTT Platform row
                    if (content.ottPlatform.isNotBlank()) {
                        SpecRowContainer(
                            icon = Icons.Default.Tv,
                            label = "OTT"
                        ) {
                            OttBadge(
                                platform = content.ottPlatform,
                                isSmall = false,
                                showName = true,
                                showIcon = false
                            )
                        }
                    }

                    // Quality row (clickable to filter Home by quality, using exact quality color & capsule bubble)
                    if (content.quality.isNotBlank()) {
                        val (qBgColor, qTextColor) = remember(content.quality, content.qualityColor) {
                            com.moviznow.app.ui.components.getQualityPillColors(content.quality, content.qualityColor)
                        }
                        val pillShape = RoundedCornerShape(50)
                        SpecRowContainer(
                            icon = Icons.Default.HighQuality,
                            label = "Quality"
                        ) {
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .then(
                                        if (onFilterClick != null) {
                                            Modifier.tvFocusTarget(shape = pillShape)
                                        } else Modifier
                                    )
                                    .clip(pillShape)
                                    .background(qBgColor, pillShape)
                                    .border(0.5.dp, qTextColor.copy(alpha = 0.25f), pillShape)
                                    .then(
                                        if (onFilterClick != null) {
                                            Modifier.clickable { onFilterClick.invoke("quality", content.quality) }
                                        } else Modifier
                                    )
                                    .padding(horizontal = 10.dp, vertical = 3.5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = content.quality.trim(),
                                    color = qTextColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    style = androidx.compose.ui.text.TextStyle(
                                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                                    )
                                )
                            }
                        }
                    }

                    // Genre row (clickable to filter Home by genre)
                    if (content.genres.isNotEmpty()) {
                        SpecRowContainer(
                            icon = Icons.Default.LocalMovies,
                            label = "Genre"
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                content.genres.forEach { genre ->
                                    SpecChip(
                                        text = genre,
                                        isInteractive = onFilterClick != null,
                                        onClick = { onFilterClick?.invoke("genre", genre) }
                                    )
                                }
                            }
                        }
                    }

                    // Language & Subtitles row (clickable to filter Home by language)
                    if (content.languages.isNotEmpty() || content.subtitles) {
                        SpecRowContainer(
                            icon = Icons.Default.Language,
                            label = "Language"
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                content.languages.forEach { lang ->
                                    SpecChip(
                                        text = lang,
                                        isInteractive = onFilterClick != null,
                                        onClick = { onFilterClick?.invoke("language", lang) }
                                    )
                                }
                                if (content.subtitles) {
                                    val pillShape = RoundedCornerShape(50)
                                    Box(
                                        modifier = Modifier
                                            .wrapContentSize()
                                            .clip(pillShape)
                                            .background(emeraldAccent.copy(alpha = 0.14f), pillShape)
                                            .border(1.dp, emeraldAccent.copy(alpha = 0.35f), pillShape)
                                            .padding(horizontal = 9.dp, vertical = 3.5.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            modifier = Modifier.wrapContentSize(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ClosedCaption,
                                                contentDescription = "Subtitles",
                                                tint = emeraldAccent,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Subtitles Available",
                                                color = emeraldAccent,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                style = CrispCompactTextStyle
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            @Composable
            fun CastSectionContent(showTopDivider: Boolean) {
                if (content.cast.isNotEmpty()) {
                    if (showTopDivider) {
                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = outlineColor.copy(alpha = 0.2f))
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = onSurfaceVariantColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "CAST",
                            color = onSurfaceVariantColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val pillShape = RoundedCornerShape(50)
                        content.cast.forEach { actor ->
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .clip(pillShape)
                                    .background(surfaceVariantColor, pillShape)
                                    .border(1.dp, outlineColor.copy(alpha = 0.3f), pillShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = actor.trim(),
                                    color = onSurfaceColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    style = androidx.compose.ui.text.TextStyle(
                                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                                    )
                                )
                            }
                        }
                    }
                }
            }

            @Composable
            fun SynopsisSectionContent(showTopDivider: Boolean) {
                if (content.description.isNotBlank()) {
                    if (showTopDivider) {
                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = outlineColor.copy(alpha = 0.2f))
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SYNOPSIS",
                            color = onSurfaceVariantColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )

                        if (canTranslate) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (translationMode != "original") {
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(shape = RoundedCornerShape(8.dp))
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(surfaceVariantColor)
                                            .border(1.dp, outlineColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                pendingTargetMode = null
                                                translationMode = "original"
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "Original",
                                            color = onSurfaceColor,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (translationMode != "urdu") {
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(shape = RoundedCornerShape(8.dp))
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF10B981).copy(alpha = 0.14f))
                                            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                val cached = urduSynopsis
                                                    ?: translationService.getCachedTranslation(content.description, "Urdu")
                                                if (!cached.isNullOrBlank()) {
                                                    urduSynopsis = cached
                                                    pendingTargetMode = null
                                                    translationMode = "urdu"
                                                } else if (pendingTargetMode != "urdu") {
                                                    pendingTargetMode = "urdu"
                                                    coroutineScope.launch {
                                                        val res = translationService.translateText(content.description, "Urdu")
                                                        if (res.isNotBlank() && res != content.description.trim()) {
                                                            urduSynopsis = res
                                                            if (pendingTargetMode == "urdu") {
                                                                translationMode = "urdu"
                                                            }
                                                        } else if (pendingTargetMode == "urdu") {
                                                            Toast.makeText(context, "Translation unavailable, please try again", Toast.LENGTH_SHORT).show()
                                                        }
                                                        if (pendingTargetMode == "urdu") {
                                                            pendingTargetMode = null
                                                        }
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = emeraldAccent,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "اردو",
                                                color = emeraldAccent,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                if (translationMode != "roman") {
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(shape = RoundedCornerShape(8.dp))
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(emeraldAccent.copy(alpha = 0.14f))
                                            .border(1.dp, emeraldAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                val cached = romanSynopsis
                                                    ?: translationService.getCachedTranslation(content.description, "Roman Urdu")
                                                if (!cached.isNullOrBlank()) {
                                                    romanSynopsis = cached
                                                    pendingTargetMode = null
                                                    translationMode = "roman"
                                                } else if (pendingTargetMode != "roman") {
                                                    pendingTargetMode = "roman"
                                                    coroutineScope.launch {
                                                        val res = translationService.translateText(content.description, "Roman Urdu")
                                                        if (res.isNotBlank() && res != content.description.trim()) {
                                                            romanSynopsis = res
                                                            if (pendingTargetMode == "roman") {
                                                                translationMode = "roman"
                                                            }
                                                        } else if (pendingTargetMode == "roman") {
                                                            Toast.makeText(context, "Translation unavailable, please try again", Toast.LENGTH_SHORT).show()
                                                        }
                                                        if (pendingTargetMode == "roman") {
                                                            pendingTargetMode = null
                                                        }
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = emeraldAccent,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Roman Urdu",
                                                color = emeraldAccent,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (onUpgradeForTranslate != null) {
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(shape = RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .clickable { onUpgradeForTranslate() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = amberAccent,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Buy VIP to Translate",
                                        color = amberAccent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val activePendingMode = pendingTargetMode
                    if (activePendingMode != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = emeraldAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (activePendingMode == "urdu") "اردو میں ترجمہ ہو رہا ہے..." else "Translating to Roman Urdu...",
                                color = emeraldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    val displayedSynopsis = remember(content.description, translationMode, urduSynopsis, romanSynopsis) {
                        when (translationMode) {
                            "urdu" -> urduSynopsis?.takeIf { it.isNotBlank() } ?: content.description
                            "roman" -> romanSynopsis?.takeIf { it.isNotBlank() } ?: content.description
                            else -> content.description
                        }
                    }

                    Text(
                        text = "\"$displayedSynopsis\"",
                        color = onSurfaceColor.copy(alpha = 0.9f),
                        fontSize = 13.5.sp,
                        fontStyle = FontStyle.Italic,
                        lineHeight = 20.sp,
                        maxLines = if (isExpandedSynopsis) Int.MAX_VALUE else if (useTwoColumnSpecs) 6 else 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (displayedSynopsis.length > 180) {
                        Text(
                            text = if (isExpandedSynopsis) "Show Less" else "Read More",
                            color = emeraldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .tvFocusTarget(shape = RoundedCornerShape(6.dp))
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { isExpandedSynopsis = !isExpandedSynopsis }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (useTwoColumnSpecs) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1.08f)) {
                        SpecsLeftColumnContent()
                    }
                    Column(modifier = Modifier.weight(0.92f)) {
                        SynopsisSectionContent(showTopDivider = false)
                        CastSectionContent(showTopDivider = content.description.isNotBlank())
                    }
                }
            } else {
                SpecsLeftColumnContent()
                CastSectionContent(showTopDivider = true)
                SynopsisSectionContent(showTopDivider = true)
            }
        }
    }
}

@Composable
private fun SpecGridBox(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(surfaceVariantColor.copy(alpha = 0.7f))
            .border(1.dp, outlineColor.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = onSurfaceVariantColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label.uppercase(),
                    color = onSurfaceVariantColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                color = onSurfaceColor,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SpecRowContainer(
    icon: ImageVector,
    label: String,
    content: @Composable () -> Unit
) {
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = outlineColor.copy(alpha = 0.18f))
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.width(96.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = onSurfaceVariantColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label.uppercase(),
                    color = onSurfaceVariantColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SpecChip(
    text: String,
    isInteractive: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val outlineColor = androidx.compose.material3.MaterialTheme.colorScheme.outline
    val pillShape = RoundedCornerShape(50)

    Box(
        modifier = Modifier
            .wrapContentSize()
            .then(
                if (isInteractive && onClick != null) {
                    Modifier.tvFocusTarget(shape = pillShape)
                } else Modifier
            )
            .clip(pillShape)
            .background(surfaceVariantColor, pillShape)
            .border(
                1.dp,
                if (isInteractive) Color(0xFF10B981).copy(alpha = 0.4f)
                else outlineColor.copy(alpha = 0.3f),
                pillShape
            )
            .then(
                if (isInteractive && onClick != null) {
                    Modifier.clickable { onClick() }
                } else Modifier
            )
            .padding(horizontal = 10.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.trim(),
            color = onSurfaceColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}
