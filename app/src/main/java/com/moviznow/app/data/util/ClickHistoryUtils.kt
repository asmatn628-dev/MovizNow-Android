package com.moviznow.app.data.util

import com.moviznow.app.data.model.ClickHistoryEntry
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

    fun nowIsoUtc(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date())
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
        var lastClickedAt: String? = null
        var rawPlatform = ""

        when (raw) {
            is ClickHistoryEntry -> {
                id = raw.id.trim().ifBlank { "unknown" }
                label = raw.label.trim()
                explicitTitle = raw.title.trim()
                if (raw.clicks > 0) explicitClicks = raw.clicks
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
                label = raw.trim()
            }
            is JSONObject -> {
                id = raw.optString("id", "unknown").trim().ifBlank { "unknown" }
                label = raw.optString("label", "").trim()
                explicitTitle = raw.optString("title", "").ifBlank { raw.optString("t", "") }.trim()
                val rawC = when {
                    raw.has("clicks") && !raw.isNull("clicks") -> raw.optInt("clicks", 0)
                    raw.has("c") && !raw.isNull("c") -> raw.optInt("c", 0)
                    else -> 0
                }
                if (rawC > 0) explicitClicks = rawC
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
                lastClickedAt = raw.optString("lastClickedAt", "")
                    .ifBlank { raw.optString("ts", "") }
                    .trim()
                    .takeIf { it.isNotBlank() && it != "null" }
                rawPlatform = raw.optString("platform", "").trim().takeIf { it != "null" }.orEmpty()
            }
            is Map<*, *> -> {
                id = raw["id"]?.toString()?.trim()?.ifBlank { "unknown" } ?: "unknown"
                label = raw["label"]?.toString()?.trim().orEmpty()
                explicitTitle = (raw["title"] ?: raw["t"])?.toString()?.trim().orEmpty()
                val rawClicks = ((raw["clicks"] ?: raw["c"]) as? Number)?.toInt()
                if (rawClicks != null && rawClicks > 0) {
                    explicitClicks = rawClicks
                }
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
            val parts = label.split(" - ")
            if (title.isBlank()) {
                title = parts.firstOrNull()?.trim().orEmpty()
            }

            val tail = if (parts.size > 1) parts.last().trim() else ""
            val timeMatch = Regex("^(\\d+)\\s+times?$", RegexOption.IGNORE_CASE).find(tail)
            if (clicks == 0) {
                clicks = timeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            }

            if (links.isEmpty() && parts.size >= 2) {
                val linkSegments = if (timeMatch != null) parts.drop(1).dropLast(1) else parts.drop(1)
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
                    existing.title.trim().lowercase(Locale.ROOT) == normTitle
                ) {
                    return k
                }
            }
            return null
        }

        fun mergeBaseline(rawList: List<Any?>) {
            for (raw in rawList) {
                val parsed = parseClickHistoryEntry(
                    raw = raw,
                    defaultPlatform = defaultPlatform,
                    skipWebTagged = skipWebTagged
                ) ?: continue
                val existingKey = findExistingKey(parsed.id, parsed.title)
                if (existingKey != null) {
                    val existing = mergedMap[existingKey]!!
                    val nextLinks = existing.links.toMutableMap()
                    parsed.links.forEach { (ln, cnt) ->
                        nextLinks[ln] = maxOf(nextLinks[ln] ?: 0, cnt)
                    }
                    val nextLast = listOfNotNull(existing.lastClickedAt, parsed.lastClickedAt).maxOrNull()
                    val nextId = if (existing.id == "unknown" && parsed.id != "unknown") parsed.id else existing.id
                    val nextClicks = maxOf(existing.clicks, parsed.clicks)
                    val nextPlatform = existing.platform.ifBlank { parsed.platform.ifBlank { defaultPlatform } }
                    mergedMap[existingKey] = existing.copy(
                        id = nextId,
                        clicks = nextClicks,
                        links = nextLinks,
                        lastClickedAt = nextLast,
                        label = formatClickHistoryLabel(existing.title, nextClicks, nextLinks),
                        platform = nextPlatform
                    )
                } else {
                    mergedMap[deltaKey(parsed.id, parsed.title)] = parsed
                }
            }
        }

        mergeBaseline(serverHistory)

        if (!pendingDeltas.isNullOrEmpty()) {
            for (delta in pendingDeltas.values) {
                if (delta.title.isBlank()) continue
                val existingKey = findExistingKey(delta.id, delta.title)
                if (existingKey != null) {
                    val existing = mergedMap[existingKey]!!
                    val nextClicks = existing.clicks + delta.clicksDelta.coerceAtLeast(0)
                    val nextLinks = existing.links.toMutableMap()
                    delta.linksDelta.forEach { (ln, cnt) ->
                        if (ln.isNotBlank() && cnt > 0) {
                            nextLinks[ln] = (nextLinks[ln] ?: 0) + cnt
                        }
                    }
                    val nextLast = listOfNotNull(existing.lastClickedAt, delta.lastClickedAt).maxOrNull()
                    val nextId = if (existing.id == "unknown" && delta.id.isNotBlank() && delta.id != "unknown") delta.id else existing.id
                    val nextPlatform = delta.platform.ifBlank { existing.platform.ifBlank { defaultPlatform } }
                    val updated = existing.copy(
                        id = nextId,
                        clicks = nextClicks,
                        links = nextLinks,
                        lastClickedAt = nextLast,
                        label = formatClickHistoryLabel(existing.title, nextClicks, nextLinks),
                        platform = nextPlatform
                    )
                    mergedMap.remove(existingKey)
                    mergedMap[deltaKey(updated.id, updated.title)] = updated
                } else {
                    val clicks = delta.clicksDelta.coerceAtLeast(1)
                    val links = delta.linksDelta.filterValues { it > 0 }
                    val created = ClickHistoryEntry(
                        id = delta.id.ifBlank { "unknown" },
                        title = delta.title.trim(),
                        clicks = clicks,
                        links = links,
                        lastClickedAt = delta.lastClickedAt ?: nowIsoUtc(),
                        label = formatClickHistoryLabel(delta.title, clicks, links),
                        platform = delta.platform.ifBlank { defaultPlatform }
                    )
                    mergedMap[deltaKey(created.id, created.title)] = created
                }
            }
        }

        mergeBaseline(localHistory)

        return mergedMap.values
            .map { entry ->
                entry.copy(
                    label = formatClickHistoryLabel(entry.title, entry.clicks, entry.links),
                    platform = entry.platform.ifBlank { defaultPlatform }
                )
            }
            .sortedByDescending { parseTimestampMillis(it.lastClickedAt) }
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

    fun toFirestoreList(entries: List<ClickHistoryEntry>, defaultPlatform: String = "android"): List<Map<String, Any>> {
        return entries.take(MAX_CLICK_HISTORY_ITEMS).map { entry ->
            buildMap {
                put("id", entry.id.ifBlank { "unknown" })
                put("t", entry.title.trim().ifBlank { "Unknown" })
                put("c", entry.clicks.coerceAtLeast(1))
                val cleanLinks = entry.links.filter { (k, v) -> k.isNotBlank() && v > 0 }
                if (cleanLinks.isNotEmpty()) {
                    put("l", cleanLinks)
                }
                if (!entry.lastClickedAt.isNullOrBlank()) {
                    put("ts", entry.lastClickedAt)
                }
            }
        }
    }
}
