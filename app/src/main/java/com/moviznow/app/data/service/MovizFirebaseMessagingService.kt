package com.moviznow.app.data.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.moviznow.app.MainActivity
import com.moviznow.app.R
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.PosterUrlUtils
import com.moviznow.app.data.util.SafeStorage
import com.moviznow.app.util.DeepLinkDestination
import com.moviznow.app.util.DeepLinkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Handles incoming Firebase Cloud Messaging notifications (content releases, collections,
 * trending/newly added alerts, membership plan promos, and MovizNow.com links) and syncs
 * FCM tokens with Firebase Messaging topics, Firestore `fcm_tokens/registry`, and the MovizNow backend.
 */
class MovizFirebaseMessagingService : FirebaseMessagingService() {

    data class AndroidFcmCheckStatus(
        val hasPermission: Boolean,
        val mapKey: String,
        val liveToken: String?,
        val savedInRegistry: Boolean,
        val registryMatchesLive: Boolean,
        val registryToken: String?
    )

    companion object {
        private const val TAG = "MovizFCMService"
        const val CHANNEL_ID = "moviznow_notifications_channel"
        const val CHANNEL_CONTENT = "moviznow_channel_content"
        const val CHANNEL_MEMBERSHIP = "moviznow_channel_membership"
        const val CHANNEL_ORDERS = "moviznow_channel_orders"
        private const val CHANNEL_NAME = "General Alerts & Updates"
        private val SUBSCRIBE_API_URL: String
            get() = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/notifications/subscribe")
        private val TRANSITION_GUEST_API_URL: String
            get() = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/notifications/transition-to-guest")
        private const val COLLECTION_FCM_TOKENS = "fcm_tokens"
        private const val DOCUMENT_REGISTRY = "registry"
        private const val KEY_SYNCED_SIG = "fcm_registry_synced_sig_v3"
        private const val KEY_SYNCED_AT = "fcm_registry_synced_at_v3"
        private const val KEY_DEVICE_ID = "fcm_android_device_id"
        private const val KEY_LAST_SENT_TOKEN = "fcm_last_sent_token_v3"
        private const val KEY_LAST_NOTIF_PERM_ENABLED = "last_system_notif_permission_enabled"
        private const val RECENT_SYNC_DEDUP_MS = 5_000L
        private const val PERMISSION_TRANSITION_DEDUP_MS = 5_000L
        private const val CACHE_SYNC_TTL_MS = 24L * 60L * 60L * 1000L
        private const val SESSION_REGISTRY_VERIFY_INTERVAL_MS = 10L * 60L * 1000L
        private const val LOGIN_ROTATION_DEDUP_MS = 15_000L
        private const val MAX_TOKENS_PER_REGISTRY = 1500
        private const val OVERFLOW_THRESHOLD = 1450

        private val permissionTransitionMutex = Mutex()
        @Volatile
        private var lastPermissionTransitionHandledAtMs: Long = 0L
        @Volatile
        private var lastPermissionTransitionResult: Boolean = false

        private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val firestoreSyncMutex = Mutex()

        private data class AndroidRegistrySlotInspection(
            val foundEntry: Boolean,
            val aToken: String?,
            val entryEmail: String?,
            val hasLegacy: Boolean,
            val networkError: Boolean
        )

        @Volatile
        private var lastSyncedSignature: String? = null

        @Volatile
        private var lastSyncedAtMs: Long = 0L

        @Volatile
        private var lastSessionVerifiedSignature: String? = null

        @Volatile
        private var lastSessionVerifiedAtMs: Long = 0L

        @Volatile
        private var lastLoginRotatedUid: String? = null

        @Volatile
        private var lastLoginRotatedAtMs: Long = 0L

        private val notificationIdSeq = AtomicInteger((System.currentTimeMillis() and 0xFFFF).toInt())

        private val imageClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private fun getFirestore(context: Context): FirebaseFirestore {
            val appCtx = context.applicationContext
            val databaseId = appCtx.getString(R.string.firestore_database_id)
            return FirebaseFirestore.getInstance(FirebaseApp.getInstance(), databaseId)
        }

        private fun isNetworkAvailable(context: Context): Boolean {
            return try {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return true
                val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Exception) {
                true
            }
        }

        private fun getTodayPktDate(): String {
            return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("GMT+05:00")
            }.format(java.util.Date())
        }

        private fun resolveRegistryEmail(rawEmail: String?, isGuest: Boolean): String {
            if (isGuest) return "g"
            val clean = rawEmail?.trim()?.lowercase().orEmpty()
            if (clean.isBlank() || !clean.contains("@") || clean.endsWith("@moviznow.com")) {
                return "n"
            }
            return clean
        }

        private fun getOrCreateDeviceId(safeStorage: SafeStorage): String {
            val existing = safeStorage.getItem(KEY_DEVICE_ID)?.trim().orEmpty()
            if (existing.isNotBlank()) return existing
            val generated = "and_${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
            safeStorage.setItem(KEY_DEVICE_ID, generated)
            return generated
        }

        private fun buildMapKey(userId: String?, isGuest: Boolean, deviceId: String): String {
            if (!isGuest && !userId.isNullOrBlank()) return userId.trim()
            val cleanDid = deviceId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            return if (cleanDid.isNotBlank()) "guest_$cleanDid" else "guest_android"
        }

        private fun parseDatedSlotToken(rawVal: Any?): Pair<String, String>? {
            val s = rawVal?.toString()?.trim().orEmpty()
            if (s.isBlank()) return null
            val commaIdx = s.indexOf(',')
            return if (commaIdx > 0) {
                val d = s.substring(0, commaIdx).trim()
                val t = s.substring(commaIdx + 1).trim()
                if (t.isBlank()) null else (d to t)
            } else {
                "" to s
            }
        }

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channels = listOf(
                    NotificationChannel(
                        CHANNEL_CONTENT,
                        "New Movies & Series",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "New HD movies, web series, seasons, and assigned content"
                        enableVibration(true)
                    },
                    NotificationChannel(
                        CHANNEL_MEMBERSHIP,
                        "Membership & Expiry",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Plan activations, renewals, and expiration reminders"
                        enableVibration(true)
                    },
                    NotificationChannel(
                        CHANNEL_ORDERS,
                        "Orders & Purchases",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Order status updates, approvals, and purchase alerts"
                        enableVibration(true)
                    },
                    NotificationChannel(
                        CHANNEL_ID,
                        CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Announcements, account alerts, and general updates"
                        enableVibration(true)
                    }
                )
                channels.forEach { ch ->
                    notificationManager.createNotificationChannel(ch)
                }
            }
        }

        fun resolveChannelKeyForId(channelId: String): String {
            return when (channelId) {
                CHANNEL_CONTENT -> "content"
                CHANNEL_MEMBERSHIP -> "membership"
                CHANNEL_ORDERS -> "orders"
                else -> "general"
            }
        }

        fun resolveTargetChannelId(
            msgType: String,
            dataMap: Map<String, String>,
            destination: DeepLinkDestination
        ): String {
            val t = msgType.trim().lowercase()
            if (t in setOf(
                    "new_order", "order_approved", "order_declined", "order_updated",
                    "order_status", "order_created", "payment_approved", "payment_declined"
                ) || (!dataMap["orderId"].isNullOrBlank() && t != "assigned_content_updated")
            ) {
                return CHANNEL_ORDERS
            }
            if (t in setOf(
                    "membership_expiry", "membership", "membership_update",
                    "subscription_updated", "vip_activated", "trial_activated",
                    "renewal", "plan_updated"
                )
            ) {
                return CHANNEL_MEMBERSHIP
            }
            if (t in setOf(
                    "movie", "series", "collection", "content", "new_content",
                    "assigned_content_updated", "assigned_content", "content_assigned"
                ) ||
                destination is DeepLinkDestination.Content ||
                !dataMap["contentId"].isNullOrBlank() ||
                !dataMap["assignedContentIds"].isNullOrBlank()
            ) {
                return CHANNEL_CONTENT
            }
            return CHANNEL_ID
        }

        fun isAndroidChannelEnabled(context: Context, channelId: String): Boolean {
            val safeStorage = SafeStorage.getInstance(context.applicationContext)
            if (!safeStorage.isAndroidChannelEnabled("all", true)) return false
            val key = resolveChannelKeyForId(channelId)
            if (!safeStorage.isAndroidChannelEnabled(key, true)) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val sysCh = nm.getNotificationChannel(channelId)
                if (sysCh != null && sysCh.importance == NotificationManager.IMPORTANCE_NONE) {
                    return false
                }
            }
            return true
        }

        private suspend fun inspectAndroidRegistrySlotLocked(
            context: Context,
            mapKey: String
        ): AndroidRegistrySlotInspection {
            return try {
                val firestore = getFirestore(context)
                val fcmCollection = firestore.collection(COLLECTION_FCM_TOKENS)
                var docIdx = 1
                while (docIdx <= 10) {
                    val docId = if (docIdx == 1) DOCUMENT_REGISTRY else "registry_$docIdx"
                    val snap = fcmCollection.document(docId).get().await()
                    if (!snap.exists()) break
                    val tokensMap = (snap.get("tokens") as? Map<*, *>) ?: emptyMap<Any, Any>()
                    val entry = tokensMap[mapKey] as? Map<*, *>
                    if (entry != null) {
                        val aToken = parseDatedSlotToken(entry["a"])?.second
                        val entryEmail = entry["e"]?.toString()?.trim()?.lowercase()
                        val hasLegacyMeta = entry.containsKey("u") ||
                            entry.containsKey("d") ||
                            entry.containsKey("did") ||
                            entry.containsKey("p") ||
                            entry.containsKey("deviceInfo") ||
                            entry.containsKey("platform")
                        return AndroidRegistrySlotInspection(
                            foundEntry = true,
                            aToken = aToken,
                            entryEmail = entryEmail,
                            hasLegacy = hasLegacyMeta,
                            networkError = false
                        )
                    }
                    val docCount = (snap.get("count") as? Number)?.toInt() ?: tokensMap.size
                    val hasOverflow = (snap.getBoolean("hasOverflowChunks") == true) || docCount >= OVERFLOW_THRESHOLD
                    if (!hasOverflow) break
                    docIdx++
                }
                AndroidRegistrySlotInspection(
                    foundEntry = false,
                    aToken = null,
                    entryEmail = null,
                    hasLegacy = false,
                    networkError = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "inspectAndroidRegistrySlotLocked Firestore read warning: ${e.message}")
                AndroidRegistrySlotInspection(
                    foundEntry = false,
                    aToken = null,
                    entryEmail = null,
                    hasLegacy = false,
                    networkError = true
                )
            }
        }

        /**
         * Explicitly synchronizes FCM registration token, subscribes to topics,
         * and registers the token in Firestore `fcm_tokens/registry` using the UID-keyed schema:
         * `{ count: <int64>, tokens: { <uid|guest_did>: { e: "<email or n>", a: "yyyy-MM-dd, <token>" } } }`.
         */
        fun syncFcmTokenWithBackend(
            context: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null,
            forceFirestoreSync: Boolean = false,
            rotateToken: Boolean = false
        ) {
            val appContext = context.applicationContext
            serviceScope.launch {
                syncFcmTokenInternal(
                    appContext = appContext,
                    explicitUserId = explicitUserId,
                    explicitUserEmail = explicitUserEmail,
                    forceFirestoreSync = forceFirestoreSync,
                    rotateToken = rotateToken
                )
            }
        }

        private suspend fun syncFcmTokenInternal(
            appContext: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null,
            forceFirestoreSync: Boolean = false,
            rotateToken: Boolean = false,
            bypassRotationDedup: Boolean = false
        ): String? {
            return firestoreSyncMutex.withLock {
                val safeStorage = SafeStorage.getInstance(appContext)
                val deviceId = getOrCreateDeviceId(safeStorage)
                val cachedPreviousToken = safeStorage.getItem(KEY_LAST_SENT_TOKEN)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                val cachedProfile = safeStorage.getCachedProfile()
                val currentUser = try {
                    FirebaseAuth.getInstance().currentUser
                } catch (_: Exception) {
                    null
                }

                val validCachedUid = cachedProfile?.uid
                    ?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                    ?.takeIf { currentUser != null || it.startsWith("user_") }

                val userId = explicitUserId?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                    ?: validCachedUid
                    ?: currentUser?.uid?.takeIf { it.isNotBlank() }

                val userEmail = explicitUserEmail?.takeIf { it.isNotBlank() }
                    ?: cachedProfile?.email?.takeIf { it.isNotBlank() }
                    ?: currentUser?.email?.takeIf { it.isNotBlank() }

                val isGuest = userId.isNullOrBlank()
                val resolvedMapKey = buildMapKey(userId, isGuest, deviceId)
                val resolvedEmail = resolveRegistryEmail(userEmail, isGuest)
                val nowMs = System.currentTimeMillis()

                var effectiveRotate = rotateToken
                if (effectiveRotate && !bypassRotationDedup && !isGuest && !userId.isNullOrBlank()) {
                    if (lastLoginRotatedUid == userId && (nowMs - lastLoginRotatedAtMs) < LOGIN_ROTATION_DEDUP_MS) {
                        effectiveRotate = false
                    } else {
                        lastLoginRotatedUid = userId
                        lastLoginRotatedAtMs = nowMs
                    }
                } else if (effectiveRotate && !isGuest && !userId.isNullOrBlank()) {
                    lastLoginRotatedUid = userId
                    lastLoginRotatedAtMs = nowMs
                }

                if (effectiveRotate && isNetworkAvailable(appContext)) {
                    safeStorage.removeItem(KEY_SYNCED_SIG)
                    safeStorage.removeItem(KEY_SYNCED_AT)
                    lastSyncedSignature = null
                    lastSyncedAtMs = 0L
                    lastSessionVerifiedSignature = null
                    lastSessionVerifiedAtMs = 0L
                    try {
                        withTimeoutOrNull(4_000L) {
                            FirebaseMessaging.getInstance().deleteToken().await()
                        }
                        kotlinx.coroutines.delay(200L)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "FCM token delete before rotation warning: ${e.message}")
                    }
                }

                var token: String = fetchFcmTokenWithRetry()?.takeIf { it.isNotBlank() } ?: run {
                    Log.w(TAG, "Unable to obtain FCM token after retries; skipping registry write")
                    return@withLock null
                }
                Log.d(TAG, "FCM Token acquired: $token")

                var previousToken = cachedPreviousToken?.takeIf { it != token }
                var signature = "$token|$resolvedMapKey|$resolvedEmail"
                var forceSync = forceFirestoreSync || effectiveRotate

                // Prevent duplicate write immediately after deleteToken + fetch or duplicate login calls
                if (!effectiveRotate && lastSyncedSignature == signature && (nowMs - lastSyncedAtMs) < RECENT_SYNC_DEDUP_MS) {
                    return@withLock token
                }

                // Check 24h local cache, then verify directly with Firestore once per session / 10m if signed in
                val persistedSig = safeStorage.getItem(KEY_SYNCED_SIG)
                val persistedAt = safeStorage.getItem(KEY_SYNCED_AT)?.toLongOrNull() ?: 0L
                val isVerifiedInV3 = !effectiveRotate && persistedSig == signature && (nowMs - persistedAt) < CACHE_SYNC_TTL_MS

                if (!forceSync && isVerifiedInV3) {
                    if (lastSessionVerifiedSignature == signature && (nowMs - lastSessionVerifiedAtMs) < SESSION_REGISTRY_VERIFY_INTERVAL_MS) {
                        lastSyncedSignature = signature
                        lastSyncedAtMs = persistedAt
                        return@withLock token
                    }

                    if (!isGuest && isNetworkAvailable(appContext)) {
                        val slot = inspectAndroidRegistrySlotLocked(appContext, resolvedMapKey)
                        if (slot.networkError) {
                            lastSyncedSignature = signature
                            lastSyncedAtMs = persistedAt
                            return@withLock token
                        }

                        if (!slot.foundEntry || slot.aToken.isNullOrBlank()) {
                            Log.i(TAG, "Android FCM token missing in Firestore for $resolvedMapKey; assigning a new token.")
                            val missingPrev = token
                            safeStorage.removeItem(KEY_SYNCED_SIG)
                            safeStorage.removeItem(KEY_SYNCED_AT)
                            lastSyncedSignature = null
                            lastSyncedAtMs = 0L
                            lastSessionVerifiedSignature = null
                            lastSessionVerifiedAtMs = 0L
                            try {
                                withTimeoutOrNull(4_000L) {
                                    FirebaseMessaging.getInstance().deleteToken().await()
                                }
                                kotlinx.coroutines.delay(200L)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "FCM token delete on missing registry slot warning: ${e.message}")
                            }
                            val rotatedToken = fetchFcmTokenWithRetry()
                            if (!rotatedToken.isNullOrBlank()) {
                                token = rotatedToken
                                previousToken = cachedPreviousToken?.takeIf { it != rotatedToken }
                                    ?: missingPrev.takeIf { it != rotatedToken }
                                signature = "$rotatedToken|$resolvedMapKey|$resolvedEmail"
                            }
                            forceSync = true
                        } else if (slot.aToken == token && slot.entryEmail == resolvedEmail && !slot.hasLegacy) {
                            lastSyncedSignature = signature
                            lastSyncedAtMs = persistedAt
                            lastSessionVerifiedSignature = signature
                            lastSessionVerifiedAtMs = nowMs
                            return@withLock token
                        } else {
                            // Registry entry differs from live token / email or has legacy fields; sync immediately
                            forceSync = true
                        }
                    } else {
                        lastSyncedSignature = signature
                        lastSyncedAtMs = persistedAt
                        return@withLock token
                    }
                }

                try {
                    val messaging = FirebaseMessaging.getInstance()
                    withTimeoutOrNull(4_000L) {
                        messaging.subscribeToTopic("all_users").await()
                    }
                    if (!isGuest && userId != null) {
                        withTimeoutOrNull(4_000L) {
                            messaging.unsubscribeFromTopic("guest_users").await()
                        }
                        withTimeoutOrNull(4_000L) {
                            messaging.subscribeToTopic("registered_users").await()
                        }
                        withTimeoutOrNull(4_000L) {
                            messaging.subscribeToTopic("user_$userId").await()
                        }
                    } else {
                        withTimeoutOrNull(4_000L) {
                            messaging.subscribeToTopic("guest_users").await()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Topic subscription warning: ${e.message}")
                }

                // Prefer backend API first (single server write to fcm_tokens/registry);
                // only treat as complete if backend explicitly confirms registrySaved == true,
                // otherwise verify & save directly in Firestore `fcm_tokens/registry*`.
                val backendSynced = dispatchTokenToBackend(
                    token = token,
                    userId = userId,
                    email = userEmail,
                    isGuest = isGuest,
                    deviceId = deviceId,
                    previousToken = previousToken,
                    forceVerify = forceSync || !isVerifiedInV3
                )
                if (backendSynced) {
                    lastSyncedSignature = signature
                    lastSyncedAtMs = nowMs
                    lastSessionVerifiedSignature = signature
                    lastSessionVerifiedAtMs = nowMs
                    safeStorage.setItem(KEY_SYNCED_SIG, signature)
                    safeStorage.setItem(KEY_SYNCED_AT, nowMs.toString())
                    safeStorage.setItem(KEY_LAST_SENT_TOKEN, token)
                    token
                } else {
                    val savedDirect = registerTokenInFirestoreLocked(
                        context = appContext,
                        token = token,
                        userId = userId,
                        userEmail = userEmail,
                        isGuest = isGuest,
                        deviceId = deviceId,
                        previousToken = previousToken,
                        force = forceSync || !isVerifiedInV3
                    )
                    if (savedDirect) token else null
                }
            }
        }

        fun hasSystemNotificationPermission(context: Context): Boolean {
            val appCtx = context.applicationContext
            val managerEnabled = androidx.core.app.NotificationManagerCompat.from(appCtx).areNotificationsEnabled()
            if (!managerEnabled) return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    appCtx,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        /**
         * Returns true when notifications were previously recorded as disabled and are now
         * enabled at the OS level, so cold-start onCreate should defer to onResume's
         * handleNotificationEnabledTransition (avoiding a racing old-token sync).
         */
        fun shouldDeferInitialFcmSyncForPermissionTransition(context: Context): Boolean {
            val appCtx = context.applicationContext
            val prevRaw = SafeStorage.getInstance(appCtx).getItem(KEY_LAST_NOTIF_PERM_ENABLED)
            return prevRaw == "false" && hasSystemNotificationPermission(appCtx)
        }

        fun checkAndHandleNotificationEnabledTransitionAsync(
            context: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null,
            forceHandle: Boolean = false
        ) {
            val appCtx = context.applicationContext
            serviceScope.launch {
                handleNotificationEnabledTransition(
                    context = appCtx,
                    explicitUserId = explicitUserId,
                    explicitUserEmail = explicitUserEmail,
                    forceHandle = forceHandle
                )
            }
        }

        /**
         * Detects when Android system notifications transition from disabled -> enabled
         * (or executes immediately when [forceHandle] is true).
         * Refreshes the signed-in user profile, deletes the stale token to mint a brand-new
         * FCM token, and force-syncs the new token to backend + Firestore registry + topics.
         */
        suspend fun handleNotificationEnabledTransition(
            context: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null,
            forceHandle: Boolean = false,
            onBeforeSyncEnablePrefs: (suspend () -> Unit)? = null
        ): Boolean = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val safeStorage = SafeStorage.getInstance(appCtx)
            permissionTransitionMutex.withLock {
                val currentlyEnabled = hasSystemNotificationPermission(appCtx)
                val prevRaw = safeStorage.getItem(KEY_LAST_NOTIF_PERM_ENABLED)
                safeStorage.setItem(KEY_LAST_NOTIF_PERM_ENABLED, currentlyEnabled.toString())

                if (!currentlyEnabled) {
                    return@withLock false
                }

                val didTransition = prevRaw == "false"
                if (!forceHandle && !didTransition) {
                    return@withLock false
                }

                val nowMs = System.currentTimeMillis()
                if (
                    lastPermissionTransitionResult &&
                    lastPermissionTransitionHandledAtMs > 0L &&
                    (nowMs - lastPermissionTransitionHandledAtMs) < PERMISSION_TRANSITION_DEDUP_MS
                ) {
                    return@withLock true
                }

                ensureNotificationChannel(appCtx)

                val app = appCtx as? com.moviznow.app.MovizNowApp
                val cachedProfile = safeStorage.getCachedProfile()
                val currentUser = try {
                    FirebaseAuth.getInstance().currentUser
                } catch (_: Exception) {
                    null
                }
                val validCachedUid = cachedProfile?.uid
                    ?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                    ?.takeIf { currentUser != null || it.startsWith("user_") }
                val resolvedUid = explicitUserId?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                    ?: validCachedUid
                    ?: currentUser?.uid?.takeIf { it.isNotBlank() }

                safeStorage.removeItem(KEY_SYNCED_SIG)
                safeStorage.removeItem(KEY_SYNCED_AT)
                lastSyncedSignature = null
                lastSyncedAtMs = 0L
                lastSessionVerifiedSignature = null
                lastSessionVerifiedAtMs = 0L

                if (!resolvedUid.isNullOrBlank()) {
                    try {
                        app?.firestoreRepository?.fetchUserProfileDirect(resolvedUid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Profile refresh after enabling notifications warning: ${e.message}")
                    }
                }

                if (onBeforeSyncEnablePrefs != null) {
                    try {
                        onBeforeSyncEnablePrefs()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Enable FCM prefs warning: ${e.message}")
                    }
                }

                val refreshedProfile = safeStorage.getCachedProfile()
                val finalEmail = refreshedProfile?.email?.takeIf { it.isNotBlank() }
                    ?: explicitUserEmail?.takeIf { it.isNotBlank() }
                    ?: currentUser?.email?.takeIf { it.isNotBlank() }

                val token = syncFcmTokenInternal(
                    appContext = appCtx,
                    explicitUserId = resolvedUid,
                    explicitUserEmail = finalEmail,
                    forceFirestoreSync = true,
                    rotateToken = true,
                    bypassRotationDedup = true
                )
                val succeeded = !token.isNullOrBlank()
                lastPermissionTransitionResult = succeeded
                lastPermissionTransitionHandledAtMs = System.currentTimeMillis()
                succeeded
            }
        }

        suspend fun checkAndroidFcmStatus(
            context: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null
        ): AndroidFcmCheckStatus {
            val appCtx = context.applicationContext
            val hasPerm = hasSystemNotificationPermission(appCtx)
            val safeStorage = SafeStorage.getInstance(appCtx)
            val deviceId = getOrCreateDeviceId(safeStorage)
            val cachedProfile = safeStorage.getCachedProfile()
            val currentUser = try {
                FirebaseAuth.getInstance().currentUser
            } catch (_: Exception) {
                null
            }
            val validCachedUid = cachedProfile?.uid
                ?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                ?.takeIf { currentUser != null || it.startsWith("user_") }
            val userId = explicitUserId?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
                ?: validCachedUid
                ?: currentUser?.uid?.takeIf { it.isNotBlank() }
            val userEmail = explicitUserEmail?.takeIf { it.isNotBlank() }
                ?: cachedProfile?.email?.takeIf { it.isNotBlank() }
                ?: currentUser?.email?.takeIf { it.isNotBlank() }
            val isGuest = userId.isNullOrBlank()
            val mapKey = buildMapKey(userId, isGuest, deviceId)
            val expectedEmail = resolveRegistryEmail(userEmail, isGuest)

            val liveToken = fetchFcmTokenWithRetry(maxAttempts = 2)
                ?: safeStorage.getItem(KEY_LAST_SENT_TOKEN)?.trim()?.takeIf { it.isNotBlank() }

            var registryToken: String? = null
            var savedInRegistry = false

            try {
                val firestore = getFirestore(appCtx)
                val fcmCollection = firestore.collection(COLLECTION_FCM_TOKENS)
                var docIdx = 1
                while (docIdx <= 10) {
                    val docId = if (docIdx == 1) DOCUMENT_REGISTRY else "registry_$docIdx"
                    val snap = fcmCollection.document(docId).get().await()
                    if (!snap.exists()) break
                    val tokensMap = (snap.get("tokens") as? Map<*, *>) ?: emptyMap<Any, Any>()
                    val entry = tokensMap[mapKey] as? Map<*, *>
                    if (entry != null) {
                        val aParsed = parseDatedSlotToken(entry["a"])
                        val entryEmail = entry["e"]?.toString()?.trim()?.lowercase().orEmpty()
                        val hasLegacyMeta = entry.containsKey("u") ||
                            entry.containsKey("d") ||
                            entry.containsKey("did") ||
                            entry.containsKey("p") ||
                            entry.containsKey("deviceInfo") ||
                            entry.containsKey("platform")
                        registryToken = aParsed?.second
                        savedInRegistry = !registryToken.isNullOrBlank() && !hasLegacyMeta && entryEmail == expectedEmail
                        break
                    }
                    val docCount = (snap.get("count") as? Number)?.toInt() ?: tokensMap.size
                    val hasOverflow = (snap.getBoolean("hasOverflowChunks") == true) || docCount >= OVERFLOW_THRESHOLD
                    if (!hasOverflow) break
                    docIdx++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "checkAndroidFcmStatus Firestore read warning: ${e.message}")
            }

            return AndroidFcmCheckStatus(
                hasPermission = hasPerm,
                mapKey = mapKey,
                liveToken = liveToken,
                savedInRegistry = savedInRegistry,
                registryMatchesLive = !liveToken.isNullOrBlank() && savedInRegistry && registryToken == liveToken,
                registryToken = registryToken
            )
        }

        suspend fun verifyAndSyncAndroidFcmNow(
            context: Context,
            explicitUserId: String? = null,
            explicitUserEmail: String? = null
        ): AndroidFcmCheckStatus {
            val appCtx = context.applicationContext
            val status = checkAndroidFcmStatus(appCtx, explicitUserId, explicitUserEmail)
            if (!status.registryMatchesLive) {
                val missingInRegistry = status.registryToken.isNullOrBlank()
                syncFcmTokenInternal(
                    appContext = appCtx,
                    explicitUserId = explicitUserId,
                    explicitUserEmail = explicitUserEmail,
                    forceFirestoreSync = true,
                    rotateToken = missingInRegistry
                )
                return checkAndroidFcmStatus(appCtx, explicitUserId, explicitUserEmail)
            }
            return status
        }

        private suspend fun fetchFcmTokenWithRetry(maxAttempts: Int = 3): String? {
            var lastError: Exception? = null
            for (attempt in 1..maxAttempts) {
                try {
                    val token = FirebaseMessaging.getInstance().token.await()?.trim()
                    if (!token.isNullOrBlank()) {
                        return token
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Fetching FCM registration token failed (attempt $attempt/$maxAttempts): ${e.message}")
                }
                if (attempt < maxAttempts) {
                    kotlinx.coroutines.delay(attempt * 1500L)
                }
            }
            if (lastError != null) {
                Log.e(TAG, "FCM token retrieval exhausted retries", lastError)
            }
            return null
        }

        /**
         * Clears cached registration state, unsubscribes user-specific FCM topics,
         * and transitions the device FCM token back to `guest_<deviceId>` on sign-out.
         */
        fun onUserSignedOut(context: Context, previousUserId: String?) {
            val appContext = context.applicationContext
            lastSyncedSignature = null
            lastSyncedAtMs = 0L
            lastSessionVerifiedSignature = null
            lastSessionVerifiedAtMs = 0L
            lastLoginRotatedUid = null
            lastLoginRotatedAtMs = 0L
            val safeStorage = SafeStorage.getInstance(appContext)
            val cachedToken = safeStorage.getItem(KEY_LAST_SENT_TOKEN)?.trim()?.takeIf { it.isNotBlank() }
            val deviceId = getOrCreateDeviceId(safeStorage)
            safeStorage.removeItem(KEY_SYNCED_SIG)
            safeStorage.removeItem(KEY_SYNCED_AT)
            safeStorage.removeItem("fcm_last_synced_signature")
            safeStorage.removeItem("fcm_last_synced_at")
            if (!previousUserId.isNullOrBlank()) {
                safeStorage.removeItem("fcm_auto_registered_$previousUserId")
            }

            val cleanPrevUid = previousUserId?.trim().takeIf { !it.isNullOrBlank() && it != "guest" && it != "anonymous" }
            serviceScope.launch {
                try {
                    val messaging = FirebaseMessaging.getInstance()
                    withTimeoutOrNull(4_000L) {
                        messaging.unsubscribeFromTopic("registered_users").await()
                    }
                    if (!cleanPrevUid.isNullOrBlank()) {
                        withTimeoutOrNull(4_000L) {
                            messaging.unsubscribeFromTopic("user_$cleanPrevUid").await()
                        }
                    }
                    withTimeoutOrNull(4_000L) {
                        messaging.subscribeToTopic("guest_users").await()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Topic cleanup on sign-out failed: ${e.message}")
                }

                if (!cleanPrevUid.isNullOrBlank()) {
                    val activeToken = cachedToken ?: fetchFcmTokenWithRetry(maxAttempts = 1)
                    if (activeToken.isNullOrBlank()) return@launch
                    firestoreSyncMutex.withLock {
                        // Do not downgrade to guest if user already signed back in
                        val signedInNow = try {
                            FirebaseAuth.getInstance().currentUser != null
                        } catch (_: Exception) {
                            false
                        }
                        if (signedInNow) return@withLock

                        val backendTransitioned = dispatchTransitionToGuestBackend(
                            token = activeToken,
                            previousUserId = cleanPrevUid,
                            deviceId = deviceId
                        )
                        if (!backendTransitioned) {
                            cleanupUserAndroidSlotOnSignOut(
                                context = appContext,
                                previousUserId = cleanPrevUid,
                                token = activeToken
                            )
                            registerTokenInFirestoreLocked(
                                context = appContext,
                                token = activeToken,
                                userId = null,
                                userEmail = null,
                                isGuest = true,
                                deviceId = deviceId,
                                previousToken = null,
                                force = true
                            )
                        } else {
                            val guestMapKey = buildMapKey(null, true, deviceId)
                            val guestSig = "$activeToken|$guestMapKey|g"
                            val nowMs = System.currentTimeMillis()
                            lastSyncedSignature = guestSig
                            lastSyncedAtMs = nowMs
                            safeStorage.setItem(KEY_SYNCED_SIG, guestSig)
                            safeStorage.setItem(KEY_SYNCED_AT, nowMs.toString())
                        }
                    }
                }
            }
        }

        private fun dispatchTransitionToGuestBackend(
            token: String,
            previousUserId: String,
            deviceId: String
        ): Boolean {
            return try {
                val payload = JSONObject().apply {
                    put("token", token)
                    put("userId", previousUserId)
                    put("deviceId", deviceId)
                    put("platform", "android_user")
                }
                val httpClient = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val requestBody = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder()
                    .url(TRANSITION_GUEST_API_URL)
                    .post(requestBody)
                    .addHeader("Accept", "application/json")
                    .addHeader("User-Agent", "MovizNow-Android/1.0")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) return false
                    val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
                    bodyJson?.optBoolean("registrySaved", false) == true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Transition-to-guest API warning: ${e.message}")
                false
            }
        }

        private suspend fun cleanupUserAndroidSlotOnSignOut(
            context: Context,
            previousUserId: String,
            token: String
        ) {
            try {
                val firestore = getFirestore(context)
                val fcmCollection = firestore.collection(COLLECTION_FCM_TOKENS)
                val nowUtc = ChunkMetaUtils.getUtcVersion()
                var docIdx = 1
                while (docIdx <= 10) {
                    val docId = if (docIdx == 1) DOCUMENT_REGISTRY else "registry_$docIdx"
                    val snap = fcmCollection.document(docId).get().await()
                    if (!snap.exists()) break
                    val tokensMap = (snap.get("tokens") as? Map<*, *>) ?: emptyMap<Any, Any>()
                    val entry = tokensMap[previousUserId] as? Map<*, *>
                    if (entry != null) {
                        val aTok = parseDatedSlotToken(entry["a"])?.second
                        if (aTok == token) {
                            val hasOtherSlot = !entry["w"]?.toString()?.trim().isNullOrBlank() ||
                                !entry["ad"]?.toString()?.trim().isNullOrBlank()
                            val docCount = (snap.get("count") as? Number)?.toInt() ?: tokensMap.size
                            if (hasOtherSlot) {
                                snap.reference.set(
                                    mapOf(
                                        "tokens" to mapOf(previousUserId to mapOf("a" to FieldValue.delete())),
                                        "updatedAt" to nowUtc
                                    ),
                                    SetOptions.merge()
                                ).await()
                            } else {
                                snap.reference.set(
                                    mapOf(
                                        "tokens" to mapOf(previousUserId to FieldValue.delete()),
                                        "count" to (docCount - 1).coerceAtLeast(0),
                                        "updatedAt" to nowUtc
                                    ),
                                    SetOptions.merge()
                                ).await()
                            }
                        }
                    }
                    val docCount = (snap.get("count") as? Number)?.toInt() ?: tokensMap.size
                    val hasOverflow = (snap.getBoolean("hasOverflowChunks") == true) || docCount >= OVERFLOW_THRESHOLD
                    if (!hasOverflow) break
                    docIdx++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Sign-out registry cleanup warning: ${e.message}")
            }
        }

        /**
         * Registers or updates the device FCM token in Firestore `fcm_tokens/registry*`:
         * `{ count: <int64>, tokens: { "<uid|guest_did>": { "e": "<email or n>", "a": "yyyy-MM-dd, <token>" } } }`.
         */
        private suspend fun registerTokenInFirestoreLocked(
            context: Context,
            token: String,
            userId: String?,
            userEmail: String?,
            isGuest: Boolean,
            deviceId: String,
            previousToken: String? = null,
            force: Boolean
        ): Boolean {
            val safeStorage = SafeStorage.getInstance(context)
            val resolvedUid = if (!isGuest && !userId.isNullOrBlank()) userId.trim() else "guest"
            val mapKey = buildMapKey(userId, isGuest, deviceId)
            val cleanDid = deviceId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            val guestKey = if (cleanDid.isNotBlank()) "guest_$cleanDid" else ""
            val resolvedEmail = resolveRegistryEmail(userEmail, isGuest)
            val todayDate = getTodayPktDate()
            val datedAndroidToken = "$todayDate, $token"
            val nowUtc = ChunkMetaUtils.getUtcVersion()
            val nowIsoUtc = ChunkMetaUtils.getIsoUtcTimestamp()
            val signature = "$token|$mapKey|$resolvedEmail"
            val nowMs = System.currentTimeMillis()

            // Prevent rapid duplicate writes for the exact same token/user/email within 5s
            if (lastSyncedSignature == signature && (nowMs - lastSyncedAtMs) < RECENT_SYNC_DEDUP_MS) {
                return true
            }

            // Skip redundant startup sync only if already written to fcm_tokens/registry within TTL and not forced
            if (!force) {
                val persistedSig = safeStorage.getItem(KEY_SYNCED_SIG)
                val persistedAt = safeStorage.getItem(KEY_SYNCED_AT)?.toLongOrNull() ?: 0L
                if (persistedSig == signature && (nowMs - persistedAt) < CACHE_SYNC_TTL_MS) {
                    lastSyncedSignature = signature
                    lastSyncedAtMs = persistedAt
                    return true
                }
            }

            val firestore = try {
                getFirestore(context)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Firestore instance: ${e.message}")
                return false
            }

            val fcmCollection = firestore.collection(COLLECTION_FCM_TOKENS)
            val primaryRef = fcmCollection.document(DOCUMENT_REGISTRY)
            val registryPath = "$COLLECTION_FCM_TOKENS/$DOCUMENT_REGISTRY"

            val baseEntryMap = mutableMapOf<String, Any>(
                "e" to resolvedEmail,
                "a" to datedAndroidToken,
                "u" to FieldValue.delete(),
                "d" to FieldValue.delete(),
                "did" to FieldValue.delete(),
                "p" to FieldValue.delete(),
                "deviceInfo" to FieldValue.delete(),
                "platform" to FieldValue.delete()
            )

            var registryWriteSucceeded = false
            var rescuedW: String? = null
            var rescuedAd: String? = null
            var shouldDeleteW = false
            try {
                val regDocs = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
                val firstSnap = primaryRef.get().await()
                if (firstSnap.exists()) {
                    regDocs.add(firstSnap)
                    var checkSnap = firstSnap
                    var overflowIdx = 2
                    while (overflowIdx <= 10) {
                        val tSize = (checkSnap.get("tokens") as? Map<*, *>)?.size ?: 0
                        val c = (checkSnap.get("count") as? Number)?.toInt() ?: tSize
                        val hasOverflow = (checkSnap.getBoolean("hasOverflowChunks") == true) || c >= OVERFLOW_THRESHOLD
                        if (!hasOverflow) break
                        val nextSnap = fcmCollection.document("registry_$overflowIdx").get().await()
                        if (!nextSnap.exists()) break
                        regDocs.add(nextSnap)
                        checkSnap = nextSnap
                        overflowIdx++
                    }
                }

                var targetRef = primaryRef
                var hadMapKeyInTarget = false
                var targetAlreadyUpToDate = false
                var anyDocMutated = false
                val isMatchingAndroidToken: (String?) -> Boolean = { rawSlot ->
                    val tok = parseDatedSlotToken(rawSlot)?.second.orEmpty()
                    tok.isNotBlank() && (tok == token || (!previousToken.isNullOrBlank() && tok == previousToken))
                }
                val updatedCounts = mutableMapOf<String, Int>()
                val cleanupPayloads = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()

                for (regDoc in regDocs) {
                    val existingTokens = (regDoc.get("tokens") as? Map<*, *>) ?: emptyMap<Any, Any>()
                    val docCount = (regDoc.get("count") as? Number)?.toInt() ?: existingTokens.size
                    val deletes = mutableMapOf<String, Any>()
                    var deletedInDoc = 0

                    if (existingTokens.containsKey(mapKey)) {
                        val curEntry = existingTokens[mapKey] as? Map<*, *>
                        val curWRaw = curEntry?.get("w")?.toString()?.trim()?.takeIf { it.isNotBlank() }
                        if (curWRaw != null) {
                            if (isMatchingAndroidToken(curWRaw)) {
                                shouldDeleteW = true
                            } else if (rescuedW.isNullOrBlank()) {
                                rescuedW = curWRaw
                            }
                        }
                        if (rescuedAd.isNullOrBlank()) {
                            curEntry?.get("ad")?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { rescuedAd = it }
                        }

                        if (!hadMapKeyInTarget) {
                            targetRef = regDoc.reference
                            hadMapKeyInTarget = true

                            val curEmail = curEntry?.get("e")?.toString()?.trim()?.lowercase().orEmpty()
                            val curAParsed = parseDatedSlotToken(curEntry?.get("a"))
                            val hasLegacyMeta = curEntry != null && (
                                curEntry.containsKey("u") ||
                                curEntry.containsKey("d") ||
                                curEntry.containsKey("did") ||
                                curEntry.containsKey("p") ||
                                curEntry.containsKey("deviceInfo") ||
                                curEntry.containsKey("platform")
                            )
                            targetAlreadyUpToDate = !hasLegacyMeta &&
                                !shouldDeleteW &&
                                curEmail == resolvedEmail &&
                                curAParsed?.second == token &&
                                curAParsed.first.isNotBlank()
                        } else {
                            // Duplicate mapKey in a later overflow chunk -> remove duplicate
                            deletes[mapKey] = FieldValue.delete()
                            deletedInDoc++
                        }
                    }

                    for ((k, v) in existingTokens) {
                        val tKey = k?.toString().orEmpty()
                        if (tKey.isBlank() || tKey == mapKey) continue
                        val entry = v as? Map<*, *>

                        val isTokenKeyMatch = tKey == token || (!previousToken.isNullOrBlank() && tKey == previousToken)
                        val isGuestTransitionMatch = !isGuest && guestKey.isNotBlank() && tKey == guestKey
                        val entryUid = entry?.get("u")?.toString()?.trim().orEmpty()
                        val matchesLegacyUser = !isGuest && entryUid == resolvedUid

                        if (isTokenKeyMatch || isGuestTransitionMatch || matchesLegacyUser) {
                            // Rescue any Web or Admin slots before deleting legacy/guest entry
                            val wVal = entry?.get("w")?.toString()?.trim().orEmpty()
                            val adVal = entry?.get("ad")?.toString()?.trim().orEmpty()
                            val p = entry?.get("p")?.toString()?.trim()?.lowercase().orEmpty()
                            val did = entry?.get("did")?.toString()?.trim()?.lowercase().orEmpty()
                            val devInfo = entry?.get("deviceInfo")?.toString()?.trim()?.lowercase().orEmpty()
                            val d = entry?.get("d")?.toString()?.trim()?.takeIf { it.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) } ?: todayDate

                            if (wVal.isNotBlank() && !isMatchingAndroidToken(wVal) && rescuedW.isNullOrBlank()) {
                                rescuedW = wVal
                            }
                            if (adVal.isNotBlank() && rescuedAd.isNullOrBlank()) rescuedAd = adVal
                            if (entry != null && !tKey.startsWith("guest_") && entry.containsKey("u") && tKey != token && tKey != previousToken) {
                                if (p == "android_admin" || did == "android_admin" || devInfo == "android admin") {
                                    if (rescuedAd.isNullOrBlank()) rescuedAd = "$d, $tKey"
                                } else if (p == "web" || (p.isBlank() && !did.startsWith("android") && !devInfo.contains("android"))) {
                                    if (rescuedW.isNullOrBlank()) rescuedW = "$d, $tKey"
                                }
                            }

                            deletes[tKey] = FieldValue.delete()
                            deletedInDoc++
                        } else if (entry != null && !entry.containsKey("u")) {
                            // Case 4: Strip matching token from another user or guest entry's 'a' or 'w' slot
                            val aMatched = isMatchingAndroidToken(entry["a"]?.toString())
                            val wMatched = isMatchingAndroidToken(entry["w"]?.toString())
                            if (aMatched || wMatched) {
                                val hasRemainingA = !aMatched && !entry["a"]?.toString()?.trim().isNullOrBlank()
                                val hasRemainingW = !wMatched && !entry["w"]?.toString()?.trim().isNullOrBlank()
                                val hasRemainingAd = !entry["ad"]?.toString()?.trim().isNullOrBlank()
                                if (hasRemainingA || hasRemainingW || hasRemainingAd) {
                                    val patchOther = mutableMapOf<String, Any>()
                                    if (aMatched) patchOther["a"] = FieldValue.delete()
                                    if (wMatched) patchOther["w"] = FieldValue.delete()
                                    deletes[tKey] = patchOther
                                } else {
                                    deletes[tKey] = FieldValue.delete()
                                    deletedInDoc++
                                }
                            }
                        }
                    }

                    val remainingCount = (docCount - deletedInDoc).coerceAtLeast(0)
                    updatedCounts[regDoc.reference.id] = remainingCount

                    if (deletes.isNotEmpty() && regDoc.reference.id != targetRef.id) {
                        anyDocMutated = true
                        regDoc.reference.set(
                            mapOf(
                                "tokens" to deletes,
                                "count" to remainingCount,
                                "updatedAt" to nowUtc
                            ),
                            SetOptions.merge()
                        ).await()
                    } else if (deletes.isNotEmpty()) {
                        anyDocMutated = true
                        cleanupPayloads.add(regDoc.reference to deletes)
                    }
                }

                if (hadMapKeyInTarget && targetAlreadyUpToDate && !anyDocMutated && cleanupPayloads.isEmpty()) {
                    registryWriteSucceeded = true
                } else {
                    if (!hadMapKeyInTarget) {
                        val roomDoc = regDocs.firstOrNull { (updatedCounts[it.id] ?: 0) < OVERFLOW_THRESHOLD }
                        if (roomDoc != null) {
                            targetRef = roomDoc.reference
                        } else if (regDocs.isNotEmpty()) {
                            val nextIdx = regDocs.size + 1
                            if (nextIdx <= 10) {
                                val prevDoc = regDocs.last()
                                prevDoc.reference.set(mapOf("hasOverflowChunks" to true), SetOptions.merge()).await()
                                targetRef = fcmCollection.document("registry_$nextIdx")
                            } else {
                                targetRef = regDocs.last().reference
                            }
                        }
                    }

                    val targetEntry = baseEntryMap.toMutableMap()
                    if (shouldDeleteW) {
                        targetEntry["w"] = FieldValue.delete()
                    } else if (!rescuedW.isNullOrBlank()) {
                        targetEntry["w"] = rescuedW!!
                    }
                    if (!rescuedAd.isNullOrBlank()) targetEntry["ad"] = rescuedAd!!

                    val tokensPatch = mutableMapOf<String, Any>(mapKey to targetEntry)
                    for ((ref, deletes) in cleanupPayloads) {
                        if (ref.id == targetRef.id) {
                            tokensPatch.putAll(deletes)
                        } else {
                            val c = updatedCounts[ref.id] ?: 0
                            ref.set(
                                mapOf("tokens" to deletes, "count" to c, "updatedAt" to nowUtc),
                                SetOptions.merge()
                            ).await()
                        }
                    }

                    val targetCountBefore = updatedCounts[targetRef.id] ?: 0
                    val finalTargetCount = if (hadMapKeyInTarget) {
                        maxOf(targetCountBefore, 1)
                    } else {
                        targetCountBefore + 1
                    }

                    targetRef.set(
                        mapOf(
                            "tokens" to tokensPatch,
                            "count" to finalTargetCount,
                            "updatedAt" to nowUtc
                        ),
                        SetOptions.merge()
                    ).await()
                    registryWriteSucceeded = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (txError: Exception) {
                logFirestoreError(txError, "write", registryPath)
                // Offline-safe direct merge fallback
                try {
                    val fallbackEntry = baseEntryMap.toMutableMap()
                    if (shouldDeleteW) {
                        fallbackEntry["w"] = FieldValue.delete()
                    } else if (!rescuedW.isNullOrBlank()) {
                        fallbackEntry["w"] = rescuedW!!
                    }
                    if (!rescuedAd.isNullOrBlank()) fallbackEntry["ad"] = rescuedAd!!

                    val fallbackTokensPatch = mutableMapOf<String, Any>(
                        mapKey to fallbackEntry,
                        token to FieldValue.delete()
                    )
                    if (!previousToken.isNullOrBlank() && previousToken != token) {
                        fallbackTokensPatch[previousToken] = FieldValue.delete()
                    }
                    if (!isGuest && guestKey.isNotBlank()) {
                        fallbackTokensPatch[guestKey] = FieldValue.delete()
                    }
                    primaryRef.set(
                        mapOf(
                            "tokens" to fallbackTokensPatch,
                            "updatedAt" to nowUtc
                        ),
                        SetOptions.merge()
                    ).await()
                    registryWriteSucceeded = true
                } catch (fallbackError: CancellationException) {
                    throw fallbackError
                } catch (fallbackError: Exception) {
                    logFirestoreError(fallbackError, "write", registryPath)
                }
            }

            // Keep users/{uid} platform flag without storing FCM tokens in user data
            val authUser = try {
                FirebaseAuth.getInstance().currentUser
            } catch (_: Exception) {
                null
            }
            if (!isGuest && authUser != null && authUser.uid == resolvedUid &&
                safeStorage.getItem("android_flag_synced_${authUser.uid}") != "true"
            ) {
                val userPath = "users/${authUser.uid}"
                try {
                    firestore.collection("users")
                        .document(authUser.uid)
                        .set(
                            mapOf(
                                "android" to true,
                                "updatedAt" to nowIsoUtc
                            ),
                            SetOptions.merge()
                        )
                        .await()
                    safeStorage.setItem("android_flag_synced_${authUser.uid}", "true")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logFirestoreError(e, "update", userPath)
                }
            }

            if (registryWriteSucceeded) {
                lastSyncedSignature = signature
                lastSyncedAtMs = nowMs
                lastSessionVerifiedSignature = signature
                lastSessionVerifiedAtMs = nowMs
                safeStorage.setItem(KEY_SYNCED_SIG, signature)
                safeStorage.setItem(KEY_SYNCED_AT, nowMs.toString())
                safeStorage.setItem(KEY_LAST_SENT_TOKEN, token)
                Log.d(
                    TAG,
                    "Saved FCM token in Firestore $registryPath (key=$mapKey, e=$resolvedEmail, a=$datedAndroidToken)"
                )
            }
            return registryWriteSucceeded
        }

        private fun logFirestoreError(exception: Throwable, operationType: String, path: String) {
            val causes = generateSequence(exception) { it.cause }
            val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
                ?: causes.firstOrNull { it !is CancellationException }
                ?: exception

            val currentUser = try {
                FirebaseAuth.getInstance().currentUser
            } catch (_: Exception) {
                null
            }
            val providerInfoList = currentUser?.providerData?.map { provider ->
                JSONObject().apply {
                    put("providerId", provider.providerId)
                    put("email", provider.email)
                }
            } ?: emptyList()

            val authInfoJson = JSONObject().apply {
                put("userId", currentUser?.uid)
                put("email", currentUser?.email)
                put("emailVerified", currentUser?.isEmailVerified)
                put("tenantId", currentUser?.tenantId)
                put("providerInfo", JSONArray(providerInfoList))
            }

            val errorInfoJson = JSONObject().apply {
                put("error", rootError.message ?: rootError.toString())
                put("operationType", operationType)
                put("path", path)
                put("authInfo", authInfoJson)
            }
            Log.e("FirestoreError", "Firestore Error: $errorInfoJson")
        }

        private fun dispatchTokenToBackend(
            token: String,
            userId: String?,
            email: String?,
            isGuest: Boolean,
            deviceId: String,
            previousToken: String? = null,
            forceVerify: Boolean = false
        ): Boolean {
            return try {
                val payload = JSONObject().apply {
                    put("token", token)
                    put("userId", if (!isGuest && !userId.isNullOrBlank()) userId.trim() else "guest")
                    put("email", email ?: "")
                    put("isGuest", isGuest)
                    put("deviceId", deviceId)
                    put("platform", "android_user")
                    put("forceVerify", forceVerify)
                    if (!previousToken.isNullOrBlank() && previousToken != token) {
                        put("previousToken", previousToken)
                    }
                }

                val httpClient = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()

                val requestBody = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder()
                    .url(SUBSCRIBE_API_URL)
                    .post(requestBody)
                    .addHeader("Accept", "application/json")
                    .addHeader("User-Agent", "MovizNow-Android/1.0")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    Log.d(TAG, "Backend token sync HTTP ${response.code}: $bodyStr")
                    if (!response.isSuccessful) return false
                    val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
                    bodyJson?.optBoolean("registrySaved", false) == true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error syncing FCM token with backend: ${e.message}")
                false
            }
        }

        fun showAuthRequiredNotification(context: Context, message: String) {
            try {
                val appCtx = context.applicationContext
                ensureNotificationChannel(appCtx)
                val loginIntent = Intent(appCtx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                    data = android.net.Uri.parse("moviznow://login")
                }
                val pendingIntent = PendingIntent.getActivity(
                    appCtx,
                    41099,
                    loginIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification_logo)
                    .setColor(ContextCompat.getColor(appCtx, R.color.brand_emerald))
                    .setContentTitle("Sign in required")
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setContentIntent(pendingIntent)
                    .build()
                val notificationManager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.notify(41099, notification)
            } catch (_: Exception) {
            }
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM Token refreshed: $token")
        syncFcmTokenWithBackend(applicationContext, forceFirestoreSync = true)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "FCM message received from: ${remoteMessage.from}, dataKeys=${remoteMessage.data.keys}")

        val dataMap = remoteMessage.data.toMutableMap()

        // Merge fcmOptions/notification link or clickAction when data doesn't explicitly supply one
        remoteMessage.notification?.link?.toString()?.takeIf { it.isNotBlank() }?.let { linkStr ->
            dataMap.putIfAbsent("link", linkStr)
        }
        remoteMessage.notification?.clickAction?.takeIf { it.isNotBlank() }?.let { actionStr ->
            dataMap.putIfAbsent("click_action", actionStr)
        }

        val rawTitle = remoteMessage.notification?.title?.takeIf { it.isNotBlank() }
            ?: dataMap["title"]?.takeIf { it.isNotBlank() }
        val rawBody = remoteMessage.notification?.body?.takeIf { it.isNotBlank() }
            ?: dataMap["body"]?.takeIf { it.isNotBlank() }
            ?: dataMap["message"]?.takeIf { it.isNotBlank() }

        val title = rawTitle ?: "MovizNow"
        val body = rawBody ?: "Tap to open on MovizNow!"

        val rawPosterUrl = listOf(
            dataMap["posterUrl"],
            dataMap["imageUrl"],
            dataMap["image"],
            dataMap["poster"],
            remoteMessage.notification?.imageUrl?.toString()
        ).firstOrNull { !it.isNullOrBlank() }?.trim()
        val posterUrl = PosterUrlUtils.resolvePosterUrl(rawPosterUrl, dataMap["contentId"]).takeIf { it.isNotBlank() }

        val destination = DeepLinkManager.resolveDestinationFromDataMap(dataMap)
        val canonicalUri = DeepLinkManager.toCanonicalUri(destination)

        val msgTypeLower = dataMap["type"]?.trim()?.lowercase().orEmpty()
        val isOrderAlertMsg = msgTypeLower == "new_order"
        var shouldDisplayToUser = true
        val parsedTargetIds = dataMap["targetUserIds"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?: emptyList()
        val singleTargetUid = dataMap["targetUserId"]?.trim()?.takeIf { it.isNotBlank() }
        val resolvedAudience = dataMap["targetAudience"]?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: if (singleTargetUid != null || parsedTargetIds.isNotEmpty()) "specific" else "all"

        if (!isOrderAlertMsg) {
            val activeUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: SafeStorage.getInstance(applicationContext).getCachedProfile()?.uid
                    ?.takeIf { it.isNotBlank() && it != "guest" && it != "anonymous" }
            val hasExplicitTargets = singleTargetUid != null || parsedTargetIds.isNotEmpty()
            if (resolvedAudience == "registered" && activeUid.isNullOrBlank()) {
                shouldDisplayToUser = false
            } else if (resolvedAudience == "guests" && !activeUid.isNullOrBlank()) {
                shouldDisplayToUser = false
            } else if (resolvedAudience == "specific" || hasExplicitTargets) {
                if (activeUid.isNullOrBlank() || !hasExplicitTargets) {
                    shouldDisplayToUser = false
                } else {
                    shouldDisplayToUser = (singleTargetUid == activeUid || parsedTargetIds.contains(activeUid))
                }
            }
        }

        if (!shouldDisplayToUser) {
            Log.d(TAG, "Ignoring FCM message due to audience/target UID mismatch for type=$msgTypeLower")
            return
        }

        // Persist received FCM notification locally on device (never stored in Firestore)
        if (!rawTitle.isNullOrBlank() || !rawBody.isNullOrBlank()) {
            val notifId = listOf(
                dataMap["id"],
                dataMap["notifId"],
                dataMap["notificationId"],
                remoteMessage.messageId
            ).firstOrNull { !it.isNullOrBlank() }?.trim() ?: "fcm_${System.currentTimeMillis()}"

            val resolvedButtonUrl = listOf(
                dataMap["buttonUrl"],
                dataMap["reviewPath"],
                dataMap["url"],
                dataMap["link"],
                dataMap["click_action"]
            ).firstOrNull { !it.isNullOrBlank() }?.trim() ?: canonicalUri?.toString()

            val resolvedCreatedAt = dataMap["createdAt"]?.takeIf { it.isNotBlank() }
                ?: ChunkMetaUtils.getIsoUtcTimestamp()

            val localNotif = com.moviznow.app.data.model.InAppNotification(
                id = notifId,
                title = rawTitle ?: "MovizNow",
                body = rawBody.orEmpty(),
                type = dataMap["contentType"]?.takeIf { it.isNotBlank() }
                    ?: dataMap["type"]?.takeIf { it.isNotBlank() }
                    ?: "general",
                contentId = dataMap["contentId"]?.takeIf { it.isNotBlank() },
                posterUrl = posterUrl,
                buttonUrl = resolvedButtonUrl,
                buttonLabel = dataMap["buttonLabel"]?.takeIf { it.isNotBlank() },
                targetAudience = resolvedAudience,
                targetUserId = singleTargetUid,
                targetUserIds = parsedTargetIds,
                createdAt = resolvedCreatedAt
            )
            SafeStorage.getInstance(applicationContext).addReceivedNotification(localNotif)
            (applicationContext as? com.moviznow.app.MovizNowApp)?.firestoreRepository?.appendReceivedNotification(localNotif)
        }

        val scopes = resolveRefreshScopesFromFcm(dataMap, title, body)
        SafeStorage.getInstance(applicationContext).markFcmDirty(scopes)

        val posterBitmap = if (!posterUrl.isNullOrBlank()) {
            fetchPosterBitmapSafely(posterUrl)
        } else {
            null
        }

        showNotification(
            title = title,
            messageBody = body,
            dataMap = dataMap,
            destination = destination,
            canonicalUri = canonicalUri,
            posterBitmap = posterBitmap
        )

        // Synchronously wait up to 10s within FCM's background wake window so Firestore & catalog refresh complete even if app is backgrounded/closed
        var refreshSucceeded = false
        try {
            refreshSucceeded = runBlocking {
                withTimeoutOrNull(10_000L) {
                    com.moviznow.app.data.updater.RefreshAppDataManager.executeFcmImmediateRefresh(
                        context = applicationContext,
                        scopes = scopes,
                        triggerRetryOnFailure = true
                    )
                } == true
            }
        } catch (e: Exception) {
            Log.w(TAG, "FCM immediate refresh deferred to retry: ${e.message}")
        }

        val authMsg = com.moviznow.app.data.updater.RefreshAppDataManager.authRequiredPrompt.value
        if (authMsg != null) {
            showAuthRequiredNotification(applicationContext, authMsg)
        } else if (!refreshSucceeded) {
            com.moviznow.app.data.updater.RefreshAppDataManager.scheduleBackgroundRetry(applicationContext)
        }
    }

    private fun resolveRefreshScopesFromFcm(
        dataMap: Map<String, String>,
        title: String,
        body: String
    ): Set<String> {
        val scopes = mutableSetOf("notifications")
        val rawSyncScope = dataMap["syncScope"].orEmpty()
        rawSyncScope.split(",").forEach { part ->
            val clean = part.trim().lowercase()
            if (clean == "profile" || clean == "notifications" || clean == "catalog") {
                scopes.add(clean)
            }
        }

        val msgType = dataMap["type"]?.trim()?.lowercase().orEmpty()
        val isProfileType = msgType in setOf(
            "membership_update",
            "membership_expiry",
            "membership",
            "order_approved",
            "order_declined",
            "order_updated",
            "order_status",
            "order_created",
            "account_updated",
            "user_updated",
            "plan_updated",
            "subscription_updated",
            "vip_activated",
            "trial_activated",
            "renewal",
            "payment_approved",
            "payment_declined",
            "assigned_content_updated",
            "assigned_content",
            "content_assigned"
        )
        val hasOrderSignal = msgType != "new_order" && (
            !dataMap["orderId"].isNullOrBlank() ||
            !dataMap["orderStatus"].isNullOrBlank() ||
            !dataMap["newExpiryDate"].isNullOrBlank() ||
            !dataMap["assignedContentIds"].isNullOrBlank()
        )
        val combinedText = "$title $body".lowercase()
        val looksLikeProfilePush = combinedText.contains("membership") ||
            combinedText.contains("order") ||
            combinedText.contains("approved") ||
            combinedText.contains("declined") ||
            combinedText.contains("expired") ||
            combinedText.contains("extended") ||
            combinedText.contains("subscription") ||
            combinedText.contains("trial") ||
            combinedText.contains("vip") ||
            combinedText.contains("payment") ||
            combinedText.contains("assigned")

        if (isProfileType || hasOrderSignal || looksLikeProfilePush) {
            scopes.add("profile")
        }

        val isCatalogType = msgType in setOf(
            "movie",
            "series",
            "collection",
            "content",
            "new_content",
            "assigned_content_updated",
            "assigned_content",
            "content_assigned"
        ) ||
            !dataMap["contentId"].isNullOrBlank() ||
            !dataMap["assignedContentIds"].isNullOrBlank()
        if (isCatalogType) {
            scopes.add("catalog")
        }

        return scopes
    }

    private fun showNotification(
        title: String,
        messageBody: String,
        dataMap: Map<String, String>,
        destination: DeepLinkDestination,
        canonicalUri: android.net.Uri?,
        posterBitmap: Bitmap?
    ) {
        ensureNotificationChannel(this)

        val notificationId = notificationIdSeq.incrementAndGet() and 0x7FFFFFFF

        val orderId = dataMap["orderId"].orEmpty().trim()
        val userId = dataMap["userId"].orEmpty().trim()
        val msgType = dataMap["type"].orEmpty().trim().lowercase()
        val isOrderAlert = msgType == "new_order"
        val targetChannelId = resolveTargetChannelId(msgType, dataMap, destination)
        if (!isAndroidChannelEnabled(this, targetChannelId)) {
            Log.d(TAG, "Android channel $targetChannelId disabled by user; skipping notification display")
            return
        }

        fun buildAdminOrderActionPendingIntent(action: String, requestCode: Int): PendingIntent {
            val appUrl = when (action) {
                "approve" -> dataMap["adminAppApproveUrl"]
                "decline" -> dataMap["adminAppDeclineUrl"]
                else -> dataMap["adminAppReviewUrl"]
            }?.takeIf { it.isNotBlank() } ?: run {
                val b = android.net.Uri.Builder()
                    .scheme("moviznowadmin")
                    .authority("orders")
                    .appendQueryParameter("action", action)
                    .appendQueryParameter("orderId", orderId)
                if (userId.isNotBlank()) b.appendQueryParameter("userId", userId)
                b.build().toString()
            }

            val webUrl = com.moviznow.app.util.MovizNowDomains.normalizeReviewWebUrl(
                when (action) {
                    "approve" -> dataMap["approveUrl"]
                    "decline" -> dataMap["declineUrl"]
                    else -> dataMap["reviewUrl"]
                }?.takeIf { it.isNotBlank() } ?: run {
                    val b = android.net.Uri.Builder()
                        .scheme("https")
                        .authority(com.moviznow.app.util.MovizNowDomains.host)
                        .appendPath("admin")
                        .appendPath("orders")
                        .appendQueryParameter("action", action)
                        .appendQueryParameter("orderId", orderId)
                    if (userId.isNotBlank()) b.appendQueryParameter("userId", userId)
                    b.build().toString()
                }
            )

            val appIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(appUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val chosenIntent = if (appIntent.resolveActivity(packageManager) != null) {
                appIntent
            } else {
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(webUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }

            return PendingIntent.getActivity(
                this,
                requestCode,
                chosenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildOrderQuickActionBroadcastIntent(action: String, requestCode: Int): PendingIntent {
            val actionToken = if (action == "approve") {
                dataMap["approveToken"].orEmpty()
            } else {
                dataMap["declineToken"].orEmpty()
            }
            val intent = Intent(this, UserNotificationActionReceiver::class.java).apply {
                this.action = UserNotificationActionReceiver.ACTION_ORDER_QUICK_ACTION
                putExtra(UserNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(UserNotificationActionReceiver.EXTRA_ORDER_ID, orderId)
                if (userId.isNotBlank()) putExtra(UserNotificationActionReceiver.EXTRA_USER_ID, userId)
                putExtra(UserNotificationActionReceiver.EXTRA_ORDER_ACTION, action)
                if (actionToken.isNotBlank()) putExtra(UserNotificationActionReceiver.EXTRA_ORDER_TOKEN, actionToken)
                putExtra(UserNotificationActionReceiver.EXTRA_ORDER_TITLE, title)
                dataMap["adminAppReviewUrl"]?.let {
                    putExtra(UserNotificationActionReceiver.EXTRA_ADMIN_APP_REVIEW_URL, it)
                }
                dataMap["reviewUrl"]?.let {
                    putExtra(UserNotificationActionReceiver.EXTRA_WEB_REVIEW_URL, it)
                }
            }
            return PendingIntent.getBroadcast(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildDismissBroadcastIntent(requestCode: Int): PendingIntent {
            val intent = Intent(this, UserNotificationActionReceiver::class.java).apply {
                this.action = UserNotificationActionReceiver.ACTION_DISMISS_NOTIFICATION
                putExtra(UserNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getBroadcast(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildWatchLaterBroadcastIntent(
            contentId: String,
            assignedContentIds: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(this, UserNotificationActionReceiver::class.java).apply {
                this.action = UserNotificationActionReceiver.ACTION_WATCH_LATER
                putExtra(UserNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
                if (contentId.isNotBlank()) putExtra(UserNotificationActionReceiver.EXTRA_CONTENT_ID, contentId)
                if (assignedContentIds.isNotBlank()) {
                    putExtra(UserNotificationActionReceiver.EXTRA_ASSIGNED_CONTENT_IDS, assignedContentIds)
                }
                putExtra(UserNotificationActionReceiver.EXTRA_CONTENT_TITLE, title)
            }
            return PendingIntent.getBroadcast(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildMainActivityIntent(overrideUri: android.net.Uri? = null): Intent {
            return Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val uriToUse = overrideUri ?: canonicalUri
                if (uriToUse != null) {
                    data = uriToUse
                }
                // Copy all FCM data keys so MainActivity can inspect extras directly as a backup
                dataMap.forEach { (key, value) ->
                    if (value.isNotBlank()) {
                        putExtra(key, value)
                    }
                }
                if (destination is DeepLinkDestination.Content) {
                    putExtra("content_id", destination.id)
                }
            }
        }

        val pendingIntent = if (isOrderAlert && orderId.isNotBlank()) {
            buildAdminOrderActionPendingIntent("review", notificationId * 10)
        } else {
            PendingIntent.getActivity(
                this,
                notificationId,
                buildMainActivityIntent(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val builder = NotificationCompat.Builder(this, targetChannelId)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setColor(ContextCompat.getColor(this, R.color.brand_emerald))
            .setContentTitle(title)
            .setContentText(messageBody)
            .setAutoCancel(true)
            .setSound(defaultSoundUri)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)

        fun formatActionLabel(emoji: String, rawLabel: String?, fallbackText: String): String {
            val clean = rawLabel?.trim()?.takeIf { it.isNotBlank() } ?: return "$emoji $fallbackText"
            val firstCp = clean.codePointAt(0)
            return if (!Character.isLetterOrDigit(firstCp)) clean else "$emoji $clean"
        }

        if (isOrderAlert && orderId.isNotBlank()) {
            builder
                .addAction(0, "✓ Approve", buildOrderQuickActionBroadcastIntent("approve", notificationId * 10 + 1))
                .addAction(0, "✕ Decline", buildOrderQuickActionBroadcastIntent("decline", notificationId * 10 + 2))
                .addAction(0, "👁 Review", buildAdminOrderActionPendingIntent("review", notificationId * 10 + 3))
        } else {
            val contentIdFromPayload = dataMap["contentId"]?.trim().orEmpty().ifBlank {
                if (destination is DeepLinkDestination.Content) destination.id else ""
            }
            val assignedIdsRaw = dataMap["assignedContentIds"]?.trim().orEmpty()
            val customLabel = dataMap["buttonLabel"]?.trim()?.takeIf { it.isNotBlank() }

            val isContentNotification = msgType in setOf(
                "movie", "series", "collection", "content", "new_content",
                "assigned_content_updated", "assigned_content", "content_assigned"
            ) || contentIdFromPayload.isNotBlank() || assignedIdsRaw.isNotBlank()

            val isMembershipExpiry = msgType == "membership_expiry" || msgType == "membership"
            val isOrderStatusOrUpdate = msgType in setOf("order_approved", "order_declined", "membership_update")

            val dismissPi = buildDismissBroadcastIntent(notificationId * 10 + 7)

            when {
                isContentNotification -> {
                    val primaryLabel = formatActionLabel("▶", customLabel, "Watch Now")
                    builder.addAction(0, primaryLabel, pendingIntent)
                    if (contentIdFromPayload.isNotBlank() || assignedIdsRaw.isNotBlank()) {
                        val watchLaterPi = buildWatchLaterBroadcastIntent(
                            contentId = contentIdFromPayload,
                            assignedContentIds = assignedIdsRaw,
                            requestCode = notificationId * 10 + 6
                        )
                        builder.addAction(0, "➕ Watch Later", watchLaterPi)
                    }
                    builder.addAction(0, "✕ Dismiss", dismissPi)
                }

                isMembershipExpiry -> {
                    val renewPi = if (canonicalUri != null) {
                        pendingIntent
                    } else {
                        PendingIntent.getActivity(
                            this,
                            notificationId * 10 + 8,
                            buildMainActivityIntent(android.net.Uri.parse("moviznow://membership")),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    }
                    builder
                        .addAction(0, formatActionLabel("⭐", customLabel, "Renew Plan"), renewPi)
                        .addAction(0, "✕ Dismiss", dismissPi)
                }

                isOrderStatusOrUpdate -> {
                    val primaryLabel = if (msgType == "order_declined") {
                        formatActionLabel("↻", customLabel, "View Plans")
                    } else {
                        formatActionLabel("▶", customLabel, "Start Watching")
                    }
                    builder
                        .addAction(0, primaryLabel, pendingIntent)
                        .addAction(0, "✕ Dismiss", dismissPi)
                }

                else -> {
                    val openLabel = formatActionLabel("🔗", customLabel, "Open")
                    builder
                        .addAction(0, openLabel, pendingIntent)
                        .addAction(0, "✕ Dismiss", dismissPi)
                }
            }
        }

        if (posterBitmap != null) {
            builder.setLargeIcon(posterBitmap)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(posterBitmap)
                        .bigLargeIcon(null as Bitmap?)
                        .setBigContentTitle(title)
                        .setSummaryText(messageBody)
                )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(messageBody))
        }

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(notificationId, builder.build())
    }

    private fun fetchPosterBitmapSafely(url: String): Bitmap? {
        return try {
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                return null
            }
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "MovizNow-Android/1.0")
                .build()

            imageClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null

                // Measure bounds first to downsample oversized posters under Notification binder limits
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

                var sampleSize = 1
                val maxDim = 900
                while ((bounds.outWidth / sampleSize) > maxDim || (bounds.outHeight / sampleSize) > maxDim) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load notification poster image: ${e.message}")
            null
        }
    }
}
