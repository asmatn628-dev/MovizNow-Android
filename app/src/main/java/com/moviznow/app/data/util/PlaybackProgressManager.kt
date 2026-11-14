package com.moviznow.app.data.util

import android.content.Context
import android.content.SharedPreferences

object PlaybackProgressManager {

    private const val PREFS_NAME = "moviznow_playback_progress"
    private const val PREF_QUALITY_KEY = "moviznow_preferred_quality"
    private const val PREF_SPEED_KEY = "moviznow_playback_speed"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getPlaybackProgressKey(
        contentId: String,
        season: Int? = null,
        episode: Int? = null
    ): String {
        val cleanId = contentId.split("_link_")[0]
        return when {
            season != null && episode != null -> "moviznow_progress_${cleanId}_s${season}_e${episode}"
            season != null -> "moviznow_progress_${cleanId}_s${season}"
            else -> "moviznow_progress_${cleanId}"
        }
    }

    fun getSavedProgress(context: Context, key: String): Long {
        return try {
            getPrefs(context).getLong(key, 0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun saveProgress(context: Context, key: String, seconds: Long) {
        if (seconds <= 2) return
        try {
            getPrefs(context).edit().putLong(key, seconds).apply()
        } catch (_: Exception) {}
    }

    fun extractQualityLabel(name: String?): String {
        if (name.isNullOrBlank()) return "HD"
        val trimmed = name.trim()

        val match = Regex("""\b(480p[\s._\-–—]*\[?\(?hevc\)?\]?|480p|720p[\s._\-–—]*\[?\(?hevc\)?\]?|720p|1080p[\s._\-–—]*\[?\(?hevc\)?\]?|1080p|2160p[\s._\-–—]*\[?\(?hevc\)?\]?|2160p|4k[\s._\-–—]*\[?\(?hevc\)?\]?|4k|hevc)\b""", RegexOption.IGNORE_CASE)
            .find(trimmed)

        if (match != null) {
            return match.value
                .uppercase()
                .replace(Regex("""[()\[\]\-_]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        val lower = trimmed.lowercase()
        val isHevc = lower.contains("hevc") || lower.contains("x265") || lower.contains("h265")
        return when {
            lower.contains("480") -> if (isHevc) "480P HEVC" else "480P"
            lower.contains("720") -> if (isHevc) "720P HEVC" else "720P"
            lower.contains("1080") -> if (isHevc) "1080P HEVC" else "1080P"
            lower.contains("2160") || lower.contains("4k") -> if (isHevc) "4K HEVC" else "4K"
            isHevc -> "HEVC"
            trimmed.length > 10 -> "${trimmed.take(8)}..."
            else -> trimmed
        }
    }

    fun getPreferredQuality(context: Context): String {
        return try {
            getPrefs(context).getString(PREF_QUALITY_KEY, "720p") ?: "720p"
        } catch (_: Exception) {
            "720p"
        }
    }

    fun setPreferredQuality(context: Context, quality: String) {
        if (quality.isBlank()) return
        try {
            getPrefs(context).edit().putString(PREF_QUALITY_KEY, quality.trim().lowercase()).apply()
        } catch (_: Exception) {}
    }

    fun getPreferredPlaybackSpeed(context: Context): Float {
        return try {
            getPrefs(context).getFloat(PREF_SPEED_KEY, 1.0f)
        } catch (_: Exception) {
            1.0f
        }
    }

    fun setPreferredPlaybackSpeed(context: Context, speed: Float) {
        try {
            getPrefs(context).edit().putFloat(PREF_SPEED_KEY, speed).apply()
        } catch (_: Exception) {}
    }
}
