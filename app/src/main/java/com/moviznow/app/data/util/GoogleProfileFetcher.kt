package com.moviznow.app.data.util

import android.accounts.Account
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GoogleExtraProfile(
    val displayName: String? = null,
    val photoUrl: String? = null,
    val dateOfBirth: String? = null,
    val gender: String? = null
)

object GoogleProfileFetcher {
    private const val TAG = "GoogleProfileFetcher"

    private const val SCOPE_PROFILE = "https://www.googleapis.com/auth/userinfo.profile"
    private const val SCOPE_BIRTHDAY = "https://www.googleapis.com/auth/user.birthday.read"
    private const val SCOPE_GENDER = "https://www.googleapis.com/auth/user.gender.read"

    private val PEOPLE_SCOPES: List<Scope> = listOf(
        Scope(SCOPE_PROFILE),
        Scope(SCOPE_BIRTHDAY),
        Scope(SCOPE_GENDER)
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun buildAuthorizationRequest(accountEmail: String?): AuthorizationRequest {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(PEOPLE_SCOPES)
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail.trim(), "com.google"))
        }
        return builder.build()
    }

    /**
     * Upgrades Google's default tiny =s96-c avatar thumbnail URL to a sharper =s400-c image.
     */
    fun upgradeGooglePhotoUrl(rawUrl: String?): String {
        val clean = rawUrl?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        return clean.replace(Regex("=s\\d+-c$"), "=s400-c")
    }

    /**
     * Fetches Profile Photo, Date of Birth, Gender, and Display Name from Google People API
     * using an OAuth 2.0 access token granted by Identity.getAuthorizationClient().
     */
    suspend fun fetchPeopleProfile(accessToken: String): GoogleExtraProfile? = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) return@withContext null
        try {
            val request = Request.Builder()
                .url("https://people.googleapis.com/v1/people/me?personFields=birthdays,genders,photos,names")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w(TAG, "Google People API returned HTTP ${response.code}: $bodyStr")
                    return@withContext null
                }
                if (bodyStr.isBlank()) return@withContext null

                val root = JSONObject(bodyStr)
                val photoUrl = extractBestPhotoUrl(root)
                val dateOfBirth = extractBestBirthday(root)
                val gender = extractBestGender(root)
                val displayName = extractBestName(root)

                GoogleExtraProfile(
                    displayName = displayName,
                    photoUrl = photoUrl,
                    dateOfBirth = dateOfBirth,
                    gender = gender
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch Google People profile: ${e.message}", e)
            null
        }
    }

    private fun extractBestPhotoUrl(root: JSONObject): String? {
        val photos = root.optJSONArray("photos") ?: return null
        var fallbackUrl: String? = null
        for (i in 0 until photos.length()) {
            val item = photos.optJSONObject(i) ?: continue
            val url = item.optString("url", "").trim()
            if (url.isEmpty()) continue
            val isDefaultAvatar = item.optBoolean("default", false)
            val isPrimary = item.optJSONObject("metadata")?.optBoolean("primary", false) == true
            if (isPrimary && !isDefaultAvatar) {
                return upgradeGooglePhotoUrl(url)
            }
            if (fallbackUrl == null || (!isDefaultAvatar && fallbackUrl.isNotEmpty())) {
                fallbackUrl = upgradeGooglePhotoUrl(url)
            }
        }
        return fallbackUrl
    }

    private fun extractBestBirthday(root: JSONObject): String? {
        val birthdays = root.optJSONArray("birthdays") ?: return null
        var bestWithYear: String? = null
        var bestWithoutYear: String? = null

        for (i in 0 until birthdays.length()) {
            val item = birthdays.optJSONObject(i) ?: continue
            val dateObj = item.optJSONObject("date") ?: continue
            val year = dateObj.optInt("year", 0)
            val month = dateObj.optInt("month", 0)
            val day = dateObj.optInt("day", 0)
            if (month !in 1..12 || day !in 1..31) continue

            val metadata = item.optJSONObject("metadata")
            val isPrimary = metadata?.optBoolean("primary", false) == true
            val sourceType = metadata?.optJSONObject("source")?.optString("type", "") ?: ""

            if (year > 1900) {
                val formatted = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
                if (isPrimary || sourceType.equals("ACCOUNT", ignoreCase = true)) {
                    return formatted
                }
                if (bestWithYear == null) bestWithYear = formatted
            } else {
                val formattedNoYear = String.format(Locale.US, "%02d-%02d", month, day)
                if (bestWithoutYear == null) bestWithoutYear = formattedNoYear
            }
        }
        return bestWithYear ?: bestWithoutYear
    }

    private fun extractBestGender(root: JSONObject): String? {
        val genders = root.optJSONArray("genders") ?: return null
        var fallback: String? = null
        for (i in 0 until genders.length()) {
            val item = genders.optJSONObject(i) ?: continue
            val raw = item.optString("formattedValue", "").trim()
                .ifEmpty { item.optString("value", "").trim() }
            if (raw.isEmpty()) continue
            val normalized = normalizeGenderLabel(raw)
            val isPrimary = item.optJSONObject("metadata")?.optBoolean("primary", false) == true
            if (isPrimary) return normalized
            if (fallback == null) fallback = normalized
        }
        return fallback
    }

    private fun extractBestName(root: JSONObject): String? {
        val names = root.optJSONArray("names") ?: return null
        var fallback: String? = null
        for (i in 0 until names.length()) {
            val item = names.optJSONObject(i) ?: continue
            val name = item.optString("displayName", "").trim()
            if (name.isEmpty()) continue
            val isPrimary = item.optJSONObject("metadata")?.optBoolean("primary", false) == true
            if (isPrimary) return name
            if (fallback == null) fallback = name
        }
        return fallback
    }

    private fun normalizeGenderLabel(raw: String): String {
        return when (raw.lowercase(Locale.ROOT).trim()) {
            "male" -> "Male"
            "female" -> "Female"
            "unspecified", "prefer not to say" -> "Prefer not to say"
            else -> raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }
}
