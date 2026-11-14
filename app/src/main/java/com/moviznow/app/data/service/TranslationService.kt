package com.moviznow.app.data.service

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Real AI translation service connecting to MovizNow backend /api/translate.
 * Supports Urdu (اردو) and Roman Urdu.
 * Maintains in-memory and persistent cache for fast offline retrieval.
 */
class TranslationService(private val context: Context) {

    companion object {
        private const val TAG = "TranslationService"
        private const val PREFS_NAME = "moviz_translations_cache"
        private const val TRANSLATE_URL = "https://moviznow.com/api/translate"

        // In-memory cache: "langCode_hash" -> translated text
        private val memoryCache = ConcurrentHashMap<String, String>()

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

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * Translates a movie/series synopsis or text to Urdu or Roman Urdu.
     * @param text The English synopsis or text.
     * @param targetLanguage "Urdu" or "Roman Urdu" (or "ur", "ur-roman").
     */
    suspend fun translateText(text: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext ""

        val normalizedLang = when (targetLanguage.lowercase()) {
            "ur", "urdu" -> "Urdu"
            "roman", "ur-roman", "roman urdu" -> "Roman Urdu"
            else -> targetLanguage
        }

        val cacheKey = "${normalizedLang}_${trimmed.hashCode()}"

        // 1. Check memory cache
        memoryCache[cacheKey]?.let { return@withContext it }

        // 2. Check disk cache
        prefs.getString(cacheKey, null)?.let {
            memoryCache[cacheKey] = it
            return@withContext it
        }

        // 3. Make real API request to https://moviznow.com/api/translate
        try {
            val jsonPayload = JSONObject().apply {
                put("text", trimmed)
                put("targetLanguage", normalizedLang)
            }

            val requestBody = jsonPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(TRANSLATE_URL)
                .post(requestBody)
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", "MovizNow-Android")
                .build()

            val response = httpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val bodyStr = response.body?.string().orEmpty()
                val resObj = JSONObject(bodyStr)
                val translated = resObj.optString("translation", "").trim()
                if (translated.isNotEmpty()) {
                    memoryCache[cacheKey] = translated
                    prefs.edit().putString(cacheKey, translated).apply()
                    return@withContext translated
                }
            } else {
                Log.w(TAG, "Translate API returned status ${response.code}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation error for $normalizedLang: ${e.message}")
        }

        // Fallback: return clean original if translation fails or network is offline
        return@withContext trimmed
    }
}
