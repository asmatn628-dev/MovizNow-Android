package com.moviznow.app.data.util

import com.moviznow.app.data.extractor.HubcloudExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object ContentShareHelper {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val urlExtractionCache = ConcurrentHashMap<String, String>()

    fun isExtractableLink(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val l = url.lowercase()
        return l.contains("hubcloud") ||
                l.contains("hubcould") ||
                l.contains("vcloud") ||
                l.contains("hubdrive") ||
                l.contains("moviesdrive") ||
                l.contains("skymovies") ||
                l.contains("mdrive") ||
                l.contains("filmygo") ||
                l.contains("gadgetsyn") ||
                l.contains("techy") ||
                l.contains("drivehub") ||
                l.contains("gdflix") ||
                l.contains("filepress") ||
                l.contains("fastdl") ||
                l.contains("filesdl") ||
                l.contains("linkmake")
    }

    /**
     * Resolves a sanitized catalog slot via R2 proxy (`POST /api/catalog/extract-link`)
     * returning the highest-priority primary direct URL (Pixeldrain/FSL) or empty string if unavailable.
     */
    suspend fun extractSlotLinkFast(contentId: String, slot: LinkSlotDescriptor): String = withContext(Dispatchers.IO) {
        if (contentId.isBlank()) return@withContext ""
        val cacheKey = slot.cacheKey(contentId)
        val cached = urlExtractionCache[cacheKey]
        if (!cached.isNullOrBlank()) return@withContext cached

        try {
            val result = com.moviznow.app.data.extractor.StreamExtractor.extractCatalogSlot(contentId, slot)
            if (com.moviznow.app.data.extractor.StreamExtractor.hasValidExtractedStream(result, "")) {
                val best = com.moviznow.app.data.extractor.StreamExtractor.pickBestStreamUrl(result, "")
                if (best.isNotBlank() && !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(best)) {
                    urlExtractionCache[cacheKey] = best
                    return@withContext best
                }
            }
        } catch (_: Exception) {}

        ""
    }

    /**
     * Extracts direct streaming/download link (e.g. PixelDrain, FastDL) safely without returning HubCloud URLs.
     */
    suspend fun extractDirectLinkFast(rawUrl: String): String = withContext(Dispatchers.IO) {
        val cleanRaw = rawUrl.trim()
        if (cleanRaw.isBlank()) return@withContext ""
        if (CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(cleanRaw) || isExtractableLink(cleanRaw)) {
            return@withContext ""
        }
        cleanRaw
    }

    /**
     * Shortens a long URL (> 100 chars) via TinyURL API.
     */
    suspend fun generateTinyUrl(longUrl: String, aliasPrefix: String = ""): String = withContext(Dispatchers.IO) {
        if (longUrl.length <= 100) return@withContext longUrl
        if (longUrl.contains("pixeldrain.com") || longUrl.contains("pixeldrain.dev") || longUrl.contains("t.me")) {
            return@withContext longUrl
        }

        try {
            val endpoint = "https://tinyurl.com/api-create.php?url=" + java.net.URLEncoder.encode(longUrl, "UTF-8")
            val req = Request.Builder().url(endpoint).build()
            val resp = client.newCall(req).execute()
            if (resp.isSuccessful) {
                val tiny = resp.body?.string()?.trim().orEmpty()
                if (tiny.startsWith("http://") || tiny.startsWith("https://")) {
                    return@withContext tiny
                }
            }
        } catch (_: Exception) {}

        longUrl
    }

    fun getCountryDemonym(countryStr: String?): String {
        val c = countryStr?.lowercase()?.trim().orEmpty()
        return when {
            c.contains("united states") || c == "us" || c == "usa" -> "American"
            c.contains("korea") || c == "kr" || c == "south korea" -> "Korean"
            c.contains("united kingdom") || c == "uk" || c == "great britain" -> "British"
            c.contains("japan") || c == "jp" -> "Japanese"
            c.contains("china") || c == "cn" -> "Chinese"
            c.contains("france") || c == "fr" -> "French"
            c.contains("germany") || c == "de" -> "German"
            c.contains("spain") || c == "es" -> "Spanish"
            c.contains("italy") || c == "it" -> "Italian"
            c.contains("canada") || c == "ca" -> "Canadian"
            c.contains("australia") || c == "au" -> "Australian"
            c.contains("turkey") || c == "tr" -> "Turkish"
            c.contains("thailand") || c == "th" -> "Thai"
            c.contains("mexico") || c == "mx" -> "Mexican"
            c.contains("brazil") || c == "br" -> "Brazilian"
            c.contains("india") || c == "in" -> "Indian"
            c.isNotBlank() -> countryStr!!.split(" ").joinToString(" ") { word ->
                word.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            else -> ""
        }
    }

    fun getSizeInMB(sizeStr: String?, unit: String?): Double {
        if (sizeStr.isNullOrBlank()) return 0.0
        val num = sizeStr.replace(",", "").toDoubleOrNull() ?: 0.0
        val u = (unit ?: "").uppercase()
        return when {
            u.contains("GB") -> num * 1000.0
            u.contains("TB") -> num * 1000000.0
            else -> num
        }
    }

    fun getLinkPriority(name: String, url: String): Int {
        val lName = name.lowercase()
        val lUrl = url.lowercase()
        if (lName.contains("pixeldrain") || lUrl.contains("pixeldrain")) return 1
        if (lName.contains("fsl") || lUrl.contains("fsl") || lName.contains("server 2") || lName.contains("server2")) return 2
        return 3
    }
}
