package com.moviznow.app.data.repository

import android.content.Context
import android.util.Log
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.model.ContentVersionInfo
import com.moviznow.app.data.security.GitHubAuthSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class RemoteCatalogTransport(context: Context) {

    private val prefs = context.getSharedPreferences("moviznow_updater_prefs", Context.MODE_PRIVATE)

    // Reuse shared pooled HTTP/2 client across checks and downloads to eliminate repeated TCP/TLS handshakes
    private val client: OkHttpClient
        get() = sharedClient

    data class GitHubRawParts(
        val owner: String,
        val repo: String,
        val branch: String,
        val filePath: String
    )

    companion object {
        private const val TAG = "RemoteCatalogTransport"
        const val DEFAULT_VERSION_URL = "https://raw.githubusercontent.com/moviznow/MovizNow/main/apk/apk-version.json"
        const val DEFAULT_CONTENT_VERSION_URL = "https://raw.githubusercontent.com/moviznow/MovizNow/main/data/content_version.json"
        const val DEFAULT_CATALOG_URL = "https://raw.githubusercontent.com/moviznow/MovizNow/main/data/moviznow_catalog_export.json"
        const val DEFAULT_COLLECTIONS_URL = "https://raw.githubusercontent.com/moviznow/MovizNow/main/data/moviznow_collections_export.json"
        const val DEFAULT_REVIEWS_URL = "https://raw.githubusercontent.com/moviznow/MovizNow/main/data/moviznow_reviews_export.json"

        private const val KEY_CUSTOM_VERSION_URL = "custom_version_url"
        private const val KEY_CUSTOM_CONTENT_VERSION_URL = "custom_content_version_url"
        private const val KEY_CUSTOM_CATALOG_URL = "custom_catalog_url"
        private const val KEY_CUSTOM_COLLECTIONS_URL = "custom_collections_url"
        private const val KEY_CUSTOM_REVIEWS_URL = "custom_reviews_url"
        private const val KEY_PRODUCTION_BUILD_DATETIME = "production_build_datetime"

        val sharedClient: OkHttpClient by lazy {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            }
            OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
                .retryOnConnectionFailure(true)
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build()
        }

        private data class CommitShaCacheEntry(val sha: String, val timestampMs: Long)
        private const val COMMIT_SHA_CACHE_TTL_MS = 3_000L
        private val commitShaCache = ConcurrentHashMap<String, CommitShaCacheEntry>()
        private val inFlightCommitShaLookups = ConcurrentHashMap<String, CompletableFuture<String?>>()

        private val HOST_SCRUB_REGEX = Regex(
            pattern = """(?i)(https?://\S+|[\w.-]*github[\w.-]*|asmatullah-dev|moviznow-dt|moviznow/moviznow)"""
        )

        fun sanitizeErrorText(
            rawMessage: String?,
            fallback: String = "Unable to connect to cloud server. Please check your internet connection."
        ): String {
            val msg = rawMessage?.trim().orEmpty()
            if (msg.isBlank()) return fallback
            val lower = msg.lowercase(java.util.Locale.ROOT)
            return when {
                lower.contains("unable to resolve host") || lower.contains("no address associated with hostname") ->
                    "Unable to reach cloud server. Please check your internet connection."
                lower.contains("failed to connect to") || lower.contains("connection refused") ->
                    "Failed to connect to cloud server. Please try again."
                lower.contains("timed out") || lower.contains("timeout") ->
                    "Connection to cloud server timed out. Please try again."
                lower.contains("ssl") || lower.contains("handshake") || lower.contains("cert") ->
                    "Secure connection to cloud server failed. Please try again."
                HOST_SCRUB_REGEX.containsMatchIn(msg) -> {
                    val scrubbed = HOST_SCRUB_REGEX.replace(msg, "cloud server")
                        .replace(Regex("""\s{2,}"""), " ")
                        .trim()
                    scrubbed.ifBlank { fallback }
                }
                else -> msg
            }
        }

        fun sanitizeErrorMessage(
            error: Throwable?,
            fallback: String = "Unable to connect to cloud server. Please check your internet connection."
        ): String {
            if (error == null) return fallback
            return when (error) {
                is java.net.UnknownHostException -> "Unable to reach cloud server. Please check your internet connection."
                is java.net.ConnectException -> "Failed to connect to cloud server. Please try again."
                is java.net.SocketTimeoutException -> "Connection to cloud server timed out. Please try again."
                is javax.net.ssl.SSLException -> "Secure connection to cloud server failed. Please try again."
                else -> sanitizeErrorText(error.localizedMessage ?: error.message, fallback)
            }
        }

        fun withCacheBuster(url: String): String {
            val trimmed = url.trim()
            val separator = if (trimmed.contains("?")) "&" else "?"
            return "${trimmed}${separator}_cb=${System.currentTimeMillis()}"
        }

        fun parseRawGitHubParts(rawUrl: String): GitHubRawParts? {
            val cleanUrl = rawUrl.trim().substringBefore("?")
            val prefix = "https://raw.githubusercontent.com/"
            if (!cleanUrl.startsWith(prefix, ignoreCase = true)) return null
            val remainder = cleanUrl.substring(prefix.length)
            val parts = remainder.split("/", limit = 4)
            if (parts.size < 4) return null
            return GitHubRawParts(
                owner = parts[0],
                repo = parts[1],
                branch = parts[2],
                filePath = parts[3]
            )
        }

        fun toUncachedGitHubApiUrl(rawUrl: String, refOverride: String? = null): String? {
            val parts = parseRawGitHubParts(rawUrl) ?: return null
            val ref = refOverride?.takeIf { it.isNotBlank() } ?: parts.branch
            return "https://api.github.com/repos/${parts.owner}/${parts.repo}/contents/${parts.filePath}?ref=$ref&_cb=${System.currentTimeMillis()}"
        }

        private fun executeWithAuthFallback(
            client: OkHttpClient,
            requestBuilder: Request.Builder,
            url: String
        ): okhttp3.Response {
            if (GitHubAuthSecurity.isAuthorizedTarget(url)) {
                requestBuilder.header("Authorization", GitHubAuthSecurity.getAuthHeader())
            }
            val firstResponse = client.newCall(requestBuilder.build()).execute()
            if ((firstResponse.code == 401 || firstResponse.code == 403 || firstResponse.code == 404) &&
                GitHubAuthSecurity.isAuthorizedTarget(url) &&
                GitHubAuthSecurity.hasRemoteOverride()
            ) {
                firstResponse.close()
                val fallbackReq = requestBuilder
                    .header("Authorization", GitHubAuthSecurity.getEmbeddedAuthHeader())
                    .build()
                val fallbackRes = client.newCall(fallbackReq).execute()
                if (fallbackRes.isSuccessful || fallbackRes.code == 304) {
                    GitHubAuthSecurity.setRemoteToken(null)
                }
                return fallbackRes
            }
            return firstResponse
        }

        /**
         * Resolves the exact HEAD commit SHA for a raw.githubusercontent.com URL's branch.
         * Coalesces concurrent lookups and briefly caches for 3s to prevent redundant API round-trips.
         */
        fun resolveLatestCommitShaForUrl(
            client: OkHttpClient,
            rawUrl: String,
            bypassCache: Boolean = false
        ): String? {
            val parts = parseRawGitHubParts(rawUrl) ?: return null
            val cacheKey = "${parts.owner}/${parts.repo}/${parts.branch}"
            val now = System.currentTimeMillis()

            if (!bypassCache) {
                commitShaCache[cacheKey]?.let { cached ->
                    if (now - cached.timestampMs < COMMIT_SHA_CACHE_TTL_MS) {
                        return cached.sha
                    }
                }
                inFlightCommitShaLookups[cacheKey]?.let { existingFuture ->
                    return runCatching { existingFuture.get(15, TimeUnit.SECONDS) }.getOrNull()
                }
            }

            val newFuture = CompletableFuture<String?>()
            val raceWinner = if (!bypassCache) inFlightCommitShaLookups.putIfAbsent(cacheKey, newFuture) else null
            if (raceWinner != null) {
                return runCatching { raceWinner.get(15, TimeUnit.SECONDS) }.getOrNull()
            }

            val refApiUrl = "https://api.github.com/repos/${parts.owner}/${parts.repo}/git/ref/heads/${parts.branch}?_cb=${System.currentTimeMillis()}"
            return try {
                val reqBuilder = Request.Builder()
                    .url(refApiUrl)
                    .header("Accept", "application/vnd.github.v3+json")
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                val sha = executeWithAuthFallback(client, reqBuilder, refApiUrl).use { response ->
                    if (!response.isSuccessful) null
                    else {
                        val body = response.body?.string()
                        if (body.isNullOrBlank()) null
                        else JSONObject(body).optJSONObject("object")?.optString("sha", "")?.trim()
                            ?.takeIf { it.length >= 7 }
                    }
                }
                if (sha != null) {
                    commitShaCache[cacheKey] = CommitShaCacheEntry(sha, System.currentTimeMillis())
                }
                newFuture.complete(sha)
                sha
            } catch (e: Exception) {
                Log.w(TAG, "resolveLatestCommitShaForUrl failed: ${e.message}")
                newFuture.complete(null)
                null
            } finally {
                inFlightCommitShaLookups.remove(cacheKey, newFuture)
            }
        }

        /**
         * Direct uncached fetch via GitHub Contents API raw (bypasses CDN completely).
         */
        fun fetchApiRawBody(client: OkHttpClient, targetUrl: String, refOverride: String? = null): Result<String> {
            val apiUrl = toUncachedGitHubApiUrl(targetUrl, refOverride)
                ?: return Result.failure(Exception("Not a GitHub raw URL"))
            return try {
                val apiReqBuilder = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/vnd.github.v3.raw")
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("Expires", "0")
                    .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                executeWithAuthFallback(client, apiReqBuilder, apiUrl).use { response ->
                    if (!response.isSuccessful) {
                        return Result.failure(Exception("Server error (HTTP ${response.code})"))
                    }
                    val body = response.body?.string()
                    if (body.isNullOrBlank()) {
                        return Result.failure(Exception("Empty response from cloud server"))
                    }
                    Result.success(body)
                }
            } catch (e: Exception) {
                Result.failure(Exception(sanitizeErrorMessage(e), e))
            }
        }

        /**
         * Fastest fresh download for large catalog/collections/reviews JSON files:
         * 1. When commitSha is provided, downloads immutable commit-pinned raw URL with automatic OkHttp gzip (~4.2x faster & never stale).
         * 2. Falls back to uncached GitHub Contents API raw if commit-pinned raw fails.
         * 3. For non-GitHub custom URLs, fetches directly with cache buster.
         */
        fun fetchCommitPinnedFreshBody(
            client: OkHttpClient,
            targetUrl: String,
            commitSha: String?
        ): Result<String> {
            val parts = parseRawGitHubParts(targetUrl)
            if (parts != null && !commitSha.isNullOrBlank()) {
                val pinnedRawUrl = "https://raw.githubusercontent.com/${parts.owner}/${parts.repo}/$commitSha/${parts.filePath}"
                try {
                    // Immutable commit-pinned URLs can safely leverage Fastly CDN edge cache + gzip
                    val reqBuilder = Request.Builder()
                        .url(pinnedRawUrl)
                        .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                    executeWithAuthFallback(client, reqBuilder, pinnedRawUrl).use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (!body.isNullOrBlank()) {
                                return Result.success(body)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Commit-pinned raw fetch failed for ${parts.filePath}: ${e.message}")
                }
            }

            if (parts != null) {
                val apiResult = fetchApiRawBody(client, targetUrl, commitSha)
                if (apiResult.isSuccess) return apiResult
            }

            return fetchFreshUrlBody(client, targetUrl)
        }

        fun fetchFreshUrlBody(client: OkHttpClient, targetUrl: String): Result<String> {
            val parts = parseRawGitHubParts(targetUrl)
            if (parts != null) {
                val apiResult = fetchApiRawBody(client, targetUrl)
                if (apiResult.isSuccess) return apiResult
            }

            return try {
                val bustedUrl = withCacheBuster(targetUrl)
                val reqBuilder = Request.Builder()
                    .url(bustedUrl)
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("Expires", "0")
                    .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                executeWithAuthFallback(client, reqBuilder, bustedUrl).use { response ->
                    if (!response.isSuccessful) {
                        return Result.failure(Exception("Server error (HTTP ${response.code})"))
                    }
                    val body = response.body?.string()
                        ?: return Result.failure(Exception("Empty response from cloud server"))
                    Result.success(body)
                }
            } catch (e: Exception) {
                Result.failure(Exception(sanitizeErrorMessage(e), e))
            }
        }
    }

    private fun resolveRepoUrl(prefKey: String, defaultUrl: String): String {
        val saved = prefs.getString(prefKey, null)?.trim()
        if (saved.isNullOrEmpty() || saved.contains("asmatullah-dev/MovizNow-dt", ignoreCase = true)) {
            if (!saved.isNullOrEmpty()) {
                prefs.edit().remove(prefKey).apply()
            }
            return defaultUrl
        }
        return saved
    }

    private fun saveRepoUrl(prefKey: String, url: String) {
        val trimmed = url.trim()
        val value = if (trimmed.isEmpty() || trimmed.contains("asmatullah-dev/MovizNow-dt", ignoreCase = true)) {
            null
        } else {
            trimmed
        }
        prefs.edit().putString(prefKey, value).apply()
    }

    fun getVersionUrl(): String = resolveRepoUrl(KEY_CUSTOM_VERSION_URL, DEFAULT_VERSION_URL)

    fun getCatalogUrl(): String = resolveRepoUrl(KEY_CUSTOM_CATALOG_URL, DEFAULT_CATALOG_URL)

    fun setCatalogUrl(url: String) = saveRepoUrl(KEY_CUSTOM_CATALOG_URL, url)

    fun getCollectionsUrl(): String = resolveRepoUrl(KEY_CUSTOM_COLLECTIONS_URL, DEFAULT_COLLECTIONS_URL)

    fun setCollectionsUrl(url: String) = saveRepoUrl(KEY_CUSTOM_COLLECTIONS_URL, url)

    fun getContentVersionUrl(): String = resolveRepoUrl(KEY_CUSTOM_CONTENT_VERSION_URL, DEFAULT_CONTENT_VERSION_URL)

    fun getReviewsUrl(): String = resolveRepoUrl(KEY_CUSTOM_REVIEWS_URL, DEFAULT_REVIEWS_URL)

    fun setReviewsUrl(url: String) = saveRepoUrl(KEY_CUSTOM_REVIEWS_URL, url)

    /**
     * Fetches lightweight content_version.json (~600 bytes) directly from GitHub Contents API
     * with conditional If-None-Match ETag validation (returns 304 Not Modified in ~120ms when unchanged).
     */
    suspend fun fetchRemoteContentVersion(
        previousEtag: String? = null,
        bypassEtag: Boolean = false
    ): Result<ContentVersionInfo> = withContext(Dispatchers.IO) {
        try {
            val url = getContentVersionUrl()
            val parts = parseRawGitHubParts(url)

            if (parts != null) {
                val apiUrl = "https://api.github.com/repos/${parts.owner}/${parts.repo}/contents/${parts.filePath}?ref=${parts.branch}"
                val reqBuilder = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/vnd.github.v3.raw")
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                if (!bypassEtag && !previousEtag.isNullOrBlank()) {
                    reqBuilder.header("If-None-Match", previousEtag)
                }

                executeWithAuthFallback(client, reqBuilder, apiUrl).use { response ->
                    if (response.code == 304 && !previousEtag.isNullOrBlank()) {
                        return@withContext Result.success(
                            ContentVersionInfo(
                                etag = previousEtag,
                                notModified = true
                            )
                        )
                    }
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        if (!body.isNullOrBlank()) {
                            val responseEtag = response.header("ETag").orEmpty().trim()
                            return@withContext Result.success(parseVersionInfo(body, responseEtag))
                        }
                    }
                }
            }

            // Fallback for custom non-GitHub URLs or transient API failures
            val bodyResult = fetchFreshUrlBody(client, url)
            val body = bodyResult.getOrElse { return@withContext Result.failure(it) }
            Result.success(parseVersionInfo(body, ""))
        } catch (e: Exception) {
            Log.e(TAG, "fetchRemoteContentVersion failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }

    fun buildRawUrlForRepoPath(relativePath: String): String {
        val cleanPath = relativePath.trim().trimStart('/')
        val parts = parseRawGitHubParts(getContentVersionUrl())
        return if (parts != null) {
            "https://raw.githubusercontent.com/${parts.owner}/${parts.repo}/${parts.branch}/$cleanPath"
        } else {
            "https://raw.githubusercontent.com/moviznow/MovizNow/main/$cleanPath"
        }
    }

    private fun parseVersionInfo(body: String, etag: String): ContentVersionInfo {
        val json = JSONObject(body)
        val exportedAt = json.optString("exportedAt", json.optString("version", json.optString("updatedAt", ""))).trim()
        val exportedAtPkt = json.optString("exportedAtPkt", "").trim()
        val version = json.optString("version", exportedAt).trim()

        val chunksSyncedAt = json.optString("chunksSyncedAt", "").trim()
        val chunksSyncedAtPkt = json.optString("chunksSyncedAtPkt", "").trim()

        val metaObj = json.optJSONObject("metadata")
        val metadataVersion = metaObj?.optString("updatedAt", "")?.trim()
            ?.ifEmpty { json.optString("metadataVersion", "").trim() }
            ?: json.optString("metadataVersion", "").trim()
        val metadataPath = metaObj?.optString("path", "data/chunks/metadata.json")?.trim()
            ?.ifEmpty { "data/chunks/metadata.json" }
            ?: "data/chunks/metadata.json"

        val collObj = json.optJSONObject("collections")
        val collectionsVersion = collObj?.optString("updatedAt", "")?.trim()
            ?.ifEmpty { json.optString("collectionsVersion", version).trim() }
            ?: json.optString("collectionsVersion", version).trim()
        val collectionsPath = collObj?.optString("path", "data/chunks/collections.json")?.trim()
            ?.ifEmpty { "data/chunks/collections.json" }
            ?: "data/chunks/collections.json"

        val revObj = json.optJSONObject("reviews")
        val reviewsVersion = revObj?.optString("updatedAt", "")?.trim()
            ?.ifEmpty { json.optString("reviewsVersion", version).trim() }
            ?: json.optString("reviewsVersion", version).trim()
        val reviewsPath = revObj?.optString("path", "data/chunks/reviews.json")?.trim()
            ?.ifEmpty { "data/chunks/reviews.json" }
            ?: "data/chunks/reviews.json"

        val chunkEntriesMap = linkedMapOf<String, com.moviznow.app.data.model.ChunkRemoteEntry>()
        val chunksObj = json.optJSONObject("chunks")
        if (chunksObj != null) {
            val keys = chunksObj.keys()
            while (keys.hasNext()) {
                val cid = keys.next()
                val entryObj = chunksObj.optJSONObject(cid) ?: continue
                val updatedAt = entryObj.optString("updatedAt", "").trim()
                val path = entryObj.optString("path", "data/chunks/$cid.json").trim()
                    .ifEmpty { "data/chunks/$cid.json" }
                chunkEntriesMap[cid] = com.moviznow.app.data.model.ChunkRemoteEntry(
                    id = cid,
                    updatedAt = updatedAt,
                    count = entryObj.optInt("count", 0),
                    path = path
                )
            }
        }

        val versionInfo = ContentVersionInfo(
            exportedAt = exportedAt,
            exportedAtPkt = exportedAtPkt,
            version = version,
            catalogVersion = json.optString("catalogVersion", version).trim(),
            collectionsVersion = collectionsVersion,
            reviewsVersion = reviewsVersion,
            catalogUrl = json.optString("catalogUrl", DEFAULT_CATALOG_URL).trim(),
            collectionsUrl = json.optString("collectionsUrl", DEFAULT_COLLECTIONS_URL).trim(),
            reviewsUrl = json.optString("reviewsUrl", DEFAULT_REVIEWS_URL).trim(),
            chunksSyncedAt = chunksSyncedAt,
            chunksSyncedAtPkt = chunksSyncedAtPkt,
            metadataVersion = metadataVersion,
            metadataPath = metadataPath,
            collectionsPath = collectionsPath,
            reviewsPath = reviewsPath,
            chunkEntries = chunkEntriesMap,
            playStoreVersion = json.optString("playStoreVersion", "").trim(),
            playStoreVersionCode = json.optInt("playStoreVersionCode", 0),
            playStoreWhatsNew = json.optString("playStoreWhatsNew", "").trim(),
            playStoreUrl = json.optString("playStoreUrl", "https://play.google.com/store/apps/details?id=com.moviznow.app").trim(),
            playStoreUpdatedAtPkt = json.optString("playStoreUpdatedAtPkt", "").trim(),
            etag = etag,
            notModified = false
        )

        if (versionInfo.catalogUrl.isNotEmpty()) setCatalogUrl(versionInfo.catalogUrl)
        if (versionInfo.collectionsUrl.isNotEmpty()) setCollectionsUrl(versionInfo.collectionsUrl)
        if (versionInfo.reviewsUrl.isNotEmpty()) setReviewsUrl(versionInfo.reviewsUrl)

        return versionInfo
    }

    fun getCachedProductionBuildDateTime(): String {
        return prefs.getString(KEY_PRODUCTION_BUILD_DATETIME, null).orEmpty()
    }

    private fun parseBuildDateTimeFromJson(json: JSONObject): String {
        val direct = json.optString("productionBuildDateTime", "")
            .ifBlank { json.optString("builtAtPkt", "") }
            .ifBlank { json.optString("buildDateTime", "") }
            .ifBlank { json.optString("builtAt", "") }
            .ifBlank { json.optString("updatedAt", "") }
            .trim()
        if (direct.isNotBlank()) return direct

        val buildDate = json.optString("buildDate", "").trim()
        val buildTime = json.optString("buildTime", "").trim()
        return listOf(buildDate, buildTime).filter { it.isNotBlank() }.joinToString(" • ")
    }

    suspend fun fetchProductionBuildDateTime(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val url = getVersionUrl()
            val bodyResult = fetchFreshUrlBody(client, url)
            val body = bodyResult.getOrElse { return@withContext Result.failure(it) }
            val json = JSONObject(body)
            val buildDateTime = parseBuildDateTimeFromJson(json)
            if (buildDateTime.isNotBlank()) {
                prefs.edit().putString(KEY_PRODUCTION_BUILD_DATETIME, buildDateTime).apply()
            }
            Result.success(buildDateTime)
        } catch (e: Exception) {
            Log.e(TAG, "fetchProductionBuildDateTime failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }
}
