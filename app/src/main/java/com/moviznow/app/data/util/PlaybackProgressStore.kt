package com.moviznow.app.data.util

import android.content.Context
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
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

    fun savePreferredQuality(
        context: Context,
        contentId: String,
        qualityName: String,
        linkId: String = ""
    ) {
        val cleanId = contentId.trim()
        val cleanQual = ContentFormatters.resolvePlaybackQuality(qualityName).ifBlank { qualityName.trim() }
        if (cleanId.isBlank() || cleanQual.isBlank()) return
        val obj = JSONObject().apply {
            put("q", cleanQual)
            put("id", linkId.trim())
            put("at", System.currentTimeMillis())
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$QUALITY_PREFIX$cleanId", obj.toString())
            .apply()
    }

    fun getPreferredQuality(context: Context, contentId: String): SavedQualityPref? {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return null
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("$QUALITY_PREFIX$cleanId", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val q = obj.optString("q", "").trim()
            if (q.isBlank()) return null
            SavedQualityPref(
                qualityName = q,
                linkId = obj.optString("id", "").trim(),
                updatedAtMs = obj.optLong("at", 0L)
            )
        } catch (_: Exception) {
            null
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
     * Picks the link matching the user's last played quality for [contentId].
     * If that exact quality or link ID is missing, falls back to matching resolution (e.g. 720p),
     * then to the first available playable link.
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

        // 1. Exact link ID match (if quality still roughly matches or same item)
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
        if (targetRes.isNotBlank()) {
            valid.firstOrNull { lk ->
                extractResolutionTag(lk.name).equals(targetRes, ignoreCase = true)
            }?.let { return it }
        }

        // 4. Graceful fallback when last played quality is missing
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
