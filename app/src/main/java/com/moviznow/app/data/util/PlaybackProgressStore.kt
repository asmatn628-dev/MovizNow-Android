package com.moviznow.app.data.util

import android.content.Context
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.player.DialogueBoostMode
import org.json.JSONObject
import java.util.Locale

data class SavedPlaybackProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

data class SavedQualityPref(
    val qualityName: String,
    val linkId: String,
    val updatedAtMs: Long
)

data class SavedSeriesEpisode(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val updatedAtMs: Long
)

/**
 * Persists playback timestamps keyed strictly by content identity (movie ID or series episode identity),
 * never by stream URL or quality, so switching qualities or reopening later resumes seamlessly.
 */
object PlaybackProgressStore {

    private const val PREFS_NAME = "moviznow_playback_progress"
    private const val KEY_PREFIX = "pos_"
    private const val MIN_RESUME_MS = 3_000L
    private const val COMPLETION_TAIL_MS = 12_000L

    private val _seriesEpisodeRevision = kotlinx.coroutines.flow.MutableStateFlow(0)
    val seriesEpisodeRevision: kotlinx.coroutines.flow.StateFlow<Int> = _seriesEpisodeRevision

    private val _progressRevision = kotlinx.coroutines.flow.MutableStateFlow(0)
    val progressRevision: kotlinx.coroutines.flow.StateFlow<Int> = _progressRevision

    fun movieKey(contentId: String): String =
        "movie_${contentId.trim()}"

    fun episodeKey(contentId: String, seasonNumber: Int, episodeNumber: Int): String =
        "ep_${contentId.trim()}_s${seasonNumber}_e${episodeNumber}"

    fun seasonPackKey(contentId: String, seasonNumber: Int): String =
        "pack_${contentId.trim()}_s${seasonNumber}"

    fun fallbackTitleKey(title: String): String =
        "title_${title.trim().lowercase(Locale.ROOT)}"

    fun downloadedKey(
        explicitContentKey: String = "",
        contentId: String = "",
        filePath: String = "",
        title: String = "",
        subtitle: String = ""
    ): String {
        val cleanExplicit = explicitContentKey.trim()
        if (cleanExplicit.isNotBlank()) return cleanExplicit

        val cleanContentId = contentId.trim()
        val combinedText = "$title $subtitle"
        if (cleanContentId.isNotBlank()) {
            val epMatch = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,3})\b""").find(combinedText)
            if (epMatch != null) {
                val sNum = epMatch.groupValues[1].toIntOrNull()
                val eNum = epMatch.groupValues[2].toIntOrNull()
                if (sNum != null && eNum != null) {
                    return episodeKey(cleanContentId, sNum, eNum)
                }
            }
            if (combinedText.contains("trailer", ignoreCase = true) || combinedText.contains("sample", ignoreCase = true)) {
                return "sample_$cleanContentId"
            }
            val seasonMatch = Regex("""(?i)\bSeason\s*(\d{1,2})\b""").find(combinedText)
            if (seasonMatch != null && (combinedText.contains("pack", true) || combinedText.contains("mkv", true))) {
                val sNum = seasonMatch.groupValues[1].toIntOrNull()
                if (sNum != null) return seasonPackKey(cleanContentId, sNum)
            }
            if (!combinedText.contains("episode", ignoreCase = true) && !combinedText.contains("season", ignoreCase = true)) {
                return movieKey(cleanContentId)
            }
        }

        val cleanPath = filePath.trim()
        return if (cleanPath.isNotBlank()) {
            "dl_${cleanPath.lowercase(Locale.ROOT)}"
        } else {
            fallbackTitleKey(title)
        }
    }

    fun saveProgress(
        context: Context,
        contentKey: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (contentKey.isBlank()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(0L)

        // If user finished watching (>= 97% or within last 12s of >= 1min video), reset to 0 so next play starts fresh
        val isCompleted = safeDur > 60_000L && (
            safePos >= safeDur - COMPLETION_TAIL_MS ||
                safePos.toDouble() / safeDur.toDouble() >= 0.97
        )

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedPos = if (isCompleted) 0L else safePos
        if (storedPos < MIN_RESUME_MS && isCompleted) {
            prefs.edit().remove("$KEY_PREFIX$contentKey").apply()
            _progressRevision.value += 1
            return
        }

        val obj = JSONObject().apply {
            put("pos", storedPos)
            put("dur", safeDur)
            put("at", System.currentTimeMillis())
        }
        prefs.edit().putString("$KEY_PREFIX$contentKey", obj.toString()).apply()
        _progressRevision.value += 1
    }

    fun getProgress(context: Context, contentKey: String): SavedPlaybackProgress? {
        if (contentKey.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("$KEY_PREFIX$contentKey", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val pos = obj.optLong("pos", 0L).coerceAtLeast(0L)
            val dur = obj.optLong("dur", 0L).coerceAtLeast(0L)
            val at = obj.optLong("at", 0L)
            if (pos < MIN_RESUME_MS) return null
            if (dur > 60_000L && pos >= dur - COMPLETION_TAIL_MS) return null
            SavedPlaybackProgress(positionMs = pos, durationMs = dur, updatedAtMs = at)
        } catch (_: Exception) {
            null
        }
    }

    fun clearProgress(context: Context, contentKey: String) {
        if (contentKey.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_PREFIX$contentKey")
            .apply()
        _progressRevision.value += 1
    }


    fun formatDurationMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    // -------------------------------------------------------------------------
    // Preferred Quality Memory (per content ID) + Graceful Fallback Matching
    // -------------------------------------------------------------------------

    private const val QUALITY_PREFIX = "qual_"
    private const val EPISODE_PREFIX = "last_ep_"
    private const val KEY_PLAYER_SHOW_REMAINING_TIME = "player_show_remaining_time"
    private const val KEY_GLOBAL_QUALITY_NAME = "global_preferred_quality_name"
    private const val KEY_GLOBAL_QUALITY_LINK_ID = "global_preferred_quality_link_id"
    private const val KEY_GLOBAL_QUALITY_AT = "global_preferred_quality_at"
    private const val KEY_GLOBAL_AUDIO_LANG = "global_preferred_audio_lang"
    private const val KEY_GLOBAL_SUBTITLES_ENABLED = "global_subtitles_enabled"
    private const val KEY_GLOBAL_SUBTITLE_LANG = "global_preferred_subtitle_lang"
    private const val KEY_GLOBAL_PLAYBACK_SPEED = "global_preferred_playback_speed"
    private const val KEY_GLOBAL_DIALOGUE_BOOST = "global_dialogue_boost_mode"

    private val LANG_NORMALIZE_MAP = mapOf(
        "eng" to "en", "en" to "en", "english" to "en",
        "hin" to "hi", "hi" to "hi", "hindi" to "hi",
        "urd" to "ur", "ur" to "ur", "urdu" to "ur",
        "tam" to "ta", "ta" to "ta", "tamil" to "ta",
        "tel" to "te", "te" to "te", "telugu" to "te",
        "mal" to "ml", "ml" to "ml", "malayalam" to "ml",
        "kan" to "kn", "kn" to "kn", "kannada" to "kn",
        "ben" to "bn", "bn" to "bn", "bengali" to "bn",
        "mar" to "mr", "mr" to "mr", "marathi" to "mr",
        "guj" to "gu", "gu" to "gu", "gujarati" to "gu",
        "pan" to "pa", "pa" to "pa", "punjabi" to "pa",
        "spa" to "es", "es" to "es", "spanish" to "es",
        "fre" to "fr", "fra" to "fr", "fr" to "fr", "french" to "fr",
        "ger" to "de", "deu" to "de", "de" to "de", "german" to "de",
        "ita" to "it", "it" to "it", "italian" to "it",
        "ara" to "ar", "ar" to "ar", "arabic" to "ar",
        "rus" to "ru", "ru" to "ru", "russian" to "ru",
        "por" to "pt", "pob" to "pt", "pt" to "pt", "portuguese" to "pt",
        "tur" to "tr", "tr" to "tr", "turkish" to "tr",
        "kor" to "ko", "ko" to "ko", "korean" to "ko",
        "jpn" to "ja", "ja" to "ja", "japanese" to "ja",
        "chi" to "zh", "zho" to "zh", "zh" to "zh", "chinese" to "zh",
        "ind" to "id", "id" to "id", "indonesian" to "id",
        "per" to "fa", "fas" to "fa", "fa" to "fa", "persian" to "fa",
        "tha" to "th", "th" to "th", "thai" to "th",
        "vie" to "vi", "vi" to "vi", "vietnamese" to "vi",
        "pol" to "pl", "pl" to "pl", "polish" to "pl",
        "dut" to "nl", "nld" to "nl", "nl" to "nl", "dutch" to "nl",
        "ukr" to "uk", "uk" to "uk", "ukrainian" to "uk"
    )

    fun normalizeLanguageKey(raw: String?): String {
        val cleaned = raw.orEmpty()
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), " ")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        if (cleaned.isBlank() ||
            cleaned == "und" ||
            cleaned == "unknown" ||
            cleaned == "none" ||
            cleaned == "default"
        ) {
            return ""
        }
        val tokens = cleaned.split(Regex("""\s+""")).filter { it.isNotBlank() }
        for (token in tokens) {
            LANG_NORMALIZE_MAP[token]?.let { return it }
        }
        return tokens.firstOrNull().orEmpty()
    }

    fun getPlayerShowRemainingTime(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PLAYER_SHOW_REMAINING_TIME, false)
    }

    fun setPlayerShowRemainingTime(context: Context, showRemainingTime: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PLAYER_SHOW_REMAINING_TIME, showRemainingTime)
            .apply()
    }

    fun savePreferredAudioLanguage(context: Context, language: String) {
        val norm = normalizeLanguageKey(language).ifBlank { language.trim().lowercase(Locale.ROOT) }
        if (norm.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOBAL_AUDIO_LANG, norm)
            .apply()
    }

    fun getPreferredAudioLanguage(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GLOBAL_AUDIO_LANG, "")
            .orEmpty()
            .trim()
    }

    fun setSubtitlesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_GLOBAL_SUBTITLES_ENABLED, enabled)
            .apply()
    }

    fun getSubtitlesEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_GLOBAL_SUBTITLES_ENABLED, false)
    }

    fun savePreferredSubtitleLanguage(context: Context, language: String) {
        val norm = normalizeLanguageKey(language).ifBlank { language.trim().lowercase(Locale.ROOT) }
        if (norm.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOBAL_SUBTITLE_LANG, norm)
            .apply()
    }

    fun getPreferredSubtitleLanguage(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GLOBAL_SUBTITLE_LANG, "")
            .orEmpty()
            .trim()
    }

    fun savePreferredPlaybackSpeed(context: Context, speed: Float) {
        if (speed !in 0.25f..4.0f) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_GLOBAL_PLAYBACK_SPEED, speed)
            .apply()
    }

    fun getPreferredPlaybackSpeed(context: Context): Float {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_GLOBAL_PLAYBACK_SPEED, 1.0f)
        return if (raw in 0.25f..4.0f) raw else 1.0f
    }

    fun getDialogueBoostMode(context: Context): DialogueBoostMode {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GLOBAL_DIALOGUE_BOOST, DialogueBoostMode.OFF.storageKey)
        return DialogueBoostMode.fromStorageKey(raw)
    }

    fun setDialogueBoostMode(context: Context, mode: DialogueBoostMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOBAL_DIALOGUE_BOOST, mode.storageKey)
            .apply()
    }

    fun savePreferredQuality(
        context: Context,
        contentId: String,
        qualityName: String,
        linkId: String = ""
    ) {
        val cleanId = contentId.trim()
        val cleanQual = ContentFormatters.resolvePlaybackQuality(qualityName).ifBlank { qualityName.trim() }
        if (cleanQual.isBlank()) return
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString(KEY_GLOBAL_QUALITY_NAME, cleanQual)
            .putString(KEY_GLOBAL_QUALITY_LINK_ID, linkId.trim())
            .putLong(KEY_GLOBAL_QUALITY_AT, now)
        if (cleanId.isNotBlank()) {
            val obj = JSONObject().apply {
                put("q", cleanQual)
                put("id", linkId.trim())
                put("at", now)
            }
            editor.putString("$QUALITY_PREFIX$cleanId", obj.toString())
        }
        editor.apply()
    }

    fun getGlobalPreferredQuality(context: Context): SavedQualityPref? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val q = prefs.getString(KEY_GLOBAL_QUALITY_NAME, "").orEmpty().trim()
        if (q.isBlank()) return null
        return SavedQualityPref(
            qualityName = q,
            linkId = prefs.getString(KEY_GLOBAL_QUALITY_LINK_ID, "").orEmpty().trim(),
            updatedAtMs = prefs.getLong(KEY_GLOBAL_QUALITY_AT, 0L)
        )
    }

    fun getPreferredQuality(context: Context, contentId: String): SavedQualityPref? {
        val cleanId = contentId.trim()
        val globalPref = getGlobalPreferredQuality(context)
        val perContentPref = if (cleanId.isNotBlank()) {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString("$QUALITY_PREFIX$cleanId", null)
            if (raw != null) {
                try {
                    val obj = JSONObject(raw)
                    val q = obj.optString("q", "").trim()
                    if (q.isNotBlank()) {
                        SavedQualityPref(
                            qualityName = q,
                            linkId = obj.optString("id", "").trim(),
                            updatedAtMs = obj.optLong("at", 0L)
                        )
                    } else null
                } catch (_: Exception) {
                    null
                }
            } else null
        } else null

        return when {
            globalPref != null && perContentPref != null -> {
                if (globalPref.updatedAtMs > perContentPref.updatedAtMs) globalPref else perContentPref
            }
            globalPref != null -> globalPref
            else -> perContentPref
        }
    }

    private fun extractResolutionTag(qualityText: String): String {
        val lower = qualityText.lowercase(Locale.ROOT)
        return when {
            lower.contains("2160") || lower.contains("4k") -> "2160p"
            lower.contains("1440") || lower.contains("2k") -> "1440p"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("540") -> "540p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            else -> ""
        }
    }

    /**
     * Picks the link matching the user's preferred quality across the app (or per contentId).
     * Matches exact resolution tier (and HEVC preference if saved), else best adjacent resolution.
     */
    fun pickBestLinkForQuality(
        context: Context,
        contentId: String,
        links: List<StreamLink>,
        defaultContentQuality: String = ""
    ): StreamLink? {
        val valid = links.filter { !it.isSample && it.id != "sample" && it.url.isNotBlank() }
        if (valid.isEmpty()) return null
        val saved = getPreferredQuality(context, contentId) ?: return valid.first()

        // 1. Exact link ID match (same item)
        if (saved.linkId.isNotBlank()) {
            valid.firstOrNull { it.id == saved.linkId }?.let { return it }
        }

        val savedNorm = ContentFormatters.resolvePlaybackQuality(saved.qualityName, defaultContentQuality)
            .ifBlank { saved.qualityName }

        // 2. Exact quality string match (case-insensitive)
        valid.firstOrNull { lk ->
            val q = ContentFormatters.resolvePlaybackQuality(lk.name, defaultContentQuality)
            q.equals(savedNorm, ignoreCase = true) || lk.name.trim().equals(saved.qualityName, ignoreCase = true)
        }?.let { return it }

        // 3. Resolution tier match (e.g. "720p HEVC" -> "720p WEB-DL")
        val targetRes = extractResolutionTag(savedNorm)
        val prefersHevc = savedNorm.contains("hevc", ignoreCase = true) || savedNorm.contains("x265", ignoreCase = true)
        if (targetRes.isNotBlank()) {
            val sameRes = valid.filter { lk ->
                extractResolutionTag(lk.name).equals(targetRes, ignoreCase = true)
            }
            if (sameRes.isNotEmpty()) {
                val hevcMatch = if (prefersHevc) {
                    sameRes.firstOrNull { it.name.contains("hevc", ignoreCase = true) || it.name.contains("x265", ignoreCase = true) }
                } else {
                    sameRes.firstOrNull { !it.name.contains("hevc", ignoreCase = true) && !it.name.contains("x265", ignoreCase = true) }
                }
                return hevcMatch ?: sameRes.first()
            }
        }

        // 4. Graceful fallback when preferred quality is missing
        return valid.first()
    }

    // -------------------------------------------------------------------------
    // Series Last Played Episode Memory + Continuous Next-Episode Resolution
    // -------------------------------------------------------------------------

    fun saveLastSeriesEpisode(
        context: Context,
        contentId: String,
        seasonNumber: Int,
        episodeNumber: Int
    ) {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return
        val obj = JSONObject().apply {
            put("s", seasonNumber)
            put("e", episodeNumber)
            put("at", System.currentTimeMillis())
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$EPISODE_PREFIX$cleanId", obj.toString())
            .apply()
        _seriesEpisodeRevision.value += 1
    }

    fun getLastSeriesEpisode(context: Context, contentId: String): SavedSeriesEpisode? {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return null
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("$EPISODE_PREFIX$cleanId", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val s = obj.optInt("s", -1)
            val e = obj.optInt("e", -1)
            if (s < 0 || e < 0) return null
            SavedSeriesEpisode(
                seasonNumber = s,
                episodeNumber = e,
                updatedAtMs = obj.optLong("at", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun resolveStartEpisodeForSeries(
        context: Context,
        content: ContentItem,
        isSeasonAccessible: (SeasonItem) -> Boolean = { true }
    ): Pair<SeasonItem, EpisodeItem>? {
        val accessibleSeasons = content.seasons
            .filter { isSeasonAccessible(it) }
            .sortedBy { it.seasonNumber }

        val saved = getLastSeriesEpisode(context, content.id)
        if (saved != null) {
            val matchedSeason = accessibleSeasons.firstOrNull { it.seasonNumber == saved.seasonNumber }
            val matchedEpisode = matchedSeason?.episodes?.firstOrNull { ep ->
                ep.episodeNumber == saved.episodeNumber && ep.links.any { !it.isSample && it.url.isNotBlank() }
            }
            if (matchedSeason != null && matchedEpisode != null) {
                return matchedSeason to matchedEpisode
            }
        }

        for (season in accessibleSeasons) {
            val firstPlayable = season.episodes
                .sortedBy { it.episodeNumber }
                .firstOrNull { ep -> ep.links.any { !it.isSample && it.url.isNotBlank() } }
            if (firstPlayable != null) {
                return season to firstPlayable
            }
        }
        return null
    }

    fun resolveNextEpisode(
        content: ContentItem,
        currentSeasonNumber: Int,
        currentEpisodeNumber: Int,
        accessibleSeasonNumbers: Set<Int>? = null
    ): Pair<SeasonItem, EpisodeItem>? {
        val seasons = content.seasons
            .filter { accessibleSeasonNumbers == null || accessibleSeasonNumbers.contains(it.seasonNumber) }
            .sortedBy { it.seasonNumber }

        val curSeason = seasons.firstOrNull { it.seasonNumber == currentSeasonNumber }
        if (curSeason != null) {
            val nextInSameSeason = curSeason.episodes
                .sortedBy { it.episodeNumber }
                .firstOrNull { ep ->
                    ep.episodeNumber > currentEpisodeNumber &&
                        ep.links.any { !it.isSample && it.url.isNotBlank() }
                }
            if (nextInSameSeason != null) {
                return curSeason to nextInSameSeason
            }
        }

        val laterSeasons = seasons.filter { it.seasonNumber > currentSeasonNumber }
        for (nextSeason in laterSeasons) {
            val firstEp = nextSeason.episodes
                .sortedBy { it.episodeNumber }
                .firstOrNull { ep -> ep.links.any { !it.isSample && it.url.isNotBlank() } }
            if (firstEp != null) {
                return nextSeason to firstEp
            }
        }
        return null
    }
}
