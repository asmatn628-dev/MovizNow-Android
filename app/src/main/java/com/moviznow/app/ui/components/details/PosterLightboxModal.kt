package com.moviznow.app.ui.components.details

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.download.DownloadStatus
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.optimizeImageUrlForHd
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.FilterQuality
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PosterLightboxModal(
    visible: Boolean = true,
    images: List<String>,
    initialIndex: Int = 0,
    title: String,
    contentId: String = "",
    posterUrl: String = "",
    onDismiss: () -> Unit
) {
    var cachedImages by remember { mutableStateOf(images) }
    if (images.isNotEmpty()) {
        cachedImages = images
    }
    val displayImages = cachedImages
    if (displayImages.isEmpty()) return

    val context = LocalContext.current
    val safeInitial = initialIndex.coerceIn(0, (displayImages.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { displayImages.size }
    )
    val thumbListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var justDownloadedPage by remember { mutableStateOf<Int?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(candidate: Offset, scale: Float): Offset {
        if (scale <= 1.02f || stageSize.width <= 0 || stageSize.height <= 0) return Offset.Zero
        val maxX = ((stageSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((stageSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY)
        )
    }

    LaunchedEffect(visible, safeInitial) {
        if (visible) {
            zoomScale = 1f
            panOffset = Offset.Zero
            if (pagerState.currentPage != safeInitial) {
                pagerState.scrollToPage(safeInitial)
            }
        }
    }

    LaunchedEffect(justDownloadedPage) {
        if (justDownloadedPage != null) {
            delay(2000L)
            justDownloadedPage = null
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        panOffset = Offset.Zero
        thumbListState.animateScrollToItem(pagerState.currentPage)
    }

    val navInsets = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val safeBottomPadding = if (navInsets > 24.dp) navInsets else 48.dp

    AnimatedModalDialog(
        visible = visible && images.isNotEmpty(),
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.FULLSCREEN,
        backdropColor = Color(0xFF09090B),
        dismissOnBackdropClick = false,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) { animateAndDismiss ->
        val closeBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { closeBtnRequester.requestFocus() } catch (_: Exception) {}
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF09090B))
                .statusBarsPadding(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Image ${pagerState.currentPage + 1} of ${displayImages.size} • Swipe to browse",
                        color = Color(0xFFA1A1AA),
                        fontSize = 12.sp
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val currentPageIndex = pagerState.currentPage
                    val currentImageUrl = displayImages.getOrNull(currentPageIndex).orEmpty()
                    val isDownloadedRecently = justDownloadedPage == currentPageIndex

                    if (currentImageUrl.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val isPosterImage = if (posterUrl.isNotBlank()) {
                                    currentImageUrl == posterUrl || currentPageIndex == 0
                                } else {
                                    currentPageIndex == 0
                                }
                                val task = InAppDownloadManager.getInstance(context).enqueueImageDownload(
                                    imageUrl = currentImageUrl,
                                    title = title,
                                    isPoster = isPosterImage,
                                    imageIndex = if (isPosterImage) 0 else currentPageIndex,
                                    contentId = contentId
                                )
                                justDownloadedPage = currentPageIndex
                                val msg = if (task.status == DownloadStatus.COMPLETED) {
                                    "Already saved: ${task.fileName}"
                                } else {
                                    "Downloading: ${task.fileName}"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .tvFocusTarget(
                                    label = "Download Image",
                                    category = "GALLERY",
                                    actionHint = "OK • Download",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.08f
                                )
                                .background(
                                    if (isDownloadedRecently) Color(0xFF10B981) else Color(0xFF27272A),
                                    CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = if (isDownloadedRecently) Icons.Default.Check else Icons.Default.Download,
                                contentDescription = "Download Image",
                                tint = Color.White
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(Color(0xFF27272A), RoundedCornerShape(20.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val next = (zoomScale - 0.5f).coerceIn(1f, 4f)
                                zoomScale = next
                                panOffset = clampOffset(panOffset, next)
                            },
                            enabled = zoomScale > 1.01f,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomOut,
                                contentDescription = "Zoom Out",
                                tint = if (zoomScale > 1.01f) Color.White else Color(0xFF71717A),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "${(zoomScale * 10f).roundToInt() / 10f}x".replace(".0x", "x"),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                }
                                .padding(horizontal = 4.dp)
                        )
                        IconButton(
                            onClick = {
                                val next = (zoomScale + 0.5f).coerceIn(1f, 4f)
                                zoomScale = next
                                panOffset = clampOffset(panOffset, next)
                            },
                            enabled = zoomScale < 3.99f,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomIn,
                                contentDescription = "Zoom In",
                                tint = if (zoomScale < 3.99f) Color.White else Color(0xFF71717A),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = animateAndDismiss,
                        modifier = Modifier
                            .size(40.dp)
                            .focusRequester(closeBtnRequester)
                            .tvFocusTarget(
                                label = "Close Gallery",
                                category = "DIALOG",
                                actionHint = "OK • Close",
                                shape = CircleShape,
                                scaleOnFocus = 1.08f
                            )
                            .background(Color(0xFF27272A), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Gallery",
                            tint = Color.White
                        )
                    }
                }
            }

            // Full-Screen Horizontal Pager for Zoomable Images
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = zoomScale <= 1.02f,
                    modifier = Modifier.fillMaxSize(),
                    pageSpacing = 12.dp
                ) { page ->
                    val isCurrentPage = page == pagerState.currentPage
                    val activeScale = if (isCurrentPage) zoomScale else 1f
                    val activeOffset = if (isCurrentPage) panOffset else Offset.Zero
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .onSizeChanged { if (isCurrentPage) stageSize = it }
                            .pointerInput(isCurrentPage) {
                                if (!isCurrentPage) return@pointerInput
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (zoomScale > 1.05f) {
                                            zoomScale = 1f
                                            panOffset = Offset.Zero
                                        } else {
                                            zoomScale = 2.5f
                                            panOffset = Offset.Zero
                                        }
                                    }
                                )
                            }
                            .pointerInput(isCurrentPage) {
                                if (!isCurrentPage) return@pointerInput
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pointerCount = event.changes.count { it.pressed }
                                        if (pointerCount >= 2) {
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                            zoomScale = nextScale
                                            panOffset = clampOffset(panOffset + panChange, nextScale)
                                            event.changes.forEach { it.consume() }
                                        } else if (zoomScale > 1.02f) {
                                            val panChange = event.calculatePan()
                                            if (abs(panChange.x) > 0.1f || abs(panChange.y) > 0.1f) {
                                                panOffset = clampOffset(panOffset + panChange, zoomScale)
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val rawPageUrl = displayImages[page]
                        val fullHdRequest = remember(rawPageUrl) {
                            val hdUrl = optimizeImageUrlForHd(rawPageUrl, 1600)
                            ImageRequest.Builder(context.applicationContext)
                                .data(hdUrl)
                                .size(2048, 2048)
                                .scale(Scale.FIT)
                                .precision(Precision.AUTOMATIC)
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .allowHardware(true)
                                .allowRgb565(false)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = fullHdRequest,
                            contentDescription = "$title gallery image ${page + 1}",
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = activeScale
                                    scaleY = activeScale
                                    translationX = activeOffset.x
                                    translationY = activeOffset.y
                                },
                            contentScale = ContentScale.Fit
                        )
                    }
                }

                // Prev / Next Arrow Buttons
                if (displayImages.size > 1) {
                    if (pagerState.currentPage > 0) {
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 12.dp)
                                .size(42.dp)
                                .tvFocusTarget(
                                    label = "Previous Image",
                                    category = "GALLERY",
                                    actionHint = "OK • Prev",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.08f
                                )
                                .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                                .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous Image",
                                tint = Color.White
                            )
                        }
                    }

                    if (pagerState.currentPage < displayImages.size - 1) {
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 12.dp)
                                .size(42.dp)
                                .tvFocusTarget(
                                    label = "Next Image",
                                    category = "GALLERY",
                                    actionHint = "OK • Next",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.08f
                                )
                                .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                                .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next Image",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp
            val effectiveBottomPadding = if (isLandscape) navInsets.coerceAtLeast(8.dp) else safeBottomPadding
            val thumbWidth = if (isLandscape) 42.dp else 54.dp
            val thumbHeight = if (isLandscape) 58.dp else 76.dp

            // Bottom Thumbnail Filmstrip (fully visible above system navigation bar)
            if (displayImages.size > 1) {
                Surface(
                    color = Color(0xFF0F0F14),
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = effectiveBottomPadding)
                    ) {
                        LazyRow(
                            state = thumbListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = if (isLandscape) 6.dp else 10.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            itemsIndexed(displayImages) { index, imgUrl ->
                                val isSelected = index == pagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .size(width = thumbWidth, height = thumbHeight)
                                        .tvFocusTarget(
                                            label = "Thumbnail ${index + 1}",
                                            category = "GALLERY",
                                            actionHint = "OK • View",
                                            shape = RoundedCornerShape(8.dp),
                                            scaleOnFocus = 1.08f
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) Color(0xFF10B981) else Color(0xFF3F3F46),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(index)
                                            }
                                        }
                                ) {
                                    val thumbRequest = remember(imgUrl) {
                                        val hdThumbUrl = optimizeImageUrlForHd(imgUrl, 500)
                                        ImageRequest.Builder(context.applicationContext)
                                            .data(hdThumbUrl)
                                            .size(240, 360)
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
                                        model = thumbRequest,
                                        contentDescription = "Thumbnail ${index + 1}",
                                        filterQuality = FilterQuality.High,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                        alpha = if (isSelected) 1f else 0.55f
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(effectiveBottomPadding + if (isLandscape) 4.dp else 16.dp))
            }
        }
    }
}

