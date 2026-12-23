package com.moviznow.app.data.repository

import android.content.Context
import com.moviznow.app.data.model.*
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.PosterUrlUtils
import com.moviznow.app.data.util.ReviewsViewUtils
import com.moviznow.app.data.util.ScheduledDeleteReviewEntry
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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

    private val _hasR2ReviewsLoaded = MutableStateFlow(false)
    val hasR2ReviewsLoaded: StateFlow<Boolean> = _hasR2ReviewsLoaded.asStateFlow()

    private val _scheduledDeleteReviews = MutableStateFlow(
        ReviewsViewUtils.parseScheduledDeleteReviews(
            prefs.getString(ReviewsViewUtils.SCHEDULED_DELETE_REVIEWS_KEY, null)
        )
    )
    val scheduledDeleteReviews: StateFlow<List<ScheduledDeleteReviewEntry>> = _scheduledDeleteReviews.asStateFlow()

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
    private val reviewsCacheFile = java.io.File(context.filesDir, "user_reviews_cache.json")
    private val legacyReviewsCacheFile = java.io.File(context.filesDir, "reviews_cache.json")

    private data class MetadataMaps(
        val genreMap: Map<String, String> = emptyMap(),
        val langMap: Map<String, String> = emptyMap(),
        val qualityMap: Map<String, String> = emptyMap(),
        val qualityColorMap: Map<String, String> = emptyMap()
    )

    fun isTestBuild(): Boolean = com.moviznow.app.util.MovizNowDomains.isTestVersion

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

    private fun parseCompactEntryTimestamp(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val commaIdx = clean.indexOf(',')
        return if (commaIdx >= 0) clean.substring(0, commaIdx).trim() else clean
    }

    private fun parseIsoDate(isoRaw: String): Date? {
        val clean = parseCompactEntryTimestamp(isoRaw)
        if (clean.isEmpty()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSX",
            "yyyy-MM-dd'T'HH:mm:ssX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(clean)
                if (parsed != null) return parsed
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun formatPktTimestamp(isoRaw: String?): String {
        val clean = parseCompactEntryTimestamp(isoRaw)
        if (clean.isEmpty()) return ""
        val date = parseIsoDate(clean) ?: return clean
        return try {
            val pktFormat = SimpleDateFormat("MMM dd, yyyy, hh:mm a", Locale.US)
            pktFormat.timeZone = TimeZone.getTimeZone("Asia/Karachi")
            "${pktFormat.format(date)} (PKT)"
        } catch (_: Exception) {
            clean
        }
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

        if (remoteVersion != null && !remoteVersion.notModified) {
            psVersion = remoteVersion.playVersion.trim()
            psCode = remoteVersion.playBuild
            psWhatsNew = remoteVersion.playWhatsNew.trim()
            psUrl = remoteVersion.playUrl.trim()
                .ifBlank { "https://play.google.com/store/apps/details?id=com.moviznow.app" }

            prefs.edit()
                .putString("play_store_version", psVersion)
                .putInt("play_store_version_code", psCode)
                .putString("play_store_whats_new", psWhatsNew)
                .putString("play_store_url", psUrl)
                .apply()
        } else {
            psVersion = (prefs.getString("play_store_version", "") ?: "").trim()
            psCode = prefs.getInt("play_store_version_code", 0)
            psWhatsNew = (prefs.getString("play_store_whats_new", "") ?: "").trim()
            psUrl = (prefs.getString("play_store_url", "") ?: "").trim()
                .ifBlank { "https://play.google.com/store/apps/details?id=com.moviznow.app" }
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
            playVersion = psVersion.ifBlank { installedVersion },
            playBuild = psCode,
            whatsNew = psWhatsNew,
            playUrl = psUrl
        )
    }

    fun dismissPlayStoreUpdatePrompt() {
        val current = _playStoreUpdateInfo.value
        if (current != null) {
            dismissedPlayStoreKey = "${current.playVersion}|${current.playBuild}"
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

    private fun purgeUserCatalogCacheDiskAndMemory() {
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
        runCatching { if (metadataCacheFile.exists()) metadataCacheFile.delete() }
        runCatching {
            if (chunksDir.exists()) {
                chunksDir.listFiles()?.forEach { it.delete() }
            }
        }
        runCatching { if (collectionsCacheFile.exists()) collectionsCacheFile.delete() }
        runCatching { if (reviewsCacheFile.exists()) reviewsCacheFile.delete() }
        runCatching { if (legacyReviewsCacheFile.exists()) legacyReviewsCacheFile.delete() }

        parsedChunkItemsCache.clear()
        contentMap.clear()
        prevLibraryIds = emptySet()
        isLibraryInitialized = false
        lastSuccessfulCheckAtMs = 0L
        _contentItems.value = emptyList()
        _collections.value = emptyList()
        _genres.value = emptyList()
        _languages.value = emptyList()
        _qualities.value = emptyList()
        _reviews.value = emptyList()
        _hasR2ReviewsLoaded.value = false
        _lastSyncTime.value = 0L
        _lastContentCheckTime.value = 0L
        _lastExportedAt.value = ""
        _lastExportedAtPkt.value = ""

        prefs.edit()
            .remove("last_sync_timestamp")
            .remove("last_content_check_timestamp")
            .remove("last_exported_at_utc")
            .remove("last_exported_at_pkt")
            .remove("last_catalog_version")
            .remove("last_chunk_versions_json")
            .remove("last_metadata_version")
            .remove("last_collections_version")
            .remove("last_user_reviews_version")
            .remove("last_settings_version")
            .remove("last_reviews_version")
            .remove("last_version_etag")
            .remove("last_commit_sha")
            .commit()
    }

    private fun flushLegacyReviewsCacheIfNeeded() {
        runCatching { if (legacyReviewsCacheFile.exists()) legacyReviewsCacheFile.delete() }
        val targetEpoch = "userreviews_r2_only_v1"
        val currentEpoch = prefs.getString("reviews_cache_epoch", "") ?: ""
        if (currentEpoch != targetEpoch) {
            runCatching { if (reviewsCacheFile.exists()) reviewsCacheFile.delete() }
            _reviews.value = emptyList()
            _hasR2ReviewsLoaded.value = false
            prefs.edit()
                .remove("last_reviews_version")
                .remove("last_user_reviews_version")
                .putString("reviews_cache_epoch", targetEpoch)
                .commit()
        } else if (prefs.contains("last_reviews_version")) {
            prefs.edit().remove("last_reviews_version").apply()
        }
    }

    /**
     * Inspects all cached user chunk files (and legacy catalog_cache.json if present) on disk.
     * If ANY file contains raw link URLs, deletes all user catalog cache files, metadata/version prefs,
     * and in-memory catalog state so the app re-downloads clean sanitized chunks strictly from R2.
     */
    private fun purgeUserCatalogCacheIfContainsLinks(): Boolean {
        var foundLinks = false

        if (cacheFile.exists() && cacheFile.length() > 0L) {
            val hasLinks = runCatching {
                val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
                CatalogLinkSanitizer.hasRawLinksInChunkJson(root)
            }.getOrDefault(true)
            if (hasLinks) {
                foundLinks = true
            } else {
                // Always remove obsolete legacy bundle file (no fallback allowed)
                runCatching { cacheFile.delete() }
            }
        }

        if (!foundLinks && chunksDir.exists()) {
            val chunkFiles = chunksDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            if (chunkFiles != null) {
                for (file in chunkFiles) {
                    val hasLinks = runCatching {
                        val root = JSONObject(file.readText(Charsets.UTF_8))
                        CatalogLinkSanitizer.hasRawLinksInChunkJson(root)
                    }.getOrDefault(false)
                    if (hasLinks) {
                        foundLinks = true
                        break
                    }
                }
            }
        }

        if (foundLinks) {
            purgeUserCatalogCacheDiskAndMemory()
            return true
        }
        return false
    }

    suspend fun loadCatalog() = withContext(Dispatchers.IO) {
        // Do not check or load catalog, collections, or reviews until user is logged in
        if (!hasSignedInUser()) {
            return@withContext
        }
        if (_isLoaded.value && _contentItems.value.isNotEmpty()) return@withContext

        try {
            flushLegacyReviewsCacheIfNeeded()
            // 1. Delete all user content cache immediately if any cached chunk has raw links
            val purgedLinksCache = purgeUserCatalogCacheIfContainsLinks()

            // 2. Load strictly from chunk-based cache on disk (zero legacy catalog_cache.json fallback)
            val loadedFromChunks = if (!purgedLinksCache) loadAndApplyChunksFromDisk() else false
            loadCollections()
            loadReviews()

            // 3. Always fetch fresh chunks from R2 when cache was purged or Library is empty;
            // otherwise run an incremental check if metadata/collections/reviews are missing.
            evaluatePlayStoreUpdateFromPrefsOrVersion(null)
            val catalogEmptyAfterLoad = _contentItems.value.isEmpty()
            val forceCatalogFetch = purgedLinksCache || !loadedFromChunks || catalogEmptyAfterLoad
            val missingMetadata = loadedFromChunks && (!metadataCacheFile.exists() || metadataCacheFile.length() == 0L)
            if (purgedLinksCache || !loadedFromChunks || catalogEmptyAfterLoad || missingMetadata || !collectionsCacheFile.exists() || !reviewsCacheFile.exists()) {
                checkAndSyncCatalog(force = forceCatalogFetch)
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
                    val root = CatalogLinkSanitizer.stripLinksFromChunkJson(
                        JSONObject(file.readText(Charsets.UTF_8))
                    )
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

    /**
     * Fetches a single sanitized content item via Web's R2 proxy (`GET /api/catalog/item/:id`)
     * when not yet present in the local chunk cache (e.g., notification/deep-link startup).
     */
    suspend fun fetchCatalogItemById(id: String): ContentItem? = withContext(Dispatchers.IO) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return@withContext null
        getContent(cleanId)?.let { return@withContext it }

        val root = RemoteCatalogTransport(context).fetchCatalogItemByIdRaw(cleanId).getOrNull()
            ?: return@withContext null
        val itemObj = root.optJSONObject("item") ?: return@withContext null
        if (!itemObj.has("id") || itemObj.optString("id", "").isBlank()) {
            itemObj.put("id", cleanId)
        }
        CatalogLinkSanitizer.sanitizeCatalogItemJson(itemObj)

        val metaMaps = if (cachedMetadataMaps.genreMap.isNotEmpty() ||
            cachedMetadataMaps.langMap.isNotEmpty() ||
            cachedMetadataMaps.qualityMap.isNotEmpty()
        ) {
            cachedMetadataMaps
        } else {
            val remoteMeta = root.optJSONObject("metadata")
            if (remoteMeta != null) {
                parseAndApplyMetadataObject(remoteMeta).also { cachedMetadataMaps = it }
            } else {
                cachedMetadataMaps
            }
        }

        val parsed = parseContentItem(
            itemObj,
            metaMaps.genreMap,
            metaMaps.langMap,
            metaMaps.qualityMap,
            metaMaps.qualityColorMap
        ) ?: return@withContext null

        val enriched = com.moviznow.app.data.util.AutoMetadataEnricher.applyCachedEnrichment(
            context = context,
            content = parsed,
            updateAccessTimestamp = false
        )
        contentMap[enriched.id] = enriched
        if (_contentItems.value.none { it.id == enriched.id }) {
            val updated = (listOf(enriched) + _contentItems.value).sortedByDescending { it.order }
            _contentItems.value = updated
        }
        enriched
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
                val id = rObj.optString("id", fallbackId).trim().ifBlank { fallbackId }
                val text = rObj.optString(
                    "t",
                    rObj.optString("text", rObj.optString("comment", rObj.optString("feedback", "")))
                ).trim()
                if (id.isBlank() || text.isBlank()) return
                val rawRating = if (rObj.has("r")) rObj.optInt("r", 5) else rObj.optInt("rating", 5)
                val safeRating = rawRating.coerceIn(1, 5)
                val date = rObj.optString("u", rObj.optString("date", rObj.optString("createdAt", ""))).trim()
                val userName = rObj.optString("n", rObj.optString("userName", "User")).trim().ifBlank { "User" }
                val cityVal = when {
                    rObj.has("c") && !rObj.isNull("c") -> rObj.optString("c", "").trim()
                    rObj.has("city") && !rObj.isNull("city") -> rObj.optString("city", "").trim()
                    else -> ""
                }.takeIf { it.isNotBlank() }
                rList.add(
                    ReviewItem(
                        id = id,
                        userId = rObj.optString("userId", ""),
                        userName = userName,
                        userEmail = rObj.optString("userEmail", ""),
                        rating = safeRating,
                        comment = text,
                        date = date,
                        city = cityVal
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
                val itemsArr = root.optJSONArray("items") ?: root.optJSONArray("userReviews")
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

            val deduped = rList
                .distinctBy { it.id }
                .sortedByDescending { it.date }
            _reviews.value = deduped
            _hasR2ReviewsLoaded.value = true

            val reconciled = ReviewsViewUtils.reconcileScheduledDeleteReviews(
                entries = _scheduledDeleteReviews.value,
                r2Reviews = deduped,
                r2Loaded = true,
                uid = null
            )
            if (reconciled.changed) {
                persistScheduledDeleteReviews(reconciled.nextEntries)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun persistScheduledDeleteReviews(entries: List<ScheduledDeleteReviewEntry>) {
        _scheduledDeleteReviews.value = entries
        if (entries.isEmpty()) {
            prefs.edit().remove(ReviewsViewUtils.SCHEDULED_DELETE_REVIEWS_KEY).apply()
        } else {
            prefs.edit()
                .putString(
                    ReviewsViewUtils.SCHEDULED_DELETE_REVIEWS_KEY,
                    ReviewsViewUtils.serializeScheduledDeleteReviews(entries)
                )
                .apply()
        }
    }

    fun recordScheduledDeleteReview(uid: String, reviewId: String): Boolean {
        val current = _scheduledDeleteReviews.value
        val next = ReviewsViewUtils.recordScheduledDeleteReview(
            entries = current,
            id = reviewId,
            uid = uid,
            r2Reviews = _reviews.value
        )
        val cleanId = reviewId.trim()
        val cleanUid = uid.trim()
        val isScheduled = next.any { it.id == cleanId && it.uid == cleanUid }
        if (next != current) {
            persistScheduledDeleteReviews(next)
        }
        return isScheduled
    }

    /**
     * Incremental catalog synchronization via Web R2 proxy (`POST /api/r2/check-version`):
     * - Sends `clientState` (per-chunk versions + metadata/collections/reviews versions).
     * - Server downloads ONLY changed/missing R2 objects, strips raw link URLs, and returns gzipped diff.
     * - Android sanitizes & persists updated chunks atomically on disk and hot-reloads affected chunks.
     */
    suspend fun checkAndSyncCatalog(force: Boolean = false): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        if (!hasSignedInUser()) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, 0, "Sign in required")
        }
        if (!force && syncMutex.isLocked) {
            return@withContext com.moviznow.app.data.model.CatalogSyncResult(false, _contentItems.value.size, "Sync already in progress")
        }

        syncMutex.withLock {
            _isSyncing.value = true
            try {
                flushLegacyReviewsCacheIfNeeded()
                val purgedLinksCache = purgeUserCatalogCacheIfContainsLinks()
                var effectiveForce = force || purgedLinksCache || _contentItems.value.isEmpty()

                val remoteTransport = RemoteCatalogTransport(context)

                val currentExportedAt = _lastExportedAt.value.ifEmpty {
                    prefs.getString("last_exported_at_utc", "") ?: ""
                }.trim()
                val currentExportedAtPkt = _lastExportedAtPkt.value.ifEmpty {
                    prefs.getString("last_exported_at_pkt", "") ?: ""
                }.trim()
                val settingsManager = (context.applicationContext as? com.moviznow.app.MovizNowApp)?.settingsManager
                val currentMetadataVersion = (prefs.getString("last_metadata_version", "") ?: "").trim()
                val currentCollectionsVersion = (prefs.getString("last_collections_version", "") ?: "").trim()
                val currentReviewsVersion = (prefs.getString("last_user_reviews_version", "") ?: "").trim()
                val currentSettingsVersion = (settingsManager?.getCachedSettingsVersion()
                    ?.ifEmpty { prefs.getString("last_settings_version", "") ?: "" }
                    ?: (prefs.getString("last_settings_version", "") ?: "")).trim()

                val savedChunkVersions = mutableMapOf<String, String>()
                if (!effectiveForce) {
                    try {
                        val rawMapJson = prefs.getString("last_chunk_versions_json", "{}") ?: "{}"
                        val mapObj = JSONObject(rawMapJson)
                        val keys = mapObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = mapObj.optString(k, "").trim()
                            if (v.isNotEmpty() && File(chunksDir, "$k.json").let { it.exists() && it.length() > 0L }) {
                                savedChunkVersions[k] = v
                            }
                        }
                    } catch (_: Exception) {}
                }

                // If chunk versions or loaded items are empty, always treat Library as empty and force full R2 fetch
                if (!effectiveForce && (savedChunkVersions.isEmpty() || _contentItems.value.isEmpty())) {
                    effectiveForce = true
                }

                val hasMetadataDisk = !effectiveForce && metadataCacheFile.exists() && metadataCacheFile.length() > 0L
                val hasCollectionsDisk = !effectiveForce && collectionsCacheFile.exists() && collectionsCacheFile.length() > 0L
                val hasReviewsDisk = !effectiveForce && reviewsCacheFile.exists() && reviewsCacheFile.length() > 0L
                val hasSettingsDisk = !effectiveForce && (settingsManager?.hasCachedPublicSettings() == true)

                val hasChunkDiskCache = savedChunkVersions.isNotEmpty() && hasMetadataDisk

                val hasCompleteLocalCache =
                    hasChunkDiskCache &&
                        _contentItems.value.isNotEmpty() &&
                        hasCollectionsDisk &&
                        hasReviewsDisk &&
                        hasSettingsDisk

                if (!effectiveForce && hasCompleteLocalCache && (System.currentTimeMillis() - lastSuccessfulCheckAtMs) < minBackgroundCheckIntervalMs) {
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

                val clientChunksJson = JSONObject()
                if (!effectiveForce) {
                    savedChunkVersions.forEach { (k, v) -> clientChunksJson.put(k, v) }
                }
                val clientState = JSONObject().apply {
                    put("chunks", clientChunksJson)
                    put("metadata", if (!effectiveForce && hasMetadataDisk) currentMetadataVersion else "")
                    put("Collections", if (!effectiveForce && hasCollectionsDisk) currentCollectionsVersion else "")
                    put("UserReviews", if (!effectiveForce && hasReviewsDisk) currentReviewsVersion else "")
                    put("Settings", if (!effectiveForce && hasSettingsDisk) currentSettingsVersion else "")
                }

                val respJson = remoteTransport.syncCatalogViaApi(
                    clientState = clientState,
                    clientVersion = "",
                    force = effectiveForce
                ).getOrElse { err ->
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        false,
                        0,
                        "Failed to sync from cloud server: ${RemoteCatalogTransport.sanitizeErrorMessage(err, "Network error")}"
                    )
                }

                val effectiveSyncedAt = parseCompactEntryTimestamp(respJson.optString("chunks", ""))
                val effectiveSyncedAtPkt = if (effectiveSyncedAt.isNotEmpty()) {
                    formatPktTimestamp(effectiveSyncedAt)
                } else {
                    ""
                }

                // Evaluate Play Store update metadata forwarded by R2 check-version
                val playStoreInfo = ContentVersionInfo(
                    chunks = effectiveSyncedAt,
                    chunksPkt = effectiveSyncedAtPkt,
                    playVersion = respJson.optString("playVersion", "").trim(),
                    playBuild = respJson.optInt("playBuild", 0),
                    playWhatsNew = respJson.optString("playWhatsNew", "").trim(),
                    playUrl = respJson.optString("playUrl", "https://play.google.com/store/apps/details?id=com.moviznow.app").trim(),
                    notModified = false
                )
                evaluatePlayStoreUpdateFromPrefsOrVersion(playStoreInfo)

                val isUpdated = respJson.optBoolean("updated", false)
                val mode = respJson.optString("mode", "").trim().lowercase()

                if (!effectiveForce && !isUpdated && (hasCompleteLocalCache || _contentItems.value.isNotEmpty())) {
                    val now = System.currentTimeMillis()
                    lastSuccessfulCheckAtMs = now
                    recordContentCheckTime(now)
                    val pktDisplay = if (effectiveSyncedAtPkt.isNotEmpty()) " ($effectiveSyncedAtPkt)" else ""
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = _contentItems.value.size,
                        message = "Catalog is already up to date$pktDisplay",
                        isUpToDate = true,
                        exportedAt = effectiveSyncedAt.ifEmpty { currentExportedAt },
                        exportedAtPkt = effectiveSyncedAtPkt.ifEmpty { currentExportedAtPkt }
                    )
                }

                // Strict compact chunk-based incremental sync from R2 proxy (zero legacy fallback)
                if (mode == "chunks" || respJson.has("updatedChunks") || respJson.has("versionManifest")) {
                    if (!chunksDir.exists()) {
                        chunksDir.mkdirs()
                    }

                    val manifestObj = respJson.optJSONObject("versionManifest")
                    val manifestChunkVersions = mutableMapOf<String, String>()
                    manifestObj?.optJSONObject("movie_chunks")?.let { mObj ->
                        val keys = mObj.keys()
                        while (keys.hasNext()) {
                            val idx = keys.next()
                            val ts = parseCompactEntryTimestamp(mObj.optString(idx, ""))
                            if (ts.isNotEmpty()) {
                                manifestChunkVersions["movie_chunk_$idx"] = ts
                            }
                        }
                    }
                    manifestObj?.optJSONObject("series_chunks")?.let { sObj ->
                        val keys = sObj.keys()
                        while (keys.hasNext()) {
                            val idx = keys.next()
                            val ts = parseCompactEntryTimestamp(sObj.optString(idx, ""))
                            if (ts.isNotEmpty()) {
                                manifestChunkVersions["series_chunk_$idx"] = ts
                            }
                        }
                    }

                    val manifestMetaVer = parseCompactEntryTimestamp(manifestObj?.optString("metadata", ""))
                    val manifestCollectionsVer = parseCompactEntryTimestamp(manifestObj?.optString("Collections", ""))
                    val manifestUserReviewsVer = parseCompactEntryTimestamp(manifestObj?.optString("UserReviews", ""))
                    val manifestSettingsVer = parseCompactEntryTimestamp(manifestObj?.optString("Settings", ""))

                    var nextMetadataVer = currentMetadataVersion
                    var nextCollectionsVer = currentCollectionsVersion
                    var nextReviewsVer = currentReviewsVersion
                    var nextSettingsVer = currentSettingsVersion

                    val metaObj = respJson.optJSONObject("metadata")
                    val metaBodyToWrite = if (metaObj != null) {
                        cachedMetadataMaps = parseAndApplyMetadataObject(metaObj)
                        nextMetadataVer = manifestMetaVer
                            .ifEmpty { metaObj.optString("updatedAt", "").trim() }
                            .ifEmpty { currentMetadataVersion }
                        metaObj.toString()
                    } else null

                    val validChunksToWrite = mutableMapOf<String, Pair<String, JSONObject>>()
                    val updatedChunksObj = respJson.optJSONObject("updatedChunks")
                    if (updatedChunksObj != null) {
                        val cKeys = updatedChunksObj.keys()
                        while (cKeys.hasNext()) {
                            val cid = cKeys.next()
                            val chunkObj = updatedChunksObj.optJSONObject(cid) ?: continue
                            CatalogLinkSanitizer.stripLinksFromChunkJson(chunkObj)
                            if (chunkObj.has("items")) {
                                validChunksToWrite[cid] = chunkObj.toString() to chunkObj
                                val manifestVer = manifestChunkVersions[cid].orEmpty()
                                savedChunkVersions[cid] = manifestVer
                                    .ifEmpty { chunkObj.optString("updatedAt", "").trim() }
                                    .ifEmpty { effectiveSyncedAt }
                            }
                        }
                    }

                    val removedSet = linkedSetOf<String>()
                    val removedArr = respJson.optJSONArray("removedChunkIds")
                    if (removedArr != null) {
                        for (i in 0 until removedArr.length()) {
                            val cid = removedArr.optString(i, "").trim()
                            if (cid.isNotEmpty()) removedSet.add(cid)
                        }
                    }
                    if (manifestChunkVersions.isNotEmpty()) {
                        val existingFiles = chunksDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                        existingFiles?.forEach { file ->
                            val cid = file.nameWithoutExtension
                            if (!manifestChunkVersions.containsKey(cid)) {
                                removedSet.add(cid)
                            }
                        }
                    }
                    for (removedId in removedSet) {
                        savedChunkVersions.remove(removedId)
                        parsedChunkItemsCache.remove(removedId)
                    }

                    val rawColl = respJson.opt("collections")
                    val collBodyToWrite = when (rawColl) {
                        is JSONObject -> {
                            nextCollectionsVer = manifestCollectionsVer
                                .ifEmpty { rawColl.optString("updatedAt", "").trim() }
                                .ifEmpty { currentCollectionsVersion }
                            rawColl.toString()
                        }
                        is JSONArray -> {
                            nextCollectionsVer = manifestCollectionsVer.ifEmpty { currentCollectionsVersion }
                            rawColl.toString()
                        }
                        else -> null
                    }

                    val rawRev = respJson.opt("userReviews")
                    val revBodyToWrite = when (rawRev) {
                        is JSONArray -> {
                            nextReviewsVer = manifestUserReviewsVer.ifEmpty { currentReviewsVersion }
                            rawRev.toString()
                        }
                        is JSONObject -> {
                            nextReviewsVer = manifestUserReviewsVer
                                .ifEmpty { rawRev.optString("updatedAt", "").trim() }
                                .ifEmpty { currentReviewsVersion }
                            rawRev.toString()
                        }
                        else -> null
                    }

                    val settingsObj = respJson.optJSONObject("settings")
                    if (settingsObj != null) {
                        val resolvedSettingsVer = manifestSettingsVer
                            .ifEmpty { settingsObj.optString("updatedAt", "").trim() }
                            .ifEmpty { currentSettingsVersion }
                        if (settingsManager?.applyRemotePublicSettingsJson(settingsObj, resolvedSettingsVer) == true) {
                            nextSettingsVer = resolvedSettingsVer
                        }
                    }

                    val canUpdateIncrementallyInMemory = (metaBodyToWrite == null) &&
                        !effectiveForce &&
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
                        for (removedId in removedSet) {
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

                        if (canUpdateIncrementallyInMemory && (validChunksToWrite.isNotEmpty() || removedSet.isNotEmpty())) {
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

                    if (!canUpdateIncrementallyInMemory || parsedChunkItemsCache.isEmpty()) {
                        loadAndApplyChunksFromDisk()
                    }

                    // Remove obsolete monolithic and legacy review caches so stale files can never remain
                    runCatching { if (cacheFile.exists()) cacheFile.delete() }
                    runCatching { if (legacyReviewsCacheFile.exists()) legacyReviewsCacheFile.delete() }

                    val versionsMapJson = JSONObject()
                    savedChunkVersions.forEach { (k, v) -> versionsMapJson.put(k, v) }

                    val now = System.currentTimeMillis()
                    lastSuccessfulCheckAtMs = now
                    prefs.edit()
                        .putLong("last_sync_timestamp", now)
                        .putLong("last_content_check_timestamp", now)
                        .putString("last_chunk_versions_json", versionsMapJson.toString())
                        .putString("last_metadata_version", nextMetadataVer)
                        .putString("last_collections_version", nextCollectionsVer)
                        .putString("last_user_reviews_version", nextReviewsVer)
                        .putString("last_settings_version", nextSettingsVer)
                        .remove("last_reviews_version")
                        .putString("last_exported_at_utc", effectiveSyncedAt.ifEmpty { currentExportedAt })
                        .putString("last_exported_at_pkt", effectiveSyncedAtPkt.ifEmpty { currentExportedAtPkt })
                        .putString("last_catalog_version", effectiveSyncedAt.ifEmpty { currentExportedAt })
                        .remove("last_version_etag")
                        .commit()

                    _lastSyncTime.value = now
                    _lastContentCheckTime.value = now
                    _lastExportedAt.value = effectiveSyncedAt.ifEmpty { currentExportedAt }
                    _lastExportedAtPkt.value = effectiveSyncedAtPkt.ifEmpty { currentExportedAtPkt }
                    _isLoaded.value = true

                    val catalogOrCollectionsChanged = metaBodyToWrite != null ||
                        validChunksToWrite.isNotEmpty() ||
                        removedSet.isNotEmpty() ||
                        collBodyToWrite != null

                    val count = _contentItems.value.size
                    val pktMsg = if (effectiveSyncedAtPkt.isNotEmpty()) " (Updated: $effectiveSyncedAtPkt)" else ""
                    return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                        isSuccess = true,
                        itemCount = count,
                        message = if (catalogOrCollectionsChanged) {
                            "Catalog successfully synchronized$pktMsg"
                        } else {
                            "Catalog is already up to date$pktMsg"
                        },
                        isUpToDate = !catalogOrCollectionsChanged,
                        exportedAt = effectiveSyncedAt,
                        exportedAtPkt = effectiveSyncedAtPkt
                    )
                }

                return@withLock com.moviznow.app.data.model.CatalogSyncResult(
                    false,
                    0,
                    "Non-chunk catalog response rejected; R2 chunk manifest is required"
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

    /**
     * Hot-reloads the catalog from Web's R2 proxy endpoint.
     */
    suspend fun syncCatalogFromRemote(remoteUrl: String? = null): com.moviznow.app.data.model.CatalogSyncResult = withContext(Dispatchers.IO) {
        checkAndSyncCatalog(force = true)
    }

    /**
     * Resets local disk cache and forces a fresh sync from Cloudflare R2 storage.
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
            if (legacyReviewsCacheFile.exists()) {
                legacyReviewsCacheFile.delete()
            }
            parsedChunkItemsCache.clear()
            lastSuccessfulCheckAtMs = 0L
            val settingsManager = (context.applicationContext as? com.moviznow.app.MovizNowApp)?.settingsManager
            settingsManager?.clearCachedSettingsVersion()
            prefs.edit()
                .remove("last_sync_timestamp")
                .remove("last_content_check_timestamp")
                .remove("last_exported_at_utc")
                .remove("last_exported_at_pkt")
                .remove("last_catalog_version")
                .remove("last_chunk_versions_json")
                .remove("last_metadata_version")
                .remove("last_collections_version")
                .remove("last_user_reviews_version")
                .remove("last_settings_version")
                .remove("last_reviews_version")
                .remove("last_version_etag")
                .remove("last_commit_sha")
                .commit()
            _lastSyncTime.value = 0L
            _lastContentCheckTime.value = 0L
            _lastExportedAt.value = ""
            _lastExportedAtPkt.value = ""

            // Re-sync fresh directly from Cloudflare R2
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
        val rawPosterUrl = firstNonBlankString(obj, "pos", "posterUrl")
        val rawUpdatedAtForPoster = firstNonBlankString(obj, "updatedAt", "upd", "createdAt", "cre")
        val posterUrl = PosterUrlUtils.resolvePosterUrl(rawPosterUrl, id, rawUpdatedAtForPoster)
        val backdropUrl = firstNonBlankString(obj, "backdropUrl")
        val trailerUrl = firstNonBlankString(obj, "trai", "trailerUrl")
        val rawSampleUrl = firstNonBlankString(obj, "smp", "sampleUrl")
        val hasSampleFlag = firstBool(obj, "hsmp", "hasSample", defaultValue = false) || rawSampleUrl.isNotEmpty()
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

        fun parseStreamLinkArray(
            vararg candidates: Any?,
            defaultPrefix: String,
            isMkvDefault: Boolean = false
        ): List<StreamLink> {
            for (candidate in candidates) {
                val result = mutableListOf<StreamLink>()
                val rawTrimmedStr = (candidate as? String)?.trim()
                if (rawTrimmedStr != null && rawTrimmedStr.startsWith("http", ignoreCase = true)) {
                    result.add(
                        StreamLink(
                            id = "${defaultPrefix}_0",
                            name = "Standard",
                            url = "",
                            size = "",
                            unit = "MB",
                            hasLink = true,
                            hasTelegram = CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(rawTrimmedStr),
                            linkIndex = 0,
                            isFullSeasonMKV = isMkvDefault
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
                                    val rawUrl = firstNonBlankString(elem, "ur", "url", "link", "href")
                                    val rawTiny = firstNonBlankString(elem, "tinyUrl")
                                    val hasLinkFlag = firstBool(elem, "hl", "hasLink", defaultValue = false) ||
                                        rawUrl.isNotEmpty() ||
                                        rawTiny.isNotEmpty()
                                    if (hasLinkFlag) {
                                        val hasTgFlag = firstBool(elem, "tg", "hasTelegram", defaultValue = false) ||
                                            CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(rawUrl)
                                        val linkIdx = firstIntOrNull(elem, "idx", "linkIndex") ?: j
                                        val isMkv = firstBool(elem, "fsm", "isFullSeasonMKV", defaultValue = isMkvDefault)
                                        result.add(
                                            StreamLink(
                                                id = firstNonBlankString(elem, "id").ifBlank { "${defaultPrefix}_$j" },
                                                name = firstNonBlankString(elem, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                                url = "",
                                                size = firstNonBlankString(elem, "sz", "size"),
                                                unit = firstNonBlankString(elem, "un", "unit").ifBlank { "MB" },
                                                isSample = firstBool(elem, "isSample", defaultValue = false),
                                                hasLink = true,
                                                hasTelegram = hasTgFlag,
                                                linkIndex = linkIdx,
                                                isFullSeasonMKV = isMkv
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
                                                url = "",
                                                size = "",
                                                unit = "MB",
                                                hasLink = true,
                                                hasTelegram = CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(s),
                                                linkIndex = j,
                                                isFullSeasonMKV = isMkvDefault
                                            )
                                        )
                                    } else {
                                        val parsedElem = unwrapJsonContainer(s) as? JSONObject
                                        if (parsedElem != null) {
                                            val rawUrl = firstNonBlankString(parsedElem, "ur", "url", "link", "href")
                                            val rawTiny = firstNonBlankString(parsedElem, "tinyUrl")
                                            val hasLinkFlag = firstBool(parsedElem, "hl", "hasLink", defaultValue = false) ||
                                                rawUrl.isNotEmpty() ||
                                                rawTiny.isNotEmpty()
                                            if (hasLinkFlag) {
                                                val hasTgFlag = firstBool(parsedElem, "tg", "hasTelegram", defaultValue = false) ||
                                                    CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(rawUrl)
                                                val linkIdx = firstIntOrNull(parsedElem, "idx", "linkIndex") ?: j
                                                val isMkv = firstBool(parsedElem, "fsm", "isFullSeasonMKV", defaultValue = isMkvDefault)
                                                result.add(
                                                    StreamLink(
                                                        id = firstNonBlankString(parsedElem, "id").ifBlank { "${defaultPrefix}_$j" },
                                                        name = firstNonBlankString(parsedElem, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                                        url = "",
                                                        size = firstNonBlankString(parsedElem, "sz", "size"),
                                                        unit = firstNonBlankString(parsedElem, "un", "unit").ifBlank { "MB" },
                                                        isSample = firstBool(parsedElem, "isSample", defaultValue = false),
                                                        hasLink = true,
                                                        hasTelegram = hasTgFlag,
                                                        linkIndex = linkIdx,
                                                        isFullSeasonMKV = isMkv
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
                        val rawDirect = firstNonBlankString(resolved, "ur", "url", "link", "href")
                        val rawTinyDirect = firstNonBlankString(resolved, "tinyUrl")
                        val directHasLink = firstBool(resolved, "hl", "hasLink", defaultValue = false) ||
                            rawDirect.isNotEmpty() ||
                            rawTinyDirect.isNotEmpty()
                        if (directHasLink) {
                            val hasTgFlag = firstBool(resolved, "tg", "hasTelegram", defaultValue = false) ||
                                CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(rawDirect)
                            val linkIdx = firstIntOrNull(resolved, "idx", "linkIndex") ?: 0
                            val isMkv = firstBool(resolved, "fsm", "isFullSeasonMKV", defaultValue = isMkvDefault)
                            result.add(
                                StreamLink(
                                    id = firstNonBlankString(resolved, "id").ifBlank { "${defaultPrefix}_0" },
                                    name = firstNonBlankString(resolved, "nm", "name", "quality", "label").ifBlank { "Standard" },
                                    url = "",
                                    size = firstNonBlankString(resolved, "sz", "size"),
                                    unit = firstNonBlankString(resolved, "un", "unit").ifBlank { "MB" },
                                    isSample = firstBool(resolved, "isSample", defaultValue = false),
                                    hasLink = true,
                                    hasTelegram = hasTgFlag,
                                    linkIndex = linkIdx,
                                    isFullSeasonMKV = isMkv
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
                                        val rawUrl = firstNonBlankString(entry, "ur", "url", "link", "href")
                                        val rawTiny = firstNonBlankString(entry, "tinyUrl")
                                        val hasLinkFlag = firstBool(entry, "hl", "hasLink", defaultValue = false) ||
                                            rawUrl.isNotEmpty() ||
                                            rawTiny.isNotEmpty()
                                        if (hasLinkFlag) {
                                            val hasTgFlag = firstBool(entry, "tg", "hasTelegram", defaultValue = false) ||
                                                CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(rawUrl)
                                            val linkIdx = firstIntOrNull(entry, "idx", "linkIndex") ?: idx
                                            val isMkv = firstBool(entry, "fsm", "isFullSeasonMKV", defaultValue = isMkvDefault)
                                            result.add(
                                                StreamLink(
                                                    id = firstNonBlankString(entry, "id").ifBlank { "${defaultPrefix}_$idx" },
                                                    name = firstNonBlankString(entry, "nm", "name", "quality", "label").ifBlank { keyName.ifBlank { "Standard" } },
                                                    url = "",
                                                    size = firstNonBlankString(entry, "sz", "size"),
                                                    unit = firstNonBlankString(entry, "un", "unit").ifBlank { "MB" },
                                                    isSample = firstBool(entry, "isSample", defaultValue = false),
                                                    hasLink = true,
                                                    hasTelegram = hasTgFlag,
                                                    linkIndex = linkIdx,
                                                    isFullSeasonMKV = isMkv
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
                                                    url = "",
                                                    size = "",
                                                    unit = "MB",
                                                    hasLink = true,
                                                    hasTelegram = CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(url),
                                                    linkIndex = idx,
                                                    isFullSeasonMKV = isMkvDefault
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
        val hasSampleFinal = hasSampleFlag || movieLinks.any { it.isSample || it.id.equals("sample", ignoreCase = true) }

        // Seasons & Episodes
        val seasons = mutableListOf<SeasonItem>()
        val seasonObjects = parseJsonObjectList(
            obj.opt("sea"),
            obj.opt("seasons"),
            singleObjectKeys = setOf(
                "sn", "seasonNumber", "eps", "episodes",
                "zl", "zipLinks", "zip", "seasonZipLinks",
                "ml", "mkvLinks", "mkv", "seasonMkvLinks",
                "fl", "folderLink", "hfl", "hasFolderLink", "lks", "links"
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
                defaultPrefix = "zip_${seasonNum}",
                isMkvDefault = false
            ).toMutableList()
            val legacyZipUrl = firstNonBlankString(sObj, "seasonZipUrl")
            if (legacyZipUrl.isNotEmpty() && sZipLinks.isEmpty()) {
                sZipLinks.add(
                    StreamLink(
                        id = "zip_${seasonNum}_legacy",
                        name = "Full Season Zip",
                        url = "",
                        size = firstNonBlankString(sObj, "seasonZipSize"),
                        unit = firstNonBlankString(sObj, "seasonZipUnit").ifBlank { "GB" },
                        hasLink = true,
                        hasTelegram = CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(legacyZipUrl),
                        linkIndex = 0,
                        isFullSeasonMKV = false
                    )
                )
            }

            val sMkvLinks = parseStreamLinkArray(
                sObj.opt("ml"),
                sObj.opt("mkvLinks"),
                sObj.opt("mkv"),
                sObj.opt("seasonMkvLinks"),
                defaultPrefix = "mkv_${seasonNum}",
                isMkvDefault = true
            ).toMutableList()
            val legacyMkvUrl = firstNonBlankString(sObj, "seasonMkvUrl")
            if (legacyMkvUrl.isNotEmpty() && sMkvLinks.isEmpty()) {
                sMkvLinks.add(
                    StreamLink(
                        id = "mkv_${seasonNum}_legacy",
                        name = "Full Season MKV",
                        url = "",
                        size = firstNonBlankString(sObj, "seasonMkvSize"),
                        unit = firstNonBlankString(sObj, "seasonMkvUnit").ifBlank { "GB" },
                        hasLink = true,
                        hasTelegram = CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(legacyMkvUrl),
                        linkIndex = 0,
                        isFullSeasonMKV = true
                    )
                )
            }

            val rawFolderUrl = firstNonBlankString(sObj, "fl", "folderLink")
            val hasFolderFlag = firstBool(sObj, "hfl", "hasFolderLink", defaultValue = false) || rawFolderUrl.isNotEmpty()
            val folderLinkCandidates = parseStreamLinkArray(
                sObj.opt("fl"),
                sObj.opt("folderLink"),
                defaultPrefix = "folder",
                isMkvDefault = isFullSeasonMkvFlag
            )
            if (folderLinkCandidates.isNotEmpty()) {
                folderLinkCandidates.forEach { folderLink ->
                    if (folderLink.isPlayable) {
                        val folderEntry = folderLink.copy(
                            id = "folder",
                            name = if (folderLink.name == "Standard" || folderLink.name.isBlank()) {
                                if (isFullSeasonMkvFlag) "Full Season MKV" else "Full Season Zip"
                            } else folderLink.name,
                            unit = folderLink.unit.ifBlank { "GB" },
                            isFullSeasonMKV = isFullSeasonMkvFlag
                        )
                        if (isFullSeasonMkvFlag) {
                            if (sMkvLinks.none { it.id == "folder" || it.name == folderEntry.name }) {
                                sMkvLinks.add(folderEntry)
                            }
                        } else {
                            if (sZipLinks.none { it.id == "folder" || it.name == folderEntry.name }) {
                                sZipLinks.add(folderEntry)
                            }
                        }
                    }
                }
            } else if (hasFolderFlag) {
                val syntheticFolder = StreamLink(
                    id = "folder",
                    name = if (isFullSeasonMkvFlag) "Full Season MKV" else "Full Season Zip",
                    url = "",
                    size = firstNonBlankString(sObj, "seasonMkvSize", "seasonZipSize"),
                    unit = firstNonBlankString(sObj, "seasonMkvUnit", "seasonZipUnit").ifBlank { "GB" },
                    hasLink = true,
                    hasTelegram = true,
                    linkIndex = 0,
                    isFullSeasonMKV = isFullSeasonMkvFlag
                )
                if (isFullSeasonMkvFlag) {
                    if (sMkvLinks.none { it.id == "folder" }) sMkvLinks.add(syntheticFolder)
                } else {
                    if (sZipLinks.none { it.id == "folder" }) sZipLinks.add(syntheticFolder)
                }
            }

            val seasonDirectLinks = parseStreamLinkArray(
                sObj.opt("lks"),
                sObj.opt("links"),
                defaultPrefix = "season_${seasonNum}_link",
                isMkvDefault = isFullSeasonMkvFlag
            )
            seasonDirectLinks.forEach { directLink ->
                if (directLink.isPlayable) {
                    val looksLikeZip = !isFullSeasonMkvFlag && directLink.name.contains("zip", ignoreCase = true)
                    if (looksLikeZip) {
                        if (sZipLinks.none { it.id == directLink.id }) sZipLinks.add(directLink)
                    } else {
                        if (sMkvLinks.none { it.id == directLink.id }) sMkvLinks.add(directLink)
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
                val hasEpLinks = epLinks.any { it.isPlayable }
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

            val hasSeasonLinks = hasFolderFlag ||
                sZipLinks.any { it.isPlayable } ||
                sMkvLinks.any { it.isPlayable } ||
                episodes.any { ep -> ep.links.any { it.isPlayable } }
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
                    seasonMkvLinks = sMkvLinks,
                    hasFolderLink = hasFolderFlag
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
                defaultPrefix = "zip_1",
                isMkvDefault = false
            ).toMutableList()
            val topMkv = parseStreamLinkArray(
                obj.opt("ml"),
                obj.opt("mkvLinks"),
                obj.opt("mkv"),
                obj.opt("seasonMkvLinks"),
                defaultPrefix = "mkv_1",
                isMkvDefault = true
            ).toMutableList()
            val topFsm = firstBool(obj, "fsm", "isFullSeasonMKV", defaultValue = false)
            val topHasFolder = firstBool(obj, "hfl", "hasFolderLink", defaultValue = false)
            parseStreamLinkArray(
                obj.opt("fl"),
                obj.opt("folderLink"),
                defaultPrefix = "folder",
                isMkvDefault = topFsm
            ).forEach { folderLink ->
                if (folderLink.isPlayable) {
                    val fEntry = folderLink.copy(id = "folder", isFullSeasonMKV = topFsm)
                    if (topFsm) topMkv.add(fEntry) else topZip.add(fEntry)
                }
            }
            if (topZip.isNotEmpty() || topMkv.isNotEmpty() || topHasFolder) {
                seasons.add(
                    SeasonItem(
                        seasonNumber = 1,
                        title = "Season 1",
                        episodes = emptyList(),
                        id = "s1",
                        isUpcoming = false,
                        seasonZipLinks = topZip,
                        seasonMkvLinks = topMkv,
                        hasFolderLink = topHasFolder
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

        val validTopPlayableLinks = movieLinks.any { !it.isSample && it.id != "sample" && it.isPlayable }
        val hasSeasonPlayableLinks = seasons.any { s ->
            s.hasFolderLink ||
                s.seasonZipLinks.any { it.isPlayable } ||
                s.seasonMkvLinks.any { it.isPlayable } ||
                s.episodes.any { ep -> ep.links.any { it.isPlayable } }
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
            sampleUrl = "",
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
            isFree = isFreeContent,
            hasSample = hasSampleFinal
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
        val current = _reviews.value.filterNot { it.id == review.id }.toMutableList()
        current.add(0, review)
        _reviews.value = current
    }

    fun removeReview(reviewId: String) {
        _reviews.value = _reviews.value.filterNot { it.id == reviewId }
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
