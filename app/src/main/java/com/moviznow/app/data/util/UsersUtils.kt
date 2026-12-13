package com.moviznow.app.data.util

import com.moviznow.app.data.model.UserProfile
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

object UsersUtils {

    val OWNER_EMAILS = setOf(
        "asmatn628@gmail.com",
        "asmatullah9327@gmail.com"
    )

    val ADMIN_EMAILS = setOf(
        "asmatn628@gmail.com",
        "asmatullah9327@gmail.com",
        "kabirahmaddev@gmail.com",
        "wamoviesstation@gmail.com"
    )

    fun isUserExpired(expiryDate: String?): Boolean {
        if (expiryDate.isNullOrBlank()) return false
        val trimmed = expiryDate.trim()
        if (trimmed.equals("lifetime", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) return false
        val cleanDateStr = trimmed.split("T")[0]
        val parts = cleanDateStr.split("-")
        if (parts.size != 3) return false

        val year: Int
        val month: Int
        val day: Int
        if (parts[0].length == 4) {
            year = parts[0].toIntOrNull() ?: return false
            month = parts[1].toIntOrNull()?.minus(1) ?: return false
            day = parts[2].toIntOrNull() ?: return false
        } else if (parts[2].length == 4) {
            day = parts[0].toIntOrNull() ?: return false
            month = parts[1].toIntOrNull()?.minus(1) ?: return false
            year = parts[2].toIntOrNull() ?: return false
        } else {
            return false
        }

        val isMidnightBoundary = trimmed.contains("T00:00:00") && !trimmed.contains("23:59")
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

        // Normalize placeholder display name values without masking missing Full Name
        val rawName = profile.displayName.trim()
        if (rawName == "No Name" || rawName.equals("null", ignoreCase = true) || rawName.equals("undefined", ignoreCase = true)) {
            profile = profile.copy(displayName = "")
        }

        val emailLower = profile.email.lowercase().trim()
        val isOwner = OWNER_EMAILS.contains(emailLower)
        val isAdmin = ADMIN_EMAILS.contains(emailLower) || emailLower == "wmoviznow@gmail.com"

        if (isOwner) {
            return profile.copy(role = "owner", status = "active", expiryDate = "Lifetime")
        }
        if (isAdmin) {
            return profile.copy(role = "admin", status = "active", expiryDate = profile.expiryDate?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) } ?: "Lifetime")
        }

        val normalizedRole = profile.role.lowercase().trim().ifBlank { "user" }
        var normalizedStatus = profile.status.lowercase().trim()
        val trimmedExpiry = profile.expiryDate?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        profile = profile.copy(role = normalizedRole, status = normalizedStatus, expiryDate = trimmedExpiry)

        if (normalizedStatus == "deleted") {
            return profile
        }

        if (normalizedRole == "owner" || normalizedRole == "admin") {
            return profile.copy(status = "active", expiryDate = trimmedExpiry ?: "Lifetime")
        }

        if (normalizedStatus.isBlank() || normalizedStatus == "null") {
            normalizedStatus = if (!trimmedExpiry.isNullOrBlank() && (trimmedExpiry.equals("lifetime", ignoreCase = true) || !isUserExpired(trimmedExpiry))) {
                "active"
            } else {
                "pending"
            }
            profile = profile.copy(status = normalizedStatus)
        }

        if (trimmedExpiry != null && trimmedExpiry.equals("lifetime", ignoreCase = true)) {
            if (normalizedStatus != "suspended") {
                val activeRole = if (normalizedRole == "user") "vip" else normalizedRole
                return profile.copy(role = activeRole, status = "active", expiryDate = "Lifetime")
            }
            return profile
        }

        if (trimmedExpiry == null) {
            return profile.copy(expiryDate = null)
        }

        if (isUserExpired(trimmedExpiry)) {
            if (normalizedStatus != "suspended") {
                return profile.copy(status = "expired")
            }
        } else {
            // Valid non-expired future expiry date: user MUST be active (even if status was pending)
            if (normalizedStatus != "suspended") {
                val activeRole = if (normalizedRole == "user") "vip" else normalizedRole
                return profile.copy(role = activeRole, status = "active")
            }
        }

        return profile
    }
}
