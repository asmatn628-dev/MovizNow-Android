package com.moviznow.app.data.repository

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class TmdbUpcomingItem(
    val id: Int,
    val title: String,
    val originalTitle: String = "",
    val mediaType: String, // "movie" or "tv"
    val posterUrl: String,
    val backdropUrl: String,
    val releaseDate: String,
    val ottReleaseDate: String = "",
    val hasOttDate: Boolean = false,
    val rating: Double,
    val voteCount: Int = 0,
    val overview: String,
    val genreIds: List<Int> = emptyList(),
    val genreNames: List<String> = emptyList(),
    val popularity: Double = 0.0
)

@Immutable
data class TmdbItemExtraDetails(
    val trailerYoutubeKey: String? = null,
    val galleryUrls: List<String> = emptyList(),
    val ottPlatform: String? = null
)

@Immutable
data class TmdbImageResult(
    val posters: List<String> = emptyList(),
    val backdrops: List<String> = emptyList()
)

private data class CachedTmdbResponse(
    val body: String,
    val timestamp: Long
)

class TmdbRepository {
    companion object {
        // Primary TMDB API Key from tmdbClient.ts / tmdbRouter.ts with fallback key
        private const val TMDB_API_KEY = "f71c2391161526fa9d19bd0b2759efaf"
        private const val FALLBACK_TMDB_API_KEY = "b9bd48a6fb2764f14bd8ef2c7b12ff07"
        private const val BASE_URL = "https://api.themoviedb.org/3"
        private const val IMAGE_BASE_URL = "https://image.tmdb.org/t/p/w500"
        private const val BACKDROP_BASE_URL = "https://image.tmdb.org/t/p/w780"
        private const val ORIGINAL_IMAGE_BASE_URL = "https://image.tmdb.org/t/p/original"

        // 15-minute client-side memory cache matching tmdbClient.ts
        private const val CLIENT_CACHE_TTL_MS = 15 * 60 * 1000L
        private val tmdbClientCache = ConcurrentHashMap<String, CachedTmdbResponse>()

        // 6-hour combined upcoming cache matching comingSoonService.ts
        private const val PREFS_NAME = "moviz_upcoming_cache_prefs"
        private const val CACHE_KEY_PREFIX = "moviz_upcoming_cache_v1"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private val memoryUpcomingCache = ConcurrentHashMap<String, Pair<Long, List<TmdbUpcomingItem>>>()

        private val GENRE_MAP = mapOf(
            28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
            80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
            14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
            9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 10770 to "TV Movie",
            53 to "Thriller", 10752 to "War", 37 to "Western",
            10759 to "Action & Adventure", 10762 to "Kids", 10765 to "Sci-Fi & Fantasy",
            10768 to "War & Politics"
        )

        fun getTMDBGenreNames(genreIds: List<Int>): List<String> {
            return genreIds.mapNotNull { GENRE_MAP[it] }
        }

        private fun getTodayString(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(Date())
        }

        /**
         * Fetches a TMDB endpoint with 15-minute client-side memory cache and dual API key fallback.
         */
        fun fetchTmdbRaw(
            endpointPath: String,
            queryParams: Map<String, String> = emptyMap(),
            forceRefresh: Boolean = false
        ): JSONObject? {
            val cleanPath = endpointPath.trimStart('/')
            val sortedParams = queryParams.entries
                .filter { it.key != "api_key" && it.value.isNotBlank() }
                .sortedBy { it.key }
                .joinToString("&") { (k, v) ->
                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                }
            val cacheKey = "$cleanPath?$sortedParams"

            if (!forceRefresh) {
                val cached = tmdbClientCache[cacheKey]
                if (cached != null && (System.currentTimeMillis() - cached.timestamp) < CLIENT_CACHE_TTL_MS) {
                    return try {
                        JSONObject(cached.body)
                    } catch (_: Exception) {
                        null
                    }
                }
            }

            val keysToTry = listOf(TMDB_API_KEY, FALLBACK_TMDB_API_KEY)
            for (apiKey in keysToTry) {
                try {
                    val fullQuery = if (sortedParams.isNotEmpty()) {
                        "$sortedParams&api_key=$apiKey"
                    } else {
                        "api_key=$apiKey"
                    }
                    val targetUrl = "$BASE_URL/$cleanPath?$fullQuery"
                    val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                        requestMethod = "GET"
                        setRequestProperty("Accept", "application/json")
                    }
                    if (conn.responseCode == 200) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(body)
                        if (tmdbClientCache.size > 300) {
                            tmdbClientCache.keys.firstOrNull()?.let { tmdbClientCache.remove(it) }
                        }
                        tmdbClientCache[cacheKey] = CachedTmdbResponse(body, System.currentTimeMillis())
                        return json
                    }
                } catch (_: Exception) {
                    // Try fallback key
                }
            }
            return null
        }

        suspend fun fetchImages(
            title: String,
            year: Int = 0,
            type: String = "movie",
            imdbId: String = ""
        ): TmdbImageResult = withContext(Dispatchers.IO) {
            try {
                val mediaType = if (type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)) "tv" else "movie"
                var tmdbId: Int? = null

                if (imdbId.startsWith("tt")) {
                    val json = fetchTmdbRaw("find/$imdbId", mapOf("external_source" to "imdb_id"))
                    if (json != null) {
                        val arr = if (mediaType == "tv") json.optJSONArray("tv_results") else json.optJSONArray("movie_results")
                        if (arr != null && arr.length() > 0) {
                            tmdbId = arr.optJSONObject(0)?.optInt("id")
                        }
                    }
                }

                if (tmdbId == null && title.isNotBlank()) {
                    val params = mutableMapOf("query" to title)
                    if (year > 1900) {
                        if (mediaType == "tv") params["first_air_date_year"] = year.toString()
                        else params["year"] = year.toString()
                    }
                    val json = fetchTmdbRaw("search/$mediaType", params)
                    val arr = json?.optJSONArray("results")
                    if (arr != null && arr.length() > 0) {
                        tmdbId = arr.optJSONObject(0)?.optInt("id")
                    }
                }

                if (tmdbId == null) return@withContext TmdbImageResult()

                val json = fetchTmdbRaw("$mediaType/$tmdbId/images", mapOf("include_image_language" to "en,null"))
                    ?: return@withContext TmdbImageResult()

                val posters = mutableListOf<String>()
                val backdrops = mutableListOf<String>()
                val postersArr = json.optJSONArray("posters")
                if (postersArr != null) {
                    for (i in 0 until minOf(postersArr.length(), 15)) {
                        val path = postersArr.optJSONObject(i)?.optString("file_path").orEmpty()
                        if (path.isNotBlank()) posters.add("$BACKDROP_BASE_URL$path")
                    }
                }
                val backdropsArr = json.optJSONArray("backdrops")
                if (backdropsArr != null) {
                    for (i in 0 until minOf(backdropsArr.length(), 15)) {
                        val path = backdropsArr.optJSONObject(i)?.optString("file_path").orEmpty()
                        if (path.isNotBlank()) backdrops.add("$BACKDROP_BASE_URL$path")
                    }
                }
                TmdbImageResult(posters = posters, backdrops = backdrops)
            } catch (e: Exception) {
                TmdbImageResult()
            }
        }
    }

    /**
     * 1. Fetch upcoming movies with Digital/OTT releases starting today onwards (matching comingSoonService.ts)
     */
    suspend fun fetchUpcomingMovies(page: Int = 1, forceRefresh: Boolean = false): List<TmdbUpcomingItem> = withContext(Dispatchers.IO) {
        try {
            val today = getTodayString()
            val discoverJson = fetchTmdbRaw(
                "discover/movie",
                mapOf(
                    "language" to "en-US",
                    "sort_by" to "popularity.desc",
                    "include_adult" to "false",
                    "page" to page.toString(),
                    "with_release_type" to "4", // Digital / OTT
                    "release_date.gte" to today
                ),
                forceRefresh = forceRefresh
            )

            val rawMovies = mutableListOf<JSONObject>()
            val existingIds = HashSet<Int>()

            val discoverResults = discoverJson?.optJSONArray("results")
            if (discoverResults != null) {
                for (i in 0 until discoverResults.length()) {
                    val obj = discoverResults.optJSONObject(i) ?: continue
                    val id = obj.optInt("id")
                    if (id > 0 && existingIds.add(id)) {
                        rawMovies.add(obj)
                    }
                }
            }

            if (rawMovies.size < 8) {
                val upJson = fetchTmdbRaw(
                    "movie/upcoming",
                    mapOf(
                        "language" to "en-US",
                        "page" to page.toString()
                    ),
                    forceRefresh = forceRefresh
                )
                val upResults = upJson?.optJSONArray("results")
                if (upResults != null) {
                    for (i in 0 until upResults.length()) {
                        val obj = upResults.optJSONObject(i) ?: continue
                        val id = obj.optInt("id")
                        if (id > 0 && existingIds.add(id)) {
                            rawMovies.add(obj)
                        }
                    }
                }
            }

            rawMovies.take(20).mapNotNull { item ->
                parseTmdbUpcomingObject(item, "movie")
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 2. Fetch upcoming TV series whose release date is today or future (matching comingSoonService.ts)
     */
    suspend fun fetchUpcomingTV(page: Int = 1, forceRefresh: Boolean = false): List<TmdbUpcomingItem> = withContext(Dispatchers.IO) {
        try {
            val today = getTodayString()
            val discoverJson = fetchTmdbRaw(
                "discover/tv",
                mapOf(
                    "language" to "en-US",
                    "sort_by" to "popularity.desc",
                    "include_null_first_air_dates" to "false",
                    "page" to page.toString(),
                    "first_air_date.gte" to today
                ),
                forceRefresh = forceRefresh
            )

            val rawShows = mutableListOf<JSONObject>()
            val existingIds = HashSet<Int>()
            val results = discoverJson?.optJSONArray("results")
            if (results != null) {
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val id = obj.optInt("id")
                    val firstAirDate = obj.optString("first_air_date", "")
                    if (id > 0 && existingIds.add(id) && (firstAirDate.isBlank() || firstAirDate >= today)) {
                        rawShows.add(obj)
                    }
                }
            }

            if (rawShows.size < 8) {
                val onAirJson = fetchTmdbRaw(
                    "tv/on_the_air",
                    mapOf(
                        "language" to "en-US",
                        "page" to page.toString()
                    ),
                    forceRefresh = forceRefresh
                )
                val onAirResults = onAirJson?.optJSONArray("results")
                if (onAirResults != null) {
                    for (i in 0 until onAirResults.length()) {
                        val obj = onAirResults.optJSONObject(i) ?: continue
                        val id = obj.optInt("id")
                        if (id > 0 && existingIds.add(id)) {
                            rawShows.add(obj)
                        }
                    }
                }
            }

            rawShows.take(20).mapNotNull { item ->
                parseTmdbUpcomingObject(item, "tv")
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 3. Combined & sorted chronologically with 6-hour caching (matching fetchUpcomingCombined in comingSoonService.ts)
     */
    suspend fun fetchUpcomingCombined(
        context: Context? = null,
        filter: String = "all",
        forceRefresh: Boolean = false
    ): List<TmdbUpcomingItem> = withContext(Dispatchers.IO) {
        val normalizedFilter = when (filter.lowercase()) {
            "movie", "movies" -> "movie"
            "tv", "series" -> "tv"
            else -> "all"
        }
        val cacheKey = "${CACHE_KEY_PREFIX}_$normalizedFilter"
        val now = System.currentTimeMillis()

        if (!forceRefresh) {
            memoryUpcomingCache[cacheKey]?.let { (ts, cachedList) ->
                if (now - ts < CACHE_TTL_MS && cachedList.isNotEmpty()) {
                    return@withContext cachedList
                }
            }
            if (context != null) {
                loadFromDiskCache(context, cacheKey, now)?.let { diskList ->
                    if (diskList.isNotEmpty()) {
                        memoryUpcomingCache[cacheKey] = now to diskList
                        return@withContext diskList
                    }
                }
            }
        }

        val combined = coroutineScope {
            when (normalizedFilter) {
                "movie" -> fetchUpcomingMovies(1, forceRefresh)
                "tv" -> fetchUpcomingTV(1, forceRefresh)
                else -> {
                    val moviesDef = async { fetchUpcomingMovies(1, forceRefresh) }
                    val tvDef = async { fetchUpcomingTV(1, forceRefresh) }
                    moviesDef.await() + tvDef.await()
                }
            }
        }

        // Sort by upcoming date ascending first, then by popularity descending (matching comingSoonService.ts)
        val sorted = combined
            .distinctBy { "${it.mediaType}_${it.id}" }
            .sortedWith { a, b ->
                if (a.releaseDate.isNotBlank() && b.releaseDate.isNotBlank()) {
                    val cmp = a.releaseDate.compareTo(b.releaseDate)
                    if (cmp != 0) cmp else b.popularity.compareTo(a.popularity)
                } else {
                    b.popularity.compareTo(a.popularity)
                }
            }

        if (sorted.isNotEmpty()) {
            memoryUpcomingCache[cacheKey] = now to sorted
            if (context != null) {
                saveToDiskCache(context, cacheKey, now, sorted)
            }
        }

        sorted
    }

    /**
     * Backward-compatible entry point used by ComingSoonSection
     */
    suspend fun fetchComingSoon(
        forceRefresh: Boolean = false,
        context: Context? = null,
        filter: String = "all"
    ): List<TmdbUpcomingItem> {
        return fetchUpcomingCombined(context = context, filter = filter, forceRefresh = forceRefresh)
    }

    /**
     * 4. Fetch official YouTube Trailer (matching fetchTMDBTrailer in comingSoonService.ts)
     */
    suspend fun fetchTMDBTrailer(id: Int, type: String): String? = withContext(Dispatchers.IO) {
        try {
            val mediaType = if (type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)) "tv" else "movie"
            val json = fetchTmdbRaw("$mediaType/$id/videos", mapOf("language" to "en-US")) ?: return@withContext null
            val videos = json.optJSONArray("videos")?.let { it } ?: json.optJSONArray("results") ?: return@withContext null
            var officialKey: String? = null
            var fallbackKey: String? = null
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                val site = v.optString("site")
                val vType = v.optString("type")
                val key = v.optString("key")
                if (site.equals("YouTube", ignoreCase = true) && key.isNotBlank()) {
                    if (vType.equals("Trailer", ignoreCase = true)) {
                        officialKey = key
                        break
                    } else if (fallbackKey == null) {
                        fallbackKey = key
                    }
                }
            }
            officialKey ?: fallbackKey
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchItemExtraDetails(id: Int, mediaType: String): TmdbItemExtraDetails = withContext(Dispatchers.IO) {
        try {
            val cleanType = if (mediaType.equals("series", ignoreCase = true) || mediaType.equals("tv", ignoreCase = true)) "tv" else "movie"
            val json = fetchTmdbRaw(
                "$cleanType/$id",
                mapOf(
                    "append_to_response" to "videos,images,watch/providers",
                    "include_image_language" to "en,null"
                )
            ) ?: return@withContext TmdbItemExtraDetails()

            // Parse YouTube trailer
            var trailerKey: String? = null
            val videosObj = json.optJSONObject("videos")
            val videoResults = videosObj?.optJSONArray("results")
            if (videoResults != null) {
                for (i in 0 until videoResults.length()) {
                    val v = videoResults.optJSONObject(i) ?: continue
                    val site = v.optString("site")
                    val type = v.optString("type")
                    val key = v.optString("key")
                    if (site.equals("YouTube", ignoreCase = true) && key.isNotBlank()) {
                        if (type.equals("Trailer", ignoreCase = true)) {
                            trailerKey = key
                            break
                        } else if (trailerKey == null) {
                            trailerKey = key
                        }
                    }
                }
            }

            // Parse Gallery images (posters + backdrops)
            val gallery = mutableListOf<String>()
            val imagesObj = json.optJSONObject("images")
            val postersArr = imagesObj?.optJSONArray("posters")
            if (postersArr != null) {
                for (i in 0 until minOf(postersArr.length(), 10)) {
                    val filePath = postersArr.optJSONObject(i)?.optString("file_path").orEmpty()
                    if (filePath.isNotBlank()) {
                        gallery.add("$BACKDROP_BASE_URL$filePath")
                    }
                }
            }
            val backdropsArr = imagesObj?.optJSONArray("backdrops")
            if (backdropsArr != null) {
                for (i in 0 until minOf(backdropsArr.length(), 10)) {
                    val filePath = backdropsArr.optJSONObject(i)?.optString("file_path").orEmpty()
                    if (filePath.isNotBlank()) {
                        gallery.add("$BACKDROP_BASE_URL$filePath")
                    }
                }
            }

            // Parse OTT Watch Provider / Network
            var ottName: String? = null
            val networksArr = json.optJSONArray("networks")
            if (networksArr != null && networksArr.length() > 0) {
                ottName = networksArr.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
            }
            if (ottName == null) {
                val providersResults = json.optJSONObject("watch/providers")?.optJSONObject("results")
                val regionObj = providersResults?.optJSONObject("US")
                    ?: providersResults?.optJSONObject("IN")
                    ?: providersResults?.optJSONObject("PK")
                    ?: providersResults?.optJSONObject("GB")
                val flatrate = regionObj?.optJSONArray("flatrate")
                if (flatrate != null && flatrate.length() > 0) {
                    ottName = flatrate.optJSONObject(0)?.optString("provider_name")?.takeIf { it.isNotBlank() }
                }
            }

            TmdbItemExtraDetails(
                trailerYoutubeKey = trailerKey,
                galleryUrls = gallery.distinct(),
                ottPlatform = ottName
            )
        } catch (e: Exception) {
            TmdbItemExtraDetails()
        }
    }

    private fun parseTmdbUpcomingObject(obj: JSONObject, mediaType: String): TmdbUpcomingItem? {
        val id = obj.optInt("id")
        if (id <= 0) return null

        val title = if (mediaType == "movie") {
            obj.optString("title").ifBlank { obj.optString("original_title") }
        } else {
            obj.optString("name").ifBlank { obj.optString("original_name") }
        }.ifBlank { "Untitled" }

        val originalTitle = if (mediaType == "movie") {
            obj.optString("original_title", "")
        } else {
            obj.optString("original_name", "")
        }

        val rawPoster = obj.optString("poster_path", "").takeIf { it.isNotBlank() && it != "null" }
        val rawBackdrop = obj.optString("backdrop_path", "").takeIf { it.isNotBlank() && it != "null" }

        val posterUrl = if (rawPoster != null) "$IMAGE_BASE_URL$rawPoster" else ""
        val backdropUrl = when {
            rawBackdrop != null -> "$ORIGINAL_IMAGE_BASE_URL$rawBackdrop"
            rawPoster != null -> "$IMAGE_BASE_URL$rawPoster"
            else -> ""
        }

        val releaseDate = if (mediaType == "movie") {
            obj.optString("release_date", "").takeIf { it != "null" }.orEmpty()
        } else {
            obj.optString("first_air_date", "").takeIf { it != "null" }.orEmpty()
        }

        val genreIdsArray = obj.optJSONArray("genre_ids")
        val genreIds = mutableListOf<Int>()
        if (genreIdsArray != null) {
            for (g in 0 until genreIdsArray.length()) {
                val gId = genreIdsArray.optInt(g)
                if (gId > 0) genreIds.add(gId)
            }
        }
        val genreNames = getTMDBGenreNames(genreIds)

        return TmdbUpcomingItem(
            id = id,
            title = title,
            originalTitle = originalTitle,
            mediaType = mediaType,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            releaseDate = releaseDate,
            ottReleaseDate = releaseDate,
            hasOttDate = releaseDate.isNotBlank(),
            rating = obj.optDouble("vote_average", 0.0),
            voteCount = obj.optInt("vote_count", 0),
            overview = obj.optString("overview", ""),
            genreIds = genreIds,
            genreNames = genreNames,
            popularity = obj.optDouble("popularity", 0.0)
        )
    }

    private fun loadFromDiskCache(context: Context, key: String, now: Long): List<TmdbUpcomingItem>? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(key, null) ?: return null
            val root = JSONObject(raw)
            val timestamp = root.optLong("timestamp", 0L)
            if (now - timestamp >= CACHE_TTL_MS) return null
            val dataArr = root.optJSONArray("data") ?: return null
            val list = mutableListOf<TmdbUpcomingItem>()
            for (i in 0 until dataArr.length()) {
                val o = dataArr.optJSONObject(i) ?: continue
                val gIdsArr = o.optJSONArray("genreIds")
                val gIds = mutableListOf<Int>()
                if (gIdsArr != null) {
                    for (j in 0 until gIdsArr.length()) gIds.add(gIdsArr.optInt(j))
                }
                val gNamesArr = o.optJSONArray("genres")
                val gNames = mutableListOf<String>()
                if (gNamesArr != null) {
                    for (j in 0 until gNamesArr.length()) gNames.add(gNamesArr.optString(j))
                }
                list.add(
                    TmdbUpcomingItem(
                        id = o.optInt("id"),
                        title = o.optString("title"),
                        originalTitle = o.optString("originalTitle"),
                        mediaType = o.optString("type", o.optString("mediaType", "movie")),
                        posterUrl = o.optString("posterPath", o.optString("posterUrl", "")),
                        backdropUrl = o.optString("backdropPath", o.optString("backdropUrl", "")),
                        releaseDate = o.optString("releaseDate", ""),
                        ottReleaseDate = o.optString("ottReleaseDate", ""),
                        hasOttDate = o.optBoolean("hasOttDate", false),
                        rating = o.optDouble("voteAverage", o.optDouble("rating", 0.0)),
                        voteCount = o.optInt("voteCount", 0),
                        overview = o.optString("overview", ""),
                        genreIds = gIds,
                        genreNames = gNames.ifEmpty { getTMDBGenreNames(gIds) },
                        popularity = o.optDouble("popularity", 0.0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            null
        }
    }

    private fun saveToDiskCache(context: Context, key: String, timestamp: Long, items: List<TmdbUpcomingItem>) {
        try {
            val dataArr = JSONArray()
            items.forEach { item ->
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("originalTitle", item.originalTitle)
                    put("type", item.mediaType)
                    put("posterPath", item.posterUrl)
                    put("backdropPath", item.backdropUrl)
                    put("overview", item.overview)
                    put("releaseDate", item.releaseDate)
                    put("ottReleaseDate", item.ottReleaseDate)
                    put("hasOttDate", item.hasOttDate)
                    put("voteAverage", item.rating)
                    put("voteCount", item.voteCount)
                    put("popularity", item.popularity)
                    put("genreIds", JSONArray(item.genreIds))
                    put("genres", JSONArray(item.genreNames))
                }
                dataArr.put(obj)
            }
            val root = JSONObject().apply {
                put("timestamp", timestamp)
                put("data", dataArr)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(key, root.toString())
                .apply()
        } catch (_: Exception) {}
    }
}
