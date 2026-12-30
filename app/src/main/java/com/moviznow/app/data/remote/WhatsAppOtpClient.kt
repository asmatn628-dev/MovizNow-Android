package com.moviznow.app.data.remote

import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.util.MovizNowDomains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

data class PhoneValidationResult(
    val valid: Boolean,
    val normalized: String = "",
    val error: String? = null
)

data class OtpApiResult(
    val ok: Boolean,
    val phone: String = "",
    val cooldownSec: Int = 20,
    val waMeUrl: String = "",
    val verificationCode: String = "",
    val verificationMessage: String = "",
    val businessPhone: String = "",
    val verified: Boolean = false,
    val expired: Boolean = false,
    val expiresInSec: Int = 600,
    val expiresAtMs: Long = 0L,
    val error: String? = null
)

object WhatsAppOtpClient {
    /**
     * Strictly validates a complete WhatsApp number WITH explicit country code.
     * Matches MovizNow server validation rules.
     */
    fun validateFullWhatsAppPhone(raw: String?): PhoneValidationResult {
        val input = raw?.trim().orEmpty()
        if (input.isBlank()) {
            return PhoneValidationResult(
                valid = false,
                error = "Please enter your complete WhatsApp number with country code (e.g. +923001234567)."
            )
        }
        val cleaned = input.replace(Regex("[\\s\\-().]"), "")
        if (!cleaned.startsWith("+")) {
            return PhoneValidationResult(
                valid = false,
                error = "Include your country code starting with \"+\" (e.g. +923001234567)."
            )
        }
        if (!Regex("^\\+\\d+$").matches(cleaned)) {
            return PhoneValidationResult(
                valid = false,
                error = "Phone number can only contain a leading \"+\" and digits."
            )
        }
        val digits = cleaned.substring(1)
        if (digits.startsWith("0")) {
            return PhoneValidationResult(
                valid = false,
                error = "Invalid country code. Do not start with +0 (e.g. use +923001234567)."
            )
        }
        if (digits.startsWith("92")) {
            val rest = digits.substring(2)
            if (rest.startsWith("0")) {
                return PhoneValidationResult(
                    valid = false,
                    error = "Remove the leading 0 after +92 (use +923001234567)."
                )
            }
            if (rest.length != 10) {
                return PhoneValidationResult(
                    valid = false,
                    error = "Enter the full Pakistan WhatsApp number: +92 followed by 10 digits (e.g. +923001234567)."
                )
            }
            if (!rest.startsWith("3")) {
                return PhoneValidationResult(
                    valid = false,
                    error = "Pakistan WhatsApp mobile numbers must start with +923 (e.g. +923001234567)."
                )
            }
            return PhoneValidationResult(valid = true, normalized = "+$digits")
        }
        if (digits.length < 8 || digits.length > 15) {
            return PhoneValidationResult(
                valid = false,
                error = "Please enter a complete WhatsApp number including country code (8 to 15 digits)."
            )
        }
        return PhoneValidationResult(valid = true, normalized = "+$digits")
    }

    private fun sanitizeServerError(raw: String?): String? {
        val msg = raw?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val leakRegex = Regex("(?:_SECRET|_KEY|_TOKEN|_URL|_PHONE|\\bset\\s+[A-Z0-9_]{4,}\\b|not configured)", RegexOption.IGNORE_CASE)
        return if (leakRegex.containsMatchIn(msg)) {
            "WhatsApp verification is temporarily unavailable. Please try again later."
        } else {
            msg
        }
    }

    private fun extractMessageFromWaUrl(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val query = URL(url).query.orEmpty()
            query.split("&")
                .map { it.split("=", limit = 2) }
                .firstOrNull { it[0] == "text" }
                ?.getOrNull(1)
                ?.let { URLDecoder.decode(it, "UTF-8") }
                .orEmpty()
        }.getOrDefault("")
    }

    private fun parseApiResult(code: Int, body: String): OtpApiResult {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
        val ok = code in 200..299 && json.optBoolean("ok", false)
        if (!ok) {
            return OtpApiResult(
                ok = false,
                cooldownSec = json.optInt("retryAfterSec", 0),
                error = sanitizeServerError(json.optString("error"))
                    ?: "Request failed (HTTP $code)"
            )
        }
        fun cleanStr(key: String): String =
            json.optString(key).takeIf { it.isNotBlank() && it != "null" }.orEmpty()

        val waUrl = cleanStr("waMeUrl")
        val verifMsg = cleanStr("verificationMessage").ifBlank { extractMessageFromWaUrl(waUrl) }

        return OtpApiResult(
            ok = true,
            phone = cleanStr("phone"),
            cooldownSec = json.optInt("cooldownSec", 20),
            waMeUrl = waUrl,
            verificationCode = cleanStr("verificationCode"),
            verificationMessage = verifMsg,
            businessPhone = cleanStr("businessPhone"),
            verified = json.optBoolean("verified", false),
            expired = json.optBoolean("expired", false),
            expiresInSec = json.optInt("expiresInSec", 600),
            expiresAtMs = json.optLong("expiresAtMs", 0L)
        )
    }

    private suspend fun postJson(path: String, payload: JSONObject, requireAuth: Boolean): OtpApiResult =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val idToken = if (requireAuth) {
                    FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                        ?: return@withContext OtpApiResult(
                            ok = false,
                            error = "Please sign in again to verify your WhatsApp number."
                        )
                } else null

                val url = URL(MovizNowDomains.apiUrl(path))
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    if (!idToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                }
                conn = connection
                connection.outputStream.use { os ->
                    os.write(payload.toString().toByteArray(Charsets.UTF_8))
                }
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
                parseApiResult(code, body)
            } catch (e: Exception) {
                OtpApiResult(
                    ok = false,
                    error = e.localizedMessage ?: "Network error while contacting server."
                )
            } finally {
                runCatching { conn?.disconnect() }
            }
        }

    private suspend fun getJson(path: String, requireAuth: Boolean): OtpApiResult =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val idToken = if (requireAuth) {
                    FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                        ?: return@withContext OtpApiResult(
                            ok = false,
                            error = "Please sign in again to verify your WhatsApp number."
                        )
                } else null

                val url = URL(MovizNowDomains.apiUrl(path))
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    if (!idToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                }
                conn = connection
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
                parseApiResult(code, body)
            } catch (e: Exception) {
                OtpApiResult(
                    ok = false,
                    error = e.localizedMessage ?: "Network error while checking status."
                )
            } finally {
                runCatching { conn?.disconnect() }
            }
        }

    suspend fun sendPhoneOtp(phone: String): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        return postJson("/api/otp/send", JSONObject().put("phone", check.normalized), requireAuth = true)
    }

    suspend fun checkPhoneVerificationStatus(phone: String): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        val encoded = URLEncoder.encode(check.normalized, "UTF-8")
        return getJson("/api/otp/status?phone=$encoded", requireAuth = true)
    }

    suspend fun verifyPhoneOtp(phone: String, code: String): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        return postJson(
            "/api/otp/verify",
            JSONObject().put("phone", check.normalized).put("code", code.filter { it.isDigit() }.take(6)),
            requireAuth = true
        )
    }

    suspend fun sendForgotPasswordOtp(phone: String): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        return postJson("/api/otp/forgot-password/send", JSONObject().put("phone", check.normalized), requireAuth = false)
    }

    suspend fun checkForgotPasswordStatus(phone: String): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        val encoded = URLEncoder.encode(check.normalized, "UTF-8")
        return getJson("/api/otp/forgot-password/status?phone=$encoded", requireAuth = false)
    }

    suspend fun resetPasswordWithOtp(phone: String, newPassword: String, code: String = ""): OtpApiResult {
        val check = validateFullWhatsAppPhone(phone)
        if (!check.valid) return OtpApiResult(ok = false, error = check.error)
        val payload = JSONObject()
            .put("phone", check.normalized)
            .put("newPassword", newPassword)
        val cleanCode = code.filter { it.isDigit() }.take(6)
        if (cleanCode.length == 6) {
            payload.put("code", cleanCode)
        }
        return postJson("/api/otp/forgot-password/reset", payload, requireAuth = false)
    }
}
