package com.moviznow.app.data.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedTrailerStream(
    val url: String,
    val sourceLabel: String,
    val qualityLabel: String = "HD",
    val userAgent: String = DEFAULT_BROWSER_UA,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false
) {
    companion object {
        const val DEFAULT_BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

data class TrailerResolutionBundle(
    val directStreams: List<ResolvedTrailerStream> = emptyList(),
    val mirrorEmbedUrl: String? = null,
    val mirrorSourceLabel: String = "Dailymotion HD Mirror",
    val resolvedVideoTitle: String = ""
)

/**
 * Multi-backend Trailer Stream & Mirror Resolver.
 *
 * Combines 6 independent backend sources in parallel so trailers play reliably even when
 * YouTube blocks embedded WebViews or datacenter/VPN IPs:
 *  1. YouTube InnerTube Multi-Client Backend API (ANDROID_VR, ANDROID_TESTSUITE, TVHTML5, IOS, ANDROID)
 *  2. IMDb Direct AWS CloudFront MP4 Trailer Extractor (via IMDb ID or v3.sg.media-imdb.com search)
 *  3. Apple iTunes Official Movie Trailer CDN API (direct .m4v / .mp4 streams)
 *  4. Dailymotion Official Syndicated Trailer Search & Metadata API (direct stream + geo.dailymotion.com player)
 *  5. Distributed Piped Cloud APIs (/streams/{videoId})
 *  6. Distributed Invidious Proxy APIs (/api/v1/videos/{videoId} + proxied /latest_version?local=true)
 */
object YouTubeStreamExtractor {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val bundleCache = ConcurrentHashMap<String, TrailerResolutionBundle>()
    @Volatile
    private var cachedVisitorData: String? = null

    private val PIPED_INSTANCES = listOf(
        "https://api.piped.private.coffee",
        "https://pipedapi.kavin.rocks",
        "https://pipedapi-libre.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://pipedapi.reallyaweso.me",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.drgns.space",
        "https://pipedapi.smnz.de"
    )

    private val INVIDIOUS_INSTANCES = listOf(
        "https://invidious.nerdvpn.de",
        "https://invidious.tiekoetter.com",
        "https://invidious.darkness.services",
        "https://yewtu.be",
        "https://inv.nadeko.net",
        "https://iv.ggtyler.dev"
    )

    private data class InnerTubeClientConfig(
        val clientName: String,
        val clientVersion: String,
        val clientId: String,
        val userAgent: String,
        val deviceMake: String,
        val deviceModel: String,
        val osName: String,
        val osVersion: String,
        val androidSdkVersion: Int? = null,
        val isEmbedded: Boolean = false
    )

    private val INNERTUBE_CLIENTS = listOf(
        InnerTubeClientConfig(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            clientId = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 14; en_US; Quest 3; Build/UP1A.231005.007; Cronet/132.0.6808.3)",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = 34
        ),
        InnerTubeClientConfig(
            clientName = "ANDROID_TESTSUITE",
            clientVersion = "1.9",
            clientId = "30",
            userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 14; en_US; Pixel 8 Pro; Build/UQ1A.240205.004) gzip",
            deviceMake = "Google",
            deviceModel = "Pixel 8 Pro",
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = 34
        ),
        InnerTubeClientConfig(
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientVersion = "2.0",
            clientId = "85",
            userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/4.0 Chrome/76.0.3809.146 TV Safari/537.36",
            deviceMake = "Samsung",
            deviceModel = "SmartTV",
            osName = "Tizen",
            osVersion = "6.0",
            isEmbedded = true
        ),
        InnerTubeClientConfig(
            clientName = "IOS",
            clientVersion = "20.03.02",
            clientId = "5",
            userAgent = "com.google.ios.youtube/20.03.02 (iPhone16,2; U; CPU iOS 18_2_1 like Mac OS X;)",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.2.1.22C161"
        ),
        InnerTubeClientConfig(
            clientName = "ANDROID",
            clientVersion = "19.44.38",
            clientId = "3",
            userAgent = "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip",
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = 34
        )
    )

    suspend fun resolveTrailerBundle(
        videoId: String?,
        movieTitle: String = "",
        movieYear: Int = 0,
        imdbId: String = "",
        sampleUrl: String? = null
    ): TrailerResolutionBundle = withContext(Dispatchers.IO) {
        val cacheKey = "${videoId.orEmpty()}_${movieTitle.trim()}_${movieYear}_$imdbId"
        bundleCache[cacheKey]?.takeIf {
            it.directStreams.isNotEmpty() || !it.mirrorEmbedUrl.isNullOrBlank()
        }?.let { return@withContext it }

        // Fetch exact YouTube video title via YouTube oEmbed (never bot-blocked, <150ms)
        val oembedTitle = if (!videoId.isNullOrBlank()) {
            withTimeoutOrNull(1800L) { fetchYouTubeOEmbedTitle(videoId) }.orEmpty()
        } else ""

        val cleanMovieTitle = cleanMovieTitleForSearch(
            if (movieTitle.isNotBlank() && !movieTitle.equals("Official Trailer", ignoreCase = true)) {
                movieTitle
            } else {
                oembedTitle
            }
        )

        val rawCandidates = mutableListOf<ResolvedTrailerStream>()
        var mirrorEmbedUrl: String? = null
        var mirrorSourceLabel = "Dailymotion HD Mirror"

        coroutineScope {
            val innerTubeJob = async {
                if (!videoId.isNullOrBlank()) {
                    withTimeoutOrNull(4000L) { extractViaInnerTube(videoId) } ?: emptyList()
                } else emptyList()
            }
            val pipedJob = async {
                if (!videoId.isNullOrBlank()) {
                    withTimeoutOrNull(4000L) { extractViaPiped(videoId) } ?: emptyList()
                } else emptyList()
            }
            val invidiousJob = async {
                if (!videoId.isNullOrBlank()) {
                    withTimeoutOrNull(4000L) { extractViaInvidious(videoId) } ?: emptyList()
                } else emptyList()
            }
            val imdbJob = async {
                if (imdbId.isNotBlank() || cleanMovieTitle.length >= 2) {
                    withTimeoutOrNull(4500L) {
                        extractViaImdbTrailer(imdbId, cleanMovieTitle, movieYear)
                    } ?: emptyList()
                } else emptyList()
            }
            val itunesJob = async {
                if (cleanMovieTitle.length >= 2) {
                    withTimeoutOrNull(3500L) {
                        extractViaAppleItunesTrailer(cleanMovieTitle, movieYear)
                    } ?: emptyList()
                } else emptyList()
            }
            val dailymotionJob = async {
                val queryTitle = oembedTitle.ifBlank {
                    if (cleanMovieTitle.isNotBlank()) "$cleanMovieTitle official trailer" else ""
                }
                if (queryTitle.length >= 3) {
                    withTimeoutOrNull(4000L) {
                        extractViaDailymotion(queryTitle, cleanMovieTitle)
                    }
                } else null
            }

            rawCandidates.addAll(innerTubeJob.await())
            rawCandidates.addAll(imdbJob.await())
            rawCandidates.addAll(itunesJob.await())
            rawCandidates.addAll(pipedJob.await())
            rawCandidates.addAll(invidiousJob.await())

            val dmResult = dailymotionJob.await()
            if (dmResult != null) {
                rawCandidates.addAll(dmResult.first)
                if (!dmResult.second.isNullOrBlank()) {
                    mirrorEmbedUrl = dmResult.second
                }
            }
        }

        // If a direct sampleUrl is available on the movie, add it as a fallback stream
        if (!sampleUrl.isNullOrBlank() &&
            !sampleUrl.contains("youtube.com", ignoreCase = true) &&
            !sampleUrl.contains("youtu.be", ignoreCase = true) &&
            !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(sampleUrl)
        ) {
            rawCandidates.add(
                ResolvedTrailerStream(
                    url = sampleUrl,
                    sourceLabel = "Direct Movie Sample",
                    qualityLabel = "HD"
                )
            )
        }

        val distinctCandidates = rawCandidates.distinctBy { it.url }

        // Verify candidate stream URLs in parallel so ExoPlayer only receives live 200/206 video streams
        val verifiedStreams = if (distinctCandidates.isNotEmpty()) {
            coroutineScope {
                distinctCandidates.take(8).map { candidate ->
                    async {
                        if (verifyPlayableStreamUrl(candidate)) candidate else null
                    }
                }.awaitAll().filterNotNull()
            }
        } else {
            emptyList()
        }

        val bundle = TrailerResolutionBundle(
            directStreams = verifiedStreams,
            mirrorEmbedUrl = mirrorEmbedUrl,
            mirrorSourceLabel = mirrorSourceLabel,
            resolvedVideoTitle = oembedTitle
        )
        if (verifiedStreams.isNotEmpty() || !mirrorEmbedUrl.isNullOrBlank()) {
            bundleCache[cacheKey] = bundle
        }
        bundle
    }

    private fun fetchYouTubeOEmbedTitle(videoId: String): String? {
        return try {
            val ytUrl = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=$ytUrl&format=json")
                .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optString("title").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts direct Amazon CloudFront MP4 trailer streams from IMDb (`imdb-video.media-imdb.com`).
     * Works for both Indian (Bollywood / JioCinema / South Indian) and international movies/series.
     */
    private fun extractViaImdbTrailer(
        rawImdbId: String,
        cleanTitle: String,
        movieYear: Int
    ): List<ResolvedTrailerStream> {
        val found = mutableListOf<ResolvedTrailerStream>()
        try {
            // 1. Resolve IMDb tt-ID if not provided
            val imdbId = Regex("""(tt\d{6,10})""").find(rawImdbId)?.groupValues?.get(1)
                ?: resolveImdbIdFromSuggestionApi(cleanTitle, movieYear)
                ?: return emptyList()

            // 2. Fetch IMDb title page to locate trailer videoId (viXXXXXXXX)
            val titleReq = Request.Builder()
                .url("https://www.imdb.com/title/$imdbId/")
                .header("User-Agent", ResolvedTrailerStream.DESKTOP_BROWSER_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()

            var videoId: String? = null
            httpClient.newCall(titleReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()

                // Check if playbackURLs are already embedded in title page __NEXT_DATA__
                parseImdbPlaybackUrlsFromHtml(html, found)
                if (found.isNotEmpty()) return found

                videoId = Regex(""""videoId"\s*:\s*"(vi\d+)"""").find(html)?.groupValues?.get(1)
                    ?: Regex("""/video/(vi\d+)""").find(html)?.groupValues?.get(1)
            }

            val vi = videoId ?: return emptyList()

            // 3. Fetch IMDb video page and extract direct CloudFront MP4 URLs
            val videoReq = Request.Builder()
                .url("https://www.imdb.com/video/$vi/")
                .header("User-Agent", ResolvedTrailerStream.DESKTOP_BROWSER_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", "https://www.imdb.com/title/$imdbId/")
                .get()
                .build()

            httpClient.newCall(videoReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                parseImdbPlaybackUrlsFromHtml(html, found)
            }
        } catch (_: Exception) {}
        return found
    }

    private fun resolveImdbIdFromSuggestionApi(cleanTitle: String, movieYear: Int): String? {
        if (cleanTitle.length < 2) return null
        return try {
            val firstChar = cleanTitle.firstOrNull { it.isLetterOrDigit() }?.lowercaseChar() ?: 'a'
            val encoded = URLEncoder.encode(cleanTitle.lowercase(), "UTF-8")
            val req = Request.Builder()
                .url("https://v3.sg.media-imdb.com/suggestion/$firstChar/$encoded.json")
                .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val d = json.optJSONArray("d") ?: return null
                var bestId: String? = null
                var bestScore = -1

                for (i in 0 until d.length()) {
                    val item = d.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    if (!id.startsWith("tt")) continue
                    val label = item.optString("l")
                    val year = item.optInt("y", 0)

                    var score = 0
                    if (label.equals(cleanTitle, ignoreCase = true)) score += 60
                    else if (label.contains(cleanTitle, ignoreCase = true)) score += 30
                    if (movieYear > 0 && year == movieYear) score += 50
                    else if (movieYear > 0 && kotlin.math.abs(year - movieYear) <= 1) score += 25

                    if (score > bestScore && score >= 30) {
                        bestScore = score
                        bestId = id
                    }
                }
                bestId
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseImdbPlaybackUrlsFromHtml(
        html: String,
        outList: MutableList<ResolvedTrailerStream>
    ) {
        val nextDataMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
        val targetText = nextDataMatch ?: html

        // Match playbackURLs entries containing direct MP4 streams on imdb-video.media-imdb.com
        val mp4Regex = Regex(""""url"\s*:\s*"(https://imdb-video\.media-imdb\.com/[^"]+?\.mp4[^"]*)"""")
        val candidates = mutableListOf<Pair<Int, ResolvedTrailerStream>>()

        mp4Regex.findAll(targetText).forEach { m ->
            val rawUrl = m.groupValues[1]
                .replace("\\u0026", "&")
                .replace("\\/", "/")
            val quality = when {
                rawUrl.contains("1080") -> 1080
                rawUrl.contains("720") -> 720
                rawUrl.contains("480") -> 480
                else -> 540
            }
            candidates.add(
                quality to ResolvedTrailerStream(
                    url = rawUrl,
                    sourceLabel = "IMDb CloudFront HD",
                    qualityLabel = "${quality}p MP4",
                    userAgent = ResolvedTrailerStream.DESKTOP_BROWSER_UA,
                    headers = mapOf("Referer" to "https://www.imdb.com/")
                )
            )
        }

        candidates.sortedByDescending { it.first }.forEach { outList.add(it.second) }
    }

    /**
     * Searches Dailymotion's public API for the official trailer and extracts both:
     *  - Any direct progressive MP4 stream URLs from `/player/metadata/video/{id}`
     *  - The embeddable `https://geo.dailymotion.com/player.html?video={id}&autoplay=1` URL
     */
    private fun extractViaDailymotion(
        searchQuery: String,
        cleanMovieTitle: String
    ): Pair<List<ResolvedTrailerStream>, String?>? {
        return try {
            val cleanedQuery = searchQuery
                .replace(Regex("""[|#]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(80)
            val encoded = URLEncoder.encode(cleanedQuery, "UTF-8")
            val req = Request.Builder()
                .url("https://api.dailymotion.com/videos?search=$encoded&fields=id,title,duration&limit=6")
                .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                .get()
                .build()

            var bestVideoId: String? = null
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val list = json.optJSONArray("list") ?: return null
                var bestScore = -1

                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val title = item.optString("title")
                    val duration = item.optInt("duration", 0)
                    if (id.isBlank() || duration < 25 || duration > 420) continue

                    var score = 0
                    if (cleanMovieTitle.isNotBlank() && title.contains(cleanMovieTitle, ignoreCase = true)) {
                        score += 50
                    }
                    if (title.contains("trailer", ignoreCase = true) || title.contains("teaser", ignoreCase = true)) {
                        score += 35
                    }
                    if (title.contains("official", ignoreCase = true)) {
                        score += 20
                    }

                    if (score > bestScore && score >= 35) {
                        bestScore = score
                        bestVideoId = id
                    }
                }
            }

            val dmId = bestVideoId ?: return null
            val embedUrl = "https://geo.dailymotion.com/player.html?video=$dmId&autoplay=1&mute=0"
            val directStreams = mutableListOf<ResolvedTrailerStream>()

            // Also inspect Dailymotion player metadata for progressive MP4 streams
            try {
                val metaReq = Request.Builder()
                    .url("https://www.dailymotion.com/player/metadata/video/$dmId")
                    .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                    .get()
                    .build()
                httpClient.newCall(metaReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val metaJson = JSONObject(resp.body?.string().orEmpty())
                        val qualities = metaJson.optJSONObject("qualities")
                        if (qualities != null) {
                            for (qKey in listOf("720", "480", "380", "240")) {
                                val arr = qualities.optJSONArray(qKey) ?: continue
                                for (j in 0 until arr.length()) {
                                    val qObj = arr.optJSONObject(j) ?: continue
                                    val type = qObj.optString("type")
                                    val url = qObj.optString("url")
                                    if (url.isNotBlank() && type.contains("mp4", ignoreCase = true)) {
                                        directStreams.add(
                                            ResolvedTrailerStream(
                                                url = url,
                                                sourceLabel = "Dailymotion CDN",
                                                qualityLabel = "${qKey}p MP4"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            Pair(directStreams, embedUrl)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Performs a fast ranged GET request (first 2 KB) for third-party proxy URLs to confirm
     * the URL returns HTTP 200/206 and a binary/video Content-Type (rejecting Cloudflare/Anubis HTML pages).
     * Direct CDN URLs (googlevideo.com, imdb-video.media-imdb.com, itunes.apple.com) are passed directly
     * to ExoPlayer so single-use range tokens are not consumed before playback starts.
     */
    private fun verifyPlayableStreamUrl(stream: ResolvedTrailerStream): Boolean {
        val lowerUrl = stream.url.lowercase()
        if (lowerUrl.contains("googlevideo.com") ||
            lowerUrl.contains("imdb-video.media-imdb.com") ||
            lowerUrl.contains("itunes.apple.com") ||
            lowerUrl.contains("mzstatic.com")
        ) {
            return true
        }
        return try {
            val reqBuilder = Request.Builder()
                .url(stream.url)
                .header("User-Agent", stream.userAgent)
                .header("Range", "bytes=0-2047")
                .get()
            stream.headers.forEach { (k, v) -> reqBuilder.header(k, v) }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code !in 200..299) return false
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html") || contentType.contains("application/json")) {
                    return false
                }
                contentType.contains("video/") ||
                    contentType.contains("audio/") ||
                    contentType.contains("application/octet-stream") ||
                    contentType.contains("binary/") ||
                    contentType.contains("mpegurl")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun fetchVisitorData(): String? {
        cachedVisitorData?.let { return it }
        return try {
            val req = Request.Builder()
                .url("https://www.youtube.com/sw.js_data")
                .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty().removePrefix(")]}'\n")
                val match = Regex(""""(Cgt[a-zA-Z0-9_\-%]+)"""").find(raw)?.groupValues?.get(1)
                if (!match.isNullOrBlank()) {
                    cachedVisitorData = match
                }
                match
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractViaInnerTube(videoId: String): List<ResolvedTrailerStream> {
        val found = mutableListOf<ResolvedTrailerStream>()
        val visitorData = fetchVisitorData()

        for (client in INNERTUBE_CLIENTS) {
            try {
                val clientJson = JSONObject().apply {
                    put("clientName", client.clientName)
                    put("clientVersion", client.clientVersion)
                    put("deviceMake", client.deviceMake)
                    put("deviceModel", client.deviceModel)
                    put("osName", client.osName)
                    put("osVersion", client.osVersion)
                    put("hl", "en")
                    put("gl", "US")
                    if (client.androidSdkVersion != null) {
                        put("androidSdkVersion", client.androidSdkVersion)
                    }
                    // Only attach WEB visitorData to web-embedded clients to avoid client-type mismatch
                    if (client.isEmbedded && !visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                }

                val contextObj = JSONObject().apply {
                    put("client", clientJson)
                    if (client.isEmbedded) {
                        put("thirdParty", JSONObject().apply {
                            put("embedUrl", "https://www.google.com")
                        })
                    }
                }

                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                    put("context", contextObj)
                }

                val request = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .header("User-Agent", client.userAgent)
                    .header("Content-Type", "application/json")
                    .header("X-YouTube-Client-Name", client.clientId)
                    .header("X-YouTube-Client-Version", client.clientVersion)
                    .header("Origin", "https://www.youtube.com")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val bodyStr = response.body?.string().orEmpty()
                    if (bodyStr.isBlank()) return@use
                    val json = JSONObject(bodyStr)
                    val streamingData = json.optJSONObject("streamingData") ?: return@use

                    val hlsManifestUrl = streamingData.optString("hlsManifestUrl")
                    if (hlsManifestUrl.isNotBlank()) {
                        found.add(
                            ResolvedTrailerStream(
                                url = hlsManifestUrl,
                                sourceLabel = "Direct YT HLS (${client.clientName})",
                                qualityLabel = "Adaptive HD",
                                userAgent = client.userAgent,
                                isHls = true
                            )
                        )
                    }

                    val formats = streamingData.optJSONArray("formats") ?: JSONArray()
                    val candidateFormats = mutableListOf<Pair<Int, ResolvedTrailerStream>>()

                    for (i in 0 until formats.length()) {
                        val fmt = formats.optJSONObject(i) ?: continue
                        val directUrl = fmt.optString("url")
                        if (directUrl.isBlank()) continue
                        val mimeType = fmt.optString("mimeType")
                        val height = fmt.optInt("height", 360)
                        val qualityLabel = fmt.optString("qualityLabel").ifBlank { "${height}p" }
                        if (mimeType.contains("video/mp4", ignoreCase = true) || fmt.optInt("itag") in listOf(18, 22, 37)) {
                            candidateFormats.add(
                                height to ResolvedTrailerStream(
                                    url = directUrl,
                                    sourceLabel = "Direct YT (${client.clientName})",
                                    qualityLabel = qualityLabel,
                                    userAgent = client.userAgent
                                )
                            )
                        }
                    }

                    candidateFormats
                        .sortedByDescending { it.first }
                        .forEach { found.add(it.second) }

                    if (found.isNotEmpty()) {
                        return found
                    }
                }
            } catch (_: Exception) {
                // Continue to next InnerTube client
            }
        }
        return found
    }

    private suspend fun extractViaPiped(videoId: String): List<ResolvedTrailerStream> = coroutineScope {
        PIPED_INSTANCES.map { instance ->
            async {
                try {
                    val req = Request.Builder()
                        .url("$instance/streams/$videoId")
                        .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                        .header("Accept", "application/json")
                        .get()
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@async emptyList()
                        val bodyStr = resp.body?.string().orEmpty()
                        if (!bodyStr.trimStart().startsWith("{")) return@async emptyList()
                        val json = JSONObject(bodyStr)
                        val videoStreams = json.optJSONArray("videoStreams") ?: JSONArray()
                        val instanceStreams = mutableListOf<Pair<Int, ResolvedTrailerStream>>()

                        for (i in 0 until videoStreams.length()) {
                            val vs = videoStreams.optJSONObject(i) ?: continue
                            val videoOnly = vs.optBoolean("videoOnly", true)
                            if (videoOnly) continue
                            val url = vs.optString("url")
                            if (url.isBlank()) continue
                            val format = vs.optString("format", "MPEG_4")
                            val quality = vs.optString("quality", "360p")
                            val height = quality.filter { it.isDigit() }.toIntOrNull() ?: 360
                            if (format.contains("MPEG_4", ignoreCase = true) || vs.optString("mimeType").contains("mp4", true)) {
                                instanceStreams.add(
                                    height to ResolvedTrailerStream(
                                        url = url,
                                        sourceLabel = "Piped Cloud",
                                        qualityLabel = quality
                                    )
                                )
                            }
                        }
                        instanceStreams.sortedByDescending { it.first }.map { it.second }
                    }
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun extractViaInvidious(videoId: String): List<ResolvedTrailerStream> = coroutineScope {
        INVIDIOUS_INSTANCES.map { instance ->
            async {
                val list = mutableListOf<Pair<Int, ResolvedTrailerStream>>()
                try {
                    val req = Request.Builder()
                        .url("$instance/api/v1/videos/$videoId")
                        .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                        .header("Accept", "application/json")
                        .get()
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bodyStr = resp.body?.string().orEmpty()
                            if (bodyStr.trimStart().startsWith("{")) {
                                val json = JSONObject(bodyStr)
                                val formatStreams = json.optJSONArray("formatStreams") ?: JSONArray()
                                for (i in 0 until formatStreams.length()) {
                                    val fs = formatStreams.optJSONObject(i) ?: continue
                                    val url = fs.optString("url")
                                    val itag = fs.optString("itag", "18")
                                    val qualityLabel = fs.optString("qualityLabel", "360p")
                                    val height = qualityLabel.filter { it.isDigit() }.toIntOrNull() ?: 360

                                    val proxiedUrl = "$instance/latest_version?id=$videoId&itag=$itag&local=true"
                                    list.add(
                                        (height + 10) to ResolvedTrailerStream(
                                            url = proxiedUrl,
                                            sourceLabel = "Invidious Proxy",
                                            qualityLabel = qualityLabel,
                                            headers = mapOf("Referer" to "$instance/")
                                        )
                                    )
                                    if (url.isNotBlank()) {
                                        list.add(
                                            height to ResolvedTrailerStream(
                                                url = url,
                                                sourceLabel = "Invidious Direct",
                                                qualityLabel = qualityLabel
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {}
                list.sortedByDescending { it.first }.map { it.second }
            }
        }.awaitAll().flatten()
    }

    private fun extractViaAppleItunesTrailer(cleanTitle: String, movieYear: Int): List<ResolvedTrailerStream> {
        return try {
            val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&entity=movie&limit=6")
                .header("User-Agent", ResolvedTrailerStream.DEFAULT_BROWSER_UA)
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val json = JSONObject(resp.body?.string().orEmpty())
                val results = json.optJSONArray("results") ?: return emptyList()
                val candidates = mutableListOf<Pair<Int, ResolvedTrailerStream>>()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val previewUrl = item.optString("previewUrl")
                    if (previewUrl.isBlank()) continue
                    val trackName = item.optString("trackName")
                    val releaseDate = item.optString("releaseDate")
                    val itemYear = releaseDate.take(4).toIntOrNull() ?: 0

                    var score = 0
                    if (trackName.equals(cleanTitle, ignoreCase = true)) score += 50
                    else if (trackName.contains(cleanTitle, ignoreCase = true)) score += 25
                    if (movieYear > 0 && itemYear == movieYear) score += 40
                    else if (movieYear > 0 && kotlin.math.abs(itemYear - movieYear) <= 1) score += 20

                    if (score >= 25) {
                        candidates.add(
                            score to ResolvedTrailerStream(
                                url = previewUrl,
                                sourceLabel = "Apple CDN Trailer",
                                qualityLabel = "HD MP4"
                            )
                        )
                    }
                }

                candidates.sortedByDescending { it.first }.map { it.second }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun cleanMovieTitleForSearch(rawTitle: String): String {
        if (rawTitle.isBlank()) return ""
        return rawTitle
            .substringBefore(" - ")
            .substringBefore(" |")
            .substringBefore(" (")
            .replace(Regex("""(?i)\bofficial\s+trailer\b.*"""), "")
            .replace(Regex("""(?i)\btrailer\b.*"""), "")
            .trim()
    }
}
