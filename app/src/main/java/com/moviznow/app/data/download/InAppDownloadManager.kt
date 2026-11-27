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
import com.moviznow.app.R
import com.moviznow.app.data.util.ContentFormatters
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
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DownloadNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val taskId = intent?.getStringExtra(InAppDownloadManager.EXTRA_TASK_ID) ?: return
        val manager = InAppDownloadManager.getInstance(context)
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
    val title: String,
    val subtitle: String = "",
    val posterUrl: String = "",
    val streamUrl: String,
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
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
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
        const val EXTRA_TASK_ID = "extra_download_task_id"
        const val EXTRA_OPEN_ROUTE = "open_route"

        private const val CHANNEL_PROGRESS_ID = "moviznow_downloads_progress"
        private const val CHANNEL_COMPLETE_ID = "moviznow_downloads_complete"

        private const val PREFS_NAME = "moviznow_inapp_downloads"
        private const val KEY_TASKS_JSON = "download_tasks_v1"
        private const val keyMaxConcurrent = "max_concurrent_downloads"
        private const val keyThreadsPerTask = "threads_per_task"
        private const val MIN_MULTIPART_SIZE_BYTES = 2L * 1024L * 1024L // 2 MB
        private const val BUFFER_SIZE = 64 * 1024 // 64 KB buffer for high throughput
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
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 16
            }
        )
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _tasks = MutableStateFlow<List<DownloadTaskItem>>(emptyList())
    val tasks: StateFlow<List<DownloadTaskItem>> = _tasks.asStateFlow()

    private val _threadsPerTask = MutableStateFlow(prefs.getInt(keyThreadsPerTask, 4).coerceIn(1, 8))
    val threadsPerTask: StateFlow<Int> = _threadsPerTask.asStateFlow()

    private val _maxConcurrentTasks = MutableStateFlow(prefs.getInt(keyMaxConcurrent, 2).coerceIn(1, 4))
    val maxConcurrentTasks: StateFlow<Int> = _maxConcurrentTasks.asStateFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()

    init {
        ensureNotificationChannels()
        loadSavedTasks()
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
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationIdFor(taskId))
        }
    }

    fun buildTaskNotification(task: DownloadTaskItem): Pair<Int, android.app.Notification> {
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

        val displayTitle = task.fileName.ifBlank { task.title }

        val channelId = when (task.status) {
            DownloadStatus.COMPLETED, DownloadStatus.FAILED -> CHANNEL_COMPLETE_ID
            else -> CHANNEL_PROGRESS_ID
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentIntent(contentPendingIntent)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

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

    private fun syncTaskNotification(task: DownloadTaskItem) {
        if (!hasNotificationPermission()) return
        runCatching {
            val (notifId, notification) = buildTaskNotification(task)
            NotificationManagerCompat.from(context).notify(notifId, notification)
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

    private fun loadSavedTasks() {
        val raw = prefs.getString(KEY_TASKS_JSON, null)
        if (raw.isNullOrBlank()) return
        try {
            val loaded = json.decodeFromString<List<DownloadTaskItem>>(raw)
            // Any task that was DOWNLOADING or QUEUED when the process died becomes PAUSED so user can resume cleanly
            val normalized = loaded.map { item ->
                val f = File(item.filePath)
                val cleanTitle = ContentFormatters.formatInAppDownloadTitle(item.title, item.subtitle)
                if (item.status == DownloadStatus.COMPLETED && !f.exists()) {
                    item.copy(
                        title = cleanTitle,
                        status = DownloadStatus.FAILED,
                        errorMessage = "File was removed from storage"
                    )
                } else if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                    item.copy(
                        title = cleanTitle,
                        status = DownloadStatus.PAUSED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L
                    )
                } else {
                    item.copy(title = cleanTitle, speedBytesPerSec = 0L, etaSeconds = -1L)
                }
            }
            _tasks.value = normalized
            persistTasks(normalized)
        } catch (e: Exception) {
            e.printStackTrace()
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

    private fun updateTask(id: String, persist: Boolean = true, transform: (DownloadTaskItem) -> DownloadTaskItem) {
        val current = _tasks.value
        var changed = false
        var updatedItem: DownloadTaskItem? = null
        val updated = current.map { item ->
            if (item.id == id) {
                changed = true
                transform(item).also { updatedItem = it }
            } else item
        }
        if (changed) {
            _tasks.value = updated
            if (persist) {
                persistTasks(updated)
            }
            updatedItem?.let { syncTaskNotification(it) }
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
        posterUrl: String = ""
    ): DownloadTaskItem {
        val cleanUrl = streamUrl.trim()
        val contactNumber = resolveSupportContactNumber()
        val inAppTitle = ContentFormatters.formatInAppDownloadTitle(title, subtitle)
        val rawFileName = ContentFormatters.buildDownloadFileName(
            displayTitle = title,
            streamUrl = cleanUrl,
            linkName = subtitle,
            contactNumber = contactNumber
        )
        val existing = _tasks.value.firstOrNull {
            it.streamUrl == cleanUrl ||
                ((it.title == inAppTitle || it.title == title || it.fileName == rawFileName) &&
                    it.subtitle == subtitle &&
                    it.status != DownloadStatus.COMPLETED)
        }
        if (existing != null) {
            if (existing.status == DownloadStatus.PAUSED || existing.status == DownloadStatus.FAILED) {
                resumeDownload(existing.id)
            }
            return existing
        }

        val downloadsDir = getDownloadsDirectory()
        val targetFile = resolveUniqueFile(downloadsDir, rawFileName)
        val mimeType = ContentFormatters.resolveDownloadMimeType(targetFile.name)
        val taskId = "dl_${System.currentTimeMillis()}_${(1000..9999).random()}"

        val newTask = DownloadTaskItem(
            id = taskId,
            contentId = contentId,
            title = inAppTitle,
            subtitle = subtitle,
            posterUrl = posterUrl,
            streamUrl = cleanUrl,
            fileName = targetFile.name,
            filePath = targetFile.absolutePath,
            mimeType = mimeType,
            status = DownloadStatus.QUEUED,
            threadCount = _threadsPerTask.value,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val updatedList = listOf(newTask) + _tasks.value
        _tasks.value = updatedList
        persistTasks(updatedList)
        syncTaskNotification(newTask)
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
        val keepPartial = task.supportsRange && f.exists() && task.parts.isNotEmpty()
        if (!keepPartial && f.exists()) {
            runCatching { f.delete() }
        }
        updateTask(id, persist = true) {
            it.copy(
                status = DownloadStatus.QUEUED,
                downloadedBytes = if (keepPartial) it.downloadedBytes else 0L,
                parts = if (keepPartial) it.parts else emptyList(),
                errorMessage = null,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                updatedAt = System.currentTimeMillis()
            )
        }
        pumpQueue()
    }

    fun pauseAll() {
        val runningIds = _tasks.value
            .filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
            .map { it.id }
        runningIds.forEach { id ->
            pauseFlags[id]?.set(true)
            activeJobs.remove(id)?.cancel()
        }
        val updated = _tasks.value.map { item ->
            if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                item.copy(
                    status = DownloadStatus.PAUSED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    updatedAt = System.currentTimeMillis()
                ).also { syncTaskNotification(it) }
            } else item
        }
        _tasks.value = updated
        persistTasks(updated)
        syncForegroundServiceState()
    }

    fun resumeAll() {
        val updated = _tasks.value.map { item ->
            if (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.FAILED) {
                pauseFlags[item.id]?.set(false)
                item.copy(
                    status = DownloadStatus.QUEUED,
                    errorMessage = null,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    updatedAt = System.currentTimeMillis()
                ).also { syncTaskNotification(it) }
            } else item
        }
        _tasks.value = updated
        persistTasks(updated)
        pumpQueue()
    }

    fun removeDownload(id: String, deleteFile: Boolean = true) {
        pauseFlags[id]?.set(true)
        activeJobs.remove(id)?.cancel()
        cancelTaskNotification(id)
        val target = _tasks.value.firstOrNull { it.id == id }
        if (deleteFile && target != null) {
            runCatching {
                val f = File(target.filePath)
                if (f.exists()) f.delete()
            }
        }
        val remaining = _tasks.value.filterNot { it.id == id }
        _tasks.value = remaining
        persistTasks(remaining)
        pumpQueue()
    }

    fun clearCompleted(deleteFiles: Boolean = false) {
        val completed = _tasks.value.filter { it.status == DownloadStatus.COMPLETED }
        if (deleteFiles) {
            completed.forEach { task ->
                runCatching {
                    val f = File(task.filePath)
                    if (f.exists()) f.delete()
                }
            }
        }
        val remaining = _tasks.value.filterNot { it.status == DownloadStatus.COMPLETED }
        _tasks.value = remaining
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

    private fun syncForegroundServiceState() {
        val hasActiveOrQueued = activeJobs.isNotEmpty() || _tasks.value.any {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
        }
        runCatching {
            val serviceIntent = Intent(context, MovizDownloadService::class.java)
            if (hasActiveOrQueued) {
                ContextCompat.startForegroundService(context, serviceIntent)
            } else {
                context.stopService(serviceIntent)
            }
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

    fun getForegroundServiceNotification(): Pair<Int, android.app.Notification> {
        ensureNotificationChannels()
        val activeTask = _tasks.value.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
            ?: _tasks.value.firstOrNull { it.status == DownloadStatus.QUEUED }
        if (activeTask != null) {
            return buildTaskNotification(activeTask)
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, "downloads")
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            69999,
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
        return 69999 to fallback
    }

    private fun startTaskWorker(taskId: String) {
        val pauseFlag = AtomicBoolean(false)
        pauseFlags[taskId] = pauseFlag

        val job = scope.launch {
            try {
                executeDownloadTask(taskId, pauseFlag)
            } catch (ce: CancellationException) {
                // Handled by pause / cancel
            } catch (e: Exception) {
                if (!pauseFlag.get()) {
                    updateTask(taskId, persist = true) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            errorMessage = e.localizedMessage ?: "Download interrupted",
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
            } finally {
                activeJobs.remove(taskId)
                pumpQueue()
            }
        }
        activeJobs[taskId] = job
    }

    private data class ProbeResult(
        val finalUrl: String,
        val contentLength: Long,
        val supportsRange: Boolean
    )

    private fun probeServer(url: String): ProbeResult {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            if (!resp.isSuccessful && resp.code != 206) {
                throw IllegalStateException("Server returned HTTP ${resp.code}")
            }
            val code = resp.code
            val contentRange = resp.header("Content-Range").orEmpty()
            val acceptRanges = resp.header("Accept-Ranges").orEmpty()

            if (code == 206 && contentRange.contains("/")) {
                val totalStr = contentRange.substringAfterLast("/").trim()
                val total = totalStr.toLongOrNull() ?: -1L
                if (total > 0L) {
                    return ProbeResult(finalUrl, total, supportsRange = true)
                }
            }

            val bodyLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val supportsRange = code == 206 || acceptRanges.equals("bytes", ignoreCase = true)
            return ProbeResult(finalUrl, bodyLen, supportsRange = supportsRange && bodyLen > 0L)
        }
    }

    private suspend fun executeDownloadTask(taskId: String, pauseFlag: AtomicBoolean) = coroutineScope {
        val initialTask = _tasks.value.firstOrNull { it.id == taskId } ?: return@coroutineScope
        val targetFile = File(initialTask.filePath)
        targetFile.parentFile?.mkdirs()

        updateTask(taskId, persist = true) {
            it.copy(
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                speedBytesPerSec = 0L,
                updatedAt = System.currentTimeMillis()
            )
        }

        // Step 1: Probe URL for total size & byte-range support
        val probe = if (initialTask.totalBytes > 0L && initialTask.parts.isNotEmpty() && targetFile.exists()) {
            ProbeResult(
                finalUrl = initialTask.streamUrl,
                contentLength = initialTask.totalBytes,
                supportsRange = initialTask.supportsRange
            )
        } else {
            probeServer(initialTask.streamUrl)
        }

        val totalBytes = probe.contentLength
        val canMultipart = probe.supportsRange && totalBytes >= MIN_MULTIPART_SIZE_BYTES
        val configuredThreads = _threadsPerTask.value.coerceIn(1, 8)
        val threadCount = if (canMultipart) configuredThreads else 1

        // Step 2: Prepare or restore byte ranges
        val partRanges: List<DownloadPartRange> = if (
            canMultipart &&
            initialTask.parts.isNotEmpty() &&
            initialTask.totalBytes == totalBytes &&
            targetFile.exists()
        ) {
            initialTask.parts
        } else if (canMultipart) {
            RandomAccessFile(targetFile, "rw").use { raf ->
                raf.setLength(totalBytes)
            }
            val chunkSize = totalBytes / threadCount
            (0 until threadCount).map { idx ->
                val start = idx * chunkSize
                val end = if (idx == threadCount - 1) totalBytes - 1 else (start + chunkSize - 1)
                DownloadPartRange(
                    index = idx,
                    startByte = start,
                    endByte = end,
                    currentByte = start
                )
            }
        } else {
            val existingLen = if (probe.supportsRange && targetFile.exists()) targetFile.length() else 0L
            if (!probe.supportsRange && targetFile.exists()) {
                runCatching { targetFile.delete() }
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

        val partCurrentPositions = LongArray(partRanges.size) { idx -> partRanges[idx].currentByte }
        val initialDownloaded = partRanges.sumOf { (it.currentByte - it.startByte).coerceAtLeast(0L) }
        val totalDownloadedAtomic = AtomicLong(initialDownloaded)

        updateTask(taskId, persist = true) {
            it.copy(
                totalBytes = totalBytes.coerceAtLeast(0L),
                downloadedBytes = initialDownloaded,
                supportsRange = probe.supportsRange,
                threadCount = threadCount,
                parts = partRanges
            )
        }

        // Step 3: Progress & speed ticker job (updates UI smoothly every 500ms and persists every 2s)
        var lastTickBytes = initialDownloaded
        var lastTickTime = System.currentTimeMillis()
        var smoothedSpeed = 0L
        var persistCounter = 0

        val tickerJob = launch {
            while (isActive && !pauseFlag.get()) {
                delay(500L)
                val now = System.currentTimeMillis()
                val currentBytes = totalDownloadedAtomic.get()
                val elapsedMs = (now - lastTickTime).coerceAtLeast(1L)
                val instantSpeed = ((currentBytes - lastTickBytes) * 1000L) / elapsedMs
                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else ((smoothedSpeed * 6 + instantSpeed * 4) / 10)
                lastTickBytes = currentBytes
                lastTickTime = now

                val eta = if (totalBytes > currentBytes && smoothedSpeed > 0L) {
                    (totalBytes - currentBytes) / smoothedSpeed
                } else -1L

                val snapshotParts = partRanges.mapIndexed { idx, p ->
                    p.copy(currentByte = partCurrentPositions[idx])
                }
                persistCounter++
                val shouldPersist = (persistCounter % 4 == 0)

                updateTask(taskId, persist = shouldPersist) { item ->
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
            // Step 4: Launch parallel range workers
            val workerJobs = partRanges.mapIndexed { idx, part ->
                async(Dispatchers.IO) {
                    downloadPartWorker(
                        url = probe.finalUrl,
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
        }

        if (pauseFlag.get()) {
            val savedParts = partRanges.mapIndexed { idx, p ->
                p.copy(currentByte = partCurrentPositions[idx])
            }
            updateTask(taskId, persist = true) {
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

        // Step 5: Completed! Export to public Downloads collection so it is also visible in device Files app
        val finalSize = targetFile.length().coerceAtLeast(totalDownloadedAtomic.get())
        val exportedUri = exportToPublicDownloadsIfPossible(targetFile, initialTask.fileName, initialTask.mimeType)
        val finalParts = partRanges.mapIndexed { idx, p ->
            p.copy(currentByte = if (p.endByte >= 0L) p.endByte + 1 else partCurrentPositions[idx])
        }

        updateTask(taskId, persist = true) {
            it.copy(
                status = DownloadStatus.COMPLETED,
                downloadedBytes = finalSize,
                totalBytes = finalSize,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                publicMediaUri = exportedUri?.toString(),
                parts = finalParts,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    private fun downloadPartWorker(
        url: String,
        targetFile: File,
        part: DownloadPartRange,
        supportsRange: Boolean,
        pauseFlag: AtomicBoolean,
        onBytesRead: (delta: Long, newCurrentByte: Long) -> Unit
    ) {
        if (part.endByte >= 0L && part.currentByte > part.endByte) {
            return // This segment is already complete
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Encoding", "identity")

        if (supportsRange) {
            val rangeHeader = if (part.endByte >= 0L) {
                "bytes=${part.currentByte}-${part.endByte}"
            } else {
                "bytes=${part.currentByte}-"
            }
            reqBuilder.header("Range", rangeHeader)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IllegalStateException("HTTP ${response.code} while downloading segment ${part.index + 1}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response stream")
            val input = body.byteStream()

            RandomAccessFile(targetFile, "rw").use { raf ->
                var writeOffset = if (supportsRange && response.code == 206) part.currentByte else 0L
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
                    onBytesRead(bytesToWrite.toLong(), writeOffset)

                    if (part.endByte >= 0L && writeOffset > part.endByte) {
                        break
                    }
                }
            }
        }
    }

    private fun exportToPublicDownloadsIfPossible(sourceFile: File, displayName: String, mimeType: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MovizNow")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, BUFFER_SIZE)
                }
            }
            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            uri
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Foreground Service that keeps background downloads alive when the app is minimized,
 * the screen is off, or Battery Saver / Doze mode is active.
 * Acquires a partial CPU WakeLock and High-Perf WifiLock while downloads are running,
 * and releases them immediately when all downloads complete or pause.
 */
class MovizDownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastForegroundId: Int = 69999

    override fun onCreate() {
        super.onCreate()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        acquireLocks()
        runCatching {
            val manager = InAppDownloadManager.getInstance(applicationContext)
            val (notifId, notification) = manager.getForegroundServiceNotification()
            lastForegroundId = notifId
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(notifId, notification)
            }
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "MovizNow:HighSpeedDownloadWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Max 4 hours safety timeout per continuous session
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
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

    private fun releaseLocks() {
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

    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(
                    if (lastForegroundId == 69999) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH
                )
            } else {
                @Suppress("DEPRECATION")
                stopForeground(lastForegroundId == 69999)
            }
        }
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

