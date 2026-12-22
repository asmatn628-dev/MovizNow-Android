package com.moviznow.app.data.util

import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object PosterUrlUtils {
    const val R2_POSTER_SENTINEL = "r2"
    const val R2_PUBLIC_BASE_URL = "https://app-moviznow.asmatullah9327.workers.dev"
    const val R2_POSTER_PREFIX = "posters"

    private val SAFE_CONTENT_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$")
    private val NON_TOKEN_REGEX = Regex("[^A-Za-z0-9._-]")

    fun isR2PosterSentinel(value: String?): Boolean {
        return value?.trim()?.equals(R2_POSTER_SENTINEL, ignoreCase = true) == true
    }

    fun sanitizeContentId(rawId: String?): String? {
        val clean = rawId?.trim().orEmpty()
        if (clean.isEmpty() || clean.contains("..") || clean.contains('/') || clean.contains('\\')) {
            return null
        }
        return if (SAFE_CONTENT_ID_REGEX.matches(clean)) clean else null
    }

    private fun parseVersionToken(updatedAt: String?): String {
        val raw = updatedAt?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val ms = fmt.parse(raw)?.time
                if (ms != null && ms > 0L) return ms.toString()
            } catch (_: Exception) {
            }
        }
        return raw.replace(NON_TOKEN_REGEX, "").take(32)
    }

    fun buildR2PosterUrl(contentId: String?, updatedAt: String? = null): String {
        val safeId = sanitizeContentId(contentId) ?: return ""
        val encodedId = URLEncoder.encode(safeId, "UTF-8").replace("+", "%20")
        val base = "$R2_PUBLIC_BASE_URL/$R2_POSTER_PREFIX/$encodedId.jpg"
        val versionToken = parseVersionToken(updatedAt)
        return if (versionToken.isNotEmpty()) {
            "$base?v=${URLEncoder.encode(versionToken, "UTF-8")}"
        } else {
            base
        }
    }

    fun resolvePosterUrl(posterUrl: String?, contentId: String?, updatedAt: String? = null): String {
        val trimmed = posterUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return if (isR2PosterSentinel(trimmed)) {
            buildR2PosterUrl(contentId, updatedAt)
        } else {
            trimmed
        }
    }
}
