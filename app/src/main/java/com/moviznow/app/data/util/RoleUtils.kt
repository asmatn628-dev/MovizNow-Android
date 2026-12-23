package com.moviznow.app.data.util

import com.moviznow.app.BuildConfig
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.model.UserProfile

/**
 * Unified role and access control utilities matching the web application's
 * `src/utils/roleUtils.ts` and `MovieDetails_78d816f2.tsx`.
 */
object RoleUtils {

    val STAFF_ROLES = setOf(
        "owner",
        "admin",
        "content_manager",
        "user_manager",
        "manager",
        "editor"
    )

    val CONTENT_MANAGEMENT_ROLES = setOf(
        "owner",
        "admin",
        "content_manager",
        "editor",
        "manager"
    )

    val USER_MANAGEMENT_ROLES = setOf(
        "owner",
        "admin",
        "user_manager",
        "manager"
    )

    val ADMIN_EMAILS = UsersUtils.ADMIN_EMAILS + setOf(
        "wmoviznow@gmail.com"
    )

    /**
     * Checks if a user is an admin by email whitelist
     */
    fun isWhitelistedAdminEmail(email: String?): Boolean {
        if (email.isNullOrBlank()) return false
        return ADMIN_EMAILS.contains(email.lowercase().trim())
    }

    /**
     * Checks if user is an owner or admin
     */
    fun isSuperAdmin(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        val email = (userEmail ?: profile?.email)?.lowercase()?.trim()
        if (isWhitelistedAdminEmail(email)) return true
        val role = profile?.role?.lowercase()?.trim() ?: ""
        return role == "owner" || role == "admin"
    }

    /**
     * Checks if the user has permission to manage catalog content (movies, series, collections, genres)
     */
    fun canManageContent(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        val email = (userEmail ?: profile?.email)?.lowercase()?.trim()
        if (isWhitelistedAdminEmail(email)) return true
        if (profile == null) return false
        val role = profile.role.lowercase().trim()
        return CONTENT_MANAGEMENT_ROLES.contains(role)
    }

    /**
     * Checks if the user has permission to manage users, roles, and subscriptions
     */
    fun canManageUsers(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        val email = (userEmail ?: profile?.email)?.lowercase()?.trim()
        if (isWhitelistedAdminEmail(email)) return true
        if (profile == null) return false
        val role = profile.role.lowercase().trim()
        return USER_MANAGEMENT_ROLES.contains(role)
    }

    /**
     * Checks if the user is any staff member
     */
    fun isStaffMember(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        val email = (userEmail ?: profile?.email)?.lowercase()?.trim()
        if (isWhitelistedAdminEmail(email)) return true
        if (profile == null) return false
        val role = profile.role.lowercase().trim()
        return STAFF_ROLES.contains(role)
    }

    /**
     * Checks if the user is allowed to view draft / unpublished content
     */
    fun canViewDrafts(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        return canManageContent(profile, userEmail)
    }

    /**
     * Filters out drafts and unassigned selected_content items for non-staff users,
     * matching web Home.tsx `permittedContentList`.
     */
    fun isContentPermittedForUser(profile: UserProfile?, content: ContentItem): Boolean {
        if (canManageContent(profile)) return true
        if (content.status.equals("draft", ignoreCase = true)) return false
        if (content.status.equals("selected_content", ignoreCase = true)) {
            return isContentAssigned(profile, content.id)
        }
        return true
    }

    private fun normalizeAssignedEntries(profile: UserProfile?): List<String> {
        return profile?.assignedContent
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    /**
     * Assigned / Selected content is accessible for all roles and statuses EXCEPT:
     * - role 'user' with 'pending' status
     * - role 'selected_content' with 'expired' status
     */
    fun canAccessAssignedContent(profile: UserProfile?): Boolean {
        if (profile == null || profile.isGuest) return false
        if (canManageContent(profile)) return true
        val role = profile.role.trim().lowercase()
        val rawStatus = profile.status.trim().lowercase()
        val effStatus = profile.effectiveStatus.trim().lowercase()
        if (role == "user" && (rawStatus == "pending" || effStatus == "pending")) {
            return false
        }
        if (role == "selected_content" && (rawStatus == "expired" || effStatus == "expired")) {
            return false
        }
        return true
    }

    /**
     * Returns true if the content (whole item or any specific season like "contentId:s2")
     * is explicitly assigned to the user via assignedContent and accessible for their role/status.
     */
    fun isContentAssigned(profile: UserProfile?, contentId: String): Boolean {
        if (!canAccessAssignedContent(profile)) return false
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return false
        return normalizeAssignedEntries(profile).any { entry ->
            entry.equals(cleanId, ignoreCase = true) ||
                entry.startsWith("$cleanId:", ignoreCase = true)
        }
    }

    /**
     * Returns true if the whole content (all seasons / full movie) is explicitly assigned
     * to the user via assignedContent (entry without ":season" or with ":all" / ":*").
     */
    fun hasFullContentAssignment(profile: UserProfile?, contentId: String): Boolean {
        if (!canAccessAssignedContent(profile)) return false
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return false
        return normalizeAssignedEntries(profile).any { entry ->
            entry.equals(cleanId, ignoreCase = true) ||
                entry.equals("$cleanId:all", ignoreCase = true) ||
                entry.equals("$cleanId:*", ignoreCase = true)
        }
    }

    /**
     * Returns true if an assignedContent season identifier (e.g. "s2", "2", "S02", "Season 2")
     * matches the given season number or title.
     */
    fun matchesSeasonIdentifier(
        identifier: String,
        seasonNumber: Int,
        seasonTitle: String? = null
    ): Boolean {
        val norm = identifier.trim().lowercase()
        if (norm.isBlank()) return false
        if (norm == "all" || norm == "*") return true
        if (norm == seasonNumber.toString()) return true
        if (norm == "s$seasonNumber") return true
        if (norm == "season $seasonNumber" || norm == "season_$seasonNumber" || norm == "season$seasonNumber") {
            return true
        }
        val numMatch = Regex("""^(?:s|season[\s_-]*)?0*(\d+)$""").find(norm)
        if (numMatch != null && numMatch.groupValues[1].toIntOrNull() == seasonNumber) {
            return true
        }
        if (!seasonTitle.isNullOrBlank() && norm == seasonTitle.trim().lowercase()) {
            return true
        }
        return false
    }

    /**
     * Priority tier for ordering catalog items (unified with web Home.tsx & CollectionModal.tsx):
     * - Playable/accessible items appear before locked items (1 vs 0).
     * - Explicitly assigned items in `assignedContent` only receive an extra boost (2) when
     *   `profile.role == "selected_content"`. When a user has a subscribed membership
     *   (or is staff/admin) so all contents are accessible, assigned items share the exact
     *   same priority (1) as all other playable items and never jump ahead of the catalog sort order.
     */
    fun getAccessSortPriority(profile: UserProfile?, content: ContentItem): Int {
        val role = profile?.role?.lowercase()?.trim() ?: ""
        if ((role == "selected_content" || role == "user") && isContentAssigned(profile, content.id)) {
            return 2
        }
        if (canUserStreamContent(profile, content)) return 1
        return 0
    }

    /**
     * Stable-sorts items so accessible items appear before locked items while preserving
     * the caller's existing sort order within each access tier (matching web Home.tsx & CollectionModal.tsx).
     * Only `selected_content` and `user` role users get an additional sub-tier for `assignedContent` over free items.
     */
    fun sortAccessibleFirst(items: List<ContentItem>, profile: UserProfile?): List<ContentItem> {
        if (items.size <= 1) return items
        val canUseAssigned = canAccessAssignedContent(profile)
        val normalizedAssigned = if (canUseAssigned) normalizeAssignedEntries(profile) else emptyList()
        val role = profile?.role?.lowercase()?.trim() ?: ""
        val email = profile?.email?.lowercase()?.trim() ?: ""
        val isStaffOrAdmin = profile != null &&
            (role == "owner" || role == "admin" || isWhitelistedAdminEmail(email) || canManageContent(profile, email))
        val isGuest = profile == null || profile.isGuest
        val isGeneralActiveSubscriber = !isGuest &&
            role != "user" &&
            role != "selected_content" &&
            profile!!.effectiveStatus.lowercase().trim() == "active"

        // Fast-path: staff/admin can stream all items, so original order is preserved
        if (isStaffOrAdmin) return items

        // If active subscriber has no selected_content-only items in this list, all items share equal access;
        // preserve original catalog order strictly so assignedContent never floats above regular items.
        if (isGeneralActiveSubscriber && items.none { it.status.equals("selected_content", ignoreCase = true) }) {
            return items
        }

        return items.sortedByDescending { item ->
            val cleanId = item.id.trim()
            val isAssigned = cleanId.isNotBlank() && normalizedAssigned.any { entry ->
                entry.equals(cleanId, ignoreCase = true) ||
                    entry.startsWith("$cleanId:", ignoreCase = true)
            }
            val canPlay = isAssigned ||
                (role != "user" && item.isFree) ||
                (isGeneralActiveSubscriber && !item.status.equals("selected_content", ignoreCase = true))

            when {
                (role == "selected_content" || role == "user") && isAssigned -> 2
                canPlay -> 1
                else -> 0
            }
        }
    }

    /**
     * Checks if a user can stream / play a specific content item.
     * In User role (Active or Expired status), only assigned/selected contents are accessible;
     * in User role with Pending status, nothing is accessible.
     */
    fun canUserStreamContent(profile: UserProfile?, content: ContentItem?): Boolean {
        if (content == null) return false
        if (profile != null && !profile.isGuest && profile.role.trim().equals("user", ignoreCase = true)) {
            return isContentAssigned(profile, content.id)
        }
        if (content.isFree) return true
        if (profile == null) return false

        val role = profile.role.lowercase().trim()
        val email = profile.email.lowercase().trim()
        if (role == "owner" || role == "admin" || isWhitelistedAdminEmail(email) || canManageContent(profile, email)) {
            return true
        }

        if (profile.isGuest) return false

        if (isContentAssigned(profile, content.id)) return true

        val effectiveStatus = profile.effectiveStatus.lowercase().trim()
        val isSelectedContent = role == "selected_content"
        val isContentSelectedOnly = content.status.equals("selected_content", ignoreCase = true)

        return (
            role != "user" &&
            effectiveStatus == "active" &&
            !(isSelectedContent || isContentSelectedOnly)
        )
    }

    /**
     * Checks if user has full access across all seasons and content items
     */
    fun hasFullAccess(profile: UserProfile?, content: ContentItem): Boolean {
        if (profile != null && !profile.isGuest && profile.role.trim().equals("user", ignoreCase = true)) {
            return hasFullContentAssignment(profile, content.id)
        }
        if (content.isFree) return true
        if (profile == null) return false

        val role = profile.role.lowercase().trim()
        val email = profile.email.lowercase().trim()
        if (role == "owner" || role == "admin" || isWhitelistedAdminEmail(email) || canManageContent(profile, email)) {
            return true
        }

        if (profile.isGuest) return false
        if (hasFullContentAssignment(profile, content.id)) return true

        val effectiveStatus = profile.effectiveStatus.lowercase().trim()
        val isSelectedContent = role == "selected_content"
        val isContentSelectedOnly = content.status.equals("selected_content", ignoreCase = true)

        return (
            role != "user" &&
            effectiveStatus == "active" &&
            !(isSelectedContent || isContentSelectedOnly)
        )
    }

    /**
     * Returns true if at least one content item (or season) in the catalog is restricted for the user.
     * Returns false when all contents are accessible (e.g., active membership like VIP, Basic, Trial,
     * or Admin / Owner / Manager / Content Manager).
     */
    fun hasAnyRestrictedContent(profile: UserProfile?, catalogItems: List<ContentItem>): Boolean {
        if (profile == null) return true
        val role = profile.role.lowercase().trim()
        val email = profile.email.lowercase().trim()
        if (role == "owner" || role == "admin" || isWhitelistedAdminEmail(email) || canManageContent(profile, email)) {
            return false
        }
        if (profile.isGuest) return true

        val effectiveStatus = profile.effectiveStatus.lowercase().trim()
        val rawStatus = profile.status.lowercase().trim()
        if (effectiveStatus == "pending" || rawStatus == "pending" || effectiveStatus == "expired" || rawStatus == "expired") {
            return true
        }

        // Active membership roles (vip, basic, trial, user_manager) can access all permitted catalog items
        if (effectiveStatus == "active" && role != "user" && role != "selected_content") {
            return false
        }

        // For 'user' or 'selected_content' roles, check if at least one permitted catalog item is restricted
        val permitted = catalogItems.filter { isContentPermittedForUser(profile, it) }
        if (permitted.isEmpty()) return true

        return permitted.any { item ->
            !hasFullAccess(profile, item)
        }
    }

    /**
     * Returns list of allowed season numbers or IDs explicitly assigned to the user
     */
    fun getAllowedSeasonIdentifiers(profile: UserProfile?, contentId: String): List<String> {
        if (!canAccessAssignedContent(profile)) return emptyList()
        val cleanId = contentId.trim()
        if (profile == null || cleanId.isBlank()) return emptyList()
        return normalizeAssignedEntries(profile)
            .filter { it.startsWith("$cleanId:", ignoreCase = true) }
            .map { it.substringAfter(":").trim() }
            .filter { it.isNotBlank() }
    }

    /**
     * Checks if a specific season is accessible for series playback
     */
    fun isSeasonAccessible(
        season: SeasonItem,
        profile: UserProfile?,
        content: ContentItem
    ): Boolean {
        if (profile != null && !profile.isGuest && profile.role.trim().equals("user", ignoreCase = true)) {
            if (hasFullContentAssignment(profile, content.id)) return true
            val allowed = getAllowedSeasonIdentifiers(profile, content.id)
            if (allowed.isEmpty()) return false
            return allowed.any { identifier ->
                matchesSeasonIdentifier(identifier, season.seasonNumber, season.title)
            }
        }
        if (content.isFree) return true
        if (hasFullAccess(profile, content)) return true
        if (profile == null || profile.isGuest) return false
        val allowed = getAllowedSeasonIdentifiers(profile, content.id)
        return allowed.any { matchesSeasonIdentifier(it, season.seasonNumber, season.title) }
    }

    /**
     * Checks if the user is authorized to use AI translation features.
     * AI translation is strictly restricted to: admin, owner & VIP users only.
     */
    fun canUserUseAiTranslation(profile: UserProfile? = null, userEmail: String? = null): Boolean {
        val email = userEmail ?: profile?.email
        if (isWhitelistedAdminEmail(email)) return true
        if (profile == null) return false

        if (profile.role in listOf("owner", "admin", "manager", "content_manager", "user_manager")) {
            return true
        }

        if (profile.role.equals("vip", ignoreCase = true) &&
            profile.effectiveStatus.equals("active", ignoreCase = true)
        ) {
            return true
        }

        return false
    }

    enum class ActionType {
        NONE,
        LOGIN,
        MEMBERSHIP,
        CART,
        CONTACT
    }

    data class EligibilityResult(
        val isEligible: Boolean,
        val title: String = "",
        val message: String = "",
        val actionType: ActionType = ActionType.NONE,
        val actionLabel: String = ""
    )

    /**
     * Checks eligibility to play a stream link or start playback, returning
     * user-facing title, message, and direct action if locked.
     */
    fun checkEligibility(
        profile: UserProfile?,
        content: ContentItem,
        link: StreamLink? = null,
        seasonNumber: Int? = null,
        seasonTitle: String? = null
    ): EligibilityResult {
        // Sample link or free content is always allowed for everyone (including guests)
        if (link?.isSample == true || link?.id.equals("sample", ignoreCase = true) ||
            link?.name?.contains("sample", ignoreCase = true) == true ||
            link?.url?.contains("sample", ignoreCase = true) == true ||
            content.isFree
        ) {
            return EligibilityResult(isEligible = true)
        }

        // Unauthenticated guest check
        if (profile == null || profile.isGuest) {
            return EligibilityResult(
                isEligible = false,
                title = "Sign in required",
                message = "Please sign in or log in to access links and watch this content.",
                actionType = ActionType.LOGIN,
                actionLabel = "Log In"
            )
        }

        val hasFull = hasFullAccess(profile, content)
        val isSeasonOk = if (seasonNumber != null && !hasFull) {
            val allowed = getAllowedSeasonIdentifiers(profile, content.id)
            allowed.any { matchesSeasonIdentifier(it, seasonNumber, seasonTitle) }
        } else {
            true
        }

        val canPlay = canUserStreamContent(profile, content) && isSeasonOk

        if (!canPlay) {
            val effStatus = profile.effectiveStatus.lowercase().trim()
            val isPending = effStatus == "pending"
            val isExpired = effStatus == "expired"
            val isSelectedContent = profile.role.equals("selected_content", ignoreCase = true) ||
                content.status.equals("selected_content", ignoreCase = true)

            if (isSelectedContent) {
                return EligibilityResult(
                    isEligible = false,
                    title = "Content Locked",
                    message = "You don't have access to this content. Contact Admin.",
                    actionType = ActionType.CONTACT,
                    actionLabel = "Contact Support"
                )
            } else if (isPending) {
                return EligibilityResult(
                    isEligible = false,
                    title = "Account Pending",
                    message = if (BuildConfig.IS_PLAY_BUILD) {
                        "Your account activation is pending. Please get a Membership to activate your account."
                    } else {
                        "Your account activation is pending. Please Get Membership or Add any content to cart to activate your account."
                    },
                    actionType = ActionType.MEMBERSHIP,
                    actionLabel = "Get Membership"
                )
            } else if (isExpired) {
                val isTrial = profile.role.equals("trial", ignoreCase = true)
                return EligibilityResult(
                    isEligible = false,
                    title = if (isTrial) "Trial Expired" else "Membership Expired",
                    message = if (isTrial) {
                        "Your free Trial has expired. Please get Membership to continue watching."
                    } else {
                        "Your membership has expired. Please renew to continue watching."
                    },
                    actionType = ActionType.MEMBERSHIP,
                    actionLabel = if (isTrial) "Buy Membership" else "Renew Now"
                )
            } else {
                return EligibilityResult(
                    isEligible = false,
                    title = "Access Restricted",
                    message = if (BuildConfig.IS_PLAY_BUILD) {
                        "This content is locked. Please get a Membership to access links."
                    } else {
                        "This content is locked. Please get a Membership or add it to cart to access links."
                    },
                    actionType = ActionType.MEMBERSHIP,
                    actionLabel = "Get Membership"
                )
            }
        }

        return EligibilityResult(isEligible = true)
    }
}
