package com.moviznow.app.data.extractor

import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ExtractionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

object HubcloudExtractor {

    private const val DEFAULT_HUBCLOUD = "https://hubcloud.ist"
    private const val DEFAULT_HUBDRIVE = "https://hubdrive.space"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val BROWSER_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    fun normalizeUrl(rawUrl: String): String {
        var url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        val legacyDomains = listOf(
            "hubcould", "hubcloud.art", "hubcloud.one", "hubcloud.foo",
            "hubcloud.cx", "hubcloud.club", "hubcloud.lol", "hubcloud.best",
            "hubcloud.ink", "hubcloud.top", "hubcloud.icu"
        )
        for (legacy in legacyDomains) {
            if (url.contains(legacy)) {
                return url.replace(Regex("https?://(www\\.)?[^/]+"), DEFAULT_HUBCLOUD)
            }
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

    fun normalizePixeldrain(url: String): String {
        val pattern = Pattern.compile(
            "(?:https?://)?(?:www\\.)?(pixeldrain\\.(?:dev|com|net)|pixel\\.drain|pixeldra\\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
        )
        val matcher = pattern.matcher(url)
        if (matcher.find()) {
            val fileId = matcher.group(2).orEmpty()
            if (fileId.lowercase() in BLOCKED_PIXELDRAIN_IDS) return ""
            return "https://pixeldrain.com/api/file/$fileId"
        }
        return if (isBlockedUrl(url)) "" else url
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
        val targetUrl = normalizeUrl(rawUrl)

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
            // Hop 1: Fetch initial HubCloud page
            val hop1Html = fetchHtml(targetUrl)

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

            ExtractionResult(
                originalUrl = rawUrl,
                directUrl = bestDirectUrl,
                candidates = candidates.ifEmpty {
                    if (!isNonStreamableUrl(bestDirectUrl) && bestDirectUrl != targetUrl) {
                        listOf(CandidateLink("Direct Video Stream", bestDirectUrl))
                    } else emptyList()
                },
                isSuccess = isSuccessful,
                errorMessage = if (!isSuccessful) "No playable stream servers found" else null
            )
        } catch (e: Exception) {
            val fallbackDirect = if (rawUrl.contains("pixeldrain")) normalizePixeldrain(rawUrl) else targetUrl
            val validFallback = if (!isNonStreamableUrl(fallbackDirect)) fallbackDirect else ""
            ExtractionResult(
                originalUrl = rawUrl,
                directUrl = validFallback.ifBlank { null },
                candidates = if (validFallback.isNotBlank()) listOf(CandidateLink("Server Mirror Link", validFallback)) else emptyList(),
                isSuccess = false,
                errorMessage = e.localizedMessage ?: "Extraction timeout"
            )
        }
    }

    private fun fetchHtml(url: String, referer: String? = null): String {
        val reqBuilder = Request.Builder().url(url)
        BROWSER_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", referer)
        }
        val response = client.newCall(reqBuilder.build()).execute()
        return response.body?.string().orEmpty()
    }

    private fun findGatewayUrl(html: String, baseUrl: String): String? {
        // 1. Meta refresh tag check
        val metaRefresh = Pattern.compile("<meta[^>]+http-equiv=[\"']refresh[\"'][^>]+content=[\"'][^\"']*url=([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val metaMatcher = metaRefresh.matcher(html)
        if (metaMatcher.find()) {
            val refreshUrl = metaMatcher.group(1).orEmpty().trim()
            if (refreshUrl.isNotEmpty()) return resolveUrl(baseUrl, refreshUrl)
        }

        // 2. JavaScript window.location redirect check
        val jsRedirect = Pattern.compile("(?:window\\.)?location(?:\\.href)?\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val jsMatcher = jsRedirect.matcher(html)
        if (jsMatcher.find()) {
            val jsUrl = jsMatcher.group(1).orEmpty().trim()
            if (jsUrl.isNotEmpty() && !jsUrl.startsWith("#")) return resolveUrl(baseUrl, jsUrl)
        }

        // 3. Anchor tags pointing to intermediate generators / gateways
        val pattern = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val matcher = pattern.matcher(html)

        while (matcher.find()) {
            val href = matcher.group(1).orEmpty().trim()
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
        return if (relUrl.startsWith("http://") || relUrl.startsWith("https://")) relUrl else {
            try {
                java.net.URI(baseUrl).resolve(relUrl).toString()
            } catch (e: Exception) {
                relUrl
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

        // Anchor tags parsing
        val pattern = Pattern.compile("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
        val matcher = pattern.matcher(html)

        while (matcher.find()) {
            val rawHref = matcher.group(1).orEmpty().trim()
            val text = matcher.group(2).orEmpty().replace(Regex("<[^>]*>"), "").trim()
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
            // 5. Buzz Server / FastDL / direct video streams (e.g. fuckingfast.net, direct .mp4/.mkv)
            else if (lowerText.contains("buzz") || lowerHref.contains("fuckingfast.net") || lowerHref.endsWith(".mp4") || lowerHref.endsWith(".mkv")) {
                val label = if (lowerText.contains("buzz") || lowerHref.contains("fuckingfast.net")) "Buzz Server" else if (text.isNotBlank()) text else "Direct Media Stream"
                onOther(label, resolvedHref)
            }
        }
    }
}
