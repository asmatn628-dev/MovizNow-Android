package com.moviznow.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

private val PlayerFuYellow = Color(0xFFFACC15)

private tailrec fun Context.findFuActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findFuActivity()
    else -> null
}

/**
 * PlayerFU — Fullscreen web-embedded player for play4u.org IMDb stream links.
 * Rendered at the top-level Activity Box so AppHeader and BottomNavBar are hidden completely.
 */
@Composable
fun PlayerFU(
    visible: Boolean,
    url: String,
    title: String,
    onClose: () -> Unit
) {
    var cachedUrl by remember { mutableStateOf(url) }
    var cachedTitle by remember { mutableStateOf(title) }
    if (visible && url.isNotBlank()) {
        cachedUrl = url
        cachedTitle = title
    }

    val activeUrl = if (url.isNotBlank()) url else cachedUrl
    val activeTitle = if (title.isNotBlank()) title else cachedTitle

    AnimatedVisibility(
        visible = visible && url.isNotBlank(),
        enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)),
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180)),
        modifier = Modifier.fillMaxSize()
    ) {
        PlayerFuContent(
            streamUrl = activeUrl,
            title = activeTitle,
            onClose = onClose
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PlayerFuContent(
    streamUrl: String,
    title: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findFuActivity() }
    val window = remember(activity) { activity?.window }
    val currentStreamUrl by rememberUpdatedState(streamUrl)
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    var isLoading by remember(streamUrl) { mutableStateOf(true) }
    var loadProgress by remember(streamUrl) { mutableIntStateOf(0) }
    var hasError by remember(streamUrl) { mutableStateOf(false) }
    var headerExpanded by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isActivityResumed by remember { mutableStateOf(true) }

    // Keep device screen awake & unlocked while watching in PlayerFU (cleared on error, pause, or exit)
    val keepDisplayOn = isActivityResumed && !hasError

    LaunchedEffect(keepDisplayOn, window, view, webViewRef) {
        view.keepScreenOn = keepDisplayOn
        webViewRef?.keepScreenOn = keepDisplayOn
        if (window != null) {
            if (keepDisplayOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Re-apply immersive fullscreen system bars whenever orientation transitions (e.g. rotating to landscape)
    LaunchedEffect(window, view, isLandscape) {
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Immersive fullscreen system bars; restore bars, keepScreenOn & orientation when exiting PlayerFU
    DisposableEffect(window, activity, view) {
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            view.keepScreenOn = false
            webViewRef?.keepScreenOn = false
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val controller = WindowInsetsControllerCompat(window, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            if (activity?.isChangingConfigurations != true) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    // Pause / resume WebView audio/video cleanly with Activity lifecycle
    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    isActivityResumed = false
                    webViewRef?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    isActivityResumed = true
                    webViewRef?.onResume()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Auto-collapse top header bar after load so video playback stays cleanly fullscreen
    LaunchedEffect(headerExpanded, isLoading, interactionTick) {
        if (headerExpanded && !isLoading && !hasError) {
            delay(3500L)
            headerExpanded = false
        }
    }

    // Safety timeout so an embedded third-party iframe tracker cannot stall the loading scrim indefinitely
    LaunchedEffect(streamUrl, isLoading) {
        if (isLoading) {
            delay(10_000L)
            isLoading = false
        }
    }

    fun closePlayerFu() {
        customViewCallback?.onCustomViewHidden()
        customFullscreenView = null
        customViewCallback = null
        webViewRef?.apply {
            stopLoading()
            onPause()
            loadUrl("about:blank")
        }
        onClose()
    }

    BackHandler {
        if (customFullscreenView != null) {
            customViewCallback?.onCustomViewHidden()
            customFullscreenView = null
            customViewCallback = null
        } else {
            closePlayerFu()
        }
    }

    val tvFocusController = LocalTvFocusController.current
    val latestFuKeyHandler by rememberUpdatedState<(KeyEvent) -> Boolean> { event ->
        if (event.isCtrlPressed || event.isMetaPressed) return@rememberUpdatedState false
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP
        if (!isDown && !isUp) return@rememberUpdatedState false

        fun evalVideoJs(js: String) {
            webViewRef?.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(!v){var fs=document.querySelectorAll('iframe');for(var i=0;i<fs.length;i++){try{v=fs[i].contentDocument&&fs[i].contentDocument.querySelector('video');if(v)break;}catch(e){}}}if(v){$js}})();",
                null
            )
        }

        when (event.keyCode) {
            KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (isDown && event.repeatCount == 0) {
                    evalVideoJs("if(v.paused){v.play();}else{v.pause();}")
                }
                true
            }
            KeyEvent.KEYCODE_J,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (isDown) {
                    evalVideoJs("v.currentTime=Math.max(0,(v.currentTime||0)-10);")
                }
                true
            }
            KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (isDown) {
                    evalVideoJs("v.currentTime=(v.currentTime||0)+10;")
                }
                true
            }
            KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_VOLUME_MUTE -> {
                if (isDown && event.repeatCount == 0) {
                    evalVideoJs("v.muted=!v.muted;")
                }
                true
            }
            KeyEvent.KEYCODE_R -> {
                if (isDown && event.repeatCount == 0) {
                    interactionTick++
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }
                true
            }
            else -> false
        }
    }

    DisposableEffect(tvFocusController) {
        val interceptor: (KeyEvent) -> Boolean = { ev -> latestFuKeyHandler(ev) }
        tvFocusController.activeKeyInterceptor = interceptor
        onDispose {
            if (tvFocusController.activeKeyInterceptor === interceptor) {
                tvFocusController.activeKeyInterceptor = null
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    keepScreenOn = true
                    isLongClickable = false
                    isHapticFeedbackEnabled = false
                    setOnLongClickListener { true }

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
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        setSupportMultipleWindows(false)
                        javaScriptCanOpenWindowsAutomatically = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        userAgentString = userAgentString
                            .replace("; wv", "")
                            .replace("Version/4.0 ", "")
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                            if (newProgress >= 85) {
                                isLoading = false
                            }
                        }

                        override fun onShowCustomView(
                            view: View?,
                            callback: CustomViewCallback?
                        ) {
                            if (view != null) {
                                customFullscreenView = view
                                customViewCallback = callback
                                activity?.requestedOrientation =
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                super.onShowCustomView(view, callback)
                            }
                        }

                        override fun onHideCustomView() {
                            customFullscreenView = null
                            customViewCallback?.onCustomViewHidden()
                            customViewCallback = null
                        }
                    }

                    fun isPinnedPlay4uUrl(candidateUrl: String?): Boolean {
                        if (candidateUrl.isNullOrBlank()) return false
                        if (candidateUrl == "about:blank") return true
                        val targetUri = Uri.parse(currentStreamUrl.trim())
                        val candidateUri = Uri.parse(candidateUrl.trim())
                        val targetHost = targetUri.host?.lowercase()?.removePrefix("www.").orEmpty()
                        val candidateHost = candidateUri.host?.lowercase()?.removePrefix("www.").orEmpty()
                        val targetPath = targetUri.path?.trimEnd('/')?.lowercase().orEmpty()
                        val candidatePath = candidateUri.path?.trimEnd('/')?.lowercase().orEmpty()
                        return candidateHost == targetHost &&
                            targetPath.isNotBlank() &&
                            candidatePath == targetPath
                    }

                    fun injectPageGuards(webView: WebView?) {
                        val expectedPath = Uri.parse(currentStreamUrl.trim())
                            .path
                            ?.trimEnd('/')
                            ?.lowercase()
                            .orEmpty()
                        val escapedPath = expectedPath.replace("'", "\\'")
                        val js = """
                            (function() {
                              var expected = '$escapedPath';
                              function isAllowed(u) {
                                if (!u || !expected) return true;
                                try {
                                  var parsed = new URL(String(u), window.location.href);
                                  var host = parsed.hostname.toLowerCase().replace(/^www\./, '');
                                  var path = parsed.pathname.replace(/\/+$/, '').toLowerCase();
                                  return host === 'play4u.org' && path === expected;
                                } catch (e) {
                                  return false;
                                }
                              }
                              if (expected && !window.__play4uUrlPinned) {
                                window.__play4uUrlPinned = true;
                                var origPush = history.pushState ? history.pushState.bind(history) : null;
                                var origReplace = history.replaceState ? history.replaceState.bind(history) : null;
                                if (origPush) {
                                  history.pushState = function(state, title, url) {
                                    if (url && !isAllowed(url)) return;
                                    return origPush(state, title, url);
                                  };
                                }
                                if (origReplace) {
                                  history.replaceState = function(state, title, url) {
                                    if (url && !isAllowed(url)) return;
                                    return origReplace(state, title, url);
                                  };
                                }
                              }
                              if (!window.__play4uNoLongPress) {
                                window.__play4uNoLongPress = true;
                                window.addEventListener('contextmenu', function(e) {
                                  e.preventDefault();
                                  e.stopPropagation();
                                }, true);
                                window.addEventListener('selectstart', function(e) {
                                  e.preventDefault();
                                }, true);
                                var style = document.createElement('style');
                                style.textContent = '* { -webkit-touch-callout: none !important; -webkit-user-select: none !important; user-select: none !important; }';
                                (document.head || document.documentElement).appendChild(style);
                              }
                            })();
                        """.trimIndent()
                        webView?.evaluateJavascript(js, null)
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: Bitmap?
                        ) {
                            super.onPageStarted(view, url, favicon)
                            hasError = false
                            injectPageGuards(view)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            injectPageGuards(view)
                            isLoading = false
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                isLoading = false
                                hasError = true
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val reqUrl = request?.url?.toString().orEmpty()
                            if (request?.isForMainFrame == true) {
                                // Strictly keep main frame pinned to https://play4u.org/<imdbId>;
                                // block redirects or navigation to https://play4u.org/, /watch/<imdbId>, or external hosts.
                                return !isPinnedPlay4uUrl(reqUrl)
                            }
                            return false
                        }
                    }

                    webViewRef = this
                }
            },
            update = { webView ->
                val loadedTag = webView.tag as? String
                if (loadedTag != streamUrl) {
                    webView.tag = streamUrl
                    isLoading = true
                    hasError = false
                    loadProgress = 10
                    webView.loadUrl(streamUrl)
                }
            },
            onRelease = { webView ->
                runCatching {
                    webView.stopLoading()
                    webView.onPause()
                    webView.loadUrl("about:blank")
                    webView.destroy()
                }
                if (webViewRef === webView) {
                    webViewRef = null
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Native HTML5 Fullscreen view container if inner player triggers fullscreen
        if (customFullscreenView != null) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = true
                        isLongClickable = false
                        isHapticFeedbackEnabled = false
                        setOnLongClickListener { true }
                    }
                },
                update = { container ->
                    container.keepScreenOn = keepDisplayOn
                    val fsView = customFullscreenView
                    if (fsView != null) {
                        if (container.childCount != 1 || container.getChildAt(0) !== fsView) {
                            container.removeAllViews()
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            container.addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                        fsView.keepScreenOn = keepDisplayOn
                        fsView.isLongClickable = false
                        fsView.isHapticFeedbackEnabled = false
                        fsView.setOnLongClickListener { true }
                    } else if (container.childCount > 0) {
                        container.removeAllViews()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Loading overlay
        if (isLoading && !hasError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(
                        color = PlayerFuYellow,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(42.dp)
                    )
                    Text(
                        text = "Loading PlayerFU…",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    LinearProgressIndicator(
                        progress = { (loadProgress.coerceIn(5, 100)) / 100f },
                        color = PlayerFuYellow,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .width(160.dp)
                            .height(3.dp)
                    )
                }
            }
        }

        // Error fallback card
        if (hasError) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 360.dp),
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF121318),
                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Unable to Load PlayerFU",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = "Could not load the stream page. Check your connection and try again.",
                        color = Color(0xFFA1A1AA),
                        fontSize = 12.sp
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { closePlayerFu() },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text("Close", color = Color.White, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                hasError = false
                                isLoading = true
                                webViewRef?.loadUrl(streamUrl)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PlayerFuYellow,
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Retry", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Floating Fullscreen Controls (collapsible so touch input reaches the WebView player unobstructed)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (headerExpanded) {
                Surface(
                    color = Color(0xFF0E1015).copy(alpha = 0.82f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FuGlassIconButton(
                            onClick = { closePlayerFu() },
                            modifier = Modifier.testTag("playerfu_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close PlayerFU",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title.ifBlank { "Now Playing" },
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "PlayerFU • Fullscreen",
                                color = PlayerFuYellow,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        FuGlassIconButton(
                            onClick = {
                                interactionTick++
                                hasError = false
                                isLoading = true
                                webViewRef?.loadUrl(currentStreamUrl)
                            },
                            modifier = Modifier.testTag("playerfu_reload_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        FuGlassIconButton(
                            onClick = {
                                interactionTick++
                                activity?.requestedOrientation = if (isLandscape) {
                                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            },
                            modifier = Modifier.testTag("playerfu_rotate_button")
                        ) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Default.StayCurrentPortrait else Icons.Default.ScreenRotation,
                                contentDescription = "Rotate screen",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        FuGlassIconButton(
                            onClick = { headerExpanded = false },
                            modifier = Modifier.testTag("playerfu_collapse_controls")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Hide bar",
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { closePlayerFu() },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("playerfu_mini_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close PlayerFU",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            interactionTick++
                            headerExpanded = true
                        },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("playerfu_expand_controls_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = "Show PlayerFU controls",
                                tint = PlayerFuYellow,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FuGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .tvFocusTarget(
                label = "Player Control",
                category = "BUTTON",
                shape = CircleShape,
                scaleOnFocus = 1.1f
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}
