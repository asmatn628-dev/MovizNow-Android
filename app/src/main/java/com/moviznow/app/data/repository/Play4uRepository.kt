package com.moviznow.app.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Checks whether a movie or series IMDb ID (`tt...`) is streamable on play4u.org.
 */
object Play4uRepository {

    private const val BASE_URL = "https://play4u.org/"
    private const val POSITIVE_TTL_MS = 15 * 60 * 1000L
    private const val NEGATIVE_TTL_MS = 2 * 60 * 1000L

    private data class CacheEntry(
        val available: Boolean,
        val timestampMs: Long
    )

    private val availabilityCache = ConcurrentHashMap<String, CacheEntry>()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val imdbRegex = Regex("""tt\d+""", RegexOption.IGNORE_CASE)

    fun extractImdbId(imdbId: String?, imdbUrl: String?): String? {
        val fromId = imdbId?.trim()?.let { imdbRegex.find(it)?.value?.lowercase() }
        if (!fromId.isNullOrBlank()) return fromId
        return imdbUrl?.trim()?.let { imdbRegex.find(it)?.value?.lowercase() }
    }

    fun buildPlayerUrl(imdbId: String): String {
        val clean = extractImdbId(imdbId, null) ?: imdbId.trim()
        return "$BASE_URL$clean"
    }

    fun getCachedAvailability(imdbIdOrUrl: String?): String? {
        val cleanId = extractImdbId(imdbIdOrUrl, imdbIdOrUrl) ?: return null
        val cached = availabilityCache[cleanId] ?: return null
        val now = System.currentTimeMillis()
        val ttl = if (cached.available) POSITIVE_TTL_MS else NEGATIVE_TTL_MS
        return if (now - cached.timestampMs < ttl && cached.available) {
            buildPlayerUrl(cleanId)
        } else {
            null
        }
    }

    suspend fun checkAvailability(imdbIdOrUrl: String): String? = withContext(Dispatchers.IO) {
        val cleanId = extractImdbId(imdbIdOrUrl, imdbIdOrUrl) ?: return@withContext null
        val targetUrl = buildPlayerUrl(cleanId)

        val now = System.currentTimeMillis()
        availabilityCache[cleanId]?.let { cached ->
            val ttl = if (cached.available) POSITIVE_TTL_MS else NEGATIVE_TTL_MS
            if (now - cached.timestampMs < ttl) {
                return@withContext if (cached.available) targetUrl else null
            }
        }

        val isAvailable = try {
            val request = Request.Builder()
                .url(targetUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", BASE_URL)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val finalHttpUrl = response.request.url
                val finalUrl = finalHttpUrl.toString().lowercase()
                val finalPath = finalHttpUrl.encodedPath.lowercase().trimEnd('/')
                when {
                    code == 404 || code == 410 -> false
                    code in 200..299 -> {
                        val redirectedInvalid =
                            finalPath.isEmpty() ||
                                finalUrl.contains("/404") ||
                                finalUrl.contains("/not-found") ||
                                finalUrl.contains("/error")
                        if (redirectedInvalid) {
                            false
                        } else {
                            val rawSnippet = response.peekBody(200_000L).string()
                            val normalized = rawSnippet
                                .lowercase()
                                .replace(Regex("\\s+"), " ")
                                .trim()
                            if (normalized.isBlank()) {
                                false
                            } else {
                                val titleText = Regex("""<title[^>]*>(.*?)</title>""")
                                    .find(normalized)
                                    ?.groupValues
                                    ?.getOrNull(1)
                                    .orEmpty()
                                val titleIndicatesError =
                                    titleText.contains("404") ||
                                        titleText.contains("not found") ||
                                        titleText.contains("unavailable") ||
                                        titleText.contains("error")

                                val hasNotFoundText =
                                    normalized.contains("404 not found") ||
                                        normalized.contains("404 error") ||
                                        normalized.contains("error 404") ||
                                        normalized.contains(">404<") ||
                                        normalized.contains("page not found") ||
                                        normalized.contains("movie not found") ||
                                        normalized.contains("series not found") ||
                                        normalized.contains("film not found") ||
                                        normalized.contains("video not found") ||
                                        normalized.contains("media not found") ||
                                        normalized.contains("title not found") ||
                                        normalized.contains("content not found") ||
                                        normalized.contains("file not found") ||
                                        normalized.contains("no movie found") ||
                                        normalized.contains("no video found") ||
                                        normalized.contains("no results found") ||
                                        normalized.contains("nothing found") ||
                                        normalized.contains("no sources found") ||
                                        normalized.contains("no source found") ||
                                        normalized.contains("no streams available") ||
                                        normalized.contains("no stream available") ||
                                        normalized.contains("no streams found") ||
                                        normalized.contains("no sources available") ||
                                        normalized.contains("movie not available") ||
                                        normalized.contains("movie is not available") ||
                                        normalized.contains("video not available") ||
                                        normalized.contains("video is not available") ||
                                        normalized.contains("stream not available") ||
                                        normalized.contains("stream is not available") ||
                                        normalized.contains("content not available") ||
                                        normalized.contains("content is not available") ||
                                        normalized.contains("media not available") ||
                                        normalized.contains("currently unavailable") ||
                                        normalized.contains("doesn't exist") ||
                                        normalized.contains("does not exist") ||
                                        normalized.contains("could not be found") ||
                                        normalized.contains("could not find") ||
                                        normalized.contains("couldn't find") ||
                                        normalized.contains("\"success\":false") ||
                                        normalized.contains("\"success\": false") ||
                                        normalized.contains("\"found\":false") ||
                                        normalized.contains("\"found\": false") ||
                                        normalized.contains("\"available\":false") ||
                                        normalized.contains("\"available\": false") ||
                                        normalized.contains("\"status\":404") ||
                                        normalized.contains("\"status\": 404")

                                val hasEmbedOrPlayer =
                                    normalized.contains("<iframe") ||
                                        normalized.contains("<video") ||
                                        normalized.contains(".m3u8") ||
                                        normalized.contains(".mp4") ||
                                        normalized.contains("jwplayer") ||
                                        normalized.contains("artplayer") ||
                                        normalized.contains("plyr") ||
                                        normalized.contains("videojs") ||
                                        normalized.contains("hls") ||
                                        normalized.contains("embed/") ||
                                        normalized.contains("sources") ||
                                        normalized.contains("player") ||
                                        normalized.contains(cleanId)

                                !titleIndicatesError && !hasNotFoundText && hasEmbedOrPlayer
                            }
                        }
                    }
                    else -> {
                        // Allow only if anti-bot/Cloudflare HTML challenge intercepted the non-browser probe
                        !response.header("cf-mitigated").isNullOrBlank()
                    }
                }
            }
        } catch (_: Exception) {
            false
        }

        availabilityCache[cleanId] = CacheEntry(
            available = isAvailable,
            timestampMs = System.currentTimeMillis()
        )
        if (isAvailable) targetUrl else null
    }
}
