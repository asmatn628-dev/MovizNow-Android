package com.moviznow.app.data.updater

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.service.MovizBackgroundSyncJobService
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.data.util.UsersUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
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

    private val _authRequiredPrompt = MutableStateFlow<String?>(null)
    val authRequiredPrompt: StateFlow<String?> = _authRequiredPrompt.asStateFlow()

    fun clearSyncStatus() {
        _syncStatus.value = SyncStatus.Idle
    }

    fun clearAuthRequiredPrompt() {
        _authRequiredPrompt.value = null
    }

    fun triggerAuthRequired(reason: String = "Your session has expired or needs verification. Please sign in again to continue syncing.") {
        _authRequiredPrompt.value = reason
    }

    @Volatile
    private var isRefreshing = false
    private var timerJob: Job? = null
    private var retryJob: Job? = null
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val TEN_HOURS_MS = 10 * 60 * 60 * 1000L
    private const val PREFS_NAME = "moviznow_prefs"
    private val RETRY_DELAYS_MS = listOf(60_000L, 180_000L, 600_000L, 1_800_000L)
    private const val MAX_RETRY_ATTEMPTS = 5

    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isAuthException(t: Throwable?): Boolean {
        var cur = t
        var depth = 0
        while (cur != null && depth < 6) {
            when (cur) {
                is FirebaseAuthException -> {
                    val code = cur.errorCode.uppercase()
                    if (code != "ERROR_NETWORK_REQUEST_FAILED" && code != "ERROR_TOO_MANY_REQUESTS") {
                        return true
                    }
                }
                is FirebaseFirestoreException -> {
                    if (cur.code == FirebaseFirestoreException.Code.UNAUTHENTICATED ||
                        cur.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    ) {
                        return true
                    }
                }
                is SecurityException -> return true
            }
            val msg = cur.message?.lowercase().orEmpty()
            if (msg.contains("sign in required") ||
                msg.contains("unauthenticated") ||
                msg.contains("permission_denied") ||
                msg.contains("permission denied") ||
                msg.contains("user-token-expired") ||
                msg.contains("token expired") ||
                msg.contains("user-disabled") ||
                msg.contains("user-not-found") ||
                msg.contains("invalid-user-token") ||
                msg.contains("requires-recent-login")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private suspend fun verifyAuthOrTriggerPrompt(
        context: Context,
        currentUserUid: String?,
        error: Throwable? = null,
        profileDeletedOrMissing: Boolean = false
    ): Boolean {
        if (currentUserUid.isNullOrBlank() || currentUserUid.startsWith("user_")) {
            return false
        }

        val app = context.applicationContext as? com.moviznow.app.MovizNowApp
        val repoDeleted = profileDeletedOrMissing || (app?.firestoreRepository?.lastProfileDeletedOrMissing == true)
        if (repoDeleted) {
            resetRetryState(context, currentUserUid)
            triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
            return true
        }

        val auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        val safeStorage = SafeStorage.getInstance(context)
        val hasMatchingCachedProfile = safeStorage.getCachedProfile()?.uid == currentUserUid

        if (currentUser == null && hasMatchingCachedProfile) {
            resetRetryState(context, currentUserUid)
            triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
            return true
        }

        if (error != null && isAuthException(error)) {
            if (error is FirebaseFirestoreException &&
                error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED &&
                currentUser != null &&
                isOnline(context)
            ) {
                val tokenCheck = runCatching { currentUser.getIdToken(true).await() }
                if (tokenCheck.isFailure && isAuthException(tokenCheck.exceptionOrNull())) {
                    resetRetryState(context, currentUserUid)
                    triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
                    return true
                }
            }
            resetRetryState(context, currentUserUid)
            triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
            return true
        }

        if (error != null && currentUser != null && isOnline(context)) {
            val tokenCheck = runCatching { currentUser.getIdToken(true).await() }
            if (tokenCheck.isFailure && isAuthException(tokenCheck.exceptionOrNull())) {
                resetRetryState(context, currentUserUid)
                triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
                return true
            }
        }

        return false
    }

    private fun getRetryPrefsKey(uid: String?): String {
        return "auto_sync_retry_count_${uid ?: "guest"}"
    }

    fun resetRetryState(context: Context, uid: String? = null) {
        retryJob?.cancel()
        retryJob = null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(getRetryPrefsKey(uid), 0).apply()
        MovizBackgroundSyncJobService.cancelRetrySync(context)
    }

    fun scheduleBackgroundRetry(context: Context, uid: String? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = getRetryPrefsKey(uid)
        val attempts = prefs.getInt(key, 0)
        if (attempts >= MAX_RETRY_ATTEMPTS) return
        val delayMs = RETRY_DELAYS_MS[attempts.coerceIn(0, RETRY_DELAYS_MS.lastIndex)]
        prefs.edit().putInt(key, attempts + 1).apply()
        MovizBackgroundSyncJobService.scheduleRetrySync(context, delayMs)
    }

    private fun scheduleRetry(
        context: Context,
        currentUserUid: String?,
        currentProfile: UserProfile?,
        isFcm: Boolean
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = getRetryPrefsKey(currentUserUid)
        val attempts = prefs.getInt(key, 0)
        if (attempts >= MAX_RETRY_ATTEMPTS) return

        val delayMs = RETRY_DELAYS_MS[attempts.coerceIn(0, RETRY_DELAYS_MS.lastIndex)]
        prefs.edit().putInt(key, attempts + 1).apply()

        MovizBackgroundSyncJobService.scheduleRetrySync(context, delayMs)

        retryJob?.cancel()
        retryJob = managerScope.launch {
            delay(delayMs)
            val appCtx = context.applicationContext
            val latestProfile = SafeStorage.getInstance(appCtx).getCachedProfile() ?: currentProfile
            if (isFcm) {
                executeFcmImmediateRefresh(appCtx, triggerRetryOnFailure = true)
            } else if (!currentUserUid.isNullOrBlank()) {
                executeUnifiedRefreshAndSync(
                    context = appCtx,
                    currentUserUid = currentUserUid,
                    currentProfile = latestProfile,
                    reason = "retry_sync"
                )
            }
        }
    }

    suspend fun executeUnifiedRefreshAndSync(
        context: Context,
        currentUserUid: String?,
        currentProfile: UserProfile?,
        reason: String = "manual"
    ): Boolean = withContext(Dispatchers.IO) {
        if (currentUserUid.isNullOrBlank()) return@withContext false
        if (isRefreshing && reason != "auth_changed" && reason != "manual") return@withContext false

        val isScheduledOrRetryTrigger = reason in setOf(
            "10_hour_sync",
            "auto_10h",
            "retry_sync",
            "fcm_refresh",
            "fcm_refresh_retry"
        )
        val isAutoTrigger = isScheduledOrRetryTrigger || reason in setOf("auto", "app_open", "auth_changed")
        val isManualTrigger = !isAutoTrigger

        val app = context.applicationContext as? com.moviznow.app.MovizNowApp
        val safeStorage = SafeStorage.getInstance(context)
        val hasSettingsSynced = app?.settingsManager?.hasSyncedScrollingText() == true

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storageKey = "last_user_refresh_and_sync_time_$currentUserUid"
        val legacyStorageKey = "last_unified_10h_refresh_sync_time_v2_$currentUserUid"

        val now = System.currentTimeMillis()
        val lastUnifiedStr = prefs.getString(storageKey, null) ?: prefs.getString(legacyStorageKey, null)
        val lastUnifiedTime = lastUnifiedStr?.toLongOrNull() ?: 0L
        val is10HourPassed = lastUnifiedTime <= 0L || (now - lastUnifiedTime >= TEN_HOURS_MS)

        val isLocalProfileExpired = UsersUtils.isUserExpired(currentProfile?.expiryDate)
        val isAndroidFlagSynced = safeStorage.getItem("android_flag_synced_$currentUserUid") == "true"
        if (!isAndroidFlagSynced) {
            safeStorage.setPendingUserUpdate(currentUserUid, mapOf("android" to true))
        }

        val hasCachedNotifications = safeStorage.getCachedNotifications() != null
        val pendingFcmScopes = safeStorage.getPendingFcmDirtyScopes()
        val hasPendingFcm = pendingFcmScopes.isNotEmpty()

        // Skip automatic check if 10 hours have NOT passed since last successful sync and there is no pending work
        if (isAutoTrigger &&
            reason !in setOf("retry_sync", "fcm_refresh", "fcm_refresh_retry") &&
            !is10HourPassed &&
            !isLocalProfileExpired &&
            hasSettingsSynced &&
            hasCachedNotifications &&
            isAndroidFlagSynced &&
            !safeStorage.needsUserSync() &&
            !hasPendingFcm
        ) {
            return@withContext true
        }

        if (!isOnline(context)) {
            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Error("You are currently offline")
            } else if (isScheduledOrRetryTrigger || is10HourPassed || hasPendingFcm) {
                scheduleBackgroundRetry(context, currentUserUid)
            }
            return@withContext false
        }

        if (verifyAuthOrTriggerPrompt(context, currentUserUid)) {
            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Error("Sign in required")
            }
            return@withContext false
        }

        isRefreshing = true
        if (isManualTrigger) {
            _syncStatus.value = SyncStatus.Syncing("Refreshing...")
        }

        try {
            // =========================================================================
            // STEP 1: FETCH CHUNK META FIRST
            // =========================================================================
            val forceMeta = isManualTrigger || hasPendingFcm || is10HourPassed || isScheduledOrRetryTrigger
            val versions = ChunkMetaUtils.getChunkMeta(context, forceRefresh = forceMeta)
            val metaError = ChunkMetaUtils.lastException
            if (metaError != null && versions.isEmpty()) {
                if (verifyAuthOrTriggerPrompt(context, currentUserUid, metaError)) {
                    if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
                } else {
                    if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sync failed. Please retry.")
                    scheduleRetry(context, currentUserUid, currentProfile, isFcm = hasPendingFcm)
                }
                return@withContext false
            }

            // 1. SETTINGS: Check settings version against chunk_meta
            val serverSettingsVer = versions["settings"]
            val localSettingsVer = safeStorage.getCachedSettingsVersion()
            val serverSettingsTime = ChunkMetaUtils.parseVersionTime(serverSettingsVer)
            val localSettingsTime = ChunkMetaUtils.parseVersionTime(localSettingsVer)
            val isSettingsMismatch = (serverSettingsTime > 0 && serverSettingsTime != localSettingsTime) ||
                safeStorage.getItem("cached_app_settings") == null ||
                !hasSettingsSynced ||
                isManualTrigger ||
                is10HourPassed

            var settingsOk = true
            if (isSettingsMismatch) {
                val ok = app?.settingsManager?.fetchAndApplyRemoteSettings() ?: false
                if (ok) {
                    if (serverSettingsVer != null) {
                        safeStorage.setCachedSettingsVersion(serverSettingsVer.toString())
                    }
                } else {
                    val settingsErr = app?.settingsManager?.lastException
                    if (verifyAuthOrTriggerPrompt(context, currentUserUid, settingsErr)) {
                        if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
                        return@withContext false
                    }
                    settingsOk = false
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
                isManualTrigger ||
                is10HourPassed

            var notificationsOk = true
            if (isNotifMismatch) {
                val notifForce = hasPendingFcm || isManualTrigger || is10HourPassed || isScheduledOrRetryTrigger
                val ok = app?.firestoreRepository?.fetchNotificationsDirect(forceRefresh = notifForce) ?: false
                if (ok) {
                    if (effectiveServerNotifVer != null) {
                        safeStorage.setCachedNotificationsVersion(effectiveServerNotifVer)
                    }
                    safeStorage.clearFcmDirtyScopes(setOf("notifications"))
                } else {
                    val notifErr = app?.firestoreRepository?.lastNotifFetchException
                    if (verifyAuthOrTriggerPrompt(context, currentUserUid, notifErr)) {
                        if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
                        return@withContext false
                    }
                    notificationsOk = false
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
                resetRetryState(context, currentUserUid)
                if (isManualTrigger) {
                    _syncStatus.value = SyncStatus.Error("Account has been deactivated.")
                }
                triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
                return@withContext false
            }

            val hasCachedProfile = safeStorage.getCachedProfile() != null
            val isUserMismatch = isManualTrigger ||
                isScheduledOrRetryTrigger ||
                is10HourPassed ||
                isLocalProfileExpired ||
                !hasCachedProfile ||
                ("profile" in pendingFcmScopes) ||
                serverUserVer == null ||
                (serverUserTime > 0 && serverUserTime > localUserTime)

            var profileOk = true
            if (isUserMismatch) {
                val fetched = app?.firestoreRepository?.fetchUserProfileDirect(currentUserUid) ?: false
                if (fetched) {
                    if (serverUserVer != null) {
                        safeStorage.setUserProfileVersion(currentUserUid, serverUserVer.toString())
                    }
                    safeStorage.clearFcmDirtyScopes(setOf("profile"))
                } else {
                    val profErr = app?.firestoreRepository?.lastProfileFetchException
                    val deletedMissing = app?.firestoreRepository?.lastProfileDeletedOrMissing == true
                    if (verifyAuthOrTriggerPrompt(context, currentUserUid, profErr, deletedMissing)) {
                        if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
                        return@withContext false
                    }
                    profileOk = false
                }
            }

            // =========================================================================
            // STEP 2: SYNC PENDING USER CHANGES & CHUNK META TO SERVER
            // =========================================================================
            val latestProfile = safeStorage.getCachedProfile() ?: currentProfile
            val syncSuccess = SyncUserDataManager.executeSyncUserData(
                context = context,
                currentUserUid = currentUserUid,
                currentProfile = latestProfile,
                reason = if (is10HourPassed && reason == "app_open") "10_hour_sync" else reason,
                saveUnifiedTimestamps = false
            )

            if (!syncSuccess) {
                val syncErr = SyncUserDataManager.lastSyncException
                if (verifyAuthOrTriggerPrompt(context, currentUserUid, syncErr)) {
                    if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
                    return@withContext false
                }
            }

            // =========================================================================
            // STEP 3: SYNC CATALOG IF NEW VERSION ON GITHUB
            // =========================================================================
            val refreshedProfile = safeStorage.getCachedProfile() ?: latestProfile
            var catalogOk = true
            try {
                if (refreshedProfile?.isPendingStandardUser == true) {
                    app?.catalogRepository?.clearCatalogForPendingUser()
                    safeStorage.clearFcmDirtyScopes(setOf("catalog"))
                } else {
                    app?.catalogRepository?.loadCatalog()
                    val catalogEmpty = app?.catalogRepository?.contentItems?.value?.isEmpty() == true
                    val forceCat = isManualTrigger || ("catalog" in pendingFcmScopes) || is10HourPassed || catalogEmpty
                    val catRes = app?.catalogRepository?.checkAndSyncCatalog(force = forceCat)
                    if (catRes != null && catRes.isSuccess) {
                        safeStorage.clearFcmDirtyScopes(setOf("catalog"))
                    } else if (forceCat) {
                        catalogOk = false
                    }
                }
            } catch (_: Exception) {
                if (isManualTrigger || "catalog" in pendingFcmScopes || is10HourPassed) {
                    catalogOk = false
                }
            }

            // =========================================================================
            // STEP 4: CHECK RESULT & COMMIT TIMESTAMPS OR SCHEDULE RETRY
            // =========================================================================
            val allCriticalOk = settingsOk && notificationsOk && profileOk && syncSuccess && catalogOk
            if (!allCriticalOk) {
                if (isManualTrigger) {
                    _syncStatus.value = SyncStatus.Error("Sync failed. Please retry.")
                }
                scheduleRetry(context, currentUserUid, refreshedProfile, isFcm = hasPendingFcm)
                return@withContext false
            }

            val doneNow = System.currentTimeMillis()
            val doneNowMs = doneNow.toString()
            prefs.edit()
                .putString(storageKey, doneNowMs)
                .putString("last_unified_10h_refresh_sync_time_v2_$currentUserUid", doneNowMs)
                .putString("last_sync_or_refresh_time", doneNowMs)
                .apply()
            safeStorage.setItem("last_sync_or_refresh_time", doneNowMs)

            resetRetryState(context, currentUserUid)
            MovizBackgroundSyncJobService.scheduleNext10HourTarget(context, TEN_HOURS_MS)

            if (isManualTrigger) {
                _syncStatus.value = SyncStatus.Success("Refresh & Sync completed")
            }

            true
        } catch (e: Exception) {
            e.printStackTrace()
            if (verifyAuthOrTriggerPrompt(context, currentUserUid, e)) {
                if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sign in required")
            } else {
                if (isManualTrigger) _syncStatus.value = SyncStatus.Error("Sync failed")
                scheduleRetry(context, currentUserUid, currentProfile, isFcm = hasPendingFcm)
            }
            false
        } finally {
            isRefreshing = false
        }
    }

    /**
     * Immediate background refresh & sync triggered by incoming FCM messages (membership, order updates, etc.)
     * or notification taps. Bypasses 10-hour cache and schedules backoff retry if any required step fails.
     */
    suspend fun executeFcmImmediateRefresh(
        context: Context,
        scopes: Set<String> = emptySet(),
        triggerRetryOnFailure: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        val safeStorage = SafeStorage.getInstance(context)
        if (scopes.isNotEmpty()) {
            safeStorage.markFcmDirty(scopes)
        }
        val effectiveScopes = safeStorage.getPendingFcmDirtyScopes()
        if (effectiveScopes.isEmpty()) return@withContext true

        val app = context.applicationContext as? com.moviznow.app.MovizNowApp ?: return@withContext false
        val currentUserUid = app.firestoreRepository.currentUserProfile.value?.uid
            ?: FirebaseAuth.getInstance().currentUser?.uid
            ?: safeStorage.getCachedProfile()?.uid

        if (!isOnline(context)) {
            if (triggerRetryOnFailure) {
                scheduleBackgroundRetry(context, currentUserUid)
            }
            return@withContext false
        }

        if (!currentUserUid.isNullOrBlank() && verifyAuthOrTriggerPrompt(context, currentUserUid)) {
            return@withContext false
        }

        val completed = mutableSetOf<String>()
        var hadAuthError = false

        try {
            val needMeta = "notifications" in effectiveScopes || ("profile" in effectiveScopes && !currentUserUid.isNullOrBlank())
            val latestVersions = if (needMeta) {
                ChunkMetaUtils.getChunkMeta(context, forceRefresh = true)
            } else {
                emptyMap()
            }

            val metaErr = ChunkMetaUtils.lastException
            if (needMeta && metaErr != null && latestVersions.isEmpty()) {
                if (!currentUserUid.isNullOrBlank() && verifyAuthOrTriggerPrompt(context, currentUserUid, metaErr)) {
                    return@withContext false
                }
                if (triggerRetryOnFailure) {
                    scheduleRetry(context, currentUserUid, safeStorage.getCachedProfile(), isFcm = true)
                }
                return@withContext false
            }

            // Refresh settings if chunk_meta shows a newer settings version
            if (latestVersions.isNotEmpty()) {
                val serverSettingsVer = latestVersions["settings"]
                val localSettingsVer = safeStorage.getCachedSettingsVersion()
                val serverSettingsTime = ChunkMetaUtils.parseVersionTime(serverSettingsVer)
                val localSettingsTime = ChunkMetaUtils.parseVersionTime(localSettingsVer)
                if ((serverSettingsTime > 0 && serverSettingsTime != localSettingsTime) ||
                    safeStorage.getItem("cached_app_settings") == null
                ) {
                    val sOk = app.settingsManager.fetchAndApplyRemoteSettings()
                    if (sOk && serverSettingsVer != null) {
                        safeStorage.setCachedSettingsVersion(serverSettingsVer.toString())
                    }
                }
            }

            if ("profile" in effectiveScopes && !currentUserUid.isNullOrBlank()) {
                val chunkUsersMeta = (latestVersions["users"] as? Map<*, *>) ?: emptyMap<Any, Any>()
                val serverUserVer = chunkUsersMeta[currentUserUid] ?: latestVersions["users.$currentUserUid"]
                if (serverUserVer == -1 || serverUserVer == "-1") {
                    hadAuthError = true
                    resetRetryState(context, currentUserUid)
                    triggerAuthRequired("Your session has expired or needs verification. Please sign in again to continue syncing.")
                    return@withContext false
                }

                val prevProfile = app.firestoreRepository.currentUserProfile.value ?: safeStorage.getCachedProfile()
                val ok = app.firestoreRepository.fetchUserProfileDirect(currentUserUid)
                if (ok) {
                    if (serverUserVer != null) {
                        safeStorage.setUserProfileVersion(currentUserUid, serverUserVer.toString())
                    }
                    val latestProfile = app.firestoreRepository.currentUserProfile.value ?: safeStorage.getCachedProfile()

                    // Push any pending offline user mutations & heartbeat cleanly
                    val syncOk = SyncUserDataManager.executeSyncUserData(
                        context = context,
                        currentUserUid = currentUserUid,
                        currentProfile = latestProfile,
                        reason = "fcm_sync",
                        saveUnifiedTimestamps = false
                    )
                    if (!syncOk) {
                        val syncErr = SyncUserDataManager.lastSyncException
                        if (verifyAuthOrTriggerPrompt(context, currentUserUid, syncErr)) {
                            hadAuthError = true
                            return@withContext false
                        }
                    }

                    // Ensure catalog unlocks/updates immediately when role/status/assignedContent changes (e.g. pending -> vip/order approved)
                    if (latestProfile?.isPendingStandardUser == true) {
                        app.catalogRepository.clearCatalogForPendingUser()
                    } else if (latestProfile != null && "catalog" !in effectiveScopes) {
                        val becameActive = prevProfile?.isPendingStandardUser == true && !latestProfile.isPendingStandardUser
                        val membershipChanged = prevProfile?.role != latestProfile.role ||
                            prevProfile.status != latestProfile.status ||
                            prevProfile.expiryDate != latestProfile.expiryDate ||
                            prevProfile.assignedContent != latestProfile.assignedContent
                        val catalogEmpty = app.catalogRepository.contentItems.value.isEmpty()
                        runCatching {
                            app.catalogRepository.loadCatalog()
                            app.catalogRepository.checkAndSyncCatalog(force = becameActive || membershipChanged || catalogEmpty)
                        }
                    }

                    if (syncOk || !safeStorage.needsUserSync()) {
                        completed.add("profile")
                    }
                } else {
                    val profErr = app.firestoreRepository.lastProfileFetchException
                    val deletedMissing = app.firestoreRepository.lastProfileDeletedOrMissing
                    if (verifyAuthOrTriggerPrompt(context, currentUserUid, profErr, deletedMissing)) {
                        hadAuthError = true
                        return@withContext false
                    }
                }
            } else if ("profile" in effectiveScopes && currentUserUid.isNullOrBlank()) {
                completed.add("profile")
            }

            if ("notifications" in effectiveScopes) {
                val notifOk = app.firestoreRepository.fetchNotificationsDirect(forceRefresh = true)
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
                } else {
                    val notifErr = app.firestoreRepository.lastNotifFetchException
                    if (!currentUserUid.isNullOrBlank() && verifyAuthOrTriggerPrompt(context, currentUserUid, notifErr)) {
                        hadAuthError = true
                        return@withContext false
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
            val allDone = completed.containsAll(effectiveScopes)

            if (allDone && !currentUserUid.isNullOrBlank()) {
                val now = System.currentTimeMillis()
                val nowStr = now.toString()
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit()
                    .putString("last_user_refresh_and_sync_time_$currentUserUid", nowStr)
                    .putString("last_unified_10h_refresh_sync_time_v2_$currentUserUid", nowStr)
                    .putString("last_sync_or_refresh_time", nowStr)
                    .apply()
                safeStorage.setItem("last_sync_or_refresh_time", nowStr)
                resetRetryState(context, currentUserUid)
                MovizBackgroundSyncJobService.scheduleNext10HourTarget(context, TEN_HOURS_MS)
            } else if (!allDone && !hadAuthError && triggerRetryOnFailure) {
                scheduleRetry(context, currentUserUid, safeStorage.getCachedProfile(), isFcm = true)
            }

            allDone
        } catch (e: Exception) {
            e.printStackTrace()
            val authFailed = !currentUserUid.isNullOrBlank() && verifyAuthOrTriggerPrompt(context, currentUserUid, e)
            if (!authFailed && triggerRetryOnFailure) {
                scheduleRetry(context, currentUserUid, safeStorage.getCachedProfile(), isFcm = true)
            }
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

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storageKey = "last_user_refresh_and_sync_time_$currentUserUid"
        val legacyStorageKey = "last_unified_10h_refresh_sync_time_v2_$currentUserUid"

        timerJob = scope.launch(Dispatchers.IO) {
            while (true) {
                val now = System.currentTimeMillis()
                val lastTimeStr = prefs.getString(storageKey, null) ?: prefs.getString(legacyStorageKey, null)
                val lastTime = lastTimeStr?.toLongOrNull() ?: 0L
                val elapsed = if (lastTime > 0) (now - lastTime).coerceAtLeast(0L) else TEN_HOURS_MS
                val remaining10h = if (elapsed >= TEN_HOURS_MS) 0L else TEN_HOURS_MS - elapsed

                if (remaining10h > 0L) {
                    delay(remaining10h)
                }

                val latestProfile = SafeStorage.getInstance(context).getCachedProfile() ?: currentProfile
                executeUnifiedRefreshAndSync(
                    context = context,
                    currentUserUid = currentUserUid,
                    currentProfile = latestProfile,
                    reason = "10_hour_sync"
                )
                delay(60_000L) // Safety buffer after executing sync
            }
        }
    }

    fun stopAutoTimer() {
        timerJob?.cancel()
        timerJob = null
        retryJob?.cancel()
        retryJob = null
    }
}

