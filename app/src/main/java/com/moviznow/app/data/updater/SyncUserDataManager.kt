package com.moviznow.app.data.updater

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.data.util.AndroidTimeTracker
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.ClickHistoryUtils
import com.moviznow.app.data.util.DeviceInfoUtils
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.data.util.UsersUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object SyncUserDataManager {

    private val ADMIN_PROTECTED_FIELDS = setOf(
        "role",
        "status",
        "expiryDate",
        "permissions",
        "isUserManager",
        "managedBy",
        "assignedContent",
        "trialActivated",
        "conshare",
        "previousStatus",
        "exN",
        "expiryNoticeSent",
        "expiryNoticeSentDate",
        "lastExpiryNoticeFor",
        "lastExpiryNoticeSentAt",
        "createdAt",
        "isAdmin",
        "isOwner",
        "approvedBy",
        "approvedAt",
        "suspendedReason",
        "requirePasswordReset",
        "welcomeEmailSent"
    )

    private val RESOLVED_ORDER_STATUSES = setOf("approved", "declined", "rejected", "cancelled")
    private val RESOLVED_REPORT_STATUSES = setOf("resolved", "fixed", "declined", "rejected")
    private val RESOLVED_REQUEST_STATUSES = setOf("approved", "added", "completed", "declined", "rejected")

    @Volatile
    var lastSyncException: Exception? = null
        private set

    private fun mergeOrdersWithServer(
        serverOrdersRaw: List<Map<String, Any>>,
        pendingOrdersRaw: List<Map<String, Any>>
    ): List<Map<String, Any>> {
        val orderMap = linkedMapOf<String, Map<String, Any>>()
        serverOrdersRaw.forEach { raw ->
            val minimal = FirestoreRepository.toMinimalOrderMapFromRaw(raw)
            val id = (minimal["id"] as? String).orEmpty()
            if (id.isNotBlank()) {
                orderMap[id] = minimal
            }
        }
        pendingOrdersRaw.forEach { raw ->
            val minimal = FirestoreRepository.toMinimalOrderMapFromRaw(raw)
            val id = (minimal["id"] as? String).orEmpty()
            if (id.isBlank()) return@forEach
            val existing = orderMap[id]
            if (existing != null) {
                val existingSt = ((existing["st"] ?: existing["status"]) as? String).orEmpty().trim().lowercase()
                val incomingSt = ((minimal["st"] ?: minimal["status"]) as? String).orEmpty().trim().lowercase()
                if (existingSt in RESOLVED_ORDER_STATUSES && incomingSt !in RESOLVED_ORDER_STATUSES) {
                    return@forEach
                }
                if (incomingSt == "cancelled") {
                    orderMap[id] = minimal
                }
            } else {
                orderMap[id] = minimal
            }
        }
        return orderMap.values.toList()
    }

    private fun mergeReportedLinksWithServer(
        serverReports: List<Map<String, Any>>,
        pendingReports: List<Map<String, Any>>
    ): List<Map<String, Any>> {
        return ClickHistoryUtils.mergeReportedLinksWithServer(
            serverRaw = serverReports,
            pendingRaw = pendingReports,
            defaultPlatform = "a"
        )
    }

    private fun requestKey(m: Map<*, *>): String {
        val id = m["id"]?.toString()?.trim().orEmpty()
        if (id.isNotBlank()) return id
        val title = m["title"]?.toString()?.trim()?.lowercase().orEmpty()
        val type = m["type"]?.toString()?.trim()?.lowercase()?.ifBlank { "movie" } ?: "movie"
        return "$title|$type"
    }

    private fun mergeMovieRequestsWithServer(
        serverRequests: List<Map<String, Any>>,
        pendingRequests: List<Map<String, Any>>
    ): List<Map<String, Any>> {
        val map = linkedMapOf<String, Map<String, Any>>()
        serverRequests.forEach { r ->
            val k = requestKey(r)
            if (k.isNotBlank()) map[k] = r
        }
        pendingRequests.forEach { p ->
            val k = requestKey(p)
            if (k.isBlank()) return@forEach
            val existing = map[k]
            if (existing != null) {
                val existingSt = existing["status"]?.toString()?.trim()?.lowercase().orEmpty()
                if (existingSt in RESOLVED_REQUEST_STATUSES) {
                    return@forEach
                }
            } else {
                map[k] = p
            }
        }
        return map.values.toList()
    }

    private fun canonicalizeValue(v: Any?): Any? = when (v) {
        null -> null
        is Byte, is Short, is Int, is Long -> (v as Number).toLong()
        is Float, is Double -> {
            val d = (v as Number).toDouble()
            if (d % 1.0 == 0.0) d.toLong() else d
        }
        is Map<*, *> -> v.entries
            .filter { it.key != null && it.value != null }
            .sortedBy { it.key.toString() }
            .associate { it.key.toString() to canonicalizeValue(it.value) }
        is List<*> -> v.map { canonicalizeValue(it) }
        else -> v
    }

    private fun areServerValuesEqual(a: Any?, b: Any?): Boolean {
        return canonicalizeValue(a) == canonicalizeValue(b)
    }

    suspend fun executeSyncUserData(
        context: Context,
        currentUserUid: String,
        currentProfile: UserProfile?,
        reason: String = "manual",
        saveUnifiedTimestamps: Boolean = true,
        preloadedServerData: Map<String, Any>? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (currentUserUid.isBlank()) return@withContext false
        lastSyncException = null

        val app = context.applicationContext as? com.moviznow.app.MovizNowApp
        val safeStorage = SafeStorage.getInstance(context)
        val firestore = try {
            FirebaseFirestore.getInstance(FirebaseApp.getInstance(), "moviznow-app")
        } catch (e: Exception) {
            FirebaseFirestore.getInstance()
        }

        val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
        val userRef = firestore.collection("users").document(currentUserUid)

        AndroidTimeTracker.flushActiveSession(context, currentUserUid)

        val pendingFavs = safeStorage.getPendingFavorites()
        val pendingWatchLater = safeStorage.getPendingWatchLater()
        val pendingWatched = safeStorage.getPendingWatched()
        val pendingOrders = safeStorage.getPendingOrders()
        val pendingReviews = safeStorage.getPendingReviews()
        val pendingReported = safeStorage.getPendingReportedLinks()
        val pendingRequests = safeStorage.getPendingMovieRequests()
        val pendingUserUpdates = safeStorage.getPendingUserUpdates(currentUserUid)
        val pendingClickDeltas = safeStorage.getPendingClickHistory()
        val isTimeExemptUser = currentProfile?.isGuest == true ||
            currentProfile?.role.equals("owner", ignoreCase = true)
        val accAndroidSecs = if (isTimeExemptUser) 0L else safeStorage.getAccumulatedAndroidTimeSeconds(currentUserUid)

        val actualSyncReasons = setOf(
            "manual",
            "10_hour_sync",
            "auto_10h",
            "order_confirmed",
            "review_made",
            "settings_changed",
            "report_link",
            "login",
            "logout",
            "password_set",
            "phone_updated",
            "referral_reward",
            "push_sync",
            "event_trigger"
        )
        val isActualSyncReason = reason.trim().lowercase() in actualSyncReasons

        // Accumulated Android time alone NEVER triggers a Firestore sync on passive checks
        val hasRealPendingChanges = pendingFavs != null ||
            pendingWatchLater != null ||
            pendingWatched != null ||
            !pendingOrders.isNullOrEmpty() ||
            !pendingReviews.isNullOrEmpty() ||
            !pendingReported.isNullOrEmpty() ||
            !pendingRequests.isNullOrEmpty() ||
            !pendingUserUpdates.isNullOrEmpty() ||
            pendingClickDeltas.isNotEmpty() ||
            safeStorage.needsUserSync()
        val needsAndroidFlag = safeStorage.getItem("android_flag_synced_$currentUserUid") != "true"
        val pendingAndroidTime = (pendingUserUpdates?.get("android_timeSpent") as? Number)?.toLong() ?: 0L
        val shouldIncludeAndroidTime = !isTimeExemptUser &&
            (accAndroidSecs > 0L || pendingAndroidTime > 0L) &&
            (hasRealPendingChanges || isActualSyncReason)

        val shouldRunSync = hasRealPendingChanges || needsAndroidFlag || isActualSyncReason

        if (shouldRunSync) {
            // Verify FirebaseAuth session before writing to Firestore (except legacy synthetic user_ IDs)
            val authUser = try {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
            } catch (_: Exception) {
                null
            }
            if (authUser == null && !currentUserUid.startsWith("user_")) {
                val authErr = SecurityException("Sign in required")
                lastSyncException = authErr
                safeStorage.setNeedsUserSync(true)
                return@withContext false
            }

            // Reuse recently fetched authoritative server map when available to avoid duplicate get(SERVER) read
            var serverData: Map<String, Any>? = preloadedServerData
                ?: app?.firestoreRepository?.getRecentServerUserMap(currentUserUid)
            var freshServerProfile: UserProfile? = null

            if (serverData != null) {
                val serverStatus = (serverData["status"] as? String)?.trim()?.lowercase().orEmpty()
                if (serverStatus == "deleted") {
                    lastSyncException = SecurityException("Account has been deleted or deactivated")
                    return@withContext false
                }
                freshServerProfile = UsersUtils.normalizeUserStatusAndExpiry(
                    FirestoreRepository.parseUserProfileFromData(currentUserUid, serverData)
                )
            } else {
                try {
                    val serverSnap = userRef.get(Source.SERVER).await()
                    if (!serverSnap.exists()) {
                        if (!currentUserUid.startsWith("user_")) {
                            lastSyncException = SecurityException("Account not found or deleted")
                            return@withContext false
                        }
                    } else {
                        serverData = serverSnap.data ?: emptyMap()
                        val serverStatus = (serverData["status"] as? String)?.trim()?.lowercase().orEmpty()
                        if (serverStatus == "deleted") {
                            lastSyncException = SecurityException("Account has been deleted or deactivated")
                            return@withContext false
                        }
                        app?.firestoreRepository?.updateLastFetchedServerMap(currentUserUid, serverData)
                        freshServerProfile = UsersUtils.normalizeUserStatusAndExpiry(
                            FirestoreRepository.parseUserProfileFromData(currentUserUid, serverData)
                        )
                    }
                } catch (refreshErr: Exception) {
                    refreshErr.printStackTrace()
                    lastSyncException = refreshErr
                    safeStorage.setNeedsUserSync(true)
                    return@withContext false
                }
            }

            val updatesToPush = mutableMapOf<String, Any>()

            if (pendingFavs != null) updatesToPush["favorites"] = pendingFavs
            if (pendingWatchLater != null) updatesToPush["watchLater"] = pendingWatchLater
            if (pendingWatched != null) updatesToPush["watched"] = pendingWatched.take(50)
            if (pendingOrders != null && pendingOrders.isNotEmpty()) {
                val serverOrdersRaw = (serverData?.get("orders") as? List<*>)
                    ?.mapNotNull { item ->
                        (item as? Map<*, *>)?.entries
                            ?.mapNotNull { (k, v) -> if (k != null && v != null) k.toString() to v else null }
                            ?.toMap()
                    } ?: (currentProfile?.orders?.map { FirestoreRepository.toMinimalOrderMap(it) } ?: emptyList())
                updatesToPush["orders"] = mergeOrdersWithServer(serverOrdersRaw, pendingOrders)
            }
            if (pendingReviews != null && pendingReviews.isNotEmpty()) {
                updatesToPush["pendingReviews"] = pendingReviews
            }
            if (pendingReported != null && pendingReported.isNotEmpty()) {
                val serverReportsRaw = (serverData?.get("reported_links") as? List<*>)
                    ?.mapNotNull { item ->
                        (item as? Map<*, *>)?.entries
                            ?.mapNotNull { (k, v) -> if (k != null && v != null) k.toString() to v else null }
                            ?.toMap()
                    } ?: emptyList()
                val pendingReportsRaw = pendingReported.map { r ->
                    ClickHistoryUtils.toFirestoreReportedLink(r, fallbackPlatform = "a")
                }
                updatesToPush["reported_links"] = mergeReportedLinksWithServer(serverReportsRaw, pendingReportsRaw)
            }
            if (pendingRequests != null && pendingRequests.isNotEmpty()) {
                val serverRequestsRaw = (serverData?.get("movieRequests") as? List<*>)
                    ?.mapNotNull { item ->
                        (item as? Map<*, *>)?.entries
                            ?.mapNotNull { (k, v) -> if (k != null && v != null) k.toString() to v else null }
                            ?.toMap()
                    } ?: emptyList()
                val pendingRequestsRaw = pendingRequests.map { req ->
                    buildMap<String, Any> {
                        put("id", req.id)
                        put("title", req.title)
                        put("year", req.year ?: "")
                        put("type", req.type)
                        put("status", req.status)
                        if (req.createdAt.isNotBlank()) put("createdAt", req.createdAt)
                    }
                }
                updatesToPush["movieRequests"] = mergeMovieRequestsWithServer(serverRequestsRaw, pendingRequestsRaw)
            }
            if (pendingUserUpdates != null) {
                pendingUserUpdates.forEach { (k, v) ->
                    if (k !in ADMIN_PROTECTED_FIELDS && v != null) {
                        when (k) {
                            "timeSpent" -> {
                                val serverTime = (serverData?.get("timeSpent") as? Number)?.toLong() ?: 0L
                                val localTime = (v as? Number)?.toLong() ?: 0L
                                updatesToPush["timeSpent"] = maxOf(serverTime, localTime)
                            }
                            "android_timeSpent" -> {
                                // Merged below alongside accumulated Android foreground seconds
                            }
                            "np" -> {
                                @Suppress("UNCHECKED_CAST")
                                val rawNp = v as? Map<String, Any>
                                if (rawNp != null) {
                                    updatesToPush["np"] = rawNp
                                    updatesToPush["notificationPreferences"] = com.google.firebase.firestore.FieldValue.delete()
                                    updatesToPush["notification"] = com.google.firebase.firestore.FieldValue.delete()
                                    updatesToPush["isFcmDisabled"] = com.google.firebase.firestore.FieldValue.delete()
                                }
                            }
                            "notificationPreferences" -> {
                                @Suppress("UNCHECKED_CAST")
                                val rawMap = v as? Map<String, Any>
                                if (rawMap != null) {
                                    updatesToPush["np"] = FirestoreRepository.prefsToCompactNp(rawMap)
                                    updatesToPush["notificationPreferences"] = com.google.firebase.firestore.FieldValue.delete()
                                    updatesToPush["notification"] = com.google.firebase.firestore.FieldValue.delete()
                                    updatesToPush["isFcmDisabled"] = com.google.firebase.firestore.FieldValue.delete()
                                }
                            }
                            "notification", "isFcmDisabled", "fcmToken", "webFcmToken", "androidFcmToken", "lastSyncTime" -> {
                                // Legacy fields are not written back to users/{uid}
                            }
                            "phone" -> {
                                val serverPhone = (serverData?.get("phone") as? String)?.trim().orEmpty()
                                val pendingPhoneStr = v.toString().trim()
                                if (serverData != null && serverPhone.isBlank()) {
                                    // Server phone was deleted or is missing; never silently restore unverified phone.
                                    // Store as prefill so the user still completes WhatsApp OTP verification.
                                    if (pendingPhoneStr.isNotBlank()) {
                                        safeStorage.setPrefillPhone(currentUserUid, pendingPhoneStr)
                                    }
                                } else if (pendingPhoneStr.isNotBlank()) {
                                    updatesToPush[k] = pendingPhoneStr
                                }
                            }
                            else -> updatesToPush[k] = v
                        }
                    }
                }
            }
            if (shouldIncludeAndroidTime) {
                val serverAndroidTime = (serverData?.get("android_timeSpent") as? Number)?.toLong() ?: 0L
                val cachedAndroidTime = currentProfile?.android_timeSpent ?: 0L
                val nextAndroidTime = maxOf(serverAndroidTime, cachedAndroidTime, pendingAndroidTime) + accAndroidSecs
                if (nextAndroidTime > serverAndroidTime) {
                    updatesToPush["android_timeSpent"] = nextAndroidTime
                }
            }
            if (pendingClickDeltas.isNotEmpty()) {
                val serverClickRaw = (serverData?.get("clickHistory") as? List<*>) ?: emptyList<Any?>()
                val mergedClickHistory = ClickHistoryUtils.mergeClickHistoryWithServer(
                    serverHistory = serverClickRaw,
                    localHistory = currentProfile?.clickHistory.orEmpty(),
                    pendingDeltas = pendingClickDeltas,
                    maxItems = ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS
                )
                updatesToPush["clickHistory"] = ClickHistoryUtils.toFirestoreList(mergedClickHistory)
            }

            if (serverData == null || (serverData["android"] as? Boolean) != true) {
                updatesToPush["android"] = true
            }

            val currentAndroidDevice = DeviceInfoUtils.getAndroidDeviceInfo(context)
            val serverDeviceRaw = serverData?.get("device")
            val needsAndroidDeviceUpdate = serverDeviceRaw == null ||
                DeviceInfoUtils.hasAndroidDeviceChanged(serverDeviceRaw, currentAndroidDevice) ||
                DeviceInfoUtils.hasLegacyFlatDeviceKeys(serverDeviceRaw)
            if (needsAndroidDeviceUpdate) {
                updatesToPush["device"] = DeviceInfoUtils.buildAndroidDeviceFirestorePayload(
                    serverDeviceRaw = serverDeviceRaw,
                    current = currentAndroidDevice
                )
            }

            // Strip protected admin fields defensively before diffing
            ADMIN_PROTECTED_FIELDS.forEach { updatesToPush.remove(it) }

            // Diff against serverData so identical values never incur an unnecessary Firestore write
            if (serverData != null) {
                val iter = updatesToPush.entries.iterator()
                while (iter.hasNext()) {
                    val (key, incomingVal) = iter.next()
                    if (key == "device") {
                        if (!needsAndroidDeviceUpdate) {
                            iter.remove()
                        }
                        continue
                    }
                    if (incomingVal is FieldValue) {
                        if (!serverData.containsKey(key)) {
                            iter.remove()
                        }
                    } else if (serverData.containsKey(key) && areServerValuesEqual(serverData[key], incomingVal)) {
                        iter.remove()
                    }
                }
            }

            if (updatesToPush.isEmpty()) {
                // Everything already matches authoritative server state — skip Firestore write
                if (freshServerProfile != null) {
                    val guardedFresh = freshServerProfile.copy(
                        timeSpent = maxOf(freshServerProfile.timeSpent, currentProfile?.timeSpent ?: 0L),
                        android_timeSpent = maxOf(freshServerProfile.android_timeSpent, currentProfile?.android_timeSpent ?: 0L)
                    )
                    safeStorage.setCachedProfile(guardedFresh)
                }
                safeStorage.clearAllPendingQueues()
                if (shouldIncludeAndroidTime || isTimeExemptUser) {
                    safeStorage.clearAccumulatedAndroidTimeSeconds(currentUserUid)
                }
                safeStorage.setNeedsUserSync(false)
                safeStorage.setItem("android_flag_synced_$currentUserUid", "true")
            } else {
                updatesToPush["lastActive"] = nowUtc
                updatesToPush["updatedAt"] = nowUtc
                updatesToPush["uid"] = currentUserUid

                try {
                    userRef.set(updatesToPush, com.google.firebase.firestore.SetOptions.merge()).await()

                    // Merge committed non-admin deltas onto authoritative server data and refresh local cache
                    if (serverData != null) {
                        val combinedData = serverData.toMutableMap()
                        updatesToPush.forEach { (k, v) ->
                            if (k == "device") {
                                combinedData["device"] = DeviceInfoUtils.mergeDeviceRawWithAndroid(
                                    existingDeviceRaw = serverData["device"],
                                    current = currentAndroidDevice
                                )
                            } else if (k == "np" && v is Map<*, *>) {
                                val existingNp = (serverData["np"] as? Map<*, *>)?.entries
                                    ?.mapNotNull { (nk, nv) -> if (nk != null && nv != null) nk.toString() to nv else null }
                                    ?.toMap()?.toMutableMap() ?: mutableMapOf()
                                v.forEach { (nk, nv) ->
                                    if (nk != null && nv != null) existingNp[nk.toString()] = nv
                                }
                                combinedData["np"] = existingNp
                            } else if (v is FieldValue) {
                                combinedData.remove(k)
                            } else if (k !in ADMIN_PROTECTED_FIELDS) {
                                combinedData[k] = v
                            }
                        }
                        app?.firestoreRepository?.updateLastFetchedServerMap(currentUserUid, combinedData)
                        val refreshedParsed = UsersUtils.normalizeUserStatusAndExpiry(
                            FirestoreRepository.parseUserProfileFromData(currentUserUid, combinedData)
                        )
                        val refreshed = refreshedParsed.copy(
                            timeSpent = maxOf(refreshedParsed.timeSpent, currentProfile?.timeSpent ?: 0L),
                            android_timeSpent = maxOf(refreshedParsed.android_timeSpent, currentProfile?.android_timeSpent ?: 0L)
                        )
                        safeStorage.setCachedProfile(refreshed)
                    } else if (freshServerProfile != null) {
                        val guardedFresh = freshServerProfile.copy(
                            timeSpent = maxOf(freshServerProfile.timeSpent, currentProfile?.timeSpent ?: 0L),
                            android_timeSpent = maxOf(freshServerProfile.android_timeSpent, currentProfile?.android_timeSpent ?: 0L)
                        )
                        safeStorage.setCachedProfile(guardedFresh)
                    }

                    // Clean up local pending queues ONLY after confirmed write success
                    safeStorage.clearAllPendingQueues()
                    if (shouldIncludeAndroidTime || isTimeExemptUser) {
                        safeStorage.clearAccumulatedAndroidTimeSeconds(currentUserUid)
                    }
                    safeStorage.setNeedsUserSync(false)
                    safeStorage.setItem("android_flag_synced_$currentUserUid", "true")

                } catch (syncErr: Exception) {
                    syncErr.printStackTrace()
                    lastSyncException = syncErr
                    safeStorage.setNeedsUserSync(true)
                    return@withContext false
                }
            }
        }

        if (saveUnifiedTimestamps) {
            val now = System.currentTimeMillis()
            val nowMs = now.toString()
            val prefs = context.getSharedPreferences("moviznow_prefs", Context.MODE_PRIVATE)
            prefs.edit()
                .putString("last_user_refresh_and_sync_time_$currentUserUid", nowMs)
                .putString("last_unified_10h_refresh_sync_time_v2_$currentUserUid", nowMs)
                .putString("last_sync_or_refresh_time", nowMs)
                .apply()
            safeStorage.setItem("last_sync_or_refresh_time", nowMs)
        }

        true
    }
}
