package com.moviznow.app.data.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.data.updater.RefreshAppDataManager
import com.moviznow.app.data.util.SafeStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Background JobService that ensures:
 * 1) Auto sync & refresh runs every 10 hours from the last successful sync
 * 2) Failed FCM-triggered or 10-hour refreshes retry automatically with backoff once network/system allows
 * 3) Authentication failures detected in background surface a "Sign in required" notification
 */
class MovizBackgroundSyncJobService : JobService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        private const val TAG = "MovizBgSyncJob"
        const val JOB_ID_PERIODIC_10H_SYNC = 4101
        const val JOB_ID_RETRY_SYNC = 4102
        private const val LEGACY_JOB_ID_DAILY_TARGET = 4103
        const val JOB_ID_10H_TARGET = 4104

        private const val TEN_HOURS_MS = 10 * 60 * 60 * 1000L
        private const val PREFS_NAME = "moviznow_prefs"

        fun schedulePeriodic10HourSync(context: Context) {
            try {
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, MovizBackgroundSyncJobService::class.java)
                val pendingJobs = scheduler.allPendingJobs

                // Cancel any legacy 7 AM daily target job
                if (pendingJobs.any { it.id == LEGACY_JOB_ID_DAILY_TARGET }) {
                    scheduler.cancel(LEGACY_JOB_ID_DAILY_TARGET)
                }

                if (pendingJobs.none { it.id == JOB_ID_PERIODIC_10H_SYNC }) {
                    val periodicJob = JobInfo.Builder(JOB_ID_PERIODIC_10H_SYNC, component)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPeriodic(TEN_HOURS_MS)
                        .setPersisted(true)
                        .setRequiresCharging(false)
                        .build()
                    scheduler.schedule(periodicJob)
                }

                if (pendingJobs.none { it.id == JOB_ID_10H_TARGET }) {
                    val delayMs = computeRemaining10HourDelayMs(appCtx)
                    scheduleNext10HourTarget(appCtx, delayMs)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule periodic 10h background sync: ${e.message}")
            }
        }

        private fun computeRemaining10HourDelayMs(context: Context): Long {
            val app = context.applicationContext as? com.moviznow.app.MovizNowApp
            val uid = app?.firestoreRepository?.currentUserProfile?.value?.uid
                ?: FirebaseAuth.getInstance().currentUser?.uid
                ?: SafeStorage.getInstance(context).getCachedProfile()?.uid
            if (uid.isNullOrBlank()) return TEN_HOURS_MS
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastStr = prefs.getString("last_user_refresh_and_sync_time_$uid", null)
                ?: prefs.getString("last_unified_10h_refresh_sync_time_v2_$uid", null)
            val lastMs = lastStr?.toLongOrNull() ?: 0L
            if (lastMs <= 0L) return 60_000L
            val elapsed = (System.currentTimeMillis() - lastMs).coerceAtLeast(0L)
            return if (elapsed >= TEN_HOURS_MS) 60_000L else (TEN_HOURS_MS - elapsed)
        }

        fun scheduleNext10HourTarget(context: Context, delayMs: Long = TEN_HOURS_MS) {
            try {
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, MovizBackgroundSyncJobService::class.java)
                val safeDelay = delayMs.coerceIn(60_000L, TEN_HOURS_MS)
                val targetJob = JobInfo.Builder(JOB_ID_10H_TARGET, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(safeDelay)
                    .setOverrideDeadline(safeDelay + 30 * 60 * 1000L)
                    .setPersisted(true)
                    .setRequiresCharging(false)
                    .build()
                scheduler.schedule(targetJob)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule 10h target job: ${e.message}")
            }
        }

        fun scheduleRetrySync(context: Context, delayMs: Long = 60_000L) {
            try {
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, MovizBackgroundSyncJobService::class.java)
                val safeDelay = delayMs.coerceAtLeast(15_000L)
                val retryJob = JobInfo.Builder(JOB_ID_RETRY_SYNC, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(safeDelay)
                    .setOverrideDeadline(safeDelay + 10 * 60 * 1000L)
                    .setPersisted(true)
                    .setRequiresCharging(false)
                    .build()
                scheduler.schedule(retryJob)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule retry background sync: ${e.message}")
            }
        }

        fun cancelRetrySync(context: Context) {
            try {
                val scheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                scheduler.cancel(JOB_ID_RETRY_SYNC)
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId ?: JOB_ID_PERIODIC_10H_SYNC
        serviceScope.launch {
            try {
                val appCtx = applicationContext
                val safeStorage = SafeStorage.getInstance(appCtx)
                val app = appCtx as? com.moviznow.app.MovizNowApp
                val uid = app?.firestoreRepository?.currentUserProfile?.value?.uid
                    ?: FirebaseAuth.getInstance().currentUser?.uid
                    ?: safeStorage.getCachedProfile()?.uid

                if (safeStorage.hasFcmRefreshPending()) {
                    RefreshAppDataManager.executeFcmImmediateRefresh(
                        context = appCtx,
                        triggerRetryOnFailure = true
                    )
                }

                if (!uid.isNullOrBlank()) {
                    val profile = safeStorage.getCachedProfile() ?: app?.firestoreRepository?.currentUserProfile?.value
                    val reason = when (jobId) {
                        JOB_ID_RETRY_SYNC -> "retry_sync"
                        JOB_ID_10H_TARGET, JOB_ID_PERIODIC_10H_SYNC -> "app_open"
                        else -> "auto"
                    }
                    RefreshAppDataManager.executeUnifiedRefreshAndSync(
                        context = appCtx,
                        currentUserUid = uid,
                        currentProfile = profile,
                        reason = reason
                    )
                }

                RefreshAppDataManager.authRequiredPrompt.value?.let { authMsg ->
                    MovizFirebaseMessagingService.showAuthRequiredNotification(appCtx, authMsg)
                }

                if (jobId == JOB_ID_10H_TARGET) {
                    scheduleNext10HourTarget(appCtx, computeRemaining10HourDelayMs(appCtx))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Background sync job failed: ${e.message}")
                if (RefreshAppDataManager.authRequiredPrompt.value == null) {
                    RefreshAppDataManager.scheduleBackgroundRetry(applicationContext)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
