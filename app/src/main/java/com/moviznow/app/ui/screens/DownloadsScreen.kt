package com.moviznow.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.moviznow.app.data.download.DownloadStatus
import com.moviznow.app.data.download.DownloadTaskItem
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.data.util.ZipPackManager
import com.moviznow.app.data.util.ZipVideoEntry
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.ZipViewerModal
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    downloadManager: InAppDownloadManager,
    onPlayDownloadedFile: (filePath: String, title: String, contentKey: String, posterUrl: String) -> Unit,
    onPlayZipEpisode: ((
        task: DownloadTaskItem,
        entry: ZipVideoEntry,
        allEntries: List<ZipVideoEntry>,
        extractedFile: File,
        episodeTitle: String,
        contentKey: String
    ) -> Unit)? = null,
    reopenZipTaskId: String? = null,
    onConsumedReopenZipTask: () -> Unit = {},
    onOpenZipViewer: ((DownloadTaskItem) -> Unit)? = null,
    onOpenContentDetails: ((String) -> Unit)? = null,
    onExploreClick: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tasks by downloadManager.tasks.collectAsState()
    val threadsPerTask by downloadManager.threadsPerTask.collectAsState()
    val maxConcurrentTasks by downloadManager.maxConcurrentTasks.collectAsState()

    var selectedFilter by remember { mutableStateOf("all") } // all, videos, zips, images, active, completed
    var showSettingsSheet by remember { mutableStateOf(false) }
    var taskPendingDelete by remember { mutableStateOf<DownloadTaskItem?>(null) }
    var previewImageTask by remember { mutableStateOf<DownloadTaskItem?>(null) }
    var activeZipTask by remember { mutableStateOf<DownloadTaskItem?>(null) }

    LaunchedEffect(reopenZipTaskId, tasks) {
        if (!reopenZipTaskId.isNullOrBlank()) {
            val match = tasks.firstOrNull { it.id == reopenZipTaskId }
            if (match != null && File(match.filePath).exists()) {
                activeZipTask = match
            }
            onConsumedReopenZipTask()
        }
    }

    val videoTasksCount = remember(tasks) { tasks.count { !it.isImage } }
    val zipTasksCount = remember(tasks) {
        tasks.count { !it.isImage && isTaskZipArchive(it) }
    }
    val imageTasksCount = remember(tasks) { tasks.count { it.isImage } }

    val activeTasksCount = remember(tasks) {
        tasks.count {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.PAUSED ||
                it.status == DownloadStatus.FAILED
        }
    }
    val completedTasksCount = remember(tasks) {
        tasks.count { it.status == DownloadStatus.COMPLETED }
    }
    val totalAggregateSpeed = remember(tasks) {
        tasks.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.speedBytesPerSec }
    }

    val filteredTasks = remember(tasks, selectedFilter) {
        when (selectedFilter) {
            "videos" -> tasks.filter { !it.isImage }
            "zips" -> tasks.filter { !it.isImage && isTaskZipArchive(it) }
            "images" -> tasks.filter { it.isImage }
            "active" -> tasks.filter { it.status != DownloadStatus.COMPLETED }
            "completed" -> tasks.filter { it.status == DownloadStatus.COMPLETED }
            else -> tasks
        }
    }

    val filteredVideoTasks = remember(filteredTasks) { filteredTasks.filter { !it.isImage } }
    val filteredImageTasks = remember(filteredTasks) { filteredTasks.filter { it.isImage } }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .remoteStepScroll(listState = listState, stepDp = 180.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header Banner with High-Speed Status & Quick Actions
        item(key = "downloads_header_card") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(Emerald500.copy(alpha = 0.45f), Color(0xFF06B6D4).copy(alpha = 0.35f))
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Emerald500, Color(0xFF06B6D4))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Downloads",
                                    tint = Color.Black,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Downloads",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Emerald500.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "${threadsPerTask}x TURBO",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Emerald500,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (totalAggregateSpeed > 0L) {
                                        "Active Speed: ${InAppDownloadManager.formatSpeed(totalAggregateSpeed)} • $activeTasksCount active"
                                    } else {
                                        "$activeTasksCount active • $completedTasksCount completed"
                                    },
                                    fontSize = 12.sp,
                                    color = if (totalAggregateSpeed > 0L) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (totalAggregateSpeed > 0L) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Speed & Threads Settings Button
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("download_settings_button")
                                .tvFocusTarget(
                                    label = "Download Speed & Threads Settings",
                                    category = "DOWNLOADS",
                                    actionHint = "OK • Settings",
                                    shape = CircleShape
                                )
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable { showSettingsSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Download Settings",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // Filter Chips + Batch Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "all" to "All (${tasks.size})",
                                "videos" to "Videos ($videoTasksCount)",
                                "zips" to "ZIP Packs ($zipTasksCount)",
                                "images" to "Images ($imageTasksCount)",
                                "active" to "Active ($activeTasksCount)",
                                "completed" to "Done ($completedTasksCount)"
                            ).forEach { (key, label) ->
                                val selected = selectedFilter == key
                                Surface(
                                    onClick = { selectedFilter = key },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) Emerald500 else MaterialTheme.colorScheme.surface,
                                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    modifier = Modifier.tvFocusTarget(
                                        label = label,
                                        category = "FILTER",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        // Batch Pause / Resume / Clear
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val hasDownloading = tasks.any {
                                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                            }
                            val hasPausedOrFailed = tasks.any {
                                it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED
                            }

                            if (hasDownloading) {
                                Surface(
                                    onClick = { downloadManager.pauseAll() },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .testTag("pause_all_downloads_button")
                                        .tvFocusTarget(
                                            label = "Pause All Downloads",
                                            category = "ACTION",
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Pause,
                                            contentDescription = "Pause All",
                                            tint = Color(0xFFFBBF24),
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Pause All",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFFBBF24)
                                        )
                                    }
                                }
                            } else if (hasPausedOrFailed) {
                                Surface(
                                    onClick = { downloadManager.resumeAll() },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Emerald500.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .testTag("resume_all_downloads_button")
                                        .tvFocusTarget(
                                            label = "Resume All Downloads",
                                            category = "ACTION",
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Resume All",
                                            tint = Emerald500,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Resume All",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Emerald500
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1b. Inline Battery Saver / Background Protection Banner (when active downloads exist and battery optimization is restricted)
        if (activeTasksCount > 0 && !downloadManager.isIgnoringBatteryOptimizations()) {
            item(key = "battery_optimization_banner") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BatterySaver,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Keep Background Downloads Uninterrupted",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Allow unrestricted battery usage so Battery Saver won't pause downloads.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            onClick = { downloadManager.openBatteryOptimizationSettings(context) },
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFF59E0B)
                        ) {
                            Text(
                                text = "Allow",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Empty State or Download Items List
        if (filteredTasks.isEmpty()) {
            item(key = "downloads_empty_state") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Emerald500.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Text(
                            text = when (selectedFilter) {
                                "videos" -> "No Video Downloads Yet"
                                "zips" -> "No Downloaded ZIP Packs Yet"
                                "images" -> "No Downloaded Images Yet"
                                "active" -> "No Active Downloads"
                                "completed" -> "No Completed Downloads Yet"
                                else -> "Your Downloads Queue is Empty"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = if (selectedFilter == "images") {
                                "Open any movie or series poster in full view and tap the download icon at the top right to save posters and gallery images."
                            } else {
                                "Start a high-speed multi-thread download from any Movie or Series stream option, or save posters from full view."
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onExploreClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(46.dp)
                                    .testTag("explore_catalog_from_downloads_button")
                                    .tvFocusTarget(
                                        label = "Explore Movies & Series",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(12.dp)
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Explore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Browse Movies & Series",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (filteredVideoTasks.isNotEmpty()) {
                if (selectedFilter != "videos" && selectedFilter != "zips") {
                    item(key = "videos_section_header") {
                        DownloadSectionHeader(
                            title = "Videos & Packs",
                            count = filteredVideoTasks.size,
                            icon = Icons.Default.Movie,
                            accentColor = Emerald500
                        )
                    }
                }
                items(
                    items = filteredVideoTasks,
                    key = { it.id }
                ) { task ->
                    DownloadTaskCard(
                        task = task,
                        onPause = { downloadManager.pauseDownload(task.id) },
                        onResume = { downloadManager.resumeDownload(task.id) },
                        onRetry = { downloadManager.retryDownload(task.id) },
                        onPlayInApp = {
                            val file = File(task.filePath)
                            if (file.exists()) {
                                val resolvedKey = PlaybackProgressStore.downloadedKey(
                                    explicitContentKey = task.contentKey,
                                    contentId = task.contentId,
                                    filePath = file.absolutePath,
                                    title = task.title,
                                    subtitle = task.subtitle
                                )
                                val formattedTitle = ContentFormatters.formatInAppDownloadTitle(
                                    task.title,
                                    task.subtitle
                                )
                                onPlayDownloadedFile(file.absolutePath, formattedTitle, resolvedKey, task.posterUrl)
                            } else {
                                Toast.makeText(context, "Downloaded file not found on disk", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenZip = {
                            val file = File(task.filePath)
                            if (file.exists()) {
                                if (onOpenZipViewer != null) {
                                    onOpenZipViewer(task)
                                } else {
                                    activeZipTask = task
                                }
                            } else {
                                Toast.makeText(context, "Downloaded ZIP file not found on disk", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onViewImage = { previewImageTask = task },
                        onOpenExternal = {
                            openDownloadedFileExternally(context, task)
                        },
                        onShareFile = {
                            shareDownloadedFile(context, task)
                        },
                        onOpenContent = if (task.contentId.isNotBlank() && onOpenContentDetails != null) {
                            { onOpenContentDetails(task.contentId) }
                        } else null,
                        onDelete = { taskPendingDelete = task }
                    )
                }
            }

            if (filteredImageTasks.isNotEmpty()) {
                if (selectedFilter != "images") {
                    item(key = "images_section_header") {
                        DownloadSectionHeader(
                            title = "Posters & Images",
                            count = filteredImageTasks.size,
                            icon = Icons.Default.Image,
                            accentColor = Color(0xFF06B6D4)
                        )
                    }
                }
                items(
                    items = filteredImageTasks,
                    key = { it.id }
                ) { task ->
                    DownloadTaskCard(
                        task = task,
                        onPause = { downloadManager.pauseDownload(task.id) },
                        onResume = { downloadManager.resumeDownload(task.id) },
                        onRetry = { downloadManager.retryDownload(task.id) },
                        onPlayInApp = {
                            previewImageTask = task
                        },
                        onViewImage = {
                            val file = File(task.filePath)
                            if (file.exists() || task.posterUrl.isNotBlank()) {
                                previewImageTask = task
                            } else {
                                Toast.makeText(context, "Downloaded image not found on disk", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenExternal = {
                            openDownloadedFileExternally(context, task)
                        },
                        onShareFile = {
                            shareDownloadedFile(context, task)
                        },
                        onOpenContent = if (task.contentId.isNotBlank() && onOpenContentDetails != null) {
                            { onOpenContentDetails(task.contentId) }
                        } else null,
                        onDelete = { taskPendingDelete = task }
                    )
                }
            }
        }
    }

    // In-App ZIP Pack Episodes & Seasons Viewer Modal
    val currentZipTask = activeZipTask
    if (currentZipTask != null) {
        ZipViewerModal(
            task = currentZipTask,
            onDismiss = { activeZipTask = null },
            onPlayEpisode = onPlayDownloadedFile,
            onPlayZipEpisode = onPlayZipEpisode
        )
    }

    // Full-Screen Image Preview Dialog for Downloaded Posters & Gallery Images
    val activePreviewTask = previewImageTask
    if (activePreviewTask != null) {
        AnimatedModalDialog(
            visible = true,
            onDismissRequest = { previewImageTask = null },
            style = ModalAnimationStyle.FULLSCREEN,
            backdropColor = Color(0xFF09090B),
            dismissOnBackdropClick = false,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) { animateAndDismiss ->
            val previewFile = File(activePreviewTask.filePath)
            val previewModel: Any = if (previewFile.exists()) previewFile else activePreviewTask.posterUrl
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF09090B))
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePreviewTask.fileName.ifBlank { activePreviewTask.title },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (activePreviewTask.subtitle.isNotBlank()) {
                            Text(
                                text = activePreviewTask.subtitle,
                                color = Color(0xFFA1A1AA),
                                fontSize = 12.sp
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF27272A), CircleShape)
                                .clickable { shareDownloadedFile(context, activePreviewTask) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share Image",
                                tint = Emerald500,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF27272A), CircleShape)
                                .clickable { openDownloadedFileExternally(context, activePreviewTask) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = "Open With",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF27272A), CircleShape)
                                .clickable { animateAndDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Image Preview",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = previewModel,
                        contentDescription = activePreviewTask.fileName.ifBlank { activePreviewTask.title },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            }
        }
    }

    // Delete Confirmation Dialog
    val targetToDelete = taskPendingDelete
    if (targetToDelete != null) {
        AnimatedModalDialog(
            visible = true,
            onDismissRequest = { taskPendingDelete = null },
            style = ModalAnimationStyle.CONTAINER
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .widthIn(max = 420.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Remove Download?",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .testTag("close_remove_download_dialog")
                                .clickable { taskPendingDelete = null },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = com.moviznow.app.data.util.ContentFormatters.formatInAppDownloadTitle(
                            targetToDelete.title,
                            targetToDelete.subtitle
                        ),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (targetToDelete.status == DownloadStatus.COMPLETED) {
                            OutlinedButton(
                                onClick = {
                                    downloadManager.removeDownload(targetToDelete.id, deleteFile = false)
                                    taskPendingDelete = null
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Remove From List Only",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Button(
                            onClick = {
                                downloadManager.removeDownload(targetToDelete.id, deleteFile = true)
                                taskPendingDelete = null
                                Toast.makeText(context, "Download removed", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Delete File",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    // High-Speed Engine Settings Dialog
    if (showSettingsSheet) {
        AnimatedModalDialog(
            visible = true,
            onDismissRequest = { showSettingsSheet = false },
            style = ModalAnimationStyle.CONTAINER
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = Emerald500
                            )
                            Text(
                                text = "High-Speed Download Settings",
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { showSettingsSheet = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    // Threads per download (Multi-part acceleration)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Parallel Connections per File ($threadsPerTask Threads)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Splits large video files into parallel byte-range streams for maximum speed.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1, 2, 4, 6, 8).forEach { count ->
                                val isChosen = threadsPerTask == count
                                Surface(
                                    onClick = { downloadManager.setThreadsPerTask(count) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isChosen) Emerald500 else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = "${count}x",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.5.sp,
                                            color = if (isChosen) Color.Black else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Max simultaneous downloads
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Simultaneous Downloads ($maxConcurrentTasks Files)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1, 2, 3, 4).forEach { count ->
                                val isChosen = maxConcurrentTasks == count
                                Surface(
                                    onClick = { downloadManager.setMaxConcurrentTasks(count) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isChosen) Emerald500 else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = "$count",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.5.sp,
                                            color = if (isChosen) Color.Black else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Background & Battery Saver Protection
                    val isUnrestrictedBattery = remember(showSettingsSheet) {
                        downloadManager.isIgnoringBatteryOptimizations()
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isUnrestrictedBattery) {
                            Emerald500.copy(alpha = 0.12f)
                        } else {
                            Color(0xFFF59E0B).copy(alpha = 0.12f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isUnrestrictedBattery) Emerald500.copy(alpha = 0.35f) else Color(0xFFF59E0B).copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isUnrestrictedBattery) Icons.Default.BatteryChargingFull else Icons.Default.BatterySaver,
                                    contentDescription = null,
                                    tint = if (isUnrestrictedBattery) Emerald500 else Color(0xFFF59E0B),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isUnrestrictedBattery) {
                                        "Background Protection: Active (Unrestricted)"
                                    } else {
                                        "Background & Battery Saver Protection"
                                    },
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "MovizNow runs a Foreground Service with WakeLock & WifiLock while downloading. To prevent aggressive OEM Battery Savers from pausing large downloads in the background, set battery usage to Unrestricted.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!isUnrestrictedBattery) {
                                OutlinedButton(
                                    onClick = {
                                        downloadManager.openBatteryOptimizationSettings(context)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SettingsPower,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Allow Unrestricted Background Battery",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    if (completedTasksCount > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        OutlinedButton(
                            onClick = {
                                downloadManager.clearCompleted(deleteFiles = false)
                                showSettingsSheet = false
                                Toast.makeText(context, "Cleared completed history", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Clear Completed List (Keep Files)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadSectionHeader(
    title: String,
    count: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(accentColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface
        )
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = accentColor.copy(alpha = 0.14f)
        ) {
            Text(
                text = "$count",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTaskItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onPlayInApp: () -> Unit,
    onOpenZip: (() -> Unit)? = null,
    onViewImage: () -> Unit,
    onOpenExternal: () -> Unit,
    onShareFile: () -> Unit,
    onOpenContent: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val isDownloading = task.status == DownloadStatus.DOWNLOADING
    val isQueued = task.status == DownloadStatus.QUEUED
    val isPaused = task.status == DownloadStatus.PAUSED
    val isCompleted = task.status == DownloadStatus.COMPLETED
    val isFailed = task.status == DownloadStatus.FAILED
    val isZipArchive = remember(task.id, task.isZip, task.filePath, task.status) {
        !task.isImage && isTaskZipArchive(task)
    }
    val cardContext = LocalContext.current
    val progressRev by PlaybackProgressStore.progressRevision.collectAsState()
    val savedResumeProgress = remember(task.id, task.contentKey, task.contentId, task.filePath, task.status, progressRev) {
        if (!task.isImage && task.status == DownloadStatus.COMPLETED) {
            val k = PlaybackProgressStore.downloadedKey(
                explicitContentKey = task.contentKey,
                contentId = task.contentId,
                filePath = task.filePath,
                title = task.title,
                subtitle = task.subtitle
            )
            PlaybackProgressStore.getProgress(cardContext, k)
        } else null
    }

    val statusColor = when (task.status) {
        DownloadStatus.DOWNLOADING -> Emerald500
        DownloadStatus.QUEUED -> Color(0xFF38BDF8)
        DownloadStatus.PAUSED -> Color(0xFFF59E0B)
        DownloadStatus.COMPLETED -> Color(0xFF10B981)
        DownloadStatus.FAILED -> Color(0xFFEF4444)
    }

    val statusLabel = when (task.status) {
        DownloadStatus.DOWNLOADING -> "DOWNLOADING (${task.threadCount}x)"
        DownloadStatus.QUEUED -> "QUEUED"
        DownloadStatus.PAUSED -> "PAUSED"
        DownloadStatus.COMPLETED -> "COMPLETED"
        DownloadStatus.FAILED -> "FAILED"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(
            1.dp,
            if (isDownloading) Emerald500.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_task_card_${task.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val thumbModel: Any? = remember(task.id, task.status, task.filePath, task.posterUrl) {
                    val localFile = File(task.filePath)
                    if (task.isImage && isCompleted && localFile.exists()) {
                        localFile
                    } else {
                        task.posterUrl.takeIf { it.isNotBlank() }
                    }
                }
                // Poster or File Type Icon
                if (thumbModel != null) {
                    AsyncImage(
                        model = thumbModel,
                        contentDescription = task.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(50.dp)
                            .height(70.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF18181B))
                            .then(
                                when {
                                    task.isImage && isCompleted -> Modifier.clickable { onViewImage() }
                                    isZipArchive && isCompleted && onOpenZip != null -> Modifier.clickable { onOpenZip() }
                                    onOpenContent != null -> Modifier.clickable { onOpenContent() }
                                    else -> Modifier
                                }
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .width(50.dp)
                            .height(70.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.14f))
                            .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .then(
                                if (isZipArchive && isCompleted && onOpenZip != null) {
                                    Modifier.clickable { onOpenZip() }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                task.isImage -> Icons.Default.Image
                                isZipArchive -> Icons.Default.FolderZip
                                else -> Icons.Default.Movie
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = statusColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = statusLabel,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = statusColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            if (isZipArchive) {
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = Color(0xFF8B5CF6).copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = "ZIP PACK",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFFA78BFA),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (task.subtitle.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Text(
                                        text = task.subtitle,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // Share Downloaded File Button (Top-Right Corner)
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(24.dp)
                                .testTag("share_download_${task.id}")
                                .tvFocusTarget(
                                    label = "Share ${task.fileName.ifBlank { task.title }}",
                                    category = "DOWNLOAD",
                                    shape = CircleShape
                                )
                                .clip(CircleShape)
                                .background(Emerald500.copy(alpha = 0.14f))
                                .clickable(onClick = onShareFile),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share File",
                                tint = Emerald500,
                                modifier = Modifier.size(12.5.dp)
                            )
                        }
                    }

                    Text(
                        text = com.moviznow.app.data.util.ContentFormatters.formatInAppDownloadTitle(
                            task.title,
                            task.subtitle
                        ),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (task.isImage && task.fileName.isNotBlank()) {
                        Text(
                            text = task.fileName,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Size & Speed / Error lines
                    val sizeProgressText = buildString {
                        append(InAppDownloadManager.formatBytes(task.downloadedBytes))
                        if (task.totalBytes > 0L) {
                            append(" / ")
                            append(InAppDownloadManager.formatBytes(task.totalBytes))
                            append(" (${task.progressPercent}%)")
                        }
                    }

                    Text(
                        text = sizeProgressText,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (isDownloading) {
                        val speedStr = InAppDownloadManager.formatSpeed(task.speedBytesPerSec)
                        val etaStr = InAppDownloadManager.formatEta(task.etaSeconds)
                        Text(
                            text = if (task.etaSeconds >= 0L) "$speedStr • ETA $etaStr" else speedStr,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Emerald500,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isFailed && !task.errorMessage.isNullOrBlank()) {
                        Text(
                            text = task.errorMessage,
                            fontSize = 11.sp,
                            color = Color(0xFFEF4444),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Progress Bar for active/paused/failed tasks
            if (!isCompleted) {
                LinearProgressIndicator(
                    progress = { task.progressFraction },
                    color = statusColor,
                    trackColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            // Action Buttons Bar (Pause / Resume / Play / External / Delete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isDownloading || isQueued -> {
                        Button(
                            onClick = onPause,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B).copy(alpha = 0.18f),
                                contentColor = Color(0xFFFBBF24)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("pause_download_${task.id}")
                                .tvFocusTarget(
                                    label = "Pause ${task.title}",
                                    category = "DOWNLOAD",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    isPaused -> {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("resume_download_${task.id}")
                                .tvFocusTarget(
                                    label = "Resume ${task.title}",
                                    category = "DOWNLOAD",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    isFailed -> {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .testTag("retry_download_${task.id}")
                                .tvFocusTarget(
                                    label = "Retry ${task.title}",
                                    category = "DOWNLOAD",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    isCompleted -> {
                        if (task.isImage) {
                            Button(
                                onClick = onViewImage,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF06B6D4),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .testTag("view_downloaded_${task.id}")
                                    .tvFocusTarget(
                                        label = "View ${task.fileName.ifBlank { task.title }}",
                                        category = "DOWNLOAD",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("View Image", fontSize = 12.sp, fontWeight = FontWeight.Black)
                            }
                        } else if (isZipArchive && onOpenZip != null) {
                            Button(
                                onClick = onOpenZip,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .testTag("open_zip_downloaded_${task.id}")
                                    .tvFocusTarget(
                                        label = "View Episodes in ${task.title}",
                                        category = "DOWNLOAD",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                            ) {
                                Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "View Episodes",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else if (!isZipArchive) {
                            Button(
                                onClick = onPlayInApp,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .testTag("play_downloaded_${task.id}")
                                    .tvFocusTarget(
                                        label = "Play ${task.title}",
                                        category = "DOWNLOAD",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (savedResumeProgress != null) {
                                        "Resume ${PlaybackProgressStore.formatDurationMs(savedResumeProgress.positionMs)}"
                                    } else {
                                        "Play"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenExternal,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .tvFocusTarget(
                                    label = "Open ${task.title} Externally",
                                    category = "DOWNLOAD",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    task.isImage -> "Open With"
                                    isZipArchive -> "Open With"
                                    else -> "External Player"
                                },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Delete / Cancel Button
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .testTag("delete_download_${task.id}")
                        .tvFocusTarget(
                            label = "Delete ${task.title}",
                            category = "DOWNLOAD",
                            shape = CircleShape
                        )
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Download",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

private fun shareDownloadedFile(context: Context, task: DownloadTaskItem) {
    if (task.status != DownloadStatus.COMPLETED) {
        Toast.makeText(
            context,
            "Please wait for the download to finish before sharing the file",
            Toast.LENGTH_SHORT
        ).show()
        return
    }
    try {
        val isZip = isTaskZipArchive(task)
        val originalFileName = if (task.isImage) {
            task.fileName.ifBlank {
                com.moviznow.app.data.util.ContentFormatters.buildImageDownloadFileName(
                    displayTitle = task.title,
                    imageUrl = task.streamUrl,
                    isPoster = task.subtitle.equals("Poster", ignoreCase = true)
                )
            }
        } else {
            com.moviznow.app.data.util.ContentFormatters.buildDownloadFileName(
                displayTitle = task.fileName.ifBlank { task.title },
                streamUrl = task.streamUrl,
                linkName = task.subtitle,
                forceZip = isZip
            )
        }
        var file = File(task.filePath)
        if (file.exists() && file.name != originalFileName) {
            val renamedTarget = File(file.parentFile, originalFileName)
            if (!renamedTarget.exists() && file.renameTo(renamedTarget)) {
                file = renamedTarget
            }
        }

        val uri: Uri = if (file.exists()) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file,
                originalFileName
            )
        } else if (!task.publicMediaUri.isNullOrBlank()) {
            Uri.parse(task.publicMediaUri)
        } else {
            Toast.makeText(context, "Downloaded file not found on device", Toast.LENGTH_SHORT).show()
            return
        }

        val mimeType = if (isZip) {
            "application/zip"
        } else {
            task.mimeType.ifBlank {
                com.moviznow.app.data.util.ContentFormatters.resolveDownloadMimeType(originalFileName)
            }
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, originalFileName)
            putExtra(Intent.EXTRA_SUBJECT, originalFileName)
            clipData = ClipData.newUri(context.contentResolver, originalFileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "Share $originalFileName").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (e: Exception) {
        Toast.makeText(context, "Unable to share file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun isTaskZipArchive(task: DownloadTaskItem): Boolean {
    if (task.isZip) return true
    if (task.status == DownloadStatus.COMPLETED && task.filePath.isNotBlank()) {
        val file = File(task.filePath)
        if (ZipPackManager.isZipFile(file)) return true
    }
    return false
}

private fun openDownloadedFileExternally(context: Context, task: DownloadTaskItem) {
    try {
        val file = File(task.filePath)
        val uri: Uri = if (file.exists()) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
        } else if (!task.publicMediaUri.isNullOrBlank()) {
            Uri.parse(task.publicMediaUri)
        } else {
            Toast.makeText(context, "Downloaded file not found", Toast.LENGTH_SHORT).show()
            return
        }

        val isZip = isTaskZipArchive(task)
        val fallbackMime = when {
            task.isImage -> "image/*"
            isZip -> "application/zip"
            else -> "video/*"
        }
        val resolvedMime = if (isZip) "application/zip" else task.mimeType.ifBlank { fallbackMime }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open with...").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (e: Exception) {
        Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
    }
}
