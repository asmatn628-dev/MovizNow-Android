package com.moviznow.app.data.download

import android.content.Context
import android.net.Uri
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.PlayerQualityOption
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.data.util.ZipPackManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class LocalMediaSource(
    val id: String,
    val fileUri: String?,
    val qualityName: String,
    val label: String,
    val sizeText: String,
    val sizeBytes: Long,
    val isZipEntry: Boolean = false,
    val zipTaskId: String = "",
    val zipFilePath: String = "",
    val zipEntryName: String = "",
    val zipQualityLabel: String = "",
    val zipSeriesTitle: String = "",
    val sourceUrl: String = "",
    val streamUrl: String = ""
)

/**
 * Matches completed offline downloads (direct video downloads AND completed Season ZIP packs)
 * against catalog movies and series episodes so online playback shows downloaded qualities
 * and Hero Play / quality switches use offline files whenever available.
 */
object DownloadedMediaMatcher {

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val YEAR_SUFFIX_REGEX = Regex("""(?i)\s*\((?:19|20)\d{2}\)\s*$""")
    private val SXX_EXX_REGEX = Regex("""(?i)(?:^|[^a-z0-9])S(\d{1,2})\s*[._-]?\s*E(\d{1,3})(?:[^0-9]|$)""")
    private val RES_TAG_REGEX = Regex("""(?i)\b(2160p|1440p|1080p|720p|540p|480p|360p|240p|4k|2k|8k|uhd|fhd|hd)\b""")

    private fun normalizeTitle(raw: String): String {
        val cleaned = ContentFormatters.cleanSeriesBaseTitle(raw).ifBlank { raw }
        return cleaned
            .replace(YEAR_SUFFIX_REGEX, "")
            .replace(Regex("""(?i)\b(?:zip\s*pack|zip|rar|complete|season\s*\d{1,2}|s\d{1,2}\s*e\d{1,3}|s\d{1,2})\b"""), " ")
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
    }

    private fun normalizeQualityKey(quality: String): String {
        val lower = quality.lowercase(Locale.ROOT).trim()
        val res = RES_TAG_REGEX.find(lower)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        if (!res.isNullOrBlank()) {
            return when (res) {
                "4k", "uhd" -> "2160p"
                "2k" -> "1440p"
                "fhd" -> "1080p"
                "hd" -> "720p"
                else -> res
            }
        }
        return lower.replace(NON_ALNUM_REGEX, " ").trim()
    }

    private fun cleanZipQualityLabel(subtitle: String, fallbackQuality: String = ""): String {
        return ContentFormatters.extractCleanZipQuality(subtitle, fallbackQuality)
            .ifBlank { ContentFormatters.resolvePlaybackQuality(subtitle, fallbackQuality) }
            .ifBlank { ContentFormatters.stripUnnecessarySitesAndNoise(subtitle) }
    }

    suspend fun findLocalSourcesForMovie(
        context: Context,
        content: ContentItem
    ): List<LocalMediaSource> = withContext(Dispatchers.IO) {
        val tasks = InAppDownloadManager.getInstance(context).tasks.value
        val expectedKey = PlaybackProgressStore.movieKey(content.id)
        val normalizedContentTitle = normalizeTitle(content.title)
        val linkUrls = content.movieLinks
            .mapNotNull { it.url.trim().takeIf(String::isNotBlank) }
            .toSet()

        val matches = mutableListOf<LocalMediaSource>()
        for (task in tasks) {
            if (task.status != DownloadStatus.COMPLETED || task.isImage || task.isZip || task.isMkvPack) continue
            if (task.contentKey.startsWith("sample_", ignoreCase = true) ||
                task.contentKey.startsWith("pack_", ignoreCase = true) ||
                task.contentKey.startsWith("ep_", ignoreCase = true)
            ) {
                continue
            }
            val file = File(task.filePath)
            if (!file.exists() || !file.isFile || file.length() <= 0L) continue

            val byKey = content.id.isNotBlank() && task.contentKey == expectedKey
            val byContentId = content.id.isNotBlank() && task.contentId == content.id
            val byUrl = (task.sourceUrl.isNotBlank() && task.sourceUrl in linkUrls) ||
                (task.streamUrl.isNotBlank() && task.streamUrl in linkUrls)
            val byTitle = task.contentId.isBlank() &&
                normalizedContentTitle.isNotBlank() &&
                normalizeTitle(ContentFormatters.formatInAppDownloadTitle(task.title, task.subtitle)) == normalizedContentTitle

            if (!byKey && !byContentId && !byUrl && !byTitle) continue

            val qName = ContentFormatters.resolvePlaybackQuality(task.subtitle, content.quality)
                .ifBlank {
                    RES_TAG_REGEX.find("${task.subtitle} ${task.fileName}")?.groupValues?.getOrNull(1)
                        ?: task.subtitle.ifBlank { "Offline" }
                }
            val fileUri = Uri.fromFile(file).toString()
            val sz = InAppDownloadManager.formatBytes(file.length())
            matches += LocalMediaSource(
                id = task.id,
                fileUri = fileUri,
                qualityName = qName,
                label = qName,
                sizeText = sz,
                sizeBytes = file.length(),
                isZipEntry = false,
                sourceUrl = task.sourceUrl,
                streamUrl = task.streamUrl
            )
        }
        matches.distinctBy { it.fileUri ?: it.id }
    }

    suspend fun findLocalSourcesForEpisode(
        context: Context,
        content: ContentItem,
        seasonNumber: Int,
        episode: EpisodeItem
    ): List<LocalMediaSource> = withContext(Dispatchers.IO) {
        val tasks = InAppDownloadManager.getInstance(context).tasks.value
        val expectedEpKey = PlaybackProgressStore.episodeKey(content.id, seasonNumber, episode.episodeNumber)
        val normalizedSeriesTitle = normalizeTitle(content.title)
        val epLinkUrls = episode.links
            .mapNotNull { it.url.trim().takeIf(String::isNotBlank) }
            .toSet()
        val matchedSeason = content.seasons.firstOrNull { it.seasonNumber == seasonNumber }
        val seasonZipUrls = matchedSeason?.seasonZipLinks
            .orEmpty()
            .mapNotNull { it.url.trim().takeIf(String::isNotBlank) }
            .toSet()

        val matches = mutableListOf<LocalMediaSource>()

        for (task in tasks) {
            if (task.status != DownloadStatus.COMPLETED || task.isImage) continue

            if (!task.isZip) {
                if (task.isMkvPack || task.contentKey.startsWith("pack_", ignoreCase = true)) continue
                val file = File(task.filePath)
                if (!file.exists() || !file.isFile || file.length() <= 0L) continue

                val byKey = content.id.isNotBlank() && task.contentKey == expectedEpKey
                val byUrl = (task.sourceUrl.isNotBlank() && task.sourceUrl in epLinkUrls) ||
                    (task.streamUrl.isNotBlank() && task.streamUrl in epLinkUrls)

                val sxeMatch = SXX_EXX_REGEX.find("${task.title} ${task.fileName}")
                val taskS = sxeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                val taskE = sxeMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                val sameEpNums = taskS == seasonNumber && taskE == episode.episodeNumber
                val seriesMatches = (content.id.isNotBlank() && task.contentId == content.id) ||
                    (normalizedSeriesTitle.isNotBlank() &&
                        normalizeTitle(ContentFormatters.formatInAppDownloadTitle(task.title, task.subtitle)) == normalizedSeriesTitle)

                if (!byKey && !byUrl && !(sameEpNums && seriesMatches)) continue

                val qName = ContentFormatters.resolvePlaybackQuality(task.subtitle, content.quality)
                    .ifBlank {
                        RES_TAG_REGEX.find("${task.subtitle} ${task.fileName}")?.groupValues?.getOrNull(1)
                            ?: task.subtitle.ifBlank { "Offline" }
                    }
                val fileUri = Uri.fromFile(file).toString()
                matches += LocalMediaSource(
                    id = task.id,
                    fileUri = fileUri,
                    qualityName = qName,
                    label = qName,
                    sizeText = InAppDownloadManager.formatBytes(file.length()),
                    sizeBytes = file.length(),
                    isZipEntry = false,
                    sourceUrl = task.sourceUrl,
                    streamUrl = task.streamUrl
                )
            } else {
                val pathFile = File(task.filePath)
                val hasExtracted = ZipPackManager.hasExtractedEpisodes(context, task.id)
                if (!hasExtracted && (!pathFile.exists() || (pathFile.isFile && pathFile.length() <= 0L))) continue

                val byContentId = content.id.isNotBlank() && task.contentId == content.id
                val byZipUrl = (task.sourceUrl.isNotBlank() && task.sourceUrl in seasonZipUrls) ||
                    (task.streamUrl.isNotBlank() && task.streamUrl in seasonZipUrls)
                val byTitle = normalizedSeriesTitle.isNotBlank() &&
                    normalizeTitle(ContentFormatters.formatInAppDownloadTitle(task.title, task.subtitle)) == normalizedSeriesTitle
                if (!byContentId && !byZipUrl && !byTitle) continue

                val inspectRes = ZipPackManager.inspectTaskOrDirectory(
                    context = context,
                    pathFile = pathFile,
                    taskId = task.id,
                    fallbackTitle = "${task.title} ${task.subtitle} ${task.fileName}",
                    seriesTitle = content.title,
                    qualityLabel = task.subtitle
                ) ?: ZipPackManager.getCachedInspectResult(
                    context = context,
                    zipFile = pathFile,
                    taskId = task.id,
                    seriesTitle = content.title,
                    qualityLabel = task.subtitle
                ) ?: ZipPackManager.inspectZip(
                    context = context,
                    zipFile = pathFile,
                    taskId = task.id,
                    fallbackTitle = "${task.title} ${task.subtitle} ${task.fileName}",
                    seriesTitle = content.title,
                    qualityLabel = task.subtitle
                )
                if (!inspectRes.isValidZip) continue

                val zipEntry = inspectRes.videoEntries.firstOrNull { entry ->
                    entry.seasonNumber == seasonNumber && entry.episodeNumber == episode.episodeNumber
                } ?: continue

                val extractedFile = zipEntry.extractedFile?.takeIf { it.exists() && it.length() > 0L }
                    ?: ZipPackManager.getExistingExtractedFile(context, task.id, zipEntry)
                val qName = cleanZipQualityLabel(task.subtitle, content.quality)
                    .ifBlank {
                        RES_TAG_REGEX.find(zipEntry.fileName)?.groupValues?.getOrNull(1)
                            ?: zipEntry.extension.ifBlank { "Offline" }
                    }
                val fileUri = extractedFile?.let { Uri.fromFile(it).toString() }
                val byteLen = extractedFile?.length() ?: zipEntry.uncompressedSize

                matches += LocalMediaSource(
                    id = "${task.id}_${zipEntry.entryName.hashCode().toUInt().toString(16)}",
                    fileUri = fileUri,
                    qualityName = qName,
                    label = qName,
                    sizeText = InAppDownloadManager.formatBytes(byteLen),
                    sizeBytes = byteLen,
                    isZipEntry = true,
                    zipTaskId = task.id,
                    zipFilePath = pathFile.absolutePath,
                    zipEntryName = zipEntry.entryName,
                    zipQualityLabel = task.subtitle,
                    zipSeriesTitle = content.title,
                    sourceUrl = task.sourceUrl,
                    streamUrl = task.streamUrl
                )
            }
        }

        // Prefer ready direct/extracted files before unextracted ZIP entries
        matches.sortedByDescending { if (it.fileUri != null) 1 else 0 }
    }

    fun pickBestDownloadedSource(
        sources: List<LocalMediaSource>,
        context: Context,
        contentId: String
    ): LocalMediaSource? {
        val readySources = sources.filter { !it.fileUri.isNullOrBlank() }
        if (readySources.isEmpty()) return null
        val pref = if (contentId.isNotBlank()) PlaybackProgressStore.getPreferredQuality(context, contentId) else null
        if (pref != null) {
            val prefNorm = normalizeQualityKey(pref.qualityName)
            readySources.firstOrNull {
                it.qualityName.equals(pref.qualityName, ignoreCase = true) ||
                    (prefNorm.isNotBlank() && normalizeQualityKey(it.qualityName) == prefNorm)
            }?.let { return it }
        }
        return readySources.firstOrNull()
    }

    fun doesSourceMatchLink(source: LocalMediaSource, rawLinkUrl: String, linkQualityName: String): Boolean {
        val cleanRaw = rawLinkUrl.trim()
        if (cleanRaw.isNotBlank() && (source.sourceUrl == cleanRaw || source.streamUrl == cleanRaw)) {
            return true
        }
        val linkNorm = normalizeQualityKey(linkQualityName)
        val srcNorm = normalizeQualityKey(source.qualityName)
        return linkNorm.isNotBlank() && srcNorm.isNotBlank() && linkNorm == srcNorm
    }

    fun mergeDownloadedIntoQualityOptions(
        onlineOptions: List<PlayerQualityOption>,
        localSources: List<LocalMediaSource>
    ): List<PlayerQualityOption> {
        if (localSources.isEmpty()) return onlineOptions

        val usedSourceIds = mutableSetOf<String>()
        val mergedOnline = onlineOptions.map { opt ->
            val directMatch = localSources.firstOrNull { src ->
                doesSourceMatchLink(src, opt.rawUrl, opt.qualityName.ifBlank { opt.label })
            }
            if (directMatch != null) {
                usedSourceIds.add(directMatch.id)
                opt.copy(
                    resolvedUrl = directMatch.fileUri ?: opt.resolvedUrl,
                    sizeText = opt.sizeText.ifBlank { directMatch.sizeText },
                    isDownloaded = true,
                    zipTaskId = directMatch.zipTaskId,
                    zipFilePath = directMatch.zipFilePath,
                    zipEntryName = directMatch.zipEntryName,
                    zipQualityLabel = directMatch.zipQualityLabel,
                    zipSeriesTitle = directMatch.zipSeriesTitle
                )
            } else {
                opt
            }
        }

        val extraDownloaded = localSources
            .filterNot { it.id in usedSourceIds }
            .map { src ->
                PlayerQualityOption(
                    id = "local_${src.id}",
                    label = src.label.ifBlank { src.qualityName },
                    qualityName = src.qualityName.ifBlank { "Offline" },
                    sizeText = src.sizeText,
                    rawUrl = src.fileUri ?: "zipentry://${Uri.encode(src.zipEntryName)}",
                    resolvedUrl = src.fileUri,
                    isDownloaded = true,
                    zipTaskId = src.zipTaskId,
                    zipFilePath = src.zipFilePath,
                    zipEntryName = src.zipEntryName,
                    zipQualityLabel = src.zipQualityLabel,
                    zipSeriesTitle = src.zipSeriesTitle
                )
            }

        return (extraDownloaded + mergedOnline).distinctBy {
            "${it.id}_${it.rawUrl}_${it.zipEntryName}"
        }
    }
}
