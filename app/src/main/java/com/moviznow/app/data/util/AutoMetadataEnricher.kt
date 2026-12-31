package com.moviznow.app.data.util

import android.content.Context
import android.content.SharedPreferences
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.TrailerItem
import com.moviznow.app.data.repository.ImdbRatingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

data class TmdbSearchCandidate(
    val id: Int,
    val type: String, // "movie" or "tv"
    val title: String,
    val originalTitle: String,
    val year: String,
    val posterPath: String,
    val overview: String,
    val popularity: Double,
    val voteCount: Int,
    val rawJson: JSONObject
)

data class FetchedSeasonData(
    val seasonNumber: Int,
    val name: String,
    val year: String,
    val airDate: String,
    val trailerUrl: String,
    val episodes: List<EpisodeItem>
)

data class FetchedMediaData(
    val tmdbId: Int,
    val title: String,
    val secondTitle: String,
    val type: String, // "movie" or "series"
    val description: String,
    val year: String,
    val releaseDate: String,
    val posterUrl: String,
    val backdropUrl: String,
    val runtime: String,
    val country: String,
    val ottPlatform: String,
    val cast: List<String>,
    val imdbId: String,
    val imdbLink: String,
    val imdbRating: String,
    val genres: List<String>,
    val trailerUrl: String,
    val trailerTitle: String = "",
    val trailerSource: String? = null, // "tmdb", "kinocheck", "youtube"
    val seasons: List<FetchedSeasonData> = emptyList(),
    val galleryImages: List<String> = emptyList()
)

object AutoMetadataEnricher {

    private val TMDB_API_KEYS = listOf(
        "f71c2391161526fa9d19bd0b2759efaf",
        "388bbd6d3539958744b706c6e7fc2d9d",
        "b9bd48a6a063c8b2ef6b01b88a2e6ad0"
    )
    private const val TMDB_BASE = "https://api.themoviedb.org/3"

    // Cache Lifecycle TTLs matching cacheManager.ts
    const val CONTENT_METADATA_TTL_MS = 3 * 24 * 60 * 60 * 1000L // 3 days if unused
    private const val CLIENT_CACHE_TTL_MS = 15 * 60 * 1000L // 15 minutes in-memory TMDB response cache
    private const val META_PREFS_NAME = "moviznow_enriched_meta_cache_v2"
    private const val LEGACY_CAROUSEL_PREFS_NAME = "moviznow_carousel_meta_v1"

    private val tmdbClientCache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val kinocheckCache = ConcurrentHashMap<String, String>()
    private val inMemoryEnrichedCache = ConcurrentHashMap<String, JSONObject>()
    private val inMemoryGalleryCache = ConcurrentHashMap<String, List<String>>()

    @Volatile
    private var isEnrichedPrefsPreloaded = false

    private val AUX_KEYWORDS = listOf(
        "podcast", "aftershow", "behind the scenes", "making of", "recap",
        "unfiltered", "talk show", "audiobook", "fan series", "discussion",
        "soundtrack", "interview", "extras", "companion"
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private fun getMetaPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun stripHtmlAndWhitespace(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.replace(Regex("""<[^>]*>"""), " ").replace(Regex("""\s+"""), " ").trim()
    }

    fun preloadEnrichedCache(context: Context) {
        if (isEnrichedPrefsPreloaded) return
        synchronized(this) {
            if (isEnrichedPrefsPreloaded) return
            try {
                val prefs = getMetaPrefs(context)
                val now = System.currentTimeMillis()
                var expiredCleanupEditor: SharedPreferences.Editor? = null

                for ((key, value) in prefs.all) {
                    if (!key.startsWith("movie_details_")) continue
                    val raw = value as? String ?: continue
                    val contentId = key.removePrefix("movie_details_")
                    try {
                        val parsed = JSONObject(raw)
                        val lastUsed = prefs.getLong(
                            "cache_access_ts_meta_$contentId",
                            parsed.optLong("timestamp", 0L)
                        )
                        if (lastUsed > 0L && now - lastUsed >= CONTENT_METADATA_TTL_MS) {
                            if (expiredCleanupEditor == null) expiredCleanupEditor = prefs.edit()
                            expiredCleanupEditor.remove(key).remove("cache_access_ts_meta_$contentId")
                        } else {
                            inMemoryEnrichedCache[contentId] = parsed
                        }
                    } catch (_: Exception) {}
                }

                // One-time transparent migration from legacy `moviznow_carousel_meta_v1`
                val legacyPrefs = context.applicationContext.getSharedPreferences(
                    LEGACY_CAROUSEL_PREFS_NAME,
                    Context.MODE_PRIVATE
                )
                val legacyEntries = legacyPrefs.all
                if (legacyEntries.isNotEmpty()) {
                    val migrationEditor = expiredCleanupEditor ?: prefs.edit()
                    var migratedAny = false
                    for ((key, value) in legacyEntries) {
                        if (!key.startsWith("carousel_meta_v1_")) continue
                        val raw = value as? String ?: continue
                        val contentId = key.removePrefix("carousel_meta_v1_")
                        if (contentId.isBlank()) continue
                        try {
                            val legacyJson = JSONObject(raw)
                            val targetJson = inMemoryEnrichedCache[contentId]?.let { JSONObject(it.toString()) }
                                ?: JSONObject()
                            if (targetJson.optString("runtime").isBlank()) {
                                val rt = legacyJson.optString("runtime").trim()
                                if (rt.isNotBlank()) targetJson.put("runtime", rt)
                            }
                            if (stripHtmlAndWhitespace(targetJson.optString("description")).isBlank()) {
                                val desc = stripHtmlAndWhitespace(legacyJson.optString("description"))
                                if (desc.isNotBlank()) targetJson.put("description", desc)
                            }
                            if (targetJson.optString("rating").isBlank()) {
                                val r = legacyJson.optString("rating").trim()
                                if (r.isNotBlank()) targetJson.put("rating", r)
                            }
                            val existingCast = targetJson.optJSONArray("cast")
                            val legacyCast = legacyJson.optJSONArray("cast")
                            if ((existingCast == null || existingCast.length() == 0) &&
                                legacyCast != null && legacyCast.length() > 0
                            ) {
                                targetJson.put("cast", legacyCast)
                            }
                            if (legacyJson.optBoolean("attempted", false)) {
                                targetJson.put("carouselAttempted", true)
                            }
                            if (!targetJson.has("timestamp")) {
                                targetJson.put("timestamp", legacyJson.optLong("fetchedAt", now))
                            }
                            inMemoryEnrichedCache[contentId] = targetJson
                            migrationEditor
                                .putString("movie_details_$contentId", targetJson.toString())
                                .putLong("cache_access_ts_meta_$contentId", now)
                            migratedAny = true
                        } catch (_: Exception) {}
                    }
                    if (migratedAny || expiredCleanupEditor != null) {
                        migrationEditor.apply()
                    }
                    legacyPrefs.edit().clear().apply()
                } else {
                    expiredCleanupEditor?.apply()
                }
            } catch (_: Exception) {
            } finally {
                isEnrichedPrefsPreloaded = true
            }
        }
    }

    fun isCarouselMetadataAttempted(context: Context, contentId: String): Boolean {
        if (contentId.isBlank()) return false
        preloadEnrichedCache(context)
        return inMemoryEnrichedCache[contentId]?.optBoolean("carouselAttempted", false) == true
    }

    fun needsCarouselMetadataFetch(context: Context, item: ContentItem): Boolean {
        if (item.id.isBlank()) return false
        if (isCarouselMetadataAttempted(context, item.id)) return false
        val merged = applyCachedEnrichment(context, item, updateAccessTimestamp = false)
        val hasCast = merged.cast.isNotEmpty()
        val hasRuntime = merged.runtime.isNotBlank()
        val hasDescription = stripHtmlAndWhitespace(merged.description).isNotBlank()
        return !hasCast || !hasRuntime || !hasDescription
    }

    /**
     * Fetches missing metadata (`cast`, `runtime`, `description`, plus rating/OTT/backdrop when missing)
     * once from TMDB and persists it into the unified app-wide storage (`moviznow_enriched_meta_cache_v2`
     * + `ImdbRatingRepository`), returning the updated [ContentItem] if enriched.
     */
    suspend fun fetchCarouselMissingMetadataOnce(
        context: Context,
        item: ContentItem
    ): ContentItem? = withContext(Dispatchers.IO) {
        if (item.id.isBlank()) return@withContext null
        val base = applyCachedEnrichment(context, item, updateAccessTimestamp = true)
        if (isCarouselMetadataAttempted(context, base.id)) {
            return@withContext if (base != item) base else null
        }

        val hasCast = base.cast.isNotEmpty()
        val hasRuntime = base.runtime.isNotBlank()
        val hasDesc = stripHtmlAndWhitespace(base.description).isNotBlank()
        if (hasCast && hasRuntime && hasDesc) {
            saveEnrichedContentToCache(context, base, carouselAttempted = true)
            return@withContext if (base != item) base else null
        }

        var resolvedCast = base.cast
        var resolvedRuntime = base.runtime
        var resolvedDesc = stripHtmlAndWhitespace(base.description)
        var resolvedRating = base.rating
        var resolvedOtt = base.ottPlatform
        var resolvedBackdrop = base.backdropUrl
        var resolvedPoster = base.posterUrl
        var resolvedImdbId = base.imdbId
        var resolvedImdbUrl = base.imdbUrl
        var resolvedReleaseDate = base.releaseDate
        var resolvedCountry = base.country

        var hadNetworkError = false
        try {
            val forceType = if (base.type.equals("series", ignoreCase = true)) "tv" else "movie"
            val cleanImdb = base.imdbId.takeIf { it.startsWith("tt") }
                ?: Regex("""tt\d+""").find(base.imdbUrl)?.value

            var candidate: TmdbSearchCandidate? = null
            if (!cleanImdb.isNullOrBlank()) {
                val (findJson, findErr) = fetchTmdbJsonWithStatus(
                    "find/$cleanImdb",
                    mapOf("external_source" to "imdb_id")
                )
                if (findErr) hadNetworkError = true
                if (findJson != null) {
                    val primaryKey = if (forceType == "tv") "tv_results" else "movie_results"
                    val secondaryKey = if (forceType == "tv") "movie_results" else "tv_results"
                    val pArr = findJson.optJSONArray(primaryKey)
                    val sArr = findJson.optJSONArray(secondaryKey)
                    candidate = when {
                        pArr != null && pArr.length() > 0 -> parseCandidate(pArr.getJSONObject(0), forceType)
                        sArr != null && sArr.length() > 0 -> parseCandidate(
                            sArr.getJSONObject(0),
                            if (forceType == "tv") "movie" else "tv"
                        )
                        else -> null
                    }
                }
            }
            if (candidate == null && (base.title.isNotBlank() || base.secondTitle.isNotBlank())) {
                val yearStr = if (base.year > 1900) base.year.toString() else ""
                val results = searchTMDBByTitle(
                    searchTitle = base.title,
                    searchYear = yearStr,
                    forceType = forceType,
                    searchSecondTitle = base.secondTitle
                )
                candidate = results.firstOrNull()
                if (candidate == null) {
                    val (_, pingErr) = fetchTmdbJsonWithStatus(
                        if (forceType == "tv") "search/tv" else "search/movie",
                        mapOf("query" to cleanQueryTitle(base.title.ifBlank { base.secondTitle }))
                    )
                    if (pingErr) hadNetworkError = true
                } else {
                    hadNetworkError = false
                }
            }

            if (candidate != null) {
                val normType = if (candidate.type == "series" || candidate.type == "tv") "tv" else "movie"
                val (details, detailErr) = fetchTmdbJsonWithStatus(
                    "$normType/${candidate.id}",
                    mapOf("append_to_response" to "credits,external_ids,watch/providers")
                )
                if (detailErr) hadNetworkError = true
                if (details != null) {
                    hadNetworkError = false
                    if (resolvedCast.isEmpty()) {
                        val cArr = details.optJSONObject("credits")?.optJSONArray("cast")
                        if (cArr != null) {
                            resolvedCast = (0 until min(5, cArr.length()))
                                .mapNotNull { cArr.optJSONObject(it)?.optString("name")?.trim()?.takeIf { n -> n.isNotBlank() } }
                        }
                    }
                    if (resolvedRuntime.isBlank()) {
                        val rMin = details.optInt("runtime", 0)
                        if (rMin > 0) {
                            resolvedRuntime = "$rMin min"
                        } else {
                            val epArr = details.optJSONArray("episode_run_time")
                            val epMin = if (epArr != null && epArr.length() > 0) epArr.optInt(0, 0) else 0
                            if (epMin > 0) resolvedRuntime = "$epMin min/episode"
                        }
                    }
                    if (resolvedDesc.isBlank()) {
                        resolvedDesc = stripHtmlAndWhitespace(details.optString("overview"))
                    }
                    if (resolvedRating.isBlank()) {
                        val vote = details.optDouble("vote_average", 0.0)
                        if (vote > 0.0) resolvedRating = String.format(java.util.Locale.US, "%.1f", vote)
                    }
                    if (resolvedImdbId.isBlank()) {
                        val extImdb = details.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
                        if (extImdb.isNotBlank()) {
                            resolvedImdbId = extImdb
                            if (resolvedImdbUrl.isBlank()) {
                                resolvedImdbUrl = "https://www.imdb.com/title/$extImdb"
                            }
                        }
                    }
                    if (resolvedBackdrop.isBlank()) {
                        val bp = details.optString("backdrop_path").takeIf { it != "null" && it.isNotBlank() }
                        if (!bp.isNullOrBlank()) resolvedBackdrop = "https://image.tmdb.org/t/p/w1280$bp"
                    }
                    if (resolvedPoster.isBlank()) {
                        val pp = details.optString("poster_path").takeIf { it != "null" && it.isNotBlank() }
                        if (!pp.isNullOrBlank()) resolvedPoster = "https://image.tmdb.org/t/p/w500$pp"
                    }
                    if (resolvedReleaseDate.isBlank()) {
                        resolvedReleaseDate = details.optString("release_date").ifBlank { details.optString("first_air_date") }
                    }
                    if (resolvedCountry.isBlank()) {
                        val cList = mutableListOf<String>()
                        details.optJSONArray("production_countries")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { cList.add(it) }
                            }
                        }
                        if (cList.isEmpty()) {
                            details.optJSONArray("origin_country")?.let { arr ->
                                for (i in 0 until arr.length()) {
                                    arr.optString(i).takeIf { it.isNotBlank() }?.let { cList.add(it) }
                                }
                            }
                        }
                        if (cList.isNotEmpty()) resolvedCountry = cList.joinToString(", ")
                    }
                    if (resolvedOtt.isBlank()) {
                        resolvedOtt = extractOttPlatformFromTMDBDetails(details).orEmpty()
                    }
                }
            }
        } catch (_: Exception) {
            hadNetworkError = true
        }

        val enriched = base.copy(
            cast = resolvedCast,
            runtime = resolvedRuntime,
            description = resolvedDesc.ifBlank { base.description },
            rating = resolvedRating,
            ottPlatform = resolvedOtt,
            backdropUrl = resolvedBackdrop,
            posterUrl = resolvedPoster,
            imdbId = resolvedImdbId,
            imdbUrl = resolvedImdbUrl,
            releaseDate = resolvedReleaseDate,
            country = resolvedCountry
        )

        val hasUsefulUpdates = enriched != base
        if (!hadNetworkError || hasUsefulUpdates) {
            saveEnrichedContentToCache(context, enriched, carouselAttempted = !hadNetworkError)
            if (resolvedRating.isNotBlank() || resolvedOtt.isNotBlank() || resolvedImdbId.isNotBlank()) {
                ImdbRatingRepository.saveCachedRating(
                    context = context,
                    contentId = enriched.id,
                    rating = resolvedRating,
                    imdbId = resolvedImdbId.takeIf { it.isNotBlank() },
                    ottPlatform = resolvedOtt.takeIf { it.isNotBlank() }
                )
            }
        }

        if (enriched != item) enriched else null
    }

    private suspend fun fetchTmdbJsonWithStatus(
        endpointPath: String,
        queryParams: Map<String, String?> = emptyMap()
    ): Pair<JSONObject?, Boolean> = withContext(Dispatchers.IO) {
        val cleanPath = endpointPath.trimStart('/')
        val sortedParams = queryParams.entries
            .filter { !it.value.isNullOrBlank() && it.key != "api_key" }
            .sortedBy { it.key }
            .joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v!!, "UTF-8")}"
            }

        val cacheKey = if (sortedParams.isNotEmpty()) "$cleanPath?$sortedParams" else cleanPath
        val now = System.currentTimeMillis()
        val cached = tmdbClientCache[cacheKey]
        if (cached != null && now - cached.first < CLIENT_CACHE_TTL_MS) {
            return@withContext try {
                JSONObject(cached.second) to false
            } catch (_: Exception) {
                null to false
            }
        }

        var sawHttpResponse = false
        for (apiKey in TMDB_API_KEYS) {
            try {
                val sep = if (sortedParams.isNotEmpty()) "&" else ""
                val fullUrl = "$TMDB_BASE/$cleanPath?${sortedParams}${sep}api_key=$apiKey"
                val req = Request.Builder().url(fullUrl).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        sawHttpResponse = true
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            if (tmdbClientCache.size > 300) {
                                tmdbClientCache.keys.firstOrNull()?.let { tmdbClientCache.remove(it) }
                            }
                            tmdbClientCache[cacheKey] = now to body
                            return@withContext JSONObject(body) to false
                        }
                    } else if (resp.code == 404) {
                        sawHttpResponse = true
                        return@withContext null to false
                    }
                }
            } catch (_: Exception) {}
        }
        null to !sawHttpResponse
    }

    /**
     * Executes a TMDB API request with 15-minute in-memory caching and multi-key fallback
     * matching `tmdbClient.ts`.
     */
    suspend fun fetchTmdbJson(
        endpointPath: String,
        queryParams: Map<String, String?> = emptyMap()
    ): JSONObject? = fetchTmdbJsonWithStatus(endpointPath, queryParams).first

    fun touchMetadataUsage(context: Context, contentId: String) {
        if (contentId.isBlank()) return
        try {
            val prefs = getMetaPrefs(context)
            prefs.edit().putLong("cache_access_ts_meta_$contentId", System.currentTimeMillis()).apply()
        } catch (_: Exception) {}
    }

    /**
     * Synchronously applies any cached 3-day `movie_details_<id>` enrichment + 5-day IMDb/OTT cache
     * to `content` so Home, Carousel, Cards, Search, and Details share the exact same metadata.
     */
    fun applyCachedEnrichment(
        context: Context,
        content: ContentItem,
        updateAccessTimestamp: Boolean = true
    ): ContentItem {
        if (content.id.isBlank()) return content
        try {
            preloadEnrichedCache(context)
            var merged = content
            val json = inMemoryEnrichedCache[content.id]
            if (json != null) {
                if (updateAccessTimestamp) {
                    touchMetadataUsage(context, content.id)
                }
                merged = mergeEnrichedJsonIntoContent(merged, json)
            }

            val cachedRating = ImdbRatingRepository.getCachedRating(context, content.id)
            if (cachedRating != null) {
                val r = merged.rating.ifBlank { cachedRating.rating }
                val ott = merged.ottPlatform.ifBlank { cachedRating.ottPlatform.orEmpty() }
                val imdbId = merged.imdbId.ifBlank { cachedRating.imdbId.orEmpty() }
                val imdbUrl = merged.imdbUrl.ifBlank {
                    if (imdbId.isNotBlank()) "https://www.imdb.com/title/$imdbId" else ""
                }
                if (r != merged.rating || ott != merged.ottPlatform || imdbId != merged.imdbId || imdbUrl != merged.imdbUrl) {
                    merged = merged.copy(
                        rating = r,
                        ottPlatform = ott,
                        imdbId = imdbId,
                        imdbUrl = imdbUrl
                    )
                }
            }

            return merged
        } catch (_: Exception) {
            return content
        }
    }

    fun getCachedGalleryImages(context: Context, contentId: String): List<String>? {
        if (contentId.isBlank()) return null
        inMemoryGalleryCache[contentId]?.let { return it }
        try {
            val prefs = getMetaPrefs(context)
            val raw = prefs.getString("tmdb_images_$contentId", null) ?: return null
            val json = JSONObject(raw)
            val arr = json.optJSONArray("images") ?: return null
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val u = arr.optString(i)
                if (u.isNotBlank()) list.add(u)
            }
            if (list.isNotEmpty()) {
                inMemoryGalleryCache[contentId] = list
                return list
            }
        } catch (_: Exception) {}
        return null
    }

    private fun saveCachedGalleryImages(context: Context, contentId: String, images: List<String>) {
        if (contentId.isBlank() || images.isEmpty()) return
        inMemoryGalleryCache[contentId] = images
        try {
            val arr = JSONArray()
            images.forEach { arr.put(it) }
            val json = JSONObject().apply {
                put("images", arr)
                put("timestamp", System.currentTimeMillis())
            }
            getMetaPrefs(context).edit()
                .putString("tmdb_images_$contentId", json.toString())
                .putLong("cache_access_ts_meta_$contentId", System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {}
    }

    fun saveEnrichedContentToCache(
        context: Context,
        content: ContentItem,
        carouselAttempted: Boolean? = null
    ) {
        if (content.id.isBlank()) return
        try {
            preloadEnrichedCache(context)
            val now = System.currentTimeMillis()
            val effectiveAttempted = carouselAttempted
                ?: inMemoryEnrichedCache[content.id]?.optBoolean("carouselAttempted", false)
                ?: (content.cast.isNotEmpty() && content.runtime.isNotBlank() && stripHtmlAndWhitespace(content.description).isNotBlank())
            val json = JSONObject().apply {
                put("timestamp", now)
                put("carouselAttempted", effectiveAttempted)
                put("secondTitle", content.secondTitle)
                put("description", content.description)
                put("releaseDate", content.releaseDate)
                put("posterUrl", content.posterUrl)
                put("backdropUrl", content.backdropUrl)
                put("runtime", content.runtime)
                put("country", content.country)
                put("imdbId", content.imdbId)
                put("imdbUrl", content.imdbUrl)
                put("rating", content.rating)
                put("ottPlatform", content.ottPlatform)
                put("trailerUrl", content.trailerUrl)
                put("year", content.year)
                if (content.cast.isNotEmpty()) {
                    val cArr = JSONArray()
                    content.cast.forEach { cArr.put(it) }
                    put("cast", cArr)
                }
                if (content.genres.isNotEmpty()) {
                    val gArr = JSONArray()
                    content.genres.forEach { gArr.put(it) }
                    put("genres", gArr)
                }
                if (content.trailers.isNotEmpty()) {
                    val tArr = JSONArray()
                    content.trailers.forEach { t ->
                        tArr.put(JSONObject().apply {
                            put("id", t.id)
                            put("url", t.url)
                            put("title", t.title)
                            if (t.seasonNumber != null) put("seasonNumber", t.seasonNumber)
                        })
                    }
                    put("trailers", tArr)
                }
                if (content.seasons.isNotEmpty()) {
                    val sArr = JSONArray()
                    content.seasons.forEach { s ->
                        val epsArr = JSONArray()
                        s.episodes.forEach { ep ->
                            epsArr.put(JSONObject().apply {
                                put("episodeNumber", ep.episodeNumber)
                                put("title", ep.title)
                                put("description", ep.description)
                                put("duration", ep.duration)
                                put("airDate", ep.airDate)
                                put("isUpcoming", ep.isUpcoming)
                            })
                        }
                        sArr.put(JSONObject().apply {
                            put("seasonNumber", s.seasonNumber)
                            put("title", s.title)
                            if (s.year != null) put("year", s.year)
                            put("trailerUrl", s.trailerUrl)
                            put("isUpcoming", s.isUpcoming)
                            put("episodes", epsArr)
                        })
                    }
                    put("seasons", sArr)
                }
            }
            inMemoryEnrichedCache[content.id] = json
            getMetaPrefs(context).edit()
                .putString("movie_details_${content.id}", json.toString())
                .putLong("cache_access_ts_meta_${content.id}", now)
                .apply()
        } catch (_: Exception) {}
    }

    private fun mergeEnrichedJsonIntoContent(content: ContentItem, json: JSONObject): ContentItem {
        val castList = if (content.cast.isNotEmpty()) content.cast else {
            val cArr = json.optJSONArray("cast")
            if (cArr != null) {
                (0 until cArr.length()).mapNotNull { cArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
        }

        val genresList = if (content.genres.isNotEmpty()) content.genres else {
            val gArr = json.optJSONArray("genres")
            if (gArr != null) {
                (0 until gArr.length()).mapNotNull { gArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
        }

        val mergedSeasons = if (content.type.equals("series", ignoreCase = true) && content.seasons.isNotEmpty()) {
            val cachedSeasonsArr = json.optJSONArray("seasons")
            if (cachedSeasonsArr != null && cachedSeasonsArr.length() > 0) {
                val cachedSeasonMap = mutableMapOf<Int, JSONObject>()
                for (i in 0 until cachedSeasonsArr.length()) {
                    val sObj = cachedSeasonsArr.optJSONObject(i) ?: continue
                    cachedSeasonMap[sObj.optInt("seasonNumber")] = sObj
                }
                // Strictly preserve library seasons and episodes; only enrich missing fields on existing library items
                content.seasons.map { season ->
                    val cSeason = cachedSeasonMap[season.seasonNumber] ?: return@map season
                    val cachedEpsArr = cSeason.optJSONArray("episodes")
                    val cachedEpMap = mutableMapOf<Int, JSONObject>()
                    if (cachedEpsArr != null) {
                        for (j in 0 until cachedEpsArr.length()) {
                            val eObj = cachedEpsArr.optJSONObject(j) ?: continue
                            cachedEpMap[eObj.optInt("episodeNumber")] = eObj
                        }
                    }
                    val mergedEps = season.episodes.map { ep ->
                        val cEp = cachedEpMap[ep.episodeNumber] ?: return@map ep
                        val isTitlePlaceholder = ep.title.isBlank() || ep.title.matches(Regex("""^Episode\s+\d+$""", RegexOption.IGNORE_CASE))
                        ep.copy(
                            title = if (isTitlePlaceholder) cEp.optString("title").ifBlank { ep.title } else ep.title,
                            description = ep.description.ifBlank { cEp.optString("description") },
                            duration = ep.duration.ifBlank { cEp.optString("duration") },
                            airDate = ep.airDate.ifBlank { cEp.optString("airDate") }
                        )
                    }

                    season.copy(
                        year = season.year ?: (if (cSeason.has("year")) cSeason.optInt("year") else null),
                        trailerUrl = season.trailerUrl.ifBlank { cSeason.optString("trailerUrl") },
                        episodes = mergedEps
                    )
                }
            } else content.seasons
        } else content.seasons

        return content.copy(
            secondTitle = content.secondTitle.ifBlank { json.optString("secondTitle") },
            description = content.description.ifBlank { json.optString("description") },
            releaseDate = content.releaseDate.ifBlank { json.optString("releaseDate") },
            posterUrl = content.posterUrl.ifBlank { json.optString("posterUrl") },
            backdropUrl = content.backdropUrl.ifBlank { json.optString("backdropUrl") },
            runtime = content.runtime.ifBlank { json.optString("runtime") },
            country = content.country.ifBlank { json.optString("country") },
            cast = castList,
            genres = genresList,
            imdbId = content.imdbId.ifBlank { json.optString("imdbId") },
            imdbUrl = content.imdbUrl.ifBlank { json.optString("imdbUrl") },
            rating = content.rating.ifBlank { json.optString("rating") },
            ottPlatform = content.ottPlatform.ifBlank { json.optString("ottPlatform") },
            trailerUrl = content.trailerUrl.ifBlank { json.optString("trailerUrl") },
            year = if (content.year > 0) content.year else json.optInt("year", 0),
            seasons = mergedSeasons
        )
    }

    /**
     * Periodic Cache Cleanup matching `cacheManager.ts`:
     * - Preserves all catalog chunks & user data indefinitely
     * - Evicts `movie_details_*` & `tmdb_images_*` unused for 3 days
     * - Evicts IMDb ratings & OTT entries unused for 5 days
     */
    fun runPeriodicCacheCleanup(context: Context) {
        try {
            val prefs = getMetaPrefs(context)
            val now = System.currentTimeMillis()
            val editor = prefs.edit()
            var modified = false

            for ((key, value) in prefs.all) {
                if (key.startsWith("movie_details_") || key.startsWith("tmdb_images_")) {
                    val id = key.removePrefix("movie_details_").removePrefix("tmdb_images_")
                    var lastUsed = prefs.getLong("cache_access_ts_meta_$id", 0L)
                    if (lastUsed == 0L && value is String) {
                        try {
                            lastUsed = JSONObject(value).optLong("timestamp", 0L)
                        } catch (_: Exception) {}
                    }
                    if (lastUsed > 0L && now - lastUsed >= CONTENT_METADATA_TTL_MS) {
                        editor.remove(key)
                        editor.remove("cache_access_ts_meta_$id")
                        inMemoryEnrichedCache.remove(id)
                        inMemoryGalleryCache.remove(id)
                        modified = true
                    }
                }
            }
            if (modified) editor.apply()
            ImdbRatingRepository.cleanupExpiredCache(context)
        } catch (_: Exception) {}
    }

    fun needsEnrichment(content: ContentItem): Boolean {
        val missingStatic = content.secondTitle.isBlank() ||
                content.description.isBlank() ||
                content.cast.isEmpty() ||
                content.releaseDate.isBlank() ||
                content.posterUrl.isBlank() ||
                content.backdropUrl.isBlank() ||
                content.country.isBlank() ||
                content.runtime.isBlank() ||
                content.trailerUrl.isBlank() ||
                content.imdbId.isBlank() ||
                content.imdbUrl.isBlank() ||
                content.rating.isBlank() ||
                content.ottPlatform.isBlank()

        if (missingStatic) return true

        if (content.type.equals("series", ignoreCase = true) && content.seasons.isNotEmpty()) {
            val needsEpisodeData = content.seasons.any { season ->
                season.episodes.any { ep ->
                    ep.description.isBlank() ||
                            ep.duration.isBlank() ||
                            ep.title.isBlank() ||
                            ep.title.matches(Regex("""^Episode\s+\d+$""", RegexOption.IGNORE_CASE)) ||
                            ep.description.startsWith("episode", ignoreCase = true)
                }
            }
            if (needsEpisodeData) return true
        }

        return false
    }

    /**
     * Exact port of `scoreTMDBItem` from `MediaModal.tsx`.
     */
    fun scoreTMDBItem(
        item: JSONObject,
        type: String,
        searchTitle: String,
        searchYear: String = "",
        forceType: String? = null,
        searchSecondTitle: String = ""
    ): Double {
        fun normalizeStr(s: String): String = s.lowercase().replace(Regex("""[^a-z0-9]"""), "")

        val rawTitle = item.optString("title").ifBlank { item.optString("name") }
        val rawOriginalTitle = item.optString("original_title").ifBlank { item.optString("original_name") }

        val titleNorm = normalizeStr(rawTitle)
        val origTitleNorm = normalizeStr(rawOriginalTitle)

        var score = 0.0

        fun calcTitleScore(sTitle: String): Double {
            if (sTitle.isBlank()) return 0.0
            val sNorm = normalizeStr(sTitle)
            if (sNorm.isEmpty()) return 0.0

            if ((titleNorm.isNotEmpty() && titleNorm == sNorm) ||
                (origTitleNorm.isNotEmpty() && origTitleNorm == sNorm)
            ) {
                return 1000.0
            }
            if ((titleNorm.isNotEmpty() && titleNorm.startsWith(sNorm)) ||
                (origTitleNorm.isNotEmpty() && origTitleNorm.startsWith(sNorm))
            ) {
                return 300.0
            }
            if (titleNorm.isNotEmpty() && (titleNorm.contains(sNorm) || sNorm.contains(titleNorm))) {
                return 100.0
            }
            if (origTitleNorm.isNotEmpty() && (origTitleNorm.contains(sNorm) || sNorm.contains(origTitleNorm))) {
                return 100.0
            }
            return 0.0
        }

        score += maxOf(calcTitleScore(searchTitle), calcTitleScore(searchSecondTitle))

        // Auxiliary / Podcast / Special Penalty
        val searchLower = "$searchTitle $searchSecondTitle".lowercase()
        val searchHasAux = AUX_KEYWORDS.any { searchLower.contains(it) }
        if (!searchHasAux) {
            val itemHasAuxInTitle = AUX_KEYWORDS.any {
                rawTitle.lowercase().contains(it) || rawOriginalTitle.lowercase().contains(it)
            }
            val overviewLower = item.optString("overview").lowercase()
            val itemHasAuxInOverview = AUX_KEYWORDS.any { overviewLower.contains(it) }
            if (itemHasAuxInTitle) {
                score -= 2000.0
            } else if (itemHasAuxInOverview) {
                score -= 300.0
            }
        }

        // Type Matching
        if (!forceType.isNullOrBlank() && forceType != "all") {
            val normForce = if (forceType == "series") "tv" else forceType
            val normType = if (type == "series") "tv" else type
            if (normType == normForce) score += 200.0 else score -= 100.0
        }

        // Year Proximity
        val normForceType = if (forceType == "series") "tv" else forceType
        val normItemType = if (type == "series") "tv" else type
        val isSeriesItem = normForceType == "tv" || normItemType == "tv" || item.optString("first_air_date").isNotBlank()
        val skipYearScore = isSeriesItem && (searchYear == "2026" || searchYear == "2027")

        if (searchYear.isNotBlank() && !skipYearScore) {
            val targetYear = searchYear.toIntOrNull()
            val itemYearStr = item.optString("release_date")
                .ifBlank { item.optString("first_air_date") }
                .substringBefore("-")
            val itemYear = itemYearStr.toIntOrNull()
            if (targetYear != null && itemYear != null) {
                val diff = abs(itemYear - targetYear)
                when {
                    diff == 0 -> score += 500.0
                    diff == 1 -> score += 300.0
                    diff <= 3 -> score += 100.0
                    else -> score -= diff * 20.0
                }
            }
        }

        val popularity = item.optDouble("popularity", 0.0)
        val voteCount = item.optInt("vote_count", 0)
        score += min(popularity, 500.0)
        score += min(voteCount / 10.0, 300.0)

        return score
    }

    fun rankTMDBResults(
        results: List<TmdbSearchCandidate>,
        searchTitle: String,
        searchYear: String = "",
        forceType: String? = null,
        searchSecondTitle: String = ""
    ): List<TmdbSearchCandidate> {
        return results.sortedWith { a, b ->
            val scoreA = scoreTMDBItem(a.rawJson, a.type, searchTitle, searchYear, forceType, searchSecondTitle)
            val scoreB = scoreTMDBItem(b.rawJson, b.type, searchTitle, searchYear, forceType, searchSecondTitle)
            when {
                scoreA != scoreB -> scoreB.compareTo(scoreA)
                a.popularity != b.popularity -> b.popularity.compareTo(a.popularity)
                else -> b.voteCount.compareTo(a.voteCount)
            }
        }
    }

    suspend fun findTMDBByImdb(imdbId: String, forceType: String? = null): TmdbSearchCandidate? {
        val cleanImdb = imdbId.takeIf { it.startsWith("tt") }
            ?: Regex("""tt\d+""").find(imdbId)?.value
            ?: return null

        val data = fetchTmdbJson("find/$cleanImdb", mapOf("external_source" to "imdb_id")) ?: return null

        if (forceType == null || forceType == "movie" || forceType == "all") {
            val movieArr = data.optJSONArray("movie_results")
            if (movieArr != null && movieArr.length() > 0) {
                return parseCandidate(movieArr.getJSONObject(0), "movie")
            }
        }
        if (forceType == null || forceType == "series" || forceType == "tv" || forceType == "all") {
            val tvArr = data.optJSONArray("tv_results")
            if (tvArr != null && tvArr.length() > 0) {
                return parseCandidate(tvArr.getJSONObject(0), "tv")
            }
        }
        // Fallback: if forceType missed, check whichever has results
        val movieArr = data.optJSONArray("movie_results")
        if (movieArr != null && movieArr.length() > 0) {
            return parseCandidate(movieArr.getJSONObject(0), "movie")
        }
        val tvArr = data.optJSONArray("tv_results")
        if (tvArr != null && tvArr.length() > 0) {
            return parseCandidate(tvArr.getJSONObject(0), "tv")
        }
        return null
    }

    private fun parseCandidate(obj: JSONObject, type: String): TmdbSearchCandidate? {
        val id = obj.optInt("id", 0)
        if (id <= 0) return null
        val title = obj.optString("title").ifBlank { obj.optString("name") }
        val origTitle = obj.optString("original_title").ifBlank { obj.optString("original_name") }
        val dateStr = obj.optString("release_date").ifBlank { obj.optString("first_air_date") }
        val year = dateStr.substringBefore("-")
        return TmdbSearchCandidate(
            id = id,
            type = type,
            title = title,
            originalTitle = origTitle,
            year = year,
            posterPath = obj.optString("poster_path").takeIf { it != "null" }.orEmpty(),
            overview = obj.optString("overview"),
            popularity = obj.optDouble("popularity", 0.0),
            voteCount = obj.optInt("vote_count", 0),
            rawJson = obj
        )
    }

    private fun cleanQueryTitle(raw: String): String {
        val stripped = raw
            .replace(Regex("""\[.*?]"""), " ")
            .replace(Regex("""\(\d{4}\)"""), " ")
            .replace(Regex("""(?i)\bseason\s*\d+.*$"""), " ")
            .replace(Regex("""[^a-zA-Z0-9\u00C0-\u024F\u0600-\u06FF\u0900-\u097F]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return stripped.ifBlank { raw.trim() }
    }

    /**
     * Exact port of `searchTMDBByTitle` + `performTitleSearch` from `MediaModal.tsx`.
     */
    suspend fun searchTMDBByTitle(
        searchTitle: String,
        searchYear: String = "",
        forceType: String? = null,
        searchSecondTitle: String = ""
    ): List<TmdbSearchCandidate> = coroutineScope {
        val resultsMap = ConcurrentHashMap<String, TmdbSearchCandidate>()

        fun addFromArr(arr: JSONArray?, type: String) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val actualType = if (type == "multi") {
                    val mt = obj.optString("media_type")
                    if (mt != "movie" && mt != "tv") continue
                    if (forceType == "movie" && mt != "movie") continue
                    if ((forceType == "series" || forceType == "tv") && mt != "tv") continue
                    mt
                } else type
                val cand = parseCandidate(obj, actualType) ?: continue
                resultsMap.putIfAbsent("${cand.type}_${cand.id}", cand)
            }
        }

        suspend fun searchSingleQuery(q: String, yr: String) {
            val finalQuery = cleanQueryTitle(q)
            if (finalQuery.isBlank()) return

            val searchMovie = forceType == null || forceType == "movie" || forceType == "all"
            val searchTv = forceType == null || forceType == "series" || forceType == "tv" || forceType == "all"

            val jobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
            if (searchMovie) {
                jobs.add(async {
                    val data = fetchTmdbJson("search/movie", mapOf("query" to finalQuery, "year" to yr.takeIf { it.isNotBlank() }))
                    addFromArr(data?.optJSONArray("results"), "movie")
                })
            }
            if (searchTv) {
                jobs.add(async {
                    val tvYr = yr.takeIf { it.isNotBlank() && it != "2026" && it != "2027" }
                    val data = fetchTmdbJson("search/tv", mapOf("query" to finalQuery, "first_air_date_year" to tvYr))
                    addFromArr(data?.optJSONArray("results"), "tv")
                })
            }
            jobs.awaitAll()

            // Fallback without year if year yielded 0 results
            if (resultsMap.isEmpty() && yr.isNotBlank()) {
                val fbJobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
                if (searchMovie) {
                    fbJobs.add(async {
                        val data = fetchTmdbJson("search/movie", mapOf("query" to finalQuery))
                        addFromArr(data?.optJSONArray("results"), "movie")
                    })
                }
                if (searchTv) {
                    fbJobs.add(async {
                        val data = fetchTmdbJson("search/tv", mapOf("query" to finalQuery))
                        addFromArr(data?.optJSONArray("results"), "tv")
                    })
                }
                fbJobs.awaitAll()
            }

            // Multi-search fallback
            if (resultsMap.isEmpty()) {
                val multiData = fetchTmdbJson("search/multi", mapOf("query" to finalQuery))
                addFromArr(multiData?.optJSONArray("results"), "multi")
            }
        }

        val tasks = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
        if (searchTitle.isNotBlank()) {
            tasks.add(async { searchSingleQuery(searchTitle, searchYear) })
        }
        if (searchSecondTitle.isNotBlank() && !searchSecondTitle.equals(searchTitle, ignoreCase = true)) {
            tasks.add(async { searchSingleQuery(searchSecondTitle, searchYear) })
        }
        tasks.awaitAll()

        // Fallback: split title by punctuation/separators if still empty
        if (resultsMap.isEmpty()) {
            for (candidateTitle in listOf(searchTitle, searchSecondTitle)) {
                if (candidateTitle.isBlank()) continue
                val parts = candidateTitle.split(Regex("""[:\-/(|–]"""))
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                if (parts.size > 1) {
                    for (part in parts) {
                        searchSingleQuery(part, searchYear)
                        if (resultsMap.isNotEmpty()) break
                    }
                }
                if (resultsMap.isNotEmpty()) break
            }
        }

        rankTMDBResults(
            results = resultsMap.values.toList(),
            searchTitle = searchTitle.ifBlank { searchSecondTitle },
            searchYear = searchYear,
            forceType = forceType,
            searchSecondTitle = searchSecondTitle
        )
    }

    /**
     * Exact port of `getBestAlternativeTitle` from `MediaModal.tsx`.
     */
    fun getBestAlternativeTitle(details: JSONObject): String {
        val primaryTitle = details.optString("title", details.optString("name", "")).trim()
        val originalTitle = details.optString("original_title", details.optString("original_name", "")).trim()
        if (primaryTitle.isBlank()) return ""

        val originCountries = mutableSetOf<String>()
        details.optJSONArray("origin_country")?.let { arr ->
            for (i in 0 until arr.length()) originCountries.add(arr.optString(i).uppercase())
        }
        details.optJSONArray("production_countries")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("iso_3166_1")?.let { originCountries.add(it.uppercase()) }
            }
        }

        fun isLatin(s: String): Boolean {
            return s.isNotBlank() && ContentFormatters.isRomanized(s)
        }

        if (isLatin(originalTitle)) {
            return if (!originalTitle.equals(primaryTitle, ignoreCase = true)) originalTitle else ""
        }

        val altsObj = details.optJSONObject("alternative_titles")
        val altsArr = altsObj?.optJSONArray("titles") ?: altsObj?.optJSONArray("results") ?: return ""
        if (altsArr.length() == 0) return ""

        val alts = mutableListOf<JSONObject>()
        for (i in 0 until altsArr.length()) {
            altsArr.optJSONObject(i)?.let { alts.add(it) }
        }

        val hasOriginPrimary = alts.any { a ->
            originCountries.contains(a.optString("iso_3166_1").uppercase()) &&
                    a.optString("title").trim().equals(primaryTitle, ignoreCase = true)
        }
        if (hasOriginPrimary && isLatin(primaryTitle)) return ""

        var latinAlts = alts.filter { a ->
            val t = a.optString("title").trim()
            t.isNotBlank() && isLatin(t) && !t.equals(primaryTitle, ignoreCase = true)
        }
        if (latinAlts.isEmpty()) return ""

        val fullLatinAlts = latinAlts.filter { a ->
            val t = a.optString("type").lowercase()
            !t.contains("short") && !t.contains("initialism") && !t.contains("abbrev") && !t.contains("informal")
        }
        if (fullLatinAlts.isNotEmpty()) latinAlts = fullLatinAlts

        // Priority 1: Origin country match
        latinAlts.firstOrNull { originCountries.contains(it.optString("iso_3166_1").uppercase()) }
            ?.let { return it.optString("title").trim() }

        // Priority 2: Type contains romaji / romanization / transliteration
        latinAlts.firstOrNull {
            val t = it.optString("type").lowercase()
            t.contains("romaji") || t.contains("romaniz") || t.contains("translit")
        }?.let { return it.optString("title").trim() }

        // Priority 3: Common origin/western countries (IN, US, GB, WW, 001)
        val commonCountries = setOf("IN", "US", "GB", "WW", "001")
        latinAlts.firstOrNull { commonCountries.contains(it.optString("iso_3166_1").uppercase()) }
            ?.let { return it.optString("title").trim() }

        return latinAlts.first().optString("title").trim()
    }

    /**
     * Exact port of `getBestTrailer` from `MediaModal.tsx`.
     */
    fun getBestTrailer(videosObj: JSONObject?): String? {
        val results = videosObj?.optJSONArray("results") ?: return null
        if (results.length() == 0) return null

        val ytVideos = mutableListOf<JSONObject>()
        for (i in 0 until results.length()) {
            val v = results.optJSONObject(i) ?: continue
            if (v.optString("site").equals("YouTube", ignoreCase = true) && v.optString("key").isNotBlank()) {
                ytVideos.add(v)
            }
        }
        if (ytVideos.isEmpty()) return null

        fun searchInSet(list: List<JSONObject>): JSONObject? {
            list.firstOrNull { it.optString("type").equals("Trailer", true) && it.optBoolean("official", false) }?.let { return it }
            list.firstOrNull { it.optString("type").equals("Trailer", true) }?.let { return it }
            list.firstOrNull { it.optString("type").equals("Teaser", true) && it.optBoolean("official", false) }?.let { return it }
            list.firstOrNull { it.optString("type").equals("Teaser", true) }?.let { return it }
            return list.firstOrNull {
                val tp = it.optString("type")
                tp.equals("Clip", true) || tp.equals("Featurette", true)
            }
        }

        val hindiVideos = ytVideos.filter { it.optString("iso_639_1").equals("hi", true) }
        searchInSet(hindiVideos)?.let { return "https://www.youtube.com/watch?v=${it.optString("key")}" }

        val englishVideos = ytVideos.filter { it.optString("iso_639_1").equals("en", true) }
        searchInSet(englishVideos)?.let { return "https://www.youtube.com/watch?v=${it.optString("key")}" }

        searchInSet(ytVideos)?.let { return "https://www.youtube.com/watch?v=${it.optString("key")}" }
        return null
    }

    /**
     * Exact port of `fetchKinoCheckTrailer` from `MediaModal.tsx` (checking `hi`, `en`, and default).
     */
    suspend fun fetchKinoCheckTrailer(tmdbId: String, type: String): String? = withContext(Dispatchers.IO) {
        val cacheKey = "${type}_$tmdbId"
        kinocheckCache[cacheKey]?.let { return@withContext it.ifBlank { null } }

        val endpoint = if (type == "tv" || type == "series") "shows" else "movies"
        val languages = listOf("hi", "en", "")

        for (lang in languages) {
            try {
                val langParam = if (lang.isNotEmpty()) "&language=$lang" else ""
                val url = "https://api.kinocheck.de/$endpoint?tmdb_id=$tmdbId$langParam"
                val resp = httpClient.newCall(Request.Builder().url(url).build()).execute()
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val ytid = json.optJSONObject("trailer")?.optString("youtube_video_id")
                    if (!ytid.isNullOrBlank()) {
                        val fullUrl = "https://www.youtube.com/watch?v=$ytid"
                        kinocheckCache[cacheKey] = fullUrl
                        return@withContext fullUrl
                    }
                }
            } catch (_: Exception) {}
        }
        kinocheckCache[cacheKey] = ""
        null
    }

    /**
     * Checks TMDB `movie/{id}/release_dates` for Digital (type 4) release note (e.g. Netflix, Prime Video).
     */
    suspend fun fetchMovieDigitalReleaseDate(tmdbId: Int): String? {
        val json = fetchTmdbJson("movie/$tmdbId/release_dates") ?: return null
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val countryObj = results.optJSONObject(i) ?: continue
            val relDates = countryObj.optJSONArray("release_dates") ?: continue
            for (j in 0 until relDates.length()) {
                val rd = relDates.optJSONObject(j) ?: continue
                if (rd.optInt("type") == 4) {
                    val note = rd.optString("note")
                    if (note.isNotBlank()) {
                        val cfg = ContentFormatters.getOttBadgeConfig(note)
                        if (cfg != null) return cfg.name
                    }
                }
            }
        }
        return null
    }

    fun extractOttPlatformFromTMDBDetails(details: JSONObject): String? {
        val networks = details.optJSONArray("networks")
        if (networks != null && networks.length() > 0) {
            for (i in 0 until networks.length()) {
                val netName = networks.getJSONObject(i).optString("name")
                val cfg = ContentFormatters.getOttBadgeConfig(netName)
                if (cfg != null) return cfg.name
            }
        }

        val providersObj = details.optJSONObject("watch/providers")?.optJSONObject("results")
            ?: details.optJSONObject("providers")?.optJSONObject("results")

        if (providersObj != null) {
            val priorityCountries = listOf("IN", "PK", "US", "GB", "CA", "AU")
            for (country in priorityCountries) {
                val cData = providersObj.optJSONObject(country) ?: continue
                for (tier in listOf("flatrate", "free", "ads", "rent", "buy")) {
                    val arr = cData.optJSONArray(tier) ?: continue
                    for (i in 0 until arr.length()) {
                        val pName = arr.getJSONObject(i).optString("provider_name")
                        val cfg = ContentFormatters.getOttBadgeConfig(pName)
                        if (cfg != null) return cfg.name
                    }
                }
            }
        }

        val prodCompanies = details.optJSONArray("production_companies")
        if (prodCompanies != null) {
            for (i in 0 until prodCompanies.length()) {
                val compName = prodCompanies.getJSONObject(i).optString("name")
                val cfg = ContentFormatters.getOttBadgeConfig(compName)
                if (cfg != null) return cfg.name
            }
        }

        return null
    }

    /**
     * Exact port of `fetchSeriesSeasons` from `MediaModal.tsx`.
     */
    suspend fun fetchSeriesSeasons(tmdbId: Int, knownSeasonsArr: JSONArray? = null): List<FetchedSeasonData> = coroutineScope {
        val seasonsArr = knownSeasonsArr ?: fetchTmdbJson("tv/$tmdbId")?.optJSONArray("seasons") ?: return@coroutineScope emptyList()
        val validSeasonObjs = mutableListOf<JSONObject>()
        for (i in 0 until seasonsArr.length()) {
            val sObj = seasonsArr.optJSONObject(i) ?: continue
            if (sObj.optInt("season_number", 0) > 0) {
                validSeasonObjs.add(sObj)
            }
        }

        val deferredSeasons = validSeasonObjs.map { sObj ->
            async {
                val sNum = sObj.optInt("season_number")
                val sName = sObj.optString("name", "Season $sNum")
                val sAirDate = sObj.optString("air_date", "")
                val sYear = sAirDate.substringBefore("-").ifBlank { "N/A" }

                val seasonDetail = fetchTmdbJson(
                    "tv/$tmdbId/season/$sNum",
                    mapOf(
                        "append_to_response" to "videos",
                        "include_video_language" to "hi,en,es,fr,de,it,pt,ru,zh,ja,ko,null"
                    )
                )

                val sTrailer = getBestTrailer(seasonDetail?.optJSONObject("videos")).orEmpty()
                val epsArr = seasonDetail?.optJSONArray("episodes")
                val parsedEps = mutableListOf<EpisodeItem>()
                if (epsArr != null) {
                    for (j in 0 until epsArr.length()) {
                        val eObj = epsArr.optJSONObject(j) ?: continue
                        val epNum = eObj.optInt("episode_number", j + 1)
                        val epAirDate = eObj.optString("air_date", "")
                        val epRuntime = eObj.optInt("runtime", 0)
                        val isFuture = ContentFormatters.isFutureAirDate(epAirDate)
                        parsedEps.add(
                            EpisodeItem(
                                id = "e$epNum",
                                episodeNumber = epNum,
                                title = eObj.optString("name", "Episode $epNum"),
                                description = eObj.optString("overview", ""),
                                duration = if (epRuntime > 0) "${epRuntime}m" else "",
                                airDate = epAirDate,
                                isUpcoming = isFuture,
                                links = emptyList()
                            )
                        )
                    }
                }

                FetchedSeasonData(
                    seasonNumber = sNum,
                    name = sName,
                    year = sYear,
                    airDate = sAirDate,
                    trailerUrl = sTrailer,
                    episodes = parsedEps
                )
            }
        }

        deferredSeasons.awaitAll().sortedBy { it.seasonNumber }
    }

    /**
     * Full TMDB + OMDb + KinoCheck + Series Seasons fetch matching `fetchFullDetails` in `MediaModal.tsx`.
     */
    suspend fun fetchFullMediaDetails(
        context: Context,
        tmdbId: Int,
        type: String, // "movie" or "tv"
        searchTitle: String = "",
        searchSecondTitle: String = "",
        contentIdForCache: String = ""
    ): FetchedMediaData? = coroutineScope {
        val normType = if (type == "series" || type == "tv") "tv" else "movie"
        val details = fetchTmdbJson(
            "$normType/$tmdbId",
            mapOf(
                "append_to_response" to "credits,external_ids,content_ratings,videos,alternative_titles,watch/providers,images",
                "include_video_language" to "hi,en,es,fr,de,it,pt,ru,zh,ja,ko,null"
            )
        ) ?: return@coroutineScope null

        val extImdbId = details.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
        var trailerUrl = getBestTrailer(details.optJSONObject("videos")).orEmpty()
        var trailerSource: String? = if (trailerUrl.isNotBlank()) "tmdb" else null

        val imdbDef = async {
            if (extImdbId.isNotBlank()) ImdbRatingRepository.fetchByImdbIdOnly(extImdbId) else null
        }
        val seasonsDef = async {
            if (normType == "tv") fetchSeriesSeasons(tmdbId, details.optJSONArray("seasons")) else emptyList()
        }
        val initialOtt = extractOttPlatformFromTMDBDetails(details)
        val digitalOttDef = async {
            if (initialOtt == null && normType == "movie") fetchMovieDigitalReleaseDate(tmdbId) else null
        }
        val kinocheckDef = async {
            if (trailerUrl.isBlank()) fetchKinoCheckTrailer(tmdbId.toString(), normType) else null
        }

        val imdbData = imdbDef.await()
        val seasonsData = seasonsDef.await()
        val detectedOtt = initialOtt ?: digitalOttDef.await().orEmpty()
        val kcTrailer = kinocheckDef.await()

        if (trailerUrl.isBlank() && !kcTrailer.isNullOrBlank()) {
            trailerUrl = kcTrailer
            trailerSource = "kinocheck"
        }

        val primaryTitle = details.optString("title").ifBlank { details.optString("name") }.trim()
        val trimmedInputTitle = searchTitle.trim()
        val trimmedInputSecondTitle = searchSecondTitle.trim()

        fun getWords(s: String): List<String> =
            s.lowercase().replace(Regex("""[^a-z0-9]"""), " ").split(Regex("""\s+""")).filter { it.isNotBlank() }

        val inputWords = getWords(trimmedInputTitle)
        val tmdbWords = getWords(primaryTitle)
        val hasWordMatch = inputWords.any { tmdbWords.contains(it) }

        var finalTitle = primaryTitle
        var finalSecondTitle = ""

        if (trimmedInputTitle.isNotBlank() && !hasWordMatch) {
            finalTitle = primaryTitle
            finalSecondTitle = trimmedInputTitle
        } else {
            val altTitle = getBestAlternativeTitle(details)
            finalSecondTitle = when {
                altTitle.isNotBlank() -> altTitle
                trimmedInputSecondTitle.isNotBlank() && !trimmedInputSecondTitle.equals(finalTitle, ignoreCase = true) -> trimmedInputSecondTitle
                else -> trimmedInputTitle
            }
        }

        if (finalSecondTitle.isNotBlank() &&
            (finalSecondTitle.equals(finalTitle, ignoreCase = true) || !ContentFormatters.isRomanized(finalSecondTitle))
        ) {
            finalSecondTitle = ""
        }

        val releaseDate = details.optString("release_date").ifBlank { details.optString("first_air_date") }
        val yearStr = releaseDate.substringBefore("-")
        val posterPath = details.optString("poster_path").takeIf { it != "null" && it.isNotBlank() }
        val backdropPath = details.optString("backdrop_path").takeIf { it != "null" && it.isNotBlank() }

        var runtimeStr = ""
        val rMin = details.optInt("runtime", 0)
        if (rMin > 0) {
            runtimeStr = "$rMin min"
        } else {
            val epRunArr = details.optJSONArray("episode_run_time")
            if (epRunArr != null && epRunArr.length() > 0 && epRunArr.optInt(0) > 0) {
                runtimeStr = "${epRunArr.optInt(0)} min/episode"
            } else {
                val firstEpDur = seasonsData.firstOrNull()?.episodes?.firstOrNull { it.duration.isNotBlank() }?.duration
                if (!firstEpDur.isNullOrBlank()) runtimeStr = firstEpDur
            }
        }

        val countries = mutableListOf<String>()
        details.optJSONArray("production_countries")?.let { arr ->
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i)?.optString("name").orEmpty()
                if (n.isNotBlank()) countries.add(n)
            }
        }
        if (countries.isEmpty()) {
            details.optJSONArray("origin_country")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.optString(i)
                    if (c.isNotBlank()) countries.add(c)
                }
            }
        }

        val castList = mutableListOf<String>()
        details.optJSONObject("credits")?.optJSONArray("cast")?.let { arr ->
            for (i in 0 until min(5, arr.length())) {
                val actorName = arr.optJSONObject(i)?.optString("name").orEmpty()
                if (actorName.isNotBlank()) castList.add(actorName)
            }
        }

        val genresList = mutableListOf<String>()
        details.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val gName = arr.optJSONObject(i)?.optString("name").orEmpty()
                if (gName.isNotBlank()) genresList.add(gName)
            }
        }

        // IMDb Rating from OMDb or fallback to TMDB vote_average
        var ratingStr = imdbData?.rating?.takeIf { it.isNotBlank() && it != "N/A" }.orEmpty()
        if (ratingStr.isBlank()) {
            val tmdbVote = details.optDouble("vote_average", 0.0)
            if (tmdbVote > 0.0) {
                ratingStr = String.format(java.util.Locale.US, "%.1f", tmdbVote)
            }
        }

        if (ratingStr.isNotBlank() || detectedOtt.isNotBlank()) {
            val cacheKey = contentIdForCache.ifBlank { extImdbId.ifBlank { finalTitle } }
            ImdbRatingRepository.saveCachedRating(
                context = context,
                contentId = cacheKey,
                rating = ratingStr,
                votes = imdbData?.votes.orEmpty(),
                imdbId = extImdbId,
                ottPlatform = detectedOtt
            )
        }

        // Gallery images from details.images
        val gallery = mutableListOf<String>()
        if (!posterPath.isNullOrBlank()) gallery.add("https://image.tmdb.org/t/p/w500$posterPath")
        if (!backdropPath.isNullOrBlank()) gallery.add("https://image.tmdb.org/t/p/w1280$backdropPath")
        details.optJSONObject("images")?.optJSONArray("backdrops")?.let { arr ->
            for (i in 0 until min(6, arr.length())) {
                val fp = arr.optJSONObject(i)?.optString("file_path").orEmpty()
                if (fp.isNotBlank()) {
                    val u = "https://image.tmdb.org/t/p/w1280$fp"
                    if (!gallery.contains(u)) gallery.add(u)
                }
            }
        }
        if (contentIdForCache.isNotBlank() && gallery.isNotEmpty()) {
            saveCachedGalleryImages(context, contentIdForCache, gallery)
        }

        FetchedMediaData(
            tmdbId = tmdbId,
            title = finalTitle,
            secondTitle = finalSecondTitle,
            type = if (normType == "tv") "series" else "movie",
            description = details.optString("overview"),
            year = yearStr,
            releaseDate = releaseDate,
            posterUrl = if (!posterPath.isNullOrBlank()) "https://image.tmdb.org/t/p/w500$posterPath" else "",
            backdropUrl = if (!backdropPath.isNullOrBlank()) "https://image.tmdb.org/t/p/w1280$backdropPath" else "",
            runtime = runtimeStr,
            country = countries.joinToString(", "),
            ottPlatform = detectedOtt,
            cast = castList,
            imdbId = extImdbId,
            imdbLink = if (extImdbId.isNotBlank()) "https://www.imdb.com/title/$extImdbId" else "",
            imdbRating = ratingStr,
            genres = genresList,
            trailerUrl = trailerUrl,
            trailerSource = trailerSource,
            seasons = seasonsData,
            galleryImages = gallery
        )
    }

    /**
     * Automatically enriches any missing details on `content` (specifications, IMDb rating, OTT badge,
     * trailer, cast, runtime, country, release date, backdrop, and series seasons/episodes including Coming Soon)
     * and persists the enriched result to the 3-day cache (`movie_details_<id>`).
     */
    suspend fun enrichContentItem(
        context: Context,
        content: ContentItem,
        force: Boolean = false
    ): ContentItem = withContext(Dispatchers.IO) {
        val preMerged = if (!force) applyCachedEnrichment(context, content) else content
        if (!force && !needsEnrichment(preMerged)) {
            return@withContext preMerged
        }

        try {
            val forceType = if (preMerged.type.equals("series", ignoreCase = true)) "tv" else "movie"
            val cleanImdb = preMerged.imdbId.takeIf { it.startsWith("tt") }
                ?: Regex("""tt\d+""").find(preMerged.imdbUrl)?.value

            var matchedCandidate: TmdbSearchCandidate? = null
            if (!cleanImdb.isNullOrBlank()) {
                matchedCandidate = findTMDBByImdb(cleanImdb, forceType)
            }

            if (matchedCandidate == null && (preMerged.title.isNotBlank() || preMerged.secondTitle.isNotBlank())) {
                val yearStr = if (preMerged.year > 1900) preMerged.year.toString() else ""
                val searchResults = searchTMDBByTitle(
                    searchTitle = preMerged.title,
                    searchYear = yearStr,
                    forceType = forceType,
                    searchSecondTitle = preMerged.secondTitle
                )
                matchedCandidate = searchResults.firstOrNull()
            }

            if (matchedCandidate == null) {
                return@withContext preMerged
            }

            val fetched = fetchFullMediaDetails(
                context = context,
                tmdbId = matchedCandidate.id,
                type = matchedCandidate.type,
                searchTitle = preMerged.title,
                searchSecondTitle = preMerged.secondTitle,
                contentIdForCache = preMerged.id
            ) ?: return@withContext preMerged

            val updatedSeasons = mergeFetchedSeasonsIntoContent(
                content = preMerged,
                fetchedSeasons = fetched.seasons,
                includeDescriptions = true,
                includeReleaseDates = true,
                addUpcomingEpisodes = false
            )

            val updatedTrailers = preMerged.trailers.toMutableList()
            if (fetched.trailerUrl.isNotBlank() && updatedTrailers.none { it.url == fetched.trailerUrl }) {
                updatedTrailers.add(0, TrailerItem(id = "main", url = fetched.trailerUrl, title = "Official Trailer"))
            }
            updatedSeasons.forEach { s ->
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

            val enriched = preMerged.copy(
                secondTitle = preMerged.secondTitle.ifBlank { fetched.secondTitle },
                description = preMerged.description.ifBlank { fetched.description },
                releaseDate = preMerged.releaseDate.ifBlank { fetched.releaseDate },
                year = if (preMerged.year > 0) preMerged.year else (fetched.year.toIntOrNull() ?: 0),
                posterUrl = preMerged.posterUrl.ifBlank { fetched.posterUrl },
                backdropUrl = preMerged.backdropUrl.ifBlank { fetched.backdropUrl },
                runtime = preMerged.runtime.ifBlank { fetched.runtime },
                country = preMerged.country.ifBlank { fetched.country },
                cast = if (preMerged.cast.isNotEmpty()) preMerged.cast else fetched.cast,
                genres = if (preMerged.genres.isNotEmpty()) preMerged.genres else fetched.genres,
                imdbId = preMerged.imdbId.ifBlank { fetched.imdbId },
                imdbUrl = preMerged.imdbUrl.ifBlank { fetched.imdbLink },
                rating = preMerged.rating.ifBlank { fetched.imdbRating },
                ottPlatform = preMerged.ottPlatform.ifBlank { fetched.ottPlatform },
                trailerUrl = preMerged.trailerUrl.ifBlank { fetched.trailerUrl },
                trailers = updatedTrailers,
                seasons = updatedSeasons
            )

            saveEnrichedContentToCache(context, enriched)
            enriched
        } catch (e: Exception) {
            e.printStackTrace()
            preMerged
        }
    }

    fun mergeFetchedSeasonsIntoContent(
        content: ContentItem,
        fetchedSeasons: List<FetchedSeasonData>,
        includeDescriptions: Boolean = true,
        includeReleaseDates: Boolean = true,
        addUpcomingEpisodes: Boolean = false
    ): List<SeasonItem> {
        if (!content.type.equals("series", ignoreCase = true) || fetchedSeasons.isEmpty()) {
            return content.seasons
        }

        // Only populate seasons from TMDB when explicitly requested via MediaModal (addUpcomingEpisodes == true)
        if (content.seasons.isEmpty()) {
            if (!addUpcomingEpisodes) return content.seasons
            return fetchedSeasons.map { fs ->
                val isSeasonFuture = ContentFormatters.isFutureAirDate(fs.airDate)
                SeasonItem(
                    id = "s${fs.seasonNumber}",
                    seasonNumber = fs.seasonNumber,
                    title = if (fs.name.isNotBlank() && !fs.name.matches(Regex("""^Season\s+\d+$""", RegexOption.IGNORE_CASE))) fs.name else "Season ${fs.seasonNumber}",
                    year = fs.year.toIntOrNull(),
                    trailerUrl = fs.trailerUrl,
                    isUpcoming = isSeasonFuture || fs.episodes.isEmpty(),
                    episodes = fs.episodes.map { ep ->
                        ep.copy(
                            description = if (includeDescriptions) ep.description else "",
                            airDate = if (ep.isUpcoming || includeReleaseDates) ep.airDate else ""
                        )
                    }
                )
            }
        }

        val fetchedMap = fetchedSeasons.associateBy { it.seasonNumber }
        return content.seasons.map { existingSeason ->
            val fs = fetchedMap[existingSeason.seasonNumber] ?: return@map existingSeason
            val existingEpMap = existingSeason.episodes.associateBy { it.episodeNumber }.toMutableMap()
            val mergedEpisodes = mutableListOf<EpisodeItem>()

            for (tmdbEp in fs.episodes) {
                val existingEp = existingEpMap.remove(tmdbEp.episodeNumber)
                if (existingEp != null) {
                    val isTitlePlaceholder = existingEp.title.isBlank() ||
                            existingEp.title.matches(Regex("""^Episode\s+\d+$""", RegexOption.IGNORE_CASE))
                    val isDescPlaceholder = existingEp.description.isBlank() ||
                            existingEp.description.startsWith("episode", ignoreCase = true)
                    val effectiveAirDate = existingEp.airDate.ifBlank {
                        if (existingEp.isUpcoming || includeReleaseDates) tmdbEp.airDate else ""
                    }

                    mergedEpisodes.add(
                        existingEp.copy(
                            title = if (isTitlePlaceholder && tmdbEp.title.isNotBlank()) tmdbEp.title else existingEp.title,
                            description = if (isDescPlaceholder && includeDescriptions) tmdbEp.description else existingEp.description,
                            duration = existingEp.duration.ifBlank { tmdbEp.duration },
                            airDate = effectiveAirDate
                        )
                    )
                } else if (addUpcomingEpisodes) {
                    mergedEpisodes.add(
                        tmdbEp.copy(
                            description = if (includeDescriptions) tmdbEp.description else "",
                            airDate = if (tmdbEp.isUpcoming || includeReleaseDates) tmdbEp.airDate else "",
                            isUpcoming = true,
                            links = emptyList()
                        )
                    )
                }
            }

            existingEpMap.values.forEach { mergedEpisodes.add(it) }

            existingSeason.copy(
                year = existingSeason.year ?: fs.year.toIntOrNull(),
                trailerUrl = existingSeason.trailerUrl.ifBlank { fs.trailerUrl },
                episodes = mergedEpisodes.sortedBy { it.episodeNumber }
            )
        }
    }
}
