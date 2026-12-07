package com.moviznow.app.data.util

import android.content.Context
import com.moviznow.app.data.download.InAppDownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext
import org.json.JSONArray
import org.json.JSONObject

data class ZipVideoEntry(
    val entryName: String,
    val fileName: String,
    val folderPath: String,
    val displayTitle: String,
    val seasonNumber: Int,
    val episodeNumber: Int?,
    val seasonEpisodeTag: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val extension: String,
    val matchingSubtitleEntry: String? = null,
    val extractedFile: File? = null,
    val cleanFileName: String = ""
)

data class ZipSeasonGroup(
    val seasonNumber: Int,
    val label: String,
    val episodes: List<ZipVideoEntry>
)

data class ZipInspectResult(
    val zipFile: File,
    val totalEntriesCount: Int = 0,
    val videoEntries: List<ZipVideoEntry> = emptyList(),
    val seasons: List<ZipSeasonGroup> = emptyList(),
    val hasMultipleSeasons: Boolean = false,
    val isValidZip: Boolean = false,
    val errorMessage: String? = null
)

object ZipPackManager {

    private val backgroundExportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class CachedInspectEntry(
        val fileLength: Long,
        val lastModified: Long,
        val result: ZipInspectResult
    )

    private val inspectCache = ConcurrentHashMap<String, CachedInspectEntry>()

    private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "m4v", "avi", "mov", "webm", "ts")
    private val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa", "sub")

    private val SXX_EXX_REGEX = Regex("""(?i)(?:^|[^a-z0-9])S(\d{1,2})\s*[._-]?\s*E(\d{1,3})(?:[^0-9]|$)""")
    private val NXNN_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(\d{1,2})x(\d{1,3})(?:[^0-9]|$)""")
    private val FOLDER_SEASON_REGEX = Regex("""(?i)(?:season|series|s)[\s._-]*(\d{1,2})(?:\b|[^0-9])""")
    private val PACK_SEASON_REGEX = Regex("""(?i)(?:\bseason[\s._-]*(\d{1,2})\b|\bS(\d{1,2})\b)""")
    private val EPISODE_WORD_REGEX = Regex("""(?i)(?:episode|ep\.?)[\s._-]*(\d{1,3})(?:\b|[^0-9])""")
    private val STANDALONE_E_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(])E(\d{1,3})(?=[\s._\-\]\).]|$)""")
    private val TECH_NOISE_REGEX = Regex(
        """(?i)\b(?:19\d{2}|20\d{2}|2160p|1440p|1080p|720p|540p|480p|360p|240p|4k|8k|uhd|fhd|hd|10bit|8bit|x264|x265|h\.?264|h\.?265|hevc|avc|aac\d*|ac3|eac3|ddp?5\.?1|dts|hdr10?\+?)\b"""
    )
    private val LEADING_EP_REGEX = Regex("""^(\d{1,3})[\s._-]+""")
    private val BRACKET_EP_REGEX = Regex("""[\[\(](\d{1,3})[\]\)]""")
    private val DELIMITED_EP_REGEX = Regex("""[\s._-](\d{1,3})(?:[\s._-]|$)""")
    private val FILE_EXT_REGEX = Regex("""\.[a-z0-9]{2,4}$""", RegexOption.IGNORE_CASE)
    private val ILLEGAL_PATH_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    private const val MANIFEST_FILE_NAME = ".moviz_manifest.json"

    data class ZipBatchExtractResult(
        val successCount: Int,
        val totalCount: Int,
        val extractedFiles: List<File>,
        val inspectResult: ZipInspectResult
    )

    fun isZipFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4L) return false
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(4)
                val read = fis.read(header)
                read >= 4 &&
                    header[0] == 'P'.code.toByte() &&
                    header[1] == 'K'.code.toByte() &&
                    ((header[2] == 3.toByte() && header[3] == 4.toByte()) ||
                        (header[2] == 5.toByte() && header[3] == 6.toByte()))
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getExtractedDir(context: Context, taskId: String): File {
        val safeId = taskId.replace(ILLEGAL_PATH_CHARS, "_").ifBlank { "zip_pack" }
        val baseDir = File(InAppDownloadManager.getInstance(context).getDownloadsDirectory(), "extracted_zips")
        val target = File(baseDir, safeId)
        if (!target.exists()) target.mkdirs()
        return target
    }

    fun hasExtractedEpisodes(context: Context, taskId: String): Boolean {
        val safeId = taskId.replace(ILLEGAL_PATH_CHARS, "_").ifBlank { "zip_pack" }
        val baseDir = File(InAppDownloadManager.getInstance(context).getDownloadsDirectory(), "extracted_zips")
        val dir = File(baseDir, safeId)
        if (!dir.exists() || !dir.isDirectory) return false
        return dir.listFiles()?.any { f ->
            f.isFile &&
                f.length() > 0L &&
                f.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in VIDEO_EXTENSIONS
        } == true
    }

    fun getExtractedBytesForTask(context: Context, taskId: String): Long {
        val dir = getExtractedDir(context, taskId)
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter {
                it.isFile &&
                    it.name != MANIFEST_FILE_NAME &&
                    !it.name.endsWith(".part", ignoreCase = true)
            }
            .sumOf { it.length() }
    }

    fun deleteExtractedForTask(context: Context, taskId: String): Boolean {
        clearInspectCacheForTask(taskId)
        val dir = getExtractedDir(context, taskId)
        return runCatching {
            if (dir.exists()) dir.deleteRecursively() else true
        }.getOrDefault(false)
    }

    fun clearInspectCacheForTask(taskId: String) {
        val prefix = "${taskId}_"
        inspectCache.keys.removeAll { it.startsWith(prefix) }
    }

    fun getExistingExtractedFile(context: Context, taskId: String, entry: ZipVideoEntry): File? {
        val extractedDir = getExtractedDir(context, taskId)
        return findExistingExtractedFile(
            extractedDir = extractedDir,
            entryName = entry.entryName,
            fileName = entry.fileName,
            expectedSize = entry.uncompressedSize,
            preferredCleanFileName = entry.cleanFileName
        )
    }

    fun getCachedInspectResult(
        context: Context,
        zipFile: File,
        taskId: String,
        seriesTitle: String = "",
        qualityLabel: String = "",
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap()
    ): ZipInspectResult? {
        if (!zipFile.exists() || !zipFile.isFile) return null
        val cacheKey = "${taskId}_${zipFile.absolutePath}"
        val cached = inspectCache[cacheKey] ?: return null
        if (cached.fileLength != zipFile.length() || cached.lastModified != zipFile.lastModified()) {
            inspectCache.remove(cacheKey)
            return null
        }
        val refreshed = refreshInspectExtractedFiles(context, taskId, cached.result)
        return if (seriesTitle.isNotBlank() || qualityLabel.isNotBlank() || catalogEpisodeTitles.isNotEmpty()) {
            enrichInspectResultWithTitles(
                context = context,
                taskId = taskId,
                result = refreshed,
                seriesTitle = seriesTitle,
                qualityLabel = qualityLabel,
                catalogEpisodeTitles = catalogEpisodeTitles
            )
        } else {
            refreshed
        }
    }

    fun enrichInspectResultWithTitles(
        context: Context,
        taskId: String,
        result: ZipInspectResult,
        seriesTitle: String,
        qualityLabel: String,
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap()
    ): ZipInspectResult {
        if (!result.isValidZip || result.videoEntries.isEmpty()) return result
        val extractedDir = getExtractedDir(context, taskId)
        val usedCleanNames = HashSet<String>()
        val updatedEntries = result.videoEntries.map { entry ->
            val catEpTitle = entry.episodeNumber?.let { catalogEpisodeTitles[entry.seasonNumber to it] }
            val formattedDisplay = ContentFormatters.formatZipEpisodeDisplayTitle(
                seriesTitle = seriesTitle.ifBlank { result.zipFile.nameWithoutExtension },
                seasonNumber = entry.seasonNumber,
                episodeNumber = entry.episodeNumber,
                seasonEpisodeTag = entry.seasonEpisodeTag,
                catalogEpisodeTitle = catEpTitle,
                qualityLabel = qualityLabel,
                rawFileName = entry.fileName
            )
            val resolvedQ = ContentFormatters.extractCleanZipQuality(
                qualityLabel = qualityLabel,
                rawFileName = entry.fileName
            )
            val baseCleanFile = ContentFormatters.buildDownloadFileName(
                displayTitle = formattedDisplay,
                streamUrl = entry.fileName,
                linkName = resolvedQ,
                forceMkvForVideo = true,
                forceZip = false
            )
            val uniqueCleanFile = if (usedCleanNames.add(baseCleanFile.lowercase(Locale.ROOT))) {
                baseCleanFile
            } else {
                val hash = entry.entryName.hashCode().toUInt().toString(16)
                val dotIdx = baseCleanFile.lastIndexOf('.')
                if (dotIdx > 0) "${baseCleanFile.substring(0, dotIdx)}_${hash}${baseCleanFile.substring(dotIdx)}"
                else "${baseCleanFile}_$hash"
            }
            val found = findExistingExtractedFile(
                extractedDir = extractedDir,
                entryName = entry.entryName,
                fileName = entry.fileName,
                expectedSize = entry.uncompressedSize,
                preferredCleanFileName = uniqueCleanFile
            ) ?: entry.extractedFile?.takeIf { it.exists() && it.length() > 0L }
            entry.copy(
                displayTitle = formattedDisplay,
                cleanFileName = uniqueCleanFile,
                extractedFile = found
            )
        }
        val entryMap = updatedEntries.associateBy { it.entryName }
        val updatedSeasons = result.seasons.map { grp ->
            grp.copy(episodes = grp.episodes.map { ep -> entryMap[ep.entryName] ?: ep })
        }
        val enriched = result.copy(videoEntries = updatedEntries, seasons = updatedSeasons)
        inspectCache["${taskId}_${result.zipFile.absolutePath}"]?.let { prev ->
            inspectCache["${taskId}_${result.zipFile.absolutePath}"] = prev.copy(result = enriched)
        }
        return enriched
    }

    fun refreshInspectExtractedFiles(context: Context, taskId: String, result: ZipInspectResult): ZipInspectResult {
        if (!result.isValidZip || result.videoEntries.isEmpty()) return result
        val extractedDir = getExtractedDir(context, taskId)
        val updatedEntries = result.videoEntries.map { entry ->
            val found = findExistingExtractedFile(
                extractedDir = extractedDir,
                entryName = entry.entryName,
                fileName = entry.fileName,
                expectedSize = entry.uncompressedSize,
                preferredCleanFileName = entry.cleanFileName
            )
            if (found?.absolutePath == entry.extractedFile?.absolutePath) entry else entry.copy(extractedFile = found)
        }
        val entryMap = updatedEntries.associateBy { it.entryName }
        val updatedSeasons = result.seasons.map { grp ->
            grp.copy(episodes = grp.episodes.map { ep -> entryMap[ep.entryName] ?: ep })
        }
        return result.copy(videoEntries = updatedEntries, seasons = updatedSeasons)
    }

    fun ensureSubtitleAndExportAsync(
        context: Context,
        zipFile: File,
        entry: ZipVideoEntry,
        extractedFile: File,
        seriesTitle: String,
        qualityLabel: String
    ) {
        val appContext = context.applicationContext
        val effectiveSeriesTitle = seriesTitle.ifBlank { zipFile.nameWithoutExtension }
        backgroundExportScope.launch {
            if (zipFile.exists() && zipFile.isFile) {
                runCatching { extractMatchingSubtitleIfNeeded(zipFile, entry, extractedFile) }
            }
            runCatching {
                InAppDownloadManager.getInstance(appContext).exportExtractedEpisodeToPublicDownloads(
                    sourceFile = extractedFile,
                    seriesTitle = effectiveSeriesTitle,
                    seasonEpisodeTag = entry.seasonEpisodeTag,
                    qualityLabel = qualityLabel,
                    originalEntryFileName = entry.fileName,
                    preferredExportFileName = entry.cleanFileName
                )
            }
        }
    }

    private fun saveExtractedManifest(
        extractedDir: File,
        seriesTitle: String,
        qualityLabel: String,
        entries: List<ZipVideoEntry>
    ) {
        runCatching {
            val root = JSONObject().apply {
                put("seriesTitle", seriesTitle)
                put("qualityLabel", qualityLabel)
                put("updatedAt", System.currentTimeMillis())
                val arr = JSONArray()
                entries.forEach { ep ->
                    val actualFile = ep.extractedFile?.takeIf { it.exists() && it.isFile && it.length() > 0L }
                        ?: return@forEach
                    arr.put(
                        JSONObject().apply {
                            put("entryName", ep.entryName)
                            put("fileName", ep.fileName)
                            put("folderPath", ep.folderPath)
                            put("displayTitle", ep.displayTitle)
                            put("seasonNumber", ep.seasonNumber)
                            if (ep.episodeNumber != null) put("episodeNumber", ep.episodeNumber)
                            put("seasonEpisodeTag", ep.seasonEpisodeTag)
                            put("compressedSize", ep.compressedSize)
                            put("uncompressedSize", actualFile.length())
                            put("extension", ep.extension)
                            if (!ep.matchingSubtitleEntry.isNullOrBlank()) {
                                put("matchingSubtitleEntry", ep.matchingSubtitleEntry)
                            }
                            put("cleanFileName", ep.cleanFileName.ifBlank { actualFile.name })
                            put("extractedFileName", actualFile.name)
                        }
                    )
                }
                put("entries", arr)
            }
            File(extractedDir, MANIFEST_FILE_NAME).writeText(root.toString())
        }
    }

    fun inspectTaskOrDirectory(
        context: Context,
        pathFile: File,
        taskId: String,
        fallbackTitle: String = "",
        seriesTitle: String = "",
        qualityLabel: String = "",
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap()
    ): ZipInspectResult? {
        if (pathFile.exists() && pathFile.isFile && isZipFile(pathFile)) {
            return null // Caller should run suspend inspectZip(...)
        }
        return inspectExtractedDirectorySync(
            context = context,
            taskId = taskId,
            fallbackTitle = fallbackTitle,
            seriesTitle = seriesTitle,
            qualityLabel = qualityLabel,
            catalogEpisodeTitles = catalogEpisodeTitles
        )
    }

    fun inspectExtractedDirectorySync(
        context: Context,
        taskId: String,
        fallbackTitle: String = "",
        seriesTitle: String = "",
        qualityLabel: String = "",
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap()
    ): ZipInspectResult {
        val extractedDir = getExtractedDir(context, taskId)
        val manifestFile = File(extractedDir, MANIFEST_FILE_NAME)
        val resolvedSeriesHint = seriesTitle.ifBlank { fallbackTitle }
        val rawEntries = mutableListOf<ZipVideoEntry>()
        var manifestSeriesTitle = resolvedSeriesHint
        var manifestQuality = qualityLabel

        if (manifestFile.exists() && manifestFile.isFile) {
            runCatching {
                val root = JSONObject(manifestFile.readText())
                if (manifestSeriesTitle.isBlank()) {
                    manifestSeriesTitle = root.optString("seriesTitle", "")
                }
                if (manifestQuality.isBlank()) {
                    manifestQuality = root.optString("qualityLabel", "")
                }
                val arr = root.optJSONArray("entries")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val extractedName = obj.optString("extractedFileName", "").ifBlank {
                            obj.optString("cleanFileName", "")
                        }
                        val epFile = extractedName.takeIf { it.isNotBlank() }?.let { File(extractedDir, it) }
                            ?.takeIf { it.exists() && it.isFile && it.length() > 0L }
                            ?: continue
                        val sNum = obj.optInt("seasonNumber", 1)
                        val eNum = if (obj.has("episodeNumber")) obj.optInt("episodeNumber") else null
                        val entryName = obj.optString("entryName", extractedName)
                        val origFileName = obj.optString("fileName", epFile.name)
                        val tag = obj.optString("seasonEpisodeTag", "").ifBlank {
                            val sPad = sNum.coerceAtLeast(0).toString().padStart(2, '0')
                            if (eNum != null) "S${sPad}E${eNum.coerceAtLeast(0).toString().padStart(2, '0')}" else "S$sPad"
                        }
                        val ext = obj.optString("extension", epFile.extension.uppercase(Locale.ROOT))
                        val catTitle = eNum?.let { catalogEpisodeTitles[sNum to it] }
                        val cleanDisplay = ContentFormatters.formatZipEpisodeDisplayTitle(
                            seriesTitle = manifestSeriesTitle.ifBlank { epFile.nameWithoutExtension },
                            seasonNumber = sNum,
                            episodeNumber = eNum,
                            seasonEpisodeTag = tag,
                            catalogEpisodeTitle = catTitle,
                            qualityLabel = manifestQuality,
                            rawFileName = origFileName
                        )
                        val subExt = obj.optString("matchingSubtitleEntry", "").ifBlank {
                            SUBTITLE_EXTENSIONS.firstOrNull { se ->
                                File(extractedDir, "${epFile.nameWithoutExtension}.$se").exists()
                            }.orEmpty()
                        }.takeIf { it.isNotBlank() }

                        rawEntries += ZipVideoEntry(
                            entryName = entryName,
                            fileName = origFileName,
                            folderPath = obj.optString("folderPath", ""),
                            displayTitle = cleanDisplay,
                            seasonNumber = sNum,
                            episodeNumber = eNum,
                            seasonEpisodeTag = tag,
                            compressedSize = epFile.length(),
                            uncompressedSize = epFile.length(),
                            extension = ext.uppercase(Locale.ROOT),
                            matchingSubtitleEntry = subExt,
                            extractedFile = epFile,
                            cleanFileName = epFile.name
                        )
                    }
                }
            }
        }

        // Also scan directory for any extracted video files not listed in manifest
        val knownPaths = rawEntries.mapNotNull { it.extractedFile?.absolutePath }.toHashSet()
        val extraFiles = extractedDir.listFiles()
            ?.filter { f ->
                f.isFile &&
                    f.length() > 0L &&
                    f.absolutePath !in knownPaths &&
                    f.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in VIDEO_EXTENSIONS
            }
            .orEmpty()
        for (f in extraFiles) {
            val parsed = parseSeasonAndEpisodeFromPath(f.name)
            val fallbackSeason = detectSeasonFromText("$manifestSeriesTitle $fallbackTitle ${f.name}") ?: 1
            val sNum = parsed.season ?: fallbackSeason
            val eNum = parsed.episode
            val sPad = sNum.coerceAtLeast(0).toString().padStart(2, '0')
            val tag = if (eNum != null) "S${sPad}E${eNum.coerceAtLeast(0).toString().padStart(2, '0')}" else "S$sPad"
            val catTitle = eNum?.let { catalogEpisodeTitles[sNum to it] }
            val cleanDisplay = ContentFormatters.formatZipEpisodeDisplayTitle(
                seriesTitle = manifestSeriesTitle.ifBlank { f.nameWithoutExtension },
                seasonNumber = sNum,
                episodeNumber = eNum,
                seasonEpisodeTag = tag,
                catalogEpisodeTitle = catTitle,
                qualityLabel = manifestQuality,
                rawFileName = f.name
            )
            val subExt = SUBTITLE_EXTENSIONS.firstOrNull { se ->
                File(extractedDir, "${f.nameWithoutExtension}.$se").exists()
            }
            rawEntries += ZipVideoEntry(
                entryName = f.name,
                fileName = f.name,
                folderPath = "",
                displayTitle = cleanDisplay,
                seasonNumber = sNum,
                episodeNumber = eNum,
                seasonEpisodeTag = tag,
                compressedSize = f.length(),
                uncompressedSize = f.length(),
                extension = f.extension.uppercase(Locale.ROOT),
                matchingSubtitleEntry = subExt,
                extractedFile = f,
                cleanFileName = f.name
            )
        }

        if (rawEntries.isEmpty()) {
            return ZipInspectResult(
                zipFile = extractedDir,
                isValidZip = false,
                errorMessage = "No extracted episodes found on storage."
            )
        }

        val sorted = rawEntries.sortedWith(
            compareBy<ZipVideoEntry>(
                { it.seasonNumber },
                { it.episodeNumber ?: Int.MAX_VALUE },
                { it.displayTitle.lowercase(Locale.ROOT) }
            )
        )
        val seasonGroups = sorted
            .groupBy { it.seasonNumber }
            .toSortedMap()
            .map { (seasonNum, eps) ->
                val label = if (seasonNum <= 0) "Specials / Bonus" else "Season $seasonNum"
                ZipSeasonGroup(seasonNumber = seasonNum, label = label, episodes = eps)
            }
        return ZipInspectResult(
            zipFile = extractedDir,
            totalEntriesCount = sorted.size,
            videoEntries = sorted,
            seasons = seasonGroups,
            hasMultipleSeasons = seasonGroups.size > 1,
            isValidZip = true
        )
    }

    fun deleteSingleExtractedEntry(context: Context, taskId: String, entry: ZipVideoEntry): Boolean {
        val extractedDir = getExtractedDir(context, taskId)
        val target = entry.extractedFile?.takeIf { it.exists() }
            ?: findExistingExtractedFile(
                extractedDir = extractedDir,
                entryName = entry.entryName,
                fileName = entry.fileName,
                expectedSize = entry.uncompressedSize,
                preferredCleanFileName = entry.cleanFileName
            )
        var deletedAny = false
        if (target != null && target.exists()) {
            val stem = target.nameWithoutExtension
            deletedAny = runCatching { target.delete() }.getOrDefault(false)
            SUBTITLE_EXTENSIONS.forEach { se ->
                val sub = File(extractedDir, "$stem.$se")
                if (sub.exists()) runCatching { sub.delete() }
            }
        }
        // Update manifest so deleted entry stays gone
        val manifestFile = File(extractedDir, MANIFEST_FILE_NAME)
        if (manifestFile.exists()) {
            runCatching {
                val root = JSONObject(manifestFile.readText())
                val arr = root.optJSONArray("entries")
                if (arr != null) {
                    val kept = JSONArray()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val eName = obj.optString("entryName", "")
                        val cName = obj.optString("extractedFileName", "")
                        if (eName != entry.entryName && cName != target?.name) {
                            kept.put(obj)
                        }
                    }
                    root.put("entries", kept)
                    manifestFile.writeText(root.toString())
                }
            }
        }
        clearInspectCacheForTask(taskId)
        return deletedAny
    }

    private fun buildExtractedFileTarget(extractedDir: File, entry: ZipVideoEntry): File {
        val cleanBase = entry.cleanFileName
            .replace(ILLEGAL_PATH_CHARS, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanBase.isNotBlank()) {
            return File(extractedDir, cleanBase)
        }
        val entryHash = entry.entryName.hashCode().toUInt().toString(16)
        val fallbackBase = entry.fileName.replace(ILLEGAL_PATH_CHARS, "_").ifBlank { "episode.${entry.extension}" }
        return File(extractedDir, "${entryHash}_$fallbackBase")
    }

    private fun findExistingExtractedFile(
        extractedDir: File,
        entryName: String,
        fileName: String,
        expectedSize: Long,
        preferredCleanFileName: String = ""
    ): File? {
        val cleanBaseName = preferredCleanFileName
            .replace(ILLEGAL_PATH_CHARS, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val cleanCandidate = if (cleanBaseName.isNotBlank()) File(extractedDir, cleanBaseName) else null
        if (cleanCandidate != null &&
            cleanCandidate.exists() &&
            cleanCandidate.isFile &&
            cleanCandidate.length() > 0L &&
            (expectedSize <= 0L || cleanCandidate.length() == expectedSize)
        ) {
            return cleanCandidate
        }

        val entryHash = entryName.hashCode().toUInt().toString(16)
        val legacyBase = fileName.replace(ILLEGAL_PATH_CHARS, "_").ifBlank { "episode" }
        val legacyCandidate = File(extractedDir, "${entryHash}_$legacyBase")
        if (!legacyCandidate.exists() || !legacyCandidate.isFile || legacyCandidate.length() <= 0L) return null
        if (expectedSize > 0L && legacyCandidate.length() != expectedSize) return null

        // Automatically rename legacy raw-named extracted files (and sidecar subtitles) to our clean MovizNow filename
        if (cleanCandidate != null && legacyCandidate.absolutePath != cleanCandidate.absolutePath) {
            val legacyStem = legacyCandidate.nameWithoutExtension
            val renamed = runCatching {
                if (cleanCandidate.exists()) cleanCandidate.delete()
                legacyCandidate.renameTo(cleanCandidate)
            }.getOrDefault(false)
            if (renamed && cleanCandidate.exists()) {
                val cleanStem = cleanCandidate.nameWithoutExtension
                SUBTITLE_EXTENSIONS.forEach { subExt ->
                    val oldSub = File(extractedDir, "$legacyStem.$subExt")
                    if (oldSub.exists() && oldSub.isFile) {
                        val newSub = File(extractedDir, "$cleanStem.$subExt")
                        runCatching { oldSub.renameTo(newSub) }
                    }
                }
                return cleanCandidate
            }
        }
        return legacyCandidate
    }

    private fun openZipFileSafe(file: File): ZipFile {
        return try {
            ZipFile(file, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ZipFile(file)
        }
    }

    private fun detectSeasonFromText(text: String): Int? {
        val sxe = SXX_EXX_REGEX.find(text)
        if (sxe != null) return sxe.groupValues[1].toIntOrNull()
        val nxn = NXNN_REGEX.find(text)
        if (nxn != null) return nxn.groupValues[1].toIntOrNull()
        val pack = PACK_SEASON_REGEX.find(text)
        if (pack != null) {
            return (pack.groupValues[1].ifBlank { pack.groupValues[2] }).toIntOrNull()
        }
        return null
    }

    private data class ParsedSeasonEpisode(
        val season: Int?,
        val episode: Int?
    )

    private fun parseSeasonAndEpisodeFromPath(entryName: String): ParsedSeasonEpisode {
        val normalizedPath = entryName.replace('\\', '/')
        val fileName = normalizedPath.substringAfterLast('/')
        val folderPath = normalizedPath.substringBeforeLast('/', "")
        val baseName = fileName.replace(FILE_EXT_REGEX, "")

        var season: Int? = null
        var episode: Int? = null

        // 1. Combined SxxExx or NxNN in filename or full path
        val sxe = SXX_EXX_REGEX.find(baseName) ?: SXX_EXX_REGEX.find(normalizedPath)
        if (sxe != null) {
            season = sxe.groupValues[1].toIntOrNull()
            episode = sxe.groupValues[2].toIntOrNull()
        } else {
            val nxn = NXNN_REGEX.find(baseName) ?: NXNN_REGEX.find(normalizedPath)
            if (nxn != null) {
                season = nxn.groupValues[1].toIntOrNull()
                episode = nxn.groupValues[2].toIntOrNull()
            }
        }

        // 2. Folder path season (e.g. "Season 2/03.mkv", "S02/Ep 03.mkv")
        if (season == null && folderPath.isNotBlank()) {
            val segments = folderPath.split('/').filter { it.isNotBlank() }.reversed()
            for (seg in segments) {
                val m = FOLDER_SEASON_REGEX.find(seg)
                if (m != null) {
                    val parsed = m.groupValues[1].toIntOrNull()
                    if (parsed != null && parsed in 0..99) {
                        season = parsed
                        break
                    }
                }
            }
        }

        // 3. Explicit season in filename if still missing
        if (season == null) {
            val packMatch = PACK_SEASON_REGEX.find(baseName)
            if (packMatch != null) {
                val parsed = (packMatch.groupValues[1].ifBlank { packMatch.groupValues[2] }).toIntOrNull()
                if (parsed != null && parsed in 0..99) season = parsed
            }
        }

        // 4. Episode extraction if not already matched from SxxExx / NxNN
        if (episode == null) {
            val epWord = EPISODE_WORD_REGEX.find(baseName)
            if (epWord != null) {
                episode = epWord.groupValues[1].toIntOrNull()
            }
        }
        if (episode == null) {
            val standE = STANDALONE_E_REGEX.find(baseName)
            if (standE != null) {
                episode = standE.groupValues[1].toIntOrNull()
            }
        }
        if (episode == null) {
            val cleanedForNumeric = baseName
                .replace(TECH_NOISE_REGEX, " ")
                .replace(PACK_SEASON_REGEX, " ")
                .trim()
            val numStr = LEADING_EP_REGEX.find(cleanedForNumeric)?.groupValues?.getOrNull(1)
                ?: BRACKET_EP_REGEX.find(cleanedForNumeric)?.groupValues?.getOrNull(1)
                ?: DELIMITED_EP_REGEX.findAll(cleanedForNumeric)
                    .mapNotNull { it.groupValues.getOrNull(1) }
                    .firstOrNull { cand ->
                        val v = cand.toIntOrNull() ?: -1
                        v in 1..400
                    }
            episode = numStr?.toIntOrNull()
        }

        return ParsedSeasonEpisode(season = season, episode = episode)
    }

    suspend fun inspectZip(
        context: Context,
        zipFile: File,
        taskId: String,
        fallbackTitle: String = "",
        seriesTitle: String = "",
        qualityLabel: String = "",
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap()
    ): ZipInspectResult = withContext(Dispatchers.IO) {
        if (!zipFile.exists() || !zipFile.isFile) {
            return@withContext ZipInspectResult(
                zipFile = zipFile,
                isValidZip = false,
                errorMessage = "ZIP file not found on storage."
            )
        }
        getCachedInspectResult(
            context = context,
            zipFile = zipFile,
            taskId = taskId,
            seriesTitle = seriesTitle,
            qualityLabel = qualityLabel,
            catalogEpisodeTitles = catalogEpisodeTitles
        )?.let { cachedRes ->
            return@withContext cachedRes
        }
        if (!isZipFile(zipFile)) {
            return@withContext ZipInspectResult(
                zipFile = zipFile,
                isValidZip = false,
                errorMessage = "This file is not a valid or completed ZIP archive."
            )
        }

        val extractedDir = getExtractedDir(context, taskId)
        val resolvedSeriesHint = seriesTitle.ifBlank { fallbackTitle }.ifBlank { zipFile.nameWithoutExtension }
        val resolvedQualityHint = qualityLabel.ifBlank {
            ContentFormatters.extractCleanZipQuality(qualityLabel = fallbackTitle, rawFileName = zipFile.name)
        }
        val fallbackSeason = detectSeasonFromText("$resolvedSeriesHint $fallbackTitle ${zipFile.name}")

        try {
            openZipFileSafe(zipFile).use { zip ->
                val rawVideoItems = mutableListOf<ZipEntry>()
                val subtitleItems = mutableListOf<ZipEntry>()
                var totalEntries = 0

                val enumEntries = zip.entries()
                while (enumEntries.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    val entry = enumEntries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name.replace('\\', '/')
                    val fileName = name.substringAfterLast('/')
                    if (name.startsWith("__MACOSX/", ignoreCase = true) ||
                        fileName.startsWith("._") ||
                        fileName.equals(".DS_Store", ignoreCase = true)
                    ) {
                        continue
                    }
                    totalEntries++
                    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext in VIDEO_EXTENSIONS) {
                        rawVideoItems.add(entry)
                    } else if (ext in SUBTITLE_EXTENSIONS) {
                        subtitleItems.add(entry)
                    }
                }

                if (rawVideoItems.isEmpty()) {
                    return@withContext ZipInspectResult(
                        zipFile = zipFile,
                        totalEntriesCount = totalEntries,
                        videoEntries = emptyList(),
                        seasons = emptyList(),
                        hasMultipleSeasons = false,
                        isValidZip = true,
                        errorMessage = if (totalEntries == 0) {
                            "This ZIP archive is empty."
                        } else {
                            "No playable video files found inside this ZIP ($totalEntries other files)."
                        }
                    )
                }

                // Parse preliminary season/episode info for every video entry
                val prelim = rawVideoItems.map { entry ->
                    val entryPath = entry.name.replace('\\', '/')
                    val parsed = parseSeasonAndEpisodeFromPath(entryPath)
                    Triple(entry, entryPath, parsed)
                }

                // Determine best default season when an entry omits season explicitly
                val explicitSeasons = prelim.mapNotNull { it.third.season }.distinct()
                val inferredDefaultSeason = when {
                    fallbackSeason != null -> fallbackSeason
                    explicitSeasons.size == 1 -> explicitSeasons.first()
                    else -> 1
                }

                // Pre-index subtitles with normalized basename + parsed season/episode
                val parsedSubtitles = subtitleItems.map { subEntry ->
                    val subPath = subEntry.name.replace('\\', '/')
                    val subBase = subPath.substringAfterLast('/').replace(FILE_EXT_REGEX, "")
                        .replace(Regex("""(?i)\.(?:en|eng|hi|hin|ur|urd|es|spa|fr|ar|ara)$"""), "")
                    val subParsed = parseSeasonAndEpisodeFromPath(subPath)
                    Triple(subPath, subBase.lowercase(Locale.ROOT), subParsed)
                }

                val usedCleanFileNames = HashSet<String>()
                val builtVideos = prelim.map { (entry, entryPath, parsed) ->
                    val fileName = entryPath.substringAfterLast('/')
                    val folderPath = entryPath.substringBeforeLast('/', "")
                    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val resolvedSeason = parsed.season ?: inferredDefaultSeason
                    val resolvedEpisode = parsed.episode

                    val sPad = resolvedSeason.coerceAtLeast(0).toString().padStart(2, '0')
                    val tag = if (resolvedEpisode != null) {
                        val ePad = resolvedEpisode.coerceAtLeast(0).toString().padStart(2, '0')
                        "S${sPad}E${ePad}"
                    } else {
                        "S$sPad"
                    }

                    val videoBase = fileName.replace(FILE_EXT_REGEX, "").lowercase(Locale.ROOT)
                    val matchedSub = parsedSubtitles.firstOrNull { (_, subBase, _) ->
                        subBase == videoBase || subBase.startsWith("$videoBase.")
                    }?.first ?: if (resolvedEpisode != null) {
                        parsedSubtitles.firstOrNull { (_, _, subParsed) ->
                            val subSeason = subParsed.season ?: inferredDefaultSeason
                            subSeason == resolvedSeason && subParsed.episode == resolvedEpisode
                        }?.first
                    } else null

                    val catEpTitle = if (resolvedEpisode != null) {
                        catalogEpisodeTitles[resolvedSeason to resolvedEpisode]
                    } else null
                    val cleanDisplayTitle = ContentFormatters.formatZipEpisodeDisplayTitle(
                        seriesTitle = resolvedSeriesHint,
                        seasonNumber = resolvedSeason,
                        episodeNumber = resolvedEpisode,
                        seasonEpisodeTag = tag,
                        catalogEpisodeTitle = catEpTitle,
                        qualityLabel = resolvedQualityHint,
                        rawFileName = fileName
                    )
                    val entryQuality = ContentFormatters.extractCleanZipQuality(
                        qualityLabel = resolvedQualityHint,
                        rawFileName = fileName
                    )
                    val rawCleanFileName = ContentFormatters.buildDownloadFileName(
                        displayTitle = cleanDisplayTitle,
                        streamUrl = fileName,
                        linkName = entryQuality,
                        forceMkvForVideo = true,
                        forceZip = false
                    )
                    val uniqueCleanFileName = if (usedCleanFileNames.add(rawCleanFileName.lowercase(Locale.ROOT))) {
                        rawCleanFileName
                    } else {
                        val hash = entry.name.hashCode().toUInt().toString(16)
                        val dotIdx = rawCleanFileName.lastIndexOf('.')
                        if (dotIdx > 0) "${rawCleanFileName.substring(0, dotIdx)}_${hash}${rawCleanFileName.substring(dotIdx)}"
                        else "${rawCleanFileName}_$hash"
                    }

                    val alreadyExtracted = findExistingExtractedFile(
                        extractedDir = extractedDir,
                        entryName = entry.name,
                        fileName = fileName,
                        expectedSize = entry.size,
                        preferredCleanFileName = uniqueCleanFileName
                    )

                    ZipVideoEntry(
                        entryName = entry.name,
                        fileName = fileName,
                        folderPath = folderPath,
                        displayTitle = cleanDisplayTitle,
                        seasonNumber = resolvedSeason,
                        episodeNumber = resolvedEpisode,
                        seasonEpisodeTag = tag,
                        compressedSize = entry.compressedSize.coerceAtLeast(0L),
                        uncompressedSize = entry.size.coerceAtLeast(0L),
                        extension = ext.uppercase(Locale.ROOT),
                        matchingSubtitleEntry = matchedSub,
                        extractedFile = alreadyExtracted,
                        cleanFileName = uniqueCleanFileName
                    )
                }.sortedWith(
                    compareBy<ZipVideoEntry>(
                        { it.seasonNumber },
                        { it.episodeNumber ?: Int.MAX_VALUE },
                        { it.fileName.lowercase(Locale.ROOT) }
                    )
                )

                val seasonGroups = builtVideos
                    .groupBy { it.seasonNumber }
                    .toSortedMap()
                    .map { (seasonNum, eps) ->
                        val label = if (seasonNum <= 0) "Specials / Bonus" else "Season $seasonNum"
                        ZipSeasonGroup(
                            seasonNumber = seasonNum,
                            label = label,
                            episodes = eps
                        )
                    }

                val builtResult = ZipInspectResult(
                    zipFile = zipFile,
                    totalEntriesCount = totalEntries,
                    videoEntries = builtVideos,
                    seasons = seasonGroups,
                    hasMultipleSeasons = seasonGroups.size > 1,
                    isValidZip = true
                )
                inspectCache["${taskId}_${zipFile.absolutePath}"] = CachedInspectEntry(
                    fileLength = zipFile.length(),
                    lastModified = zipFile.lastModified(),
                    result = builtResult
                )
                builtResult
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ZipInspectResult(
                zipFile = zipFile,
                isValidZip = false,
                errorMessage = "Unable to read ZIP archive: ${e.localizedMessage ?: "Corrupt or incomplete file"}"
            )
        }
    }

    suspend fun extractAllEntriesFromZip(
        context: Context,
        zipFile: File,
        taskId: String,
        fallbackTitle: String = "",
        seriesTitle: String = "",
        qualityLabel: String = "",
        catalogEpisodeTitles: Map<Pair<Int, Int>, String> = emptyMap(),
        onEntryProgress: (index: Int, total: Int, percent: Int, entryTag: String) -> Unit = { _, _, _, _ -> }
    ): ZipBatchExtractResult = withContext(Dispatchers.IO) {
        val inspectRes = inspectZip(
            context = context,
            zipFile = zipFile,
            taskId = taskId,
            fallbackTitle = fallbackTitle,
            seriesTitle = seriesTitle,
            qualityLabel = qualityLabel,
            catalogEpisodeTitles = catalogEpisodeTitles
        )
        if (!inspectRes.isValidZip || inspectRes.videoEntries.isEmpty()) {
            return@withContext ZipBatchExtractResult(
                successCount = 0,
                totalCount = 0,
                extractedFiles = emptyList(),
                inspectResult = inspectRes
            )
        }

        val extractedDir = getExtractedDir(context, taskId)
        val effectiveSeriesTitle = seriesTitle.ifBlank { fallbackTitle }.ifBlank { zipFile.nameWithoutExtension }
        val entries = inspectRes.videoEntries
        val extractedOut = mutableListOf<ZipVideoEntry>()
        val extractedFiles = mutableListOf<File>()
        val downloadMgr = InAppDownloadManager.getInstance(context)

        entries.forEachIndexed { idx, entry ->
            coroutineContext.ensureActive()
            val outFile = extractVideoEntry(
                context = context,
                zipFile = zipFile,
                taskId = taskId,
                entry = entry,
                seriesTitle = effectiveSeriesTitle,
                qualityLabel = qualityLabel,
                exportAsync = false,
                onProgress = { copied, total ->
                    val epFrac = if (total > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    val overallPct = (((idx.toFloat() + epFrac) / entries.size.coerceAtLeast(1)) * 100f).toInt().coerceIn(0, 100)
                    onEntryProgress(idx + 1, entries.size, overallPct, entry.seasonEpisodeTag)
                }
            )
            if (outFile.exists() && outFile.length() > 0L) {
                extractedFiles.add(outFile)
                extractedOut.add(entry.copy(extractedFile = outFile, cleanFileName = outFile.name))
                runCatching {
                    downloadMgr.exportExtractedEpisodeToPublicDownloads(
                        sourceFile = outFile,
                        seriesTitle = effectiveSeriesTitle,
                        seasonEpisodeTag = entry.seasonEpisodeTag,
                        qualityLabel = qualityLabel,
                        originalEntryFileName = entry.fileName,
                        preferredExportFileName = entry.cleanFileName.ifBlank { outFile.name }
                    )
                }
            }
            val pctDone = (((idx + 1).toFloat() / entries.size.coerceAtLeast(1)) * 100f).toInt().coerceIn(0, 100)
            onEntryProgress(idx + 1, entries.size, pctDone, entry.seasonEpisodeTag)
        }

        saveExtractedManifest(
            extractedDir = extractedDir,
            seriesTitle = effectiveSeriesTitle,
            qualityLabel = qualityLabel,
            entries = extractedOut
        )
        val updatedInspect = refreshInspectExtractedFiles(context, taskId, inspectRes)
        ZipBatchExtractResult(
            successCount = extractedFiles.size,
            totalCount = entries.size,
            extractedFiles = extractedFiles,
            inspectResult = updatedInspect
        )
    }

    suspend fun extractVideoEntry(
        context: Context,
        zipFile: File,
        taskId: String,
        entry: ZipVideoEntry,
        seriesTitle: String = "",
        qualityLabel: String = "",
        exportAsync: Boolean = true,
        onProgress: (bytesCopied: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val extractedDir = getExtractedDir(context, taskId)
        val effectiveSeriesTitle = seriesTitle.ifBlank { zipFile.nameWithoutExtension }
        val existing = findExistingExtractedFile(
            extractedDir = extractedDir,
            entryName = entry.entryName,
            fileName = entry.fileName,
            expectedSize = entry.uncompressedSize,
            preferredCleanFileName = entry.cleanFileName
        )
        if (existing != null) {
            if (exportAsync) {
                ensureSubtitleAndExportAsync(
                    context = context,
                    zipFile = zipFile,
                    entry = entry,
                    extractedFile = existing,
                    seriesTitle = effectiveSeriesTitle,
                    qualityLabel = qualityLabel
                )
            } else if (zipFile.exists() && zipFile.isFile) {
                runCatching { extractMatchingSubtitleIfNeeded(zipFile, entry, existing) }
            }
            onProgress(existing.length(), existing.length())
            return@withContext existing
        }

        val targetFile = buildExtractedFileTarget(extractedDir, entry)
        val tempFile = File(extractedDir, "${targetFile.name}.part")
        if (tempFile.exists()) {
            runCatching { tempFile.delete() }
        }

        openZipFileSafe(zipFile).use { zip ->
            val zipEntry = zip.getEntry(entry.entryName)
                ?: throw IllegalStateException("Episode not found inside ZIP archive")
            val totalSize = zipEntry.size.takeIf { it > 0L } ?: entry.uncompressedSize

            try {
                BufferedInputStream(zip.getInputStream(zipEntry), 128 * 1024).use { input ->
                    BufferedOutputStream(FileOutputStream(tempFile), 128 * 1024).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = 0L
                        var lastReportAt = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportAt >= 120L) {
                                lastReportAt = now
                                onProgress(copied, totalSize)
                            }
                        }
                        output.flush()
                        onProgress(copied, totalSize.coerceAtLeast(copied))
                    }
                }
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    throw IllegalStateException("Failed to save extracted episode file")
                }
                extractMatchingSubtitleIfNeeded(zipFile, entry, targetFile)
                if (exportAsync) {
                    ensureSubtitleAndExportAsync(
                        context = context,
                        zipFile = zipFile,
                        entry = entry,
                        extractedFile = targetFile,
                        seriesTitle = effectiveSeriesTitle,
                        qualityLabel = qualityLabel
                    )
                }
                targetFile
            } catch (e: Exception) {
                runCatching { if (tempFile.exists()) tempFile.delete() }
                throw e
            }
        }
    }

    private fun extractMatchingSubtitleIfNeeded(zipFile: File, entry: ZipVideoEntry, videoTargetFile: File) {
        val subEntryName = entry.matchingSubtitleEntry ?: return
        val subExt = subEntryName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (subExt !in SUBTITLE_EXTENSIONS) return
        val subTarget = File(
            videoTargetFile.parentFile,
            "${videoTargetFile.nameWithoutExtension}.$subExt"
        )
        if (subTarget.exists() && subTarget.length() > 0L) return

        runCatching {
            openZipFileSafe(zipFile).use { zip ->
                val subZipEntry = zip.getEntry(subEntryName) ?: return@use
                zip.getInputStream(subZipEntry).use { input ->
                    FileOutputStream(subTarget).use { output ->
                        input.copyTo(output, 16 * 1024)
                    }
                }
            }
        }
    }
}
