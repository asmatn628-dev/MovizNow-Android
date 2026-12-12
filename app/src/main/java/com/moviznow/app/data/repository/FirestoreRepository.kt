package com.moviznow.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.moviznow.app.data.model.ClickHistoryEntry
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.InAppNotification
import com.moviznow.app.data.model.MovieRequestRecord
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.ReportedLinkRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.model.WhitelistedPhoneRecord
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.ClickHistoryUtils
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

    init {
        // 1. Instant 0ms startup load from local cache (NO direct Firestore listeners)
        loadCachedData()

        // 2. Listen to Firebase Auth state and immediately fetch user profile on sign-in
        auth.addAuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user != null) {
                val cached = safeStorage.getCachedProfile()
                val hasMatchingCache = cached != null && (cached.uid == user.uid || (!user.email.isNullOrBlank() && cached.email.equals(user.email, ignoreCase = true)))
                if (hasMatchingCache && cached != null) {
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(cached)
                    _currentUserProfile.value = normalized
                    applyProfileToLocalState(normalized)
                } else {
                    _isProfileSyncing.value = true
                    val emailLower = user.email?.trim()?.lowercase().orEmpty()
                    val isWhitelistedOwner = emailLower == "asmatn628@gmail.com"
                    val isWhitelistedAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(emailLower)
                    val initialRole = when {
                        isWhitelistedOwner -> "owner"
                        isWhitelistedAdmin -> "admin"
                        else -> "user"
                    }
                    val initialStatus = if (isWhitelistedOwner || isWhitelistedAdmin) "active" else "pending"
                    val initialExpiry = if (isWhitelistedOwner || isWhitelistedAdmin) "Lifetime" else null
                    val cleanAuthName = user.displayName?.trim()?.takeIf { !isGenericPlaceholderName(it) }.orEmpty()
                    val fallbackProfile = UserProfile(
                        uid = user.uid,
                        email = user.email.orEmpty(),
                        displayName = cleanAuthName,
                        photoUrl = com.moviznow.app.data.util.GoogleProfileFetcher.upgradeGooglePhotoUrl(user.photoUrl?.toString()),
                        isGoogleUser = user.providerData.any { it.providerId == "google.com" },
                        provider = if (user.providerData.any { it.providerId == "google.com" }) "google.com" else "",
                        role = initialRole,
                        status = initialStatus,
                        expiryDate = initialExpiry
                    )
                    _currentUserProfile.value = fallbackProfile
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
                            fetchUserProfileDirect(user.uid)
                        } finally {
                            _isProfileSyncing.value = false
                        }
                    }

                    // Register FCM token only when uncached/changed (7-day signature TTL) unless new sign-in
                    val syncedProfile = _currentUserProfile.value
                    com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                        context = context,
                        explicitUserId = syncedProfile?.uid ?: user.uid,
                        explicitUserEmail = syncedProfile?.email?.takeIf { it.isNotBlank() } ?: user.email,
                        forceFirestoreSync = !hasMatchingCache
                    )

                    com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                        context = context,
                        currentUserUid = user.uid,
                        currentProfile = _currentUserProfile.value,
                        reason = "auth_changed"
                    )
                }
            } else {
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

        // Load cached notifications filtered for current user / guest
        val cachedNotifs = safeStorage.getCachedNotifications()
        if (cachedNotifs != null && cachedNotifs.isNotEmpty()) {
            val uid = _currentUserProfile.value?.uid ?: auth.currentUser?.uid
            _notifications.value = filterNotificationsForUser(cachedNotifs, uid)
        } else {
            // If no cached notifications exist yet, fetch once in background
            CoroutineScope(Dispatchers.IO).launch {
                delay(1500)
                fetchNotificationsDirect()
            }
        }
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

    private fun parseNotificationFromMap(id: String, data: Map<*, *>): InAppNotification {
        val createdAtStr = when (val c = data["createdAt"]) {
            is com.google.firebase.Timestamp -> {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(c.toDate())
            }
            is Map<*, *> -> {
                val secs = (c["seconds"] as? Number)?.toLong() ?: (c["_seconds"] as? Number)?.toLong()
                if (secs != null && secs > 0L) {
                    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("UTC")
                    }.format(java.util.Date(secs * 1000L))
                } else ""
            }
            is Number -> {
                val raw = c.toLong()
                val ms = if (raw < 10_000_000_000L) raw * 1000L else raw
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date(ms))
            }
            is String -> c
            else -> ""
        }

        val targetIds = (data["targetUserIds"] as? List<*>)
            ?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()

        return InAppNotification(
            id = id,
            title = (data["title"] as? String).orEmpty(),
            body = (data["body"] as? String).orEmpty(),
            type = (data["type"] as? String) ?: "movie",
            contentId = (data["contentId"] as? String)?.takeIf { it.isNotBlank() },
            posterUrl = (data["posterUrl"] as? String)?.takeIf { it.isNotBlank() },
            buttonUrl = (data["buttonUrl"] as? String)?.takeIf { it.isNotBlank() },
            buttonLabel = (data["buttonLabel"] as? String)?.takeIf { it.isNotBlank() },
            targetAudience = (data["targetAudience"] as? String)?.takeIf { it.isNotBlank() },
            targetUserId = (data["targetUserId"] as? String)?.takeIf { it.isNotBlank() },
            targetUserIds = targetIds,
            createdAt = createdAtStr
        )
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
            val url = java.net.URL("https://moviznow.com/api/email/account-lookup")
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
            if (code !in 200..299 || body.isBlank()) return emptyList()

            val json = org.json.JSONObject(body)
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
        } catch (_: Exception) {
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

        // 2. Mark oldDocIds = -1 in chunk_meta/versions (allowed for any signed-in user)
        try {
            val metaDeletes = cleanOldIds.associateWith<String, Any> { -1 }
            firestore.collection("chunk_meta").document("versions").set(
                mapOf("users" to metaDeletes),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
        } catch (_: Exception) {}

        // 3. Delete old duplicate user documents (directly if admin, plus authenticated Admin SDK endpoint for all users)
        for (oldId in cleanOldIds) {
            runCatching {
                firestore.collection("users").document(oldId).delete().await()
            }
        }

        try {
            val idToken = auth.currentUser?.getIdToken(false)?.await()?.token
            if (!idToken.isNullOrBlank()) {
                val url = java.net.URL("https://moviznow.com/api/email/merge-duplicate-users")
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
        val nowUtc = ChunkMetaUtils.getUtcVersion()
        val combined = mutableMapOf<String, Any?>()

        // Apply older docs first, then targetUid doc so targetUid stays base for miscellaneous keys
        val sortedForScalarBase = orderedDocs.sortedBy { if (it.first == targetUid) 1 else 0 }
        sortedForScalarBase.forEach { (_, d) ->
            d.forEach { (k, v) -> combined[k] = v }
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
            *parsedList.map { it.photoUrl }.toTypedArray()
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val resolvedCity = parsedList.map { it.city.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val resolvedDob = parsedList.map { it.dateOfBirth.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val resolvedGender = parsedList.map { it.gender.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()

        val isOwner = resolvedEmailLower == "asmatn628@gmail.com"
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
                    val existingSt = (existing?.get("status") as? String).orEmpty()
                    val newSt = (minimal["status"] as? String).orEmpty()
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

        val mergedReported = linkedMapOf<String, Map<String, Any>>()
        orderedDocs.forEach { (_, d) ->
            (d["reported_links"] as? List<*>)?.forEach { item ->
                val m = item as? Map<*, *> ?: return@forEach
                val title = (m["contentTitle"] as? String).orEmpty().trim()
                val url = (m["linkUrl"] as? String).orEmpty().trim()
                val key = "$title|$url"
                if (!mergedReported.containsKey(key)) {
                    val cleanMap = mutableMapOf<String, Any>()
                    m.forEach { (k, v) -> if (k != null && v != null) cleanMap[k.toString()] = v }
                    mergedReported[key] = cleanMap
                }
            }
        }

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
            combined["photoUrl"] = resolvedPhoto
        }
        if (resolvedCity.isNotBlank()) combined["city"] = resolvedCity
        if (resolvedDob.isNotBlank()) {
            combined["dateOfBirth"] = resolvedDob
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
        if (mergedReported.isNotEmpty() || combined.containsKey("reported_links")) {
            combined["reported_links"] = mergedReported.values.toList()
        }
        if (mergedClickHistory.isNotEmpty() || combined.containsKey("clickHistory")) {
            combined["clickHistory"] = ClickHistoryUtils.toFirestoreList(mergedClickHistory, defaultPlatform = "android")
        }
        if (mergedWebClickHistory.isNotEmpty() || combined.containsKey("web_clickHistory") || combined.containsKey("web_link_clicked")) {
            combined["web_clickHistory"] = ClickHistoryUtils.toFirestoreList(mergedWebClickHistory, defaultPlatform = "web")
        }
        combined["createdAt"] = earliestCreatedAt
        combined["updatedAt"] = nowUtc
        combined["android"] = true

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

    private suspend fun fetchUserDocPreferServer(uid: String): Pair<com.google.firebase.firestore.DocumentSnapshot?, Boolean> {
        val docRef = firestore.collection("users").document(uid)
        return try {
            val serverSnap = docRef.get(Source.SERVER).await()
            serverSnap to true
        } catch (serverErr: Exception) {
            val fallbackSnap = runCatching { docRef.get().await() }.getOrNull()
            fallbackSnap to false
        }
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

                val (ownSnap, ownConfirmedFromServer) = fetchUserDocPreferServer(uid)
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
                        } catch (_: Exception) {}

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
                            } catch (_: Exception) {}
                        }

                        // Legacy email-keyed doc check (allowed for everyone by allow get)
                        try {
                            val legacyEmailDoc = firestore.collection("users").document(lookupEmail).get().await()
                            if (legacyEmailDoc.exists() && legacyEmailDoc.data != null) {
                                matchedDocsById[legacyEmailDoc.id] = legacyEmailDoc.data!!
                            }
                        } catch (_: Exception) {}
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
                        } catch (_: Exception) {}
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
                        } catch (_: Exception) {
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
                    val mergedPhoto = parsed.photoUrl.ifBlank { authPhoto }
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
                    val profileWithDefaults = parsed.copy(
                        email = cleanOwnEmail,
                        photoUrl = mergedPhoto,
                        clickHistory = effectiveClickHistory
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
                    if (parsed.photoUrl.isBlank() && authPhoto.isNotBlank()) {
                        patch["photoURL"] = authPhoto
                        patch["photoUrl"] = authPhoto
                    }
                    if (parsed.email.isBlank() && cleanOwnEmail.isNotBlank()) {
                        patch["email"] = cleanOwnEmail
                    }
                    if ((ownData["android"] as? Boolean) != true) {
                        patch["android"] = true
                    }
                    if (normalized.role != parsed.role || normalized.status != parsed.status) {
                        patch["role"] = normalized.role
                        patch["status"] = normalized.status
                    }
                    if (patch.isNotEmpty()) {
                        runCatching {
                            firestore.collection("users").document(uid).set(
                                patch,
                                com.google.firebase.firestore.SetOptions.merge()
                            ).await()
                        }
                    }
                    true
                } else {
                    if (ownData == null && oldDocIds.isEmpty()) {
                        if (!ownConfirmedFromServer) {
                            lastProfileFetchException = IllegalStateException("Could not verify profile from server while offline")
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
                    val nowUtc = (mergedMap["updatedAt"] as? String) ?: ChunkMetaUtils.getUtcVersion()

                    val nonNullParseMap = mergedMap.mapNotNull { (k, v) -> if (v != null) k to v else null }.toMap()
                    val parsedMerged = parseUserProfileFromData(uid, nonNullParseMap)
                    val normalized = UsersUtils.normalizeUserStatusAndExpiry(parsedMerged)

                    mergedMap["role"] = normalized.role
                    mergedMap["status"] = normalized.status
                    mergedMap["expiryDate"] = normalized.expiryDate

                    val batch = firestore.batch()
                    batch.set(
                        firestore.collection("users").document(uid),
                        mergedMap,
                        com.google.firebase.firestore.SetOptions.merge()
                    )
                    val metaUserUpdates = mutableMapOf<String, Any>(uid to nowUtc)
                    oldDocIds.forEach { oldId -> metaUserUpdates[oldId] = -1 }
                    batch.set(
                        firestore.collection("chunk_meta").document("versions"),
                        mapOf("users" to metaUserUpdates),
                        com.google.firebase.firestore.SetOptions.merge()
                    )
                    batch.commit().await()

                    safeStorage.setUserProfileVersion(uid, nowUtc)
                    safeStorage.setItem("android_flag_synced_$uid", "true")
                    ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to metaUserUpdates))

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
     * Direct one-shot fetch of in-app notifications from Firestore (notification_chunks + notifications fallback).
     * Matches web NotificationContext.tsx chunked storage and audience filtering.
     */
    suspend fun fetchNotificationsDirect(forceRefresh: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        lastNotifFetchException = null
        try {
            val versions = ChunkMetaUtils.getChunkMeta(context, forceRefresh = forceRefresh)
            val metaError = ChunkMetaUtils.lastException
            if (metaError != null && versions.isEmpty()) {
                lastNotifFetchException = metaError
                return@withContext false
            }

            val chunksToFetch = linkedSetOf<String>()
            val notifMeta = versions["notifications"] as? Map<*, *>

            if (notifMeta != null) {
                (notifMeta["chunks"] as? List<*>)?.forEach { c ->
                    val s = c?.toString()?.trim()
                    if (!s.isNullOrEmpty()) chunksToFetch.add(s)
                }
                (notifMeta["chunkIds"] as? List<*>)?.forEach { c ->
                    val s = c?.toString()?.trim()
                    if (!s.isNullOrEmpty()) chunksToFetch.add(s)
                }
                listOf("latestAppChunkId", "latestPushChunkId", "latestEmailChunkId", "latestChunkId").forEach { key ->
                    val cid = (notifMeta[key] as? String)?.trim()
                    if (!cid.isNullOrEmpty()) {
                        chunksToFetch.add(cid)
                        val match = Regex("""^(.*_)(\d+)$""").find(cid)
                        if (match != null) {
                            val prefix = match.groupValues[1]
                            val maxIdx = match.groupValues[2].toIntOrNull() ?: 0
                            for (idx in 0..maxIdx.coerceAtMost(5)) {
                                chunksToFetch.add("$prefix$idx")
                            }
                        }
                    }
                }
            }

            chunksToFetch.add("app_chunk_0")
            chunksToFetch.add("push_chunk_0")
            chunksToFetch.add("notification_chunk_0")

            val notifMap = linkedMapOf<String, InAppNotification>()
            var lastChunkError: Exception? = null
            var anyChunkReadSucceeded = false

            for (chunkId in chunksToFetch) {
                try {
                    val chunkDoc = firestore.collection("notification_chunks").document(chunkId).get().await()
                    anyChunkReadSucceeded = true
                    if (chunkDoc.exists()) {
                        val items = chunkDoc.get("items") as? Map<*, *>
                        items?.forEach { (key, rawVal) ->
                            val itemMap = rawVal as? Map<*, *> ?: return@forEach
                            val id = (itemMap["id"] as? String)?.takeIf { it.isNotBlank() } ?: key?.toString().orEmpty()
                            val title = (itemMap["title"] as? String).orEmpty()
                            if (id.isNotBlank() && title.isNotBlank()) {
                                notifMap[id] = parseNotificationFromMap(id, itemMap)
                            }
                        }
                    }
                } catch (e: Exception) {
                    lastChunkError = e
                }
            }

            // Fallback to top-level notifications collection if chunks are empty
            if (notifMap.isEmpty()) {
                try {
                    val snapshot = firestore.collection("notifications").get().await()
                    anyChunkReadSucceeded = true
                    snapshot.documents.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val title = (data["title"] as? String).orEmpty()
                        if (title.isNotBlank()) {
                            notifMap[doc.id] = parseNotificationFromMap(doc.id, data)
                        }
                    }
                } catch (e: Exception) {
                    lastChunkError = e
                }
            }

            if (!anyChunkReadSucceeded && lastChunkError != null) {
                lastNotifFetchException = lastChunkError
                return@withContext false
            }

            val allNotifs = notifMap.values.sortedByDescending {
                ChunkMetaUtils.parseVersionTime(it.createdAt)
            }

            safeStorage.setCachedNotifications(allNotifs)
            val currentUid = _currentUserProfile.value?.uid ?: auth.currentUser?.uid
            _notifications.value = filterNotificationsForUser(allNotifs, currentUid)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            lastNotifFetchException = e
            false
        }
    }

    suspend fun updateUserProfileData(dataMap: Map<String, Any>) {
        val uid = auth.currentUser?.uid ?: return
        try {
            val (freshSnap, _) = fetchUserDocPreferServer(uid)
            val freshData = if (freshSnap != null && freshSnap.exists()) freshSnap.data else null
            if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                return
            }

            val safeDataMap = dataMap.filterKeys { it !in ADMIN_PROTECTED_FIELDS }
            if (safeDataMap.isEmpty()) {
                if (freshData != null) {
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, freshData))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }
                return
            }

            val nowUtc = ChunkMetaUtils.getUtcVersion()
            val updatesWithMeta = safeDataMap.toMutableMap()
            updatesWithMeta["updatedAt"] = nowUtc
            updatesWithMeta["android"] = true

            if (freshData != null) {
                val combined = freshData.toMutableMap()
                updatesWithMeta.forEach { (k, v) -> if (k !in ADMIN_PROTECTED_FIELDS) combined[k] = v }
                val updated = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                _currentUserProfile.value = updated
                safeStorage.setCachedProfile(updated)
            } else {
                _currentUserProfile.value?.let { current ->
                    val updated = current.copy(
                        displayName = (safeDataMap["displayName"] as? String) ?: current.displayName,
                        photoUrl = (safeDataMap["photoURL"] as? String) ?: (safeDataMap["photoUrl"] as? String) ?: current.photoUrl,
                        phone = (safeDataMap["phone"] as? String) ?: current.phone,
                        city = (safeDataMap["city"] as? String) ?: current.city,
                        dateOfBirth = (safeDataMap["dateOfBirth"] as? String) ?: current.dateOfBirth,
                        gender = (safeDataMap["gender"] as? String) ?: current.gender,
                        notification = (safeDataMap["notification"] as? String) ?: current.notification,
                        isFcmDisabled = (safeDataMap["isFcmDisabled"] as? Boolean) ?: current.isFcmDisabled,
                        lastNotificationCheck = (safeDataMap["lastNotificationCheck"] as? String) ?: current.lastNotificationCheck,
                        android = true
                    )
                    _currentUserProfile.value = updated
                    safeStorage.setCachedProfile(updated)
                }
            }

            safeStorage.setPendingUserUpdate(uid, updatesWithMeta)

            val batch = firestore.batch()
            batch.set(firestore.collection("users").document(uid), updatesWithMeta, com.google.firebase.firestore.SetOptions.merge())
            batch.set(
                firestore.collection("chunk_meta").document("versions"),
                mapOf("users" to mapOf(uid to nowUtc)),
                com.google.firebase.firestore.SetOptions.merge()
            )
            batch.commit().await()

            safeStorage.clearPendingUserUpdates(uid)
            safeStorage.setUserProfileVersion(uid, nowUtc)
            safeStorage.setItem("android_flag_synced_$uid", "true")
            ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(uid to nowUtc)))
        } catch (e: Exception) {
            e.printStackTrace()
            safeStorage.setNeedsUserSync(true)
        }
    }

    suspend fun markNotificationsAsRead() {
        val nowIso = ChunkMetaUtils.getUtcVersion()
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
        linkUrl: String
    ): Pair<Boolean, String> {
        val profile = _currentUserProfile.value
        if (profile == null || profile.isGuest || profile.uid.isBlank()) {
            return false to "Please sign in to report broken links"
        }

        val cleanUrl = linkUrl.trim()
        val cleanContentId = content.id.trim()
        val cleanLinkId = linkId.trim().ifBlank { cleanUrl }
        val existingPending = safeStorage.getPendingReportedLinks().orEmpty()
        val mergedCurrent = (profile.reported_links + existingPending).distinctBy {
            "${it.contentId.trim()}|${it.linkId.trim()}|${it.linkUrl.orEmpty().trim()}"
        }

        val alreadyReported = mergedCurrent.any { r ->
            val sameContent = r.contentId.isBlank() || cleanContentId.isBlank() || r.contentId.trim() == cleanContentId
            sameContent && r.status.equals("pending", ignoreCase = true) && (
                (r.linkId.isNotBlank() && cleanLinkId.isNotBlank() && cleanLinkId != "unknown" && cleanLinkId != "sample" && r.linkId.trim() == cleanLinkId) ||
                    (cleanUrl.isNotBlank() && r.linkUrl.orEmpty().trim() == cleanUrl)
                )
        }
        if (alreadyReported) {
            return true to "You have already reported this link. We are working on it!"
        }

        val pendingCount = mergedCurrent.count { it.status.equals("pending", ignoreCase = true) }
        if (pendingCount >= 10) {
            return false to "You can only have 10 pending reported links at a time."
        }

        val nowIso = ChunkMetaUtils.getUtcVersion()
        val reportId = (10000000..99999999).random().toString()
        val isSeries = content.type.equals("series", ignoreCase = true) || content.seasons.isNotEmpty()
        val newReport = ReportedLinkRecord(
            id = reportId,
            userId = profile.uid,
            userName = profile.displayName.ifBlank { profile.email.ifBlank { profile.phone.ifBlank { "Android User" } } },
            contentId = content.id,
            contentTitle = content.title,
            contentType = if (isSeries) "series" else "movie",
            linkId = cleanLinkId,
            linkName = linkName.ifBlank { "Link" },
            linkUrl = cleanUrl,
            status = "pending",
            createdAt = nowIso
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

                    val nowUtc = ChunkMetaUtils.getUtcVersion()
                    val batch = firestore.batch()
                    batch.update(
                        firestore.collection("users").document(profile.uid),
                        mapOf(
                            "upcomingSubscriptions" to serverSubs,
                            "android" to true
                        )
                    )
                    batch.set(
                        firestore.collection("chunk_meta").document("versions"),
                        mapOf("users" to mapOf(profile.uid to nowUtc)),
                        com.google.firebase.firestore.SetOptions.merge()
                    )
                    batch.commit().await()

                    if (freshData != null) {
                        val combined = freshData.toMutableMap()
                        combined["upcomingSubscriptions"] = serverSubs
                        combined["android"] = true
                        val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(profile.uid, combined))
                        _currentUserProfile.value = refreshed
                        safeStorage.setCachedProfile(refreshed)
                    }

                    safeStorage.setUserProfileVersion(profile.uid, nowUtc)
                    safeStorage.setItem("android_flag_synced_${profile.uid}", "true")
                    ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(profile.uid to nowUtc)))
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

                try {
                    val querySnapshot = firestore.collection("users")
                        .whereEqualTo("email", cleanEmail)
                        .limit(5)
                        .get()
                        .await()
                    querySnapshot.documents.forEach { d ->
                        if (d.exists() && d.data != null) matchedDocs[d.id] = d.data!!
                    }
                } catch (_: Exception) {}

                try {
                    val doc = firestore.collection("users").document(cleanEmail).get().await()
                    if (doc.exists() && doc.data != null) matchedDocs[doc.id] = doc.data!!
                } catch (_: Exception) {}

                lookupCandidateUsersViaBackend(cleanEmail).forEach { (candUid, fallbackMap) ->
                    if (!matchedDocs.containsKey(candUid)) {
                        val snap = runCatching { firestore.collection("users").document(candUid).get().await() }.getOrNull()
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
                    val syntheticUid = "user_${cleanEmail.replace(Regex("[^a-zA-Z0-9]"), "_")}"
                    val (synthSnap, synthConfirmedServer) = fetchUserDocPreferServer(syntheticUid)
                    if (synthSnap != null && synthSnap.exists() && synthSnap.data != null) {
                        uid = syntheticUid
                        profile = parseUserProfileFromData(syntheticUid, synthSnap.data!!)
                    } else {
                        val isOwner = cleanEmail == "asmatn628@gmail.com"
                        val isAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(cleanEmail)
                        val role = when {
                            isOwner -> "owner"
                            isAdmin -> "admin"
                            else -> "user"
                        }
                        val status = if (isOwner || isAdmin) "active" else "pending"
                        val expiry = if (isOwner || isAdmin) "Lifetime" else null
                        val cached = safeStorage.getCachedProfile()
                        if (cached != null && cached.email.trim().lowercase() == cleanEmail && !synthConfirmedServer) {
                            uid = cached.uid
                            profile = cached
                        } else {
                            uid = syntheticUid
                            profile = UserProfile(
                                uid = syntheticUid,
                                email = cleanEmail,
                                displayName = "",
                                role = role,
                                status = status,
                                expiryDate = expiry
                            )
                            if (synthConfirmedServer) {
                                val nowUtc = ChunkMetaUtils.getUtcVersion()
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
                                        "createdAt" to nowUtc
                                    ),
                                    com.google.firebase.firestore.SetOptions.merge()
                                ).await()
                                safeStorage.setItem("android_flag_synced_$syntheticUid", "true")
                            }
                        }
                    }
                }

                if (safeStorage.getItem("android_flag_synced_$uid") != "true") {
                    safeStorage.setPendingUserUpdate(uid, mapOf("android" to true))
                }

                val normalized = UsersUtils.normalizeUserStatusAndExpiry(profile)
                _currentUserProfile.value = normalized
                safeStorage.setCachedProfile(normalized)
                applyProfileToLocalState(normalized)
                sendLoginWelcomeEmailForUser(auth.currentUser)
                com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                    context = context,
                    explicitUserId = normalized.uid,
                    explicitUserEmail = normalized.email,
                    forceFirestoreSync = true
                )

                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                // Offline fallback — preserve matching cached profile if present instead of resetting to pending
                val cached = safeStorage.getCachedProfile()
                val fallbackProfile = if (cached != null && cached.email.trim().lowercase() == cleanEmail) {
                    cached
                } else {
                    val syntheticUid = "user_${cleanEmail.replace(Regex("[^a-zA-Z0-9]"), "_")}"
                    val isOwner = cleanEmail == "asmatn628@gmail.com"
                    val isAdmin = com.moviznow.app.data.util.RoleUtils.isWhitelistedAdminEmail(cleanEmail)
                    val role = when {
                        isOwner -> "owner"
                        isAdmin -> "admin"
                        else -> "user"
                    }
                    val status = if (isOwner || isAdmin) "active" else "pending"
                    val expiry = if (isOwner || isAdmin) "Lifetime" else null
                    UserProfile(
                        uid = syntheticUid,
                        email = cleanEmail,
                        displayName = "",
                        role = role,
                        status = status,
                        expiryDate = expiry
                    )
                }
                val normalized = UsersUtils.normalizeUserStatusAndExpiry(fallbackProfile)
                _currentUserProfile.value = normalized
                safeStorage.setCachedProfile(normalized)
                applyProfileToLocalState(normalized)

                withContext(Dispatchers.Main) {
                    onResult(true, null)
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

        val nowIso = ChunkMetaUtils.getUtcVersion()
        val pendingOrder = order.copy(
            userId = user.uid,
            type = normalizedType,
            userName = order.userName.ifBlank { user.displayName },
            userEmail = order.userEmail.ifBlank { user.email },
            userRole = user.role,
            phone = order.phone.ifBlank { user.phone },
            status = "pending",
            createdAt = order.createdAt.ifBlank { nowIso }
        )

        // Minimal order object stored inside users/{uid}.orders
        val minimalOrderMap = toMinimalOrderMap(pendingOrder)

        // Order collection document retains customer metadata for admin cross-lookup
        val ordersDocMap = minimalOrderMap.toMutableMap().apply {
            put("userId", user.uid)
            if (pendingOrder.userName.isNotBlank()) put("userName", pendingOrder.userName)
            if (pendingOrder.userEmail.isNotBlank()) put("userEmail", pendingOrder.userEmail)
            if (pendingOrder.userRole.isNotBlank()) put("userRole", pendingOrder.userRole)
            if (pendingOrder.phone.isNotBlank()) put("phone", pendingOrder.phone)
        }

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
                    val st = (raw["status"] ?: raw["st"])?.toString()?.trim()?.lowercase()
                    val tp = (raw["type"] ?: "membership").toString().trim().lowercase()
                    st == "pending" && tp == "membership"
                }
                val remotePendingContent = cleanedExisting.count { raw ->
                    val st = (raw["status"] ?: raw["st"])?.toString()?.trim()?.lowercase()
                    val tp = (raw["type"] ?: "membership").toString().trim().lowercase()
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

                val newRaw = listOf(minimalOrderMap) + cleanedExisting
                val batch = firestore.batch()
                batch.update(userRef, mapOf("orders" to newRaw, "android" to true))
                batch.set(firestore.collection("orders").document(pendingOrder.id), ordersDocMap)
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(user.uid to nowIso)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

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
                    val updatedOrders = listOf(pendingOrder) + latestUser.orders.filter { it.id != pendingOrder.id }
                    val updatedProfile = latestUser.copy(orders = updatedOrders)
                    _currentUserProfile.value = updatedProfile
                    safeStorage.setCachedProfile(updatedProfile)
                }

                safeStorage.clearPendingOrders()
                safeStorage.setUserProfileVersion(user.uid, nowIso)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(user.uid to nowIso)))

                // Notify owner (asmatn628@gmail.com) via backend FCM + Email endpoint
                notifyOwnerNewOrder(pendingOrder)

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                // Offline fallback: update local profile and keep in pending queue for sync
                val latestUser = _currentUserProfile.value ?: user
                val updatedOrders = listOf(pendingOrder) + latestUser.orders.filter { it.id != pendingOrder.id }
                val updatedProfile = latestUser.copy(orders = updatedOrders)
                _currentUserProfile.value = updatedProfile
                safeStorage.setCachedProfile(updatedProfile)

                val pendingList = safeStorage.getPendingOrders() ?: emptyList()
                safeStorage.setPendingOrders(listOf(minimalOrderMap) + pendingList.filter { it["id"] != pendingOrder.id })

                launch(Dispatchers.Main) { onResult(true, null) }
            }
        }
    }

    fun cancelOrder(orderId: String, onResult: (Boolean, String?) -> Unit) {
        val user = _currentUserProfile.value ?: run {
            onResult(false, "User not signed in")
            return
        }

        // Automatically delete compressed payment screenshot when cancelled
        val updatedOrders = user.orders.map {
            if (it.id == orderId) it.copy(status = "cancelled", paymentScreenshotUrl = null) else it
        }
        val updatedProfile = user.copy(orders = updatedOrders)
        _currentUserProfile.value = updatedProfile
        safeStorage.setCachedProfile(updatedProfile)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val nowUtc = ChunkMetaUtils.getUtcVersion()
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
                    if (map["id"] == orderId) {
                        map["status"] = "cancelled"
                        map.remove("ps")
                        map.remove("paymentScreenshotUrl")
                    }
                    toMinimalOrderMapFromRaw(map)
                }

                val batch = firestore.batch()
                batch.update(userRef, mapOf("orders" to newRaw, "android" to true))
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(user.uid to nowUtc)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                runCatching {
                    firestore.collection("orders").document(orderId).update(
                        mapOf(
                            "status" to "cancelled",
                            "ps" to FieldValue.delete(),
                            "paymentScreenshotUrl" to FieldValue.delete()
                        )
                    ).await()
                }

                if (freshData != null) {
                    val combined = freshData.toMutableMap()
                    combined["orders"] = newRaw
                    combined["android"] = true
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(user.uid, combined))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }

                safeStorage.setUserProfileVersion(user.uid, nowUtc)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(user.uid to nowUtc)))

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
    ) = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext
        val cleanPhoto = com.moviznow.app.data.util.GoogleProfileFetcher.upgradeGooglePhotoUrl(photoUrl)
        val cleanDob = dateOfBirth?.trim().orEmpty()
        val cleanGender = gender?.trim().orEmpty()
        val cleanName = displayName?.trim()?.takeIf { !isGenericPlaceholderName(it) }.orEmpty()
        val cleanEmail = email?.trim().orEmpty()

        // Ensure canonical document creation & same-email merge completes first under mutex
        fetchUserProfileDirect(uid)

        profileSyncMutex.withLock {
            try {
                val docRef = firestore.collection("users").document(uid)
                val (existingSnap, confirmedFromServer) = fetchUserDocPreferServer(uid)
                val docExists = existingSnap != null && existingSnap.exists()
                val existingData = if (docExists) existingSnap?.data ?: emptyMap() else emptyMap()
                if ((existingData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    lastProfileDeletedOrMissing = true
                    return@withLock
                }
                val nowUtc = ChunkMetaUtils.getUtcVersion()

                val updates = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "isGoogleUser" to true,
                    "provider" to "google.com",
                    "android" to true,
                    "updatedAt" to nowUtc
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
                    val isOwner = emailLower == "asmatn628@gmail.com"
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
                } else if (!docExists) {
                    return@withLock
                }

                if (cleanPhoto.isNotBlank()) {
                    updates["photoURL"] = cleanPhoto
                    updates["photoUrl"] = cleanPhoto
                }
                if (cleanDob.isNotBlank()) {
                    updates["dateOfBirth"] = cleanDob
                    updates["dob"] = cleanDob
                }
                if (cleanGender.isNotBlank()) {
                    updates["gender"] = cleanGender
                }

                val batch = firestore.batch()
                batch.set(docRef, updates, com.google.firebase.firestore.SetOptions.merge())
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(uid to nowUtc)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                val combined = existingData.toMutableMap()
                updates.forEach { (k, v) ->
                    if (v != null && (!docExists || k !in ADMIN_PROTECTED_FIELDS)) {
                        combined[k] = v
                    }
                }
                val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                _currentUserProfile.value = refreshed
                safeStorage.setCachedProfile(refreshed)

                safeStorage.setUserProfileVersion(uid, nowUtc)
                safeStorage.setItem("android_flag_synced_$uid", "true")
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(uid to nowUtc)))
            } catch (e: Exception) {
                e.printStackTrace()
            }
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
        val previousPhone = _currentUserProfile.value?.phone.orEmpty()
        val hadPassword = _currentUserProfile.value?.hasPassword == true
        val cleanPhone = standardizePhone(phone).ifBlank { phone.trim() }

        val fcmPrefMap = notificationPreferences?.get("fcm") as? Map<*, *>
        val emailPrefMap = notificationPreferences?.get("email") as? Map<*, *>
        val resolvedFcmEnabled = fcmPrefMap?.let { (it["enabled"] as? Boolean) != false }
        val resolvedEmailEnabled = emailPrefMap?.let { (it["enabled"] as? Boolean) != false }
        val resolvedEmailNewContent = emailPrefMap?.let { (it["newContent"] as? Boolean) != false }

        // Optimistic local update
        _currentUserProfile.value?.let { current ->
            val updated = current.copy(
                displayName = displayName,
                phone = cleanPhone,
                city = city ?: current.city,
                dateOfBirth = dateOfBirth?.trim() ?: current.dateOfBirth,
                gender = gender?.trim() ?: current.gender,
                hasPassword = current.hasPassword || !newPassword.isNullOrBlank(),
                notification = resolvedFcmEnabled?.let { if (it) "yes" else "no" } ?: current.notification,
                isFcmDisabled = resolvedFcmEnabled?.let { !it } ?: current.isFcmDisabled,
                notificationPreferences = notificationPreferences ?: current.notificationPreferences
            )
            _currentUserProfile.value = updated
            safeStorage.setCachedProfile(updated)
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Always refresh authoritative server profile BEFORE pushing updates
                val (freshSnap, _) = fetchUserDocPreferServer(uid)
                val freshData = if (freshSnap != null && freshSnap.exists()) freshSnap.data else null
                if (freshData != null && (freshData["status"] as? String)?.trim()?.lowercase() == "deleted") {
                    launch(Dispatchers.Main) { onResult(false, "Your account has been deleted or deactivated.") }
                    return@launch
                }

                val nowUtc = ChunkMetaUtils.getUtcVersion()
                val updates = mutableMapOf<String, Any>(
                    "displayName" to displayName,
                    "phone" to cleanPhone,
                    "android" to true,
                    "updatedAt" to nowUtc
                )
                if (!city.isNullOrBlank()) {
                    updates["city"] = city
                }
                if (dateOfBirth != null) {
                    val cleanDob = dateOfBirth.trim()
                    updates["dateOfBirth"] = cleanDob
                    updates["dob"] = cleanDob
                }
                if (gender != null) {
                    updates["gender"] = gender.trim()
                }
                if (notificationPreferences != null) {
                    updates["notificationPreferences"] = notificationPreferences
                    val fcmEnabledFlag = resolvedFcmEnabled ?: true
                    val emailEnabledFlag = resolvedEmailEnabled ?: true
                    val emailNewContentFlag = resolvedEmailNewContent ?: true
                    updates["notification"] = if (fcmEnabledFlag) "yes" else "no"
                    updates["isFcmDisabled"] = !fcmEnabledFlag
                    updates["emailNotificationsEnabled"] = emailEnabledFlag && emailNewContentFlag
                    updates["emailNotificationsDisabled"] = !emailEnabledFlag || !emailNewContentFlag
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

                val batch = firestore.batch()
                batch.set(firestore.collection("users").document(uid), updates, com.google.firebase.firestore.SetOptions.merge())
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(uid to nowUtc)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                if (freshData != null) {
                    val combined = freshData.toMutableMap()
                    updates.forEach { (k, v) -> if (k !in ADMIN_PROTECTED_FIELDS) combined[k] = v }
                    val refreshed = UsersUtils.normalizeUserStatusAndExpiry(parseUserProfileFromData(uid, combined))
                    _currentUserProfile.value = refreshed
                    safeStorage.setCachedProfile(refreshed)
                }

                safeStorage.setUserProfileVersion(uid, nowUtc)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(uid to nowUtc)))

                // Add/update phone number in whitelisted_phones ONLY when user has created a password
                val hasPasswordNow = !newPassword.isNullOrBlank() || hadPassword
                if (hasPasswordNow) {
                    if (cleanPhone.isNotBlank()) {
                        linkPhoneToUid(cleanPhone, uid, oldPhone = previousPhone)
                    } else if (previousPhone.isNotBlank()) {
                        removePhoneForUid(uid)
                    }
                }

                if (notificationPreferences != null) {
                    val userEmailForSync = auth.currentUser?.email ?: (freshData?.get("email") as? String) ?: _currentUserProfile.value?.email
                    if (resolvedFcmEnabled != false) {
                        com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                            context = context,
                            explicitUserId = uid,
                            explicitUserEmail = userEmailForSync,
                            forceFirestoreSync = true
                        )
                    } else {
                        com.moviznow.app.data.service.MovizFirebaseMessagingService.unsubscribeUserFromFcm(
                            context = context,
                            userId = uid
                        )
                    }
                }

                launch(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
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
                val nowIso = ChunkMetaUtils.getUtcVersion()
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

                val batch = firestore.batch()
                batch.update(firestore.collection("users").document(uid), mapOf("movieRequests" to updated, "android" to true))
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(uid to nowIso)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                val baseProfile = freshProfile ?: _currentUserProfile.value
                if (baseProfile != null) {
                    val updatedProfile = baseProfile.copy(movieRequests = baseProfile.movieRequests + newRequest, android = true)
                    _currentUserProfile.value = updatedProfile
                    safeStorage.setCachedProfile(updatedProfile)
                }

                safeStorage.setUserProfileVersion(uid, nowIso)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(uid to nowIso)))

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
            val snap = firestore.collection("settings").document("whitelisted_phones").get().await()
            if (!snap.exists()) {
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
                            loginSuccess = true
                            val loggedInUser = authResult.user!!
                            _isProfileSyncing.value = true
                            safeStorage.setPendingUserUpdate(loggedInUser.uid, mapOf("android" to true))
                            if (!isEmail) {
                                linkPhoneToUid(phonePart, loggedInUser.uid)
                            }
                            try {
                                fetchUserProfileDirect(loggedInUser.uid)
                            } finally {
                                _isProfileSyncing.value = false
                            }
                            val syncedProfile = _currentUserProfile.value
                            com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                                context = context,
                                explicitUserId = syncedProfile?.uid ?: loggedInUser.uid,
                                explicitUserEmail = syncedProfile?.email ?: loggedInUser.email,
                                forceFirestoreSync = true
                            )
                            break
                        }
                    } catch (e: Exception) {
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
                withContext(Dispatchers.Main) {
                    onResult(false, e.localizedMessage ?: "Failed to log in")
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
                val isoNow = ChunkMetaUtils.getUtcVersion()

                val (existingSnap, existingConfirmedFromServer) = fetchUserDocPreferServer(targetUid)
                val docExists = existingSnap != null && existingSnap.exists()
                val existingData = if (docExists) existingSnap?.data else null
                if ((existingData?.get("status") as? String)?.trim()?.lowercase() == "deleted") {
                    throw IllegalStateException("This account has been deleted or deactivated.")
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
                    "updatedAt" to isoNow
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

                val batch = firestore.batch()
                batch.set(firestore.collection("users").document(targetUid), userUpdates, com.google.firebase.firestore.SetOptions.merge())
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(targetUid to isoNow)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                linkPhoneToUid(stdPhone, targetUid)
                safeStorage.setUserProfileVersion(targetUid, isoNow)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(targetUid to isoNow)))
                try {
                    fetchUserProfileDirect(targetUid)
                } catch (_: Exception) {}

                val syncedProfile = _currentUserProfile.value
                com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                    context = context,
                    explicitUserId = syncedProfile?.uid ?: targetUid,
                    explicitUserEmail = syncedProfile?.email ?: (userUpdates["email"] as? String),
                    forceFirestoreSync = true
                )

                // Send welcome email upon explicit user sign-up
                sendLoginWelcomeEmailForUser(firebaseUser)

                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.localizedMessage ?: "Failed to set password")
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
            val url = java.net.URL("https://moviznow.com/api/email/set-account-password")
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
            if (code !in 200..299) return Pair(false, null)
            val json = org.json.JSONObject(body)
            val ok = json.optBoolean("success", false) || json.optBoolean("ok", false)
            val customToken = json.optString("customToken", "").takeIf { it.isNotBlank() }
            Pair(ok, customToken)
        } catch (_: Exception) {
            Pair(false, null)
        }
    }

    /**
     * Helper to dispatch welcome / security login alert email ONLY when a user explicitly signs in or registers.
     */
    fun sendLoginWelcomeEmailForUser(user: com.google.firebase.auth.FirebaseUser? = auth.currentUser) {
        val u = user ?: auth.currentUser ?: return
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
                val nowUtc = ChunkMetaUtils.getUtcVersion()
                val batch = firestore.batch()
                batch.update(
                    firestore.collection("users").document(user.uid),
                    mapOf(
                        "hasPassword" to true,
                        "requirePasswordReset" to false,
                        "android" to true,
                        "updatedAt" to nowUtc
                    )
                )
                batch.set(
                    firestore.collection("chunk_meta").document("versions"),
                    mapOf("users" to mapOf(user.uid to nowUtc)),
                    com.google.firebase.firestore.SetOptions.merge()
                )
                batch.commit().await()

                safeStorage.setUserProfileVersion(user.uid, nowUtc)
                ChunkMetaUtils.updateChunkMetaLocalCache(context, mapOf("users" to mapOf(user.uid to nowUtc)))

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
                    forceFirestoreSync = true
                )

                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(false, e.localizedMessage ?: "Failed to update password.") }
            }
        }
    }

    companion object {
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

        fun parseUserProfileFromData(uid: String, data: Map<String, Any>): UserProfile {
            val ordersRaw = (data["orders"] as? List<*>) ?: emptyList<Any>()
            val ordersList = ordersRaw.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val itemsList = (map["items"] as? List<*>)?.mapNotNull { itm ->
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

                val orderStatus = (map["status"] as? String) ?: "pending"
                val screenshotRaw = (map["ps"] as? String) ?: (map["paymentScreenshotUrl"] as? String)

                OrderRecord(
                    id = (map["id"] as? String).orEmpty(),
                    userId = ((map["userId"] as? String) ?: uid).orEmpty(),
                    userName = (map["userName"] as? String).orEmpty(),
                    userEmail = (map["userEmail"] as? String).orEmpty(),
                    userRole = (map["userRole"] as? String) ?: "user",
                    phone = (map["phone"] as? String).orEmpty(),
                    type = (map["type"] as? String) ?: "membership",
                    planRole = ((map["role"] as? String) ?: (map["planRole"] as? String)) ?: "vip",
                    amount = ((map["amt"] as? Number) ?: (map["amount"] as? Number))?.toInt() ?: 0,
                    months = ((map["m"] as? Number) ?: (map["months"] as? Number))?.toInt() ?: 1,
                    planName = ((map["plan"] as? String) ?: (map["planName"] as? String)).orEmpty(),
                    status = orderStatus,
                    trxId = ((map["trx"] as? String) ?: (map["trxId"] as? String)).orEmpty(),
                    accountTitle = ((map["acc"] as? String) ?: (map["accountTitle"] as? String)).orEmpty(),
                    accountNumberLast4 = ((map["acc4"] as? String) ?: (map["accountNumberLast4"] as? String)).orEmpty(),
                    paymentDateTime = ((map["dt"] as? String) ?: (map["paymentDateTime"] as? String)).orEmpty(),
                    paymentScreenshotUrl = if (orderStatus == "pending") screenshotRaw else null,
                    senderBank = ((map["bank"] as? String) ?: (map["senderBank"] as? String)).orEmpty(),
                    paymentMethodId = map["paymentMethodId"] as? String,
                    paymentMethodName = (map["paymentMethodName"] as? String).orEmpty(),
                    items = itemsList,
                    createdAt = ((map["cat"] as? String) ?: (map["createdAt"] as? String)).orEmpty()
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
                (item as? Map<*, *>)?.let { m ->
                    ReportedLinkRecord(
                        id = (m["id"] as? String).orEmpty(),
                        userId = (m["userId"] as? String).orEmpty(),
                        userName = (m["userName"] as? String).orEmpty(),
                        contentId = (m["contentId"] as? String).orEmpty(),
                        contentTitle = (m["contentTitle"] as? String).orEmpty(),
                        contentType = (m["contentType"] as? String) ?: "movie",
                        linkId = (m["linkId"] as? String).orEmpty(),
                        linkName = m["linkName"] as? String,
                        linkUrl = m["linkUrl"] as? String,
                        status = (m["status"] as? String) ?: "pending",
                        createdAt = (m["createdAt"] as? String).orEmpty()
                    )
                }
            } ?: emptyList()

            val notifPrefs = (data["notificationPreferences"] as? Map<*, *>)?.let { m ->
                val res = mutableMapOf<String, Any>()
                m.forEach { (k, v) -> if (k != null && v != null) res[k.toString()] = v }
                res
            }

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

            return UserProfile(
                uid = uid,
                email = (data["email"] as? String).orEmpty(),
                displayName = (data["displayName"] as? String).orEmpty(),
                photoUrl = ((data["photoURL"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["photoUrl"] as? String).orEmpty()),
                phone = (data["phone"] as? String).orEmpty(),
                city = (data["city"] as? String).orEmpty(),
                dateOfBirth = ((data["dateOfBirth"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["dob"] as? String)?.takeIf { it.isNotBlank() }
                    ?: (data["birthday"] as? String).orEmpty()),
                gender = (data["gender"] as? String).orEmpty(),
                hasPassword = (data["hasPassword"] as? Boolean) ?: false,
                requirePasswordReset = (data["requirePasswordReset"] as? Boolean) ?: false,
                isGoogleUser = (data["isGoogleUser"] as? Boolean) ?: false,
                provider = (data["provider"] as? String).orEmpty(),
                notification = (data["notification"] as? String) ?: "yes",
                isFcmDisabled = (data["isFcmDisabled"] as? Boolean) ?: false,
                fcmToken = data["fcmToken"] as? String,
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
                movieRequests = movieReqs,
                reported_links = reportedLinks,
                orders = ordersList,
                clickHistory = clickHistoryList,
                conshare = (data["conshare"] as? Boolean) ?: false,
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

            val digits = cleaned.replace(Regex("\\D"), "")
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
            if (cleaned.startsWith("+")) {
                return "+$digits"
            }
            if (digits.length == 12 && digits.startsWith("923")) {
                return "+$digits"
            }
            return digits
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

        fun toMinimalOrderMap(order: OrderRecord): Map<String, Any> {
            val status = order.status.ifBlank { "pending" }
            val out = mutableMapOf<String, Any>(
                "id" to order.id,
                "amt" to order.amount,
                "type" to order.type.ifBlank { "membership" },
                "status" to status,
                "cat" to order.createdAt.ifBlank { ChunkMetaUtils.getUtcVersion() }
            )
            if (order.type == "membership" || order.months > 1) out["m"] = order.months
            if (order.planName.isNotBlank()) out["plan"] = order.planName
            if (order.planRole.isNotBlank()) out["role"] = order.planRole
            if (order.trxId.isNotBlank()) out["trx"] = order.trxId.trim()
            if (order.paymentDateTime.isNotBlank()) out["dt"] = order.paymentDateTime.trim()
            if (order.accountTitle.isNotBlank()) out["acc"] = order.accountTitle.trim()
            if (order.accountNumberLast4.isNotBlank()) out["acc4"] = order.accountNumberLast4.trim()
            if (order.senderBank.isNotBlank()) out["bank"] = order.senderBank.trim()
            // Keep compressed screenshot ONLY while status is pending
            if (status == "pending" && !order.paymentScreenshotUrl.isNullOrBlank()) {
                out["ps"] = order.paymentScreenshotUrl
            }
            if (order.items.isNotEmpty()) {
                out["items"] = order.items.map { item ->
                    val iMap = mutableMapOf<String, Any>(
                        "id" to item.contentId,
                        "title" to item.title,
                        "type" to item.type,
                        "price" to item.price
                    )
                    if (item.seasonNumber != null) iMap["seasonNumber"] = item.seasonNumber
                    if (!item.seasonId.isNullOrBlank()) iMap["seasonId"] = item.seasonId
                    iMap
                }
            }
            return out
        }

        fun toMinimalOrderMapFromRaw(raw: Map<*, *>): Map<String, Any> {
            val status = (raw["status"] as? String)?.ifBlank { "pending" } ?: "pending"
            val type = (raw["type"] as? String)?.ifBlank { "membership" } ?: "membership"
            val out = mutableMapOf<String, Any>(
                "id" to (raw["id"]?.toString().orEmpty()),
                "amt" to (((raw["amt"] as? Number) ?: (raw["amount"] as? Number))?.toInt() ?: 0),
                "type" to type,
                "status" to status,
                "cat" to ((raw["cat"] as? String) ?: (raw["createdAt"] as? String)).orEmpty()
            )
            val mVal = ((raw["m"] as? Number) ?: (raw["months"] as? Number))?.toInt()
            if (mVal != null && (type == "membership" || mVal != 1)) out["m"] = mVal
            val plan = ((raw["plan"] as? String) ?: (raw["planName"] as? String)).orEmpty().trim()
            if (plan.isNotBlank()) out["plan"] = plan
            val role = ((raw["role"] as? String) ?: (raw["planRole"] as? String)).orEmpty().trim()
            if (role.isNotBlank()) out["role"] = role
            val trx = ((raw["trx"] as? String) ?: (raw["trxId"] as? String)).orEmpty().trim()
            if (trx.isNotBlank()) out["trx"] = trx
            val dt = ((raw["dt"] as? String) ?: (raw["paymentDateTime"] as? String)).orEmpty().trim()
            if (dt.isNotBlank()) out["dt"] = dt
            val acc = ((raw["acc"] as? String) ?: (raw["accountTitle"] as? String)).orEmpty().trim()
            if (acc.isNotBlank()) out["acc"] = acc
            val acc4 = ((raw["acc4"] as? String) ?: (raw["accountNumberLast4"] as? String)).orEmpty().trim()
            if (acc4.isNotBlank()) out["acc4"] = acc4
            val bank = ((raw["bank"] as? String) ?: (raw["senderBank"] as? String)).orEmpty().trim()
            if (bank.isNotBlank()) out["bank"] = bank
            // Keep screenshot ONLY while status is pending
            val ps = ((raw["ps"] as? String) ?: (raw["paymentScreenshotUrl"] as? String)).orEmpty().trim()
            if (status == "pending" && ps.isNotBlank()) {
                out["ps"] = ps
            }
            val rawItems = raw["items"] as? List<*>
            if (!rawItems.isNullOrEmpty()) {
                out["items"] = rawItems.mapNotNull { itm ->
                    val iMap = itm as? Map<*, *> ?: return@mapNotNull null
                    val clean = mutableMapOf<String, Any>(
                        "id" to ((iMap["id"] as? String) ?: (iMap["contentId"] as? String)).orEmpty(),
                        "title" to (iMap["title"] as? String).orEmpty(),
                        "type" to ((iMap["type"] as? String) ?: "movie"),
                        "price" to ((iMap["price"] as? Number)?.toInt() ?: 50)
                    )
                    (iMap["seasonNumber"] as? Number)?.toInt()?.let { clean["seasonNumber"] = it }
                    (iMap["seasonId"] as? String)?.takeIf { it.isNotBlank() }?.let { clean["seasonId"] = it }
                    clean
                }
            }
            return out
        }

        fun notifyOwnerNewOrder(order: OrderRecord) {
            try {
                val url = java.net.URL("https://moviznow.com/api/orders/notify-new-order")
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val payload = org.json.JSONObject().apply {
                    put("orderId", order.id)
                    put("userId", order.userId)
                    put("userName", order.userName)
                    put("userEmail", order.userEmail)
                    put("phone", order.phone)
                    put("type", order.type)
                    put("amount", order.amount)
                    put("months", order.months)
                    put("planName", order.planName)
                    put("senderBank", order.senderBank)
                    put("trxId", order.trxId)
                    put("accountTitle", order.accountTitle)
                    put("accountNumberLast4", order.accountNumberLast4)
                    put("paymentDateTime", order.paymentDateTime)
                    put("hasScreenshot", !order.paymentScreenshotUrl.isNullOrBlank())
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
                conn.outputStream.use { os ->
                    os.write(payload.toString().toByteArray(Charsets.UTF_8))
                }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {}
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
        val cleanTitle = contentTitle.trim()
        if (cleanTitle.isBlank()) return

        val profile = _currentUserProfile.value ?: return
        if (profile.isGuest || profile.uid.isBlank() || profile.role.equals("owner", ignoreCase = true)) {
            return
        }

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
        val cleanTitle = contentTitle.trim()
        val cleanLink = linkName.trim()
        if (cleanTitle.isBlank() || cleanLink.isBlank()) return

        val profile = _currentUserProfile.value ?: return
        if (profile.isGuest || profile.uid.isBlank() || profile.role.equals("owner", ignoreCase = true)) {
            return
        }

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
}
