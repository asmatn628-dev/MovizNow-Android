package com.moviznow.app.data.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.moviznow.app.data.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class UpdateManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("moviznow_updater_prefs", Context.MODE_PRIVATE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val TAG = "UpdateManager"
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
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        private const val KEY_PRODUCTION_BUILD_DATETIME = "production_build_datetime"

        private val HOST_SCRUB_REGEX = Regex(
            pattern = """(?i)(https?://\S+|[\w.-]*github[\w.-]*|asmatullah-dev|moviznow-dt|moviznow/moviznow)"""
        )

        /**
         * Ensures no GitHub hostnames, URLs, or repository identifiers ever appear in UI error messages,
         * presenting user-friendly "cloud server" / "server" descriptions instead.
         */
        fun sanitizeErrorText(rawMessage: String?, fallback: String = "Unable to connect to cloud server. Please check your internet connection."): String {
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

        fun sanitizeErrorMessage(error: Throwable?, fallback: String = "Unable to connect to cloud server. Please check your internet connection."): String {
            if (error == null) return fallback
            return when (error) {
                is java.net.UnknownHostException -> "Unable to reach cloud server. Please check your internet connection."
                is java.net.ConnectException -> "Failed to connect to cloud server. Please try again."
                is java.net.SocketTimeoutException -> "Connection to cloud server timed out. Please try again."
                is javax.net.ssl.SSLException -> "Secure connection to cloud server failed. Please try again."
                else -> sanitizeErrorText(error.localizedMessage ?: error.message, fallback)
            }
        }

        /**
         * Appends a unique timestamp query parameter to bust CDN / proxy caches.
         */
        fun withCacheBuster(url: String): String {
            val trimmed = url.trim()
            val separator = if (trimmed.contains("?")) "&" else "?"
            return "${trimmed}${separator}_cb=${System.currentTimeMillis()}"
        }

        /**
         * Converts a `https://raw.githubusercontent.com/{owner}/{repo}/{branch}/{path}` URL
         * into GitHub's REST Contents API endpoint (`https://api.github.com/repos/{owner}/{repo}/contents/{path}?ref={branch}&_cb=...`)
         * which serves the latest commit immediately without Fastly's 5-minute Varnish cache.
         */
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

        /**
         * Fetches a fresh response body from GitHub, trying the uncached GitHub API raw media endpoint first
         * (to immediately reflect new commits on the 1st request) and falling back to a cache-busted raw URL.
         */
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
                        .header("User-Agent", "MovizNow-Android/${com.moviznow.app.BuildConfig.VERSION_NAME}")

                    if (com.moviznow.app.data.security.GitHubAuthSecurity.isAuthorizedTarget(apiUrl)) {
                        apiReqBuilder.header("Authorization", com.moviznow.app.data.security.GitHubAuthSecurity.getAuthHeader())
                    }

                    client.newCall(apiReqBuilder.build()).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (!body.isNullOrBlank()) {
                                return Result.success(body)
                            }
                        } else if ((response.code == 401 || response.code == 403 || response.code == 404) &&
                            com.moviznow.app.data.security.GitHubAuthSecurity.isAuthorizedTarget(apiUrl) &&
                            com.moviznow.app.data.security.GitHubAuthSecurity.hasRemoteOverride()
                        ) {
                            val fallbackReq = Request.Builder()
                                .url(apiUrl)
                                .header("Accept", "application/vnd.github.v3.raw")
                                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                                .header("Pragma", "no-cache")
                                .header("Expires", "0")
                                .header("User-Agent", "MovizNow-Android/${com.moviznow.app.BuildConfig.VERSION_NAME}")
                                .header("Authorization", com.moviznow.app.data.security.GitHubAuthSecurity.getEmbeddedAuthHeader())
                                .build()
                            client.newCall(fallbackReq).execute().use { fallbackRes ->
                                if (fallbackRes.isSuccessful) {
                                    com.moviznow.app.data.security.GitHubAuthSecurity.setRemoteToken(null)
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
                    .header("User-Agent", "MovizNow-Android/${com.moviznow.app.BuildConfig.VERSION_NAME}")

                if (com.moviznow.app.data.security.GitHubAuthSecurity.isAuthorizedTarget(bustedUrl)) {
                    reqBuilder.header("Authorization", com.moviznow.app.data.security.GitHubAuthSecurity.getAuthHeader())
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

    fun getVersionUrl(): String {
        return resolveRepoUrl(KEY_CUSTOM_VERSION_URL, DEFAULT_VERSION_URL)
    }

    fun setVersionUrl(url: String) {
        saveRepoUrl(KEY_CUSTOM_VERSION_URL, url)
    }

    fun getCatalogUrl(): String {
        return resolveRepoUrl(KEY_CUSTOM_CATALOG_URL, DEFAULT_CATALOG_URL)
    }

    fun setCatalogUrl(url: String) {
        saveRepoUrl(KEY_CUSTOM_CATALOG_URL, url)
    }

    fun getCollectionsUrl(): String {
        return resolveRepoUrl(KEY_CUSTOM_COLLECTIONS_URL, DEFAULT_COLLECTIONS_URL)
    }

    fun setCollectionsUrl(url: String) {
        saveRepoUrl(KEY_CUSTOM_COLLECTIONS_URL, url)
    }

    fun getContentVersionUrl(): String {
        return resolveRepoUrl(KEY_CUSTOM_CONTENT_VERSION_URL, DEFAULT_CONTENT_VERSION_URL)
    }

    fun setContentVersionUrl(url: String) {
        saveRepoUrl(KEY_CUSTOM_CONTENT_VERSION_URL, url)
    }

    fun getReviewsUrl(): String {
        return resolveRepoUrl(KEY_CUSTOM_REVIEWS_URL, DEFAULT_REVIEWS_URL)
    }

    fun setReviewsUrl(url: String) {
        saveRepoUrl(KEY_CUSTOM_REVIEWS_URL, url)
    }

    suspend fun fetchRemoteContentVersion(): Result<com.moviznow.app.data.model.ContentVersionInfo> = withContext(Dispatchers.IO) {
        try {
            val url = getContentVersionUrl()
            val bodyResult = fetchFreshUrlBody(client, url)
            val body = bodyResult.getOrElse { return@withContext Result.failure(it) }
            val json = JSONObject(body)

            val exportedAt = json.optString("exportedAt", json.optString("version", json.optString("updatedAt", "")))
            val exportedAtPkt = json.optString("exportedAtPkt", "")
            val version = json.optString("version", exportedAt)

            val versionInfo = com.moviznow.app.data.model.ContentVersionInfo(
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

            if (versionInfo.catalogUrl.isNotEmpty()) {
                setCatalogUrl(versionInfo.catalogUrl)
            }
            if (versionInfo.collectionsUrl.isNotEmpty()) {
                setCollectionsUrl(versionInfo.collectionsUrl)
            }
            if (versionInfo.reviewsUrl.isNotEmpty()) {
                setReviewsUrl(versionInfo.reviewsUrl)
            }

            Result.success(versionInfo)
        } catch (e: Exception) {
            Log.e(TAG, "fetchRemoteContentVersion failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }

    fun getLastUpdateCheckTime(): Long {
        return prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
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

    suspend fun checkForAppUpdate(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        try {
            val url = getVersionUrl()
            Log.d(TAG, "Checking for updates at $url")

            val bodyResult = fetchFreshUrlBody(client, url)
            val body = bodyResult.getOrElse { return@withContext Result.failure(it) }
            val json = JSONObject(body)

            val resolvedVersionName = json.optString("latestVersionName", "")
                .ifBlank { json.optString("versionName", "") }
                .ifBlank { json.optString("version", "") }
                .trim()
                .removePrefix("v")
                .removePrefix("V")

            val buildDateTime = parseBuildDateTimeFromJson(json)
            if (buildDateTime.isNotBlank()) {
                prefs.edit().putString(KEY_PRODUCTION_BUILD_DATETIME, buildDateTime).apply()
            }

            val updateInfo = AppUpdateInfo(
                latestVersionCode = json.optInt("latestVersionCode", json.optInt("versionCode", 0)),
                latestVersionName = resolvedVersionName,
                minSupportedVersionCode = json.optInt("minSupportedVersionCode", 1),
                releaseNotes = json.optString("releaseNotes", "Bug fixes and performance improvements."),
                apkUrl = json.optString("apkUrl", json.optString("downloadUrl", "")),
                catalogUrl = json.optString("catalogUrl", ""),
                catalogUpdatedAt = json.optString("catalogUpdatedAt", ""),
                productionBuildDateTime = buildDateTime,
                mandatory = json.optBoolean("mandatory", json.optBoolean("forceUpdate", false))
            )

            // If remote also provides a catalogUrl, update our catalog URL preference automatically
            if (updateInfo.catalogUrl.isNotEmpty()) {
                setCatalogUrl(updateInfo.catalogUrl)
            }

            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()

            if (updateInfo.isUpdateAvailable) {
                Result.success(updateInfo)
            } else {
                Result.success(null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Update check failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }

    suspend fun downloadApk(
        apkUrl: String,
        versionName: String,
        onProgress: (progressFraction: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<java.io.File> = withContext(Dispatchers.IO) {
        if (apkUrl.isBlank()) {
            return@withContext Result.failure(Exception("APK download URL is empty"))
        }
        try {
            val downloadClient = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            val targetUrl = withCacheBuster(apkUrl)
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .header("Accept", "application/octet-stream, */*")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "MovizNow-Android/${com.moviznow.app.BuildConfig.VERSION_NAME}")

            if (com.moviznow.app.data.security.GitHubAuthSecurity.isAuthorizedTarget(targetUrl)) {
                reqBuilder.header("Authorization", com.moviznow.app.data.security.GitHubAuthSecurity.getAuthHeader())
            }

            downloadClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Server download failed (HTTP ${response.code})"))
                }

                val body = response.body ?: return@withContext Result.failure(Exception("Empty response from update server"))
                val totalBytes = body.contentLength()
                val safeVer = versionName.replace(Regex("[^a-zA-Z0-9._-]"), "").ifBlank { "latest" }
                val destFile = java.io.File(context.cacheDir, "MovizNow-$safeVer.apk")
                val tempFile = java.io.File(context.cacheDir, "MovizNow-$safeVer.apk.tmp")

                if (tempFile.exists()) tempFile.delete()

                body.byteStream().use { input ->
                    java.io.FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var downloadedBytes = 0L
                        var lastEmitTime = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 60L || (totalBytes > 0 && downloadedBytes >= totalBytes)) {
                                lastEmitTime = now
                                val fraction = if (totalBytes > 0) {
                                    (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                                onProgress(fraction, downloadedBytes, totalBytes)
                            }
                        }
                        output.flush()
                        onProgress(1f, downloadedBytes, if (totalBytes > 0) totalBytes else downloadedBytes)
                    }
                }

                if (destFile.exists()) destFile.delete()
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }

                Result.success(destFile)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download APK", e)
            Result.failure(Exception(sanitizeErrorMessage(e, "Failed to download update from cloud server. Please try again."), e))
        }
    }

    fun installApk(apkFile: java.io.File): Result<Unit> {
        return try {
            if (!apkFile.exists()) {
                return Result.failure(Exception("Downloaded APK file not found"))
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                    return Result.failure(Exception("Please allow 'Install unknown apps' for MovizNow, then tap Install Update."))
                }
            }

            val apkUri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch APK installer", e)
            Result.failure(e)
        }
    }

    fun openDownloadPage(apkUrl: String) {
        if (apkUrl.isEmpty()) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch browser for APK download", e)
        }
    }
}
