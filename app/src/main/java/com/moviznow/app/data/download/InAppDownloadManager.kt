package com.moviznow.app.data.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.moviznow.app.MainActivity
import com.moviznow.app.MovizNowApp
import com.moviznow.app.R
import com.moviznow.app.data.extractor.GofileResolver
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.extractor.StreamExtractor
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.LinkSlotDescriptor
import com.moviznow.app.data.util.LinkSlotScope
import com.moviznow.app.data.util.ZipPackManager
import com.moviznow.app.data.util.ZipVideoEntry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DownloadNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val manager = InAppDownloadManager.getInstance(context)
        when (intent?.action) {
            InAppDownloadManager.ACTION_PAUSE_ALL -> {
                manager.pauseAll()
                return
            }
        }
        val taskId = intent?.getStringExtra(InAppDownloadManager.EXTRA_TASK_ID) ?: return
        when (intent.action) {
            InAppDownloadManager.ACTION_PAUSE -> manager.pauseDownload(taskId)
            InAppDownloadManager.ACTION_RESUME -> manager.resumeDownload(taskId)
            InAppDownloadManager.ACTION_CANCEL -> manager.removeDownload(taskId, deleteFile = true)
        }
    }
}

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

@Serializable
data class DownloadPartRange(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val currentByte: Long
)

@Serializable
data class DownloadTaskItem(
    val id: String,
    val contentId: String = "",
    val contentKey: String = "",
    val title: String,
    val subtitle: String = "",
    val posterUrl: String = "",
    val streamUrl: String,
    val sourceUrl: String = "",
    val fallbackUrls: List<String> = emptyList(),
    val isZipPack: Boolean = false,
    val isMkvPack: Boolean = false,
    val fileName: String,
    val filePath: String,
    val publicMediaUri: String? = null,
    val mimeType: String = "video/mp4",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val supportsRange: Boolean = false,
    val threadCount: Int = 1,
    val parts: List<DownloadPartRange> = emptyList(),
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val slotScope: String = "",
    val slotSeasonNumber: Int? = null,
    val slotEpisodeNumber: Int? = null,
    val slotLinkIndex: Int? = null,
    val slotLinkId: String = "",
    val slotLinkName: String = ""
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true) ||
            ContentFormatters.isImageExtension(fileName)

    val isZip: Boolean
        get() = isZipPack ||
            mimeType.contains("zip", ignoreCase = true) ||
            fileName.endsWith(".zip", ignoreCase = true) ||
            filePath.endsWith(".zip", ignoreCase = true)
}

class InAppDownloadManager private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: InAppDownloadManager? = null

        fun getInstance(context: Context): InAppDownloadManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: InAppDownloadManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        const val ACTION_PAUSE = "com.moviznow.app.download.ACTION_PAUSE"
        const val ACTION_RESUME = "com.moviznow.app.download.ACTION_RESUME"
        const val ACTION_CANCEL = "com.moviznow.app.download.ACTION_CANCEL"
        const val ACTION_PAUSE_ALL = "com.moviznow.app.download.ACTION_PAUSE_ALL"
        const val EXTRA_TASK_ID = "extra_download_task_id"
        const val EXTRA_OPEN_ROUTE = "open_route"

        internal const val FOREGROUND_NOTIFICATION_ID = 69999
        private const val DOWNLOAD_GROUP_KEY = "com.moviznow.app.ACTIVE_DOWNLOADS"

        private const val CHANNEL_PROGRESS_ID = "moviznow_downloads_progress"
        private const val CHANNEL_COMPLETE_ID = "moviznow_downloads_complete"

        private const val PREFS_NAME = "moviznow_inapp_downloads"
        private const val KEY_TASKS_JSON = "download_tasks_v1"
        private const val keyMaxConcurrent = "max_concurrent_downloads"
        private const val keyThreadsPerTask = "threads_per_task_v2"
        private const val MIN_MULTIPART_SIZE_BYTES = 2L * 1024L * 1024L // 2 MB
        private const val BUFFER_SIZE = 128 * 1024 // 128 KB buffer for stable high throughput
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> String.format(java.util.Locale.US, "%.2f GB", gb)
                mb >= 1.0 -> String.format(java.util.Locale.US, "%.1f MB", mb)
                kb >= 1.0 -> String.format(java.util.Locale.US, "%.0f KB", kb)
                else -> "$bytes B"
            }
        }

        fun formatSpeed(bytesPerSec: Long): String {
            if (bytesPerSec <= 0L) return "0 KB/s"
            return "${formatBytes(bytesPerSec)}/s"
        }

        fun formatEta(seconds: Long): String {
            if (seconds < 0L || seconds > 86400L * 7) return "--"
            if (seconds == 0L) return "1s"
            val hrs = seconds / 3600
            val mins = (seconds % 3600) / 60
            val secs = seconds % 60
            return when {
                hrs > 0 -> "${hrs}h ${mins}m"
                mins > 0 -> "${mins}m ${secs}s"
                else -> "${secs}s"
            }
        }

        fun isSeriesEpisodeTask(task: DownloadTaskItem): Boolean {
            if (task.isImage) return false
            if (task.isMkvPack || task.contentKey.startsWith("pack_", ignoreCase = true)) return false
            if (task.contentKey.startsWith("sample_", ignoreCase = true)) return false
            if (task.contentKey.startsWith("ep_", ignoreCase = true)) return true
            return ContentFormatters.extractSeasonEpisodePair("${task.title} ${task.fileName}") != null
        }

        fun isExtractedZipDirectoryTask(task: DownloadTaskItem): Boolean {
            if (task.isImage || !task.isZipPack || task.filePath.isBlank()) return false
            val f = File(task.filePath)
            return f.exists() && f.isDirectory
        }

        fun resolveSeriesBaseTitleForTask(task: DownloadTaskItem): String {
            return ContentFormatters.cleanSeriesBaseTitle(task.title, task.subtitle)
                .ifBlank { ContentFormatters.formatInAppDownloadTitle(task.title, task.subtitle) }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Use HTTP/1.1 so each parallel byte-range thread opens its own dedicated TCP socket
    // instead of multiplexing over a single HTTP/2 socket (which causes head-of-line stalls and speed drops).
    private val httpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 24
            }
        )
        .connectTimeout(35, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _tasks = MutableStateFlow<List<DownloadTaskItem>>(emptyList())
    val tasks: StateFlow<List<DownloadTaskItem>> = _tasks.asStateFlow()

    // In-memory auto-extraction progress indicator: taskId -> (percent 0..100, label)
    private val _extractionStatus = MutableStateFlow<Map<String, Pair<Int, String>>>(emptyMap())
    val extractionStatus: StateFlow<Map<String, Pair<Int, String>>> = _extractionStatus.asStateFlow()

    private val _threadsPerTask = MutableStateFlow(prefs.getInt(keyThreadsPerTask, 1).coerceIn(1, 8))
    val threadsPerTask: StateFlow<Int> = _threadsPerTask.asStateFlow()

    private val _maxConcurrentTasks = MutableStateFlow(prefs.getInt(keyMaxConcurrent, 2).coerceIn(1, 4))
    val maxConcurrentTasks: StateFlow<Int> = _maxConcurrentTasks.asStateFlow()

    private val tasksLock = Any()
    private val notificationLock = Any()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val networkRetryTaskIds = ConcurrentHashMap.newKeySet<String>()
    private val activeChildNotificationIds = mutableSetOf<Int>()

    init {
        ensureNotificationChannels()
        loadSavedTasks()
        registerNetworkMonitor()
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    private fun isTransientNetworkError(t: Throwable?): Boolean {
        if (t == null) return false
        var curr: Throwable? = t
        while (curr != null) {
            if (curr is java.net.SocketTimeoutException ||
                curr is java.io.InterruptedIOException ||
                curr is java.io.IOException
            ) {
                return true
            }
            val msg = (curr.localizedMessage ?: curr.message ?: "").lowercase()
            if (isNetworkErrorMessage(msg)) return true
            curr = curr.cause
        }
        return false
    }

    private fun isNetworkErrorMessage(msg: String?): Boolean {
        if (msg.isNullOrBlank()) return false
        val lower = msg.lowercase()
        return lower.contains("abort") ||
            lower.contains("reset") ||
            lower.contains("timeout") ||
            lower.contains("timed out") ||
            lower.contains("time out") ||
            lower.contains("socket") ||
            lower.contains("network") ||
            lower.contains("unreachable") ||
            lower.contains("resolve host") ||
            lower.contains("unable to resolve") ||
            lower.contains("failed to connect") ||
            lower.contains("broken pipe") ||
            lower.contains("closed") ||
            lower.contains("eof") ||
            lower.contains("ssl") ||
            lower.contains("interrupted") ||
            lower.contains("connection") ||
            lower.contains("waiting for network") ||
            lower.contains("auto-retry")
    }

    private fun registerNetworkMonitor() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        delay(800L)
                        if (isNetworkAvailable()) {
                            autoResumeNetworkInterruptedTasks()
                        }
                    }
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        scope.launch {
                            autoResumeNetworkInterruptedTasks()
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(req, callback)
            }
        }
    }

    private fun autoResumeNetworkInterruptedTasks() {
        val candidates = _tasks.value.filter { task ->
            task.status == DownloadStatus.FAILED &&
                (networkRetryTaskIds.contains(task.id) || isNetworkErrorMessage(task.errorMessage))
        }
        if (candidates.isEmpty()) return
        candidates.forEach { task ->
            networkRetryTaskIds.remove(task.id)
            resumeDownload(task.id)
        }
    }

    private suspend fun awaitNetworkAvailable(pauseFlag: AtomicBoolean, maxWaitMs: Long = 180_000L): Boolean {
        val start = System.currentTimeMillis()
        while (!pauseFlag.get() && System.currentTimeMillis() - start < maxWaitMs) {
            if (isNetworkAvailable()) return true
            delay(1500L)
        }
        return isNetworkAvailable()
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                "Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live download progress, speed, and pause/resume controls"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE_ID,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when a movie or episode download finishes"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(completeChannel)
        }
    }

    private fun notificationIdFor(taskId: String): Int {
        return 70000 + (taskId.hashCode() and 0x0FFFFFFF) % 20000
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun cancelTaskNotification(taskId: String) {
        val notifId = notificationIdFor(taskId)
        synchronized(notificationLock) {
            activeChildNotificationIds.remove(notifId)
            lastNotificationPostTime.remove(taskId)
            runCatching {
                NotificationManagerCompat.from(context).cancel(notifId)
            }
        }
    }

    fun buildTaskNotification(
        task: DownloadTaskItem,
        groupKey: String? = null
    ): Pair<Int, android.app.Notification> {
        ensureNotificationChannels()
        val notifId = notificationIdFor(task.id)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, "downloads")
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionPendingIntent(action: String, offset: Int): PendingIntent {
            val broadcastIntent = Intent(context, DownloadNotificationReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_TASK_ID, task.id)
            }
            return PendingIntent.getBroadcast(
                context,
                notifId + offset,
                broadcastIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val displayTitle = ContentFormatters.formatInAppDownloadNotificationTitle(
            rawTitle = task.title,
            qualitySubtitle = task.subtitle
        )

        val channelId = when (task.status) {
            DownloadStatus.COMPLETED, DownloadStatus.FAILED -> CHANNEL_COMPLETE_ID
            else -> CHANNEL_PROGRESS_ID
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentIntent(contentPendingIntent)
            .setOnlyAlertOnce(true)
            .setSilent(task.status != DownloadStatus.COMPLETED && task.status != DownloadStatus.FAILED)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setGroup(groupKey)

        if (!groupKey.isNullOrBlank()) {
            builder.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        }

        when (task.status) {
            DownloadStatus.QUEUED -> {
                builder
                    .setContentTitle(displayTitle)
                    .setContentText("Queued for high-speed download…")
                    .setProgress(100, 0, true)
                    .setOngoing(true)
                    .addAction(0, "Pause", actionPendingIntent(ACTION_PAUSE, 1))
                    .addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 3))
            }
            DownloadStatus.DOWNLOADING -> {
                val activeExtract = _extractionStatus.value[task.id]
                if (activeExtract != null) {
                    val (pct, extractLabel) = activeExtract
                    builder
                        .setContentTitle(displayTitle)
                        .setContentText("$pct% • $extractLabel")
                        .setProgress(100, pct.coerceIn(0, 100), pct <= 0)
                        .setOngoing(true)
                        .addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 3))
                } else {
                    val sizePart = if (task.totalBytes > 0L) {
                        "${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}"
                    } else {
                        formatBytes(task.downloadedBytes)
                    }
                    val speedPart = if (task.speedBytesPerSec > 0L) " • ${formatSpeed(task.speedBytesPerSec)}" else ""
                    val etaPart = if (task.etaSeconds > 0L) " • ${formatEta(task.etaSeconds)} left" else ""
                    builder
                        .setContentTitle(displayTitle)
                        .setContentText("${task.progressPercent}% • $sizePart$speedPart$etaPart")
                        .setSubText("${task.threadCount}x Turbo")
                        .setProgress(100, task.progressPercent, task.totalBytes <= 0L)
                        .setOngoing(true)
                        .addAction(0, "Pause", actionPendingIntent(ACTION_PAUSE, 1))
                        .addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 3))
                }
            }
            DownloadStatus.PAUSED -> {
                val sizePart = if (task.totalBytes > 0L) {
                    "${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}"
                } else {
                    formatBytes(task.downloadedBytes)
                }
                builder
                    .setContentTitle("Paused • $displayTitle")
                    .setContentText("${task.progressPercent}% ($sizePart)")
                    .setProgress(100, task.progressPercent, false)
                    .setOngoing(false)
                    .addAction(0, "Resume", actionPendingIntent(ACTION_RESUME, 2))
                    .addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 3))
            }
            DownloadStatus.COMPLETED -> {
                builder
                    .setContentTitle("Download Complete")
                    .setContentText("$displayTitle • ${formatBytes(task.totalBytes)}")
                    .setProgress(0, 0, false)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            }
            DownloadStatus.FAILED -> {
                builder
                    .setContentTitle("Download Failed • $displayTitle")
                    .setContentText(task.errorMessage ?: "Tap to retry in Downloads")
                    .setProgress(0, 0, false)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .addAction(0, "Retry", actionPendingIntent(ACTION_RESUME, 2))
                    .addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 3))
            }
        }

        return notifId to builder.build()
    }

    private fun buildGroupSummaryNotification(activeTasks: List<DownloadTaskItem>): android.app.Notification {
        ensureNotificationChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, "downloads")
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            FOREGROUND_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseAllPendingIntent = PendingIntent.getBroadcast(
            context,
            FOREGROUND_NOTIFICATION_ID + 1,
            Intent(context, DownloadNotificationReceiver::class.java).apply {
                action = ACTION_PAUSE_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val downloadingTasks = activeTasks.filter { it.status == DownloadStatus.DOWNLOADING }
        val queuedCount = activeTasks.count { it.status == DownloadStatus.QUEUED }
        val totalBytes = activeTasks.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val downloadedBytes = activeTasks.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
        val totalSpeed = downloadingTasks.sumOf { it.speedBytesPerSec.coerceAtLeast(0L) }
        val overallPercent = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else 0

        val titleText = when {
            downloadingTasks.isNotEmpty() && queuedCount > 0 ->
                "Downloading ${downloadingTasks.size} • $queuedCount queued"
            downloadingTasks.isNotEmpty() ->
                "Downloading ${downloadingTasks.size} files"
            else ->
                "$queuedCount downloads queued"
        }

        val detailText = buildString {
            if (totalBytes > 0L) {
                append("$overallPercent% • ${formatBytes(downloadedBytes)} / ${formatBytes(totalBytes)}")
            } else if (downloadedBytes > 0L) {
                append(formatBytes(downloadedBytes))
            } else {
                append("Preparing ${activeTasks.size} downloads…")
            }
            if (totalSpeed > 0L) {
                append(" • ${formatSpeed(totalSpeed)}")
            }
        }

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle(titleText)
        activeTasks.take(5).forEach { item ->
            val itemTitle = ContentFormatters.formatInAppDownloadNotificationTitle(item.title, item.subtitle)
            val itemLine = when (item.status) {
                DownloadStatus.QUEUED -> "$itemTitle • Queued"
                else -> {
                    val pct = if (item.totalBytes > 0L) "${item.progressPercent}%" else formatBytes(item.downloadedBytes)
                    val spd = if (item.speedBytesPerSec > 0L) " • ${formatSpeed(item.speedBytesPerSec)}" else ""
                    "$itemTitle • $pct$spd"
                }
            }
            inboxStyle.addLine(itemLine)
        }
        if (activeTasks.size > 5) {
            inboxStyle.setSummaryText("+${activeTasks.size - 5} more")
        }

        return NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(titleText)
            .setContentText(detailText)
            .setStyle(inboxStyle)
            .setProgress(100, overallPercent, totalBytes <= 0L)
            .setContentIntent(contentPendingIntent)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Pause All", pauseAllPendingIntent)
            .build()
    }

    private val lastNotificationPostTime = ConcurrentHashMap<String, Long>()
    private val lastSummaryPostTime = AtomicLong(0L)

    private fun syncTaskNotification(task: DownloadTaskItem, force: Boolean = true) {
        reconcileNotifications(triggerTask = task, force = force)
    }

    private fun reconcileNotifications(triggerTask: DownloadTaskItem? = null, force: Boolean = true) {
        if (!hasNotificationPermission()) return
        synchronized(notificationLock) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val snapshot = synchronized(tasksLock) { _tasks.value }
                val activeTasks = snapshot.filter {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                }
                val now = System.currentTimeMillis()

                // 1. If the triggering task transitioned to a non-active state (PAUSED, COMPLETED, FAILED),
                //    post it as a standalone (ungrouped) notification under its own task ID.
                if (triggerTask != null &&
                    triggerTask.status != DownloadStatus.DOWNLOADING &&
                    triggerTask.status != DownloadStatus.QUEUED
                ) {
                    val childId = notificationIdFor(triggerTask.id)
                    activeChildNotificationIds.remove(childId)
                    lastNotificationPostTime[triggerTask.id] = now
                    val (_, standaloneNotif) = buildTaskNotification(triggerTask, groupKey = null)
                    nm.notify(childId, standaloneNotif)
                }

                // 2. Reconcile active/queued notifications using a single fixed foreground ID (FOREGROUND_NOTIFICATION_ID).
                //    Never rotate startForeground() across task IDs — rotating foreground IDs causes Android to cancel
                //    and re-show notifications on every update when 2+ downloads run concurrently.
                when {
                    activeTasks.isEmpty() -> {
                        if (activeChildNotificationIds.isNotEmpty()) {
                            activeChildNotificationIds.forEach { staleId -> nm.cancel(staleId) }
                            activeChildNotificationIds.clear()
                        }
                        lastSummaryPostTime.set(0L)
                    }
                    activeTasks.size == 1 -> {
                        val single = activeTasks.first()
                        val singleChildId = notificationIdFor(single.id)
                        val hadGroupedChildren = activeChildNotificationIds.isNotEmpty()
                        if (hadGroupedChildren) {
                            activeChildNotificationIds.forEach { staleId -> nm.cancel(staleId) }
                            activeChildNotificationIds.clear()
                        } else if (force) {
                            // Clear any prior paused/failed notification for this task when it becomes the single foreground item
                            nm.cancel(singleChildId)
                        }

                        val shouldPostForeground = force ||
                            hadGroupedChildren ||
                            triggerTask?.id != single.id ||
                            single.status != DownloadStatus.DOWNLOADING ||
                            (now - lastSummaryPostTime.get() >= 900L)

                        if (shouldPostForeground) {
                            lastSummaryPostTime.set(now)
                            val (_, singleNotif) = buildTaskNotification(single, groupKey = null)
                            val updatedViaFg = MovizDownloadService.updateForegroundIfActive(
                                FOREGROUND_NOTIFICATION_ID,
                                singleNotif
                            )
                            if (!updatedViaFg) {
                                nm.notify(FOREGROUND_NOTIFICATION_ID, singleNotif)
                            }
                        }
                    }
                    else -> {
                        val activeChildIds = activeTasks.map { notificationIdFor(it.id) }.toSet()
                        val staleIds = activeChildNotificationIds.filter { it !in activeChildIds }
                        staleIds.forEach { staleId ->
                            nm.cancel(staleId)
                            activeChildNotificationIds.remove(staleId)
                        }

                        val needsFullGroupSync = force || !activeChildNotificationIds.containsAll(activeChildIds)

                        if (needsFullGroupSync || triggerTask == null) {
                            activeTasks.forEach { item ->
                                val childId = notificationIdFor(item.id)
                                val lastChildPost = lastNotificationPostTime[item.id] ?: 0L
                                val shouldPostChild = force ||
                                    !activeChildNotificationIds.contains(childId) ||
                                    item.status != DownloadStatus.DOWNLOADING ||
                                    (now - lastChildPost >= 900L)
                                if (shouldPostChild) {
                                    lastNotificationPostTime[item.id] = now
                                    activeChildNotificationIds.add(childId)
                                    val (_, childNotif) = buildTaskNotification(item, groupKey = DOWNLOAD_GROUP_KEY)
                                    nm.notify(childId, childNotif)
                                }
                            }
                        } else if (triggerTask.status == DownloadStatus.DOWNLOADING || triggerTask.status == DownloadStatus.QUEUED) {
                            val childId = notificationIdFor(triggerTask.id)
                            val lastChildPost = lastNotificationPostTime[triggerTask.id] ?: 0L
                            if (now - lastChildPost >= 900L) {
                                lastNotificationPostTime[triggerTask.id] = now
                                activeChildNotificationIds.add(childId)
                                val (_, childNotif) = buildTaskNotification(triggerTask, groupKey = DOWNLOAD_GROUP_KEY)
                                nm.notify(childId, childNotif)
                            }
                        }

                        val shouldPostSummary = needsFullGroupSync || (now - lastSummaryPostTime.get() >= 900L)
                        if (shouldPostSummary) {
                            lastSummaryPostTime.set(now)
                            val summaryNotif = buildGroupSummaryNotification(activeTasks)
                            val updatedViaFg = MovizDownloadService.updateForegroundIfActive(
                                FOREGROUND_NOTIFICATION_ID,
                                summaryNotif
                            )
                            if (!updatedViaFg) {
                                nm.notify(FOREGROUND_NOTIFICATION_ID, summaryNotif)
                            }
                        }
                    }
                }
            }
        }
    }

    fun getDownloadsDirectory(): File {
        val extDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val dir = extDir ?: File(context.filesDir, "Downloads")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun setThreadsPerTask(count: Int) {
        val clamped = count.coerceIn(1, 8)
        _threadsPerTask.value = clamped
        prefs.edit().putInt(keyThreadsPerTask, clamped).apply()
    }

    fun setMaxConcurrentTasks(count: Int) {
        val clamped = count.coerceIn(1, 4)
        _maxConcurrentTasks.value = clamped
        prefs.edit().putInt(keyMaxConcurrent, clamped).apply()
        pumpQueue()
    }

    private fun resolveCatalogSeriesAndEpisodeTitles(
        contentId: String,
        titleHint: String,
        subtitleHint: String
    ): Pair<ContentItem?, Map<Pair<Int, Int>, String>> {
        return try {
            val catalogRepo = (context.applicationContext as? MovizNowApp)?.catalogRepository
                ?: return null to emptyMap()
            val cleanedLookup = ContentFormatters.cleanSeriesBaseTitle(titleHint, subtitleHint)
            val matched = contentId.trim().takeIf { it.isNotBlank() }?.let { cid ->
                catalogRepo.getContent(cid)
            } ?: catalogRepo.contentItems.value.firstOrNull { item ->
                item.type.equals("series", ignoreCase = true) &&
                    cleanedLookup.isNotBlank() &&
                    ContentFormatters.cleanSeriesBaseTitle(item.title).equals(cleanedLookup, ignoreCase = true)
            }
            if (matched == null) return null to emptyMap()
            val epTitles = mutableMapOf<Pair<Int, Int>, String>()
            matched.seasons.forEach { season ->
                season.episodes.forEach { ep ->
                    val t = ep.title.trim()
                    if (t.isNotBlank() && !ContentFormatters.isGenericEpisodeTitle(t)) {
                        epTitles[season.seasonNumber to ep.episodeNumber] = t
                    }
                }
            }
            matched to epTitles
        } catch (_: Exception) {
            null to emptyMap()
        }
    }

    private fun deletePublicUriQuietly(uriString: String?) {
        val raw = uriString?.trim().orEmpty()
        if (raw.isBlank() || raw.startsWith("file://", ignoreCase = true)) return
        runCatching {
            context.contentResolver.delete(Uri.parse(raw), null, null)
        }
    }

    private fun sanitizeFolderSegment(raw: String, fallback: String = "MovizNow Series"): String {
        return raw
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
            .ifBlank { fallback }
    }

    private fun autoRenameCompletedFileAndExport(
        item: DownloadTaskItem,
        file: File,
        detectedZip: Boolean = false
    ): DownloadTaskItem {
        if (!file.exists() || !file.isFile) return item
        val contactNumber = resolveSupportContactNumber()
        val cleanTitle = ContentFormatters.formatInAppDownloadTitle(item.title, item.subtitle)
        val cleanSub = ContentFormatters.stripUnnecessarySitesAndNoise(item.subtitle, stripReleaseTech = false)

        val desiredFileName = if (item.isImage) {
            ContentFormatters.buildImageDownloadFileName(
                displayTitle = cleanTitle,
                imageUrl = item.streamUrl,
                isPoster = cleanSub.equals("Poster", ignoreCase = true)
            )
        } else {
            val baseForName = if (isSeriesEpisodeTask(item) && !detectedZip) {
                val pair = ContentFormatters.extractSeasonEpisodePair("${item.title} ${file.name}")
                val (matchedContent, epTitles) = resolveCatalogSeriesAndEpisodeTitles(item.contentId, cleanTitle, cleanSub)
                val seriesBase = matchedContent?.title?.let { ContentFormatters.cleanSeriesBaseTitle(it) }
                    ?.ifBlank { ContentFormatters.cleanSeriesBaseTitle(cleanTitle, cleanSub) }
                    ?: ContentFormatters.cleanSeriesBaseTitle(cleanTitle, cleanSub)
                if (pair != null) {
                    val (sNum, eNum) = pair
                    val sPad = sNum.coerceAtLeast(0).toString().padStart(2, '0')
                    val ePad = eNum.coerceAtLeast(0).toString().padStart(2, '0')
                    ContentFormatters.formatZipEpisodeDisplayTitle(
                        seriesTitle = seriesBase,
                        seasonNumber = sNum,
                        episodeNumber = eNum,
                        seasonEpisodeTag = "S${sPad}E${ePad}",
                        catalogEpisodeTitle = epTitles[sNum to eNum],
                        qualityLabel = cleanSub,
                        rawFileName = file.name
                    )
                } else {
                    cleanTitle
                }
            } else {
                cleanTitle
            }
            ContentFormatters.buildDownloadFileName(
                displayTitle = baseForName,
                streamUrl = file.name.ifBlank { item.streamUrl },
                linkName = cleanSub,
                forceMkvForVideo = true,
                forceZip = detectedZip,
                contactNumber = contactNumber
            )
        }

        val currentWithoutDup = file.name.replace(Regex("""_\(\d+\)(?=\.[^.]+$)"""), "")
        var finalFile = file
        var didRename = false
        if (currentWithoutDup != desiredFileName) {
            val renamedTarget = resolveUniqueFile(getDownloadsDirectory(), desiredFileName)
            val ok = runCatching { file.renameTo(renamedTarget) }.getOrDefault(false)
            if (ok && renamedTarget.exists()) {
                finalFile = renamedTarget
                didRename = true
            }
        }

        val resolvedTitle = ContentFormatters.formatInAppDownloadTitle(
            finalFile.nameWithoutExtension.ifBlank { cleanTitle },
            cleanSub
        )
        val mime = ContentFormatters.resolveDownloadMimeType(finalFile.name)
        var updatedItem = item.copy(
            title = resolvedTitle.ifBlank { cleanTitle },
            subtitle = cleanSub,
            isZipPack = item.isZipPack || detectedZip,
            fileName = finalFile.name,
            filePath = finalFile.absolutePath,
            mimeType = mime
        )

        val oldCandidateNames = listOf(item.fileName, file.name, finalFile.name)
            .filter { it.isNotBlank() }
            .distinct()

        if (!detectedZip) {
            val subFolder = resolvePublicDownloadsSubFolder(updatedItem)
            val seriesFolderHint = if (isSeriesEpisodeTask(updatedItem)) {
                sanitizeFolderSegment(resolveSeriesBaseTitleForTask(updatedItem))
            } else {
                null
            }
            val newUri = exportToPublicDownloadsIfPossible(
                sourceFile = finalFile,
                displayName = finalFile.name,
                mimeType = mime,
                downloadSubFolder = subFolder,
                legacyCandidateNames = oldCandidateNames,
                legacySeriesFolderName = seriesFolderHint,
                oldPublicUri = item.publicMediaUri
            )
            if (newUri != null) {
                if (!item.publicMediaUri.isNullOrBlank() && item.publicMediaUri != newUri.toString()) {
                    deletePublicUriQuietly(item.publicMediaUri)
                }
                updatedItem = updatedItem.copy(publicMediaUri = newUri.toString())
            }
        }
        return updatedItem
    }

    private fun loadSavedTasks() {
        val raw = prefs.getString(KEY_TASKS_JSON, null)
        if (raw.isNullOrBlank()) return
        try {
            val loaded = json.decodeFromString<List<DownloadTaskItem>>(raw)
            // Any task that was DOWNLOADING or QUEUED when the process died becomes PAUSED so user can resume cleanly
            val normalized = loaded.map { item ->
                val f = File(item.filePath)
                val cleanTitle = ContentFormatters.formatInAppDownloadTitle(item.title, item.subtitle)
                val cleanSub = ContentFormatters.stripUnnecessarySitesAndNoise(item.subtitle, stripReleaseTech = false)
                val hasStorageData = f.exists() || (item.isZipPack && ZipPackManager.hasExtractedEpisodes(context, item.id))
                if (item.status == DownloadStatus.COMPLETED && !hasStorageData) {
                    item.copy(
                        title = cleanTitle,
                        subtitle = cleanSub,
                        status = DownloadStatus.FAILED,
                        errorMessage = "File was removed from storage"
                    )
                } else if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                    val effectiveThreads = if (item.parts.size <= 1) _threadsPerTask.value else item.threadCount
                    item.copy(
                        title = cleanTitle,
                        subtitle = cleanSub,
                        status = DownloadStatus.PAUSED,
                        threadCount = effectiveThreads,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L
                    )
                } else {
                    val effectiveThreads = if (item.parts.size <= 1 && item.status != DownloadStatus.COMPLETED) {
                        _threadsPerTask.value
                    } else {
                        item.threadCount
                    }
                    if (item.status == DownloadStatus.FAILED && isNetworkErrorMessage(item.errorMessage)) {
                        networkRetryTaskIds.add(item.id)
                    }
                    item.copy(
                        title = cleanTitle,
                        subtitle = cleanSub,
                        threadCount = effectiveThreads,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L
                    )
                }
            }
            _tasks.value = normalized
            persistTasks(normalized)
            if (isNetworkAvailable() && networkRetryTaskIds.isNotEmpty()) {
                scope.launch {
                    delay(1500L)
                    if (isNetworkAvailable()) {
                        autoResumeNetworkInterruptedTasks()
                    }
                }
            }
            scope.launch(Dispatchers.IO) {
                delay(1200L)
                normalizeAndRenameSavedDownloadsIfNeeded()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun normalizeAndRenameSavedDownloadsIfNeeded() {
        val snapshot = synchronized(tasksLock) { _tasks.value }
        for (item in snapshot) {
            if (item.status != DownloadStatus.COMPLETED) continue
            runCatching {
                val f = File(item.filePath)
                if (!item.isImage && f.exists() && f.isFile && (item.isZip || ZipPackManager.isZipFile(f))) {
                    // Saved ZIP pack: auto-extract all episodes with MovizNow titles, export cleanly to Series folder, and delete .zip!
                    val renamedZipTask = autoRenameCompletedFileAndExport(item, f, detectedZip = true)
                    val renamedZipFile = File(renamedZipTask.filePath)
                    val (matchedContent, epTitles) = resolveCatalogSeriesAndEpisodeTitles(
                        renamedZipTask.contentId,
                        renamedZipTask.title,
                        renamedZipTask.subtitle
                    )
                    val seriesDisplay = matchedContent?.title?.let { ContentFormatters.cleanSeriesBaseTitle(it) }
                        ?.ifBlank { ContentFormatters.cleanSeriesBaseTitle(renamedZipTask.title, renamedZipTask.subtitle) }
                        ?: ContentFormatters.cleanSeriesBaseTitle(renamedZipTask.title, renamedZipTask.subtitle)
                    val cleanQuality = ContentFormatters.extractCleanZipQuality(
                        qualityLabel = renamedZipTask.subtitle,
                        rawFileName = renamedZipFile.name,
                        fallbackQuality = matchedContent?.quality.orEmpty()
                    )
                    val batchRes = ZipPackManager.extractAllEntriesFromZip(
                        context = context,
                        zipFile = renamedZipFile,
                        taskId = item.id,
                        fallbackTitle = "${renamedZipTask.title} ${renamedZipTask.subtitle}",
                        seriesTitle = seriesDisplay,
                        qualityLabel = cleanQuality,
                        catalogEpisodeTitles = epTitles
                    )
                    if (batchRes.successCount > 0 && batchRes.extractedFiles.any { it.exists() && it.length() > 0L }) {
                        deletePublicUriQuietly(item.publicMediaUri)
                        deletePublicUriQuietly(renamedZipTask.publicMediaUri)
                        cleanupLegacyZipArchiveInPublicDownloads(
                            candidateNames = listOfNotNull(
                                item.fileName,
                                f.name,
                                renamedZipTask.fileName,
                                renamedZipFile.name,
                                "$seriesDisplay.zip"
                            ),
                            expectedSize = renamedZipFile.length()
                        )
                        runCatching { if (renamedZipFile.exists()) renamedZipFile.delete() }
                        ZipPackManager.clearInspectCacheForTask(item.id)
                        val extractedDir = ZipPackManager.getExtractedDir(context, item.id)
                        val totalExtractedBytes = ZipPackManager.getExtractedBytesForTask(context, item.id)
                        val safeSeriesFolder = sanitizeFolderSegment(seriesDisplay)
                        updateTask(item.id, persist = true, notify = false) { prev ->
                            prev.copy(
                                contentId = matchedContent?.id?.takeIf { it.isNotBlank() } ?: prev.contentId,
                                title = seriesDisplay.ifBlank { prev.title },
                                subtitle = cleanQuality.ifBlank { prev.subtitle },
                                isZipPack = true,
                                fileName = safeSeriesFolder,
                                filePath = extractedDir.absolutePath,
                                mimeType = "inode/directory",
                                publicMediaUri = null,
                                downloadedBytes = totalExtractedBytes,
                                totalBytes = totalExtractedBytes
                            )
                        }
                    } else {
                        val uri = exportToPublicDownloadsIfPossible(
                            sourceFile = renamedZipFile,
                            displayName = renamedZipFile.name,
                            mimeType = "application/zip",
                            downloadSubFolder = "MovizNow/MovizNow ZIP",
                            legacyCandidateNames = listOf(item.fileName, f.name, renamedZipTask.fileName, renamedZipFile.name),
                            oldPublicUri = item.publicMediaUri
                        )
                        updateTask(item.id, persist = true, notify = false) { prev ->
                            renamedZipTask.copy(publicMediaUri = uri?.toString() ?: prev.publicMediaUri)
                        }
                    }
                } else if (!item.isImage && item.isZipPack && (f.isDirectory || ZipPackManager.hasExtractedEpisodes(context, item.id))) {
                    // Already auto-extracted directory task: ensure manifest/export uses clean titles & flat series folder (no Season subfolder)
                    val extractedDir = ZipPackManager.getExtractedDir(context, item.id)
                    val (matchedContent, epTitles) = resolveCatalogSeriesAndEpisodeTitles(
                        item.contentId,
                        item.title,
                        item.subtitle
                    )
                    val seriesDisplay = matchedContent?.title?.let { ContentFormatters.cleanSeriesBaseTitle(it) }
                        ?.ifBlank { ContentFormatters.cleanSeriesBaseTitle(item.title, item.subtitle) }
                        ?: ContentFormatters.cleanSeriesBaseTitle(item.title, item.subtitle)
                    val cleanQuality = ContentFormatters.extractCleanZipQuality(
                        qualityLabel = item.subtitle,
                        fallbackQuality = matchedContent?.quality.orEmpty()
                    )
                    val inspectRes = ZipPackManager.inspectExtractedDirectorySync(
                        context = context,
                        taskId = item.id,
                        fallbackTitle = item.title,
                        seriesTitle = seriesDisplay,
                        qualityLabel = cleanQuality,
                        catalogEpisodeTitles = epTitles
                    )
                    inspectRes.videoEntries.forEach { entry ->
                        val epFile = entry.extractedFile ?: return@forEach
                        exportExtractedEpisodeToPublicDownloads(
                            sourceFile = epFile,
                            seriesTitle = seriesDisplay,
                            seasonEpisodeTag = entry.seasonEpisodeTag,
                            qualityLabel = cleanQuality,
                            originalEntryFileName = entry.fileName,
                            preferredExportFileName = entry.cleanFileName.ifBlank { epFile.name }
                        )
                    }
                    if (!item.publicMediaUri.isNullOrBlank()) {
                        deletePublicUriQuietly(item.publicMediaUri)
                    }
                    cleanupLegacyZipArchiveInPublicDownloads(
                        candidateNames = listOfNotNull(
                            item.fileName.takeIf { it.endsWith(".zip", ignoreCase = true) },
                            "${seriesDisplay}.zip",
                            "${item.title}.zip"
                        ),
                        expectedSize = -1L
                    )
                    val totalBytes = ZipPackManager.getExtractedBytesForTask(context, item.id)
                    val safeSeriesFolder = sanitizeFolderSegment(seriesDisplay)
                    if (item.filePath != extractedDir.absolutePath ||
                        item.title != seriesDisplay ||
                        item.fileName != safeSeriesFolder ||
                        totalBytes != item.totalBytes
                    ) {
                        updateTask(item.id, persist = true, notify = false) { prev ->
                            prev.copy(
                                contentId = matchedContent?.id?.takeIf { it.isNotBlank() } ?: prev.contentId,
                                title = seriesDisplay.ifBlank { prev.title },
                                subtitle = cleanQuality.ifBlank { prev.subtitle },
                                fileName = safeSeriesFolder,
                                filePath = extractedDir.absolutePath,
                                mimeType = "inode/directory",
                                downloadedBytes = totalBytes,
                                totalBytes = totalBytes
                            )
                        }
                    }
                } else if (f.exists() && f.isFile) {
                    val renamed = autoRenameCompletedFileAndExport(item, f, detectedZip = false)
                    if (renamed != item) {
                        updateTask(item.id, persist = true, notify = false) { renamed }
                    }
                }
            }
        }
    }

    @Synchronized
    private fun persistTasks(list: List<DownloadTaskItem> = _tasks.value) {
        try {
            prefs.edit().putString(KEY_TASKS_JSON, json.encodeToString(list)).apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun updateTask(
        id: String,
        persist: Boolean = true,
        forceNotification: Boolean = true,
        notify: Boolean = true,
        transform: (DownloadTaskItem) -> DownloadTaskItem
    ) {
        var changed = false
        var updatedItem: DownloadTaskItem? = null
        val updatedSnapshot: List<DownloadTaskItem>
        synchronized(tasksLock) {
            val current = _tasks.value
            val updated = current.map { item ->
                if (item.id == id) {
                    changed = true
                    transform(item).also { updatedItem = it }
                } else item
            }
            if (changed) {
                _tasks.value = updated
            }
            updatedSnapshot = updated
        }
        if (changed) {
            if (persist) {
                persistTasks(updatedSnapshot)
            }
            if (notify) {
                updatedItem?.let { syncTaskNotification(it, force = forceNotification) }
            }
        }
    }

    private fun resolveSupportContactNumber(): String {
        return try {
            val settingsPrefs = context.getSharedPreferences("moviznow_settings_prefs", Context.MODE_PRIVATE)
            val rawJson = settingsPrefs.getString("cached_app_settings", null)
            val rawSupport = if (!rawJson.isNullOrBlank()) {
                org.json.JSONObject(rawJson).optString("supportNumber", "")
            } else {
                ""
            }
            ContentFormatters.formatContactNumber(rawSupport)
        } catch (_: Exception) {
            ContentFormatters.formatContactNumber(null)
        }
    }

    /**
     * Enqueues a new high-speed download or resumes an existing one for the same URL/title.
     */
    fun enqueueDownload(
        streamUrl: String,
        title: String,
        subtitle: String = "",
        contentId: String = "",
        posterUrl: String = "",
        contentKey: String = "",
        sourceUrl: String = "",
        fallbackUrls: List<String> = emptyList(),
        isZip: Boolean = false,
        isMkv: Boolean = false,
        slotScope: String = "",
        slotSeasonNumber: Int? = null,
        slotEpisodeNumber: Int? = null,
        slotLinkIndex: Int? = null,
        slotLinkId: String = "",
        slotLinkName: String = ""
    ): DownloadTaskItem {
        val rawCleanUrl = HubcloudExtractor.cleanHref(streamUrl)
        val cleanUrl = if (
            rawCleanUrl.contains("pixeldrain", ignoreCase = true) ||
            rawCleanUrl.contains("pixeldra.in", ignoreCase = true) ||
            rawCleanUrl.contains("pixel.drain", ignoreCase = true)
        ) {
            HubcloudExtractor.normalizePixeldrain(rawCleanUrl).ifBlank { rawCleanUrl }
        } else {
            rawCleanUrl
        }
        val cleanSourceUrl = HubcloudExtractor.cleanHref(sourceUrl).let { src ->
            when {
                GofileResolver.isGofilePageUrl(rawCleanUrl) -> GofileResolver.canonicalPageUrl(rawCleanUrl)
                src.isNotBlank() && !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(src) -> src
                else -> ""
            }
        }
        val cleanFallbacks = fallbackUrls
            .map { HubcloudExtractor.cleanHref(it) }
            .map { fb ->
                if (fb.contains("pixeldrain", true) || fb.contains("pixeldra.in", true) || fb.contains("pixel.drain", true)) {
                    HubcloudExtractor.normalizePixeldrain(fb).ifBlank { fb }
                } else fb
            }
            .filter {
                it.isNotBlank() &&
                    it != cleanUrl &&
                    !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) &&
                    !HubcloudExtractor.isNonStreamableUrl(it)
            }
            .distinct()

        val contactNumber = resolveSupportContactNumber()
        val cleanSubtitle = ContentFormatters.stripUnnecessarySitesAndNoise(subtitle, stripReleaseTech = false)
        val inAppTitle = ContentFormatters.formatInAppDownloadTitle(title, cleanSubtitle)
        val effectiveIsZip = isZip ||
            cleanUrl.substringBefore('?').endsWith(".zip", ignoreCase = true) ||
            cleanSubtitle.contains("zip", ignoreCase = true)
        val rawFileName = ContentFormatters.buildDownloadFileName(
            displayTitle = title,
            streamUrl = cleanUrl,
            linkName = cleanSubtitle,
            forceZip = effectiveIsZip,
            contactNumber = contactNumber
        )
        val cleanSlotScope = slotScope.trim()
        val existing = _tasks.value.firstOrNull {
            it.streamUrl == cleanUrl ||
                (cleanSourceUrl.isNotBlank() && it.sourceUrl == cleanSourceUrl && it.subtitle == cleanSubtitle && it.status != DownloadStatus.COMPLETED) ||
                ((it.title == inAppTitle || it.title == title || it.fileName == rawFileName) &&
                    it.subtitle == cleanSubtitle &&
                    it.status != DownloadStatus.COMPLETED)
        }
        if (existing != null) {
            if (cleanSourceUrl.isNotBlank() || cleanFallbacks.isNotEmpty() || effectiveIsZip || cleanSlotScope.isNotBlank()) {
                updateTask(existing.id, persist = true, notify = false) { prev ->
                    prev.copy(
                        streamUrl = if (prev.status == DownloadStatus.FAILED && cleanUrl.isNotBlank()) cleanUrl else prev.streamUrl,
                        sourceUrl = cleanSourceUrl.ifBlank { prev.sourceUrl },
                        fallbackUrls = if (cleanFallbacks.isNotEmpty()) (cleanFallbacks + prev.fallbackUrls).distinct() else prev.fallbackUrls,
                        isZipPack = prev.isZipPack || effectiveIsZip,
                        slotScope = cleanSlotScope.ifBlank { prev.slotScope },
                        slotSeasonNumber = slotSeasonNumber ?: prev.slotSeasonNumber,
                        slotEpisodeNumber = slotEpisodeNumber ?: prev.slotEpisodeNumber,
                        slotLinkIndex = slotLinkIndex ?: prev.slotLinkIndex,
                        slotLinkId = slotLinkId.trim().ifBlank { prev.slotLinkId },
                        slotLinkName = slotLinkName.trim().ifBlank { prev.slotLinkName }
                    )
                }
            }
            if (existing.status == DownloadStatus.PAUSED || existing.status == DownloadStatus.FAILED) {
                resumeDownload(existing.id)
            }
            return existing
        }

        val downloadsDir = getDownloadsDirectory()
        val targetFile = resolveUniqueFile(downloadsDir, rawFileName)
        val mimeType = ContentFormatters.resolveDownloadMimeType(targetFile.name)
        val taskId = "dl_${System.currentTimeMillis()}_${(1000..9999).random()}"
        val effectiveIsMkv = isMkv || contentKey.trim().startsWith("pack_", ignoreCase = true)

        val newTask = DownloadTaskItem(
            id = taskId,
            contentId = contentId,
            contentKey = contentKey.trim(),
            title = inAppTitle,
            subtitle = cleanSubtitle,
            posterUrl = posterUrl,
            streamUrl = cleanUrl,
            sourceUrl = cleanSourceUrl,
            fallbackUrls = cleanFallbacks,
            isZipPack = effectiveIsZip,
            isMkvPack = effectiveIsMkv,
            fileName = targetFile.name,
            filePath = targetFile.absolutePath,
            mimeType = mimeType,
            status = DownloadStatus.QUEUED,
            threadCount = _threadsPerTask.value,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            slotScope = cleanSlotScope,
            slotSeasonNumber = slotSeasonNumber,
            slotEpisodeNumber = slotEpisodeNumber,
            slotLinkIndex = slotLinkIndex,
            slotLinkId = slotLinkId.trim(),
            slotLinkName = slotLinkName.trim()
        )

        val updatedList = synchronized(tasksLock) {
            val next = listOf(newTask) + _tasks.value
            _tasks.value = next
            next
        }
        persistTasks(updatedList)
        syncTaskNotification(newTask, force = true)
        pumpQueue()
        return newTask
    }

    /**
     * Enqueues a poster or gallery image download saved cleanly as `<Title> - Poster/Image.jpg`.
     */
    fun enqueueImageDownload(
        imageUrl: String,
        title: String,
        isPoster: Boolean = true,
        imageIndex: Int = 0,
        contentId: String = ""
    ): DownloadTaskItem {
        val cleanUrl = imageUrl.trim()
        val labelSubtitle = when {
            isPoster -> "Poster"
            imageIndex > 1 -> "Image $imageIndex"
            else -> "Image"
        }
        val inAppTitle = ContentFormatters.formatInAppDownloadTitle(title, labelSubtitle)
        val rawFileName = ContentFormatters.buildImageDownloadFileName(
            displayTitle = inAppTitle,
            imageUrl = cleanUrl,
            isPoster = isPoster,
            imageIndex = imageIndex
        )
        val existing = _tasks.value.firstOrNull {
            it.isImage && (
                it.streamUrl == cleanUrl ||
                    (it.fileName == rawFileName && it.status != DownloadStatus.COMPLETED)
                )
        }
        if (existing != null) {
            if (existing.status == DownloadStatus.PAUSED || existing.status == DownloadStatus.FAILED) {
                resumeDownload(existing.id)
                return existing
            }
            if (existing.status != DownloadStatus.COMPLETED || File(existing.filePath).exists()) {
                return existing
            }
            // Stale completed entry whose file no longer exists on disk -> remove and re-enqueue
            removeDownload(existing.id, deleteFile = false)
        }

        val downloadsDir = getDownloadsDirectory()
        val targetFile = resolveUniqueFile(downloadsDir, rawFileName)
        val mimeType = ContentFormatters.resolveDownloadMimeType(targetFile.name)
        val taskId = "img_${System.currentTimeMillis()}_${(1000..9999).random()}"

        val newTask = DownloadTaskItem(
            id = taskId,
            contentId = contentId,
            title = inAppTitle,
            subtitle = labelSubtitle,
            posterUrl = cleanUrl,
            streamUrl = cleanUrl,
            fileName = targetFile.name,
            filePath = targetFile.absolutePath,
            mimeType = mimeType,
            status = DownloadStatus.QUEUED,
            threadCount = 1,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val updatedList = synchronized(tasksLock) {
            val next = listOf(newTask) + _tasks.value
            _tasks.value = next
            next
        }
        persistTasks(updatedList)
        syncTaskNotification(newTask, force = true)
        pumpQueue()
        return newTask
    }

    private fun resolveUniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val base = desiredName.substringBeforeLast(".", desiredName)
        val ext = desiredName.substringAfterLast(".", "")
        var counter = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty()) "${base}_($counter).$ext" else "${base}_($counter)"
            candidate = File(dir, nextName)
            counter++
        }
        return candidate
    }

    fun pauseDownload(id: String) {
        pauseFlags[id]?.set(true)
        networkRetryTaskIds.remove(id)
        activeJobs.remove(id)?.cancel()
        updateTask(id, persist = true) {
            it.copy(
                status = DownloadStatus.PAUSED,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                updatedAt = System.currentTimeMillis()
            )
        }
        pumpQueue()
    }

    fun resumeDownload(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.status == DownloadStatus.DOWNLOADING) return
        pauseFlags[id]?.set(false)
        updateTask(id, persist = true) {
            it.copy(
                status = DownloadStatus.QUEUED,
                errorMessage = null,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                updatedAt = System.currentTimeMillis()
            )
        }
        pumpQueue()
    }

    fun retryDownload(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        pauseFlags[id]?.set(false)
        activeJobs.remove(id)?.cancel()
        val f = File(task.filePath)
        val hasPartialFile = f.exists() && (task.parts.isNotEmpty() || f.length() > 0L)
        if (!hasPartialFile && f.exists()) {
            runCatching { f.delete() }
        }
        val resumedBytes = if (hasPartialFile) {
            if (task.parts.isNotEmpty()) {
                task.parts.sumOf { (it.currentByte - it.startByte).coerceAtLeast(0L) }
            } else {
                f.length()
            }
        } else 0L
        updateTask(id, persist = true) {
            it.copy(
                status = DownloadStatus.QUEUED,
                downloadedBytes = resumedBytes,
                parts = if (hasPartialFile) it.parts else emptyList(),
                errorMessage = null,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                updatedAt = System.currentTimeMillis()
            )
        }
        pumpQueue()
    }

    fun pauseAll() {
        val runningIds = synchronized(tasksLock) {
            _tasks.value
                .filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
                .map { it.id }
        }
        runningIds.forEach { id ->
            pauseFlags[id]?.set(true)
            activeJobs.remove(id)?.cancel()
        }
        val pausedItems = mutableListOf<DownloadTaskItem>()
        val updated = synchronized(tasksLock) {
            val next = _tasks.value.map { item ->
                if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                    item.copy(
                        status = DownloadStatus.PAUSED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        updatedAt = System.currentTimeMillis()
                    ).also { pausedItems.add(it) }
                } else item
            }
            _tasks.value = next
            next
        }
        persistTasks(updated)
        pausedItems.forEach { item ->
            syncTaskNotification(item, force = true)
        }
        if (pausedItems.isEmpty()) {
            reconcileNotifications(force = true)
        }
        syncForegroundServiceState()
    }

    fun resumeAll() {
        val updated = synchronized(tasksLock) {
            val next = _tasks.value.map { item ->
                if (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.FAILED) {
                    pauseFlags[item.id]?.set(false)
                    item.copy(
                        status = DownloadStatus.QUEUED,
                        errorMessage = null,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        updatedAt = System.currentTimeMillis()
                    )
                } else item
            }
            _tasks.value = next
            next
        }
        persistTasks(updated)
        reconcileNotifications(force = true)
        pumpQueue()
    }

    fun removeDownload(id: String, deleteFile: Boolean = true) {
        pauseFlags[id]?.set(true)
        networkRetryTaskIds.remove(id)
        activeJobs.remove(id)?.cancel()
        _extractionStatus.value = _extractionStatus.value - id
        val (target, remaining) = synchronized(tasksLock) {
            val current = _tasks.value
            val found = current.firstOrNull { it.id == id }
            val next = current.filterNot { it.id == id }
            _tasks.value = next
            found to next
        }
        cancelTaskNotification(id)
        if (deleteFile && target != null) {
            runCatching {
                val f = File(target.filePath)
                if (f.exists()) {
                    if (f.isDirectory) f.deleteRecursively() else f.delete()
                }
            }
            deletePublicUriQuietly(target.publicMediaUri)
            runCatching {
                ZipPackManager.deleteExtractedForTask(context, id)
            }
        }
        persistTasks(remaining)
        reconcileNotifications(force = true)
        pumpQueue()
    }

    fun deleteSingleExtractedEpisode(taskId: String, entry: ZipVideoEntry): Boolean {
        val deleted = ZipPackManager.deleteSingleExtractedEntry(context, taskId, entry)
        val hasMore = ZipPackManager.hasExtractedEpisodes(context, taskId)
        if (!hasMore) {
            removeDownload(taskId, deleteFile = true)
        } else {
            val newBytes = ZipPackManager.getExtractedBytesForTask(context, taskId)
            updateTask(taskId, persist = true, notify = false) { prev ->
                prev.copy(
                    downloadedBytes = newBytes,
                    totalBytes = newBytes,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
        return deleted
    }

    fun clearCompleted(deleteFiles: Boolean = false) {
        val (completed, remaining) = synchronized(tasksLock) {
            val current = _tasks.value
            val done = current.filter { it.status == DownloadStatus.COMPLETED }
            val next = current.filterNot { it.status == DownloadStatus.COMPLETED }
            _tasks.value = next
            done to next
        }
        if (deleteFiles) {
            completed.forEach { task ->
                runCatching {
                    val f = File(task.filePath)
                    if (f.exists()) {
                        if (f.isDirectory) f.deleteRecursively() else f.delete()
                    }
                }
                deletePublicUriQuietly(task.publicMediaUri)
                runCatching {
                    ZipPackManager.deleteExtractedForTask(context, task.id)
                }
            }
        }
        persistTasks(remaining)
    }

    fun updateTaskStreamUrl(id: String, newUrl: String) {
        val clean = newUrl.trim()
        if (clean.isEmpty()) return
        updateTask(id, persist = true) {
            it.copy(streamUrl = clean, errorMessage = null)
        }
        resumeDownload(id)
    }

    @Synchronized
    private fun pumpQueue() {
        // Clean up finished jobs
        val finishedKeys = activeJobs.entries.filter { !it.value.isActive }.map { it.key }
        finishedKeys.forEach { activeJobs.remove(it) }

        val maxParallel = _maxConcurrentTasks.value
        val runningCount = activeJobs.size
        if (runningCount < maxParallel) {
            val queuedToStart = _tasks.value
                .filter { it.status == DownloadStatus.QUEUED && !activeJobs.containsKey(it.id) }
                .take(maxParallel - runningCount)

            for (task in queuedToStart) {
                startTaskWorker(task.id)
            }
        }
        syncForegroundServiceState()
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun hasActiveDownloads(): Boolean {
        return activeJobs.isNotEmpty() || synchronized(tasksLock) {
            _tasks.value.any {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
            }
        }
    }

    private fun syncForegroundServiceState() {
        val hasActiveOrQueued = hasActiveDownloads()
        if (hasActiveOrQueued) {
            acquireBackgroundLocks()
            if (!MovizDownloadService.isActive()) {
                runCatching {
                    val serviceIntent = Intent(context, MovizDownloadService::class.java)
                    ContextCompat.startForegroundService(context, serviceIntent)
                }
            }
        } else {
            releaseBackgroundLocks()
            runCatching {
                context.stopService(Intent(context, MovizDownloadService::class.java))
            }
            runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                    ?.cancel(FOREGROUND_NOTIFICATION_ID)
            }
        }
    }

    fun getForegroundServiceNotification(): Pair<Int, android.app.Notification> {
        ensureNotificationChannels()
        val activeTasks = synchronized(tasksLock) {
            _tasks.value.filter {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
            }
        }
        return when {
            activeTasks.size >= 2 -> {
                FOREGROUND_NOTIFICATION_ID to buildGroupSummaryNotification(activeTasks)
            }
            activeTasks.size == 1 -> {
                val (_, notif) = buildTaskNotification(activeTasks.first(), groupKey = null)
                FOREGROUND_NOTIFICATION_ID to notif
            }
            else -> {
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_ROUTE, "downloads")
                }
                val contentPendingIntent = PendingIntent.getActivity(
                    context,
                    FOREGROUND_NOTIFICATION_ID,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val fallback = NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
                    .setSmallIcon(R.drawable.ic_notification_logo)
                    .setContentTitle("Preparing download…")
                    .setContentIntent(contentPendingIntent)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setPriority(NotificationCompat.PRIORITY_MIN)
                    .build()
                FOREGROUND_NOTIFICATION_ID to fallback
            }
        }
    }

    private fun acquireBackgroundLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "MovizNow:HighSpeedDownloadWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(lockMode, "MovizNow:HighSpeedDownloadWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseBackgroundLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        }
        runCatching {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
            wifiLock = null
        }
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openBatteryOptimizationSettings(activityContext: Context) {
        try {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
        } catch (_: Exception) {
            try {
                val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activityContext.startActivity(appDetailsIntent)
            } catch (_: Exception) {}
        }
    }

    private fun startTaskWorker(taskId: String) {
        val pauseFlag = AtomicBoolean(false)
        pauseFlags[taskId] = pauseFlag

        val job = scope.launch {
            try {
                executeDownloadTask(taskId, pauseFlag)
                networkRetryTaskIds.remove(taskId)
            } catch (ce: CancellationException) {
                // Handled by pause / cancel
            } catch (e: Exception) {
                if (!pauseFlag.get()) {
                    val isNetErr = isTransientNetworkError(e)
                    if (isNetErr) {
                        networkRetryTaskIds.add(taskId)
                    }
                    val rawMsg = (e.localizedMessage ?: e.message ?: "").lowercase()
                    val isTimeout = e is java.net.SocketTimeoutException ||
                        e is java.io.InterruptedIOException ||
                        rawMsg.contains("timeout") ||
                        rawMsg.contains("timed out") ||
                        rawMsg.contains("time out")
                    val friendlyMessage = when {
                        isTimeout -> "Connection timed out — waiting for network to auto-retry"
                        isNetErr -> "Network interrupted — waiting for network to auto-retry"
                        e is HttpStatusException && e.code == 404 ->
                            "Link unavailable or expired on servers (HTTP 404) — tap Retry or try another quality"
                        e is HttpStatusException ->
                            "Server error (HTTP ${e.code}) — tap Retry"
                        else -> e.localizedMessage ?: "Download interrupted"
                    }
                    updateTask(taskId, persist = true, forceNotification = true) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            errorMessage = friendlyMessage,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    if (isNetErr) {
                        scope.launch {
                            // Wait for network if currently offline, or wait 4s for connection to stabilize on timeout
                            if (!isNetworkAvailable()) {
                                awaitNetworkAvailable(pauseFlag, maxWaitMs = 600_000L)
                                delay(1500L)
                            } else {
                                delay(4000L)
                                if (!isNetworkAvailable()) {
                                    awaitNetworkAvailable(pauseFlag, maxWaitMs = 600_000L)
                                    delay(1500L)
                                }
                            }
                            val current = _tasks.value.firstOrNull { it.id == taskId }
                            if (isNetworkAvailable() &&
                                !pauseFlag.get() &&
                                current?.status == DownloadStatus.FAILED &&
                                networkRetryTaskIds.contains(taskId)
                            ) {
                                resumeDownload(taskId)
                            }
                        }
                    }
                }
            } finally {
                activeJobs.remove(taskId)
                pumpQueue()
            }
        }
        activeJobs[taskId] = job
    }

    private class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    private data class ProbeResult(
        val requestUrl: String,
        val finalUrl: String,
        val contentLength: Long,
        val supportsRange: Boolean,
        val contentType: String = "",
        val contentDisposition: String = ""
    )

    private fun isRecoverableHttpStatus(code: Int): Boolean {
        return code == 400 || code == 401 || code == 403 || code == 404 || code == 405 || code == 410 || code == 416 || code == 429 || code in 500..599
    }

    private fun isRecoverableDownloadError(t: Throwable?): Boolean {
        var curr = t
        while (curr != null) {
            if (curr is HttpStatusException && isRecoverableHttpStatus(curr.code)) {
                return true
            }
            curr = curr.cause
        }
        return false
    }

    private fun buildOriginReferer(url: String): String? {
        return runCatching {
            val uri = java.net.URI(url)
            val scheme = uri.scheme ?: return@runCatching null
            val host = uri.host ?: return@runCatching null
            "$scheme://$host/"
        }.getOrNull()
    }

    private fun buildCandidateQueue(
        primaryUrl: String,
        fallbackUrls: List<String>
    ): List<String> {
        val rawPool = (listOf(primaryUrl) + fallbackUrls)
            .map { HubcloudExtractor.cleanHref(it) }
            .filter { it.isNotBlank() && !HubcloudExtractor.isNonStreamableUrl(it) }

        val expanded = mutableListOf<String>()
        for (url in rawPool) {
            if (HubcloudExtractor.isExtractablePageUrl(url)) continue
            val isPd = url.contains("pixeldrain", true) ||
                url.contains("pixeldra.in", true) ||
                url.contains("pixel.drain", true)
            if (isPd) {
                val norm = HubcloudExtractor.normalizePixeldrain(url)
                if (norm.isNotBlank() && !expanded.contains(norm)) expanded.add(norm)
                HubcloudExtractor.buildPixeldrainMirrors(url).forEach { m ->
                    if (!expanded.contains(m)) expanded.add(m)
                }
            } else {
                if (!expanded.contains(url)) expanded.add(url)
            }
        }
        return expanded
    }

    private suspend fun probeServer(
        url: String,
        isImage: Boolean,
        pauseFlag: AtomicBoolean,
        gofilePageUrl: String? = null
    ): ProbeResult {
        var cleanUrl = HubcloudExtractor.cleanHref(url)
        var didRefreshGofile = false
        val isGofileInputPage = GofileResolver.isGofilePageUrl(cleanUrl)
        val gofileOriginPage = when {
            isGofileInputPage -> GofileResolver.canonicalPageUrl(cleanUrl)
            !gofilePageUrl.isNullOrBlank() && GofileResolver.isGofilePageUrl(gofilePageUrl) ->
                GofileResolver.canonicalPageUrl(gofilePageUrl)
            else -> GofileResolver.getSessionForCdnUrl(cleanUrl)?.pageUrl
        }

        // Resolve page URL OR re-resolve expired/missing-session CDN URL after restart
        if (isGofileInputPage || (GofileResolver.isGofileCdnUrl(cleanUrl) && GofileResolver.getSessionForCdnUrl(cleanUrl) == null && gofileOriginPage != null)) {
            val session = GofileResolver.resolve(gofileOriginPage ?: cleanUrl, force = false)
                ?: throw HttpStatusException(404, "GoFile link unavailable or expired")
            cleanUrl = session.directUrl
            didRefreshGofile = true
        }

        val originReferer = if (GofileResolver.isGofileCdnUrl(cleanUrl)) {
            "https://gofile.io/"
        } else {
            buildOriginReferer(cleanUrl)
        }
        var attempt = 0
        while (true) {
            try {
                if (!isNetworkAvailable()) {
                    awaitNetworkAvailable(pauseFlag, maxWaitMs = 180_000L)
                }
                val gofileHeaders = GofileResolver.getHeadersForUrl(cleanUrl)
                val req = Request.Builder()
                    .url(cleanUrl)
                    .header("User-Agent", gofileHeaders["User-Agent"] ?: USER_AGENT)
                    .header("Accept", "*/*")
                    .header("Range", "bytes=0-0")
                    .header("Accept-Encoding", "identity")
                    .apply {
                        if (originReferer != null) header("Referer", originReferer)
                        gofileHeaders["Cookie"]?.let { header("Cookie", it) }
                    }
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val finalUrl = resp.request.url.toString()
                    val respContentType = resp.header("Content-Type").orEmpty()
                    val respDisposition = resp.header("Content-Disposition").orEmpty()

                    // GoFile expired-link / missing-token auto-refresh (CDN redirects to gofile.io/d/ HTML or returns 401/403/404)
                    val gofileLooksExpired = GofileResolver.isGofileCdnUrl(cleanUrl) && (
                        resp.code in listOf(301, 302, 401, 403, 404, 410) ||
                            respContentType.contains("text/html", ignoreCase = true) ||
                            GofileResolver.isGofilePageUrl(finalUrl)
                        )
                    if (gofileLooksExpired && !didRefreshGofile && gofileOriginPage != null) {
                        didRefreshGofile = true
                        GofileResolver.invalidate(cleanUrl)
                        val refreshed = GofileResolver.resolve(gofileOriginPage, force = true)
                        if (refreshed != null) {
                            cleanUrl = refreshed.directUrl
                            continue
                        }
                    }

                    // Many CDNs / Cloudflare workers / Pixeldrain edges reject Range: bytes=0-0 with 400/403/404/405/416/501.
                    // Always fall back to a plain GET (no Range) on the original canonical URL before failing!
                    if (resp.code == 416 || resp.code == 400 || resp.code == 403 || resp.code == 404 || resp.code == 405 || resp.code == 501) {
                        val fallbackHeaders = GofileResolver.getHeadersForUrl(cleanUrl)
                        val fallbackReq = Request.Builder()
                            .url(cleanUrl)
                            .header("User-Agent", fallbackHeaders["User-Agent"] ?: USER_AGENT)
                            .header("Accept", "*/*")
                            .header("Accept-Encoding", "identity")
                            .apply {
                                if (originReferer != null) header("Referer", originReferer)
                                fallbackHeaders["Cookie"]?.let { header("Cookie", it) }
                            }
                            .get()
                            .build()
                        httpClient.newCall(fallbackReq).execute().use { fbResp ->
                            val fbFinalUrl = fbResp.request.url.toString()
                            val fbCt = fbResp.header("Content-Type").orEmpty()
                            val fbDisp = fbResp.header("Content-Disposition").orEmpty()
                            if (!fbResp.isSuccessful) {
                                throw HttpStatusException(fbResp.code, "Server returned HTTP ${fbResp.code}")
                            }
                            if (!isImage && fbCt.contains("text/html", ignoreCase = true)) {
                                throw HttpStatusException(404, "Server returned HTML page instead of media stream")
                            }
                            val fbLen = fbResp.header("Content-Length")?.toLongOrNull() ?: -1L
                            val fbAcceptRanges = fbResp.header("Accept-Ranges").orEmpty()
                            return ProbeResult(
                                requestUrl = cleanUrl,
                                finalUrl = fbFinalUrl,
                                contentLength = fbLen,
                                supportsRange = fbAcceptRanges.equals("bytes", ignoreCase = true) && fbLen > 0L,
                                contentType = fbCt,
                                contentDisposition = fbDisp
                            )
                        }
                    }

                    if (!resp.isSuccessful && resp.code != 206) {
                        throw HttpStatusException(resp.code, "Server returned HTTP ${resp.code}")
                    }
                    if (!isImage && respContentType.contains("text/html", ignoreCase = true)) {
                        throw HttpStatusException(404, "Server returned HTML page instead of media stream")
                    }

                    val code = resp.code
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val acceptRanges = resp.header("Accept-Ranges").orEmpty()

                    if (code == 206 && contentRange.contains("/")) {
                        val totalStr = contentRange.substringAfterLast("/").trim()
                        val total = totalStr.toLongOrNull() ?: -1L
                        if (total > 0L) {
                            return ProbeResult(
                                requestUrl = cleanUrl,
                                finalUrl = finalUrl,
                                contentLength = total,
                                supportsRange = true,
                                contentType = respContentType,
                                contentDisposition = respDisposition
                            )
                        }
                    }

                    val bodyLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val supportsRange = code == 206 || acceptRanges.equals("bytes", ignoreCase = true)
                    return ProbeResult(
                        requestUrl = cleanUrl,
                        finalUrl = finalUrl,
                        contentLength = bodyLen,
                        supportsRange = supportsRange && bodyLen > 0L,
                        contentType = respContentType,
                        contentDisposition = respDisposition
                    )
                }
            } catch (e: Exception) {
                runCatching { httpClient.connectionPool.evictAll() }
                if (pauseFlag.get() || e is HttpStatusException || !isTransientNetworkError(e)) {
                    throw e
                }
                if (!isNetworkAvailable()) {
                    val restored = awaitNetworkAvailable(pauseFlag, maxWaitMs = 180_000L)
                    if (!restored) throw e
                    attempt = 0
                } else {
                    attempt++
                    if (attempt >= 8) {
                        throw e
                    }
                    delay(1200L * attempt.coerceAtMost(5))
                }
            }
        }
    }

    private suspend fun executeDownloadTask(taskId: String, pauseFlag: AtomicBoolean) = coroutineScope {
        var currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: return@coroutineScope
        var targetFile = File(currentTask.filePath)
        targetFile.parentFile?.mkdirs()

        updateTask(taskId, persist = true) {
            it.copy(
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                speedBytesPerSec = 0L,
                updatedAt = System.currentTimeMillis()
            )
        }

        val attemptedUrls = linkedSetOf<String>()
        var candidateQueue = buildCandidateQueue(currentTask.streamUrl, currentTask.fallbackUrls).toMutableList()
        val slotScopeEnum = LinkSlotScope.entries.firstOrNull {
            it.apiValue.equals(currentTask.slotScope.trim(), ignoreCase = true)
        }
        val slotDescriptor = if (slotScopeEnum != null && currentTask.contentId.isNotBlank()) {
            LinkSlotDescriptor(
                scope = slotScopeEnum,
                seasonNumber = currentTask.slotSeasonNumber,
                episodeNumber = currentTask.slotEpisodeNumber,
                linkIndex = currentTask.slotLinkIndex,
                linkId = currentTask.slotLinkId.trim().takeIf { it.isNotEmpty() },
                linkName = currentTask.slotLinkName.trim().ifBlank { currentTask.subtitle.trim() }.takeIf { it.isNotEmpty() },
                isVcloudName = currentTask.slotLinkName.contains("vcloud", ignoreCase = true)
            )
        } else null
        val extractionSource = currentTask.sourceUrl.trim().takeUnless {
            CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it)
        }.orEmpty()
        var didForceReextract = false

        // If no direct URLs exist yet, extract via R2 slot first (or non-HubCloud direct sourceUrl)
        if (candidateQueue.isEmpty() && !currentTask.isImage && (slotDescriptor != null || extractionSource.isNotBlank())) {
            val extracted = withContext(Dispatchers.IO) {
                if (slotDescriptor != null) {
                    StreamExtractor.extractCatalogSlot(currentTask.contentId, slotDescriptor, force = false).let { firstRes ->
                        if (StreamExtractor.hasValidExtractedStream(firstRes, "")) firstRes
                        else StreamExtractor.extractCatalogSlot(currentTask.contentId, slotDescriptor, force = true)
                    }
                } else {
                    StreamExtractor.extractStream(extractionSource, force = false).let { firstRes ->
                        if (firstRes.isSuccess && (firstRes.candidates.isNotEmpty() || !firstRes.directUrl.isNullOrBlank())) firstRes
                        else StreamExtractor.extractStream(extractionSource, force = true)
                    }
                }
            }
            didForceReextract = true
            val sortedCands = StreamExtractor.sortStreamCandidates(extracted.candidates).map { it.url }
            val bestUrl = StreamExtractor.pickBestStreamUrl(extracted, extractionSource)
            val refreshedQueue = buildCandidateQueue(bestUrl, sortedCands)
            if (refreshedQueue.isNotEmpty()) {
                candidateQueue = refreshedQueue.toMutableList()
                updateTask(taskId, persist = true, notify = false) {
                    it.copy(
                        streamUrl = refreshedQueue.first(),
                        sourceUrl = extractionSource,
                        fallbackUrls = refreshedQueue.drop(1)
                    )
                }
                currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: currentTask
            }
        }

        if (candidateQueue.isEmpty()) {
            candidateQueue.add(HubcloudExtractor.cleanHref(currentTask.streamUrl))
        }

        var lastError: Exception? = null
        var completedSuccessfully = false

        while (!pauseFlag.get() && !completedSuccessfully) {
            val nextUrl = candidateQueue.firstOrNull { !attemptedUrls.contains(it) }
            if (nextUrl == null) {
                // Every known candidate returned HTTP 404/403/410/5xx -> re-extract fresh URLs via R2 slot or direct source once!
                if (!didForceReextract && !currentTask.isImage && (slotDescriptor != null || extractionSource.isNotBlank())) {
                    didForceReextract = true
                    val fresh = withContext(Dispatchers.IO) {
                        if (slotDescriptor != null) {
                            StreamExtractor.extractCatalogSlot(currentTask.contentId, slotDescriptor, force = true)
                        } else {
                            StreamExtractor.extractStream(extractionSource, force = true)
                        }
                    }
                    val freshCands = StreamExtractor.sortStreamCandidates(fresh.candidates).map { it.url }
                    val freshBest = StreamExtractor.pickBestStreamUrl(fresh, extractionSource)
                    val freshQueue = buildCandidateQueue(freshBest, freshCands)
                    freshQueue.forEach { u ->
                        if (!candidateQueue.contains(u)) candidateQueue.add(u)
                    }
                    val freshlyAdded = candidateQueue.firstOrNull { !attemptedUrls.contains(it) }
                    if (freshlyAdded != null) {
                        continue
                    }
                }
                throw lastError ?: HttpStatusException(404, "Download link unavailable (HTTP 404)")
            }

            attemptedUrls.add(nextUrl)

            try {
                // Step 1: Probe URL (always probe when switching mirror or missing metadata; fast skip ONLY if using original saved URL with partial ranges)
                val isGofileMissingSession = GofileResolver.isGofileCdnUrl(nextUrl) &&
                    GofileResolver.getSessionForCdnUrl(nextUrl) == null
                val isResumingOriginalSameUrl = nextUrl == currentTask.streamUrl &&
                    !isGofileMissingSession &&
                    attemptedUrls.size == 1 &&
                    currentTask.totalBytes > 0L &&
                    currentTask.parts.isNotEmpty() &&
                    targetFile.exists()

                val probe = if (isResumingOriginalSameUrl) {
                    ProbeResult(
                        requestUrl = nextUrl,
                        finalUrl = nextUrl,
                        contentLength = currentTask.totalBytes,
                        supportsRange = currentTask.supportsRange
                    )
                } else {
                    probeServer(
                        url = nextUrl,
                        isImage = currentTask.isImage,
                        pauseFlag = pauseFlag,
                        gofilePageUrl = currentTask.sourceUrl.takeIf { GofileResolver.isGofilePageUrl(it) }
                    )
                }

                // Auto-detect ZIP archive from HTTP headers if file hasn't started writing bytes yet
                val headersIndicateZip = !currentTask.isImage && (
                    probe.contentType.contains("zip", ignoreCase = true) ||
                        probe.contentDisposition.contains(".zip", ignoreCase = true) ||
                        probe.finalUrl.substringBefore('?').endsWith(".zip", ignoreCase = true)
                    )
                if (headersIndicateZip && !currentTask.isZip && targetFile.length() == 0L) {
                    val newName = if (currentTask.fileName.contains('.')) {
                        currentTask.fileName.substringBeforeLast('.') + ".zip"
                    } else {
                        currentTask.fileName + ".zip"
                    }
                    val renamedFile = resolveUniqueFile(getDownloadsDirectory(), newName)
                    if (targetFile.exists()) {
                        runCatching { targetFile.renameTo(renamedFile) }
                    }
                    targetFile = renamedFile
                    updateTask(taskId, persist = true, notify = false) {
                        it.copy(
                            isZipPack = true,
                            fileName = renamedFile.name,
                            filePath = renamedFile.absolutePath,
                            mimeType = "application/zip"
                        )
                    }
                    currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: currentTask
                }

                // Persist active working URL if switched to fallback mirror
                if (probe.requestUrl != currentTask.streamUrl) {
                    updateTask(taskId, persist = true, notify = false) {
                        it.copy(streamUrl = probe.requestUrl)
                    }
                    currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: currentTask
                }

                val totalBytes = probe.contentLength
                val canMultipart = probe.supportsRange && totalBytes >= MIN_MULTIPART_SIZE_BYTES
                val configuredThreads = _threadsPerTask.value.coerceIn(1, 8)
                val desiredThreads = if (canMultipart) configuredThreads else 1

                val canReuseExistingMultipart = canMultipart &&
                    currentTask.parts.isNotEmpty() &&
                    currentTask.totalBytes == totalBytes &&
                    targetFile.exists() &&
                    (currentTask.parts.size == desiredThreads ||
                        currentTask.parts.drop(1).any { it.currentByte > it.startByte })

                // Step 2: Prepare or restore byte ranges
                val partRanges: List<DownloadPartRange> = if (canReuseExistingMultipart) {
                    currentTask.parts
                } else if (canMultipart) {
                    val firstPartProgress = if (
                        targetFile.exists() &&
                        currentTask.totalBytes == totalBytes &&
                        currentTask.parts.isNotEmpty() &&
                        currentTask.parts.drop(1).all { it.currentByte <= it.startByte }
                    ) {
                        currentTask.parts.first().currentByte.coerceIn(0L, totalBytes)
                    } else {
                        0L
                    }
                    RandomAccessFile(targetFile, "rw").use { raf ->
                        raf.setLength(totalBytes)
                    }
                    val chunkSize = totalBytes / desiredThreads
                    (0 until desiredThreads).map { idx ->
                        val start = idx * chunkSize
                        val end = if (idx == desiredThreads - 1) totalBytes - 1 else (start + chunkSize - 1)
                        val current = if (idx == 0 && firstPartProgress > start) {
                            firstPartProgress.coerceAtMost(end + 1)
                        } else {
                            start
                        }
                        DownloadPartRange(
                            index = idx,
                            startByte = start,
                            endByte = end,
                            currentByte = current
                        )
                    }
                } else {
                    // Single-stream mirror fallback: only reuse existing bytes if server reports exact matching total size and Range is supported
                    val canResumeSingle = probe.supportsRange &&
                        totalBytes > 0L &&
                        currentTask.totalBytes == totalBytes &&
                        targetFile.exists() &&
                        targetFile.length() in 1L..totalBytes
                    val existingLen = if (canResumeSingle) targetFile.length() else 0L
                    if (!canResumeSingle && targetFile.exists() && targetFile.length() > 0L) {
                        runCatching {
                            RandomAccessFile(targetFile, "rw").use { it.setLength(0L) }
                        }
                    }
                    listOf(
                        DownloadPartRange(
                            index = 0,
                            startByte = 0L,
                            endByte = if (totalBytes > 0L) totalBytes - 1 else -1L,
                            currentByte = existingLen
                        )
                    )
                }

                val effectiveThreadCount = partRanges.size
                val partCurrentPositions = LongArray(partRanges.size) { idx -> partRanges[idx].currentByte }
                val initialDownloaded = partRanges.sumOf { (it.currentByte - it.startByte).coerceAtLeast(0L) }
                val totalDownloadedAtomic = AtomicLong(initialDownloaded)

                updateTask(taskId, persist = true) {
                    it.copy(
                        totalBytes = totalBytes.coerceAtLeast(0L),
                        downloadedBytes = initialDownloaded,
                        supportsRange = probe.supportsRange,
                        threadCount = effectiveThreadCount,
                        parts = partRanges
                    )
                }
                currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: currentTask

                // Step 3: Progress & 3-second sliding-window speed ticker job
                val speedWindow = ArrayDeque<Pair<Long, Long>>()
                speedWindow.addLast(System.currentTimeMillis() to initialDownloaded)
                var smoothedSpeed = 0L
                var tickCounter = 0

                val tickerJob = launch {
                    while (isActive && !pauseFlag.get()) {
                        delay(500L)
                        val now = System.currentTimeMillis()
                        val currentBytes = totalDownloadedAtomic.get()
                        speedWindow.addLast(now to currentBytes)
                        while (speedWindow.size > 2 && now - speedWindow.first().first > 3000L) {
                            speedWindow.removeFirst()
                        }
                        val oldestSample = speedWindow.first()
                        val windowElapsedMs = (now - oldestSample.first).coerceAtLeast(1L)
                        val windowDeltaBytes = (currentBytes - oldestSample.second).coerceAtLeast(0L)
                        val windowSpeed = (windowDeltaBytes * 1000L) / windowElapsedMs

                        smoothedSpeed = if (smoothedSpeed == 0L) {
                            windowSpeed
                        } else {
                            ((smoothedSpeed * 75 + windowSpeed * 25) / 100)
                        }

                        val eta = if (totalBytes > currentBytes && smoothedSpeed > 0L) {
                            (totalBytes - currentBytes) / smoothedSpeed
                        } else -1L

                        val snapshotParts = partRanges.mapIndexed { idx, p ->
                            p.copy(currentByte = partCurrentPositions[idx])
                        }
                        tickCounter++
                        val shouldPersist = (tickCounter % 4 == 0)
                        val shouldNotify = (tickCounter % 2 == 0)

                        updateTask(taskId, persist = shouldPersist, forceNotification = shouldNotify) { item ->
                            if (item.status != DownloadStatus.DOWNLOADING) item
                            else item.copy(
                                downloadedBytes = currentBytes,
                                totalBytes = if (totalBytes > 0L) totalBytes else item.totalBytes,
                                speedBytesPerSec = smoothedSpeed.coerceAtLeast(0L),
                                etaSeconds = eta,
                                parts = snapshotParts,
                                updatedAt = now
                            )
                        }
                    }
                }

                try {
                    // Step 4: Launch parallel range workers using canonical requestUrl (avoiding expired single-use redirect URLs)
                    val workerJobs = partRanges.mapIndexed { idx, part ->
                        async(Dispatchers.IO) {
                            downloadPartWorker(
                                primaryUrl = probe.requestUrl,
                                fallbackRedirectUrl = probe.finalUrl.takeIf { it.isNotBlank() && it != probe.requestUrl },
                                isImage = currentTask.isImage,
                                targetFile = targetFile,
                                part = part,
                                supportsRange = probe.supportsRange,
                                pauseFlag = pauseFlag,
                                onBytesRead = { delta, newCurrentByte ->
                                    partCurrentPositions[idx] = newCurrentByte
                                    totalDownloadedAtomic.addAndGet(delta)
                                }
                            )
                        }
                    }
                    workerJobs.awaitAll()
                } finally {
                    tickerJob.cancel()
                    val latestParts = partRanges.mapIndexed { idx, p ->
                        p.copy(currentByte = partCurrentPositions[idx])
                    }
                    updateTask(taskId, persist = true, forceNotification = false, notify = false) {
                        it.copy(
                            downloadedBytes = totalDownloadedAtomic.get(),
                            parts = latestParts,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    currentTask = _tasks.value.firstOrNull { it.id == taskId } ?: currentTask
                }

                if (pauseFlag.get()) {
                    val savedParts = partRanges.mapIndexed { idx, p ->
                        p.copy(currentByte = partCurrentPositions[idx])
                    }
                    updateTask(taskId, persist = true, forceNotification = true) {
                        it.copy(
                            status = DownloadStatus.PAUSED,
                            downloadedBytes = totalDownloadedAtomic.get(),
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            parts = savedParts,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    return@coroutineScope
                }

                // Step 5: Completed! Auto-rename with MovizNow clean scheme, auto-extract ZIP (and delete .zip), and export to public Downloads folder
                val finalParts = partRanges.mapIndexed { idx, p ->
                    p.copy(currentByte = if (p.endByte >= 0L) p.endByte + 1 else partCurrentPositions[idx])
                }
                val detectedZip = !currentTask.isImage && (currentTask.isZip || ZipPackManager.isZipFile(targetFile))
                val renamedTask = autoRenameCompletedFileAndExport(currentTask, targetFile, detectedZip = detectedZip)
                val renamedFile = File(renamedTask.filePath)

                if (detectedZip && renamedFile.exists() && renamedFile.isFile) {
                    val (matchedContent, epTitles) = resolveCatalogSeriesAndEpisodeTitles(
                        renamedTask.contentId,
                        renamedTask.title,
                        renamedTask.subtitle
                    )
                    val seriesDisplay = matchedContent?.title?.let { ContentFormatters.cleanSeriesBaseTitle(it) }
                        ?.ifBlank { ContentFormatters.cleanSeriesBaseTitle(renamedTask.title, renamedTask.subtitle) }
                        ?: ContentFormatters.cleanSeriesBaseTitle(renamedTask.title, renamedTask.subtitle)
                    val cleanQuality = ContentFormatters.extractCleanZipQuality(
                        qualityLabel = renamedTask.subtitle,
                        rawFileName = renamedFile.name,
                        fallbackQuality = matchedContent?.quality.orEmpty()
                    )

                    _extractionStatus.value = _extractionStatus.value + (taskId to (0 to "Extracting episodes…"))
                    updateTask(taskId, persist = false, forceNotification = true) {
                        renamedTask.copy(
                            status = DownloadStatus.DOWNLOADING,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            parts = finalParts,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    var lastExtractNotifyAt = 0L
                    val extractRes = try {
                        ZipPackManager.extractAllEntriesFromZip(
                            context = context,
                            zipFile = renamedFile,
                            taskId = taskId,
                            fallbackTitle = "${renamedTask.title} ${renamedTask.subtitle}",
                            seriesTitle = seriesDisplay,
                            qualityLabel = cleanQuality,
                            catalogEpisodeTitles = epTitles,
                            onEntryProgress = { idx, total, pct, tag ->
                                val label = "Extracting $tag ($idx/$total)…"
                                _extractionStatus.value = _extractionStatus.value + (taskId to (pct to label))
                                val now = System.currentTimeMillis()
                                if (now - lastExtractNotifyAt >= 900L) {
                                    lastExtractNotifyAt = now
                                    _tasks.value.firstOrNull { it.id == taskId }?.let { t ->
                                        syncTaskNotification(t, force = true)
                                    }
                                }
                            }
                        )
                    } finally {
                        _extractionStatus.value = _extractionStatus.value - taskId
                    }

                    if (extractRes.successCount > 0 && extractRes.extractedFiles.any { it.exists() && it.length() > 0L }) {
                        // Delete the source .zip file now that all episodes are extracted and exported cleanly
                        deletePublicUriQuietly(renamedTask.publicMediaUri)
                        cleanupLegacyZipArchiveInPublicDownloads(
                            candidateNames = listOf(currentTask.fileName, targetFile.name, renamedTask.fileName, renamedFile.name),
                            expectedSize = renamedFile.length()
                        )
                        runCatching { if (renamedFile.exists()) renamedFile.delete() }
                        ZipPackManager.clearInspectCacheForTask(taskId)
                        val extractedDir = ZipPackManager.getExtractedDir(context, taskId)
                        val totalExtractedBytes = ZipPackManager.getExtractedBytesForTask(context, taskId)
                        val safeSeriesFolder = sanitizeFolderSegment(seriesDisplay)

                        updateTask(taskId, persist = true, forceNotification = true) {
                            renamedTask.copy(
                                contentId = matchedContent?.id?.takeIf { c -> c.isNotBlank() } ?: it.contentId,
                                title = seriesDisplay.ifBlank { renamedTask.title },
                                subtitle = cleanQuality.ifBlank { renamedTask.subtitle },
                                isZipPack = true,
                                fileName = safeSeriesFolder,
                                filePath = extractedDir.absolutePath,
                                mimeType = "inode/directory",
                                publicMediaUri = null,
                                status = DownloadStatus.COMPLETED,
                                downloadedBytes = totalExtractedBytes,
                                totalBytes = totalExtractedBytes,
                                speedBytesPerSec = 0L,
                                etaSeconds = 0L,
                                parts = finalParts,
                                errorMessage = null,
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    } else {
                        // Fallback: archive had no video entries — keep ZIP file and export to MovizNow ZIP folder
                        val finalSize = renamedFile.length().coerceAtLeast(totalDownloadedAtomic.get())
                        val exportedZipUri = exportToPublicDownloadsIfPossible(
                            sourceFile = renamedFile,
                            displayName = renamedFile.name,
                            mimeType = "application/zip",
                            downloadSubFolder = "MovizNow/MovizNow ZIP",
                            legacyCandidateNames = listOf(currentTask.fileName, targetFile.name, renamedTask.fileName, renamedFile.name),
                            oldPublicUri = currentTask.publicMediaUri
                        )
                        updateTask(taskId, persist = true, forceNotification = true) {
                            renamedTask.copy(
                                status = DownloadStatus.COMPLETED,
                                downloadedBytes = finalSize,
                                totalBytes = finalSize,
                                speedBytesPerSec = 0L,
                                etaSeconds = 0L,
                                publicMediaUri = exportedZipUri?.toString(),
                                parts = finalParts,
                                errorMessage = null,
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                } else {
                    val finalSize = renamedFile.length().coerceAtLeast(totalDownloadedAtomic.get())
                    updateTask(taskId, persist = true, forceNotification = true) {
                        renamedTask.copy(
                            status = DownloadStatus.COMPLETED,
                            downloadedBytes = finalSize,
                            totalBytes = finalSize,
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            parts = finalParts,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
                completedSuccessfully = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (pauseFlag.get()) return@coroutineScope
                lastError = e
                if (isRecoverableDownloadError(e)) {
                    // Try next fallback server or forced re-extraction via sourceUrl before failing
                    continue
                }
                throw e
            }
        }
    }

    private suspend fun downloadPartWorker(
        primaryUrl: String,
        fallbackRedirectUrl: String?,
        isImage: Boolean,
        targetFile: File,
        part: DownloadPartRange,
        supportsRange: Boolean,
        pauseFlag: AtomicBoolean,
        onBytesRead: (delta: Long, newCurrentByte: Long) -> Unit
    ) {
        if (part.endByte >= 0L && part.currentByte > part.endByte) {
            return // This segment is already complete
        }

        var activeRequestUrl = primaryUrl
        var triedRedirectUrlFallback = false
        val originReferer = if (GofileResolver.isGofileCdnUrl(primaryUrl)) {
            "https://gofile.io/"
        } else {
            buildOriginReferer(primaryUrl)
        }
        var currentByteOffset = part.currentByte
        var consecutiveZeroByteFailures = 0
        val maxConsecutiveFailures = 12

        while (!pauseFlag.get() && (part.endByte < 0L || currentByteOffset <= part.endByte)) {
            var bytesReadThisConnection = 0L
            try {
                if (!isNetworkAvailable()) {
                    awaitNetworkAvailable(pauseFlag, maxWaitMs = 180_000L)
                    if (pauseFlag.get()) break
                }

                val gofileHeaders = GofileResolver.getHeadersForUrl(activeRequestUrl)
                val reqBuilder = Request.Builder()
                    .url(activeRequestUrl)
                    .header("User-Agent", gofileHeaders["User-Agent"] ?: USER_AGENT)
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                    .header("Connection", "keep-alive")
                if (originReferer != null) {
                    reqBuilder.header("Referer", originReferer)
                }
                gofileHeaders["Cookie"]?.let {
                    reqBuilder.header("Cookie", it)
                }

                val shouldSendRange = supportsRange || currentByteOffset > 0L || part.startByte > 0L
                if (shouldSendRange) {
                    val rangeHeader = if (part.endByte >= 0L) {
                        "bytes=$currentByteOffset-${part.endByte}"
                    } else {
                        "bytes=$currentByteOffset-"
                    }
                    reqBuilder.header("Range", rangeHeader)
                }

                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        if (!triedRedirectUrlFallback &&
                            fallbackRedirectUrl != null &&
                            isRecoverableHttpStatus(response.code)
                        ) {
                            triedRedirectUrlFallback = true
                            activeRequestUrl = fallbackRedirectUrl
                            return@use
                        }
                        throw HttpStatusException(response.code, "HTTP ${response.code} while downloading segment ${part.index + 1}")
                    }
                    val respCt = response.header("Content-Type").orEmpty()
                    if (!isImage && respCt.contains("text/html", ignoreCase = true)) {
                        throw HttpStatusException(404, "Server returned HTML page while downloading segment ${part.index + 1}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty response stream")
                    val input = BufferedInputStream(body.byteStream(), BUFFER_SIZE)

                    RandomAccessFile(targetFile, "rw").use { raf ->
                        val isPartial = response.code == 206
                        if (!isPartial && currentByteOffset > part.startByte) {
                            // Server ignored Range header and restarted from 0
                            val rollback = currentByteOffset - part.startByte
                            currentByteOffset = part.startByte
                            onBytesRead(-rollback, currentByteOffset)
                        }
                        var writeOffset = if (isPartial) currentByteOffset else 0L
                        raf.seek(writeOffset)

                        val buffer = ByteArray(BUFFER_SIZE)
                        while (!pauseFlag.get()) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            val maxAllowed = if (part.endByte >= 0L) {
                                ((part.endByte + 1) - writeOffset).coerceAtLeast(0L).toInt()
                            } else read
                            val bytesToWrite = minOf(read, maxAllowed)
                            if (bytesToWrite <= 0) break

                            raf.write(buffer, 0, bytesToWrite)
                            writeOffset += bytesToWrite
                            currentByteOffset = writeOffset
                            bytesReadThisConnection += bytesToWrite.toLong()
                            // Any successful data transfer resets consecutive failure count
                            consecutiveZeroByteFailures = 0
                            onBytesRead(bytesToWrite.toLong(), writeOffset)

                            if (part.endByte >= 0L && writeOffset > part.endByte) {
                                break
                            }
                        }
                    }
                }

                // Loop back if we just switched to fallbackRedirectUrl before any bytes were read, otherwise exit if complete
                if (triedRedirectUrlFallback && bytesReadThisConnection == 0L && activeRequestUrl == fallbackRedirectUrl) {
                    continue
                }

                // If non-ranged stream or finished whole byte range, exit retry loop
                if (part.endByte < 0L || currentByteOffset > part.endByte || pauseFlag.get()) {
                    break
                }
            } catch (e: Exception) {
                if (pauseFlag.get()) break
                // Evict stale sockets on "Software caused connection abort", socket reset, or timeout
                runCatching { httpClient.connectionPool.evictAll() }

                if (e is HttpStatusException) {
                    throw e
                }

                // If we actually received bytes before the socket aborted/timed out, reset consecutive failure counter
                if (bytesReadThisConnection > 0L) {
                    consecutiveZeroByteFailures = 0
                } else {
                    consecutiveZeroByteFailures++
                }

                if (!isTransientNetworkError(e) || consecutiveZeroByteFailures >= maxConsecutiveFailures) {
                    throw e
                }

                if (!isNetworkAvailable()) {
                    // Network dropped (e.g. Wi-Fi to Mobile Data handoff or temporary signal loss):
                    // wait for network restore without exhausting retries.
                    val restored = awaitNetworkAvailable(pauseFlag, maxWaitMs = 180_000L)
                    if (!restored && consecutiveZeroByteFailures >= maxConsecutiveFailures) {
                        throw e
                    }
                    consecutiveZeroByteFailures = 0
                } else {
                    val backoffMs = (1000L * consecutiveZeroByteFailures.coerceIn(1, 6))
                    delay(backoffMs)
                }
            }
        }
    }

    fun exportExtractedEpisodeToPublicDownloads(
        sourceFile: File,
        seriesTitle: String,
        seasonEpisodeTag: String,
        qualityLabel: String = "",
        originalEntryFileName: String = "",
        preferredExportFileName: String = ""
    ): Uri? {
        if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) return null
        val effectiveQuality = ContentFormatters.extractCleanZipQuality(
            qualityLabel = qualityLabel,
            rawFileName = originalEntryFileName.ifBlank { sourceFile.name }
        )

        val cleanSeries = ContentFormatters.cleanSeriesBaseTitle(seriesTitle, qualityLabel)
            .ifBlank { ContentFormatters.formatInAppDownloadTitle(seriesTitle, qualityLabel) }
        val contactNumber = resolveSupportContactNumber()
        val exportedFileName = if (preferredExportFileName.isNotBlank()) {
            ContentFormatters.buildDownloadFileName(
                displayTitle = preferredExportFileName,
                streamUrl = originalEntryFileName.ifBlank { sourceFile.name },
                linkName = effectiveQuality,
                forceMkvForVideo = true,
                forceZip = false,
                contactNumber = contactNumber
            )
        } else {
            val episodeTitle = ContentFormatters.formatZipEpisodeDisplayTitle(
                seriesTitle = cleanSeries,
                seasonNumber = ContentFormatters.extractSeasonEpisodePair("$seasonEpisodeTag $originalEntryFileName")?.first ?: 1,
                episodeNumber = ContentFormatters.extractSeasonEpisodePair("$seasonEpisodeTag $originalEntryFileName")?.second,
                seasonEpisodeTag = seasonEpisodeTag,
                qualityLabel = effectiveQuality,
                rawFileName = originalEntryFileName.ifBlank { sourceFile.name }
            )
            ContentFormatters.buildDownloadFileName(
                displayTitle = episodeTitle,
                streamUrl = originalEntryFileName.ifBlank { sourceFile.name },
                linkName = effectiveQuality,
                forceMkvForVideo = true,
                forceZip = false,
                contactNumber = contactNumber
            )
        }
        val mimeType = ContentFormatters.resolveDownloadMimeType(exportedFileName)
        val safeSeriesFolder = sanitizeFolderSegment(cleanSeries)
        // Save all seasons directly inside the same Series folder (no Season 1 / Season N subfolders)
        val seriesSubFolder = "MovizNow/MovizNow Series/$safeSeriesFolder"
        val legacyCandidates = listOf(
            exportedFileName,
            sourceFile.name,
            preferredExportFileName,
            originalEntryFileName,
            File(originalEntryFileName.replace('\\', '/')).name
        ).filter { it.isNotBlank() }.distinct()
        return exportToPublicDownloadsIfPossible(
            sourceFile = sourceFile,
            displayName = exportedFileName,
            mimeType = mimeType,
            downloadSubFolder = seriesSubFolder,
            legacyCandidateNames = legacyCandidates,
            legacySeriesFolderName = safeSeriesFolder
        )
    }

    private fun resolvePublicDownloadsSubFolder(task: DownloadTaskItem): String {
        val isZip = task.isZip ||
            task.mimeType.contains("zip", ignoreCase = true) ||
            task.fileName.endsWith(".zip", ignoreCase = true)
        if (isZip) return "MovizNow/MovizNow ZIP"

        val isMkvSeasonPack = task.isMkvPack ||
            task.contentKey.startsWith("pack_", ignoreCase = true)
        if (isMkvSeasonPack) return "MovizNow/MovizNow MKV"

        if (isSeriesEpisodeTask(task)) {
            val seriesBase = resolveSeriesBaseTitleForTask(task)
            val safeSeriesFolder = sanitizeFolderSegment(seriesBase)
            return "MovizNow/MovizNow Series/$safeSeriesFolder"
        }

        return "MovizNow/MovizNow Movies"
    }

    private fun scanMediaFileForGallery(filePath: String?, mimeType: String) {
        if (filePath.isNullOrBlank()) return
        runCatching {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(filePath),
                arrayOf(mimeType.ifBlank { "video/x-matroska" }),
                null
            )
        }
    }

    private fun findExistingPublicDownloadUri(
        displayName: String,
        downloadSubFolder: String,
        expectedSize: Long
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val resolver = context.contentResolver
            val projection = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATA,
                MediaStore.Downloads.RELATIVE_PATH
            )
            val normalizedFolder = downloadSubFolder.trim('/')
            val expectedRelPrefix = "${Environment.DIRECTORY_DOWNLOADS}/$normalizedFolder"
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(displayName, "%$expectedRelPrefix%")
            resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val relCol = cursor.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty().replace('\\', '/').trimEnd('/') else ""
                    if (relPath.isNotBlank() &&
                        !relPath.equals(expectedRelPrefix, ignoreCase = true) &&
                        !relPath.endsWith("/$expectedRelPrefix", ignoreCase = true)
                    ) {
                        continue
                    }
                    val rowSize = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (expectedSize <= 0L || rowSize == expectedSize) {
                        val id = cursor.getLong(idCol)
                        val existingPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                        if (existingPath.isNullOrBlank() || File(existingPath).exists()) {
                            return@use android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                id
                            )
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun normalizeDuplicateStem(rawName: String): String {
        val stem = rawName.substringBeforeLast('.')
        return ContentFormatters.stripUnnecessarySitesAndNoise(stem)
            .replace(Regex("""(?i)[_\s-]*MovizNow[_\s-]*\d*\b.*$"""), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    private fun isRowInLegacyMovizNowFolder(
        relPath: String,
        targetSubFolder: String,
        legacySeriesFolderName: String?
    ): Boolean {
        val normRel = relPath.replace('\\', '/').trimEnd('/')
        if (normRel.isBlank()) return false
        val dlRootMoviz = "${Environment.DIRECTORY_DOWNLOADS}/MovizNow"
        val isRootMovizNow = normRel.equals(dlRootMoviz, ignoreCase = true) ||
            normRel.endsWith("/$dlRootMoviz", ignoreCase = true)
        if (isRootMovizNow) return true

        val normTarget = "${Environment.DIRECTORY_DOWNLOADS}/${targetSubFolder.trim('/')}"
        if (normRel.equals(normTarget, ignoreCase = true) ||
            normRel.endsWith("/$normTarget", ignoreCase = true)
        ) {
            return false
        }

        val insideMovizNow = normRel.contains("/$dlRootMoviz/", ignoreCase = true) ||
            normRel.startsWith("$dlRootMoviz/", ignoreCase = true)
        if (!insideMovizNow) return false

        // Do not touch other structured destination folders (Movies, MKV, ZIP, or another series' folder)
        val inSeasonSubfolder = Regex("""(?i)/(?:season\s*\d+|s\d+)$""").containsMatchIn(normRel)
        if (inSeasonSubfolder) return true

        if (!legacySeriesFolderName.isNullOrBlank()) {
            val legacyOldSeriesRoot = "$dlRootMoviz/$legacySeriesFolderName"
            if (normRel.equals(legacyOldSeriesRoot, ignoreCase = true) ||
                normRel.endsWith("/$legacyOldSeriesRoot", ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }

    private fun cleanupLegacyPublicDuplicates(
        targetSubFolder: String,
        targetDisplayName: String,
        targetUri: Uri?,
        sourceFile: File,
        legacyCandidateNames: Collection<String> = emptyList(),
        legacySeriesFolderName: String? = null,
        oldPublicUri: String? = null
    ) {
        val cleanSubFolder = targetSubFolder.trim('/').ifBlank { "MovizNow" }
        val expectedSize = sourceFile.length()
        val targetExt = targetDisplayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val candidateNamesLower = buildSet {
            add(targetDisplayName.trim().lowercase(Locale.ROOT))
            legacyCandidateNames.forEach { n ->
                val clean = n.trim()
                if (clean.isNotBlank()) add(clean.lowercase(Locale.ROOT))
            }
        }
        val normalizedTargetStem = normalizeDuplicateStem(targetDisplayName)
        val normTargetPath = File(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), cleanSubFolder),
            targetDisplayName
        ).absolutePath

        if (!oldPublicUri.isNullOrBlank() && targetUri != null && oldPublicUri != targetUri.toString()) {
            val oldParsed = runCatching { Uri.parse(oldPublicUri) }.getOrNull()
            if (oldParsed?.scheme.equals("content", ignoreCase = true)) {
                deletePublicUriQuietly(oldPublicUri)
            } else if (oldParsed?.scheme.equals("file", ignoreCase = true)) {
                val oldFile = oldParsed?.path?.let { File(it) }
                if (oldFile != null &&
                    oldFile.exists() &&
                    oldFile.isFile &&
                    oldFile.absolutePath != sourceFile.absolutePath &&
                    oldFile.absolutePath != normTargetPath
                ) {
                    runCatching { oldFile.delete() }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATA
                )
                val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%${Environment.DIRECTORY_DOWNLOADS}/MovizNow%")
                resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val relCol = cursor.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                    while (cursor.moveToNext()) {
                        val rowId = cursor.getLong(idCol)
                        val rowUri = android.content.ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            rowId
                        )
                        if (targetUri != null && rowUri == targetUri) continue

                        val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                        if (cleanSubFolder == "MovizNow" ||
                            !isRowInLegacyMovizNowFolder(relPath, cleanSubFolder, legacySeriesFolderName)
                        ) {
                            continue
                        }

                        val rowName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val rowNameLower = rowName.trim().lowercase(Locale.ROOT)
                        val rowSize = if (sizeCol >= 0) cursor.getLong(sizeCol) else -1L
                        val rowData = if (dataCol >= 0) cursor.getString(dataCol) else null
                        if (!rowData.isNullOrBlank() &&
                            (rowData == sourceFile.absolutePath || rowData == normTargetPath)
                        ) {
                            continue
                        }

                        val matchesName = rowNameLower.isNotBlank() && rowNameLower in candidateNamesLower
                        val matchesSize = expectedSize > 1024L && rowSize == expectedSize
                        val rowExt = rowName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        val matchesStem = normalizedTargetStem.length >= 4 &&
                            (targetExt.isBlank() || rowExt.isBlank() || rowExt == targetExt) &&
                            normalizeDuplicateStem(rowName) == normalizedTargetStem

                        if (matchesName || matchesSize || matchesStem) {
                            runCatching { resolver.delete(rowUri, null, null) }
                            if (!rowData.isNullOrBlank()) {
                                runCatching {
                                    val df = File(rowData)
                                    if (df.exists() && df.isFile) df.delete()
                                }
                            }
                        }
                    }
                }
            }
        }

        // Also scan physical Download/MovizNow root (and legacy Series / Season folders) directly if accessible
        runCatching {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val movizRoot = File(publicDownloads, "MovizNow")
            if (!movizRoot.exists() || !movizRoot.isDirectory) return@runCatching

            fun cleanFolderDirectFiles(dir: File) {
                if (!dir.exists() || !dir.isDirectory) return
                dir.listFiles()?.forEach { f ->
                    if (!f.isFile) return@forEach
                    if (f.absolutePath == sourceFile.absolutePath || f.absolutePath == normTargetPath) return@forEach
                    val fLower = f.name.trim().lowercase(Locale.ROOT)
                    val fExt = f.extension.lowercase(Locale.ROOT)
                    val matchesName = fLower in candidateNamesLower
                    val matchesSize = expectedSize > 1024L && f.length() == expectedSize
                    val matchesStem = normalizedTargetStem.length >= 4 &&
                        (targetExt.isBlank() || fExt.isBlank() || fExt == targetExt) &&
                        normalizeDuplicateStem(f.name) == normalizedTargetStem
                    if (matchesName || matchesSize || matchesStem) {
                        val deleted = runCatching { f.delete() }.getOrDefault(false)
                        if (deleted) {
                            scanMediaFileForGallery(f.absolutePath, ContentFormatters.resolveDownloadMimeType(f.name))
                        }
                    }
                }
            }

            if (cleanSubFolder != "MovizNow") {
                cleanFolderDirectFiles(movizRoot)
            }

            if (!legacySeriesFolderName.isNullOrBlank()) {
                val seasonRegex = Regex("""(?i)^(?:season\s*\d+|s\d+)$""")
                val oldSeriesDir = File(movizRoot, legacySeriesFolderName)
                if (oldSeriesDir.exists() && oldSeriesDir.isDirectory &&
                    !cleanSubFolder.equals("MovizNow/$legacySeriesFolderName", ignoreCase = true)
                ) {
                    cleanFolderDirectFiles(oldSeriesDir)
                    oldSeriesDir.listFiles()?.forEach { child ->
                        if (child.isDirectory && seasonRegex.matches(child.name)) {
                            cleanFolderDirectFiles(child)
                            if (child.listFiles().isNullOrEmpty()) runCatching { child.delete() }
                        }
                    }
                    if (oldSeriesDir.listFiles().isNullOrEmpty()) runCatching { oldSeriesDir.delete() }
                }

                val newSeriesDir = File(movizRoot, "MovizNow Series/$legacySeriesFolderName")
                if (newSeriesDir.exists() && newSeriesDir.isDirectory) {
                    newSeriesDir.listFiles()?.forEach { child ->
                        if (child.isDirectory && seasonRegex.matches(child.name)) {
                            cleanFolderDirectFiles(child)
                            if (child.listFiles().isNullOrEmpty()) runCatching { child.delete() }
                        }
                    }
                }
            }
        }
    }

    private fun cleanupLegacyZipArchiveInPublicDownloads(
        candidateNames: Collection<String>,
        expectedSize: Long
    ) {
        val candidateNamesLower = candidateNames
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .toSet()
        if (candidateNamesLower.isEmpty() && expectedSize <= 1024L) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATA
                )
                val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%${Environment.DIRECTORY_DOWNLOADS}/MovizNow%")
                resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val relCol = cursor.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                    while (cursor.moveToNext()) {
                        val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty().replace('\\', '/').trimEnd('/') else ""
                        val inRootOrZip = rel.endsWith("/${Environment.DIRECTORY_DOWNLOADS}/MovizNow", ignoreCase = true) ||
                            rel.equals("${Environment.DIRECTORY_DOWNLOADS}/MovizNow", ignoreCase = true) ||
                            rel.endsWith("/${Environment.DIRECTORY_DOWNLOADS}/MovizNow/MovizNow ZIP", ignoreCase = true) ||
                            rel.equals("${Environment.DIRECTORY_DOWNLOADS}/MovizNow/MovizNow ZIP", ignoreCase = true)
                        if (!inRootOrZip) continue

                        val rowName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val rowSize = if (sizeCol >= 0) cursor.getLong(sizeCol) else -1L
                        val isZipName = rowName.endsWith(".zip", ignoreCase = true)
                        if (!isZipName) continue

                        val matchesName = rowName.trim().lowercase(Locale.ROOT) in candidateNamesLower
                        val matchesSize = expectedSize > 1024L && rowSize == expectedSize
                        if (matchesName || matchesSize) {
                            val rowId = cursor.getLong(idCol)
                            val rowUri = android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                rowId
                            )
                            runCatching { resolver.delete(rowUri, null, null) }
                            val rowData = if (dataCol >= 0) cursor.getString(dataCol) else null
                            if (!rowData.isNullOrBlank()) {
                                runCatching { File(rowData).delete() }
                            }
                        }
                    }
                }
            }
        }

        runCatching {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val movizRoot = File(publicDownloads, "MovizNow")
            listOf(movizRoot, File(movizRoot, "MovizNow ZIP")).forEach { dir ->
                if (!dir.exists() || !dir.isDirectory) return@forEach
                dir.listFiles()?.forEach { f ->
                    if (!f.isFile || !f.extension.equals("zip", ignoreCase = true)) return@forEach
                    val matchesName = f.name.trim().lowercase(Locale.ROOT) in candidateNamesLower
                    val matchesSize = expectedSize > 1024L && f.length() == expectedSize
                    if (matchesName || matchesSize) {
                        runCatching { f.delete() }
                    }
                }
            }
        }
    }

    private fun exportToPublicDownloadsIfPossible(
        sourceFile: File,
        displayName: String,
        mimeType: String,
        downloadSubFolder: String = "MovizNow",
        legacyCandidateNames: Collection<String> = emptyList(),
        legacySeriesFolderName: String? = null,
        oldPublicUri: String? = null
    ): Uri? {
        val isImageFile = mimeType.startsWith("image/", ignoreCase = true) ||
            ContentFormatters.isImageExtension(displayName)
        val cleanSubFolder = downloadSubFolder.trim('/').ifBlank { "MovizNow" }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return try {
                val baseDir = Environment.getExternalStoragePublicDirectory(
                    if (isImageFile) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
                )
                val targetDir = File(baseDir, if (isImageFile) "MovizNow" else cleanSubFolder)
                if (!targetDir.exists()) targetDir.mkdirs()
                val dest = File(targetDir, displayName)
                if (!dest.exists() || dest.length() != sourceFile.length()) {
                    FileInputStream(sourceFile).use { input ->
                        java.io.FileOutputStream(dest).use { out ->
                            input.copyTo(out, BUFFER_SIZE)
                        }
                    }
                }
                scanMediaFileForGallery(dest.absolutePath, mimeType)
                val destUri = Uri.fromFile(dest)
                if (!isImageFile && cleanSubFolder != "MovizNow" && dest.exists() && dest.length() > 0L) {
                    cleanupLegacyPublicDuplicates(
                        targetSubFolder = cleanSubFolder,
                        targetDisplayName = displayName,
                        targetUri = destUri,
                        sourceFile = sourceFile,
                        legacyCandidateNames = legacyCandidateNames,
                        legacySeriesFolderName = legacySeriesFolderName,
                        oldPublicUri = oldPublicUri
                    )
                }
                destUri
            } catch (_: Exception) {
                null
            }
        }

        return try {
            if (!isImageFile) {
                findExistingPublicDownloadUri(displayName, cleanSubFolder, sourceFile.length())?.let { existingUri ->
                    if (cleanSubFolder != "MovizNow") {
                        cleanupLegacyPublicDuplicates(
                            targetSubFolder = cleanSubFolder,
                            targetDisplayName = displayName,
                            targetUri = existingUri,
                            sourceFile = sourceFile,
                            legacyCandidateNames = legacyCandidateNames,
                            legacySeriesFolderName = legacySeriesFolderName,
                            oldPublicUri = oldPublicUri
                        )
                    }
                    return existingUri
                }
            }
            val resolver = context.contentResolver
            val collectionUri: Uri
            val values = ContentValues()
            if (isImageFile) {
                collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                values.put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                values.put(MediaStore.Images.Media.MIME_TYPE, mimeType.ifBlank { "image/jpeg" })
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MovizNow")
                values.put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                values.put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                values.put(MediaStore.Downloads.MIME_TYPE, mimeType)
                values.put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$cleanSubFolder")
                values.put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(collectionUri, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, BUFFER_SIZE)
                }
            }
            val doneValues = ContentValues().apply {
                put(
                    if (isImageFile) MediaStore.Images.Media.IS_PENDING else MediaStore.Downloads.IS_PENDING,
                    0
                )
            }
            resolver.update(uri, doneValues, null, null)
            val physicalPath = runCatching {
                resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: File(
                File(
                    Environment.getExternalStoragePublicDirectory(
                        if (isImageFile) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
                    ),
                    if (isImageFile) "MovizNow" else cleanSubFolder
                ),
                displayName
            ).absolutePath
            scanMediaFileForGallery(physicalPath, mimeType)
            if (!isImageFile && cleanSubFolder != "MovizNow") {
                cleanupLegacyPublicDuplicates(
                    targetSubFolder = cleanSubFolder,
                    targetDisplayName = displayName,
                    targetUri = uri,
                    sourceFile = sourceFile,
                    legacyCandidateNames = legacyCandidateNames,
                    legacySeriesFolderName = legacySeriesFolderName,
                    oldPublicUri = oldPublicUri
                )
            }
            uri
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Foreground Service using the existing `mediaPlayback` foregroundServiceType
 * (requiring zero new permissions beyond the app's existing manifest permissions)
 * so Android never freezes the download threads or notification updates when switching to another app.
 */
class MovizDownloadService : Service() {

    companion object {
        @Volatile
        private var activeInstance: MovizDownloadService? = null

        fun isActive(): Boolean = activeInstance != null

        fun updateForegroundIfActive(notifId: Int, notification: android.app.Notification): Boolean {
            val service = activeInstance ?: return false
            return try {
                service.applyForeground(notifId, notification)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    internal fun applyForeground(notifId: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(notifId, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        runCatching {
            val manager = InAppDownloadManager.getInstance(applicationContext)
            val (notifId, notification) = manager.getForegroundServiceNotification()
            applyForeground(notifId, notification)
            if (!manager.hasActiveDownloads()) {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

