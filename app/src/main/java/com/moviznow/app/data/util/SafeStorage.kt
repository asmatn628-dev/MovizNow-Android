package com.moviznow.app.data.util

import android.content.Context
import android.content.SharedPreferences
import com.moviznow.app.data.model.AndroidDeviceInfo
import com.moviznow.app.data.model.ClickHistoryEntry
import com.moviznow.app.data.model.InAppNotification
import com.moviznow.app.data.model.MovieRequestRecord
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.ReportedLinkRecord
import com.moviznow.app.data.model.UserDeviceMap
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.model.WebDeviceInfo
import org.json.JSONArray
import org.json.JSONObject

class SafeStorage private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("moviznow_safe_storage", Context.MODE_PRIVATE)

    companion object {
        @Volatile
        private var INSTANCE: SafeStorage? = null

        fun getInstance(context: Context): SafeStorage {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SafeStorage(context).also { INSTANCE = it }
            }
        }

        fun getCartItems(context: Context): List<OrderItemRecord> = getInstance(context).getCartItems()

        fun saveCartItems(context: Context, items: List<OrderItemRecord>) = getInstance(context).saveCartItems(items)
    }

    fun getItem(key: String): String? {
        return prefs.getString(key, null)
    }

    fun setItem(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    fun removeItem(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    // ==========================================
    // USER PROFILE CACHE
    // ==========================================

    fun getCachedProfile(): UserProfile? {
        val str = getItem("profile_cache") ?: return null
        return try {
            val json = JSONObject(str)
            userProfileFromJson(json)
        } catch (e: Exception) {
            null
        }
    }

    fun setCachedProfile(profile: UserProfile) {
        try {
            (profile.notificationPreferences?.get("androidChannels") as? Map<*, *>)?.let { acMap ->
                syncAndroidChannelPrefsFromMap(acMap)
            }
            val json = userProfileToJson(profile)
            setItem("profile_cache", json.toString())
            setItem("profile_cache_timestamp", System.currentTimeMillis().toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun clearCachedProfile() {
        removeItem("profile_cache")
        removeItem("profile_cache_timestamp")
    }

    fun getUserProfileVersion(uid: String): String {
        return getItem("profile_version_$uid") ?: "0"
    }

    fun setUserProfileVersion(uid: String, version: String) {
        setItem("profile_version_$uid", version)
    }

    // ==========================================
    // NOTIFICATIONS CACHE
    // ==========================================

    private val notifLock = Any()

    fun getCachedNotifications(): List<InAppNotification>? {
        val str = getItem("cached_notifications_data") ?: return null
        return try {
            val arr = JSONArray(str)
            val list = mutableListOf<InAppNotification>()
            for (i in 0 until arr.length()) {
                list.add(inAppNotificationFromJson(arr.getJSONObject(i)))
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setCachedNotifications(list: List<InAppNotification>) {
        try {
            val arr = JSONArray()
            for (n in list) {
                arr.put(inAppNotificationToJson(n))
            }
            setItem("cached_notifications_data", arr.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun addReceivedNotification(
        notification: InAppNotification,
        maxItems: Int = 100
    ): List<InAppNotification> {
        if (notification.title.isBlank() && notification.body.isBlank()) {
            return getCachedNotifications().orEmpty()
        }
        synchronized(notifLock) {
            val current = getCachedNotifications().orEmpty().toMutableList()
            val incomingTime = ChunkMetaUtils.parseVersionTime(notification.createdAt)
            val existingIdx = current.indexOfFirst { existing ->
                val sameId = notification.id.isNotBlank() && existing.id == notification.id
                if (sameId) return@indexOfFirst true
                val sameTitle = existing.title.trim().equals(notification.title.trim(), ignoreCase = true)
                val sameBody = existing.body.trim().equals(notification.body.trim(), ignoreCase = true)
                if (!sameTitle || !sameBody) return@indexOfFirst false
                val existingTime = ChunkMetaUtils.parseVersionTime(existing.createdAt)
                incomingTime == 0L || existingTime == 0L || kotlin.math.abs(incomingTime - existingTime) <= 90_000L
            }

            if (existingIdx >= 0) {
                val existing = current[existingIdx]
                current[existingIdx] = existing.copy(
                    posterUrl = existing.posterUrl ?: notification.posterUrl,
                    buttonUrl = existing.buttonUrl ?: notification.buttonUrl,
                    buttonLabel = existing.buttonLabel ?: notification.buttonLabel,
                    contentId = existing.contentId ?: notification.contentId
                )
            } else {
                current.add(0, notification)
            }

            val sorted = current
                .sortedByDescending { ChunkMetaUtils.parseVersionTime(it.createdAt) }
                .take(maxItems)
            setCachedNotifications(sorted)
            return sorted
        }
    }

    fun removeCachedNotification(id: String): List<InAppNotification> {
        synchronized(notifLock) {
            val next = getCachedNotifications().orEmpty().filterNot { it.id == id }
            setCachedNotifications(next)
            return next
        }
    }

    fun getCachedNotificationsVersion(): String {
        return getItem("cached_notifications_version") ?: "0"
    }

    fun setCachedNotificationsVersion(v: String) {
        setItem("cached_notifications_version", v)
    }

    // ==========================================
    // SETTINGS VERSION CACHE
    // ==========================================

    fun getCachedSettingsVersion(): String {
        return getItem("cached_settings_version") ?: "0"
    }

    fun setCachedSettingsVersion(v: String) {
        setItem("cached_settings_version", v)
    }

    // ==========================================
    // ANDROID NOTIFICATION CHANNELS (ALL ENABLED BY DEFAULT)
    // Kept separate from Web `notificationPreferences.fcm`
    // ==========================================

    fun isAndroidChannelEnabled(key: String, defaultValue: Boolean = true): Boolean {
        val raw = getItem("android_notif_channel_$key") ?: return defaultValue
        return raw != "false"
    }

    fun setAndroidChannelEnabled(key: String, enabled: Boolean) {
        setItem("android_notif_channel_$key", if (enabled) "true" else "false")
    }

    fun syncAndroidChannelPrefsFromMap(androidChannels: Map<*, *>?) {
        if (androidChannels == null) return
        listOf(
            "all" to "all",
            "content" to "c",
            "membership" to "m",
            "orders" to "o",
            "general" to "g"
        ).forEach { (fullKey, shortKey) ->
            val v = (androidChannels[fullKey] as? Boolean) ?: (androidChannels[shortKey] as? Boolean)
            if (v != null) {
                setAndroidChannelEnabled(fullKey, v)
            }
        }
    }

    // ==========================================
    // PENDING QUEUE HELPERS (OFFLINE SYNC)
    // ==========================================

    fun setNeedsUserSync(needsSync: Boolean) {
        prefs.edit().putBoolean("needs_user_sync", needsSync).apply()
    }

    fun needsUserSync(): Boolean {
        return prefs.getBoolean("needs_user_sync", false) || hasAnyPendingQueues()
    }

    fun hasAnyPendingQueues(): Boolean {
        return getItem("pending_favorites_array") != null ||
                getItem("pending_watch_later_array") != null ||
                getItem("pending_watched_marks") != null ||
                getItem("pending_orders_array") != null ||
                getItem("pending_reviews_array") != null ||
                getItem("pending_reported_links") != null ||
                getItem("pending_movie_requests") != null ||
                getItem("pending_user_updates") != null ||
                getItem("pending_click_history") != null
    }

    // FAVORITES
    fun getPendingFavorites(): List<String>? {
        val str = getItem("pending_favorites_array") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                list.add(jsonArray.getString(i))
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingFavorites(list: List<String>) {
        val jsonArray = JSONArray(list)
        setItem("pending_favorites_array", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingFavorites() {
        removeItem("pending_favorites_array")
    }

    // WATCH LATER
    fun getPendingWatchLater(): List<String>? {
        val str = getItem("pending_watch_later_array") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                list.add(jsonArray.getString(i))
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingWatchLater(list: List<String>) {
        val jsonArray = JSONArray(list)
        setItem("pending_watch_later_array", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingWatchLater() {
        removeItem("pending_watch_later_array")
    }

    // WATCHED MARKS
    fun getPendingWatched(): List<String>? {
        val str = getItem("pending_watched_marks") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                list.add(jsonArray.getString(i))
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingWatched(list: List<String>) {
        val jsonArray = JSONArray(list)
        setItem("pending_watched_marks", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingWatched() {
        removeItem("pending_watched_marks")
    }

    // ORDERS
    fun getPendingOrders(): List<Map<String, Any>>? {
        val str = getItem("pending_orders_array") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<Map<String, Any>>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val map = mutableMapOf<String, Any>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = obj.get(k)
                }
                list.add(map)
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingOrders(orders: List<Map<String, Any>>) {
        val jsonArray = JSONArray()
        for (o in orders) {
            jsonArray.put(JSONObject(o))
        }
        setItem("pending_orders_array", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingOrders() {
        removeItem("pending_orders_array")
    }

    // REVIEWS
    fun getPendingReviews(): List<Map<String, Any>>? {
        val str = getItem("pending_reviews_array") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<Map<String, Any>>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val map = mutableMapOf<String, Any>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = obj.get(k)
                }
                list.add(map)
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingReviews(reviews: List<Map<String, Any>>) {
        val jsonArray = JSONArray()
        for (r in reviews) {
            jsonArray.put(JSONObject(r))
        }
        setItem("pending_reviews_array", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingReviews() {
        removeItem("pending_reviews_array")
    }

    // REPORTED LINKS
    fun getPendingReportedLinks(): List<ReportedLinkRecord>? {
        val str = getItem("pending_reported_links") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<ReportedLinkRecord>()
            for (i in 0 until jsonArray.length()) {
                val parsed = ClickHistoryUtils.parseReportedLinkEntry(jsonArray.opt(i), fallbackPlatform = "a")
                if (parsed != null) list.add(parsed)
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingReportedLinks(reports: List<ReportedLinkRecord>) {
        val jsonArray = JSONArray()
        for (r in reports) {
            val obj = JSONObject()
            if (r.id.isNotBlank()) obj.put("id", r.id)
            val clid = r.clid.ifBlank {
                ClickHistoryUtils.formatReportedLinkClid(
                    contentId = r.contentId,
                    linkName = r.linkName.orEmpty().ifBlank { "Link" }
                )
            }
            obj.put("clid", clid)
            if (r.userId.isNotBlank()) obj.put("userId", r.userId)
            if (r.userName.isNotBlank()) obj.put("userName", r.userName)
            if (r.contentId.isNotBlank()) obj.put("contentId", r.contentId)
            if (r.contentTitle.isNotBlank()) obj.put("contentTitle", r.contentTitle)
            if (r.contentType.isNotBlank()) obj.put("contentType", r.contentType)
            if (r.linkId.isNotBlank()) obj.put("linkId", r.linkId)
            if (!r.linkName.isNullOrBlank()) obj.put("linkName", r.linkName)
            if (!r.linkUrl.isNullOrBlank()) obj.put("linkUrl", r.linkUrl)
            val st = r.status.trim().lowercase().ifBlank { "pending" }
            val plat = ClickHistoryUtils.normalizeReportPlatform(r.platform, "a")
            val c = r.createdAt.trim().ifBlank { ClickHistoryUtils.nowIsoUtc() }
            val u = r.updatedAt.trim().ifBlank { c }
            obj.put("status", st)
            obj.put("platform", plat)
            obj.put("createdAt", c)
            obj.put("updatedAt", u)
            obj.put("C", c)
            obj.put("U", u)
            obj.put("sp", "$st:$plat")
            jsonArray.put(obj)
        }
        setItem("pending_reported_links", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingReportedLinks() {
        removeItem("pending_reported_links")
    }

    // MOVIE REQUESTS
    fun getPendingMovieRequests(): List<MovieRequestRecord>? {
        val str = getItem("pending_movie_requests") ?: return null
        return try {
            val jsonArray = JSONArray(str)
            val list = mutableListOf<MovieRequestRecord>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    MovieRequestRecord(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        year = obj.optString("year"),
                        type = obj.optString("type", "movie"),
                        status = obj.optString("status", "pending")
                    )
                )
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingMovieRequests(requests: List<MovieRequestRecord>) {
        val jsonArray = JSONArray()
        for (req in requests) {
            val obj = JSONObject()
            obj.put("id", req.id)
            obj.put("title", req.title)
            obj.put("year", req.year ?: "")
            obj.put("type", req.type)
            obj.put("status", req.status)
            jsonArray.put(obj)
        }
        setItem("pending_movie_requests", jsonArray.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingMovieRequests() {
        removeItem("pending_movie_requests")
    }

    private fun toJsonCompatible(value: Any?): Any? = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (mk, mv) ->
                if (mk != null && mv != null) put(mk.toString(), toJsonCompatible(mv))
            }
        }
        is Iterable<*> -> org.json.JSONArray().apply {
            value.forEach { item -> put(toJsonCompatible(item)) }
        }
        else -> value
    }

    private fun fromJsonValue(value: Any): Any = when (value) {
        is JSONObject -> {
            val out = mutableMapOf<String, Any>()
            val keys = value.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = value.get(k)
                if (v != JSONObject.NULL) {
                    out[k] = fromJsonValue(v)
                }
            }
            out
        }
        is org.json.JSONArray -> {
            val out = mutableListOf<Any>()
            for (i in 0 until value.length()) {
                val item = value.get(i)
                if (item != JSONObject.NULL) {
                    out.add(fromJsonValue(item))
                }
            }
            out
        }
        else -> value
    }

    // USER UPDATES MAP
    fun getPendingUserUpdates(uid: String): Map<String, Any>? {
        val str = getItem("pending_user_updates") ?: return null
        return try {
            val rootObj = JSONObject(str)
            if (!rootObj.has(uid)) return null
            val userObj = rootObj.getJSONObject(uid)
            val map = mutableMapOf<String, Any>()
            val keys = userObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val rawVal = userObj.get(k)
                if (rawVal != JSONObject.NULL) {
                    map[k] = fromJsonValue(rawVal)
                }
            }
            map
        } catch (e: Exception) {
            null
        }
    }

    fun setPendingUserUpdate(uid: String, fields: Map<String, Any>) {
        val str = getItem("pending_user_updates") ?: "{}"
        val rootObj = try { JSONObject(str) } catch (_: Exception) { JSONObject() }
        val existingUserObj = if (rootObj.has(uid)) rootObj.getJSONObject(uid) else JSONObject()
        for ((k, v) in fields) {
            existingUserObj.put(k, toJsonCompatible(v))
        }
        rootObj.put(uid, existingUserObj)
        setItem("pending_user_updates", rootObj.toString())
        setNeedsUserSync(true)
    }

    fun clearPendingUserUpdates(uid: String) {
        val str = getItem("pending_user_updates") ?: return
        try {
            val rootObj = JSONObject(str)
            rootObj.remove(uid)
            if (rootObj.length() == 0) {
                removeItem("pending_user_updates")
            } else {
                setItem("pending_user_updates", rootObj.toString())
            }
        } catch (e: Exception) {
            removeItem("pending_user_updates")
        }
    }

    fun removePendingUserUpdateField(uid: String, field: String) {
        val str = getItem("pending_user_updates") ?: return
        try {
            val rootObj = JSONObject(str)
            if (!rootObj.has(uid)) return
            val userObj = rootObj.getJSONObject(uid)
            if (!userObj.has(field)) return
            userObj.remove(field)
            if (userObj.length() == 0) {
                rootObj.remove(uid)
            } else {
                rootObj.put(uid, userObj)
            }
            if (rootObj.length() == 0) {
                removeItem("pending_user_updates")
            } else {
                setItem("pending_user_updates", rootObj.toString())
            }
        } catch (_: Exception) {}
    }

    fun getPrefillPhone(uid: String): String {
        if (uid.isBlank()) return ""
        return getItem("prefill_phone_$uid")?.trim().orEmpty()
    }

    fun setPrefillPhone(uid: String, phone: String) {
        if (uid.isBlank()) return
        val clean = phone.trim()
        if (clean.isBlank()) return
        setItem("prefill_phone_$uid", clean)
    }

    fun clearPrefillPhone(uid: String) {
        if (uid.isBlank()) return
        removeItem("prefill_phone_$uid")
    }

    // CLICK HISTORY DELTAS (BATCHED FOR USER SYNC)
    fun getPendingClickHistory(): MutableMap<String, PendingClickHistoryDelta> {
        val str = getItem("pending_click_history") ?: return linkedMapOf()
        return try {
            val rootObj = JSONObject(str)
            val result = linkedMapOf<String, PendingClickHistoryDelta>()
            val keys = rootObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = rootObj.optJSONObject(key) ?: continue
                val linksObj = obj.optJSONObject("linksDelta")
                val linksMap = linkedMapOf<String, Int>()
                if (linksObj != null) {
                    val linkKeys = linksObj.keys()
                    while (linkKeys.hasNext()) {
                        val ln = linkKeys.next()
                        val cnt = linksObj.optInt(ln, 0)
                        if (ln.isNotBlank() && cnt > 0) linksMap[ln] = cnt
                    }
                }
                result[key] = PendingClickHistoryDelta(
                    id = obj.optString("id", "unknown").ifBlank { "unknown" },
                    title = obj.optString("title", ""),
                    clicksDelta = obj.optInt("clicksDelta", 0),
                    linksDelta = linksMap,
                    lastClickedAt = obj.optString("lastClickedAt", "").takeIf { it.isNotBlank() && it != "null" },
                    platform = obj.optString("platform", "android").ifBlank { "android" }
                )
            }
            result
        } catch (_: Exception) {
            linkedMapOf()
        }
    }

    fun setPendingClickHistory(deltas: Map<String, PendingClickHistoryDelta>) {
        if (deltas.isEmpty()) {
            removeItem("pending_click_history")
            return
        }
        try {
            val rootObj = JSONObject()
            deltas.forEach { (key, d) ->
                val obj = JSONObject()
                obj.put("id", d.id.ifBlank { "unknown" })
                obj.put("title", d.title)
                obj.put("clicksDelta", d.clicksDelta.coerceAtLeast(0))
                val linksObj = JSONObject()
                d.linksDelta.forEach { (ln, cnt) ->
                    if (ln.isNotBlank() && cnt > 0) linksObj.put(ln, cnt)
                }
                obj.put("linksDelta", linksObj)
                obj.put("platform", d.platform.ifBlank { "android" })
                if (!d.lastClickedAt.isNullOrBlank()) {
                    obj.put("lastClickedAt", d.lastClickedAt)
                }
                rootObj.put(key, obj)
            }
            setItem("pending_click_history", rootObj.toString())
            setNeedsUserSync(true)
        } catch (_: Exception) {}
    }

    fun clearPendingClickHistory() {
        removeItem("pending_click_history")
    }

    fun clearAllPendingQueues() {
        removeItem("needs_user_sync")
        removeItem("pending_favorites_array")
        removeItem("pending_watch_later_array")
        removeItem("pending_watched_marks")
        removeItem("pending_orders_array")
        removeItem("pending_reviews_array")
        removeItem("pending_reported_links")
        removeItem("pending_movie_requests")
        removeItem("pending_user_updates")
        removeItem("pending_click_history")
    }

    // ==========================================
    // ANDROID FOREGROUND TIME ACCUMULATOR
    // Does NOT set needs_user_sync = true so app_open keeps its 10h throttle.
    // Cleared only after SyncUserDataManager finishes syncing.
    // ==========================================

    private val androidTimeLock = Any()

    fun getAccumulatedAndroidTimeSeconds(uid: String): Long {
        if (uid.isBlank()) return 0L
        synchronized(androidTimeLock) {
            return prefs.getLong("accumulated_android_time_seconds_$uid", 0L).coerceAtLeast(0L)
        }
    }

    fun addAccumulatedAndroidTimeSeconds(uid: String, deltaSeconds: Long) {
        if (uid.isBlank() || deltaSeconds <= 0L) return
        synchronized(androidTimeLock) {
            val key = "accumulated_android_time_seconds_$uid"
            val current = prefs.getLong(key, 0L).coerceAtLeast(0L)
            prefs.edit().putLong(key, current + deltaSeconds).apply()
        }
    }

    fun clearAccumulatedAndroidTimeSeconds(uid: String) {
        if (uid.isBlank()) return
        synchronized(androidTimeLock) {
            prefs.edit().remove("accumulated_android_time_seconds_$uid").apply()
        }
    }

    // ==========================================
    // PENDING FCM AUTO-REFRESH SCOPES
    // ==========================================

    fun markFcmDirty(scopes: Set<String>) {
        if (scopes.isEmpty()) return
        val editor = prefs.edit()
        if ("profile" in scopes) editor.putBoolean("fcm_dirty_profile", true)
        if ("notifications" in scopes) editor.putBoolean("fcm_dirty_notifications", true)
        if ("catalog" in scopes) editor.putBoolean("fcm_dirty_catalog", true)
        editor.apply()
    }

    fun getPendingFcmDirtyScopes(): Set<String> {
        val result = mutableSetOf<String>()
        if (prefs.getBoolean("fcm_dirty_profile", false)) result.add("profile")
        if (prefs.getBoolean("fcm_dirty_notifications", false)) result.add("notifications")
        if (prefs.getBoolean("fcm_dirty_catalog", false)) result.add("catalog")
        return result
    }

    fun hasPendingFcmDirtyScope(scope: String): Boolean {
        return prefs.getBoolean("fcm_dirty_$scope", false)
    }

    fun hasFcmRefreshPending(): Boolean {
        return prefs.getBoolean("fcm_dirty_profile", false) ||
                prefs.getBoolean("fcm_dirty_notifications", false) ||
                prefs.getBoolean("fcm_dirty_catalog", false)
    }

    fun clearFcmDirtyScopes(scopes: Set<String>) {
        if (scopes.isEmpty()) return
        val editor = prefs.edit()
        if ("profile" in scopes) editor.remove("fcm_dirty_profile")
        if ("notifications" in scopes) editor.remove("fcm_dirty_notifications")
        if ("catalog" in scopes) editor.remove("fcm_dirty_catalog")
        editor.apply()
    }

    // ==========================================
    // JSON SERIALIZATION HELPERS
    // ==========================================

    fun userProfileToJson(p: UserProfile): JSONObject {
        val json = JSONObject()
        json.put("uid", p.uid)
        json.put("email", p.email)
        json.put("displayName", p.displayName)
        json.put("photoURL", p.photoURL)
        json.put("role", p.role)
        json.put("status", p.status)
        if (p.expiryDate != null) json.put("expiryDate", p.expiryDate)
        json.put("phone", p.phone)
        json.put("city", p.city)
        json.put("dob", p.dateOfBirth)
        json.put("gender", p.gender)
        json.put("hasPassword", p.hasPassword)
        json.put("requirePasswordReset", p.requirePasswordReset)
        json.put("isGoogleUser", p.isGoogleUser)
        json.put("provider", p.provider)
        json.put("notification", p.notification)
        json.put("isFcmDisabled", p.isFcmDisabled)
        if (p.fcmToken != null) json.put("fcmToken", p.fcmToken)
        if (p.lastNotificationCheck != null) json.put("lastNotificationCheck", p.lastNotificationCheck)
        json.put("trialActivated", p.trialActivated)
        if (p.timeSpent > 0L) json.put("timeSpent", p.timeSpent)
        if (p.android_timeSpent > 0L) json.put("android_timeSpent", p.android_timeSpent)
        p.device?.let { dev ->
            val devObj = JSONObject()
            dev.web?.let { w ->
                devObj.put("web", JSONObject().apply {
                    put("osVersion", w.osVersion)
                    put("deviceName", w.deviceName)
                    put("model", w.model)
                    put("osName", w.osName)
                    put("osType", w.osType)
                    put("ram", w.ram)
                    put("rom", w.rom)
                })
            }
            dev.android?.let { a ->
                devObj.put("android", JSONObject().apply {
                    put("androidVersion", a.androidVersion)
                    put("deviceName", a.deviceName)
                    put("model", a.model)
                    put("osName", a.osName)
                    put("ram", a.ram)
                    put("rom", a.rom)
                })
            }
            if (!dev.os.isNullOrBlank()) devObj.put("os", dev.os)
            if (!dev.model.isNullOrBlank()) devObj.put("model", dev.model)
            if (!dev.type.isNullOrBlank()) devObj.put("type", dev.type)
            if (devObj.length() > 0) json.put("device", devObj)
        }
        json.put("conshare", p.conshare)
        json.put("android", p.android)
        p.playSub?.takeIf { it.isNotEmpty() }?.let { ps ->
            val psObj = JSONObject()
            ps.forEach { (k, v) -> if (v != null) psObj.put(k, v) }
            if (psObj.length() > 0) json.put("playSub", psObj)
        }

        // String lists
        val favArr = JSONArray(); p.favorites.forEach { favArr.put(it) }; json.put("favorites", favArr)
        val wlArr = JSONArray(); p.watchLater.forEach { wlArr.put(it) }; json.put("watchLater", wlArr)
        val wArr = JSONArray(); p.watched.forEach { wArr.put(it) }; json.put("watched", wArr)
        val acArr = JSONArray(); p.assignedContent.forEach { acArr.put(it) }; json.put("assignedContent", acArr)
        val usArr = JSONArray(); p.upcomingSubscriptions.forEach { usArr.put(it) }; json.put("upcomingSubscriptions", usArr)

        // Notification preferences
        if (p.notificationPreferences != null) {
            json.put("notificationPreferences", JSONObject(p.notificationPreferences))
        }

        // Movie Requests
        val mrArr = JSONArray()
        p.movieRequests.forEach { mr ->
            val o = JSONObject()
            o.put("id", mr.id)
            o.put("title", mr.title)
            o.put("type", mr.type)
            if (mr.year != null) o.put("year", mr.year)
            o.put("status", mr.status)
            o.put("createdAt", mr.createdAt)
            if (mr.contentId != null) o.put("contentId", mr.contentId)
            mrArr.put(o)
        }
        json.put("movieRequests", mrArr)

        // Reported Links
        val rlArr = JSONArray()
        p.reported_links.forEach { rl ->
            val o = JSONObject()
            if (rl.id.isNotBlank()) o.put("id", rl.id)
            val clid = rl.clid.ifBlank {
                ClickHistoryUtils.formatReportedLinkClid(
                    contentId = rl.contentId,
                    linkName = rl.linkName.orEmpty().ifBlank { "Link" }
                )
            }
            o.put("clid", clid)
            if (rl.userId.isNotBlank()) o.put("userId", rl.userId)
            if (rl.userName.isNotBlank()) o.put("userName", rl.userName)
            if (rl.contentId.isNotBlank()) o.put("contentId", rl.contentId)
            if (rl.contentTitle.isNotBlank()) o.put("contentTitle", rl.contentTitle)
            if (rl.contentType.isNotBlank()) o.put("contentType", rl.contentType)
            if (rl.linkId.isNotBlank()) o.put("linkId", rl.linkId)
            if (!rl.linkName.isNullOrBlank()) o.put("linkName", rl.linkName)
            if (!rl.linkUrl.isNullOrBlank()) o.put("linkUrl", rl.linkUrl)
            val st = rl.status.trim().lowercase().ifBlank { "pending" }
            val plat = ClickHistoryUtils.normalizeReportPlatform(rl.platform, "a")
            val c = rl.createdAt.trim()
            val u = rl.updatedAt.trim().ifBlank { c }
            o.put("status", st)
            o.put("platform", plat)
            if (c.isNotBlank()) {
                o.put("createdAt", c)
                o.put("C", c)
            }
            if (u.isNotBlank()) {
                o.put("updatedAt", u)
                o.put("U", u)
            }
            o.put("sp", "$st:$plat")
            rlArr.put(o)
        }
        json.put("reported_links", rlArr)

        // Orders (minimal keys; keep compressed screenshot only while pending)
        val oArr = JSONArray()
        p.orders.forEach { ord ->
            val o = JSONObject()
            o.put("id", ord.id)
            o.put("amt", ord.amount)
            o.put("type", ord.type)
            o.put("status", ord.status)
            o.put("cat", ord.createdAt)
            if (ord.type == "membership" || ord.months != 1) o.put("m", ord.months)
            if (ord.planName.isNotBlank()) o.put("plan", ord.planName)
            if (ord.planRole.isNotBlank()) o.put("role", ord.planRole)
            if (ord.trxId.isNotBlank()) o.put("trx", ord.trxId)
            if (ord.accountTitle.isNotBlank()) o.put("acc", ord.accountTitle)
            if (ord.accountNumberLast4.isNotBlank()) o.put("acc4", ord.accountNumberLast4)
            if (ord.paymentDateTime.isNotBlank()) o.put("dt", ord.paymentDateTime)
            if (ord.senderBank.isNotBlank()) o.put("bank", ord.senderBank)
            if (ord.status == "pending") {
                if (ord.scrnsht == "yes" || !ord.paymentScreenshotUrl.isNullOrBlank()) {
                    o.put("scrnsht", "yes")
                }
                if (!ord.paymentScreenshotUrl.isNullOrBlank()) {
                    o.put("ps", ord.paymentScreenshotUrl)
                }
            }

            if (ord.items.isNotEmpty()) {
                val itmArr = JSONArray()
                ord.items.forEach { itm ->
                    val io = JSONObject()
                    io.put("id", itm.contentId)
                    io.put("title", itm.title)
                    io.put("type", itm.type)
                    if (itm.seasonNumber != null) io.put("seasonNumber", itm.seasonNumber)
                    if (itm.seasonId != null) io.put("seasonId", itm.seasonId)
                    io.put("price", itm.price)
                    itmArr.put(io)
                }
                o.put("items", itmArr)
            }
            oArr.put(o)
        }
        json.put("orders", oArr)

        // Click History
        val chArr = JSONArray()
        p.clickHistory.take(ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS).forEach { ch ->
            val co = JSONObject()
            co.put("id", ch.id.ifBlank { "unknown" })
            co.put("title", ch.title.ifBlank { "Unknown" })
            co.put("label", ch.label.ifBlank { ClickHistoryUtils.formatClickHistoryLabel(ch.title, ch.clicks, ch.links) })
            co.put("clicks", ch.clicks.coerceAtLeast(1))
            val linksObj = JSONObject()
            ch.links.forEach { (ln, cnt) ->
                if (ln.isNotBlank() && cnt > 0) linksObj.put(ln, cnt)
            }
            co.put("links", linksObj)
            co.put("platform", ch.platform.ifBlank { "android" })
            if (!ch.lastClickedAt.isNullOrBlank()) co.put("lastClickedAt", ch.lastClickedAt)
            chArr.put(co)
        }
        json.put("clickHistory", chArr)

        return json
    }

    fun userProfileFromJson(obj: JSONObject): UserProfile {
        fun optStringList(key: String): List<String> {
            val arr = obj.optJSONArray(key) ?: return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotEmpty()) list.add(s)
            }
            return list
        }

        fun jsonObjToKotlinMap(source: JSONObject): Map<String, Any> {
            val out = mutableMapOf<String, Any>()
            val kIter = source.keys()
            while (kIter.hasNext()) {
                val key = kIter.next()
                val value = source.get(key)
                out[key] = when (value) {
                    is JSONObject -> jsonObjToKotlinMap(value)
                    JSONObject.NULL -> ""
                    else -> value
                }
            }
            return out
        }

        val notifPrefsMap = mutableMapOf<String, Any>()
        val npObj = obj.optJSONObject("notificationPreferences")
        if (npObj != null) {
            notifPrefsMap.putAll(jsonObjToKotlinMap(npObj))
            (notifPrefsMap["androidChannels"] as? Map<*, *>)?.let { acMap ->
                syncAndroidChannelPrefsFromMap(acMap)
            }
        }

        val mrList = mutableListOf<MovieRequestRecord>()
        val mrArr = obj.optJSONArray("movieRequests")
        if (mrArr != null) {
            for (i in 0 until mrArr.length()) {
                val o = mrArr.getJSONObject(i)
                mrList.add(
                    MovieRequestRecord(
                        id = o.optString("id", ""),
                        title = o.optString("title", ""),
                        type = o.optString("type", "movie"),
                        year = if (o.has("year") && !o.isNull("year")) o.optString("year") else null,
                        status = o.optString("status", "pending"),
                        createdAt = o.optString("createdAt", ""),
                        contentId = if (o.has("contentId") && !o.isNull("contentId")) o.optString("contentId") else null
                    )
                )
            }
        }

        val rlList = mutableListOf<ReportedLinkRecord>()
        val rlArr = obj.optJSONArray("reported_links")
        if (rlArr != null) {
            for (i in 0 until rlArr.length()) {
                val parsed = ClickHistoryUtils.parseReportedLinkEntry(rlArr.opt(i), fallbackPlatform = "a")
                if (parsed != null) rlList.add(parsed)
            }
        }

        val ordList = mutableListOf<OrderRecord>()
        val ordArr = obj.optJSONArray("orders")
        if (ordArr != null) {
            for (i in 0 until ordArr.length()) {
                val o = ordArr.getJSONObject(i)
                val itmList = mutableListOf<OrderItemRecord>()
                val itmArr = o.optJSONArray("items")
                if (itmArr != null) {
                    for (j in 0 until itmArr.length()) {
                        val io = itmArr.getJSONObject(j)
                        itmList.add(
                            OrderItemRecord(
                                contentId = io.optString("id", "").ifBlank { io.optString("contentId", "") },
                                title = io.optString("title", ""),
                                type = io.optString("type", "movie"),
                                seasonNumber = if (io.has("seasonNumber") && !io.isNull("seasonNumber")) io.optInt("seasonNumber") else null,
                                seasonId = if (io.has("seasonId") && !io.isNull("seasonId")) io.optString("seasonId") else null,
                                price = io.optInt("price", 50)
                            )
                        )
                    }
                }

                val ordStatus = o.optString("st", "").ifBlank { o.optString("status", "pending") }
                val rawPs = when {
                    o.has("ps") && !o.isNull("ps") -> o.optString("ps")
                    o.has("paymentScreenshotUrl") && !o.isNull("paymentScreenshotUrl") -> o.optString("paymentScreenshotUrl")
                    else -> null
                }
                val hasScrnsht = ordStatus == "pending" && (
                    o.optString("scrnsht", "") == "yes" || !rawPs.isNullOrBlank()
                )

                ordList.add(
                    OrderRecord(
                        id = o.optString("id", ""),
                        userId = o.optString("userId", obj.optString("uid", "")),
                        userName = o.optString("userName", ""),
                        userEmail = o.optString("userEmail", ""),
                        userRole = o.optString("userRole", "user"),
                        phone = o.optString("phone", ""),
                        type = o.optString("type", "membership"),
                        planRole = o.optString("role", "").ifBlank { o.optString("planRole", "vip") },
                        amount = if (o.has("amnt")) o.optInt("amnt", 0) else if (o.has("amt")) o.optInt("amt", 0) else o.optInt("amount", 0),
                        months = if (o.has("m")) o.optInt("m", 1) else o.optInt("months", 1),
                        planName = o.optString("plan", "").ifBlank { o.optString("planName", "") },
                        status = ordStatus,
                        trxId = o.optString("trx", "").ifBlank { o.optString("trxId", "") },
                        accountTitle = o.optString("acc", "").ifBlank { o.optString("accountTitle", "") },
                        accountNumberLast4 = o.optString("acc4", "").ifBlank { o.optString("accountNumberLast4", "") },
                        paymentDateTime = o.optString("dt", "").ifBlank { o.optString("paymentDateTime", "") },
                        paymentScreenshotUrl = if (ordStatus == "pending") rawPs else null,
                        senderBank = o.optString("bank", "").ifBlank { o.optString("senderBank", "") },
                        paymentMethodId = if (o.has("paymentMethodId") && !o.isNull("paymentMethodId")) o.optString("paymentMethodId") else null,
                        paymentMethodName = o.optString("paymentMethodName", ""),
                        scrnsht = if (hasScrnsht) "yes" else "no",
                        items = itmList,
                        createdAt = o.optString("cr", "").ifBlank { o.optString("cat", "").ifBlank { o.optString("createdAt", "") } }
                    )
                )
            }
        }

        val chList = mutableListOf<ClickHistoryEntry>()
        val chArr = obj.optJSONArray("clickHistory")
        if (chArr != null) {
            for (i in 0 until chArr.length()) {
                val parsed = ClickHistoryUtils.parseClickHistoryEntry(chArr.opt(i))
                if (parsed != null) chList.add(parsed)
            }
        }

        val deviceObj = obj.optJSONObject("device")?.let { d ->
            val w = d.optJSONObject("web")?.let { wo ->
                WebDeviceInfo(
                    osVersion = wo.optString("osVersion", "Unknown"),
                    deviceName = wo.optString("deviceName", "Unknown"),
                    model = wo.optString("model", "Unknown"),
                    osName = wo.optString("osName", "Unknown"),
                    osType = wo.optString("osType", "desktop"),
                    ram = wo.optString("ram", "Unknown"),
                    rom = wo.optString("rom", "Unknown")
                )
            }
            val a = d.optJSONObject("android")?.let { ao ->
                AndroidDeviceInfo(
                    androidVersion = ao.optString("androidVersion", "Unknown"),
                    deviceName = ao.optString("deviceName", "Unknown"),
                    model = ao.optString("model", "Unknown"),
                    osName = ao.optString("osName", "Android"),
                    ram = ao.optString("ram", "Unknown"),
                    rom = ao.optString("rom", "Unknown")
                )
            }
            val legOs = d.optString("os", "").ifBlank { null }
            val legModel = d.optString("model", "").ifBlank { null }
            val legType = d.optString("type", "").ifBlank { null }
            if (w != null || a != null || legOs != null || legModel != null || legType != null) {
                UserDeviceMap(web = w, android = a, os = legOs, model = legModel, type = legType)
            } else {
                null
            }
        }

        val playSubMap = obj.optJSONObject("playSub")?.let { psObj ->
            jsonObjToKotlinMap(psObj).takeIf { it.isNotEmpty() }
        }

        return UserProfile(
            uid = obj.optString("uid", ""),
            email = obj.optString("email", ""),
            displayName = obj.optString("displayName", ""),
            photoURL = obj.optString("photoURL", obj.optString("photoUrl", "")),
            role = obj.optString("role", "user"),
            status = obj.optString("status", "pending").ifBlank { "pending" },
            expiryDate = if (obj.has("expiryDate") && !obj.isNull("expiryDate")) obj.optString("expiryDate") else null,
            assignedContent = optStringList("assignedContent"),
            favorites = optStringList("favorites"),
            watchLater = optStringList("watchLater"),
            watched = optStringList("watched"),
            upcomingSubscriptions = optStringList("upcomingSubscriptions"),
            trialActivated = obj.optBoolean("trialActivated", false),
            phone = obj.optString("phone", ""),
            city = obj.optString("city", ""),
            dateOfBirth = obj.optString("dob", obj.optString("dateOfBirth", obj.optString("birthday", ""))),
            gender = obj.optString("gender", ""),
            hasPassword = obj.optBoolean("hasPassword", false),
            requirePasswordReset = obj.optBoolean("requirePasswordReset", false),
            isGoogleUser = obj.optBoolean("isGoogleUser", false),
            provider = obj.optString("provider", ""),
            notification = obj.optString("notification", "yes"),
            isFcmDisabled = obj.optBoolean("isFcmDisabled", false),
            fcmToken = if (obj.has("fcmToken") && !obj.isNull("fcmToken")) obj.optString("fcmToken") else null,
            lastNotificationCheck = if (obj.has("lastNotificationCheck") && !obj.isNull("lastNotificationCheck")) obj.optString("lastNotificationCheck") else null,
            notificationPreferences = if (notifPrefsMap.isNotEmpty()) notifPrefsMap else null,
            movieRequests = mrList,
            reported_links = rlList,
            orders = ordList,
            clickHistory = chList,
            timeSpent = obj.optLong("timeSpent", 0L),
            android_timeSpent = obj.optLong("android_timeSpent", 0L),
            device = deviceObj,
            conshare = obj.optBoolean("conshare", false),
            android = obj.optBoolean("android", true),
            playSub = playSubMap
        )
    }

    fun inAppNotificationToJson(n: InAppNotification): JSONObject {
        val o = JSONObject()
        o.put("id", n.id)
        o.put("title", n.title)
        o.put("body", n.body)
        o.put("type", n.type)
        if (n.contentId != null) o.put("contentId", n.contentId)
        if (n.posterUrl != null) o.put("posterUrl", n.posterUrl)
        if (n.buttonUrl != null) o.put("buttonUrl", n.buttonUrl)
        if (n.buttonLabel != null) o.put("buttonLabel", n.buttonLabel)
        if (n.targetAudience != null) o.put("targetAudience", n.targetAudience)
        if (n.targetUserId != null) o.put("targetUserId", n.targetUserId)
        if (n.targetUserIds.isNotEmpty()) {
            val arr = JSONArray()
            n.targetUserIds.forEach { arr.put(it) }
            o.put("targetUserIds", arr)
        }
        o.put("createdAt", n.createdAt)
        return o
    }

    fun inAppNotificationFromJson(o: JSONObject): InAppNotification {
        val targetIds = mutableListOf<String>()
        val idsArr = o.optJSONArray("targetUserIds")
        if (idsArr != null) {
            for (i in 0 until idsArr.length()) {
                val idStr = idsArr.optString(i, "")
                if (idStr.isNotBlank()) targetIds.add(idStr)
            }
        }
        return InAppNotification(
            id = o.optString("id", ""),
            title = o.optString("title", ""),
            body = o.optString("body", ""),
            type = o.optString("type", "movie"),
            contentId = if (o.has("contentId") && !o.isNull("contentId")) o.optString("contentId") else null,
            posterUrl = if (o.has("posterUrl") && !o.isNull("posterUrl")) o.optString("posterUrl") else null,
            buttonUrl = if (o.has("buttonUrl") && !o.isNull("buttonUrl")) o.optString("buttonUrl") else null,
            buttonLabel = if (o.has("buttonLabel") && !o.isNull("buttonLabel")) o.optString("buttonLabel") else null,
            targetAudience = if (o.has("targetAudience") && !o.isNull("targetAudience")) o.optString("targetAudience") else null,
            targetUserId = if (o.has("targetUserId") && !o.isNull("targetUserId")) o.optString("targetUserId") else null,
            targetUserIds = targetIds,
            createdAt = o.optString("createdAt", "")
        )
    }

    fun getCartItems(): List<OrderItemRecord> {
        val raw = prefs.getString("cart", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<OrderItemRecord>()
            for (i in 0 until arr.length()) {
                val io = arr.optJSONObject(i) ?: continue
                result.add(
                    OrderItemRecord(
                        contentId = io.optString("contentId", "").ifBlank { io.optString("id", "") },
                        title = io.optString("title", ""),
                        type = io.optString("type", "movie"),
                        seasonNumber = if (io.has("seasonNumber") && !io.isNull("seasonNumber")) io.optInt("seasonNumber") else null,
                        seasonId = if (io.has("seasonId") && !io.isNull("seasonId")) io.optString("seasonId") else null,
                        price = io.optInt("price", 50)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCartItems(items: List<OrderItemRecord>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                val io = JSONObject()
                io.put("contentId", item.contentId)
                io.put("title", item.title)
                io.put("type", item.type)
                if (item.seasonNumber != null) io.put("seasonNumber", item.seasonNumber)
                if (item.seasonId != null) io.put("seasonId", item.seasonId)
                io.put("price", item.price)
                arr.put(io)
            }
            prefs.edit().putString("cart", arr.toString()).apply()
        } catch (_: Exception) {}
    }
}
