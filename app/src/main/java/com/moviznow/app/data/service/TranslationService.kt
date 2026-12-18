package com.moviznow.app.data.service

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-speed synopsis translation service for Urdu (اردو) and Roman Urdu.
 * - Uses direct Google Translate GTX endpoint for sub-second Urdu translation (~150-300ms)
 *   with MovizNow API fallback.
 * - Deduplicates concurrent in-flight requests and supports background prefetching when opening details.
 * - Maintains in-memory and persistent disk cache for instant retrieval.
 */
class TranslationService(private val context: Context) {

    companion object {
        private const val TAG = "TranslationService"
        private const val PREFS_NAME = "moviz_translations_cache"
        private val TRANSLATE_URL: String
            get() = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/translate")

        // In-memory cache: cacheKey -> translated text
        private val memoryCache = ConcurrentHashMap<String, String>()

        // Active in-flight deduplication map: cacheKey -> CompletableDeferred<String>
        private val inFlightRequests = ConcurrentHashMap<String, CompletableDeferred<String>>()

        @Volatile
        private var instance: TranslationService? = null

        fun getInstance(context: Context): TranslationService {
            return instance ?: synchronized(this) {
                instance ?: TranslationService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun normalizeLanguage(targetLanguage: String): String {
        return when (targetLanguage.lowercase().trim()) {
            "ur", "urdu" -> "Urdu"
            "roman", "ur-roman", "roman urdu" -> "Roman Urdu"
            else -> targetLanguage.trim()
        }
    }

    private fun cacheKeyFor(normalizedLang: String, trimmedText: String): String {
        return "${normalizedLang}_${trimmedText.length}_${trimmedText.hashCode()}"
    }

    private fun legacyCacheKeyFor(normalizedLang: String, trimmedText: String): String {
        return "${normalizedLang}_${trimmedText.hashCode()}"
    }

    /**
     * Synchronous cache lookup (memory -> disk) so UI can render cached translations with zero delay.
     */
    fun getCachedTranslation(text: String, targetLanguage: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val normalizedLang = normalizeLanguage(targetLanguage)
        val primaryKey = cacheKeyFor(normalizedLang, trimmed)

        memoryCache[primaryKey]?.let { return it }

        prefs.getString(primaryKey, null)?.takeIf { it.isNotBlank() }?.let {
            memoryCache[primaryKey] = it
            return it
        }

        val legacyKey = legacyCacheKeyFor(normalizedLang, trimmed)
        prefs.getString(legacyKey, null)?.takeIf { it.isNotBlank() }?.let {
            memoryCache[primaryKey] = it
            return it
        }

        return null
    }

    /**
     * Pre-warms both Urdu and Roman Urdu translations in background when opening movie/series details
     * so switching languages feels instantaneous.
     */
    fun prefetchSynopsis(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (getCachedTranslation(trimmed, "Urdu") == null) {
            prefetchScope.launch {
                runCatching { translateText(trimmed, "Urdu") }
            }
        }
        if (getCachedTranslation(trimmed, "Roman Urdu") == null) {
            prefetchScope.launch {
                runCatching { translateText(trimmed, "Roman Urdu") }
            }
        }
    }

    /**
     * Translates a movie/series synopsis or text to Urdu or Roman Urdu.
     * @param text The English synopsis or text.
     * @param targetLanguage "Urdu" or "Roman Urdu" (or "ur", "ur-roman").
     */
    suspend fun translateText(text: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext ""

        val normalizedLang = normalizeLanguage(targetLanguage)

        // 1. Instant memory/disk cache check
        getCachedTranslation(trimmed, normalizedLang)?.let { return@withContext it }

        val cacheKey = cacheKeyFor(normalizedLang, trimmed)

        // 2. Join existing in-flight request for the exact same text & language if already running
        inFlightRequests[cacheKey]?.let { existingDeferred ->
            return@withContext runCatching { existingDeferred.await() }.getOrDefault(trimmed)
        }

        val deferred = CompletableDeferred<String>()
        val raceWinner = inFlightRequests.putIfAbsent(cacheKey, deferred)
        if (raceWinner != null) {
            return@withContext runCatching { raceWinner.await() }.getOrDefault(trimmed)
        }

        try {
            var translated = ""

            // Fast sub-second path for Urdu script
            if (normalizedLang == "Urdu") {
                translated = translateViaGoogleGtx(trimmed, "ur")
            }

            // Fallback (or primary for Roman Urdu) via MovizNow API
            if (translated.isBlank()) {
                translated = translateViaMovizNowApi(trimmed, normalizedLang)
            }

            if (translated.isNotBlank() && translated != trimmed) {
                memoryCache[cacheKey] = translated
                prefs.edit().putString(cacheKey, translated).apply()
                deferred.complete(translated)
                return@withContext translated
            }

            deferred.complete(trimmed)
            return@withContext trimmed
        } catch (e: Exception) {
            Log.e(TAG, "Translation error for $normalizedLang: ${e.message}")
            deferred.complete(trimmed)
            return@withContext trimmed
        } finally {
            inFlightRequests.remove(cacheKey, deferred)
        }
    }

    private fun translateViaGoogleGtx(text: String, targetLangCode: String): String {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLangCode&dt=t&q=$encoded"
            val request = Request.Builder()
                .url(url)
                .get()
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", "Mozilla/5.0")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val bodyStr = response.body?.string().orEmpty()
                if (bodyStr.isBlank()) return ""
                val root = JSONArray(bodyStr)
                val segments = root.optJSONArray(0) ?: return ""
                val sb = StringBuilder()
                for (i in 0 until segments.length()) {
                    val seg = segments.optJSONArray(i) ?: continue
                    val piece = seg.optString(0, "")
                    if (piece.isNotEmpty()) sb.append(piece)
                }
                sb.toString().trim()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fast GTX translation fallback triggered: ${e.message}")
            ""
        }
    }

    private fun translateViaMovizNowApi(text: String, normalizedLang: String): String {
        return try {
            val jsonPayload = JSONObject().apply {
                put("text", text)
                put("targetLanguage", normalizedLang)
            }

            val requestBody = jsonPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(TRANSLATE_URL)
                .post(requestBody)
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", "MovizNow-Android")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyStr = response.body?.string().orEmpty()
                    val resObj = JSONObject(bodyStr)
                    resObj.optString("translation", "").trim()
                } else {
                    Log.w(TAG, "Translate API returned status ${response.code}")
                    ""
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "MovizNow API translation error for $normalizedLang: ${e.message}")
            ""
        }
    }
}
