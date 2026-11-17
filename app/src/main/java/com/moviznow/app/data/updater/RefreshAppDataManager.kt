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

    private val _lastSyncOrRefreshTime = MutableStateFlow(0L)
    val lastSyncOrRefreshTime: StateFlow<Long> = _lastSyncOrRefreshTime.asStateFlow()

    fun initLastSyncTime(context: Context, currentUserUid: String? = null) {
        val prefs = context.getSharedPreferences("moviznow_prefs", Context.MODE_PRIVATE)
        val safeStorage = SafeStorage.getInstance(context)
        val uidTime = if (!currentUserUid.isNullOrBlank()) {
            prefs.getString("last_user_refresh_and_sync_time_$currentUserUid", null)?.toLongOrNull() ?: 0L
        } else 0L
        val generalTime = prefs.getString("last_sync_or_refresh_time", null)?.toLongOrNull()
            ?: safeStorage.getItem("last_sync_or_refresh_time")?.toLongOrNull()
            ?: 0L
        val resolved = maxOf(uidTime, generalTime)
        if (resolved > 0L) {
            _lastSyncOrRefreshTime.value = resolved
        }
    }

    internal fun notifySyncOrRefreshSucceeded(timestampMs: Long) {
        if (timestampMs > 0L) {
            _lastSyncOrRefreshTime.value = timestampMs
        }
    }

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
        if (_lastSyncOrRefreshTime.value == 0L) {
            initLastSyncTime(context, currentUserUid)
        }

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

        // If auto-trigger, skip connecting to Firestore if 10 hours have not passed, user is not locally expired, settings & notifications are cached, and no pending user sync (including android: true) is queued
        if (isAutoTrigger && !is10HourSync && !isLocalProfileExpired && hasSettingsSynced && hasCachedNotifications && isAndroidFlagSynced && !safeStorage.needsUserSync()) {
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
            val versions = ChunkMetaUtils.getChunkMeta(context, forceRefresh = isManualTrigger)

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
                    isManualTrigger

            if (isNotifMismatch) {
                try {
                    app?.firestoreRepository?.fetchNotificationsDirect()
                    if (effectiveServerNotifVer != null) {
                        safeStorage.setCachedNotificationsVersion(effectiveServerNotifVer)
                    }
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
                    serverUserVer == null ||
                    (serverUserTime > 0 && serverUserTime > localUserTime)

            // ONLY fetch user profile from Firestore if chunk_meta indicates new version or missing cache!
            if (isUserMismatch) {
                val fetched = app?.firestoreRepository?.fetchUserProfileDirect(currentUserUid)
                if (fetched == true && serverUserVer != null) {
                    safeStorage.setUserProfileVersion(currentUserUid, serverUserVer.toString())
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
            // =========================================================================
            try {
                app?.catalogRepository?.checkAndSyncCatalog(force = isManualTrigger)
            } catch (e: Exception) {
                // Non-fatal for unified refresh
            }

            // =========================================================================
            // STEP 4: BOTH REFRESH & SYNC COMPLETED -> PERSIST LAST SYNC & REFRESH TIMESTAMP
            // =========================================================================
            val nowMs = System.currentTimeMillis()
            val nowTimestamp = nowMs.toString()
            prefs.edit()
                .putString(storageKey, nowTimestamp)
                .putString("last_unified_10h_refresh_sync_time_v2_$currentUserUid", nowTimestamp)
                .putString("last_sync_or_refresh_time", nowTimestamp)
                .apply()
            safeStorage.setItem("last_sync_or_refresh_time", nowTimestamp)
            notifySyncOrRefreshSucceeded(nowMs)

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
