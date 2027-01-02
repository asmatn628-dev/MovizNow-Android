package com.moviznow.app.data.extractor

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ExtractionFailureReason
import com.moviznow.app.data.model.ExtractionResult
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.LinkSlotDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object StreamExtractor {

    private val cache = ConcurrentHashMap<String, Pair<ExtractionResult, Long>>()
    private const val CACHE_TTL_MS = 15 * 60 * 1000L // 15 minutes

    fun isPrimaryServerCandidate(label: String, url: String): Boolean {
        val u = HubcloudExtractor.cleanHref(url)
        if (u.isBlank() || HubcloudExtractor.isNonStreamableUrl(u) || HubcloudExtractor.isExtractablePageUrl(u)) {
            return false
        }
        return CatalogLinkSanitizer.isAllowedDirectServerCandidate(label, u)
    }

    fun hasValidExtractedStream(result: ExtractionResult?, originalUrl: String = ""): Boolean {
        if (result == null || !result.isSuccess) return false
        val cleanOriginal = HubcloudExtractor.cleanHref(originalUrl)
        val isSlotOrigin = result.originalUrl.contains("::")
        val requiresPrimaryServer = !isSlotOrigin && (cleanOriginal.isBlank() || HubcloudExtractor.isExtractablePageUrl(cleanOriginal))

        val hasDirectCandidate = result.candidates.any { cand ->
            val u = HubcloudExtractor.cleanHref(cand.url)
            u.isNotBlank() &&
                u != cleanOriginal &&
                !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(u) &&
                HubcloudExtractor.isDirectPlayableUrl(u) &&
                (!requiresPrimaryServer || isPrimaryServerCandidate(cand.text, u) || GofileResolver.isAnyGofileUrl(u))
        }
        if (hasDirectCandidate) return true
        val topUrl = result.directUrl?.let { HubcloudExtractor.cleanHref(it) }.orEmpty()
        return topUrl.isNotBlank() &&
            topUrl != cleanOriginal &&
            !CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(topUrl) &&
            HubcloudExtractor.isDirectPlayableUrl(topUrl) &&
            (!requiresPrimaryServer || isPrimaryServerCandidate("", topUrl) || GofileResolver.isAnyGofileUrl(topUrl))
    }

    suspend fun extractCatalogSlot(
        contentId: String,
        slot: LinkSlotDescriptor,
        force: Boolean = false
    ): ExtractionResult = withContext(Dispatchers.IO) {
        val slotKey = slot.cacheKey(contentId)
        val now = System.currentTimeMillis()

        if (!force) {
            val cached = cache[slotKey]
            if (cached != null && now - cached.second < CACHE_TTL_MS && hasValidExtractedStream(cached.first, "")) {
                return@withContext cached.first
            }
        }

        val result = HubcloudExtractor.extractCatalogSlot(contentId = contentId, slot = slot, force = force)
        if (hasValidExtractedStream(result, "")) {
            cache[slotKey] = Pair(result, now)
        } else {
            cache.remove(slotKey)
        }
        result
    }

    fun getCachedSlotExtraction(contentId: String, slot: LinkSlotDescriptor): ExtractionResult? {
        val slotKey = slot.cacheKey(contentId)
        val cached = cache[slotKey] ?: return null
        val now = System.currentTimeMillis()
        return if (now - cached.second < CACHE_TTL_MS && hasValidExtractedStream(cached.first, "")) cached.first else null
    }

    suspend fun resolveTelegramSlot(
        contentId: String,
        slot: LinkSlotDescriptor
    ): String? = withContext(Dispatchers.IO) {
        HubcloudExtractor.resolveCatalogTelegramSlot(contentId = contentId, slot = slot)
    }

    suspend fun extractStream(rawUrl: String, force: Boolean = false): ExtractionResult = withContext(Dispatchers.IO) {
        val cleanUrl = HubcloudExtractor.normalizeUrl(rawUrl)
        if (cleanUrl.isBlank() || CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(cleanUrl)) {
            return@withContext ExtractionResult(
                originalUrl = "",
                isSuccess = false,
                errorMessage = "Unsupported or missing stream source",
                failureReason = ExtractionFailureReason.BACKEND_ERROR
            )
        }
        val now = System.currentTimeMillis()

        if (!force) {
            val cached = cache[cleanUrl]
            if (cached != null && now - cached.second < CACHE_TTL_MS && hasValidExtractedStream(cached.first, rawUrl)) {
                return@withContext cached.first
            }
        }

        val result = HubcloudExtractor.extract(rawUrl)
        if (hasValidExtractedStream(result, rawUrl)) {
            cache[cleanUrl] = Pair(result, now)
        } else {
            cache.remove(cleanUrl)
        }
        result
    }

    fun getCachedExtraction(rawUrl: String): ExtractionResult? {
        val cleanUrl = HubcloudExtractor.normalizeUrl(rawUrl)
        val cached = cache[cleanUrl] ?: return null
        val now = System.currentTimeMillis()
        return if (now - cached.second < CACHE_TTL_MS && hasValidExtractedStream(cached.first, rawUrl)) cached.first else null
    }

    fun sortStreamCandidates(candidates: List<CandidateLink>): List<CandidateLink> {
        return candidates
            .filter { HubcloudExtractor.isDirectPlayableUrl(it.url) }
            .sortedBy { cand ->
                val t = cand.text.lowercase()
                val u = cand.url.lowercase()
                when {
                    t.contains("pixeldrain") || t.contains("pixelserver") || u.contains("pixeldrain") -> 0
                    t.contains("fslv2") || t.contains("fsl v2") || u.contains("fslv2") -> 1
                    t.contains("fsl") || u.contains("fsl") || u.contains("r2.cloudflarestorage") || u.contains("r2.dev") -> 2
                    GofileResolver.isAnyGofileUrl(u) -> 4
                    else -> 3
                }
            }
    }

    fun pickBestStreamUrl(result: ExtractionResult, fallbackRawUrl: String): String {
        val sorted = sortStreamCandidates(result.candidates)
        return sorted.firstOrNull()?.url
            ?: result.directUrl?.takeIf { HubcloudExtractor.isDirectPlayableUrl(it) }
            ?: fallbackRawUrl
    }

    fun playInVlc(context: Context, url: String, title: String): Boolean {
        return try {
            val streamUrl = HubcloudExtractor.normalizePixeldrain(url)
            val uri = Uri.parse(streamUrl)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                setPackage("org.videolan.vlc")
                putExtra("title", title)
                putExtra("from_start", false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            // VLC not installed, open Play Store or fallback
            try {
                val storeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.videolan.vlc")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(storeIntent)
            } catch (_: Exception) {
                playInExternalPlayer(context, url, title)
            }
            false
        }
    }

    fun playInMxPlayer(context: Context, url: String, title: String): Boolean {
        return try {
            val streamUrl = HubcloudExtractor.normalizePixeldrain(url)
            val uri = Uri.parse(streamUrl)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                setPackage("com.mxtech.videoplayer.ad")
                putExtra("title", title)
                putExtra("secure_uri", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                // Try MX Player Pro if free is not installed
                val proIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(HubcloudExtractor.normalizePixeldrain(url)), "video/*")
                    setPackage("com.mxtech.videoplayer.pro")
                    putExtra("title", title)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(proIntent)
                true
            } catch (_: Exception) {
                try {
                    val storeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.mxtech.videoplayer.ad")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(storeIntent)
                } catch (_: Exception) {
                    playInExternalPlayer(context, url, title)
                }
                false
            }
        }
    }

    fun playInExternalPlayer(context: Context, url: String, title: String): Boolean {
        return try {
            val streamUrl = HubcloudExtractor.normalizePixeldrain(url)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(streamUrl), "video/*")
                putExtra(Intent.EXTRA_TITLE, title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Play with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            Toast.makeText(context, "No video player found", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun copyStreamLink(context: Context, url: String) {
        val cleanUrl = HubcloudExtractor.toPixeldrainPageUrl(url)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("MovizNow Stream Link", cleanUrl)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Stream link copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun downloadFile(context: Context, url: String, fileName: String) {
        try {
            val cleanUrl = HubcloudExtractor.normalizePixeldrain(url)
            val resolvedFileName = ContentFormatters.buildDownloadFileName(
                displayTitle = fileName,
                streamUrl = cleanUrl
            )
            val request = DownloadManager.Request(Uri.parse(cleanUrl)).apply {
                setTitle(fileName)
                setDescription("Downloading with MovizNow")
                setMimeType(ContentFormatters.resolveDownloadMimeType(resolvedFileName))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, resolvedFileName)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(context, "Download started: $resolvedFileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // Fallback to opening in browser
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "Failed to start download", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
