package com.moviznow.app.data.extractor

import com.moviznow.app.util.MovizNowDomains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves GoFile links (`https://gofile.io/d/<id>`) into direct downloadable/streamable CDN URLs
 * (`https://cold-*.gofile.io/download/web/...`) paired with the exact guest `accountToken` cookie
 * required by GoFile's CDN servers.
 *
 * Also maintains an in-memory session cache so both [com.moviznow.app.data.download.InAppDownloadManager]
 * and [com.moviznow.app.data.player.MovizPlaybackService] automatically send the matching
 * `Cookie: accountToken=...`, `Referer`, and `User-Agent` headers.
 */
object GofileResolver {

    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val DEFAULT_LANG = "en-US"
    private const val WT_WINDOW_SECONDS = 14400L
    private const val SESSION_CACHE_TTL_MS = 20 * 60 * 1000L
    private const val SALT_CACHE_TTL_MS = 6 * 60 * 60 * 1000L

    data class GofileSession(
        val pageUrl: String,
        val contentId: String,
        val directUrl: String,
        val accountToken: String,
        val userAgent: String,
        val fileName: String,
        val sizeBytes: Long,
        val mimeType: String,
        val resolvedAtMs: Long = System.currentTimeMillis()
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val contentIdRegex = Regex(
        """gofile\.io/d/([a-zA-Z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    // Keyed by contentId (for page lookups) and by directUrl (for header injection in downloader/player)
    private val sessionsByContentId = ConcurrentHashMap<String, GofileSession>()
    private val sessionsByCdnUrl = ConcurrentHashMap<String, GofileSession>()

    @Volatile
    private var cachedWtSalt: Pair<String, Long>? = null

    fun isGofilePageUrl(rawUrl: String?): Boolean {
        val u = rawUrl?.trim().orEmpty()
        if (u.isEmpty()) return false
        return contentIdRegex.containsMatchIn(u)
    }

    fun isGofileCdnUrl(rawUrl: String?): Boolean {
        val lower = rawUrl?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return lower.contains(".gofile.io/download/")
    }

    fun isAnyGofileUrl(rawUrl: String?): Boolean {
        return isGofilePageUrl(rawUrl) || isGofileCdnUrl(rawUrl)
    }

    fun extractContentId(rawUrl: String?): String? {
        val u = rawUrl?.trim().orEmpty()
        if (u.isEmpty()) return null
        val m = contentIdRegex.find(u)
        if (m != null && m.groupValues.size > 1 && m.groupValues[1].isNotBlank()) {
            return m.groupValues[1]
        }
        return null
    }

    fun canonicalPageUrl(rawUrl: String): String {
        val id = extractContentId(rawUrl) ?: return rawUrl.trim()
        return "https://gofile.io/d/$id"
    }

    fun getCachedSessionForPage(pageUrl: String): GofileSession? {
        val id = extractContentId(pageUrl) ?: return null
        val session = sessionsByContentId[id] ?: return null
        return if (System.currentTimeMillis() - session.resolvedAtMs < SESSION_CACHE_TTL_MS) {
            session
        } else {
            null
        }
    }

    fun getSessionForCdnUrl(cdnUrl: String): GofileSession? {
        val clean = cdnUrl.trim()
        if (clean.isEmpty()) return null
        sessionsByCdnUrl[clean]?.let { return it }
        // Fallback match ignoring query string or host rotation
        val pathSegment = clean.substringAfter("/download/", "").substringBefore("?")
        if (pathSegment.isNotBlank()) {
            return sessionsByCdnUrl.values.firstOrNull {
                it.directUrl.contains(pathSegment)
            }
        }
        return null
    }

    fun getHeadersForUrl(url: String): Map<String, String> {
        if (!isGofileCdnUrl(url)) return emptyMap()
        val session = getSessionForCdnUrl(url) ?: return mapOf("Referer" to "https://gofile.io/")
        return mapOf(
            "Cookie" to "accountToken=${session.accountToken}",
            "Referer" to "https://gofile.io/",
            "User-Agent" to session.userAgent
        )
    }

    fun invalidate(urlOrContentId: String) {
        val id = extractContentId(urlOrContentId)
        if (id != null) {
            val removed = sessionsByContentId.remove(id)
            if (removed != null) {
                sessionsByCdnUrl.remove(removed.directUrl)
            }
        }
        sessionsByCdnUrl.remove(urlOrContentId.trim())?.let {
            sessionsByContentId.remove(it.contentId)
        }
    }

    private fun storeSession(session: GofileSession): GofileSession {
        sessionsByContentId[session.contentId] = session
        sessionsByCdnUrl[session.directUrl] = session
        return session
    }

    /**
     * Resolves a GoFile page URL to a direct CDN URL + matching accountToken cookie.
     *
     * Strategy:
     * 1. On-device GoFile API call using the dynamic website-token salt fetched from MovizNow API
     *    (so the guest `accountToken` is bound to the user's real IP with zero server bandwidth cost).
     * 2. Fallback to MovizNow backend `/api/gofile/resolve` if direct on-device resolution fails.
     */
    suspend fun resolve(rawPageUrl: String, force: Boolean = false): GofileSession? =
        withContext(Dispatchers.IO) {
            val contentId = extractContentId(rawPageUrl) ?: return@withContext null
            val pageUrl = "https://gofile.io/d/$contentId"

            if (!force) {
                getCachedSessionForPage(pageUrl)?.let { return@withContext it }
            }

            // 1. Try direct on-device resolution (preferred so user's IP owns the GoFile token)
            resolveOnDevice(contentId, pageUrl, forceSaltRefresh = force)?.let {
                return@withContext storeSession(it)
            }

            // 2. Fallback to MovizNow backend resolver
            resolveViaBackend(pageUrl, force = force)?.let {
                return@withContext storeSession(it)
            }

            null
        }

    private fun resolveOnDevice(
        contentId: String,
        pageUrl: String,
        forceSaltRefresh: Boolean
    ): GofileSession? {
        return try {
            val salt = fetchWtSaltFromBackend(force = forceSaltRefresh) ?: return null
            val accountToken = createGuestAccount() ?: return null

            val firstJson = fetchContents(contentId, accountToken, salt)
            val contentJson = if (
                firstJson == null ||
                (firstJson.optString("status") != "ok" &&
                    firstJson.optString("status").contains("error-not"))
            ) {
                val refreshedSalt = fetchWtSaltFromBackend(force = true) ?: return null
                fetchContents(contentId, accountToken, refreshedSalt)
            } else {
                firstJson
            } ?: return null

            if (contentJson.optString("status") != "ok") return null
            val data = contentJson.optJSONObject("data") ?: return null
            val fileNode = pickBestFileNode(data) ?: return null
            val link = fileNode.optString("link", "").trim()
            if (link.isBlank() || !isGofileCdnUrl(link)) return null

            GofileSession(
                pageUrl = pageUrl,
                contentId = contentId,
                directUrl = link,
                accountToken = accountToken,
                userAgent = DEFAULT_USER_AGENT,
                fileName = fileNode.optString("name", "$contentId.mp4").trim(),
                sizeBytes = fileNode.optLong("size", 0L),
                mimeType = fileNode.optString("mimetype", "application/octet-stream").trim()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveViaBackend(pageUrl: String, force: Boolean): GofileSession? {
        return try {
            val payload = JSONObject().apply {
                put("url", pageUrl)
                put("force", force)
            }
            val req = Request.Builder()
                .url(MovizNowDomains.apiUrl("/api/gofile/resolve"))
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                if (!json.optBoolean("ok", false)) return null
                val directUrl = json.optString("directUrl", "").trim()
                val token = json.optString("accountToken", "").trim()
                val contentId = json.optString("contentId", "").trim()
                    .ifBlank { extractContentId(pageUrl).orEmpty() }
                if (directUrl.isBlank() || token.isBlank() || contentId.isBlank()) return null

                val salt = json.optString("wtSalt", "").trim()
                if (salt.isNotBlank()) {
                    cachedWtSalt = salt to System.currentTimeMillis()
                }

                GofileSession(
                    pageUrl = pageUrl,
                    contentId = contentId,
                    directUrl = directUrl,
                    accountToken = token,
                    userAgent = json.optString("userAgent", DEFAULT_USER_AGENT).ifBlank { DEFAULT_USER_AGENT },
                    fileName = json.optString("fileName", "$contentId.mp4").trim(),
                    sizeBytes = json.optLong("size", 0L),
                    mimeType = json.optString("mimeType", "application/octet-stream").trim()
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchWtSaltFromBackend(force: Boolean): String? {
        val now = System.currentTimeMillis()
        if (!force) {
            cachedWtSalt?.let { (salt, ts) ->
                if (salt.isNotBlank() && now - ts < SALT_CACHE_TTL_MS) return salt
            }
        }
        return try {
            val req = Request.Builder()
                .url(MovizNowDomains.apiUrl("/api/gofile/wt-salt" + if (force) "?force=1" else ""))
                .header("Accept", "application/json")
                .header("User-Agent", DEFAULT_USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                if (!json.optBoolean("ok", false)) return null
                val salt = json.optString("salt", "").trim()
                if (salt.isBlank()) return null
                cachedWtSalt = salt to now
                salt
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun createGuestAccount(): String? {
        return try {
            val req = Request.Builder()
                .url("https://api.gofile.io/accounts")
                .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Origin", "https://gofile.io")
                .header("Referer", "https://gofile.io/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optJSONObject("data")?.optString("token", "")?.trim()?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchContents(contentId: String, accountToken: String, salt: String): JSONObject? {
        return try {
            val wt = computeWebsiteToken(DEFAULT_USER_AGENT, DEFAULT_LANG, accountToken, salt)
            val url = "https://api.gofile.io/contents/$contentId?page=1&pageSize=100&sortField=name&sortDirection=1"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accountToken")
                .header("X-Website-Token", wt)
                .header("X-BL", DEFAULT_LANG)
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Origin", "https://gofile.io")
                .header("Referer", "https://gofile.io/")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else JSONObject(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun computeWebsiteToken(ua: String, lang: String, token: String, salt: String): String {
        val window = (System.currentTimeMillis() / 1000L / WT_WINDOW_SECONDS).toString()
        val payload = "$ua::$lang::$token::$window::$salt"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun pickBestFileNode(data: JSONObject): JSONObject? {
        if (data.optString("type") == "file" && data.optString("link").isNotBlank()) {
            return data
        }
        val children = data.optJSONObject("children")
        if (children != null) {
            val files = mutableListOf<JSONObject>()
            val keys = children.keys()
            while (keys.hasNext()) {
                val child = children.optJSONObject(keys.next()) ?: continue
                if (child.optString("type") == "file" && child.optString("link").isNotBlank()) {
                    files.add(child)
                }
            }
            if (files.isNotEmpty()) {
                val videos = files.filter { node ->
                    val mime = node.optString("mimetype").lowercase(Locale.ROOT)
                    val name = node.optString("name").lowercase(Locale.ROOT)
                    mime.startsWith("video/") ||
                        name.endsWith(".mkv") ||
                        name.endsWith(".mp4") ||
                        name.endsWith(".webm") ||
                        name.endsWith(".avi") ||
                        name.endsWith(".mov") ||
                        name.endsWith(".m4v") ||
                        name.endsWith(".ts")
                }
                val pool = videos.ifEmpty { files }
                return pool.maxByOrNull { it.optLong("size", 0L) }
            }
        }
        return if (data.optString("link").isNotBlank()) data else null
    }
}
