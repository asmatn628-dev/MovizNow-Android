package com.moviznow.app.data.util

import android.content.Context
import android.os.SystemClock

/**
 * Tracks foreground time spent in the Android app locally (in seconds) without
 * triggering extra Firestore reads/writes on background/foreground transitions.
 * Accumulated seconds are flushed into `users/{uid}.android_timeSpent` whenever
 * SyncUserDataManager executes a sync.
 */
object AndroidTimeTracker {
    private val lock = Any()
    private var activeUid: String? = null
    private var sessionStartElapsedMs: Long = 0L

    fun onForegroundStart(context: Context, uid: String?, isEligible: Boolean) {
        if (uid.isNullOrBlank() || !isEligible) {
            onForegroundStop(context)
            return
        }
        synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            if (activeUid == uid && sessionStartElapsedMs > 0L) {
                return
            }
            if (!activeUid.isNullOrBlank() && sessionStartElapsedMs > 0L) {
                flushLocked(context, activeUid!!, now, keepSessionRunning = false)
            }
            activeUid = uid
            sessionStartElapsedMs = now
        }
    }

    fun flushActiveSession(context: Context, uid: String? = null): Long {
        synchronized(lock) {
            val currentUid = activeUid ?: return 0L
            if (!uid.isNullOrBlank() && currentUid != uid) return 0L
            if (sessionStartElapsedMs <= 0L) return 0L
            val now = SystemClock.elapsedRealtime()
            return flushLocked(context, currentUid, now, keepSessionRunning = true)
        }
    }

    fun onForegroundStop(context: Context) {
        synchronized(lock) {
            val currentUid = activeUid
            if (!currentUid.isNullOrBlank() && sessionStartElapsedMs > 0L) {
                val now = SystemClock.elapsedRealtime()
                flushLocked(context, currentUid, now, keepSessionRunning = false)
            }
            activeUid = null
            sessionStartElapsedMs = 0L
        }
    }

    private fun flushLocked(
        context: Context,
        uid: String,
        nowElapsedMs: Long,
        keepSessionRunning: Boolean
    ): Long {
        val elapsedMs = (nowElapsedMs - sessionStartElapsedMs).coerceAtLeast(0L)
        val wholeSeconds = elapsedMs / 1000L
        if (wholeSeconds > 0L) {
            val bounded = wholeSeconds.coerceAtMost(12L * 3600L)
            SafeStorage.getInstance(context).addAccumulatedAndroidTimeSeconds(uid, bounded)
            AnalyticsHelper.logTimeSpent(context, bounded)
        }
        sessionStartElapsedMs = if (keepSessionRunning) {
            val remainderMs = elapsedMs % 1000L
            nowElapsedMs - remainderMs
        } else {
            0L
        }
        return wholeSeconds
    }
}
