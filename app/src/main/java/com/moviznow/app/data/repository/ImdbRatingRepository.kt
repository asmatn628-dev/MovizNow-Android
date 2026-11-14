package com.moviznow.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ImdbRatingResult(
    val rating: String,
    val votes: String = "",
    val imdbId: String? = null,
    val ottPlatform: String? = null
)

/**
 * Manages IMDb Ratings & OTT Platform cache with a 5-day unused TTL
 * matching `cacheManager.ts` (`IMDB_OTT_TTL_MS = 5 * 24 * 60 * 60 * 1000`).
 */
object ImdbRatingRepository {

    private const val OMDB_API_KEY = "19daa310"
    private const val OMDB_BASE = "https://www.omdbapi.com/"
    private const val PREFS_NAME = "moviznow_imdb_cache"
    const val IMDB_OTT_TTL_MS = 5 * 24 * 60 * 60 * 1000L // 5 days if unused

    private val inMemoryCache = ConcurrentHashMap<String, ImdbRatingResult>()
    private val lastAccessMap = ConcurrentHashMap<String, Long>()

    @Volatile
    private var isPrefsPreloaded = false

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun preloadCache(context: Context) {
        if (isPrefsPreloaded) return
        synchronized(this) {
            if (isPrefsPreloaded) return
            try {
                val prefs = getPrefs(context)
                val allEntries = prefs.all
                val now = System.currentTimeMillis()
                var expiredCleanupEditor: SharedPreferences.Editor? = null

                for ((key, value) in allEntries) {
                    val raw = value as? String ?: continue
                    try {
                        val json = JSONObject(raw)
                        val timestamp = json.optLong("timestamp", 0L)
                        val lastUsed = maxOf(timestamp, json.optLong("lastUsed", timestamp))
                        if (lastUsed > 0L && now - lastUsed >= IMDB_OTT_TTL_MS) {
                            if (expiredCleanupEditor == null) expiredCleanupEditor = prefs.edit()
                            expiredCleanupEditor.remove(key)
                        } else {
                            val rating = json.optString("rating")
                            val ott = json.optString("ottPlatform").takeIf { it.isNotBlank() }
                            val imdbId = json.optString("imdbId").takeIf { it.isNotBlank() }
                            if (rating.isNotBlank() || ott != null || imdbId != null) {
                                inMemoryCache[key] = ImdbRatingResult(
                                    rating = rating,
                                    votes = json.optString("votes"),
                                    imdbId = imdbId,
                                    ottPlatform = ott
                                )
                                lastAccessMap[key] = lastUsed
                            }
                        }
                    } catch (_: Exception) {}
                }
                expiredCleanupEditor?.apply()
            } catch (_: Exception) {
            } finally {
                isPrefsPreloaded = true
            }
        }
    }

    fun touchImdbOttUsage(context: Context, key: String) {
        if (key.isBlank()) return
        val now = System.currentTimeMillis()
        val prev = lastAccessMap[key] ?: 0L
        if (now - prev > 60_000L) {
            lastAccessMap[key] = now
        }
    }

    fun getCachedRating(context: Context, contentId: String): ImdbRatingResult? {
        if (contentId.isBlank()) return null
        if (!isPrefsPreloaded) {
            preloadCache(context)
        }
        val res = inMemoryCache[contentId]
        if (res != null) {
            touchImdbOttUsage(context, contentId)
        }
        return res
    }

    fun saveCachedRating(
        context: Context,
        contentId: String,
        rating: String,
        votes: String = "",
        imdbId: String? = null,
        ottPlatform: String? = null
    ) {
        if (contentId.isBlank()) return
        val existing = inMemoryCache[contentId]
        val mergedRating = rating.ifBlank { existing?.rating.orEmpty() }
            .removeSuffix("/10")
            .trim()
        val mergedVotes = votes.ifBlank { existing?.votes.orEmpty() }
        val mergedImdbId = imdbId?.takeIf { it.isNotBlank() } ?: existing?.imdbId
        val mergedOtt = ottPlatform?.takeIf { it.isNotBlank() } ?: existing?.ottPlatform

        if (mergedRating.isBlank() && mergedOtt.isNullOrBlank() && mergedImdbId.isNullOrBlank()) return

        val result = ImdbRatingResult(
            rating = mergedRating,
            votes = mergedVotes,
            imdbId = mergedImdbId,
            ottPlatform = mergedOtt
        )
        val now = System.currentTimeMillis()
        inMemoryCache[contentId] = result
        lastAccessMap[contentId] = now
        if (!mergedImdbId.isNullOrBlank()) {
            inMemoryCache[mergedImdbId] = result
            lastAccessMap[mergedImdbId] = now
        }
        try {
            val json = JSONObject().apply {
                put("rating", result.rating)
                put("votes", result.votes)
                put("imdbId", result.imdbId ?: "")
                put("ottPlatform", result.ottPlatform ?: "")
                put("timestamp", now)
                put("lastUsed", now)
            }
            val editor = getPrefs(context).edit().putString(contentId, json.toString())
            if (!mergedImdbId.isNullOrBlank()) {
                editor.putString(mergedImdbId, json.toString())
            }
            editor.apply()
        } catch (_: Exception) {}
    }

    suspend fun fetchByImdbIdOnly(imdbId: String): ImdbRatingResult? = withContext(Dispatchers.IO) {
        val cleanImdb = imdbId.takeIf { it.startsWith("tt") }
            ?: Regex("""tt\d+""").find(imdbId)?.value
            ?: return@withContext null

        inMemoryCache[cleanImdb]?.takeIf { it.rating.isNotBlank() }?.let {
            return@withContext it
        }

        try {
            val url = "$OMDB_BASE?i=$cleanImdb&apikey=$OMDB_API_KEY"
            val request = Request.Builder().url(url).build()
            val response = httpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val body = response.body?.string() ?: ""
                val json = JSONObject(body)
                if (json.optString("Response") == "True") {
                    val r = json.optString("imdbRating")
                    if (r.isNotBlank() && r != "N/A") {
                        val res = ImdbRatingResult(
                            rating = r.removeSuffix("/10").trim(),
                            votes = json.optString("imdbVotes", ""),
                            imdbId = cleanImdb
                        )
                        inMemoryCache[cleanImdb] = res
                        return@withContext res
                    }
                }
            }
        } catch (_: Exception) {}
        null
    }

    suspend fun fetchRating(
        context: Context,
        contentId: String,
        imdbId: String?,
        title: String?,
        year: Int?
    ): ImdbRatingResult? = withContext(Dispatchers.IO) {
        val cached = getCachedRating(context, contentId)
        if (cached != null && cached.rating.isNotBlank() && !cached.imdbId.isNullOrBlank()) {
            return@withContext cached
        }

        var rating: String? = cached?.rating?.takeIf { it.isNotBlank() }
        var votes = cached?.votes.orEmpty()
        var resolvedImdbId: String? = imdbId?.takeIf { it.startsWith("tt", ignoreCase = true) }?.lowercase()
            ?: imdbId?.let { Regex("""tt\d+""", RegexOption.IGNORE_CASE).find(it)?.value?.lowercase() }
            ?: cached?.imdbId?.takeIf { it.startsWith("tt", ignoreCase = true) }?.lowercase()

        // 1. Fetch by IMDb ID
        if (!resolvedImdbId.isNullOrBlank() && rating == null) {
            val byId = fetchByImdbIdOnly(resolvedImdbId)
            if (byId != null && byId.rating.isNotBlank()) {
                rating = byId.rating
                votes = byId.votes
            }
        }

        // 2. Fallback: Fetch by Title + Year
        if ((rating == null || resolvedImdbId.isNullOrBlank()) && !title.isNullOrBlank()) {
            try {
                val encodedTitle = URLEncoder.encode(title.trim(), "UTF-8")
                val yearParam = if (year != null && year > 1900) "&y=$year" else ""
                val url = "$OMDB_BASE?t=$encodedTitle$yearParam&apikey=$OMDB_API_KEY"
                val request = Request.Builder().url(url).build()
                val response = httpClient.newCall(request).execute()
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: ""
                    val json = JSONObject(body)
                    if (json.optString("Response") == "True") {
                        if (resolvedImdbId.isNullOrBlank()) {
                            val idStr = json.optString("imdbID").trim()
                            if (idStr.startsWith("tt", ignoreCase = true)) {
                                resolvedImdbId = idStr.lowercase()
                            }
                        }
                        if (rating == null) {
                            val r = json.optString("imdbRating")
                            if (r.isNotBlank() && r != "N/A") {
                                rating = r.removeSuffix("/10").trim()
                                votes = json.optString("imdbVotes", "")
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 3. Fallback: Fetch by Title without Year if Year search missed
        if ((rating == null || resolvedImdbId.isNullOrBlank()) && !title.isNullOrBlank() && year != null && year > 1900) {
            try {
                val encodedTitle = URLEncoder.encode(title.trim(), "UTF-8")
                val url = "$OMDB_BASE?t=$encodedTitle&apikey=$OMDB_API_KEY"
                val request = Request.Builder().url(url).build()
                val response = httpClient.newCall(request).execute()
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: ""
                    val json = JSONObject(body)
                    if (json.optString("Response") == "True") {
                        if (resolvedImdbId.isNullOrBlank()) {
                            val idStr = json.optString("imdbID").trim()
                            if (idStr.startsWith("tt", ignoreCase = true)) {
                                resolvedImdbId = idStr.lowercase()
                            }
                        }
                        if (rating == null) {
                            val r = json.optString("imdbRating")
                            if (r.isNotBlank() && r != "N/A") {
                                rating = r.removeSuffix("/10").trim()
                                votes = json.optString("imdbVotes", "")
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        if (rating != null || !resolvedImdbId.isNullOrBlank()) {
            saveCachedRating(
                context = context,
                contentId = contentId,
                rating = rating.orEmpty(),
                votes = votes,
                imdbId = resolvedImdbId,
                ottPlatform = cached?.ottPlatform
            )
            return@withContext getCachedRating(context, contentId)
        }

        cached
    }

    fun cleanupExpiredCache(context: Context): Int {
        var cleaned = 0
        try {
            val prefs = getPrefs(context)
            val now = System.currentTimeMillis()
            val editor = prefs.edit()
            for ((key, value) in prefs.all) {
                val raw = value as? String ?: continue
                try {
                    val json = JSONObject(raw)
                    val ts = json.optLong("timestamp", 0L)
                    val lastUsed = lastAccessMap[key] ?: json.optLong("lastUsed", ts)
                    if (lastUsed == 0L || (now - lastUsed >= IMDB_OTT_TTL_MS)) {
                        editor.remove(key)
                        inMemoryCache.remove(key)
                        lastAccessMap.remove(key)
                        cleaned++
                    }
                } catch (_: Exception) {}
            }
            if (cleaned > 0) editor.apply()
        } catch (_: Exception) {}
        return cleaned
    }
}
