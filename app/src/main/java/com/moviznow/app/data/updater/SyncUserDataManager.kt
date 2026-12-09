package com.moviznow.app.data.updater

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.SafeStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object SyncUserDataManager {

    @Volatile
    var lastSyncException: Exception? = null
        private set

    suspend fun executeSyncUserData(
        context: Context,
        currentUserUid: String,
        currentProfile: UserProfile?,
        reason: String = "manual",
        saveUnifiedTimestamps: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (currentUserUid.isBlank()) return@withContext false
        lastSyncException = null

        val safeStorage = SafeStorage.getInstance(context)
        val firestore = try {
            FirebaseFirestore.getInstance(FirebaseApp.getInstance(), "moviznow-app")
        } catch (e: Exception) {
            FirebaseFirestore.getInstance()
        }

        val nowUtc = ChunkMetaUtils.getUtcVersion()
        val userRef = firestore.collection("users").document(currentUserUid)

        val pendingFavs = safeStorage.getPendingFavorites()
        val pendingWatchLater = safeStorage.getPendingWatchLater()
        val pendingWatched = safeStorage.getPendingWatched()
        val pendingOrders = safeStorage.getPendingOrders()
        val pendingReviews = safeStorage.getPendingReviews()
        val pendingReported = safeStorage.getPendingReportedLinks()
        val pendingRequests = safeStorage.getPendingMovieRequests()
        val pendingUserUpdates = safeStorage.getPendingUserUpdates(currentUserUid)

        val hasRealPendingChanges = pendingFavs != null ||
            pendingWatchLater != null ||
            pendingWatched != null ||
            !pendingOrders.isNullOrEmpty() ||
            !pendingReviews.isNullOrEmpty() ||
            !pendingReported.isNullOrEmpty() ||
            !pendingRequests.isNullOrEmpty() ||
            !pendingUserUpdates.isNullOrEmpty() ||
            safeStorage.needsUserSync()
        val needsAndroidFlag = safeStorage.getItem("android_flag_synced_$currentUserUid") != "true"
        val isPeriodicAutoSync = reason == "10_hour_sync" ||
            reason == "auto_10h" ||
            reason == "retry_sync" ||
            reason == "fcm_sync"

        if (hasRealPendingChanges || needsAndroidFlag || isPeriodicAutoSync) {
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

            val updatesToPush = mutableMapOf<String, Any>()

            if (pendingFavs != null) updatesToPush["favorites"] = pendingFavs
            if (pendingWatchLater != null) updatesToPush["watchLater"] = pendingWatchLater
            if (pendingWatched != null) updatesToPush["watched"] = pendingWatched.take(50)
            if (pendingOrders != null && pendingOrders.isNotEmpty()) {
                val existingOrders = currentProfile?.orders ?: emptyList()
                val orderMap = mutableMapOf<String, Map<String, Any>>()
                existingOrders.forEach { o ->
                    if (o.id.isNotBlank()) orderMap[o.id] = com.moviznow.app.data.repository.FirestoreRepository.toMinimalOrderMap(o)
                }
                pendingOrders.forEach { o ->
                    val id = o["id"] as? String
                    if (!id.isNullOrBlank()) orderMap[id] = com.moviznow.app.data.repository.FirestoreRepository.toMinimalOrderMapFromRaw(o)
                }
                updatesToPush["orders"] = orderMap.values.toList()
            }
            if (pendingReviews != null && pendingReviews.isNotEmpty()) {
                updatesToPush["pendingReviews"] = pendingReviews
            }
            if (pendingReported != null && pendingReported.isNotEmpty()) {
                updatesToPush["reported_links"] = pendingReported.map { r ->
                    buildMap<String, Any> {
                        if (r.id.isNotBlank()) put("id", r.id)
                        if (r.userId.isNotBlank()) put("userId", r.userId)
                        if (r.userName.isNotBlank()) put("userName", r.userName)
                        if (r.contentId.isNotBlank()) put("contentId", r.contentId)
                        put("contentTitle", r.contentTitle)
                        if (r.contentType.isNotBlank()) put("contentType", r.contentType)
                        if (r.linkId.isNotBlank()) put("linkId", r.linkId)
                        put("linkName", r.linkName ?: "")
                        put("linkUrl", r.linkUrl ?: "")
                        put("status", r.status)
                        if (r.createdAt.isNotBlank()) put("createdAt", r.createdAt)
                    }
                }
            }
            if (pendingRequests != null && pendingRequests.isNotEmpty()) {
                updatesToPush["movieRequests"] = pendingRequests.map { req ->
                    mapOf(
                        "id" to req.id,
                        "title" to req.title,
                        "year" to (req.year ?: ""),
                        "type" to req.type,
                        "status" to req.status
                    )
                }
            }
            if (pendingUserUpdates != null) {
                updatesToPush.putAll(pendingUserUpdates)
            }

            updatesToPush["android"] = true
            updatesToPush["lastActive"] = nowUtc
            updatesToPush["lastSyncTime"] = nowUtc
            updatesToPush["uid"] = currentUserUid

            val shouldBumpChunkMeta = hasRealPendingChanges || needsAndroidFlag
            try {
                if (shouldBumpChunkMeta) {
                    val batch = firestore.batch()
                    batch.set(userRef, updatesToPush, com.google.firebase.firestore.SetOptions.merge())
                    batch.set(
                        firestore.collection("chunk_meta").document("versions"),
                        mapOf(
                            "users" to mapOf(currentUserUid to nowUtc),
                            "updatedAt" to nowUtc
                        ),
                        com.google.firebase.firestore.SetOptions.merge()
                    )
                    batch.commit().await()
                    ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(currentUserUid to nowUtc)))
                } else {
                    // Heartbeat-only periodic activity timestamp update: write 1 doc and do not bump chunk_meta/versions
                    userRef.set(updatesToPush, com.google.firebase.firestore.SetOptions.merge()).await()
                }

                // Clean up local pending queues ONLY after confirmed write success
                safeStorage.clearAllPendingQueues()
                safeStorage.setNeedsUserSync(false)
                safeStorage.setItem("profile_version_$currentUserUid", nowUtc)
                safeStorage.setItem("android_flag_synced_$currentUserUid", "true")

            } catch (syncErr: Exception) {
                syncErr.printStackTrace()
                lastSyncException = syncErr
                safeStorage.setNeedsUserSync(true)
                return@withContext false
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
