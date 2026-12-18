package com.moviznow.app.data.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Service to notify the MovizNow backend when a user signs in.
 * Triggers the welcome/security login alert email via https://moviznow.com/api/email/send-welcome
 */
class EmailNotificationService(private val context: Context) {

    companion object {
        private const val TAG = "EmailNotificationService"
        private val SEND_WELCOME_URL: String
            get() = com.moviznow.app.util.MovizNowDomains.apiUrl("/api/email/send-welcome")

        // In-memory deduplication: track recent email sends within 15 minutes to avoid spamming
        private val recentDispatches = ConcurrentHashMap<String, Long>()
        private const val DISPATCH_COOLDOWN_MS = 15 * 60 * 1000L

        @Volatile
        private var instance: EmailNotificationService? = null

        fun getInstance(context: Context): EmailNotificationService {
            return instance ?: synchronized(this) {
                instance ?: EmailNotificationService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * Dispatches login / welcome email for a user.
     * @param email User's email address (e.g. Gmail).
     * @param displayName User's display name.
     */
    suspend fun sendLoginWelcomeEmail(
        email: String?,
        displayName: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanEmail = email?.trim()?.lowercase().orEmpty()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@") || cleanEmail.endsWith("@moviznow.com")) {
            Log.d(TAG, "Skipping login email for invalid or internal address: $cleanEmail")
            return@withContext false
        }

        val now = System.currentTimeMillis()
        val lastSent = recentDispatches[cleanEmail]
        if (lastSent != null && (now - lastSent) < DISPATCH_COOLDOWN_MS) {
            Log.d(TAG, "Skipping login email: already sent within cooldown for $cleanEmail")
            return@withContext true
        }

        try {
            val userTimeZone = try {
                TimeZone.getDefault().id.ifBlank { "Asia/Karachi" }
            } catch (_: Exception) {
                "Asia/Karachi"
            }

            val payload = JSONObject().apply {
                put("email", cleanEmail)
                put("displayName", displayName ?: cleanEmail.substringBefore("@"))
                put("isNewUser", true) // Ensures server delivers the welcome/login notification
                put("timeZone", userTimeZone)
                put("appUrl", com.moviznow.app.util.MovizNowDomains.displayBaseUrl)
            }

            val requestBody = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(SEND_WELCOME_URL)
                .post(requestBody)
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", "MovizNow-Android/1.0")
                .build()

            val response = httpClient.newCall(request).execute()
            val code = response.code
            val body = response.body?.string().orEmpty()
            Log.d(TAG, "Send welcome email HTTP $code: $body")

            if (response.isSuccessful) {
                recentDispatches[cleanEmail] = now
                return@withContext true
            } else {
                Log.w(TAG, "Welcome email failed with status $code: $body")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sending login welcome email for $cleanEmail: ${e.message}")
        }
        return@withContext false
    }
}
