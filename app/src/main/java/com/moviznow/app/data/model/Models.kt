package com.moviznow.app.data.model

import androidx.compose.runtime.Immutable
import com.moviznow.app.data.util.ZipVideoEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Immutable
@Serializable
data class ContentItem(
    val id: String,
    val chunkId: String = "",
    val type: String = if (chunkId.removePrefix("content_chunk_").startsWith("series", ignoreCase = true) || chunkId.contains("series", ignoreCase = true)) "series" else "movie",
    val title: String = "",
    val secondTitle: String = "",
    val description: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val trailerUrl: String = "",
    val sampleUrl: String = "",
    val trailers: List<TrailerItem> = emptyList(),
    val year: Int = 0,
    val runtime: String = "",
    val releaseDate: String = "",
    val country: String = "",
    val rating: String = "",
    val imdbUrl: String = "",
    val imdbId: String = "",
    val quality: String = "",
    val qualityColor: String = "",
    val ottPlatform: String = "",
    val status: String = "published",
    val isUpcoming: Boolean = false,
    val subtitles: Boolean = false,
    val genres: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val movieLinks: List<StreamLink> = emptyList(),
    val seasons: List<SeasonItem> = emptyList(),
    val order: Long = 0L,
    val isFree: Boolean = false,
    val hasSample: Boolean = sampleUrl.isNotBlank()
)

@Immutable
@Serializable
data class StreamLink(
    val id: String = "",
    val name: String = "",
    val url: String = "",
    val size: String = "",
    val unit: String = "MB",
    val isSample: Boolean = false,
    val hasLink: Boolean = url.isNotBlank(),
    val hasTelegram: Boolean = false,
    val linkIndex: Int? = null,
    val isFullSeasonMKV: Boolean = false
) {
    val isPlayable: Boolean
        get() = hasLink || url.isNotBlank()
}

@Immutable
@Serializable
data class SeasonItem(
    val seasonNumber: Int,
    val title: String = "Season $seasonNumber",
    val year: Int? = null,
    val trailerUrl: String = "",
    val episodes: List<EpisodeItem> = emptyList(),
    val id: String = "s_$seasonNumber",
    val isUpcoming: Boolean = false,
    val seasonZipLinks: List<StreamLink> = emptyList(),
    val seasonMkvLinks: List<StreamLink> = emptyList(),
    val hasFolderLink: Boolean = false
)

@Immutable
@Serializable
data class EpisodeItem(
    val episodeNumber: Int,
    val title: String = "Episode $episodeNumber",
    val description: String = "",
    val duration: String = "",
    val airDate: String = "",
    val isUpcoming: Boolean = false,
    val links: List<StreamLink> = emptyList(),
    val id: String = "ep_$episodeNumber"
)

@Immutable
@Serializable
data class TrailerItem(
    val id: String = "",
    val url: String = "",
    val title: String = "",
    val seasonNumber: Int? = null
)

@Immutable
@Serializable
data class GenreItem(
    val id: String,
    val name: String,
    val order: Int = 0
)

@Immutable
@Serializable
data class LanguageItem(
    val id: String,
    val name: String,
    val order: Int = 0
)

@Immutable
@Serializable
data class QualityItem(
    val id: String,
    val name: String,
    val order: Int = 0,
    val color: String = "#10b981"
)

@Immutable
@Serializable
data class CollectionItem(
    val id: String,
    val title: String,
    val description: String = "",
    val contentIds: List<String> = emptyList(),
    val order: Int = 0
)

@Immutable
@Serializable
data class ReviewItem(
    val id: String = "",
    val userId: String = "",
    val userName: String = "Anonymous",
    val userEmail: String = "",
    val rating: Int = 5,
    val comment: String = "",
    val date: String = "",
    val city: String? = null
) {
    val text: String get() = comment
}

@Immutable
@Serializable
data class WebDeviceInfo(
    val osVersion: String = "Unknown",
    val deviceName: String = "Unknown",
    val model: String = "Unknown",
    val osName: String = "Unknown",
    val osType: String = "desktop",
    val ram: String = "Unknown",
    val rom: String = "Unknown"
)

@Immutable
@Serializable
data class AndroidDeviceInfo(
    val androidVersion: String = "Unknown",
    val deviceName: String = "Unknown",
    val model: String = "Unknown",
    val osName: String = "Android",
    val ram: String = "Unknown",
    val rom: String = "Unknown"
)

@Immutable
@Serializable
data class UserDeviceMap(
    val web: WebDeviceInfo? = null,
    val android: AndroidDeviceInfo? = null,
    val os: String? = null,
    val model: String? = null,
    val type: String? = null
)

@Immutable
@Serializable
data class CompactUserReviewEntry(
    val u: String = "",
    val t: String = "",
    val r: Int = 5
)

@Immutable
data class UserProfile(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val photoURL: String = "",
    val role: String = "user", // "user", "basic", "vip", "owner", "admin"
    val status: String = "pending", // "active", "pending", "expired", "suspended"
    val expiryDate: String? = null,
    val assignedContent: List<String> = emptyList(),
    val favorites: List<String> = emptyList(),
    val watchLater: List<String> = emptyList(),
    val watched: List<String> = emptyList(),
    val upcomingSubscriptions: List<String> = emptyList(),
    val trialActivated: Boolean = false,
    val phone: String = "",
    val city: String = "",
    val dateOfBirth: String = "",
    val gender: String = "",
    val hasPassword: Boolean = false,
    val requirePasswordReset: Boolean = false,
    val isGoogleUser: Boolean = false,
    val provider: String = "",
    val notification: String = "yes",
    val isFcmDisabled: Boolean = false,
    val fcmToken: String? = null,
    val lastNotificationCheck: String? = null,
    val notificationPreferences: Map<String, Any>? = null,
    val reviews: Map<String, CompactUserReviewEntry> = emptyMap(),
    val ru: String = "",
    val movieRequests: List<MovieRequestRecord> = emptyList(),
    val reported_links: List<ReportedLinkRecord> = emptyList(),
    val orders: List<OrderRecord> = emptyList(),
    val clickHistory: List<ClickHistoryEntry> = emptyList(),
    val timeSpent: Long = 0L,
    val android_timeSpent: Long = 0L,
    val device: UserDeviceMap? = null,
    val conshare: Boolean = false,
    val android: Boolean = true
) {
    val isGuest: Boolean
        get() = com.moviznow.app.util.RoleUtils.isGuestUser(this)

    val effectiveStatus: String
        get() = com.moviznow.app.util.RoleUtils.getEffectiveStatus(this)

    val isExpired: Boolean
        get() = com.moviznow.app.util.RoleUtils.isUserExpired(expiryDate, role, email)

    val isVip: Boolean
        get() {
            val cleanRole = role.lowercase().trim()
            return (cleanRole == "vip" || cleanRole == "owner" || cleanRole == "admin") && effectiveStatus == "active"
        }

    val isSubscribed: Boolean
        get() {
            val cleanRole = role.lowercase().trim()
            return (cleanRole == "vip" || cleanRole == "basic" || cleanRole == "owner" || cleanRole == "admin") && effectiveStatus == "active"
        }

    val isPendingStandardUser: Boolean
        get() = !isGuest &&
            role.trim().equals("user", ignoreCase = true) &&
            (status.trim().equals("pending", ignoreCase = true) || effectiveStatus.trim().equals("pending", ignoreCase = true))
}

@Serializable
data class MovieRequestRecord(
    val id: String = "",
    val title: String = "",
    val type: String = "movie", // "movie" or "series"
    val year: String? = null,
    val status: String = "pending", // "pending", "added", "rejected"
    val createdAt: String = "",
    val contentId: String? = null
)

@Serializable
data class ReportedLinkRecord(
    val id: String = "",
    val clid: String = "",
    val userId: String = "",
    val userName: String = "",
    val contentId: String = "",
    val contentTitle: String = "",
    val contentType: String = "movie",
    val linkId: String = "",
    val linkName: String? = null,
    val linkUrl: String? = null,
    val status: String = "pending",
    val platform: String = "a",
    val createdAt: String = "",
    val updatedAt: String = ""
)

@Immutable
@Serializable
data class ClickHistoryEntry(
    val id: String = "unknown",
    val label: String = "",
    val title: String = "",
    val clicks: Int = 1,
    val links: Map<String, Int> = emptyMap(),
    val lastClickedAt: String? = null,
    val platform: String = "android"
)

@Serializable
data class OrderRecord(
    val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val userEmail: String = "",
    val userRole: String = "user",
    val phone: String = "",
    val type: String = "membership", // "membership" or "content"
    val planRole: String = "vip",
    val amount: Int = 0,
    val months: Int = 1,
    val planName: String = "",
    val status: String = "pending", // "pending", "approved", "declined", "cancelled"
    val trxId: String = "",
    val accountTitle: String = "",
    val accountNumberLast4: String = "",
    val paymentDateTime: String = "",
    val paymentScreenshotUrl: String? = null,
    val senderBank: String = "",
    val paymentMethodId: String? = null,
    val paymentMethodName: String = "",
    val scrnsht: String = "no",
    val items: List<OrderItemRecord> = emptyList(),
    val createdAt: String = ""
)

@Serializable
data class OrderItemRecord(
    val contentId: String = "",
    val title: String = "",
    val type: String = "movie", // "movie" or "season"
    val seasonNumber: Int? = null,
    val seasonId: String? = null,
    val price: Int = 50
)

data class MembershipPlan(
    val id: String,
    val name: String,
    val badge: String,
    val durationDays: Int,
    val pricePkr: Int,
    val role: String,
    val features: List<String>,
    val isPopular: Boolean = false
)

enum class ExtractionFailureReason {
    NONE,
    SERVERS_MISSING,
    NETWORK_ERROR,
    BACKEND_ERROR,
    CLOUDFLARE_BLOCKED
}

data class ExtractionResult(
    val originalUrl: String,
    val directUrl: String? = null,
    val candidates: List<CandidateLink> = emptyList(),
    val title: String = "",
    val size: String = "",
    val isSuccess: Boolean = false,
    val errorMessage: String? = null,
    val failureReason: ExtractionFailureReason = ExtractionFailureReason.NONE
)

data class CandidateLink(
    val text: String,
    val url: String
)

@Immutable
data class PlayerQualityOption(
    val id: String,
    val label: String,
    val qualityName: String,
    val sizeText: String = "",
    val rawUrl: String,
    val resolvedUrl: String? = null,
    val candidates: List<CandidateLink> = emptyList(),
    val isDownloaded: Boolean = false,
    val zipTaskId: String = "",
    val zipFilePath: String = "",
    val zipEntryName: String = "",
    val zipQualityLabel: String = "",
    val zipSeriesTitle: String = "",
    val slotScope: String = "",
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val linkIndex: Int? = null
)

@Immutable
data class InAppPlaybackSession(
    val contentKey: String,
    val content: ContentItem? = null,
    val seasonNumber: Int? = null,
    val episode: EpisodeItem? = null,
    val title: String,
    val streamUrl: String,
    val posterUrl: String = "",
    val selectedLinkId: String = "",
    val selectedQualityLabel: String = "",
    val qualityOptions: List<PlayerQualityOption> = emptyList(),
    val candidates: List<CandidateLink> = emptyList(),
    val accessibleSeasonNumbers: Set<Int>? = null,
    val isFullSeasonMkv: Boolean = false,
    val zipTaskId: String = "",
    val zipFilePath: String = "",
    val zipQualityLabel: String = "",
    val zipSeriesTitle: String = "",
    val zipEntries: List<ZipVideoEntry> = emptyList()
)

data class CatalogSyncResult(
    val isSuccess: Boolean,
    val itemCount: Int = 0,
    val message: String = "",
    val isUpToDate: Boolean = false,
    val exportedAt: String = "",
    val exportedAtPkt: String = ""
)

@Serializable
data class ChunkRemoteEntry(
    val id: String = "",
    val updatedAt: String = "",
    val count: Int = 0,
    val path: String = ""
)

@Serializable
data class ContentVersionInfo(
    val exportedAt: String = "",
    val exportedAtPkt: String = "",
    val version: String = "",
    val catalogVersion: String = "",
    val collectionsVersion: String = "",
    val reviewsVersion: String = "",
    val catalogUrl: String = "",
    val collectionsUrl: String = "",
    val reviewsUrl: String = "",
    val chunksSyncedAt: String = "",
    val chunksSyncedAtPkt: String = "",
    val metadataVersion: String = "",
    val metadataPath: String = "data/chunks/metadata.json",
    val collectionsPath: String = "data/chunks/collections.json",
    val reviewsPath: String = "data/chunks/reviews.json",
    val chunkEntries: Map<String, ChunkRemoteEntry> = emptyMap(),
    val playStoreVersion: String = "",
    val playStoreVersionCode: Int = 0,
    val playStoreWhatsNew: String = "",
    val playStoreUrl: String = "",
    val playStoreUpdatedAtPkt: String = "",
    val etag: String = "",
    val notModified: Boolean = false
)

@Immutable
data class PlayStoreUpdateInfo(
    val installedVersion: String = "",
    val installedVersionCode: Int = 0,
    val playStoreVersion: String = "",
    val playStoreVersionCode: Int = 0,
    val whatsNew: String = "",
    val playStoreUrl: String = "https://play.google.com/store/apps/details?id=com.moviznow.app",
    val updatedAtPkt: String = ""
)


data class WhitelistedPhoneRecord(
    val isWhitelisted: Boolean = false,
    val standardizedPhone: String = "",
    val uid: String? = null,
    val authEmail: String? = null,
    val phoneUser: UserProfile? = null
)

@Serializable
data class InAppNotification(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val type: String = "movie", // "movie", "series", "general", "membership"
    val contentId: String? = null,
    val posterUrl: String? = null,
    val buttonUrl: String? = null,
    val buttonLabel: String? = null,
    val targetAudience: String? = null,
    val targetUserId: String? = null,
    val targetUserIds: List<String> = emptyList(),
    val createdAt: String = ""
)


