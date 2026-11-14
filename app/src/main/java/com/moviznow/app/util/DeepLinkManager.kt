package com.moviznow.app.util

import android.content.Intent
import android.net.Uri
import android.os.Bundle

sealed class DeepLinkDestination {
    data class Content(val id: String, val contentType: String? = null) : DeepLinkDestination()
    data class Collection(val collectionId: String) : DeepLinkDestination()
    data class HomeView(val view: String, val query: String? = null) : DeepLinkDestination()
    data class Screen(val route: String, val planId: String? = null) : DeepLinkDestination()
    data class ExternalUrl(val url: String) : DeepLinkDestination()
    object None : DeepLinkDestination()
}

/**
 * Parses universal links, in-app MovizNow.com links, custom moviznow:// links,
 * and FCM push notification payloads for MovizNow.
 */
object DeepLinkManager {

    private val KNOWN_PLAN_IDS = setOf(
        "1m", "3m", "6m", "1y", "2y",
        "basic_1m", "basic_3m", "basic_6m", "basic_1y"
    )

    private val IGNORED_CLICK_ACTIONS = setOf(
        "FLUTTER_NOTIFICATION_CLICK",
        "MAIN_ACTIVITY",
        "OPEN_APP",
        "DEFAULT",
        "android.intent.action.MAIN"
    )

    private fun isMovizNowHost(host: String): Boolean {
        val h = host.lowercase().trim()
        return h == "moviznow.com" || h == "www.moviznow.com" || h == "app.moviznow.com"
    }

    /**
     * Parses any string URL, domain-only link (MovizNow.com/plans), relative path (/movie/123),
     * query-only string (?v=tr), or route token (trending, plans, etc.).
     */
    fun parseLink(raw: String?): DeepLinkDestination {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return DeepLinkDestination.None

        val normalized = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("moviznow://", ignoreCase = true) -> trimmed

            trimmed.startsWith("moviznow.com", ignoreCase = true) ||
            trimmed.startsWith("www.moviznow.com", ignoreCase = true) ||
            trimmed.startsWith("app.moviznow.com", ignoreCase = true) -> "https://$trimmed"

            trimmed.startsWith("?") -> "https://moviznow.com/$trimmed"
            trimmed.startsWith("/") -> "https://moviznow.com$trimmed"
            trimmed.contains("://") -> trimmed // other external custom scheme
            else -> "https://moviznow.com/$trimmed"
        }

        val uri = try {
            Uri.parse(normalized)
        } catch (_: Exception) {
            null
        }
        return parseUri(uri)
    }

    fun parseUri(uri: Uri?): DeepLinkDestination {
        if (uri == null) return DeepLinkDestination.None

        val scheme = uri.scheme?.lowercase() ?: ""
        val host = uri.host?.lowercase() ?: ""

        // Non-MovizNow HTTP/HTTPS links open externally
        if ((scheme == "http" || scheme == "https") && host.isNotBlank() && !isMovizNowHost(host)) {
            return DeepLinkDestination.ExternalUrl(uri.toString())
        }

        // Custom external schemes (e.g., whatsapp://, tg://, mailto:, tel:)
        if (scheme.isNotBlank() && scheme != "http" && scheme != "https" && scheme != "moviznow") {
            return DeepLinkDestination.ExternalUrl(uri.toString())
        }

        // Normalize path segments across https://moviznow.com/... and moviznow://...
        val rawPathSegments = uri.pathSegments.filter { it.isNotBlank() }
        val segments = if (scheme == "moviznow" && host.isNotBlank() && host != "open" && host != "app") {
            listOf(host) + rawPathSegments
        } else {
            rawPathSegments
        }

        // 1. Check content ID query parameters first (e.g. ?id=..., ?contentId=..., ?movieId=..., ?seriesId=...)
        val queryContentId = uri.getQueryParameter("contentId")
            ?: uri.getQueryParameter("content_id")
            ?: uri.getQueryParameter("movieId")
            ?: uri.getQueryParameter("seriesId")
            ?: uri.getQueryParameter("titleId")
            ?: uri.getQueryParameter("id")
        if (!queryContentId.isNullOrBlank()) {
            val contentType = uri.getQueryParameter("type") ?: uri.getQueryParameter("contentType")
            return DeepLinkDestination.Content(queryContentId.trim(), contentType)
        }

        // 2. Check collection query parameters (?c=..., ?collection=..., ?collectionId=..., ?col=...)
        val queryCollectionId = uri.getQueryParameter("c")
            ?: uri.getQueryParameter("collectionId")
            ?: uri.getQueryParameter("collection_id")
            ?: uri.getQueryParameter("collection")
            ?: uri.getQueryParameter("col")
        if (!queryCollectionId.isNullOrBlank()) {
            return mapCollectionIdentifier(queryCollectionId.trim())
        }

        // 3. Check view query parameters (?v=tr, ?v=na, ?view=trending, etc.)
        val queryView = uri.getQueryParameter("v") ?: uri.getQueryParameter("view")
        if (!queryView.isNullOrBlank()) {
            val mapped = mapViewToken(queryView)
            if (mapped != DeepLinkDestination.None) return mapped
        }

        // 4. Check search query (?search=..., ?q=..., ?query=...)
        val searchQuery = uri.getQueryParameter("search")
            ?: uri.getQueryParameter("q")
            ?: uri.getQueryParameter("query")
        if (!searchQuery.isNullOrBlank()) {
            return DeepLinkDestination.HomeView("search", query = searchQuery.trim())
        }

        // 5. Check explicit plan selection (?plan=1y, ?planId=1y)
        val queryPlanId = uri.getQueryParameter("plan") ?: uri.getQueryParameter("planId")
        if (!queryPlanId.isNullOrBlank()) {
            return DeepLinkDestination.Screen("top_up", planId = queryPlanId.trim())
        }

        // 6. Check category type filter (?type=movie, ?type=series) when no content ID is present
        val queryType = uri.getQueryParameter("type")?.lowercase()?.trim()
        if (queryType == "movie" || queryType == "movies") {
            return DeepLinkDestination.HomeView("movies")
        } else if (queryType == "series" || queryType == "tv" || queryType == "shows") {
            return DeepLinkDestination.HomeView("series")
        }

        if (segments.isEmpty()) {
            return DeepLinkDestination.HomeView("home")
        }

        val first = segments[0].lowercase().trim()

        // 7. Multi-segment paths (/movie/:id, /collection/:id, /top-up/:planId, etc.)
        if (segments.size >= 2) {
            val second = segments[1].trim()
            when (first) {
                "movie", "movies", "series", "details", "watch", "play", "title", "content" -> {
                    if (second.isNotBlank()) {
                        val cType = when {
                            first.startsWith("series") -> "series"
                            first.startsWith("movie") -> "movie"
                            else -> null
                        }
                        return DeepLinkDestination.Content(second, cType)
                    }
                }
                "collection", "collections", "col", "c" -> {
                    if (second.isNotBlank()) {
                        return mapCollectionIdentifier(second)
                    }
                }
                "top-up", "topup", "checkout", "buy" -> {
                    return DeepLinkDestination.Screen("top_up", planId = second.takeIf { it.isNotBlank() })
                }
                "plans", "membership", "plan", "vip", "subscribe", "pricing" -> {
                    return if (KNOWN_PLAN_IDS.contains(second.lowercase())) {
                        DeepLinkDestination.Screen("top_up", planId = second.lowercase())
                    } else {
                        DeepLinkDestination.Screen("membership")
                    }
                }
                "terms-of-service", "terms" -> return DeepLinkDestination.Screen("terms")
                "privacy-policy", "privacy" -> return DeepLinkDestination.Screen("privacy")
                "vip-trial", "trial" -> return DeepLinkDestination.Screen("membership")
                "free-movies", "freemovies", "free" -> return DeepLinkDestination.Screen("free")
                "trending", "trending-now", "trending_now" -> return DeepLinkDestination.HomeView("trending")
                "newly-added", "newly_added", "latest" -> return DeepLinkDestination.HomeView("newly_added")
            }
        }

        // 8. Single segment paths
        return mapSingleSegment(segments[0], queryPlanId)
    }

    private fun mapCollectionIdentifier(rawId: String): DeepLinkDestination {
        val id = rawId.trim()
        return when (id.lowercase()) {
            "tr", "trending", "trending-now", "trending_now", "scroll_trending" ->
                DeepLinkDestination.HomeView("trending")
            "na", "newly_added", "newly-added", "newlyadded", "scroll_newly_added" ->
                DeepLinkDestination.HomeView("newly_added")
            "cs", "coming-soon", "coming_soon", "comingsoon", "upcoming" ->
                DeepLinkDestination.HomeView("coming_soon")
            "all", "all_collections", "collections" ->
                DeepLinkDestination.HomeView("all_collections")
            else -> DeepLinkDestination.Collection(id)
        }
    }

    private fun mapViewToken(rawView: String): DeepLinkDestination {
        return when (rawView.lowercase().trim()) {
            "tr", "trending", "trending_now", "trending-now" ->
                DeepLinkDestination.HomeView("trending")
            "na", "newly_added", "newly-added", "newlyadded", "new", "latest", "recent" ->
                DeepLinkDestination.HomeView("newly_added")
            "cs", "coming_soon", "coming-soon", "comingsoon", "upcoming" ->
                DeepLinkDestination.HomeView("coming_soon")
            "col", "collections", "all_collections", "all-collections", "curated" ->
                DeepLinkDestination.HomeView("all_collections")
            "movies", "movie" ->
                DeepLinkDestination.HomeView("movies")
            "series", "web-series", "web_series", "tv", "shows" ->
                DeepLinkDestination.HomeView("series")
            "free", "freemovies", "free-movies" ->
                DeepLinkDestination.Screen("free")
            "plans", "membership", "vip", "subscribe", "pricing" ->
                DeepLinkDestination.Screen("membership")
            "home" ->
                DeepLinkDestination.HomeView("home")
            else -> DeepLinkDestination.None
        }
    }

    private fun mapSingleSegment(rawSegment: String, planId: String? = null): DeepLinkDestination {
        val segment = rawSegment.lowercase().trim()

        return when (segment) {
            "home", "" -> DeepLinkDestination.HomeView("home")
            "trending", "trending-now", "trending_now", "tr" -> DeepLinkDestination.HomeView("trending")
            "newly-added", "newly_added", "newlyadded", "latest", "new", "na" -> DeepLinkDestination.HomeView("newly_added")
            "coming-soon", "coming_soon", "comingsoon", "upcoming" -> DeepLinkDestination.HomeView("coming_soon")
            "collections", "all-collections", "all_collections", "curated" -> DeepLinkDestination.HomeView("all_collections")
            "movies" -> DeepLinkDestination.HomeView("movies")
            "series", "web-series", "web_series", "tv-shows", "shows" -> DeepLinkDestination.HomeView("series")
            "notifications", "notification" -> DeepLinkDestination.HomeView("notifications")
            "login", "signin", "sign-in", "reset-password", "auth" -> DeepLinkDestination.Screen("login")
            "watch-later", "watchlater", "watchlist" -> DeepLinkDestination.Screen("watch_later")
            "favorites", "favs", "favourite", "favourites" -> DeepLinkDestination.Screen("favorites")
            "freemovies", "free-movies", "free_movies", "free" -> DeepLinkDestination.Screen("free")
            "membership", "plans", "plan", "vip", "subscribe", "pricing", "trial", "vip-trial" ->
                DeepLinkDestination.Screen("membership")
            "top-up", "topup", "top_up", "buy-plan" ->
                DeepLinkDestination.Screen("top_up", planId = planId)
            "cart" -> DeepLinkDestination.Screen("cart")
            "settings", "account-settings", "account_settings", "profile" -> DeepLinkDestination.Screen("account_settings")
            "reviews" -> DeepLinkDestination.Screen("reviews")
            "about" -> DeepLinkDestination.Screen("about")
            "contact", "support", "help", "requests", "request" -> DeepLinkDestination.Screen("contact")
            "terms", "terms-of-service" -> DeepLinkDestination.Screen("terms")
            "privacy", "privacy-policy" -> DeepLinkDestination.Screen("privacy")
            else -> {
                // Static MovizNow content route (e.g., moviznow.com/c_123 or moviznow.com/12345)
                DeepLinkDestination.Content(rawSegment.trim())
            }
        }
    }

    /**
     * Resolves a DeepLinkDestination directly from an Intent's data URI and/or FCM extras bundle.
     * Supports both foreground/custom PendingIntents (intent.data) and Android system-tray
     * background FCM notification launches (remoteMessage.data placed in intent.extras).
     */
    fun resolveDestinationFromIntent(intent: Intent?): DeepLinkDestination {
        if (intent == null) return DeepLinkDestination.None

        // 1. Check intent.data URI if it points to something meaningful
        intent.data?.let { uri ->
            val parsed = parseUri(uri)
            if (parsed != DeepLinkDestination.None) {
                return parsed
            }
        }

        // 2. Inspect extras bundle (covers FCM background launches & custom Notification intents)
        val extras = intent.extras ?: return DeepLinkDestination.None
        val map = bundleToStringMap(extras)
        return resolveDestinationFromDataMap(map)
    }

    private fun bundleToStringMap(bundle: Bundle): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (key in bundle.keySet()) {
            val value = bundle.get(key)
            if (value is String && value.isNotBlank()) {
                map[key] = value
            }
        }
        return map
    }

    /**
     * Resolves a DeepLinkDestination from an FCM RemoteMessage data map.
     */
    fun resolveDestinationFromDataMap(data: Map<String, String>): DeepLinkDestination {
        if (data.isEmpty()) return DeepLinkDestination.None

        // 1. Direct URL fields from payload
        val urlCandidate = listOf(
            "deep_link_url",
            "url",
            "link",
            "buttonUrl",
            "actionUrl",
            "targetUrl",
            "webUrl",
            "web_url",
            "gcm.notification.link"
        ).firstNotNullOfOrNull { key -> data[key]?.trim()?.takeIf { it.isNotEmpty() } }

        if (!urlCandidate.isNullOrBlank()) {
            val parsed = parseLink(urlCandidate)
            if (parsed != DeepLinkDestination.None) return parsed
        }

        // 2. click_action if it looks like a URL, path, or MovizNow route (ignoring generic Android constants)
        val clickAction = data["click_action"]?.trim()
        if (!clickAction.isNullOrBlank() &&
            clickAction !in IGNORED_CLICK_ACTIONS &&
            !clickAction.startsWith("com.moviznow") &&
            (clickAction.contains("/") || clickAction.contains(".") || clickAction.contains("?"))
        ) {
            val parsed = parseLink(clickAction)
            if (parsed != DeepLinkDestination.None) return parsed
        }

        val payloadType = (data["contentType"] ?: data["type"] ?: "").lowercase().trim()
        val explicitPlanId = (data["planId"] ?: data["plan"])?.trim()?.takeIf { it.isNotEmpty() }

        // 3. Explicit content ID keys
        val explicitContentId = listOf("contentId", "content_id", "movieId", "seriesId", "titleId")
            .firstNotNullOfOrNull { key -> data[key]?.trim()?.takeIf { it.isNotEmpty() } }
        if (!explicitContentId.isNullOrBlank()) {
            return DeepLinkDestination.Content(explicitContentId, payloadType.takeIf { it == "movie" || it == "series" })
        }

        // 4. Explicit collection keys
        val explicitCollectionId = listOf("collectionId", "collection_id", "collection", "c")
            .firstNotNullOfOrNull { key -> data[key]?.trim()?.takeIf { it.isNotEmpty() } }
        if (!explicitCollectionId.isNullOrBlank()) {
            return mapCollectionIdentifier(explicitCollectionId)
        }

        // 5. Generic "id" paired with type
        val genericId = data["id"]?.trim()?.takeIf { it.isNotEmpty() }
        if (!genericId.isNullOrBlank()) {
            return if (payloadType == "collection" || payloadType == "col") {
                mapCollectionIdentifier(genericId)
            } else {
                DeepLinkDestination.Content(genericId, payloadType.takeIf { it == "movie" || it == "series" })
            }
        }

        // 6. Explicit view flag (v / view: tr, trending, na, newly_added, etc.)
        val explicitView = (data["v"] ?: data["view"])?.trim()?.takeIf { it.isNotEmpty() }
        if (!explicitView.isNullOrBlank()) {
            val mapped = mapViewToken(explicitView)
            if (mapped != DeepLinkDestination.None) return mapped
        }

        // 7. Explicit screen / route / page / target / plan
        val explicitRoute = listOf("route", "screen", "page", "target")
            .firstNotNullOfOrNull { key -> data[key]?.trim()?.takeIf { it.isNotEmpty() } }
        if (!explicitRoute.isNullOrBlank()) {
            val parsed = parseLink(
                if (explicitPlanId != null && (explicitRoute.equals("top_up", true) || explicitRoute.equals("top-up", true))) {
                    "/top-up/$explicitPlanId"
                } else {
                    explicitRoute
                }
            )
            if (parsed != DeepLinkDestination.None) return parsed
        }

        if (!explicitPlanId.isNullOrBlank()) {
            return DeepLinkDestination.Screen("top_up", planId = explicitPlanId)
        }

        // 8. Search query payload
        val searchQuery = (data["search"] ?: data["q"] ?: data["query"])?.trim()?.takeIf { it.isNotEmpty() }
        if (!searchQuery.isNullOrBlank()) {
            return DeepLinkDestination.HomeView("search", query = searchQuery)
        }

        // 9. Type-based routes when no ID is provided (e.g. type="membership", "plans", "trending", "newly_added")
        if (payloadType.isNotBlank() && payloadType != "general" && payloadType != "movie" && payloadType != "series") {
            val mapped = parseLink(payloadType)
            if (mapped != DeepLinkDestination.None) return mapped
        }

        return DeepLinkDestination.None
    }

    /**
     * Converts any resolved DeepLinkDestination back into a canonical MovizNow URI for Intent.data.
     */
    fun toCanonicalUri(destination: DeepLinkDestination): Uri? {
        return when (destination) {
            is DeepLinkDestination.Content -> {
                val prefix = when (destination.contentType?.lowercase()) {
                    "series" -> "series/"
                    "movie" -> "movie/"
                    else -> ""
                }
                Uri.parse("https://moviznow.com/$prefix${Uri.encode(destination.id)}")
            }
            is DeepLinkDestination.Collection -> {
                Uri.parse("https://moviznow.com/?c=${Uri.encode(destination.collectionId)}")
            }
            is DeepLinkDestination.HomeView -> {
                when (destination.view) {
                    "trending" -> Uri.parse("https://moviznow.com/?v=tr")
                    "newly_added" -> Uri.parse("https://moviznow.com/?v=na")
                    "coming_soon" -> Uri.parse("https://moviznow.com/?v=cs")
                    "all_collections" -> Uri.parse("https://moviznow.com/collections")
                    "movies" -> Uri.parse("https://moviznow.com/movies")
                    "series" -> Uri.parse("https://moviznow.com/series")
                    "search" -> Uri.parse("https://moviznow.com/?search=${Uri.encode(destination.query.orEmpty())}")
                    "notifications" -> Uri.parse("https://moviznow.com/notifications")
                    else -> Uri.parse("https://moviznow.com/")
                }
            }
            is DeepLinkDestination.Screen -> {
                when (destination.route) {
                    "top_up" -> {
                        val suffix = if (!destination.planId.isNullOrBlank()) "?plan=${Uri.encode(destination.planId)}" else ""
                        Uri.parse("https://moviznow.com/top-up$suffix")
                    }
                    "membership" -> Uri.parse("https://moviznow.com/plans")
                    "watch_later" -> Uri.parse("https://moviznow.com/watch-later")
                    "account_settings" -> Uri.parse("https://moviznow.com/settings")
                    "free" -> Uri.parse("https://moviznow.com/free")
                    else -> Uri.parse("https://moviznow.com/${Uri.encode(destination.route)}")
                }
            }
            is DeepLinkDestination.ExternalUrl -> Uri.parse(destination.url)
            is DeepLinkDestination.None -> null
        }
    }
}
