package com.moviznow.app.data.util

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Lightweight, fault-tolerant wrapper around Firebase Analytics (GA4 Android stream
 * 16290241646 under property app-moviznow / 533252864).
 *
 * Uses the same custom event names as MovizNow Web (`content_click`, `link_click`,
 * `time_spent`, and `screen_view`) while skipping logging for owner accounts.
 */
object AnalyticsHelper {
    @Volatile
    private var analyticsInstance: FirebaseAnalytics? = null

    @Volatile
    private var isOwnerSession: Boolean = false

    @Volatile
    private var lastScreenKey: String = ""

    fun init(context: Context) {
        if (analyticsInstance != null) return
        try {
            analyticsInstance = FirebaseAnalytics.getInstance(context.applicationContext)
        } catch (_: Throwable) {
            // Safe no-op if Firebase Analytics is unavailable in this build environment
        }
    }

    private fun getAnalytics(context: Context): FirebaseAnalytics? {
        if (analyticsInstance == null) {
            init(context)
        }
        return analyticsInstance
    }

    fun setUserContext(context: Context, uid: String?, isGuest: Boolean, isOwner: Boolean) {
        isOwnerSession = isOwner
        try {
            val fa = getAnalytics(context) ?: return
            fa.setUserId(if (!isGuest && !uid.isNullOrBlank()) uid else null)
        } catch (_: Throwable) {
        }
    }

    fun logScreenView(context: Context, screenName: String, contentId: String? = null) {
        if (isOwnerSession) return
        val cleanScreen = screenName.trim().take(100)
        if (cleanScreen.isBlank()) return
        val cleanContentId = contentId?.trim()?.take(100).orEmpty()
        val dedupeKey = "$cleanScreen|$cleanContentId"
        if (dedupeKey == lastScreenKey) return
        lastScreenKey = dedupeKey

        try {
            val fa = getAnalytics(context) ?: return
            val bundle = Bundle().apply {
                putString(FirebaseAnalytics.Param.SCREEN_NAME, cleanScreen)
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, "MainActivity")
                if (cleanContentId.isNotBlank()) {
                    putString("content_id", cleanContentId)
                }
            }
            fa.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle)
        } catch (_: Throwable) {
        }
    }

    fun logContentClick(context: Context, contentId: String, contentTitle: String) {
        if (isOwnerSession) return
        val cleanId = contentId.trim().take(100)
        val cleanTitle = contentTitle.trim().take(100)
        if (cleanId.isBlank() && cleanTitle.isBlank()) return

        try {
            val fa = getAnalytics(context) ?: return
            val bundle = Bundle().apply {
                if (cleanId.isNotBlank()) putString("content_id", cleanId)
                if (cleanTitle.isNotBlank()) putString("content_title", cleanTitle)
            }
            fa.logEvent("content_click", bundle)
        } catch (_: Throwable) {
        }
    }

    fun logLinkClick(
        context: Context,
        contentId: String,
        contentTitle: String,
        linkName: String,
        playerType: String? = null
    ) {
        if (isOwnerSession) return
        val cleanId = contentId.trim().take(100)
        val cleanTitle = contentTitle.trim().take(100)
        val cleanLink = linkName.trim().take(100)
        if (cleanLink.isBlank()) return

        try {
            val fa = getAnalytics(context) ?: return
            val bundle = Bundle().apply {
                if (cleanId.isNotBlank()) putString("content_id", cleanId)
                if (cleanTitle.isNotBlank()) putString("content_title", cleanTitle)
                putString("link_name", cleanLink)
                val cleanPlayer = playerType?.trim()?.take(50).orEmpty()
                if (cleanPlayer.isNotBlank()) {
                    putString("player_type", cleanPlayer)
                }
            }
            fa.logEvent("link_click", bundle)
        } catch (_: Throwable) {
        }
    }

    fun logTimeSpent(context: Context, durationSeconds: Long) {
        if (isOwnerSession || durationSeconds < 60L) return
        val minutes = durationSeconds / 60L
        if (minutes <= 0L) return

        try {
            val fa = getAnalytics(context) ?: return
            val bundle = Bundle().apply {
                putLong("duration_minutes", minutes)
            }
            fa.logEvent("time_spent", bundle)
        } catch (_: Throwable) {
        }
    }
}
