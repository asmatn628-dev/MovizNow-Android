package com.moviznow.app.data.extractor

import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ExtractionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val BROWSER_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val HUBCLOUD_HOST_REGEX = Regex("^(?:.*\\.)?(?:hubcloud|hubcould)\\.[a-z0-9-]+$", RegexOption.IGNORE_CASE)
    private val HUBCLOUD_URL_REGEX = Regex("https?://(?:www\\.)?(?:hubcloud|hubcould)\\.[a-z0-9-]+", RegexOption.IGNORE_CASE)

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
            if (isHubcloudHost(host)) {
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

        // 1. Check backend auto-resolver first (handles ISP-blocked regions and keeps Web + Android synced)
        try {
            val apiReq = Request.Builder()
                .url("https://moviznow.com/api/domains/hubcloud" + if (force) "?force=1" else "")
                .header("Accept", "application/json")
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
            // Fall back to direct live redirect probing
        }

        // 2. Direct live redirect probe across HubCloud seeds (HEAD, then GET fallback for servers rejecting HEAD)
        val candidates = (listOf(activeHubcloudDomain) + HUBCLOUD_PROBE_SEEDS).distinct()
        for (seed in candidates) {
            try {
                val headReq = Request.Builder().url(seed).head()
                BROWSER_HEADERS.forEach { (k, v) -> headReq.header(k, v) }
                probeClient.newCall(headReq.build()).execute().use { res ->
                    val finalHost = res.request.url.host
                    if (res.code in 200..399 && isHubcloudHost(finalHost)) {
                        return updateActiveHubcloudDomain("${res.request.url.scheme}://$finalHost")
                    }
                }
            } catch (_: Exception) {
                // Try GET fallback below
            }
            try {
                val getReq = Request.Builder().url(seed).get()
                BROWSER_HEADERS.forEach { (k, v) -> getReq.header(k, v) }
                probeClient.newCall(getReq.build()).execute().use { res ->
                    val finalHost = res.request.url.host
                    if (res.code in 200..399 && isHubcloudHost(finalHost)) {
                        return updateActiveHubcloudDomain("${res.request.url.scheme}://$finalHost")
                    }
                }
            } catch (_: Exception) {
                // Try next seed
            }
        }

        lastDomainResolvedAtMs = System.currentTimeMillis()
        return activeHubcloudDomain
    }

    fun normalizeUrl(rawUrl: String, targetDomain: String = activeHubcloudDomain): String {
        var url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        val cleanTarget = targetDomain.trim().trimEnd('/')
        if (HUBCLOUD_URL_REGEX.containsMatchIn(url)) {
            return url.replace(HUBCLOUD_URL_REGEX, cleanTarget)
        }
        if (url.contains("hubdrive") && !url.contains("hubdrive.space")) {
            return url.replace(Regex("https?://(www\\.)?[^/]+"), DEFAULT_HUBDRIVE)
        }
        return url
    }

    private val BLOCKED_PIXELDRAIN_IDS = setOf("negn6f")

    fun isBlockedUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isEmpty()) return true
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
        if (lower.isEmpty()) return true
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
            "telegram",
            "t.me",
            "a-ads.com",
            "winexch.com",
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

    /**
     * Complete multi-hop extraction from HubCloud to:
     * - Server 1: PixelDrain direct CDN URL (top priority, unchanged)
     * - Server 2: FSLv2 Server (Cloudflare R2 / fast server)
     * - Server 3: FSL Server (Cloudflare R2 / fast server)
     *
     * Intermediate gateway links like gamerxyt.com are completely excluded.
     */
    suspend fun extract(rawUrl: String): ExtractionResult = withContext(Dispatchers.IO) {
        resolveActiveHubcloudDomain(false)
        var targetUrl = normalizeUrl(rawUrl)

        // If already a PixelDrain link
        if (targetUrl.contains("pixeldrain") || targetUrl.contains("pixeldra.in")) {
            val direct = normalizePixeldrain(targetUrl)
            if (direct.isBlank() || isBlockedUrl(direct)) {
                return@withContext ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = null,
                    candidates = emptyList(),
                    isSuccess = false,
                    errorMessage = "Blocked or unavailable PixelDrain link"
                )
            }
            return@withContext ExtractionResult(
                originalUrl = rawUrl,
                directUrl = direct,
                candidates = listOf(CandidateLink("PixelDrain Fast CDN", direct)),
                isSuccess = true
            )
        }

        // If already direct video format (and not a web gateway)
        if ((targetUrl.endsWith(".mp4") || targetUrl.endsWith(".mkv")) && !isNonStreamableUrl(targetUrl) && !targetUrl.contains("hubcloud")) {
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

        try {
            // Hop 1: Fetch initial HubCloud page (with automatic live-domain re-probe retry on failure)
            val hop1Html = try {
                fetchHtml(targetUrl)
            } catch (firstErr: Exception) {
                val refreshed = resolveActiveHubcloudDomain(force = true)
                val retriedUrl = normalizeUrl(rawUrl, refreshed)
                if (retriedUrl != targetUrl) {
                    targetUrl = retriedUrl
                    fetchHtml(targetUrl)
                } else {
                    throw firstErr
                }
            }

            parseStreamsFromHtml(
                html = hop1Html,
                baseUrl = targetUrl,
                onPixeldrain = { if (pixeldrainDirectUrl == null) pixeldrainDirectUrl = it },
                onFslv2 = { if (fslv2DirectUrl == null) fslv2DirectUrl = it },
                onFsl = { if (fslDirectUrl == null) fslDirectUrl = it },
                onOther = { label, url ->
                    if (!isNonStreamableUrl(url) && extraCandidates.none { it.url == url }) {
                        extraCandidates.add(CandidateLink(label, url))
                    }
                }
            )

            // Hop 2: Scan for gateway or intermediate generator links (e.g. gamerxyt.com, sportverse, gadgetscloud)
            val gatewayUrl = findGatewayUrl(hop1Html, targetUrl)
            if (gatewayUrl != null) {
                val hop2Html = fetchHtml(gatewayUrl, referer = targetUrl)
                parseStreamsFromHtml(
                    html = hop2Html,
                    baseUrl = gatewayUrl,
                    onPixeldrain = { if (pixeldrainDirectUrl == null) pixeldrainDirectUrl = it },
                    onFslv2 = { if (fslv2DirectUrl == null) fslv2DirectUrl = it },
                    onFsl = { if (fslDirectUrl == null) fslDirectUrl = it },
                    onOther = { label, url ->
                        if (!isNonStreamableUrl(url) && extraCandidates.none { it.url == url }) {
                            extraCandidates.add(CandidateLink(label, url))
                        }
                    }
                )

                // Hop 3: If still missing streams, check if Hop 2 has a secondary redirect
                if (pixeldrainDirectUrl == null && fslv2DirectUrl == null && fslDirectUrl == null) {
                    val hop3Gateway = findGatewayUrl(hop2Html, gatewayUrl)
                    if (hop3Gateway != null && hop3Gateway != gatewayUrl) {
                        val hop3Html = fetchHtml(hop3Gateway, referer = gatewayUrl)
                        parseStreamsFromHtml(
                            html = hop3Html,
                            baseUrl = hop3Gateway,
                            onPixeldrain = { if (pixeldrainDirectUrl == null) pixeldrainDirectUrl = it },
                            onFslv2 = { if (fslv2DirectUrl == null) fslv2DirectUrl = it },
                            onFsl = { if (fslDirectUrl == null) fslDirectUrl = it },
                            onOther = { label, url ->
                                if (!isNonStreamableUrl(url) && extraCandidates.none { it.url == url }) {
                                    extraCandidates.add(CandidateLink(label, url))
                                }
                            }
                        )
                    }
                }
            }

            // Construct candidates list in the exact priority order:
            // Server 1: Pixeldrain (as requested, kept as Pixeldrain as it is)
            // Server 2: FSLv2 Server (when available)
            // Server 3: FSL Server (when available)
            val candidates = mutableListOf<CandidateLink>()

            if (!pixeldrainDirectUrl.isNullOrBlank() && !isBlockedUrl(pixeldrainDirectUrl!!)) {
                candidates.add(CandidateLink("PixelDrain Fast CDN", pixeldrainDirectUrl!!))
            }
            if (!fslv2DirectUrl.isNullOrBlank() && !isNonStreamableUrl(fslv2DirectUrl!!) && candidates.none { it.url == fslv2DirectUrl }) {
                candidates.add(CandidateLink("FSLv2 Server", fslv2DirectUrl!!))
            }
            if (!fslDirectUrl.isNullOrBlank() && !isNonStreamableUrl(fslDirectUrl!!) && candidates.none { it.url == fslDirectUrl }) {
                candidates.add(CandidateLink("FSL Server", fslDirectUrl!!))
            }

            // Add other valid streaming mirrors (e.g. Buzz Server) if any
            for (extra in extraCandidates) {
                if (!isNonStreamableUrl(extra.url) && candidates.none { it.url == extra.url }) {
                    candidates.add(extra)
                }
            }

            // Strictly purge any gamerxyt or non-streamable links from the final candidate list
            candidates.removeAll { isNonStreamableUrl(it.url) }

            // Select best direct stream URL
            val bestDirectUrl = pixeldrainDirectUrl
                ?: fslv2DirectUrl
                ?: fslDirectUrl
                ?: candidates.firstOrNull()?.url
                ?: targetUrl

            val isSuccessful = candidates.isNotEmpty() || (!isNonStreamableUrl(bestDirectUrl) && bestDirectUrl != targetUrl)

            if (isSuccessful) {
                ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = bestDirectUrl,
                    candidates = candidates.ifEmpty {
                        if (!isNonStreamableUrl(bestDirectUrl) && bestDirectUrl != targetUrl) {
                            listOf(CandidateLink("Direct Video Stream", bestDirectUrl))
                        } else emptyList()
                    },
                    isSuccess = true,
                    errorMessage = null
                )
            } else {
                // Direct mobile scraping found no valid servers (e.g., Cloudflare/JS gateway) -> fallback to MovizNow backend extractor
                extractViaBackendApi(rawUrl) ?: ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = null,
                    candidates = emptyList(),
                    isSuccess = false,
                    errorMessage = "No playable stream servers found"
                )
            }
        } catch (e: Exception) {
            val backendFallback = extractViaBackendApi(rawUrl)
            if (backendFallback != null && backendFallback.isSuccess) {
                return@withContext backendFallback
            }
            val fallbackDirect = if (rawUrl.contains("pixeldrain")) normalizePixeldrain(rawUrl) else targetUrl
            val validFallback = if (!isNonStreamableUrl(fallbackDirect) && !isExtractablePageUrl(fallbackDirect)) fallbackDirect else ""
            ExtractionResult(
                originalUrl = rawUrl,
                directUrl = validFallback.ifBlank { null },
                candidates = if (validFallback.isNotBlank()) listOf(CandidateLink("Server Mirror Link", validFallback)) else emptyList(),
                isSuccess = false,
                errorMessage = e.localizedMessage ?: "Extraction timeout"
            )
        }
    }

    private fun extractViaBackendApi(rawUrl: String): ExtractionResult? {
        return try {
            val payload = JSONObject().apply {
                put("url", rawUrl)
                put("force", true)
            }
            val req = Request.Builder()
                .url("https://moviznow.com/api/hubcloud/direct-link")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) return null
                val obj = JSONObject(body)
                if (obj.optBoolean("isNotFound", false) || obj.optBoolean("isCloudflare", false)) {
                    return null
                }

                val parsedCandidates = mutableListOf<CandidateLink>()
                val candArr = obj.optJSONArray("candidates")
                if (candArr != null) {
                    for (i in 0 until candArr.length()) {
                        val c = candArr.optJSONObject(i) ?: continue
                        val rawHref = cleanHref(c.optString("href").ifBlank { c.optString("url") })
                        if (rawHref.isBlank()) continue
                        val normalizedHref = if (rawHref.contains("pixeldrain", true) || rawHref.contains("pixeldra.in", true) || rawHref.contains("pixel.drain", true)) {
                            normalizePixeldrain(rawHref)
                        } else {
                            rawHref
                        }
                        if (normalizedHref.isBlank() || isNonStreamableUrl(normalizedHref)) continue
                        val label = c.optString("text").trim().ifBlank { "Server ${parsedCandidates.size + 1}" }
                        if (parsedCandidates.none { it.url == normalizedHref }) {
                            parsedCandidates.add(CandidateLink(label, normalizedHref))
                        }
                    }
                }

                val rawTopUrl = cleanHref(obj.optString("url"))
                val normalizedTop = if (rawTopUrl.contains("pixeldrain", true) || rawTopUrl.contains("pixeldra.in", true) || rawTopUrl.contains("pixel.drain", true)) {
                    normalizePixeldrain(rawTopUrl)
                } else {
                    rawTopUrl
                }
                if (normalizedTop.isNotBlank() &&
                    !isNonStreamableUrl(normalizedTop) &&
                    !isExtractablePageUrl(normalizedTop) &&
                    parsedCandidates.none { it.url == normalizedTop }
                ) {
                    parsedCandidates.add(0, CandidateLink("Direct Server", normalizedTop))
                }

                if (parsedCandidates.isEmpty()) return null
                ExtractionResult(
                    originalUrl = rawUrl,
                    directUrl = parsedCandidates.first().url,
                    candidates = parsedCandidates,
                    title = obj.optString("title", ""),
                    size = obj.optString("size", ""),
                    isSuccess = true,
                    errorMessage = null
                )
            }
        } catch (_: Exception) {
            null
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
                throw IllegalStateException("HTTP ${response.code} fetching $url")
            }
            val finalHost = response.request.url.host
            if (response.isSuccessful && isHubcloudHost(finalHost)) {
                updateActiveHubcloudDomain("${response.request.url.scheme}://$finalHost")
            }
            return response.body?.string().orEmpty()
        }
    }

    private fun findGatewayUrl(html: String, baseUrl: String): String? {
        // 1. Meta refresh tag check
        val metaRefresh = Pattern.compile("<meta[^>]+http-equiv=[\"']refresh[\"'][^>]+content=[\"'][^\"']*url=([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val metaMatcher = metaRefresh.matcher(html)
        if (metaMatcher.find()) {
            val refreshUrl = cleanHref(metaMatcher.group(1).orEmpty())
            if (refreshUrl.isNotEmpty()) return resolveUrl(baseUrl, refreshUrl)
        }

        // 2. JavaScript window.location redirect check
        val jsRedirect = Pattern.compile("(?:window\\.)?location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val jsMatcher = jsRedirect.matcher(html)
        if (jsMatcher.find()) {
            val jsUrl = cleanHref(jsMatcher.group(1).orEmpty())
            if (jsUrl.isNotEmpty() && !jsUrl.startsWith("#")) return resolveUrl(baseUrl, jsUrl)
        }

        // 3. Anchor tags pointing to intermediate generators / gateways
        val pattern = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val matcher = pattern.matcher(html)

        while (matcher.find()) {
            val href = cleanHref(matcher.group(1).orEmpty())
            val text = matcher.group(2).orEmpty().lowercase()

            if (href.contains("gamerxyt.com") ||
                href.contains("sportverse.cc") ||
                href.contains("hubcloud.php") ||
                href.contains("gadgetscloud") ||
                href.contains("vcloud.php") ||
                href.contains("generator") ||
                text.contains("generate direct download link") ||
                text.contains("download link") ||
                text.contains("proceed to download")
            ) {
                return resolveUrl(baseUrl, href)
            }
        }
        return null
    }

    private fun resolveUrl(baseUrl: String, relUrl: String): String {
        val cleaned = cleanHref(relUrl)
        return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) cleaned else {
            try {
                java.net.URI(baseUrl).resolve(cleaned).toString()
            } catch (e: Exception) {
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
            if (fileId.lowercase() !in BLOCKED_PIXELDRAIN_IDS) {
                val directPd = "https://pixeldrain.com/api/file/$fileId"
                onPixeldrain(directPd)
            }
        }

        // Anchor tags parsing (supporting dynamic JS getElementById(id).href overrides and HTML entity decoding)
        val pattern = Pattern.compile("<a([^>]*)>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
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
            if (lowerHref.contains("pixeldrain") || lowerHref.contains("pixeldra.in") || lowerText.contains("pixelserver") || lowerText.contains("pixeldrain")) {
                val directPd = normalizePixeldrain(resolvedHref)
                if (directPd.isNotBlank() && !isBlockedUrl(directPd)) {
                    onPixeldrain(directPd)
                }
            }
            // 2. FSLv2 Server detection (e.g. Download [FSLv2 Server])
            else if (lowerText.contains("fslv2") || lowerText.contains("fsl v2") || lowerHref.contains("fslv2")) {
                onFslv2(resolvedHref)
            }
            // 3. FSL Server detection (e.g. Download [FSL Server])
            else if (lowerText.contains("fsl server") || lowerText.contains("[fsl server]") || (lowerText.contains("fsl") && !lowerText.contains("v2")) || (lowerHref.contains("fsl") && !lowerHref.contains("fslv2"))) {
                onFsl(resolvedHref)
            }
            // 4. Cloudflare R2 direct cloud storage links from HubCloud generator
            else if (lowerHref.contains("cloudflarestorage.com") || lowerHref.contains("r2.dev")) {
                if (lowerText.contains("v2") || lowerHref.contains("hub3")) {
                    onFslv2(resolvedHref)
                } else {
                    onFsl(resolvedHref)
                }
            }
            // 5. Buzz Server / FastDL / direct video streams (e.g. fuckingfast.net, workers.dev, direct .mp4/.mkv/.zip)
            else if (
                lowerText.contains("buzz") ||
                lowerHref.contains("fuckingfast.net") ||
                lowerHref.contains("workers.dev") ||
                lowerHref.endsWith(".mp4") ||
                lowerHref.endsWith(".mkv") ||
                lowerHref.endsWith(".zip")
            ) {
                val label = if (lowerText.contains("buzz") || lowerHref.contains("fuckingfast.net")) {
                    "Buzz Server"
                } else if (text.isNotBlank()) {
                    text
                } else {
                    "Direct Media Stream"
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

        val anchorPattern = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val matcher = anchorPattern.matcher(html)

        while (matcher.find()) {
            val rawHref = matcher.group(1).orEmpty().trim().replace("&amp;", "&")
            if (rawHref.isEmpty()) continue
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
        val noRedirectClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        var currentUrl = tgGoUrl.replace("&amp;", "&")
        var currentReferer = referer

        for (hop in 0 until 6) {
            val reqBuilder = Request.Builder().url(currentUrl)
            BROWSER_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (!currentReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", currentReferer)
            }

            val response = noRedirectClient.newCall(reqBuilder.build()).execute()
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
                    continue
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

            break
        }
        return null
    }

    private fun resolveTelegramViaBackendApi(rawUrl: String): String? {
        return try {
            val encoded = java.net.URLEncoder.encode(rawUrl, "UTF-8")
            val apiUrl = "https://moviznow.com/api/resolve-tg?url=$encoded"
            val req = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .build()
            val res = client.newCall(req).execute()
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
}
