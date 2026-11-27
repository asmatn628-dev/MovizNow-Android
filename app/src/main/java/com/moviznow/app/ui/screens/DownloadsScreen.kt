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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.moviznow.app.data.download.DownloadStatus
import com.moviznow.app.data.download.DownloadTaskItem
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    downloadManager: InAppDownloadManager,
    onPlayDownloadedFile: (filePath: String, title: String) -> Unit,
    onOpenContentDetails: ((String) -> Unit)? = null,
    onExploreClick: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tasks by downloadManager.tasks.collectAsState()
    val threadsPerTask by downloadManager.threadsPerTask.collectAsState()
    val maxConcurrentTasks by downloadManager.maxConcurrentTasks.collectAsState()

    var selectedFilter by remember { mutableStateOf("all") } // all, active, completed
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAddUrlDialog by remember { mutableStateOf(false) }
    var taskPendingDelete by remember { mutableStateOf<DownloadTaskItem?>(null) }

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
            "active" -> tasks.filter { it.status != DownloadStatus.COMPLETED }
            "completed" -> tasks.filter { it.status == DownloadStatus.COMPLETED }
            else -> tasks
        }
    }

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
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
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
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Downloads Manager",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Emerald500.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "${threadsPerTask}x TURBO",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Emerald500,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
                                    fontWeight = if (totalAggregateSpeed > 0L) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Add Direct Link Download Button
                            IconButton(
                                onClick = { showAddUrlDialog = true },
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("add_download_url_button")
                                    .tvFocusTarget(
                                        label = "Add Direct Download URL",
                                        category = "DOWNLOADS",
                                        actionHint = "OK • Add URL",
                                        shape = CircleShape
                                    )
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddLink,
                                    contentDescription = "Add Download URL",
                                    tint = Emerald500,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            // Speed & Threads Settings Button
                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier
                                    .size(38.dp)
                                    .testTag("download_settings_button")
                                    .tvFocusTarget(
                                        label = "Download Speed & Threads Settings",
                                        category = "DOWNLOADS",
                                        actionHint = "OK • Settings",
                                        shape = CircleShape
                                    )
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Download Settings",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Filter Chips + Batch Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "all" to "All (${tasks.size})",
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
                                "active" -> "No Active Downloads"
                                "completed" -> "No Completed Downloads Yet"
                                else -> "Your Downloads Queue is Empty"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Start a high-speed multi-thread download from any Movie or Series stream option, or add a direct link above.",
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
            items(
                items = filteredTasks,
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
                            onPlayDownloadedFile(file.absolutePath, task.title)
                        } else {
                            Toast.makeText(context, "Downloaded file not found on disk", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenExternal = {
                        openDownloadedFileExternally(context, task)
                    },
                    onCopyLink = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Download URL", task.streamUrl))
                        Toast.makeText(context, "Download link copied!", Toast.LENGTH_SHORT).show()
                    },
                    onOpenContent = if (task.contentId.isNotBlank() && onOpenContentDetails != null) {
                        { onOpenContentDetails(task.contentId) }
                    } else null,
                    onDelete = { taskPendingDelete = task }
                )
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
                    Text(
                        text = "Remove Download?",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = targetToDelete.title,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        TextButton(onClick = { taskPendingDelete = null }) {
                            Text("Cancel")
                        }
                        if (targetToDelete.status == DownloadStatus.COMPLETED) {
                            OutlinedButton(
                                onClick = {
                                    downloadManager.removeDownload(targetToDelete.id, deleteFile = false)
                                    taskPendingDelete = null
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Remove From List Only", fontSize = 12.sp)
                            }
                        }
                        Button(
                            onClick = {
                                downloadManager.removeDownload(targetToDelete.id, deleteFile = true)
                                taskPendingDelete = null
                                Toast.makeText(context, "Download removed", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Delete File", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                        IconButton(onClick = { showSettingsSheet = false }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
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

    // Add Custom Direct Download URL Dialog
    if (showAddUrlDialog) {
        var customUrl by remember { mutableStateOf("") }
        var customTitle by remember { mutableStateOf("") }
        AnimatedModalDialog(
            visible = true,
            onDismissRequest = { showAddUrlDialog = false },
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "New High-Speed Download",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedTextField(
                        value = customTitle,
                        onValueChange = { customTitle = it },
                        label = { Text("File Title (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_download_title_input")
                    )
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("Direct Video / File URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_download_url_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        TextButton(onClick = { showAddUrlDialog = false }) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                val trimmedUrl = customUrl.trim()
                                if (trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")) {
                                    val title = customTitle.trim().ifBlank {
                                        trimmedUrl.substringAfterLast("/").substringBefore("?").ifBlank { "MovizNow_Video" }
                                    }
                                    downloadManager.enqueueDownload(
                                        streamUrl = trimmedUrl,
                                        title = title
                                    )
                                    showAddUrlDialog = false
                                    Toast.makeText(context, "Added to high-speed download queue", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Please enter a valid http/https link", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("start_custom_download_button")
                        ) {
                            Text("Start Download", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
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
    onOpenExternal: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenContent: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val isDownloading = task.status == DownloadStatus.DOWNLOADING
    val isQueued = task.status == DownloadStatus.QUEUED
    val isPaused = task.status == DownloadStatus.PAUSED
    val isCompleted = task.status == DownloadStatus.COMPLETED
    val isFailed = task.status == DownloadStatus.FAILED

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
                // Poster or File Type Icon
                if (task.posterUrl.isNotBlank()) {
                    AsyncImage(
                        model = task.posterUrl,
                        contentDescription = task.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(50.dp)
                            .height(70.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF18181B))
                            .then(
                                if (onOpenContent != null) Modifier.clickable { onOpenContent() }
                                else Modifier
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .width(50.dp)
                            .height(70.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.14f))
                            .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (task.fileName.endsWith(".zip", true)) Icons.Default.FolderZip else Icons.Default.Movie,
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

                    Text(
                        text = task.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Size & Speed / Error line
                    val sizeProgressText = buildString {
                        append(InAppDownloadManager.formatBytes(task.downloadedBytes))
                        if (task.totalBytes > 0L) {
                            append(" / ")
                            append(InAppDownloadManager.formatBytes(task.totalBytes))
                            append(" (${task.progressPercent}%)")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sizeProgressText,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )

                        if (isDownloading) {
                            val speedStr = InAppDownloadManager.formatSpeed(task.speedBytesPerSec)
                            val etaStr = InAppDownloadManager.formatEta(task.etaSeconds)
                            Text(
                                text = if (task.etaSeconds >= 0L) "$speedStr • ETA $etaStr" else speedStr,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Emerald500
                            )
                        }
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

            // Action Buttons Bar (Pause / Resume / Play / External / Copy / Delete)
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
                        val isZipFile = task.fileName.endsWith(".zip", ignoreCase = true)
                        if (!isZipFile) {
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
                                Text("Play Offline", fontSize = 12.sp, fontWeight = FontWeight.Black)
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
                            Text(if (isZipFile) "Open Zip" else "External Player", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Copy Stream Link Button
                IconButton(
                    onClick = onCopyLink,
                    modifier = Modifier
                        .size(38.dp)
                        .tvFocusTarget(
                            label = "Copy Download Link",
                            category = "DOWNLOAD",
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }

                // Delete / Cancel Button
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("delete_download_${task.id}")
                        .tvFocusTarget(
                            label = "Delete ${task.title}",
                            category = "DOWNLOAD",
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Download",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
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

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, task.mimeType.ifBlank { "video/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open with...").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (e: Exception) {
        Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
    }
}
