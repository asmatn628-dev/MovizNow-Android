package com.moviznow.app.data.extractor

import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ExtractionFailureReason
import com.moviznow.app.data.model.ExtractionResult
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.LinkSlotDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

object HubcloudExtractor {

    private const val DEFAULT_HUBCLOUD = "https://hubcloud.mov"
    private const val DEFAULT_HUBDRIVE = "https://hubdrive.space"
    private const val DOMAIN_CACHE_TTL_MS = 30L * 60L * 1000L

    private val HUBCLOUD_PROBE_SEEDS = listOf(
        "https://hubcloud.ist",
        "https://hubcloud.mov",
        "https://hubcloud.one",
        "https://hubcloud.foo",
        "https://hubcloud.dad",
        "https://hubcloud.ink",
        "https://hubcloud.cx"
    )

    @Volatile
    private var activeHubcloudDomain: String = DEFAULT_HUBCLOUD

    @Volatile
    private var lastDomainResolvedAtMs: Long = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val BROWSER_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val HUBCLOUD_HOST_REGEX = Regex("^(?:.*\\.)?(?:hubcloud|hubcould)\\.[a-z0-9-]+$", RegexOption.IGNORE_CASE)
    private val HUBCLOUD_APEX_URL_REGEX = Regex("https?://(?:www\\.)?(?:hubcloud|hubcould)\\.[a-z0-9-]+", RegexOption.IGNORE_CASE)

    fun isHubcloudHost(host: String): Boolean {
        val clean = host.trim().lowercase().removePrefix("www.")
        return clean.isNotEmpty() && HUBCLOUD_HOST_REGEX.matches(clean)
    }

    fun getActiveHubcloudDomain(): String = activeHubcloudDomain

    private fun updateActiveHubcloudDomain(rawDomain: String?): String {
        if (rawDomain.isNullOrBlank()) return activeHubcloudDomain
        return try {
            val withScheme = if (rawDomain.startsWith("http://") || rawDomain.startsWith("https://")) rawDomain.trim() else "https://${rawDomain.trim()}"
            val uri = java.net.URI(withScheme)
            val host = (uri.host ?: "").lowercase().removePrefix("www.")
            if (isHubcloudHost(host) && !host.startsWith("gpdl.")) {
                val origin = "${uri.scheme ?: "https"}://$host"
                activeHubcloudDomain = origin
                lastDomainResolvedAtMs = System.currentTimeMillis()
            }
            activeHubcloudDomain
        } catch (_: Exception) {
            activeHubcloudDomain
        }
    }

    fun resolveActiveHubcloudDomain(force: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!force && lastDomainResolvedAtMs > 0L && (now - lastDomainResolvedAtMs) < DOMAIN_CACHE_TTL_MS) {
            return activeHubcloudDomain
        }

        // 1. Direct live parallel redirect probe across HubCloud seeds FIRST (fast direct resolution, no backend hop)
        val candidates = (listOf(activeHubcloudDomain) + HUBCLOUD_PROBE_SEEDS).distinct()
        val resolvedDirect = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(minOf(candidates.size, 6))
        try {
            val futures = candidates.map { seed ->
                executor.submit<String?> {
                    if (resolvedDirect.get() != null) return@submit null
                    try {
                        val headReq = Request.Builder().url(seed).head()
                        BROWSER_HEADERS.forEach { (k, v) -> headReq.header(k, v) }
                        probeClient.newCall(headReq.build()).execute().use { res ->
                            val finalHost = res.request.url.host
                            if (res.code in 200..399 && isHubcloudHost(finalHost)) {
                                return@submit "${res.request.url.scheme}://$finalHost"
                            }
                        }
                    } catch (_: Exception) {
                        // Try GET fallback below
                    }
                    if (resolvedDirect.get() != null) return@submit null
                    try {
                        val getReq = Request.Builder().url(seed).get()
                        BROWSER_HEADERS.forEach { (k, v) -> getReq.header(k, v) }
                        probeClient.newCall(getReq.build()).execute().use { res ->
                            val finalHost = res.request.url.host
                            if (res.code in 200..399 && isHubcloudHost(finalHost)) {
                                return@submit "${res.request.url.scheme}://$finalHost"
                            }
                        }
                    } catch (_: Exception) {
                    }
                    null
                }
            }
            val deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            for (future in futures) {
                val remMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime()).coerceAtLeast(50L)
                try {
                    val found = future.get(remMs, TimeUnit.MILLISECONDS)
                    if (!found.isNullOrBlank()) {
                        resolvedDirect.compareAndSet(null, found)
                        break
                    }
                } catch (_: Exception) {
                }
            }
            futures.forEach { it.cancel(true) }
        } finally {
            executor.shutdownNow()
        }

        resolvedDirect.get()?.let { found ->
            return updateActiveHubcloudDomain(found)
        }

        // 2. Fallback to backend auto-resolver only if direct probing failed (e.g., ISP-blocked seeds)
        try {
            val apiReq = Request.Builder()
                .url(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/domains/hubcloud" + if (force) "?force=1" else ""))
                .header("Accept", "application/json")
                .header("User-Agent", BROWSER_HEADERS["User-Agent"]!!)
                .build()
            probeClient.newCall(apiReq).execute().use { res ->
                if (res.isSuccessful) {
                    val body = res.body?.string().orEmpty()
                    val m = Pattern.compile("\"(?:hubcloud|domain)\"\\s*:\\s*\"([^\"]+)\"").matcher(body)
                    if (m.find()) {
                        val candidate = m.group(1).orEmpty().replace("\\/", "/").trim()
                        if (candidate.isNotBlank()) {
                            return updateActiveHubcloudDomain(candidate)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        lastDomainResolvedAtMs = System.currentTimeMillis()
        return activeHubcloudDomain
    }

    fun normalizeUrl(rawUrl: String, targetDomain: String = activeHubcloudDomain): String {
        var url = rawUrl.trim()
        if (url.isEmpty()) return url
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        val cleanTarget = targetDomain.trim().trimEnd('/')
        if (HUBCLOUD_APEX_URL_REGEX.containsMatchIn(url)) {
            return url.replace(HUBCLOUD_APEX_URL_REGEX, cleanTarget)
        }
        if (url.contains("hubdrive") && !url.contains("hubdrive.space") && !url.contains("hubdrive.blog")) {
            return url.replace(Regex("https?://(www\\.)?[^/]+"), DEFAULT_HUBDRIVE)
        }
        return url
    }

    private val BLOCKED_PIXELDRAIN_IDS = setOf("negn6f")
    private val BLOCKED_STREAM_HOSTS = listOf(
        "pixel.rohitkiskk.workers.dev",
        "rohitkiskk.workers.dev"
    )

    fun isBlockedUrl(url: String): Boolean {
        val lower = cleanHref(url).lowercase()
        if (lower.isEmpty()) return true
        if (BLOCKED_STREAM_HOSTS.any { lower.contains(it) }) return true
        val decodedLower = runCatching {
            java.net.URLDecoder.decode(lower, "UTF-8")
        }.getOrDefault(lower)
        if (BLOCKED_STREAM_HOSTS.any { decodedLower.contains(it) }) return true
        return BLOCKED_PIXELDRAIN_IDS.any { blockedId ->
            lower.contains("/$blockedId") || lower.endsWith(blockedId)
        }
    }

    /**
     * Checks if a URL is an intermediate redirector, gateway, ad, or non-streamable webpage
     * (such as gamerxyt.com, hubcloud.php, etc.) rather than a direct media stream.
     */
    fun isNonStreamableUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isEmpty() || lower == "#" || lower.startsWith("javascript:")) return true
        if (isBlockedUrl(url)) return true
        val nonStreamablePatterns = listOf(
            "gamerxyt.com",
            "hubcloud.php",
            "vcloud.php",
            "sportverse.cc",
            "gadgetscloud",
            "tinyurl.com",
            "one.one.one.one",
            "hubcloud.pw/drive/admin",
            "hubcloud.fans",
            "/drive/admin",
            "/tg/go",
            "telegram",
            "t.me",
            "a-ads.com",
            "winexch.com",
            "bonuscaf.com",
            "snvhost.com",
            "hbplay.pages.dev",
            "pixel.rohitkiskk.workers.dev",
            "rohitkiskk.workers.dev",
            "google.com/search"
        )
        return nonStreamablePatterns.any { lower.contains(it) }
    }

    fun cleanHref(raw: String): String {
        return raw.trim()
            .replace("&amp;", "&")
            .replace("&#038;", "&")
            .replace("&#38;", "&")
    }

    fun isExtractablePageUrl(rawUrl: String): Boolean {
        val lower = rawUrl.trim().lowercase()
        if (lower.isEmpty()) return false
        if (lower.contains("pixeldrain") || lower.contains("pixeldra.in") || lower.contains("pixel.drain")) {
            return lower.contains("/u/")
        }
        return lower.contains("hubcloud") ||
            lower.contains("hubcould") ||
            lower.contains("hubdrive") ||
            lower.contains("vcloud") ||
            lower.contains("gamerxyt") ||
            lower.contains("sportverse") ||
            lower.contains("gadgetscloud") ||
            lower.contains("moviesdrive") ||
            lower.contains("mdrive") ||
            lower.contains("skymovies") ||
            lower.contains("filmygo")
    }

    fun isDirectPlayableUrl(url: String): Boolean {
        val cleaned = cleanHref(url)
        if (cleaned.isBlank()) return false
        if (isNonStreamableUrl(cleaned)) return false
        if (isExtractablePageUrl(cleaned)) return false
        return cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true)
    }

    fun normalizePixeldrain(url: String): String {
        val cleaned = cleanHref(url)
        val pattern = Pattern.compile(
            "(?:https?://)?(?:www\\.)?(pixeldrain\\.(?:dev|com|net)|pixel\\.drain|pixeldra\\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )
        val matcher = pattern.matcher(cleaned)
        if (matcher.find()) {
            val fileId = matcher.group(2).orEmpty()
            if (fileId.lowercase() in BLOCKED_PIXELDRAIN_IDS) return ""
            return "https://pixeldrain.com/api/file/$fileId"
        }
        return if (isBlockedUrl(cleaned)) "" else cleaned
    }

    fun buildPixeldrainMirrors(url: String): List<String> {
        val cleaned = cleanHref(url)
        val pattern = Pattern.compile(
            "(?:https?://)?(?:www\\.)?(pixeldrain\\.(?:dev|com|net)|pixel\\.drain|pixeldra\\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )
        val matcher = pattern.matcher(cleaned)
        if (!matcher.find()) return emptyList()
        val fileId = matcher.group(2).orEmpty()
        if (fileId.isBlank() || fileId.lowercase() in BLOCKED_PIXELDRAIN_IDS) return emptyList()
        return listOf(
            "https://pixeldrain.com/api/file/$fileId",
            "https://pixeldrain.dev/api/file/$fileId",
            "https://pixeldrain.net/api/file/$fileId"
        )
    }

    fun toPixeldrainPageUrl(url: String): String {
        val trimmed = cleanHref(url)
        val pattern = Pattern.compile(
            "(?:https?://)?(?:www\\.)?(pixeldrain\\.(?:dev|com|net)|pixel\\.drain|pixeldra\\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )
        val matcher = pattern.matcher(trimmed)
        if (matcher.find()) {
            val fileId = matcher.group(2).orEmpty()
            if (fileId.lowercase() in BLOCKED_PIXELDRAIN_IDS) return ""
            return "https://pixeldrain.dev/u/$fileId"
        }
        return if (isBlockedUrl(trimmed)) "" else trimmed
    }

    private class HttpFetchException(val code: Int, message: String) : Exception(message)

    private data class BackendApiOutcome(
        val result: ExtractionResult? = null,
        val failureReason: ExtractionFailureReason = ExtractionFailureReason.BACKEND_ERROR,
        val isConfirmedMissing: Boolean = false
    )

    private fun isCloudflareOrBlockHtml(html: String): Boolean {
        val trimmed = html.trim()
        if (trimmed.length < 150) return true
        val sample = trimmed.take(10000).lowercase()
        return sample.contains("<title>just a moment") ||
            sample.contains("<title>cloudflare") ||
            sample.contains("<title>ddos protection") ||
            sample.contains("<title>attention required") ||
            sample.contains("checking your browser") ||
            sample.contains("enable javascript and cookies") ||
            sample.contains("error 1005") ||
            sample.contains("banned the autonomous system")
    }

    private fun isExplicitNotFoundHtml(html: String): Boolean {
        if (html.isBlank() || isCloudflareOrBlockHtml(html)) return false
        val sample = html.take(20000).lowercase()
        return sample.contains("file not found") ||
            sample.contains("404 not found") ||
            sample.contains("page not found") ||
            sample.contains("file has been deleted") ||
            sample.contains("file was deleted") ||
            sample.contains("this file does not exist") ||
            sample.contains("no such file") ||
            sample.contains("link has expired") ||
            sample.contains("link expired")
    }

    private fun hasHubcloudStructureMarkers(html: String): Boolean {
        if (html.length < 200 || isCloudflareOrBlockHtml(html)) return false
        val sample = html.take(30000).lowercase()
        return sample.contains("hubcloud") ||
            sample.contains("vcloud") ||
            sample.contains("hubdrive") ||
            sample.contains("gamerxyt") ||
            sample.contains("file size") ||
            sample.contains("generate direct download link") ||
            sample.contains("id=\"download\"") ||
            sample.contains("id='download'") ||
            sample.contains("pixeldrain") ||
            sample.contains("fsl")
    }

    /**
     * Resolves a single-hop 302 redirect (such as gpdl.hubcloud.mov/?id=... -> workers.dev)
     * without downloading the full media payload.
     */
    private fun resolveRedirectTargetOnce(url: String, referer: String? = null): String? {
        return try {
            val reqBuilder = Request.Builder().url(cleanHref(url)).get()
            BROWSER_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (!referer.isNullOrBlank()) {
                reqBuilder.header("Referer", cleanHref(referer))
            }
            noRedirectClient.newCall(reqBuilder.build()).execute().use { res ->
                val loc = res.header("Location")?.trim()?.let { cleanHref(it) }
                if (!loc.isNullOrBlank() && res.code in 300..399) {
                    val resolved = resolveUrl(url, loc)
                    if (isDirectPlayableUrl(resolved)) resolved else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Complete multi-hop extraction from HubCloud / HubDrive / VCloud to:
     * - Server 1: PixelDrain direct CDN URL
     * - Server 2: FSLv2 Server (Cloudflare R2 / fast server)
     * - Server 3: FSL Server (Cloudflare R2 / fast server)
     * - Other direct CDN mirrors (Buzz / workers.dev / 10Gbps resolved)
     *
     * Never returns raw unextracted hubcloud/hubdrive/vcloud/gamerxyt URLs as success.
     */
    suspend fun extract(rawUrl: String): ExtractionResult = withContext(Dispatchers.IO) {
        val trimmedRaw = rawUrl.trim()
        if (trimmedRaw.isEmpty()) {
            return@withContext ExtractionResult(
                originalUrl = rawUrl,
                directUrl = null,
                candidates = emptyList(),
                isSuccess = false,
                errorMessage = "Empty stream URL",
                failureReason = ExtractionFailureReason.BACKEND_ERROR
            )
        }

        resolveActiveHubcloudDomain(false)
        var targetUrl = normalizeUrl(trimmedRaw)
        if (isBlockedUrl(trimmedRaw) || isBlockedUrl(targetUrl)) {
            return@withContext ExtractionResult(
                originalUrl = rawUrl,
                directUrl = null,
                candidates = emptyList(),
                isSuccess = false,
                errorMessage = "Excluded stream host",
                failureReason = ExtractionFailureReason.SERVERS_MISSING
            )
        }

        // If already a PixelDrain link
        if (targetUrl.contains("pixeldrain", true) || targetUrl.contains("pixeldra.in", true) || targetUrl.contains("pixel.drain", true)) {
            val direct = normalizePixeldrain(targetUrl)
            if (direct.isBlank() || isBlockedUrl(direct)) {
                return@withContext ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = null,
                    candidates = emptyList(),
                    isSuccess = false,
                    errorMessage = "Blocked or unavailable PixelDrain link",
                    failureReason = ExtractionFailureReason.SERVERS_MISSING
                )
            }
            return@withContext ExtractionResult(
                originalUrl = rawUrl,
                directUrl = direct,
                candidates = listOf(CandidateLink("PixelDrain Fast CDN", direct)),
                isSuccess = true
            )
        }

        // If already direct video/stream format (and not an extractable webpage)
        if (isDirectPlayableUrl(targetUrl) && !targetUrl.contains("hubcloud", true)) {
            return@withContext ExtractionResult(
                originalUrl = rawUrl,
                directUrl = targetUrl,
                candidates = listOf(CandidateLink("Direct Stream", targetUrl)),
                isSuccess = true
            )
        }

        var pixeldrainDirectUrl: String? = null
        var fslv2DirectUrl: String? = null
        var fslDirectUrl: String? = null
        val extraCandidates = mutableListOf<CandidateLink>()

        var directSawNotFound = false
        var directHitCloudflare = false
        var directHitIoException = false
        var directHitHttpServerError = false
        var directConfirmedValidHubcloudPage = false

        try {
            val visitedUrls = mutableSetOf<String>()
            var currentUrl = targetUrl
            var currentReferer: String? = null

            for (hop in 0 until 4) {
                if (currentUrl.isBlank() || !visitedUrls.add(currentUrl)) break

                val hopHtml = try {
                    fetchHtml(currentUrl, referer = currentReferer)
                } catch (firstErr: Exception) {
                    if (hop == 0 && isHubcloudHost(runCatching { java.net.URI(currentUrl).host.orEmpty() }.getOrDefault(""))) {
                        val refreshed = resolveActiveHubcloudDomain(force = true)
                        val retriedUrl = normalizeUrl(trimmedRaw, refreshed)
                        if (retriedUrl != currentUrl && visitedUrls.add(retriedUrl)) {
                            currentUrl = retriedUrl
                            targetUrl = retriedUrl
                            fetchHtml(currentUrl)
                        } else {
                            throw firstErr
                        }
                    } else {
                        throw firstErr
                    }
                }

                if (isCloudflareOrBlockHtml(hopHtml)) {
                    directHitCloudflare = true
                    break
                }

                if (isExplicitNotFoundHtml(hopHtml)) {
                    directSawNotFound = true
                    break
                }

                if (hasHubcloudStructureMarkers(hopHtml)) {
                    directConfirmedValidHubcloudPage = true
                }

                parseStreamsFromHtml(
                    html = hopHtml,
                    baseUrl = currentUrl,
                    onPixeldrain = { if (pixeldrainDirectUrl == null) pixeldrainDirectUrl = it },
                    onFslv2 = { if (fslv2DirectUrl == null) fslv2DirectUrl = it },
                    onFsl = { if (fslDirectUrl == null) fslDirectUrl = it },
                    onOther = { label, url ->
                        if (isDirectPlayableUrl(url) && extraCandidates.none { it.url == url }) {
                            extraCandidates.add(CandidateLink(label, url))
                        }
                    }
                )

                // If we already found primary direct servers on this hop, no further gateway traversal needed
                if (pixeldrainDirectUrl != null || fslv2DirectUrl != null || fslDirectUrl != null) {
                    break
                }

                val nextGateway = findGatewayUrl(hopHtml, currentUrl)
                if (nextGateway.isNullOrBlank() || visitedUrls.contains(nextGateway)) {
                    break
                }
                currentReferer = currentUrl
                currentUrl = nextGateway
            }

            // Construct candidates list in priority order
            val candidates = mutableListOf<CandidateLink>()

            if (!pixeldrainDirectUrl.isNullOrBlank() && !isBlockedUrl(pixeldrainDirectUrl!!) && isDirectPlayableUrl(pixeldrainDirectUrl!!)) {
                candidates.add(CandidateLink("PixelDrain Fast CDN", pixeldrainDirectUrl!!))
            }
            if (!fslv2DirectUrl.isNullOrBlank() && isDirectPlayableUrl(fslv2DirectUrl!!) && candidates.none { it.url == fslv2DirectUrl }) {
                candidates.add(CandidateLink("FSLv2 Server", fslv2DirectUrl!!))
            }
            if (!fslDirectUrl.isNullOrBlank() && isDirectPlayableUrl(fslDirectUrl!!) && candidates.none { it.url == fslDirectUrl }) {
                candidates.add(CandidateLink("FSL Server", fslDirectUrl!!))
            }
            for (extra in extraCandidates) {
                if (isDirectPlayableUrl(extra.url) && candidates.none { it.url == extra.url }) {
                    candidates.add(extra)
                }
            }

            candidates.removeAll { !isDirectPlayableUrl(it.url) }

            val hasPixeldrain = candidates.any {
                val t = it.text.lowercase()
                val u = it.url.lowercase()
                t.contains("pixeldrain") || t.contains("pixelserver") ||
                    u.contains("pixeldrain") || u.contains("pixel.drain") || u.contains("pixeldra.in")
            }
            if (hasPixeldrain) {
                candidates.removeAll { GofileResolver.isGofilePageUrl(it.url) }
            }

            val hasPrimaryCandidate = candidates.any { StreamExtractor.isPrimaryServerCandidate(it.text, it.url) }
            val hasGofileFallback = !hasPixeldrain && candidates.any { GofileResolver.isGofilePageUrl(it.url) }
            val bestDirectUrl = candidates.firstOrNull()?.url

            if (!bestDirectUrl.isNullOrBlank() && (hasPrimaryCandidate || hasGofileFallback)) {
                return@withContext ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = bestDirectUrl,
                    candidates = candidates,
                    isSuccess = true,
                    errorMessage = null,
                    failureReason = ExtractionFailureReason.NONE
                )
            }
        } catch (httpErr: HttpFetchException) {
            when (httpErr.code) {
                404, 410 -> directSawNotFound = true
                403, 503 -> directHitCloudflare = true
                else -> directHitHttpServerError = true
            }
        } catch (_: IOException) {
            directHitIoException = true
        } catch (_: Exception) {
            directHitHttpServerError = true
        }

        val directConfirmedMissing = directSawNotFound ||
            (directConfirmedValidHubcloudPage && !directHitCloudflare && !directHitIoException && !directHitHttpServerError)

        // Fallback to MovizNow backend extractor (uses server cache first, then force refresh)
        val firstOutcome = extractViaBackendApi(trimmedRaw, force = false)
        val firstValid = firstOutcome.result?.takeIf { StreamExtractor.hasValidExtractedStream(it, rawUrl) }
        if (firstValid != null && firstValid.isSuccess && !firstValid.directUrl.isNullOrBlank()) {
            return@withContext firstValid
        }

        val secondOutcome = extractViaBackendApi(trimmedRaw, force = true)
        val secondValid = secondOutcome.result?.takeIf { StreamExtractor.hasValidExtractedStream(it, rawUrl) }
        if (secondValid != null && secondValid.isSuccess && !secondValid.directUrl.isNullOrBlank()) {
            return@withContext secondValid
        }

        val finalReason = when {
            secondOutcome.isConfirmedMissing || firstOutcome.isConfirmedMissing -> ExtractionFailureReason.SERVERS_MISSING
            directConfirmedMissing && (secondOutcome.failureReason == ExtractionFailureReason.BACKEND_ERROR || secondOutcome.failureReason == ExtractionFailureReason.CLOUDFLARE_BLOCKED) ->
                ExtractionFailureReason.SERVERS_MISSING
            secondOutcome.failureReason == ExtractionFailureReason.CLOUDFLARE_BLOCKED || directHitCloudflare ->
                ExtractionFailureReason.CLOUDFLARE_BLOCKED
            secondOutcome.failureReason == ExtractionFailureReason.NETWORK_ERROR || directHitIoException ->
                ExtractionFailureReason.NETWORK_ERROR
            else -> ExtractionFailureReason.BACKEND_ERROR
        }

        val finalMessage = when (finalReason) {
            ExtractionFailureReason.SERVERS_MISSING ->
                "Link expired or failed (Pixeldrain, FSL & FSL2 unavailable)"
            ExtractionFailureReason.NETWORK_ERROR ->
                "Internet connection error or timeout. Please check your connection and try again."
            ExtractionFailureReason.CLOUDFLARE_BLOCKED ->
                "Source server is temporarily protected or blocked. Please try again shortly."
            else ->
                "Extraction server is temporarily unavailable. Please try again shortly."
        }

        ExtractionResult(
            originalUrl = rawUrl,
            directUrl = null,
            candidates = emptyList(),
            isSuccess = false,
            errorMessage = finalMessage,
            failureReason = finalReason
        )
    }

    private fun extractViaBackendApi(rawUrl: String, force: Boolean): BackendApiOutcome {
        return try {
            val isVcloud = rawUrl.contains("vcloud", ignoreCase = true)
            val payload = JSONObject().apply {
                put("url", rawUrl)
                put("isVcloud", isVcloud)
                put("forceExtract", isExtractablePageUrl(rawUrl))
                put("force", force)
            }
            val req = Request.Builder()
                .url(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/hubcloud/direct-link"))
                .header("Accept", "application/json")
                .header("User-Agent", BROWSER_HEADERS["User-Agent"]!!)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
                }
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) {
                    return BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
                }
                val obj = JSONObject(body)
                if (obj.optBoolean("isCloudflare", false)) {
                    return BackendApiOutcome(failureReason = ExtractionFailureReason.CLOUDFLARE_BLOCKED)
                }
                if (obj.optBoolean("isBackendError", false)) {
                    return BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
                }

                val explicitNotFound = obj.optBoolean("isNotFound", false)
                val explicitServersMissing = obj.optBoolean("isServersMissing", false)
                val extractionCompleted = obj.optBoolean("extractionCompleted", false)

                if (explicitNotFound) {
                    return BackendApiOutcome(
                        failureReason = ExtractionFailureReason.SERVERS_MISSING,
                        isConfirmedMissing = true
                    )
                }

                val parsedCandidates = mutableListOf<CandidateLink>()
                val candArr = obj.optJSONArray("candidates")
                if (candArr != null) {
                    for (i in 0 until candArr.length()) {
                        val c = candArr.optJSONObject(i) ?: continue
                        val rawHref = cleanHref(c.optString("href").ifBlank { c.optString("url") })
                        if (rawHref.isBlank() || isBlockedUrl(rawHref)) continue

                        var resolvedHref = when {
                            rawHref.contains("pixeldrain", true) || rawHref.contains("pixeldra.in", true) || rawHref.contains("pixel.drain", true) ->
                                normalizePixeldrain(rawHref)
                            rawHref.contains("gpdl.hubcloud", true) ->
                                resolveRedirectTargetOnce(rawHref) ?: ""
                            else -> rawHref
                        }

                        if (resolvedHref.isBlank() || isBlockedUrl(resolvedHref) || !isDirectPlayableUrl(resolvedHref)) continue
                        val label = c.optString("text").trim().ifBlank { "Server ${parsedCandidates.size + 1}" }
                        if (parsedCandidates.none { it.url == resolvedHref }) {
                            parsedCandidates.add(CandidateLink(label, resolvedHref))
                        }
                    }
                }

                val rawTopUrl = cleanHref(obj.optString("url"))
                val normalizedTop = if (rawTopUrl.isBlank() || isBlockedUrl(rawTopUrl)) "" else when {
                    rawTopUrl.contains("pixeldrain", true) || rawTopUrl.contains("pixeldra.in", true) || rawTopUrl.contains("pixel.drain", true) ->
                        normalizePixeldrain(rawTopUrl)
                    rawTopUrl.contains("gpdl.hubcloud", true) ->
                        resolveRedirectTargetOnce(rawTopUrl) ?: ""
                    else -> rawTopUrl
                }
                if (normalizedTop.isNotBlank() &&
                    !isBlockedUrl(normalizedTop) &&
                    isDirectPlayableUrl(normalizedTop) &&
                    parsedCandidates.none { it.url == normalizedTop }
                ) {
                    parsedCandidates.add(0, CandidateLink("Direct Server", normalizedTop))
                }

                val gofileFallback = cleanHref(obj.optString("gofileUrl"))
                val hasPixInParsed = parsedCandidates.any {
                    val t = it.text.lowercase()
                    val u = it.url.lowercase()
                    t.contains("pixeldrain") || t.contains("pixelserver") ||
                        u.contains("pixeldrain") || u.contains("pixel.drain") || u.contains("pixeldra.in")
                }
                if (!hasPixInParsed && GofileResolver.isGofilePageUrl(gofileFallback)) {
                    val canonGofile = GofileResolver.canonicalPageUrl(gofileFallback)
                    if (parsedCandidates.none { it.url == canonGofile }) {
                        parsedCandidates.add(CandidateLink("Gofile Server", canonGofile))
                    }
                }

                if (parsedCandidates.isEmpty()) {
                    return if (explicitServersMissing || extractionCompleted) {
                        BackendApiOutcome(
                            failureReason = ExtractionFailureReason.SERVERS_MISSING,
                            isConfirmedMissing = true
                        )
                    } else {
                        BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
                    }
                }

                val extractionResult = ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = parsedCandidates.first().url,
                    candidates = parsedCandidates,
                    title = obj.optString("title", ""),
                    size = obj.optString("size", ""),
                    isSuccess = true,
                    errorMessage = null,
                    failureReason = ExtractionFailureReason.NONE
                )
                if (StreamExtractor.hasValidExtractedStream(extractionResult, rawUrl)) {
                    BackendApiOutcome(result = extractionResult)
                } else if (explicitServersMissing || extractionCompleted) {
                    BackendApiOutcome(
                        failureReason = ExtractionFailureReason.SERVERS_MISSING,
                        isConfirmedMissing = true
                    )
                } else {
                    BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
                }
            }
        } catch (_: IOException) {
            BackendApiOutcome(failureReason = ExtractionFailureReason.NETWORK_ERROR)
        } catch (_: Exception) {
            BackendApiOutcome(failureReason = ExtractionFailureReason.BACKEND_ERROR)
        }
    }

    private fun fetchHtml(url: String, referer: String? = null): String {
        val reqBuilder = Request.Builder().url(cleanHref(url))
        BROWSER_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", cleanHref(referer))
        }
        client.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code >= 400) {
                throw HttpFetchException(response.code, "HTTP ${response.code} fetching $url")
            }
            val finalHost = response.request.url.host
            if (response.isSuccessful && isHubcloudHost(finalHost)) {
                updateActiveHubcloudDomain("${response.request.url.scheme}://$finalHost")
            }
            return response.body?.string().orEmpty()
        }
    }

    private fun isGatewayCandidateBlocked(resolvedUrl: String, rawHref: String): Boolean {
        val h = rawHref.trim().lowercase()
        if (h.isEmpty() || h == "#" || h.startsWith("javascript:")) return true
        if (isBlockedUrl(resolvedUrl) || isBlockedUrl(rawHref)) return true
        val l = resolvedUrl.lowercase()
        if (l.contains("winexch") || l.contains("bonuscaf") || l.contains("a-ads") ||
            l.contains("tinyurl") || l.contains("snvhost") || l.contains("hubcloud.fans") ||
            l.contains("/drive/admin") || l.contains("google.com") || l.contains("t.me/") ||
            l.contains("/tg/go")
        ) return true
        return false
    }

    private fun findGatewayUrl(html: String, baseUrl: String): String? {
        // 1. Meta refresh tag check
        val metaRefresh = Pattern.compile("<meta[^>]+http-equiv=[\"']refresh[\"'][^>]+content=[\"'][^\"']*url=([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val metaMatcher = metaRefresh.matcher(html)
        if (metaMatcher.find()) {
            val refreshUrl = cleanHref(metaMatcher.group(1).orEmpty())
            if (refreshUrl.isNotEmpty()) {
                val resolved = resolveUrl(baseUrl, refreshUrl)
                if (!isGatewayCandidateBlocked(resolved, refreshUrl)) return resolved
            }
        }

        // 2. Check #download anchor or JS getElementById("download").href / var url = '...'
        val idDownloadRegex = Pattern.compile(
            "<a(?![a-zA-Z0-9_-])[^>]*id\\s*=\\s*[\"']download[\"'][^>]*href\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (idDownloadRegex.find()) {
            val href = cleanHref(idDownloadRegex.group(1).orEmpty())
            val resolved = resolveUrl(baseUrl, href)
            if (!isGatewayCandidateBlocked(resolved, href)) return resolved
        }

        val idDownloadHrefFirst = Pattern.compile(
            "<a(?![a-zA-Z0-9_-])[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*id\\s*=\\s*[\"']download[\"']",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (idDownloadHrefFirst.find()) {
            val href = cleanHref(idDownloadHrefFirst.group(1).orEmpty())
            val resolved = resolveUrl(baseUrl, href)
            if (!isGatewayCandidateBlocked(resolved, href)) return resolved
        }

        // 3. JavaScript var url = '...' (used by HubCloud & VCloud)
        val varUrlMatcher = Pattern.compile(
            "(?:var|let|const)\\s+url\\s*=\\s*[\"'](https?://[^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (varUrlMatcher.find()) {
            val jsVarUrl = cleanHref(varUrlMatcher.group(1).orEmpty())
            val resolved = resolveUrl(baseUrl, jsVarUrl)
            if (!isGatewayCandidateBlocked(resolved, jsVarUrl)) return resolved
        }

        // 4. Anchor tags (using <a(?![a-zA-Z0-9_-]) so <animateTransform> never eats <a> tags!)
        val pattern = Pattern.compile("<a(?![a-zA-Z0-9_-])([^>]*)>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val hrefAttrPattern = Pattern.compile("href\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(html)

        var fallbackTextGateway: String? = null
        while (matcher.find()) {
            val attrs = matcher.group(1).orEmpty()
            val hrefM = hrefAttrPattern.matcher(attrs)
            if (!hrefM.find()) continue
            val rawHref = cleanHref(hrefM.group(1).orEmpty())
            val resolved = resolveUrl(baseUrl, rawHref)
            if (isGatewayCandidateBlocked(resolved, rawHref)) continue

            val lowerHref = resolved.lowercase()
            val text = matcher.group(2).orEmpty().replace(Regex("<[^>]*>"), "").trim().lowercase()

            if (lowerHref.contains("gamerxyt.com") ||
                lowerHref.contains("sportverse.cc") ||
                lowerHref.contains("hubcloud.php") ||
                lowerHref.contains("gadgetscloud") ||
                lowerHref.contains("vcloud.php") ||
                (isHubcloudHost(runCatching { java.net.URI(resolved).host.orEmpty() }.getOrDefault("")) &&
                    (lowerHref.contains("/drive/") || lowerHref.contains("/video/") || text.contains("hubcloud")))
            ) {
                return resolved
            }

            if (fallbackTextGateway == null && (
                    lowerHref.contains("generator") ||
                        text.contains("generate direct download link") ||
                        text.contains("download link") ||
                        text.contains("proceed to download") ||
                        text.contains("hubcloud server")
                    )
            ) {
                fallbackTextGateway = resolved
            }
        }
        if (fallbackTextGateway != null) return fallbackTextGateway

        // 5. Fallback JavaScript location redirect (skipping onpopstate ad redirects)
        val sanitizedScriptHtml = html.replace(
            Regex("window\\.onpopstate\\s*=\\s*function\\s*\\([^)]*\\)\\s*\\{[^}]*\\}", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
        val jsRedirect = Pattern.compile("(?:window\\.)?location(?:\\.href)?\\s*=\\s*[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val jsMatcher = jsRedirect.matcher(sanitizedScriptHtml)
        while (jsMatcher.find()) {
            val jsUrl = cleanHref(jsMatcher.group(1).orEmpty())
            val resolved = resolveUrl(baseUrl, jsUrl)
            if (!isGatewayCandidateBlocked(resolved, jsUrl) && resolved != baseUrl) {
                return resolved
            }
        }

        return null
    }

    private fun resolveUrl(baseUrl: String, relUrl: String): String {
        val cleaned = cleanHref(relUrl)
        return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) cleaned else {
            try {
                java.net.URI(baseUrl).resolve(cleaned).toString()
            } catch (_: Exception) {
                cleaned
            }
        }
    }

    private fun parseStreamsFromHtml(
        html: String,
        baseUrl: String,
        onPixeldrain: (String) -> Unit,
        onFslv2: (String) -> Unit,
        onFsl: (String) -> Unit,
        onOther: (String, String) -> Unit
    ) {
        // Direct regex scan for PixelDrain URLs anywhere in the raw HTML / scripts
        val pdDirectPattern = Pattern.compile(
            "https?://(?:www\\.)?(?:pixeldrain\\.(?:dev|com|net)|pixel\\.drain|pixeldra\\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )
        val pdDirectMatcher = pdDirectPattern.matcher(html)
        while (pdDirectMatcher.find()) {
            val fileId = pdDirectMatcher.group(1).orEmpty()
            if (fileId.isNotBlank() && fileId.lowercase() !in BLOCKED_PIXELDRAIN_IDS) {
                val directPd = "https://pixeldrain.com/api/file/$fileId"
                onPixeldrain(directPd)
            }
        }

        // Anchor tags parsing (<a(?![a-zA-Z0-9_-]) prevents <animateTransform> from swallowing <a> tags)
        val pattern = Pattern.compile("<a(?![a-zA-Z0-9_-])([^>]*)>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val hrefAttrPattern = Pattern.compile("href\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE)
        val idAttrPattern = Pattern.compile("id\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(html)

        while (matcher.find()) {
            val attrs = matcher.group(1).orEmpty()
            val text = matcher.group(2).orEmpty().replace(Regex("<[^>]*>"), "").trim()
            val hrefM = hrefAttrPattern.matcher(attrs)
            var rawHref = if (hrefM.find()) cleanHref(hrefM.group(1).orEmpty()) else ""

            val idM = idAttrPattern.matcher(attrs)
            if (idM.find()) {
                val elemId = idM.group(1).orEmpty()
                if (elemId.isNotBlank()) {
                    val directJs = Pattern.compile(
                        "getElementById\\(\\s*[\"']${Pattern.quote(elemId)}[\"']\\s*\\)\\.href\\s*=\\s*[\"']([^\"']+)[\"']",
                        Pattern.CASE_INSENSITIVE
                    ).matcher(html)
                    if (directJs.find()) {
                        rawHref = cleanHref(directJs.group(1).orEmpty())
                    } else {
                        val varAssign = Pattern.compile(
                            "getElementById\\(\\s*[\"']${Pattern.quote(elemId)}[\"']\\s*\\)\\.href\\s*=\\s*([a-zA-Z0-9_]+)",
                            Pattern.CASE_INSENSITIVE
                        ).matcher(html)
                        if (varAssign.find()) {
                            val varName = varAssign.group(1).orEmpty()
                            val varDecl = Pattern.compile(
                                "(?:var|let|const)\\s+${Pattern.quote(varName)}\\s*=\\s*[\"']([^\"']+)[\"']",
                                Pattern.CASE_INSENSITIVE
                            ).matcher(html)
                            if (varDecl.find()) {
                                rawHref = cleanHref(varDecl.group(1).orEmpty())
                            }
                        }
                    }
                }
            }

            if (rawHref.isBlank() || rawHref == "#" || rawHref.startsWith("javascript:", ignoreCase = true)) {
                continue
            }

            val resolvedHref = resolveUrl(baseUrl, rawHref)
            val lowerHref = resolvedHref.lowercase()
            val lowerText = text.lowercase()

            // Skip non-streamable links (gamerxyt, ads, logins, etc.)
            if (isNonStreamableUrl(resolvedHref)) continue

            // 1. PixelDrain detection
            if (lowerHref.contains("pixeldrain") || lowerHref.contains("pixeldra.in") || lowerHref.contains("pixel.drain") ||
                lowerText.contains("pixelserver") || lowerText.contains("pixeldrain")
            ) {
                val directPd = normalizePixeldrain(resolvedHref)
                if (directPd.isNotBlank() && !isBlockedUrl(directPd)) {
                    onPixeldrain(directPd)
                }
            }
            // 2. 10Gbps / gpdl.hubcloud.* redirector -> resolve 302 to direct CDN (workers.dev)
            else if (lowerHref.contains("gpdl.hubcloud") || lowerText.contains("10gbps")) {
                val redirected = resolveRedirectTargetOnce(resolvedHref, referer = baseUrl)
                if (!redirected.isNullOrBlank() && isDirectPlayableUrl(redirected)) {
                    onOther("10Gbps Fast Server", redirected)
                }
            }
            // 3. Skip intermediate HubCloud/HubDrive/VCloud pages here (gateway traversal handles those)
            else if (isExtractablePageUrl(resolvedHref)) {
                continue
            }
            // 4. FSLv2 Server detection (e.g. Download [FSLv2 Server])
            else if (lowerText.contains("fslv2") || lowerText.contains("fsl v2") || lowerHref.contains("fslv2")) {
                onFslv2(resolvedHref)
            }
            // 5. FSL Server detection (e.g. Download [FSL Server])
            else if (lowerText.contains("fsl server") || lowerText.contains("[fsl server]") ||
                (lowerText.contains("fsl") && !lowerText.contains("v2")) ||
                (lowerHref.contains("fsl") && !lowerHref.contains("fslv2"))
            ) {
                onFsl(resolvedHref)
            }
            // 6. Cloudflare R2 direct cloud storage links from HubCloud generator
            else if (lowerHref.contains("cloudflarestorage.com") || lowerHref.contains("r2.dev")) {
                if (lowerText.contains("v2") || lowerHref.contains("hub3")) {
                    onFslv2(resolvedHref)
                } else {
                    onFsl(resolvedHref)
                }
            }
            // 7. GoFile fallback link (kept when Pixeldrain is missing)
            else if (GofileResolver.isGofilePageUrl(resolvedHref)) {
                onOther("Gofile Server", GofileResolver.canonicalPageUrl(resolvedHref))
            }
            // 8. Buzz Server / FastDL / workers.dev / direct video streams
            else if (
                lowerText.contains("buzz") ||
                lowerHref.contains("fuckingfast.net") ||
                lowerHref.contains("workers.dev") ||
                lowerHref.contains("bbdownload") ||
                lowerHref.endsWith(".mp4") ||
                lowerHref.endsWith(".mkv") ||
                lowerHref.endsWith(".zip")
            ) {
                val label = when {
                    lowerText.contains("buzz") || lowerHref.contains("fuckingfast.net") -> "Buzz Server"
                    text.isNotBlank() -> text
                    else -> "Direct Media Stream"
                }
                onOther(label, resolvedHref)
            }
        }
    }

    private data class TgScanResult(
        val tgGoUrl: String = "",
        val tgDirectUrl: String = "",
        val gatewayUrl: String = "",
        val nextGenUrl: String = ""
    )

    fun formatTgUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().replace("&amp;", "&")
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith("tg://", ignoreCase = true)) return trimmed
        return try {
            val uri = java.net.URI(trimmed)
            val host = uri.host?.lowercase().orEmpty()
            if (host.contains("t.me") || host.contains("telegram.me")) {
                val pathSegments = uri.path?.trim('/')?.split('/')?.filter { it.isNotBlank() }.orEmpty()
                val domain = pathSegments.firstOrNull().orEmpty()
                val query = uri.rawQuery.orEmpty()
                val startParam = query.split('&')
                    .mapNotNull { part ->
                        val idx = part.indexOf('=')
                        if (idx > 0 && part.substring(0, idx).equals("start", ignoreCase = true)) {
                            part.substring(idx + 1)
                        } else null
                    }
                    .firstOrNull()

                when {
                    domain.isNotBlank() && !domain.startsWith("+") && !startParam.isNullOrBlank() ->
                        "tg://resolve?domain=$domain&start=$startParam"
                    domain.isNotBlank() && !domain.startsWith("+") && pathSegments.size == 1 ->
                        "tg://resolve?domain=$domain"
                    else -> trimmed
                }
            } else {
                trimmed
            }
        } catch (_: Exception) {
            trimmed
        }
    }

    /**
     * Converts a `tg://resolve?domain=BOT&start=PARAM` deep link into a standard
     * `https://t.me/BOT?start=PARAM` web/universal link as a fallback.
     */
    fun toHttpsTelegramUrl(url: String): String? {
        val trimmed = url.trim().replace("&amp;", "&")
        if (trimmed.startsWith("https://t.me/") || trimmed.startsWith("https://telegram.me/")) {
            return trimmed
        }
        if (!trimmed.startsWith("tg://", ignoreCase = true)) return null
        return try {
            val queryPart = trimmed.substringAfter("?", "")
            if (queryPart.isBlank()) return null
            var domain = ""
            var start = ""
            var post = ""
            for (pair in queryPart.split("&")) {
                val idx = pair.indexOf('=')
                if (idx <= 0) continue
                val k = pair.substring(0, idx).lowercase()
                val v = pair.substring(idx + 1)
                when (k) {
                    "domain" -> domain = v
                    "start" -> start = v
                    "post" -> post = v
                }
            }
            if (domain.isBlank()) return null
            when {
                start.isNotBlank() -> "https://t.me/$domain?start=$start"
                post.isNotBlank() -> "https://t.me/$domain/$post"
                else -> "https://t.me/$domain"
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isIgnoredTelegramChannel(href: String): Boolean {
        val lower = href.lowercase()
        return lower.contains("t.me/hubcloudreport") ||
            lower.contains("t.me/hubdrive") ||
            lower.contains("t.me/joinchat")
    }

    private fun scanHtmlForTelegramLinks(html: String, baseUrl: String): TgScanResult {
        var tgGoUrl = ""
        var tgDirectUrl = ""
        var gatewayUrl = ""
        var nextGenUrl = ""

        val anchorPattern = Pattern.compile("<a(?![a-zA-Z0-9_-])([^>]*)>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val hrefAttrPattern = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val matcher = anchorPattern.matcher(html)

        while (matcher.find()) {
            val attrs = matcher.group(1).orEmpty()
            val hrefM = hrefAttrPattern.matcher(attrs)
            if (!hrefM.find()) continue
            val rawHref = cleanHref(hrefM.group(1).orEmpty())
            if (rawHref.isEmpty() || rawHref == "#" || rawHref.startsWith("javascript:", ignoreCase = true)) continue
            val innerHtml = matcher.group(2).orEmpty()
            val text = innerHtml.replace(Regex("<[^>]*>"), "").trim().lowercase()
            val lowerHtml = innerHtml.lowercase()
            val lowerHref = rawHref.lowercase()

            if (isIgnoredTelegramChannel(lowerHref)) continue

            when {
                lowerHref.contains("/tg/go") -> {
                    tgGoUrl = resolveUrl(baseUrl, rawHref)
                }
                lowerHref.startsWith("tg://") || lowerHref.contains("t.me/") || lowerHref.contains("telegram.me/") -> {
                    tgDirectUrl = rawHref
                }
                text.contains("telegram") || lowerHtml.contains("fa-telegram") -> {
                    if (tgGoUrl.isEmpty()) {
                        tgGoUrl = resolveUrl(baseUrl, rawHref)
                    }
                }
                lowerHref.contains("gamerxyt.com") -> {
                    if (gatewayUrl.isEmpty()) {
                        gatewayUrl = resolveUrl(baseUrl, rawHref)
                    }
                }
                text.contains("generate direct download link") ||
                    text.contains("download link") ||
                    text.contains("proceed to download") ||
                    lowerHref.contains("hubcloud.php") ||
                    lowerHref.contains("sportverse.cc") ||
                    lowerHref.contains("gadgetscloud") ||
                    lowerHref.contains("generator") ||
                    lowerHref.contains("vcloud.php") -> {
                    if (nextGenUrl.isEmpty()) {
                        nextGenUrl = resolveUrl(baseUrl, rawHref)
                    }
                }
            }
        }

        if (tgGoUrl.isEmpty()) {
            val tgGoRegex = Pattern.compile("href=[\"']([^\"']*/tg/go[^\"']*)[\"']", Pattern.CASE_INSENSITIVE)
            val m = tgGoRegex.matcher(html)
            if (m.find()) {
                val rawFound = m.group(1).orEmpty().replace("&amp;", "&")
                if (rawFound.isNotBlank()) {
                    tgGoUrl = resolveUrl(baseUrl, rawFound)
                }
            }
        }

        if (tgDirectUrl.isEmpty()) {
            val tgDirectRegex = Pattern.compile("(tg://resolve\\?[^\\s\"'<>]+)", Pattern.CASE_INSENSITIVE)
            val m = tgDirectRegex.matcher(html)
            if (m.find()) {
                tgDirectUrl = m.group(1).orEmpty().replace("&amp;", "&")
            }
        }

        if (gatewayUrl.isEmpty()) {
            val gxRegex = Pattern.compile("href=[\"'](https?://[^\"']*gamerxyt\\.com[^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
            val m = gxRegex.matcher(html)
            if (m.find()) {
                gatewayUrl = m.group(1).orEmpty().replace("&amp;", "&")
            }
        }

        if (nextGenUrl.isEmpty()) {
            val gw = findGatewayUrl(html, baseUrl)
            if (!gw.isNullOrBlank()) {
                nextGenUrl = gw.replace("&amp;", "&")
            }
        }

        return TgScanResult(
            tgGoUrl = tgGoUrl,
            tgDirectUrl = tgDirectUrl,
            gatewayUrl = gatewayUrl,
            nextGenUrl = nextGenUrl
        )
    }

    private fun extractTelegramTargetFromTgGoPage(tgGoUrl: String, referer: String? = null): String? {
        var currentUrl = tgGoUrl.replace("&amp;", "&")
        var currentReferer = referer

        for (hop in 0 until 6) {
            val reqBuilder = Request.Builder().url(currentUrl)
            BROWSER_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (!currentReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", currentReferer)
            }

            noRedirectClient.newCall(reqBuilder.build()).execute().use { response ->
                val location = response.header("Location")?.trim()?.replace("&amp;", "&")
                val body = response.body?.string().orEmpty()

                if (!location.isNullOrBlank()) {
                    if (location.startsWith("tg://", ignoreCase = true) ||
                        ((location.contains("t.me/") || location.contains("telegram.me/")) && !isIgnoredTelegramChannel(location))
                    ) {
                        return formatTgUrl(location)
                    }
                    if (response.code in 300..399) {
                        currentReferer = currentUrl
                        currentUrl = resolveUrl(currentUrl, location)
                        return@use
                    }
                }

                // Check direct tg:// URL in HTML (meta refresh, anchor href, or JS script)
                val tgSchemeMatcher = Pattern.compile("(tg://resolve\\?[^\\s\"'<>]+|tg://[^\\s\"'<>]+)", Pattern.CASE_INSENSITIVE).matcher(body)
                if (tgSchemeMatcher.find()) {
                    val found = tgSchemeMatcher.group(1).orEmpty().replace("&amp;", "&")
                    if (found.isNotBlank()) return formatTgUrl(found)
                }

                // Check https://t.me/... or https://telegram.me/... in HTML
                val tMeMatcher = Pattern.compile("(https?://(?:t\\.me|telegram\\.me)/[^\\s\"'<>]+)", Pattern.CASE_INSENSITIVE).matcher(body)
                while (tMeMatcher.find()) {
                    val candidate = tMeMatcher.group(1).orEmpty().replace("&amp;", "&")
                    if (candidate.isNotBlank() && !isIgnoredTelegramChannel(candidate)) {
                        return formatTgUrl(candidate)
                    }
                }

                return null
            }
        }
        return null
    }

    private fun resolveTelegramViaBackendApi(rawUrl: String): String? {
        return try {
            val encoded = java.net.URLEncoder.encode(rawUrl, "UTF-8")
            val apiUrl = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/resolve-tg?url=$encoded")
            val req = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .header("User-Agent", BROWSER_HEADERS["User-Agent"]!!)
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string().orEmpty()
                val urlMatch = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(body)
                if (urlMatch.find()) {
                    val extracted = urlMatch.group(1).orEmpty()
                        .replace("\\/", "/")
                        .replace("\\u0026", "&")
                        .trim()
                    if (extracted.isNotBlank()) formatTgUrl(extracted) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves a HubCloud / VCloud / HubDrive / direct link into a Telegram Bot deep link
     * (`tg://resolve?domain=...&start=...` or `https://t.me/...`).
     */
    suspend fun resolveTelegramUrl(rawUrl: String): String? = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return@withContext null

        if (trimmed.startsWith("tg://", ignoreCase = true) ||
            trimmed.contains("t.me/", ignoreCase = true) ||
            trimmed.contains("telegram.me/", ignoreCase = true)
        ) {
            return@withContext formatTgUrl(trimmed)
        }

        resolveActiveHubcloudDomain(false)
        val targetUrl = normalizeUrl(trimmed)
        var tgGoTarget = ""

        try {
            // Hop 1: Fetch initial HubCloud / VCloud page
            val hop1Html = fetchHtml(targetUrl)
            var found = scanHtmlForTelegramLinks(hop1Html, targetUrl)

            if (found.tgDirectUrl.isNotBlank()) {
                return@withContext formatTgUrl(found.tgDirectUrl)
            }

            // Hop 2: Follow intermediate generator link if needed
            var lastBaseUrl = targetUrl
            if (found.tgGoUrl.isBlank() && found.gatewayUrl.isBlank() && found.nextGenUrl.isNotBlank()) {
                val hop2Html = fetchHtml(found.nextGenUrl, referer = targetUrl)
                lastBaseUrl = found.nextGenUrl
                found = scanHtmlForTelegramLinks(hop2Html, found.nextGenUrl)
                if (found.tgDirectUrl.isNotBlank()) {
                    return@withContext formatTgUrl(found.tgDirectUrl)
                }
            }

            tgGoTarget = found.tgGoUrl

            // Hop 3: Follow gamerxyt.com or gateway page if needed
            if (tgGoTarget.isBlank() && found.gatewayUrl.isNotBlank()) {
                val gwHtml = fetchHtml(found.gatewayUrl, referer = lastBaseUrl)
                val gwFound = scanHtmlForTelegramLinks(gwHtml, found.gatewayUrl)
                if (gwFound.tgDirectUrl.isNotBlank()) {
                    return@withContext formatTgUrl(gwFound.tgDirectUrl)
                }
                tgGoTarget = gwFound.tgGoUrl
                lastBaseUrl = found.gatewayUrl
            }

            if (tgGoTarget.isNotBlank()) {
                val resolvedFromGo = extractTelegramTargetFromTgGoPage(tgGoTarget, referer = lastBaseUrl)
                if (!resolvedFromGo.isNullOrBlank()) {
                    return@withContext resolvedFromGo
                }
            }
        } catch (_: Exception) {
            // Fall through to backend API resolver
        }

        // Fallback to MovizNow backend API (/api/resolve-tg) if direct mobile scraping was blocked by ISP/Cloudflare
        val apiResolved = resolveTelegramViaBackendApi(trimmed)
        if (!apiResolved.isNullOrBlank()) {
            return@withContext apiResolved
        }

        // Last-resort fallback if we at least found the /tg/go redirect endpoint
        if (tgGoTarget.isNotBlank()) {
            return@withContext tgGoTarget
        }

        null
    }

    private suspend fun getFirebaseBearerToken(): String? {
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return null
        return runCatching { currentUser.getIdToken(false).await()?.token?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: runCatching { currentUser.getIdToken(true).await()?.token?.trim() }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
    }

    /**
     * Resolves a sanitized catalog slot via Web's R2 proxy (`POST /api/catalog/extract-link`)
     * using Firebase Auth Bearer token. Never leaks HubCloud/HubDrive/VCloud URLs to the client.
     */
    suspend fun extractCatalogSlot(
        contentId: String,
        slot: LinkSlotDescriptor,
        force: Boolean = false
    ): ExtractionResult = withContext(Dispatchers.IO) {
        val cleanId = contentId.trim()
        val slotKey = slot.cacheKey(cleanId)
        val fallbackName = slot.linkName?.takeIf { it.isNotBlank() } ?: "Direct Server"
        if (cleanId.isEmpty()) {
            return@withContext ExtractionResult(
                originalUrl = slotKey,
                isSuccess = false,
                errorMessage = "Invalid content ID",
                failureReason = ExtractionFailureReason.BACKEND_ERROR
            )
        }

        val idToken = getFirebaseBearerToken()
            ?: return@withContext ExtractionResult(
                originalUrl = slotKey,
                isSuccess = false,
                errorMessage = "Please sign in again to stream or download.",
                failureReason = ExtractionFailureReason.BACKEND_ERROR
            )

        return@withContext try {
            val bodyJson = JSONObject().apply {
                put("contentId", cleanId)
                put("slot", slot.toJson())
                put("force", force)
            }
            val req = Request.Builder()
                .url(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/catalog/extract-link"))
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                .header("User-Agent", BROWSER_HEADERS["User-Agent"]!!)
                .build()

            client.newCall(req).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.code == 401) {
                    return@withContext ExtractionResult(
                        originalUrl = slotKey,
                        isSuccess = false,
                        errorMessage = "Session expired. Please sign in again.",
                        failureReason = ExtractionFailureReason.BACKEND_ERROR
                    )
                }
                val parsedJson = runCatching { JSONObject(rawBody) }.getOrNull()
                if (parsedJson != null) {
                    return@withContext CatalogLinkSanitizer.normalizeMinimalExtractLinkResponse(
                        json = parsedJson,
                        fallbackLinkName = fallbackName,
                        slotKey = slotKey
                    )
                }
                ExtractionResult(
                    originalUrl = slotKey,
                    isSuccess = false,
                    errorMessage = if (!response.isSuccessful) "Server error (HTTP ${response.code})" else "Empty server response",
                    failureReason = ExtractionFailureReason.BACKEND_ERROR
                )
            }
        } catch (_: Exception) {
            ExtractionResult(
                originalUrl = slotKey,
                isSuccess = false,
                errorMessage = "Unable to connect to cloud server. Please check your internet connection.",
                failureReason = ExtractionFailureReason.NETWORK_ERROR
            )
        }
    }

    /**
     * Resolves a Telegram Bot deep link (`tg://...` / `https://t.me/...`) for a sanitized catalog slot
     * via Web's R2 proxy (`POST /api/catalog/resolve-tg-slot`) using Firebase Auth Bearer token.
     */
    suspend fun resolveCatalogTelegramSlot(
        contentId: String,
        slot: LinkSlotDescriptor
    ): String? = withContext(Dispatchers.IO) {
        val cleanId = contentId.trim()
        if (cleanId.isEmpty()) return@withContext null
        val idToken = getFirebaseBearerToken() ?: return@withContext null

        return@withContext try {
            val bodyJson = JSONObject().apply {
                put("contentId", cleanId)
                put("slot", slot.toJson())
            }
            val req = Request.Builder()
                .url(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/catalog/resolve-tg-slot"))
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                .header("User-Agent", BROWSER_HEADERS["User-Agent"]!!)
                .build()

            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val rawBody = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: return@withContext null
                if (!json.optBoolean("ok", false)) return@withContext null
                val resolvedUrl = json.optString("url", "").trim()
                if (resolvedUrl.isBlank() || CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(resolvedUrl)) {
                    null
                } else {
                    formatTgUrl(resolvedUrl)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
