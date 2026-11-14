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
    private const val KEY_LAST_PERIOD = "last_chunk_meta_period"
    private const val FIFTEEN_SECONDS_MS = 15 * 1000L
    private const val SIX_HOURS_MS = 6 * 60 * 60 * 1000L

    private var memoryCache: Map<String, Any>? = null
    private var lastFetchTimeMs: Long = 0L

    /**
     * Standard UTC+5 (PKT) version generator.
     * Returns ISO 8601 timestamp string with +05:00 offset: e.g. "2026-08-27T17:42:30.123+05:00"
     */
    fun getUtcVersion(dateMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'+05:00'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("GMT+05:00")
        return sdf.format(Date(dateMs))
    }

    /**
     * Safely parses any version representation into epoch milliseconds.
     */
    fun parseVersionTime(valObj: Any?): Long {
        if (valObj == null) return 0L
        if (valObj is Number) return valObj.toLong()
        if (valObj is String) {
            val trimmed = valObj.trim()
            if (trimmed.isEmpty() || trimmed == "0") return 0L
            if (trimmed == "-1") return -1L
            if (trimmed.matches(Regex("""^\d{12,14}$"""))) {
                return trimmed.toLongOrNull() ?: 0L
            }
            val formats = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd"
            )
            for (fmt in formats) {
                try {
                    val sdf = SimpleDateFormat(fmt, Locale.US)
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                    val parsed = sdf.parse(trimmed)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {}
            }
            return trimmed.toLongOrNull() ?: 0L
        }
        if (valObj is Map<*, *>) {
            val updated = valObj["updatedAt"] ?: valObj["version"] ?: valObj["updated_at"]
            return parseVersionTime(updated)
        }
        return 0L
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

    private fun shouldFetchMeta(context: Context): Boolean {
        val saved = getSavedChunkMeta(context) ?: return true
        val now = System.currentTimeMillis()
        val lastFetch = getPrefs(context).getLong(KEY_LAST_FETCH, 0L)
        val effectiveLast = maxOf(lastFetchTimeMs, lastFetch)

        // 15 seconds cooldown to prevent rapid redundant calls
        if (effectiveLast > 0 && (now - effectiveLast < FIFTEEN_SECONDS_MS)) {
            return false
        }
        // If older than 6 hours, re-fetch
        if (now - effectiveLast > SIX_HOURS_MS) {
            return true
        }

        // 7 AM PKT daily check
        val shiftedTime = Date(now + (5 - 7) * 60 * 60 * 1000L)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val checkPeriod = sdf.format(shiftedTime)
        val lastCheckPeriod = getPrefs(context).getString(KEY_LAST_PERIOD, null)
        if (lastCheckPeriod != checkPeriod) {
            return true
        }

        return false
    }

    suspend fun getChunkMeta(context: Context, forceRefresh: Boolean = false): Map<String, Any> {
        val saved = getSavedChunkMeta(context)
        if (!forceRefresh && saved != null && !shouldFetchMeta(context)) {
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

            val shiftedTime = Date(now + (5 - 7) * 60 * 60 * 1000L)
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val period = sdf.format(shiftedTime)

            getPrefs(context).edit()
                .putString(KEY_CACHED_DOC, mapToJsonObject(data).toString())
                .putLong(KEY_LAST_FETCH, now)
                .putString(KEY_LAST_PERIOD, period)
                .apply()
            data
        } catch (e: Exception) {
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
