package com.moviznow.app.data.repository

import android.content.Context
import android.util.Log
import com.moviznow.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class RemoteCatalogTransport(context: Context) {

    private val prefs = context.getSharedPreferences("moviznow_updater_prefs", Context.MODE_PRIVATE)

    // Reuse shared pooled HTTP/2 client across checks and downloads
    private val client: OkHttpClient
        get() = sharedClient

    companion object {
        private const val TAG = "RemoteCatalogTransport"
        val BASE_API_URL: String get() = com.moviznow.app.util.MovizNowDomains.baseUrl
        val CHECK_VERSION_API_URL: String get() = "$BASE_API_URL/api/r2/check-version"
        val CATALOG_ITEM_API_URL: String get() = "$BASE_API_URL/api/catalog/item"
        val APK_INFO_API_URL: String get() = "$BASE_API_URL/api/github/apk-info"

        private const val KEY_PRODUCTION_BUILD_DATETIME = "production_build_datetime"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val sharedClient: OkHttpClient by lazy {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            }
            OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
                .retryOnConnectionFailure(true)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        private val HOST_SCRUB_REGEX = Regex(
            pattern = """(?i)(https?://\S+|[\w.-]*github[\w.-]*|[\w.-]*r2\.cloudflarestorage[\w.-]*|asmatullah-dev|moviznow-dt|moviznow/moviznow)"""
        )

        fun sanitizeErrorText(
            rawMessage: String?,
            fallback: String = "Unable to connect to cloud server. Please check your internet connection."
        ): String {
            val msg = rawMessage?.trim().orEmpty()
            if (msg.isBlank()) return fallback
            val lower = msg.lowercase(Locale.ROOT)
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
    }

    /**
     * Calls Web's R2 proxy endpoint (`POST /api/r2/check-version`) with `clientState`
     * so only changed/missing chunks, metadata, collections, and reviews are downloaded.
     */
    suspend fun syncCatalogViaApi(
        clientState: JSONObject,
        clientVersion: String,
        force: Boolean,
        settingsOnly: Boolean = false
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("clientVersion", clientVersion)
                put("force", force)
                if (settingsOnly) put("settingsOnly", true)
                put("clientState", clientState)
            }

            val req = Request.Builder()
                .url("$CHECK_VERSION_API_URL?t=${System.currentTimeMillis()}")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                .header("Pragma", "no-cache")
                .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverErr = runCatching {
                        JSONObject(body).optString("error", "")
                    }.getOrDefault("").trim()
                    val msg = serverErr.ifBlank { "Server error (HTTP ${response.code})" }
                    return@withContext Result.failure(Exception(sanitizeErrorText(msg)))
                }
                if (body.isBlank()) {
                    return@withContext Result.failure(Exception("Empty response from cloud server"))
                }
                Result.success(JSONObject(body))
            }
        } catch (e: Exception) {
            Log.e(TAG, "syncCatalogViaApi failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }

    /**
     * Fetches a single sanitized catalog item from Web's R2 proxy endpoint (`GET /api/catalog/item/:id`)
     * so deep-links work even before the full catalog finishes syncing.
     */
    suspend fun fetchCatalogItemByIdRaw(contentId: String): Result<JSONObject?> = withContext(Dispatchers.IO) {
        try {
            val cleanId = contentId.trim()
            if (cleanId.isEmpty()) return@withContext Result.success(null)
            val encodedId = URLEncoder.encode(cleanId, "UTF-8").replace("+", "%20")
            val req = Request.Builder()
                .url("$CATALOG_ITEM_API_URL/$encodedId?t=${System.currentTimeMillis()}")
                .get()
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { response ->
                if (response.code == 404) {
                    return@withContext Result.success(null)
                }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Server error (HTTP ${response.code})"))
                }
                if (body.isBlank()) {
                    return@withContext Result.success(null)
                }
                val root = JSONObject(body)
                if (!root.optBoolean("found", false)) {
                    return@withContext Result.success(null)
                }
                Result.success(root)
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchCatalogItemByIdRaw failed for $contentId", e)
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
            val req = Request.Builder()
                .url("$APK_INFO_API_URL?t=${System.currentTimeMillis()}")
                .get()
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store, must-revalidate")
                .header("User-Agent", "MovizNow-Android/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Server error (HTTP ${response.code})"))
                }
                if (body.isBlank()) {
                    return@withContext Result.failure(Exception("Empty response from cloud server"))
                }
                val json = JSONObject(body)
                val buildDateTime = parseBuildDateTimeFromJson(json)
                if (buildDateTime.isNotBlank()) {
                    prefs.edit().putString(KEY_PRODUCTION_BUILD_DATETIME, buildDateTime).apply()
                }
                Result.success(buildDateTime)
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchProductionBuildDateTime failed", e)
            Result.failure(Exception(sanitizeErrorMessage(e), e))
        }
    }
}
