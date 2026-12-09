package com.moviznow.app.data.repository

import android.content.Context
import com.moviznow.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class CatalogRepository(private val context: Context) {

    private val syncMutex = Mutex()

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

    // Mirrors web ContentContext 'new_content_added_to_library' event: increments only when new IDs are added after initial load
    private var isLibraryInitialized = false
    private var prevLibraryIds: Set<String> = emptySet()
    private val _newContentAddedVersion = MutableStateFlow(0L)
    val newContentAddedVersion: StateFlow<Long> = _newContentAddedVersion.asStateFlow()

    private val prefs = context.getSharedPreferences("moviznow_catalog_sync_prefs", Context.MODE_PRIVATE)

    private val _lastSyncTime = MutableStateFlow(
        maxOf(
            prefs.getLong("last_sync_timestamp", 0L),
            prefs.getLong("last_content_check_timestamp", 0L)
        )
    )
    val lastSyncTime: StateFlow<Long> = _lastSyncTime.asStateFlow()

    private val _lastContentCheckTime = MutableStateFlow(
        maxOf(
            prefs.getLong("last_content_check_timestamp", 0L),
            prefs.getLong("last_sync_timestamp", 0L)
        )
    )
    val lastContentCheckTime: StateFlow<Long> = _lastContentCheckTime.asStateFlow()

    private val _lastExportedAt = MutableStateFlow(prefs.getString("last_exported_at_utc", "") ?: "")
    val lastExportedAt: StateFlow<String> = _lastExportedAt.asStateFlow()

    private val _lastExportedAtPkt = MutableStateFlow(prefs.getString("last_exported_at_pkt", "") ?: "")
    val lastExportedAtPkt: StateFlow<String> = _lastExportedAtPkt.asStateFlow()

    private val _playStoreUpdateInfo = MutableStateFlow<PlayStoreUpdateInfo?>(null)
    val playStoreUpdateInfo: StateFlow<PlayStoreUpdateInfo?> = _playStoreUpdateInfo.asStateFlow()

    @Volatile
    private var dismissedPlayStoreKey: String? = null

    @Volatile
    private var lastSuccessfulCheckAtMs: Long = 0L
    private val minBackgroundCheckIntervalMs = 4_000L

    private val parsedChunkItemsCache = ConcurrentHashMap<String, List<ContentItem>>()
    @Volatile
    private var cachedMetadataMaps = MetadataMaps()

    private val cacheFile = java.io.File(context.filesDir, "catalog_cache.json")
    private val chunksDir = java.io.File(context.filesDir, "catalog_chunks")
    private val metadataCacheFile = java.io.File(context.filesDir, "metadata_cache.json")
    private val collectionsCacheFile = java.io.File(context.filesDir, "collections_cache.json")
    private val reviewsCacheFile = java.io.File(context.filesDir, "reviews_cache.json")

    private data class MetadataMaps(
        val genreMap: Map<String, String> = emptyMap(),
        val langMap: Map<String, String> = emptyMap(),
        val qualityMap: Map<String, String> = emptyMap(),
        val qualityColorMap: Map<String, String> = emptyMap()
    )

    fun isTestBuild(): Boolean {
        return com.moviznow.app.BuildConfig.IS_TEST_BUILD ||
            com.moviznow.app.BuildConfig.DEBUG ||
            !com.moviznow.app.BuildConfig.APPLICATION_ID.equals("com.moviznow.app", ignoreCase = true) ||
            com.moviznow.app.BuildConfig.VERSION_NAME.contains("test", ignoreCase = true) ||
            com.moviznow.app.BuildConfig.VERSION_NAME.contains("debug", ignoreCase = true) ||
            com.moviznow.app.BuildConfig.VERSION_NAME.contains("dev", ignoreCase = true)
    }

    private fun compareSemver(remoteRaw: String, localRaw: String): Int {
        val cleanRemote = remoteRaw.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-").substringBefore("+")
        val cleanLocal = localRaw.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-").substringBefore("+")
        if (cleanRemote.isBlank() || cleanLocal.isBlank()) return 0
        val rParts = cleanRemote.split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val lParts = cleanLocal.split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r.compareTo(l)
        }
        return 0
    }

    private fun evaluatePlayStoreUpdateFromPrefsOrVersion(remoteVersion: ContentVersionInfo? = null) {
        if (isTestBuild()) {
            _playStoreUpdateInfo.value = null
            return
        }

        val psVersion: String
        val psCode: Int
        val psWhatsNew: String
        val psUrl: String
        val psUpdatedAtPkt: String

        if (remoteVersion != null && !remoteVersion.notModified) {
            psVersion = remoteVersion.playStoreVersion.trim()
            psCode = remoteVersion.playStoreVersionCode
            psWhatsNew = remoteVersion.playStoreWhatsNew.trim()
            psUrl = remoteVersion.playStoreUrl.trim()
                .ifBlank { "https://play.google.com/store/apps/details?id=com.moviznow.app" }
            psUpdatedAtPkt = remoteVersion.playStoreUpdatedAtPkt.trim()

            prefs.edit()
                .putString("play_store_version", psVersion)
                .putInt("play_store_version_code", psCode)
                .putString("play_store_whats_new", psWhatsNew)
                .putString("play_store_url", psUrl)
                .putString("play_store_updated_at_pkt", psUpdatedAtPkt)
                .apply()
        } else {
            psVersion = (prefs.getString("play_store_version", "") ?: "").trim()
            psCode = prefs.getInt("play_store_version_code", 0)
            psWhatsNew = (prefs.getString("play_store_whats_new", "") ?: "").trim()
            psUrl = (prefs.getString("play_store_url", "") ?: "").trim()
                .ifBlank { "https://play.google.com/store/apps/details?id=com.moviznow.app" }
            psUpdatedAtPkt = (prefs.getString("play_store_updated_at_pkt", "") ?: "").trim()
        }

        if (psVersion.isBlank() && psCode <= 0) {
            _playStoreUpdateInfo.value = null
            return
        }

        val installedVersion = com.moviznow.app.BuildConfig.VERSION_NAME.trim()
        val installedCode = com.moviznow.app.BuildConfig.VERSION_CODE

        val isNewer = when {
            psVersion.isNotBlank() -> {
                val cmp = compareSemver(psVersion, installedVersion)
                cmp > 0 || (cmp == 0 && psCode > installedCode)
            }
            else -> psCode > installedCode
        }

        if (!isNewer) {
            _playStoreUpdateInfo.value = null
            return
        }

        val updateKey = "$psVersion|$psCode"
        if (dismissedPlayStoreKey == updateKey) {
            _playStoreUpdateInfo.value = null
            return
        }

        _playStoreUpdateInfo.value = PlayStoreUpdateInfo(
            installedVersion = installedVersion,
            installedVersionCode = installedCode,
            playStoreVersion = psVersion.ifBlank { installedVersion },
            playStoreVersionCode = psCode,
            whatsNew = psWhatsNew,
            playStoreUrl = psUrl,
            updatedAtPkt = psUpdatedAtPkt
        )
    }

    fun dismissPlayStoreUpdatePrompt() {
        val current = _playStoreUpdateInfo.value
        if (current != null) {
            dismissedPlayStoreKey = "${current.playStoreVersion}|${current.playStoreVersionCode}"
        }
        _playStoreUpdateInfo.value = null
    }

    private fun hasSignedInUser(): Boolean {
        if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null) return true
        val cachedProfile = com.moviznow.app.data.util.SafeStorage.getInstance(context).getCachedProfile()
        return cachedProfile != null && !cachedProfile.isGuest && cachedProfile.uid.isNotBlank()
    }

    private fun isPendingStandardUser(): Boolean {
        val cachedProfile = com.moviznow.app.data.util.SafeStorage.getInstance(context).getCachedProfile()
        return cachedProfile?.isPendingStandardUser == true
    }

    fun clearCatalogForPendingUser() {
        contentMap.clear()
        parsedChunkItemsCache.clear()
        lastSuccessfulCheckAtMs = 0L
        _contentItems.value = emptyList()
        _collections.value = emptyList()
        _isLoaded.value = true
    }

    private fun recordContentCheckTime(now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong("last_content_check_timestamp", now)
            .putLong("last_sync_timestamp", now)
            .apply()
        _lastContentCheckTime.value = now
        _lastSyncTime.value = now
    }

    suspend fun loadCatalog() = withContext(Dispatchers.IO) {
        // Do not check or load catalog, collections, or reviews until user is logged in
        if (!hasSignedInUser()) {
            return@withContext
        }
        if (_isLoaded.value && _contentItems.value.isNotEmpty()) return@withContext

        try {
            // 1. Prefer chunk-based cache on disk; fall back to legacy catalog_cache.json if present
            val loadedFromChunks = loadAndApplyChunksFromDisk()
            val loadedFromCache = if (loadedFromChunks) {
                loadCollections()
                loadReviews()
                true
            } else if (cacheFile.exists() && cacheFile.length() > 0) {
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
                loadCollections()
                loadReviews()
                false
            }

            // 2. If any required cache file is missing (catalog/chunks, metadata, collections, or reviews),
            // run checkAndSyncCatalog(force = false) so ONLY the missing or version-changed JSONs are demanded.
            evaluatePlayStoreUpdateFromPrefsOrVersion(null)
            val missingMetadata = loadedFromChunks && (!metadataCacheFile.exists() || metadataCacheFile.length() == 0L)
            if (!loadedFromCache || missingMetadata || !collectionsCacheFile.exists() || !reviewsCacheFile.exists()) {
                checkAndSyncCatalog(force = false)
            }

            _isLoaded.value = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun writeFileAtomically(targetFile: File, content: String): Boolean {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return try {
            tempFile.writeText(content, Charsets.UTF_8)
            if (targetFile.exists() && !targetFile.delete()) {
                // Fallback direct overwrite if delete fails
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
                return true
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            try {
                targetFile.writeText(content, Charsets.UTF_8)
                true
            } catch (fallbackErr: Exception) {
                fallbackErr.printStackTrace()
                false
            } finally {
                runCatching { if (tempFile.exists()) tempFile.delete() }
            }
        }
    }

    private fun parseAndApplyCatalog(rawJson: String) {
        parseAndApplyCatalog(JSONObject(rawJson))
    }

    private fun parseAndApplyCatalog(root: JSONObject) {
        val expAt = root.optString("exportedAt", root.optString("version", "")).trim()
        val expAtPkt = root.optString("exportedAtPkt", "").trim()
        if (expAt.isNotEmpty()) {
            _lastExportedAt.value = expAt
            prefs.edit().putString("last_exported_at_utc", expAt).apply()
        }
        if (expAtPkt.isNotEmpty()) {
            _lastExportedAtPkt.value = expAtPkt
            prefs.edit().putString("last_exported_at_pkt", expAtPkt).apply()
        }

        // Parse Metadata (Genres, Languages, Qualities)
        val metaMaps = if (root.has("metadata")) {
            parseAndApplyMetadataObject(root.getJSONObject("metadata"))
        } else {
            MetadataMaps()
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
                val item = parseContentItem(
                    obj,
                    metaMaps.genreMap,
                    metaMaps.langMap,
                    metaMaps.qualityMap,
                    metaMaps.qualityColorMap
                )
                if (item != null) {
                    val unifiedItem = com.moviznow.app.data.util.AutoMetadataEnricher.applyCachedEnrichment(
                        context = context,
                        content = item,
                        updateAccessTimestamp = false
                    )
                    parsedItems.add(unifiedItem)
                }
            }

            applyParsedContentList(parsedItems)
        }
    }

    private fun parseAndApplyMetadataObject(meta: JSONObject): MetadataMaps {
        val genreMap = mutableMapOf<String, String>()
        val langMap = mutableMapOf<String, String>()
        val qualityMap = mutableMapOf<String, String>()
        val qualityColorMap = mutableMapOf<String, String>()

        if (meta.has("genres")) {
            val gArr = meta.optJSONArray("genres")
            if (gArr != null) {
                val gList = mutableListOf<GenreItem>()
                for (i in 0 until gArr.length()) {
                    val gObj = gArr.optJSONObject(i) ?: continue
                    val id = gObj.optString("id", "")
                    val name = gObj.optString("name", "")
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        gList.add(GenreItem(id, name, gObj.optInt("order", i)))
                        genreMap[id] = name
                    }
                }
                _genres.value = gList.sortedWith(compareBy<GenreItem> { it.order }.thenBy { it.name })
            }
        }

        if (meta.has("languages")) {
            val lArr = meta.optJSONArray("languages")
            if (lArr != null) {
                val lList = mutableListOf<LanguageItem>()
                for (i in 0 until lArr.length()) {
                    val lObj = lArr.optJSONObject(i) ?: continue
                    val id = lObj.optString("id", "")
                    val name = lObj.optString("name", "")
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        lList.add(LanguageItem(id, name, lObj.optInt("order", i)))
                        langMap[id] = name
                    }
                }
                _languages.value = lList.sortedWith(compareBy<LanguageItem> { it.order }.thenBy { it.name })
            }
        }

        if (meta.has("qualities")) {
            val qArr = meta.optJSONArray("qualities")
            if (qArr != null) {
                val qList = mutableListOf<QualityItem>()
                for (i in 0 until qArr.length()) {
                    val qObj = qArr.optJSONObject(i) ?: continue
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
                _qualities.value = qList.sortedWith(compareBy<QualityItem> { it.order }.thenBy { it.name })
            }
        }

        return MetadataMaps(genreMap, langMap, qualityMap, qualityColorMap)
    }

    private fun applyParsedContentList(parsedItems: List<ContentItem>) {
        val sortedItems = parsedItems
            .distinctBy { it.id }
            .sortedByDescending { it.order }
        val newIds = sortedItems.mapTo(HashSet(sortedItems.size)) { it.id }
        val hasNewlyAdded = isLibraryInitialized &&
            prevLibraryIds.isNotEmpty() &&
            sortedItems.any { it.id !in prevLibraryIds }

        prevLibraryIds = newIds
        if (sortedItems.isNotEmpty()) {
            isLibraryInitialized = true
        }

        _contentItems.value = sortedItems
        val newMap = java.util.concurrent.ConcurrentHashMap<String, ContentItem>(sortedItems.size)
        sortedItems.forEach { newMap[it.id] = it }
        contentMap = newMap

        if (hasNewlyAdded) {
            _newContentAddedVersion.value = _newContentAddedVersion.value + 1L
        }
    }

    private fun parseChunkJsonObject(
        fallbackChunkId: String,
        root: JSONObject,
        metaMaps: MetadataMaps
    ): Pair<String, List<ContentItem>> {
        val fileChunkId = root.optString("chunkId", fallbackChunkId).ifBlank { fallbackChunkId }
        val chunkItems = mutableListOf<ContentItem>()
        val itemsObj = root.optJSONObject("items")
        if (itemsObj != null) {
            val keys = itemsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val itemObj = itemsObj.optJSONObject(key) ?: continue
                if (!itemObj.has("id") || itemObj.optString("id", "").isBlank()) {
                    itemObj.put("id", key)
                }
                if (!itemObj.has("chunkId") || itemObj.optString("chunkId", "").isBlank()) {
                    itemObj.put("chunkId", fileChunkId)
                }
                val item = parseContentItem(
                    itemObj,
                    metaMaps.genreMap,
                    metaMaps.langMap,
                    metaMaps.qualityMap,
                    metaMaps.qualityColorMap
                )
                if (item != null) {
                    val unifiedItem = com.moviznow.app.data.util.AutoMetadataEnricher.applyCachedEnrichment(
                        context = context,
                        content = item,
                        updateAccessTimestamp = false
                    )
                    chunkItems.add(unifiedItem)
                }
            }
        } else {
            val itemsArr = root.optJSONArray("items")
            if (itemsArr != null) {
                for (i in 0 until itemsArr.length()) {
                    val itemObj = itemsArr.optJSONObject(i) ?: continue
                    if (!itemObj.has("chunkId") || itemObj.optString("chunkId", "").isBlank()) {
                        itemObj.put("chunkId", fileChunkId)
                    }
                    val item = parseContentItem(
                        itemObj,
                        metaMaps.genreMap,
                        metaMaps.langMap,
                        metaMaps.qualityMap,
                        metaMaps.qualityColorMap
                    )
                    if (item != null) {
                        val unifiedItem = com.moviznow.app.data.util.AutoMetadataEnricher.applyCachedEnrichment(
                            context = context,
                            content = item,
                            updateAccessTimestamp = false
                        )
                        chunkItems.add(unifiedItem)
                    }
                }
            }
        }
        return fileChunkId to chunkItems
    }

    private suspend fun loadAndApplyChunksFromDisk(): Boolean = coroutineScope {
        val metaMaps = if (metadataCacheFile.exists() && metadataCacheFile.length() > 0L) {
            try {
                parseAndApplyMetadataObject(JSONObject(metadataCacheFile.readText(Charsets.UTF_8)))
            } catch (e: Exception) {
                e.printStackTrace()
                MetadataMaps()
            }
        } else {
            MetadataMaps()
        }
        cachedMetadataMaps = metaMaps

        if (!chunksDir.exists()) return@coroutineScope false
        val chunkFiles = chunksDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?: return@coroutineScope false
        if (chunkFiles.isEmpty()) return@coroutineScope false

        val chunkResults = chunkFiles.map { file ->
            async(Dispatchers.Default) {
                try {
                    val root = JSONObject(file.readText(Charsets.UTF_8))
                    parseChunkJsonObject(file.nameWithoutExtension, root, metaMaps)
                } catch (e: Exception) {
                    e.printStackTrace()
                    file.nameWithoutExtension to emptyList()
                }
            }
        }.awaitAll()

        parsedChunkItemsCache.clear()
        val parsedItems = ArrayList<ContentItem>(chunkFiles.size * 250)
        for ((chunkId, items) in chunkResults) {
            if (items.isNotEmpty()) {
                parsedChunkItemsCache[chunkId] = items
                parsedItems.addAll(items)
            }
        }

        if (parsedItems.isEmpty()) return@coroutineScope false
        applyParsedContentList(parsedItems)
        true
    }

    private fun parseSingleCollection(c: JSONObject, defaultId: String): CollectionItem? {
        val id = c.optString("id", defaultId).ifEmpty { defaultId }
        val title = c.optString("title", "")
        val desc = c.optString("description", "")
        val cIdsArr = c.optJSONArray("contentIds")
        val cIds = mutableListOf<String>()
        if (cIdsArr != null) {
            val seenIds = HashSet<String>(cIdsArr.length())
            for (j in 0 until cIdsArr.length()) {
                val cid = cIdsArr.optString(j, "")
                if (cid.isNotBlank() && seenIds.add(cid)) cIds.add(cid)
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
        _collections.value = collList.distinctBy { it.id }.sortedBy { it.order }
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
            val trimmed = rawReviews.trim()
            val rList = mutableListOf<ReviewItem>()

            fun appendFromJsonObject(rObj: JSONObject, fallbackId: String) {
                val id = rObj.optString("id", fallbackId).ifBlank { fallbackId }
                rList.add(
                    ReviewItem(
                        id = id,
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

            if (trimmed.startsWith("[")) {
                val rArr = JSONArray(trimmed)
                for (i in 0 until rArr.length()) {
                    val rObj = rArr.optJSONObject(i) ?: continue
                    appendFromJsonObject(rObj, "rev_$i")
                }
            } else if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val itemsObj = root.optJSONObject("items")
                val itemsArr = root.optJSONArray("items") ?: root.optJSONArray("reviews")
                if (itemsObj != null) {
                    val keys = itemsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val rObj = itemsObj.optJSONObject(key) ?: continue
                        appendFromJsonObject(rObj, key)
                    }
                } else if (itemsArr != null) {
                    for (i in 0 until itemsArr.length()) {
                        val rObj = itemsArr.optJSONObject(i) ?: continue
                        appendFromJsonObject(rObj, "rev_$i")
                    }
                }
            }

            _reviews.value = rList
                .distinctBy { it.id }
                .sortedByDescending { it.date }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Fast, freshness-guaranteed catalog synchronization:
     * 1. Conditional ETag check on lightweight content_version.json (~120ms 304 Not Modified when unchanged).
     * 2. When changed or forced, resolves HEAD commit SHA once and downloads catalog, collections, and reviews
     *    IN PARALLEL using immutable commit-pinned gzip URLs (~4.2x smaller than API raw & zero CDN staleness).
     * 3. Parses catalog JSON ONCE (no double parsing), verifies catalog exportedAt matches content_version.json
     *    (retrying via direct Contents API if mismatched), writes atomically to disk, and commits the ACTUAL
     *    applied catalog timestamp so stale files can never poison local version markers.
     */
    suspend fun checkAndSyncCatalog(force: Boolean = false): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        // Strictly do not check or download catalog, collections, or reviews until user is logged in
        if (!hasSignedInUser()) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Sign in required")
        }
        // For background checks, skip cleanly if a sync is already running; for forced checks, wait for mutex and run fresh!
        if (!force && syncMutex.isLocked) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, _contentItems.value.size, "Sync already in progress")
        }

        syncMutex.withLock {
            _isSyncing.value = true
            try {
                val remoteTransport = RemoteCatalogTransport(context)
                val sharedClient = RemoteCatalogTransport.sharedClient

                val currentExportedAt = _lastExportedAt.value.ifEmpty {
                    prefs.getString("last_exported_at_utc", "") ?: ""
                }.trim()
                val currentExportedAtPkt = _lastExportedAtPkt.value.ifEmpty {
                    prefs.getString("last_exported_at_pkt", "") ?: ""
                }.trim()
                val currentCatalogVersion = (prefs.getString("last_catalog_version", "") ?: "").trim()
                val currentMetadataVersion = (prefs.getString("last_metadata_version", "") ?: "").trim()
                val currentCollectionsVersion = (prefs.getString("last_collections_version", "") ?: "").trim()
                val currentReviewsVersion = (prefs.getString("last_reviews_version", "") ?: "").trim()
                val savedVersionEtag = (prefs.getString("last_version_etag", "") ?: "").trim()

                val savedChunkVersions = mutableMapOf<String, String>()
                try {
                    val rawMapJson = prefs.getString("last_chunk_versions_json", "{}") ?: "{}"
                    val mapObj = JSONObject(rawMapJson)
                    val keys = mapObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = mapObj.optString(k, "").trim()
                        if (v.isNotEmpty()) savedChunkVersions[k] = v
                    }
                } catch (_: Exception) {}

                val hasChunkDiskCache = savedChunkVersions.isNotEmpty() &&
                    savedChunkVersions.keys.all { cid ->
                        val f = File(chunksDir, "$cid.json")
                        f.exists() && f.length() > 0L
                    } &&
                    metadataCacheFile.exists() && metadataCacheFile.length() > 0L

                val hasLegacyDiskCache = cacheFile.exists() && cacheFile.length() > 0L

                val hasCompleteLocalCache =
                    (hasChunkDiskCache || hasLegacyDiskCache) &&
                        _contentItems.value.isNotEmpty() &&
                        collectionsCacheFile.exists() && collectionsCacheFile.length() > 0 &&
                        reviewsCacheFile.exists() && reviewsCacheFile.length() > 0

                // Cooldown guard: avoid back-to-back startup/resume duplicate checks inside 4s
                if (!force && hasCompleteLocalCache && (System.currentTimeMillis() - lastSuccessfulCheckAtMs) < minBackgroundCheckIntervalMs) {
                    val pktDisplay = if (currentExportedAtPkt.isNotEmpty()) " ($currentExportedAtPkt)" else ""
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = _contentItems.value.size,
                        message = "Catalog is already up to date$pktDisplay",
                        isUpToDate = true,
                        exportedAt = currentExportedAt,
                        exportedAtPkt = currentExportedAtPkt
                    )
                }

                // Step 1: Fast conditional ETag check on content_version.json;
                // when force or missing local cache, speculatively resolve commit SHA in parallel
                val shouldSpeculateCommitSha = force || !hasCompleteLocalCache || savedVersionEtag.isEmpty()
                val contentVersionUrl = remoteTransport.getContentVersionUrl()
                val (remoteVersionResult, speculativeCommitSha) = coroutineScope {
                    val verJob = async(Dispatchers.IO) {
                        remoteTransport.fetchRemoteContentVersion(
                            previousEtag = savedVersionEtag.takeIf { !force && hasCompleteLocalCache && it.isNotEmpty() },
                            bypassEtag = force || !hasCompleteLocalCache
                        )
                    }
                    val shaJob = if (shouldSpeculateCommitSha) {
                        async(Dispatchers.IO) {
                            RemoteCatalogTransport.resolveLatestCommitShaForUrl(
                                sharedClient,
                                contentVersionUrl,
                                bypassCache = force
                            )
                        }
                    } else null
                    verJob.await() to shaJob?.await()
                }

                val remoteVersion = remoteVersionResult.getOrNull()
                if (remoteVersion != null) {
                    evaluatePlayStoreUpdateFromPrefsOrVersion(remoteVersion)
                }

                // Fast-path: GitHub returned 304 Not Modified and local disk+memory cache is complete
                if (!force && remoteVersion?.notModified == true && hasCompleteLocalCache) {
                    lastSuccessfulCheckAtMs = System.currentTimeMillis()
                    recordContentCheckTime()
                    val pktDisplay = if (currentExportedAtPkt.isNotEmpty()) " ($currentExportedAtPkt)" else ""
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = _contentItems.value.size,
                        message = "Catalog is already up to date$pktDisplay",
                        isUpToDate = true,
                        exportedAt = currentExportedAt,
                        exportedAtPkt = currentExportedAtPkt
                    )
                }

                // Step 2: Chunk-mode incremental sync when `chunks` manifest exists in content_version.json
                if (remoteVersion != null && remoteVersion.chunkEntries.isNotEmpty()) {
                    val remoteChunks = remoteVersion.chunkEntries
                    val existingDiskChunkIds = chunksDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                        ?.map { it.nameWithoutExtension }
                        ?.toSet()
                        ?: emptySet()

                    val needMetadata = force ||
                        !metadataCacheFile.exists() ||
                        metadataCacheFile.length() == 0L ||
                        (remoteVersion.metadataVersion.isNotEmpty() && currentMetadataVersion != remoteVersion.metadataVersion)

                    val neededChunks = remoteChunks.values.filter { entry ->
                        val localFile = File(chunksDir, "${entry.id}.json")
                        force ||
                            !localFile.exists() ||
                            localFile.length() == 0L ||
                            (entry.updatedAt.isNotEmpty() && savedChunkVersions[entry.id] != entry.updatedAt)
                    }

                    val removedChunkIds = (savedChunkVersions.keys + existingDiskChunkIds) - remoteChunks.keys

                    val needCollections = force ||
                        !collectionsCacheFile.exists() ||
                        collectionsCacheFile.length() == 0L ||
                        (remoteVersion.collectionsVersion.isNotEmpty() && currentCollectionsVersion != remoteVersion.collectionsVersion)

                    val needReviews = force ||
                        !reviewsCacheFile.exists() ||
                        reviewsCacheFile.length() == 0L ||
                        (remoteVersion.reviewsVersion.isNotEmpty() && currentReviewsVersion != remoteVersion.reviewsVersion)

                    val effectiveSyncedAt = remoteVersion.chunksSyncedAt.ifEmpty {
                        remoteVersion.exportedAt.ifEmpty { remoteVersion.version }
                    }
                    val effectiveSyncedAtPkt = remoteVersion.chunksSyncedAtPkt.ifEmpty {
                        remoteVersion.exportedAtPkt
                    }

                    if (!force && !needMetadata && neededChunks.isEmpty() && removedChunkIds.isEmpty() && !needCollections && !needReviews) {
                        if (remoteVersion.etag.isNotEmpty()) {
                            prefs.edit().putString("last_version_etag", remoteVersion.etag).apply()
                        }
                        lastSuccessfulCheckAtMs = System.currentTimeMillis()
                        recordContentCheckTime()
                        val pktDisplay = if (effectiveSyncedAtPkt.isNotEmpty()) " ($effectiveSyncedAtPkt)" else ""
                        return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                            isSuccess = true,
                            itemCount = _contentItems.value.size,
                            message = "Catalog is already up to date$pktDisplay",
                            isUpToDate = true,
                            exportedAt = effectiveSyncedAt,
                            exportedAtPkt = effectiveSyncedAtPkt
                        )
                    }

                    val commitSha = speculativeCommitSha ?: RemoteCatalogTransport.resolveLatestCommitShaForUrl(
                        sharedClient,
                        contentVersionUrl
                    )

                    // Download ONLY missing or version-changed JSON files in parallel
                    val (metaResult, chunkResults, collResult, revResult) = coroutineScope {
                        val metaJob = if (needMetadata) {
                            async(Dispatchers.IO) {
                                RemoteCatalogTransport.fetchCommitPinnedFreshBody(
                                    sharedClient,
                                    remoteTransport.buildRawUrlForRepoPath(remoteVersion.metadataPath),
                                    commitSha
                                )
                            }
                        } else null

                        val chunkJobs = neededChunks.associate { entry ->
                            entry to async(Dispatchers.IO) {
                                RemoteCatalogTransport.fetchCommitPinnedFreshBody(
                                    sharedClient,
                                    remoteTransport.buildRawUrlForRepoPath(entry.path),
                                    commitSha
                                )
                            }
                        }

                        val collJob = if (needCollections) {
                            async(Dispatchers.IO) {
                                RemoteCatalogTransport.fetchCommitPinnedFreshBody(
                                    sharedClient,
                                    remoteTransport.buildRawUrlForRepoPath(remoteVersion.collectionsPath),
                                    commitSha
                                )
                            }
                        } else null

                        val revJob = if (needReviews) {
                            async(Dispatchers.IO) {
                                RemoteCatalogTransport.fetchCommitPinnedFreshBody(
                                    sharedClient,
                                    remoteTransport.buildRawUrlForRepoPath(remoteVersion.reviewsPath),
                                    commitSha
                                )
                            }
                        } else null

                        val awaitedChunks = chunkJobs.mapValues { (_, job) -> job.await() }
                        Tuple4(
                            metaJob?.await(),
                            awaitedChunks,
                            collJob?.await(),
                            revJob?.await()
                        )
                    }

                    if (!chunksDir.exists()) {
                        chunksDir.mkdirs()
                    }

                    var allSucceeded = true
                    var nextMetadataVer = currentMetadataVersion
                    var nextCollectionsVer = currentCollectionsVersion
                    var nextReviewsVer = currentReviewsVersion

                    // Validate downloaded JSONs & apply in-memory updates first
                    var metaBodyToWrite: String? = null
                    if (needMetadata) {
                        val body = metaResult?.getOrNull()
                        if (!body.isNullOrBlank()) {
                            try {
                                val metaObj = JSONObject(body)
                                cachedMetadataMaps = parseAndApplyMetadataObject(metaObj)
                                metaBodyToWrite = body
                                nextMetadataVer = remoteVersion.metadataVersion.ifEmpty {
                                    metaObj.optString("updatedAt", effectiveSyncedAt).trim()
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                allSucceeded = false
                            }
                        } else {
                            allSucceeded = false
                        }
                    }

                    val validChunksToWrite = mutableMapOf<String, Pair<String, JSONObject>>()
                    for ((entry, res) in chunkResults) {
                        val body = res.getOrNull()
                        if (!body.isNullOrBlank()) {
                            try {
                                val chunkObj = JSONObject(body)
                                if (chunkObj.has("items")) {
                                    validChunksToWrite[entry.id] = body to chunkObj
                                    savedChunkVersions[entry.id] = entry.updatedAt.ifEmpty {
                                        chunkObj.optString("updatedAt", effectiveSyncedAt).trim()
                                    }
                                } else {
                                    allSucceeded = false
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                allSucceeded = false
                            }
                        } else {
                            allSucceeded = false
                        }
                    }

                    for (removedId in removedChunkIds) {
                        savedChunkVersions.remove(removedId)
                        parsedChunkItemsCache.remove(removedId)
                    }

                    val collBodyToWrite = if (needCollections) {
                        val body = collResult?.getOrNull()
                        if (!body.isNullOrBlank()) {
                            nextCollectionsVer = remoteVersion.collectionsVersion.ifEmpty { effectiveSyncedAt }
                            body
                        } else {
                            allSucceeded = false
                            null
                        }
                    } else null

                    val revBodyToWrite = if (needReviews) {
                        val body = revResult?.getOrNull()
                        if (!body.isNullOrBlank()) {
                            nextReviewsVer = remoteVersion.reviewsVersion.ifEmpty { effectiveSyncedAt }
                            body
                        } else {
                            allSucceeded = false
                            null
                        }
                    } else null

                    // Execute disk writes, deletes, collections/reviews parsing, and incremental chunk parsing IN PARALLEL
                    val canUpdateIncrementallyInMemory = !needMetadata &&
                        !force &&
                        parsedChunkItemsCache.isNotEmpty() &&
                        savedChunkVersions.keys.all { cid ->
                            validChunksToWrite.containsKey(cid) || parsedChunkItemsCache.containsKey(cid)
                        }

                    coroutineScope {
                        val ioJobs = mutableListOf<kotlinx.coroutines.Deferred<Any?>>()

                        if (metaBodyToWrite != null) {
                            ioJobs += async(Dispatchers.IO) { writeFileAtomically(metadataCacheFile, metaBodyToWrite) }
                        }
                        for ((cid, pair) in validChunksToWrite) {
                            ioJobs += async(Dispatchers.IO) { writeFileAtomically(File(chunksDir, "$cid.json"), pair.first) }
                        }
                        for (removedId in removedChunkIds) {
                            ioJobs += async(Dispatchers.IO) {
                                runCatching {
                                    val f = File(chunksDir, "$removedId.json")
                                    if (f.exists()) f.delete()
                                }
                            }
                        }
                        if (collBodyToWrite != null) {
                            ioJobs += async(Dispatchers.IO) { writeFileAtomically(collectionsCacheFile, collBodyToWrite) }
                            ioJobs += async(Dispatchers.Default) { parseAndApplyCollections(collBodyToWrite) }
                        }
                        if (revBodyToWrite != null) {
                            ioJobs += async(Dispatchers.IO) { writeFileAtomically(reviewsCacheFile, revBodyToWrite) }
                            ioJobs += async(Dispatchers.Default) { parseAndApplyReviews(revBodyToWrite) }
                        }

                        if (canUpdateIncrementallyInMemory && (validChunksToWrite.isNotEmpty() || removedChunkIds.isNotEmpty())) {
                            val activeMetaMaps = cachedMetadataMaps
                            val parsedUpdates = validChunksToWrite.map { (cid, pair) ->
                                async(Dispatchers.Default) {
                                    val (_, items) = parseChunkJsonObject(cid, pair.second, activeMetaMaps)
                                    cid to items
                                }
                            }.awaitAll()
                            for ((cid, items) in parsedUpdates) {
                                parsedChunkItemsCache[cid] = items
                            }
                            applyParsedContentList(parsedChunkItemsCache.values.flatten())
                        }

                        ioJobs.awaitAll()
                    }

                    if (!canUpdateIncrementallyInMemory && (needMetadata || neededChunks.isNotEmpty() || removedChunkIds.isNotEmpty() || force)) {
                        loadAndApplyChunksFromDisk()
                    }

                    val versionsMapJson = JSONObject()
                    savedChunkVersions.forEach { (k, v) -> versionsMapJson.put(k, v) }

                    val now = System.currentTimeMillis()
                    lastSuccessfulCheckAtMs = now
                    val editor = prefs.edit()
                        .putLong("last_sync_timestamp", now)
                        .putLong("last_content_check_timestamp", now)
                        .putString("last_chunk_versions_json", versionsMapJson.toString())
                        .putString("last_metadata_version", nextMetadataVer)
                        .putString("last_collections_version", nextCollectionsVer)
                        .putString("last_reviews_version", nextReviewsVer)
                        .putString("last_exported_at_utc", effectiveSyncedAt)
                        .putString("last_exported_at_pkt", effectiveSyncedAtPkt)

                    if (allSucceeded && !remoteVersion.etag.isNullOrBlank()) {
                        editor.putString("last_version_etag", remoteVersion.etag)
                    } else if (!allSucceeded) {
                        editor.remove("last_version_etag")
                    }
                    if (!commitSha.isNullOrBlank()) {
                        editor.putString("last_commit_sha", commitSha)
                    }
                    editor.commit()

                    _lastSyncTime.value = now
                    _lastContentCheckTime.value = now
                    _lastExportedAt.value = effectiveSyncedAt
                    _lastExportedAtPkt.value = effectiveSyncedAtPkt
                    _isLoaded.value = true

                    if (!allSucceeded && _contentItems.value.isEmpty()) {
                        return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                            false,
                            0,
                            "Failed to download catalog chunks from cloud server"
                        )
                    }

                    val count = _contentItems.value.size
                    val pktMsg = if (effectiveSyncedAtPkt.isNotEmpty()) " (Updated: $effectiveSyncedAtPkt)" else ""
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = count,
                        message = "Catalog successfully synchronized$pktMsg",
                        isUpToDate = false,
                        exportedAt = effectiveSyncedAt,
                        exportedAtPkt = effectiveSyncedAtPkt
                    )
                }

                // Compare all version fields when 200 OK returned (Legacy monolithic fallback)
                if (!force && remoteVersion != null && hasCompleteLocalCache &&
                    (remoteVersion.exportedAt.isNotEmpty() || remoteVersion.exportedAtPkt.isNotEmpty())
                ) {
                    val isSameUtc = remoteVersion.exportedAt.isEmpty() || remoteVersion.exportedAt == currentExportedAt
                    val isSamePkt = remoteVersion.exportedAtPkt.isEmpty() || remoteVersion.exportedAtPkt == currentExportedAtPkt
                    val isSameCatalogVer = remoteVersion.catalogVersion.isEmpty() || currentCatalogVersion.isEmpty() || remoteVersion.catalogVersion == currentCatalogVersion
                    val isSameCollVer = remoteVersion.collectionsVersion.isEmpty() || currentCollectionsVersion.isEmpty() || remoteVersion.collectionsVersion == currentCollectionsVersion
                    val isSameRevVer = remoteVersion.reviewsVersion.isEmpty() || currentReviewsVersion.isEmpty() || remoteVersion.reviewsVersion == currentReviewsVersion
                    val hasAtLeastOneMatch = (remoteVersion.exportedAt.isNotEmpty() && remoteVersion.exportedAt == currentExportedAt) ||
                        (remoteVersion.exportedAtPkt.isNotEmpty() && remoteVersion.exportedAtPkt == currentExportedAtPkt)

                    if (isSameUtc && isSamePkt && isSameCatalogVer && isSameCollVer && isSameRevVer && hasAtLeastOneMatch) {
                        if (remoteVersion.etag.isNotEmpty()) {
                            prefs.edit().putString("last_version_etag", remoteVersion.etag).apply()
                        }
                        lastSuccessfulCheckAtMs = System.currentTimeMillis()
                        recordContentCheckTime()
                        val pktDisplay = if (remoteVersion.exportedAtPkt.isNotEmpty()) " (${remoteVersion.exportedAtPkt})" else ""
                        return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                            isSuccess = true,
                            itemCount = _contentItems.value.size,
                            message = "Catalog is already up to date$pktDisplay",
                            isUpToDate = true,
                            exportedAt = remoteVersion.exportedAt,
                            exportedAtPkt = remoteVersion.exportedAtPkt
                        )
                    }
                }

                // Step 2 (Legacy): Resolve latest commit SHA once, then download Catalog + Collections + Reviews IN PARALLEL (gzip!)
                val catalogUrl = remoteVersion?.catalogUrl?.ifEmpty { null } ?: remoteTransport.getCatalogUrl()
                val collectionsUrl = remoteVersion?.collectionsUrl?.ifEmpty { null } ?: remoteTransport.getCollectionsUrl()
                val reviewsUrl = remoteVersion?.reviewsUrl?.ifEmpty { null } ?: remoteTransport.getReviewsUrl()

                val commitSha = speculativeCommitSha ?: RemoteCatalogTransport.resolveLatestCommitShaForUrl(sharedClient, catalogUrl)

                val (catalogBodyResult, collectionsBodyResult, reviewsBodyResult) = coroutineScope {
                    val catalogJob = async(Dispatchers.IO) {
                        RemoteCatalogTransport.fetchCommitPinnedFreshBody(sharedClient, catalogUrl, commitSha)
                    }
                    val collectionsJob = async(Dispatchers.IO) {
                        RemoteCatalogTransport.fetchCommitPinnedFreshBody(sharedClient, collectionsUrl, commitSha)
                    }
                    val reviewsJob = async(Dispatchers.IO) {
                        RemoteCatalogTransport.fetchCommitPinnedFreshBody(sharedClient, reviewsUrl, commitSha)
                    }
                    Triple(catalogJob.await(), collectionsJob.await(), reviewsJob.await())
                }

                var catalogBody = catalogBodyResult.getOrElse { err ->
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        false,
                        0,
                        "Failed to sync from cloud server: ${RemoteCatalogTransport.sanitizeErrorMessage(err, "Network error")}"
                    )
                }

                // Parse catalog JSON ONCE (eliminates redundant second 2.9MB JSON parse!)
                var catalogRoot = JSONObject(catalogBody)
                if (!catalogRoot.has("content") || catalogRoot.optJSONArray("content") == null) {
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Invalid catalog format (missing 'content' array)")
                }

                // Freshness guard: if downloaded catalog timestamp lags behind content_version.json,
                // force a direct uncached GitHub Contents API raw fetch on main before replacing.
                val expectedExpAt = remoteVersion?.exportedAt?.trim().orEmpty()
                var catalogExpAt = catalogRoot.optString("exportedAt", catalogRoot.optString("version", "")).trim()
                if (expectedExpAt.isNotEmpty() && catalogExpAt.isNotEmpty() && catalogExpAt != expectedExpAt) {
                    val retryBody = RemoteCatalogTransport.fetchApiRawBody(sharedClient, catalogUrl, null).getOrNull()
                    if (!retryBody.isNullOrBlank()) {
                        try {
                            val retryRoot = JSONObject(retryBody)
                            if (retryRoot.has("content") && retryRoot.optJSONArray("content") != null) {
                                catalogBody = retryBody
                                catalogRoot = retryRoot
                                catalogExpAt = retryRoot.optString("exportedAt", retryRoot.optString("version", "")).trim()
                            }
                        } catch (_: Exception) {
                            // Keep already validated catalogRoot
                        }
                    }
                }

                // Atomically replace catalog cache on disk and apply already-parsed JSONObject to memory
                writeFileAtomically(cacheFile, catalogBody)
                parseAndApplyCatalog(catalogRoot)

                // Atomically replace Collections JSON
                try {
                    val collectionsBody = collectionsBodyResult.getOrNull()
                    if (!collectionsBody.isNullOrEmpty()) {
                        writeFileAtomically(collectionsCacheFile, collectionsBody)
                        parseAndApplyCollections(collectionsBody)
                    }
                } catch (err: Exception) {
                    err.printStackTrace()
                }

                // Atomically replace Reviews JSON
                try {
                    val reviewsBody = reviewsBodyResult.getOrNull()
                    if (!reviewsBody.isNullOrEmpty()) {
                        writeFileAtomically(reviewsCacheFile, reviewsBody)
                        parseAndApplyReviews(reviewsBody)
                    }
                } catch (err: Exception) {
                    err.printStackTrace()
                }

                // Persist the ACTUAL applied catalog version (NEVER mark a stale catalog as matching a newer content_version.json)
                val now = System.currentTimeMillis()
                lastSuccessfulCheckAtMs = now
                val catalogExpAtPkt = catalogRoot.optString("exportedAtPkt", "").trim()
                val actualExportedAt = catalogExpAt.ifEmpty { expectedExpAt }
                val actualExportedAtPkt = catalogExpAtPkt.ifEmpty { remoteVersion?.exportedAtPkt?.trim().orEmpty() }
                val isVersionFullyMatched = expectedExpAt.isEmpty() || actualExportedAt == expectedExpAt

                val editor = prefs.edit()
                    .putLong("last_sync_timestamp", now)
                    .putLong("last_content_check_timestamp", now)
                    .putString("last_exported_at_utc", actualExportedAt)
                    .putString("last_exported_at_pkt", actualExportedAtPkt)
                    .putString("last_catalog_version", catalogRoot.optString("catalogVersion", actualExportedAt).trim())
                    .putString("last_collections_version", remoteVersion?.collectionsVersion?.ifEmpty { actualExportedAt } ?: actualExportedAt)
                    .putString("last_reviews_version", remoteVersion?.reviewsVersion?.ifEmpty { actualExportedAt } ?: actualExportedAt)

                if (isVersionFullyMatched && !remoteVersion?.etag.isNullOrBlank()) {
                    editor.putString("last_version_etag", remoteVersion!!.etag)
                } else {
                    editor.remove("last_version_etag")
                }
                if (!commitSha.isNullOrBlank()) {
                    editor.putString("last_commit_sha", commitSha)
                }
                // Synchronous commit on IO thread so immediate app kill never loses updated version markers
                editor.commit()

                _lastSyncTime.value = now
                _lastContentCheckTime.value = now
                _lastExportedAt.value = actualExportedAt
                _lastExportedAtPkt.value = actualExportedAtPkt
                _isLoaded.value = true

                val count = _contentItems.value.size
                val pktMsg = if (actualExportedAtPkt.isNotEmpty()) " (Updated: $actualExportedAtPkt)" else ""
                return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                    isSuccess = true,
                    itemCount = count,
                    message = "Catalog successfully synchronized$pktMsg",
                    isUpToDate = false,
                    exportedAt = actualExportedAt,
                    exportedAtPkt = actualExportedAtPkt
                )
            } catch (e: Exception) {
                return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                    false,
                    0,
                    RemoteCatalogTransport.sanitizeErrorMessage(e, "Sync from cloud server failed")
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    /**
     * Downloads and hot-reloads the catalog from a remote JSON file (GitHub Raw or web URL).
     * Backwards compatible delegate to checkAndSyncCatalog.
     */
    suspend fun syncCatalogFromRemote(remoteUrl: String? = null): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        if (!remoteUrl.isNullOrBlank()) {
            val remoteTransport = RemoteCatalogTransport(context)
            remoteTransport.setCatalogUrl(remoteUrl)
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
            if (metadataCacheFile.exists()) {
                metadataCacheFile.delete()
            }
            if (chunksDir.exists()) {
                chunksDir.listFiles()?.forEach { it.delete() }
            }
            if (collectionsCacheFile.exists()) {
                collectionsCacheFile.delete()
            }
            if (reviewsCacheFile.exists()) {
                reviewsCacheFile.delete()
            }
            parsedChunkItemsCache.clear()
            lastSuccessfulCheckAtMs = 0L
            prefs.edit()
                .remove("last_sync_timestamp")
                .remove("last_content_check_timestamp")
                .remove("last_exported_at_utc")
                .remove("last_exported_at_pkt")
                .remove("last_catalog_version")
                .remove("last_chunk_versions_json")
                .remove("last_metadata_version")
                .remove("last_collections_version")
                .remove("last_reviews_version")
                .remove("last_version_etag")
                .remove("last_commit_sha")
                .commit()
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

        fun firstNonBlankString(target: JSONObject, vararg keys: String): String {
            for (k in keys) {
                val raw = target.opt(k)
                if (raw == null || raw === JSONObject.NULL) continue
                val str = raw.toString().trim()
                if (str.isNotEmpty() && !str.equals("null", ignoreCase = true)) {
                    return str
                }
            }
            return ""
        }

        fun firstIntOrNull(target: JSONObject, vararg keys: String): Int? {
            for (k in keys) {
                if (!target.has(k) || target.isNull(k)) continue
                val raw = target.opt(k) ?: continue
                when (raw) {
                    is Number -> return raw.toInt()
                    is String -> raw.trim().toIntOrNull()?.let { return it }
                }
            }
            return null
        }

        fun firstBool(target: JSONObject, vararg keys: String, defaultValue: Boolean = false): Boolean {
            for (k in keys) {
                if (!target.has(k) || target.isNull(k)) continue
                val raw = target.opt(k) ?: continue
                when (raw) {
                    is Boolean -> return raw
                    is Number -> return raw.toInt() != 0
                    is String -> {
                        val low = raw.trim().lowercase()
                        if (low == "true" || low == "1" || low == "yes") return true
                        if (low == "false" || low == "0" || low == "no") return false
                    }
                }
            }
            return defaultValue
        }

        fun unwrapJsonContainer(raw: Any?): Any? {
            var resolved: Any? = raw
            var depth = 0
            while (resolved is String && depth < 3) {
                val trimmed = resolved.trim()
                if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true) || trimmed == "[]") {
                    return null
                }
                resolved = try {
                    when {
                        trimmed.startsWith("[") -> JSONArray(trimmed)
                        trimmed.startsWith("{") -> JSONObject(trimmed)
                        else -> null
                    }
                } catch (_: Exception) {
                    null
                }
                depth++
            }
            return if (resolved === JSONObject.NULL) null else resolved
        }

        fun parseJsonObjectList(vararg candidates: Any?, singleObjectKeys: Set<String>): List<JSONObject> {
            for (candidate in candidates) {
                val unwrapped = unwrapJsonContainer(candidate) ?: continue
                val list = mutableListOf<JSONObject>()
                when (unwrapped) {
                    is JSONArray -> {
                        for (i in 0 until unwrapped.length()) {
                            val item = unwrapped.opt(i)
                            when (item) {
                                is JSONObject -> list.add(item)
                                is String -> {
                                    val parsed = unwrapJsonContainer(item) as? JSONObject
                                    if (parsed != null) list.add(parsed)
                                }
                            }
                        }
                    }
                    is JSONObject -> {
                        val looksLikeSingleObj = singleObjectKeys.any { unwrapped.has(it) && !unwrapped.isNull(it) }
                        if (looksLikeSingleObj) {
                            list.add(unwrapped)
                        } else {
                            val keys = unwrapped.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val entry = unwrapJsonContainer(unwrapped.opt(k))
                                if (entry is JSONObject) {
                                    list.add(entry)
                                }
                            }
                        }
                    }
                }
                if (list.isNotEmpty()) return list
            }
            return emptyList()
        }

        val chunkId = firstNonBlankString(obj, "chunkId")
        val normalizedChunkId = chunkId.removePrefix("content_chunk_")
        val explicitType = firstNonBlankString(obj, "type", "typ")
        val title = firstNonBlankString(obj, "tit", "title")
        val secondTitle = firstNonBlankString(obj, "secondTitle")
        val description = firstNonBlankString(obj, "dsc", "plot", "description")
        val posterUrl = firstNonBlankString(obj, "pos", "posterUrl")
        val backdropUrl = firstNonBlankString(obj, "backdropUrl")
        val trailerUrl = firstNonBlankString(obj, "trai", "trailerUrl")
        val sampleUrl = firstNonBlankString(obj, "smp", "sampleUrl")
        val year = firstIntOrNull(obj, "yea", "year") ?: 0
        val runtime = firstNonBlankString(obj, "run", "runtime")
        val releaseDate = firstNonBlankString(obj, "rdte", "releaseDate")
        val country = firstNonBlankString(obj, "cnt", "country")
        val rating = firstNonBlankString(obj, "rat", "rating", "imdbRating")
        val imdbUrl = firstNonBlankString(obj, "imdb", "imdbLink")
        val imdbId = firstNonBlankString(obj, "imdbId")
        val rawQua = firstNonBlankString(obj, "qua", "qualityId")
        val quality = qualityMap[rawQua] ?: rawQua
        val qualityColor = qualityColorMap[rawQua] ?: qualityColorMap[quality.lowercase()] ?: ""
        val ottPlatform = firstNonBlankString(obj, "ott", "ottPlatform")
        val rawSta = firstNonBlankString(obj, "sta", "status").ifBlank { "p" }
        val status = when {
            rawSta.equals("p", true) -> "published"
            rawSta.equals("d", true) -> "draft"
            rawSta.equals("u", true) -> "upcoming"
            else -> rawSta
        }
        val rawIsUpcoming = firstBool(obj, "upc", "isUpcoming", defaultValue = status.equals("upcoming", true))
        val subtitles = firstBool(obj, "sub", "subtitles", defaultValue = false)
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
                val g = rawGen.optString(j, "").trim()
                if (g.isNotEmpty()) genres.add(genreMap[g] ?: g)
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
                val l = rawLan.optString(j, "").trim()
                if (l.isNotEmpty()) languages.add(langMap[l] ?: l)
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
                val c = rawCast.optString(j, "").trim()
                if (c.isNotEmpty()) cast.add(c)
            }
        }

        fun parseStreamLinkArray(vararg candidates: Any?, defaultPrefix: String): List<StreamLink> {
            for (candidate in candidates) {
                val result = mutableListOf<StreamLink>()
                val rawTrimmedStr = (candidate as? String)?.trim()
                if (rawTrimmedStr != null && rawTrimmedStr.startsWith("http", ignoreCase = true)) {
                    result.add(
                        StreamLink(
                            id = "${defaultPrefix}_0",
                            name = "Standard",
                            url = rawTrimmedStr,
                            size = "",
                            unit = "MB"
                        )
                    )
                    return result
                }

                val resolved = unwrapJsonContainer(candidate) ?: continue
                when (resolved) {
                    is JSONArray -> {
                        for (j in 0 until resolved.length()) {
                            val elem = resolved.opt(j)
                            when (elem) {
                                is JSONObject -> {
                                    val url = firstNonBlankString(elem, "ur", "url", "link", "href")
                                    if (url.isNotEmpty()) {
                                        result.add(
                                            StreamLink(
                                                id = firstNonBlankString(elem, "id").ifBlank { "${defaultPrefix}_$j" },
                                                name = firstNonBlankString(elem, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                                url = url,
                                                size = firstNonBlankString(elem, "sz", "size"),
                                                unit = firstNonBlankString(elem, "un", "unit").ifBlank { "MB" },
                                                isSample = firstBool(elem, "isSample", defaultValue = false)
                                            )
                                        )
                                    }
                                }
                                is String -> {
                                    val s = elem.trim()
                                    if (s.startsWith("http", ignoreCase = true)) {
                                        result.add(
                                            StreamLink(
                                                id = "${defaultPrefix}_$j",
                                                name = "Standard",
                                                url = s,
                                                size = "",
                                                unit = "MB"
                                            )
                                        )
                                    } else {
                                        val parsedElem = unwrapJsonContainer(s) as? JSONObject
                                        if (parsedElem != null) {
                                            val url = firstNonBlankString(parsedElem, "ur", "url", "link", "href")
                                            if (url.isNotEmpty()) {
                                                result.add(
                                                    StreamLink(
                                                        id = firstNonBlankString(parsedElem, "id").ifBlank { "${defaultPrefix}_$j" },
                                                        name = firstNonBlankString(parsedElem, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                                        url = url,
                                                        size = firstNonBlankString(parsedElem, "sz", "size"),
                                                        unit = firstNonBlankString(parsedElem, "un", "unit").ifBlank { "MB" },
                                                        isSample = firstBool(parsedElem, "isSample", defaultValue = false)
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is JSONObject -> {
                        val directUrl = firstNonBlankString(resolved, "ur", "url", "link", "href")
                        if (directUrl.isNotEmpty()) {
                            result.add(
                                StreamLink(
                                    id = firstNonBlankString(resolved, "id").ifBlank { "${defaultPrefix}_0" },
                                    name = firstNonBlankString(resolved, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                    url = directUrl,
                                    size = firstNonBlankString(resolved, "sz", "size"),
                                    unit = firstNonBlankString(resolved, "un", "unit").ifBlank { "MB" },
                                    isSample = firstBool(resolved, "isSample", defaultValue = false)
                                )
                            )
                        } else {
                            var idx = 0
                            val keys = resolved.keys()
                            while (keys.hasNext()) {
                                val keyName = keys.next()
                                val entry = unwrapJsonContainer(resolved.opt(keyName)) ?: resolved.opt(keyName)
                                when (entry) {
                                    is JSONObject -> {
                                        val url = firstNonBlankString(entry, "ur", "url", "link", "href")
                                        if (url.isNotEmpty()) {
                                            result.add(
                                                StreamLink(
                                                    id = firstNonBlankString(entry, "id").ifBlank { "${defaultPrefix}_$idx" },
                                                    name = firstNonBlankString(entry, "nm", "name", "quality", "label").ifBlank { keyName.ifBlank { "Standard" } },
                                                    url = url,
                                                    size = firstNonBlankString(entry, "sz", "size"),
                                                    unit = firstNonBlankString(entry, "un", "unit").ifBlank { "MB" },
                                                    isSample = firstBool(entry, "isSample", defaultValue = false)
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
                if (result.isNotEmpty()) return result
            }
            return emptyList()
        }

        // Movie Links
        val movieLinks = parseStreamLinkArray(
            obj.opt("lik"),
            obj.opt("movieLinks"),
            obj.opt("links"),
            defaultPrefix = "link"
        ).toMutableList()
        if (sampleUrl.isNotEmpty() && movieLinks.none { it.isSample || it.url == sampleUrl }) {
            // Keep sampleUrl accessible on ContentItem directly
        }

        // Seasons & Episodes
        val seasons = mutableListOf<SeasonItem>()
        val seasonObjects = parseJsonObjectList(
            obj.opt("sea"),
            obj.opt("seasons"),
            singleObjectKeys = setOf(
                "sn", "seasonNumber", "eps", "episodes",
                "zl", "zipLinks", "zip", "seasonZipLinks",
                "ml", "mkvLinks", "mkv", "seasonMkvLinks",
                "fl", "folderLink", "lks", "links"
            )
        )
        for ((sIdx, sObj) in seasonObjects.withIndex()) {
            val seasonNum = firstIntOrNull(sObj, "sn", "seasonNumber") ?: (sIdx + 1)
            val sId = firstNonBlankString(sObj, "id").ifBlank { "s$seasonNum" }
            val sTitle = firstNonBlankString(sObj, "ti", "title").ifBlank { "Season $seasonNum" }
            val sYear = firstIntOrNull(sObj, "yea", "year")?.takeIf { it > 0 }
            val sTrai = firstNonBlankString(sObj, "trai", "trailerUrl")
            val rawSeasonUpcoming = firstBool(sObj, "upc", "isUpcoming", defaultValue = false)
            val isFullSeasonMkvFlag = firstBool(sObj, "fsm", "isFullSeasonMKV", defaultValue = false)

            val sZipLinks = parseStreamLinkArray(
                sObj.opt("zl"),
                sObj.opt("zipLinks"),
                sObj.opt("zip"),
                sObj.opt("seasonZipLinks"),
                defaultPrefix = "zip_${seasonNum}"
            ).toMutableList()
            val legacyZipUrl = firstNonBlankString(sObj, "seasonZipUrl")
            if (legacyZipUrl.isNotEmpty() && sZipLinks.none { it.url == legacyZipUrl }) {
                sZipLinks.add(
                    StreamLink(
                        id = "zip_${seasonNum}_legacy",
                        name = "Full Season Zip",
                        url = legacyZipUrl,
                        size = firstNonBlankString(sObj, "seasonZipSize"),
                        unit = firstNonBlankString(sObj, "seasonZipUnit").ifBlank { "GB" }
                    )
                )
            }

            val sMkvLinks = parseStreamLinkArray(
                sObj.opt("ml"),
                sObj.opt("mkvLinks"),
                sObj.opt("mkv"),
                sObj.opt("seasonMkvLinks"),
                defaultPrefix = "mkv_${seasonNum}"
            ).toMutableList()
            val legacyMkvUrl = firstNonBlankString(sObj, "seasonMkvUrl")
            if (legacyMkvUrl.isNotEmpty() && sMkvLinks.none { it.url == legacyMkvUrl }) {
                sMkvLinks.add(
                    StreamLink(
                        id = "mkv_${seasonNum}_legacy",
                        name = "Full Season MKV",
                        url = legacyMkvUrl,
                        size = firstNonBlankString(sObj, "seasonMkvSize"),
                        unit = firstNonBlankString(sObj, "seasonMkvUnit").ifBlank { "GB" }
                    )
                )
            }

            val folderLinkCandidates = parseStreamLinkArray(
                sObj.opt("fl"),
                sObj.opt("folderLink"),
                defaultPrefix = if (isFullSeasonMkvFlag) "mkv_${seasonNum}_folder" else "zip_${seasonNum}_folder"
            )
            folderLinkCandidates.forEach { folderLink ->
                if (folderLink.url.isNotBlank() &&
                    sZipLinks.none { it.url == folderLink.url } &&
                    sMkvLinks.none { it.url == folderLink.url }
                ) {
                    if (isFullSeasonMkvFlag) {
                        sMkvLinks.add(
                            folderLink.copy(
                                name = if (folderLink.name == "Standard" || folderLink.name.isBlank()) "Full Season MKV" else folderLink.name,
                                unit = folderLink.unit.ifBlank { "GB" }
                            )
                        )
                    } else {
                        sZipLinks.add(
                            folderLink.copy(
                                name = if (folderLink.name == "Standard" || folderLink.name.isBlank()) "Full Season Zip" else folderLink.name,
                                unit = folderLink.unit.ifBlank { "GB" }
                            )
                        )
                    }
                }
            }

            val seasonDirectLinks = parseStreamLinkArray(
                sObj.opt("lks"),
                sObj.opt("links"),
                defaultPrefix = "season_${seasonNum}_link"
            )
            seasonDirectLinks.forEach { directLink ->
                if (directLink.url.isNotBlank() &&
                    sZipLinks.none { it.url == directLink.url } &&
                    sMkvLinks.none { it.url == directLink.url }
                ) {
                    val looksLikeZip = !isFullSeasonMkvFlag && (
                        directLink.name.contains("zip", ignoreCase = true) ||
                        directLink.url.contains(".zip", ignoreCase = true) ||
                        directLink.url.contains(".rar", ignoreCase = true)
                    )
                    if (looksLikeZip) {
                        sZipLinks.add(directLink)
                    } else {
                        sMkvLinks.add(directLink)
                    }
                }
            }

            val episodes = mutableListOf<EpisodeItem>()
            val episodeObjects = parseJsonObjectList(
                sObj.opt("eps"),
                sObj.opt("episodes"),
                singleObjectKeys = setOf("en", "episodeNumber", "lks", "links", "url", "ur")
            )
            for ((eIdx, eObj) in episodeObjects.withIndex()) {
                val epNum = firstIntOrNull(eObj, "en", "episodeNumber") ?: (eIdx + 1)
                val epId = firstNonBlankString(eObj, "id").ifBlank { "e$epNum" }
                val epTitle = firstNonBlankString(eObj, "ti", "title").ifBlank { "Episode $epNum" }
                val epDuration = firstNonBlankString(eObj, "du", "duration")
                val epAirDate = firstNonBlankString(eObj, "ad", "airDate")
                val epLinks = parseStreamLinkArray(
                    eObj.opt("lks"),
                    eObj.opt("links"),
                    eObj.opt("ur"),
                    eObj.opt("url"),
                    defaultPrefix = "ep_${seasonNum}_${epNum}"
                )
                val epDesc = firstNonBlankString(eObj, "de", "dsc", "description")
                val hasEpLinks = epLinks.any { it.url.isNotBlank() }
                val epIsUpcoming = if (hasEpLinks) false else firstBool(eObj, "upc", "isUpcoming", defaultValue = false)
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

        val initialIsSeries = normalizedChunkId.startsWith("series", ignoreCase = true) ||
                chunkId.contains("series", ignoreCase = true) ||
                explicitType.equals("series", ignoreCase = true) ||
                seasons.isNotEmpty()

        // If a series item has top-level season pack / folder links without an explicit seasons list, preserve them under Season 1
        if (initialIsSeries && seasons.isEmpty()) {
            val topZip = parseStreamLinkArray(
                obj.opt("zl"),
                obj.opt("zipLinks"),
                obj.opt("zip"),
                obj.opt("seasonZipLinks"),
                defaultPrefix = "zip_1"
            ).toMutableList()
            val topMkv = parseStreamLinkArray(
                obj.opt("ml"),
                obj.opt("mkvLinks"),
                obj.opt("mkv"),
                obj.opt("seasonMkvLinks"),
                defaultPrefix = "mkv_1"
            ).toMutableList()
            val topFsm = firstBool(obj, "fsm", "isFullSeasonMKV", defaultValue = false)
            parseStreamLinkArray(
                obj.opt("fl"),
                obj.opt("folderLink"),
                defaultPrefix = if (topFsm) "mkv_1_folder" else "zip_1_folder"
            ).forEach { folderLink ->
                if (folderLink.url.isNotBlank()) {
                    if (topFsm) topMkv.add(folderLink) else topZip.add(folderLink)
                }
            }
            if (topZip.isNotEmpty() || topMkv.isNotEmpty()) {
                seasons.add(
                    SeasonItem(
                        seasonNumber = 1,
                        title = "Season 1",
                        episodes = emptyList(),
                        id = "s1",
                        isUpcoming = false,
                        seasonZipLinks = topZip,
                        seasonMkvLinks = topMkv
                    )
                )
            }
        }

        val isSeries = initialIsSeries || seasons.isNotEmpty()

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
                val tObj = trailersArr.optJSONObject(t) ?: continue
                val tUrl = firstNonBlankString(tObj, "url", "ur")
                if (tUrl.isNotEmpty()) {
                    val tTitle = firstNonBlankString(tObj, "title", "ti").ifBlank { "Trailer ${t + 1}" }
                    val tSeason = firstIntOrNull(tObj, "seasonNumber", "sn")
                    val tId = firstNonBlankString(tObj, "id").ifBlank { "trailer_$t" }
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

        val validTopPlayableLinks = movieLinks.any { !it.isSample && it.id != "sample" && it.url.isNotBlank() }
        val hasSeasonPlayableLinks = seasons.any { s ->
            s.seasonZipLinks.any { it.url.isNotBlank() } ||
                    s.seasonMkvLinks.any { it.url.isNotBlank() } ||
                    s.episodes.any { ep -> ep.links.any { it.url.isNotBlank() } }
        }
        val hasAnyPlayableLinks = validTopPlayableLinks || hasSeasonPlayableLinks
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
        val existing = contentMap[updatedItem.id]
        contentMap[updatedItem.id] = updatedItem
        com.moviznow.app.data.util.AutoMetadataEnricher.saveEnrichedContentToCache(context, updatedItem)
        if (updatedItem.rating.isNotBlank() || updatedItem.ottPlatform.isNotBlank() || updatedItem.imdbId.isNotBlank()) {
            ImdbRatingRepository.saveCachedRating(
                context = context,
                contentId = updatedItem.id,
                rating = updatedItem.rating,
                imdbId = updatedItem.imdbId.takeIf { it.isNotBlank() },
                ottPlatform = updatedItem.ottPlatform.takeIf { it.isNotBlank() }
            )
        }
        if (existing == updatedItem) return
        val currentList = _contentItems.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == updatedItem.id }
        if (index >= 0) {
            currentList[index] = updatedItem
            _contentItems.value = currentList
        }
    }

    suspend fun enrichCarouselItemsOnce(items: List<ContentItem>) = withContext(Dispatchers.IO) {
        items.forEach { item ->
            val latest = contentMap[item.id] ?: item
            if (com.moviznow.app.data.util.AutoMetadataEnricher.needsCarouselMetadataFetch(context, latest)) {
                val enriched = com.moviznow.app.data.util.AutoMetadataEnricher.fetchCarouselMissingMetadataOnce(
                    context = context,
                    item = latest
                )
                if (enriched != null && enriched != latest) {
                    updateContentItem(enriched)
                }
            }
        }
    }
}
