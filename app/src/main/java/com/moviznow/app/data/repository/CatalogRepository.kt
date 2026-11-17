package com.moviznow.app.data.repository

import android.content.Context
import com.moviznow.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader

class CatalogRepository(private val context: Context) {

    private val _contentItems = MutableStateFlow<List<ContentItem>>(emptyList())
    val contentItems: StateFlow<List<ContentItem>> = _contentItems.asStateFlow()

    private val _genres = MutableStateFlow<List<GenreItem>>(emptyList())
    val genres: StateFlow<List<GenreItem>> = _genres.asStateFlow()

    private val _languages = MutableStateFlow<List<LanguageItem>>(emptyList())
    val languages: StateFlow<List<LanguageItem>> = _languages.asStateFlow()

    private val _qualities = MutableStateFlow<List<QualityItem>>(emptyList())
    val qualities: StateFlow<List<QualityItem>> = _qualities.asStateFlow()

    private val _collections = MutableStateFlow<List<CollectionItem>>(emptyList())
    val collections: StateFlow<List<CollectionItem>> = _collections.asStateFlow()

    private val _reviews = MutableStateFlow<List<ReviewItem>>(emptyList())
    val reviews: StateFlow<List<ReviewItem>> = _reviews.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val prefs = context.getSharedPreferences("moviznow_catalog_sync_prefs", Context.MODE_PRIVATE)

    private val _lastSyncTime = MutableStateFlow(prefs.getLong("last_sync_timestamp", 0L))
    val lastSyncTime: StateFlow<Long> = _lastSyncTime.asStateFlow()

    private val _lastContentCheckTime = MutableStateFlow(
        prefs.getLong("last_content_check_timestamp", 0L).let { saved ->
            if (saved > 0L) saved else prefs.getLong("last_sync_timestamp", 0L)
        }
    )
    val lastContentCheckTime: StateFlow<Long> = _lastContentCheckTime.asStateFlow()

    private val _lastExportedAt = MutableStateFlow(prefs.getString("last_exported_at_utc", "") ?: "")
    val lastExportedAt: StateFlow<String> = _lastExportedAt.asStateFlow()

    private val _lastExportedAtPkt = MutableStateFlow(prefs.getString("last_exported_at_pkt", "") ?: "")
    val lastExportedAtPkt: StateFlow<String> = _lastExportedAtPkt.asStateFlow()

    private val cacheFile = java.io.File(context.filesDir, "catalog_cache.json")
    private val collectionsCacheFile = java.io.File(context.filesDir, "collections_cache.json")
    private val reviewsCacheFile = java.io.File(context.filesDir, "reviews_cache.json")

    private fun hasSignedInUser(): Boolean {
        if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null) return true
        val cachedProfile = com.moviznow.app.data.util.SafeStorage.getInstance(context).getCachedProfile()
        return cachedProfile != null && !cachedProfile.isGuest && cachedProfile.uid.isNotBlank()
    }

    private fun recordContentCheckTime(now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("last_content_check_timestamp", now).apply()
        _lastContentCheckTime.value = now
    }

    suspend fun loadCatalog() = withContext(Dispatchers.IO) {
        // Do not check or load catalog, collections, or reviews until user is logged in
        if (!hasSignedInUser()) {
            return@withContext
        }
        if (_isLoaded.value && _contentItems.value.isNotEmpty()) return@withContext

        try {
            // 1. Check if cached remote catalog exists on disk first; if so, load it
            val loadedFromCache = if (cacheFile.exists() && cacheFile.length() > 0) {
                try {
                    val rawJson = cacheFile.readText(Charsets.UTF_8)
                    parseAndApplyCatalog(rawJson)
                    loadCollections()
                    loadReviews()
                    true
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
            } else {
                false
            }

            // 2. If not cached on disk (or collections/reviews cache missing), immediately fetch all files from GitHub
            if (!loadedFromCache || !collectionsCacheFile.exists() || !reviewsCacheFile.exists()) {
                checkAndSyncCatalog(force = true)
            }

            _isLoaded.value = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun parseAndApplyCatalog(rawJson: String) {
        val root = JSONObject(rawJson)

        val expAt = root.optString("exportedAt", root.optString("version", ""))
        val expAtPkt = root.optString("exportedAtPkt", "")
        if (expAt.isNotEmpty()) {
            _lastExportedAt.value = expAt
            prefs.edit().putString("last_exported_at_utc", expAt).apply()
        }
        if (expAtPkt.isNotEmpty()) {
            _lastExportedAtPkt.value = expAtPkt
            prefs.edit().putString("last_exported_at_pkt", expAtPkt).apply()
        }

        // Parse Metadata (Genres, Languages)
        val genreMap = mutableMapOf<String, String>()
        val langMap = mutableMapOf<String, String>()
        val qualityMap = mutableMapOf<String, String>()
        val qualityColorMap = mutableMapOf<String, String>()

        if (root.has("metadata")) {
            val meta = root.getJSONObject("metadata")
            if (meta.has("genres")) {
                val gArr = meta.getJSONArray("genres")
                val gList = mutableListOf<GenreItem>()
                for (i in 0 until gArr.length()) {
                    val gObj = gArr.getJSONObject(i)
                    val id = gObj.optString("id", "")
                    val name = gObj.optString("name", "")
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        gList.add(GenreItem(id, name, i))
                        genreMap[id] = name
                    }
                }
                _genres.value = gList
            }

            if (meta.has("languages")) {
                val lArr = meta.getJSONArray("languages")
                val lList = mutableListOf<LanguageItem>()
                for (i in 0 until lArr.length()) {
                    val lObj = lArr.getJSONObject(i)
                    val id = lObj.optString("id", "")
                    val name = lObj.optString("name", "")
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        lList.add(LanguageItem(id, name, i))
                        langMap[id] = name
                    }
                }
                _languages.value = lList
            }

            if (meta.has("qualities")) {
                val qArr = meta.getJSONArray("qualities")
                val qList = mutableListOf<QualityItem>()
                for (i in 0 until qArr.length()) {
                    val qObj = qArr.getJSONObject(i)
                    val id = qObj.optString("id", "")
                    val name = qObj.optString("name", "")
                    val color = qObj.optString("color", "#10b981").ifBlank { "#10b981" }
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        qList.add(QualityItem(id, name, qObj.optInt("order", i), color))
                        qualityMap[id] = name
                        qualityColorMap[id] = color
                        qualityColorMap[name.lowercase()] = color
                    }
                }
                _qualities.value = qList
            }
        }

        // Parse Collections embedded in catalog if present
        if (root.has("collections")) {
            parseCollectionsElement(root.opt("collections"))
        }

        // Parse Content Items
        if (root.has("content")) {
            val contentArr = root.getJSONArray("content")
            val parsedItems = ArrayList<ContentItem>(contentArr.length())

            for (i in 0 until contentArr.length()) {
                val obj = contentArr.getJSONObject(i)
                val item = parseContentItem(obj, genreMap, langMap, qualityMap, qualityColorMap)
                if (item != null) {
                    parsedItems.add(item)
                }
            }

            _contentItems.value = parsedItems.sortedByDescending { it.order }
            val newMap = java.util.concurrent.ConcurrentHashMap<String, ContentItem>(parsedItems.size)
            parsedItems.forEach { newMap[it.id] = it }
            contentMap = newMap
        }
    }

    private fun parseSingleCollection(c: JSONObject, defaultId: String): CollectionItem? {
        val id = c.optString("id", defaultId).ifEmpty { defaultId }
        val title = c.optString("title", "")
        val desc = c.optString("description", "")
        val cIdsArr = c.optJSONArray("contentIds")
        val cIds = mutableListOf<String>()
        if (cIdsArr != null) {
            for (j in 0 until cIdsArr.length()) {
                val cid = cIdsArr.optString(j, "")
                if (cid.isNotBlank()) cIds.add(cid)
            }
        }
        return if (title.isNotEmpty()) {
            CollectionItem(id, title, desc, cIds, c.optInt("order", 0))
        } else null
    }

    private fun parseCollectionsElement(rawColl: Any?) {
        val collList = mutableListOf<CollectionItem>()
        when (rawColl) {
            is JSONObject -> {
                val itemsObj = rawColl.optJSONObject("items")
                val itemsArr = rawColl.optJSONArray("items")
                if (itemsObj != null) {
                    val keys = itemsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val c = itemsObj.optJSONObject(k)
                        if (c != null) {
                            parseSingleCollection(c, k)?.let { collList.add(it) }
                        }
                    }
                } else if (itemsArr != null) {
                    for (i in 0 until itemsArr.length()) {
                        val c = itemsArr.optJSONObject(i)
                        if (c != null) {
                            parseSingleCollection(c, "col_$i")?.let { collList.add(it) }
                        }
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until rawColl.length()) {
                    val c = rawColl.optJSONObject(i)
                    if (c != null) {
                        parseSingleCollection(c, "col_$i")?.let { collList.add(it) }
                    }
                }
            }
        }
        if (collList.isNotEmpty()) {
            _collections.value = collList.sortedBy { it.order }
        }
    }

    private fun loadCollections() {
        if (collectionsCacheFile.exists() && collectionsCacheFile.length() > 0) {
            try {
                val rawCollections = collectionsCacheFile.readText(Charsets.UTF_8)
                parseAndApplyCollections(rawCollections)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun parseAndApplyCollections(rawCollections: String) {
        try {
            val trimmed = rawCollections.trim()
            if (trimmed.startsWith("{")) {
                parseCollectionsElement(JSONObject(trimmed))
            } else if (trimmed.startsWith("[")) {
                parseCollectionsElement(JSONArray(trimmed))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private var contentMap = java.util.concurrent.ConcurrentHashMap<String, ContentItem>()

    /**
     * Instant O(1) in-memory lookup matching ContentContext.getContent(id),
     * automatically merging any cached 3-day enriched metadata.
     */
    fun getContent(id: String): ContentItem? {
        if (id.isBlank()) return null
        val base = contentMap[id] ?: _contentItems.value.firstOrNull { it.id == id } ?: return null
        val enriched = com.moviznow.app.data.util.AutoMetadataEnricher.applyCachedEnrichment(context, base)
        if (enriched != base) {
            contentMap[id] = enriched
        }
        return enriched
    }

    private fun loadReviews() {
        if (reviewsCacheFile.exists() && reviewsCacheFile.length() > 0) {
            try {
                val rawReviews = reviewsCacheFile.readText(Charsets.UTF_8)
                parseAndApplyReviews(rawReviews)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun parseAndApplyReviews(rawReviews: String) {
        try {
            val rArr = JSONArray(rawReviews)
            val rList = mutableListOf<ReviewItem>()
            for (i in 0 until rArr.length()) {
                val rObj = rArr.getJSONObject(i)
                rList.add(
                    ReviewItem(
                        id = rObj.optString("id", "rev_$i"),
                        userId = rObj.optString("userId", ""),
                        userName = rObj.optString("userName", "MovizNow Fan"),
                        userEmail = rObj.optString("userEmail", ""),
                        rating = rObj.optInt("rating", 5),
                        comment = rObj.optString("comment", rObj.optString("feedback", rObj.optString("text", ""))),
                        date = rObj.optString("date", rObj.optString("createdAt", "")),
                        city = rObj.optString("city", null)
                    )
                )
            }
            _reviews.value = rList
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Checks the lightweight content_version.json (~150 bytes) from GitHub ONLY when user is logged in.
     * If exportedAt timestamp matches local cache, no large files are fetched.
     * If newer or force == true, downloads ALL THREE files:
     * moviznow_catalog_export.json, moviznow_collections_export.json, and moviznow_reviews_export.json,
     * persists them atomically, and hot-merges them into memory.
     */
    suspend fun checkAndSyncCatalog(force: Boolean = false): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        // Strictly do not check or download catalog, collections, or reviews until user is logged in
        if (!hasSignedInUser()) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Sign in required")
        }
        if (_isSyncing.value) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Sync already in progress")
        }

        _isSyncing.value = true
        try {
            val updateManager = com.moviznow.app.data.updater.UpdateManager(context)

            // Step 1: Lightweight uncached version check from GitHub
            val remoteVersionResult = updateManager.fetchRemoteContentVersion()
            val remoteVersion = remoteVersionResult.getOrNull()

            val currentExportedAt = _lastExportedAt.value.ifEmpty {
                prefs.getString("last_exported_at_utc", "") ?: ""
            }
            val currentExportedAtPkt = _lastExportedAtPkt.value.ifEmpty {
                prefs.getString("last_exported_at_pkt", "") ?: ""
            }

            if (!force && remoteVersion != null && (remoteVersion.exportedAt.isNotEmpty() || remoteVersion.exportedAtPkt.isNotEmpty())) {
                val isSameUtc = remoteVersion.exportedAt.isEmpty() || remoteVersion.exportedAt == currentExportedAt
                val isSamePkt = remoteVersion.exportedAtPkt.isEmpty() || remoteVersion.exportedAtPkt == currentExportedAtPkt
                val hasAtLeastOneMatch = (remoteVersion.exportedAt.isNotEmpty() && remoteVersion.exportedAt == currentExportedAt) ||
                        (remoteVersion.exportedAtPkt.isNotEmpty() && remoteVersion.exportedAtPkt == currentExportedAtPkt)

                if (isSameUtc && isSamePkt && hasAtLeastOneMatch &&
                    _contentItems.value.isNotEmpty() &&
                    collectionsCacheFile.exists() &&
                    reviewsCacheFile.exists()
                ) {
                    recordContentCheckTime()
                    _isSyncing.value = false
                    val pktDisplay = if (remoteVersion.exportedAtPkt.isNotEmpty()) " (${remoteVersion.exportedAtPkt})" else ""
                    return@withContext com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = _contentItems.value.size,
                        message = "Catalog is already up to date$pktDisplay",
                        isUpToDate = true,
                        exportedAt = remoteVersion.exportedAt,
                        exportedAtPkt = remoteVersion.exportedAtPkt
                    )
                }
            }

            // Step 2: Download fresh Catalog, Collections, and Reviews JSON (bypassing GitHub Raw CDN cache)
            val catalogUrl = remoteVersion?.catalogUrl?.ifEmpty { null } ?: updateManager.getCatalogUrl()
            val collectionsUrl = remoteVersion?.collectionsUrl?.ifEmpty { null } ?: updateManager.getCollectionsUrl()
            val reviewsUrl = remoteVersion?.reviewsUrl?.ifEmpty { null } ?: updateManager.getReviewsUrl()

            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(35, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val catalogBodyResult = com.moviznow.app.data.updater.UpdateManager.fetchFreshUrlBody(client, catalogUrl)
            val catalogBody = catalogBodyResult.getOrElse { err ->
                _isSyncing.value = false
                return@withContext com.moviznow.app.data.model.CatalogSyncResult(
                    false,
                    0,
                    "Failed to sync from cloud server: ${com.moviznow.app.data.updater.UpdateManager.sanitizeErrorMessage(err, "Network error")}"
                )
            }

            val testRoot = JSONObject(catalogBody)
            if (!testRoot.has("content")) {
                _isSyncing.value = false
                return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Invalid catalog format (missing 'content' array)")
            }

            // Write catalog cache atomically
            val tempCatalogFile = java.io.File(context.filesDir, "catalog_cache.tmp")
            tempCatalogFile.writeText(catalogBody, Charsets.UTF_8)
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
            tempCatalogFile.renameTo(cacheFile)

            // Apply catalog changes to active in-memory state first
            parseAndApplyCatalog(catalogBody)

            // Step 3: Download fresh Collections JSON (bypassing GitHub Raw CDN cache)
            try {
                val collectionsBodyResult = com.moviznow.app.data.updater.UpdateManager.fetchFreshUrlBody(client, collectionsUrl)
                val collectionsBody = collectionsBodyResult.getOrNull()
                if (!collectionsBody.isNullOrEmpty()) {
                    val tempCollectionsFile = java.io.File(context.filesDir, "collections_cache.tmp")
                    tempCollectionsFile.writeText(collectionsBody, Charsets.UTF_8)
                    if (collectionsCacheFile.exists()) {
                        collectionsCacheFile.delete()
                    }
                    tempCollectionsFile.renameTo(collectionsCacheFile)
                    parseAndApplyCollections(collectionsBody)
                }
            } catch (err: Exception) {
                err.printStackTrace()
            }

            // Step 4: Download fresh Reviews JSON (bypassing GitHub Raw CDN cache)
            try {
                val reviewsBodyResult = com.moviznow.app.data.updater.UpdateManager.fetchFreshUrlBody(client, reviewsUrl)
                val reviewsBody = reviewsBodyResult.getOrNull()
                if (!reviewsBody.isNullOrEmpty()) {
                    val tempReviewsFile = java.io.File(context.filesDir, "reviews_cache.tmp")
                    tempReviewsFile.writeText(reviewsBody, Charsets.UTF_8)
                    if (reviewsCacheFile.exists()) {
                        reviewsCacheFile.delete()
                    }
                    tempReviewsFile.renameTo(reviewsCacheFile)
                    parseAndApplyReviews(reviewsBody)
                }
            } catch (err: Exception) {
                // Non-fatal if reviews download has transient network issue
                err.printStackTrace()
            }

            val now = System.currentTimeMillis()
            val catalogExpAt = testRoot.optString("exportedAt", testRoot.optString("version", ""))
            val catalogExpAtPkt = testRoot.optString("exportedAtPkt", "")
            val newExportedAt = remoteVersion?.exportedAt?.ifEmpty { null } ?: catalogExpAt
            val newExportedAtPkt = remoteVersion?.exportedAtPkt?.ifEmpty { null } ?: catalogExpAtPkt

            prefs.edit()
                .putLong("last_sync_timestamp", now)
                .putLong("last_content_check_timestamp", now)
                .putString("last_exported_at_utc", newExportedAt)
                .putString("last_exported_at_pkt", newExportedAtPkt)
                .apply()

            _lastSyncTime.value = now
            _lastContentCheckTime.value = now
            _lastExportedAt.value = newExportedAt
            _lastExportedAtPkt.value = newExportedAtPkt
            _isLoaded.value = true
            _isSyncing.value = false

            val count = _contentItems.value.size
            val pktMsg = if (newExportedAtPkt.isNotEmpty()) " (Updated: $newExportedAtPkt)" else ""
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(
                isSuccess = true,
                itemCount = count,
                message = "Catalog successfully synchronized$pktMsg",
                isUpToDate = false,
                exportedAt = newExportedAt,
                exportedAtPkt = newExportedAtPkt
            )
        } catch (e: Exception) {
            _isSyncing.value = false
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(
                false,
                0,
                com.moviznow.app.data.updater.UpdateManager.sanitizeErrorMessage(e, "Sync from cloud server failed")
            )
        }
    }

    /**
     * Downloads and hot-reloads the catalog from a remote JSON file (GitHub Raw or web URL).
     * Backwards compatible delegate to checkAndSyncCatalog.
     */
    suspend fun syncCatalogFromRemote(remoteUrl: String? = null): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        if (!remoteUrl.isNullOrBlank()) {
            val updateManager = com.moviznow.app.data.updater.UpdateManager(context)
            updateManager.setCatalogUrl(remoteUrl)
        }
        checkAndSyncCatalog(force = true)
    }

    /**
     * Resets local disk cache and forces a fresh sync from GitHub moviznow/MovizNow repository.
     */
    suspend fun clearCatalogCache(): Boolean = withContext(Dispatchers.IO) {
        try {
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
            if (collectionsCacheFile.exists()) {
                collectionsCacheFile.delete()
            }
            if (reviewsCacheFile.exists()) {
                reviewsCacheFile.delete()
            }
            prefs.edit()
                .remove("last_sync_timestamp")
                .remove("last_content_check_timestamp")
                .remove("last_exported_at_utc")
                .remove("last_exported_at_pkt")
                .apply()
            _lastSyncTime.value = 0L
            _lastContentCheckTime.value = 0L
            _lastExportedAt.value = ""
            _lastExportedAtPkt.value = ""

            // Re-sync fresh directly from GitHub
            checkAndSyncCatalog(force = true)
            true
        } catch (e: Exception) {
            false
        }
    }


    private fun parseContentItem(
        obj: JSONObject,
        genreMap: Map<String, String>,
        langMap: Map<String, String>,
        qualityMap: Map<String, String>,
        qualityColorMap: Map<String, String>
    ): ContentItem? {
        val id = obj.optString("id", "")
        if (id.isEmpty()) return null

        val chunkId = obj.optString("chunkId", "")
        val isSeries = chunkId.startsWith("series") ||
                obj.has("sea") ||
                obj.has("seasons") ||
                obj.optString("type", "").equals("series", ignoreCase = true)
        val title = obj.optString("tit", obj.optString("title", ""))
        val secondTitle = obj.optString("secondTitle", "")
        val description = obj.optString("dsc", obj.optString("plot", obj.optString("description", "")))
        val posterUrl = obj.optString("pos", obj.optString("posterUrl", ""))
        val backdropUrl = obj.optString("backdropUrl", "")
        val trailerUrl = obj.optString("trai", obj.optString("trailerUrl", ""))
        val sampleUrl = obj.optString("smp", obj.optString("sampleUrl", ""))
        val year = obj.optInt("yea", obj.optInt("year", 0))
        val runtime = obj.optString("run", obj.optString("runtime", ""))
        val releaseDate = obj.optString("rdte", obj.optString("releaseDate", ""))
        val country = obj.optString("cnt", obj.optString("country", ""))
        val rating = obj.optString("rat", obj.optString("rating", obj.optString("imdbRating", "")))
        val imdbUrl = obj.optString("imdb", obj.optString("imdbLink", ""))
        val imdbId = obj.optString("imdbId", "")
        val rawQua = obj.optString("qua", obj.optString("qualityId", ""))
        val quality = qualityMap[rawQua] ?: rawQua
        val qualityColor = qualityColorMap[rawQua] ?: qualityColorMap[quality.lowercase()] ?: ""
        val ottPlatform = obj.optString("ott", obj.optString("ottPlatform", ""))
        val rawSta = obj.optString("sta", obj.optString("status", "p"))
        val status = when {
            rawSta.equals("p", true) -> "published"
            rawSta.equals("d", true) -> "draft"
            rawSta.equals("u", true) -> "upcoming"
            else -> rawSta
        }
        val rawIsUpcoming = obj.optBoolean("upc", obj.optBoolean("isUpcoming", status.equals("upcoming", true)))
        val subtitles = obj.optBoolean("sub", obj.optBoolean("subtitles", false)) ||
                obj.optString("sub", "").equals("yes", ignoreCase = true)
        val order = obj.optLong("ord", obj.optLong("order", 0L))

        // Genres: decode abbreviations or map IDs to friendly names
        val genres = mutableListOf<String>()
        val rawGen = obj.opt("gen") ?: obj.opt("genreIds")
        if (rawGen is String) {
            rawGen.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { g ->
                genres.add(genreMap[g] ?: g)
            }
        } else if (rawGen is JSONArray) {
            for (j in 0 until rawGen.length()) {
                val g = rawGen.getString(j)
                genres.add(genreMap[g] ?: g)
            }
        }

        // Languages
        val languages = mutableListOf<String>()
        val rawLan = obj.opt("lan") ?: obj.opt("languageIds")
        if (rawLan is String) {
            rawLan.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { l ->
                languages.add(langMap[l] ?: l)
            }
        } else if (rawLan is JSONArray) {
            for (j in 0 until rawLan.length()) {
                val l = rawLan.getString(j)
                languages.add(langMap[l] ?: l)
            }
        }

        // Cast
        val cast = mutableListOf<String>()
        val rawCast = obj.opt("cst") ?: obj.opt("cast")
        if (rawCast is String) {
            rawCast.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { c ->
                cast.add(c)
            }
        } else if (rawCast is JSONArray) {
            for (j in 0 until rawCast.length()) {
                cast.add(rawCast.getString(j))
            }
        }

        fun parseStreamLinkArray(rawArrObj: Any?, defaultPrefix: String): List<StreamLink> {
            val result = mutableListOf<StreamLink>()
            var resolved: Any? = rawArrObj
            var depth = 0
            while (resolved is String && depth < 3) {
                val trimmed = resolved.trim()
                if (trimmed.isEmpty() || trimmed == "null" || trimmed == "[]") {
                    resolved = null
                    break
                }
                resolved = try {
                    if (trimmed.startsWith("[")) JSONArray(trimmed)
                    else if (trimmed.startsWith("{")) JSONObject(trimmed)
                    else null
                } catch (_: Exception) {
                    null
                }
                depth++
            }

            when (resolved) {
                is JSONArray -> {
                    for (j in 0 until resolved.length()) {
                        val lObj = resolved.optJSONObject(j) ?: continue
                        val url = lObj.optString("ur", lObj.optString("url", "")).trim()
                        if (url.isNotEmpty()) {
                            result.add(
                                StreamLink(
                                    id = lObj.optString("id", "${defaultPrefix}_$j"),
                                    name = lObj.optString("nm", lObj.optString("name", "Standard")).ifBlank { "Standard" },
                                    url = url,
                                    size = lObj.optString("sz", lObj.optString("size", "")),
                                    unit = lObj.optString("un", lObj.optString("unit", "MB")).ifBlank { "MB" },
                                    isSample = lObj.optBoolean("isSample", false)
                                )
                            )
                        }
                    }
                }
                is JSONObject -> {
                    val directUrl = resolved.optString("ur", resolved.optString("url", "")).trim()
                    if (directUrl.isNotEmpty()) {
                        result.add(
                            StreamLink(
                                id = resolved.optString("id", "${defaultPrefix}_0"),
                                name = resolved.optString("nm", resolved.optString("name", "Standard")).ifBlank { "Standard" },
                                url = directUrl,
                                size = resolved.optString("sz", resolved.optString("size", "")),
                                unit = resolved.optString("un", resolved.optString("unit", "MB")).ifBlank { "MB" },
                                isSample = resolved.optBoolean("isSample", false)
                            )
                        )
                    } else {
                        var idx = 0
                        val keys = resolved.keys()
                        while (keys.hasNext()) {
                            val keyName = keys.next()
                            val entry = resolved.opt(keyName)
                            when (entry) {
                                is JSONObject -> {
                                    val url = entry.optString("ur", entry.optString("url", "")).trim()
                                    if (url.isNotEmpty()) {
                                        result.add(
                                            StreamLink(
                                                id = entry.optString("id", "${defaultPrefix}_$idx"),
                                                name = entry.optString("nm", entry.optString("name", keyName)).ifBlank { keyName.ifBlank { "Standard" } },
                                                url = url,
                                                size = entry.optString("sz", entry.optString("size", "")),
                                                unit = entry.optString("un", entry.optString("unit", "MB")).ifBlank { "MB" },
                                                isSample = entry.optBoolean("isSample", false)
                                            )
                                        )
                                        idx++
                                    }
                                }
                                is String -> {
                                    val url = entry.trim()
                                    if (url.startsWith("http", ignoreCase = true)) {
                                        result.add(
                                            StreamLink(
                                                id = "${defaultPrefix}_$idx",
                                                name = keyName.ifBlank { "Standard" },
                                                url = url,
                                                size = "",
                                                unit = "MB"
                                            )
                                        )
                                        idx++
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return result
        }

        // Movie Links
        val movieLinks = parseStreamLinkArray(obj.opt("lik") ?: obj.opt("movieLinks") ?: obj.opt("links"), "link").toMutableList()
        if (sampleUrl.isNotEmpty() && movieLinks.none { it.isSample || it.url == sampleUrl }) {
            // Keep sampleUrl accessible on ContentItem directly
        }

        // Seasons & Episodes
        val seasons = mutableListOf<SeasonItem>()
        val rawSea = obj.opt("sea") ?: obj.opt("seasons")
        val seaArr = when (rawSea) {
            is JSONArray -> rawSea
            is String -> try { JSONArray(rawSea) } catch (e: Exception) { null }
            else -> null
        }
        if (seaArr != null) {
            for (s in 0 until seaArr.length()) {
                val sObj = seaArr.optJSONObject(s) ?: continue
                val seasonNum = sObj.optInt("sn", sObj.optInt("seasonNumber", s + 1))
                val sId = sObj.optString("id", "s$seasonNum")
                val sTitle = sObj.optString("ti", sObj.optString("title", "Season $seasonNum"))
                val sYear = if (sObj.has("yea")) sObj.optInt("yea").takeIf { it > 0 }
                else if (sObj.has("year")) sObj.optInt("year").takeIf { it > 0 }
                else null
                val sTrai = sObj.optString("trai", sObj.optString("trailerUrl", ""))
                val rawSeasonUpcoming = sObj.optBoolean("upc", sObj.optBoolean("isUpcoming", false))
                val isFullSeasonMkvFlag = sObj.optInt("fsm", 0) == 1 || sObj.optBoolean("fsm", false) || sObj.optBoolean("isFullSeasonMKV", false)

                val sZipLinks = parseStreamLinkArray(
                    sObj.opt("zl") ?: sObj.opt("zipLinks") ?: sObj.opt("zip") ?: sObj.opt("seasonZipLinks"),
                    "zip_${seasonNum}"
                ).toMutableList()
                val legacyZipUrl = sObj.optString("seasonZipUrl", "").trim()
                if (legacyZipUrl.isNotEmpty() && sZipLinks.none { it.url == legacyZipUrl }) {
                    sZipLinks.add(
                        StreamLink(
                            id = "zip_${seasonNum}_legacy",
                            name = "Full Season Zip",
                            url = legacyZipUrl,
                            size = sObj.optString("seasonZipSize", ""),
                            unit = sObj.optString("seasonZipUnit", "GB")
                        )
                    )
                }

                val sMkvLinks = parseStreamLinkArray(
                    sObj.opt("ml") ?: sObj.opt("mkvLinks") ?: sObj.opt("mkv") ?: sObj.opt("seasonMkvLinks"),
                    "mkv_${seasonNum}"
                ).toMutableList()
                val legacyMkvUrl = sObj.optString("seasonMkvUrl", "").trim()
                if (legacyMkvUrl.isNotEmpty() && sMkvLinks.none { it.url == legacyMkvUrl }) {
                    sMkvLinks.add(
                        StreamLink(
                            id = "mkv_${seasonNum}_legacy",
                            name = "Full Season MKV",
                            url = legacyMkvUrl,
                            size = sObj.optString("seasonMkvSize", ""),
                            unit = sObj.optString("seasonMkvUnit", "GB")
                        )
                    )
                }

                val folderLinkUrl = sObj.optString("fl", sObj.optString("folderLink", "")).trim()
                if (folderLinkUrl.isNotEmpty() &&
                    sZipLinks.none { it.url == folderLinkUrl } &&
                    sMkvLinks.none { it.url == folderLinkUrl }
                ) {
                    if (isFullSeasonMkvFlag) {
                        sMkvLinks.add(
                            StreamLink(
                                id = "mkv_${seasonNum}_folder",
                                name = "Full Season MKV",
                                url = folderLinkUrl,
                                size = "",
                                unit = "GB"
                            )
                        )
                    } else {
                        sZipLinks.add(
                            StreamLink(
                                id = "zip_${seasonNum}_folder",
                                name = "Full Season Zip",
                                url = folderLinkUrl,
                                size = "",
                                unit = "GB"
                            )
                        )
                    }
                }

                val episodes = mutableListOf<EpisodeItem>()
                val rawEps = sObj.opt("eps") ?: sObj.opt("episodes")
                val epsArr = when (rawEps) {
                    is JSONArray -> rawEps
                    is String -> try { JSONArray(rawEps) } catch (e: Exception) { null }
                    else -> null
                }
                if (epsArr != null) {
                    for (e in 0 until epsArr.length()) {
                        val eObj = epsArr.optJSONObject(e) ?: continue
                        val epNum = eObj.optInt("en", eObj.optInt("episodeNumber", e + 1))
                        val epId = eObj.optString("id", "e$epNum")
                        val epTitle = eObj.optString("ti", eObj.optString("title", "Episode $epNum"))
                        val epDuration = eObj.optString("du", eObj.optString("duration", ""))
                        val epAirDate = eObj.optString("ad", eObj.optString("airDate", ""))
                        val epLinks = parseStreamLinkArray(eObj.opt("lks") ?: eObj.opt("links"), "ep_${seasonNum}_${epNum}")
                        val epDesc = eObj.optString("de", eObj.optString("dsc", eObj.optString("description", "")))
                        val hasEpLinks = epLinks.any { it.url.isNotBlank() }
                        val epIsUpcoming = if (hasEpLinks) false else eObj.optBoolean("upc", eObj.optBoolean("isUpcoming", false))
                        episodes.add(
                            EpisodeItem(
                                episodeNumber = epNum,
                                title = epTitle,
                                description = epDesc,
                                duration = epDuration,
                                airDate = epAirDate,
                                isUpcoming = epIsUpcoming,
                                links = epLinks,
                                id = epId
                            )
                        )
                    }
                }
                val hasSeasonLinks = sZipLinks.any { it.url.isNotBlank() } ||
                        sMkvLinks.any { it.url.isNotBlank() } ||
                        episodes.any { ep -> ep.links.any { it.url.isNotBlank() } }
                val sIsUpcoming = if (hasSeasonLinks) false else rawSeasonUpcoming
                seasons.add(
                    SeasonItem(
                        seasonNumber = seasonNum,
                        title = sTitle,
                        year = sYear,
                        trailerUrl = sTrai,
                        episodes = episodes,
                        id = sId,
                        isUpcoming = sIsUpcoming,
                        seasonZipLinks = sZipLinks,
                        seasonMkvLinks = sMkvLinks
                    )
                )
            }
        }

        // Trailers parsing (multi-trailer support + main trailer)
        val trailers = mutableListOf<TrailerItem>()
        val rawTrailers = obj.opt("trailers")
        val trailersArr = when (rawTrailers) {
            is JSONArray -> rawTrailers
            is String -> try { JSONArray(rawTrailers) } catch (e: Exception) { null }
            else -> null
        }
        if (trailersArr != null) {
            for (t in 0 until trailersArr.length()) {
                val tObj = trailersArr.getJSONObject(t)
                val tUrl = tObj.optString("url", "")
                if (tUrl.isNotEmpty()) {
                    val tTitle = tObj.optString("title", "Trailer ${t + 1}")
                    val tSeason = if (tObj.has("seasonNumber")) tObj.getInt("seasonNumber") else null
                    val tId = tObj.optString("id", "trailer_$t")
                    trailers.add(TrailerItem(id = tId, url = tUrl, title = tTitle, seasonNumber = tSeason))
                }
            }
        }
        if (trailerUrl.isNotEmpty() && trailers.none { it.url == trailerUrl }) {
            trailers.add(0, TrailerItem("main", trailerUrl, "Official Trailer"))
        }

        val isFreeContent = genres.any { it.equals("Free", ignoreCase = true) } ||
                title.contains("[Free]", ignoreCase = true) ||
                movieLinks.any { it.name.contains("free", ignoreCase = true) }

        val hasAnyPlayableLinks = if (isSeries) {
            movieLinks.any { it.url.isNotBlank() } || seasons.any { s ->
                s.seasonZipLinks.any { it.url.isNotBlank() } ||
                        s.seasonMkvLinks.any { it.url.isNotBlank() } ||
                        s.episodes.any { ep -> ep.links.any { it.url.isNotBlank() } }
            }
        } else {
            movieLinks.any { it.url.isNotBlank() }
        }
        val isUpcoming = if (hasAnyPlayableLinks) false else rawIsUpcoming

        return ContentItem(
            id = id,
            chunkId = chunkId,
            type = if (isSeries) "series" else "movie",
            title = title,
            secondTitle = secondTitle,
            description = description,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            trailerUrl = trailerUrl,
            sampleUrl = sampleUrl,
            trailers = trailers,
            year = year,
            runtime = runtime,
            releaseDate = releaseDate,
            country = country,
            rating = rating,
            imdbUrl = imdbUrl,
            imdbId = imdbId,
            quality = quality,
            qualityColor = qualityColor,
            ottPlatform = ottPlatform,
            status = status,
            isUpcoming = isUpcoming,
            subtitles = subtitles,
            genres = genres,
            languages = languages,
            cast = cast,
            movieLinks = movieLinks,
            seasons = seasons,
            order = order,
            isFree = isFreeContent
        )
    }

    fun getContentById(id: String): ContentItem? {
        return _contentItems.value.firstOrNull { it.id == id }
    }

    fun search(query: String, categoryFilter: String = "All"): List<ContentItem> {
        val q = query.trim().lowercase()
        return _contentItems.value.filter { item ->
            val matchesCategory = when (categoryFilter) {
                "Movies" -> item.type == "movie"
                "Web Series" -> item.type == "series"
                "Bollywood" -> item.languages.any { it.contains("Hindi", true) || it.contains("Bollywood", true) } || item.country.contains("India", true)
                "Hollywood" -> item.languages.any { it.contains("English", true) } || item.country.contains("USA", true) || item.country.contains("United States", true)
                "South" -> item.languages.any { it.contains("Tamil", true) || it.contains("Telugu", true) || it.contains("Malayalam", true) || it.contains("Kannada", true) }
                "Anime" -> item.genres.any { it.contains("Anime", true) || it.contains("Animation", true) }
                "4K UHD" -> item.movieLinks.any { it.name.contains("4K", true) || it.name.contains("2160p", true) }
                else -> true
            }

            if (!matchesCategory) return@filter false

            if (q.isEmpty()) return@filter true

            item.title.lowercase().contains(q) ||
                    item.secondTitle.lowercase().contains(q) ||
                    item.cast.any { it.lowercase().contains(q) } ||
                    item.genres.any { it.lowercase().contains(q) } ||
                    item.year.toString().contains(q)
        }
    }

    /**
     * Exact recommendation scoring algorithm matching web version in MovieDetails.tsx:
     * - +2.0 for matching genre
     * - +1.0 for matching language
     */
    fun getRecommended(item: ContentItem, limit: Int = 10): List<ContentItem> {
        val itemGenres = item.genres.toSet()
        val itemLangs = item.languages.toSet()

        return _contentItems.value
            .filter { it.id != item.id && it.status == "published" }
            .map { candidate ->
                var score = 0.0
                candidate.genres.forEach { g ->
                    if (itemGenres.contains(g)) score += 2.0
                }
                candidate.languages.forEach { l ->
                    if (itemLangs.contains(l)) score += 1.0
                }
                candidate to score
            }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun getFreeContent(): List<ContentItem> {
        return _contentItems.value.filter { it.isFree || it.movieLinks.isNotEmpty() }.take(50)
    }

    fun addReview(review: ReviewItem) {
        val current = _reviews.value.toMutableList()
        current.add(0, review)
        _reviews.value = current
    }

    fun updateContentItem(updatedItem: ContentItem) {
        contentMap[updatedItem.id] = updatedItem
        com.moviznow.app.data.util.AutoMetadataEnricher.saveEnrichedContentToCache(context, updatedItem)
        val currentList = _contentItems.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == updatedItem.id }
        if (index >= 0) {
            currentList[index] = updatedItem
            _contentItems.value = currentList
        }
    }
}
