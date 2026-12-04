package com.moviznow.app.util

import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.UsersUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object RoleUtils {

    /**
     * Checks if a user is a guest (null profile, blank uid, or explicitly marked as guest).
     * Never treats signed-in cached/email-session users as guests when FirebaseAuth.currentUser is null.
     */
    fun isGuestUser(profile: UserProfile?): Boolean {
        if (profile == null) return true
        if (profile.uid.isBlank()) return true
        if (profile.role.trim().equals("guest", ignoreCase = true)) return true
        return false
    }

    /**
     * Dynamically determines whether the user's membership has expired, unified with web UsersContext.isUserExpired.
     * Owners, whitelisted Admins, and Lifetime users never expire.
     */
    fun isUserExpired(expiryDate: String?, role: String? = null, email: String? = null): Boolean {
        val cleanRole = role?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (cleanRole == "owner" || cleanRole == "admin") {
            return false
        }
        val cleanEmail = email?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (cleanEmail.isNotEmpty() && UsersUtils.ADMIN_EMAILS.contains(cleanEmail)) {
            return false
        }

        if (expiryDate.isNullOrBlank()) {
            return false
        }

        val trimmed = expiryDate.trim()
        if (trimmed.equals("lifetime", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) {
            return false
        }

        // Standard ISO YYYY-MM-DD / YYYY-MM-DDTHH:mm:ss... uses exact Web PKT (19:00 UTC) boundary
        if (Regex("""^\d{4}-\d{1,2}-\d{1,2}""").containsMatchIn(trimmed)) {
            return UsersUtils.isUserExpired(trimmed)
        }

        // Handle DD-MM-YYYY by normalizing to YYYY-MM-DD for the exact Web PKT boundary
        val dmyMatch = Regex("""^(\d{1,2})-(\d{1,2})-(\d{4})""").find(trimmed)
        if (dmyMatch != null) {
            val (d, m, y) = dmyMatch.destructured
            return UsersUtils.isUserExpired("$y-${m.padStart(2, '0')}-${d.padStart(2, '0')}")
        }

        val parsedDate = parseDate(trimmed) ?: return false
        return System.currentTimeMillis() >= parsedDate.time
    }

    /**
     * Returns the dynamic effective status: "expired", "suspended", "pending", or "active".
     */
    fun getEffectiveStatus(profile: UserProfile?): String {
        if (isGuestUser(profile)) {
            return "active"
        }
        if (profile == null) {
            return "pending"
        }

        val cleanRole = profile.role.lowercase(Locale.ROOT).trim()
        val cleanEmail = profile.email.lowercase(Locale.ROOT).trim()
        if (cleanRole == "owner" || cleanRole == "admin" || UsersUtils.ADMIN_EMAILS.contains(cleanEmail)) {
            return "active"
        }

        val rawStatus = profile.status.lowercase(Locale.ROOT).trim()
        if (rawStatus == "suspended" || rawStatus == "deleted") {
            return rawStatus
        }

        val cleanExpiry = profile.expiryDate?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        if (cleanExpiry != null) {
            return if (isUserExpired(cleanExpiry, profile.role, profile.email)) {
                "expired"
            } else {
                "active"
            }
        }

        if (rawStatus == "pending") {
            return "pending"
        }

        return if (rawStatus.isNotBlank() && rawStatus != "null") rawStatus else "pending"
    }

    /**
     * Formats role label for display (e.g. VIP, Basic, Content Manager, Guest).
     */
    fun getRoleDisplayLabel(role: String?, isGuest: Boolean): String {
        if (isGuest) return "Guest"
        val r = role?.lowercase(Locale.ROOT)?.trim().orEmpty()
        return when (r) {
            "vip" -> "VIP"
            "basic" -> "Basic"
            "user" -> "User"
            "owner" -> "Owner"
            "admin" -> "Admin"
            "manager" -> "Manager"
            "content_manager" -> "Content Manager"
            "trial" -> "Trial"
            "selected_content" -> "Selected Content"
            else -> r.replace("_", " ").replaceFirstChar { it.uppercase() }.ifBlank { "User" }
        }
    }

    /**
     * Formats expiry date to readable DD-MM-YYYY or "Lifetime".
     */
    fun formatExpiryDisplay(expiryDate: String?, isGuest: Boolean): String {
        if (isGuest) return "No Expiry"
        if (expiryDate.isNullOrBlank() || expiryDate.equals("null", ignoreCase = true)) return "No Expiry"
        if (expiryDate.equals("lifetime", ignoreCase = true)) return "Lifetime"

        // Format DD-MM-YYYY if matching YYYY-MM-DD
        val ymdMatch = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(expiryDate)
        if (ymdMatch != null) {
            val (y, m, d) = ymdMatch.destructured
            return "$d-$m-$y"
        }

        val dmyMatch = Regex("""^(\d{2})-(\d{2})-(\d{4})""").find(expiryDate)
        if (dmyMatch != null) {
            return expiryDate.take(10)
        }

        val parsed = parseDate(expiryDate)
        if (parsed != null) {
            val outFormat = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault())
            return outFormat.format(parsed)
        }

        return expiryDate.take(10)
    }

    private fun parseDate(str: String): Date? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "dd-MM-yyyy",
            "MM/dd/yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val d = sdf.parse(str)
                if (d != null) {
                    if (pattern == "yyyy-MM-dd" || pattern == "dd-MM-yyyy" || pattern == "MM/dd/yyyy") {
                        return Date(d.time + 86400000L - 1000L)
                    }
                    return d
                }
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }
}
