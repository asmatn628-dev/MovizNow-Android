package com.moviznow.app.data.util

import com.moviznow.app.data.model.ClickHistoryEntry
import com.moviznow.app.data.model.ReportedLinkRecord
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class PendingClickHistoryDelta(
    val id: String = "unknown",
    val title: String = "",
    val clicksDelta: Int = 0,
    val linksDelta: Map<String, Int> = emptyMap(),
    val lastClickedAt: String? = null,
    val platform: String = "android"
)

object ClickHistoryUtils {

    const val MAX_CLICK_HISTORY_ITEMS = 5
    private val RESOLVED_REPORT_STATUSES = setOf("resolved", "fixed", "completed", "closed", "done")

    fun nowIsoUtc(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date())
    }

    fun sanitizeClickLinkName(raw: String): String {
        val cleaned = raw
            .replace(",", " ")
            .replace(":", "-")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.ifBlank { "Stream" }
    }

    /**
     * Format clean tag for series or movies matching Web:
     * - Movies: "480p" (or linkName)
     * - Series episode: "S1E2 720p"
     * - Series season pack: "S1 720p"
     */
    fun buildReportedLinkTag(
        linkName: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): String {
        val cleanName = linkName
            .replace(":", "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Link" }
        val cleanWithoutBullet = cleanName.replace(Regex("\\s*•\\s*"), " ").trim()
        val hasSeriesPrefix = Regex("^S\\d+(?:E\\d+)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleanWithoutBullet)
        if (hasSeriesPrefix) {
            return cleanWithoutBullet.replaceFirstMappedPrefix()
        }
        val prefix = buildString {
            if (seasonNumber != null && seasonNumber > 0) append("S$seasonNumber")
            if (episodeNumber != null && episodeNumber > 0) append("E$episodeNumber")
        }
        return if (prefix.isNotBlank()) "$prefix $cleanWithoutBullet" else cleanWithoutBullet
    }

    private fun String.replaceFirstMappedPrefix(): String {
        val m = Regex("^s(\\d+)(?:e(\\d+))?\\s*(.*)$", RegexOption.IGNORE_CASE).find(this.trim()) ?: return this.trim()
        val s = m.groupValues[1].toIntOrNull() ?: return this.trim()
        val e = m.groupValues[2].toIntOrNull()
        val rest = m.groupValues[3].trim()
        val prefix = if (e != null) "S${s}E${e}" else "S${s}"
        return if (rest.isNotBlank()) "$prefix $rest" else prefix
    }

    fun formatReportedLinkClid(
        contentId: String,
        linkName: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): String {
        val cid = contentId.trim().replace(":", "").ifBlank { "unknown" }
        val tag = buildReportedLinkTag(linkName, seasonNumber, episodeNumber)
        return "$cid:$tag"
    }

    fun normalizeReportPlatform(raw: String?, fallback: String = "a"): String {
        val norm = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when (norm) {
            "w", "web" -> "w"
            "a", "android" -> "a"
            else -> if (fallback.equals("w", ignoreCase = true) || fallback.equals("web", ignoreCase = true)) "w" else "a"
        }
    }

    fun parseReportedLinkEntry(raw: Any?, fallbackPlatform: String = "a"): ReportedLinkRecord? {
        if (raw == null) return null
        if (raw is ReportedLinkRecord) {
            val tag = raw.linkName?.takeIf { it.isNotBlank() } ?: raw.clid.substringAfter(":", "Link")
            val clid = raw.clid.trim().ifBlank {
                if (raw.contentId.isNotBlank()) "${raw.contentId.trim()}:$tag" else ""
            }
            val cid = raw.contentId.trim().ifBlank { clid.substringBefore(":", "") }
            val plat = normalizeReportPlatform(raw.platform, fallbackPlatform)
            return raw.copy(
                clid = clid,
                contentId = cid,
                linkName = raw.linkName ?: tag,
                status = raw.status.trim().lowercase(Locale.ROOT).ifBlank { "pending" },
                platform = plat,
                updatedAt = raw.updatedAt.ifBlank { raw.createdAt }
            )
        }

        val map: Map<String, Any?> = when (raw) {
            is JSONObject -> buildMap {
                val iter = raw.keys()
                while (iter.hasNext()) {
                    val k = iter.next()
                    val v = raw.opt(k)
                    if (v != JSONObject.NULL) put(k, v)
                }
            }
            is Map<*, *> -> raw.entries.mapNotNull { (k, v) -> k?.toString()?.let { it to v } }.toMap()
            else -> return null
        }

        val rawClid = (map["clid"] ?: map["CLID"])?.toString()?.trim().orEmpty()
        if (rawClid.isNotBlank()) {
            val colonIdx = rawClid.indexOf(':')
            val cid = if (colonIdx > 0) rawClid.substring(0, colonIdx).trim() else ""
            val linkTag = if (colonIdx >= 0) rawClid.substring(colonIdx + 1).trim() else rawClid
            val createdAt = (map["C"] ?: map["c"] ?: map["createdAt"])?.toString()?.trim().orEmpty()
            val updatedAt = (map["U"] ?: map["u"] ?: map["updatedAt"])?.toString()?.trim().orEmpty().ifBlank { createdAt }
            val spRaw = (map["sp"] ?: map["SP"])?.toString()?.trim().orEmpty()
            val spParts = spRaw.split(":")
            val statusRaw = (spParts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: map["status"]?.toString()).orEmpty()
            val platRaw = spParts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: map["platform"]?.toString()
            val status = statusRaw.trim().lowercase(Locale.ROOT).ifBlank { "pending" }
            val platform = normalizeReportPlatform(platRaw, fallbackPlatform)
            return ReportedLinkRecord(
                id = map["id"]?.toString()?.trim().orEmpty().ifBlank { rawClid },
                clid = rawClid,
                userId = map["userId"]?.toString()?.trim().orEmpty(),
                userName = map["userName"]?.toString()?.trim().orEmpty(),
                contentId = cid.ifBlank { map["contentId"]?.toString()?.trim().orEmpty() },
                contentTitle = map["contentTitle"]?.toString()?.trim().orEmpty(),
                contentType = map["contentType"]?.toString()?.trim()?.ifBlank { "movie" } ?: "movie",
                linkId = map["linkId"]?.toString()?.trim().orEmpty(),
                linkName = linkTag.ifBlank { map["linkName"]?.toString()?.trim() },
                linkUrl = map["linkUrl"]?.toString()?.trim(),
                status = status,
                platform = platform,
                createdAt = createdAt,
                updatedAt = updatedAt
            )
        }

        // Legacy full map fallback
        val legacyContentId = map["contentId"]?.toString()?.trim().orEmpty()
        val legacyLinkName = map["linkName"]?.toString()?.trim()?.ifBlank { "Link" } ?: "Link"
        val legacyClid = formatReportedLinkClid(legacyContentId, legacyLinkName)
        val createdAt = map["createdAt"]?.toString()?.trim().orEmpty()
        val updatedAt = map["updatedAt"]?.toString()?.trim().orEmpty().ifBlank { createdAt }
        val status = map["status"]?.toString()?.trim()?.lowercase(Locale.ROOT)?.ifBlank { "pending" } ?: "pending"
        val platform = normalizeReportPlatform(map["platform"]?.toString(), fallbackPlatform)
        return ReportedLinkRecord(
            id = map["id"]?.toString()?.trim().orEmpty().ifBlank { legacyClid },
            clid = legacyClid,
            userId = map["userId"]?.toString()?.trim().orEmpty(),
            userName = map["userName"]?.toString()?.trim().orEmpty(),
            contentId = legacyContentId,
            contentTitle = map["contentTitle"]?.toString()?.trim().orEmpty(),
            contentType = map["contentType"]?.toString()?.trim()?.ifBlank { "movie" } ?: "movie",
            linkId = map["linkId"]?.toString()?.trim().orEmpty(),
            linkName = legacyLinkName,
            linkUrl = map["linkUrl"]?.toString()?.trim(),
            status = status,
            platform = platform,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    fun toFirestoreReportedLink(report: ReportedLinkRecord, fallbackPlatform: String = "a"): Map<String, Any> {
        val clid = report.clid.trim().ifBlank {
            formatReportedLinkClid(
                contentId = report.contentId,
                linkName = report.linkName.orEmpty().ifBlank { "Link" }
            )
        }
        val createdAt = report.createdAt.trim().ifBlank { nowIsoUtc() }
        val updatedAt = report.updatedAt.trim().ifBlank { createdAt }
        val status = report.status.trim().lowercase(Locale.ROOT).ifBlank { "pending" }
        val platform = normalizeReportPlatform(report.platform, fallbackPlatform)
        return mapOf(
            "clid" to clid,
            "C" to createdAt,
            "U" to updatedAt,
            "sp" to "$status:$platform"
        )
    }

    fun mergeReportedLinksWithServer(
        serverRaw: List<Any?>,
        pendingRaw: List<Any?>,
        defaultPlatform: String = "a"
    ): List<Map<String, Any>> {
        val map = linkedMapOf<String, ReportedLinkRecord>()

        fun keyFor(rec: ReportedLinkRecord): String {
            return rec.clid.trim().lowercase(Locale.ROOT).ifBlank {
                "${rec.contentId.trim().lowercase(Locale.ROOT)}|${rec.linkName.orEmpty().trim().lowercase(Locale.ROOT)}"
            }
        }

        serverRaw.forEach { raw ->
            val parsed = parseReportedLinkEntry(raw, fallbackPlatform = defaultPlatform) ?: return@forEach
            val k = keyFor(parsed)
            if (k.isNotBlank()) map[k] = parsed
        }

        pendingRaw.forEach { raw ->
            val parsed = parseReportedLinkEntry(raw, fallbackPlatform = defaultPlatform) ?: return@forEach
            val k = keyFor(parsed)
            if (k.isBlank()) return@forEach
            val existing = map[k]
            if (existing != null) {
                val existingSt = existing.status.trim().lowercase(Locale.ROOT)
                if (existingSt in RESOLVED_REPORT_STATUSES) {
                    return@forEach
                }
                val mergedCreated = listOf(existing.createdAt, parsed.createdAt).filter { it.isNotBlank() }.minOrNull().orEmpty()
                val mergedUpdated = listOf(existing.updatedAt, parsed.updatedAt).filter { it.isNotBlank() }.maxOrNull().orEmpty()
                map[k] = existing.copy(
                    createdAt = mergedCreated.ifBlank { existing.createdAt },
                    updatedAt = mergedUpdated.ifBlank { existing.updatedAt }
                )
            } else {
                map[k] = parsed
            }
        }

        return map.values.map { toFirestoreReportedLink(it, fallbackPlatform = defaultPlatform) }
    }

    fun formatClickHistoryLabel(
        title: String,
        clicks: Int,
        links: Map<String, Int> = emptyMap()
    ): String {
        val safeTitle = title.trim().ifBlank { "Unknown" }
        val safeClicks = clicks.coerceAtLeast(1)
        val linkEntries = links.entries.filter { (name, cnt) -> name.isNotBlank() && cnt > 0 }
        val suffix = "$safeClicks time${if (safeClicks != 1) "s" else ""}"
        return if (linkEntries.isNotEmpty()) {
            val summary = linkEntries.joinToString(", ") { (name, cnt) ->
                if (cnt > 1) "$name ($cnt)" else name
            }
            "$safeTitle - $summary - $suffix"
        } else {
            "$safeTitle - $suffix"
        }
    }

    /**
     * Format compact clickHistory value:
     * - No links clicked: "<contentId>:<clicks>"
     * - With links clicked: "<contentId>:<clicks>:<link1>:<cnt1>, <link2>:<cnt2>"
     */
    fun formatCompactClickValue(entry: ClickHistoryEntry): String {
        val cleanId = entry.id.trim().replace(":", "").ifBlank { "unknown" }
        val clicks = entry.clicks.coerceAtLeast(1)
        val linkEntries = entry.links.entries
            .mapNotNull { (k, v) ->
                val cleanName = sanitizeClickLinkName(k)
                if (cleanName.isNotBlank() && v > 0) "$cleanName:$v" else null
            }
        return if (linkEntries.isNotEmpty()) {
            "$cleanId:$clicks:${linkEntries.joinToString(", ")}"
        } else {
            "$cleanId:$clicks"
        }
    }

    fun parseCompactClickString(rawStr: String): Triple<String, Int, MutableMap<String, Int>>? {
        val trimmed = rawStr.trim()
        if (trimmed.isBlank()) return null
        val match = Regex("^([^:\\s]+):(\\d+)(?::(.*))?$").find(trimmed) ?: return null
        val id = match.groupValues[1].trim().ifBlank { "unknown" }
        val clicks = (match.groupValues[2].toIntOrNull() ?: 1).coerceAtLeast(1)
        val linksStr = match.groupValues[3].trim()
        val links = linkedMapOf<String, Int>()
        if (linksStr.isNotBlank()) {
            linksStr.split(",").forEach { token ->
                val part = token.trim()
                if (part.isBlank()) return@forEach
                val lastColon = part.lastIndexOf(':')
                if (lastColon > 0 && lastColon < part.length - 1) {
                    val linkName = part.substring(0, lastColon).trim()
                    val cnt = part.substring(lastColon + 1).trim().toIntOrNull()
                    if (linkName.isNotBlank() && cnt != null && cnt > 0) {
                        links[linkName] = (links[linkName] ?: 0) + cnt
                    } else {
                        links[part] = (links[part] ?: 0) + 1
                    }
                } else {
                    links[part] = (links[part] ?: 0) + 1
                }
            }
        }
        return Triple(id, clicks, links)
    }

    fun parseClickHistoryEntry(
        raw: Any?,
        defaultPlatform: String = "android",
        skipWebTagged: Boolean = true
    ): ClickHistoryEntry? {
        if (raw == null) return null

        var id = "unknown"
        var label = ""
        var explicitTitle = ""
        var explicitClicks: Int? = null
        var explicitLinks: MutableMap<String, Int>? = null
        var hasExplicitLinksField = false
        var lastClickedAt: String? = null
        var rawPlatform = ""

        when (raw) {
            is ClickHistoryEntry -> {
                id = raw.id.trim().ifBlank { "unknown" }
                label = raw.label.trim()
                explicitTitle = raw.title.trim()
                if (raw.clicks > 0) explicitClicks = raw.clicks
                hasExplicitLinksField = true
                if (raw.links.isNotEmpty()) {
                    explicitLinks = linkedMapOf()
                    raw.links.forEach { (k, v) ->
                        if (k.isNotBlank() && v > 0) explicitLinks!![k] = v
                    }
                }
                lastClickedAt = raw.lastClickedAt?.takeIf { it.isNotBlank() }
                rawPlatform = raw.platform.trim()
            }
            is String -> {
                val compact = parseCompactClickString(raw)
                if (compact != null) {
                    id = compact.first
                    explicitClicks = compact.second
                    explicitLinks = compact.third
                    explicitTitle = id
                    hasExplicitLinksField = true
                } else {
                    label = raw.trim()
                }
            }
            is JSONObject -> {
                val compactStr = raw.optString("Id", "").trim()
                val compact = if (compactStr.isNotBlank()) parseCompactClickString(compactStr) else null
                if (compact != null) {
                    id = compact.first
                    explicitClicks = compact.second
                    explicitLinks = compact.third
                    explicitTitle = raw.optString("title", "").ifBlank { raw.optString("t", "") }.trim().ifBlank { id }
                    hasExplicitLinksField = true
                } else {
                    id = raw.optString("id", "unknown").trim().ifBlank { "unknown" }
                    label = raw.optString("label", "").trim()
                    explicitTitle = raw.optString("title", "").ifBlank { raw.optString("t", "") }.trim()
                    val rawC = when {
                        raw.has("clicks") && !raw.isNull("clicks") -> raw.optInt("clicks", 0)
                        raw.has("c") && !raw.isNull("c") -> raw.optInt("c", 0)
                        else -> 0
                    }
                    if (rawC > 0) explicitClicks = rawC
                    hasExplicitLinksField = raw.has("links") || raw.has("l")
                    val linksObj = raw.optJSONObject("links") ?: raw.optJSONObject("l")
                    if (linksObj != null) {
                        explicitLinks = linkedMapOf()
                        val keys = linksObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next().trim()
                            val v = linksObj.optInt(k, 0)
                            if (k.isNotBlank() && v > 0) {
                                explicitLinks!![k] = v
                            }
                        }
                    }
                }
                lastClickedAt = raw.optString("lastClickedAt", "")
                    .ifBlank { raw.optString("ts", "") }
                    .trim()
                    .takeIf { it.isNotBlank() && it != "null" }
                rawPlatform = raw.optString("platform", "").trim().takeIf { it != "null" }.orEmpty()
            }
            is Map<*, *> -> {
                val compactStr = (raw["Id"] ?: raw["ID"])?.toString()?.trim().orEmpty()
                val compact = if (compactStr.isNotBlank()) parseCompactClickString(compactStr) else null
                if (compact != null) {
                    id = compact.first
                    explicitClicks = compact.second
                    explicitLinks = compact.third
                    explicitTitle = (raw["title"] ?: raw["t"])?.toString()?.trim().orEmpty().ifBlank { id }
                    hasExplicitLinksField = true
                } else {
                    id = raw["id"]?.toString()?.trim()?.ifBlank { "unknown" } ?: "unknown"
                    label = raw["label"]?.toString()?.trim().orEmpty()
                    explicitTitle = (raw["title"] ?: raw["t"])?.toString()?.trim().orEmpty()
                    val rawClicks = ((raw["clicks"] ?: raw["c"]) as? Number)?.toInt()
                    if (rawClicks != null && rawClicks > 0) {
                        explicitClicks = rawClicks
                    }
                    hasExplicitLinksField = raw.containsKey("links") || raw.containsKey("l")
                    val linksMap = (raw["links"] as? Map<*, *>) ?: (raw["l"] as? Map<*, *>)
                    if (linksMap != null) {
                        explicitLinks = linkedMapOf()
                        linksMap.forEach { (k, v) ->
                            val name = k?.toString()?.trim().orEmpty()
                            val cnt = (v as? Number)?.toInt() ?: 0
                            if (name.isNotBlank() && cnt > 0) {
                                explicitLinks!![name] = cnt
                            }
                        }
                    }
                }
                lastClickedAt = (raw["lastClickedAt"] ?: raw["ts"])
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && it != "null" }
                rawPlatform = raw["platform"]?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
            }
            else -> return null
        }

        val normalizedPlatform = rawPlatform.lowercase(Locale.ROOT)
        if (skipWebTagged && normalizedPlatform == "web") {
            return null
        }
        val platform = normalizedPlatform.ifBlank { defaultPlatform }

        var title = explicitTitle
        var clicks = explicitClicks ?: 0
        val links = explicitLinks ?: linkedMapOf()

        if (label.isNotBlank()) {
            val remainderParts: List<String> = if (
                explicitTitle.isNotBlank() &&
                label.startsWith("$explicitTitle - ", ignoreCase = true)
            ) {
                val remainder = label.substring(explicitTitle.length + 3).trim()
                if (remainder.isNotBlank()) remainder.split(" - ") else emptyList()
            } else {
                val parts = label.split(" - ")
                if (title.isBlank()) {
                    title = parts.firstOrNull()?.trim().orEmpty()
                }
                if (parts.size > 1) parts.drop(1) else emptyList()
            }

            val tail = remainderParts.lastOrNull()?.trim().orEmpty()
            val timeMatch = Regex("^(\\d+)\\s+times?$", RegexOption.IGNORE_CASE).find(tail)
            if (clicks == 0) {
                clicks = timeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            }

            if (!hasExplicitLinksField && links.isEmpty() && remainderParts.isNotEmpty()) {
                val linkSegments = if (timeMatch != null) remainderParts.dropLast(1) else remainderParts
                val joinedLinks = linkSegments.joinToString(" - ").trim()
                if (joinedLinks.isNotBlank() && !Regex("^\\d+\\s+times?$", RegexOption.IGNORE_CASE).matches(joinedLinks)) {
                    joinedLinks.split(",").forEach { rawName ->
                        val trimmed = rawName.trim()
                        if (trimmed.isBlank()) return@forEach
                        val countMatch = Regex("^(.*?)\\s*\\((\\d+)\\)$").find(trimmed)
                        if (countMatch != null) {
                            val name = countMatch.groupValues[1].trim()
                            val cnt = countMatch.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
                            if (name.isNotBlank()) {
                                links[name] = (links[name] ?: 0) + cnt
                            }
                        } else {
                            links[trimmed] = (links[trimmed] ?: 0) + 1
                        }
                    }
                }
            }
        }

        if (title.isBlank() && id != "unknown") {
            title = id
        }
        if (title.isBlank()) return null
        if (clicks <= 0) clicks = 1

        return ClickHistoryEntry(
            id = id,
            title = title,
            label = formatClickHistoryLabel(title, clicks, links),
            clicks = clicks,
            links = links,
            lastClickedAt = lastClickedAt,
            platform = platform
        )
    }

    fun deltaKey(id: String, title: String): String {
        val cleanId = id.trim()
        return if (cleanId.isNotBlank() && cleanId != "unknown") {
            "id:$cleanId"
        } else {
            "title:${title.trim().lowercase(Locale.ROOT)}"
        }
    }

    fun mergeClickHistoryWithServer(
        serverHistory: List<Any?> = emptyList(),
        localHistory: List<Any?> = emptyList(),
        pendingDeltas: Map<String, PendingClickHistoryDelta>? = null,
        maxItems: Int = MAX_CLICK_HISTORY_ITEMS,
        defaultPlatform: String = "android",
        skipWebTagged: Boolean = true
    ): List<ClickHistoryEntry> {
        val mergedMap = linkedMapOf<String, ClickHistoryEntry>()
        val deltaTouchedKeys = linkedSetOf<String>()

        val pendingDeltaIds = hashSetOf<String>()
        val pendingDeltaTitles = hashSetOf<String>()
        pendingDeltas?.values?.forEach { delta ->
            val cleanId = delta.id.trim()
            if (cleanId.isNotBlank() && cleanId != "unknown") {
                pendingDeltaIds.add(cleanId)
            }
            val normTitle = delta.title.trim().lowercase(Locale.ROOT)
            if (normTitle.isNotBlank()) {
                pendingDeltaTitles.add(normTitle)
            }
        }

        fun isCoveredByPendingDelta(id: String, title: String): Boolean {
            if (pendingDeltas.isNullOrEmpty()) return false
            val cleanId = id.trim()
            if (cleanId.isNotBlank() && cleanId != "unknown" && pendingDeltaIds.contains(cleanId)) {
                return true
            }
            val normTitle = title.trim().lowercase(Locale.ROOT)
            return normTitle.isNotBlank() && pendingDeltaTitles.contains(normTitle)
        }

        fun findExistingKey(id: String, title: String): String? {
            val cleanId = id.trim()
            val normTitle = title.trim().lowercase(Locale.ROOT)
            if (cleanId.isNotBlank() && cleanId != "unknown" && mergedMap.containsKey("id:$cleanId")) {
                return "id:$cleanId"
            }
            if (mergedMap.containsKey("title:$normTitle")) {
                return "title:$normTitle"
            }
            for ((k, existing) in mergedMap) {
                if ((cleanId.isNotBlank() && cleanId != "unknown" && existing.id == cleanId) ||
                    (normTitle.isNotBlank() && existing.title.trim().lowercase(Locale.ROOT) == normTitle)
                ) {
                    return k
                }
            }
            return null
        }

        fun mergeBaseline(rawList: List<Any?>, skipPendingCovered: Boolean) {
            for (raw in rawList) {
                val parsed = parseClickHistoryEntry(
                    raw = raw,
                    defaultPlatform = defaultPlatform,
                    skipWebTagged = skipWebTagged
                ) ?: continue
                // Skip localHistory entries that already have unsynced deltas in pendingDeltas so they aren't double-counted
                if (skipPendingCovered && isCoveredByPendingDelta(parsed.id, parsed.title)) {
                    continue
                }
                val existingKey = findExistingKey(parsed.id, parsed.title)
                if (existingKey != null) {
                    val existing = mergedMap[existingKey]!!
                    val nextLinks = existing.links.toMutableMap()
                    parsed.links.forEach { (ln, cnt) ->
                        nextLinks[ln] = maxOf(nextLinks[ln] ?: 0, cnt)
                    }
                    val nextLast = listOfNotNull(existing.lastClickedAt, parsed.lastClickedAt).maxOrNull()
                    val nextId = if (existing.id == "unknown" && parsed.id != "unknown") parsed.id else existing.id
                    val resolvedTitle = when {
                        existing.title.isNotBlank() && existing.title != existing.id -> existing.title
                        parsed.title.isNotBlank() && parsed.title != parsed.id -> parsed.title
                        else -> existing.title.ifBlank { parsed.title }
                    }
                    val nextClicks = maxOf(existing.clicks, parsed.clicks)
                    val nextPlatform = existing.platform.ifBlank { parsed.platform.ifBlank { defaultPlatform } }
                    mergedMap[existingKey] = existing.copy(
                        id = nextId,
                        title = resolvedTitle,
                        clicks = nextClicks,
                        links = nextLinks,
                        lastClickedAt = nextLast,
                        label = formatClickHistoryLabel(resolvedTitle, nextClicks, nextLinks),
                        platform = nextPlatform
                    )
                } else {
                    mergedMap[deltaKey(parsed.id, parsed.title)] = parsed
                }
            }
        }

        // Baseline: server entries (newest-first on server) then cached local entries (excluding pending-covered items)
        mergeBaseline(serverHistory, skipPendingCovered = false)
        mergeBaseline(localHistory, skipPendingCovered = true)

        // Apply pending deltas and collect touched keys so newest local activity moves to front
        val pendingEntriesOrdered = mutableListOf<Pair<String, ClickHistoryEntry>>()
        if (!pendingDeltas.isNullOrEmpty()) {
            for (delta in pendingDeltas.values) {
                val safeTitle = delta.title.trim().ifBlank { delta.id.trim() }
                if (safeTitle.isBlank()) continue
                val existingKey = findExistingKey(delta.id, safeTitle)
                val updated = if (existingKey != null) {
                    val existing = mergedMap[existingKey]!!
                    val nextClicks = existing.clicks + delta.clicksDelta.coerceAtLeast(0)
                    val nextLinks = existing.links.toMutableMap()
                    delta.linksDelta.forEach { (ln, cnt) ->
                        val cleanLn = sanitizeClickLinkName(ln)
                        if (cleanLn.isNotBlank() && cnt > 0) {
                            nextLinks[cleanLn] = (nextLinks[cleanLn] ?: 0) + cnt
                        }
                    }
                    val nextLast = listOfNotNull(existing.lastClickedAt, delta.lastClickedAt ?: nowIsoUtc()).maxOrNull()
                    val nextId = if (existing.id == "unknown" && delta.id.isNotBlank() && delta.id != "unknown") delta.id else existing.id
                    val nextTitle = if (delta.title.isNotBlank()) delta.title.trim() else existing.title
                    val nextPlatform = delta.platform.ifBlank { existing.platform.ifBlank { defaultPlatform } }
                    mergedMap.remove(existingKey)
                    existing.copy(
                        id = nextId,
                        title = nextTitle,
                        clicks = nextClicks,
                        links = nextLinks,
                        lastClickedAt = nextLast,
                        label = formatClickHistoryLabel(nextTitle, nextClicks, nextLinks),
                        platform = nextPlatform
                    )
                } else {
                    val clicks = delta.clicksDelta.coerceAtLeast(1)
                    val links = linkedMapOf<String, Int>()
                    delta.linksDelta.forEach { (ln, cnt) ->
                        val cleanLn = sanitizeClickLinkName(ln)
                        if (cleanLn.isNotBlank() && cnt > 0) links[cleanLn] = (links[cleanLn] ?: 0) + cnt
                    }
                    ClickHistoryEntry(
                        id = delta.id.ifBlank { "unknown" },
                        title = safeTitle,
                        clicks = clicks,
                        links = links,
                        lastClickedAt = delta.lastClickedAt ?: nowIsoUtc(),
                        label = formatClickHistoryLabel(safeTitle, clicks, links),
                        platform = delta.platform.ifBlank { defaultPlatform }
                    )
                }
                val newKey = deltaKey(updated.id, updated.title)
                deltaTouchedKeys.add(newKey)
                pendingEntriesOrdered.add(newKey to updated)
            }
        }

        // Place delta-touched entries at the front sorted by timestamp descending, followed by remaining baseline entries in order
        val finalOrdered = linkedMapOf<String, ClickHistoryEntry>()
        pendingEntriesOrdered
            .sortedByDescending { parseTimestampMillis(it.second.lastClickedAt) }
            .forEach { (k, v) -> finalOrdered[k] = v }

        mergedMap.entries
            .filter { !deltaTouchedKeys.contains(it.key) }
            .sortedByDescending { parseTimestampMillis(it.value.lastClickedAt) }
            .forEach { (k, v) -> finalOrdered[k] = v }

        return finalOrdered.values
            .map { entry ->
                entry.copy(
                    label = formatClickHistoryLabel(entry.title, entry.clicks, entry.links),
                    platform = entry.platform.ifBlank { defaultPlatform }
                )
            }
            .take(maxItems)
    }

    private fun parseTimestampMillis(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        return try {
            ChunkMetaUtils.parseVersionTime(iso)
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Write strictly compact `{ Id: "<contentId>:<clicks>[:<links>]" }` entries to Firestore (max 5 items).
     */
    fun toFirestoreList(entries: List<ClickHistoryEntry>, defaultPlatform: String = "android"): List<Map<String, Any>> {
        return entries.take(MAX_CLICK_HISTORY_ITEMS).map { entry ->
            mapOf("Id" to formatCompactClickValue(entry))
        }
    }
}
