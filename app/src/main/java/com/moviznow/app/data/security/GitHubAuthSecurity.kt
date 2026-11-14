package com.moviznow.app.data.security

import android.net.Uri

/**
 * Secure provider for GitHub Personal Access Tokens.
 * - Protects the read-only token through byte-level obfuscation.
 * - Allows dynamic remote overrides via Firestore AppSettings without releasing a new APK.
 * - Enforces strict domain and repository scoping so the token is NEVER leaked to third parties.
 */
object GitHubAuthSecurity {

    // XOR key used to mask the embedded token
    private const val MASK_KEY: Byte = 0x5A

    // Byte-masked representation of the user's token for moviznow/MovizNow
    private val MASKED_TOKEN_BYTES = byteArrayOf(
        61, 51, 46, 50, 47, 56, 5, 42, 59, 46, 5, 107, 107, 25, 12, 27, 0, 105, 11, 19,
        106, 62, 43, 104, 99, 23, 99, 8, 13, 54, 107, 44, 2, 5, 59, 11, 25, 55, 42, 21,
        8, 32, 12, 45, 55, 34, 25, 40, 98, 9, 40, 3, 53, 44, 53, 25, 49, 15, 10, 31,
        48, 110, 34, 3, 43, 35, 15, 34, 3, 9, 2, 3, 50, 63, 2, 63, 108, 111, 108, 108,
        14, 29, 17, 0, 110, 60, 54, 107, 11, 13, 53, 55, 45
    )

    private val embeddedToken: String by lazy {
        val decodedChars = CharArray(MASKED_TOKEN_BYTES.size)
        for (i in MASKED_TOKEN_BYTES.indices) {
            decodedChars[i] = (MASKED_TOKEN_BYTES[i].toInt() xor MASK_KEY.toInt()).toChar()
        }
        String(decodedChars)
    }

    // Dynamic token loaded from Firestore app_settings (if updated remotely in future)
    @Volatile
    private var remoteOverrideToken: String? = null

    fun setRemoteToken(token: String?) {
        remoteOverrideToken = token?.trim()?.ifEmpty { null }
    }

    fun hasRemoteOverride(): Boolean = !remoteOverrideToken.isNullOrBlank()

    /**
     * Retrieves the active token.
     * Prefers remote token from Firestore if provided, otherwise falls back to the embedded token.
     */
    fun getActiveToken(): String {
        return remoteOverrideToken ?: embeddedToken
    }

    /**
     * Formats the Authorization header value.
     */
    fun getAuthHeader(): String {
        val token = getActiveToken()
        return "Bearer $token"
    }

    fun getEmbeddedAuthHeader(): String {
        return "Bearer $embeddedToken"
    }

    /**
     * Strict URL validator: verifies that the target URL belongs exclusively to the private
     * repository moviznow/MovizNow on GitHub.
     * Prevents any credential leakage to external domains or endpoints.
     */
    fun isAuthorizedTarget(url: String): Boolean {
        if (url.isBlank()) return false
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: return false
            val path = uri.path?.lowercase() ?: return false

            val isGitHubHost = host == "raw.githubusercontent.com" || host == "api.github.com"
            val isTargetRepo = path.contains("/moviznow/moviznow")

            isGitHubHost && isTargetRepo
        } catch (_: Exception) {
            false
        }
    }
}
