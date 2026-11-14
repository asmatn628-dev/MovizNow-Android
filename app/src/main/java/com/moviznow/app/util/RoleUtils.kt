package com.moviznow.app.util

import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.data.model.UserProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object RoleUtils {

    /**
     * Checks if a user is a guest (unauthenticated or marked as guest).
     */
    fun isGuestUser(profile: UserProfile?): Boolean {
        val authUser = try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Exception) {
            null
        }
        if (authUser == null) return true
        if (profile == null) return true
        if (profile.uid.isBlank()) return true
        if (profile.role.equals("guest", ignoreCase = true)) return true
        return false
    }

    /**
     * Dynamically determines whether the user's membership has expired.
     * Owners and Admins never expire. Lifetime users never expire.
     */
    fun isUserExpired(expiryDate: String?, role: String? = null): Boolean {
        val cleanRole = role?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (cleanRole == "owner" || cleanRole == "admin") {
            return false
        }

        if (expiryDate.isNullOrBlank()) {
            return false
        }

        val trimmed = expiryDate.trim()
        if (trimmed.equals("lifetime", ignoreCase = true)) {
            return false
        }

        val parsedDate = parseDate(trimmed) ?: return false

        // Check if date has passed (compare with end-of-day for calendar dates)
        val now = System.currentTimeMillis()
        return now > parsedDate.time
    }

    /**
     * Returns the dynamic effective status: "expired", "suspended", "pending", or "active".
     */
    fun getEffectiveStatus(profile: UserProfile?): String {
        if (isGuestUser(profile)) {
            return "active"
        }
        if (profile == null) {
            return "active"
        }

        val rawStatus = profile.status.lowercase(Locale.ROOT).trim()
        if (rawStatus == "suspended") {
            return "suspended"
        }
        if (rawStatus == "pending") {
            return "pending"
        }

        if (isUserExpired(profile.expiryDate, profile.role)) {
            return "expired"
        }

        return if (rawStatus.isNotBlank()) rawStatus else "active"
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
        if (isGuest) return "Lifetime"
        if (expiryDate.isNullOrBlank()) return "N/A"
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
                    // If it was just a date without time (like yyyy-MM-dd or dd-MM-yyyy),
                    // allow until 23:59:59 of that day before marking expired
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
