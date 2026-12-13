package com.moviznow.app.data.util

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ChunkMetaUtils {

    private const val PREFS_NAME = "moviznow_chunk_meta_prefs"
    private const val KEY_CACHED_DOC = "cached_chunk_meta_doc"
    private const val KEY_LAST_FETCH = "last_chunk_meta_fetch_time"
    private const val FIFTEEN_SECONDS_MS = 15 * 1000L
    private const val TEN_HOURS_MS = 10 * 60 * 60 * 1000L

    private var memoryCache: Map<String, Any>? = null
    private var lastFetchTimeMs: Long = 0L

    /**
     * Strict UTC ISO-8601 version generator.
     * Returns e.g. "2026-08-27T12:42:30.123Z"
     */
    fun getUtcVersion(dateMs: Long = System.currentTimeMillis()): String {
        return getIsoUtcTimestamp(dateMs)
    }

    /**
     * Strict UTC ISO-8601 timestamp for lexical Firestore delta queries on users/{uid}.updatedAt.
     * Returns e.g. "2026-08-27T12:42:30.123Z"
     */
    fun getIsoUtcTimestamp(dateMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(dateMs))
    }

    private val FRACTIONAL_SECONDS_REGEX = Regex("""\.(\d+)(?=Z|[+-]\d{2}:?\d{2}|$)""")

    private fun normalizeIsoForParse(raw: String): String {
        val trimmed = raw.trim()
        return FRACTIONAL_SECONDS_REGEX.replace(trimmed) { match ->
            val digits = match.groupValues[1]
            val ms = digits.padEnd(3, '0').take(3)
            ".$ms"
        }
    }

    /**
     * Safely parses any version representation into epoch milliseconds.
     */
    fun parseVersionTime(valObj: Any?): Long {
        if (valObj == null) return 0L
        if (valObj is Number) return valObj.toLong()
        if (valObj is Date) return valObj.time
        if (valObj is com.google.firebase.Timestamp) return valObj.toDate().time
        if (valObj is String) {
            val trimmed = valObj.trim()
            if (trimmed.isEmpty() || trimmed == "0") return 0L
            if (trimmed == "-1") return -1L
            if (trimmed.matches(Regex("""^\d{12,14}$"""))) {
                return trimmed.toLongOrNull() ?: 0L
            }
            val normalized = normalizeIsoForParse(trimmed)
            val formats = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd"
            )
            for (fmt in formats) {
                try {
                    val sdf = SimpleDateFormat(fmt, Locale.US)
                    if (fmt.endsWith("'Z'")) {
                        sdf.timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = sdf.parse(normalized)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {}
            }
            return trimmed.toLongOrNull() ?: 0L
        }
        if (valObj is Map<*, *>) {
            val updated = valObj["updatedAt"] ?: valObj["version"] ?: valObj["updated_at"]
            if (updated != null) return parseVersionTime(updated)
            val sec = (valObj["seconds"] ?: valObj["_seconds"]) as? Number
            val nano = (valObj["nanoseconds"] ?: valObj["_nanoseconds"]) as? Number
            if (sec != null) return sec.toLong() * 1000L + (nano?.toLong() ?: 0L) / 1_000_000L
        }
        return 0L
    }

    /**
     * Formats any UTC/ISO timestamp into the device's current local timezone (e.g., PKT in Pakistan).
     */
    fun formatLocalDateTime(valObj: Any?, pattern: String = "MMM dd, yyyy · hh:mm a", fallback: String = "N/A"): String {
        val ms = parseVersionTime(valObj)
        if (ms <= 0L) return valObj?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: fallback
        val sdf = SimpleDateFormat(pattern, Locale.US)
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(ms))
    }

    fun formatLocalDate(valObj: Any?, fallback: String = "N/A"): String {
        if (valObj is String) {
            val trimmed = valObj.trim()
            if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(trimmed)) {
                return try {
                    val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val outFmt = SimpleDateFormat("MMM dd, yyyy", Locale.US)
                    inFmt.parse(trimmed)?.let { outFmt.format(it) } ?: trimmed
                } catch (_: Exception) {
                    trimmed
                }
            }
        }
        return formatLocalDateTime(valObj, "MMM dd, yyyy", fallback)
    }

    fun isVersionNewer(incoming: Any?, current: Any?): Boolean {
        return parseVersionTime(incoming) > parseVersionTime(current)
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getSavedChunkMeta(context: Context): Map<String, Any>? {
        if (memoryCache != null && memoryCache!!.isNotEmpty()) {
            return memoryCache
        }
        val cachedStr = getPrefs(context).getString(KEY_CACHED_DOC, null)
        if (!cachedStr.isNullOrBlank() && cachedStr != "{}" && cachedStr != "null") {
            try {
                val map = parseSimpleJsonMap(cachedStr)
                if (map.isNotEmpty()) {
                    memoryCache = map
                    return map
                }
            } catch (_: Exception) {}
        }
        return null
    }

    @Volatile
    var lastException: Exception? = null
        private set

    private fun shouldFetchMeta(context: Context): Boolean {
        getSavedChunkMeta(context) ?: return true
        val now = System.currentTimeMillis()
        val lastFetch = getPrefs(context).getLong(KEY_LAST_FETCH, 0L)
        val effectiveLast = maxOf(lastFetchTimeMs, lastFetch)

        // 15 seconds cooldown to prevent rapid redundant calls
        if (effectiveLast > 0 && (now - effectiveLast < FIFTEEN_SECONDS_MS)) {
            return false
        }
        // Re-fetch once 10 hours have passed since last fetch
        if (effectiveLast <= 0 || now - effectiveLast >= TEN_HOURS_MS) {
            return true
        }

        return false
    }

    suspend fun getChunkMeta(context: Context, forceRefresh: Boolean = false): Map<String, Any> {
        val saved = getSavedChunkMeta(context)
        if (!forceRefresh && saved != null && !shouldFetchMeta(context)) {
            lastException = null
            return saved
        }

        return try {
            val firestore = try {
                FirebaseFirestore.getInstance(FirebaseApp.getInstance(), "moviznow-app")
            } catch (_: Exception) {
                FirebaseFirestore.getInstance()
            }
            val snap = firestore.collection("chunk_meta").document("versions").get().await()
            val data = snap.data ?: emptyMap()
            val now = System.currentTimeMillis()
            lastFetchTimeMs = now
            memoryCache = data
            lastException = null

            getPrefs(context).edit()
                .putString(KEY_CACHED_DOC, mapToJsonObject(data).toString())
                .putLong(KEY_LAST_FETCH, now)
                .apply()
            data
        } catch (e: Exception) {
            lastException = e
            saved ?: emptyMap()
        }
    }

    fun updateChunkMetaLocalCache(context: Context, updates: Map<String, Any>) {
        val current = (memoryCache ?: getSavedChunkMeta(context) ?: emptyMap()).toMutableMap()
        current.putAll(updates)
        memoryCache = current
        getPrefs(context).edit().putString(KEY_CACHED_DOC, mapToJsonObject(current).toString()).apply()
    }

    fun parseSimpleJsonMap(str: String): Map<String, Any> {
        return try {
            val json = JSONObject(str)
            jsonObjectToMap(json)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun jsonObjectToMap(json: JSONObject): Map<String, Any> {
        val map = mutableMapOf<String, Any>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.get(key)
            map[key] = when (value) {
                is JSONObject -> jsonObjectToMap(value)
                is JSONArray -> jsonArrayToList(value)
                JSONObject.NULL -> ""
                else -> value
            }
        }
        return map
    }

    private fun jsonArrayToList(array: JSONArray): List<Any> {
        val list = mutableListOf<Any>()
        for (i in 0 until array.length()) {
            val value = array.get(i)
            list.add(
                when (value) {
                    is JSONObject -> jsonObjectToMap(value)
                    is JSONArray -> jsonArrayToList(value)
                    JSONObject.NULL -> ""
                    else -> value
                }
            )
        }
        return list
    }

    fun mapToJsonObject(map: Map<*, *>): JSONObject {
        val json = JSONObject()
        for ((k, v) in map) {
            val keyStr = k.toString()
            when (v) {
                is Map<*, *> -> json.put(keyStr, mapToJsonObject(v))
                is List<*> -> json.put(keyStr, listToJsonArray(v))
                null -> json.put(keyStr, JSONObject.NULL)
                else -> json.put(keyStr, v)
            }
        }
        return json
    }

    private fun listToJsonArray(list: List<*>): JSONArray {
        val array = JSONArray()
        for (item in list) {
            when (item) {
                is Map<*, *> -> array.put(mapToJsonObject(item))
                is List<*> -> array.put(listToJsonArray(item))
                null -> array.put(JSONObject.NULL)
                else -> array.put(item)
            }
        }
        return array
    }
}
