package com.moviznow.app.data.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.MainActivity
import com.moviznow.app.R
import com.moviznow.app.data.util.SafeStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class UserNotificationActionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "UserNotifActionRcv"
        const val ACTION_DISMISS_NOTIFICATION = "com.moviznow.app.ACTION_DISMISS_NOTIFICATION"
        const val ACTION_WATCH_LATER = "com.moviznow.app.ACTION_WATCH_LATER"
        const val ACTION_UNDO_WATCH_LATER = "com.moviznow.app.ACTION_UNDO_WATCH_LATER"
        const val ACTION_LOCAL_WATCH_LATER_CHANGED = "com.moviznow.app.ACTION_LOCAL_WATCH_LATER_CHANGED"
        const val ACTION_ORDER_QUICK_ACTION = "com.moviznow.app.ACTION_ORDER_QUICK_ACTION"

        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_CONTENT_ID = "extra_content_id"
        const val EXTRA_ASSIGNED_CONTENT_IDS = "extra_assigned_content_ids"
        const val EXTRA_CONTENT_TITLE = "extra_content_title"
        const val EXTRA_ORDER_ID = "extra_order_id"
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_ORDER_ACTION = "extra_order_action"
        const val EXTRA_ORDER_TOKEN = "extra_order_token"
        const val EXTRA_ORDER_TITLE = "extra_order_title"
        const val EXTRA_ADMIN_APP_REVIEW_URL = "extra_admin_app_review_url"
        const val EXTRA_WEB_REVIEW_URL = "extra_web_review_url"

        private val API_QUICK_ORDER_URL: String
            get() = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/orders/quick-action")
        private const val MOVIZNOW_PREFS_NAME = "moviznow_prefs"

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .build()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val manager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ACTION_DISMISS_NOTIFICATION -> {
                if (notificationId > 0) {
                    manager.cancel(notificationId)
                }
            }

            ACTION_WATCH_LATER -> handleWatchLaterAction(appCtx, intent, manager, notificationId, isUndo = false)

            ACTION_UNDO_WATCH_LATER -> handleWatchLaterAction(appCtx, intent, manager, notificationId, isUndo = true)

            ACTION_ORDER_QUICK_ACTION -> handleOrderQuickAction(appCtx, intent, manager, notificationId)
        }
    }

    private fun handleWatchLaterAction(
        appCtx: Context,
        intent: Intent,
        manager: NotificationManager,
        notificationId: Int,
        isUndo: Boolean
    ) {
        val contentId = intent.getStringExtra(EXTRA_CONTENT_ID).orEmpty().trim()
        val assignedRaw = intent.getStringExtra(EXTRA_ASSIGNED_CONTENT_IDS).orEmpty().trim()
        val contentTitle = intent.getStringExtra(EXTRA_CONTENT_TITLE).orEmpty().trim()

        val targetIds = linkedSetOf<String>()
        if (contentId.isNotBlank()) targetIds.add(contentId)
        assignedRaw.split(",")
            .map { it.split(":")[0].trim() }
            .filter { it.isNotBlank() }
            .forEach { targetIds.add(it) }

        if (targetIds.isEmpty()) {
            if (notificationId > 0) manager.cancel(notificationId)
            return
        }

        val resolvedNotifId = if (notificationId > 0) notificationId else (targetIds.first().hashCode() and 0x7FFFFFFF)
        MovizFirebaseMessagingService.ensureNotificationChannel(appCtx)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Local-only update (zero direct Firestore writes — waits for normal app sync)
                val prefs = appCtx.getSharedPreferences(MOVIZNOW_PREFS_NAME, Context.MODE_PRIVATE)
                val existingSet = (prefs.getStringSet("watch_later", emptySet()) ?: emptySet()).toMutableSet()
                if (isUndo) {
                    existingSet.removeAll(targetIds)
                } else {
                    existingSet.addAll(targetIds)
                }
                prefs.edit().putStringSet("watch_later", existingSet).apply()

                val safeStorage = SafeStorage.getInstance(appCtx)
                val cached = safeStorage.getCachedProfile()
                val nextWatchLater = if (isUndo) {
                    val base = (cached?.watchLater ?: existingSet.toList()).filterNot { it in targetIds }
                    base.distinct()
                } else {
                    ((cached?.watchLater ?: emptyList()) + existingSet + targetIds).distinct()
                }

                cached?.let {
                    safeStorage.setCachedProfile(it.copy(watchLater = nextWatchLater))
                }
                // Queues full local Watch Later array + sets needs_user_sync = true so it syncs on next sync cycle
                safeStorage.setPendingWatchLater(nextWatchLater)

                // Notify in-process FirestoreRepository immediately if app is active
                runCatching {
                    appCtx.sendBroadcast(
                        Intent(ACTION_LOCAL_WATCH_LATER_CHANGED).setPackage(appCtx.packageName)
                    )
                }

                val dismissPi = buildDismissPendingIntent(appCtx, resolvedNotifId)

                if (isUndo) {
                    val undoBody = if (contentTitle.isNotBlank()) {
                        "\"$contentTitle\" was removed from your local Watchlist."
                    } else {
                        "Title removed from your local Watchlist."
                    }
                    val builder = NotificationCompat.Builder(appCtx, MovizFirebaseMessagingService.CHANNEL_CONTENT)
                        .setSmallIcon(R.drawable.ic_notification_logo)
                        .setColor(ContextCompat.getColor(appCtx, R.color.brand_emerald))
                        .setContentTitle("↩️ Removed from Watch Later")
                        .setContentText(undoBody)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(undoBody))
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .addAction(0, "✕ Dismiss", dismissPi)

                    try {
                        manager.notify(resolvedNotifId, builder.build())
                    } catch (_: SecurityException) {
                    }
                } else {
                    val watchlistIntent = Intent(appCtx, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = Uri.parse("moviznow://watch-later")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    val openWatchlistPi = PendingIntent.getActivity(
                        appCtx,
                        resolvedNotifId * 10 + 1,
                        watchlistIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val undoIntent = Intent(appCtx, UserNotificationActionReceiver::class.java).apply {
                        action = ACTION_UNDO_WATCH_LATER
                        putExtra(EXTRA_NOTIFICATION_ID, resolvedNotifId)
                        if (contentId.isNotBlank()) putExtra(EXTRA_CONTENT_ID, contentId)
                        if (assignedRaw.isNotBlank()) putExtra(EXTRA_ASSIGNED_CONTENT_IDS, assignedRaw)
                        if (contentTitle.isNotBlank()) putExtra(EXTRA_CONTENT_TITLE, contentTitle)
                    }
                    val undoPi = PendingIntent.getBroadcast(
                        appCtx,
                        resolvedNotifId * 10 + 2,
                        undoIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )

                    val bodyText = if (contentTitle.isNotBlank()) {
                        "\"$contentTitle\" saved locally. Will sync automatically."
                    } else {
                        "Saved locally. Will sync automatically."
                    }

                    val builder = NotificationCompat.Builder(appCtx, MovizFirebaseMessagingService.CHANNEL_CONTENT)
                        .setSmallIcon(R.drawable.ic_notification_logo)
                        .setColor(ContextCompat.getColor(appCtx, R.color.brand_emerald))
                        .setContentTitle("🔖 Saved to Watch Later")
                        .setContentText(bodyText)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setContentIntent(openWatchlistPi)
                        .addAction(0, "↩️ Undo", undoPi)
                        .addAction(0, "🔖 Open Watchlist", openWatchlistPi)
                        .addAction(0, "✕ Dismiss", dismissPi)

                    try {
                        manager.notify(resolvedNotifId, builder.build())
                    } catch (_: SecurityException) {
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleOrderQuickAction(
        appCtx: Context,
        intent: Intent,
        manager: NotificationManager,
        notificationId: Int
    ) {
        val orderId = intent.getStringExtra(EXTRA_ORDER_ID).orEmpty().trim()
        val userId = intent.getStringExtra(EXTRA_USER_ID).orEmpty().trim()
        val action = intent.getStringExtra(EXTRA_ORDER_ACTION).orEmpty().trim().lowercase()
        val actionToken = intent.getStringExtra(EXTRA_ORDER_TOKEN).orEmpty().trim()
        val orderTitle = intent.getStringExtra(EXTRA_ORDER_TITLE).orEmpty().trim()

        if (orderId.isBlank() || (action != "approve" && action != "decline")) {
            return
        }

        val resolvedNotifId = if (notificationId > 0) notificationId else ((orderId.hashCode() and 0x00FFFFFF) + 2000)
        MovizFirebaseMessagingService.ensureNotificationChannel(appCtx)

        try {
            val progressBuilder = NotificationCompat.Builder(appCtx, MovizFirebaseMessagingService.CHANNEL_ORDERS)
                .setSmallIcon(R.drawable.ic_notification_logo)
                .setColor(ContextCompat.getColor(appCtx, R.color.brand_emerald))
                .setContentTitle(orderTitle.ifBlank { "Order #$orderId" })
                .setContentText(if (action == "approve") "Approving order..." else "Declining order...")
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
            manager.notify(resolvedNotifId, progressBuilder.build())
        } catch (_: SecurityException) {
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val idToken = runCatching {
                    FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                }.getOrNull()

                var succeeded = false
                var alreadyProcessed = false
                var errorMessage: String? = null

                try {
                    val payloadJson = JSONObject().apply {
                        put("orderId", orderId)
                        put("action", action)
                        if (userId.isNotBlank()) put("userId", userId)
                        if (actionToken.isNotBlank()) put("token", actionToken)
                    }
                    val reqBuilder = Request.Builder()
                        .url(API_QUICK_ORDER_URL)
                        .post(payloadJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    if (!idToken.isNullOrBlank()) {
                        reqBuilder.header("Authorization", "Bearer $idToken")
                    }
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val rawBody = resp.body?.string().orEmpty()
                        val json = runCatching { JSONObject(rawBody) }.getOrNull()
                        val isSuccessFlag = if (json != null && json.has("success")) {
                            json.optBoolean("success", false)
                        } else {
                            json?.optBoolean("ok", true) == true
                        }
                        if (resp.isSuccessful && isSuccessFlag) {
                            succeeded = true
                            alreadyProcessed = json?.optBoolean("alreadyProcessed", false) == true
                        } else {
                            errorMessage = json?.optString("error")?.takeIf { it.isNotBlank() }
                                ?: "Request failed (${resp.code})"
                        }
                    }
                } catch (e: Exception) {
                    errorMessage = e.message ?: "Network error"
                    Log.w(TAG, "Order quick-action API failed for #$orderId: ${e.message}")
                }

                val reviewPi = buildOrderReviewPendingIntent(appCtx, intent, orderId, userId, resolvedNotifId)
                val dismissPi = buildDismissPendingIntent(appCtx, resolvedNotifId)

                val finalTitle = when {
                    succeeded && action == "approve" ->
                        if (alreadyProcessed) "Order #$orderId Already Approved" else "✅ Order #$orderId Approved"
                    succeeded && action == "decline" ->
                        if (alreadyProcessed) "Order #$orderId Already Declined" else "❌ Order #$orderId Declined"
                    else -> "Order #$orderId Action Failed"
                }
                val finalBody = when {
                    succeeded && action == "approve" -> "Membership/content activated & customer notified."
                    succeeded && action == "decline" -> "Order declined & customer notified."
                    else -> (errorMessage ?: "Tap Review to handle in Admin.")
                }

                val resultBuilder = NotificationCompat.Builder(appCtx, MovizFirebaseMessagingService.CHANNEL_ORDERS)
                    .setSmallIcon(R.drawable.ic_notification_logo)
                    .setColor(ContextCompat.getColor(appCtx, R.color.brand_emerald))
                    .setContentTitle(finalTitle)
                    .setContentText(finalBody)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(finalBody))
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(reviewPi)
                    .addAction(0, "👁 Review", reviewPi)
                    .addAction(0, "✕ Dismiss", dismissPi)

                try {
                    manager.notify(resolvedNotifId, resultBuilder.build())
                } catch (_: SecurityException) {
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun buildOrderReviewPendingIntent(
        context: Context,
        sourceIntent: Intent,
        orderId: String,
        userId: String,
        notificationId: Int
    ): PendingIntent {
        val adminUrl = sourceIntent.getStringExtra(EXTRA_ADMIN_APP_REVIEW_URL)?.takeIf { it.isNotBlank() }
            ?: Uri.Builder()
                .scheme("moviznowadmin")
                .authority("orders")
                .appendQueryParameter("action", "review")
                .appendQueryParameter("orderId", orderId)
                .apply { if (userId.isNotBlank()) appendQueryParameter("userId", userId) }
                .build().toString()

        val webUrl = com.moviznow.app.util.MovizNowDomains.normalizeReviewWebUrl(
            sourceIntent.getStringExtra(EXTRA_WEB_REVIEW_URL)?.takeIf { it.isNotBlank() }
                ?: Uri.Builder()
                    .scheme("https")
                    .authority(com.moviznow.app.util.MovizNowDomains.host)
                    .appendPath("admin")
                    .appendPath("orders")
                    .appendQueryParameter("action", "review")
                    .appendQueryParameter("orderId", orderId)
                    .apply { if (userId.isNotBlank()) appendQueryParameter("userId", userId) }
                    .build().toString()
        )

        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(adminUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val chosen = if (appIntent.resolveActivity(context.packageManager) != null) {
            appIntent
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return PendingIntent.getActivity(
            context,
            notificationId * 10 + 4,
            chosen,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildDismissPendingIntent(context: Context, notificationId: Int): PendingIntent {
        val dismissIntent = Intent(context, UserNotificationActionReceiver::class.java).apply {
            action = ACTION_DISMISS_NOTIFICATION
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
