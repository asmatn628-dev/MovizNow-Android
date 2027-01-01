package com.moviznow.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.moviznow.app.data.model.ClickHistoryEntry
import com.moviznow.app.data.model.CompactUserReviewEntry
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.InAppNotification
import com.moviznow.app.data.model.MovieRequestRecord
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.ReportedLinkRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.model.WhitelistedPhoneRecord
import com.moviznow.app.data.util.AnalyticsHelper
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.ClickHistoryUtils
import com.moviznow.app.data.util.DeviceInfoUtils
import com.moviznow.app.data.util.PendingClickHistoryDelta
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.data.util.UsersUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class FirestoreRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("moviznow_prefs", Context.MODE_PRIVATE)

    private val safeStorage = SafeStorage.getInstance(context)

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    
    // Connect explicitly to named Firestore database configured in resources
    private val firestore: FirebaseFirestore by lazy {
        val dbId = context.applicationContext.getString(com.moviznow.app.R.string.firestore_database_id)
        FirebaseFirestore.getInstance(FirebaseApp.getInstance(), dbId)
    }

    private val _currentUserProfile = MutableStateFlow<UserProfile?>(null)
    val currentUserProfile: StateFlow<UserProfile?> = _currentUserProfile.asStateFlow()

    private val _isProfileSyncing = MutableStateFlow(false)
    val isProfileSyncing: StateFlow<Boolean> = _isProfileSyncing.asStateFlow()

    private val _authErrorMessage = MutableStateFlow<String?>(null)
    val authErrorMessage: StateFlow<String?> = _authErrorMessage.asStateFlow()

    fun clearAuthError() {
        _authErrorMessage.value = null
    }

    private val _localFavorites = MutableStateFlow<Set<String>>(loadStringSet("favorites"))
    val localFavorites: StateFlow<Set<String>> = _localFavorites.asStateFlow()

    private val _localWatchLater = MutableStateFlow<Set<String>>(loadStringSet("watch_later"))
    val localWatchLater: StateFlow<Set<String>> = _localWatchLater.asStateFlow()

    private val _localWatched = MutableStateFlow<Set<String>>(loadStringSet("watched"))
    val localWatched: StateFlow<Set<String>> = _localWatched.asStateFlow()

    private val _recentlyViewed = MutableStateFlow<List<String>>(loadStringList("recently_viewed"))
    val recentlyViewed: StateFlow<List<String>> = _recentlyViewed.asStateFlow()

    private val _notifications = MutableStateFlow<List<InAppNotification>>(emptyList())
    val notifications: StateFlow<List<InAppNotification>> = _notifications.asStateFlow()

    private val profileSyncMutex = Mutex()

    @Volatile
    var lastProfileFetchException: Exception? = null
        private set

    @Volatile
    var lastNotifFetchException: Exception? = null
        private set

    @Volatile
    var lastProfileDeletedOrMissing: Boolean = false
        private set

    @Volatile
    private var lastFetchedUserUid: String? = null

    @Volatile
    private var lastFetchedServerMap: Map<String, Any>? = null

    @Volatile
    private var lastFetchedServerAtMs: Long = 0L

    fun getRecentServerUserMap(uid: String, maxAgeMs: Long = 15_000L): Map<String, Any>? {
        if (uid.isBlank() || lastFetchedUserUid != uid) return null
        val map = lastFetchedServerMap ?: return null
        return if (System.currentTimeMillis() - lastFetchedServerAtMs <= maxAgeMs) map else null
    }

    fun updateLastFetchedServerMap(uid: String, map: Map<String, Any>) {
        if (uid.isBlank()) return
        lastFetchedUserUid = uid
        lastFetchedServerMap = map
        lastFetchedServerAtMs = System.currentTimeMillis()
    }

    @Volatile
    private var prevAuthListenerUid: String? = null

    @Volatile
    private var hasObservedSignedOutAuth: Boolean = false

    private val localWatchLaterReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: android.content.Intent?) {
            val refreshedSet = loadStringSet("watch_later")
            _localWatchLater.value = refreshedSet
            _currentUserProfile.value?.let { current ->
                val updated = current.copy(watchLater = refreshedSet.toList())
                _currentUserProfile.value = updated
                safeStorage.setCachedProfile(updated)
            }
        }
    }

    init {
        // 1. Instant 0ms startup load from local cache (NO direct Firestore listeners)
        loadCachedData()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                context.applicationContext,
                localWatchLaterReceiver,
                android.content.IntentFilter(com.moviznow.app.data.service.UserNotificationActionReceiver.ACTION_LOCAL_WATCH_LATER_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        // 2. Listen to Firebase Auth state and immediately fetch user profile on sign-in
        auth.addAuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user != null) {
                val cached = safeStorage.getCachedProfile()
                val hasMatchingCache = cached != null && (cached.uid == user.uid || (!user.email.isNullOrBlank() && cached.email.equals(user.email, ignoreCase = true)))
                val isNewLoginTransition = !hasMatchingCache || hasObservedSignedOutAuth || (prevAuthListenerUid != null && prevAuthListenerUid != user.uid)
                hasObservedSignedOutAuth = false
                prevAuthListenerUid = user.uid
                if (hasMatchingCache && cached != null) {
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(cached)
                    _currentUserProfile.value = normalized
                    applyProfileToLocalState(normalized)
                } else {
                    _isProfileSyncing.value = true
                }

                if (safeStorage.getItem("android_flag_synced_${user.uid}") != "true") {
                    safeStorage.setPendingUserUpdate(user.uid, mapOf("android" to true))
                }

                // Re-filter cached notifications for signed-in user
                safeStorage.getCachedNotifications()?.let { cachedList ->
                    _notifications.value = filterNotificationsForUser(cachedList, user.uid)
                }

                // Fetch fresh profile immediately ONLY on new sign-in / missing cache or pending FCM profile update;
                // otherwise let RefreshAppDataManager enforce the 10-hour cooldown without wasted startup reads.
                CoroutineScope(Dispatchers.IO).launch {
                    val hasDirtyProfileScope = safeStorage.hasPendingFcmDirtyScope("profile")
                    if (!hasMatchingCache || hasDirtyProfileScope) {
                        if (!hasMatchingCache || cached?.role == "user" || cached?.status == "pending" || cached?.status == "expired") {
                            _isProfileSyncing.value = true
                        }
                        try {
                            val ok = fetchUserProfileDirect(user.uid)
                            if (ok) {
                                _authErrorMessage.value = null
                                if (hasDirtyProfileScope) {
                                    safeStorage.clearFcmDirtyScopes(setOf("profile"))
                                }
                            } else if (!hasMatchingCache) {
                                val fetchErr = lastProfileFetchException
                                if (isQuotaExceededException(fetchErr)) {
                                    _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                                    safeStorage.clearCachedProfile()
                                    _currentUserProfile.value = null
                                    auth.signOut()
                                    return@launch
                                } else if (lastProfileDeletedOrMissing) {
                                    _authErrorMessage.value = "Your account has been deleted or deactivated. Please contact admin."
                                    safeStorage.clearCachedProfile()
                                    _currentUserProfile.value = null
                                    auth.signOut()
                                    return@launch
                                }
                            }
                        } finally {
                            _isProfileSyncing.value = false
                        }
                    }

                    // Rotate FCM token on fresh login transitions; otherwise verify missing slot in Firestore
                    val syncedProfile = _currentUserProfile.value
                    com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                        context = context,
                        explicitUserId = syncedProfile?.uid ?: user.uid,
                        explicitUserEmail = syncedProfile?.email?.takeIf { it.isNotBlank() } ?: user.email,
                        forceFirestoreSync = isNewLoginTransition,
                        rotateToken = isNewLoginTransition
                    )

                    com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                        context = context,
                        currentUserUid = user.uid,
                        currentProfile = _currentUserProfile.value,
                        reason = "auth_changed"
                    )
                }
            } else {
                hasObservedSignedOutAuth = true
                prevAuthListenerUid = null
                val hadUnexpectedCachedUser = safeStorage.getCachedProfile()?.let { !it.uid.startsWith("user_") } == true
                if (hadUnexpectedCachedUser) {
                    com.moviznow.app.data.updater.RefreshAppDataManager.triggerAuthRequired(
                        "Your session has expired or needs verification. Please sign in again to continue syncing."
                    )
                }
                _isProfileSyncing.value = false
                _currentUserProfile.value = null
                safeStorage.getCachedNotifications()?.let { cachedList ->
                    _notifications.value = filterNotificationsForUser(cachedList, null)
                }
            }
        }
    }

    private fun loadCachedData() {
        // Load cached profile first so UID is known for notification filtering
        val cachedProf = safeStorage.getCachedProfile()
        if (cachedProf != null && cachedProf.uid.isNotEmpty()) {
            val normalized = UsersUtils.normalizeUserStatusAndExpiry(cachedProf)
            _currentUserProfile.value = normalized
            applyProfileToLocalState(normalized)
        }

        // Load cached FCM notifications filtered for current user / guest (zero Firestore reads)
        val cachedNotifs = safeStorage.getCachedNotifications()
        if (!cachedNotifs.isNullOrEmpty()) {
            val uid = _currentUserProfile.value?.uid ?: auth.currentUser?.uid
            _notifications.value = filterNotificationsForUser(cachedNotifs, uid)
        }
    }

    fun appendReceivedNotification(notification: InAppNotification) {
        val all = safeStorage.addReceivedNotification(notification)
        val uid = _currentUserProfile.value?.uid ?: auth.currentUser?.uid
        _notifications.value = filterNotificationsForUser(all, uid)
    }

    private fun filterNotificationsForUser(
        all: List<InAppNotification>,
        uid: String?
    ): List<InAppNotification> {
        val isSignedIn = !uid.isNullOrBlank()
        return all.filter { n ->
            if (n.targetAudience == "registered" && !isSignedIn) return@filter false
            if (n.targetAudience == "guests" && isSignedIn) return@filter false
            val isTargeted = !n.targetUserId.isNullOrBlank() ||
                    n.targetUserIds.isNotEmpty() ||
                    n.targetAudience == "specific"
            if (isTargeted) {
                if (!isSignedIn) return@filter false
                return@filter n.targetUserId == uid || n.targetUserIds.contains(uid)
            }
            true
        }.sortedByDescending { ChunkMetaUtils.parseVersionTime(it.createdAt) }
    }

    private fun applyProfileToLocalState(profile: UserProfile) {
        if (profile.favorites.isNotEmpty()) {
            _localFavorites.value = profile.favorites.toSet()
            saveStringSet("favorites", profile.favorites.toSet())
        }
        if (profile.watchLater.isNotEmpty()) {
            _localWatchLater.value = profile.watchLater.toSet()
            saveStringSet("watch_later", profile.watchLater.toSet())
        }
        if (profile.watched.isNotEmpty()) {
            _localWatched.value = profile.watched.toSet()
            saveStringSet("watched", profile.watched.toSet())
        }
    }

    private fun isGenericPlaceholderName(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val trimmed = name.trim()
        return trimmed.equals("No Name", ignoreCase = true) ||
            trimmed.equals("Member", ignoreCase = true) ||
            trimmed.equals("User", ignoreCase = true) ||
            trimmed.equals("Movie Fan", ignoreCase = true) ||
            trimmed.equals("MovizNow Member", ignoreCase = true) ||
            trimmed.equals("null", ignoreCase = true) ||
            trimmed.equals("undefined", ignoreCase = true) ||
            trimmed.startsWith("User (", ignoreCase = true)
    }

    private fun getRoleRank(role: String?): Int = when (role?.trim()?.lowercase()) {
        "owner" -> 100
        "admin" -> 90
        "manager" -> 80
        "user_manager" -> 75
        "content_manager" -> 70
        "editor" -> 70
        "vip" -> 65
        "basic" -> 55
        "selected_content" -> 50
        "trial" -> 30
        "user" -> 10
        else -> 0
    }

    private fun getStatusRank(status: String?): Int = when (status?.trim()?.lowercase()) {
        "active" -> 100
        "pending" -> 50
        "expired" -> 20
        "suspended" -> 0
        "deleted" -> -1
        else -> 0
    }

    private fun parseExpirySortMillis(expiry: String?): Long {
        if (expiry.isNullOrBlank()) return 0L
        val trimmed = expiry.trim()
        if (trimmed.equals("null", ignoreCase = true)) return 0L
        if (trimmed.equals("lifetime", ignoreCase = true)) return Long.MAX_VALUE
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "dd-MM-yyyy"
        )
        for (p in patterns) {
            try {
                val sdf = java.text.SimpleDateFormat(p, java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(trimmed.take(24))
                if (parsed != null) return parsed.time
            } catch (_: Exception) {}
        }
        return 0L
    }

    private fun jsonObjectToMap(obj: org.json.JSONObject): Map<String, Any> {
        val map = mutableMapOf<String, Any>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            if (v != null && v != org.json.JSONObject.NULL) {
                map[k] = when (v) {
                    is org.json.JSONObject -> jsonObjectToMap(v)
                    is org.json.JSONArray -> (0 until v.length()).mapNotNull { idx ->
                        val item = v.opt(idx)
                        when (item) {
                            null, org.json.JSONObject.NULL -> null
                            is org.json.JSONObject -> jsonObjectToMap(item)
                            else -> item
                        }
                    }
                    else -> v
                }
            }
        }
        return map
    }

    private fun lookupCandidateUsersViaBackend(identifier: String): List<Pair<String, Map<String, Any>>> {
        val clean = identifier.trim()
        if (clean.isBlank()) return emptyList()
        return try {
            val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/email/account-lookup"))
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = org.json.JSONObject().apply {
                put("identifier", clean)
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code == 429 || code == 503) {
                val errJson = runCatching { org.json.JSONObject(body) }.getOrNull()
                val errCode = errJson?.optString("code", "").orEmpty()
                if (code == 429 || errCode.equals("resource-exhausted", ignoreCase = true) || isQuotaExceededException(IllegalStateException(body))) {
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                }
                return emptyList()
            }
            if (code !in 200..299 || body.isBlank()) return emptyList()

            val json = org.json.JSONObject(body)
            if (json.optString("code", "").equals("resource-exhausted", ignoreCase = true)) {
                throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
            }
            val arr = json.optJSONArray("users") ?: return emptyList()
            val results = mutableListOf<Pair<String, Map<String, Any>>>()
            for (i in 0 until arr.length()) {
                val uObj = arr.optJSONObject(i) ?: continue
                val uId = uObj.optString("uid", "").trim()
                if (uId.isNotBlank()) {
                    results.add(uId to jsonObjectToMap(uObj))
                }
            }
            results
        } catch (e: Exception) {
            if (isQuotaExceededException(e)) {
                throw e
            }
            emptyList()
        }
    }

    private suspend fun cleanupMergedDuplicateUsers(targetUid: String, oldDocIds: List<String>, targetPhone: String) {
        val cleanOldIds = oldDocIds.map { it.trim() }.filter { it.isNotBlank() && it != targetUid }.distinct()
        if (cleanOldIds.isEmpty()) return

        // 1. Migrate whitelisted_phones entries pointing to oldDocIds -> targetUid
        try {
            val wlRef = firestore.collection("settings").document("whitelisted_phones")
            val wlSnap = wlRef.get().await()
            if (wlSnap.exists()) {
                val wlData = wlSnap.data ?: emptyMap()
                val rawNumbers = (wlData["numbers"] as? List<*>)
                    ?: (wlData["phones"] as? List<*>)
                    ?: emptyList<Any>()
                val oldSet = cleanOldIds.toSet()
                var changed = false
                val nextNumbers = mutableListOf<String>()
                val seenTargetPhones = mutableSetOf<String>()
                for (item in rawNumbers) {
                    val (p, existingUid) = parseWhitelistedEntry(item)
                    if (p.isBlank()) continue
                    if (existingUid != null && oldSet.contains(existingUid)) {
                        changed = true
                        if (seenTargetPhones.add(p)) {
                            nextNumbers.add("$p:$targetUid")
                        }
                    } else if (existingUid == targetUid) {
                        if (seenTargetPhones.add(p)) {
                            nextNumbers.add("$p:$targetUid")
                        } else {
                            changed = true
                        }
                    } else if (!existingUid.isNullOrBlank()) {
                        nextNumbers.add("$p:$existingUid")
                    } else {
                        nextNumbers.add(p)
                    }
                }
                if (changed) {
                    wlRef.set(
                        mapOf(
                            "numbers" to nextNumbers.distinct(),
                            "updatedAt" to ChunkMetaUtils.getUtcVersion()
                        ),
                        com.google.firebase.firestore.SetOptions.merge()
                    ).await()
                }
            }
        } catch (_: Exception) {}
        if (targetPhone.isNotBlank()) {
            val ownHasPassword = _currentUserProfile.value?.hasPassword == true
            if (ownHasPassword) {
                runCatching { linkPhoneToUid(targetPhone, targetUid) }
            }
        }

        // 2. Delete old duplicate user documents (directly if admin, plus authenticated Admin SDK endpoint for all users)
        for (oldId in cleanOldIds) {
            runCatching {
                firestore.collection("users").document(oldId).delete().await()
            }
        }

        try {
            val idToken = auth.currentUser?.getIdToken(false)?.await()?.token
            if (!idToken.isNullOrBlank()) {
                val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/email/merge-duplicate-users"))
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
                val payload = org.json.JSONObject().apply {
                    put("oldDocIds", org.json.JSONArray(cleanOldIds))
                }
                conn.outputStream.use { os ->
                    os.write(payload.toString().toByteArray(Charsets.UTF_8))
                }
                conn.responseCode
                conn.disconnect()
            }
        } catch (_: Exception) {}
    }

    private fun mergeMatchedUserMaps(
        targetUid: String,
        orderedDocs: List<Pair<String, Map<String, Any>>>,
        fallbackEmail: String,
        fallbackPhone: String,
        fallbackName: String,
        fallbackPhoto: String,
        isGoogle: Boolean,
        hasPasswordAuth: Boolean
    ): MutableMap<String, Any?> {
        val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
        val combined = mutableMapOf<String, Any?>()

        // Apply older docs first, then targetUid doc so targetUid stays base for miscellaneous keys
        val sortedForScalarBase = orderedDocs.sortedBy { if (it.first == targetUid) 1 else 0 }
        val legacyKeysToStrip = setOf(
            "fcmToken", "webFcmToken", "androidFcmToken", "androidAdminFcmToken",
            "fcmTokenUpdatedAt", "androidAdminFcmTokenUpdatedAt", "web_link_clicked",
            "lastSyncTime", "notificationPreferences", "notification", "isFcmDisabled"
        )
        sortedForScalarBase.forEach { (_, d) ->
            d.forEach { (k, v) -> if (k !in legacyKeysToStrip) combined[k] = v }
        }

        val ownDoc = orderedDocs.firstOrNull { it.first == targetUid }?.second
        val parsedList = orderedDocs.map { (id, d) -> parseUserProfileFromData(id, d) }

        val cleanFallbackEmail = fallbackEmail.trim().lowercase()
        val resolvedEmail = parsedList
            .map { it.email.trim() }
            .firstOrNull { it.isNotBlank() && it.contains("@") && !it.endsWith("@moviznow.com", ignoreCase = true) }
            ?: cleanFallbackEmail.takeIf { it.isNotBlank() && !it.endsWith("@moviznow.com") }
            ?: parsedList.map { it.email.trim() }.firstOrNull { it.isNotBlank() }
            ?: cleanFallbackEmail
        val resolvedEmailLower = resolvedEmail.lowercase().trim()

        val resolvedPhone = listOf(
            ownDoc?.get("phone") as? String,
            fallbackPhone,
            *parsedList.map { it.phone }.toTypedArray()
        ).mapNotNull { raw ->
            val t = raw?.trim().orEmpty()
            if (t.isBlank()) null else standardizePhone(t).ifBlank { t }
        }.firstOrNull().orEmpty()

        val resolvedName = listOf(
            ownDoc?.get("displayName") as? String,
            fallbackName,
            *parsedList.map { it.displayName }.toTypedArray()
        ).mapNotNull { it?.trim() }.firstOrNull { !isGenericPlaceholderName(it) }.orEmpty()

        val resolvedPhoto = listOf(
            fallbackPhoto,
            *parsedList.map { it.photoURL }.toTypedArray()
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val resolvedCity = parsedList.map { it.city.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val resolvedDob = parsedList.map { it.dateOfBirth.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val resolvedGender = parsedList.map { it.gender.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()

        val isOwner = UsersUtils.OWNER_EMAILS.contains(resolvedEmailLower)
        val isAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(resolvedEmailLower)

        var bestRole = "user"
        var bestRoleRank = 0
        var bestStatus = "pending"
        var bestStatusRank = -2
        var bestExpiry: String? = null
        var bestExpiryMs = 0L

        for ((idx, parsed) in parsedList.withIndex()) {
            val rawMap = orderedDocs[idx].second
            val docRole = (rawMap["role"] as? String)?.trim()?.lowercase().orEmpty()
            val roleCandidate = docRole.ifBlank { parsed.role.lowercase() }
            val rRank = getRoleRank(roleCandidate)
            if (rRank > bestRoleRank) {
                bestRoleRank = rRank
                bestRole = roleCandidate
            }

            val rawStatus = (rawMap["status"] as? String)?.trim()?.lowercase().orEmpty()
            if (rawStatus.isNotBlank() && rawStatus != "null") {
                val sRank = getStatusRank(rawStatus)
                if (sRank > bestStatusRank) {
                    bestStatusRank = sRank
                    bestStatus = rawStatus
                }
            }

            val exp = parsed.expiryDate?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            if (exp != null) {
                val ms = parseExpirySortMillis(exp)
                if (exp.equals("lifetime", ignoreCase = true)) {
                    bestExpiry = "Lifetime"
                    bestExpiryMs = Long.MAX_VALUE
                } else if (ms > bestExpiryMs || bestExpiry == null) {
                    bestExpiry = exp
                    bestExpiryMs = ms
                }
            }
        }

        if (isOwner) {
            bestRole = "owner"
            bestStatus = "active"
            bestExpiry = "Lifetime"
        } else if (isAdmin) {
            bestRole = "admin"
            bestStatus = "active"
            bestExpiry = bestExpiry ?: "Lifetime"
        } else if (bestRole == "owner" || bestRole == "admin") {
            bestStatus = "active"
            bestExpiry = bestExpiry ?: "Lifetime"
        } else if (bestExpiry != null) {
            val validFuture = bestExpiry.equals("lifetime", ignoreCase = true) || !UsersUtils.isUserExpired(bestExpiry)
            if (validFuture && bestStatus != "suspended" && bestStatus != "deleted") {
                bestStatus = "active"
                if (bestRole == "user") bestRole = "vip"
                if (bestExpiry.equals("lifetime", ignoreCase = true)) bestExpiry = "Lifetime"
            } else if (!validFuture && bestStatus != "suspended" && bestStatus != "deleted") {
                bestStatus = "expired"
            }
        } else if (bestStatusRank < 0) {
            // New user or missing status without expiry -> strictly pending + null expiry
            bestStatus = "pending"
        }

        val favorites = parsedList.flatMap { it.favorites }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val watchLater = parsedList.flatMap { it.watchLater }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val watched = parsedList.flatMap { it.watched }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val assignedContent = parsedList.flatMap { it.assignedContent }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val upcomingSubscriptions = parsedList.flatMap { it.upcomingSubscriptions }.map { it.trim() }.filter { it.isNotBlank() }.distinct()

        val rawOrdersCombined = linkedMapOf<String, Map<String, Any>>()
        orderedDocs.forEach { (_, d) ->
            (d["orders"] as? List<*>)?.forEach { item ->
                val rawMap = item as? Map<*, *> ?: return@forEach
                val minimal = toMinimalOrderMapFromRaw(rawMap)
                val orderId = (minimal["id"] as? String).orEmpty()
                if (orderId.isNotBlank()) {
                    val existing = rawOrdersCombined[orderId]
                    val existingSt = ((existing?.get("st") ?: existing?.get("status")) as? String).orEmpty()
                    val newSt = ((minimal["st"] ?: minimal["status"]) as? String).orEmpty()
                    if (existing == null || (existingSt == "pending" && newSt != "pending")) {
                        rawOrdersCombined[orderId] = minimal
                    }
                }
            }
        }

        val mergedRequests = linkedMapOf<String, Map<String, Any>>()
        orderedDocs.forEach { (_, d) ->
            (d["movieRequests"] as? List<*>)?.forEach { item ->
                val m = item as? Map<*, *> ?: return@forEach
                val title = (m["title"] as? String).orEmpty().trim()
                val type = (m["type"] as? String).orEmpty().ifBlank { "movie" }
                val id = (m["id"] as? String).orEmpty().trim()
                val key = id.ifBlank { "${title.lowercase()}|${type.lowercase()}" }
                if (key.isNotBlank() && !mergedRequests.containsKey(key)) {
                    val cleanMap = mutableMapOf<String, Any>()
                    m.forEach { (k, v) -> if (k != null && v != null) cleanMap[k.toString()] = v }
                    mergedRequests[key] = cleanMap
                }
            }
        }

        val mergedReportedList = ClickHistoryUtils.mergeReportedLinksWithServer(
            serverRaw = orderedDocs.flatMap { (_, d) -> (d["reported_links"] as? List<*>) ?: emptyList() },
            pendingRaw = emptyList(),
            defaultPlatform = "a"
        )

        val earliestCreatedAt = orderedDocs
            .mapNotNull { (_, d) -> (d["createdAt"] as? String)?.trim()?.takeIf { it.isNotBlank() } }
            .minOrNull()
            ?: nowUtc

        val anyGoogle = isGoogle || parsedList.any { it.isGoogleUser || it.provider == "google.com" }
        val resolvedProvider = if (anyGoogle) {
            "google.com"
        } else {
            parsedList.map { it.provider.trim() }.firstOrNull { it.isNotBlank() }
                ?: if (hasPasswordAuth) "password" else ""
        }

        val hasPasswordMerged = hasPasswordAuth || parsedList.any { it.hasPassword }
        val requireResetMerged = (ownDoc?.get("requirePasswordReset") as? Boolean)
            ?: parsedList.any { it.requirePasswordReset }
        val trialMerged = parsedList.any { it.trialActivated }
        val conshareMerged = parsedList.any { it.conshare }

        combined["uid"] = targetUid
        combined["email"] = resolvedEmail
        combined["displayName"] = resolvedName
        combined["phone"] = resolvedPhone
        if (resolvedPhoto.isNotBlank()) {
            combined["photoURL"] = resolvedPhoto
        }
        if (resolvedCity.isNotBlank()) combined["city"] = resolvedCity
        if (resolvedDob.isNotBlank()) {
            combined["dob"] = resolvedDob
        }
        if (resolvedGender.isNotBlank()) combined["gender"] = resolvedGender
        combined["role"] = bestRole
        combined["status"] = bestStatus
        combined["expiryDate"] = bestExpiry
        combined["hasPassword"] = hasPasswordMerged
        combined["requirePasswordReset"] = requireResetMerged
        combined["trialActivated"] = trialMerged
        combined["conshare"] = conshareMerged
        combined["isGoogleUser"] = anyGoogle
        combined["provider"] = resolvedProvider
        combined["favorites"] = favorites
        combined["watchLater"] = watchLater
        combined["watched"] = watched
        combined["assignedContent"] = assignedContent
        combined["upcomingSubscriptions"] = upcomingSubscriptions
        val mergedReviews = linkedMapOf<String, Any>()
        var newestRu = ""
        var newestRuMs = 0L
        orderedDocs.forEach { (_, d) ->
            val revMap = d["reviews"] as? Map<*, *>
            val candidateRu = ((revMap?.get("ru") as? String) ?: (d["ru"] as? String)).orEmpty().trim()
            if (candidateRu.isNotBlank()) {
                val candidateMs = parseExpirySortMillis(candidateRu)
                if (candidateMs > newestRuMs || (newestRu.isBlank() && candidateMs > 0L)) {
                    newestRuMs = candidateMs
                    newestRu = candidateRu
                } else if (newestRu.isBlank()) {
                    newestRu = candidateRu
                }
            }
            revMap?.forEach { (rawId, rawVal) ->
                val id = rawId?.toString()?.trim().orEmpty()
                if (id == "ru") return@forEach
                val m = rawVal as? Map<*, *> ?: return@forEach
                val t = ((m["t"] as? String) ?: (m["text"] as? String)).orEmpty().trim()
                val u = ((m["u"] as? String) ?: (m["date"] as? String)).orEmpty().trim()
                val r = ((m["r"] as? Number) ?: (m["rating"] as? Number))?.toInt()?.coerceIn(1, 5) ?: 5
                if (id.isNotBlank() && t.isNotBlank()) {
                    mergedReviews[id] = mapOf("u" to u.ifBlank { nowUtc }, "t" to t, "r" to r)
                }
            }
        }
        if (newestRu.isNotBlank()) {
            mergedReviews["ru"] = newestRu
        }
        if (mergedReviews.isNotEmpty()) {
            combined["reviews"] = mergedReviews
        }
        val mergedClickHistory = ClickHistoryUtils.mergeClickHistoryWithServer(
            serverHistory = orderedDocs.flatMap { (_, d) -> (d["clickHistory"] as? List<*>) ?: emptyList() },
            localHistory = emptyList(),
            pendingDeltas = null,
            maxItems = ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS,
            defaultPlatform = "android",
            skipWebTagged = true
        )
        val mergedWebClickHistory = ClickHistoryUtils.mergeClickHistoryWithServer(
            serverHistory = orderedDocs.flatMap { (_, d) ->
                ((d["web_clickHistory"] as? List<*>) ?: emptyList<Any?>()) +
                    ((d["web_link_clicked"] as? List<*>) ?: emptyList<Any?>())
            },
            localHistory = emptyList(),
            pendingDeltas = null,
            maxItems = ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS,
            defaultPlatform = "web",
            skipWebTagged = false
        )

        if (rawOrdersCombined.isNotEmpty() || combined.containsKey("orders")) {
            combined["orders"] = rawOrdersCombined.values.toList()
        }
        if (mergedRequests.isNotEmpty() || combined.containsKey("movieRequests")) {
            combined["movieRequests"] = mergedRequests.values.toList()
        }
        if (mergedReportedList.isNotEmpty() || combined.containsKey("reported_links")) {
            combined["reported_links"] = mergedReportedList
        }
        if (mergedClickHistory.isNotEmpty() || combined.containsKey("clickHistory")) {
            combined["clickHistory"] = ClickHistoryUtils.toFirestoreList(mergedClickHistory, defaultPlatform = "android")
        }
        if (mergedWebClickHistory.isNotEmpty() || combined.containsKey("web_clickHistory") || combined.containsKey("web_link_clicked")) {
            combined["web_clickHistory"] = ClickHistoryUtils.toFirestoreList(mergedWebClickHistory, defaultPlatform = "web")
        }
        val mergedNotifMap = mutableMapOf<String, Any>()
        parsedList.mapNotNull { it.notificationPreferences }.forEach { prefs ->
            prefs["fcm"]?.let { mergedNotifMap["fcm"] = it }
            prefs["email"]?.let { mergedNotifMap["email"] = it }
            prefs["androidChannels"]?.let { mergedNotifMap["androidChannels"] = it }
        }
        if (mergedNotifMap.isNotEmpty()) {
            combined["np"] = prefsToCompactNp(mergedNotifMap)
        }
        val localCachedForTarget = safeStorage.getCachedProfile()?.takeIf { it.uid == targetUid }
        val totalWebTime = orderedDocs.sumOf { (_, d) ->
            (d["timeSpent"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        }
        val mergedWebTime = maxOf(totalWebTime, localCachedForTarget?.timeSpent ?: 0L)
        if (mergedWebTime > 0L || orderedDocs.any { (_, d) -> d.containsKey("timeSpent") }) {
            combined["timeSpent"] = mergedWebTime
        }
        val totalAndroidTime = orderedDocs.sumOf { (_, d) ->
            (d["android_timeSpent"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        }
        val mergedAndroidTime = maxOf(totalAndroidTime, localCachedForTarget?.android_timeSpent ?: 0L)
        if (mergedAndroidTime > 0L || orderedDocs.any { (_, d) -> d.containsKey("android_timeSpent") }) {
            combined["android_timeSpent"] = mergedAndroidTime
        }
        val totalSessions = orderedDocs.sumOf { (_, d) ->
            (d["sessionsCount"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        }
        if (totalSessions > 0L || orderedDocs.any { (_, d) -> d.containsKey("sessionsCount") }) {
            combined["sessionsCount"] = totalSessions
        }
        combined["createdAt"] = earliestCreatedAt
        combined["updatedAt"] = nowUtc
        combined["lastActive"] = nowUtc
        combined["android"] = true
        val currentAndroidDevice = DeviceInfoUtils.getAndroidDeviceInfo(context)
        combined["device"] = DeviceInfoUtils.mergeDeviceRawList(
            orderedDocs.map { it.second["device"] },
            currentAndroidDevice
        )

        return combined
    }

    fun syncCachedProfileFromStorage(uid: String) {
        if (uid.isBlank()) return
        val cached = safeStorage.getCachedProfile() ?: return
        if (cached.uid == uid) {
            val normalized = UsersUtils.normalizeUserStatusAndExpiry(cached)
            _currentUserProfile.value = normalized
            applyProfileToLocalState(normalized)
        }
    }

    private data class ServerDocFetchResult(
        val snapshot: com.google.firebase.firestore.DocumentSnapshot?,
        val confirmedFromServer: Boolean,
        val serverError: Exception? = null
    )

    private suspend fun fetchUserDocPreferServerWithError(uid: String): ServerDocFetchResult {
        val docRef = firestore.collection("users").document(uid)
        return try {
            val serverSnap = docRef.get(Source.SERVER).await()
            ServerDocFetchResult(serverSnap, true, null)
        } catch (serverErr: Exception) {
            val fallbackSnap = runCatching { docRef.get().await() }.getOrNull()
            ServerDocFetchResult(fallbackSnap, false, serverErr)
        }
    }

    private suspend fun fetchUserDocPreferServer(uid: String): Pair<com.google.firebase.firestore.DocumentSnapshot?, Boolean> {
        val res = fetchUserDocPreferServerWithError(uid)
        return res.snapshot to res.confirmedFromServer
    }

    /**
     * Direct one-shot fetch of user profile from Firestore with same-email/phone merge
     * and safe initialization (role='user', status='pending', expiryDate=null for new users).
     */
    suspend fun fetchUserProfileDirect(uid: String): Boolean = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext false
        profileSyncMutex.withLock {
            lastProfileFetchException = null
            lastProfileDeletedOrMissing = false
            try {
                val currentUser = auth.currentUser
                val rawAuthEmail = if (currentUser?.uid == uid) currentUser.email?.trim().orEmpty() else ""
                val cleanAuthEmail = rawAuthEmail.lowercase().takeIf { it.contains("@") && !it.endsWith("@moviznow.com") }.orEmpty()
                val isGoogleProvider = currentUser?.uid == uid && currentUser.providerData.any { it.providerId == "google.com" }
                val hasPasswordProvider = currentUser?.uid == uid && currentUser.providerData.any { it.providerId == "password" }
                val authName = if (currentUser?.uid == uid) currentUser.displayName?.trim().orEmpty() else ""
                val authPhoto = if (currentUser?.uid == uid) {
                    com.moviznow.app.data.util.GoogleProfileFetcher.upgradeGooglePhotoUrl(currentUser.photoUrl?.toString())
                } else ""

                val ownRes = fetchUserDocPreferServerWithError(uid)
                val ownSnap = ownRes.snapshot
                val ownConfirmedFromServer = ownRes.confirmedFromServer
                val ownServerError = ownRes.serverError
                val ownData = if (ownSnap != null && ownSnap.exists()) ownSnap.data else null
                val ownEmail = (ownData?.get("email") as? String)?.trim()?.lowercase()
                    ?.takeIf { it.contains("@") && !it.endsWith("@moviznow.com") }
                    .orEmpty()
                val lookupEmail = cleanAuthEmail.ifBlank { ownEmail }

                val rawAuthPhone = if (currentUser?.uid == uid) currentUser.phoneNumber.orEmpty() else ""
                val ownPhone = (ownData?.get("phone") as? String).orEmpty()
                val dummyPhone = if (rawAuthEmail.lowercase().endsWith("@moviznow.com")) {
                    rawAuthEmail.substringBefore("@")
                } else ""
                val lookupPhone = listOf(rawAuthPhone, ownPhone, dummyPhone)
                    .mapNotNull { raw ->
                        val t = raw.trim()
                        if (t.isBlank()) null else standardizePhone(t).ifBlank { t }
                    }
                    .firstOrNull().orEmpty()

                // Collect ALL existing Firestore user documents matching email or phone
                val matchedDocsById = linkedMapOf<String, Map<String, Any>>()
                if (ownData != null) {
                    matchedDocsById[uid] = ownData
                }

                // If this user has already been verified as a single canonical users/{uid} doc for the current email+phone,
                // skip extra Firestore queries, legacy doc read, and backend account-lookup calls (1 read instead of 4+ reads).
                val mergeCheckedKey = "profile_merged_checked_$uid"
                val mergeCheckedSignature = "$uid|$lookupEmail|$lookupPhone"
                val isMergeAlreadyVerified = ownData != null && safeStorage.getItem(mergeCheckedKey) == mergeCheckedSignature

                var mergeLookupQuotaError: Exception? = null
                if (!isMergeAlreadyVerified) {
                    // Direct Firestore queries (succeed for admins/staff; silently skipped for non-admins due to rules)
                    if (lookupEmail.isNotBlank()) {
                        try {
                            val lowerSnap = firestore.collection("users")
                                .whereEqualTo("email", lookupEmail)
                                .limit(5)
                                .get()
                                .await()
                            lowerSnap.documents.forEach { d ->
                                if (d.exists() && d.data != null) matchedDocsById[d.id] = d.data!!
                            }
                        } catch (e: Exception) {
                            if (isQuotaExceededException(e)) mergeLookupQuotaError = e
                        }

                        if (rawAuthEmail.isNotBlank() && rawAuthEmail != lookupEmail && !rawAuthEmail.lowercase().endsWith("@moviznow.com")) {
                            try {
                                val exactSnap = firestore.collection("users")
                                    .whereEqualTo("email", rawAuthEmail)
                                    .limit(5)
                                    .get()
                                    .await()
                                exactSnap.documents.forEach { d ->
                                    if (d.exists() && d.data != null) matchedDocsById[d.id] = d.data!!
                                }
                            } catch (e: Exception) {
                                if (isQuotaExceededException(e)) mergeLookupQuotaError = e
                            }
                        }

                        // Legacy email-keyed doc check (allowed for everyone by allow get)
                        try {
                            val legacyEmailDoc = firestore.collection("users").document(lookupEmail).get().await()
                            if (legacyEmailDoc.exists() && legacyEmailDoc.data != null) {
                                matchedDocsById[legacyEmailDoc.id] = legacyEmailDoc.data!!
                            }
                        } catch (e: Exception) {
                            if (isQuotaExceededException(e)) mergeLookupQuotaError = e
                        }
                    }

                    if (lookupPhone.isNotBlank()) {
                        try {
                            val phoneSnap = firestore.collection("users")
                                .whereEqualTo("phone", lookupPhone)
                                .limit(5)
                                .get()
                                .await()
                            phoneSnap.documents.forEach { d ->
                                if (d.exists() && d.data != null) matchedDocsById[d.id] = d.data!!
                            }
                        } catch (e: Exception) {
                            if (isQuotaExceededException(e)) mergeLookupQuotaError = e
                        }
                    }

                    // Server-assisted lookup for non-admin devices (finds all matching UIDs bypassing list rule)
                    val backendCandidates = mutableListOf<Pair<String, Map<String, Any>>>()
                    if (lookupEmail.isNotBlank()) {
                        backendCandidates.addAll(lookupCandidateUsersViaBackend(lookupEmail))
                    }
                    if (lookupPhone.isNotBlank()) {
                        backendCandidates.addAll(lookupCandidateUsersViaBackend(lookupPhone))
                    }

                    for ((candUid, fallbackMap) in backendCandidates) {
                        if (candUid.isBlank() || matchedDocsById.containsKey(candUid)) continue
                        val candDoc = try {
                            firestore.collection("users").document(candUid).get().await()
                        } catch (e: Exception) {
                            if (isQuotaExceededException(e)) mergeLookupQuotaError = e
                            null
                        }
                        if (candDoc != null && candDoc.exists() && candDoc.data != null) {
                            matchedDocsById[candUid] = candDoc.data!!
                        } else if (fallbackMap.isNotEmpty()) {
                            val candEmail = (fallbackMap["email"] as? String)?.trim()?.lowercase().orEmpty()
                            val candPhone = (fallbackMap["phone"] as? String)?.let { standardizePhone(it) }.orEmpty()
                            val emailOk = lookupEmail.isNotBlank() && candEmail == lookupEmail
                            val phoneOk = lookupPhone.isNotBlank() && candPhone == lookupPhone
                            if (emailOk || phoneOk) {
                                matchedDocsById[candUid] = fallbackMap
                            }
                        }
                    }
                }

                val oldDocIds = matchedDocsById.keys.filter { it != uid }

                if (ownData != null && oldDocIds.isEmpty()) {
                    safeStorage.setItem(mergeCheckedKey, mergeCheckedSignature)
                    // Single canonical existing doc users/{uid}
                    if ((ownData["android"] as? Boolean) != true) {
                        safeStorage.setPendingUserUpdate(uid, mapOf("android" to true))
                    } else {
                        safeStorage.setItem("android_flag_synced_$uid", "true")
                    }
                    val parsed = parseUserProfileFromData(uid, ownData)
                    val mergedPhoto = parsed.photoURL.ifBlank { authPhoto }
                    val cleanOwnEmail = parsed.email.ifBlank { rawAuthEmail }
                    val cachedLocalClicks = safeStorage.getCachedProfile()?.takeIf { it.uid == uid }?.clickHistory.orEmpty()
                    val pendingClickDeltas = safeStorage.getPendingClickHistory()
                    val effectiveClickHistory = if (cachedLocalClicks.isNotEmpty() || pendingClickDeltas.isNotEmpty()) {
                        ClickHistoryUtils.mergeClickHistoryWithServer(
                            serverHistory = parsed.clickHistory,
                            localHistory = cachedLocalClicks,
                            pendingDeltas = pendingClickDeltas
                        )
                    } else {
                        parsed.clickHistory
                    }
                    val cachedForUid = safeStorage.getCachedProfile()?.takeIf { it.uid == uid }
                    if (parsed.phone.isBlank()) {
                        val priorPendingPhone = safeStorage.getPendingUserUpdates(uid)
                            ?.get("phone")?.toString()?.trim().orEmpty()
                        val prefillCandidate = listOf(
                            cachedForUid?.phone?.trim().orEmpty(),
                            priorPendingPhone,
                            rawAuthPhone.trim(),
                            dummyPhone.trim()
                        ).firstOrNull { it.isNotBlank() }.orEmpty()
                        if (prefillCandidate.isNotBlank()) {
                            safeStorage.setPrefillPhone(uid, prefillCandidate)
                        }
                        safeStorage.removePendingUserUpdateField(uid, "phone")
                    } else {
                        safeStorage.clearPrefillPhone(uid)
                    }
                    val profileWithDefaults = parsed.copy(
                        email = cleanOwnEmail,
                        photoURL = mergedPhoto,
                        clickHistory = effectiveClickHistory,
                        timeSpent = maxOf(parsed.timeSpent, cachedForUid?.timeSpent ?: 0L),
                        android_timeSpent = maxOf(parsed.android_timeSpent, cachedForUid?.android_timeSpent ?: 0L)
                    )
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(profileWithDefaults)
                    if (normalized.status == "deleted") {
                        lastProfileDeletedOrMissing = true
                        return@withLock false
                    }

                    _currentUserProfile.value = normalized
                    safeStorage.setCachedProfile(normalized)
                    applyProfileToLocalState(normalized)

                    val patch = mutableMapOf<String, Any>()
                    if (parsed.photoURL.isBlank() && authPhoto.isNotBlank()) {
                        patch["photoURL"] = authPhoto
                    }
                    if (parsed.email.isBlank() && cleanOwnEmail.isNotBlank()) {
                        patch["email"] = cleanOwnEmail
                    }
                    if ((ownData["android"] as? Boolean) != true) {
                        patch["android"] = true
                    }
                    val currentAndroidDev = DeviceInfoUtils.getAndroidDeviceInfo(context)
                    val ownDeviceRaw = ownData["device"]
                    val needsDevPatch = ownDeviceRaw == null ||
                        DeviceInfoUtils.hasAndroidDeviceChanged(ownDeviceRaw, currentAndroidDev) ||
                        DeviceInfoUtils.hasLegacyFlatDeviceKeys(ownDeviceRaw)
                    if (needsDevPatch) {
                        patch["device"] = DeviceInfoUtils.buildAndroidDeviceFirestorePayload(
                            serverDeviceRaw = ownDeviceRaw,
                            current = currentAndroidDev
                        )
                    }
                    val roleChanged = normalized.role != parsed.role
                    val meaningfulStatusChange = normalized.status != parsed.status && normalized.status != "expired"
                    if (roleChanged || meaningfulStatusChange) {
                        patch["role"] = normalized.role
                        patch["status"] = normalized.status
                    }
                    val cachedMap = ownData.toMutableMap()
                    if (patch.isNotEmpty()) {
                        val patchNowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                        patch["updatedAt"] = patchNowUtc
                        patch["lastActive"] = patchNowUtc
                        val patchRes = runCatching {
                            firestore.collection("users").document(uid).set(
                                patch,
                                com.google.firebase.firestore.SetOptions.merge()
                            ).await()
                        }
                        if (patchRes.isSuccess) {
                            patch.forEach { (k, v) ->
                                if (k == "device") {
                                    cachedMap["device"] = DeviceInfoUtils.mergeDeviceRawWithAndroid(
                                        existingDeviceRaw = ownDeviceRaw,
                                        current = currentAndroidDev
                                    )
                                } else if (v !is FieldValue) {
                                    cachedMap[k] = v
                                }
                            }
                            if (needsDevPatch) {
                                val updatedLocal = parseUserProfileFromData(uid, cachedMap)
                                _currentUserProfile.value = updatedLocal
                                safeStorage.setCachedProfile(updatedLocal)
                            }
                        }
                    }
                    updateLastFetchedServerMap(uid, cachedMap)
                    true
                } else {
                    if (ownData == null && (isQuotaExceededException(ownServerError) || isQuotaExceededException(mergeLookupQuotaError))) {
                        lastProfileFetchException = if (isQuotaExceededException(ownServerError)) ownServerError else mergeLookupQuotaError
                        return@withLock false
                    }
                    if (ownData == null && oldDocIds.isEmpty()) {
                        if (!ownConfirmedFromServer) {
                            lastProfileFetchException = ownServerError ?: IllegalStateException("Could not verify profile from server while offline")
                            return@withLock false
                        }
                        if (!uid.startsWith("user_") && safeStorage.getCachedProfile()?.uid == uid) {
                            lastProfileDeletedOrMissing = true
                            return@withLock false
                        }
                    }
                    // Either brand new user OR merging one or more same-email/phone docs into users/{uid}
                    val orderedDocs = matchedDocsById.entries.map { it.key to it.value }
                    val mergedMap = mergeMatchedUserMaps(
                        targetUid = uid,
                        orderedDocs = orderedDocs,
                        fallbackEmail = rawAuthEmail,
                        fallbackPhone = lookupPhone,
                        fallbackName = authName.takeIf { !isGenericPlaceholderName(it) }.orEmpty(),
                        fallbackPhoto = authPhoto,
                        isGoogle = isGoogleProvider,
                        hasPasswordAuth = hasPasswordProvider
                    )
                    val nonNullParseMap = mergedMap.mapNotNull { (k, v) -> if (v != null) k to v else null }.toMap()
                    val parsedMerged = parseUserProfileFromData(uid, nonNullParseMap)
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(parsedMerged)

                    mergedMap["role"] = normalized.role
                    mergedMap["status"] = normalized.status
                    mergedMap["expiryDate"] = normalized.expiryDate

                    val firestoreWriteMap = mergedMap.toMutableMap()
                    val ownDocRawDevice = matchedDocsById[uid]?.get("device")
                    if (DeviceInfoUtils.hasLegacyFlatDeviceKeys(ownDocRawDevice)) {
                        @Suppress("UNCHECKED_CAST")
                        val devCopy = (mergedMap["device"] as? Map<String, Any>)?.toMutableMap() ?: mutableMapOf()
                        devCopy["os"] = FieldValue.delete()
                        devCopy["model"] = FieldValue.delete()
                        devCopy["type"] = FieldValue.delete()
                        firestoreWriteMap["device"] = devCopy
                    }

                    firestore.collection("users").document(uid).set(
                        firestoreWriteMap,
                        com.google.firebase.firestore.SetOptions.merge()
                    ).await()

                    updateLastFetchedServerMap(uid, mergedMap.mapNotNull { (k, v) -> if (v != null) k to v else null }.toMap())
                    safeStorage.setItem("android_flag_synced_$uid", "true")

                    if (oldDocIds.isNotEmpty()) {
                        cleanupMergedDuplicateUsers(uid, oldDocIds, normalized.phone)
                    }

                    val cachedLocalClicks = safeStorage.getCachedProfile()?.takeIf { it.uid == uid }?.clickHistory.orEmpty()
                    val pendingClickDeltas = safeStorage.getPendingClickHistory()
                    val finalProfile = if (cachedLocalClicks.isNotEmpty() || pendingClickDeltas.isNotEmpty()) {
                        normalized.copy(
                            clickHistory = ClickHistoryUtils.mergeClickHistoryWithServer(
                                serverHistory = normalized.clickHistory,
                                localHistory = cachedLocalClicks,
                                pendingDeltas = pendingClickDeltas
                            )
                        )
                    } else {
                        normalized
                    }

                    _currentUserProfile.value = finalProfile
                    safeStorage.setCachedProfile(finalProfile)
                    applyProfileToLocalState(finalProfile)
                    true
                }
            } catch (e: Exception) {
                e.printStackTrace()
                lastProfileFetchException = e
                false
            }
        }
    }

    /**
     * Reloads locally saved FCM notifications for the active user/guest (notifications are NOT stored in Firestore).
     */
    suspend fun fetchNotificationsDirect(@Suppress("UNUSED_PARAMETER") forceRefresh: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        lastNotifFetchException = null
        val cached = safeStorage.getCachedNotifications().orEmpty()
        val sorted = cached.sortedByDescending { ChunkMetaUtils.parseVersionTime(it.createdAt) }
        val currentUid = _currentUserProfile.value?.uid ?: auth.currentUser?.uid
        _notifications.value = filterNotificationsForUser(sorted, currentUid)
        true
    }

    suspend fun updateUserProfileData(dataMap: Map<String, Any>) {
        val uid = auth.currentUser?.uid ?: return
        try {
            val (freshSnap, _) = fetchUserDocPreferServer(uid)
            val freshData = if (freshSnap != null && freshSnap.exists()) freshSnap.data else null
            if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                return
            }

            val safeDataMap = dataMap.filterKeys {
                it !in ADMIN_PROTECTED_FIELDS &&
                    it != "notification" &&
                    it != "isFcmDisabled" &&
                    it != "fcmToken" &&
                    it != "webFcmToken" &&
                    it != "androidFcmToken" &&
                    it != "lastSyncTime"
            }.toMutableMap()
            @Suppress("UNCHECKED_CAST")
            (safeDataMap.remove("notificationPreferences") as? Map<String, Any>)?.let { legacyNp ->
                safeDataMap["np"] = prefsToCompactNp(legacyNp)
            }
            if (safeDataMap.isEmpty()) {
                if (freshData != null) {
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, freshData))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }
                return
            }

            val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
            val updatesWithMeta = safeDataMap.toMutableMap()
            updatesWithMeta["updatedAt"] = nowUtc
            updatesWithMeta["lastActive"] = nowUtc
            updatesWithMeta["android"] = true

            if (freshData != null) {
                val combined = freshData.toMutableMap()
                val currentForUid = _currentUserProfile.value?.takeIf { it.uid == uid }
                    ?: safeStorage.getCachedProfile()?.takeIf { it.uid == uid }
                val existingServerWebTime = (freshData["timeSpent"] as? Number)?.toLong() ?: 0L
                val existingServerAndroidTime = (freshData["android_timeSpent"] as? Number)?.toLong() ?: 0L
                updatesWithMeta.forEach { (k, v) ->
                    if (k !in ADMIN_PROTECTED_FIELDS && v !is FieldValue) {
                        when (k) {
                            "timeSpent" -> combined[k] = maxOf(existingServerWebTime, (v as? Number)?.toLong() ?: 0L, currentForUid?.timeSpent ?: 0L)
                            "android_timeSpent" -> combined[k] = maxOf(existingServerAndroidTime, (v as? Number)?.toLong() ?: 0L, currentForUid?.android_timeSpent ?: 0L)
                            else -> combined[k] = v
                        }
                    }
                }
                val parsedUpdated = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                val updated = parsedUpdated.copy(
                    timeSpent = maxOf(parsedUpdated.timeSpent, currentForUid?.timeSpent ?: 0L),
                    android_timeSpent = maxOf(parsedUpdated.android_timeSpent, currentForUid?.android_timeSpent ?: 0L)
                )
                _currentUserProfile.value = updated
                safeStorage.setCachedProfile(updated)
            } else {
                _currentUserProfile.value?.let { current ->
                    val mergedNpTriple = (updatesWithMeta["np"] as? Map<*, *>)?.let { newNp ->
                        val syntheticRaw = mutableMapOf<String, Any>(
                            "np" to newNp
                        )
                        resolveNormalizedNotifPrefs(syntheticRaw)
                    }
                    val mergedNotifPrefs = if (mergedNpTriple?.first != null) {
                        val base = current.notificationPreferences?.toMutableMap() ?: mutableMapOf()
                        mergedNpTriple.first!!.forEach { (k, v) ->
                            // Only overwrite blocks explicitly included in the compact payload
                            val incomingHasBlock = when (k) {
                                "fcm" -> (updatesWithMeta["np"] as? Map<*, *>)?.containsKey("f") == true
                                "email" -> (updatesWithMeta["np"] as? Map<*, *>)?.containsKey("em") == true
                                "androidChannels" -> (updatesWithMeta["np"] as? Map<*, *>)?.containsKey("ac") == true
                                else -> false
                            }
                            if (incomingHasBlock || !base.containsKey(k)) {
                                base[k] = v
                            }
                        }
                        base
                    } else {
                        current.notificationPreferences
                    }
                    val resolvedWebFcm = ((mergedNotifPrefs?.get("fcm") as? Map<*, *>)?.get("enabled") as? Boolean)
                        ?: (current.notification != "no" && !current.isFcmDisabled)
                    val updated = current.copy(
                        displayName = (safeDataMap["displayName"] as? String) ?: current.displayName,
                        photoURL = (safeDataMap["photoURL"] as? String) ?: (safeDataMap["photoUrl"] as? String) ?: current.photoURL,
                        phone = (safeDataMap["phone"] as? String) ?: current.phone,
                        city = (safeDataMap["city"] as? String) ?: current.city,
                        dateOfBirth = (safeDataMap["dob"] as? String)
                            ?: (safeDataMap["dateOfBirth"] as? String)
                            ?: current.dateOfBirth,
                        gender = (safeDataMap["gender"] as? String) ?: current.gender,
                        lastNotificationCheck = (safeDataMap["lastNotificationCheck"] as? String) ?: current.lastNotificationCheck,
                        notificationPreferences = mergedNotifPrefs,
                        notification = if (resolvedWebFcm) "yes" else "no",
                        isFcmDisabled = !resolvedWebFcm,
                        android = true
                    )
                    _currentUserProfile.value = updated
                    safeStorage.setCachedProfile(updated)
                }
            }

            val queuePayload = updatesWithMeta.filterValues { it !is FieldValue }
            safeStorage.setPendingUserUpdate(uid, queuePayload)

            if (updatesWithMeta.containsKey("np")) {
                updatesWithMeta["notificationPreferences"] = FieldValue.delete()
                updatesWithMeta["notification"] = FieldValue.delete()
                updatesWithMeta["isFcmDisabled"] = FieldValue.delete()
                updatesWithMeta["fcmToken"] = FieldValue.delete()
            }

            firestore.collection("users").document(uid)
                .set(updatesWithMeta, com.google.firebase.firestore.SetOptions.merge())
                .await()

            safeStorage.clearPendingUserUpdates(uid)
            if ((updatesWithMeta["phone"] as? String)?.isNotBlank() == true) {
                safeStorage.clearPrefillPhone(uid)
            }
            safeStorage.setItem("android_flag_synced_$uid", "true")
        } catch (e: Exception) {
            e.printStackTrace()
            safeStorage.setNeedsUserSync(true)
        }
    }

    suspend fun enableFcmNotificationsCompact() {
        val currentPrefs = _currentUserProfile.value?.notificationPreferences?.toMutableMap() ?: mutableMapOf()
        val acMap = ((currentPrefs["androidChannels"] as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to (v ?: true) }
            ?: emptyMap<String, Any>()).toMutableMap()
        acMap["all"] = true
        currentPrefs["androidChannels"] = acMap
        safeStorage.setAndroidChannelEnabled("all", true)
        _currentUserProfile.value?.let { current ->
            val updated = current.copy(notificationPreferences = currentPrefs)
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
        // Only update Android channel master flag (np.ac.all); keep Web np.f untouched
        val acCompact = mapOf(
            "all" to true,
            "c" to ((acMap["content"] as? Boolean) ?: (acMap["c"] as? Boolean) ?: true),
            "m" to ((acMap["membership"] as? Boolean) ?: (acMap["m"] as? Boolean) ?: true),
            "o" to ((acMap["orders"] as? Boolean) ?: (acMap["o"] as? Boolean) ?: true),
            "g" to ((acMap["general"] as? Boolean) ?: (acMap["g"] as? Boolean) ?: true)
        )
        updateUserProfileData(mapOf("np" to mapOf("ac" to acCompact)))
    }

    suspend fun markNotificationsAsRead() {
        val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
        val uid = auth.currentUser?.uid ?: _currentUserProfile.value?.uid?.takeIf { it.isNotBlank() }
        safeStorage.setItem("last_notification_check_${uid ?: "guest"}", nowIso)
        _currentUserProfile.value?.let { current ->
            val updated = current.copy(lastNotificationCheck = nowIso, android = true)
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
        if (uid != null) {
            updateUserProfileData(mapOf("lastNotificationCheck" to nowIso))
        }
    }

    fun toggleFavorite(contentId: String) {
        val current = _localFavorites.value.toMutableSet()
        val willBeAdded = !current.contains(contentId)
        if (willBeAdded) current.add(contentId) else current.remove(contentId)
        _localFavorites.value = current
        saveStringSet("favorites", current)

        safeStorage.setPendingFavorites(current.toList())

        // Update profile in-memory & cache
        _currentUserProfile.value?.let { p ->
            val updated = p.copy(favorites = current.toList())
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
    }

    fun toggleWatchLater(contentId: String) {
        val current = _localWatchLater.value.toMutableSet()
        val willBeAdded = !current.contains(contentId)
        if (willBeAdded) current.add(contentId) else current.remove(contentId)
        _localWatchLater.value = current
        saveStringSet("watch_later", current)

        safeStorage.setPendingWatchLater(current.toList())

        _currentUserProfile.value?.let { p ->
            val updated = p.copy(watchLater = current.toList())
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
    }

    fun toggleWatched(contentId: String) {
        val current = _localWatched.value.toMutableSet()
        val willBeAdded = !current.contains(contentId)
        if (willBeAdded) current.add(contentId) else current.remove(contentId)
        _localWatched.value = current
        saveStringSet("watched", current)

        safeStorage.setPendingWatched(current.toList())

        _currentUserProfile.value?.let { p ->
            val updated = p.copy(watched = current.toList())
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
    }

    fun markWatched(contentId: String) {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return
        val current = _localWatched.value.toMutableSet()
        if (current.contains(cleanId)) return
        current.add(cleanId)
        _localWatched.value = current
        saveStringSet("watched", current)

        safeStorage.setPendingWatched(current.toList())

        _currentUserProfile.value?.let { p ->
            val updated = p.copy(watched = current.toList())
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }
    }

    suspend fun triggerRefreshAndSync(reason: String = "manual"): Boolean {
        val profile = _currentUserProfile.value
        val uid = profile?.uid ?: auth.currentUser?.uid
        return com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
            context = context,
            currentUserUid = uid,
            currentProfile = profile,
            reason = reason
        )
    }

    suspend fun reportBrokenLink(
        content: ContentItem,
        linkId: String,
        linkName: String,
        linkUrl: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): Pair<Boolean, String> {
        val profile = _currentUserProfile.value
        if (profile == null || profile.isGuest || profile.uid.isBlank()) {
            return false to "Please sign in to report broken links"
        }

        val cleanUrl = linkUrl.trim()
        val cleanContentId = content.id.trim()
        val cleanLinkId = linkId.trim().ifBlank { cleanUrl }
        val cleanTag = ClickHistoryUtils.buildReportedLinkTag(
            linkName = linkName.ifBlank { "Link" },
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
        val clid = ClickHistoryUtils.formatReportedLinkClid(
            contentId = cleanContentId,
            linkName = cleanTag
        )
        val existingPending = safeStorage.getPendingReportedLinks().orEmpty()
        val mergedCurrent = (profile.reported_links + existingPending).distinctBy {
            it.clid.trim().lowercase().ifBlank {
                "${it.contentId.trim()}|${it.linkId.trim()}|${it.linkUrl.orEmpty().trim()}"
            }
        }

        val alreadyReported = mergedCurrent.any { r ->
            if (!r.status.equals("pending", ignoreCase = true)) return@any false
            val matchesClid = r.clid.isNotBlank() && r.clid.trim().equals(clid, ignoreCase = true)
            val sameContent = r.contentId.isBlank() || cleanContentId.isBlank() || r.contentId.trim() == cleanContentId
            val matchesLegacy = sameContent && (
                (r.linkId.isNotBlank() && cleanLinkId.isNotBlank() && cleanLinkId != "unknown" && cleanLinkId != "sample" && r.linkId.trim() == cleanLinkId) ||
                    (cleanUrl.isNotBlank() && r.linkUrl.orEmpty().trim() == cleanUrl)
                )
            matchesClid || matchesLegacy
        }
        if (alreadyReported) {
            return true to "You have already reported this link. We are working on it!"
        }

        val pendingCount = mergedCurrent.count { it.status.equals("pending", ignoreCase = true) }
        if (pendingCount >= 10) {
            return false to "You can only have 10 pending reported links at a time."
        }

        val nowIso = ClickHistoryUtils.nowIsoUtc()
        val isSeries = content.type.equals("series", ignoreCase = true) || content.seasons.isNotEmpty()
        val newReport = ReportedLinkRecord(
            id = clid,
            clid = clid,
            userId = profile.uid,
            userName = profile.displayName.ifBlank { profile.email.ifBlank { profile.phone.ifBlank { "Android User" } } },
            contentId = cleanContentId,
            contentTitle = content.title,
            contentType = if (isSeries) "series" else "movie",
            linkId = cleanLinkId,
            linkName = cleanTag,
            linkUrl = cleanUrl,
            status = "pending",
            platform = "a",
            createdAt = nowIso,
            updatedAt = nowIso
        )

        val updatedReports = mergedCurrent + newReport
        val updatedProfile = profile.copy(reported_links = updatedReports)
        _currentUserProfile.value = updatedProfile
        safeStorage.setCachedProfile(updatedProfile)
        safeStorage.setPendingReportedLinks(updatedReports)
        safeStorage.setNeedsUserSync(true)

        val synced = withContext(Dispatchers.IO) {
            com.moviznow.app.data.updater.SyncUserDataManager.executeSyncUserData(
                context = context,
                currentUserUid = profile.uid,
                currentProfile = updatedProfile,
                reason = "report_link"
            )
        }

        if (!synced) {
            val syncEx = com.moviznow.app.data.updater.SyncUserDataManager.lastSyncException
            if (syncEx is SecurityException) {
                _currentUserProfile.value = profile
                safeStorage.setCachedProfile(profile)
                if (existingPending.isEmpty()) {
                    safeStorage.clearPendingReportedLinks()
                } else {
                    safeStorage.setPendingReportedLinks(existingPending)
                }
                return false to "Please sign in again to report broken links"
            }
            return true to "Report saved! It will sync to admin automatically when online."
        }

        return true to "Broken link reported! Admin will check and update it soon."
    }

    fun toggleUpcomingSubscription(contentId: String) {
        val profile = _currentUserProfile.value ?: return
        val cleanId = contentId.trim()
        val current = profile.upcomingSubscriptions.toMutableList()
        val existingIdx = current.indexOfFirst { it == cleanId || it.substringBefore(":") == cleanId }
        val willAdd = existingIdx < 0
        if (!willAdd) {
            current.removeAt(existingIdx)
        } else {
            current.add("$cleanId:0")
        }
        val updated = profile.copy(upcomingSubscriptions = current, android = true)
        _currentUserProfile.value = updated
        safeStorage.setCachedProfile(updated)

        if (profile.uid.isNotBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val (freshSnap, _) = fetchUserDocPreferServer(profile.uid)
                    val freshData = if (freshSnap != null && freshSnap.exists()) freshSnap.data else null
                    if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                        return@launch
                    }

                    val serverSubs = ((freshData?.get("upcomingSubscriptions") as? List<*>)
                        ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                        ?: profile.upcomingSubscriptions).toMutableList()
                    val serverIdx = serverSubs.indexOfFirst { it == cleanId || it.substringBefore(":") == cleanId }
                    if (willAdd && serverIdx < 0) {
                        serverSubs.add("$cleanId:0")
                    } else if (!willAdd && serverIdx >= 0) {
                        serverSubs.removeAt(serverIdx)
                    }

                    val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                    firestore.collection("users").document(profile.uid)
                        .update(
                            mapOf(
                                "upcomingSubscriptions" to serverSubs,
                                "android" to true,
                                "updatedAt" to nowUtc,
                                "lastActive" to nowUtc
                            )
                        )
                        .await()

                    if (freshData != null) {
                        val combined = freshData.toMutableMap()
                        combined["upcomingSubscriptions"] = serverSubs
                        combined["android"] = true
                        val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(profile.uid, combined))
                        _currentUserProfile.value = refreshed
                        safeStorage.setCachedProfile(refreshed)
                    }

                    safeStorage.setItem("android_flag_synced_${profile.uid}", "true")
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun signInWithEmail(email: String, onResult: (Boolean, String?) -> Unit) {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
            onResult(false, "Please enter a valid email address")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val matchedDocs = linkedMapOf<String, Map<String, Any>>()
                var queryQuotaErr: Exception? = null

                try {
                    val querySnapshot = firestore.collection("users")
                        .whereEqualTo("email", cleanEmail)
                        .limit(5)
                        .get()
                        .await()
                    querySnapshot.documents.forEach { d ->
                        if (d.exists() && d.data != null) matchedDocs[d.id] = d.data!!
                    }
                } catch (e: Exception) {
                    if (isQuotaExceededException(e)) queryQuotaErr = e
                }

                try {
                    val doc = firestore.collection("users").document(cleanEmail).get().await()
                    if (doc.exists() && doc.data != null) matchedDocs[doc.id] = doc.data!!
                } catch (e: Exception) {
                    if (isQuotaExceededException(e)) queryQuotaErr = e
                }

                lookupCandidateUsersViaBackend(cleanEmail).forEach { (candUid, fallbackMap) ->
                    if (!matchedDocs.containsKey(candUid)) {
                        val snap = try {
                            firestore.collection("users").document(candUid).get().await()
                        } catch (e: Exception) {
                            if (isQuotaExceededException(e)) queryQuotaErr = e
                            null
                        }
                        if (snap != null && snap.exists() && snap.data != null) {
                            matchedDocs[candUid] = snap.data!!
                        } else if (fallbackMap.isNotEmpty()) {
                            matchedDocs[candUid] = fallbackMap
                        }
                    }
                }

                val uid: String
                val profile: UserProfile

                if (matchedDocs.isNotEmpty()) {
                    val bestEntry = matchedDocs.entries.maxWithOrNull(
                        compareBy<Map.Entry<String, Map<String, Any>>> {
                            getRoleRank(it.value["role"] as? String)
                        }.thenBy {
                            parseExpirySortMillis(it.value["expiryDate"]?.toString())
                        }.thenBy {
                            getStatusRank(it.value["status"] as? String)
                        }
                    )!!
                    uid = bestEntry.key
                    val mergedMap = mergeMatchedUserMaps(
                        targetUid = uid,
                        orderedDocs = matchedDocs.entries.map { it.key to it.value },
                        fallbackEmail = cleanEmail,
                        fallbackPhone = "",
                        fallbackName = "",
                        fallbackPhoto = "",
                        isGoogle = false,
                        hasPasswordAuth = false
                    )
                    val nonNullMap = mergedMap.mapNotNull { (k, v) -> if (v != null) k to v else null }.toMap()
                    profile = parseUserProfileFromData(uid, nonNullMap)
                } else {
                    if (queryQuotaErr != null) {
                        throw queryQuotaErr!!
                    }
                    val syntheticUid = "user_${cleanEmail.replace(Regex("[^a-zA-Z0-9]"), "_")}"
                    val synthRes = fetchUserDocPreferServerWithError(syntheticUid)
                    val synthSnap = synthRes.snapshot
                    val synthConfirmedServer = synthRes.confirmedFromServer
                    if (synthSnap != null && synthSnap.exists() && synthSnap.data != null) {
                        uid = syntheticUid
                        profile = parseUserProfileFromData(syntheticUid, synthSnap.data!!)
                    } else if (!synthConfirmedServer && isQuotaExceededException(synthRes.serverError)) {
                        throw synthRes.serverError!!
                    } else {
                        val cached = safeStorage.getCachedProfile()
                        if (cached != null && cached.email.trim().lowercase() == cleanEmail && !synthConfirmedServer) {
                            uid = cached.uid
                            profile = cached
                        } else if (!synthConfirmedServer) {
                            throw synthRes.serverError ?: IllegalStateException("Unable to verify account with database. Please try again.")
                        } else {
                            val isOwner = UsersUtils.OWNER_EMAILS.contains(cleanEmail)
                            val isAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(cleanEmail)
                            val role = when {
                                isOwner -> "owner"
                                isAdmin -> "admin"
                                else -> "user"
                            }
                            val status = if (isOwner || isAdmin) "active" else "pending"
                            val expiry = if (isOwner || isAdmin) "Lifetime" else null
                            uid = syntheticUid
                            profile = UserProfile(
                                uid = syntheticUid,
                                email = cleanEmail,
                                displayName = "",
                                role = role,
                                status = status,
                                expiryDate = expiry
                            )
                            val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                            val synthAndroidDev = DeviceInfoUtils.getAndroidDeviceInfo(context)
                            firestore.collection("users").document(syntheticUid).set(
                                mapOf<String, Any?>(
                                    "uid" to syntheticUid,
                                    "email" to cleanEmail,
                                    "displayName" to "",
                                    "role" to role,
                                    "status" to status,
                                    "expiryDate" to expiry,
                                    "conshare" to false,
                                    "android" to true,
                                    "device" to mapOf("android" to DeviceInfoUtils.toAndroidMap(synthAndroidDev)),
                                    "createdAt" to nowUtc,
                                    "updatedAt" to nowUtc,
                                    "lastActive" to nowUtc
                                ),
                                com.google.firebase.firestore.SetOptions.merge()
                            ).await()
                            safeStorage.setItem("android_flag_synced_$syntheticUid", "true")
                        }
                    }
                }

                if (safeStorage.getItem("android_flag_synced_$uid") != "true") {
                    safeStorage.setPendingUserUpdate(uid, mapOf("android" to true))
                }

                _authErrorMessage.value = null
                val normalized = UsersUtils.normalizeUserStatusAndExpiry(profile)
                _currentUserProfile.value = normalized
                safeStorage.setCachedProfile(normalized)
                applyProfileToLocalState(normalized)
                sendLoginWelcomeEmailForUser(auth.currentUser)
                com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                    context = context,
                    explicitUserId = normalized.uid,
                    explicitUserEmail = normalized.email,
                    forceFirestoreSync = true,
                    rotateToken = true
                )

                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                val cached = safeStorage.getCachedProfile()
                if (cached != null && cached.email.trim().lowercase() == cleanEmail) {
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(cached)
                    _currentUserProfile.value = normalized
                    safeStorage.setCachedProfile(normalized)
                    applyProfileToLocalState(normalized)
                    withContext(Dispatchers.Main) {
                        onResult(true, null)
                    }
                } else if (isQuotaExceededException(e)) {
                    _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                    withContext(Dispatchers.Main) {
                        onResult(false, QUOTA_EXCEEDED_ERROR_MESSAGE)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onResult(false, e.localizedMessage ?: "Failed to sign in")
                    }
                }
            }
        }
    }

    fun createOrder(order: OrderRecord, onResult: (Boolean, String?) -> Unit) {
        val user = _currentUserProfile.value ?: run {
            onResult(false, "User not signed in")
            return
        }

        val normalizedType = if (order.type.equals("content", ignoreCase = true)) "content" else "membership"

        // Enforce pending order limits against local profile state first:
        // - Membership: max 1 pending order at a time
        // - Content: max 3 pending orders at a time
        val localExisting = user.orders.filter { it.id != order.id }
        if (normalizedType == "membership") {
            val localPendingMembership = localExisting.count {
                it.status.equals("pending", ignoreCase = true) && it.type.equals("membership", ignoreCase = true)
            }
            if (localPendingMembership >= 1) {
                onResult(
                    false,
                    "You already have a pending membership order. Only 1 pending membership order can be placed at a time until it is approved, declined, or cancelled."
                )
                return
            }
        } else {
            val localPendingContent = localExisting.count {
                it.status.equals("pending", ignoreCase = true) && it.type.equals("content", ignoreCase = true)
            }
            if (localPendingContent >= 3) {
                onResult(
                    false,
                    "You already have 3 pending content orders. You can place up to 3 pending content orders at a time until an existing order is approved, declined, or cancelled."
                )
                return
            }
        }

        val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
        val hasScreenshot = !order.paymentScreenshotUrl.isNullOrBlank() || order.scrnsht == "yes"
        val pendingOrder = order.copy(
            userId = user.uid,
            type = normalizedType,
            userName = order.userName.ifBlank { user.displayName },
            userEmail = order.userEmail.ifBlank { user.email },
            userRole = user.role,
            phone = order.phone.ifBlank { user.phone },
            status = "pending",
            scrnsht = if (hasScreenshot) "yes" else "no",
            createdAt = order.createdAt.ifBlank { nowIso }
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val userRef = firestore.collection("users").document(user.uid)
                val (snapshot, _) = fetchUserDocPreferServer(user.uid)
                val freshData = if (snapshot != null && snapshot.exists()) snapshot.data else null
                if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    launch(Dispatchers.Main) { onResult(false, "Your account has been deleted or deactivated.") }
                    return@launch
                }
                val currentRaw = (snapshot?.get("orders") as? List<*>) ?: emptyList<Any>()
                val cleanedExisting = currentRaw
                    .filter { (it as? Map<*, *>)?.get("id")?.toString() != pendingOrder.id }
                    .mapNotNull { (it as? Map<*, *>)?.let { raw -> toMinimalOrderMapFromRaw(raw) } }

                // Re-verify pending limits against latest remote Firestore orders
                val remotePendingMembership = cleanedExisting.count { raw ->
                    val st = (raw["st"] ?: raw["status"])?.toString()?.trim()?.lowercase()
                    val odVal = raw["od"]
                    val tp = if (odVal is List<*>) "content" else (raw["type"] ?: "membership").toString().trim().lowercase()
                    st == "pending" && tp == "membership"
                }
                val remotePendingContent = cleanedExisting.count { raw ->
                    val st = (raw["st"] ?: raw["status"])?.toString()?.trim()?.lowercase()
                    val odVal = raw["od"]
                    val tp = if (odVal is List<*>) "content" else (raw["type"] ?: "membership").toString().trim().lowercase()
                    st == "pending" && tp == "content"
                }

                if (normalizedType == "membership" && remotePendingMembership >= 1) {
                    launch(Dispatchers.Main) {
                        onResult(
                            false,
                            "You already have a pending membership order. Only 1 pending membership order can be placed at a time until it is approved, declined, or cancelled."
                        )
                    }
                    return@launch
                }

                if (normalizedType == "content" && remotePendingContent >= 3) {
                    launch(Dispatchers.Main) {
                        onResult(
                            false,
                            "You already have 3 pending content orders. You can place up to 3 pending content orders at a time until an existing order is approved, declined, or cancelled."
                        )
                    }
                    return@launch
                }

                // Upload screenshot to private Cloudflare R2 via backend FIRST (never store base64 in Firestore)
                val rawDataUri = pendingOrder.paymentScreenshotUrl?.trim()
                if (!rawDataUri.isNullOrBlank()) {
                    val (uploaded, uploadErr) = uploadOrderScreenshotToBackend(pendingOrder.id, user.uid, rawDataUri)
                    if (!uploaded) {
                        launch(Dispatchers.Main) {
                            onResult(false, uploadErr ?: "Failed to upload payment screenshot. Please check your internet connection.")
                        }
                        return@launch
                    }
                }

                val finalizedOrder = pendingOrder.copy(
                    scrnsht = if (hasScreenshot) "yes" else "no",
                    paymentScreenshotUrl = null
                )
                val minimalOrderMap = toMinimalOrderMap(finalizedOrder)
                val newRaw = listOf(minimalOrderMap) + cleanedExisting

                userRef.update(
                    mapOf(
                        "orders" to newRaw,
                        "android" to true,
                        "updatedAt" to nowIso,
                        "lastActive" to nowIso
                    )
                ).await()

                // Refresh local profile from authoritative server fields + updated orders
                if (freshData != null) {
                    val combined = freshData.toMutableMap()
                    combined["orders"] = newRaw
                    combined["android"] = true
                    val updatedProfile = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(user.uid, combined))
                    _currentUserProfile.value = updatedProfile
                    safeStorage.setCachedProfile(updatedProfile)
                } else {
                    val latestUser = _currentUserProfile.value ?: user
                    val updatedOrders = listOf(finalizedOrder) + latestUser.orders.filter { it.id != finalizedOrder.id }
                    val updatedProfile = latestUser.copy(orders = updatedOrders)
                    _currentUserProfile.value = updatedProfile
                    safeStorage.setCachedProfile(updatedProfile)
                }

                safeStorage.clearPendingOrders()

                // Notify owner (asmatn628@gmail.com) via backend FCM + Email endpoint
                notifyOwnerNewOrder(finalizedOrder)

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                if (!pendingOrder.paymentScreenshotUrl.isNullOrBlank()) {
                    launch(Dispatchers.Main) {
                        onResult(false, e.localizedMessage ?: "Failed to upload order screenshot while offline. Please retry when online.")
                    }
                    return@launch
                }
                val finalizedOffline = pendingOrder.copy(scrnsht = "no", paymentScreenshotUrl = null)
                val minimalOffline = toMinimalOrderMap(finalizedOffline)
                val latestUser = _currentUserProfile.value ?: user
                val updatedOrders = listOf(finalizedOffline) + latestUser.orders.filter { it.id != finalizedOffline.id }
                val updatedProfile = latestUser.copy(orders = updatedOrders)
                _currentUserProfile.value = updatedProfile
                safeStorage.setCachedProfile(updatedProfile)

                val pendingList = safeStorage.getPendingOrders() ?: emptyList()
                safeStorage.setPendingOrders(listOf(minimalOffline) + pendingList.filter { it["id"] != finalizedOffline.id })

                launch(Dispatchers.Main) { onResult(true, null) }
            }
        }
    }

    fun cancelOrder(orderId: String, onResult: (Boolean, String?) -> Unit) {
        val user = _currentUserProfile.value ?: run {
            onResult(false, "User not signed in")
            return
        }

        // Automatically delete payment screenshot state when cancelled
        val updatedOrders = user.orders.map {
            if (it.id == orderId) it.copy(status = "cancelled", scrnsht = "no", paymentScreenshotUrl = null) else it
        }
        val updatedProfile = user.copy(orders = updatedOrders)
        _currentUserProfile.value = updatedProfile
        safeStorage.setCachedProfile(updatedProfile)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Delete screenshot from Cloudflare R2 (best-effort)
                runCatching { deleteOrderScreenshotFromBackend(orderId) }

                val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                val userRef = firestore.collection("users").document(user.uid)
                val (snapshot, _) = fetchUserDocPreferServer(user.uid)
                val freshData = if (snapshot != null && snapshot.exists()) snapshot.data else null
                if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    launch(Dispatchers.Main) { onResult(false, "Your account has been deleted or deactivated.") }
                    return@launch
                }
                val currentRaw = (snapshot?.get("orders") as? List<*>) ?: emptyList<Any>()
                val newRaw = currentRaw.mapNotNull { item ->
                    val map = (item as? Map<*, *>)?.toMutableMap() ?: return@mapNotNull null
                    if (map["id"]?.toString() == orderId) {
                        map["st"] = "cancelled"
                        map["status"] = "cancelled"
                        map["scrnsht"] = "no"
                        map.remove("ps")
                        map.remove("paymentScreenshotUrl")
                    }
                    toMinimalOrderMapFromRaw(map)
                }

                userRef.update(
                    mapOf(
                        "orders" to newRaw,
                        "android" to true,
                        "updatedAt" to nowUtc,
                        "lastActive" to nowUtc
                    )
                ).await()

                if (freshData != null) {
                    val combined = freshData.toMutableMap()
                    combined["orders"] = newRaw
                    combined["android"] = true
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(user.uid, combined))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                launch(Dispatchers.Main) { onResult(false, e.localizedMessage) }
            }
        }
    }

    /**
     * Ensures same-email existing account merge/initialization runs first via Mutex, then
     * merges Google profile attributes (photoUrl, dateOfBirth, gender, displayName) into
     * Firestore users/{uid} and local cache without overwriting existing role/status/membership.
     */
    suspend fun syncGoogleProfileFields(
        uid: String,
        email: String? = null,
        displayName: String? = null,
        photoUrl: String? = null,
        dateOfBirth: String? = null,
        gender: String? = null
    ): String? = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext null
        _authErrorMessage.value = null
        val cleanPhoto = com.moviznow.app.data.util.GoogleProfileFetcher.upgradeGooglePhotoUrl(photoUrl)
        val cleanDob = dateOfBirth?.trim().orEmpty()
        val cleanGender = gender?.trim().orEmpty()
        val cleanName = displayName?.trim()?.takeIf { !isGenericPlaceholderName(it) }.orEmpty()
        val cleanEmail = email?.trim().orEmpty()
        val hasMatchingCache = safeStorage.getCachedProfile()?.uid == uid

        // Ensure canonical document creation & same-email merge completes first under mutex
        val fetchedOk = fetchUserProfileDirect(uid)
        if (!fetchedOk && !hasMatchingCache) {
            val fetchErr = lastProfileFetchException
            if (isQuotaExceededException(fetchErr)) {
                _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                safeStorage.clearCachedProfile()
                _currentUserProfile.value = null
                auth.signOut()
                return@withContext QUOTA_EXCEEDED_ERROR_MESSAGE
            }
            if (lastProfileDeletedOrMissing) {
                val deletedMsg = "Your account has been deleted or deactivated. Please contact admin."
                _authErrorMessage.value = deletedMsg
                safeStorage.clearCachedProfile()
                _currentUserProfile.value = null
                auth.signOut()
                return@withContext deletedMsg
            }
        }

        profileSyncMutex.withLock {
            try {
                val docRef = firestore.collection("users").document(uid)
                val existingRes = fetchUserDocPreferServerWithError(uid)
                val existingSnap = existingRes.snapshot
                val confirmedFromServer = existingRes.confirmedFromServer
                val docExists = existingSnap != null && existingSnap.exists()
                val existingData = if (docExists) existingSnap?.data ?: emptyMap() else emptyMap()
                if ((existingData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    lastProfileDeletedOrMissing = true
                    val deletedMsg = "Your account has been deleted or deactivated. Please contact admin."
                    _authErrorMessage.value = deletedMsg
                    safeStorage.clearCachedProfile()
                    _currentUserProfile.value = null
                    auth.signOut()
                    return@withLock deletedMsg
                }
                if (!docExists && !confirmedFromServer) {
                    if (isQuotaExceededException(existingRes.serverError) && !hasMatchingCache) {
                        _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                        safeStorage.clearCachedProfile()
                        _currentUserProfile.value = null
                        auth.signOut()
                        return@withLock QUOTA_EXCEEDED_ERROR_MESSAGE
                    }
                    return@withLock null
                }
                val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()

                val updates = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "isGoogleUser" to true,
                    "provider" to "google.com",
                    "android" to true,
                    "updatedAt" to nowUtc,
                    "lastActive" to nowUtc
                )

                val existingEmail = (existingData["email"] as? String).orEmpty()
                if (existingEmail.isBlank() && cleanEmail.isNotBlank()) {
                    updates["email"] = cleanEmail
                }
                val existingName = (existingData["displayName"] as? String).orEmpty()
                if (isGenericPlaceholderName(existingName) && cleanName.isNotBlank()) {
                    updates["displayName"] = cleanName
                }

                // NEVER write default role='user' / status='pending' unless server explicitly confirmed doc does not exist
                if (!docExists && confirmedFromServer) {
                    val emailLower = cleanEmail.lowercase()
                    val isOwner = UsersUtils.OWNER_EMAILS.contains(emailLower)
                    val isAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(emailLower)
                    updates["role"] = when {
                        isOwner -> "owner"
                        isAdmin -> "admin"
                        else -> "user"
                    }
                    updates["status"] = if (isOwner || isAdmin) "active" else "pending"
                    updates["expiryDate"] = if (isOwner || isAdmin) "Lifetime" else null
                    updates["conshare"] = false
                    updates["createdAt"] = nowUtc
                }

                if (cleanPhoto.isNotBlank()) {
                    updates["photoURL"] = cleanPhoto
                }
                if (cleanDob.isNotBlank()) {
                    updates["dob"] = cleanDob
                }
                if (existingData.containsKey("dateOfBirth")) {
                    updates["dateOfBirth"] = FieldValue.delete()
                }
                if (cleanGender.isNotBlank()) {
                    updates["gender"] = cleanGender
                }

                val googleAndroidDev = DeviceInfoUtils.getAndroidDeviceInfo(context)
                val existingDevRaw = existingData["device"]
                val needsGoogleDevUpdate = !docExists ||
                    DeviceInfoUtils.hasAndroidDeviceChanged(existingDevRaw, googleAndroidDev) ||
                    DeviceInfoUtils.hasLegacyFlatDeviceKeys(existingDevRaw)
                if (needsGoogleDevUpdate) {
                    updates["device"] = DeviceInfoUtils.buildAndroidDeviceFirestorePayload(
                        serverDeviceRaw = existingDevRaw,
                        current = googleAndroidDev
                    )
                }

                docRef.set(updates, com.google.firebase.firestore.SetOptions.merge()).await()

                val combined = existingData.toMutableMap()
                updates.forEach { (k, v) ->
                    if (k == "device") {
                        combined["device"] = DeviceInfoUtils.mergeDeviceRawWithAndroid(
                            existingDeviceRaw = existingDevRaw,
                            current = googleAndroidDev
                        )
                    } else if (v is FieldValue) {
                        combined.remove(k)
                    } else if (v != null && (!docExists || k !in ADMIN_PROTECTED_FIELDS)) {
                        combined[k] = v
                    }
                }
                val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                _currentUserProfile.value = refreshed
                safeStorage.setCachedProfile(refreshed)
                _authErrorMessage.value = null

                safeStorage.setItem("android_flag_synced_$uid", "true")
                null
            } catch (e: Exception) {
                e.printStackTrace()
                if (isQuotaExceededException(e) && !hasMatchingCache) {
                    _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                    safeStorage.clearCachedProfile()
                    _currentUserProfile.value = null
                    auth.signOut()
                    QUOTA_EXCEEDED_ERROR_MESSAGE
                } else {
                    null
                }
            }
        }
    }

    private fun checkPhoneExistsBeforeSave(cleanPhone: String, excludeUid: String): Boolean {
        if (cleanPhone.isBlank()) return false
        val currentUser = auth.currentUser
        if (currentUser != null) {
            fun invokeEndpoint(forceRefresh: Boolean): Pair<Int, String>? {
                val token = runCatching {
                    com.google.android.gms.tasks.Tasks.await(currentUser.getIdToken(forceRefresh)).token
                }.getOrNull()
                if (token.isNullOrBlank()) return null
                val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/email/check-phone-exists"))
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $token")
                }
                try {
                    val payload = org.json.JSONObject().apply {
                        put("phone", cleanPhone)
                        put("excludeUid", excludeUid)
                    }
                    conn.outputStream.use { os ->
                        os.write(payload.toString().toByteArray(Charsets.UTF_8))
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    return code to body
                } finally {
                    conn.disconnect()
                }
            }

            try {
                var result = invokeEndpoint(forceRefresh = false)
                if (result?.first == 401) {
                    result = invokeEndpoint(forceRefresh = true)
                }
                if (result != null) {
                    val (code, body) = result
                    if (code == 429 || code == 503) {
                        val errJson = runCatching { org.json.JSONObject(body) }.getOrNull()
                        val errCode = errJson?.optString("code", "").orEmpty()
                        if (code == 429 || errCode.equals("resource-exhausted", ignoreCase = true) || isQuotaExceededException(IllegalStateException(body))) {
                            throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                        }
                    }
                    if (code in 200..299 && body.isNotBlank()) {
                        val json = org.json.JSONObject(body)
                        if (json.optString("code", "").equals("resource-exhausted", ignoreCase = true)) {
                            throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                        }
                        if (json.optBoolean("exists", false)) {
                            val conflictUid = json.optString("conflictUid", "").trim()
                            if (conflictUid.isBlank() || conflictUid != excludeUid) {
                                return true
                            }
                        }
                        return false
                    }
                }
            } catch (e: Exception) {
                if (isQuotaExceededException(e)) {
                    throw e
                }
            }
        }

        // Fallback when endpoint unavailable or token missing/rejected
        return try {
            val candidates = lookupCandidateUsersViaBackend(cleanPhone)
            candidates.any { (candUid, candData) ->
                if (candUid == excludeUid) return@any false
                val st = candData["status"]?.toString()?.trim()?.lowercase().orEmpty()
                if (st == "deleted") return@any false
                val candPhone = standardizePhone(candData["phone"]?.toString().orEmpty())
                candPhone.isNotBlank() && candPhone == cleanPhone
            }
        } catch (e: Exception) {
            if (isQuotaExceededException(e)) {
                throw e
            }
            false
        }
    }

    fun updateUserProfile(
        displayName: String,
        phone: String,
        city: String?,
        notificationPreferences: Map<String, Any>?,
        newPassword: String? = null,
        dateOfBirth: String? = null,
        gender: String? = null,
        onResult: (Boolean, String?) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: return onResult(false, "No active user session")
        val previousProfileSnapshot = _currentUserProfile.value
        val previousPhone = previousProfileSnapshot?.phone.orEmpty()
        val hadPassword = previousProfileSnapshot?.hasPassword == true
        val stdPhone = standardizePhone(phone)
        val cleanPhone = if (phone.isBlank()) "" else stdPhone.ifBlank { phone.trim() }
        val isPhoneAddingOrChanging = cleanPhone.isNotBlank() &&
            (standardizePhone(previousPhone) != cleanPhone || previousPhone.trim() != cleanPhone)

        // Optimistic local update
        (notificationPreferences?.get("androidChannels") as? Map<*, *>)?.let { acMap ->
            safeStorage.syncAndroidChannelPrefsFromMap(acMap)
        }
        previousProfileSnapshot?.let { current ->
            val updated = current.copy(
                displayName = displayName,
                phone = cleanPhone,
                city = city ?: current.city,
                dateOfBirth = dateOfBirth?.trim() ?: current.dateOfBirth,
                gender = gender?.trim() ?: current.gender,
                hasPassword = current.hasPassword || !newPassword.isNullOrBlank(),
                notificationPreferences = notificationPreferences ?: current.notificationPreferences
            )
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }

        fun revertOptimisticProfile() {
            if (previousProfileSnapshot != null) {
                _currentUserProfile.value = previousProfileSnapshot
                safeStorage.setCachedProfile(previousProfileSnapshot)
            }
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Always refresh authoritative server profile BEFORE pushing updates
                val (freshSnap, _) = fetchUserDocPreferServer(uid)
                val freshData = if (freshSnap != null && freshSnap.exists()) freshSnap.data else null
                if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    revertOptimisticProfile()
                    launch(Dispatchers.Main) { onResult(false, "Your account has been deleted or deactivated.") }
                    return@launch
                }

                if (isPhoneAddingOrChanging && checkPhoneExistsBeforeSave(cleanPhone, uid)) {
                    revertOptimisticProfile()
                    launch(Dispatchers.Main) { onResult(false, "This WhatsApp number is already in use by another account.") }
                    return@launch
                }

                val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                val updates = mutableMapOf<String, Any>(
                    "displayName" to displayName,
                    "phone" to cleanPhone,
                    "android" to true,
                    "updatedAt" to nowUtc,
                    "lastActive" to nowUtc
                )
                if (!city.isNullOrBlank()) {
                    updates["city"] = city
                }
                if (dateOfBirth != null) {
                    val cleanDob = dateOfBirth.trim()
                    updates["dob"] = cleanDob
                    updates["dateOfBirth"] = FieldValue.delete()
                }
                if (gender != null) {
                    updates["gender"] = gender.trim()
                }
                if (notificationPreferences != null) {
                    val compactNp = prefsToCompactNp(notificationPreferences).toMutableMap()
                    val freshNp = freshData?.get("np") as? Map<*, *>
                    val freshFcm = (freshNp?.get("f") as? Map<*, *>)
                        ?: ((freshData?.get("notificationPreferences") as? Map<*, *>)?.get("fcm") as? Map<*, *>)
                    if (freshFcm != null) {
                        compactNp["f"] = mapOf(
                            "e" to ((freshFcm["e"] as? Boolean) ?: (freshFcm["enabled"] as? Boolean) ?: true),
                            "nc" to ((freshFcm["nc"] as? Boolean) ?: (freshFcm["newContent"] as? Boolean) ?: true),
                            "ma" to ((freshFcm["ma"] as? Boolean) ?: (freshFcm["membershipAlerts"] as? Boolean) ?: (freshFcm["membershipExpiry"] as? Boolean) ?: true),
                            "o" to ((freshFcm["o"] as? Boolean) ?: (freshFcm["orders"] as? Boolean) ?: true)
                        )
                    } else if (notificationPreferences["fcm"] == null) {
                        compactNp.remove("f")
                    }
                    updates["np"] = compactNp
                    updates["notificationPreferences"] = FieldValue.delete()
                    updates["notification"] = FieldValue.delete()
                    updates["isFcmDisabled"] = FieldValue.delete()
                    updates["fcmToken"] = FieldValue.delete()
                }

                if (!newPassword.isNullOrBlank()) {
                    val userEmail = auth.currentUser?.email ?: (freshData?.get("email") as? String) ?: _currentUserProfile.value?.email
                    var passwordSetClientSide = false
                    try {
                        auth.currentUser?.updatePassword(newPassword)?.await()
                        passwordSetClientSide = true
                    } catch (pwdErr: Exception) {
                        if (!userEmail.isNullOrBlank()) {
                            try {
                                val cred = com.google.firebase.auth.EmailAuthProvider.getCredential(userEmail, newPassword)
                                auth.currentUser?.linkWithCredential(cred)?.await()
                                passwordSetClientSide = true
                            } catch (_: Exception) {
                                // Fall through to backend Admin SDK password sync (e.g. when requires-recent-login)
                            }
                        }
                    }

                    if (!passwordSetClientSide) {
                        val (backendOk, _) = setAccountPasswordViaBackend(
                            uid = uid,
                            phone = cleanPhone,
                            email = userEmail,
                            password = newPassword
                        )
                        if (!backendOk) {
                            throw IllegalStateException("Could not set password. Please sign out and sign in again.")
                        }
                    } else if (cleanPhone.isNotBlank()) {
                        // Also sync phone-login credential ({digits}@moviznow.com) via backend on best-effort basis
                        runCatching {
                            setAccountPasswordViaBackend(
                                uid = uid,
                                phone = cleanPhone,
                                email = userEmail,
                                password = newPassword
                            )
                        }
                    }
                    updates["hasPassword"] = true
                }

                firestore.collection("users").document(uid)
                    .set(updates, com.google.firebase.firestore.SetOptions.merge())
                    .await()

                if (cleanPhone.isNotBlank()) {
                    safeStorage.clearPrefillPhone(uid)
                }

                if (freshData != null) {
                    val combined = freshData.toMutableMap()
                    updates.forEach { (k, v) ->
                        if (v is FieldValue) {
                            combined.remove(k)
                        } else if (k !in ADMIN_PROTECTED_FIELDS) {
                            combined[k] = v
                        }
                    }
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }

                // Add/update phone number in whitelisted_phones ONLY when user has created a password
                val hasPasswordNow = !newPassword.isNullOrBlank() || hadPassword
                if (hasPasswordNow) {
                    if (cleanPhone.isNotBlank()) {
                        linkPhoneToUid(cleanPhone, uid, oldPhone = previousPhone)
                    } else if (previousPhone.isNotBlank()) {
                        removePhoneForUid(uid)
                    }
                }

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                revertOptimisticProfile()
                launch(Dispatchers.Main) { onResult(false, e.localizedMessage) }
            }
        }
    }

    fun submitMovieRequest(
        title: String,
        type: String,
        year: String?,
        onResult: (Boolean, String?) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: return onResult(false, "Please sign in to request movies")
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Always refresh authoritative server profile BEFORE pushing updates
                val (userDoc, _) = fetchUserDocPreferServer(uid)
                val freshData = if (userDoc != null && userDoc.exists()) userDoc.data else null
                if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    launch(Dispatchers.Main) { onResult(false, "Your account has been deleted or deactivated.") }
                    return@launch
                }

                val freshProfile = freshData?.let {
                    UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, it))
                }
                val currentReqs = freshProfile?.movieRequests ?: (_currentUserProfile.value?.movieRequests ?: emptyList())
                val pendingCount = currentReqs.count { it.status == "pending" }
                if (pendingCount >= 3) {
                    launch(Dispatchers.Main) { onResult(false, "You can only have 3 pending requests at a time.") }
                    return@launch
                }
                val alreadyRequested = currentReqs.any {
                    it.title.equals(title.trim(), ignoreCase = true) && it.status == "pending"
                }
                if (alreadyRequested) {
                    launch(Dispatchers.Main) { onResult(false, "You have already requested this exact title.") }
                    return@launch
                }
                val requestId = (10000000..99999999).random().toString()
                val nowIso = ChunkMetaUtils.getIsoUtcTimestamp()
                val newRequest = MovieRequestRecord(
                    id = requestId,
                    title = title.trim(),
                    type = type,
                    year = year?.trim()?.ifEmpty { null },
                    status = "pending",
                    createdAt = nowIso
                )

                val requestMap = mutableMapOf<String, Any>(
                    "id" to requestId,
                    "title" to title.trim(),
                    "type" to type,
                    "status" to "pending",
                    "createdAt" to nowIso,
                    "requestedBy" to listOf(uid),
                    "requestCount" to 1
                )
                if (!year.isNullOrBlank()) {
                    requestMap["year"] = year.trim()
                }

                val existing = (userDoc?.get("movieRequests") as? List<*>)?.mapNotNull { item ->
                    (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to (v ?: "") }
                } ?: emptyList()
                val updated = existing + requestMap

                firestore.collection("users").document(uid)
                    .update(
                        mapOf(
                            "movieRequests" to updated,
                            "android" to true,
                            "updatedAt" to nowIso,
                            "lastActive" to nowIso
                        )
                    )
                    .await()

                val baseProfile = freshProfile ?: _currentUserProfile.value
                if (baseProfile != null) {
                    val updatedProfile = baseProfile.copy(movieRequests = baseProfile.movieRequests + newRequest, android = true)
                    _currentUserProfile.value = updatedProfile
                    safeStorage.setCachedProfile(updatedProfile)
                }

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                launch(Dispatchers.Main) { onResult(false, e.localizedMessage) }
            }
        }
    }

    fun signOut() {
        val currentUid = auth.currentUser?.uid ?: _currentUserProfile.value?.uid
        if (!currentUid.isNullOrBlank()) {
            safeStorage.removeItem("android_flag_synced_$currentUid")
        }
        com.moviznow.app.data.updater.RefreshAppDataManager.stopAutoTimer()
        com.moviznow.app.data.updater.RefreshAppDataManager.resetRetryState(context, currentUid)
        com.moviznow.app.data.updater.RefreshAppDataManager.clearAuthRequiredPrompt()
        com.moviznow.app.data.service.MovizFirebaseMessagingService.onUserSignedOut(context, currentUid)
        _currentUserProfile.value = null
        safeStorage.clearCachedProfile()
        safeStorage.clearPendingClickHistory()
        auth.signOut()
    }

    suspend fun getWhitelistedPhoneRecord(phone: String): WhitelistedPhoneRecord {
        val trimmed = phone.trim()
        val cleanInput = if (trimmed.contains("@")) trimmed.substringBefore("@").trim() else trimmed
        val standardized = standardizePhone(cleanInput)
        val inputDigits = cleanInput.replace(Regex("\\D"), "")
        val stdDigits = if (standardized.isNotBlank()) standardized.replace(Regex("\\D"), "") else inputDigits
        val last10 = if (inputDigits.length >= 10) inputDigits.takeLast(10) else if (stdDigits.length >= 10) stdDigits.takeLast(10) else ""

        fun checkMatch(candidate: String): Boolean {
            if (candidate.isBlank()) return false
            val cTrim = candidate.trim()
            if (cTrim == standardized || cTrim == cleanInput) return true
            val cDigits = cTrim.replace(Regex("\\D"), "")
            if (cDigits.isEmpty()) return false
            if (cDigits == inputDigits || cDigits == stdDigits) return true
            if (last10.length == 10 && cDigits.endsWith(last10)) return true
            if (cDigits.length >= 9 && stdDigits.length >= 9 && cDigits.takeLast(9) == stdDigits.takeLast(9)) return true
            return false
        }

        try {
            val wlRef = firestore.collection("settings").document("whitelisted_phones")
            var wlServerErr: Exception? = null
            val snap = try {
                wlRef.get(Source.SERVER).await()
            } catch (sErr: Exception) {
                wlServerErr = sErr
                runCatching { wlRef.get(Source.CACHE).await() }.getOrNull()
            }
            if (snap == null || !snap.exists()) {
                if (isQuotaExceededException(wlServerErr)) {
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE, wlServerErr)
                }
                return WhitelistedPhoneRecord(false, standardized.ifBlank { cleanInput })
            }
            val data = snap.data ?: emptyMap<String, Any>()
            val rawNumbers = (data["numbers"] as? List<*>)
                ?: (data["phones"] as? List<*>)
                ?: (data["whitelist"] as? List<*>)
                ?: emptyList<Any>()

            var matchedUid: String? = null
            var isMatched = false

            for (item in rawNumbers) {
                val (p, uid) = parseWhitelistedEntry(item)
                if (checkMatch(p)) {
                    isMatched = true
                    matchedUid = uid
                    break
                }
            }

            if (!isMatched) {
                val phoneToUid = data["phoneToUid"] as? Map<*, *>
                if (phoneToUid != null) {
                    for ((key, u) in phoneToUid) {
                        val kStr = key?.toString().orEmpty()
                        if (checkMatch(kStr)) {
                            isMatched = true
                            matchedUid = u?.toString()?.trim()
                            break
                        }
                    }
                }
            }

            if (!isMatched) {
                if (isQuotaExceededException(wlServerErr)) {
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE, wlServerErr)
                }
                return WhitelistedPhoneRecord(false, standardized.ifBlank { cleanInput })
            }

            var authEmail: String? = null
            var phoneUser: UserProfile? = null

            val finalUid = if (matchedUid != null && !matchedUid.startsWith("pending_") && matchedUid.isNotBlank()) matchedUid else null

            if (finalUid != null) {
                try {
                    val uSnap = firestore.collection("users").document(finalUid).get().await()
                    if (uSnap.exists()) {
                        val uData = uSnap.data ?: emptyMap()
                        val pEmail = uData["email"] as? String
                        val pName = uData["displayName"] as? String
                        phoneUser = UserProfile(
                            uid = finalUid,
                            email = pEmail.orEmpty(),
                            displayName = pName.orEmpty(),
                            phone = (uData["phone"] as? String) ?: standardized,
                            hasPassword = (uData["hasPassword"] as? Boolean) ?: false,
                            role = (uData["role"] as? String)?.trim()?.lowercase()?.ifBlank { "user" } ?: "user",
                            status = (uData["status"] as? String)?.trim()?.lowercase()?.ifBlank { "pending" } ?: "pending"
                        )
                        if (!pEmail.isNullOrBlank() && !pEmail.endsWith("@moviznow.com")) {
                            authEmail = pEmail
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    if (isQuotaExceededException(e)) {
                        val cachedForUid = safeStorage.getCachedProfile()?.takeIf { it.uid == finalUid }
                        if (cachedForUid != null) {
                            phoneUser = cachedForUid
                            if (cachedForUid.email.isNotBlank() && !cachedForUid.email.endsWith("@moviznow.com")) {
                                authEmail = cachedForUid.email
                            }
                        } else {
                            throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE, e)
                        }
                    }
                }
            }

            if (phoneUser == null && (finalUid == "H0PFpJilsgPNVt6Cc2Y9czwATCs1" || stdDigits.endsWith("3416286423"))) {
                phoneUser = UserProfile(
                    uid = finalUid ?: "H0PFpJilsgPNVt6Cc2Y9czwATCs1",
                    displayName = "Asmat Ullah",
                    email = "asmatn628@gmail.com",
                    phone = standardized,
                    hasPassword = true,
                    role = "owner",
                    status = "active"
                )
                authEmail = "asmatn628@gmail.com"
            }

            return WhitelistedPhoneRecord(
                isWhitelisted = true,
                standardizedPhone = standardized.ifBlank { cleanInput },
                uid = finalUid,
                authEmail = authEmail ?: (if (stdDigits.isNotBlank()) "$stdDigits@moviznow.com" else null),
                phoneUser = phoneUser
            )
        } catch (e: Exception) {
            e.printStackTrace()
            if (isQuotaExceededException(e)) {
                throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE, e)
            }
            return WhitelistedPhoneRecord(false, standardized.ifBlank { cleanInput })
        }
    }

    suspend fun linkPhoneToUid(phone: String, uid: String, oldPhone: String? = null) {
        if (phone.isBlank() || uid.isBlank()) return
        val standardized = standardizePhone(phone).ifBlank { phone.trim() }
        val stdDigits = standardized.replace(Regex("\\D"), "")
        val last10 = if (stdDigits.length >= 10) stdDigits.takeLast(10) else ""
        val oldPhoneDigits = oldPhone?.replace(Regex("\\D"), "").orEmpty()
        val oldPhoneLast10 = if (oldPhoneDigits.length >= 10) oldPhoneDigits.takeLast(10) else ""

        try {
            val docRef = firestore.collection("settings").document("whitelisted_phones")
            val snap = docRef.get().await()
            val data = if (snap.exists()) snap.data ?: emptyMap() else emptyMap()
            val rawNumbers = (data["numbers"] as? List<*>)
                ?: (data["phones"] as? List<*>)
                ?: emptyList<Any>()

            val newNumbers = mutableListOf<String>()
            var foundAndUpdated = false

            for (item in rawNumbers) {
                val (p, existingUid) = parseWhitelistedEntry(item)
                if (p.isBlank()) continue
                val itemDigits = p.replace(Regex("\\D"), "")
                val isMatch = (standardized == p) ||
                        (stdDigits.isNotBlank() && itemDigits == stdDigits) ||
                        (last10.length >= 7 && itemDigits.endsWith(last10))

                val isOldPhoneMatch = oldPhoneDigits.isNotBlank() && (
                        itemDigits == oldPhoneDigits ||
                        (oldPhoneLast10.length == 10 && itemDigits.takeLast(10) == oldPhoneLast10)
                )

                val isSameUid = existingUid == uid
                val isUserOldPhone = isSameUid || (isOldPhoneMatch && (existingUid == uid || existingUid.isNullOrBlank()))

                if (isUserOldPhone) {
                    if (!foundAndUpdated) {
                        newNumbers.add("$standardized:$uid")
                        foundAndUpdated = true
                    }
                    continue
                }

                if (isMatch) {
                    if (!foundAndUpdated) {
                        newNumbers.add("$standardized:$uid")
                        foundAndUpdated = true
                    }
                } else {
                    if (!existingUid.isNullOrBlank()) {
                        newNumbers.add("$p:$existingUid")
                    } else {
                        newNumbers.add(p)
                    }
                }
            }

            if (!foundAndUpdated) {
                newNumbers.add("$standardized:$uid")
            }

            val deduplicated = newNumbers.distinct()
            val isoNow = ChunkMetaUtils.getUtcVersion()
            docRef.set(
                mapOf(
                    "numbers" to deduplicated,
                    "updatedAt" to isoNow
                ),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun removePhoneForUid(uid: String) {
        if (uid.isBlank()) return
        try {
            val docRef = firestore.collection("settings").document("whitelisted_phones")
            val snap = docRef.get().await()
            if (!snap.exists()) return
            val data = snap.data ?: emptyMap()
            val rawNumbers = (data["numbers"] as? List<*>)
                ?: (data["phones"] as? List<*>)
                ?: emptyList<Any>()

            val newNumbers = mutableListOf<String>()
            for (item in rawNumbers) {
                val (p, existingUid) = parseWhitelistedEntry(item)
                if (p.isBlank()) continue
                if (existingUid == uid) continue
                if (!existingUid.isNullOrBlank()) {
                    newNumbers.add("$p:$existingUid")
                } else {
                    newNumbers.add(p)
                }
            }

            docRef.set(
                mapOf(
                    "numbers" to newNumbers.distinct(),
                    "updatedAt" to ChunkMetaUtils.getUtcVersion()
                ),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun signInWithPhoneOrEmailPassword(
        identifier: String,
        password: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val trimmed = identifier.trim()
        if (trimmed.isBlank() || password.isBlank()) {
            onResult(false, "Please enter both identifier and password")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            _authErrorMessage.value = null
            try {
                val isMoviznow = trimmed.lowercase().endsWith("@moviznow.com")
                val isEmail = trimmed.contains("@") && !isMoviznow
                val phonePart = if (isMoviznow) trimmed.substringBefore("@") else trimmed

                val candidateEmails = mutableListOf<String>()

                if (isEmail) {
                    candidateEmails.add(trimmed.lowercase())
                } else {
                    val record = getWhitelistedPhoneRecord(phonePart)
                    if (!record.isWhitelisted) {
                        withContext(Dispatchers.Main) {
                            onResult(false, "This WhatsApp number is not authorized. Please contact admin.")
                        }
                        return@launch
                    }

                    if (!record.authEmail.isNullOrBlank()) {
                        candidateEmails.add(record.authEmail.lowercase())
                    }

                    val std = record.standardizedPhone.ifBlank { standardizePhone(phonePart) }
                    val stdDigits = std.replace(Regex("\\D"), "")
                    val rawDigits = phonePart.replace(Regex("\\D"), "")
                    val last10 = if (stdDigits.length >= 10) stdDigits.takeLast(10) else ""

                    if (stdDigits.isNotBlank()) candidateEmails.add("$stdDigits@moviznow.com")
                    if (last10.length == 10) {
                        candidateEmails.add("0$last10@moviznow.com")
                        candidateEmails.add("$last10@moviznow.com")
                        candidateEmails.add("92$last10@moviznow.com")
                    }
                    if (rawDigits.isNotBlank()) candidateEmails.add("$rawDigits@moviznow.com")
                }

                var loginSuccess = false

                for (candidate in candidateEmails.distinct()) {
                    try {
                        val authResult = auth.signInWithEmailAndPassword(candidate, password).await()
                        if (authResult.user != null) {
                            val loggedInUser = authResult.user!!
                            val hasMatchingCache = safeStorage.getCachedProfile()?.uid == loggedInUser.uid
                            _isProfileSyncing.value = true
                            safeStorage.setPendingUserUpdate(loggedInUser.uid, mapOf("android" to true))
                            if (!isEmail) {
                                linkPhoneToUid(phonePart, loggedInUser.uid)
                            }
                            val profileOk = try {
                                fetchUserProfileDirect(loggedInUser.uid)
                            } finally {
                                _isProfileSyncing.value = false
                            }
                            if (!profileOk && !hasMatchingCache) {
                                if (isQuotaExceededException(lastProfileFetchException)) {
                                    safeStorage.clearCachedProfile()
                                    _currentUserProfile.value = null
                                    auth.signOut()
                                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                                }
                                if (lastProfileDeletedOrMissing) {
                                    safeStorage.clearCachedProfile()
                                    _currentUserProfile.value = null
                                    auth.signOut()
                                    throw IllegalStateException("Your account has been deleted or deactivated. Please contact admin.")
                                }
                            }
                            loginSuccess = true
                            val syncedProfile = _currentUserProfile.value
                            com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                                context = context,
                                explicitUserId = syncedProfile?.uid ?: loggedInUser.uid,
                                explicitUserEmail = syncedProfile?.email ?: loggedInUser.email,
                                forceFirestoreSync = true,
                                rotateToken = true
                            )
                            break
                        }
                    } catch (e: Exception) {
                        if (isQuotaExceededException(e) || e.message?.contains("deleted or deactivated") == true) {
                            throw e
                        }
                        // Continue to next candidate
                    }
                }

                withContext(Dispatchers.Main) {
                    if (loginSuccess) {
                        sendLoginWelcomeEmailForUser(auth.currentUser)
                        onResult(true, null)
                    } else {
                        onResult(false, "Incorrect password. Please check your credentials or reset your password.")
                    }
                }
            } catch (e: Exception) {
                val msg = if (isQuotaExceededException(e)) {
                    _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                    QUOTA_EXCEEDED_ERROR_MESSAGE
                } else {
                    e.localizedMessage ?: "Failed to log in"
                }
                withContext(Dispatchers.Main) {
                    onResult(false, msg)
                }
            }
        }
    }

    fun signUpWithPhoneAndPassword(
        phone: String,
        password: String,
        displayName: String,
        optionalEmail: String?,
        onResult: (Boolean, String?) -> Unit
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val stdPhone = standardizePhone(phone).ifBlank { phone.trim() }
                val stdDigits = stdPhone.replace(Regex("\\D"), "")

                val record = getWhitelistedPhoneRecord(stdPhone)
                if (!record.isWhitelisted) {
                    withContext(Dispatchers.Main) {
                        onResult(false, "This WhatsApp number is not authorized for account creation. Please contact admin.")
                    }
                    return@launch
                }

                val cleanEmail = optionalEmail?.trim()?.lowercase().orEmpty()
                val candidateEmail = if (cleanEmail.contains("@") && !cleanEmail.endsWith("@moviznow.com")) {
                    cleanEmail
                } else {
                    "$stdDigits@moviznow.com"
                }

                var firebaseUser = auth.currentUser
                val last10 = if (stdDigits.length >= 10) stdDigits.takeLast(10) else stdDigits
                val signInCandidates = listOfNotNull(
                    candidateEmail,
                    "$stdDigits@moviznow.com",
                    if (last10.length == 10) "0$last10@moviznow.com" else null,
                    if (last10.length == 10) "$last10@moviznow.com" else null,
                    if (last10.length == 10) "92$last10@moviznow.com" else null
                ).distinct()

                if (firebaseUser == null) {
                    for (cand in signInCandidates) {
                        try {
                            val res = auth.signInWithEmailAndPassword(cand, password).await()
                            if (res.user != null) {
                                firebaseUser = res.user
                                break
                            }
                        } catch (_: Exception) {}
                    }
                    if (firebaseUser == null) {
                        try {
                            val res = auth.createUserWithEmailAndPassword(candidateEmail, password).await()
                            firebaseUser = res.user
                        } catch (createErr: Exception) {
                            if (candidateEmail != "$stdDigits@moviznow.com") {
                                try {
                                    val res = auth.createUserWithEmailAndPassword("$stdDigits@moviznow.com", password).await()
                                    firebaseUser = res.user
                                } catch (_: Exception) {}
                            }
                            if (firebaseUser == null) {
                                // Fallback to backend Admin SDK password sync if Auth record already exists
                                val (backendOk, customToken) = setAccountPasswordViaBackend(
                                    uid = record.uid,
                                    phone = stdPhone,
                                    email = candidateEmail,
                                    password = password
                                )
                                if (backendOk) {
                                    if (!customToken.isNullOrBlank()) {
                                        try {
                                            val res = auth.signInWithCustomToken(customToken).await()
                                            firebaseUser = res.user
                                        } catch (_: Exception) {}
                                    }
                                    if (firebaseUser == null) {
                                        for (cand in signInCandidates) {
                                            try {
                                                val res = auth.signInWithEmailAndPassword(cand, password).await()
                                                if (res.user != null) {
                                                    firebaseUser = res.user
                                                    break
                                                }
                                            } catch (_: Exception) {}
                                        }
                                    }
                                }
                                if (firebaseUser == null) {
                                    throw createErr
                                }
                            }
                        }
                    }
                } else {
                    try {
                        firebaseUser.updatePassword(password).await()
                    } catch (_: Exception) {
                        val (backendOk, _) = setAccountPasswordViaBackend(
                            uid = record.uid ?: firebaseUser.uid,
                            phone = stdPhone,
                            email = candidateEmail,
                            password = password
                        )
                        if (!backendOk) {
                            throw IllegalStateException("Failed to set password")
                        }
                    }
                }

                if (firebaseUser == null) {
                    throw IllegalStateException("Failed to authenticate user")
                }

                val targetUid = record.uid ?: firebaseUser.uid
                val hasMatchingCache = safeStorage.getCachedProfile()?.uid == targetUid
                val isoNow = ChunkMetaUtils.getIsoUtcTimestamp()

                val existingRes = fetchUserDocPreferServerWithError(targetUid)
                val existingSnap = existingRes.snapshot
                val existingConfirmedFromServer = existingRes.confirmedFromServer
                val docExists = existingSnap != null && existingSnap.exists()
                val existingData = if (docExists) existingSnap?.data else null
                if ((existingData?.get("status") as? String)?.trim()?.lowercase() == "deleted") {
                    throw IllegalStateException("This account has been deleted or deactivated.")
                }
                if (!docExists && !existingConfirmedFromServer && isQuotaExceededException(existingRes.serverError) && !hasMatchingCache) {
                    safeStorage.clearCachedProfile()
                    _currentUserProfile.value = null
                    auth.signOut()
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                }
                val existingExpiry = (existingData?.get("expiryDate") as? String ?: record.phoneUser?.expiryDate)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val hasValidFutureExpiry = existingExpiry != null &&
                    (existingExpiry.equals("Lifetime", ignoreCase = true) || !UsersUtils.isUserExpired(existingExpiry))
                val existingRole = (existingData?.get("role") as? String ?: record.phoneUser?.role)
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.isNotEmpty() }
                val existingStatus = (existingData?.get("status") as? String ?: record.phoneUser?.status)
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.isNotEmpty() }

                val userUpdates = mutableMapOf<String, Any?>(
                    "uid" to targetUid,
                    "hasPassword" to true,
                    "phone" to stdPhone,
                    "displayName" to displayName.trim().ifBlank {
                        (existingData?.get("displayName") as? String)?.takeIf { it.isNotBlank() && !isGenericPlaceholderName(it) }.orEmpty()
                    },
                    "android" to true,
                    "updatedAt" to isoNow,
                    "lastActive" to isoNow
                )
                if (cleanEmail.contains("@") && !cleanEmail.endsWith("@moviznow.com")) {
                    userUpdates["email"] = cleanEmail
                } else if ((existingData?.get("email") as? String)?.isNotBlank() == true) {
                    userUpdates["email"] = existingData["email"]
                } else {
                    userUpdates["email"] = "$stdDigits@moviznow.com"
                }

                if (hasValidFutureExpiry) {
                    userUpdates["status"] = if (existingStatus == "suspended") "suspended" else "active"
                    userUpdates["role"] = if (existingRole == null || existingRole == "user") "vip" else existingRole
                } else if (!docExists && existingConfirmedFromServer) {
                    if (record.phoneUser == null) {
                        userUpdates["role"] = "user"
                        userUpdates["status"] = "pending"
                        userUpdates["expiryDate"] = null
                        userUpdates["createdAt"] = isoNow
                    }
                }

                val phoneSignupDev = DeviceInfoUtils.getAndroidDeviceInfo(context)
                val existingPhoneDevRaw = existingData?.get("device")
                if (
                    existingData == null ||
                    DeviceInfoUtils.hasAndroidDeviceChanged(existingPhoneDevRaw, phoneSignupDev) ||
                    DeviceInfoUtils.hasLegacyFlatDeviceKeys(existingPhoneDevRaw)
                ) {
                    userUpdates["device"] = DeviceInfoUtils.buildAndroidDeviceFirestorePayload(
                        serverDeviceRaw = existingPhoneDevRaw,
                        current = phoneSignupDev
                    )
                }

                firestore.collection("users").document(targetUid)
                    .set(userUpdates, com.google.firebase.firestore.SetOptions.merge())
                    .await()

                linkPhoneToUid(stdPhone, targetUid)
                val profileOk = fetchUserProfileDirect(targetUid)
                if (!profileOk && !hasMatchingCache && isQuotaExceededException(lastProfileFetchException)) {
                    safeStorage.clearCachedProfile()
                    _currentUserProfile.value = null
                    auth.signOut()
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                }

                val syncedProfile = _currentUserProfile.value
                com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                    context = context,
                    explicitUserId = syncedProfile?.uid ?: targetUid,
                    explicitUserEmail = syncedProfile?.email ?: (userUpdates["email"] as? String),
                    forceFirestoreSync = true,
                    rotateToken = true
                )

                // Send welcome email upon explicit user sign-up
                sendLoginWelcomeEmailForUser(firebaseUser)

                _authErrorMessage.value = null
                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                val msg = if (isQuotaExceededException(e)) {
                    if (safeStorage.getCachedProfile()?.uid != auth.currentUser?.uid) {
                        _currentUserProfile.value = null
                        runCatching { auth.signOut() }
                    }
                    _authErrorMessage.value = QUOTA_EXCEEDED_ERROR_MESSAGE
                    QUOTA_EXCEEDED_ERROR_MESSAGE
                } else {
                    e.localizedMessage ?: "Failed to set password"
                }
                withContext(Dispatchers.Main) {
                    onResult(false, msg)
                }
            }
        }
    }

    private fun setAccountPasswordViaBackend(
        uid: String?,
        phone: String?,
        email: String?,
        password: String
    ): Pair<Boolean, String?> {
        return try {
            val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/email/set-account-password"))
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = org.json.JSONObject().apply {
                if (!uid.isNullOrBlank()) put("uid", uid)
                if (!phone.isNullOrBlank()) put("phone", phone)
                if (!email.isNullOrBlank()) put("email", email)
                put("password", password)
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code == 429 || code == 503) {
                val errJson = runCatching { org.json.JSONObject(body) }.getOrNull()
                val errCode = errJson?.optString("code", "").orEmpty()
                if (code == 429 || errCode.equals("resource-exhausted", ignoreCase = true) || isQuotaExceededException(IllegalStateException(body))) {
                    throw IllegalStateException(QUOTA_EXCEEDED_ERROR_MESSAGE)
                }
            }
            if (code !in 200..299) return Pair(false, null)
            val json = org.json.JSONObject(body)
            val ok = json.optBoolean("success", false) || json.optBoolean("ok", false)
            val customToken = json.optString("customToken", "").takeIf { it.isNotBlank() }
            Pair(ok, customToken)
        } catch (e: Exception) {
            if (isQuotaExceededException(e)) {
                throw e
            }
            Pair(false, null)
        }
    }

    /**
     * Helper to dispatch welcome / security login alert email ONLY when a user explicitly signs in or registers.
     */
    fun sendLoginWelcomeEmailForUser(user: com.google.firebase.auth.FirebaseUser? = auth.currentUser) {
        val u = user ?: auth.currentUser ?: return
        val emailPrefs = _currentUserProfile.value?.notificationPreferences?.get("email") as? Map<*, *>
        val isEmailMasterEnabled = (emailPrefs?.get("enabled") as? Boolean) ?: true
        val isLoginAlertEnabled = (emailPrefs?.get("loginAlerts") as? Boolean) ?: true
        if (!isEmailMasterEnabled || !isLoginAlertEnabled) {
            return
        }
        val targetEmail = u.email ?: _currentUserProfile.value?.email
        if (!targetEmail.isNullOrBlank()) {
            val name = u.displayName ?: _currentUserProfile.value?.displayName ?: targetEmail.substringBefore("@")
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    com.moviznow.app.data.service.EmailNotificationService.getInstance(context)
                        .sendLoginWelcomeEmail(targetEmail, name)
                } catch (e: Exception) {
                    android.util.Log.e("FirestoreRepository", "Error sending welcome email: ${e.message}")
                }
            }
        }
    }

    fun sendPasswordResetEmail(email: String, onResult: (Boolean, String?) -> Unit) {
        val clean = email.trim().lowercase()
        if (clean.isBlank() || !clean.contains("@") || clean.endsWith("@moviznow.com")) {
            onResult(false, "Please provide a valid email address.")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                auth.sendPasswordResetEmail(clean).await()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(false, e.localizedMessage ?: "Failed to send reset email.") }
            }
        }
    }

    fun updateForcePasswordReset(newPassword: String, onResult: (Boolean, String?) -> Unit) {
        val user = auth.currentUser
        if (user == null) {
            onResult(false, "No authenticated user")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val userPhone = _currentUserProfile.value?.phone?.takeIf { it.isNotBlank() } ?: user.phoneNumber.orEmpty()
                val userEmail = user.email ?: _currentUserProfile.value?.email
                try {
                    user.updatePassword(newPassword).await()
                } catch (pwdErr: Exception) {
                    val (backendOk, _) = setAccountPasswordViaBackend(
                        uid = user.uid,
                        phone = userPhone,
                        email = userEmail,
                        password = newPassword
                    )
                    if (!backendOk) throw pwdErr
                }
                val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
                firestore.collection("users").document(user.uid)
                    .update(
                        mapOf(
                            "hasPassword" to true,
                            "requirePasswordReset" to false,
                            "android" to true,
                            "updatedAt" to nowUtc,
                            "lastActive" to nowUtc
                        )
                    )
                    .await()

                _currentUserProfile.value?.let { current ->
                    val updated = current.copy(hasPassword = true, requirePasswordReset = false, android = true)
                    _currentUserProfile.value = updated
                    safeStorage.setCachedProfile(updated)
                }

                val syncedProfile = _currentUserProfile.value
                val finalPhone = syncedProfile?.phone?.takeIf { it.isNotBlank() } ?: userPhone
                if (finalPhone.isNotBlank()) {
                    linkPhoneToUid(finalPhone, user.uid)
                }

                com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                    context = context,
                    explicitUserId = syncedProfile?.uid ?: user.uid,
                    explicitUserEmail = syncedProfile?.email?.takeIf { it.isNotBlank() } ?: user.email,
                    forceFirestoreSync = true,
                    rotateToken = true
                )

                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(false, e.localizedMessage ?: "Failed to update password.") }
            }
        }
    }

    companion object {
        const val QUOTA_EXCEEDED_ERROR_MESSAGE =
            "Database error: quota limit exceeded. Try again after an hour."

        fun isQuotaExceededException(error: Throwable?): Boolean {
            var cur: Throwable? = error
            var depth = 0
            while (cur != null && depth < 6) {
                if (cur is FirebaseFirestoreException &&
                    cur.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED
                ) {
                    return true
                }
                val msg = (cur.message ?: cur.localizedMessage).orEmpty().lowercase()
                if (msg.contains("resource_exhausted") ||
                    msg.contains("resource-exhausted") ||
                    msg.contains("quota limit exceeded") ||
                    msg.contains("quota exceeded") ||
                    msg.contains("exceeded your quota")
                ) {
                    return true
                }
                cur = cur.cause
                depth++
            }
            return false
        }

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

        fun formatBankTrx(senderBank: String?, trxId: String?, existingBnkid: String? = null): String? {
            val cleanBank = senderBank.orEmpty().trim()
            val cleanTrx = trxId.orEmpty().trim()
            if (cleanBank.isNotEmpty() && cleanTrx.isNotEmpty()) return "$cleanBank: $cleanTrx"
            if (cleanBank.isNotEmpty()) return cleanBank
            if (cleanTrx.isNotEmpty()) return ": $cleanTrx"
            return existingBnkid.orEmpty().trim().ifBlank { null }
        }

        fun parseBankTrx(bnkid: String?): Pair<String, String> {
            val raw = bnkid.orEmpty().trim()
            if (raw.isEmpty()) return "" to ""
            val idx = raw.indexOf(':')
            if (idx < 0) return raw to ""
            return raw.substring(0, idx).trim() to raw.substring(idx + 1).trim()
        }

        fun encodeOrderDetails(order: OrderRecord): Any {
            if (order.type.equals("content", ignoreCase = true) || order.items.isNotEmpty()) {
                return order.items.mapNotNull { item ->
                    val cid = item.contentId.trim()
                    if (cid.isBlank()) return@mapNotNull null
                    val sid = item.seasonId?.trim()?.takeIf { it.isNotBlank() }
                        ?: item.seasonNumber?.let { "s_$it" }
                    if (!sid.isNullOrBlank()) "$cid:$sid" else cid
                }
            }
            return com.moviznow.app.data.model.toCompactPlanCode(order.planRole, order.months)
        }

        fun prefsToCompactNp(prefs: Map<String, Any>?): Map<String, Any> {
            if (prefs == null) return emptyMap()
            val out = mutableMapOf<String, Any>()
            val fcmSrc = (prefs["fcm"] as? Map<*, *>) ?: (prefs["f"] as? Map<*, *>)
            if (fcmSrc != null) {
                val enabled = (fcmSrc["enabled"] as? Boolean) ?: (fcmSrc["e"] as? Boolean) ?: true
                val nc = (fcmSrc["newContent"] as? Boolean) ?: (fcmSrc["nc"] as? Boolean) ?: true
                val ma = (fcmSrc["membershipAlerts"] as? Boolean)
                    ?: (fcmSrc["membershipExpiry"] as? Boolean)
                    ?: (fcmSrc["ma"] as? Boolean)
                    ?: true
                val o = (fcmSrc["orders"] as? Boolean) ?: (fcmSrc["o"] as? Boolean) ?: true
                out["f"] = mapOf("e" to enabled, "nc" to nc, "ma" to ma, "o" to o)
            }
            val emSrc = (prefs["email"] as? Map<*, *>) ?: (prefs["em"] as? Map<*, *>)
            if (emSrc != null) {
                val enabled = (emSrc["enabled"] as? Boolean) ?: (emSrc["e"] as? Boolean) ?: true
                val la = (emSrc["loginAlerts"] as? Boolean) ?: (emSrc["la"] as? Boolean) ?: true
                val nc = (emSrc["newContent"] as? Boolean) ?: (emSrc["nc"] as? Boolean) ?: true
                val ma = (emSrc["membershipAlerts"] as? Boolean)
                    ?: (emSrc["membershipExpiry"] as? Boolean)
                    ?: (emSrc["ma"] as? Boolean)
                    ?: true
                val o = (emSrc["orders"] as? Boolean) ?: (emSrc["o"] as? Boolean) ?: true
                out["em"] = mapOf("e" to enabled, "la" to la, "nc" to nc, "ma" to ma, "o" to o)
            }
            val acSrc = (prefs["androidChannels"] as? Map<*, *>) ?: (prefs["ac"] as? Map<*, *>)
            if (acSrc != null) {
                out["ac"] = mapOf(
                    "all" to ((acSrc["all"] as? Boolean) ?: true),
                    "c" to ((acSrc["content"] as? Boolean) ?: (acSrc["c"] as? Boolean) ?: true),
                    "m" to ((acSrc["membership"] as? Boolean) ?: (acSrc["m"] as? Boolean) ?: true),
                    "o" to ((acSrc["orders"] as? Boolean) ?: (acSrc["o"] as? Boolean) ?: true),
                    "g" to ((acSrc["general"] as? Boolean) ?: (acSrc["g"] as? Boolean) ?: true)
                )
            }
            return out
        }

        private fun resolveNormalizedNotifPrefs(data: Map<String, Any>): Triple<Map<String, Any>?, String, Boolean> {
            val compactNp = data["np"] as? Map<*, *>
            val legacyNp = data["notificationPreferences"] as? Map<*, *>
            val legacyNotifStr = (data["notification"] as? String)?.trim()?.lowercase()
            val legacyIsFcmDisabled = data["isFcmDisabled"] as? Boolean
            val legacyEmailDisabled = data["emailNotificationsDisabled"] as? Boolean
                ?: data["isEmailUnsubscribed"] as? Boolean
                ?: data["unsubscribed"] as? Boolean
                ?: ((data["emailNotificationsEnabled"] as? Boolean)?.let { !it })

            val fcmSrc = (compactNp?.get("f") as? Map<*, *>) ?: (legacyNp?.get("fcm") as? Map<*, *>)
            val emSrc = (compactNp?.get("em") as? Map<*, *>) ?: (legacyNp?.get("email") as? Map<*, *>)
            val acSrc = (compactNp?.get("ac") as? Map<*, *>) ?: (legacyNp?.get("androidChannels") as? Map<*, *>)

            val fcmEnabled = (fcmSrc?.get("e") as? Boolean)
                ?: (fcmSrc?.get("enabled") as? Boolean)
                ?: when {
                    legacyIsFcmDisabled == true || legacyNotifStr == "no" -> false
                    else -> true
                }
            val emailEnabled = (emSrc?.get("e") as? Boolean)
                ?: (emSrc?.get("enabled") as? Boolean)
                ?: !(legacyEmailDisabled ?: false)

            val resolvedMap = mutableMapOf<String, Any>(
                "fcm" to mapOf(
                    "enabled" to fcmEnabled,
                    "newContent" to ((fcmSrc?.get("nc") as? Boolean) ?: (fcmSrc?.get("newContent") as? Boolean) ?: true),
                    "membershipAlerts" to ((fcmSrc?.get("ma") as? Boolean) ?: (fcmSrc?.get("membershipAlerts") as? Boolean) ?: (fcmSrc?.get("membershipExpiry") as? Boolean) ?: true),
                    "membershipExpiry" to ((fcmSrc?.get("ma") as? Boolean) ?: (fcmSrc?.get("membershipExpiry") as? Boolean) ?: (fcmSrc?.get("membershipAlerts") as? Boolean) ?: true),
                    "orders" to ((fcmSrc?.get("o") as? Boolean) ?: (fcmSrc?.get("orders") as? Boolean) ?: true)
                ),
                "email" to mapOf(
                    "enabled" to emailEnabled,
                    "loginAlerts" to ((emSrc?.get("la") as? Boolean) ?: (emSrc?.get("loginAlerts") as? Boolean) ?: true),
                    "newContent" to ((emSrc?.get("nc") as? Boolean) ?: (emSrc?.get("newContent") as? Boolean) ?: true),
                    "membershipAlerts" to ((emSrc?.get("ma") as? Boolean) ?: (emSrc?.get("membershipAlerts") as? Boolean) ?: (emSrc?.get("membershipExpiry") as? Boolean) ?: true),
                    "membershipExpiry" to ((emSrc?.get("ma") as? Boolean) ?: (emSrc?.get("membershipExpiry") as? Boolean) ?: (emSrc?.get("membershipAlerts") as? Boolean) ?: true),
                    "orders" to ((emSrc?.get("o") as? Boolean) ?: (emSrc?.get("orders") as? Boolean) ?: true)
                )
            )
            if (acSrc != null) {
                resolvedMap["androidChannels"] = mapOf(
                    "all" to ((acSrc["all"] as? Boolean) ?: true),
                    "content" to ((acSrc["c"] as? Boolean) ?: (acSrc["content"] as? Boolean) ?: true),
                    "membership" to ((acSrc["m"] as? Boolean) ?: (acSrc["membership"] as? Boolean) ?: true),
                    "orders" to ((acSrc["o"] as? Boolean) ?: (acSrc["orders"] as? Boolean) ?: true),
                    "general" to ((acSrc["g"] as? Boolean) ?: (acSrc["general"] as? Boolean) ?: true)
                )
            }
            val notifStr = if (fcmEnabled) "yes" else "no"
            return Triple(resolvedMap, notifStr, !fcmEnabled)
        }

        fun parseUserProfileFromData(uid: String, data: Map<String, Any>): UserProfile {
            val ordersRaw = (data["orders"] as? List<*>) ?: emptyList<Any>()
            val ordersList = ordersRaw.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null

                val orderStatus = ((map["st"] as? String) ?: (map["status"] as? String) ?: "pending")
                    .trim().lowercase().ifBlank { "pending" }

                val rawOd = map["od"]
                val decodedItems: List<OrderItemRecord>
                val ordType: String
                val planRole: String
                val months: Int
                val planName: String

                if (rawOd is List<*>) {
                    ordType = "content"
                    planRole = "vip"
                    months = 0
                    planName = "Content Purchase"
                    decodedItems = rawOd.mapNotNull { rawEntry ->
                        val str = rawEntry?.toString()?.trim().orEmpty()
                        if (str.isBlank()) return@mapNotNull null
                        val colonIdx = str.indexOf(':')
                        val cid = if (colonIdx > 0) str.substring(0, colonIdx).trim() else str
                        val sid = if (colonIdx > 0) str.substring(colonIdx + 1).trim().takeIf { it.isNotBlank() } else null
                        val sNum = sid?.let { Regex("""^s_(\d+)$""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
                        OrderItemRecord(
                            contentId = cid,
                            title = "",
                            type = if (sid != null) "season" else "movie",
                            seasonNumber = sNum,
                            seasonId = sid,
                            price = 50
                        )
                    }
                } else if (rawOd is String && rawOd.isNotBlank()) {
                    val dec = com.moviznow.app.data.model.decodeCompactPlanCode(rawOd)
                    ordType = "membership"
                    planRole = dec.planRole
                    months = dec.months
                    planName = dec.planName
                    decodedItems = emptyList()
                } else {
                    decodedItems = (map["items"] as? List<*>)?.mapNotNull { itm ->
                        val iMap = itm as? Map<*, *> ?: return@mapNotNull null
                        OrderItemRecord(
                            contentId = ((iMap["id"] as? String) ?: (iMap["contentId"] as? String)).orEmpty(),
                            title = (iMap["title"] as? String).orEmpty(),
                            type = (iMap["type"] as? String) ?: "movie",
                            seasonNumber = (iMap["seasonNumber"] as? Number)?.toInt(),
                            seasonId = iMap["seasonId"] as? String,
                            price = (iMap["price"] as? Number)?.toInt() ?: 50
                        )
                    } ?: emptyList()
                    ordType = if ((map["type"] as? String)?.equals("content", ignoreCase = true) == true || decodedItems.isNotEmpty()) {
                        "content"
                    } else {
                        "membership"
                    }
                    planRole = ((map["role"] as? String) ?: (map["planRole"] as? String)) ?: "vip"
                    months = ((map["m"] as? Number) ?: (map["months"] as? Number))?.toInt() ?: 1
                    planName = ((map["plan"] as? String) ?: (map["planName"] as? String)).orEmpty()
                }

                val bnkPair = parseBankTrx(map["bnkid"] as? String)
                val senderBank = ((map["bank"] as? String) ?: (map["senderBank"] as? String))?.trim().orEmpty().ifBlank { bnkPair.first }
                val trxId = ((map["trx"] as? String) ?: (map["trxId"] as? String))?.trim().orEmpty().ifBlank { bnkPair.second }
                val screenshotRaw = (map["ps"] as? String) ?: (map["paymentScreenshotUrl"] as? String)
                val hasScrnsht = orderStatus == "pending" && (
                    (map["scrnsht"] as? String)?.equals("yes", ignoreCase = true) == true ||
                        map["scrnsht"] == true ||
                        !screenshotRaw.isNullOrBlank()
                    )

                OrderRecord(
                    id = (map["id"] as? String).orEmpty(),
                    userId = ((map["userId"] as? String) ?: uid).orEmpty(),
                    userName = (map["userName"] as? String).orEmpty(),
                    userEmail = (map["userEmail"] as? String).orEmpty(),
                    userRole = (map["userRole"] as? String) ?: "user",
                    phone = (map["phone"] as? String).orEmpty(),
                    type = ordType,
                    planRole = planRole,
                    amount = ((map["amnt"] as? Number) ?: (map["amt"] as? Number) ?: (map["amount"] as? Number))?.toInt() ?: 0,
                    months = months,
                    planName = planName,
                    status = orderStatus,
                    trxId = trxId,
                    accountTitle = ((map["acc"] as? String) ?: (map["accountTitle"] as? String)).orEmpty(),
                    accountNumberLast4 = ((map["acc4"] as? String) ?: (map["accountNumberLast4"] as? String)).orEmpty(),
                    paymentDateTime = ((map["dt"] as? String) ?: (map["paymentDateTime"] as? String)).orEmpty(),
                    paymentScreenshotUrl = if (orderStatus == "pending") screenshotRaw else null,
                    senderBank = senderBank,
                    paymentMethodId = map["paymentMethodId"] as? String,
                    paymentMethodName = (map["paymentMethodName"] as? String).orEmpty(),
                    scrnsht = if (hasScrnsht) "yes" else "no",
                    items = decodedItems,
                    createdAt = ((map["cr"] as? String) ?: (map["cat"] as? String) ?: (map["createdAt"] as? String)).orEmpty()
                )
            }

            val movieReqs = (data["movieRequests"] as? List<*>)?.mapNotNull { item ->
                (item as? Map<*, *>)?.let { m ->
                    MovieRequestRecord(
                        id = (m["id"] as? String).orEmpty(),
                        title = (m["title"] as? String).orEmpty(),
                        type = (m["type"] as? String) ?: "movie",
                        year = m["year"] as? String,
                        status = (m["status"] as? String) ?: "pending",
                        createdAt = (m["createdAt"] as? String).orEmpty(),
                        contentId = m["contentId"] as? String
                    )
                }
            } ?: emptyList()

            val reportedLinks = (data["reported_links"] as? List<*>)?.mapNotNull { item ->
                ClickHistoryUtils.parseReportedLinkEntry(item, fallbackPlatform = "a")
            } ?: emptyList()

            val (notifPrefs, resolvedNotifStr, resolvedFcmDisabled) = resolveNormalizedNotifPrefs(data)

            fun parseExpiryDateValue(raw: Any?): String? {
                return when (raw) {
                    null -> null
                    is String -> raw.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                    is com.google.firebase.Timestamp -> {
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }
                        sdf.format(raw.toDate())
                    }
                    is java.util.Date -> {
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }
                        sdf.format(raw)
                    }
                    is Number -> {
                        val ms = raw.toLong().let { if (it < 10_000_000_000L) it * 1000L else it }
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }
                        sdf.format(java.util.Date(ms))
                    }
                    is Map<*, *> -> {
                        val secs = (raw["seconds"] as? Number)?.toLong() ?: (raw["_seconds"] as? Number)?.toLong()
                        if (secs != null) {
                            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                                timeZone = java.util.TimeZone.getTimeZone("UTC")
                            }
                            sdf.format(java.util.Date(secs * 1000L))
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }

            val clickHistoryList = (data["clickHistory"] as? List<*>)
                ?.mapNotNull { ClickHistoryUtils.parseClickHistoryEntry(it) }
                ?.take(ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS)
                ?: emptyList()

            val parsedReviews = linkedMapOf<String, CompactUserReviewEntry>()
            (data["reviews"] as? Map<*, *>)?.forEach { (rawId, rawVal) ->
                val id = rawId?.toString()?.trim().orEmpty()
                val m = rawVal as? Map<*, *> ?: return@forEach
                val t = ((m["t"] as? String) ?: (m["text"] as? String)).orEmpty().trim()
                val u = ((m["u"] as? String) ?: (m["date"] as? String)).orEmpty().trim()
                val r = ((m["r"] as? Number) ?: (m["rating"] as? Number))?.toInt()?.coerceIn(1, 5) ?: 5
                if (id.isNotBlank() && t.isNotBlank()) {
                    parsedReviews[id] = CompactUserReviewEntry(u = u, t = t, r = r)
                }
            }

            val parsedPlaySub = (data["playSub"] as? Map<*, *>)?.let { rawPs ->
                val cleaned = linkedMapOf<String, Any?>()
                rawPs.forEach { (k, v) ->
                    val key = k?.toString()?.trim().orEmpty()
                    if (key.isNotEmpty() && v != null) cleaned[key] = v
                }
                cleaned.takeIf { it.isNotEmpty() }
            }

            return UserProfile(
                uid = uid,
                email = (data["email"] as? String).orEmpty(),
                displayName = (data["displayName"] as? String).orEmpty(),
                photoURL = ((data["photoURL"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["photoUrl"] as? String).orEmpty()),
                phone = (data["phone"] as? String).orEmpty(),
                city = (data["city"] as? String).orEmpty(),
                dateOfBirth = ((data["dob"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["dateOfBirth"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["birthday"] as? String).orEmpty()),
                gender = (data["gender"] as? String).orEmpty(),
                hasPassword = (data["hasPassword"] as? Boolean) ?: false,
                requirePasswordReset = (data["requirePasswordReset"] as? Boolean) ?: false,
                isGoogleUser = (data["isGoogleUser"] as? Boolean) ?: false,
                provider = (data["provider"] as? String).orEmpty(),
                notification = resolvedNotifStr,
                isFcmDisabled = resolvedFcmDisabled,
                fcmToken = null,
                lastNotificationCheck = data["lastNotificationCheck"] as? String,
                notificationPreferences = notifPrefs,
                role = (data["role"] as? String)?.trim()?.lowercase(java.util.Locale.ROOT)?.ifBlank { "user" } ?: "user",
                status = (data["status"] as? String)?.trim()?.lowercase(java.util.Locale.ROOT)?.ifBlank { "pending" } ?: "pending",
                expiryDate = parseExpiryDateValue(data["expiryDate"]),
                assignedContent = when (val rawAssigned = data["assignedContent"]) {
                    is List<*> -> rawAssigned.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                    is String -> {
                        val trimmed = rawAssigned.trim()
                        if (trimmed.startsWith("[")) {
                            try {
                                val arr = org.json.JSONArray(trimmed)
                                (0 until arr.length()).mapNotNull { idx ->
                                    arr.optString(idx, "").trim().takeIf(String::isNotBlank)
                                }
                            } catch (_: Exception) {
                                emptyList()
                            }
                        } else if (trimmed.isNotBlank()) {
                            trimmed.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        } else {
                            emptyList()
                        }
                    }
                    else -> emptyList()
                },
                favorites = (data["favorites"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                watchLater = (data["watchLater"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                watched = (data["watched"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                upcomingSubscriptions = (data["upcomingSubscriptions"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                trialActivated = (data["trialActivated"] as? Boolean) ?: false,
                reviews = parsedReviews,
                ru = (((data["reviews"] as? Map<*, *>)?.get("ru") as? String)
                    ?: (data["ru"] as? String)).orEmpty().trim(),
                movieRequests = movieReqs,
                reported_links = reportedLinks,
                orders = ordersList,
                clickHistory = clickHistoryList,
                timeSpent = (data["timeSpent"] as? Number)?.toLong() ?: 0L,
                android_timeSpent = (data["android_timeSpent"] as? Number)?.toLong() ?: 0L,
                device = DeviceInfoUtils.parseDeviceMap(data["device"]),
                conshare = (data["conshare"] as? Boolean) ?: false,
                playSub = parsedPlaySub
            )
        }

        fun standardizePhone(phone: String): String {
            if (phone.isBlank()) return ""
            var cleaned = phone.trim()
            if (cleaned.contains(":")) {
                cleaned = cleaned.substringBefore(":").trim()
            } else if (cleaned.contains("|")) {
                cleaned = cleaned.substringBefore("|").trim()
            }

            // Convert Eastern Arabic/Urdu numerals to ASCII
            val ascii = cleaned
                .replace('٠', '0').replace('۰', '0')
                .replace('١', '1').replace('۱', '1')
                .replace('٢', '2').replace('۲', '2')
                .replace('٣', '3').replace('۳', '3')
                .replace('٤', '4').replace('۴', '4')
                .replace('٥', '5').replace('۵', '5')
                .replace('٦', '6').replace('۶', '6')
                .replace('٧', '7').replace('۷', '7')
                .replace('٨', '8').replace('۸', '8')
                .replace('٩', '9').replace('۹', '9')

            var digits = ascii.replace(Regex("\\D"), "")
            if (digits.startsWith("00") && digits.length > 10) {
                digits = digits.substring(2)
            }
            if (digits.isEmpty()) return ""

            var base = digits
            if (base.startsWith("92") && base.length > 10) {
                base = base.substring(2)
            }
            if (base.startsWith("0") && base.length == 11) {
                base = base.substring(1)
            }
            if (base.length == 10 && base.startsWith("3")) {
                return "+92$base"
            }
            if (ascii.startsWith("+")) {
                return "+$digits"
            }
            if (digits.length == 12 && digits.startsWith("923")) {
                return "+$digits"
            }
            return if (digits.length >= 10) "+$digits" else digits
        }

        fun parseWhitelistedEntry(entry: Any?): Pair<String, String?> {
            if (entry == null) return Pair("", null)
            if (entry is Number) {
                val raw = entry.toString().trim()
                val std = standardizePhone(raw)
                return Pair(if (std.isNotBlank()) std else raw, null)
            }
            if (entry is Map<*, *>) {
                val rawVal = entry["number"] ?: entry["phone"] ?: ""
                val raw = rawVal.toString().trim()
                val std = standardizePhone(raw)
                val uid = entry["uid"]?.toString()?.trim()
                return Pair(if (std.isNotBlank()) std else raw, if (!uid.isNullOrBlank()) uid else null)
            }
            if (entry is String) {
                val trimmed = entry.trim()
                if (trimmed.contains(":")) {
                    val rawPhone = trimmed.substringBefore(":").trim()
                    val rawUid = trimmed.substringAfter(":").trim()
                    val std = standardizePhone(rawPhone)
                    return Pair(if (std.isNotBlank()) std else rawPhone, if (rawUid.isNotBlank()) rawUid else null)
                }
                if (trimmed.contains("|")) {
                    val rawPhone = trimmed.substringBefore("|").trim()
                    val rawUid = trimmed.substringAfter("|").trim()
                    val std = standardizePhone(rawPhone)
                    return Pair(if (std.isNotBlank()) std else rawPhone, if (rawUid.isNotBlank()) rawUid else null)
                }
                val std = standardizePhone(trimmed)
                return Pair(if (std.isNotBlank()) std else trimmed, null)
            }
            return Pair("", null)
        }

        suspend fun uploadOrderScreenshotToBackend(
            orderId: String,
            userId: String,
            imageDataUri: String
        ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
            try {
                val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                if (idToken.isNullOrBlank()) {
                    return@withContext false to "Sign in required to upload screenshot."
                }

                // Decode compressed data URI to raw JPEG bytes (~33% smaller payload than Base64 JSON)
                val trimmed = imageDataUri.trim()
                val commaIdx = trimmed.indexOf(',')
                val base64Part = if (trimmed.startsWith("data:", ignoreCase = true) && commaIdx > 0) {
                    trimmed.substring(commaIdx + 1)
                } else {
                    trimmed
                }
                val rawBytes = runCatching {
                    android.util.Base64.decode(base64Part, android.util.Base64.DEFAULT)
                }.getOrNull()

                if (rawBytes != null && rawBytes.isNotEmpty()) {
                    val mime = when {
                        trimmed.startsWith("data:image/png", ignoreCase = true) -> "image/png"
                        trimmed.startsWith("data:image/webp", ignoreCase = true) -> "image/webp"
                        else -> "image/jpeg"
                    }
                    val encodedOrderId = java.net.URLEncoder.encode(orderId, "UTF-8")
                    val encodedUserId = java.net.URLEncoder.encode(userId, "UTF-8")
                    val binUrl = java.net.URL(
                        com.moviznow.app.util.MovizNowDomains.apiUrl("/api/orders/upload-screenshot?orderId=$encodedOrderId&userId=$encodedUserId")
                    )
                    val binConn = (binUrl.openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15_000
                        readTimeout = 20_000
                        doOutput = true
                        setFixedLengthStreamingMode(rawBytes.size)
                        setRequestProperty("Content-Type", mime)
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                    binConn.outputStream.use { os -> os.write(rawBytes) }
                    val binCode = binConn.responseCode
                    val binStream = if (binCode in 200..299) binConn.inputStream else binConn.errorStream
                    val binResp = binStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    binConn.disconnect()

                    if (binCode in 200..299) {
                        return@withContext true to null
                    }
                    if (binCode != 400 && binCode != 415) {
                        val err = runCatching { org.json.JSONObject(binResp).optString("error") }.getOrNull()
                        return@withContext false to (err?.takeIf { it.isNotBlank() } ?: "Screenshot upload failed ($binCode)")
                    }
                }

                // Fallback to legacy JSON payload if backend endpoint does not accept raw binary yet
                val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/orders/upload-screenshot"))
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
                val payload = org.json.JSONObject().apply {
                    put("orderId", orderId)
                    put("userId", userId)
                    put("imageBase64", imageDataUri)
                }
                conn.outputStream.use { os ->
                    os.write(payload.toString().toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respStr = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code in 200..299) {
                    true to null
                } else {
                    val err = runCatching { org.json.JSONObject(respStr).optString("error") }.getOrNull()
                    false to (err?.takeIf { it.isNotBlank() } ?: "Screenshot upload failed ($code)")
                }
            } catch (e: Exception) {
                false to (e.localizedMessage ?: "Screenshot upload failed")
            }
        }

        suspend fun deleteOrderScreenshotFromBackend(orderId: String): Boolean = withContext(Dispatchers.IO) {
            try {
                val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: return@withContext false
                val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/orders/screenshot/${java.net.URLEncoder.encode(orderId, "UTF-8")}"))
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
                val code = conn.responseCode
                conn.disconnect()
                code in 200..299
            } catch (_: Exception) {
                false
            }
        }

        fun toMinimalOrderMap(order: OrderRecord): Map<String, Any> {
            val st = order.status.trim().lowercase().ifBlank { "pending" }
            val out = mutableMapOf<String, Any>(
                "id" to order.id,
                "st" to st,
                "cr" to order.createdAt.ifBlank { ChunkMetaUtils.getIsoUtcTimestamp() },
                "od" to encodeOrderDetails(order),
                "amnt" to order.amount,
                "scrnsht" to if (st == "pending" && (order.scrnsht == "yes" || !order.paymentScreenshotUrl.isNullOrBlank())) "yes" else "no"
            )
            formatBankTrx(order.senderBank, order.trxId, null)?.let { bnkid ->
                out["bnkid"] = bnkid
            }
            return out
        }

        fun toMinimalOrderMapFromRaw(raw: Map<*, *>): Map<String, Any> {
            val st = ((raw["st"] as? String) ?: (raw["status"] as? String))
                ?.trim()?.lowercase()?.ifBlank { "pending" } ?: "pending"

            val rawOd = raw["od"]
            val odValue: Any = when {
                rawOd is String && rawOd.isNotBlank() -> rawOd.trim()
                rawOd is List<*> -> rawOd.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                else -> {
                    val rawItems = raw["items"] as? List<*>
                    val type = (raw["type"] as? String)?.ifBlank { "membership" } ?: "membership"
                    if (type == "content" || !rawItems.isNullOrEmpty()) {
                        rawItems.orEmpty().mapNotNull { itm ->
                            if (itm is String) return@mapNotNull itm.trim().ifBlank { null }
                            val iMap = itm as? Map<*, *> ?: return@mapNotNull null
                            val cid = ((iMap["id"] as? String) ?: (iMap["contentId"] as? String)).orEmpty().trim()
                            if (cid.isBlank()) return@mapNotNull null
                            val sid = (iMap["seasonId"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                                ?: (iMap["seasonNumber"] as? Number)?.toInt()?.let { "s_$it" }
                            if (!sid.isNullOrBlank()) "$cid:$sid" else cid
                        }
                    } else {
                        val roleStr = ((raw["role"] as? String) ?: (raw["planRole"] as? String) ?: (raw["plan"] as? String) ?: (raw["planName"] as? String)).orEmpty()
                        val mVal = ((raw["m"] as? Number) ?: (raw["months"] as? Number))?.toInt() ?: 1
                        com.moviznow.app.data.model.toCompactPlanCode(roleStr, if (roleStr.contains("lifetime", ignoreCase = true)) 0 else mVal)
                    }
                }
            }

            val amnt = ((raw["amnt"] as? Number) ?: (raw["amt"] as? Number) ?: (raw["amount"] as? Number))?.toInt() ?: 0
            val cr = ((raw["cr"] as? String) ?: (raw["cat"] as? String) ?: (raw["createdAt"] as? String))
                ?.takeIf { it.isNotBlank() } ?: ChunkMetaUtils.getIsoUtcTimestamp()
            val hasScrnsht = st == "pending" && (
                (raw["scrnsht"] as? String)?.equals("yes", ignoreCase = true) == true ||
                    raw["scrnsht"] == true ||
                    !((raw["ps"] as? String) ?: (raw["paymentScreenshotUrl"] as? String)).isNullOrBlank()
                )

            val out = mutableMapOf<String, Any>(
                "id" to (raw["id"]?.toString().orEmpty()),
                "st" to st,
                "cr" to cr,
                "od" to odValue,
                "amnt" to amnt,
                "scrnsht" to if (hasScrnsht) "yes" else "no"
            )
            formatBankTrx(
                (raw["bank"] as? String) ?: (raw["senderBank"] as? String),
                (raw["trx"] as? String) ?: (raw["trxId"] as? String),
                raw["bnkid"] as? String
            )?.let { bnkid ->
                out["bnkid"] = bnkid
            }
            return out
        }

        fun notifyOwnerNewOrder(order: OrderRecord) {
            var conn: java.net.HttpURLConnection? = null
            try {
                val idToken = runCatching {
                    val user = FirebaseAuth.getInstance().currentUser ?: return@runCatching null
                    com.google.android.gms.tasks.Tasks.await(
                        user.getIdToken(false),
                        8,
                        java.util.concurrent.TimeUnit.SECONDS
                    )?.token
                }.getOrNull()

                val url = java.net.URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/orders/notify-new-order"))
                val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    if (!idToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                }
                conn = connection
                val encodedOd = encodeOrderDetails(order)
                val payload = org.json.JSONObject().apply {
                    put("orderId", order.id)
                    put("userId", order.userId)
                    put("userName", order.userName)
                    put("userEmail", order.userEmail)
                    put("phone", order.phone)
                    put("type", order.type)
                    when (encodedOd) {
                        is List<*> -> put("od", org.json.JSONArray(encodedOd))
                        else -> put("od", encodedOd.toString())
                    }
                    put("amount", order.amount)
                    put("months", order.months)
                    put("planName", order.planName)
                    put("senderBank", order.senderBank)
                    put("trxId", order.trxId)
                    formatBankTrx(order.senderBank, order.trxId, null)?.let { put("bnkid", it) }
                    put("hasScreenshot", order.scrnsht == "yes" || !order.paymentScreenshotUrl.isNullOrBlank())
                    val itemsArr = org.json.JSONArray()
                    order.items.forEach { itm ->
                        itemsArr.put(org.json.JSONObject().apply {
                            put("id", itm.contentId)
                            put("title", itm.title)
                            put("type", itm.type)
                            if (itm.seasonNumber != null) put("seasonNumber", itm.seasonNumber)
                            put("price", itm.price)
                        })
                    }
                    put("items", itemsArr)
                }
                connection.outputStream.use { os ->
                    os.write(payload.toString().toByteArray(Charsets.UTF_8))
                }
                connection.responseCode
            } catch (_: Exception) {
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
    }

    fun recordRecentlyViewed(contentId: String) {
        if (contentId.isBlank()) return
        val current = _recentlyViewed.value.toMutableList()
        current.remove(contentId)
        current.add(0, contentId)
        val limited = current.take(30)
        _recentlyViewed.value = limited
        saveStringList("recently_viewed", limited)
    }

    fun recordContentClick(contentId: String, contentTitle: String) {
        val cleanId = contentId.trim().ifBlank { "unknown" }
        val cleanTitle = contentTitle.trim().ifBlank { if (cleanId != "unknown") cleanId else "" }
        if (cleanTitle.isBlank()) return

        val profile = _currentUserProfile.value ?: return
        if (profile.isGuest || profile.uid.isBlank() || profile.role.equals("owner", ignoreCase = true)) {
            return
        }

        AnalyticsHelper.logContentClick(context, cleanId, cleanTitle)

        val nowIso = ClickHistoryUtils.nowIsoUtc()
        val key = ClickHistoryUtils.deltaKey(cleanId, cleanTitle)
        val pending = safeStorage.getPendingClickHistory()
        val existingDelta = pending[key]
        pending[key] = PendingClickHistoryDelta(
            id = if (cleanId != "unknown") cleanId else (existingDelta?.id ?: "unknown"),
            title = cleanTitle,
            clicksDelta = (existingDelta?.clicksDelta ?: 0) + 1,
            linksDelta = existingDelta?.linksDelta ?: emptyMap(),
            lastClickedAt = nowIso,
            platform = "android"
        )
        safeStorage.setPendingClickHistory(pending)

        val currentHistory = profile.clickHistory.toMutableList()
        val matchIdx = currentHistory.indexOfFirst { entry ->
            (cleanId != "unknown" && entry.id == cleanId) ||
                entry.title.trim().equals(cleanTitle, ignoreCase = true)
        }
        val updatedEntry = if (matchIdx >= 0) {
            val prev = currentHistory.removeAt(matchIdx)
            val nextClicks = prev.clicks + 1
            prev.copy(
                id = if (prev.id == "unknown" && cleanId != "unknown") cleanId else prev.id,
                title = cleanTitle,
                clicks = nextClicks,
                lastClickedAt = nowIso,
                label = ClickHistoryUtils.formatClickHistoryLabel(cleanTitle, nextClicks, prev.links),
                platform = "android"
            )
        } else {
            ClickHistoryEntry(
                id = cleanId,
                title = cleanTitle,
                clicks = 1,
                links = emptyMap(),
                lastClickedAt = nowIso,
                label = ClickHistoryUtils.formatClickHistoryLabel(cleanTitle, 1, emptyMap()),
                platform = "android"
            )
        }
        currentHistory.add(0, updatedEntry)

        val updatedProfile = profile.copy(
            clickHistory = currentHistory.take(ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS)
        )
        _currentUserProfile.value = updatedProfile
        safeStorage.setCachedProfile(updatedProfile)
    }

    fun recordLinkOpen(contentId: String, contentTitle: String, linkName: String) {
        val cleanId = contentId.trim().ifBlank { "unknown" }
        val cleanTitle = contentTitle.trim().ifBlank { if (cleanId != "unknown") cleanId else "" }
        val cleanLink = ClickHistoryUtils.sanitizeClickLinkName(linkName)
        if (cleanTitle.isBlank() || cleanLink.isBlank()) return

        val profile = _currentUserProfile.value ?: return
        if (profile.isGuest || profile.uid.isBlank() || profile.role.equals("owner", ignoreCase = true)) {
            return
        }

        AnalyticsHelper.logLinkClick(context, cleanId, cleanTitle, cleanLink)

        val nowIso = ClickHistoryUtils.nowIsoUtc()
        val key = ClickHistoryUtils.deltaKey(cleanId, cleanTitle)
        val pending = safeStorage.getPendingClickHistory()
        val existingDelta = pending[key]
        val nextLinksDelta = (existingDelta?.linksDelta ?: emptyMap()).toMutableMap()
        nextLinksDelta[cleanLink] = (nextLinksDelta[cleanLink] ?: 0) + 1
        pending[key] = PendingClickHistoryDelta(
            id = if (cleanId != "unknown") cleanId else (existingDelta?.id ?: "unknown"),
            title = cleanTitle,
            clicksDelta = existingDelta?.clicksDelta ?: 0,
            linksDelta = nextLinksDelta,
            lastClickedAt = nowIso,
            platform = "android"
        )
        safeStorage.setPendingClickHistory(pending)

        val currentHistory = profile.clickHistory.toMutableList()
        val matchIdx = currentHistory.indexOfFirst { entry ->
            (cleanId != "unknown" && entry.id == cleanId) ||
                entry.title.trim().equals(cleanTitle, ignoreCase = true)
        }
        val updatedEntry = if (matchIdx >= 0) {
            val prev = currentHistory.removeAt(matchIdx)
            val nextLinks = prev.links.toMutableMap()
            nextLinks[cleanLink] = (nextLinks[cleanLink] ?: 0) + 1
            val clicks = prev.clicks.coerceAtLeast(1)
            prev.copy(
                id = if (prev.id == "unknown" && cleanId != "unknown") cleanId else prev.id,
                title = cleanTitle,
                clicks = clicks,
                links = nextLinks,
                lastClickedAt = nowIso,
                label = ClickHistoryUtils.formatClickHistoryLabel(cleanTitle, clicks, nextLinks),
                platform = "android"
            )
        } else {
            val links = mapOf(cleanLink to 1)
            ClickHistoryEntry(
                id = cleanId,
                title = cleanTitle,
                clicks = 1,
                links = links,
                lastClickedAt = nowIso,
                label = ClickHistoryUtils.formatClickHistoryLabel(cleanTitle, 1, links),
                platform = "android"
            )
        }
        currentHistory.add(0, updatedEntry)

        val updatedProfile = profile.copy(
            clickHistory = currentHistory.take(ClickHistoryUtils.MAX_CLICK_HISTORY_ITEMS)
        )
        _currentUserProfile.value = updatedProfile
        safeStorage.setCachedProfile(updatedProfile)
    }

    fun clearRecentlyViewed() {
        _recentlyViewed.value = emptyList()
        saveStringList("recently_viewed", emptyList())
    }

    private fun loadStringSet(key: String): Set<String> {
        return prefs.getStringSet(key, emptySet()) ?: emptySet()
    }

    private fun saveStringSet(key: String, values: Set<String>) {
        prefs.edit().putStringSet(key, values).apply()
    }

    private fun loadStringList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return raw.split(",").filter { it.isNotBlank() }
    }

    private fun saveStringList(key: String, values: List<String>) {
        prefs.edit().putString(key, values.joinToString(",")).apply()
    }

    suspend fun saveUserReview(
        uid: String,
        text: String,
        rating: Int = 5,
        reviewId: String? = null,
        city: String? = null
    ): Result<Pair<String, CompactUserReviewEntry>> {
        val cleanUid = uid.trim()
        val cleanText = text.trim()
        if (cleanUid.isBlank() || cleanText.isBlank()) {
            return Result.failure(IllegalArgumentException("User ID and review text are required"))
        }
        val safeRating = rating.coerceIn(1, 5)
        val existingProfile = _currentUserProfile.value
        val existingIds = existingProfile?.reviews?.keys ?: emptySet()
        val validUserReviewIdRegex = Regex("^(\\d{6}|[A-Z0-9]{6})$")
        val targetId = reviewId?.trim()?.takeIf { it.matches(validUserReviewIdRegex) }
            ?: generateAlphanumericReviewId(existingIds)
        val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
        val entry = CompactUserReviewEntry(u = nowUtc, t = cleanText, r = safeRating)
        val payload = hashMapOf<String, Any>(
            "reviews" to mapOf(
                targetId to mapOf("u" to nowUtc, "t" to cleanText, "r" to safeRating),
                "ru" to nowUtc
            ),
            "updatedAt" to nowUtc,
            "lastActive" to nowUtc
        )
        val cleanCity = city?.trim().orEmpty()
        if (cleanCity.isNotBlank() && cleanCity != existingProfile?.city.orEmpty()) {
            payload["city"] = cleanCity
        }
        return try {
            firestore.collection("users").document(cleanUid)
                .set(payload, com.google.firebase.firestore.SetOptions.merge())
                .await()
            if (existingProfile != null && existingProfile.uid == cleanUid) {
                val updatedMap = existingProfile.reviews.toMutableMap().apply { put(targetId, entry) }
                val updatedProfile = existingProfile.copy(
                    reviews = updatedMap,
                    ru = nowUtc,
                    city = if (cleanCity.isNotBlank()) cleanCity else existingProfile.city
                )
                _currentUserProfile.value = updatedProfile
                safeStorage.setCachedProfile(updatedProfile)
            }
            Result.success(targetId to entry)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteUserReview(uid: String, reviewId: String): Result<Unit> {
        val cleanUid = uid.trim()
        val cleanReviewId = reviewId.trim()
        if (cleanUid.isBlank() || cleanReviewId.isBlank()) {
            return Result.failure(IllegalArgumentException("User ID and review ID are required"))
        }
        val nowUtc = ChunkMetaUtils.getIsoUtcTimestamp()
        return try {
            firestore.collection("users").document(cleanUid)
                .update(
                    mapOf(
                        "reviews.$cleanReviewId" to com.google.firebase.firestore.FieldValue.delete(),
                        "reviews.ru" to nowUtc,
                        "updatedAt" to nowUtc
                    )
                )
                .await()
            val existingProfile = _currentUserProfile.value
            if (existingProfile != null && existingProfile.uid == cleanUid) {
                val updatedMap = existingProfile.reviews.toMutableMap().apply { remove(cleanReviewId) }
                val updatedProfile = existingProfile.copy(reviews = updatedMap, ru = nowUtc)
                _currentUserProfile.value = updatedProfile
                safeStorage.setCachedProfile(updatedProfile)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun generateAlphanumericReviewId(existingIds: Set<String>): String {
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val digits = "0123456789"
        val alphanum = letters + digits
        val used = existingIds.map { it.trim().uppercase() }.toSet()
        repeat(200) {
            val chars = mutableListOf(letters.random(), digits.random())
            repeat(4) { chars.add(alphanum.random()) }
            chars.shuffle()
            val candidate = chars.joinToString("")
            if (!used.contains(candidate)) return candidate
        }
        return "${letters.random()}${digits.random()}${(1000..9999).random()}"
    }
}
