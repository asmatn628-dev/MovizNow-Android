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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import coil.compose.AsyncImage
import com.moviznow.app.data.model.TrailerItem
import com.moviznow.app.data.util.ResolvedTrailerStream
import com.moviznow.app.data.util.YouTubeStreamExtractor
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
    DIRECT_EXO("Server 1: Direct HD", "Native ExoPlayer • Direct Stream"),
    PROXY_STREAM("Server 2: Mirror HD", "No-Bot Alternative Trailer Mirror"),
    MOBILE_WATCH("Server 3: Mobile YT", "First-Party Mobile Watch Engine"),
    VERIFIED_EMBED("Server 4: Embed HD", "Verified Origin YouTube Player")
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

    var selectedEngine by remember(activeUrl) { mutableStateOf(TrailerBackendEngine.DIRECT_EXO) }
    var resolvedStreams by remember(activeUrl) { mutableStateOf<List<ResolvedTrailerStream>>(emptyList()) }
    var mirrorEmbedUrl by remember(activeUrl) { mutableStateOf<String?>(null) }
    var resolvedOEmbedTitle by remember(activeUrl) { mutableStateOf("") }
    var activeStreamIndex by remember(activeUrl) { mutableIntStateOf(0) }
    var isResolvingStreams by remember(activeUrl) { mutableStateOf(true) }

    // Keep single MutableState instances so callbacks never reference a stale state object when switching servers
    var isFullscreen by remember { mutableStateOf(false) }
    var isLandscapeLocked by remember { mutableStateOf(false) }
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

    LaunchedEffect(activeUrl, selectedEngine) {
        isLoading = true
        isPlaying = true
        currentTimeSec = 0f
        durationSec = 0f
        seekSliderValue = 0f
        playerState = -1
    }

    // Safety timer: never allow the loading overlay to stay stuck over WebView engines for >2.0s
    LaunchedEffect(isOpen, activeUrl, selectedEngine) {
        if (!isOpen) return@LaunchedEffect
        if (selectedEngine != TrailerBackendEngine.DIRECT_EXO) {
            delay(2000L)
            isLoading = false
        }
    }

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

    // Resolve verified direct video streams + non-YouTube mirror embeds (IMDb CloudFront, Apple CDN, Dailymotion, InnerTube, Piped, Invidious)
    LaunchedEffect(isOpen, videoId, activeTitle, imdbId, movieYear, sampleUrl) {
        if (!isOpen) {
            exoPlayer.pause()
            return@LaunchedEffect
        }
        if (videoId.isNullOrBlank()) {
            isResolvingStreams = false
            return@LaunchedEffect
        }
        isResolvingStreams = true
        val bundle = YouTubeStreamExtractor.resolveTrailerBundle(
            videoId = videoId,
            movieTitle = activeTitle,
            movieYear = movieYear,
            imdbId = imdbId,
            sampleUrl = sampleUrl
        )
        resolvedStreams = bundle.directStreams
        mirrorEmbedUrl = bundle.mirrorEmbedUrl
        if (bundle.resolvedVideoTitle.isNotBlank()) {
            resolvedOEmbedTitle = bundle.resolvedVideoTitle
        }
        activeStreamIndex = 0
        isResolvingStreams = false

        if (bundle.directStreams.isEmpty() && selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
            // Automatically fail over to Server 2 (Mirror HD) if Dailymotion mirror found, else Server 3 (Mobile YT)
            selectedEngine = if (!bundle.mirrorEmbedUrl.isNullOrBlank()) {
                TrailerBackendEngine.PROXY_STREAM
            } else {
                TrailerBackendEngine.MOBILE_WATCH
            }
        }
    }

    // Load active direct stream candidate into ExoPlayer when DIRECT_EXO is active
    LaunchedEffect(isOpen, selectedEngine, resolvedStreams, activeStreamIndex, isResolvingStreams) {
        if (!isOpen || selectedEngine != TrailerBackendEngine.DIRECT_EXO) {
            exoPlayer.stop()
            return@LaunchedEffect
        }
        if (isResolvingStreams) return@LaunchedEffect
        val stream = resolvedStreams.getOrNull(activeStreamIndex)
        if (stream == null) {
            selectedEngine = if (!mirrorEmbedUrl.isNullOrBlank()) {
                TrailerBackendEngine.PROXY_STREAM
            } else {
                TrailerBackendEngine.MOBILE_WATCH
            }
            return@LaunchedEffect
        }
        isLoading = true
        try {
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(stream.userAgent)
                .setDefaultRequestProperties(stream.headers)
                .setConnectTimeoutMs(6000)
                .setReadTimeoutMs(6000)
                .setAllowCrossProtocolRedirects(true)

            val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(stream.url))

            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (_: Exception) {
            if (activeStreamIndex + 1 < resolvedStreams.size) {
                activeStreamIndex += 1
            } else {
                selectedEngine = if (!mirrorEmbedUrl.isNullOrBlank()) {
                    TrailerBackendEngine.PROXY_STREAM
                } else {
                    TrailerBackendEngine.MOBILE_WATCH
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (selectedEngine != TrailerBackendEngine.DIRECT_EXO) return
                when (playbackState) {
                    Player.STATE_READY -> {
                        isLoading = false
                        val durMs = exoPlayer.duration
                        if (durMs > 0 && durMs != C.TIME_UNSET) {
                            durationSec = durMs / 1000f
                        }
                        playerState = if (exoPlayer.isPlaying) 1 else 2
                    }
                    Player.STATE_BUFFERING -> {
                        playerState = 3
                    }
                    Player.STATE_ENDED -> {
                        isPlaying = false
                        playerState = 0
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (selectedEngine != TrailerBackendEngine.DIRECT_EXO) return
                isPlaying = playing
                if (playing) {
                    isLoading = false
                    playerState = 1
                } else if (exoPlayer.playbackState == Player.STATE_READY) {
                    playerState = 2
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (selectedEngine != TrailerBackendEngine.DIRECT_EXO) return
                if (activeStreamIndex + 1 < resolvedStreams.size) {
                    activeStreamIndex += 1
                } else {
                    selectedEngine = if (!mirrorEmbedUrl.isNullOrBlank()) {
                        TrailerBackendEngine.PROXY_STREAM
                    } else {
                        TrailerBackendEngine.MOBILE_WATCH
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(isOpen, selectedEngine, isPlaying) {
        if (!isOpen || selectedEngine != TrailerBackendEngine.DIRECT_EXO) return@LaunchedEffect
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
            if (posMs > 100L) {
                isLoading = false
            }
            delay(250L)
        }
    }

    LaunchedEffect(isOpen, selectedEngine, activeStreamIndex, isResolvingStreams) {
        if (!isOpen || selectedEngine != TrailerBackendEngine.DIRECT_EXO || isResolvingStreams) return@LaunchedEffect
        delay(5500L)
        if (isLoading && exoPlayer.currentPosition <= 0L) {
            if (activeStreamIndex + 1 < resolvedStreams.size) {
                activeStreamIndex += 1
            } else {
                selectedEngine = if (!mirrorEmbedUrl.isNullOrBlank()) {
                    TrailerBackendEngine.PROXY_STREAM
                } else {
                    TrailerBackendEngine.MOBILE_WATCH
                }
            }
        }
    }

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
                exoPlayer.release()
            } catch (_: Exception) {}
            try {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } catch (_: Exception) {}
        }
    }

    val currentSelectedEngine by rememberUpdatedState(selectedEngine)
    val currentResolvedStreams by rememberUpdatedState(resolvedStreams)
    val currentMirrorEmbedUrl by rememberUpdatedState(mirrorEmbedUrl)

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

        val configuration = LocalConfiguration.current
        val isDeviceLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp

        val activeStream = resolvedStreams.getOrNull(activeStreamIndex)
        val displayTitle = when {
            activeTitle.isNotBlank() && !activeTitle.equals("Official Trailer", ignoreCase = true) -> activeTitle
            resolvedOEmbedTitle.isNotBlank() -> resolvedOEmbedTitle
            activeTitle.isNotBlank() -> activeTitle
            else -> "Official Trailer"
        }

        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (isFullscreen) {
                            Modifier.fillMaxSize()
                        } else if (isDeviceLandscape) {
                            Modifier
                                .fillMaxWidth(0.95f)
                                .fillMaxHeight(0.94f)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFF18181F), Color(0xFF101014))
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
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
                    .padding(if (isFullscreen) 8.dp else if (isDeviceLandscape) 10.dp else 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                // Top Header Bar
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
                                text = displayTitle,
                                color = Color.White,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val statusText = when {
                                selectedEngine == TrailerBackendEngine.DIRECT_EXO && activeStream != null -> {
                                    when (playerState) {
                                        1 -> "Now Playing • ${activeStream.sourceLabel} (${activeStream.qualityLabel})"
                                        3 -> "Buffering • ${activeStream.sourceLabel}…"
                                        2 -> "Paused • ${activeStream.sourceLabel}"
                                        else -> "${activeStream.sourceLabel} • ${activeStream.qualityLabel}"
                                    }
                                }
                                selectedEngine == TrailerBackendEngine.PROXY_STREAM && !mirrorEmbedUrl.isNullOrBlank() -> {
                                    "Now Playing • Dailymotion HD Trailer Mirror"
                                }
                                playerState == 1 -> "Now Playing • ${selectedEngine.pillLabel}"
                                playerState == 3 -> "Buffering Stream • ${selectedEngine.pillLabel}…"
                                playerState == 2 -> "Paused • ${selectedEngine.pillLabel}"
                                else -> selectedEngine.subtitle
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

                    // Top Right Actions: [Rotate Landscape], [Open YouTube App], [Close]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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

                // Backend Server Switcher Row
                if (!videoId.isNullOrBlank() && !isFullscreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (isDeviceLandscape) 6.dp else 8.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrailerBackendEngine.entries.forEach { engine ->
                            val isSelected = selectedEngine == engine
                            Box(
                                modifier = Modifier
                                    .tvFocusTarget(
                                        label = engine.pillLabel,
                                        category = "SERVER",
                                        actionHint = "OK • Switch Server",
                                        shape = RoundedCornerShape(9.dp),
                                        scaleOnFocus = 1.05f
                                    )
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (isSelected) Color(0xFF10B981).copy(alpha = 0.22f)
                                        else Color.White.copy(alpha = 0.06f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) Color(0xFF34D399)
                                        else Color.White.copy(alpha = 0.14f),
                                        RoundedCornerShape(9.dp)
                                    )
                                    .clickable {
                                        if (selectedEngine != engine) {
                                            selectedEngine = engine
                                            if (engine == TrailerBackendEngine.DIRECT_EXO && resolvedStreams.isNotEmpty()) {
                                                activeStreamIndex = 0
                                            }
                                        } else if (engine == TrailerBackendEngine.DIRECT_EXO && resolvedStreams.size > 1) {
                                            activeStreamIndex = (activeStreamIndex + 1) % resolvedStreams.size
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (engine == TrailerBackendEngine.DIRECT_EXO) Icons.Default.Dns else Icons.Default.CloudQueue,
                                        contentDescription = null,
                                        tint = if (isSelected) Color(0xFF34D399) else Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = engine.pillLabel,
                                        color = if (isSelected) Color(0xFF34D399) else Color.White.copy(alpha = 0.85f),
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Multi-Trailer Selector Strip (when multiple trailers exist)
                if (activeTrailers.size > 1 && !isFullscreen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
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

                // Video Player Container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isFullscreen || isDeviceLandscape) {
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
                        if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                            // Server 1: Native Media3 ExoPlayer (Verified Direct MP4 stream)
                            ContentFrame(
                                player = exoPlayer,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        if (exoPlayer.isPlaying) {
                                            exoPlayer.pause()
                                        } else {
                                            exoPlayer.play()
                                        }
                                    }
                            )
                        } else {
                            key(selectedEngine, videoId, mirrorEmbedUrl) {
                                val engineForView = selectedEngine
                                val activeMirrorUrl = mirrorEmbedUrl
                                AndroidView(
                                    factory = { ctx ->
                                        WebView(ctx).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                            setBackgroundColor(android.graphics.Color.BLACK)
                                            setLayerType(View.LAYER_TYPE_HARDWARE, null)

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
                                                    onErrorCallback = { errorCode ->
                                                        isLoading = false
                                                        if (errorCode in listOf(150, 152, 153, 101, 100, 5, 2)) {
                                                            when (currentSelectedEngine) {
                                                                TrailerBackendEngine.VERIFIED_EMBED -> {
                                                                    selectedEngine = when {
                                                                        currentResolvedStreams.isNotEmpty() -> TrailerBackendEngine.DIRECT_EXO
                                                                        !currentMirrorEmbedUrl.isNullOrBlank() -> TrailerBackendEngine.PROXY_STREAM
                                                                        else -> TrailerBackendEngine.MOBILE_WATCH
                                                                    }
                                                                }
                                                                TrailerBackendEngine.MOBILE_WATCH -> {
                                                                    selectedEngine = when {
                                                                        currentResolvedStreams.isNotEmpty() -> TrailerBackendEngine.DIRECT_EXO
                                                                        else -> TrailerBackendEngine.PROXY_STREAM
                                                                    }
                                                                }
                                                                else -> {}
                                                            }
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
                                                override fun onPageStarted(
                                                    view: WebView?,
                                                    url: String?,
                                                    favicon: android.graphics.Bitmap?
                                                ) {
                                                    super.onPageStarted(view, url, favicon)
                                                    val lUrl = url.orEmpty().lowercase()
                                                    if (lUrl.contains("/sorry/") ||
                                                        lUrl.contains("recaptcha") ||
                                                        lUrl.contains("accounts.google.com/v3/signin")
                                                    ) {
                                                        mainHandler.post {
                                                            isLoading = false
                                                            if (currentResolvedStreams.isNotEmpty()) {
                                                                selectedEngine = TrailerBackendEngine.DIRECT_EXO
                                                            } else if (currentSelectedEngine != TrailerBackendEngine.PROXY_STREAM) {
                                                                selectedEngine = TrailerBackendEngine.PROXY_STREAM
                                                            }
                                                        }
                                                    }
                                                }

                                                override fun onPageFinished(view: WebView?, url: String?) {
                                                    super.onPageFinished(view, url)
                                                    if (engineForView == TrailerBackendEngine.MOBILE_WATCH) {
                                                        view?.evaluateJavascript(buildMobileYouTubeTheatreInjectorJs(), null)
                                                    }
                                                    mainHandler.postDelayed({
                                                        if (engineForView == TrailerBackendEngine.MOBILE_WATCH) {
                                                            view?.evaluateJavascript(buildMobileYouTubeTheatreInjectorJs(), null)
                                                        }
                                                        isLoading = false
                                                    }, 450L)
                                                }

                                                override fun shouldOverrideUrlLoading(
                                                    view: WebView?,
                                                    request: WebResourceRequest?
                                                ): Boolean {
                                                    val reqUrl = request?.url?.toString().orEmpty().lowercase()
                                                    if (reqUrl.contains("/sorry/") ||
                                                        reqUrl.contains("recaptcha") ||
                                                        reqUrl.contains("accounts.google.com/v3/signin")
                                                    ) {
                                                        mainHandler.post {
                                                            isLoading = false
                                                            if (currentResolvedStreams.isNotEmpty()) {
                                                                selectedEngine = TrailerBackendEngine.DIRECT_EXO
                                                            } else if (currentSelectedEngine != TrailerBackendEngine.PROXY_STREAM) {
                                                                selectedEngine = TrailerBackendEngine.PROXY_STREAM
                                                            }
                                                        }
                                                        return true
                                                    }
                                                    if (reqUrl.startsWith("http://") || reqUrl.startsWith("https://")) {
                                                        return false
                                                    }
                                                    return true
                                                }
                                            }

                                            webViewInstance = this

                                            when (engineForView) {
                                                TrailerBackendEngine.PROXY_STREAM -> {
                                                    if (!activeMirrorUrl.isNullOrBlank()) {
                                                        loadUrl(
                                                            activeMirrorUrl,
                                                            mapOf("Referer" to "https://www.dailymotion.com/")
                                                        )
                                                    } else {
                                                        val proxyHtml = buildCloudProxyPlayerHtml(videoId)
                                                        loadDataWithBaseURL(
                                                            "https://www.kinocheck.com",
                                                            proxyHtml,
                                                            "text/html",
                                                            "UTF-8",
                                                            null
                                                        )
                                                    }
                                                }
                                                TrailerBackendEngine.MOBILE_WATCH -> {
                                                    loadUrl(
                                                        "https://m.youtube.com/watch?v=$videoId&autoplay=1",
                                                        mapOf("Referer" to "https://www.google.com/")
                                                    )
                                                }
                                                TrailerBackendEngine.VERIFIED_EMBED -> {
                                                    val embedHtml = buildVerifiedOriginYouTubeHtml(videoId)
                                                    loadDataWithBaseURL(
                                                        "https://www.moviznow.com",
                                                        embedHtml,
                                                        "text/html",
                                                        "UTF-8",
                                                        null
                                                    )
                                                }
                                                TrailerBackendEngine.DIRECT_EXO -> {}
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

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
                            visible = isLoading || (selectedEngine == TrailerBackendEngine.DIRECT_EXO && isResolvingStreams),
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
                                        text = when (selectedEngine) {
                                            TrailerBackendEngine.DIRECT_EXO ->
                                                if (isResolvingStreams) "Resolving Direct HD Trailer Stream…"
                                                else "Starting ${activeStream?.sourceLabel ?: "Direct HD"}…"
                                            TrailerBackendEngine.PROXY_STREAM ->
                                                if (!mirrorEmbedUrl.isNullOrBlank()) "Starting Dailymotion HD Mirror…"
                                                else "Connecting Cloud Proxy Mirror…"
                                            TrailerBackendEngine.MOBILE_WATCH -> "Starting Mobile YouTube Player…"
                                            TrailerBackendEngine.VERIFIED_EMBED -> "Starting Verified Embed Player…"
                                        },
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        DisposableEffect(videoId, selectedEngine) {
                            onDispose {
                                try {
                                    webViewInstance?.loadUrl("about:blank")
                                } catch (_: Exception) {}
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
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Open on YouTube", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Enhanced Interactive Player Controls Bar
                if (!videoId.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))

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
                                    if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                        exoPlayer.seekTo((targetSec * 1000f).toLong())
                                    } else {
                                        sendPlayerCommand("window.seekToSeconds($targetSec);")
                                    }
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
                                        if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                            if (exoPlayer.isPlaying) {
                                                exoPlayer.pause()
                                                isPlaying = false
                                            } else {
                                                exoPlayer.play()
                                                isPlaying = true
                                            }
                                        } else {
                                            if (isPlaying) {
                                                isPlaying = false
                                                sendPlayerCommand("window.pauseTrailer();")
                                            } else {
                                                isPlaying = true
                                                sendPlayerCommand("window.playTrailer();")
                                            }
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

                            ControlIconPill(
                                icon = Icons.Default.FastRewind,
                                label = "10s",
                                onClick = {
                                    if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                        val targetMs = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                        exoPlayer.seekTo(targetMs)
                                        currentTimeSec = targetMs / 1000f
                                    } else {
                                        sendPlayerCommand("window.seekRelative(-10);")
                                    }
                                }
                            )

                            ControlIconPill(
                                icon = Icons.Default.FastForward,
                                label = "10s",
                                onClick = {
                                    if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                        val durMs = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                                        val targetMs = (exoPlayer.currentPosition + 10_000L).coerceAtMost(durMs)
                                        exoPlayer.seekTo(targetMs)
                                        currentTimeSec = targetMs / 1000f
                                    } else {
                                        sendPlayerCommand("window.seekRelative(10);")
                                    }
                                }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
                                        if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                            exoPlayer.volume = if (nextMute) 0f else 1f
                                        } else {
                                            sendPlayerCommand("window.setMute($nextMute);")
                                        }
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
                                        if (selectedEngine == TrailerBackendEngine.DIRECT_EXO) {
                                            exoPlayer.seekTo(0L)
                                            exoPlayer.play()
                                        } else {
                                            sendPlayerCommand("window.restartTrailer();")
                                        }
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

/**
 * Server 3 (`MOBILE_WATCH`): Injects theatre-mode CSS into `https://m.youtube.com/watch?v=$videoId`,
 * auto-starts playback, and detects if YouTube shows a "Sign in to confirm you're not a bot" wall so it
 * can immediately fail over to Server 1 (Direct HD) or Server 2 (Dailymotion / Mirror HD).
 */
private fun buildMobileYouTubeTheatreInjectorJs(): String {
    return """
        (function() {
            if (!document.getElementById('__moviz_ytm_style')) {
                var style = document.createElement('style');
                style.id = '__moviz_ytm_style';
                style.innerHTML = `
                    html, body {
                        margin: 0 !important;
                        padding: 0 !important;
                        background: #000 !important;
                        overflow: hidden !important;
                        width: 100vw !important;
                        height: 100vh !important;
                    }
                    ytm-mobile-topbar-renderer,
                    #header-bar,
                    .watch-below-the-player,
                    ytm-single-column-watch-next-results-renderer,
                    ytm-slim-video-metadata-section-renderer,
                    ytm-item-section-renderer,
                    ytm-comment-section-renderer,
                    ytm-pivot-bar-renderer,
                    ytm-companion-slot,
                    .related-chips-slot-wrapper,
                    ytm-engagement-panel-section-list-renderer,
                    ytm-mealbar-promo-renderer {
                        display: none !important;
                    }
                    #player-container-id {
                        position: fixed !important;
                        top: 0 !important;
                        left: 0 !important;
                        right: 0 !important;
                        bottom: 0 !important;
                        width: 100vw !important;
                        height: 100vh !important;
                        max-height: 100vh !important;
                        z-index: 9999 !important;
                        background: #000 !important;
                    }
                    #player,
                    #player-container-id .player-size,
                    #movie_player,
                    .html5-video-player {
                        width: 100vw !important;
                        height: 100vh !important;
                        max-height: 100vh !important;
                        padding-bottom: 0 !important;
                    }
                    video.html5-main-video,
                    video {
                        width: 100vw !important;
                        height: 100vh !important;
                        left: 0 !important;
                        top: 0 !important;
                        object-fit: contain !important;
                    }
                `;
                if (document.head) {
                    document.head.appendChild(style);
                }
            }

            function syncAndAutoPlay() {
                var bodyTxt = (document.body && document.body.innerText) ? document.body.innerText.toLowerCase() : "";
                if (bodyTxt.indexOf("confirm you're not a bot") !== -1 ||
                    bodyTxt.indexOf("confirm you’re not a bot") !== -1) {
                    if (window.AndroidTrailerBridge && !window.__movizReportedBot) {
                        window.__movizReportedBot = true;
                        window.AndroidTrailerBridge.onPlayerError(152);
                    }
                    return;
                }

                var consentBtns = document.querySelectorAll('form[action*="consent"] button, button[aria-label*="Accept"]');
                if (consentBtns.length > 0) {
                    try { consentBtns[0].click(); } catch (e) {}
                }

                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');

                if (!window.__movizAutoStarted) {
                    if (mp && typeof mp.playVideo === 'function') {
                        try {
                            mp.playVideo();
                            if (typeof mp.unMute === 'function') mp.unMute();
                        } catch (e) {}
                    }
                    var bigPlay = document.querySelector('.ytp-large-play-button, .ytp-cued-thumbnail-overlay');
                    if (bigPlay) {
                        try { bigPlay.click(); } catch (e) {}
                    }
                }

                var unmuteBtn = document.querySelector('.ytp-unmute');
                if (unmuteBtn && unmuteBtn.offsetParent !== null && !window.__movizUserMuted) {
                    try { unmuteBtn.click(); } catch (e) {}
                }

                if (v) {
                    if (!v.__movizBound) {
                        v.__movizBound = true;
                        v.playsInline = true;
                        if (window.AndroidTrailerBridge) {
                            window.AndroidTrailerBridge.onPlayerReady();
                        }
                        v.addEventListener('play', function() {
                            window.__movizAutoStarted = true;
                            if (window.AndroidTrailerBridge) window.AndroidTrailerBridge.onPlayerStateChange(1);
                        });
                        v.addEventListener('pause', function() {
                            if (window.AndroidTrailerBridge) window.AndroidTrailerBridge.onPlayerStateChange(2);
                        });
                        v.addEventListener('ended', function() {
                            if (window.AndroidTrailerBridge) window.AndroidTrailerBridge.onPlayerStateChange(0);
                        });
                        v.addEventListener('timeupdate', function() {
                            if (v.currentTime > 0) window.__movizAutoStarted = true;
                            if (window.AndroidTrailerBridge) {
                                window.AndroidTrailerBridge.onPlayerProgress(v.currentTime || 0, v.duration || 0);
                            }
                        });
                        v.addEventListener('volumechange', function() {
                            if (window.AndroidTrailerBridge) {
                                window.AndroidTrailerBridge.onMuteState(!!v.muted);
                            }
                        });
                    }
                    if (!window.__movizAutoStarted && v.paused && v.readyState >= 2) {
                        v.play().catch(function() {});
                    }
                }
            }

            if (!window.__movizTimerId) {
                window.__movizTimerId = setInterval(syncAndAutoPlay, 450);
            }
            syncAndAutoPlay();

            window.playTrailer = function() {
                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (mp && typeof mp.playVideo === 'function') mp.playVideo();
                else if (v) v.play();
            };
            window.pauseTrailer = function() {
                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (mp && typeof mp.pauseVideo === 'function') mp.pauseVideo();
                else if (v) v.pause();
            };
            window.restartTrailer = function() {
                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (mp && typeof mp.seekTo === 'function') { mp.seekTo(0, true); mp.playVideo(); }
                else if (v) { v.currentTime = 0; v.play(); }
            };
            window.seekToSeconds = function(sec) {
                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (mp && typeof mp.seekTo === 'function') mp.seekTo(sec, true);
                else if (v) v.currentTime = sec;
            };
            window.seekRelative = function(delta) {
                var v = document.querySelector('video');
                var mp = document.getElementById('movie_player');
                var cur = (v && v.currentTime) || (mp && typeof mp.getCurrentTime === 'function' ? mp.getCurrentTime() : 0) || 0;
                var dur = (v && v.duration) || (mp && typeof mp.getDuration === 'function' ? mp.getDuration() : 0) || 0;
                var target = Math.max(0, cur + delta);
                if (dur > 0) target = Math.min(dur, target);
                if (mp && typeof mp.seekTo === 'function') mp.seekTo(target, true);
                else if (v) v.currentTime = target;
            };
            window.setMute = function(mute) {
                window.__movizUserMuted = !!mute;
                var mp = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (mp && typeof mp.mute === 'function' && typeof mp.unMute === 'function') {
                    if (mute) mp.mute(); else mp.unMute();
                }
                if (v) v.muted = !!mute;
            };
        })();
    """.trimIndent()
}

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
                    src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&controls=1&rel=0&modestbranding=1&enablejsapi=1&origin=https://www.moviznow.com&widget_referrer=https://www.moviznow.com"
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
                    sendCmd('seekTo', [target, true]);
                    if (window.AndroidTrailerBridge) {
                        window.AndroidTrailerBridge.onPlayerProgress(currentTime, duration);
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

private fun buildCloudProxyPlayerHtml(videoId: String): String {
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
                    background: #000;
                    overflow: hidden;
                }
                iframe {
                    width: 100%;
                    height: 100%;
                    border: 0;
                    background: #000;
                }
            </style>
        </head>
        <body>
            <iframe
                id="proxy-frame"
                src="https://invidious.nerdvpn.de/embed/$videoId?autoplay=1&local=true"
                referrerpolicy="strict-origin-when-cross-origin"
                allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; fullscreen"
                allowfullscreen>
            </iframe>
            <script>
                var frame = document.getElementById('proxy-frame');
                var mirrors = [
                    "https://invidious.nerdvpn.de/embed/$videoId?autoplay=1&local=true",
                    "https://invidious.tiekoetter.com/embed/$videoId?autoplay=1&local=true",
                    "https://yewtu.be/embed/$videoId?autoplay=1&local=true",
                    "https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&playsinline=1&controls=1&rel=0&modestbranding=1&enablejsapi=1&origin=https://www.kinocheck.com"
                ];
                var mIdx = 0;

                frame.addEventListener('load', function() {
                    if (window.AndroidTrailerBridge) {
                        window.AndroidTrailerBridge.onPlayerReady();
                    }
                });
            </script>
        </body>
        </html>
    """.trimIndent()
}
