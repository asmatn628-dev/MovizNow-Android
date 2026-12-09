package com.moviznow.app.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.moviznow.app.data.extractor.HubcloudExtractor

/**
 * Launches external URLs directly in their target Android apps (WhatsApp, Telegram,
 * YouTube, Google Play Store, etc.) instead of falling through to Chrome, and attempts
 * API 30+ non-browser native resolution before falling back to browser.
 */
object ExternalAppLauncher {

    private val WHATSAPP_PACKAGES = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b"
    )

    private val TELEGRAM_PACKAGES = listOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "org.telegram.plus"
    )

    private val YOUTUBE_PACKAGES = listOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music"
    )

    fun openUrl(
        context: Context,
        rawUrl: String,
        onInAppMovizNowRoute: ((DeepLinkDestination) -> Unit)? = null
    ): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return false

        if (onInAppMovizNowRoute != null) {
            val dest = DeepLinkManager.parseLink(trimmed)
            if (dest != DeepLinkDestination.None && dest !is DeepLinkDestination.ExternalUrl) {
                onInAppMovizNowRoute(dest)
                return true
            }
        }

        val lower = trimmed.lowercase()

        return when {
            lower.startsWith("tg:") ||
                lower.contains("://t.me") ||
                lower.contains("://telegram.me") ||
                lower.contains("://telegram.dog") -> openTelegram(context, trimmed)

            lower.startsWith("whatsapp:") ||
                lower.contains("wa.me/") ||
                lower.contains("api.whatsapp.com/") ||
                lower.contains("whatsapp.com/channel/") ||
                lower.contains("chat.whatsapp.com/") -> openWhatsAppUri(context, Uri.parse(trimmed))

            lower.startsWith("vnd.youtube:") ||
                lower.contains("youtube.com/") ||
                lower.contains("youtu.be/") -> openYouTube(context, trimmed)

            lower.startsWith("market:") ||
                lower.contains("play.google.com/store") -> {
                val parsed = Uri.parse(trimmed)
                val pkgId = parsed.getQueryParameter("id")?.trim().orEmpty()
                openPlayStore(context, pkgId.ifBlank { "com.moviznow.app" }, trimmed)
            }

            else -> launchWithNativePreference(context, Uri.parse(trimmed))
        }
    }

    fun openWhatsApp(context: Context, phone: String, message: String = ""): Boolean {
        val cleanPhone = phone.replace(Regex("[^0-9]"), "")
        if (cleanPhone.isBlank()) return false
        val normalizedPhone = when {
            cleanPhone.startsWith("0") -> "92" + cleanPhone.substring(1)
            !cleanPhone.startsWith("92") && cleanPhone.length == 10 -> "92$cleanPhone"
            else -> cleanPhone
        }
        val uriStr = if (message.isNotBlank()) {
            "https://wa.me/$normalizedPhone?text=${Uri.encode(message)}"
        } else {
            "https://wa.me/$normalizedPhone"
        }
        if (openWhatsAppUri(context, Uri.parse(uriStr))) return true
        val apiUri = Uri.parse(
            if (message.isNotBlank()) {
                "https://api.whatsapp.com/send?phone=$normalizedPhone&text=${Uri.encode(message)}"
            } else {
                "https://api.whatsapp.com/send?phone=$normalizedPhone"
            }
        )
        return openWhatsAppUri(context, apiUri)
    }

    fun openWhatsAppUri(context: Context, uri: Uri): Boolean {
        if (tryPackages(context, uri, WHATSAPP_PACKAGES)) return true
        return launchWithNativePreference(context, uri)
    }

    fun openTelegram(context: Context, rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return false
        val primaryUri = Uri.parse(trimmed)
        if (tryPackages(context, primaryUri, TELEGRAM_PACKAGES)) return true

        val httpsFallback = HubcloudExtractor.toHttpsTelegramUrl(trimmed)
        if (!httpsFallback.isNullOrBlank() && httpsFallback != trimmed) {
            val fallbackUri = Uri.parse(httpsFallback)
            if (tryPackages(context, fallbackUri, TELEGRAM_PACKAGES)) return true
            if (launchWithNativePreference(context, fallbackUri)) return true
        }
        return launchWithNativePreference(context, primaryUri)
    }

    fun openYouTube(context: Context, rawUrlOrVideoId: String): Boolean {
        val trimmed = rawUrlOrVideoId.trim()
        if (trimmed.isBlank()) return false

        val videoId = if (!trimmed.contains("://") && !trimmed.startsWith("vnd.youtube:")) {
            trimmed
        } else {
            extractYouTubeId(trimmed)
        }

        if (!videoId.isNullOrBlank()) {
            val vndUri = Uri.parse("vnd.youtube:$videoId")
            if (tryPackages(context, vndUri, YOUTUBE_PACKAGES)) return true
            if (launchStandard(context, vndUri)) return true
        }

        val webUri = if (trimmed.contains("://")) {
            Uri.parse(trimmed)
        } else {
            Uri.parse("https://www.youtube.com/watch?v=$trimmed")
        }
        if (tryPackages(context, webUri, YOUTUBE_PACKAGES)) return true
        return launchWithNativePreference(context, webUri)
    }

    fun openPlayStore(
        context: Context,
        packageId: String = "com.moviznow.app",
        fallbackUrl: String? = null
    ): Boolean {
        val cleanPkg = packageId.trim().ifBlank { "com.moviznow.app" }
        val marketUri = Uri.parse("market://details?id=$cleanPkg")
        if (tryPackages(context, marketUri, listOf("com.android.vending"))) return true
        if (launchStandard(context, marketUri)) return true

        val httpsUrl = fallbackUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: "https://play.google.com/store/apps/details?id=$cleanPkg"
        val httpsUri = Uri.parse(httpsUrl)
        if (tryPackages(context, httpsUri, listOf("com.android.vending"))) return true
        return launchStandard(context, httpsUri)
    }

    private fun extractYouTubeId(url: String): String? {
        if (url.startsWith("vnd.youtube:")) {
            return url.removePrefix("vnd.youtube:").substringBefore("?").substringBefore("&").trim().ifBlank { null }
        }
        val patterns = listOf(
            Regex("(?:youtube\\.com/watch\\?v=|youtu\\.be/|youtube\\.com/embed/|youtube\\.com/shorts/)([a-zA-Z0-9_-]{11})")
        )
        for (p in patterns) {
            val m = p.find(url)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    private fun tryPackages(context: Context, uri: Uri, packages: List<String>): Boolean {
        for (pkg in packages) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchStandard(context, intent)) return true
        }
        return false
    }

    private fun launchWithNativePreference(context: Context, uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val nonBrowserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
                }
                context.startActivity(nonBrowserIntent)
                return true
            } catch (_: ActivityNotFoundException) {
                // No non-browser app installed for this URI; fall through to standard chooser/browser
            } catch (_: Exception) {
            }
        }
        return launchStandard(context, uri)
    }

    private fun launchStandard(context: Context, uri: Uri): Boolean {
        return launchStandard(
            context,
            Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private fun launchStandard(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
