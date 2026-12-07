package com.moviznow.app.data.util

import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.StreamLink
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class OttBadgeConfig(
    val name: String,
    val key: String,
    val primaryColorHex: Long = 0xFF1E293B,
    val textColorHex: Long = 0xFFFFFFFF
)

object ContentFormatters {

    private val NON_ROMANIZED_REGEX = Regex("""[^\u0000-\u024F\u1E00-\u1EFF\u2000-\u206F]""")
    private val GENERIC_EPISODE_TITLE_REGEX = Regex(
        """^(?:(?:episode|ep\.?)\s*\d+|s\d+\s*e\d+|e\d+|tba|untitled|n/a)$""",
        RegexOption.IGNORE_CASE
    )
    private val ILLEGAL_FILENAME_CHARS_REGEX = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    private val MULTI_WHITESPACE_REGEX = Regex("""\s+""")
    private val MEDIA_EXTENSION_REGEX = Regex("""\.(mp4|mkv|zip|webm|avi|mov|m4v|ts|rar)$""", RegexOption.IGNORE_CASE)
    private val IMAGE_EXTENSION_REGEX = Regex("""\.(jpe?g|png|webp)$""", RegexOption.IGNORE_CASE)
    private val URL_REGEX = Regex("""(?i)\b(?:https?://|t\.me/)[^\s\]\)]+""")
    private val WWW_DOMAIN_REGEX = Regex("""(?i)\bwww\d*\.[a-z0-9-]+(?:\.[a-z0-9-]+)+""")
    private val TELEGRAM_HANDLE_REGEX = Regex("""(?i)(?:^|[\s\[\(\-_])@[a-z0-9_]{3,}\b""")
    private val BRACKET_SITE_REGEX = Regex(
        """(?i)[\[\(][^\]\)]*(?:www\.|https?://|@|\.(?:com|net|org|ms|in|pk|tv|cc|io|me|vc|lol|vip|pro|fun|buzz|ws|sx|icu|cfd|xyz|club|site|online|top|live|stream|mov|info|biz|nl|dad|tel|bid|lat|uk|ru|de|fr|to|pw|gg|ink|bond)\b|hdhub|4khdhub|vegamovies|katmovie|moviesmod|movies4u|filmyzilla|filmy4wap|filmywap|mkvcinemas|mkvcage|uhdmovies|olamovies|skymovies|downloadhub|extramovies|worldfree4u|bolly4u|9xmovies|desiremovies|cinevood|tamilrockers|tamilmv|khatrimaza|mp4moviez|rdxhd|ssrmovies|sdmovies|pagalworld|netmirror|fmovies|toonworld|hubcloud|hubdrive|movierulz|ibomma|mlwbd|yts|yify|rarbg|galaxyrg|pahe|psa|tgx|torrentgalaxy|bollyflix|hdmovie2|jiorockers|tamilyogi|kuttymovies|moviesda|fzmovies|netnaija|nkiri)[^\]\)]*[\]\)]"""
    )
    private val HIGH_CONFIDENCE_DOMAIN_REGEX = Regex(
        """(?i)\b[a-z0-9][a-z0-9-]{2,}\.(?:com|net|org|pk|cc|vc|lol|vip|pro|fun|buzz|ws|sx|icu|cfd|xyz|club|site|online|top|live|stream|mov|info|biz|dad|tel|bid|lat|click|link|fit|bar|skin|quest|uno|cyou|sbs|pics|boats|makeup|beauty|hair|autos|homes|rest|monster|bz|pw|gg|fm|nl|uk|ru|de|fr|ink|bond)\b"""
    )
    private val SITE_PREFIX_DOMAIN_REGEX = Regex(
        """(?i)(?:^|[\s\-_.])(?:hdhub|4khdhub|vegamovie|katmovie|moviesmod|movies4u|filmy|mkvcinema|mkvcage|uhdmovie|olamovie|skymovie|downloadhub|extramovie|worldfree|bolly4u|9xmovie|desiremovie|cinevood|tamilrocker|tamilmv|khatrimaza|mp4moviez|rdxhd|ssrmovie|sdmovie|pagalworld|netmirror|fmovies|toonworld|hubcloud|hubdrive|movierulz|ibomma|mlwbd|bollyflix|hdmovie2|jiorocker|tamilyogi|kuttymovie|moviesda|fzmovie|netnaija|nkiri|yts|yify|rarbg|galaxyrg|tgx)[a-z0-9-]*\.(?:in|tv|me|io|co|to|is|it|ms|com|net|org|nl|vip|lol|pro|cc|xyz)\b"""
    )
    private val KNOWN_SITE_TOKEN_REGEX = Regex(
        """(?i)(?:^|[\s\-_.])(?:hdhub4u|4khdhub|vegamovies|katmoviehd|moviesmod|movies4u|filmyzilla|filmy4wap|filmywap|mkvcinemas|mkvcage|uhdmovies|olamovies|skymovieshd|skymovies|downloadhub|extramovies|worldfree4u|bolly4u|9xmovies|desiremovies|cinevood|tamilrockers|1tamilmv|tamilmv|khatrimaza|mp4moviez|rdxhd|ssrmovies|sdmoviespoint|pagalworld|netmirror|fmovies|toonworld4all|toonworld|hubcloud|hubdrive|movierulz|ibomma|mlwbd|yts|yify|rarbg|galaxyrg|torrentgalaxy|pahe|bollyflix|hdmovie2|jiorockers|tamilyogi|kuttymovies|moviesda|fzmovies|netnaija|nkiri|awafim|tfpdl|hdtoday|flixhq|sflix|soap2day)(?:[\s.]+(?:ms|tv|in|com|net|org|nl|lol|vip|pro|cc|xyz|me|ws|bz|to|pw|club|live|site|top|fun))?\b"""
    )
    private val CODEC_GROUP_SUFFIX_REGEX = Regex(
        """(?i)\b(?:x264|x265|h\.?264|h\.?265|hevc|avc|10bit|8bit|web-?dl|web-?rip|bluray|blu-?ray|hdrip|brrip|bdrip|dvdrip|hdcam|camrip|esub|esubs|msub|msubs|aac(?:\d(?:\.\d)?)?|ddp?(?:\d(?:\.\d)?)?|ac3|eac3|dts|atmos)-(?!\s)(?:[a-z0-9._]+)(?:\s+(?:ms|tv|in|com|net|org|nl|lol|vip|pro|cc|xyz|me|ws|bz|to|pw)\b)?"""
    )
    private val RELEASE_TECH_TOKEN_REGEX = Regex(
        """(?i)\b(?:web-?dl|web-?rip|bluray|blu-?ray|hdrip|brrip|bdrip|dvdrip|hdcam|camrip|hdts|pre-?dvd|predvd|telesync|hd-?tc|hdtc|x264|x265|h\.?264|h\.?265|hevc|avc|xvid|divx|10bit|8bit|12bit|esub|esubs|msub|msubs|hc|hardcoded|aac\d(?:\.\d)?|aac|ac3|eac3|ddp?\d(?:\.\d)?|ddp|dts(?:-?hd)?|atmos|truehd|flac|hdr10\+?|dv|dolby\s*vision|dual[\s._-]*audio|multi[\s._-]*audio|repack|proper|remastered|nf|amzn|dsnp|hmax|atvp)\b"""
    )
    private val RESOLUTION_TOKEN_REGEX = Regex("""(?i)\b(2160p|1440p|1080p|720p|540p|480p|360p|240p|4k|8k|uhd|fhd)\b""")
    private val DOTTED_SEPARATOR_REGEX = Regex("""(?<!\d)\.(?!\d)""")
    private val SEASON_PACK_SUFFIX_REGEX = Regex(
        """(?i)\s*(?:[\(\[\-•]?\s*(?:season\s*\d{1,2}|s\d{1,2}|zip\s*pack|complete\s*season|full\s*season)\s*[\)\]]?\s*)+$"""
    )
    private val SXE_ANY_REGEX = Regex("""(?i)\bS(\d{1,2})\s*[._-]?\s*E(\d{1,3})\b""")
    private val NXN_ANY_REGEX = Regex("""(?i)\b(\d{1,2})x(\d{1,3})\b""")

    fun isRomanized(str: String?): Boolean {
        if (str.isNullOrBlank()) return false
        return !NON_ROMANIZED_REGEX.containsMatchIn(str)
    }

    fun isGenericEpisodeTitle(episodeTitle: String?): Boolean {
        val trimmed = episodeTitle?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        return GENERIC_EPISODE_TITLE_REGEX.matches(trimmed)
    }

    /**
     * Auto-detects and strips unnecessary release websites, domains, Telegram handles,
     * group suffixes (e.g. `x264-HDHub4u.Ms`, `[Vegamovies]`), and optionally codec/rip tags.
     */
    fun stripUnnecessarySitesAndNoise(raw: String, stripReleaseTech: Boolean = false): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        // Strip trailing file extension if present
        text = text.replace(MEDIA_EXTENSION_REGEX, "")
        // Strip bracketed/parenthesized site tags, URLs, domains, Telegram handles BEFORE dot replacement
        text = text.replace(URL_REGEX, " ")
        text = text.replace(WWW_DOMAIN_REGEX, " ")
        text = text.replace(BRACKET_SITE_REGEX, " ")
        text = text.replace(TELEGRAM_HANDLE_REGEX, " ")
        text = text.replace(SITE_PREFIX_DOMAIN_REGEX, " ")
        text = text.replace(HIGH_CONFIDENCE_DOMAIN_REGEX, " ")

        // Replace filename dot/underscore separators (keeping decimals like 5.1 / 2.0 intact)
        text = text
            .replace(DOTTED_SEPARATOR_REGEX, " ")
            .replace('_', ' ')
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()

        // Remove known site names and trailing codec-group suffixes (e.g. "x264-HDHub4u Ms", "-RARBG")
        text = text.replace(CODEC_GROUP_SUFFIX_REGEX, " ")
        text = text.replace(KNOWN_SITE_TOKEN_REGEX, " ")
        // Remove standalone trailing "-GroupName" when not a resolution/quality/MovizNow/Season tag
        text = text.replace(
            Regex("""(?i)\s*-\s*(?!(?:2160p|1440p|1080p|720p|540p|480p|360p|240p|4k|8k|uhd|fhd|hd|sd|zip|mkv|moviznow|poster|image|part\s*\d+|season\s*\d+|episode\s*\d+)\b)[a-z0-9]{2,18}(?:\s+(?:ms|tv|in|com|net|org|nl|lol|vip|pro|cc|xyz))?$"""),
            ""
        )

        if (stripReleaseTech) {
            text = text.replace(RELEASE_TECH_TOKEN_REGEX, " ")
        }

        // Remove empty brackets left behind after stripping sites/tags
        text = text
            .replace(Regex("""\[\s*\]|\(\s*\)"""), " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('-', '•', '|')
            .trim()

        return text
    }

    fun resolvePlaybackQuality(linkName: String?, fallbackQuality: String? = null): String {
        val raw = stripUnnecessarySitesAndNoise(linkName?.trim().orEmpty(), stripReleaseTech = false)
        val isPlaceholder = raw.isEmpty() ||
            raw.equals("Standard", ignoreCase = true) ||
            raw.equals("Stream", ignoreCase = true) ||
            raw.equals("Direct Stream", ignoreCase = true) ||
            raw.equals("Direct Server", ignoreCase = true) ||
            raw.equals("Selected", ignoreCase = true) ||
            raw.equals("N/A", ignoreCase = true)
        if (!isPlaceholder) return raw
        val cleanFallback = stripUnnecessarySitesAndNoise(fallbackQuality?.trim().orEmpty(), stripReleaseTech = false)
        return cleanFallback
            .takeIf { it.isNotBlank() && !it.equals("N/A", ignoreCase = true) }
            .orEmpty()
    }

    fun extractSeasonEpisodePair(text: String): Pair<Int, Int>? {
        val sxe = SXE_ANY_REGEX.find(text)
        if (sxe != null) {
            val s = sxe.groupValues[1].toIntOrNull() ?: return null
            val e = sxe.groupValues[2].toIntOrNull() ?: return null
            return s to e
        }
        val nxn = NXN_ANY_REGEX.find(text)
        if (nxn != null) {
            val s = nxn.groupValues[1].toIntOrNull() ?: return null
            val e = nxn.groupValues[2].toIntOrNull() ?: return null
            return s to e
        }
        return null
    }

    fun cleanSeriesBaseTitle(rawSeriesTitle: String, qualityHint: String = ""): String {
        val noQuality = formatInAppDownloadTitle(rawSeriesTitle, qualityHint)
        val cleaned = stripUnnecessarySitesAndNoise(noQuality, stripReleaseTech = true)
            .replace(Regex("""(?i)\s*\bS\d{1,2}\s*[._-]?\s*E\d{1,3}\b.*$"""), "")
            .replace(Regex("""(?i)\s*\b\d{1,2}x\d{1,3}\b.*$"""), "")
            .replace(RESOLUTION_TOKEN_REGEX, " ")
            .replace(SEASON_PACK_SUFFIX_REGEX, "")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('-', '•')
            .trim()
        return cleaned.ifBlank { stripUnnecessarySitesAndNoise(noQuality) }
    }

    fun extractResolutionTag(text: String): String {
        val m = RESOLUTION_TOKEN_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty()
        return when (m.lowercase(Locale.ROOT)) {
            "4k", "uhd" -> "4K"
            "8k" -> "8K"
            "fhd" -> "1080p"
            else -> m
        }
    }

    fun extractCleanZipQuality(qualityLabel: String = "", rawFileName: String = "", fallbackQuality: String = ""): String {
        val cleanedLabel = stripUnnecessarySitesAndNoise(qualityLabel, stripReleaseTech = false)
            .replace(Regex("""(?i)\b(?:zip|pack|rar)\b"""), " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('-', '[', ']', '(', ')')
        val resolved = resolvePlaybackQuality(cleanedLabel, fallbackQuality)
        if (resolved.isNotBlank()) return resolved
        return extractResolutionTag(rawFileName)
    }

    fun formatZipEpisodeDisplayTitle(
        seriesTitle: String,
        seasonNumber: Int,
        episodeNumber: Int?,
        seasonEpisodeTag: String,
        catalogEpisodeTitle: String? = null,
        qualityLabel: String = "",
        rawFileName: String = ""
    ): String {
        val cleanQuality = extractCleanZipQuality(qualityLabel = qualityLabel, rawFileName = rawFileName)

        // Resolve clean series title from catalog/task title, or parse before SxxExx from filename
        var baseSeries = cleanSeriesBaseTitle(seriesTitle, qualityLabel)
        if (baseSeries.isBlank() && rawFileName.isNotBlank()) {
            val cleanedFile = stripUnnecessarySitesAndNoise(rawFileName, stripReleaseTech = true)
            val sxeMatch = SXE_ANY_REGEX.find(cleanedFile) ?: NXN_ANY_REGEX.find(cleanedFile)
            baseSeries = if (sxeMatch != null && sxeMatch.range.first > 0) {
                cleanedFile.substring(0, sxeMatch.range.first).trim()
            } else {
                cleanedFile.replace(RESOLUTION_TOKEN_REGEX, " ").trim()
            }
        }
        baseSeries = baseSeries
            .replace(SXE_ANY_REGEX, " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('-', '•')
            .ifBlank { "MovizNow Series" }

        val cleanEpTitle = catalogEpisodeTitle
            ?.trim()
            ?.takeIf { !isGenericEpisodeTitle(it) }
            ?.let { stripUnnecessarySitesAndNoise(it, stripReleaseTech = false) }
            ?.takeIf { !isGenericEpisodeTitle(it) }

        return if (episodeNumber != null && episodeNumber > 0) {
            formatSeriesEpisodePlaybackTitle(
                seriesTitle = baseSeries,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = cleanEpTitle,
                quality = cleanQuality
            )
        } else {
            val tag = seasonEpisodeTag.trim()
            buildString {
                append(baseSeries)
                if (tag.isNotBlank() && !baseSeries.contains(tag, ignoreCase = true)) {
                    append(" $tag")
                }
                if (cleanQuality.isNotBlank()) {
                    append(" - $cleanQuality")
                }
            }
        }
    }

    fun formatMoviePlaybackTitle(
        title: String,
        year: Int = 0,
        quality: String? = null
    ): String {
        val cleanTitle = stripUnnecessarySitesAndNoise(title).ifBlank { "MovizNow Video" }
        val cleanQuality = resolvePlaybackQuality(quality)
        return buildString {
            append(cleanTitle)
            if (year > 0) {
                append(" ($year)")
            }
            if (cleanQuality.isNotBlank()) {
                append(" - $cleanQuality")
            }
        }
    }

    fun formatSeriesEpisodePlaybackTitle(
        seriesTitle: String,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String? = null,
        quality: String? = null
    ): String {
        val cleanTitle = stripUnnecessarySitesAndNoise(seriesTitle).ifBlank { "MovizNow Series" }
        val sPad = seasonNumber.coerceAtLeast(0).toString().padStart(2, '0')
        val ePad = episodeNumber.coerceAtLeast(0).toString().padStart(2, '0')
        val cleanEpTitle = episodeTitle?.trim()
            ?.takeIf { !isGenericEpisodeTitle(it) }
            ?.let { stripUnnecessarySitesAndNoise(it) }
            ?.takeIf { !isGenericEpisodeTitle(it) }
        val cleanQuality = resolvePlaybackQuality(quality)
        return buildString {
            append("$cleanTitle S${sPad}E${ePad}")
            if (!cleanEpTitle.isNullOrBlank()) {
                append(" $cleanEpTitle")
            }
            if (cleanQuality.isNotBlank()) {
                append(" - $cleanQuality")
            }
        }
    }

    fun formatSeasonPackPlaybackTitle(
        seriesTitle: String,
        seasonNumber: Int,
        quality: String? = null
    ): String {
        val cleanTitle = stripUnnecessarySitesAndNoise(seriesTitle).ifBlank { "MovizNow Series" }
        val sPad = seasonNumber.coerceAtLeast(0).toString().padStart(2, '0')
        val cleanQuality = resolvePlaybackQuality(quality)
        return buildString {
            append("$cleanTitle S$sPad")
            if (cleanQuality.isNotBlank()) {
                append(" - $cleanQuality")
            }
        }
    }

    fun formatPlaybackTitle(
        content: ContentItem,
        link: StreamLink? = null,
        seasonNumber: Int? = null,
        episode: EpisodeItem? = null
    ): String {
        val quality = resolvePlaybackQuality(link?.name, content.quality)
        return if (content.type.equals("series", ignoreCase = true)) {
            when {
                episode != null && seasonNumber != null -> formatSeriesEpisodePlaybackTitle(
                    seriesTitle = content.title,
                    seasonNumber = seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    episodeTitle = episode.title,
                    quality = quality
                )
                seasonNumber != null -> formatSeasonPackPlaybackTitle(
                    seriesTitle = content.title,
                    seasonNumber = seasonNumber,
                    quality = quality
                )
                else -> formatMoviePlaybackTitle(
                    title = content.title,
                    year = content.year,
                    quality = quality
                )
            }
        } else {
            formatMoviePlaybackTitle(
                title = content.title,
                year = content.year,
                quality = quality
            )
        }
    }

    @Volatile
    var activeSupportNumber: String = "03416286423"

    private val TRAILING_MOVIZNOW_REGEX = Regex("""\s*-\s*MovizNow(?:\s+\S+)?$""", RegexOption.IGNORE_CASE)
    private val TRAILING_QUALITY_REGEX = Regex(
        """\s*-\s*(?:2160p|1440p|1080p|720p|480p|360p|240p|4k|uhd|fhd|hd|sd|web-dl|webrip|bluray|hdrip|camrip|hdts|pre-dvd)(?:\s+.*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun formatInAppDownloadTitle(rawTitle: String, qualitySubtitle: String = ""): String {
        var cleaned = rawTitle
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
        val extMatch = MEDIA_EXTENSION_REGEX.find(cleaned)
        if (extMatch != null) {
            cleaned = cleaned.substring(0, extMatch.range.first).trim()
        }
        cleaned = cleaned.replace(TRAILING_MOVIZNOW_REGEX, "").trim()
        cleaned = stripUnnecessarySitesAndNoise(cleaned, stripReleaseTech = false)
        val sub = stripUnnecessarySitesAndNoise(qualitySubtitle, stripReleaseTech = false).trim()
        if (sub.isNotBlank() && cleaned.endsWith(" - $sub", ignoreCase = true)) {
            cleaned = cleaned.substring(0, cleaned.length - (" - $sub").length).trim()
        } else {
            cleaned = cleaned.replace(TRAILING_QUALITY_REGEX, "").trim()
        }
        return cleaned.ifBlank { stripUnnecessarySitesAndNoise(rawTitle).ifBlank { rawTitle.trim() } }
    }

    fun formatInAppDownloadNotificationTitle(rawTitle: String, qualitySubtitle: String = ""): String {
        val cleanTitle = formatInAppDownloadTitle(rawTitle, qualitySubtitle)
        val cleanQuality = stripUnnecessarySitesAndNoise(qualitySubtitle, stripReleaseTech = false).trim()
        return if (
            cleanQuality.isNotBlank() &&
            !cleanTitle.endsWith(" - $cleanQuality", ignoreCase = true) &&
            !cleanTitle.endsWith(" ($cleanQuality)", ignoreCase = true)
        ) {
            "$cleanTitle - $cleanQuality"
        } else {
            cleanTitle
        }
    }

    fun formatContactNumber(rawNumber: String? = null): String {
        val candidate = rawNumber?.trim()?.takeIf { it.isNotBlank() }
            ?: activeSupportNumber.trim().takeIf { it.isNotBlank() }
            ?: "03416286423"
        var cleaned = candidate.replace(" ", "").replace("-", "")
        if (cleaned.startsWith("+92")) {
            cleaned = "0" + cleaned.substring(3)
        } else if (cleaned.startsWith("+")) {
            cleaned = cleaned.substring(1)
        } else if (cleaned.startsWith("92") && cleaned.length >= 11) {
            cleaned = "0" + cleaned.substring(2)
        } else if (!cleaned.startsWith("0") && cleaned.length == 10 && cleaned.all { it.isDigit() }) {
            cleaned = "0$cleaned"
        }
        return cleaned.ifBlank { "03416286423" }
    }

    fun buildDownloadFileName(
        displayTitle: String,
        streamUrl: String = "",
        linkName: String = "",
        forceMkvForVideo: Boolean = true,
        forceZip: Boolean = false,
        contactNumber: String? = null
    ): String {
        val rawNoTrailingDuplicate = displayTitle.trim().replace(Regex("""_\(\d+\)(?=\.[^.]+$)"""), "")
        val baseExtMatch = MEDIA_EXTENSION_REGEX.find(rawNoTrailingDuplicate)
        val preExtText = if (baseExtMatch != null) {
            rawNoTrailingDuplicate.substring(0, baseExtMatch.range.first).trim().trim('.')
        } else {
            rawNoTrailingDuplicate
        }

        val withoutMoviz = preExtText.replace(TRAILING_MOVIZNOW_REGEX, "").trim()
        val siteStrippedBase = stripUnnecessarySitesAndNoise(withoutMoviz, stripReleaseTech = false)
            .replace(ILLEGAL_FILENAME_CHARS_REGEX, " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('.')
            .ifBlank { "MovizNow_Video" }

        val cleanQuality = resolvePlaybackQuality(linkName)
        val baseWithQuality = if (
            cleanQuality.isNotBlank() &&
            !siteStrippedBase.endsWith(" - $cleanQuality", ignoreCase = true) &&
            !TRAILING_QUALITY_REGEX.containsMatchIn(siteStrippedBase)
        ) {
            "$siteStrippedBase - $cleanQuality"
        } else {
            siteStrippedBase
        }

        val resolvedContact = formatContactNumber(contactNumber)
        val brandingSuffix = " - MovizNow $resolvedContact"
        val brandedBase = if (
            baseWithQuality.endsWith(brandingSuffix, ignoreCase = true) ||
            baseWithQuality.contains(" - MovizNow ", ignoreCase = true)
        ) {
            baseWithQuality
        } else {
            "$baseWithQuality$brandingSuffix"
        }

        val baseExt = baseExtMatch?.groupValues?.getOrNull(1)?.lowercase()
        if (baseExt != null) {
            val finalBaseExt = when {
                forceZip && baseExt != "rar" -> "zip"
                forceMkvForVideo && baseExt == "mp4" -> "mkv"
                else -> baseExt
            }
            return "$brandedBase.$finalBaseExt"
        }

        val urlPath = streamUrl.substringBefore('?').substringBefore('#')
        val urlExt = MEDIA_EXTENSION_REGEX.find(urlPath)?.groupValues?.getOrNull(1)?.lowercase()
        val ext = when {
            urlExt == "zip" || urlExt == "rar" -> urlExt
            forceZip || linkName.contains("zip", ignoreCase = true) -> "zip"
            linkName.contains("rar", ignoreCase = true) -> "rar"
            !urlExt.isNullOrBlank() && (!forceMkvForVideo || urlExt != "mp4") -> urlExt
            else -> "mkv"
        }
        return "$brandedBase.$ext"
    }

    fun isImageExtension(fileNameOrUrl: String): Boolean {
        val clean = fileNameOrUrl.substringBefore('?').substringBefore('#').trim()
        return IMAGE_EXTENSION_REGEX.containsMatchIn(clean)
    }

    fun buildImageDownloadFileName(
        displayTitle: String,
        imageUrl: String = "",
        isPoster: Boolean = true,
        imageIndex: Int = 0
    ): String {
        val sanitizedTitle = displayTitle
            .replace(ILLEGAL_FILENAME_CHARS_REGEX, " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
            .trim('.')
            .ifBlank { "MovizNow" }

        val urlPath = imageUrl.substringBefore('?').substringBefore('#')
        val urlExt = IMAGE_EXTENSION_REGEX.find(urlPath)?.groupValues?.getOrNull(1)?.lowercase()
        val ext = when (urlExt) {
            "png" -> "png"
            "webp" -> "webp"
            else -> "jpg"
        }

        val label = when {
            isPoster -> "Poster"
            imageIndex > 1 -> "Image $imageIndex"
            else -> "Image"
        }
        return "$sanitizedTitle - $label.$ext"
    }

    fun resolveDownloadMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "ts" -> "video/mp2t"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "video/x-matroska"
        }
    }

    fun formatContentTitle(content: ContentItem): String {
        val hasDistinctSecond = content.secondTitle.isNotBlank() &&
                !content.secondTitle.equals(content.title, ignoreCase = true) &&
                isRomanized(content.secondTitle)
        val baseTitle = if (hasDistinctSecond) "${content.title} (${content.secondTitle})" else content.title

        if (content.type.equals("movie", ignoreCase = true)) {
            return baseTitle
        }

        val seasons = content.seasons
        if (seasons.isEmpty()) return baseTitle

        return if (seasons.size == 1) {
            val season = seasons[0]
            val episodes = season.episodes
            val lastEp = if (episodes.isNotEmpty()) episodes.maxOfOrNull { it.episodeNumber } ?: 0 else 0
            if (lastEp > 0) {
                "$baseTitle (Season ${season.seasonNumber} Episode $lastEp)"
            } else {
                "$baseTitle (Season ${season.seasonNumber})"
            }
        } else if (seasons.size == 2) {
            val nums = seasons.map { it.seasonNumber }.sorted()
            "$baseTitle (Season ${nums.joinToString(",")})"
        } else {
            val nums = seasons.map { it.seasonNumber }.sorted()
            "$baseTitle (Season ${nums.first()}-${nums.last()})"
        }
    }

    fun formatReleaseDate(dateString: String?): String {
        if (dateString.isNullOrBlank()) return ""
        val clean = dateString.trim().split("T")[0]
        val parts = clean.split("-", "/", ".")
        if (parts.size == 3) {
            if (parts[0].length == 4) {
                val year = parts[0]
                val month = parts[1].padStart(2, '0')
                val day = parts[2].padStart(2, '0')
                return "$day-$month-$year"
            } else if (parts[2].length == 4) {
                val p1 = parts[0].padStart(2, '0')
                val p2 = parts[1].padStart(2, '0')
                val year = parts[2]
                return "$p1-$p2-$year"
            }
        }
        return dateString
    }

    fun isFutureAirDate(dateString: String?): Boolean {
        if (dateString.isNullOrBlank()) return false
        val clean = dateString.trim().split("T")[0]
        val formats = listOf("yyyy-MM-dd", "dd-MM-yyyy", "yyyy/MM/dd", "dd/MM/yyyy")
        for (fmt in formats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US)
                sdf.timeZone = TimeZone.getDefault()
                val parsed = sdf.parse(clean)
                if (parsed != null) {
                    val endOfDay = Date(parsed.time + 86400000L - 1L)
                    return endOfDay.after(Date())
                }
            } catch (_: Exception) {}
        }
        return false
    }

    fun formatRuntime(runtime: String?): String {
        if (runtime.isNullOrBlank()) return ""
        val trimmed = runtime.trim()

        val colonMatch = Regex("""^(\d{1,2}):(\d{2})$""").find(trimmed)
        if (colonMatch != null) {
            val hours = colonMatch.groupValues[1].toIntOrNull() ?: 0
            val minutes = colonMatch.groupValues[2].toIntOrNull() ?: 0
            return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
        }

        var totalMinutes = 0
        val isEpisode = trimmed.contains("/episode", ignoreCase = true)

        val hMatch = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE).find(trimmed)
        val mMatch = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE).find(trimmed)

        if (hMatch != null || mMatch != null) {
            if (hMatch != null) totalMinutes += (hMatch.groupValues[1].toIntOrNull() ?: 0) * 60
            if (mMatch != null) totalMinutes += mMatch.groupValues[1].toIntOrNull() ?: 0
        } else {
            val numMatch = Regex("""^(\d+)$""").find(trimmed)
            if (numMatch != null) {
                totalMinutes = numMatch.groupValues[1].toIntOrNull() ?: 0
            }
        }

        if (totalMinutes > 0) {
            val h = totalMinutes / 60
            val m = totalMinutes % 60
            val res = if (h > 0) "${h}h ${m}m" else "${m}m"
            return if (isEpisode) "$res/episode" else res
        }

        return runtime
    }

    fun formatDateToMonDDYYYY(dateString: String?): String {
        if (dateString.isNullOrBlank()) return ""
        val clean = dateString.trim().split("T")[0]
        val formats = listOf("yyyy-MM-dd", "dd-MM-yyyy", "yyyy/MM/dd")
        val outSdf = SimpleDateFormat("MMM dd, yyyy", Locale.US)
        for (fmt in formats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US)
                val d = sdf.parse(clean)
                if (d != null) return outSdf.format(d)
            } catch (_: Exception) {}
        }
        return dateString
    }

    fun getOttBadgeConfig(platform: String?): OttBadgeConfig? {
        if (platform.isNullOrBlank()) return null
        val p = platform.trim().lowercase()

        return when {
            p.contains("netflix") -> OttBadgeConfig("Netflix", "netflix", 0xFFE50914, 0xFFFFFFFF)
            p.contains("amazon") || p.contains("prime") -> OttBadgeConfig("Prime Video", "prime", 0xFF00A8E1, 0xFFFFFFFF)
            p.contains("disney") -> OttBadgeConfig("Disney+", "disney", 0xFF113CCF, 0xFFFFFFFF)
            p.contains("apple") -> OttBadgeConfig("Apple TV+", "apple", 0xFF18181B, 0xFFFFFFFF)
            p.contains("hbo") || p.contains("max") -> OttBadgeConfig("HBO Max", "hbo", 0xFF6814D4, 0xFFFFFFFF)
            p.contains("hulu") -> OttBadgeConfig("Hulu", "hulu", 0xFF1CE783, 0xFF000000)
            p.contains("paramount") -> OttBadgeConfig("Paramount+", "paramount", 0xFF0064FF, 0xFFFFFFFF)
            p.contains("peacock") -> OttBadgeConfig("Peacock", "peacock", 0xFF00C2CB, 0xFF000000)
            p.contains("jiocinema") || p.contains("jio") -> OttBadgeConfig("JioCinema", "jiocinema", 0xFFDB2777, 0xFFFFFFFF)
            p.contains("globo") -> OttBadgeConfig("TV Globo", "globo", 0xFF1D71B8, 0xFFFFFFFF)
            p.contains("natgeo") || p.contains("national geographic") -> OttBadgeConfig("National Geographic", "natgeo", 0xFF141414, 0xFFFFCC00)
            p.contains("skyshowtime") || p.contains("skyshow") -> OttBadgeConfig("SkyShowtime", "skyshowtime", 0xFF003B95, 0xFFFFFFFF)
            p.contains("gmm") -> OttBadgeConfig("GMM 25", "gmm25", 0xFF00529C, 0xFFFFFFFF)
            p.contains("one31") || p.contains("one 31") -> OttBadgeConfig("one 31", "one31", 0xFFD3122A, 0xFFFFFFFF)
            p.contains("starz") -> OttBadgeConfig("STARZ", "starz", 0xFF000000, 0xFFFFFFFF)
            p.contains("vod") || p.contains("rental") -> OttBadgeConfig("VOD Rental", "vodrental", 0xFFD97706, 0xFFFFFFFF)
            p.contains("freeform") -> OttBadgeConfig("Freeform", "freeform", 0xFF00A8B5, 0xFFFFFFFF)
            p.contains("zee5") || p.contains("zee") -> OttBadgeConfig("ZEE5", "zee5", 0xFFFFFFFF, 0xFF000000)
            p.contains("kableone") || p.contains("kable one") -> OttBadgeConfig("KableOne", "kableone", 0xFF581C87, 0xFFFFFFFF)
            p.contains("sbs") -> OttBadgeConfig("SBS", "sbs", 0xFF004799, 0xFFFFFFFF)
            p.contains("bloodstream") -> OttBadgeConfig("Bloodstream", "bloodstream", 0xFF450A0A, 0xFFFEE2E2)
            p.contains("wavve") -> OttBadgeConfig("Wavve", "wavve", 0xFF0051FF, 0xFFFFFFFF)
            p.contains("kocowa") -> OttBadgeConfig("Kocowa", "kocowa", 0xFF5D3BFF, 0xFFFFFFFF)
            p.contains("philo") -> OttBadgeConfig("Philo", "philo", 0xFF00D09C, 0xFFFFFFFF)
            p.contains("xumo") -> OttBadgeConfig("Xumo Play", "xumoplay", 0xFFFFD800, 0xFF000000)
            p.contains("fandango") || p.contains("vudu") -> OttBadgeConfig("Fandango at Home", "fandangoathome", 0xFF0073E6, 0xFFFFFFFF)
            p.contains("nippon") -> OttBadgeConfig("Nippon TV", "nippontv", 0xFFE60012, 0xFFFFFFFF)
            p.contains("hoopla") -> OttBadgeConfig("Hoopla", "hoopla", 0xFF0082C8, 0xFFFFFFFF)
            p.contains("fuji") -> OttBadgeConfig("Fuji TV", "fujitv", 0xFFE60012, 0xFFFFFFFF)
            p.contains("bbc") -> OttBadgeConfig(if (p.contains("one")) "BBC One" else "BBC", "bbcone", 0xFFBB1919, 0xFFFFFFFF)
            p.contains("tvn") -> OttBadgeConfig("tvN", "tvn", 0xFFFF0033, 0xFFFFFFFF)
            p.contains("angel") -> OttBadgeConfig("Angel Studios", "angelstudios", 0xFF064E3B, 0xFFFDE68A)
            p.contains("plex") -> OttBadgeConfig("Plex", "plex", 0xFFE5A00D, 0xFF000000)
            p.contains("player") -> OttBadgeConfig("PLAYER", "player", 0xFFFF5500, 0xFFFFFFFF)
            p.contains("spectrum") -> OttBadgeConfig("Spectrum", "spectrum", 0xFF0066CC, 0xFFFFFFFF)
            p.contains("hungama") -> OttBadgeConfig("Hungama", "hungama", 0xFFE91E63, 0xFFFFFFFF)
            p.contains("gunma") -> OttBadgeConfig("Gunma TV", "gunmatv", 0xFF008080, 0xFFFFFFFF)
            p.contains("color") -> OttBadgeConfig("COLORS TV", "colors", 0xFF8E24AA, 0xFFFFFFFF)
            p.contains("fox") -> OttBadgeConfig("FOX", "fox", 0xFF09090B, 0xFFFFFFFF)
            p.contains("kbs") -> OttBadgeConfig(if (p.contains("2")) "KBS2" else "KBS", "kbs2", 0xFF003B7A, 0xFFFFFFFF)
            p.contains("mbc") -> OttBadgeConfig("MBC", "mbc", 0xFF0055A5, 0xFFFFFFFF)
            p.contains("kutingg") -> OttBadgeConfig("Kutingg", "kutingg", 0xFFFF5722, 0xFFFFFFFF)
            p.contains("youku") -> OttBadgeConfig("Youku", "youku", 0xFF0084FF, 0xFFFFFFFF)
            p.contains("hoichoi") -> OttBadgeConfig("Hoichoi", "hoichoi", 0xFFE31E24, 0xFFFFFFFF)
            p.contains("sun nxt") || p.contains("sunnxt") -> OttBadgeConfig("Sun NXT", "sunnxt", 0xFFE41B23, 0xFFFFFFFF)
            p.contains("google play") || p.contains("google tv") || p.contains("play movies") -> OttBadgeConfig("Google Play Movies", "googleplay", 0xFF4285F4, 0xFFFFFFFF)
            p.contains("shemaroo") -> OttBadgeConfig("ShemarooMe", "shemaroome", 0xFFEC1C24, 0xFFFFFFFF)
            p.contains("fubo") -> OttBadgeConfig("fuboTV", "fubo", 0xFFFF4E00, 0xFFFFFFFF)
            p.contains("brew") -> OttBadgeConfig("Brew", "brew", 0xFF78350F, 0xFFFEF3C7)
            p.contains("tubi") -> OttBadgeConfig("Tubi TV", "tubi", 0xFFFA2E00, 0xFFFFFFFF)
            p.contains("tencent") -> OttBadgeConfig("Tencent Video", "tencent", 0xFF0072FF, 0xFFFFFFFF)
            p.contains("watcha") -> OttBadgeConfig("Watcha", "watcha", 0xFFFF0558, 0xFFFFFFFF)
            p.contains("tokyo mx") || p.contains("tokyomx") -> OttBadgeConfig("Tokyo MX", "tokyomx", 0xFF00A1E9, 0xFFFFFFFF)
            p.contains("youtube") -> OttBadgeConfig(if (p.contains("free")) "YouTube Free" else "YouTube", "youtube", 0xFFFF0000, 0xFFFFFFFF)
            p.contains("aha") -> OttBadgeConfig("aha", "aha", 0xFFFF5000, 0xFFFFFFFF)
            p.contains("epix") || p.contains("mgm") -> OttBadgeConfig("EPIX", "epix", 0xFF09090B, 0xFFFBBF24)
            p.contains("sonyliv") || p.contains("sony") -> OttBadgeConfig("SonyLIV", "sonyliv", 0xFFD97706, 0xFFFFFFFF)
            p.contains("hotstar") -> OttBadgeConfig("Hotstar", "hotstar", 0xFF0C2044, 0xFFFBBF24)
            p.contains("crunchyroll") -> OttBadgeConfig("Crunchyroll", "crunchyroll", 0xFFF97316, 0xFFFFFFFF)
            p.contains("viki") || p.contains("rakuten") -> OttBadgeConfig("Rakuten Viki", "viki", 0xFF0D9488, 0xFFFFFFFF)
            p.contains("lionsgate") -> OttBadgeConfig("Lionsgate Play", "lionsgate", 0xFFCA8A04, 0xFFFFFFFF)
            else -> OttBadgeConfig(platform.trim(), p, 0xFF27272A, 0xFFFFFFFF)
        }
    }
}
