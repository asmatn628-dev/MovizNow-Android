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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.FilterQuality
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.repository.TmdbRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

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

    var activePosterUrl by remember(posterUrl, content.posterUrl) {
        mutableStateOf(posterUrl ?: content.posterUrl.ifBlank { null })
    }
    var showTmdbGallery by remember { mutableStateOf(false) }
    var galleryLoading by remember { mutableStateOf(false) }
    var tmdbPosters by remember { mutableStateOf<List<String>>(emptyList()) }
    var copied by remember { mutableStateOf(false) }
    var isSharingBoth by remember { mutableStateOf(false) }
    var isSharingText by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    val isCyan = themeColor == "cyan"
    val accentColor = if (isCyan) Color(0xFF06B6D4) else Color(0xFFF59E0B)
    val accentSecondary = if (isCyan) Color(0xFF2563EB) else Color(0xFFEA580C)

    val cleanShareText = remember(content, shareText) {
        if (shareText.isNotBlank()) {
            shareText.replace(Regex("https?://(?:www\\.)?moviznow\\.com/([a-zA-Z0-9_-]+)", RegexOption.IGNORE_CASE), "MovizNow.com/$1")
                .trim()
        } else {
            val titleFormatted = com.moviznow.app.data.util.ContentFormatters.formatContentTitle(content)
            val yearPart = if (content.year > 0) " (${content.year})" else ""
            val contentQuality = content.quality.ifBlank { "N/A" }
            val contentLangs = content.languages.joinToString(", ").ifBlank { "N/A" }
            val contentGenres = content.genres.joinToString(", ").ifBlank { "N/A" }

            val baseText = "🎬 $titleFormatted$yearPart\n\n" +
                    "🗣️ Language: $contentLangs\n" +
                    "🎭 Genre: $contentGenres\n" +
                    "🖨️ Print Quality: $contentQuality\n\n" +
                    "🔗 Watch here: MovizNow.com/${content.id}\n" +
                    "📞 WhatsApp: 03416286423"

            baseText.replace(Regex("https?://(?:www\\.)?moviznow\\.com/([a-zA-Z0-9_-]+)", RegexOption.IGNORE_CASE), "MovizNow.com/$1")
                .trim()
        }
    }

    fun getSearchableTitle(rawTitle: String): String {
        return rawTitle.replace(Regex("\\s*\\(\\d{4}\\).*$"), "").trim()
    }

    fun fetchTmdbPosters() {
        val query = getSearchableTitle(content.title)
        if (query.isBlank()) return

        galleryLoading = true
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
            } catch (e: Exception) {
                // Ignore failure
            } finally {
                galleryLoading = false
            }
        }
    }

    fun handleCopy() {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("MovizNow Share", cleanShareText)
            clipboard.setPrimaryClip(clip)
            copied = true
            statusNotice = "Text copied to clipboard!"
            coroutineScope.launch {
                delay(2500)
                copied = false
                statusNotice = null
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to copy", Toast.LENGTH_SHORT).show()
        }
    }

    fun handleShareText() {
        if (isSharingText || isSharingBoth) return
        isSharingText = true
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, shareSubject.ifBlank { content.title })
                putExtra(Intent.EXTRA_TEXT, cleanShareText)
            }
            context.startActivity(Intent.createChooser(intent, "Share with"))
        } catch (e: Exception) {
            handleCopy()
        } finally {
            isSharingText = false
        }
    }

    suspend fun downloadPosterToCache(urlStr: String): Uri? = withContext(Dispatchers.IO) {
        try {
            val posterDir = File(context.cacheDir, "share_posters")
            if (!posterDir.exists()) posterDir.mkdirs()
            val cleanId = content.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(posterDir, "poster_$cleanId.jpg")

            val url = URL(urlStr)
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 12000
            conn.readTimeout = 15000
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (e: Exception) {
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
                        putExtra(Intent.EXTRA_SUBJECT, shareSubject.ifBlank { content.title })
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share with"))
                } else {
                    // Fallback: share text and notify
                    handleCopy()
                    statusNotice = "Text copied to clipboard!"
                    delay(3000)
                    statusNotice = null
                }
            } catch (e: Exception) {
                handleCopy()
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
        statusNotice = "Poster Selected"
        coroutineScope.launch {
            delay(2500)
            statusNotice = null
        }
    }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = 0.82f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val primaryShareRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { primaryShareRequester.requestFocus() } catch (_: Exception) {}
        }
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val previewBoxHeight = if (isLandscape) (screenHeightDp * 0.36f).coerceIn(112f, 185f).dp else 200.dp
        val previewPosterWidth = if (isLandscape) (screenHeightDp * 0.22f).coerceIn(72f, 114f).dp else 118.dp
        val galleryMaxHeight = if (isLandscape) (screenHeightDp * 0.42f).coerceIn(130f, 220f).dp else 280.dp

        val footerBtnHeight = if (isLandscape) (screenHeightDp * 0.11f).coerceIn(38f, 44f).dp else 48.dp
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
                color = Color(0xFF09090B), // zinc-950
                border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFF27272A)),
                shadowElevation = 18.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 640.dp else 520.dp)
                    .heightIn(max = (screenHeightDp * 0.92f).dp)
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(0.dp)
                ) {
                    // Header with gradient accent
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        accentColor.copy(alpha = 0.16f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .border(
                                width = 0.dp,
                                color = Color.Transparent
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
                                        color = Color.White
                                    )
                                    Text(
                                        text = contentTitle.ifBlank { content.title.ifBlank { "Share details and poster" } },
                                        fontSize = 11.5.sp,
                                        color = Color(0xFFA1A1AA),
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
                                    .background(Color(0xFF27272A))
                                    .clickable(onClick = animateAndDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = Color(0xFFA1A1AA),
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
                            .background(Color(0xFF27272A).copy(alpha = 0.8f))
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
                                            tint = Color(0xFFD4D4D8),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Back to Preview",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFD4D4D8)
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "POSTER GALLERY",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFA1A1AA),
                                            letterSpacing = 0.5.sp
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
                                                tint = Color(0xFFA1A1AA),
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
                                                color = accentColor,
                                                modifier = Modifier.size(32.dp)
                                            )
                                            Text(
                                                text = "Loading Gallery...",
                                                fontSize = 12.sp,
                                                color = Color(0xFFA1A1AA)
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
                                                    .border(
                                                        width = if (isSelected) 1.5.dp else 0.6.dp,
                                                        color = if (isSelected) accentColor else Color(0xFF27272A),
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
                                                            tint = Color.Black,
                                                            modifier = Modifier.size(14.dp)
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
                                        Text(
                                            text = "No posters found in gallery.",
                                            fontSize = 12.sp,
                                            color = Color(0xFFA1A1AA)
                                        )
                                    }
                                }
                            }
                        } else {
                            // Message Preview View (Main)

                            // 1. Header with Char count & Copy Text button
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
                                        color = Color(0xFFA1A1AA),
                                        letterSpacing = 0.5.sp
                                    )
                                    Surface(
                                        color = Color(0xFF27272A),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "${cleanShareText.length} chars",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFFA1A1AA),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                // Copy Text button in header row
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
                                            if (copied) Color(0xFF10B981).copy(alpha = 0.15f)
                                            else accentColor.copy(alpha = 0.12f)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (copied) Color(0xFF10B981).copy(alpha = 0.4f) else accentColor.copy(alpha = 0.35f),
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
                                            tint = if (copied) Color(0xFF10B981) else accentColor,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (copied) "Copied!" else "Copy Text",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (copied) Color(0xFF10B981) else accentColor
                                        )
                                    }
                                }
                            }

                            // 2. Row with Left: Poster with "Change Poster" button, Right: Message preview box
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(previewBoxHeight),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Left Column: Poster with overlaid Change Poster button
                                Box(
                                    modifier = Modifier
                                        .width(previewPosterWidth)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF18181B))
                                        .border(0.6.dp, Color(0xFF27272A), RoundedCornerShape(16.dp))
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
                                    } else {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "No Poster",
                                                color = Color(0xFFA1A1AA),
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
                                            .background(Color.Black.copy(alpha = 0.82f))
                                            .border(
                                                width = 1.dp,
                                                color = accentColor.copy(alpha = 0.5f),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { handleOpenGallery() }
                                            .padding(vertical = 5.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AddPhotoAlternate,
                                                contentDescription = null,
                                                tint = accentColor,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "Change Poster",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = accentColor,
                                                maxLines = 1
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
                                        .background(Color(0xFF18181B))
                                        .border(0.6.dp, Color(0xFF27272A), RoundedCornerShape(16.dp))
                                        .clickable { handleCopy() }
                                        .padding(12.dp)
                                ) {
                                    val previewTextScrollState = rememberScrollState()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(previewTextScrollState)
                                            .remoteStepScroll(previewTextScrollState)
                                    ) {
                                        Text(
                                            text = cleanShareText,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                            color = Color(0xFFE4E4E7)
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
                                color = Color(0xFF10B981).copy(alpha = 0.14f),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    Color(0xFF10B981).copy(alpha = 0.35f)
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
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = statusNotice.orEmpty(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF10B981)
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
                            .background(Color(0xFF27272A).copy(alpha = 0.8f))
                    )

                    // Footer with 2 Action Buttons Side-by-Side in Grid
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF121215))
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
                                    .background(Color(0xFF27272A))
                                    .border(0.6.dp, Color(0xFF3F3F46), RoundedCornerShape(14.dp))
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
                                            color = Color.White,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null,
                                            tint = accentColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "Share Text",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = Color.White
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
                                            color = Color.White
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
                                            color = Color.White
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
