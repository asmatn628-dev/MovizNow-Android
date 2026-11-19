package com.moviznow.app.ui.components.details

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.tvFocusTarget
import coil.compose.AsyncImage
import com.moviznow.app.data.model.TrailerItem
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

fun extractYouTubeVideoId(url: String): String? {
    if (url.isBlank()) return null
    val vMatch = Regex("""[?&]v=([a-zA-Z0-9_-]{11})""").find(url)?.groupValues?.get(1)
    if (!vMatch.isNullOrBlank()) return vMatch

    val shortMatch = Regex("""youtu\.be/([a-zA-Z0-9_-]{11})""").find(url)?.groupValues?.get(1)
    if (!shortMatch.isNullOrBlank()) return shortMatch

    val embedMatch = Regex("""youtube(?:-nocookie)?\.com/embed/([a-zA-Z0-9_-]{11})""").find(url)?.groupValues?.get(1)
    if (!embedMatch.isNullOrBlank()) return embedMatch

    val shortsMatch = Regex("""youtube\.com/shorts/([a-zA-Z0-9_-]{11})""").find(url)?.groupValues?.get(1)
    if (!shortsMatch.isNullOrBlank()) return shortsMatch

    val generic = Regex("""^([a-zA-Z0-9_-]{11})$""").find(url.trim())?.value
    if (!generic.isNullOrBlank()) return generic

    return Regex("""([a-zA-Z0-9_-]{11})""").find(url)?.value
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun formatTrailerTime(seconds: Float): String {
    if (seconds.isNaN() || seconds <= 0f) return "0:00"
    val totalSec = seconds.roundToInt().coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

private class YouTubePlayerBridge(
    private val mainHandler: Handler,
    private val onReadyCallback: () -> Unit,
    private val onStateCallback: (Int) -> Unit,
    private val onProgressCallback: (Float, Float) -> Unit,
    private val onMuteCallback: (Boolean) -> Unit,
    private val onErrorCallback: (Int) -> Unit
) {
    @JavascriptInterface
    fun onPlayerReady() {
        mainHandler.post { onReadyCallback() }
    }

    @JavascriptInterface
    fun onPlayerStateChange(state: Int) {
        mainHandler.post { onStateCallback(state) }
    }

    @JavascriptInterface
    fun onPlayerProgress(currentTime: Float, duration: Float) {
        mainHandler.post { onProgressCallback(currentTime, duration) }
    }

    @JavascriptInterface
    fun onMuteState(isMuted: Boolean) {
        mainHandler.post { onMuteCallback(isMuted) }
    }

    @JavascriptInterface
    fun onPlayerError(code: Int) {
        mainHandler.post { onErrorCallback(code) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerVideoPopupModal(
    isOpen: Boolean,
    trailerUrl: String,
    sampleUrl: String? = null,
    title: String = "",
    trailers: List<TrailerItem> = emptyList(),
    onSelectTrailer: ((TrailerItem) -> Unit)? = null,
    onClose: () -> Unit,
    onOpenYouTube: () -> Unit,
    modifier: Modifier = Modifier
) {
    var cachedTrailerUrl by remember { mutableStateOf(trailerUrl) }
    var cachedTitle by remember { mutableStateOf(title) }
    var cachedTrailers by remember { mutableStateOf(trailers) }
    if (isOpen && trailerUrl.isNotBlank()) {
        cachedTrailerUrl = trailerUrl
        cachedTitle = title
        cachedTrailers = trailers
    }
    val activeUrl = if (trailerUrl.isNotBlank()) trailerUrl else cachedTrailerUrl
    val activeTitle = if (title.isNotBlank()) title else cachedTitle
    val activeTrailers = if (trailers.isNotEmpty()) trailers else cachedTrailers

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val videoId = remember(activeUrl) { extractYouTubeVideoId(activeUrl) }

    var isFullscreen by remember { mutableStateOf(false) }
    var isLandscapeLocked by remember { mutableStateOf(false) }
    var isLoading by remember(activeUrl) { mutableStateOf(true) }
    var isBotBlocked by remember(activeUrl) { mutableStateOf(false) }
    var isPlaying by remember(activeUrl) { mutableStateOf(true) }
    var isMuted by remember(activeUrl) { mutableStateOf(false) }
    var currentTimeSec by remember(activeUrl) { mutableFloatStateOf(0f) }
    var durationSec by remember(activeUrl) { mutableFloatStateOf(0f) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var seekSliderValue by remember(activeUrl) { mutableFloatStateOf(0f) }
    var playerState by remember(activeUrl) { mutableIntStateOf(-1) } // 1 = playing, 2 = paused, 0 = ended, 3 = buffering
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun sendPlayerCommand(jsCommand: String) {
        webViewInstance?.evaluateJavascript(jsCommand, null)
    }

    fun toggleOrientation(landscape: Boolean) {
        isLandscapeLocked = landscape
        isFullscreen = landscape
        try {
            activity?.requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        } catch (_: Exception) {}
    }

    LaunchedEffect(isOpen) {
        if (!isOpen && isLandscapeLocked) {
            toggleOrientation(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } catch (_: Exception) {}
        }
    }

    AnimatedModalDialog(
        visible = isOpen,
        onDismissRequest = {
            if (isFullscreen || isLandscapeLocked) {
                toggleOrientation(false)
            } else {
                onClose()
            }
        },
        style = ModalAnimationStyle.FULLSCREEN,
        backdropColor = Color.Black.copy(alpha = if (isFullscreen) 1f else 0.94f),
        dismissOnBackdropClick = !isFullscreen,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isFullscreen && customFullscreenView == null,
            dismissOnClickOutside = !isFullscreen
        )
    ) { animateAndDismiss ->
        BackHandler(enabled = isFullscreen || customFullscreenView != null) {
            if (customFullscreenView != null) {
                customViewCallback?.onCustomViewHidden()
                customFullscreenView = null
            } else if (isFullscreen || isLandscapeLocked) {
                toggleOrientation(false)
            }
        }

        val closeBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { closeBtnRequester.requestFocus() } catch (_: Exception) {}
        }

        Box(
            modifier = modifier
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (isFullscreen) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier
                                .fillMaxWidth(0.96f)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFF18181F), Color(0xFF101014))
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                        }
                    )
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(if (isFullscreen) 8.dp else 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                // Top Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFFF0000).copy(alpha = 0.16f))
                                .border(1.dp, Color(0xFFFF0000).copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SmartDisplay,
                                contentDescription = null,
                                tint = Color(0xFFFF0000),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (activeTitle.isNotBlank()) activeTitle else "Official Trailer",
                                color = Color.White,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = when (playerState) {
                                        1 -> "Now Playing • HD"
                                        3 -> "Buffering Stream…"
                                        2 -> "Paused"
                                        0 -> "Ended"
                                        else -> "Enhanced YouTube Player"
                                    },
                                    color = Color(0xFF34D399),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Top Right Actions: [Rotate Landscape], [Fullscreen], [Open YouTube App], [Close]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Rotate / Landscape Toggle
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .tvFocusTarget(
                                    label = "Rotate Landscape",
                                    category = "PLAYER",
                                    actionHint = "OK • Rotate",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.08f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isLandscapeLocked) Color(0xFF10B981).copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .border(
                                    1.dp,
                                    if (isLandscapeLocked) Color(0xFF10B981).copy(alpha = 0.5f)
                                    else Color.White.copy(alpha = 0.16f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { toggleOrientation(!isLandscapeLocked) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ScreenRotation,
                                contentDescription = "Rotate Landscape",
                                tint = if (isLandscapeLocked) Color(0xFF34D399) else Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // Open in YouTube App button
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .tvFocusTarget(
                                    label = "Watch on YouTube App",
                                    category = "PLAYER",
                                    actionHint = "OK • Open YouTube",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.08f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFFF0000).copy(alpha = 0.15f))
                                .border(1.dp, Color(0xFFFF0000).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .clickable { onOpenYouTube() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SmartDisplay,
                                contentDescription = "Watch on YouTube App",
                                tint = Color(0xFFFF4444),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Close Button
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .focusRequester(closeBtnRequester)
                                .tvFocusTarget(
                                    label = "Close Trailer",
                                    category = "DIALOG",
                                    actionHint = "OK • Close",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.08f
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                                .clickable {
                                    if (isLandscapeLocked) toggleOrientation(false)
                                    animateAndDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Multi-Trailer Selector Strip (when multiple trailers exist)
                if (activeTrailers.size > 1 && !isFullscreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activeTrailers.forEachIndexed { idx, item ->
                            val isSelected = item.url == activeUrl
                            val itemTitle = item.title.ifBlank { "Trailer ${idx + 1}" }
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(
                                        label = itemTitle,
                                        category = "TRAILER",
                                        actionHint = "OK • Select",
                                        shape = RoundedCornerShape(50),
                                        scaleOnFocus = 1.06f
                                    )
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isSelected) Color(0xFF10B981)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) Color(0xFF34D399)
                                        else Color.White.copy(alpha = 0.15f),
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { onSelectTrailer?.invoke(item) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = itemTitle,
                                    color = if (isSelected) Color.Black else Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Video Player Container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isFullscreen) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.aspectRatio(16f / 9f)
                            }
                        )
                        .clip(RoundedCornerShape(if (isFullscreen) 10.dp else 16.dp))
                        .background(Color.Black)
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.12f),
                            RoundedCornerShape(if (isFullscreen) 10.dp else 16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!videoId.isNullOrBlank()) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setBackgroundColor(android.graphics.Color.BLACK)
                                    setLayerType(View.LAYER_TYPE_HARDWARE, null)

                                    // Accept cookies and third-party cookies for YouTube embed session
                                    android.webkit.CookieManager.getInstance().let { cm ->
                                        cm.setAcceptCookie(true)
                                        cm.setAcceptThirdPartyCookies(this, true)
                                    }

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        loadsImagesAutomatically = true
                                        mediaPlaybackRequiresUserGesture = false
                                        loadWithOverviewMode = true
                                        useWideViewPort = true
                                        builtInZoomControls = false
                                        displayZoomControls = false
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                        // Clean '; wv' and 'Version/4.0 ' so YouTube detects a genuine mobile browser
                                        val defaultUa = userAgentString
                                        userAgentString = defaultUa.replace("; wv", "").replace("Version/4.0 ", "")
                                    }

                                    addJavascriptInterface(
                                        YouTubePlayerBridge(
                                            mainHandler = mainHandler,
                                            onReadyCallback = {
                                                isLoading = false
                                                isPlaying = true
                                            },
                                            onStateCallback = { state ->
                                                playerState = state
                                                when (state) {
                                                    1 -> {
                                                        isLoading = false
                                                        isPlaying = true
                                                    }
                                                    2 -> {
                                                        isPlaying = false
                                                    }
                                                    0 -> {
                                                        isPlaying = false
                                                    }
                                                    3 -> {
                                                        // Buffering
                                                    }
                                                }
                                            },
                                            onProgressCallback = { cur, dur ->
                                                currentTimeSec = cur
                                                if (dur > 0f) durationSec = dur
                                                if (!isUserSeeking && dur > 0f) {
                                                    seekSliderValue = (cur / dur).coerceIn(0f, 1f)
                                                }
                                                if (cur > 0.1f) {
                                                    isLoading = false
                                                }
                                            },
                                            onMuteCallback = { muted ->
                                                isMuted = muted
                                            },
                                            onErrorCallback = { errorCode ->
                                                // Error 152 / 150 / 101 / 100 / 5 = Video unavailable or restricted embedding
                                                if (errorCode == 152 || errorCode == 150 || errorCode == 101 || errorCode == 100 || errorCode == 5 || errorCode == 2) {
                                                    isBotBlocked = true
                                                    isLoading = false
                                                }
                                            }
                                        ),
                                        "AndroidTrailerBridge"
                                    )

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onShowCustomView(
                                            view: View?,
                                            callback: CustomViewCallback?
                                        ) {
                                            if (view != null) {
                                                customFullscreenView = view
                                                customViewCallback = callback
                                                toggleOrientation(true)
                                            } else {
                                                super.onShowCustomView(view, callback)
                                            }
                                        }

                                        override fun onHideCustomView() {
                                            customFullscreenView = null
                                            customViewCallback?.onCustomViewHidden()
                                            customViewCallback = null
                                            toggleOrientation(false)
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                            super.onPageStarted(view, url, favicon)
                                            val lUrl = url.orEmpty().lowercase()
                                            if (lUrl.contains("/sorry/") ||
                                                lUrl.contains("recaptcha") ||
                                                lUrl.contains("consent.youtube.com") ||
                                                lUrl.contains("accounts.google.com")
                                            ) {
                                                mainHandler.post {
                                                    isBotBlocked = true
                                                    isLoading = false
                                                }
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            mainHandler.postDelayed({
                                                isLoading = false
                                            }, 700L)
                                        }

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val reqUrl = request?.url?.toString().orEmpty().lowercase()
                                            if (reqUrl.contains("/sorry/") ||
                                                reqUrl.contains("recaptcha") ||
                                                reqUrl.contains("consent.youtube.com") ||
                                                reqUrl.contains("accounts.google.com")
                                            ) {
                                                mainHandler.post {
                                                    isBotBlocked = true
                                                    isLoading = false
                                                }
                                                return true
                                            }
                                            if (reqUrl.contains("youtube.com/embed") ||
                                                reqUrl.startsWith("https://www.youtube.com")
                                            ) {
                                                return false
                                            }
                                            return true
                                        }
                                    }

                                    webViewInstance = this
                                }
                            },
                            update = { webView ->
                                val currentTag = webView.tag as? String
                                if (currentTag != videoId) {
                                    webView.tag = videoId
                                    isBotBlocked = false
                                    val embedHtml = buildEnhancedYouTubeHtml(videoId)
                                    webView.loadDataWithBaseURL(
                                        "https://www.youtube.com",
                                        embedHtml,
                                        "text/html",
                                        "UTF-8",
                                        null
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Native WebView Fullscreen CustomView container if triggered from inside YouTube controls
                        if (customFullscreenView != null) {
                            AndroidView(
                                factory = { ctx ->
                                    FrameLayout(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        setBackgroundColor(android.graphics.Color.BLACK)
                                    }
                                },
                                update = { container ->
                                    container.removeAllViews()
                                    customFullscreenView?.let { view ->
                                        (view.parent as? ViewGroup)?.removeView(view)
                                        container.addView(
                                            view,
                                            FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Pre-playback Thumbnail + Loading Overlay
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isLoading,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.6f))
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = Color(0xFF10B981),
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Text(
                                        text = "Starting HD Trailer…",
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Bot verification / Restricted embed fallback overlay
                        if (isBotBlocked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF0F0F14))
                                    .padding(18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFF0000).copy(alpha = 0.16f))
                                            .border(1.5.dp, Color(0xFFFF0000).copy(alpha = 0.5f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SmartDisplay,
                                            contentDescription = null,
                                            tint = Color(0xFFFF3333),
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }

                                    Text(
                                        text = "YouTube Player Verification",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Text(
                                        text = "Google requests direct verification on this network. You can play this official trailer immediately in the YouTube App with no robot checks or sign-in prompts.",
                                        color = Color.White.copy(alpha = 0.75f),
                                        fontSize = 12.sp,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        lineHeight = 17.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))

                                    Button(
                                        onClick = { onOpenYouTube() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFFFF0000),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Watch in YouTube App (Instant)",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }

                        DisposableEffect(videoId) {
                            onDispose {
                                try {
                                    webViewInstance?.loadUrl("about:blank")
                                } catch (_: Exception) {}
                            }
                        }
                    } else if (activeUrl.isNotBlank()) {
                        // Direct MP4 / WebM HTML5 Video Fallback
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    setBackgroundColor(android.graphics.Color.BLACK)
                                    settings.javaScriptEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    val html = """
                                        <!DOCTYPE html>
                                        <html>
                                        <head>
                                            <meta name="viewport" content="width=device-width, initial-scale=1.0">
                                            <style>
                                                html, body { margin:0; padding:0; width:100%; height:100%; background:#000; display:flex; align-items:center; justify-content:center; }
                                                video { width:100%; height:100%; object-fit:contain; }
                                            </style>
                                        </head>
                                        <body>
                                            <video src="$activeUrl" controls autoplay playsinline></video>
                                        </body>
                                        </html>
                                    """.trimIndent()
                                    loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Fallback when video ID could not be parsed
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "Trailer available on YouTube",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = onOpenYouTube,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF0000),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Open on YouTube", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Enhanced Interactive Player Controls Bar (for YouTube videos)
                if (!videoId.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))

                    // Progress / Seek Bar Row
                    if (durationSec > 0f) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = formatTrailerTime(currentTimeSec),
                                color = Color(0xFFD4D4D8),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Slider(
                                value = seekSliderValue,
                                onValueChange = { newVal ->
                                    isUserSeeking = true
                                    seekSliderValue = newVal
                                },
                                onValueChangeFinished = {
                                    val targetSec = (seekSliderValue * durationSec).coerceAtLeast(0f)
                                    currentTimeSec = targetSec
                                    sendPlayerCommand("window.seekToSeconds($targetSec);")
                                    isUserSeeking = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFF10B981),
                                    activeTrackColor = Color(0xFF10B981),
                                    inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(22.dp)
                            )
                            Text(
                                text = formatTrailerTime(durationSec),
                                color = Color(0xFFA1A1AA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Transport Controls Row: Play/Pause, -10s, +10s, Mute, Replay, Fullscreen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Play / Pause Button
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .tvFocusTarget(
                                        label = if (isPlaying) "Pause Trailer" else "Play Trailer",
                                        category = "PLAYER",
                                        actionHint = "OK • Toggle",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.06f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF10B981))
                                    .clickable {
                                        if (isPlaying) {
                                            isPlaying = false
                                            sendPlayerCommand("window.pauseTrailer();")
                                        } else {
                                            isPlaying = true
                                            sendPlayerCommand("window.playTrailer();")
                                        }
                                    }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = Color.Black,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isPlaying) "Pause" else "Play",
                                        color = Color.Black,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }

                            // Rewind 10s
                            ControlIconPill(
                                icon = Icons.Default.FastRewind,
                                label = "10s",
                                onClick = {
                                    sendPlayerCommand("window.seekRelative(-10);")
                                }
                            )

                            // Forward 10s
                            ControlIconPill(
                                icon = Icons.Default.FastForward,
                                label = "10s",
                                onClick = {
                                    sendPlayerCommand("window.seekRelative(10);")
                                }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Mute / Unmute
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(
                                        label = if (isMuted) "Unmute Trailer" else "Mute Trailer",
                                        category = "PLAYER",
                                        actionHint = "OK • Toggle",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isMuted) Color(0xFFEF4444).copy(alpha = 0.2f)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isMuted) Color(0xFFEF4444).copy(alpha = 0.45f)
                                        else Color.White.copy(alpha = 0.15f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        val nextMute = !isMuted
                                        isMuted = nextMute
                                        sendPlayerCommand("window.setMute($nextMute);")
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = if (isMuted) Color(0xFFF87171) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Replay
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(
                                        label = "Replay Trailer",
                                        category = "PLAYER",
                                        actionHint = "OK • Replay",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        isPlaying = true
                                        sendPlayerCommand("window.restartTrailer();")
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Replay,
                                    contentDescription = "Replay Trailer",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Fullscreen / Cinema Toggle
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(
                                        label = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
                                        category = "PLAYER",
                                        actionHint = "OK • Fullscreen",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isFullscreen) Color(0xFF10B981).copy(alpha = 0.22f)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isFullscreen) Color(0xFF10B981).copy(alpha = 0.45f)
                                        else Color.White.copy(alpha = 0.15f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        isFullscreen = !isFullscreen
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                    contentDescription = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
                                    tint = if (isFullscreen) Color(0xFF34D399) else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .tvFocusTarget(
                label = "Seek $label",
                category = "PLAYER",
                actionHint = "OK • Seek",
                shape = RoundedCornerShape(10.dp),
                scaleOnFocus = 1.06f
            )
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun buildEnhancedYouTubeHtml(videoId: String): String {
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>
                * { box-sizing: border-box; margin: 0; padding: 0; }
                html, body {
                    width: 100%;
                    height: 100%;
                    background-color: #000000;
                    overflow: hidden;
                }
                #player-wrapper {
                    position: relative;
                    width: 100%;
                    height: 100%;
                    background-color: #000000;
                }
                iframe, #yt-player {
                    position: absolute;
                    top: 0;
                    left: 0;
                    width: 100%;
                    height: 100%;
                    border: 0;
                }
            </style>
        </head>
        <body>
            <div id="player-wrapper">
                <iframe
                    id="yt-player"
                    src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&controls=1&rel=0&modestbranding=1&enablejsapi=1&origin=https://www.youtube.com"
                    referrerpolicy="strict-origin-when-cross-origin"
                    allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
                    allowfullscreen>
                </iframe>
            </div>
            <script>
                var iframe = document.getElementById('yt-player');
                var currentTime = 0;
                var duration = 0;
                var isMuted = false;

                function sendCmd(func, args) {
                    if (!iframe || !iframe.contentWindow) return;
                    iframe.contentWindow.postMessage(JSON.stringify({
                        event: 'command',
                        func: func,
                        args: args || []
                    }), '*');
                }

                iframe.addEventListener('load', function() {
                    if (window.AndroidTrailerBridge) {
                        window.AndroidTrailerBridge.onPlayerReady();
                    }
                    try {
                        iframe.contentWindow.postMessage(JSON.stringify({
                            event: 'listening',
                            id: 1,
                            channel: 'widget'
                        }), '*');
                    } catch (e) {}
                });

                window.addEventListener('message', function(event) {
                    try {
                        var data = JSON.parse(event.data);
                        if (!data) return;
                        if (data.event === 'onReady') {
                            if (window.AndroidTrailerBridge) {
                                window.AndroidTrailerBridge.onPlayerReady();
                            }
                        } else if (data.event === 'onError' && typeof data.info === 'number') {
                            if (window.AndroidTrailerBridge) {
                                window.AndroidTrailerBridge.onPlayerError(data.info);
                            }
                        } else if (data.event === 'onStateChange' && typeof data.info === 'number') {
                            if (window.AndroidTrailerBridge) {
                                window.AndroidTrailerBridge.onPlayerStateChange(data.info);
                            }
                        } else if (data.event === 'infoDelivery' && data.info) {
                            if (typeof data.info.currentTime === 'number') {
                                currentTime = data.info.currentTime;
                            }
                            if (typeof data.info.duration === 'number' && data.info.duration > 0) {
                                duration = data.info.duration;
                            }
                            if (typeof data.info.muted === 'boolean') {
                                isMuted = data.info.muted;
                                if (window.AndroidTrailerBridge) {
                                    window.AndroidTrailerBridge.onMuteState(isMuted);
                                }
                            }
                            if (typeof data.info.playerState === 'number') {
                                if (window.AndroidTrailerBridge) {
                                    window.AndroidTrailerBridge.onPlayerStateChange(data.info.playerState);
                                }
                            }
                            if (window.AndroidTrailerBridge && (currentTime > 0 || duration > 0)) {
                                window.AndroidTrailerBridge.onPlayerProgress(currentTime, duration);
                            }
                        }
                    } catch (e) {}
                });

                window.playTrailer = function() {
                    sendCmd('playVideo', []);
                };
                window.pauseTrailer = function() {
                    sendCmd('pauseVideo', []);
                };
                window.restartTrailer = function() {
                    sendCmd('seekTo', [0, true]);
                    sendCmd('playVideo', []);
                };
                window.seekToSeconds = function(sec) {
                    currentTime = sec;
                    sendCmd('seekTo', [sec, true]);
                };
                window.seekRelative = function(delta) {
                    var target = Math.max(0, currentTime + delta);
                    if (duration > 0) target = Math.min(duration, target);
                    currentTime = target;
                    sendCmd('seekTo', [target, true]);
                    if (window.AndroidTrailerBridge) {
                        window.AndroidTrailerBridge.onPlayerProgress(currentTime, duration);
                    }
                };
                window.setMute = function(mute) {
                    isMuted = mute;
                    if (mute) {
                        sendCmd('mute', []);
                    } else {
                        sendCmd('unMute', []);
                    }
                };
            </script>
        </body>
        </html>
    """.trimIndent()
}
