package com.moviznow.app.ui.components.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.repository.TmdbRepository
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.CrispCompactTextStyle
import com.moviznow.app.ui.theme.CrispNumericTextStyle
import com.moviznow.app.util.ExternalAppLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharePreviewModal(
    visible: Boolean = true,
    content: ContentItem,
    title: String = "Share Content",
    contentTitle: String = "${content.title}${if (content.year > 0) " (${content.year})" else ""}",
    posterUrl: String? = content.posterUrl.ifBlank { null },
    shareText: String = "",
    shareSubject: String = "${content.title}${if (content.year > 0) " (${content.year})" else ""}",
    themeColor: String = "cyan",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var activePosterUrl by remember(posterUrl, content.posterUrl, content.id) {
        mutableStateOf(posterUrl ?: content.posterUrl.ifBlank { null })
    }
    var showTmdbGallery by remember { mutableStateOf(false) }
    var galleryLoading by remember { mutableStateOf(false) }
    var galleryError by remember { mutableStateOf<String?>(null) }
    var tmdbPosters by remember { mutableStateOf<List<String>>(emptyList()) }
    var copied by remember { mutableStateOf(false) }
    var copiedLink by remember { mutableStateOf(false) }
    var isSharingBoth by remember { mutableStateOf(false) }
    var isSharingText by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var noticeJob by remember { mutableStateOf<Job?>(null) }

    val isCyan = themeColor == "cyan"
    val accentColor = if (isCyan) Color(0xFF06B6D4) else Color(0xFFF59E0B)
    val accentSecondary = if (isCyan) Color(0xFF2563EB) else Color(0xFFEA580C)
    val accentTextColor = if (isCyan) {
        if (isDark) Color(0xFF22D3EE) else Color(0xFF0E7490)
    } else {
        if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    }
    val successColor = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
    val whatsappAccent = if (isDark) Color(0xFF34D399) else Color(0xFF15803D)

    // Light & Dark surface tokens matching SharePreviewModal.tsx
    val modalBg = if (isDark) Color(0xFF09090B) else Color.White
    val modalBorder = if (isDark) Color(0xFF27272A) else Color(0xFFE4E4E7)
    val dividerColor = if (isDark) Color(0xFF27272A).copy(alpha = 0.85f) else Color(0xFFF4F4F5)
    val headerTintAlpha = if (isDark) 0.16f else 0.10f
    val titleColor = if (isDark) Color.White else Color(0xFF09090B)
    val mutedColor = if (isDark) Color(0xFFA1A1AA) else Color(0xFF52525B)
    val subtleColor = if (isDark) Color(0xFFD4D4D8) else Color(0xFF3F3F46)
    val bodyTextColor = if (isDark) Color(0xFFE4E4E7) else Color(0xFF18181B)
    val closeBtnBg = if (isDark) Color(0xFF27272A) else Color(0xFFF4F4F5)
    val closeBtnBorder = if (isDark) Color(0xFF3F3F46) else Color(0xFFE4E4E7)
    val badgeBg = if (isDark) Color(0xFF27272A) else Color(0xFFF4F4F5)
    val previewBoxBg = if (isDark) Color(0xFF18181B) else Color(0xFFFAFAFA)
    val previewBoxBorder = if (isDark) Color(0xFF27272A) else Color(0xFFE4E4E7)
    val footerBg = if (isDark) Color(0xFF121215) else Color(0xFFFAFAFA)
    val secondaryBtnBg = if (isDark) Color(0xFF27272A) else Color.White
    val secondaryBtnBorder = if (isDark) Color(0xFF3F3F46) else Color(0xFFD4D4D8)
    val secondaryBtnText = if (isDark) Color.White else Color(0xFF18181B)

    val cleanShareText = remember(content, shareText) {
        val raw = if (shareText.isNotBlank()) {
            shareText
        } else {
            val titleFormatted = com.moviznow.app.data.util.ContentFormatters.formatContentTitle(content)
            val yearPart = if (content.year > 0) " (${content.year})" else ""
            val contentQuality = content.quality.ifBlank { "N/A" }
            val contentLangs = content.languages.joinToString(", ").ifBlank { "N/A" }
            val contentGenres = content.genres.joinToString(", ").ifBlank { "N/A" }

            "🎬 $titleFormatted$yearPart\n\n" +
                "🗣️ Language: $contentLangs\n" +
                "🎭 Genre: $contentGenres\n" +
                "🖨️ Print Quality: $contentQuality\n\n" +
                "🔗 Watch here: ${com.moviznow.app.util.MovizNowDomains.displayHost}/${content.id}\n" +
                "📞 WhatsApp: 03416286423"
        }

        val displayHost = com.moviznow.app.util.MovizNowDomains.displayHost
        val displayBase = com.moviznow.app.util.MovizNowDomains.displayBaseUrl
        val escapedHost = Regex.escape(com.moviznow.app.util.MovizNowDomains.host)
        raw.replace(
            Regex("https?://(?:(?:www\\.)?moviznow\\.com|$escapedHost)/([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE),
            "$displayHost/$1"
        ).trim()
    }

    val textOnlyShareText = remember(cleanShareText) {
        val displayBase = com.moviznow.app.util.MovizNowDomains.displayBaseUrl
        val escapedHost = Regex.escape(com.moviznow.app.util.MovizNowDomains.host)
        cleanShareText
            .replace(
                Regex("(^|[^a-zA-Z0-9.@/:-])(?:(?:www\\.)?moviznow\\.com|$escapedHost)/([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE),
                "$1$displayBase/$2"
            )
            .trim()
    }

    val extractedId = remember(cleanShareText) {
        val escapedHost = Regex.escape(com.moviznow.app.util.MovizNowDomains.host)
        Regex("(?:moviznow\\.com|$escapedHost)/([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
            .find(cleanShareText)
            ?.groupValues
            ?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
    }
    val extractedShortLink = remember(extractedId) {
        extractedId?.let { "${com.moviznow.app.util.MovizNowDomains.displayBaseUrl}/$it" }
    }

    // Reset cached posters when switching content item
    LaunchedEffect(content.id) {
        tmdbPosters = emptyList()
    }

    // Reset modal transient states & pre-warm OG image whenever opened
    LaunchedEffect(visible, content.id) {
        if (visible) {
            showTmdbGallery = false
            galleryError = null
            copied = false
            copiedLink = false
            statusNotice = null
            activePosterUrl = posterUrl ?: content.posterUrl.ifBlank { null }
            if (!extractedId.isNullOrBlank()) {
                launch(Dispatchers.IO) {
                    runCatching {
                        val ogUrl = URL(com.moviznow.app.util.MovizNowDomains.apiUrl("/api/og-image/${URLEncoder.encode(extractedId, "UTF-8")}.jpg"))
                        val conn = (ogUrl.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 5000
                            readTimeout = 5000
                        }
                        conn.responseCode
                        conn.disconnect()
                    }
                }
            }
        }
    }

    fun showStatusNotice(
        message: String,
        durationMs: Long = 2500L,
        clearCopied: Boolean = false,
        clearCopiedLink: Boolean = false
    ) {
        noticeJob?.cancel()
        statusNotice = message
        noticeJob = coroutineScope.launch {
            delay(durationMs)
            statusNotice = null
            if (clearCopied) copied = false
            if (clearCopiedLink) copiedLink = false
        }
    }

    fun getSearchableTitle(rawTitle: String): String {
        return rawTitle.replace(Regex("\\s*\\(\\d{4}\\).*$"), "").trim()
    }

    fun fetchTmdbPosters() {
        val query = getSearchableTitle(content.title)
        if (query.isBlank()) return

        galleryLoading = true
        galleryError = null
        coroutineScope.launch {
            try {
                val res = TmdbRepository.fetchImages(
                    title = query,
                    year = content.year,
                    type = content.type,
                    imdbId = content.imdbId
                )
                val set = LinkedHashSet<String>()
                activePosterUrl?.let { if (it.isNotBlank()) set.add(it) }
                content.posterUrl.let { if (it.isNotBlank()) set.add(it) }
                res.posters.forEach { if (it.isNotBlank()) set.add(it) }
                res.backdrops.take(4).forEach { if (it.isNotBlank()) set.add(it) }
                tmdbPosters = set.toList()
                if (tmdbPosters.isEmpty()) {
                    galleryError = "No posters found in gallery."
                }
            } catch (_: Exception) {
                if (tmdbPosters.isEmpty()) {
                    galleryError = "Couldn't load posters. Tap Try Again."
                }
            } finally {
                galleryLoading = false
            }
        }
    }

    fun copyToClipboard(textToCopy: String): Boolean {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("MovizNow Share", textToCopy)
            clipboard.setPrimaryClip(clip)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun handleCopy(overrideText: String = textOnlyShareText, customNotice: String = "Text copied to clipboard!") {
        if (copyToClipboard(overrideText)) {
            copied = true
            copiedLink = false
            showStatusNotice(customNotice, durationMs = 2500L, clearCopied = true)
        } else {
            Toast.makeText(context, "Failed to copy", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleCopyLink() {
        val link = extractedShortLink ?: return
        if (copyToClipboard(link)) {
            copiedLink = true
            copied = false
            showStatusNotice("Link copied to clipboard!", durationMs = 2500L, clearCopiedLink = true)
        } else {
            Toast.makeText(context, "Failed to copy link", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleShareText() {
        if (isSharingText || isSharingBoth) return
        isSharingText = true
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, textOnlyShareText)
            }
            val chooser = Intent.createChooser(intent, "Share with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            handleCopy(textOnlyShareText)
        } finally {
            isSharingText = false
        }
    }

    fun handleShareWhatsApp() {
        val whatsappPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in whatsappPackages) {
            try {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_TEXT, textOnlyShareText)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                // Try next WhatsApp package or fallback
            }
        }
        val waUri = Uri.parse("https://wa.me/?text=${Uri.encode(textOnlyShareText)}")
        if (!ExternalAppLauncher.openWhatsAppUri(context, waUri)) {
            handleShareText()
        }
    }

    suspend fun downloadPosterToCache(urlStr: String): Uri? = withContext(Dispatchers.IO) {
        try {
            val posterDir = File(context.cacheDir, "share_posters")
            if (!posterDir.exists()) posterDir.mkdirs()

            // Clean up stale cached posters older than 24h
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            posterDir.listFiles()?.forEach { oldFile ->
                if (oldFile.lastModified() < cutoff) {
                    runCatching { oldFile.delete() }
                }
            }

            val cleanId = content.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val urlHash = urlStr.hashCode().toUInt().toString(16)
            val file = File(posterDir, "poster_${cleanId}_$urlHash.jpg")

            val url = URL(urlStr)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 15000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MovizNow-Android/1.0")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) return@withContext null
                conn.inputStream.use { input ->
                    file.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (!file.exists() || file.length() <= 0L) {
                runCatching { file.delete() }
                return@withContext null
            }
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (_: Exception) {
            null
        }
    }

    fun handleShareBoth() {
        if (isSharingBoth || isSharingText) return
        isSharingBoth = true
        statusNotice = null

        coroutineScope.launch {
            try {
                val posterUrlToUse = activePosterUrl
                var posterUri: Uri? = null

                if (!posterUrlToUse.isNullOrBlank()) {
                    posterUri = downloadPosterToCache(posterUrlToUse)
                }

                if (posterUri != null) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, posterUri)
                        putExtra(Intent.EXTRA_TEXT, cleanShareText)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(intent, "Share with").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                } else {
                    val fallbackMsg = if (posterUrlToUse.isNullOrBlank()) {
                        "No poster available — text copied to clipboard!"
                    } else {
                        "Poster couldn't load — text copied to clipboard!"
                    }
                    handleCopy(textOnlyShareText, customNotice = fallbackMsg)
                }
            } catch (_: Exception) {
                handleCopy(textOnlyShareText)
            } finally {
                isSharingBoth = false
            }
        }
    }

    fun handleOpenGallery() {
        showTmdbGallery = true
        if (tmdbPosters.isEmpty()) {
            fetchTmdbPosters()
        }
    }

    fun handleSelectPoster(url: String) {
        activePosterUrl = url
        showTmdbGallery = false
        showStatusNotice("Poster Selected", durationMs = 2500L)
    }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = if (isDark) 0.82f else 0.65f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val primaryShareRequester = remember { FocusRequester() }
        LaunchedEffect(visible) {
            if (visible) {
                delay(80)
                runCatching { primaryShareRequester.requestFocus() }
            }
        }
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val previewBoxHeight = if (isLandscape) (screenHeightDp * 0.36f).coerceIn(112f, 185f).dp else 204.dp
        val previewPosterWidth = if (isLandscape) (screenHeightDp * 0.22f).coerceIn(72f, 114f).dp else 120.dp
        val galleryMaxHeight = if (isLandscape) (screenHeightDp * 0.42f).coerceIn(130f, 220f).dp else 280.dp

        val footerBtnHeight = if (isLandscape) (screenHeightDp * 0.11f).coerceIn(38f, 44f).dp else 46.dp
        val bodyScrollState = rememberScrollState()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(if (isLandscape) 8.dp else 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 26.dp),
                color = modalBg,
                border = BorderStroke(0.8.dp, modalBorder),
                shadowElevation = if (isDark) 18.dp else 22.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 640.dp else 520.dp)
                    .heightIn(max = (screenHeightDp * 0.92f).dp)
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Header with gradient accent
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        accentColor.copy(alpha = headerTintAlpha),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                // Squircle Gradient Icon
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(
                                            Brush.linearGradient(
                                                listOf(accentColor, accentSecondary)
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title.ifBlank { "Share Content" },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = titleColor,
                                        style = CrispCompactTextStyle
                                    )
                                    Text(
                                        text = contentTitle.ifBlank { content.title.ifBlank { "Share details and poster" } },
                                        fontSize = 12.sp,
                                        color = mutedColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Close Button
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .tvFocusTarget(
                                        label = "Close Share Modal",
                                        category = "DIALOG",
                                        actionHint = "OK • Close",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(CircleShape)
                                    .background(closeBtnBg)
                                    .border(0.6.dp, closeBtnBorder, CircleShape)
                                    .clickable(onClick = animateAndDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = mutedColor,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Divider
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(dividerColor)
                    )

                    // Scrollable Modal Body
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(bodyScrollState)
                            .remoteStepScroll(bodyScrollState, focusRequester = primaryShareRequester)
                            .padding(
                                horizontal = if (isLandscape) 14.dp else 16.dp,
                                vertical = if (isLandscape) 10.dp else 14.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 9.dp else 12.dp)
                    ) {
                        if (showTmdbGallery) {
                            // Poster Gallery Sub-View
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Top bar of gallery sub-view
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .tvFocusTarget(
                                                label = "Back to Preview",
                                                category = "BUTTON",
                                                actionHint = "OK • Back",
                                                shape = RoundedCornerShape(8.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showTmdbGallery = false }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Back",
                                            tint = subtleColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Back to Preview",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = subtleColor,
                                            style = CrispCompactTextStyle
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (tmdbPosters.isNotEmpty()) {
                                                "POSTER GALLERY (${tmdbPosters.size})"
                                            } else {
                                                "POSTER GALLERY"
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = mutedColor,
                                            letterSpacing = 0.5.sp,
                                            style = CrispCompactTextStyle
                                        )

                                        IconButton(
                                            onClick = { fetchTmdbPosters() },
                                            enabled = !galleryLoading,
                                            modifier = Modifier
                                                .size(30.dp)
                                                .tvFocusTarget(
                                                    label = "Refresh Posters",
                                                    category = "BUTTON",
                                                    actionHint = "OK • Refresh",
                                                    shape = CircleShape,
                                                    scaleOnFocus = 1.08f
                                                )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "Refresh",
                                                tint = mutedColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                if (galleryLoading) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(260.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = accentTextColor,
                                                modifier = Modifier.size(32.dp)
                                            )
                                            Text(
                                                text = "Loading posters...",
                                                fontSize = 12.sp,
                                                color = mutedColor
                                            )
                                        }
                                    }
                                } else if (tmdbPosters.isNotEmpty()) {
                                    val galleryGridState = rememberLazyGridState()
                                    LazyVerticalGrid(
                                        state = galleryGridState,
                                        columns = GridCells.Fixed(if (isLandscape) 5 else 3),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = galleryMaxHeight)
                                            .remoteStepScroll(galleryGridState)
                                    ) {
                                        items(tmdbPosters) { imgUrl ->
                                            val isSelected = activePosterUrl == imgUrl
                                            Box(
                                                modifier = Modifier
                                                    .aspectRatio(2f / 3f)
                                                    .tvFocusTarget(
                                                        label = "Select Poster",
                                                        category = "GALLERY",
                                                        actionHint = "OK • Select",
                                                        shape = RoundedCornerShape(12.dp),
                                                        scaleOnFocus = 1.04f
                                                    )
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(previewBoxBg)
                                                    .border(
                                                        width = if (isSelected) 2.dp else 0.7.dp,
                                                        color = if (isSelected) accentColor else modalBorder,
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { handleSelectPoster(imgUrl) }
                                            ) {
                                                val galleryItemRequest = remember(imgUrl) {
                                                    val hdUrl = optimizeImageUrlForHd(imgUrl, 780)
                                                    ImageRequest.Builder(context.applicationContext)
                                                        .data(hdUrl)
                                                        .size(500, 750)
                                                        .scale(Scale.FILL)
                                                        .precision(Precision.AUTOMATIC)
                                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                                        .diskCachePolicy(CachePolicy.ENABLED)
                                                        .allowHardware(true)
                                                        .allowRgb565(false)
                                                        .crossfade(false)
                                                        .build()
                                                }
                                                AsyncImage(
                                                    model = galleryItemRequest,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    filterQuality = FilterQuality.High,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                if (isSelected) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(6.dp)
                                                            .size(20.dp)
                                                            .clip(CircleShape)
                                                            .background(accentColor),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = "Selected",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = galleryError ?: "No posters found in gallery.",
                                                fontSize = 12.sp,
                                                color = mutedColor
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .tvFocusTarget(
                                                        label = "Try Again",
                                                        category = "BUTTON",
                                                        actionHint = "OK • Retry",
                                                        shape = RoundedCornerShape(10.dp),
                                                        scaleOnFocus = 1.05f
                                                    )
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(accentColor.copy(alpha = if (isDark) 0.16f else 0.12f))
                                                    .border(
                                                        width = 0.8.dp,
                                                        color = accentTextColor.copy(alpha = 0.40f),
                                                        shape = RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable { fetchTmdbPosters() }
                                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = "Try Again",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = accentTextColor,
                                                    style = CrispCompactTextStyle
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Message Preview View (Main)

                            // 1. Header with Char count + Wrapped Quick Action Chips (Copy Link, WhatsApp, Copy Text)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "MESSAGE PREVIEW",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = mutedColor,
                                            letterSpacing = 0.5.sp,
                                            style = CrispCompactTextStyle
                                        )
                                        Surface(
                                            color = badgeBg,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "${cleanShareText.length} chars",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = mutedColor,
                                                style = CrispNumericTextStyle,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (extractedShortLink != null) {
                                        Box(
                                            modifier = Modifier
                                                .tvFocusTarget(
                                                    label = if (copiedLink) "Link Copied" else "Copy Link",
                                                    category = "BUTTON",
                                                    actionHint = "OK • Copy Link",
                                                    shape = RoundedCornerShape(10.dp),
                                                    scaleOnFocus = 1.05f
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (copiedLink) Color(0xFF10B981).copy(alpha = if (isDark) 0.16f else 0.12f)
                                                    else badgeBg
                                                )
                                                .border(
                                                    width = 0.8.dp,
                                                    color = if (copiedLink) successColor.copy(alpha = 0.45f) else previewBoxBorder,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clickable { handleCopyLink() }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (copiedLink) Icons.Default.Check else Icons.Default.Link,
                                                    contentDescription = null,
                                                    tint = if (copiedLink) successColor else subtleColor,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = if (copiedLink) "Link Copied" else "Copy Link",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (copiedLink) successColor else subtleColor,
                                                    style = CrispCompactTextStyle
                                                )
                                            }
                                        }
                                    }

                                    // WhatsApp quick share button
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(
                                                label = "WhatsApp",
                                                category = "BUTTON",
                                                actionHint = "OK • WhatsApp",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF10B981).copy(alpha = if (isDark) 0.13f else 0.10f))
                                            .border(
                                                width = 0.8.dp,
                                                color = whatsappAccent.copy(alpha = 0.38f),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { handleShareWhatsApp() }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ChatBubbleOutline,
                                                contentDescription = null,
                                                tint = whatsappAccent,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "WhatsApp",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = whatsappAccent,
                                                style = CrispCompactTextStyle
                                            )
                                        }
                                    }

                                    // Copy Text button
                                    Box(
                                        modifier = Modifier
                                            .tvFocusTarget(
                                                label = if (copied) "Copied!" else "Copy Text",
                                                category = "BUTTON",
                                                actionHint = "OK • Copy",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (copied) Color(0xFF10B981).copy(alpha = if (isDark) 0.16f else 0.12f)
                                                else accentColor.copy(alpha = if (isDark) 0.14f else 0.10f)
                                            )
                                            .border(
                                                width = 0.8.dp,
                                                color = if (copied) successColor.copy(alpha = 0.45f) else accentTextColor.copy(alpha = 0.35f),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { handleCopy() }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                                contentDescription = null,
                                                tint = if (copied) successColor else accentTextColor,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = if (copied) "Copied!" else "Copy Text",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (copied) successColor else accentTextColor,
                                                style = CrispCompactTextStyle
                                            )
                                        }
                                    }
                                }
                            }

                            // 2. Row with Left: Poster with "Change Poster" button, Right: Message preview box
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(previewBoxHeight),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Left Column: Poster with overlaid Change Poster button
                                Box(
                                    modifier = Modifier
                                        .width(previewPosterWidth)
                                        .heightIn(max = previewBoxHeight)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(previewBoxBg)
                                        .border(0.7.dp, previewBoxBorder, RoundedCornerShape(16.dp))
                                ) {
                                    if (!activePosterUrl.isNullOrBlank()) {
                                        val previewPosterRequest = remember(activePosterUrl) {
                                            val hdUrl = optimizeImageUrlForHd(activePosterUrl.orEmpty(), 780)
                                            ImageRequest.Builder(context.applicationContext)
                                                .data(hdUrl)
                                                .size(500, 750)
                                                .scale(Scale.FILL)
                                                .precision(Precision.AUTOMATIC)
                                                .memoryCachePolicy(CachePolicy.ENABLED)
                                                .diskCachePolicy(CachePolicy.ENABLED)
                                                .allowHardware(true)
                                                .allowRgb565(false)
                                                .crossfade(false)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = previewPosterRequest,
                                            contentDescription = content.title,
                                            contentScale = ContentScale.Crop,
                                            filterQuality = FilterQuality.High,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        // Subtle bottom scrim so Change Poster remains legible over bright posters
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(54.dp)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                                                    )
                                                )
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "No Poster",
                                                color = mutedColor,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }

                                    // Overlaid "Change Poster" Button
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .padding(6.dp)
                                            .tvFocusTarget(
                                                label = "Change Poster",
                                                category = "BUTTON",
                                                actionHint = "OK • Gallery",
                                                shape = RoundedCornerShape(10.dp),
                                                scaleOnFocus = 1.05f
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.Black.copy(alpha = 0.84f))
                                            .border(
                                                width = 0.8.dp,
                                                color = accentColor.copy(alpha = 0.55f),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { handleOpenGallery() }
                                            .padding(vertical = 5.5.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            val posterOverlayFg = if (isCyan) Color(0xFF67E8F9) else Color(0xFFFDE68A)
                                            Icon(
                                                imageVector = Icons.Default.AddPhotoAlternate,
                                                contentDescription = null,
                                                tint = posterOverlayFg,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "Change Poster",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = posterOverlayFg,
                                                maxLines = 1,
                                                style = CrispCompactTextStyle
                                            )
                                        }
                                    }
                                }

                                // Right Column: Message Preview Text Box
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(previewBoxBg)
                                        .border(0.7.dp, previewBoxBorder, RoundedCornerShape(16.dp))
                                        .clickable { handleCopy() }
                                        .padding(12.dp)
                                ) {
                                    val previewTextScrollState = rememberScrollState()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(previewTextScrollState)
                                            .remoteStepScroll(previewTextScrollState)
                                            .padding(bottom = 18.dp)
                                    ) {
                                        Text(
                                            text = cleanShareText,
                                            fontSize = 12.sp,
                                            lineHeight = 17.5.sp,
                                            color = bodyTextColor
                                        )
                                    }
                                    Surface(
                                        color = badgeBg.copy(alpha = 0.92f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.align(Alignment.BottomEnd)
                                    ) {
                                        Text(
                                            text = "Tap to copy",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = mutedColor,
                                            style = CrispCompactTextStyle,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Status Notice Notification Banner
                        AnimatedVisibility(
                            visible = statusNotice != null,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF10B981).copy(alpha = if (isDark) 0.14f else 0.10f),
                                border = BorderStroke(
                                    0.8.dp,
                                    successColor.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = successColor,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = statusNotice.orEmpty(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = successColor,
                                        style = CrispCompactTextStyle
                                    )
                                }
                            }
                        }
                    }

                    // Divider before footer
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(dividerColor)
                    )

                    // Footer with 2 Action Buttons Side-by-Side
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(footerBg)
                            .padding(if (isLandscape) 10.dp else 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // 1. Share Text Button
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(footerBtnHeight)
                                    .tvFocusTarget(
                                        label = "Share Text",
                                        category = "BUTTON",
                                        actionHint = "OK • Share Text",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(secondaryBtnBg)
                                    .border(0.8.dp, secondaryBtnBorder, RoundedCornerShape(14.dp))
                                    .clickable(enabled = !isSharingText && !isSharingBoth) {
                                        handleShareText()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    if (isSharingText) {
                                        CircularProgressIndicator(
                                            color = secondaryBtnText,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null,
                                            tint = accentTextColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "Share Text",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = secondaryBtnText,
                                        maxLines = 1,
                                        style = CrispCompactTextStyle
                                    )
                                }
                            }

                            // 2. Share Both Button
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(footerBtnHeight)
                                    .focusRequester(primaryShareRequester)
                                    .tvFocusTarget(
                                        label = "Share Both",
                                        category = "BUTTON",
                                        actionHint = "OK • Share Both",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.03f
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(accentColor, accentSecondary)
                                        )
                                    )
                                    .clickable(enabled = !isSharingBoth && !isSharingText) {
                                        handleShareBoth()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    if (isSharingBoth) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = "Preparing...",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = Color.White,
                                            maxLines = 1,
                                            style = CrispCompactTextStyle
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Collections,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Text(
                                            text = "Share Both",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = Color.White,
                                            maxLines = 1,
                                            style = CrispCompactTextStyle
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
