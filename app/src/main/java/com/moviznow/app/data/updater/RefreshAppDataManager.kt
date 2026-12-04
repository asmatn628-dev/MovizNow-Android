package com.moviznow.app.data.updater

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.data.util.UsersUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class SyncStatus {
    object Idle : SyncStatus()
    data class Syncing(val message: String = "Refreshing...") : SyncStatus()
    data class Success(val message: String = "Refresh & Sync completed") : SyncStatus()
    data class Error(val message: String = "Sync failed") : SyncStatus()
}

object RefreshAppDataManager {

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    fun clearSyncStatus() {
        _syncStatus.value = SyncStatus.Idle
    }

    private var isRefreshing = false
    private var timerJob: Job? = null
    private const val TEN_HOURS_MS = 10 * 60 * 60 * 1000L

    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun executeUnifiedRefreshAndSync(
        context: Context,
        currentUserUid: String?,
        currentProfile: UserProfile?,
        reason: String = "manual"
    ): Boolean = withContext(Dispatchers.IO) {
        if (currentUserUid.isNullOrBlank()) return@withContext false
        if (isRefreshing && reason != "auth_changed" && reason != "manual") return@withContext false

        val isAutoTrigger = reason == "10_hour_sync" || reason == "auto_10h" || reason == "auto" || reason == "app_open" || reason == "auth_changed"
        val is10HourSync = reason == "10_hour_sync"
        val isManualTrigger = !isAutoTrigger
        val app = context.applicationContext as? com.moviznow.app.MovizNowApp
        val safeStorage = SafeStorage.getInstance(context)
        val hasSettingsSynced = app?.settingsManager?.hasSyncedScrollingText() == true

        val prefs = context.getSharedPreferences("moviznow_prefs", Context.MODE_PRIVATE)
        val storageKey = "last_user_refresh_and_sync_time_$currentUserUid"

        if (!isOnline(context)) {
            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Error("You are currently offline")
            }
            return@withContext false
        }

        val isLocalProfileExpired = UsersUtils.isUserExpired(currentProfile?.expiryDate)
        val isAndroidFlagSynced = safeStorage.getItem("android_flag_synced_$currentUserUid") == "true"
        if (!isAndroidFlagSynced) {
            safeStorage.setPendingUserUpdate(currentUserUid, mapOf("android" to true))
        }

        val hasCachedNotifications = safeStorage.getCachedNotifications() != null
        val pendingFcmScopes = safeStorage.getPendingFcmDirtyScopes()
        val hasPendingFcm = pendingFcmScopes.isNotEmpty()

        // If auto-trigger, skip connecting to Firestore if 10 hours have not passed, user is not locally expired, settings & notifications are cached, and no pending user sync or FCM refresh is queued
        if (isAutoTrigger && !is10HourSync && !isLocalProfileExpired && hasSettingsSynced && hasCachedNotifications && isAndroidFlagSynced && !safeStorage.needsUserSync() && !hasPendingFcm) {
            val lastUnifiedStr = prefs.getString(storageKey, null)
            val lastUnifiedTime = lastUnifiedStr?.toLongOrNull() ?: 0L
            val now = System.currentTimeMillis()

            if (lastUnifiedTime > 0 && (now - lastUnifiedTime < TEN_HOURS_MS)) {
                return@withContext true
            }
        }

        isRefreshing = true
        if (isManualTrigger) {
            _syncStatus.value = SyncStatus.Syncing("Refreshing...")
        }

        try {
            // =========================================================================
            // STEP 1: FETCH CHUNK META FIRST (versions document with 15s/6h cache gating)
            // =========================================================================
            val versions = ChunkMetaUtils.getChunkMeta(context, forceRefresh = isManualTrigger || hasPendingFcm)

            // 1. SETTINGS: Check settings version against chunk_meta
            val serverSettingsVer = versions["settings"]
            val localSettingsVer = safeStorage.getCachedSettingsVersion()
            val serverSettingsTime = ChunkMetaUtils.parseVersionTime(serverSettingsVer)
            val localSettingsTime = ChunkMetaUtils.parseVersionTime(localSettingsVer)
            val isSettingsMismatch = (serverSettingsTime > 0 && serverSettingsTime != localSettingsTime) ||
                    safeStorage.getItem("cached_app_settings") == null ||
                    !hasSettingsSynced ||
                    isManualTrigger

            if (isSettingsMismatch) {
                try {
                    app?.settingsManager?.fetchAndApplyRemoteSettings()
                    if (serverSettingsVer != null) {
                        safeStorage.setCachedSettingsVersion(serverSettingsVer.toString())
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // 2. NOTIFICATIONS: Check notifications version against chunk_meta
            val rawServerNotifVer = versions["notifications"]
            val effectiveServerNotifVer = when (rawServerNotifVer) {
                is Map<*, *> -> (rawServerNotifVer["updatedAt"] ?: rawServerNotifVer["version"] ?: rawServerNotifVer["latestAppChunkId"] ?: "1").toString()
                null -> null
                else -> rawServerNotifVer.toString()
            }
            val localNotifVer = safeStorage.getCachedNotificationsVersion()
            val serverNotifTime = ChunkMetaUtils.parseVersionTime(effectiveServerNotifVer)
            val localNotifTime = ChunkMetaUtils.parseVersionTime(localNotifVer)
            val isNotifMismatch = (serverNotifTime > 0 && serverNotifTime != localNotifTime) ||
                    safeStorage.getCachedNotifications() == null ||
                    ("notifications" in pendingFcmScopes) ||
                    isManualTrigger

            if (isNotifMismatch) {
                try {
                    app?.firestoreRepository?.fetchNotificationsDirect(forceRefresh = hasPendingFcm || isManualTrigger)
                    if (effectiveServerNotifVer != null) {
                        safeStorage.setCachedNotificationsVersion(effectiveServerNotifVer)
                    }
                    safeStorage.clearFcmDirtyScopes(setOf("notifications"))
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // 3. USER PROFILE: Check user profile version in chunk_meta.users[uid]
            val chunkUsersMeta = (versions["users"] as? Map<*, *>) ?: emptyMap<Any, Any>()
            val serverUserVer = chunkUsersMeta[currentUserUid] ?: versions["users.$currentUserUid"]
            val localUserVer = safeStorage.getUserProfileVersion(currentUserUid)
            val serverUserTime = ChunkMetaUtils.parseVersionTime(serverUserVer)
            val localUserTime = ChunkMetaUtils.parseVersionTime(localUserVer)

            val isExplicitlyDeleted = serverUserVer == -1 || serverUserVer == "-1"

            if (isExplicitlyDeleted) {
                _syncStatus.value = SyncStatus.Error("Account has been deactivated.")
                isRefreshing = false
                return@withContext false
            }

            val hasCachedProfile = safeStorage.getCachedProfile() != null
            val isUserMismatch = isManualTrigger ||
                    is10HourSync ||
                    isLocalProfileExpired ||
                    !hasCachedProfile ||
                    ("profile" in pendingFcmScopes) ||
                    serverUserVer == null ||
                    (serverUserTime > 0 && serverUserTime > localUserTime)

            // ONLY fetch user profile from Firestore if chunk_meta indicates new version, missing cache, or FCM dirty
            if (isUserMismatch) {
                val fetched = app?.firestoreRepository?.fetchUserProfileDirect(currentUserUid)
                if (fetched == true) {
                    if (serverUserVer != null) {
                        safeStorage.setUserProfileVersion(currentUserUid, serverUserVer.toString())
                    }
                    safeStorage.clearFcmDirtyScopes(setOf("profile"))
                }
            }

            // =========================================================================
            // =========================================================================
            // STEP 2: SYNC PENDING USER CHANGES & CHUNK META TO SERVER
            // =========================================================================
            val latestProfile = safeStorage.getCachedProfile() ?: currentProfile
            val syncSuccess = SyncUserDataManager.executeSyncUserData(
                context = context,
                currentUserUid = currentUserUid,
                currentProfile = latestProfile,
                reason = reason
            )

            if (!syncSuccess && safeStorage.needsUserSync()) {
                if (isManualTrigger) {
                    _syncStatus.value = SyncStatus.Error("Sync failed. Please retry.")
                }
                return@withContext false
            }

            // =========================================================================
            // STEP 3: SYNC CATALOG IF NEW VERSION ON GITHUB (strictly GitHub, NO Firestore)
            // Do not fetch content.json for role 'user' with status 'pending'
            // =========================================================================
            val refreshedProfile = safeStorage.getCachedProfile() ?: latestProfile
            try {
                if (refreshedProfile?.isPendingStandardUser == true) {
                    app?.catalogRepository?.clearCatalogForPendingUser()
                    safeStorage.clearFcmDirtyScopes(setOf("catalog"))
                } else {
                    app?.catalogRepository?.loadCatalog()
                    app?.catalogRepository?.checkAndSyncCatalog(force = isManualTrigger || ("catalog" in pendingFcmScopes))
                    safeStorage.clearFcmDirtyScopes(setOf("catalog"))
                }
            } catch (e: Exception) {
                // Non-fatal for unified refresh
            }

            // =========================================================================
            // STEP 4: BOTH REFRESH & SYNC COMPLETED -> PERSIST LAST SYNC & REFRESH TIMESTAMP
            // =========================================================================
            val nowTimestamp = System.currentTimeMillis().toString()
            prefs.edit()
                .putString(storageKey, nowTimestamp)
                .putString("last_unified_10h_refresh_sync_time_v2_$currentUserUid", nowTimestamp)
                .putString("last_sync_or_refresh_time", nowTimestamp)
                .apply()
            safeStorage.setItem("last_sync_or_refresh_time", nowTimestamp)

            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Success("Refresh & Sync completed")
            }

            true
        } catch (e: Exception) {
            e.printStackTrace()
            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Error("Sync failed")
            }
            false
        } finally {
            isRefreshing = false
        }
    }

    /**
     * Silent immediate refresh triggered directly by incoming FCM messages or notification taps.
     * Bypasses 10-hour cache and cooldowns so membership, order status, notifications, and catalog updates reflect immediately.
     */
    suspend fun executeFcmImmediateRefresh(
        context: Context,
        scopes: Set<String> = emptySet()
    ): Boolean = withContext(Dispatchers.IO) {
        val safeStorage = SafeStorage.getInstance(context)
        if (scopes.isNotEmpty()) {
            safeStorage.markFcmDirty(scopes)
        }
        val effectiveScopes = safeStorage.getPendingFcmDirtyScopes()
        if (effectiveScopes.isEmpty()) return@withContext true

        if (!isOnline(context)) {
            return@withContext false
        }

        val app = context.applicationContext as? com.moviznow.app.MovizNowApp ?: return@withContext false
        val currentUserUid = app.firestoreRepository.currentUserProfile.value?.uid
            ?: com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            ?: safeStorage.getCachedProfile()?.uid

        val completed = mutableSetOf<String>()

        try {
            // Refresh chunk_meta once when notifications or profile are requested so versions stay aligned
            val latestVersions = if ("notifications" in effectiveScopes || ("profile" in effectiveScopes && !currentUserUid.isNullOrBlank())) {
                ChunkMetaUtils.getChunkMeta(context, forceRefresh = true)
            } else {
                emptyMap()
            }

            if ("profile" in effectiveScopes && !currentUserUid.isNullOrBlank()) {
                val ok = runCatching { app.firestoreRepository.fetchUserProfileDirect(currentUserUid) }.getOrDefault(false)
                if (ok) {
                    completed.add("profile")
                    val chunkUsersMeta = (latestVersions["users"] as? Map<*, *>) ?: emptyMap<Any, Any>()
                    val serverUserVer = chunkUsersMeta[currentUserUid] ?: latestVersions["users.$currentUserUid"]
                    if (serverUserVer != null) {
                        safeStorage.setUserProfileVersion(currentUserUid, serverUserVer.toString())
                    }
                    val latestProfile = app.firestoreRepository.currentUserProfile.value ?: safeStorage.getCachedProfile()
                    if (latestProfile?.isPendingStandardUser == true) {
                        app.catalogRepository.clearCatalogForPendingUser()
                    } else if (latestProfile != null && "catalog" !in effectiveScopes) {
                        runCatching {
                            app.catalogRepository.loadCatalog()
                            app.catalogRepository.checkAndSyncCatalog(force = false)
                        }
                    }
                }
            } else if ("profile" in effectiveScopes && currentUserUid.isNullOrBlank()) {
                // Not signed in yet; mark profile clean so guest doesn't loop
                completed.add("profile")
            }

            if ("notifications" in effectiveScopes) {
                val notifOk = runCatching { app.firestoreRepository.fetchNotificationsDirect(forceRefresh = false) }.getOrDefault(false)
                if (notifOk) {
                    completed.add("notifications")
                    val rawServerNotifVer = latestVersions["notifications"]
                    val effectiveVer = when (rawServerNotifVer) {
                        is Map<*, *> -> (rawServerNotifVer["updatedAt"] ?: rawServerNotifVer["version"] ?: rawServerNotifVer["latestAppChunkId"] ?: "1").toString()
                        null -> null
                        else -> rawServerNotifVer.toString()
                    }
                    if (effectiveVer != null) {
                        safeStorage.setCachedNotificationsVersion(effectiveVer)
                    }
                }
            }

            if ("catalog" in effectiveScopes) {
                val latestProfile = app.firestoreRepository.currentUserProfile.value ?: safeStorage.getCachedProfile()
                if (latestProfile == null || latestProfile.isPendingStandardUser) {
                    if (latestProfile?.isPendingStandardUser == true) {
                        app.catalogRepository.clearCatalogForPendingUser()
                    }
                    completed.add("catalog")
                } else {
                    val catOk = runCatching {
                        app.catalogRepository.loadCatalog()
                        app.catalogRepository.checkAndSyncCatalog(force = true).isSuccess
                    }.getOrDefault(false)
                    if (catOk) completed.add("catalog")
                }
            }

            safeStorage.clearFcmDirtyScopes(completed)
            completed.size == effectiveScopes.size
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun start10HourAutoTimer(
        context: Context,
        scope: CoroutineScope,
        currentUserUid: String?,
        currentProfile: UserProfile?
    ) {
        timerJob?.cancel()
        if (currentUserUid.isNullOrBlank()) return

        val prefs = context.getSharedPreferences("moviznow_prefs", Context.MODE_PRIVATE)
        val storageKey = "last_user_refresh_and_sync_time_$currentUserUid"

        timerJob = scope.launch(Dispatchers.IO) {
            while (true) {
                val lastTimeStr = prefs.getString(storageKey, null)
                val lastTime = lastTimeStr?.toLongOrNull() ?: 0L
                val now = System.currentTimeMillis()
                val elapsed = if (lastTime > 0) now - lastTime else TEN_HOURS_MS

                val remainingDelay = if (elapsed >= TEN_HOURS_MS) {
                    0L
                } else {
                    TEN_HOURS_MS - elapsed
                }

                if (remainingDelay > 0) {
                    delay(remainingDelay)
                }

                executeUnifiedRefreshAndSync(context, currentUserUid, currentProfile, reason = "10_hour_sync")
                delay(60_000L) // Safety buffer after executing sync
            }
        }
    }

    fun stopAutoTimer() {
        timerJob?.cancel()
        timerJob = null
    }
}
