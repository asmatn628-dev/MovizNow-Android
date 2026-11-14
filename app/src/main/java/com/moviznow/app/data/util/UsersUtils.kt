package com.moviznow.app.data.util

import com.moviznow.app.data.model.UserProfile
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

object UsersUtils {

    val ADMIN_EMAILS = setOf(
        "asmatn628@gmail.com",
        "asmatullah9327@gmail.com",
        "kabirahmaddev@gmail.com",
        "wamoviesstation@gmail.com"
    )

    fun isUserExpired(expiryDate: String?): Boolean {
        if (expiryDate.isNullOrBlank() || expiryDate == "Lifetime" || expiryDate == "null") return false
        val cleanDateStr = expiryDate.split("T")[0]
        val parts = cleanDateStr.split("-")
        if (parts.size != 3) return false

        val year = parts[0].toIntOrNull() ?: return false
        val month = parts[1].toIntOrNull()?.minus(1) ?: return false
        val day = parts[2].toIntOrNull() ?: return false

        val isMidnightBoundary = expiryDate.contains("T00:00:00") && !expiryDate.contains("23:59")
        val boundaryDay = if (isMidnightBoundary) day - 1 else day

        // PKT is UTC+5. 11:59:59 PM PKT = 19:00:00 UTC boundary.
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month)
        cal.set(Calendar.DAY_OF_MONTH, boundaryDay)
        cal.set(Calendar.HOUR_OF_DAY, 19)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        return System.currentTimeMillis() >= cal.timeInMillis
    }

    fun normalizeUserStatusAndExpiry(u: UserProfile): UserProfile {
        if (u.uid.isEmpty()) return u
        var profile = u

        // Resolved display name check
        if (profile.displayName.isBlank() || profile.displayName == "No Name" || profile.displayName == "null") {
            val fallbackName = if (profile.email.isNotBlank()) profile.email.substringBefore("@") else "User"
            profile = profile.copy(displayName = fallbackName)
        }

        val emailLower = profile.email.lowercase().trim()
        val isOwner = emailLower == "asmatn628@gmail.com"
        val isAdmin = ADMIN_EMAILS.contains(emailLower)

        if (isOwner) {
            return profile.copy(role = "owner", status = "active", expiryDate = "Lifetime")
        }
        if (isAdmin) {
            return profile.copy(role = "admin", status = "active", expiryDate = profile.expiryDate ?: "Lifetime")
        }

        if (profile.role.isBlank()) {
            profile = profile.copy(role = "user")
        }

        if (profile.status == "deleted") {
            return profile
        }

        val roleLower = profile.role.lowercase().trim()
        if (roleLower == "owner" || roleLower == "admin") {
            return profile.copy(status = "active", expiryDate = profile.expiryDate ?: "Lifetime")
        }

        if (profile.status.isBlank() || profile.status == "null") {
            if (!profile.expiryDate.isNullOrBlank() && (profile.expiryDate == "Lifetime" || !isUserExpired(profile.expiryDate))) {
                profile = profile.copy(status = "active")
            } else {
                profile = profile.copy(status = "pending")
            }
        }

        if (profile.expiryDate == "Lifetime") {
            if (profile.status != "suspended") {
                return profile.copy(status = "active", expiryDate = "Lifetime")
            }
            return profile
        }

        if (profile.expiryDate.isNullOrBlank() || profile.expiryDate == "null") {
            if (profile.status != "suspended" && profile.status != "pending") {
                return profile.copy(status = "pending", expiryDate = null)
            }
            return profile.copy(expiryDate = null)
        }

        if (isUserExpired(profile.expiryDate)) {
            if (profile.status != "suspended") {
                return profile.copy(status = "expired")
            }
        } else {
            if (profile.status != "suspended" && profile.status != "pending") {
                return profile.copy(status = "active")
            }
        }

        return profile
    }
}
