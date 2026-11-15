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
    val ottPlatform: String? = null,
    val rating: Double,
    val voteCount: Int = 0,
    val overview: String,
    val genreIds: List<Int> = emptyList(),
    val genreNames: List<String> = emptyList(),
    val popularity: Double = 0.0
)

@Immutable
data class TmdbUpcomingFetchResult(
    val items: List<TmdbUpcomingItem>,
    val error: String? = null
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

private data class UpcomingQueryOutcome(
    val items: List<TmdbUpcomingItem>,
    val hadNetworkSuccess: Boolean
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

        // 6-hour combined upcoming cache matching src/services/tmdb.ts (v3 invalidates old v1 poisoned caches)
        private const val PREFS_NAME = "moviz_upcoming_cache_prefs"
        private const val CACHE_KEY_PREFIX = "tmdb_upcoming_cache_v3"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private val memoryUpcomingCache = ConcurrentHashMap<String, Pair<Long, List<TmdbUpcomingItem>>>()

        private val MAJOR_OTT_PRODUCTION_PLATFORMS = setOf(
            "Netflix", "Amazon Prime", "Disney+", "Apple TV+", "HBO Max", "Hulu",
            "Paramount+", "Peacock", "JioCinema", "Hotstar", "Zee5", "SonyLIV",
            "Lionsgate Play", "Rakuten Viki", "Crunchyroll"
        )

        private val PRIORITY_PROVIDER_COUNTRIES = listOf(
            "US", "IN", "PK", "GB", "CA", "AU", "DE", "FR", "BR", "JP", "KR", "ES", "IT"
        )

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

        fun normalizeOttPlatformName(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val str = raw.trim()
            val lower = str.lowercase(Locale.US)
            return when {
                lower.contains("netflix") -> "Netflix"
                lower.contains("amazon") || lower.contains("prime video") || lower.contains("prime") -> "Amazon Prime"
                lower.contains("disney+") || lower.contains("disney plus") || lower.contains("disney") -> "Disney+"
                lower.contains("apple tv") || lower.contains("apple") -> "Apple TV+"
                lower.contains("hbo") || lower.contains("max") -> "HBO Max"
                lower.contains("hulu") -> "Hulu"
                lower.contains("paramount") -> "Paramount+"
                lower.contains("peacock") -> "Peacock"
                lower.contains("jiocinema") || lower.contains("jio cinema") || lower.contains("jio") -> "JioCinema"
                lower.contains("hotstar") -> "Hotstar"
                lower.contains("zee5") -> "Zee5"
                lower.contains("sonyliv") || lower.contains("sony liv") -> "SonyLIV"
                lower.contains("lionsgate") -> "Lionsgate Play"
                lower.contains("viki") || lower.contains("rakuten") -> "Rakuten Viki"
                lower.contains("crunchyroll") -> "Crunchyroll"
                lower.contains("aha") -> "Aha"
                lower.contains("hoichoi") -> "Hoichoi"
                lower.contains("sun nxt") || lower.contains("sunnxt") -> "Sun NXT"
                lower.contains("mx player") || lower.contains("mxplayer") -> "MX Player"
                lower.contains("shemaroo") -> "ShemarooMe"
                lower.contains("chaupal") -> "Chaupal"
                str.length > 20 -> str.take(20)
                else -> str
            }
        }

        fun extractOttPlatformFromTMDBDetails(details: JSONObject?): String? {
            if (details == null) return null

            // 1. Networks array (especially for TV shows)
            val networks = details.optJSONArray("networks")
            if (networks != null) {
                for (i in 0 until networks.length()) {
                    val name = networks.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                    val norm = normalizeOttPlatformName(name)
                    if (norm != null) return norm
                }
            }

            // 2. watch/providers or watch_providers or providers
            val providersObj = details.optJSONObject("watch/providers")?.optJSONObject("results")
                ?: details.optJSONObject("watch_providers")?.optJSONObject("results")
                ?: details.optJSONObject("providers")?.optJSONObject("results")
            if (providersObj != null) {
                val allCountries = LinkedHashSet<String>(PRIORITY_PROVIDER_COUNTRIES)
                val keys = providersObj.keys()
                while (keys.hasNext()) {
                    allCountries.add(keys.next())
                }

                for (countryCode in allCountries) {
                    val cData = providersObj.optJSONObject(countryCode) ?: continue
                    val tiers = listOf("flatrate", "free", "ads", "buy")
                    for (tier in tiers) {
                        val arr = cData.optJSONArray(tier) ?: continue
                        for (i in 0 until arr.length()) {
                            val pName = arr.optJSONObject(i)?.optString("provider_name")?.takeIf { it.isNotBlank() }
                            val norm = normalizeOttPlatformName(pName)
                            if (norm != null) return norm
                        }
                    }
                }
            }

            // 3. Production Companies
            val prodCompanies = details.optJSONArray("production_companies")
            if (prodCompanies != null) {
                for (i in 0 until prodCompanies.length()) {
                    val pcName = prodCompanies.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                    val norm = normalizeOttPlatformName(pcName)
                    if (norm != null && MAJOR_OTT_PRODUCTION_PLATFORMS.contains(norm)) {
                        return norm
                    }
                }
            }

            return null
        }

        fun getBestTrailerKeyFromVideos(videos: JSONArray?): String? {
            if (videos == null || videos.length() == 0) return null
            val youtubeVideos = mutableListOf<JSONObject>()
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                val site = v.optString("site")
                val key = v.optString("key")
                if (site.equals("YouTube", ignoreCase = true) && key.isNotBlank()) {
                    youtubeVideos.add(v)
                }
            }
            if (youtubeVideos.isEmpty()) return null

            val hindiVideos = youtubeVideos.filter { it.optString("iso_639_1").equals("hi", ignoreCase = true) }
            val englishVideos = youtubeVideos.filter {
                val iso = it.optString("iso_639_1")
                iso.equals("en", ignoreCase = true) || iso.equals("en-US", ignoreCase = true)
            }

            fun searchInSet(set: List<JSONObject>): JSONObject? {
                if (set.isEmpty()) return null
                return set.firstOrNull { it.optString("type").equals("Trailer", true) && it.optBoolean("official", false) }
                    ?: set.firstOrNull { it.optString("type").equals("Trailer", true) }
                    ?: set.firstOrNull { it.optString("type").equals("Teaser", true) && it.optBoolean("official", false) }
                    ?: set.firstOrNull { it.optString("type").equals("Teaser", true) }
                    ?: set.firstOrNull {
                        val t = it.optString("type")
                        t.equals("Clip", true) || t.equals("Featurette", true)
                    }
                    ?: set.firstOrNull()
            }

            val best = searchInSet(hindiVideos) ?: searchInSet(englishVideos) ?: searchInSet(youtubeVideos)
            return best?.optString("key")?.takeIf { it.isNotBlank() }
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

        private fun fetchKinoCheckTrailerKey(tmdbId: Int, mediaType: String): String? {
            val endpoint = if (mediaType == "tv") "shows" else "movies"
            val languages = listOf("hi", "en", "")
            for (lang in languages) {
                try {
                    val langParam = if (lang.isNotEmpty()) "&language=$lang" else ""
                    val url = "https://api.kinocheck.de/$endpoint?tmdb_id=$tmdbId$langParam"
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                        requestMethod = "GET"
                        setRequestProperty("Accept", "application/json")
                    }
                    if (conn.responseCode == 200) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(body)
                        val ytId = json.optJSONObject("trailer")?.optString("youtube_video_id").orEmpty()
                        if (ytId.isNotBlank()) return ytId
                    }
                } catch (_: Exception) {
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

                var json = fetchTmdbRaw("$mediaType/$tmdbId/images", mapOf("include_image_language" to "en,hi,null"))
                val hasFilteredResults = (json?.optJSONArray("posters")?.length() ?: 0) > 0 ||
                    (json?.optJSONArray("backdrops")?.length() ?: 0) > 0
                if (!hasFilteredResults) {
                    val unfiltered = fetchTmdbRaw("$mediaType/$tmdbId/images")
                    if (unfiltered != null) json = unfiltered
                }
                if (json == null) return@withContext TmdbImageResult()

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
                        if (path.isNotBlank()) backdrops.add("$ORIGINAL_IMAGE_BASE_URL$path")
                    }
                }
                TmdbImageResult(posters = posters, backdrops = backdrops)
            } catch (e: Exception) {
                TmdbImageResult()
            }
        }
    }

    private suspend fun fetchUpcomingMoviesInternal(
        page: Int = 1,
        forceRefresh: Boolean = false
    ): UpcomingQueryOutcome = withContext(Dispatchers.IO) {
        try {
            val today = getTodayString()
            val discoverJson = fetchTmdbRaw(
                "discover/movie",
                mapOf(
                    "language" to "en-US",
                    "sort_by" to "popularity.desc",
                    "include_adult" to "false",
                    "include_video" to "false",
                    "page" to page.toString(),
                    "with_release_type" to "4", // Digital / OTT
                    "release_date.gte" to today
                ),
                forceRefresh = forceRefresh
            )

            var hadNetworkSuccess = discoverJson != null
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
                if (upJson != null) hadNetworkSuccess = true
                val upResults = upJson?.optJSONArray("results")
                if (upResults != null) {
                    for (i in 0 until upResults.length()) {
                        val obj = upResults.optJSONObject(i) ?: continue
                        val id = obj.optInt("id")
                        val rDate = obj.optString("release_date", "").takeIf { it != "null" }.orEmpty()
                        if (id > 0 && rDate.isNotBlank() && rDate >= today && existingIds.add(id)) {
                            rawMovies.add(obj)
                        }
                    }
                }
            }

            val formattedMovies = rawMovies
                .take(15)
                .mapNotNull { item -> parseTmdbUpcomingObject(item, "movie") }
                .sortedWith { a, b ->
                    when {
                        a.hasOttDate && b.hasOttDate && a.ottReleaseDate.isNotBlank() && b.ottReleaseDate.isNotBlank() ->
                            a.ottReleaseDate.compareTo(b.ottReleaseDate)
                        a.hasOttDate -> -1
                        b.hasOttDate -> 1
                        else -> b.popularity.compareTo(a.popularity)
                    }
                }

            UpcomingQueryOutcome(items = formattedMovies, hadNetworkSuccess = hadNetworkSuccess)
        } catch (_: Exception) {
            UpcomingQueryOutcome(items = emptyList(), hadNetworkSuccess = false)
        }
    }

    /**
     * 1. Fetch upcoming movies with Digital/OTT releases starting today onwards (matching src/services/tmdb.ts)
     */
    suspend fun fetchUpcomingMovies(page: Int = 1, forceRefresh: Boolean = false): List<TmdbUpcomingItem> {
        return fetchUpcomingMoviesInternal(page, forceRefresh).items
    }

    private suspend fun fetchUpcomingTVInternal(
        page: Int = 1,
        forceRefresh: Boolean = false
    ): UpcomingQueryOutcome = withContext(Dispatchers.IO) {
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

            var hadNetworkSuccess = discoverJson != null
            val rawShows = mutableListOf<JSONObject>()
            val existingIds = HashSet<Int>()
            val results = discoverJson?.optJSONArray("results")
            if (results != null) {
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val id = obj.optInt("id")
                    val firstAirDate = obj.optString("first_air_date", "").takeIf { it != "null" }.orEmpty()
                    if (id > 0 && firstAirDate.isNotBlank() && firstAirDate >= today && existingIds.add(id)) {
                        rawShows.add(obj)
                    }
                }
            }

            if (rawShows.size < 8 && page == 1) {
                val onAirJson = fetchTmdbRaw(
                    "tv/on_the_air",
                    mapOf(
                        "language" to "en-US",
                        "page" to "1"
                    ),
                    forceRefresh = forceRefresh
                )
                if (onAirJson != null) hadNetworkSuccess = true
                val onAirResults = onAirJson?.optJSONArray("results")
                if (onAirResults != null) {
                    for (i in 0 until onAirResults.length()) {
                        val obj = onAirResults.optJSONObject(i) ?: continue
                        val id = obj.optInt("id")
                        val firstAirDate = obj.optString("first_air_date", "").takeIf { it != "null" }.orEmpty()
                        if (id > 0 && firstAirDate.isNotBlank() && firstAirDate >= today && existingIds.add(id)) {
                            rawShows.add(obj)
                        }
                    }
                }
            }

            val formattedShows = rawShows
                .filter { obj ->
                    val firstAirDate = obj.optString("first_air_date", "").takeIf { it != "null" }.orEmpty()
                    firstAirDate.isNotBlank() && firstAirDate >= today
                }
                .take(15)
                .mapNotNull { item -> parseTmdbUpcomingObject(item, "tv") }
                .sortedWith { a, b ->
                    if (a.releaseDate.isNotBlank() && b.releaseDate.isNotBlank()) {
                        a.releaseDate.compareTo(b.releaseDate)
                    } else {
                        b.popularity.compareTo(a.popularity)
                    }
                }

            UpcomingQueryOutcome(items = formattedShows, hadNetworkSuccess = hadNetworkSuccess)
        } catch (_: Exception) {
            UpcomingQueryOutcome(items = emptyList(), hadNetworkSuccess = false)
        }
    }

    /**
     * 2. Fetch upcoming TV series whose air/OTT release date is today or in the future (matching src/services/tmdb.ts)
     */
    suspend fun fetchUpcomingTV(page: Int = 1, forceRefresh: Boolean = false): List<TmdbUpcomingItem> {
        return fetchUpcomingTVInternal(page, forceRefresh).items
    }

    /**
     * 3. Combined & sorted chronologically with 6-hour caching and error status (matching src/services/tmdb.ts + ComingSoonSection.tsx)
     */
    suspend fun fetchUpcomingCombinedWithStatus(
        context: Context? = null,
        filter: String = "all",
        forceRefresh: Boolean = false
    ): TmdbUpcomingFetchResult = withContext(Dispatchers.IO) {
        val normalizedFilter = when (filter.lowercase(Locale.US)) {
            "movie", "movies" -> "movie"
            "tv", "series" -> "tv"
            else -> "all"
        }
        val cacheKey = "${CACHE_KEY_PREFIX}_$normalizedFilter"
        val now = System.currentTimeMillis()

        if (!forceRefresh) {
            memoryUpcomingCache[cacheKey]?.let { (ts, cachedList) ->
                if (now - ts < CACHE_TTL_MS && cachedList.isNotEmpty()) {
                    return@withContext TmdbUpcomingFetchResult(items = cachedList, error = null)
                }
            }
            if (context != null) {
                loadFromDiskCache(context, cacheKey, now)?.let { diskList ->
                    if (diskList.isNotEmpty()) {
                        memoryUpcomingCache[cacheKey] = now to diskList
                        return@withContext TmdbUpcomingFetchResult(items = diskList, error = null)
                    }
                }
            }
        }

        val outcome = coroutineScope {
            when (normalizedFilter) {
                "movie" -> fetchUpcomingMoviesInternal(1, forceRefresh)
                "tv" -> fetchUpcomingTVInternal(1, forceRefresh)
                else -> {
                    val moviesDef = async { fetchUpcomingMoviesInternal(1, forceRefresh) }
                    val tvDef = async { fetchUpcomingTVInternal(1, forceRefresh) }
                    val mRes = moviesDef.await()
                    val tvRes = tvDef.await()
                    val combined = (mRes.items + tvRes.items)
                        .distinctBy { "${it.mediaType}_${it.id}" }
                        .sortedWith { a, b ->
                            when {
                                a.hasOttDate && b.hasOttDate && a.releaseDate.isNotBlank() && b.releaseDate.isNotBlank() ->
                                    a.releaseDate.compareTo(b.releaseDate)
                                a.hasOttDate -> -1
                                b.hasOttDate -> 1
                                else -> b.popularity.compareTo(a.popularity)
                            }
                        }
                    UpcomingQueryOutcome(
                        items = combined,
                        hadNetworkSuccess = mRes.hadNetworkSuccess || tvRes.hadNetworkSuccess
                    )
                }
            }
        }

        if (outcome.items.isNotEmpty()) {
            memoryUpcomingCache[cacheKey] = now to outcome.items
            if (context != null) {
                saveToDiskCache(context, cacheKey, now, outcome.items)
            }
            TmdbUpcomingFetchResult(items = outcome.items, error = null)
        } else if (!outcome.hadNetworkSuccess) {
            TmdbUpcomingFetchResult(
                items = emptyList(),
                error = "Failed to fetch upcoming titles from TMDB."
            )
        } else {
            TmdbUpcomingFetchResult(
                items = emptyList(),
                error = "No upcoming releases found at this moment."
            )
        }
    }

    suspend fun fetchUpcomingCombined(
        context: Context? = null,
        filter: String = "all",
        forceRefresh: Boolean = false
    ): List<TmdbUpcomingItem> {
        return fetchUpcomingCombinedWithStatus(context = context, filter = filter, forceRefresh = forceRefresh).items
    }

    /**
     * Backward-compatible entry point
     */
    suspend fun fetchComingSoon(
        forceRefresh: Boolean = false,
        context: Context? = null,
        filter: String = "all"
    ): List<TmdbUpcomingItem> {
        return fetchUpcomingCombined(context = context, filter = filter, forceRefresh = forceRefresh)
    }

    /**
     * 4. Multi-tier Trailer Selection matching fetchTMDBTrailer in src/services/tmdb.ts
     */
    suspend fun fetchTMDBTrailer(id: Int, type: String): String? = withContext(Dispatchers.IO) {
        try {
            val mediaType = if (type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)) "tv" else "movie"
            val json = fetchTmdbRaw(
                "$mediaType/$id/videos",
                mapOf("include_video_language" to "hi,en,es,fr,de,ja,ko,null")
            )
            val videos = json?.optJSONArray("results") ?: json?.optJSONArray("videos")
            val tmdbKey = getBestTrailerKeyFromVideos(videos)
            if (tmdbKey != null) return@withContext tmdbKey

            // KinoCheck fallback
            fetchKinoCheckTrailerKey(id, mediaType)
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
                    "include_image_language" to "en,hi,null",
                    "include_video_language" to "hi,en,es,fr,de,ja,ko,null"
                )
            ) ?: return@withContext TmdbItemExtraDetails()

            // Parse YouTube trailer using multi-tier selection + KinoCheck fallback
            val videoResults = json.optJSONObject("videos")?.optJSONArray("results")
            val trailerKey = getBestTrailerKeyFromVideos(videoResults)
                ?: fetchKinoCheckTrailerKey(id, cleanType)

            // Parse Gallery images (posters first, then backdrops) matching ComingSoonSection.tsx allModalImages
            val gallery = mutableListOf<String>()
            var imagesObj = json.optJSONObject("images")
            var postersArr = imagesObj?.optJSONArray("posters")
            var backdropsArr = imagesObj?.optJSONArray("backdrops")
            if ((postersArr == null || postersArr.length() == 0) && (backdropsArr == null || backdropsArr.length() == 0)) {
                val allImages = fetchTmdbRaw("$cleanType/$id/images")
                if (allImages != null) {
                    postersArr = allImages.optJSONArray("posters")
                    backdropsArr = allImages.optJSONArray("backdrops")
                }
            }

            if (postersArr != null) {
                for (i in 0 until postersArr.length()) {
                    val filePath = postersArr.optJSONObject(i)?.optString("file_path").orEmpty()
                    if (filePath.isNotBlank() && filePath != "null") {
                        gallery.add("$BACKDROP_BASE_URL$filePath")
                    }
                }
            }
            if (backdropsArr != null) {
                for (i in 0 until backdropsArr.length()) {
                    val filePath = backdropsArr.optJSONObject(i)?.optString("file_path").orEmpty()
                    if (filePath.isNotBlank() && filePath != "null") {
                        gallery.add("$ORIGINAL_IMAGE_BASE_URL$filePath")
                    }
                }
            }

            // Parse OTT Watch Provider / Network / Production Companies matching extractOttPlatformFromTMDBDetails
            val ottName = extractOttPlatformFromTMDBDetails(json)

            TmdbItemExtraDetails(
                trailerYoutubeKey = trailerKey,
                galleryUrls = gallery.distinct(),
                ottPlatform = ottName
            )
        } catch (_: Exception) {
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
        }.takeIf { it != "null" }.orEmpty()

        val rawPoster = obj.optString("poster_path", "").takeIf { it.isNotBlank() && it != "null" }
        val rawBackdrop = obj.optString("backdrop_path", "").takeIf { it.isNotBlank() && it != "null" }

        val posterUrl = if (rawPoster != null) "$IMAGE_BASE_URL$rawPoster" else ""
        val backdropUrl = when {
            rawBackdrop != null -> "$ORIGINAL_IMAGE_BASE_URL$rawBackdrop"
            rawPoster != null -> "$IMAGE_BASE_URL$rawPoster"
            else -> ""
        }

        val releaseDate = if (mediaType == "movie") {
            obj.optString("release_date", "").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        } else {
            obj.optString("first_air_date", "").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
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
            ottPlatform = null,
            rating = obj.optDouble("vote_average", 0.0),
            voteCount = obj.optInt("vote_count", 0),
            overview = obj.optString("overview", "").takeIf { it != "null" }.orEmpty(),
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
                val ottPlat = o.optString("ottPlatform", "").takeIf { it.isNotBlank() && it != "null" }
                list.add(
                    TmdbUpcomingItem(
                        id = o.optInt("id"),
                        title = o.optString("title"),
                        originalTitle = o.optString("originalTitle", ""),
                        mediaType = o.optString("type", o.optString("mediaType", "movie")),
                        posterUrl = o.optString("posterPath", o.optString("posterUrl", "")),
                        backdropUrl = o.optString("backdropPath", o.optString("backdropUrl", "")),
                        releaseDate = o.optString("releaseDate", ""),
                        ottReleaseDate = o.optString("ottReleaseDate", ""),
                        hasOttDate = o.optBoolean("hasOttDate", false),
                        ottPlatform = ottPlat,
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
                    if (!item.ottPlatform.isNullOrBlank()) {
                        put("ottPlatform", item.ottPlatform)
                    }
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
