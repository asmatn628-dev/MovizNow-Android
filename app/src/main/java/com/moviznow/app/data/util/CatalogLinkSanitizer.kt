package com.moviznow.app.data.util

import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.ExtractionFailureReason
import com.moviznow.app.data.model.ExtractionResult
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class LinkSlotScope(val apiValue: String) {
    MOVIE("movie"),
    EPISODE("episode"),
    ZIP("zip"),
    MKV("mkv"),
    FOLDER("folder"),
    SAMPLE("sample")
}

data class LinkSlotDescriptor(
    val scope: LinkSlotScope,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val linkIndex: Int? = null,
    val linkId: String? = null,
    val linkName: String? = null,
    val isVcloudName: Boolean = false
) {
    fun cacheKey(contentId: String): String {
        return listOf(
            contentId.trim(),
            scope.apiValue,
            seasonNumber?.toString().orEmpty(),
            episodeNumber?.toString().orEmpty(),
            linkIndex?.toString().orEmpty(),
            linkId.orEmpty().trim(),
            linkName.orEmpty().trim()
        ).joinToString("::")
    }

    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("scope", scope.apiValue)
            if (seasonNumber != null) put("seasonNumber", seasonNumber)
            if (episodeNumber != null) put("episodeNumber", episodeNumber)
            if (linkIndex != null) put("linkIndex", linkIndex)
            if (!linkId.isNullOrBlank()) put("linkId", linkId.trim())
            if (!linkName.isNullOrBlank()) put("linkName", linkName.trim())
            put("isVcloudName", isVcloudName)
        }
    }
}

/**
 * Mirrors Web's src/utils/catalogLinkSanitizer.ts for Android User:
 * - Never exposes or persists HubCloud / HubDrive / VCloud / intermediate URLs.
 * - Filters extracted links strictly to primary direct servers (Pixeldrain, FSL, FSLv2).
 * - Sanitizes chunk & item JSON payloads while keeping slot metadata (`hl`, `tg`, `idx`, `hfl`, `hsmp`).
 */
object CatalogLinkSanitizer {

    private val HUBCLOUD_INTERMEDIATE_TOKENS = listOf(
        "hubcloud",
        "hubcould",
        "hubdrive",
        "moviesdrive",
        "mdrive",
        "drivehub",
        "vcloud",
        "gamerxyt",
        "sportverse",
        "gadgetscloud",
        "hubcloudreport"
    )

    private val BLOCKED_CANDIDATE_TOKENS = HUBCLOUD_INTERMEDIATE_TOKENS + listOf(
        "login",
        "telegram",
        "t.me/",
        "telegram.me/",
        "tg://",
        "recover",
        "tinyurl.com",
        "one.one.one.one",
        "a-ads.com",
        "winexch",
        "bonuscaf",
        "snvhost",
        "hbplay.pages.dev"
    )

    private val PIXELDRAIN_REGEX = Regex(
        """(?:https?://)?(?:www\.)?(pixeldrain\.(?:dev|com|net)|pixel\.drain|pixeldra\.in)/(?:u|api/file)/([a-zA-Z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    fun isHubcloudOrIntermediateUrl(rawUrl: String?): Boolean {
        val lower = rawUrl?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isEmpty()) return false
        return HUBCLOUD_INTERMEDIATE_TOKENS.any { lower.contains(it) }
    }

    fun isBlockedCandidate(text: String?, href: String?): Boolean {
        val cleanHref = href?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (cleanHref.isEmpty()) return true
        val cleanText = text?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return BLOCKED_CANDIDATE_TOKENS.any { tok ->
            cleanText.contains(tok) || cleanHref.contains(tok)
        }
    }

    fun normalizePixeldrainLink(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val match = PIXELDRAIN_REGEX.find(trimmed)
        if (match != null && match.groupValues.size > 2 && match.groupValues[2].isNotBlank()) {
            val host = if (match.groupValues[1].lowercase(Locale.ROOT).contains("dev")) {
                "pixeldrain.dev"
            } else {
                "pixeldrain.com"
            }
            return "https://$host/api/file/${match.groupValues[2]}"
        }
        return trimmed
    }

    fun isAllowedDirectServerCandidate(text: String?, href: String?): Boolean {
        if (isBlockedCandidate(text, href)) return false
        val t = text?.lowercase(Locale.ROOT).orEmpty()
        val h = href?.trim()?.lowercase(Locale.ROOT).orEmpty()

        val isPixeldrain = t.contains("pixeldrain") ||
            t.contains("pixelserver") ||
            h.contains("pixeldrain") ||
            h.contains("pixel.drain") ||
            h.contains("pixeldra.in") ||
            h.contains("pixelserver")

        val isFslOrFsl2 = t.contains("fslv2") ||
            t.contains("fsl v2") ||
            t.contains("fsl2") ||
            t.contains("fsl") ||
            t.contains("fastserver") ||
            t.contains("fast server") ||
            h.contains("fslv2") ||
            h.contains("fsl2") ||
            h.contains("fsl") ||
            h.contains("fastserver") ||
            h.contains("cloudflarestorage") ||
            h.contains(".r2.") ||
            h.contains("r2.dev")

        return isPixeldrain || isFslOrFsl2
    }

    private fun getCandidatePriority(cand: CandidateLink): Int {
        val t = cand.text.lowercase(Locale.ROOT)
        val h = cand.url.lowercase(Locale.ROOT)
        val isPix = t.contains("pixeldrain") ||
            t.contains("pixelserver") ||
            h.contains("pixeldrain") ||
            h.contains("pixel.drain") ||
            h.contains("pixeldra.in") ||
            h.contains("pixelserver")
        if (isPix) return 0

        val isFslV2 = t.contains("fslv2") ||
            t.contains("fsl v2") ||
            t.contains("fsl2") ||
            h.contains("fslv2") ||
            h.contains("fsl2")
        if (isFslV2) return 1

        return 2
    }

    fun filterPrimaryExtractedLinks(
        rawCandidates: List<CandidateLink>,
        rawDirectUrl: String? = null
    ): List<CandidateLink> {
        val dedup = linkedMapOf<String, CandidateLink>()

        fun consider(rawText: String, rawHref: String) {
            val trimmedHref = rawHref.trim()
            if (trimmedHref.isEmpty()) return
            if (!isAllowedDirectServerCandidate(rawText, trimmedHref)) return

            val normalizedHref = normalizePixeldrainLink(trimmedHref)
            if (!dedup.containsKey(normalizedHref)) {
                val cleanText = rawText.trim()
                val label = cleanText.ifBlank {
                    val lower = normalizedHref.lowercase(Locale.ROOT)
                    when {
                        lower.contains("pixeldrain") -> "Pixeldrain Server"
                        lower.contains("fslv2") || lower.contains("fsl2") -> "FSLv2 Server"
                        else -> "FSL Server"
                    }
                }
                dedup[normalizedHref] = CandidateLink(text = label, url = normalizedHref)
            }
        }

        for (c in rawCandidates) {
            if (c.url.isNotBlank()) {
                consider(c.text, c.url)
            }
        }
        if (!rawDirectUrl.isNullOrBlank()) {
            consider("", rawDirectUrl)
        }

        return dedup.values.sortedBy { getCandidatePriority(it) }
    }

    /**
     * Parses minimal `{ ok, candidates, size, direct }` (and legacy) `/api/catalog/extract-link` responses.
     */
    fun normalizeMinimalExtractLinkResponse(
        json: JSONObject,
        fallbackLinkName: String = "Direct Server",
        slotKey: String = ""
    ): ExtractionResult {
        val safeSize = json.optString("size", "").trim()
        val ok = json.optBoolean("ok", false)

        if (ok) {
            val rawArr = json.optJSONArray("candidates") ?: JSONArray()
            val rawCandidates = buildList {
                for (i in 0 until rawArr.length()) {
                    val obj = rawArr.optJSONObject(i) ?: continue
                    val href = obj.optString("href", obj.optString("url", "")).trim()
                    val text = obj.optString("text", "").trim()
                    if (href.isNotEmpty()) {
                        add(CandidateLink(text = text, url = href))
                    }
                }
            }

            val fallbackUrl = json.optString("url", "").trim()
                .ifBlank { json.optString("streamUrl", "").trim() }

            val isDirectMode = json.optBoolean("direct", false) ||
                json.optString("mode", "").equals("direct", ignoreCase = true)

            if (isDirectMode) {
                val safeDirect = linkedMapOf<String, CandidateLink>()
                for (c in rawCandidates) {
                    if (c.url.isBlank() || isHubcloudOrIntermediateUrl(c.url)) continue
                    val normalized = normalizePixeldrainLink(c.url)
                    if (normalized.isNotBlank() && !safeDirect.containsKey(normalized)) {
                        safeDirect[normalized] = CandidateLink(
                            text = c.text.ifBlank { fallbackLinkName.ifBlank { "Direct Server" } },
                            url = normalized
                        )
                    }
                }
                if (safeDirect.isEmpty() && fallbackUrl.isNotBlank() && !isHubcloudOrIntermediateUrl(fallbackUrl)) {
                    val normalized = normalizePixeldrainLink(fallbackUrl)
                    safeDirect[normalized] = CandidateLink(
                        text = fallbackLinkName.ifBlank { "Direct Server" },
                        url = normalized
                    )
                }
                if (safeDirect.isNotEmpty()) {
                    val cands = safeDirect.values.toList()
                    return ExtractionResult(
                        originalUrl = slotKey,
                        directUrl = cands.first().url,
                        candidates = cands,
                        size = safeSize,
                        isSuccess = true,
                        failureReason = ExtractionFailureReason.NONE
                    )
                }
            }

            val filtered = filterPrimaryExtractedLinks(rawCandidates, fallbackUrl)
            val hasPixeldrain = filtered.any { c ->
                val t = c.text.lowercase(Locale.ROOT)
                val h = c.url.lowercase(Locale.ROOT)
                t.contains("pixeldrain") || t.contains("pixelserver") ||
                    h.contains("pixeldrain") || h.contains("pixel.drain") || h.contains("pixeldra.in")
            }
            val rawGofile = if (!hasPixeldrain) {
                val explicit = json.optString("gofileUrl", "").trim()
                if (com.moviznow.app.data.extractor.GofileResolver.isGofilePageUrl(explicit)) {
                    com.moviznow.app.data.extractor.GofileResolver.canonicalPageUrl(explicit)
                } else {
                    rawCandidates.firstOrNull {
                        com.moviznow.app.data.extractor.GofileResolver.isGofilePageUrl(it.url)
                    }?.let { com.moviznow.app.data.extractor.GofileResolver.canonicalPageUrl(it.url) }.orEmpty()
                }
            } else {
                ""
            }

            if (filtered.isNotEmpty()) {
                val merged = if (rawGofile.isNotBlank() && filtered.none { it.url == rawGofile }) {
                    filtered + CandidateLink(text = "Gofile Server", url = rawGofile)
                } else {
                    filtered
                }
                return ExtractionResult(
                    originalUrl = slotKey,
                    directUrl = merged.first().url,
                    candidates = merged,
                    size = safeSize,
                    isSuccess = true,
                    failureReason = ExtractionFailureReason.NONE
                )
            }
            if (rawGofile.isNotBlank()) {
                return ExtractionResult(
                    originalUrl = slotKey,
                    directUrl = rawGofile,
                    candidates = listOf(CandidateLink(text = "Gofile Server", url = rawGofile)),
                    size = safeSize,
                    isSuccess = true,
                    failureReason = ExtractionFailureReason.NONE
                )
            }
        }

        val isCloudflare = json.optBoolean("isCloudflare", false)
        val isServersMissing = json.optBoolean("isServersMissing", false) ||
            json.optBoolean("isNotFound", false) ||
            json.optBoolean("extractionCompleted", false)
        val failureReason = when {
            isCloudflare -> ExtractionFailureReason.CLOUDFLARE_BLOCKED
            isServersMissing -> ExtractionFailureReason.SERVERS_MISSING
            else -> ExtractionFailureReason.BACKEND_ERROR
        }
        val errMsg = json.optString("error", "").trim().ifBlank {
            when (failureReason) {
                ExtractionFailureReason.CLOUDFLARE_BLOCKED -> "Protected by Cloudflare Verification"
                ExtractionFailureReason.SERVERS_MISSING -> "No fast direct download servers found for this file"
                else -> "Server Error! Please try again."
            }
        }

        return ExtractionResult(
            originalUrl = slotKey,
            size = safeSize,
            isSuccess = false,
            errorMessage = errMsg,
            failureReason = failureReason
        )
    }

    fun hasPlayableLink(link: StreamLink?): Boolean {
        if (link == null) return false
        return link.hasLink || link.url.isNotBlank()
    }

    fun hasTelegramLinkOption(link: StreamLink?): Boolean {
        if (link == null) return false
        return link.hasTelegram || isHubcloudOrIntermediateUrl(link.url)
    }

    fun seasonHasPlayableLinks(season: SeasonItem): Boolean {
        return season.hasFolderLink ||
            season.seasonZipLinks.any { hasPlayableLink(it) } ||
            season.seasonMkvLinks.any { hasPlayableLink(it) } ||
            season.episodes.any { ep -> ep.links.any { hasPlayableLink(it) } }
    }

    fun episodeHasPlayableLinks(episode: EpisodeItem): Boolean {
        return episode.links.any { !it.isSample && hasPlayableLink(it) }
    }

    fun contentHasPlayableSample(content: ContentItem): Boolean {
        return content.hasSample ||
            content.sampleUrl.isNotBlank() ||
            content.movieLinks.any { (it.isSample || it.id == "sample") && hasPlayableLink(it) }
    }

    /**
     * Builds the server-side slot descriptor for any Movie, Episode, Zip, Mkv, Folder, or Sample link.
     */
    fun buildSlotDescriptor(
        scope: LinkSlotScope,
        link: StreamLink,
        fallbackIndex: Int = 0,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): LinkSlotDescriptor {
        val resolvedScope = if (link.isSample || link.id.equals("sample", ignoreCase = true)) {
            LinkSlotScope.SAMPLE
        } else if (link.id.equals("folder", ignoreCase = true)) {
            LinkSlotScope.FOLDER
        } else {
            scope
        }
        val cleanName = link.name.trim()
        val isVcloudName = cleanName.contains("vcloud", ignoreCase = true)
        return LinkSlotDescriptor(
            scope = resolvedScope,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            linkIndex = link.linkIndex ?: fallbackIndex,
            linkId = link.id.trim().takeIf { it.isNotEmpty() },
            linkName = cleanName.takeIf { it.isNotEmpty() },
            isVcloudName = isVcloudName
        )
    }

    /**
     * Sanitizes a single raw link JSON entry in place, stripping all URLs (`url`, `ur`, `tinyUrl`)
     * while preserving `hl` (hasLink), `tg` (hasTelegram), and `idx` (original array index).
     */
    fun sanitizeLinkEntryObj(rawObj: JSONObject, index: Int): JSONObject {
        val rawUrl = rawObj.optString("ur", rawObj.optString("url", "")).trim()
        val rawTiny = rawObj.optString("tinyUrl", "").trim()
        val existingHasLink = rawObj.optBoolean("hasLink", false) ||
            rawObj.optInt("hl", 0) == 1 ||
            rawObj.optBoolean("hl", false)
        val hasLink = existingHasLink || rawUrl.isNotEmpty() || rawTiny.isNotEmpty()

        val existingTg = rawObj.optBoolean("hasTelegram", false) ||
            rawObj.optInt("tg", 0) == 1 ||
            rawObj.optBoolean("tg", false)
        val hasTg = existingTg || isHubcloudOrIntermediateUrl(rawUrl)

        val resolvedIdx = if (rawObj.has("idx")) rawObj.optInt("idx", index)
        else if (rawObj.has("linkIndex")) rawObj.optInt("linkIndex", index)
        else index

        rawObj.remove("url")
        rawObj.remove("ur")
        rawObj.remove("tinyUrl")
        if (hasLink) rawObj.put("hl", 1) else rawObj.put("hl", 0)
        if (hasTg) rawObj.put("tg", 1)
        rawObj.put("idx", resolvedIdx)
        return rawObj
    }

    private fun parseAndSanitizeLinksValue(rawValue: Any?): Any? {
        if (rawValue == null || rawValue == JSONObject.NULL) return null
        return when (rawValue) {
            is JSONArray -> {
                for (i in 0 until rawValue.length()) {
                    rawValue.optJSONObject(i)?.let { sanitizeLinkEntryObj(it, i) }
                }
                rawValue
            }
            is JSONObject -> {
                val arr = JSONArray()
                val keys = rawValue.keys()
                var idx = 0
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = rawValue.opt(key)
                    val entryObj = if (entry is JSONObject) {
                        JSONObject(entry.toString())
                    } else {
                        JSONObject().apply {
                            put("ur", entry?.toString().orEmpty())
                        }
                    }
                    if (!entryObj.has("nm") && !entryObj.has("name")) {
                        entryObj.put("nm", key)
                    }
                    arr.put(sanitizeLinkEntryObj(entryObj, idx))
                    idx++
                }
                arr
            }
            is String -> {
                val trimmed = rawValue.trim()
                if (trimmed.isEmpty()) return rawValue
                var parsed: Any? = trimmed
                for (step in 0 until 3) {
                    if (parsed !is String) break
                    val s = parsed.trim()
                    parsed = try {
                        when {
                            s.startsWith("[") -> JSONArray(s)
                            s.startsWith("{") -> JSONObject(s)
                            else -> break
                        }
                    } catch (_: Exception) {
                        break
                    }
                }
                when (parsed) {
                    is JSONArray -> parseAndSanitizeLinksValue(parsed)?.toString() ?: rawValue
                    is JSONObject -> parseAndSanitizeLinksValue(parsed)?.toString() ?: rawValue
                    else -> rawValue
                }
            }
            else -> rawValue
        }
    }

    private fun parseAndSanitizeSeasonsValue(rawSeasons: Any?): Any? {
        if (rawSeasons == null || rawSeasons == JSONObject.NULL) return null
        val isStringEncoded = rawSeasons is String
        val arr: JSONArray? = when (rawSeasons) {
            is JSONArray -> rawSeasons
            is String -> {
                val s = rawSeasons.trim()
                if (s.startsWith("[")) runCatching { JSONArray(s) }.getOrNull() else null
            }
            else -> null
        }
        if (arr == null) return rawSeasons

        for (i in 0 until arr.length()) {
            val sObj = arr.optJSONObject(i) ?: continue
            val rawFolder = sObj.optString("fl", sObj.optString("folderLink", "")).trim()
            val hasFolder = sObj.optBoolean("hasFolderLink", false) ||
                sObj.optInt("hfl", 0) == 1 ||
                sObj.optBoolean("hfl", false) ||
                rawFolder.isNotEmpty()
            sObj.remove("fl")
            sObj.remove("folderLink")
            if (hasFolder) sObj.put("hfl", 1)

            listOf("zl", "zipLinks", "seasonZipLinks").forEach { key ->
                if (sObj.has(key)) {
                    parseAndSanitizeLinksValue(sObj.opt(key))?.let { sObj.put(key, it) }
                }
            }
            listOf("ml", "mkvLinks", "seasonMkvLinks").forEach { key ->
                if (sObj.has(key)) {
                    parseAndSanitizeLinksValue(sObj.opt(key))?.let { sObj.put(key, it) }
                }
            }

            val epsKey = when {
                sObj.has("eps") -> "eps"
                sObj.has("episodes") -> "episodes"
                else -> null
            }
            if (epsKey != null) {
                val epsArr = sObj.optJSONArray(epsKey)
                if (epsArr != null) {
                    for (eIdx in 0 until epsArr.length()) {
                        val epObj = epsArr.optJSONObject(eIdx) ?: continue
                        if (epObj.has("lks")) {
                            parseAndSanitizeLinksValue(epObj.opt("lks"))?.let { epObj.put("lks", it) }
                        }
                        if (epObj.has("links")) {
                            parseAndSanitizeLinksValue(epObj.opt("links"))?.let { epObj.put("links", it) }
                        }
                    }
                }
            }
        }

        return if (isStringEncoded) arr.toString() else arr
    }

    /**
     * Strips all private movie/series/sample/folder URLs from a raw catalog item JSON object
     * while setting metadata flags (`hl`, `tg`, `hfl`, `hsmp`, `idx`) so Android plays via R2 slots.
     */
    fun sanitizeCatalogItemJson(rawItem: JSONObject): JSONObject {
        val rawSample = rawItem.optString("smp", rawItem.optString("sampleUrl", "")).trim()
        val hasSample = rawItem.optBoolean("hasSample", false) ||
            rawItem.optInt("hsmp", 0) == 1 ||
            rawItem.optBoolean("hsmp", false) ||
            rawSample.isNotEmpty()
        rawItem.remove("sampleUrl")
        rawItem.remove("smp")
        if (hasSample) {
            rawItem.put("hsmp", 1)
            rawItem.put("hasSample", true)
        }

        listOf("lik", "links", "movieLinks").forEach { key ->
            if (rawItem.has(key)) {
                parseAndSanitizeLinksValue(rawItem.opt(key))?.let { rawItem.put(key, it) }
            }
        }
        listOf("sea", "seasons").forEach { key ->
            if (rawItem.has(key)) {
                parseAndSanitizeSeasonsValue(rawItem.opt(key))?.let { rawItem.put(key, it) }
            }
        }
        return rawItem
    }

    /**
     * Sanitizes a chunk payload (`{ updatedAt, items }` or `{ content }` or `{ data }`) in place
     * before writing to disk or loading into memory.
     */
    fun stripLinksFromChunkJson(rawChunk: JSONObject): JSONObject {
        val containerKey = when {
            rawChunk.has("items") -> "items"
            rawChunk.has("content") -> "content"
            rawChunk.has("data") -> "data"
            else -> null
        } ?: return rawChunk

        val rawItems = rawChunk.opt(containerKey)
        when (rawItems) {
            is JSONArray -> {
                for (i in 0 until rawItems.length()) {
                    rawItems.optJSONObject(i)?.let { sanitizeCatalogItemJson(it) }
                }
            }
            is JSONObject -> {
                val keys = rawItems.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    rawItems.optJSONObject(key)?.let { sanitizeCatalogItemJson(it) }
                }
            }
        }
        return rawChunk
    }

    private fun hasRawLinksInLinkCollection(rawVal: Any?): Boolean {
        if (rawVal == null || rawVal == JSONObject.NULL) return false
        var unwrapped: Any? = rawVal
        if (unwrapped is String) {
            var s = unwrapped.trim()
            if (s.isEmpty()) return false
            for (step in 0 until 3) {
                if (unwrapped !is String) break
                val trimmed = unwrapped.trim()
                val parsed = runCatching {
                    when {
                        trimmed.startsWith("[") -> JSONArray(trimmed)
                        trimmed.startsWith("{") -> JSONObject(trimmed)
                        else -> null
                    }
                }.getOrNull() ?: break
                unwrapped = parsed
            }
            if (unwrapped is String) {
                return unwrapped.trim().startsWith("http://", ignoreCase = true) ||
                    unwrapped.trim().startsWith("https://", ignoreCase = true)
            }
        }

        return when (unwrapped) {
            is JSONArray -> {
                for (i in 0 until unwrapped.length()) {
                    val elem = unwrapped.opt(i) ?: continue
                    if (elem is String && elem.trim().isNotEmpty()) return true
                    if (elem is JSONObject) {
                        if (
                            elem.optString("ur", "").trim().isNotEmpty() ||
                            elem.optString("url", "").trim().isNotEmpty() ||
                            elem.optString("tinyUrl", "").trim().isNotEmpty() ||
                            elem.optString("fl", "").trim().isNotEmpty() ||
                            elem.optString("folderLink", "").trim().isNotEmpty()
                        ) {
                            return true
                        }
                    }
                }
                false
            }
            is JSONObject -> {
                val keys = unwrapped.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = unwrapped.opt(k)
                    if (v is String && v.trim().isNotEmpty()) return true
                    if (v is JSONObject) {
                        if (
                            v.optString("ur", "").trim().isNotEmpty() ||
                            v.optString("url", "").trim().isNotEmpty() ||
                            v.optString("tinyUrl", "").trim().isNotEmpty() ||
                            v.optString("fl", "").trim().isNotEmpty() ||
                            v.optString("folderLink", "").trim().isNotEmpty()
                        ) {
                            return true
                        }
                    }
                }
                false
            }
            else -> false
        }
    }

    fun hasRawLinksInItemJson(rawItem: JSONObject): Boolean {
        if (
            rawItem.optString("smp", "").trim().isNotEmpty() ||
            rawItem.optString("sampleUrl", "").trim().isNotEmpty() ||
            rawItem.optString("fl", "").trim().isNotEmpty() ||
            rawItem.optString("folderLink", "").trim().isNotEmpty() ||
            rawItem.optString("ur", "").trim().isNotEmpty() ||
            rawItem.optString("url", "").trim().isNotEmpty() ||
            rawItem.optString("tinyUrl", "").trim().isNotEmpty()
        ) {
            return true
        }

        val topLinkKeys = listOf(
            "lik", "links", "movieLinks",
            "fullSeasonZip", "fullSeasonMkv",
            "zl", "zipLinks", "seasonZipLinks",
            "ml", "mkvLinks", "seasonMkvLinks"
        )
        for (key in topLinkKeys) {
            if (rawItem.has(key) && hasRawLinksInLinkCollection(rawItem.opt(key))) {
                return true
            }
        }

        for (sKey in listOf("sea", "seasons")) {
            val rawSeasons = rawItem.opt(sKey) ?: continue
            val seasonsArr: JSONArray? = when (rawSeasons) {
                is JSONArray -> rawSeasons
                is String -> {
                    val s = rawSeasons.trim()
                    if (s.startsWith("[")) runCatching { JSONArray(s) }.getOrNull() else null
                }
                else -> null
            }
            if (seasonsArr != null) {
                for (i in 0 until seasonsArr.length()) {
                    val sObj = seasonsArr.optJSONObject(i) ?: continue
                    if (
                        sObj.optString("fl", "").trim().isNotEmpty() ||
                        sObj.optString("folderLink", "").trim().isNotEmpty() ||
                        hasRawLinksInLinkCollection(sObj.opt("zl")) ||
                        hasRawLinksInLinkCollection(sObj.opt("zipLinks")) ||
                        hasRawLinksInLinkCollection(sObj.opt("seasonZipLinks")) ||
                        hasRawLinksInLinkCollection(sObj.opt("ml")) ||
                        hasRawLinksInLinkCollection(sObj.opt("mkvLinks")) ||
                        hasRawLinksInLinkCollection(sObj.opt("seasonMkvLinks"))
                    ) {
                        return true
                    }
                    val epsArr = sObj.optJSONArray("eps") ?: sObj.optJSONArray("episodes")
                    if (epsArr != null) {
                        for (eIdx in 0 until epsArr.length()) {
                            val epObj = epsArr.optJSONObject(eIdx) ?: continue
                            if (
                                epObj.optString("ur", "").trim().isNotEmpty() ||
                                epObj.optString("url", "").trim().isNotEmpty() ||
                                epObj.optString("tinyUrl", "").trim().isNotEmpty() ||
                                hasRawLinksInLinkCollection(epObj.opt("lks")) ||
                                hasRawLinksInLinkCollection(epObj.opt("links"))
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
        }
        return false
    }

    /**
     * Returns true if any item inside a cached chunk/catalog JSON payload still contains raw links.
     * Already-sanitized items (with `hl: 1`, `hfl: 1`, `hsmp: 1` and no `url`/`ur`/`fl`/`smp`) return false.
     */
    fun hasRawLinksInChunkJson(rawChunk: JSONObject): Boolean {
        val containerKey = when {
            rawChunk.has("items") -> "items"
            rawChunk.has("content") -> "content"
            rawChunk.has("data") -> "data"
            else -> null
        }

        if (containerKey == null) {
            if (hasRawLinksInItemJson(rawChunk)) return true
            val keys = rawChunk.keys()
            while (keys.hasNext()) {
                val child = rawChunk.optJSONObject(keys.next()) ?: continue
                if (hasRawLinksInItemJson(child)) return true
            }
            return false
        }

        return when (val rawItems = rawChunk.opt(containerKey)) {
            is JSONArray -> {
                for (i in 0 until rawItems.length()) {
                    val obj = rawItems.optJSONObject(i) ?: continue
                    if (hasRawLinksInItemJson(obj)) return true
                }
                false
            }
            is JSONObject -> {
                val keys = rawItems.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = rawItems.optJSONObject(key) ?: continue
                    if (hasRawLinksInItemJson(obj)) return true
                }
                false
            }
            else -> false
        }
    }
}
