package com.moviznow.app.data.util

import com.moviznow.app.data.model.ReviewItem
import com.moviznow.app.data.model.UserProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class ReviewFilterOption {
    ALL,
    FIVE,
    FOUR,
    THREE_OR_LESS,
    THREE,
    TWO,
    ONE,
    MINE
}

enum class ReviewSortMode {
    NEWEST,
    HIGHEST,
    LOWEST
}

data class ReviewSummaryStats(
    val total: Int,
    val average: Double,
    val averageFormatted: String,
    val ratingCounts: Map<Int, Int>,
    val positiveSharePct: Int,
    val uniqueCitiesCount: Int,
    val uniqueReviewersCount: Int,
    val lowRatingCount: Int
)

data class ScheduledDeleteReviewEntry(
    val id: String,
    val uid: String,
    val deletedAt: String = ""
)

data class ScheduledDeleteReconciliationResult(
    val nextEntries: List<ScheduledDeleteReviewEntry>,
    val pendingIdsForUser: Set<String>,
    val changed: Boolean
)

object ReviewsViewUtils {
    const val SCHEDULED_DELETE_REVIEWS_KEY = "scheduled_delete_reviews_v1"
    const val MAX_REVIEWS_PER_USER = 3
    const val MAX_REVIEW_LENGTH = 400
    const val INITIAL_VISIBLE_COUNT = 18

    val QUICK_REVIEW_PROMPTS = listOf(
        "Fast streaming",
        "Great movie selection",
        "Easy to use",
        "Helpful support"
    )

    val RATING_LABELS = mapOf(
        1 to "Needs work",
        2 to "Fair",
        3 to "Good",
        4 to "Very good",
        5 to "Loved it"
    )

    private val SIX_DIGIT_REGEX = Regex("^\\d{6}$")
    private val SIX_CHAR_ALPHANUM_WITH_BOTH_REGEX = Regex("^(?=.*[A-Z])(?=.*\\d)[A-Z0-9]{6}$")
    private val ARABIC_URDU_SCRIPT_REGEX =
        Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")

    fun isUserDocReviewId(id: String?): Boolean {
        val clean = id?.trim().orEmpty()
        return SIX_DIGIT_REGEX.matches(clean) || SIX_CHAR_ALPHANUM_WITH_BOTH_REGEX.matches(clean)
    }

    fun generateAlphanumericReviewId(existingIds: Collection<String>): String {
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val digits = "0123456789"
        val alphanum = letters + digits
        val usedUpper = existingIds.map { it.trim().uppercase(Locale.US) }.toSet()

        repeat(200) {
            val chars = mutableListOf(
                letters.random(),
                digits.random()
            )
            repeat(4) { chars.add(alphanum.random()) }
            chars.shuffle()
            val candidate = chars.joinToString("")
            if (!usedUpper.contains(candidate)) {
                return candidate
            }
        }
        return "${letters.random()}${digits.random()}${(1000..9999).random()}"
    }

    fun getReviewBody(review: ReviewItem): String = review.comment.ifBlank { review.text }

    fun isReviewOwnedByUser(review: ReviewItem, userProfile: UserProfile?): Boolean {
        if (userProfile == null || userProfile.isGuest) return false
        val uid = userProfile.uid.trim()
        val email = userProfile.email.trim()
        if (uid.isBlank() && email.isBlank()) return false

        if (review.id.isNotBlank() && userProfile.reviews.containsKey(review.id)) {
            return true
        }
        if (uid.isNotBlank() && review.userId.isNotBlank() && review.userId == uid) {
            return true
        }
        if (email.isNotBlank() && review.userEmail.isNotBlank() && review.userEmail.equals(email, ignoreCase = true)) {
            return true
        }
        return false
    }

    fun countUserReviews(reviews: List<ReviewItem>, userProfile: UserProfile?): Int {
        if (userProfile == null || userProfile.isGuest) return 0
        return reviews.count { isReviewOwnedByUser(it, userProfile) }
    }

    fun parseScheduledDeleteReviews(raw: String?): List<ScheduledDeleteReviewEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            val out = mutableListOf<ScheduledDeleteReviewEntry>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val uid = obj.optString("uid", "").trim()
                val deletedAt = obj.optString("deletedAt", "").trim()
                if (id.isEmpty() || uid.isEmpty()) continue
                val key = "$uid::$id"
                if (!seen.add(key)) continue
                out.add(ScheduledDeleteReviewEntry(id = id, uid = uid, deletedAt = deletedAt))
            }
            out
        }.getOrElse { emptyList() }
    }

    fun serializeScheduledDeleteReviews(entries: List<ScheduledDeleteReviewEntry>): String {
        val arr = org.json.JSONArray()
        for (entry in entries) {
            val id = entry.id.trim()
            val uid = entry.uid.trim()
            if (id.isEmpty() || uid.isEmpty()) continue
            arr.put(
                org.json.JSONObject().apply {
                    put("id", id)
                    put("uid", uid)
                    put("deletedAt", entry.deletedAt.trim())
                }
            )
        }
        return arr.toString()
    }

    fun recordScheduledDeleteReview(
        entries: List<ScheduledDeleteReviewEntry>,
        id: String,
        uid: String,
        r2Reviews: List<ReviewItem>,
        deletedAt: String = ChunkMetaUtils.getIsoUtcTimestamp()
    ): List<ScheduledDeleteReviewEntry> {
        val cleanId = id.trim()
        val cleanUid = uid.trim()
        if (cleanId.isEmpty() || cleanUid.isEmpty()) return entries
        val existsInR2 = r2Reviews.any { it.id.trim() == cleanId }
        if (!existsInR2) return entries

        val cleanDeletedAt = deletedAt.trim().ifBlank { ChunkMetaUtils.getIsoUtcTimestamp() }
        return entries.filterNot { it.id == cleanId && it.uid == cleanUid } +
            ScheduledDeleteReviewEntry(id = cleanId, uid = cleanUid, deletedAt = cleanDeletedAt)
    }

    fun reconcileScheduledDeleteReviews(
        entries: List<ScheduledDeleteReviewEntry>,
        r2Reviews: List<ReviewItem>,
        r2Loaded: Boolean,
        uid: String?
    ): ScheduledDeleteReconciliationResult {
        val cleanUid = uid?.trim().orEmpty()
        if (!r2Loaded) {
            val pending = if (cleanUid.isNotEmpty()) {
                entries.filter { it.uid == cleanUid }.map { it.id }.toSet()
            } else {
                emptySet()
            }
            return ScheduledDeleteReconciliationResult(
                nextEntries = entries,
                pendingIdsForUser = pending,
                changed = false
            )
        }

        val r2Ids = r2Reviews.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }.toSet()
        val nextEntries = entries.filter { r2Ids.contains(it.id) }
        val changed = nextEntries.size != entries.size
        val pending = if (cleanUid.isNotEmpty()) {
            nextEntries.filter { it.uid == cleanUid }.map { it.id }.toSet()
        } else {
            emptySet()
        }
        return ScheduledDeleteReconciliationResult(
            nextEntries = nextEntries,
            pendingIdsForUser = pending,
            changed = changed
        )
    }

    fun mergeReviewsWithUserProfile(
        reviews: List<ReviewItem>,
        userProfile: UserProfile?,
        scheduledDeleteIds: Set<String> = emptySet()
    ): List<ReviewItem> {
        val hiddenIds = scheduledDeleteIds.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.toSet()
        val byId = linkedMapOf<String, ReviewItem>()
        for (rev in reviews) {
            val cleanId = rev.id.trim()
            if (cleanId.isNotBlank() && !hiddenIds.contains(cleanId)) {
                byId[cleanId] = rev
            }
        }
        if (userProfile != null && userProfile.uid.isNotBlank() && !userProfile.isGuest) {
            val ownerName = userProfile.displayName.ifBlank {
                userProfile.phone.ifBlank {
                    userProfile.email.substringBefore('@').ifBlank { "MovizNow Member" }
                }
            }
            for ((revIdRaw, entry) in userProfile.reviews) {
                val revId = revIdRaw.trim()
                if (revId.isBlank() || entry.t.isBlank() || hiddenIds.contains(revId)) continue
                val existing = byId[revId]
                val existingTs = existing?.date ?: ""
                val entryMs = ChunkMetaUtils.parseVersionTime(entry.u)
                val existingMs = ChunkMetaUtils.parseVersionTime(existingTs)
                val existingBody = existing?.let { getReviewBody(it) }.orEmpty()
                val profileModified = existing == null ||
                    entryMs > existingMs ||
                    (entryMs == existingMs &&
                        (entry.t.trim() != existingBody.trim() ||
                            entry.r.coerceIn(1, 5) != existing.rating.coerceIn(1, 5)))
                if (profileModified) {
                    byId[revId] = ReviewItem(
                        id = revId,
                        userId = userProfile.uid,
                        userName = ownerName,
                        userEmail = userProfile.email,
                        rating = entry.r.coerceIn(1, 5),
                        comment = entry.t.trim(),
                        date = entry.u.ifBlank { existingTs },
                        city = userProfile.city.ifBlank { existing?.city }
                    )
                } else {
                    byId[revId] = existing.copy(
                        userId = existing.userId.ifBlank { userProfile.uid },
                        userEmail = existing.userEmail.ifBlank { userProfile.email }
                    )
                }
            }
        }
        return byId.values.toList()
    }

    fun computeReviewSummaryStats(reviews: List<ReviewItem>): ReviewSummaryStats {
        val counts = mutableMapOf(5 to 0, 4 to 0, 3 to 0, 2 to 0, 1 to 0)
        val cities = mutableSetOf<String>()
        val reviewers = mutableSetOf<String>()
        var sum = 0

        for (r in reviews) {
            val star = r.rating.coerceIn(1, 5)
            counts[star] = (counts[star] ?: 0) + 1
            sum += star

            val city = r.city?.trim()?.lowercase(Locale.US).orEmpty()
            if (city.length >= 2) {
                cities.add(city)
            }
            val reviewerKey = r.userId.ifBlank { r.userEmail.ifBlank { r.userName } }
                .trim()
                .lowercase(Locale.US)
            if (reviewerKey.isNotEmpty()) {
                reviewers.add(reviewerKey)
            }
        }

        val total = reviews.size
        val average = if (total > 0) sum.toDouble() / total else 0.0
        val positiveCount = (counts[5] ?: 0) + (counts[4] ?: 0)
        val lowRatingCount = (counts[3] ?: 0) + (counts[2] ?: 0) + (counts[1] ?: 0)

        return ReviewSummaryStats(
            total = total,
            average = average,
            averageFormatted = if (total > 0) String.format(Locale.US, "%.1f", average) else "0.0",
            ratingCounts = counts,
            positiveSharePct = if (total > 0) ((positiveCount.toDouble() / total) * 100.0).roundToInt() else 0,
            uniqueCitiesCount = cities.size,
            uniqueReviewersCount = reviewers.size,
            lowRatingCount = lowRatingCount
        )
    }

    fun filterAndSortReviews(
        reviews: List<ReviewItem>,
        filter: ReviewFilterOption,
        searchQuery: String = "",
        sortMode: ReviewSortMode = ReviewSortMode.NEWEST,
        userProfile: UserProfile? = null
    ): List<ReviewItem> {
        val q = searchQuery.trim().lowercase(Locale.US)

        val filtered = reviews.filter { r ->
            val star = r.rating.coerceIn(1, 5)
            val passesFilter = when (filter) {
                ReviewFilterOption.ALL -> true
                ReviewFilterOption.FIVE -> star == 5
                ReviewFilterOption.FOUR -> star == 4
                ReviewFilterOption.THREE_OR_LESS -> star <= 3
                ReviewFilterOption.THREE -> star == 3
                ReviewFilterOption.TWO -> star == 2
                ReviewFilterOption.ONE -> star == 1
                ReviewFilterOption.MINE -> isReviewOwnedByUser(r, userProfile)
            }
            if (!passesFilter) return@filter false
            if (q.isEmpty()) return@filter true

            r.userName.lowercase(Locale.US).contains(q) ||
                r.city.orEmpty().lowercase(Locale.US).contains(q) ||
                getReviewBody(r).lowercase(Locale.US).contains(q) ||
                r.id.lowercase(Locale.US).contains(q)
        }

        val comparator = Comparator<ReviewItem> { a, b ->
            when (sortMode) {
                ReviewSortMode.HIGHEST -> {
                    val rDiff = b.rating.compareTo(a.rating)
                    if (rDiff != 0) return@Comparator rDiff
                    val tDiff = ChunkMetaUtils.parseVersionTime(b.date)
                        .compareTo(ChunkMetaUtils.parseVersionTime(a.date))
                    if (tDiff != 0) return@Comparator tDiff
                    a.id.compareTo(b.id)
                }

                ReviewSortMode.LOWEST -> {
                    val rDiff = a.rating.compareTo(b.rating)
                    if (rDiff != 0) return@Comparator rDiff
                    val tDiff = ChunkMetaUtils.parseVersionTime(b.date)
                        .compareTo(ChunkMetaUtils.parseVersionTime(a.date))
                    if (tDiff != 0) return@Comparator tDiff
                    a.id.compareTo(b.id)
                }

                ReviewSortMode.NEWEST -> {
                    if (userProfile != null && !userProfile.isGuest) {
                        val aMine = isReviewOwnedByUser(a, userProfile)
                        val bMine = isReviewOwnedByUser(b, userProfile)
                        if (aMine != bMine) {
                            return@Comparator if (aMine) -1 else 1
                        }
                    }
                    val tDiff = ChunkMetaUtils.parseVersionTime(b.date)
                        .compareTo(ChunkMetaUtils.parseVersionTime(a.date))
                    if (tDiff != 0) return@Comparator tDiff
                    a.id.compareTo(b.id)
                }
            }
        }

        return filtered.distinctBy { it.id }.sortedWith(comparator)
    }

    fun formatAbsoluteReviewDate(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val ms = ChunkMetaUtils.parseVersionTime(value)
        if (ms <= 0L) return ""
        return try {
            val sdf = SimpleDateFormat("MMM d, yyyy", Locale.US)
            sdf.timeZone = TimeZone.getDefault()
            sdf.format(Date(ms))
        } catch (_: Exception) {
            ""
        }
    }

    fun formatRelativeReviewDate(
        value: String?,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (value.isNullOrBlank()) return ""
        val ms = ChunkMetaUtils.parseVersionTime(value)
        if (ms <= 0L) return ""
        val diffMs = nowMs - ms
        if (diffMs < 0L) return formatAbsoluteReviewDate(value)

        val minutes = diffMs / 60_000L
        if (minutes < 1L) return "Just now"
        if (minutes < 60L) return "${minutes}m ago"
        val hours = minutes / 60L
        if (hours < 24L) return "${hours}h ago"
        val days = hours / 24L
        if (days == 1L) return "Yesterday"
        if (days < 7L) return "${days}d ago"
        if (days < 30L) return "${days / 7L}w ago"
        return formatAbsoluteReviewDate(value)
    }

    fun containsArabicOrUrduScript(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        return ARABIC_URDU_SCRIPT_REGEX.containsMatchIn(text)
    }

    fun getReviewerInitials(name: String?): String {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return "U"
        if (containsArabicOrUrduScript(clean)) {
            val cp = clean.codePointAt(0)
            return String(Character.toChars(cp))
        }
        val parts = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return "U"
        if (parts.size == 1) {
            val cp = parts[0].codePointAt(0)
            return String(Character.toChars(cp)).uppercase(Locale.US)
        }
        val first = String(Character.toChars(parts.first().codePointAt(0)))
        val second = String(Character.toChars(parts.last().codePointAt(0)))
        val combined = (first + second).trim()
        return if (combined.isNotEmpty()) combined.uppercase(Locale.US) else "U"
    }

    fun getAvatarToneIndex(seed: String?, totalTones: Int = 5): Int {
        val str = seed?.trim()?.lowercase(Locale.US).orEmpty()
        if (str.isEmpty() || totalTones <= 1) return 0
        var hash = 0L
        for (ch in str) {
            hash = ((hash * 31L) + ch.code.toLong()) and 0xFFFFFFFFL
        }
        return max(0, abs((hash % totalTones.toLong()).toInt()))
    }

    fun shouldShowCitySeparately(city: String?, userName: String?): Boolean {
        val cleanCity = city?.trim().orEmpty()
        if (cleanCity.length < 2) return false
        val cleanName = userName?.trim()?.lowercase(Locale.US).orEmpty()
        if (cleanName.isEmpty()) return true
        val cityLower = cleanCity.lowercase(Locale.US)
        val firstName = cleanName.split(Regex("\\s+")).firstOrNull().orEmpty()
        if (cityLower == cleanName || (firstName.length >= 3 && cityLower == firstName)) {
            return false
        }
        return true
    }

    fun appendQuickReviewPrompt(
        currentText: String,
        prompt: String,
        maxLen: Int = MAX_REVIEW_LENGTH
    ): String {
        val cleanCurrent = currentText.trim()
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return currentText
        if (cleanCurrent.lowercase(Locale.US).contains(cleanPrompt.lowercase(Locale.US))) {
            return currentText
        }
        val next = if (cleanCurrent.isNotEmpty()) {
            val sep = if (cleanCurrent.endsWith(".")) " " else ", "
            "$cleanCurrent$sep$cleanPrompt"
        } else {
            cleanPrompt
        }
        return next.take(maxLen)
    }

    fun exactStarFilter(stars: Int): ReviewFilterOption = when (stars) {
        5 -> ReviewFilterOption.FIVE
        4 -> ReviewFilterOption.FOUR
        3 -> ReviewFilterOption.THREE
        2 -> ReviewFilterOption.TWO
        1 -> ReviewFilterOption.ONE
        else -> ReviewFilterOption.ALL
    }

    fun filterOptionToExactStar(filter: ReviewFilterOption): Int? = when (filter) {
        ReviewFilterOption.FIVE -> 5
        ReviewFilterOption.FOUR -> 4
        ReviewFilterOption.THREE -> 3
        ReviewFilterOption.TWO -> 2
        ReviewFilterOption.ONE -> 1
        else -> null
    }
}
