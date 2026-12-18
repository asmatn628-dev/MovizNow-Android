package com.moviznow.app.data.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DirectContentShareManager {

    private suspend fun processLink(
        contentId: String,
        scope: LinkSlotScope,
        link: StreamLink,
        fallbackIndex: Int = 0,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): StreamLink? {
        if (!CatalogLinkSanitizer.hasPlayableLink(link)) return null
        val slot = CatalogLinkSanitizer.buildSlotDescriptor(
            scope = scope,
            link = link,
            fallbackIndex = fallbackIndex,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
        val direct = if (contentId.isNotBlank() && (link.url.isBlank() || CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(link.url))) {
            ContentShareHelper.extractSlotLinkFast(contentId, slot)
        } else {
            ContentShareHelper.extractDirectLinkFast(link.url)
        }
        if (direct.isBlank()) return null
        val tiny = ContentShareHelper.generateTinyUrl(direct)
        return link.copy(url = tiny)
    }

    private fun getFormattedWhatsAppNumber(userProfile: UserProfile?, defaultNumber: String = "03416286423"): String {
        val raw = userProfile?.phone?.trim().takeIf { !it.isNullOrBlank() } ?: defaultNumber
        var sn = raw.trim()
        if (sn.startsWith("+92")) sn = "0" + sn.substring(3)
        else if (sn.startsWith("+")) sn = sn.substring(1)
        else if (sn.startsWith("92")) sn = "0" + sn.substring(2)
        else if (!sn.startsWith("0")) sn = "0" + sn
        return sn
    }

    /**
     * Builds the complete share text with direct streaming and download links,
     * matching ContentShareModal standard share formatting.
     */
    suspend fun buildShareText(
        content: ContentItem,
        userProfile: UserProfile?,
        headerText: String = "MovizNow",
        seasonsToInclude: List<Int>? = null
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()

        val displaySecondTitle = if (content.secondTitle.isNotBlank() &&
            !content.secondTitle.equals(content.title, ignoreCase = true) &&
            ContentFormatters.isRomanized(content.secondTitle)
        ) {
            " – ${content.secondTitle}"
        } else ""

        val yearPart = if (content.year > 0) " (${content.year})" else ""
        sb.append("🎬 *${content.title}$displaySecondTitle$yearPart*\n\n")

        if (content.genres.isNotEmpty()) {
            sb.append("🎭 Genres: ${content.genres.joinToString(", ")}\n")
        }
        if (content.languages.isNotEmpty()) {
            sb.append("🗣️ Languages: ${content.languages.joinToString(", ")}\n")
        }
        if (content.quality.isNotBlank()) {
            sb.append("🖨️ Print Quality: ${content.quality}\n")
        }
        if (content.runtime.isNotBlank()) {
            sb.append("⏱️ Runtime: ${ContentFormatters.formatRuntime(content.runtime)}\n")
        }
        if (content.releaseDate.isNotBlank()) {
            sb.append("📅 Release: ${ContentFormatters.formatDateToMonDDYYYY(content.releaseDate)}\n")
        }
        if (content.subtitles) {
            sb.append("📝 Subtitles: Available\n")
        }

        if (CatalogLinkSanitizer.contentHasPlayableSample(content)) {
            val sampleLink = content.movieLinks.firstOrNull { it.isSample || it.id == "sample" }
                ?: StreamLink(id = "sample", name = "Sample", url = content.sampleUrl, isSample = true, hasLink = true)
            val sampleSlot = CatalogLinkSanitizer.buildSlotDescriptor(LinkSlotScope.SAMPLE, sampleLink)
            val sampleDirect = if (content.id.isNotBlank() && (sampleLink.url.isBlank() || CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(sampleLink.url))) {
                ContentShareHelper.extractSlotLinkFast(content.id, sampleSlot)
            } else {
                ContentShareHelper.extractDirectLinkFast(sampleLink.url)
            }
            if (sampleDirect.isNotBlank()) {
                val sampleTiny = ContentShareHelper.generateTinyUrl(sampleDirect)
                sb.append("📽️ Sample: $sampleTiny\n")
            }
        }
        sb.append("\n")

        if (content.type.equals("movie", ignoreCase = true)) {
            val validLinks = content.movieLinks.filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
            val processedLinks = validLinks.mapIndexedNotNull { idx, link ->
                processLink(content.id, LinkSlotScope.MOVIE, link, fallbackIndex = idx)
            }.sortedWith { a, b ->
                val pA = ContentShareHelper.getLinkPriority(a.name, a.url)
                val pB = ContentShareHelper.getLinkPriority(b.name, b.url)
                if (pA != pB) pA.compareTo(pB)
                else ContentShareHelper.getSizeInMB(a.size, a.unit).compareTo(ContentShareHelper.getSizeInMB(b.size, b.unit))
            }

            if (processedLinks.isNotEmpty()) {
                val zipLinks = processedLinks.filter { it.name.contains("zip", true) }
                val mkvLinks = processedLinks.filter { it.name.contains("mkv", true) }
                val otherLinks = processedLinks.filter { !it.name.contains("zip", true) && !it.name.contains("mkv", true) }

                sb.append("📥 *Download Links:*\n")
                if (zipLinks.isNotEmpty()) {
                    sb.append("\n📦 *ZIP Files:*\n")
                    zipLinks.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                    }
                }
                if (mkvLinks.isNotEmpty()) {
                    sb.append("\n🎞️ *MKV Files:*\n")
                    mkvLinks.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                    }
                }
                if (otherLinks.isNotEmpty()) {
                    if (zipLinks.isNotEmpty() || mkvLinks.isNotEmpty()) sb.append("\n📄 *Other Files:*\n")
                    otherLinks.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                    }
                }
            }
        } else {
            // Series: include all seasons or specified seasons
            val activeSeasons = if (seasonsToInclude != null) {
                content.seasons.filter { seasonsToInclude.contains(it.seasonNumber) }
            } else {
                content.seasons
            }

            for (season in activeSeasons) {
                val yearStr = if (season.year != null && season.year > 0) " (${season.year})"
                else if (content.year > 0) " (${content.year})" else ""
                sb.append("\n📺 *Season ${season.seasonNumber}$yearStr*\n")

                val zipProcessed = season.seasonZipLinks
                    .filter { CatalogLinkSanitizer.hasPlayableLink(it) }
                    .mapIndexedNotNull { idx, lk ->
                        processLink(content.id, LinkSlotScope.ZIP, lk, fallbackIndex = idx, seasonNumber = season.seasonNumber)
                    }
                val mkvProcessed = season.seasonMkvLinks
                    .filter { CatalogLinkSanitizer.hasPlayableLink(it) }
                    .mapIndexedNotNull { idx, lk ->
                        processLink(content.id, LinkSlotScope.MKV, lk, fallbackIndex = idx, seasonNumber = season.seasonNumber)
                    }

                if (zipProcessed.isNotEmpty()) {
                    sb.append("📦 *Full Season ZIP:*\n")
                    zipProcessed.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("  ▪️ ${l.name}$sizePart\n  ${l.url}\n")
                    }
                }
                if (mkvProcessed.isNotEmpty()) {
                    sb.append("\n🎞️ *Full Season MKV:*\n")
                    mkvProcessed.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("  ▪️ ${l.name}$sizePart\n  ${l.url}\n")
                    }
                }

                val availableEps = season.episodes.filter { !it.isUpcoming && CatalogLinkSanitizer.episodeHasPlayableLinks(it) }
                if (availableEps.isNotEmpty()) {
                    sb.append("\n🎬 *Episodes:*\n")
                    for (ep in availableEps) {
                        val durStr = if (ep.duration.isNotBlank()) " (${ep.duration})" else ""
                        val airDateStr = if (ep.airDate.isNotBlank()) " [${ContentFormatters.formatDateToMonDDYYYY(ep.airDate)}]" else ""
                        sb.append("E${ep.episodeNumber}: ${ep.title}$durStr$airDateStr\n")

                        val processedEpLinks = ep.links
                            .filter { !it.isSample && CatalogLinkSanitizer.hasPlayableLink(it) }
                            .mapIndexedNotNull { idx, lk ->
                                processLink(
                                    content.id,
                                    LinkSlotScope.EPISODE,
                                    lk,
                                    fallbackIndex = idx,
                                    seasonNumber = season.seasonNumber,
                                    episodeNumber = ep.episodeNumber
                                )
                            }
                        processedEpLinks.forEach { l ->
                            val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                            sb.append("- ${l.name}$sizePart\n${l.url}\n")
                        }
                    }
                }

                val upcomingEps = season.episodes.filter { it.isUpcoming || !CatalogLinkSanitizer.episodeHasPlayableLinks(it) }
                if (upcomingEps.isNotEmpty()) {
                    sb.append("\n🗓️ *Upcoming Schedule:*\n")
                    for (ep in upcomingEps) {
                        val durStr = if (ep.duration.isNotBlank()) " (${ep.duration})" else ""
                        val airDateStr = if (ep.airDate.isNotBlank()) ContentFormatters.formatDateToMonDDYYYY(ep.airDate) else "Coming Soon"
                        sb.append("▫️ ⏳ E${ep.episodeNumber}: ${ep.title}$durStr — $airDateStr\n")
                    }
                }
            }
        }

        sb.append("\n🍿 Enjoy watching on $headerText!\n")
        sb.append("🔗 Watch here: ${com.moviznow.app.util.MovizNowDomains.displayHost}/${content.id}\n")
        sb.append("📞 WhatsApp: ${getFormattedWhatsAppNumber(userProfile)}")

        sb.toString().trim()
    }

    /**
     * Executes direct share via system text share. If system text share fails, copies text to clipboard.
     */
    fun executeShareOrCopy(context: Context, title: String, text: String) {
        try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, "Share with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            // Fallback: Copy text to clipboard
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("MovizNow Share", text))
                Toast.makeText(context, "Share content copied to clipboard!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to share or copy text", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
