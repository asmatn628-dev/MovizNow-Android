package com.moviznow.app.ui.components.details

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import coil.compose.AsyncImage
import com.moviznow.app.data.model.TrailerItem
import com.moviznow.app.data.util.ResolvedTrailerStream
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.tvFocusTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

enum class TrailerBackendEngine(
    val pillLabel: String,
    val subtitle: String
) {
    VERIFIED_EMBED("Server 1: YouTube HD", "Server 1 • YouTube HD Player")
}

fun extractYouTubeVideoId(url: String): String? {
    if (url.isBlank()) return null
    val trimmed = url.trim()

    val vMatch = Regex("""[?&]v=([a-zA-Z0-9_-]{11})""").find(trimmed)?.groupValues?.get(1)
    if (!vMatch.isNullOrBlank()) return vMatch

    val shortMatch = Regex("""youtu\.be/([a-zA-Z0-9_-]{11})""").find(trimmed)?.groupValues?.get(1)
    if (!shortMatch.isNullOrBlank()) return shortMatch

    val embedMatch = Regex("""youtube(?:-nocookie)?\.com/embed/([a-zA-Z0-9_-]{11})""").find(trimmed)?.groupValues?.get(1)
    if (!embedMatch.isNullOrBlank()) return embedMatch

    val shortsMatch = Regex("""youtube\.com/(?:shorts|live|v)/([a-zA-Z0-9_-]{11})""").find(trimmed)?.groupValues?.get(1)
    if (!shortsMatch.isNullOrBlank()) return shortsMatch

    val generic = Regex("""^([a-zA-Z0-9_-]{11})$""").find(trimmed)?.value
    if (!generic.isNullOrBlank()) return generic

    return null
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
    private val onErrorCallback: (Int) -> Unit,
    private val onHtmlFullscreenCallback: (Boolean) -> Unit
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

    @JavascriptInterface
    fun onHtmlFullscreenChange(isFullscreen: Boolean) {
        mainHandler.post { onHtmlFullscreenCallback(isFullscreen) }
    }
}

@OptIn(UnstableApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerVideoPopupModal(
    isOpen: Boolean,
    trailerUrl: String,
    sampleUrl: String? = null,
    title: String = "",
    imdbId: String = "",
    movieYear: Int = 0,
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
    val selectedEngine = TrailerBackendEngine.VERIFIED_EMBED

    var isFullscreen by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var currentTimeSec by remember { mutableFloatStateOf(0f) }
    var durationSec by remember { mutableFloatStateOf(0f) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var seekSliderValue by remember { mutableFloatStateOf(0f) }
    var playerState by remember { mutableIntStateOf(-1) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    LaunchedEffect(activeUrl) {
        isLoading = true
        isPlaying = true
        currentTimeSec = 0f
        durationSec = 0f
        seekSliderValue = 0f
        playerState = -1
    }

    // Never keep the loading scrim stuck over the WebView embed for >1.8s
    LaunchedEffect(isOpen, activeUrl, videoId) {
        if (!isOpen || videoId.isNullOrBlank()) return@LaunchedEffect
        delay(1800L)
        isLoading = false
    }

    // Fallback ExoPlayer strictly for direct non-YouTube video URLs
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!videoId.isNullOrBlank()) return
                when (playbackState) {
                    Player.STATE_READY -> {
                        isLoading = false
                        val durMs = exoPlayer.duration
                        if (durMs > 0 && durMs != C.TIME_UNSET) {
                            durationSec = durMs / 1000f
                        }
                        playerState = if (exoPlayer.isPlaying) 1 else 2
                    }
                    Player.STATE_BUFFERING -> playerState = 3
                    Player.STATE_ENDED -> {
                        isPlaying = false
                        playerState = 0
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (!videoId.isNullOrBlank()) return
                isPlaying = playing
                if (playing) {
                    isLoading = false
                    playerState = 1
                } else if (exoPlayer.playbackState == Player.STATE_READY) {
                    playerState = 2
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    LaunchedEffect(isOpen, videoId, isPlaying) {
        if (!isOpen || !videoId.isNullOrBlank()) {
            exoPlayer.pause()
            return@LaunchedEffect
        }
        while (isActive) {
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val durMs = exoPlayer.duration
            currentTimeSec = posMs / 1000f
            if (durMs > 0 && durMs != C.TIME_UNSET) {
                durationSec = durMs / 1000f
                if (!isUserSeeking && durationSec > 0f) {
                    seekSliderValue = (currentTimeSec / durationSec).coerceIn(0f, 1f)
                }
            }
            if (posMs > 100L) isLoading = false
            delay(250L)
        }
    }

    fun sendPlayerCommand(jsCommand: String) {
        webViewInstance?.evaluateJavascript(jsCommand, null)
    }

    fun setUnifiedFullscreen(enter: Boolean) {
        isFullscreen = enter
        try {
            activity?.requestedOrientation = if (enter) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        } catch (_: Exception) {}

        if (!enter) {
            if (customFullscreenView != null) {
                runCatching { customViewCallback?.onCustomViewHidden() }
                customFullscreenView = null
                customViewCallback = null
            }
            webViewInstance?.evaluateJavascript(
                "(function(){try{if(document.fullscreenElement||document.webkitFullscreenElement){(document.exitFullscreen||document.webkitExitFullscreen).call(document);}}catch(e){}})();",
                null
            )
        }
    }

    LaunchedEffect(isOpen) {
        if (!isOpen && isFullscreen) {
            setUnifiedFullscreen(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { exoPlayer.release() }
            if (activity?.isChangingConfigurations != true) {
                runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            }
        }
    }

    AnimatedModalDialog(
        visible = isOpen,
        onDismissRequest = {
            if (isFullscreen || customFullscreenView != null) {
                setUnifiedFullscreen(false)
            } else {
                onClose()
            }
        },
        style = ModalAnimationStyle.FULLSCREEN,
        backdropColor = Color.Black.copy(alpha = if (isFullscreen) 1f else 0.94f),
        dismissOnBackdropClick = !isFullscreen,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !isFullscreen && customFullscreenView == null,
            dismissOnClickOutside = !isFullscreen
        )
    ) { animateAndDismiss ->
        val dialogView = LocalView.current
        val dialogWindow = remember(dialogView) {
            (dialogView.parent as? DialogWindowProvider)?.window
        }
        val activityWindow = remember(activity) { activity?.window }

        // Synchronize genuine edge-to-edge immersive system bars when unified fullscreen toggles
        DisposableEffect(dialogWindow, activityWindow, isFullscreen) {
            val windows = listOfNotNull(dialogWindow, activityWindow).distinct()
            windows.forEach { win ->
                runCatching {
                    WindowCompat.setDecorFitsSystemWindows(win, false)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val lp = win.attributes
                        lp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        win.attributes = lp
                    }
                    val controller = WindowInsetsControllerCompat(win, win.decorView)
                    if (isFullscreen) {
                        controller.systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }
            onDispose {
                windows.forEach { win ->
                    runCatching {
                        WindowInsetsControllerCompat(win, win.decorView)
                            .show(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }
        }

        BackHandler(enabled = isFullscreen || customFullscreenView != null) {
            setUnifiedFullscreen(false)
        }

        val closeBtnRequester = remember { FocusRequester() }
        val exitFullscreenRequester = remember { FocusRequester() }

        LaunchedEffect(isFullscreen) {
            delay(80)
            if (isFullscreen) {
                runCatching { exitFullscreenRequester.requestFocus() }
            } else {
                runCatching { closeBtnRequester.requestFocus() }
            }
        }

        val configuration = LocalConfiguration.current
        val isDeviceLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val headerBtnSize: Dp = if (isDeviceLandscape) {
            (screenHeightDp * 0.088f).coerceIn(32f, 36f).dp
        } else 36.dp
        val controlPillHeight: Dp = if (isDeviceLandscape) {
            (screenHeightDp * 0.088f).coerceIn(32f, 36f).dp
        } else 36.dp

        val displayTitle = activeTitle.ifBlank { "Official Trailer" }

        Box(
            modifier = modifier
                .fillMaxSize()
                .then(if (isFullscreen) Modifier else Modifier.safeDrawingPadding()),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (isFullscreen) {
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        } else if (isDeviceLandscape) {
                            Modifier
                                .fillMaxWidth(0.95f)
                                .widthIn(max = 780.dp)
                                .fillMaxHeight(0.95f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFF18181F), Color(0xFF101014))
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        } else {
                            Modifier
                                .fillMaxWidth(0.96f)
                                .widthIn(max = 540.dp)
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
                    .padding(if (isFullscreen) 0.dp else if (isDeviceLandscape) 10.dp else 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                // Top Header Bar (Hidden during unified fullscreen so video occupies 100% viewport)
                if (!isFullscreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isDeviceLandscape) 6.dp else 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(headerBtnSize)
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
                                    text = displayTitle,
                                    color = Color.White,
                                    fontSize = if (isDeviceLandscape) 13.5.sp else 14.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusText = when (playerState) {
                                    1 -> "Now Playing • ${selectedEngine.pillLabel}"
                                    3 -> "Buffering • ${selectedEngine.pillLabel}…"
                                    2 -> "Paused • ${selectedEngine.pillLabel}"
                                    else -> selectedEngine.pillLabel
                                }
                                Text(
                                    text = statusText,
                                    color = Color(0xFF34D399),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Top Right Actions: [Unified Fullscreen], [Open YouTube App], [Close]
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(headerBtnSize)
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

                            Box(
                                modifier = Modifier
                                    .size(headerBtnSize)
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
                                        if (isFullscreen) setUnifiedFullscreen(false)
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
                }

                // Multi-Trailer Selector Strip (when multiple trailers exist)
                if (activeTrailers.size > 1 && !isFullscreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isDeviceLandscape) 6.dp else 8.dp)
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
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = itemTitle,
                                    color = if (isSelected) Color.Black else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Video Player Container (100% edge-to-edge in unified fullscreen)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isFullscreen) {
                                Modifier.fillMaxSize()
                            } else if (isDeviceLandscape) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.aspectRatio(16f / 9f)
                            }
                        )
                        .then(
                            if (isFullscreen) {
                                Modifier.background(Color.Black)
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.Black)
                                    .border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.12f),
                                        RoundedCornerShape(16.dp)
                                    )
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!videoId.isNullOrBlank()) {
                        key(videoId) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        setBackgroundColor(android.graphics.Color.BLACK)

                                        CookieManager.getInstance().let { cm ->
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
                                            userAgentString = ResolvedTrailerStream.DEFAULT_BROWSER_UA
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
                                                        2, 0 -> {
                                                            isPlaying = false
                                                        }
                                                    }
                                                },
                                                onProgressCallback = { cur, dur ->
                                                    currentTimeSec = cur
                                                    if (dur > 0f) durationSec = dur
                                                    if (!isUserSeeking && dur > 0f) {
                                                        seekSliderValue = (cur / dur).coerceIn(0f, 1f)
                                                    }
                                                    if (cur > 0.05f) {
                                                        isLoading = false
                                                    }
                                                },
                                                onMuteCallback = { muted ->
                                                    isMuted = muted
                                                },
                                                onErrorCallback = { _ ->
                                                    isLoading = false
                                                },
                                                onHtmlFullscreenCallback = { enterHtmlFs ->
                                                    if (enterHtmlFs != isFullscreen) {
                                                        setUnifiedFullscreen(enterHtmlFs)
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
                                                    setUnifiedFullscreen(true)
                                                } else {
                                                    super.onShowCustomView(view, callback)
                                                }
                                            }

                                            override fun onHideCustomView() {
                                                customFullscreenView = null
                                                customViewCallback = null
                                                setUnifiedFullscreen(false)
                                            }
                                        }

                                        webViewClient = object : WebViewClient() {
                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                super.onPageFinished(view, url)
                                                mainHandler.postDelayed({
                                                    isLoading = false
                                                }, 350L)
                                            }

                                            override fun shouldOverrideUrlLoading(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val reqUrl = request?.url?.toString().orEmpty().lowercase()
                                                if (reqUrl.startsWith("http://") || reqUrl.startsWith("https://")) {
                                                    return false
                                                }
                                                return true
                                            }
                                        }

                                        webViewInstance = this

                                        val embedHtml = buildVerifiedOriginYouTubeHtml(videoId)
                                        loadDataWithBaseURL(
                                            "https://com.moviznow.app",
                                            embedHtml,
                                            "text/html",
                                            "UTF-8",
                                            null
                                        )
                                    }
                                },
                                onRelease = { wv ->
                                    try {
                                        if (webViewInstance === wv) {
                                            webViewInstance = null
                                        }
                                        wv.stopLoading()
                                        wv.loadUrl("about:blank")
                                        wv.destroy()
                                    } catch (_: Exception) {}
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Native HTML Custom Fullscreen View Layer (triggered when user taps YouTube's fullscreen button)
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
                                        .background(Color.Black.copy(alpha = 0.62f))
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
                                        text = "Starting ${selectedEngine.pillLabel}…",
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    } else if (activeUrl.isNotBlank()) {
                        LaunchedEffect(activeUrl) {
                            try {
                                exoPlayer.setMediaItem(MediaItem.fromUri(activeUrl))
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = true
                            } catch (_: Exception) {}
                        }
                        ContentFrame(
                            player = exoPlayer,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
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
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.tvFocusTarget(
                                    label = "Open on YouTube",
                                    category = "PLAYER",
                                    actionHint = "OK • Open",
                                    shape = RoundedCornerShape(10.dp),
                                    scaleOnFocus = 1.05f
                                )
                            ) {
                                Text("Open on YouTube", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Unified Floating Fullscreen Controls Overlay (only shown in Fullscreen mode)
                    if (isFullscreen) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .safeDrawingPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .focusRequester(exitFullscreenRequester)
                                    .tvFocusTarget(
                                        label = "Exit Fullscreen",
                                        category = "PLAYER",
                                        actionHint = "OK • Exit Fullscreen",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.06f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .clickable { setUnifiedFullscreen(false) }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FullscreenExit,
                                        contentDescription = "Exit Fullscreen",
                                        tint = Color(0xFF34D399),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Exit Fullscreen",
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .tvFocusTarget(
                                        label = "Close Trailer",
                                        category = "DIALOG",
                                        actionHint = "OK • Close",
                                        shape = RoundedCornerShape(10.dp),
                                        scaleOnFocus = 1.08f
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        setUnifiedFullscreen(false)
                                        animateAndDismiss()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Trailer",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Interactive Player Controls Bar (Hidden during unified fullscreen)
                if (!videoId.isNullOrBlank() && !isFullscreen) {
                    Spacer(modifier = Modifier.height(if (isDeviceLandscape) 6.dp else 8.dp))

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
                                    .onPreviewKeyEvent { keyEvent ->
                                        val native = keyEvent.nativeKeyEvent
                                        if (native.action == KeyEvent.ACTION_DOWN) {
                                            when (native.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    sendPlayerCommand("window.seekRelative(-10);")
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    sendPlayerCommand("window.seekRelative(10);")
                                                    true
                                                }
                                                else -> false
                                            }
                                        } else false
                                    }
                            )
                            Text(
                                text = formatTrailerTime(durationSec),
                                color = Color(0xFFA1A1AA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (isDeviceLandscape) 2.dp else 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isDeviceLandscape) 6.dp else 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(controlPillHeight)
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
                                    .padding(horizontal = if (isDeviceLandscape) 12.dp else 14.dp),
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

                            ControlIconPill(
                                icon = Icons.Default.FastRewind,
                                label = "10s",
                                pillHeight = controlPillHeight,
                                onClick = { sendPlayerCommand("window.seekRelative(-10);") }
                            )

                            ControlIconPill(
                                icon = Icons.Default.FastForward,
                                label = "10s",
                                pillHeight = controlPillHeight,
                                onClick = { sendPlayerCommand("window.seekRelative(10);") }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isDeviceLandscape) 6.dp else 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(controlPillHeight)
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

                            Box(
                                modifier = Modifier
                                    .size(controlPillHeight)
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

                            // Unified Fullscreen Button (synced with YouTube's built-in fullscreen button)
                            Box(
                                modifier = Modifier
                                    .size(controlPillHeight)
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
                                        setUnifiedFullscreen(!isFullscreen)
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
    icon: ImageVector,
    label: String,
    pillHeight: Dp = 36.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(pillHeight)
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

/**
 * Server 1 (`VERIFIED_EMBED`): Official YouTube IFrame Embed with package-matched
 * `origin=https://com.moviznow.app`, `strict-origin-when-cross-origin` referrer policy,
 * and unified fullscreen event bridging (`fullscreenchange` / `webkitfullscreenchange`).
 */
private fun buildVerifiedOriginYouTubeHtml(videoId: String): String {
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
                    src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&controls=1&rel=0&modestbranding=1&fs=1&enablejsapi=1&origin=https%3A%2F%2Fcom.moviznow.app&widget_referrer=https%3A%2F%2Fcom.moviznow.app"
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
                    try {
                        iframe.contentWindow.postMessage(JSON.stringify({
                            event: 'command',
                            func: func,
                            args: args || []
                        }), '*');
                    } catch (e) {}
                }

                function notifyHtmlFullscreen() {
                    try {
                        var isFs = !!(document.fullscreenElement || document.webkitFullscreenElement);
                        if (window.AndroidTrailerBridge && window.AndroidTrailerBridge.onHtmlFullscreenChange) {
                            window.AndroidTrailerBridge.onHtmlFullscreenChange(isFs);
                        }
                    } catch (e) {}
                }
                document.addEventListener('fullscreenchange', notifyHtmlFullscreen);
                document.addEventListener('webkitfullscreenchange', notifyHtmlFullscreen);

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
                            sendCmd('playVideo', []);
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

                window.playTrailer = function() { sendCmd('playVideo', []); };
                window.pauseTrailer = function() { sendCmd('pauseVideo', []); };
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
                    sendPlayerSeek();
                    function sendPlayerSeek() {
                        sendCmd('seekTo', [target, true]);
                        if (window.AndroidTrailerBridge) {
                            window.AndroidTrailerBridge.onPlayerProgress(currentTime, duration);
                        }
                    }
                };
                window.setMute = function(mute) {
                    isMuted = mute;
                    if (mute) sendCmd('mute', []);
                    else sendCmd('unMute', []);
                };
            </script>
        </body>
        </html>
    """.trimIndent()
}
