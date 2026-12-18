package com.moviznow.app.util

import com.moviznow.app.BuildConfig

/**
 * Central domain resolver for MovizNow endpoints, links, and share URLs.
 * Reads host values from BuildConfig so test.moviznow.com is excluded from production APK/AAB builds.
 */
object MovizNowDomains {

    val isTestVersion: Boolean
        get() = BuildConfig.IS_TEST_BUILD ||
            BuildConfig.DEBUG ||
            !BuildConfig.APPLICATION_ID.equals("com.moviznow.app", ignoreCase = true) ||
            BuildConfig.VERSION_NAME.contains("test", ignoreCase = true) ||
            BuildConfig.VERSION_NAME.contains("debug", ignoreCase = true) ||
            BuildConfig.VERSION_NAME.contains("dev", ignoreCase = true)

    val host: String
        get() = BuildConfig.MOVIZNOW_HOST

    val displayHost: String
        get() = BuildConfig.MOVIZNOW_DISPLAY_HOST

    val baseUrl: String
        get() = "https://$host"

    val displayBaseUrl: String
        get() = "https://$displayHost"

    fun apiUrl(path: String): String {
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return "$baseUrl$normalizedPath"
    }

    fun normalizeReviewWebUrl(url: String): String {
        val escapedHost = Regex.escape(host)
        return url.replace(
            Regex("https?://(?:(?:www\\.)?moviznow\\.com|$escapedHost)", RegexOption.IGNORE_CASE),
            baseUrl
        )
    }
}
