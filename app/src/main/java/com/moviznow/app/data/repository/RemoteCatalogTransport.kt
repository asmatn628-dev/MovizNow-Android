package com.moviznow.app.data.repository

import android.content.Context
import android.util.Log
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.model.ContentVersionInfo
import com.moviznow.app.data.security.GitHubAuthSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class RemoteCatalogTransport(context: Context) {

    private val prefs = context.getSharedPreferences("moviznow_updater_prefs", Context.MODE_PRIVATE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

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

        fun toUncachedGitHubApiUrl(rawUrl: String): String? {
            val cleanUrl = rawUrl.trim().substringBefore("?")
            val prefix = "https://raw.githubusercontent.com/"
            if (!cleanUrl.startsWith(prefix, ignoreCase = true)) return null
            val remainder = cleanUrl.substring(prefix.length)
            val parts = remainder.split("/", limit = 4)
            if (parts.size < 4) return null
            val owner = parts[0]
            val repo = parts[1]
            val branch = parts[2]
            val filePath = parts[3]
            return "https://api.github.com/repos/$owner/$repo/contents/$filePath?ref=$branch&_cb=${System.currentTimeMillis()}"
        }

        fun fetchFreshUrlBody(client: OkHttpClient, targetUrl: String): Result<String> {
            val apiUrl = toUncachedGitHubApiUrl(targetUrl)
            if (apiUrl != null) {
                try {
                    val apiReqBuilder = Request.Builder()
                        .url(apiUrl)
                        .header("Accept", "application/vnd.github.v3.raw")
                        .header("Cache-Control", "no-cache, no-store, must-revalidate")
                        .header("Pragma", "no-cache")
                        .header("Expires", "0")
                        .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                    if (GitHubAuthSecurity.isAuthorizedTarget(apiUrl)) {
                        apiReqBuilder.header("Authorization", GitHubAuthSecurity.getAuthHeader())
                    }

                    client.newCall(apiReqBuilder.build()).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (!body.isNullOrBlank()) {
                                return Result.success(body)
                            }
                        } else if ((response.code == 401 || response.code == 403 || response.code == 404) &&
                            GitHubAuthSecurity.isAuthorizedTarget(apiUrl) &&
                            GitHubAuthSecurity.hasRemoteOverride()
                        ) {
                            val fallbackReq = Request.Builder()
                                .url(apiUrl)
                                .header("Accept", "application/vnd.github.v3.raw")
                                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                                .header("Pragma", "no-cache")
                                .header("Expires", "0")
                                .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")
                                .header("Authorization", GitHubAuthSecurity.getEmbeddedAuthHeader())
                                .build()
                            client.newCall(fallbackReq).execute().use { fallbackRes ->
                                if (fallbackRes.isSuccessful) {
                                    GitHubAuthSecurity.setRemoteToken(null)
                                    val body = fallbackRes.body?.string()
                                    if (!body.isNullOrBlank()) {
                                        return Result.success(body)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "GitHub API raw fetch fallback for $targetUrl: ${e.message}")
                }
            }

            return try {
                val bustedUrl = withCacheBuster(targetUrl)
                val reqBuilder = Request.Builder()
                    .url(bustedUrl)
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("Expires", "0")
                    .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")

                if (GitHubAuthSecurity.isAuthorizedTarget(bustedUrl)) {
                    reqBuilder.header("Authorization", GitHubAuthSecurity.getAuthHeader())
                }

                client.newCall(reqBuilder.build()).execute().use { response ->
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

    suspend fun fetchRemoteContentVersion(): Result<ContentVersionInfo> = withContext(Dispatchers.IO) {
        try {
            val url = getContentVersionUrl()
            val bodyResult = fetchFreshUrlBody(client, url)
            val body = bodyResult.getOrElse { return@withContext Result.failure(it) }
            val json = JSONObject(body)

            val exportedAt = json.optString("exportedAt", json.optString("version", json.optString("updatedAt", "")))
            val exportedAtPkt = json.optString("exportedAtPkt", "")
            val version = json.optString("version", exportedAt)

            val versionInfo = ContentVersionInfo(
                exportedAt = exportedAt,
                exportedAtPkt = exportedAtPkt,
                version = version,
                catalogVersion = json.optString("catalogVersion", version),
                collectionsVersion = json.optString("collectionsVersion", version),
                reviewsVersion = json.optString("reviewsVersion", version),
                catalogUrl = json.optString("catalogUrl", DEFAULT_CATALOG_URL),
                collectionsUrl = json.optString("collectionsUrl", DEFAULT_COLLECTIONS_URL),
                reviewsUrl = json.optString("reviewsUrl", DEFAULT_REVIEWS_URL)
            )

            if (versionInfo.catalogUrl.isNotEmpty()) setCatalogUrl(versionInfo.catalogUrl)
            if (versionInfo.collectionsUrl.isNotEmpty()) setCollectionsUrl(versionInfo.collectionsUrl)
            if (versionInfo.reviewsUrl.isNotEmpty()) setReviewsUrl(versionInfo.reviewsUrl)

            Result.success(versionInfo)
        } catch (e: Exception) {
            Log.e(TAG, "fetchRemoteContentVersion failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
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
