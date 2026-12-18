package com.moviznow.app.ui.components.player

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.PlayerQualityOption
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.player.DialogueBoostMode
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import java.util.Locale

enum class PlayerPopupMode {
    NONE,
    SPEED,
    QUALITY,
    AUDIO,
    SUBTITLES,
    EPISODES,
    SHORTCUTS
}

data class PlayerTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val sublabel: String = "",
    val isSelected: Boolean = false,
    val languageKey: String = "",
    val isTextFormat: Boolean = true
)

val PLAYER_SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)

private val ISO_3_TO_DISPLAY = mapOf(
    "hin" to "Hindi",
    "hi" to "Hindi",
    "tam" to "Tamil",
    "ta" to "Tamil",
    "tel" to "Telugu",
    "te" to "Telugu",
    "mal" to "Malayalam",
    "ml" to "Malayalam",
    "kan" to "Kannada",
    "kn" to "Kannada",
    "ben" to "Bengali",
    "bn" to "Bengali",
    "mar" to "Marathi",
    "mr" to "Marathi",
    "guj" to "Gujarati",
    "gu" to "Gujarati",
    "pan" to "Punjabi",
    "pa" to "Punjabi",
    "urd" to "Urdu",
    "ur" to "Urdu",
    "eng" to "English",
    "en" to "English",
    "fre" to "French",
    "fra" to "French",
    "fr" to "French",
    "ger" to "German",
    "deu" to "German",
    "de" to "German",
    "spa" to "Spanish",
    "es" to "Spanish",
    "por" to "Portuguese",
    "pt" to "Portuguese",
    "ita" to "Italian",
    "it" to "Italian",
    "rus" to "Russian",
    "ru" to "Russian",
    "jpn" to "Japanese",
    "ja" to "Japanese",
    "kor" to "Korean",
    "ko" to "Korean",
    "chi" to "Chinese",
    "zho" to "Chinese",
    "zh" to "Chinese",
    "ara" to "Arabic",
    "ar" to "Arabic",
    "tur" to "Turkish",
    "tr" to "Turkish",
    "ind" to "Indonesian",
    "id" to "Indonesian",
    "tha" to "Thai",
    "th" to "Thai",
    "vie" to "Vietnamese",
    "vi" to "Vietnamese",
    "per" to "Persian",
    "fas" to "Persian",
    "fa" to "Persian",
    "pol" to "Polish",
    "pl" to "Polish",
    "dut" to "Dutch",
    "nld" to "Dutch",
    "nl" to "Dutch",
    "ukr" to "Ukrainian",
    "uk" to "Ukrainian"
)

private val KNOWN_LANGUAGE_NAMES = ISO_3_TO_DISPLAY.values.distinct().sortedByDescending { it.length }

private fun formatLanguageDisplay(langCode: String?): String {
    val clean = langCode?.trim().orEmpty()
    if (clean.isBlank() ||
        clean.equals("und", ignoreCase = true) ||
        clean.equals("unknown", ignoreCase = true) ||
        clean.equals("none", ignoreCase = true)
    ) {
        return ""
    }
    val lower = clean.lowercase(Locale.ROOT).replace('_', '-')
    val primarySubtag = lower.substringBefore('-')
    ISO_3_TO_DISPLAY[primarySubtag]?.let { return it }

    return try {
        val locale = Locale.forLanguageTag(lower)
        val display = locale.getDisplayLanguage(Locale.ENGLISH).trim()
        if (display.isNotBlank() && !display.equals(clean, ignoreCase = true) && !display.equals(primarySubtag, ignoreCase = true)) {
            display.replaceFirstChar { it.uppercase(Locale.ENGLISH) }
        } else {
            ""
        }
    } catch (_: Exception) {
        ""
    }
}

private fun formatAudioCodecAndChannels(format: Format): String {
    val parts = mutableListOf<String>()
    val ch = format.channelCount
    if (ch > 0) {
        parts += when (ch) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> "${ch}ch"
        }
    }
    val mime = format.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
    val codec = when {
        mime.contains("eac3") -> "EAC3"
        mime.contains("ac3") -> "AC3"
        mime.contains("dts") -> "DTS"
        mime.contains("opus") -> "Opus"
        mime.contains("mp4a") || mime.contains("aac") -> "AAC"
        mime.contains("flac") -> "FLAC"
        mime.contains("mpeg") -> "MP3"
        else -> ""
    }
    if (codec.isNotEmpty()) parts += codec
    return parts.joinToString(" • ")
}

private val WEBSITE_NOISE_REGEX = Regex(
    pattern = """(?i)(https?://\S+|www\.\S+|t\.me/\S+|@\S+|\([^)]*\.[a-z]{2,12}[^)]*\)|\[[^\]]*\.[a-z]{2,12}[^\]]*\]|\b(?=[a-z0-9-]*[a-z])[a-z0-9-]{2,}\.(?:[a-z]{2,12})(?:\.[a-z]{2,6})?\b)"""
)

private fun stripWebsiteNoise(raw: String): String {
    if (raw.isBlank()) return ""
    var cleaned = WEBSITE_NOISE_REGEX.replace(raw, " ")
    // Remove bracketed/parenthesized segments (release groups/sites) and normalize whitespace
    cleaned = cleaned
        .replace(Regex("""\([^)]*\)|\[[^\]]*\]|\{[^}]*\}"""), " ")
        .replace(Regex("""\s{2,}"""), " ")
        .trim(' ', '-', '_', '|', '•', ':', ',', '.', '/')
    return cleaned.trim()
}

private fun resolveCleanTrackLanguageName(format: Format, fallbackLabel: String): String {
    val fromLangCode = formatLanguageDisplay(format.language)
    if (fromLangCode.isNotBlank()) return fromLangCode

    val cleanedLabel = stripWebsiteNoise(format.label?.trim().orEmpty())
    if (cleanedLabel.isNotBlank()) {
        // Match exact ISO tag if label was a language code (e.g. "hin", "en")
        formatLanguageDisplay(cleanedLabel).takeIf { it.isNotBlank() }?.let { return it }

        // Find recognized language word inside cleaned label (e.g. "Hindi Dubbed" -> "Hindi")
        KNOWN_LANGUAGE_NAMES.firstOrNull { known ->
            Regex("""(?i)\b${Regex.escape(known)}\b""").containsMatchIn(cleanedLabel)
        }?.let { return it }

        // If cleaned label contains only plain letters/spaces and no promo separators, capitalize cleanly
        val alphaOnly = cleanedLabel.replace(Regex("""[^A-Za-z\s]"""), " ").replace(Regex("""\s{2,}"""), " ").trim()
        if (alphaOnly.isNotBlank() && alphaOnly.length <= 24) {
            return alphaOnly.replaceFirstChar { it.uppercase(Locale.ENGLISH) }
        }
    }
    return fallbackLabel
}

@OptIn(UnstableApi::class)
fun extractAudioTrackOptions(tracks: Tracks): List<PlayerTrackOption> {
    val result = mutableListOf<PlayerTrackOption>()
    var counter = 1
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type == C.TRACK_TYPE_AUDIO) {
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val title = resolveCleanTrackLanguageName(fmt, "Audio Track $counter")
                val meta = formatAudioCodecAndChannels(fmt)
                val langKey = PlaybackProgressStore.normalizeLanguageKey(fmt.language)
                    .ifBlank { PlaybackProgressStore.normalizeLanguageKey(title) }
                    .ifBlank { title.lowercase(Locale.ROOT) }
                result += PlayerTrackOption(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    label = title,
                    sublabel = meta,
                    isSelected = group.isTrackSelected(tIdx),
                    languageKey = langKey,
                    isTextFormat = true
                )
                counter++
            }
        }
    }
    return result
}

private fun formatSubtitleMimeInfo(format: Format): Pair<String, Boolean> {
    val mime = format.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
    return when {
        mime.contains("pgs") -> "PGS" to false
        mime.contains("vobsub") || mime.contains("dvd") -> "VobSub" to false
        mime.contains("dvb") -> "DVB" to false
        mime.contains("subrip") -> "SRT" to true
        mime.contains("vtt") -> "VTT" to true
        mime.contains("ssa") || mime.contains("ass") -> "ASS" to true
        mime.contains("ttml") -> "TTML" to true
        mime.contains("cea") -> "CC" to true
        mime.contains("tx3g") -> "TX3G" to true
        mime.isNotBlank() -> mime.substringAfter('/').uppercase(Locale.ROOT) to true
        else -> "" to true
    }
}

@OptIn(UnstableApi::class)
fun extractSubtitleTrackOptions(tracks: Tracks): List<PlayerTrackOption> {
    val rawEntries = mutableListOf<PlayerTrackOption>()
    var counter = 1
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type == C.TRACK_TYPE_TEXT) {
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val title = resolveCleanTrackLanguageName(fmt, "Subtitle $counter")
                val langKey = PlaybackProgressStore.normalizeLanguageKey(fmt.language)
                    .ifBlank { PlaybackProgressStore.normalizeLanguageKey(title) }
                    .ifBlank { title.lowercase(Locale.ROOT) }
                val (fmtLabel, isText) = formatSubtitleMimeInfo(fmt)
                rawEntries += PlayerTrackOption(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    label = title,
                    sublabel = fmtLabel,
                    isSelected = group.isTrackSelected(tIdx),
                    languageKey = langKey,
                    isTextFormat = isText
                )
                counter++
            }
        }
    }

    val countsByLang = rawEntries.groupingBy { it.languageKey }.eachCount()
    val indexByLang = mutableMapOf<String, Int>()
    return rawEntries.map { entry ->
        val total = countsByLang[entry.languageKey] ?: 1
        if (total > 1) {
            val occ = (indexByLang[entry.languageKey] ?: 0) + 1
            indexByLang[entry.languageKey] = occ
            val subTag = if (entry.sublabel.isNotBlank()) "Track $occ • ${entry.sublabel}" else "Track $occ"
            entry.copy(sublabel = subTag)
        } else {
            entry
        }
    }
}

@OptIn(UnstableApi::class)
fun extractVideoTrackOptions(tracks: Tracks): List<PlayerTrackOption> {
    val result = mutableListOf<PlayerTrackOption>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type == C.TRACK_TYPE_VIDEO) {
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val height = fmt.height
                val width = fmt.width
                val resLabel = when {
                    height > 0 -> "${height}p"
                    width > 0 -> "${width}w"
                    else -> "Video Track ${tIdx + 1}"
                }
                val bitrateMbps = if (fmt.bitrate > 0) {
                    String.format(Locale.US, "%.1f Mbps", fmt.bitrate / 1_000_000f)
                } else ""
                result += PlayerTrackOption(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    label = resLabel,
                    sublabel = bitrateMbps,
                    isSelected = group.isTrackSelected(tIdx)
                )
            }
        }
    }
    return result.distinctBy { "${it.label}_${it.sublabel}" }
        .sortedByDescending {
            it.label.removeSuffix("p").toIntOrNull() ?: 0
        }
}

@Composable
fun PlayerPopupOverlay(
    mode: PlayerPopupMode,
    isLocked: Boolean = false,
    currentSpeed: Float,
    qualityOptions: List<PlayerQualityOption>,
    selectedLinkId: String,
    candidates: List<CandidateLink>,
    activeUrl: String,
    videoTrackOptions: List<PlayerTrackOption>,
    hasAdaptiveVideoOverride: Boolean,
    audioTrackOptions: List<PlayerTrackOption>,
    subtitleTrackOptions: List<PlayerTrackOption>,
    isSwitchingQuality: Boolean,
    isCastingRemote: Boolean = false,
    dialogueBoostMode: DialogueBoostMode = DialogueBoostMode.OFF,
    onSelectDialogueBoostMode: (DialogueBoostMode) -> Unit = {},
    seriesContent: ContentItem? = null,
    currentSeasonNumber: Int? = null,
    currentEpisodeNumber: Int? = null,
    accessibleSeasonNumbers: Set<Int>? = null,
    onSelectEpisode: (SeasonItem, EpisodeItem) -> Unit = { _, _ -> },
    onSelectSpeed: (Float) -> Unit,
    onSelectQualityOption: (PlayerQualityOption) -> Unit,
    onSelectCandidate: (CandidateLink) -> Unit,
    onSelectVideoTrackAuto: () -> Unit,
    onSelectVideoTrack: (PlayerTrackOption) -> Unit,
    onSelectAudioTrack: (PlayerTrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onSelectSubtitleTrack: (PlayerTrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isWideSheet = mode == PlayerPopupMode.EPISODES || mode == PlayerPopupMode.SHORTCUTS
    val popupCloseFocusRequester = remember { FocusRequester() }
    val popupShortcutsListFocusRequester = remember { FocusRequester() }

    LaunchedEffect(mode) {
        if (mode != PlayerPopupMode.NONE) {
            delay(90L)
            if (mode == PlayerPopupMode.SHORTCUTS) {
                runCatching { popupShortcutsListFocusRequester.requestFocus() }
                    .onFailure { runCatching { popupCloseFocusRequester.requestFocus() } }
            } else {
                runCatching { popupCloseFocusRequester.requestFocus() }
            }
        }
    }

    AnimatedVisibility(
        visible = mode != PlayerPopupMode.NONE && !isLocked,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(200)),
        exit = ExitTransition.None
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                }
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isWideSheet) 560.dp else 460.dp)
                    .heightIn(max = 680.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { /* consume background taps inside sheet without stealing D-pad focus */ }
                    },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF14151A),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when (mode) {
                                    PlayerPopupMode.SPEED -> Icons.Default.Speed
                                    PlayerPopupMode.QUALITY -> Icons.Default.HighQuality
                                    PlayerPopupMode.AUDIO -> Icons.Default.Audiotrack
                                    PlayerPopupMode.SUBTITLES -> Icons.Default.Subtitles
                                    PlayerPopupMode.EPISODES -> Icons.Default.PlaylistPlay
                                    PlayerPopupMode.SHORTCUTS -> Icons.Default.Keyboard
                                    PlayerPopupMode.NONE -> Icons.Default.Tune
                                },
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = when (mode) {
                                    PlayerPopupMode.SPEED -> "Playback Speed"
                                    PlayerPopupMode.QUALITY -> "Video Quality & Server"
                                    PlayerPopupMode.AUDIO -> "Audio / Language"
                                    PlayerPopupMode.SUBTITLES -> "Subtitles / Captions"
                                    PlayerPopupMode.EPISODES -> "Seasons & Episodes"
                                    PlayerPopupMode.SHORTCUTS -> "Keyboard Shortcuts"
                                    PlayerPopupMode.NONE -> ""
                                },
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(36.dp)
                                .focusRequester(popupCloseFocusRequester)
                                .tvFocusTarget(
                                    label = "Close",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val sortedSeriesSeasons = remember(seriesContent?.seasons, accessibleSeasonNumbers) {
                        seriesContent?.seasons.orEmpty().sortedWith(
                            compareBy<SeasonItem> { season ->
                                val accessible = accessibleSeasonNumbers == null ||
                                    accessibleSeasonNumbers.contains(season.seasonNumber)
                                if (accessible) 0 else 1
                            }.thenBy { it.seasonNumber }
                        )
                    }
                    val defaultSeasonForPopup = currentSeasonNumber?.takeIf { sn ->
                        sortedSeriesSeasons.any {
                            it.seasonNumber == sn && (accessibleSeasonNumbers == null || accessibleSeasonNumbers.contains(sn))
                        }
                    } ?: sortedSeriesSeasons.firstOrNull {
                        accessibleSeasonNumbers == null || accessibleSeasonNumbers.contains(it.seasonNumber)
                    }?.seasonNumber ?: sortedSeriesSeasons.firstOrNull()?.seasonNumber ?: 1
                    var selectedSeasonNum by remember(mode, currentSeasonNumber, seriesContent?.id, accessibleSeasonNumbers) {
                        mutableIntStateOf(defaultSeasonForPopup)
                    }

                    val popupListState = rememberLazyListState()
                    LazyColumn(
                        state = popupListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .remoteStepScroll(
                                listState = popupListState,
                                stepDp = 160.dp,
                                isReadingPage = mode == PlayerPopupMode.SHORTCUTS,
                                focusRequester = if (mode == PlayerPopupMode.SHORTCUTS) popupShortcutsListFocusRequester else null
                            ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (mode) {
                            PlayerPopupMode.SPEED -> {
                                item {
                                    Surface(
                                        color = Emerald500.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
                                    ) {
                                        Text(
                                            text = "Tip: Press & hold anywhere on the video for instant 2.0x speed",
                                            color = Color(0xFFA7F3D0),
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                                items(PLAYER_SPEED_OPTIONS) { speed ->
                                    val selected = kotlin.math.abs(currentSpeed - speed) < 0.01f
                                    val label = if (speed == 1.0f) "1.0x (Normal)" else "${speed}x"
                                    OptionChoiceRow(
                                        title = label,
                                        subtitle = if (speed >= 2.0f) "Fast forward" else "",
                                        selected = selected,
                                        onClick = {
                                            onSelectSpeed(speed)
                                            onDismiss()
                                        }
                                    )
                                }
                            }

                            PlayerPopupMode.QUALITY -> {
                                if (isSwitchingQuality) {
                                    item {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = Emerald500,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Extracting selected quality…",
                                                color = Emerald500,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                if (qualityOptions.isNotEmpty()) {
                                    item {
                                        SectionHeaderLabel("AVAILABLE QUALITIES (PROGRESS SAVED)")
                                    }
                                    items(qualityOptions, key = { "${it.id}_${it.rawUrl}_${it.zipEntryName}" }) { opt ->
                                        val isChosen = opt.id == selectedLinkId ||
                                            (!opt.resolvedUrl.isNullOrBlank() && opt.resolvedUrl == activeUrl) ||
                                            opt.candidates.any { it.url == activeUrl }
                                        val effectiveSubtitle = if (opt.isDownloaded) {
                                            buildString {
                                                if (opt.sizeText.isNotBlank()) {
                                                    append(opt.sizeText)
                                                    append(" • ")
                                                }
                                                append(
                                                    if (opt.resolvedUrl.isNullOrBlank() && opt.zipFilePath.isNotBlank()) {
                                                        "Offline ZIP pack"
                                                    } else {
                                                        "Offline file"
                                                    }
                                                )
                                            }
                                        } else {
                                            opt.sizeText
                                        }
                                        OptionChoiceRow(
                                            title = opt.qualityName.ifBlank { opt.label },
                                            subtitle = effectiveSubtitle,
                                            badgeText = if (opt.isDownloaded) "DOWNLOADED" else null,
                                            selected = isChosen,
                                            onClick = { onSelectQualityOption(opt) }
                                        )
                                    }
                                }

                                if (candidates.size > 1) {
                                    item {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        SectionHeaderLabel("STREAM SERVERS")
                                    }
                                    items(candidates) { cand ->
                                        val isChosen = cand.url == activeUrl
                                        val lower = (cand.text + " " + cand.url).lowercase(Locale.ROOT)
                                        val label = when {
                                            lower.contains("pixeldrain") || lower.contains("pixelserver") -> "Server 1 (Pixeldrain)"
                                            lower.contains("fslv2") || lower.contains("fsl v2") -> "Server 2 (FSLv2)"
                                            lower.contains("fsl") || lower.contains("r2.cloudflarestorage") || lower.contains("r2.dev") -> "Server 3 (FSL)"
                                            cand.text.isNotBlank() -> cand.text
                                            else -> "Direct Stream"
                                        }
                                        OptionChoiceRow(
                                            title = label,
                                            subtitle = if (isChosen) "Currently playing" else "Switch server",
                                            selected = isChosen,
                                            onClick = { onSelectCandidate(cand) }
                                        )
                                    }
                                }

                                if (videoTrackOptions.size > 1) {
                                    item {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        SectionHeaderLabel("ADAPTIVE STREAM RESOLUTION")
                                    }
                                    item {
                                        OptionChoiceRow(
                                            title = "Auto (Recommended)",
                                            subtitle = "Adapts to network speed",
                                            selected = !hasAdaptiveVideoOverride,
                                            onClick = {
                                                onSelectVideoTrackAuto()
                                                onDismiss()
                                            }
                                        )
                                    }
                                    items(videoTrackOptions) { track ->
                                        OptionChoiceRow(
                                            title = track.label,
                                            subtitle = track.sublabel,
                                            selected = hasAdaptiveVideoOverride && track.isSelected,
                                            onClick = {
                                                onSelectVideoTrack(track)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }

                                if (qualityOptions.isEmpty() && candidates.size <= 1 && videoTrackOptions.size <= 1) {
                                    item {
                                        val singleRes = videoTrackOptions.firstOrNull()
                                        OptionChoiceRow(
                                            title = singleRes?.label ?: "Original Stream Quality",
                                            subtitle = singleRes?.sublabel?.ifBlank { "Single quality stream" }
                                                ?: "Only one quality link is available for this content",
                                            selected = true,
                                            onClick = onDismiss
                                        )
                                    }
                                }
                            }

                            PlayerPopupMode.AUDIO -> {
                                if (!isCastingRemote) {
                                    item {
                                        SectionHeaderLabel("DIALOGUE BOOSTER (VOICE & VOLUME)")
                                    }
                                    items(DialogueBoostMode.entries, key = { it.storageKey }) { boostMode ->
                                        OptionChoiceRow(
                                            title = boostMode.title,
                                            subtitle = boostMode.subtitle,
                                            badgeText = boostMode.badgeText,
                                            selected = dialogueBoostMode == boostMode,
                                            onClick = { onSelectDialogueBoostMode(boostMode) },
                                            modifier = Modifier.testTag("dialogue_boost_option_${boostMode.storageKey}")
                                        )
                                    }
                                    item {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        SectionHeaderLabel("AUDIO TRACKS / LANGUAGE")
                                    }
                                }
                                if (audioTrackOptions.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Audio tracks will appear once the stream loads, or this file uses a single default audio track.",
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 12.5.sp,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                } else {
                                    items(audioTrackOptions) { track ->
                                        OptionChoiceRow(
                                            title = track.label,
                                            subtitle = buildString {
                                                if (track.sublabel.isNotBlank()) append(track.sublabel)
                                                if (audioTrackOptions.size == 1) {
                                                    if (isNotEmpty()) append(" • ")
                                                    append("Only audio track in file")
                                                }
                                            },
                                            selected = track.isSelected,
                                            onClick = {
                                                onSelectAudioTrack(track)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }
                            }

                            PlayerPopupMode.SUBTITLES -> {
                                val anySelected = subtitleTrackOptions.any { it.isSelected }
                                item {
                                    OptionChoiceRow(
                                        title = "Off",
                                        subtitle = "Hide subtitles",
                                        selected = !anySelected,
                                        onClick = {
                                            onDisableSubtitles()
                                            onDismiss()
                                        }
                                    )
                                }
                                if (subtitleTrackOptions.isEmpty()) {
                                    item {
                                        Text(
                                            text = "No embedded subtitle tracks detected in this stream.",
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(vertical = 6.dp)
                                        )
                                    }
                                } else {
                                    items(subtitleTrackOptions) { track ->
                                        OptionChoiceRow(
                                            title = track.label,
                                            subtitle = track.sublabel,
                                            selected = track.isSelected,
                                            onClick = {
                                                onSelectSubtitleTrack(track)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }
                            }

                            PlayerPopupMode.EPISODES -> {
                                val seasons = sortedSeriesSeasons
                                if (seasons.isEmpty()) {
                                    item {
                                        Text(
                                            text = "No seasons or episodes found.",
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 12.5.sp,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                } else {
                                    val selectedSeason = seasons.firstOrNull { it.seasonNumber == selectedSeasonNum }
                                        ?: seasons.first()
                                    val isSeasonLocked = accessibleSeasonNumbers != null &&
                                        !accessibleSeasonNumbers.contains(selectedSeason.seasonNumber)

                                    item {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(bottom = 4.dp)
                                        ) {
                                            items(seasons, key = { it.seasonNumber }) { s ->
                                                val chosen = s.seasonNumber == selectedSeason.seasonNumber
                                                val locked = accessibleSeasonNumbers != null &&
                                                    !accessibleSeasonNumbers.contains(s.seasonNumber)
                                                Surface(
                                                    onClick = { selectedSeasonNum = s.seasonNumber },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = when {
                                                        chosen -> Emerald500
                                                        else -> Color.White.copy(alpha = 0.07f)
                                                    },
                                                    border = if (chosen) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                                    modifier = Modifier.tvFocusTarget(
                                                        label = "Season ${s.seasonNumber}",
                                                        category = "TAB",
                                                        shape = RoundedCornerShape(10.dp),
                                                        scaleOnFocus = 1.06f
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        if (locked) {
                                                            Icon(
                                                                imageVector = Icons.Default.Lock,
                                                                contentDescription = "Locked",
                                                                tint = if (chosen) Color.Black else Color(0xFFF59E0B),
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                        }
                                                        Text(
                                                            text = "Season ${s.seasonNumber}",
                                                            color = if (chosen) Color.Black else Color.White,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Black
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (isSeasonLocked) {
                                        item {
                                            Surface(
                                                color = Color(0xFFEF4444).copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "This season requires access. Return to the series page to unlock Season ${selectedSeason.seasonNumber}.",
                                                    color = Color(0xFFFCA5A5),
                                                    fontSize = 11.5.sp,
                                                    modifier = Modifier.padding(12.dp)
                                                )
                                            }
                                        }
                                    }

                                    val sortedEpisodes = selectedSeason.episodes.sortedBy { it.episodeNumber }
                                    items(
                                        sortedEpisodes,
                                        key = { "${selectedSeason.seasonNumber}_${it.episodeNumber}_${it.id}" }
                                    ) { ep ->
                                        val isCurrentPlaying = selectedSeason.seasonNumber == currentSeasonNumber &&
                                            ep.episodeNumber == currentEpisodeNumber
                                        val hasPlayableLink = ep.links.any { !it.isSample && com.moviznow.app.data.util.CatalogLinkSanitizer.hasPlayableLink(it) }
                                        val epKey = seriesContent?.id?.let {
                                            PlaybackProgressStore.episodeKey(it, selectedSeason.seasonNumber, ep.episodeNumber)
                                        }.orEmpty()
                                        val savedProg = remember(epKey, mode) {
                                            if (epKey.isNotBlank()) PlaybackProgressStore.getProgress(context, epKey) else null
                                        }
                                        PlayerEpisodeChoiceCard(
                                            seasonNumber = selectedSeason.seasonNumber,
                                            episode = ep,
                                            isPlaying = isCurrentPlaying,
                                            enabled = !isSeasonLocked && hasPlayableLink,
                                            isLocked = isSeasonLocked,
                                            savedProgress = savedProg,
                                            onClick = {
                                                onSelectEpisode(selectedSeason, ep)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }
                            }

                            PlayerPopupMode.SHORTCUTS -> {
                                item { SectionHeaderLabel("PLAYBACK (UNIVERSAL STANDARD)") }
                                item { ShortcutKeyRow(keys = listOf("K", "Space"), action = "Play / Pause") }
                                item { ShortcutKeyRow(keys = listOf("J", "←"), action = "Rewind 10 seconds") }
                                item { ShortcutKeyRow(keys = listOf("L", "→"), action = "Forward 10 seconds") }
                                item { ShortcutKeyRow(keys = listOf("0 – 9"), action = "Jump to 0% – 90% of video") }
                                item { ShortcutKeyRow(keys = listOf("Home"), action = "Start over (0:00)") }
                                item { ShortcutKeyRow(keys = listOf("[", "]"), action = "Decrease / Increase playback speed") }
                                item { ShortcutKeyRow(keys = listOf("N"), action = "Play next episode (series)") }

                                item { Spacer(modifier = Modifier.height(4.dp)) }
                                item { SectionHeaderLabel("AUDIO & DISPLAY") }
                                item { ShortcutKeyRow(keys = listOf("M"), action = "Mute / Unmute audio") }
                                item { ShortcutKeyRow(keys = listOf("V"), action = "Cycle Dialogue Booster (Off / Clear / High)") }
                                item { ShortcutKeyRow(keys = listOf("↑ / ↓", "+ / -"), action = "Volume Up / Down") }
                                item { ShortcutKeyRow(keys = listOf("C"), action = "Toggle Subtitles / Captions") }
                                item { ShortcutKeyRow(keys = listOf("F"), action = "Cycle Aspect Ratio (Fit / Zoom / Stretch)") }
                                item { ShortcutKeyRow(keys = listOf("I"), action = "Picture-in-Picture (Miniplayer)") }
                                item { ShortcutKeyRow(keys = listOf("R"), action = "Rotate Screen (Portrait / Landscape)") }

                                item { Spacer(modifier = Modifier.height(4.dp)) }
                                item { SectionHeaderLabel("MENUS & NAVIGATION") }
                                item { ShortcutKeyRow(keys = listOf("S"), action = "Playback Speed menu") }
                                item { ShortcutKeyRow(keys = listOf("Q"), action = "Quality & Server menu") }
                                item { ShortcutKeyRow(keys = listOf("A"), action = "Audio / Language tracks") }
                                item { ShortcutKeyRow(keys = listOf("Shift + C"), action = "Subtitles track picker") }
                                item { ShortcutKeyRow(keys = listOf("E"), action = "Seasons & Episodes list") }
                                item { ShortcutKeyRow(keys = listOf("?", "H"), action = "Show / Hide keyboard shortcuts") }
                                item { ShortcutKeyRow(keys = listOf("Esc"), action = "Close menu or exit player") }
                            }

                            PlayerPopupMode.NONE -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerEpisodeChoiceCard(
    seasonNumber: Int,
    episode: EpisodeItem,
    isPlaying: Boolean,
    enabled: Boolean,
    isLocked: Boolean,
    savedProgress: com.moviznow.app.data.util.SavedPlaybackProgress?,
    onClick: () -> Unit
) {
    val sTag = seasonNumber.toString().padStart(2, '0')
    val eTag = episode.episodeNumber.toString().padStart(2, '0')
    val cleanTitle = episode.title.trim().let { raw ->
        if (raw.isBlank() || ContentFormatters.isGenericEpisodeTitle(raw)) {
            "Episode ${episode.episodeNumber}"
        } else {
            raw
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.tvFocusTarget(
                        label = cleanTitle,
                        category = "BUTTON",
                        shape = RoundedCornerShape(14.dp),
                        scaleOnFocus = 1.02f
                    )
                } else Modifier
            )
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    isPlaying -> Emerald500.copy(alpha = 0.16f)
                    enabled -> Color.White.copy(alpha = 0.055f)
                    else -> Color.White.copy(alpha = 0.025f)
                }
            )
            .border(
                width = 1.dp,
                color = if (isPlaying) Emerald500.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.09f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = if (isPlaying) Emerald500 else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(7.dp)
            ) {
                Text(
                    text = "S${sTag}E${eTag}",
                    color = if (isPlaying) Color.Black else Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                )
            }

            Text(
                text = cleanTitle,
                color = when {
                    isPlaying -> Emerald500
                    enabled -> Color.White
                    else -> Color(0xFF71717A)
                },
                fontSize = 13.sp,
                fontWeight = if (isPlaying) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (episode.duration.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = Color(0xFFA1A1AA),
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = episode.duration.trim(),
                        color = Color(0xFFD4D4D8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (isPlaying) {
                Surface(
                    color = Emerald500.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "Playing",
                        color = Emerald500,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else if (isLocked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Locked",
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(14.dp)
                )
            } else if (!enabled) {
                Text(
                    text = "Unavailable",
                    color = Color(0xFF71717A),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (episode.description.isNotBlank()) {
            Text(
                text = episode.description.trim(),
                color = if (enabled) Color(0xFFA1A1AA) else Color(0xFF71717A),
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (savedProgress != null && savedProgress.durationMs > 0L) {
            val frac = (savedProgress.positionMs.toFloat() / savedProgress.durationMs.toFloat()).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LinearProgressIndicator(
                    progress = { frac },
                    color = Emerald500,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
                Text(
                    text = "Resume ${PlaybackProgressStore.formatDurationMs(savedProgress.positionMs)}",
                    color = Emerald500,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SectionHeaderLabel(text: String) {
    Text(
        text = text,
        color = Color(0xFF9CA3AF),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
    )
}

@Composable
private fun ShortcutKeyRow(
    keys: List<String>,
    action: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.045f))
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = action,
            color = Color(0xFFE4E4E7),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            keys.forEach { keyLabel ->
                Surface(
                    color = Emerald500.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = keyLabel,
                        color = Color(0xFF6EE7B7),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionChoiceRow(
    title: String,
    subtitle: String,
    badgeText: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .tvFocusTarget(
                label = title,
                category = "BUTTON",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.02f
            )
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) Emerald500.copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.05f)
            )
            .border(
                1.dp,
                if (selected) Emerald500.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    color = if (selected) Emerald500 else Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        color = Emerald500.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(0.75.dp, Emerald500.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = badgeText,
                            color = Color(0xFF6EE7B7),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color(0xFFA1A1AA),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = Emerald500,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
