package com.moviznow.app.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.moviznow.app.MovizNowApp
import com.moviznow.app.data.download.DownloadStatus
import com.moviznow.app.data.download.DownloadTaskItem
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.data.util.ZipInspectResult
import com.moviznow.app.data.util.ZipPackManager
import com.moviznow.app.data.util.ZipSeasonGroup
import com.moviznow.app.data.util.ZipVideoEntry
import com.moviznow.app.ui.theme.Emerald500
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZipViewerModal(
    task: DownloadTaskItem,
    seriesTasks: List<DownloadTaskItem> = listOf(task),
    isForeground: Boolean = true,
    onDismiss: () -> Unit,
    onPlayEpisode: (filePath: String, title: String, contentKey: String, posterUrl: String) -> Unit,
    onPlayZipEpisode: ((
        task: DownloadTaskItem,
        entry: ZipVideoEntry,
        allEntries: List<ZipVideoEntry>,
        extractedFile: File,
        episodeTitle: String,
        contentKey: String
    ) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val colorScheme = MaterialTheme.colorScheme
    val isLightTheme = colorScheme.background.luminance() > 0.5f
    val emeraldAccent = if (isLightTheme) Color(0xFF059669) else Emerald500
    val cardBg = if (isLightTheme) colorScheme.surfaceVariant.copy(alpha = 0.65f) else Color(0xFF1A1A20)
    val modalBg = if (isLightTheme) colorScheme.surface else Color(0xFF111115)

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp

    val downloadManager = remember { InAppDownloadManager.getInstance(context) }
    val allTasksState by downloadManager.tasks.collectAsState()

    // Keep live versions of all tasks belonging to this viewer so deletions/renames reflect immediately
    val watchedTaskIds = remember(task.id, seriesTasks) {
        (listOf(task.id) + seriesTasks.map { it.id }).toSet()
    }
    val liveSeriesTasks = remember(allTasksState, watchedTaskIds, task, seriesTasks) {
        val live = allTasksState.filter { it.id in watchedTaskIds && it.status == DownloadStatus.COMPLETED }
        if (live.isNotEmpty()) live else seriesTasks.ifEmpty { listOf(task) }
    }
    val primaryTask = liveSeriesTasks.firstOrNull { it.id == task.id } ?: liveSeriesTasks.firstOrNull() ?: task

    val catalogLookup = remember(primaryTask.contentId, primaryTask.title, primaryTask.subtitle) {
        val cleanHint = ContentFormatters.cleanSeriesBaseTitle(primaryTask.title, primaryTask.subtitle)
        val repo = (context.applicationContext as? MovizNowApp)?.catalogRepository
        val matched = primaryTask.contentId.trim().takeIf { it.isNotBlank() }?.let { cid ->
            repo?.getContent(cid)
        } ?: repo?.contentItems?.value?.firstOrNull { item ->
            item.type.equals("series", ignoreCase = true) &&
                cleanHint.isNotBlank() &&
                ContentFormatters.cleanSeriesBaseTitle(item.title).equals(cleanHint, ignoreCase = true)
        }
        val epMap = mutableMapOf<Pair<Int, Int>, String>()
        matched?.seasons?.forEach { s ->
            s.episodes.forEach { ep ->
                val t = ep.title.trim()
                if (t.isNotBlank() && !ContentFormatters.isGenericEpisodeTitle(t)) {
                    epMap[s.seasonNumber to ep.episodeNumber] = t
                }
            }
        }
        matched to epMap
    }
    val matchedCatalogContent = catalogLookup.first
    val catalogEpisodeTitles = catalogLookup.second

    val packTitle = remember(primaryTask.title, primaryTask.subtitle, matchedCatalogContent) {
        matchedCatalogContent?.title?.let { ContentFormatters.cleanSeriesBaseTitle(it) }
            ?.ifBlank { ContentFormatters.cleanSeriesBaseTitle(primaryTask.title, primaryTask.subtitle) }
            ?: ContentFormatters.cleanSeriesBaseTitle(primaryTask.title, primaryTask.subtitle)
                .ifBlank { ContentFormatters.formatInAppDownloadTitle(primaryTask.title, primaryTask.subtitle) }
    }

    var isLoading by remember(task.id) { mutableStateOf(true) }
    var inspectResult by remember(task.id) { mutableStateOf<ZipInspectResult?>(null) }
    val entryOwnerMap = remember(task.id) { mutableStateMapOf<String, DownloadTaskItem>() }
    var hasUnextractedSourceZip by remember(task.id) { mutableStateOf(false) }
    var selectedSeasonNumber by remember(task.id) { mutableStateOf<Int?>(null) } // null = All Seasons
    var searchQuery by remember(task.id) { mutableStateOf("") }

    var activeExtractEntryName by remember { mutableStateOf<String?>(null) }
    var extractProgressBytes by remember { mutableLongStateOf(0L) }
    var extractTotalBytes by remember { mutableLongStateOf(0L) }
    var extractJob by remember { mutableStateOf<Job?>(null) }
    var isBatchExtracting by remember { mutableStateOf(false) }
    var batchProgressLabel by remember { mutableStateOf("") }
    var extractedCacheBytes by remember(task.id) { mutableLongStateOf(0L) }
    var entryPendingDelete by remember { mutableStateOf<ZipVideoEntry?>(null) }

    val progressRev by PlaybackProgressStore.progressRevision.collectAsState()

    fun ownerKeyFor(entry: ZipVideoEntry): String = "${entry.entryName}|${entry.cleanFileName}|${entry.fileName}"

    suspend fun loadCombinedSeriesInspect() {
        val mergedEntries = mutableListOf<ZipVideoEntry>()
        val newOwnerMap = mutableMapOf<String, DownloadTaskItem>()
        var anySourceZip = false
        var totalZipCacheBytes = 0L

        for (item in liveSeriesTasks) {
            val f = File(item.filePath)
            val isRealZipFile = f.exists() && f.isFile && ZipPackManager.isZipFile(f)
            val isExtractedDir = item.isZipPack && (f.isDirectory || ZipPackManager.hasExtractedEpisodes(context, item.id))

            if (isRealZipFile) {
                anySourceZip = true
                totalZipCacheBytes += ZipPackManager.getExtractedBytesForTask(context, item.id)
                val res = ZipPackManager.inspectZip(
                    context = context,
                    zipFile = f,
                    taskId = item.id,
                    fallbackTitle = "${item.title} ${item.subtitle} ${item.fileName}",
                    seriesTitle = packTitle,
                    qualityLabel = item.subtitle,
                    catalogEpisodeTitles = catalogEpisodeTitles
                )
                if (res.isValidZip) {
                    res.videoEntries.forEach { ep ->
                        mergedEntries.add(ep)
                        newOwnerMap["${ep.entryName}|${ep.cleanFileName}|${ep.fileName}"] = item
                    }
                }
            } else if (isExtractedDir) {
                val res = ZipPackManager.inspectExtractedDirectorySync(
                    context = context,
                    taskId = item.id,
                    fallbackTitle = "${item.title} ${item.subtitle}",
                    seriesTitle = packTitle,
                    qualityLabel = item.subtitle,
                    catalogEpisodeTitles = catalogEpisodeTitles
                )
                if (res.isValidZip) {
                    res.videoEntries.forEach { ep ->
                        mergedEntries.add(ep)
                        newOwnerMap["${ep.entryName}|${ep.cleanFileName}|${ep.fileName}"] = item
                    }
                }
            } else if (f.exists() && f.isFile && f.length() > 0L) {
                val pair = ContentFormatters.extractSeasonEpisodePair("${item.title} ${f.name}")
                val sNum = pair?.first ?: 1
                val eNum = pair?.second
                val sPad = sNum.coerceAtLeast(0).toString().padStart(2, '0')
                val tag = if (eNum != null) "S${sPad}E${eNum.coerceAtLeast(0).toString().padStart(2, '0')}" else "S$sPad"
                val catEpTitle = eNum?.let { catalogEpisodeTitles[sNum to it] }
                val epQuality = ContentFormatters.extractCleanZipQuality(
                    qualityLabel = item.subtitle,
                    rawFileName = f.name,
                    fallbackQuality = matchedCatalogContent?.quality.orEmpty()
                )
                val cleanDisplay = ContentFormatters.formatZipEpisodeDisplayTitle(
                    seriesTitle = packTitle,
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    seasonEpisodeTag = tag,
                    catalogEpisodeTitle = catEpTitle,
                    qualityLabel = epQuality,
                    rawFileName = f.name
                )
                val epEntry = ZipVideoEntry(
                    entryName = "task_${item.id}",
                    fileName = f.name,
                    folderPath = "",
                    displayTitle = cleanDisplay,
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    seasonEpisodeTag = tag,
                    compressedSize = f.length(),
                    uncompressedSize = f.length(),
                    extension = f.extension.uppercase(Locale.ROOT).ifBlank { "MKV" },
                    matchingSubtitleEntry = null,
                    extractedFile = f,
                    cleanFileName = f.name
                )
                mergedEntries.add(epEntry)
                newOwnerMap["${epEntry.entryName}|${epEntry.cleanFileName}|${epEntry.fileName}"] = item
            }
        }

        val sorted = mergedEntries.sortedWith(
            compareBy<ZipVideoEntry>(
                { it.seasonNumber },
                { it.episodeNumber ?: Int.MAX_VALUE },
                { it.displayTitle.lowercase(Locale.ROOT) }
            )
        )
        val seasons = sorted
            .groupBy { it.seasonNumber }
            .toSortedMap()
            .map { (sNum, eps) ->
                val label = if (sNum <= 0) "Specials / Bonus" else "Season $sNum"
                ZipSeasonGroup(seasonNumber = sNum, label = label, episodes = eps)
            }

        entryOwnerMap.clear()
        entryOwnerMap.putAll(newOwnerMap)
        hasUnextractedSourceZip = anySourceZip
        extractedCacheBytes = if (anySourceZip) totalZipCacheBytes else 0L
        inspectResult = ZipInspectResult(
            zipFile = File(primaryTask.filePath),
            totalEntriesCount = sorted.size,
            videoEntries = sorted,
            seasons = seasons,
            hasMultipleSeasons = seasons.size > 1,
            isValidZip = sorted.isNotEmpty(),
            errorMessage = if (sorted.isEmpty()) "No downloaded episodes found on storage." else null
        )
        if (selectedSeasonNumber != null && seasons.none { it.seasonNumber == selectedSeasonNumber }) {
            selectedSeasonNumber = null
        }
    }

    fun refreshInspectExtractedStateInPlace() {
        scope.launch {
            loadCombinedSeriesInspect()
        }
    }

    LaunchedEffect(liveSeriesTasks, primaryTask.id, primaryTask.filePath) {
        isLoading = inspectResult == null
        loadCombinedSeriesInspect()
        isLoading = false
    }

    LaunchedEffect(isForeground) {
        if (isForeground && inspectResult != null) {
            loadCombinedSeriesInspect()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            extractJob?.cancel()
        }
    }

    fun ownerTaskFor(entry: ZipVideoEntry): DownloadTaskItem {
        return entryOwnerMap[ownerKeyFor(entry)] ?: primaryTask
    }

    fun resolveEpisodeContentKey(entry: ZipVideoEntry): String {
        val owner = ownerTaskFor(entry)
        val effContentId = matchedCatalogContent?.id?.takeIf { it.isNotBlank() }
            ?: owner.contentId.trim().ifBlank { "zippack_${owner.id}" }
        if (entry.episodeNumber != null) {
            return PlaybackProgressStore.episodeKey(
                contentId = effContentId,
                seasonNumber = entry.seasonNumber,
                episodeNumber = entry.episodeNumber
            )
        }
        val hash = entry.entryName.hashCode().toUInt().toString(16)
        return "zip_${owner.id}_$hash"
    }

    fun buildPlaybackTitleForEntry(entry: ZipVideoEntry): String {
        if (entry.displayTitle.isNotBlank()) return entry.displayTitle
        val owner = ownerTaskFor(entry)
        return ContentFormatters.formatZipEpisodeDisplayTitle(
            seriesTitle = packTitle,
            seasonNumber = entry.seasonNumber,
            episodeNumber = entry.episodeNumber,
            seasonEpisodeTag = entry.seasonEpisodeTag,
            catalogEpisodeTitle = entry.episodeNumber?.let { catalogEpisodeTitles[entry.seasonNumber to it] },
            qualityLabel = owner.subtitle,
            rawFileName = entry.fileName
        )
    }

    fun dispatchEntryPlayback(entry: ZipVideoEntry, outFile: File, action: ZipEntryAction) {
        val cleanShareName = entry.cleanFileName.ifBlank { outFile.name }
        val owner = ownerTaskFor(entry)
        when (action) {
            ZipEntryAction.OPEN_EXTERNAL -> {
                openExtractedEpisodeExternally(context, outFile, cleanShareName)
            }
            ZipEntryAction.SHARE_FILE -> {
                shareExtractedEpisode(context, outFile, cleanShareName)
            }
            ZipEntryAction.PLAY_IN_APP -> {
                val key = resolveEpisodeContentKey(entry)
                val playTitle = buildPlaybackTitleForEntry(entry)
                if (onPlayZipEpisode != null) {
                    // Keep ZipViewerModal mounted directly beneath InAppPlayer so Back returns straight to it
                    onPlayZipEpisode(
                        owner,
                        entry,
                        inspectResult?.videoEntries.orEmpty(),
                        outFile,
                        playTitle,
                        key
                    )
                } else {
                    onDismiss()
                    onPlayEpisode(outFile.absolutePath, playTitle, key, owner.posterUrl)
                }
            }
        }
    }

    fun launchEntryAction(entry: ZipVideoEntry, action: ZipEntryAction) {
        val owner = ownerTaskFor(entry)
        val ownerZipFile = File(owner.filePath)
        // Fast path: if already extracted or direct episode file on storage, skip extraction UI completely!
        val alreadyExtracted = entry.extractedFile?.takeIf { it.exists() && it.isFile && it.length() > 0L }
            ?: if (ownerZipFile.isFile && ZipPackManager.isZipFile(ownerZipFile)) {
                ZipPackManager.getExistingExtractedFile(context, owner.id, entry)
            } else {
                ownerZipFile.takeIf { it.exists() && it.isFile && it.length() > 0L }
            }
        if (alreadyExtracted != null) {
            if (owner.isZipPack && ownerZipFile.exists() && ownerZipFile.isFile) {
                ZipPackManager.ensureSubtitleAndExportAsync(
                    context = context,
                    zipFile = ownerZipFile,
                    entry = entry,
                    extractedFile = alreadyExtracted,
                    seriesTitle = packTitle,
                    qualityLabel = owner.subtitle
                )
            }
            dispatchEntryPlayback(entry, alreadyExtracted, action)
            return
        }

        if (!ownerZipFile.exists() || !ownerZipFile.isFile || !ZipPackManager.isZipFile(ownerZipFile)) {
            Toast.makeText(context, "Episode file not found on storage", Toast.LENGTH_SHORT).show()
            refreshInspectExtractedStateInPlace()
            return
        }

        if (extractJob?.isActive == true) {
            Toast.makeText(context, "Extraction already in progress", Toast.LENGTH_SHORT).show()
            return
        }
        extractJob = scope.launch {
            activeExtractEntryName = ownerKeyFor(entry)
            extractProgressBytes = 0L
            extractTotalBytes = entry.uncompressedSize
            try {
                val outFile = ZipPackManager.extractVideoEntry(
                    context = context,
                    zipFile = ownerZipFile,
                    taskId = owner.id,
                    entry = entry,
                    seriesTitle = packTitle,
                    qualityLabel = owner.subtitle,
                    onProgress = { copied, total ->
                        extractProgressBytes = copied
                        extractTotalBytes = total
                    }
                )
                activeExtractEntryName = null
                isBatchExtracting = false
                batchProgressLabel = ""
                loadCombinedSeriesInspect()
                dispatchEntryPlayback(entry, outFile, action)
            } catch (_: CancellationException) {
                activeExtractEntryName = null
            } catch (e: Exception) {
                activeExtractEntryName = null
                Toast.makeText(
                    context,
                    "Failed to unzip episode: ${e.localizedMessage ?: "Unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun startExtractAll(entries: List<ZipVideoEntry>) {
        if (extractJob?.isActive == true || entries.isEmpty()) return
        val pending = entries.filter { entry ->
            val owner = ownerTaskFor(entry)
            val f = entry.extractedFile?.takeIf { it.exists() && it.length() > 0L }
                ?: ZipPackManager.getExistingExtractedFile(context, owner.id, entry)
            f == null
        }
        if (pending.isEmpty()) {
            refreshInspectExtractedStateInPlace()
            Toast.makeText(context, "All episodes in this view are already extracted", Toast.LENGTH_SHORT).show()
            return
        }
        extractJob = scope.launch {
            isBatchExtracting = true
            try {
                pending.forEachIndexed { idx, entry ->
                    val owner = ownerTaskFor(entry)
                    val ownerZipFile = File(owner.filePath)
                    if (!ownerZipFile.exists() || !ownerZipFile.isFile) return@forEachIndexed
                    batchProgressLabel = "Unzipping ${idx + 1}/${pending.size}: ${entry.seasonEpisodeTag}"
                    activeExtractEntryName = ownerKeyFor(entry)
                    extractProgressBytes = 0L
                    extractTotalBytes = entry.uncompressedSize
                    ZipPackManager.extractVideoEntry(
                        context = context,
                        zipFile = ownerZipFile,
                        taskId = owner.id,
                        entry = entry,
                        seriesTitle = packTitle,
                        qualityLabel = owner.subtitle,
                        onProgress = { copied, total ->
                            extractProgressBytes = copied
                            extractTotalBytes = total
                        }
                    )
                    loadCombinedSeriesInspect()
                }
                Toast.makeText(context, "Extracted ${pending.size} episode(s)", Toast.LENGTH_SHORT).show()
            } catch (_: CancellationException) {
                Toast.makeText(context, "Extraction cancelled", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Extraction failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                activeExtractEntryName = null
                isBatchExtracting = false
                batchProgressLabel = ""
                loadCombinedSeriesInspect()
            }
        }
    }

    val tvFocusController = LocalTvFocusController.current
    AnimatedModalOverlay(
        visible = true,
        onBackdropClick = {
            if (isForeground) {
                extractJob?.cancel()
                onDismiss()
            }
        },
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = 0.74f),
        dismissOnBackdropClick = false,
        backHandlerEnabled = isForeground,
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .focusProperties {
                if (!isForeground) {
                    canFocus = false
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (!isForeground) return@onPreviewKeyEvent false
                val native = keyEvent.nativeKeyEvent
                if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                    tvFocusController.onRemoteKeyEvent(native.keyCode)
                    if (isKeyboardBackKeyEvent(native) && native.repeatCount == 0) {
                        extractJob?.cancel()
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                } else if (native.action == android.view.KeyEvent.ACTION_UP && isKeyboardBackKeyEvent(native)) {
                    return@onPreviewKeyEvent true
                }
                false
            }
    ) { animateAndDismiss ->
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = modalBg,
            border = BorderStroke(1.dp, colorScheme.outline.copy(alpha = 0.28f)),
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = if (isLandscape) 20.dp else 12.dp, vertical = if (isLandscape) 12.dp else 18.dp)
                .widthIn(max = 760.dp)
                .heightIn(max = (configuration.screenHeightDp * 0.90f).dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(emeraldAccent.copy(alpha = 0.16f))
                                .border(1.dp, emeraldAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (hasUnextractedSourceZip) Icons.Default.FolderZip else Icons.Default.VideoLibrary,
                                contentDescription = "Series Episodes",
                                tint = emeraldAccent,
                                modifier = Modifier.size(23.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = packTitle,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                color = colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            val res = inspectResult
                            val totalBytesOnDisk = remember(liveSeriesTasks, res) {
                                res?.videoEntries?.sumOf { ep ->
                                    ep.extractedFile?.takeIf { it.exists() }?.length() ?: ep.uncompressedSize
                                } ?: liveSeriesTasks.sumOf { it.totalBytes.coerceAtLeast(it.downloadedBytes) }
                            }
                            val summaryLine = when {
                                isLoading -> "Loading episodes & seasons…"
                                res == null || !res.isValidZip -> "Series Episodes"
                                res.videoEntries.isEmpty() -> "No video episodes detected"
                                res.seasons.size > 1 ->
                                    "${res.seasons.size} Seasons • ${res.videoEntries.size} Episodes • ${InAppDownloadManager.formatBytes(totalBytesOnDisk)}"
                                else -> {
                                    val sLabel = res.seasons.firstOrNull()?.label ?: "Season 1"
                                    "$sLabel • ${res.videoEntries.size} Episode${if (res.videoEntries.size == 1) "" else "s"} • ${InAppDownloadManager.formatBytes(totalBytesOnDisk)}"
                                }
                            }
                            Text(
                                text = summaryLine,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = emeraldAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .tvFocusTarget(
                                label = "Close Zip Viewer",
                                category = "ZIP",
                                shape = CircleShape
                            )
                            .clip(CircleShape)
                            .background(colorScheme.surfaceVariant)
                            .clickable {
                                extractJob?.cancel()
                                animateAndDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = colorScheme.onSurface,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                val currentResult = inspectResult
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = emeraldAccent)
                            Text(
                                text = "Reading ZIP contents and detecting seasons & episodes…",
                                fontSize = 12.5.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (currentResult == null || !currentResult.isValidZip || currentResult.videoEntries.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        border = BorderStroke(1.dp, colorScheme.outline.copy(alpha = 0.2f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = currentResult?.errorMessage ?: "Unable to load episodes.",
                                fontSize = 13.sp,
                                color = colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            val primaryFile = File(primaryTask.filePath)
                            if (primaryFile.exists() && primaryFile.isFile) {
                                OutlinedButton(
                                    onClick = {
                                        openZipArchiveExternally(context, primaryFile, primaryTask.mimeType)
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Open Externally", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {
                    val seasons = currentResult.seasons
                    val visibleSeasons: List<ZipSeasonGroup> = remember(seasons, selectedSeasonNumber, searchQuery) {
                        val seasonFiltered = if (selectedSeasonNumber == null) {
                            seasons
                        } else {
                            seasons.filter { it.seasonNumber == selectedSeasonNumber }
                        }
                        val q = searchQuery.trim().lowercase()
                        if (q.isBlank()) {
                            seasonFiltered
                        } else {
                            seasonFiltered.mapNotNull { grp ->
                                val matchedEps = grp.episodes.filter { ep ->
                                    ep.displayTitle.lowercase().contains(q) ||
                                        ep.fileName.lowercase().contains(q) ||
                                        ep.seasonEpisodeTag.lowercase().contains(q)
                                }
                                if (matchedEps.isEmpty()) null else grp.copy(episodes = matchedEps)
                            }
                        }
                    }
                    val flatVisibleEntries = remember(visibleSeasons) {
                        visibleSeasons.flatMap { it.episodes }
                    }

                    // Season Filter Row (shown whenever seasons exist, with All Seasons when >1 season)
                    if (seasons.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val allSelected = selectedSeasonNumber == null
                            Surface(
                                onClick = { selectedSeasonNumber = null },
                                shape = RoundedCornerShape(10.dp),
                                color = if (allSelected) emeraldAccent else colorScheme.surfaceVariant,
                                modifier = Modifier.tvFocusTarget(
                                    label = "All Seasons",
                                    category = "ZIP_SEASON",
                                    shape = RoundedCornerShape(10.dp)
                                )
                            ) {
                                Text(
                                    text = "All Seasons (${currentResult.videoEntries.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allSelected) Color.White else colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                )
                            }

                            seasons.forEach { grp ->
                                val isSelected = selectedSeasonNumber == grp.seasonNumber
                                Surface(
                                    onClick = { selectedSeasonNumber = grp.seasonNumber },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSelected) emeraldAccent else colorScheme.surfaceVariant,
                                    modifier = Modifier.tvFocusTarget(
                                        label = grp.label,
                                        category = "ZIP_SEASON",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                ) {
                                    Text(
                                        text = "${grp.label} (${grp.episodes.size})",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Search Bar (full width on its own row so placeholder never wraps)
                    if (currentResult.videoEntries.size > 6) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = "Search episodes…",
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            maxLines = 1,
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .clickable { searchQuery = "" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(13.dp))
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Quick Actions Bar (only shown if there is an unextracted source ZIP)
                    val unextractedCount = flatVisibleEntries.count { it.extractedFile == null || !it.extractedFile.exists() }
                    val showClearCache = hasUnextractedSourceZip && extractedCacheBytes > 0L && !isBatchExtracting && activeExtractEntryName == null
                    if (isBatchExtracting || (hasUnextractedSourceZip && unextractedCount > 0) || showClearCache) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isBatchExtracting) {
                                OutlinedButton(
                                    onClick = { extractJob?.cancel() },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "Cancel",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            } else if (hasUnextractedSourceZip && unextractedCount > 0) {
                                OutlinedButton(
                                    onClick = { startExtractAll(flatVisibleEntries) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.tvFocusTarget(
                                        label = "Extract All Episodes",
                                        category = "ZIP_ACTION",
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                ) {
                                    Icon(Icons.Default.Unarchive, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = if (selectedSeasonNumber != null) "Unzip Season ($unextractedCount)" else "Unzip All ($unextractedCount)",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            if (showClearCache) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                                        .clickable {
                                            liveSeriesTasks.forEach { t ->
                                                ZipPackManager.deleteExtractedForTask(context, t.id)
                                            }
                                            extractedCacheBytes = 0L
                                            refreshInspectExtractedStateInPlace()
                                            Toast.makeText(context, "Cleared extracted episode cache", Toast.LENGTH_SHORT).show()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CleaningServices,
                                        contentDescription = "Clear Extracted Cache",
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (isBatchExtracting && batchProgressLabel.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = emeraldAccent.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = batchProgressLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = emeraldAccent
                                )
                                val frac = if (extractTotalBytes > 0L) {
                                    (extractProgressBytes.toFloat() / extractTotalBytes.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = emeraldAccent,
                                    trackColor = colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }

                    // Season + Episode List
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = (configuration.screenHeightDp * 0.62f).dp)
                            .remoteStepScroll(listState = listState, stepDp = 160.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleSeasons.forEach { seasonGroup ->
                            item(key = "zip_season_hdr_${seasonGroup.seasonNumber}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = emeraldAccent.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = seasonGroup.label.uppercase(),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Black,
                                            color = emeraldAccent,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Text(
                                        text = "${seasonGroup.episodes.size} Episode${if (seasonGroup.episodes.size == 1) "" else "s"}",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            items(
                                items = seasonGroup.episodes,
                                key = { ownerKeyFor(it) }
                            ) { entry ->
                                val owner = ownerTaskFor(entry)
                                val entryScopeKey = ownerKeyFor(entry)
                                val epContentKey = remember(entryScopeKey, matchedCatalogContent?.id, owner.contentId, owner.id) {
                                    resolveEpisodeContentKey(entry)
                                }
                                val savedProg = remember(epContentKey, progressRev) {
                                    PlaybackProgressStore.getProgress(context, epContentKey)
                                }
                                val isExtractingThis = activeExtractEntryName == entryScopeKey
                                val isExtracted = entry.extractedFile != null && entry.extractedFile.exists()

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cardBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isExtractingThis || isExtracted) emeraldAccent.copy(alpha = 0.4f)
                                        else colorScheme.outline.copy(alpha = 0.22f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusTarget(
                                            label = "Play ${entry.seasonEpisodeTag} ${entry.displayTitle}",
                                            category = "ZIP_EPISODE",
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clickable(enabled = activeExtractEntryName == null) {
                                            launchEntryAction(entry, ZipEntryAction.PLAY_IN_APP)
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        // Full-width Episode Title (never cut off by action buttons)
                                        Text(
                                            text = entry.displayTitle,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        // Labels first, action buttons cleanly positioned after labels
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FlowRow(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                // SxxExx Pill
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (savedProg != null || isExtracted) {
                                                        emeraldAccent.copy(alpha = 0.18f)
                                                    } else {
                                                        colorScheme.surface
                                                    },
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (savedProg != null || isExtracted) {
                                                            emeraldAccent.copy(alpha = 0.45f)
                                                        } else {
                                                            colorScheme.outline.copy(alpha = 0.25f)
                                                        }
                                                    )
                                                ) {
                                                    Text(
                                                        text = entry.seasonEpisodeTag,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = if (savedProg != null || isExtracted) {
                                                            emeraldAccent
                                                        } else {
                                                            colorScheme.onSurface
                                                        },
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (entry.uncompressedSize > 0L) {
                                                    Text(
                                                        text = InAppDownloadManager.formatBytes(entry.uncompressedSize),
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.align(Alignment.CenterVertically)
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = colorScheme.surface
                                                ) {
                                                    Text(
                                                        text = entry.extension,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                                if (entry.matchingSubtitleEntry != null) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = Color(0xFF38BDF8).copy(alpha = 0.16f)
                                                    ) {
                                                        Text(
                                                            text = "SUB",
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.Black,
                                                            color = Color(0xFF38BDF8),
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                if (savedProg != null) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = emeraldAccent.copy(alpha = 0.16f)
                                                    ) {
                                                        Text(
                                                            text = "Resume ${PlaybackProgressStore.formatDurationMs(savedProg.positionMs)}",
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.Black,
                                                            color = emeraldAccent,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }

                                            // Round action buttons after labels (Share + External Player + Delete / Cancel)
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (isExtractingThis) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(0xFFEF4444).copy(alpha = 0.16f))
                                                            .clickable { extractJob?.cancel() },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = "Cancel Unzip",
                                                            tint = Color(0xFFEF4444),
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(CircleShape)
                                                            .background(emeraldAccent.copy(alpha = 0.14f))
                                                            .clickable(enabled = activeExtractEntryName == null) {
                                                                launchEntryAction(entry, ZipEntryAction.SHARE_FILE)
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Share,
                                                            contentDescription = "Share Episode",
                                                            tint = emeraldAccent,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(CircleShape)
                                                            .background(colorScheme.surface)
                                                            .clickable(enabled = activeExtractEntryName == null) {
                                                                launchEntryAction(entry, ZipEntryAction.OPEN_EXTERNAL)
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.OpenInNew,
                                                            contentDescription = "Open in External Player",
                                                            tint = colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                    if (isExtracted) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(26.dp)
                                                                .clip(CircleShape)
                                                                .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                                                                .clickable(enabled = activeExtractEntryName == null) {
                                                                    entryPendingDelete = entry
                                                                },
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.DeleteOutline,
                                                                contentDescription = "Delete Episode",
                                                                tint = Color(0xFFEF4444),
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        if (isExtractingThis) {
                                            val frac = if (extractTotalBytes > 0L) {
                                                (extractProgressBytes.toFloat() / extractTotalBytes.toFloat()).coerceIn(0f, 1f)
                                            } else 0f
                                            val pct = (frac * 100f).toInt().coerceIn(0, 100)
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = "Extracting episode… $pct%",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = emeraldAccent
                                                    )
                                                    Text(
                                                        text = "${InAppDownloadManager.formatBytes(extractProgressBytes)} / ${InAppDownloadManager.formatBytes(extractTotalBytes)}",
                                                        fontSize = 11.sp,
                                                        color = colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                LinearProgressIndicator(
                                                    progress = { frac },
                                                    color = emeraldAccent,
                                                    trackColor = colorScheme.surface,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(3.dp))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingEp = entryPendingDelete
    if (pendingEp != null) {
        AlertDialog(
            onDismissRequest = { entryPendingDelete = null },
            title = { Text("Delete Episode?", fontWeight = FontWeight.Black) },
            text = { Text(pendingEp.displayTitle) },
            confirmButton = {
                Button(
                    onClick = {
                        val owner = ownerTaskFor(pendingEp)
                        entryPendingDelete = null
                        if (!owner.isZipPack) {
                            downloadManager.removeDownload(owner.id, deleteFile = true)
                        } else {
                            downloadManager.deleteSingleExtractedEpisode(owner.id, pendingEp)
                        }
                        scope.launch {
                            loadCombinedSeriesInspect()
                            if (inspectResult?.videoEntries.isNullOrEmpty()) {
                                onDismiss()
                            }
                        }
                        Toast.makeText(context, "Episode deleted", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text("Delete", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { entryPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private enum class ZipEntryAction {
    PLAY_IN_APP,
    OPEN_EXTERNAL,
    SHARE_FILE
}

private fun shareExtractedEpisode(context: Context, file: File, displayName: String) {
    if (!file.exists() || !file.isFile || file.length() <= 0L) {
        Toast.makeText(context, "Extracted episode file not found", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val safeDisplayName = displayName.substringAfterLast('/').substringAfterLast('\\').ifBlank { file.name }
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file,
                safeDisplayName
            )
        }.getOrElse {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
        }
        val mimeType = ContentFormatters.resolveDownloadMimeType(safeDisplayName)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, safeDisplayName)
            putExtra(Intent.EXTRA_SUBJECT, safeDisplayName)
            clipData = ClipData.newUri(context.contentResolver, safeDisplayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "Share $safeDisplayName").apply {
                clipData = ClipData.newRawUri(safeDisplayName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (e: Exception) {
        Toast.makeText(context, "Unable to share episode: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}

private fun openExtractedEpisodeExternally(context: Context, file: File, displayName: String) {
    if (!file.exists() || !file.isFile || file.length() <= 0L) {
        Toast.makeText(context, "Extracted episode file not found", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val safeDisplayName = displayName.substringAfterLast('/').substringAfterLast('\\').ifBlank { file.name }
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file,
                safeDisplayName
            )
        }.getOrElse {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
        }
        val specificMime = ContentFormatters.resolveDownloadMimeType(safeDisplayName.ifBlank { file.name })
        val pm = context.packageManager
        val specificIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, specificMime)
            putExtra(Intent.EXTRA_TITLE, safeDisplayName)
            clipData = ClipData.newRawUri(safeDisplayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val finalIntent = if (specificMime == "video/*" || specificIntent.resolveActivity(pm) != null) {
            specificIntent
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                putExtra(Intent.EXTRA_TITLE, safeDisplayName)
                clipData = ClipData.newRawUri(safeDisplayName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(
            Intent.createChooser(finalIntent, "Play with…").apply {
                clipData = ClipData.newRawUri(safeDisplayName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        Toast.makeText(context, "No video player found", Toast.LENGTH_SHORT).show()
    }
}

private fun openZipArchiveExternally(context: Context, zipFile: File, mimeType: String) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            zipFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "application/zip" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, "Open ZIP with…").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        Toast.makeText(context, "No app found to open this ZIP file", Toast.LENGTH_SHORT).show()
    }
}
