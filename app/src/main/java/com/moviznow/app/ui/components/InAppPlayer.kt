package com.moviznow.app.ui.components

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.graphics.toRect
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil.compose.AsyncImage
import com.google.android.gms.cast.framework.CastContext
import com.moviznow.app.R
import com.moviznow.app.data.download.DownloadedMediaMatcher
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.extractor.StreamExtractor
import com.moviznow.app.data.model.CandidateLink
import com.moviznow.app.data.model.EpisodeItem
import com.moviznow.app.data.model.InAppPlaybackSession
import com.moviznow.app.data.model.PlayerQualityOption
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.download.InAppDownloadManager
import com.moviznow.app.data.player.DialogueBoostMode
import com.moviznow.app.data.player.MovizPlaybackService
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.LinkSlotDescriptor
import com.moviznow.app.data.util.LinkSlotScope
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.data.util.ZipPackManager
import com.moviznow.app.ui.components.player.PLAYER_SPEED_OPTIONS
import com.moviznow.app.ui.components.player.PlayerControlsOverlay
import com.moviznow.app.ui.components.player.PlayerHudType
import com.moviznow.app.ui.components.player.PlayerPopupMode
import com.moviznow.app.ui.components.player.PlayerPopupOverlay
import com.moviznow.app.ui.components.player.PlayerTrackOption
import com.moviznow.app.ui.components.player.extractAudioTrackOptions
import com.moviznow.app.ui.components.player.extractSubtitleTrackOptions
import com.moviznow.app.ui.components.player.extractVideoTrackOptions
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.ObsidianBorder
import com.moviznow.app.ui.theme.ObsidianElevated
import com.moviznow.app.ui.theme.VipGold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val ACTION_PIP_CONTROL = "com.moviznow.app.ACTION_PIP_CONTROL"
private const val EXTRA_PIP_CONTROL_TYPE = "pip_control_type"
private const val PIP_CONTROL_PLAY = 1
private const val PIP_CONTROL_PAUSE = 2
private const val PIP_CONTROL_REWIND = 3
private const val PIP_CONTROL_FORWARD = 4

private enum class GestureDragMode {
    NONE,
    BRIGHTNESS,
    VOLUME
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

private fun readInitialBrightness(context: Context, window: Window?): Float {
    val winBrightness = window?.attributes?.screenBrightness ?: -1f
    if (winBrightness in 0f..1f) return winBrightness.coerceIn(0.01f, 1f)
    return try {
        val sys = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        (sys / 255f).coerceIn(0.01f, 1f)
    } catch (_: Exception) {
        0.5f
    }
}

private fun applyWindowBrightness(window: Window?, fraction: Float) {
    if (window == null) return
    val lp = window.attributes
    lp.screenBrightness = fraction.coerceIn(0.01f, 1f)
    window.attributes = lp
}

private fun safePipAspectRatio(videoWidth: Int, videoHeight: Int): Rational {
    if (videoWidth <= 0 || videoHeight <= 0) return Rational(16, 9)
    val ratio = videoWidth.toFloat() / videoHeight.toFloat()
    return when {
        ratio > 2.35f -> Rational(235, 100)
        ratio < (1f / 2.35f) -> Rational(100, 235)
        else -> Rational(videoWidth, videoHeight)
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun buildPipRemoteActions(
    context: Context,
    isPlaying: Boolean
): List<RemoteAction> {
    fun actionIntent(controlType: Int, requestCode: Int): PendingIntent {
        val intent = Intent(ACTION_PIP_CONTROL).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_PIP_CONTROL_TYPE, controlType)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val rewindAction = RemoteAction(
        Icon.createWithResource(context, R.drawable.ic_pip_replay_10),
        "Rewind 10s",
        "Rewind 10 seconds",
        actionIntent(PIP_CONTROL_REWIND, 301)
    )
    val playPauseAction = if (isPlaying) {
        RemoteAction(
            Icon.createWithResource(context, R.drawable.ic_pip_pause),
            "Pause",
            "Pause playback",
            actionIntent(PIP_CONTROL_PAUSE, 302)
        )
    } else {
        RemoteAction(
            Icon.createWithResource(context, R.drawable.ic_pip_play),
            "Play",
            "Resume playback",
            actionIntent(PIP_CONTROL_PLAY, 303)
        )
    }
    val forwardAction = RemoteAction(
        Icon.createWithResource(context, R.drawable.ic_pip_forward_10),
        "Forward 10s",
        "Forward 10 seconds",
        actionIntent(PIP_CONTROL_FORWARD, 304)
    )
    return listOf(rewindAction, playPauseAction, forwardAction)
}

private fun buildCastFriendlyMediaItem(
    url: String,
    contentIdKey: String,
    title: String,
    posterUrl: String?
): MediaItem {
    val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
    val mimeType = when {
        cleanPath.endsWith(".m3u8") || cleanPath.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
        cleanPath.endsWith(".mpd") || cleanPath.contains(".mpd") -> MimeTypes.APPLICATION_MPD
        cleanPath.endsWith(".ism") || cleanPath.contains(".ism/") -> MimeTypes.APPLICATION_SS
        cleanPath.endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
        cleanPath.endsWith(".webm") -> MimeTypes.VIDEO_WEBM
        cleanPath.endsWith(".mp4") || cleanPath.endsWith(".m4v") -> MimeTypes.VIDEO_MP4
        else -> null
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .apply {
            if (!posterUrl.isNullOrBlank()) {
                setArtworkUri(Uri.parse(posterUrl))
            }
        }
        .build()
    val subtitleConfigs = rememberLocalSubtitleConfigs(url)
    return MediaItem.Builder()
        .setMediaId(contentIdKey)
        .setUri(url)
        .apply {
            if (mimeType != null) setMimeType(mimeType)
            if (subtitleConfigs.isNotEmpty()) {
                setSubtitleConfigurations(subtitleConfigs)
            }
        }
        .setMediaMetadata(metadata)
        .build()
}

private fun rememberLocalSubtitleConfigs(url: String): List<MediaItem.SubtitleConfiguration> {
    if (!url.startsWith("file://", ignoreCase = true)) return emptyList()
    val videoPath = runCatching { Uri.parse(url).path }.getOrNull() ?: return emptyList()
    val videoFile = File(videoPath)
    val parent = videoFile.parentFile ?: return emptyList()
    if (!parent.exists()) return emptyList()
    val base = videoFile.nameWithoutExtension
    val subSpecs = listOf(
        "srt" to MimeTypes.APPLICATION_SUBRIP,
        "vtt" to MimeTypes.TEXT_VTT,
        "ass" to MimeTypes.TEXT_SSA,
        "ssa" to MimeTypes.TEXT_SSA
    )
    return subSpecs.mapNotNull { (ext, subMime) ->
        val subFile = File(parent, "$base.$ext")
        if (subFile.exists() && subFile.length() > 0L) {
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
                .setMimeType(subMime)
                .setLanguage("und")
                .setLabel("Subtitles ($ext)")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        } else null
    }
}

private fun readConnectedCastDeviceName(context: Context): String? {
    return runCatching {
        CastContext.getSharedInstance(context).sessionManager.currentCastSession?.castDevice?.friendlyName
    }.getOrNull()
}

private fun isPixeldrainStreamUrl(url: String): Boolean {
    val lower = url.trim().lowercase()
    return lower.contains("pixeldrain.") ||
        lower.contains("pixeldra.in") ||
        lower.contains("pixel.drain")
}

private fun classifyFallbackServerPriority(cand: CandidateLink): Int {
    val t = cand.text.lowercase()
    val u = cand.url.lowercase()
    return when {
        t.contains("fslv2") || t.contains("fsl v2") || u.contains("fslv2") || u.contains("hub3") -> 0
        t.contains("fsl") || u.contains("fsl") || u.contains("r2.cloudflarestorage") || u.contains("r2.dev") -> 1
        else -> 2
    }
}

private fun friendlyFallbackServerLabel(cand: CandidateLink): String {
    return when (classifyFallbackServerPriority(cand)) {
        0 -> "FSLv2"
        1 -> "FSL"
        else -> cand.text.ifBlank { "Mirror Server" }
    }
}

private fun pickBestFallbackServer(
    candidates: List<CandidateLink>,
    excludedUrls: Set<String>
): CandidateLink? {
    return candidates
        .filter { cand ->
            val u = cand.url.trim()
            u.isNotBlank() &&
                u !in excludedUrls &&
                HubcloudExtractor.isDirectPlayableUrl(u) &&
                !isPixeldrainStreamUrl(u) &&
                !cand.text.contains("pixeldrain", ignoreCase = true) &&
                !cand.text.contains("pixelserver", ignoreCase = true)
        }
        .sortedBy { classifyFallbackServerPriority(it) }
        .firstOrNull()
}

@OptIn(UnstableApi::class)
@Composable
fun InAppPlayer(
    visible: Boolean = true,
    title: String = "",
    streamUrl: String = "",
    session: InAppPlaybackSession? = null,
    onMarkEpisodeWatched: (String) -> Unit = {},
    onClose: () -> Unit
) {
    val resolvedIncomingUrl = session?.streamUrl?.ifBlank { streamUrl } ?: streamUrl
    val resolvedIncomingTitle = session?.title?.ifBlank { title } ?: title

    var cachedUrl by remember { mutableStateOf(resolvedIncomingUrl) }
    var cachedTitle by remember { mutableStateOf(resolvedIncomingTitle) }
    var cachedSession by remember { mutableStateOf(session) }
    if (visible && resolvedIncomingUrl.isNotBlank()) {
        cachedUrl = resolvedIncomingUrl
        cachedTitle = resolvedIncomingTitle
        cachedSession = session
    }

    val initialUrl = if (resolvedIncomingUrl.isNotBlank()) resolvedIncomingUrl else cachedUrl
    val initialTitle = if (resolvedIncomingTitle.isNotBlank()) resolvedIncomingTitle else cachedTitle
    val activeSession = session ?: cachedSession

    // Hosted inside the Activity window (instead of a separate Dialog window) so Android
    // Picture-in-Picture seamlessly shrinks the video surface into the floating PiP window.
    AnimatedVisibility(
        visible = visible && resolvedIncomingUrl.isNotBlank(),
        enter = fadeIn(tween(180)),
        exit = if (activeSession?.zipFilePath?.isNotBlank() == true) {
            ExitTransition.None
        } else {
            fadeOut(tween(150))
        },
        modifier = Modifier.fillMaxSize()
    ) {
        InAppPlayerContent(
            initialUrl = initialUrl,
            initialTitle = initialTitle,
            session = activeSession,
            onMarkEpisodeWatched = onMarkEpisodeWatched,
            onRequestClose = onClose
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InAppPlayerContent(
    initialUrl: String,
    initialTitle: String,
    session: InAppPlaybackSession?,
    onMarkEpisodeWatched: (String) -> Unit,
    onRequestClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findComponentActivity() }
    val dialogWindow = remember(activity) { activity?.window }
    val isPipSupported = remember(activity) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            activity != null &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    var isInPipMode by remember(activity) {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                activity?.isInPictureInPictureMode == true
        )
    }
    var videoBoundsRect by remember { mutableStateOf<Rect?>(null) }
    var videoAspectWidth by remember { mutableIntStateOf(16) }
    var videoAspectHeight by remember { mutableIntStateOf(9) }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp > configuration.screenHeightDp
    val viewConfig = LocalViewConfiguration.current

    // Key used for saving/resuming playback progress regardless of quality or server switches
    val initialContentKey = remember(session?.contentKey, initialTitle) {
        session?.contentKey?.takeIf { it.isNotBlank() }
            ?: PlaybackProgressStore.fallbackTitleKey(initialTitle)
    }

    // Active playback state (mutable for in-player quality, server, & episode switches)
    var currentContentKey by remember(initialContentKey) { mutableStateOf(initialContentKey) }
    var currentSeasonNumber by remember(session) { mutableStateOf(session?.seasonNumber) }
    var currentEpisode by remember(session) { mutableStateOf(session?.episode) }
    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var currentTitle by remember(initialTitle) { mutableStateOf(initialTitle) }
    var currentSelectedLinkId by remember(session) { mutableStateOf(session?.selectedLinkId.orEmpty()) }
    var currentQualityBadge by remember(session) {
        mutableStateOf(session?.selectedQualityLabel.orEmpty())
    }
    var currentCandidates by remember(session) {
        mutableStateOf(session?.candidates.orEmpty())
    }
    var qualityOptionsState by remember(session) {
        mutableStateOf(session?.qualityOptions.orEmpty())
    }

    var isSwitchingQuality by remember { mutableStateOf(false) }
    var isSwitchingEpisode by remember { mutableStateOf(false) }
    var activePopup by remember { mutableStateOf(PlayerPopupMode.NONE) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }

    // Playback progress & states (never fabricate currentPositionMs ahead of real player position)
    val initialSavedProgress = remember(initialContentKey) {
        PlaybackProgressStore.getProgress(context, initialContentKey)
    }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPositionMs by remember(initialContentKey) {
        mutableLongStateOf(0L)
    }
    var durationMs by remember(initialContentKey) {
        mutableLongStateOf(initialSavedProgress?.durationMs ?: 0L)
    }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Pending resume target & verification state for detecting server-side seek/stream failures
    var pendingSeekMs by remember(initialContentKey) {
        mutableLongStateOf(initialSavedProgress?.positionMs ?: 0L)
    }
    var failedServerUrls by remember(currentContentKey, currentSelectedLinkId) {
        mutableStateOf(emptySet<String>())
    }
    var autoSwitchRecoveryActive by remember(currentContentKey, currentSelectedLinkId) {
        mutableStateOf(false)
    }
    var seekVerifyTargetMs by remember(currentContentKey) { mutableLongStateOf(-1L) }
    var seekVerifyOriginMs by remember(currentContentKey) { mutableLongStateOf(0L) }
    var seekVerifyRequestedAtMs by remember(currentContentKey) { mutableLongStateOf(0L) }
    var resumedBannerMs by remember(initialContentKey) {
        mutableStateOf(initialSavedProgress?.positionMs?.takeIf { it > 3_000L })
    }
    var isSubtitlesManuallyOff by remember {
        mutableStateOf(!PlaybackProgressStore.getSubtitlesEnabled(context))
    }
    var lastLoadedContentKey by remember { mutableStateOf("") }
    var failedSubtitleTrackKeys by remember(currentUrl) { mutableStateOf<Set<String>>(emptySet()) }
    var hasAppliedGlobalAudioForUrl by remember(currentUrl) { mutableStateOf(false) }
    var hasAppliedGlobalSubtitleForUrl by remember(currentUrl) { mutableStateOf(false) }
    var seenSubtitleCueForCurrentTrack by remember { mutableStateOf(false) }
    var hasWorkedSubtitleOnceForUrl by remember(currentUrl) { mutableStateOf(false) }
    var hasCheckedSubtitleAutoSwitchForUrl by remember(currentUrl) { mutableStateOf(false) }

    // Speed state (supports both popup multi-speed choice and hold-to-2x)
    var playbackSpeed by remember {
        mutableFloatStateOf(PlaybackProgressStore.getPreferredPlaybackSpeed(context))
    }
    var speedBeforeHold by remember { mutableFloatStateOf(playbackSpeed) }
    var isHolding2x by remember { mutableStateOf(false) }

    // Resize / aspect ratio mode
    var resizeModeIndex by remember { mutableIntStateOf(0) }
    val resizeModes = remember {
        listOf(
            ContentScale.Fit to "Fit",
            ContentScale.Crop to "Zoom",
            ContentScale.FillBounds to "Stretch"
        )
    }
    val (activeContentScale, activeResizeLabel) = resizeModes[resizeModeIndex]

    // Track options from Player
    var audioTrackOptions by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var subtitleTrackOptions by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var videoTrackOptions by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var hasAdaptiveVideoOverride by remember { mutableStateOf(false) }
    var latestTracks by remember { mutableStateOf(Tracks.EMPTY) }

    // Gesture HUD state
    var hudType by remember { mutableStateOf(PlayerHudType.NONE) }
    var hudBrightness by remember { mutableFloatStateOf(readInitialBrightness(context, dialogWindow)) }
    var hudVolume by remember {
        mutableFloatStateOf(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
        )
    }
    var isScrubbingProgressBar by remember { mutableStateOf(false) }
    var doubleTapDeltaSec by remember { mutableIntStateOf(0) }
    var hudHideJob by remember { mutableStateOf<Job?>(null) }
    var doubleTapResetJob by remember { mutableStateOf<Job?>(null) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }

    // Universal keyboard shortcut state & feedback HUD
    val tvFocusController = LocalTvFocusController.current
    val playPauseFocusRequester = remember { FocusRequester() }
    var shortcutFeedbackText by remember { mutableStateOf<String?>(null) }
    var shortcutFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var preMuteVolumeIndex by remember(maxVolume) {
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableIntStateOf(if (currentVol > 0) currentVol else (maxVolume / 2).coerceAtLeast(1))
    }
    var lastSelectedSubtitleTrack by remember { mutableStateOf<PlayerTrackOption?>(null) }

    // Connect MediaController to MovizPlaybackService (hosts CastPlayer wrapping ExoPlayer)
    var activePlayer by remember { mutableStateOf<Player?>(null) }
    var playbackDeviceInfo by remember { mutableStateOf<DeviceInfo?>(null) }
    var castDeviceName by remember { mutableStateOf<String?>(null) }
    val isCastingRemote = playbackDeviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
    val dialogueBoostMode by MovizPlaybackService.dialogueBoostMode.collectAsState()

    LaunchedEffect(context) {
        MovizPlaybackService.syncDialogueBoostFromPrefs(context)
    }

    DisposableEffect(context) {
        val sessionToken = SessionToken(context, ComponentName(context, MovizPlaybackService::class.java))
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                runCatching {
                    val controller = controllerFuture.get()
                    activePlayer = controller
                    playbackDeviceInfo = controller.deviceInfo
                    if (controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                        castDeviceName = readConnectedCastDeviceName(context)
                    }
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        onDispose {
            activePlayer = null
            MediaController.releaseFuture(controllerFuture)
        }
    }

    fun showShortcutFeedback(message: String) {
        shortcutFeedbackText = message
        shortcutFeedbackJob?.cancel()
        shortcutFeedbackJob = scope.launch {
            delay(1600L)
            shortcutFeedbackText = null
        }
    }

    fun dialogueBoostFeedbackLabel(mode: DialogueBoostMode): String = when (mode) {
        DialogueBoostMode.OFF -> "Dialogue Booster: Off"
        DialogueBoostMode.CLEAR -> "Dialogue Booster: Clear Voice"
        DialogueBoostMode.HIGH -> "Dialogue Booster: High Boost"
    }

    fun applyDialogueBoostMode(mode: DialogueBoostMode) {
        if (isCastingRemote) {
            showShortcutFeedback("Dialogue Booster applies to device audio only")
            return
        }
        MovizPlaybackService.setDialogueBoostMode(context, mode)
        showShortcutFeedback(dialogueBoostFeedbackLabel(mode))
    }

    fun cycleDialogueBoost() {
        if (isCastingRemote) {
            showShortcutFeedback("Dialogue Booster applies to device audio only")
            return
        }
        val next = MovizPlaybackService.cycleDialogueBoostMode(context)
        showShortcutFeedback(dialogueBoostFeedbackLabel(next))
    }

    fun realPlaybackPositionMs(player: Player?): Long {
        if (player == null || player.playbackState == Player.STATE_IDLE) {
            return currentPositionMs.coerceAtLeast(0L)
        }
        return player.currentPosition.coerceAtLeast(0L)
    }

    fun switchToStreamPreservingProgress(
        newUrl: String,
        newTitle: String? = null,
        newQualityBadge: String? = null,
        newLinkId: String? = null,
        newCandidates: List<CandidateLink>? = null,
        overrideTargetPositionMs: Long? = null
    ) {
        val savedPos = (overrideTargetPositionMs ?: realPlaybackPositionMs(activePlayer)).coerceAtLeast(0L)
        val savedDur = (activePlayer?.duration ?: durationMs).coerceAtLeast(durationMs).coerceAtLeast(0L)
        if (savedPos > 0L) {
            PlaybackProgressStore.saveProgress(context, currentContentKey, savedPos, savedDur)
            pendingSeekMs = savedPos
        } else {
            pendingSeekMs = 0L
        }
        seekVerifyTargetMs = -1L
        if (newTitle != null) currentTitle = newTitle
        if (newQualityBadge != null) currentQualityBadge = newQualityBadge
        if (newLinkId != null) currentSelectedLinkId = newLinkId
        if (newCandidates != null) currentCandidates = newCandidates
        activePopup = PlayerPopupMode.NONE
        currentUrl = newUrl
    }

    fun resolveAvailableCandidates(): List<CandidateLink> {
        if (currentCandidates.isNotEmpty()) return currentCandidates
        val activeOpt = qualityOptionsState.firstOrNull { it.id == currentSelectedLinkId }
            ?: qualityOptionsState.firstOrNull { opt ->
                opt.candidates.any { it.url == currentUrl } || opt.resolvedUrl == currentUrl
            }
        if (activeOpt != null) {
            if (activeOpt.candidates.isNotEmpty()) return activeOpt.candidates
            val cached = StreamExtractor.getCachedExtraction(activeOpt.rawUrl)
            if (cached != null && cached.candidates.isNotEmpty()) return cached.candidates
        }
        return emptyList()
    }

    fun tryAutoSwitchFromPixeldrain(
        reason: String,
        desiredPositionMs: Long
    ): Boolean {
        val activeUrlTrimmed = currentUrl.trim()
        val canRecover = isPixeldrainStreamUrl(activeUrlTrimmed) || autoSwitchRecoveryActive
        if (!canRecover) return false

        val nextExcluded = failedServerUrls + activeUrlTrimmed
        val fallback = pickBestFallbackServer(
            candidates = resolveAvailableCandidates(),
            excludedUrls = nextExcluded
        ) ?: return false

        failedServerUrls = nextExcluded
        autoSwitchRecoveryActive = true
        val serverLabel = friendlyFallbackServerLabel(fallback)
        val safeDesired = desiredPositionMs.coerceAtLeast(0L)

        seekVerifyTargetMs = -1L
        errorMessage = null
        isBuffering = true
        showShortcutFeedback("$reason • Switching to $serverLabel")

        switchToStreamPreservingProgress(
            newUrl = fallback.url,
            overrideTargetPositionMs = safeDesired
        )
        return true
    }

    fun verifyActiveSeekResult(player: Player) {
        val target = seekVerifyTargetMs
        if (target < 0L) return

        val actualPos = player.currentPosition.coerceAtLeast(0L)
        val elapsed = System.currentTimeMillis() - seekVerifyRequestedAtMs
        val significantJump = abs(target - seekVerifyOriginMs) > 5_000L

        if (player.playbackState == Player.STATE_READY &&
            !player.isCurrentMediaItemSeekable &&
            significantJump
        ) {
            seekVerifyTargetMs = -1L
            if (!isScrubbingProgressBar) currentPositionMs = actualPos
            if (!tryAutoSwitchFromPixeldrain("Pixeldrain cannot seek", target)) {
                showShortcutFeedback("This server does not support seeking")
            }
            return
        }

        if (player.playbackState == Player.STATE_BUFFERING && elapsed > 8_000L) {
            if (tryAutoSwitchFromPixeldrain("Pixeldrain stalled", target)) {
                return
            }
        }

        if (player.playbackState == Player.STATE_READY && elapsed >= 600L) {
            val landedNearTarget = actualPos in (target - 5_000L)..(target + 20_000L)
            if (landedNearTarget) {
                if (elapsed >= 1_100L || (player.isPlaying && elapsed >= 900L)) {
                    seekVerifyTargetMs = -1L
                    autoSwitchRecoveryActive = false
                }
            } else if (significantJump) {
                seekVerifyTargetMs = -1L
                if (!isScrubbingProgressBar) currentPositionMs = actualPos
                if (!tryAutoSwitchFromPixeldrain("Pixeldrain seek failed", target)) {
                    showShortcutFeedback("Server could not jump to selected time")
                }
            } else {
                seekVerifyTargetMs = -1L
            }
        }
    }

    // Series episode helpers, S#E# badge, auto-watched detection, & next episode lookup
    val isFullSeasonMkv = session?.isFullSeasonMkv == true
    val latestOnMarkEpisodeWatched by rememberUpdatedState(onMarkEpisodeWatched)
    var markedWatchedKeys by remember { mutableStateOf(emptySet<String>()) }

    val currentEpisodeBadge = remember(currentSeasonNumber, currentEpisode, currentTitle, currentUrl, isFullSeasonMkv) {
        if (isFullSeasonMkv) return@remember ""
        val sNum = currentSeasonNumber
        val epNum = currentEpisode?.episodeNumber
        if (sNum != null && epNum != null && epNum > 0) {
            val sPad = sNum.coerceAtLeast(0).toString().padStart(2, '0')
            val ePad = epNum.coerceAtLeast(0).toString().padStart(2, '0')
            "S${sPad}E${ePad}"
        } else {
            val m = Regex("""(?i)\bS(\d{1,2})\s*[._-]?\s*E(\d{1,3})\b""").find("$currentTitle $currentUrl")
            if (m != null) {
                val s = (m.groupValues[1].toIntOrNull() ?: 1).toString().padStart(2, '0')
                val e = (m.groupValues[2].toIntOrNull() ?: 1).toString().padStart(2, '0')
                "S${s}E${e}"
            } else ""
        }
    }

    fun resolveCurrentEpisodeWatchKey(): String? {
        if (isFullSeasonMkv) return null
        val sNum = currentSeasonNumber
        val eNum = currentEpisode?.episodeNumber
        val cid = session?.content?.id?.trim()
        if (!cid.isNullOrBlank() && !cid.startsWith("zippack_") && sNum != null && eNum != null && eNum > 0) {
            return "${cid}_s${sNum}_e${eNum}"
        }
        val epKeyMatch = Regex("""^ep_(.+)_s(\d+)_e(\d+)$""").find(currentContentKey.trim())
        if (epKeyMatch != null) {
            val kCid = epKeyMatch.groupValues[1]
            val kS = epKeyMatch.groupValues[2].toIntOrNull()
            val kE = epKeyMatch.groupValues[3].toIntOrNull()
            if (!kCid.startsWith("zippack_") && kS != null && kE != null && kE > 0) {
                return "${kCid}_s${kS}_e${kE}"
            }
        }
        return null
    }

    fun maybeMarkCurrentEpisodeWatched(posMs: Long, durMs: Long, isEnded: Boolean) {
        val watchKey = resolveCurrentEpisodeWatchKey() ?: return
        if (watchKey in markedWatchedKeys) return
        val reachedEnd = isEnded || (
            durMs > 60_000L && (
                posMs >= durMs - 12_000L ||
                    posMs.toDouble() / durMs.toDouble() >= 0.97
                )
            )
        if (reachedEnd) {
            markedWatchedKeys = markedWatchedKeys + watchKey
            latestOnMarkEpisodeWatched(watchKey)
        }
    }

    val hasSeriesEpisodes = remember(session?.content, isFullSeasonMkv) {
        val c = session?.content
        !isFullSeasonMkv && c != null && c.type.equals("series", ignoreCase = true) && c.seasons.isNotEmpty()
    }
    val nextEpisodePair = remember(session?.content, isFullSeasonMkv, currentSeasonNumber, currentEpisode, session?.accessibleSeasonNumbers) {
        if (isFullSeasonMkv) return@remember null
        val c = session?.content
        val sNum = currentSeasonNumber
        val epNum = currentEpisode?.episodeNumber
        if (c != null && c.type.equals("series", ignoreCase = true) && sNum != null && epNum != null) {
            PlaybackProgressStore.resolveNextEpisode(
                content = c,
                currentSeasonNumber = sNum,
                currentEpisodeNumber = epNum,
                accessibleSeasonNumbers = session.accessibleSeasonNumbers
            )
        } else null
    }
    val nextEpisodeLabel = remember(nextEpisodePair) {
        nextEpisodePair?.let { (ns, ne) ->
            val sTag = ns.seasonNumber.toString().padStart(2, '0')
            val eTag = ne.episodeNumber.toString().padStart(2, '0')
            val clean = ne.title.trim().takeIf {
                it.isNotBlank() && !ContentFormatters.isGenericEpisodeTitle(it)
            }
            if (clean != null) "S${sTag}E${eTag} • $clean" else "S${sTag}E${eTag}"
        }.orEmpty()
    }
    var upNextDismissedForKey by remember { mutableStateOf(false) }
    var upNextEndedWaiting by remember { mutableStateOf(false) }
    var upNextEndedCountdownSec by remember { mutableIntStateOf(4) }
    LaunchedEffect(currentContentKey) {
        upNextDismissedForKey = false
        upNextEndedWaiting = false
        upNextEndedCountdownSec = 4
    }

    fun switchToEpisode(
        targetSeason: SeasonItem,
        targetEpisode: EpisodeItem,
        isAutoNext: Boolean
    ) {
        val contentItem = session?.content ?: return
        val zipFilePath = session.zipFilePath.trim()
        if (zipFilePath.isNotBlank()) {
            val encodedEntryName = targetEpisode.links
                .firstOrNull { it.url.startsWith("zipentry://") }
                ?.url
                ?.removePrefix("zipentry://")
                ?.let { Uri.decode(it) }
            val matchedZipEntry = session.zipEntries.firstOrNull {
                encodedEntryName != null && it.entryName == encodedEntryName
            } ?: session.zipEntries.firstOrNull {
                it.seasonNumber == targetSeason.seasonNumber && it.episodeNumber == targetEpisode.episodeNumber
            }
            if (matchedZipEntry == null) {
                showShortcutFeedback("Episode not found inside ZIP")
                return
            }

            if (!isAutoNext) {
                val prevPos = (activePlayer?.currentPosition ?: currentPositionMs).coerceAtLeast(currentPositionMs).coerceAtLeast(0L)
                val prevDur = (activePlayer?.duration ?: durationMs).coerceAtLeast(durationMs).coerceAtLeast(0L)
                if (prevPos > 0L) {
                    PlaybackProgressStore.saveProgress(context, currentContentKey, prevPos, prevDur)
                    maybeMarkCurrentEpisodeWatched(prevPos, prevDur, isEnded = false)
                }
            }

            val resolvedQuality = ContentFormatters.extractCleanZipQuality(
                qualityLabel = session.zipQualityLabel,
                rawFileName = matchedZipEntry.fileName
            ).ifBlank {
                ContentFormatters.resolvePlaybackQuality(session.zipQualityLabel, contentItem.quality)
            }.ifBlank { matchedZipEntry.extension.ifBlank { "Offline" } }
            val newTitle = ContentFormatters.formatSeriesEpisodePlaybackTitle(
                seriesTitle = contentItem.title,
                seasonNumber = targetSeason.seasonNumber,
                episodeNumber = targetEpisode.episodeNumber,
                episodeTitle = targetEpisode.title,
                quality = resolvedQuality
            )
            val newContentKey = PlaybackProgressStore.episodeKey(
                contentItem.id,
                targetSeason.seasonNumber,
                targetEpisode.episodeNumber
            )
            if (!contentItem.id.startsWith("zippack_")) {
                PlaybackProgressStore.saveLastSeriesEpisode(
                    context = context,
                    contentId = contentItem.id,
                    seasonNumber = targetSeason.seasonNumber,
                    episodeNumber = targetEpisode.episodeNumber
                )
            }

            fun applyZipEpisodeFile(outFile: File) {
                val fileUri = Uri.fromFile(outFile).toString()
                val savedEpProg = if (isAutoNext) {
                    null
                } else {
                    PlaybackProgressStore.getProgress(context, newContentKey)
                }
                val resumeMs = savedEpProg?.positionMs ?: 0L
                pendingSeekMs = resumeMs
                seekVerifyTargetMs = -1L
                failedServerUrls = emptySet()
                autoSwitchRecoveryActive = false
                resumedBannerMs = if (!isAutoNext && resumeMs > 3_000L) resumeMs else null
                currentPositionMs = 0L
                durationMs = savedEpProg?.durationMs ?: 0L
                bufferedPositionMs = 0L
                isSubtitlesManuallyOff = false
                errorMessage = null

                currentContentKey = newContentKey
                currentSeasonNumber = targetSeason.seasonNumber
                currentEpisode = targetEpisode
                currentTitle = newTitle
                currentQualityBadge = resolvedQuality
                currentSelectedLinkId = targetEpisode.links.firstOrNull()?.id.orEmpty()
                currentCandidates = emptyList()
                qualityOptionsState = listOf(
                    PlayerQualityOption(
                        id = currentSelectedLinkId.ifBlank { "zip_local" },
                        label = resolvedQuality,
                        qualityName = resolvedQuality,
                        sizeText = InAppDownloadManager.formatBytes(matchedZipEntry.uncompressedSize),
                        rawUrl = fileUri,
                        resolvedUrl = fileUri,
                        isDownloaded = true,
                        zipTaskId = session.zipTaskId,
                        zipFilePath = zipFilePath,
                        zipEntryName = matchedZipEntry.entryName,
                        zipQualityLabel = session.zipQualityLabel,
                        zipSeriesTitle = session.zipSeriesTitle.ifBlank { contentItem.title }
                    )
                )
                activePopup = PlayerPopupMode.NONE
                currentUrl = fileUri
            }

            val alreadyExtracted = matchedZipEntry.extractedFile?.takeIf { it.exists() && it.isFile && it.length() > 0L }
                ?: ZipPackManager.getExistingExtractedFile(context, session.zipTaskId, matchedZipEntry)
            if (alreadyExtracted != null) {
                val zipFileObj = File(zipFilePath)
                if (zipFileObj.exists() && zipFileObj.isFile) {
                    ZipPackManager.ensureSubtitleAndExportAsync(
                        context = context,
                        zipFile = zipFileObj,
                        entry = matchedZipEntry,
                        extractedFile = alreadyExtracted,
                        seriesTitle = session.zipSeriesTitle.ifBlank { contentItem.title },
                        qualityLabel = session.zipQualityLabel
                    )
                }
                applyZipEpisodeFile(alreadyExtracted)
                return
            }

            val zipFileObj = File(zipFilePath)
            if (!zipFileObj.exists() || !zipFileObj.isFile) {
                showShortcutFeedback("Episode file not found on disk")
                return
            }

            scope.launch {
                isSwitchingEpisode = true
                activePopup = PlayerPopupMode.NONE
                try {
                    val outFile = ZipPackManager.extractVideoEntry(
                        context = context,
                        zipFile = zipFileObj,
                        taskId = session.zipTaskId,
                        entry = matchedZipEntry,
                        seriesTitle = session.zipSeriesTitle.ifBlank { contentItem.title },
                        qualityLabel = session.zipQualityLabel
                    )
                    applyZipEpisodeFile(outFile)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    errorMessage = "Unable to unzip episode: ${e.localizedMessage ?: "Unknown error"}"
                } finally {
                    isSwitchingEpisode = false
                }
            }
            return
        }

        val validEpLinks = targetEpisode.links
            .filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }

        // Save progress of the episode we are leaving (unless auto-next already recorded completion)
        if (!isAutoNext) {
            val prevPos = (activePlayer?.currentPosition ?: currentPositionMs).coerceAtLeast(currentPositionMs).coerceAtLeast(0L)
            val prevDur = (activePlayer?.duration ?: durationMs).coerceAtLeast(durationMs).coerceAtLeast(0L)
            if (prevPos > 0L) {
                PlaybackProgressStore.saveProgress(context, currentContentKey, prevPos, prevDur)
                maybeMarkCurrentEpisodeWatched(prevPos, prevDur, isEnded = false)
            }
        }

        val chosenLink = PlaybackProgressStore.pickBestLinkForQuality(
            context = context,
            contentId = contentItem.id,
            links = validEpLinks,
            defaultContentQuality = contentItem.quality
        ) ?: validEpLinks.firstOrNull()

        val rawUrl = chosenLink?.url?.trim().orEmpty()
        val onlineQuality = if (chosenLink != null) {
            ContentFormatters.resolvePlaybackQuality(chosenLink.name, contentItem.quality)
                .ifBlank { chosenLink.name.ifBlank { "Standard" } }
        } else {
            contentItem.quality.ifBlank { "Standard" }
        }
        val newContentKey = PlaybackProgressStore.episodeKey(
            contentItem.id,
            targetSeason.seasonNumber,
            targetEpisode.episodeNumber
        )

        PlaybackProgressStore.saveLastSeriesEpisode(
            context = context,
            contentId = contentItem.id,
            seasonNumber = targetSeason.seasonNumber,
            episodeNumber = targetEpisode.episodeNumber
        )

        fun applyEpisodeStream(
            chosenUrl: String,
            effectiveQuality: String,
            effectiveLinkId: String,
            sortedCandidates: List<CandidateLink>,
            activeResult: com.moviznow.app.data.model.ExtractionResult?,
            localSources: List<com.moviznow.app.data.download.LocalMediaSource>
        ) {
            val savedEpProg = if (isAutoNext) {
                null
            } else {
                PlaybackProgressStore.getProgress(context, newContentKey)
            }
            val resumeMs = savedEpProg?.positionMs ?: 0L
            pendingSeekMs = resumeMs
            seekVerifyTargetMs = -1L
            failedServerUrls = emptySet()
            autoSwitchRecoveryActive = false
            resumedBannerMs = if (!isAutoNext && resumeMs > 3_000L) resumeMs else null
            currentPositionMs = 0L
            durationMs = savedEpProg?.durationMs ?: 0L
            bufferedPositionMs = 0L
            isSubtitlesManuallyOff = !PlaybackProgressStore.getSubtitlesEnabled(context)
            seenSubtitleCueForCurrentTrack = false
            errorMessage = null

            val epTitle = ContentFormatters.formatSeriesEpisodePlaybackTitle(
                seriesTitle = contentItem.title,
                seasonNumber = targetSeason.seasonNumber,
                episodeNumber = targetEpisode.episodeNumber,
                episodeTitle = targetEpisode.title,
                quality = effectiveQuality
            )
            currentContentKey = newContentKey
            currentSeasonNumber = targetSeason.seasonNumber
            currentEpisode = targetEpisode
            currentTitle = epTitle
            currentQualityBadge = effectiveQuality
            currentSelectedLinkId = effectiveLinkId
            currentCandidates = sortedCandidates

            val onlineOpts = validEpLinks.mapIndexed { idx, lk ->
                val epOrigIdx = targetEpisode.links.indexOf(lk).takeIf { it >= 0 } ?: idx
                val lkRaw = lk.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                val lkStableId = lk.id.ifBlank { "ep_${epOrigIdx}" }
                val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                    scope = LinkSlotScope.EPISODE,
                    link = lk,
                    fallbackIndex = epOrigIdx,
                    seasonNumber = targetSeason.seasonNumber,
                    episodeNumber = targetEpisode.episodeNumber
                )
                val cached = if (lkStableId == chosenLink?.id && activeResult != null) activeResult
                else StreamExtractor.getCachedSlotExtraction(contentItem.id, slot)
                    ?: if (lkRaw.isNotBlank()) StreamExtractor.getCachedExtraction(lkRaw) else null
                val qn = ContentFormatters.resolvePlaybackQuality(lk.name, contentItem.quality)
                    .ifBlank { lk.name.ifBlank { "Standard" } }
                val sz = if (lk.size.isNotBlank()) "${lk.size} ${lk.unit}".trim() else ""
                PlayerQualityOption(
                    id = lkStableId,
                    label = lk.name.ifBlank { qn },
                    qualityName = qn,
                    sizeText = sz,
                    rawUrl = lkRaw,
                    resolvedUrl = if (lkStableId == effectiveLinkId) chosenUrl else cached?.directUrl,
                    candidates = if (lkStableId == effectiveLinkId) sortedCandidates else cached?.candidates.orEmpty(),
                    slotScope = slot.scope.apiValue,
                    seasonNumber = slot.seasonNumber,
                    episodeNumber = slot.episodeNumber,
                    linkIndex = slot.linkIndex
                )
            }
            qualityOptionsState = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(onlineOpts, localSources)
            activePopup = PlayerPopupMode.NONE
            currentUrl = chosenUrl
        }

        scope.launch {
            val localSources = DownloadedMediaMatcher.findLocalSourcesForEpisode(
                context = context,
                content = contentItem,
                seasonNumber = targetSeason.seasonNumber,
                episode = targetEpisode
            )
            val bestLocal = DownloadedMediaMatcher.pickBestDownloadedSource(
                sources = localSources,
                context = context,
                contentId = contentItem.id
            )
            if (bestLocal?.fileUri != null) {
                val mergedTmp = DownloadedMediaMatcher.mergeDownloadedIntoQualityOptions(
                    onlineOptions = validEpLinks.mapIndexed { idx, lk ->
                        val epOrigIdx = targetEpisode.links.indexOf(lk).takeIf { it >= 0 } ?: idx
                        val lkRaw = lk.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                        val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                            scope = LinkSlotScope.EPISODE,
                            link = lk,
                            fallbackIndex = epOrigIdx,
                            seasonNumber = targetSeason.seasonNumber,
                            episodeNumber = targetEpisode.episodeNumber
                        )
                        val qn = ContentFormatters.resolvePlaybackQuality(lk.name, contentItem.quality)
                            .ifBlank { lk.name.ifBlank { "Standard" } }
                        PlayerQualityOption(
                            id = lk.id.ifBlank { "ep_${epOrigIdx}" },
                            label = lk.name.ifBlank { qn },
                            qualityName = qn,
                            rawUrl = lkRaw,
                            slotScope = slot.scope.apiValue,
                            seasonNumber = slot.seasonNumber,
                            episodeNumber = slot.episodeNumber,
                            linkIndex = slot.linkIndex
                        )
                    },
                    localSources = localSources
                )
                val matchedOpt = mergedTmp.firstOrNull {
                    it.resolvedUrl == bestLocal.fileUri ||
                        (it.isDownloaded && it.qualityName.equals(bestLocal.qualityName, ignoreCase = true))
                }
                applyEpisodeStream(
                    chosenUrl = bestLocal.fileUri,
                    effectiveQuality = bestLocal.qualityName.ifBlank { onlineQuality },
                    effectiveLinkId = matchedOpt?.id ?: "local_${bestLocal.id}",
                    sortedCandidates = emptyList(),
                    activeResult = null,
                    localSources = localSources
                )
                return@launch
            }

            if (chosenLink == null || !CatalogLinkSanitizer.hasPlayableLink(chosenLink)) {
                showShortcutFeedback("Episode stream is unavailable")
                return@launch
            }

            val chosenOrigIdx = targetEpisode.links.indexOf(chosenLink).takeIf { it >= 0 }
                ?: validEpLinks.indexOf(chosenLink).coerceAtLeast(0)
            val chosenStableId = chosenLink.id.ifBlank { "ep_${chosenOrigIdx}" }
            val chosenSlot = CatalogLinkSanitizer.buildSlotDescriptor(
                scope = LinkSlotScope.EPISODE,
                link = chosenLink,
                fallbackIndex = chosenOrigIdx,
                seasonNumber = targetSeason.seasonNumber,
                episodeNumber = targetEpisode.episodeNumber
            )
            val safeRawUrl = rawUrl.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()

            PlaybackProgressStore.savePreferredQuality(
                context = context,
                contentId = contentItem.id,
                qualityName = onlineQuality,
                linkId = chosenStableId
            )

            val cached = StreamExtractor.getCachedSlotExtraction(contentItem.id, chosenSlot)
                ?: if (safeRawUrl.isNotBlank()) StreamExtractor.getCachedExtraction(safeRawUrl) else null
            if (cached != null) {
                applyEpisodeStream(
                    chosenUrl = StreamExtractor.pickBestStreamUrl(cached, safeRawUrl),
                    effectiveQuality = onlineQuality,
                    effectiveLinkId = chosenStableId,
                    sortedCandidates = StreamExtractor.sortStreamCandidates(cached.candidates),
                    activeResult = cached,
                    localSources = localSources
                )
                return@launch
            }

            if (safeRawUrl.isNotBlank() && !HubcloudExtractor.isExtractablePageUrl(safeRawUrl)) {
                applyEpisodeStream(
                    chosenUrl = safeRawUrl,
                    effectiveQuality = onlineQuality,
                    effectiveLinkId = chosenStableId,
                    sortedCandidates = listOf(CandidateLink("Direct Stream", safeRawUrl)),
                    activeResult = null,
                    localSources = localSources
                )
                return@launch
            }

            isSwitchingEpisode = true
            activePopup = PlayerPopupMode.NONE
            val extracted = withContext(Dispatchers.IO) {
                StreamExtractor.extractCatalogSlot(contentItem.id, chosenSlot)
            }
            if (!StreamExtractor.hasValidExtractedStream(extracted, "")) {
                isSwitchingEpisode = false
                showShortcutFeedback(extracted.errorMessage?.takeIf { it.isNotBlank() } ?: "Unable to extract stream right now")
                return@launch
            }
            val sortedCands = StreamExtractor.sortStreamCandidates(extracted.candidates)
            val chosenUrl = StreamExtractor.pickBestStreamUrl(extracted, "")
            isSwitchingEpisode = false
            applyEpisodeStream(
                chosenUrl = chosenUrl,
                effectiveQuality = onlineQuality,
                effectiveLinkId = chosenStableId,
                sortedCandidates = sortedCands,
                activeResult = extracted,
                localSources = localSources
            )
        }
    }

    val latestContentKey by rememberUpdatedState(currentContentKey)
    val latestNextEpisodePair by rememberUpdatedState(nextEpisodePair)

    // Track state updates from MediaController / CastPlayer
    DisposableEffect(activePlayer) {
        val player = activePlayer ?: return@DisposableEffect onDispose {}
        playbackDeviceInfo = player.deviceInfo
        castDeviceName = if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
            readConnectedCastDeviceName(context)
        } else null
        latestTracks = player.currentTracks
        audioTrackOptions = extractAudioTrackOptions(player.currentTracks)
        subtitleTrackOptions = extractSubtitleTrackOptions(player.currentTracks)
        videoTrackOptions = extractVideoTrackOptions(player.currentTracks)
        if (player.videoSize.width > 0 && player.videoSize.height > 0) {
            videoAspectWidth = player.videoSize.width
            videoAspectHeight = player.videoSize.height
        }

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    val readyDur = player.duration.coerceAtLeast(0L)
                    if (readyDur > 0L) durationMs = readyDur
                    val realPos = player.currentPosition.coerceAtLeast(0L)
                    if (!isScrubbingProgressBar) {
                        currentPositionMs = realPos
                    }
                    if (pendingSeekMs > 0L) {
                        val target = if (readyDur > 0L) {
                            pendingSeekMs.coerceIn(0L, (readyDur - 1_000L).coerceAtLeast(0L))
                        } else {
                            pendingSeekMs
                        }
                        pendingSeekMs = 0L
                        if (target > 5_000L && !player.isCurrentMediaItemSeekable) {
                            if (!tryAutoSwitchFromPixeldrain("Pixeldrain cannot seek", target)) {
                                resumedBannerMs = null
                            }
                        } else if (abs(realPos - target) > 2_500L) {
                            seekVerifyTargetMs = target
                            seekVerifyOriginMs = realPos
                            seekVerifyRequestedAtMs = System.currentTimeMillis()
                            player.seekTo(target)
                            if (!isScrubbingProgressBar) {
                                currentPositionMs = player.currentPosition.coerceAtLeast(0L)
                            }
                        } else if (target > 5_000L) {
                            seekVerifyTargetMs = target
                            seekVerifyOriginMs = 0L
                            seekVerifyRequestedAtMs = System.currentTimeMillis()
                        }
                    }
                    verifyActiveSeekResult(player)
                } else if (playbackState == Player.STATE_ENDED) {
                    seekVerifyTargetMs = -1L
                    val dur = player.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
                    PlaybackProgressStore.saveProgress(
                        context = context,
                        contentKey = latestContentKey,
                        positionMs = dur,
                        durationMs = dur
                    )
                    maybeMarkCurrentEpisodeWatched(dur, dur, isEnded = true)
                    val upcoming = latestNextEpisodePair
                    if (upcoming != null && !upNextDismissedForKey) {
                        upNextEndedCountdownSec = 4
                        upNextEndedWaiting = true
                        controlsVisible = true
                    } else {
                        controlsVisible = true
                    }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val realPos = player.currentPosition.coerceAtLeast(0L)
                if (!isScrubbingProgressBar) {
                    currentPositionMs = realPos
                }
                verifyActiveSeekResult(player)
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && player.playbackState == Player.STATE_READY && seekVerifyTargetMs < 0L) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
                    if (pos > 0L) {
                        PlaybackProgressStore.saveProgress(context, latestContentKey, pos, dur)
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                latestTracks = tracks
                audioTrackOptions = extractAudioTrackOptions(tracks)
                subtitleTrackOptions = extractSubtitleTrackOptions(tracks)
                videoTrackOptions = extractVideoTrackOptions(tracks)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoAspectWidth = videoSize.width
                    videoAspectHeight = videoSize.height
                }
            }

            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                playbackDeviceInfo = deviceInfo
                castDeviceName = if (deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                    readConnectedCastDeviceName(context)
                } else null
                if (deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                    controlsVisible = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val resumeTarget = when {
                    seekVerifyTargetMs >= 0L -> seekVerifyTargetMs
                    pendingSeekMs > 0L -> pendingSeekMs
                    else -> realPlaybackPositionMs(player)
                }
                if (tryAutoSwitchFromPixeldrain("Pixeldrain server error", resumeTarget)) {
                    return
                }
                seekVerifyTargetMs = -1L
                autoSwitchRecoveryActive = false
                isBuffering = false
                errorMessage = error.localizedMessage ?: "Unable to stream from this server."
                controlsVisible = true
            }
        }
        player.addListener(listener)
        onDispose {
            val finalPos = realPlaybackPositionMs(player)
            val finalDur = player.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
            if (finalPos > 0L && player.playbackState != Player.STATE_IDLE) {
                PlaybackProgressStore.saveProgress(context, latestContentKey, finalPos, finalDur)
            }
            player.removeListener(listener)
            // Keep remote Cast playback running if user closed player UI; stop local playback cleanly
            if (player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                player.playWhenReady = false
                player.stop()
                player.clearMediaItems()
                MovizPlaybackService.clearCues()
            }
        }
    }

    // Load or switch MediaItem when activePlayer, currentUrl, or currentContentKey changes
    LaunchedEffect(activePlayer, currentUrl, currentContentKey) {
        val player = activePlayer ?: return@LaunchedEffect
        if (currentUrl.isBlank()) return@LaunchedEffect

        // If already casting this exact item remotely, attach without restarting playback
        val sameRemoteCastItem =
            player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE &&
                player.currentMediaItem?.mediaId == currentContentKey &&
                player.mediaItemCount > 0
        if (sameRemoteCastItem) {
            isBuffering = player.playbackState == Player.STATE_BUFFERING
            isPlaying = player.isPlaying
            durationMs = player.duration.coerceAtLeast(0L)
            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
            pendingSeekMs = 0L
            seekVerifyTargetMs = -1L
            return@LaunchedEffect
        }

        if (lastLoadedContentKey != currentContentKey) {
            lastLoadedContentKey = currentContentKey
            val subsEnabledGlobally = PlaybackProgressStore.getSubtitlesEnabled(context)
            isSubtitlesManuallyOff = !subsEnabledGlobally
            seenSubtitleCueForCurrentTrack = false
            hasWorkedSubtitleOnceForUrl = false
            hasCheckedSubtitleAutoSwitchForUrl = false
            MovizPlaybackService.clearCues()
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subsEnabledGlobally)
                .build()
        } else {
            seenSubtitleCueForCurrentTrack = false
            MovizPlaybackService.clearCues()
        }

        errorMessage = null
        isBuffering = true
        seekVerifyTargetMs = -1L
        val resolvedPoster = session?.content?.posterUrl?.takeIf { it.isNotBlank() } ?: session?.posterUrl
        val mediaItem = buildCastFriendlyMediaItem(
            url = currentUrl,
            contentIdKey = currentContentKey,
            title = currentTitle,
            posterUrl = resolvedPoster
        )
        val startPosMs = pendingSeekMs.coerceAtLeast(0L)
        if (startPosMs > 5_000L) {
            seekVerifyTargetMs = startPosMs
            seekVerifyOriginMs = 0L
            seekVerifyRequestedAtMs = System.currentTimeMillis()
        }
        player.setMediaItem(mediaItem, startPosMs)
        player.setPlaybackSpeed(if (isHolding2x) 2.0f else playbackSpeed)
        player.prepare()
        player.playWhenReady = true
    }

    // Periodically sync real player progress and persist watch duration against latestContentKey
    LaunchedEffect(activePlayer) {
        val player = activePlayer ?: return@LaunchedEffect
        var tick = 0
        while (isActive) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            val buf = player.bufferedPosition.coerceAtLeast(0L)
            if (dur > 0L) durationMs = dur
            bufferedPositionMs = buf
            isPlaying = player.isPlaying

            if (!isScrubbingProgressBar && player.playbackState != Player.STATE_IDLE) {
                currentPositionMs = pos
            }

            verifyActiveSeekResult(player)

            if (!isScrubbingProgressBar && seekVerifyTargetMs < 0L && pendingSeekMs <= 0L) {
                tick++
                if (tick % 6 == 0 && pos > 0L && player.playbackState == Player.STATE_READY) {
                    PlaybackProgressStore.saveProgress(context, latestContentKey, pos, dur)
                    maybeMarkCurrentEpisodeWatched(pos, dur, isEnded = false)
                }
            }
            delay(250L)
        }
    }

    // Auto-hide controls after inactivity while playing (paused while scrubbing progress bar)
    LaunchedEffect(
        controlsVisible,
        isPlaying,
        activePopup,
        isLocked,
        isScrubbingProgressBar,
        controlsInteractionTick
    ) {
        if (controlsVisible && isPlaying && activePopup == PlayerPopupMode.NONE && !isScrubbingProgressBar) {
            delay(if (isLocked) 2500L else 3500L)
            controlsVisible = false
        }
    }

    // Auto-hide "Resumed from ..." banner after 4.5s
    LaunchedEffect(resumedBannerMs) {
        if (resumedBannerMs != null) {
            delay(4500L)
            resumedBannerMs = null
        }
    }

    // Keep device screen awake & unlocked while playing or buffering video (disabled in PiP or when paused/errored)
    val keepDisplayOn = !isInPipMode &&
        errorMessage == null &&
        (isPlaying || isBuffering || isSwitchingQuality || isSwitchingEpisode || activePlayer?.playWhenReady == true)

    LaunchedEffect(keepDisplayOn, dialogWindow, view) {
        view.keepScreenOn = keepDisplayOn
        if (dialogWindow != null) {
            if (keepDisplayOn) {
                dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Immersive fullscreen system bars + restore brightness, keepScreenOn, bar contrast & orientation on exit
    LaunchedEffect(isInPipMode, dialogWindow, view, isLandscape) {
        if (!isInPipMode && dialogWindow != null) {
            WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
            @Suppress("DEPRECATION")
            dialogWindow.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            dialogWindow.navigationBarColor = AndroidColor.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dialogWindow.isNavigationBarContrastEnforced = false
                dialogWindow.isStatusBarContrastEnforced = false
            }
            val controller = WindowInsetsControllerCompat(dialogWindow, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(dialogWindow, activity, view) {
        @Suppress("DEPRECATION")
        val prevStatusBarColor = dialogWindow?.statusBarColor
        @Suppress("DEPRECATION")
        val prevNavigationBarColor = dialogWindow?.navigationBarColor
        val prevNavContrast = if (dialogWindow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            dialogWindow.isNavigationBarContrastEnforced
        } else null
        val prevStatusContrast = if (dialogWindow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            dialogWindow.isStatusBarContrastEnforced
        } else null
        val initController = if (dialogWindow != null) WindowInsetsControllerCompat(dialogWindow, view) else null
        val prevLightStatusBars = initController?.isAppearanceLightStatusBars
        val prevLightNavBars = initController?.isAppearanceLightNavigationBars

        if (dialogWindow != null) {
            WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
            @Suppress("DEPRECATION")
            dialogWindow.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            dialogWindow.navigationBarColor = AndroidColor.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dialogWindow.isNavigationBarContrastEnforced = false
                dialogWindow.isStatusBarContrastEnforced = false
            }
            val controller = WindowInsetsControllerCompat(dialogWindow, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            view.keepScreenOn = false
            if (dialogWindow != null) {
                dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                @Suppress("DEPRECATION")
                if (prevStatusBarColor != null) dialogWindow.statusBarColor = prevStatusBarColor
                @Suppress("DEPRECATION")
                if (prevNavigationBarColor != null) dialogWindow.navigationBarColor = prevNavigationBarColor
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (prevNavContrast != null) dialogWindow.isNavigationBarContrastEnforced = prevNavContrast
                    if (prevStatusContrast != null) dialogWindow.isStatusBarContrastEnforced = prevStatusContrast
                }
                val controller = WindowInsetsControllerCompat(dialogWindow, view)
                if (prevLightStatusBars != null) controller.isAppearanceLightStatusBars = prevLightStatusBars
                if (prevLightNavBars != null) controller.isAppearanceLightNavigationBars = prevLightNavBars
                controller.show(WindowInsetsCompat.Type.systemBars())
                val lp = dialogWindow.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                dialogWindow.attributes = lp
            }
            if (activity?.isChangingConfigurations != true) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    fun performSeekTo(targetMs: Long, saveProgressNow: Boolean = true) {
        val player = activePlayer ?: return
        val dur = player.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
        val safeTarget = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        val realPosBefore = player.currentPosition.coerceAtLeast(0L)
        pendingSeekMs = 0L

        if (player.playbackState == Player.STATE_READY &&
            !player.isCurrentMediaItemSeekable &&
            abs(safeTarget - realPosBefore) > 2_500L
        ) {
            currentPositionMs = realPosBefore
            if (!tryAutoSwitchFromPixeldrain("Pixeldrain cannot seek", safeTarget)) {
                showShortcutFeedback("This server does not support seeking")
            }
            return
        }

        if (abs(safeTarget - realPosBefore) > 5_000L) {
            seekVerifyTargetMs = safeTarget
            seekVerifyOriginMs = realPosBefore
            seekVerifyRequestedAtMs = System.currentTimeMillis()
        } else {
            seekVerifyTargetMs = -1L
        }

        player.seekTo(safeTarget)
        val updatedPos = player.currentPosition.coerceAtLeast(0L)
        currentPositionMs = updatedPos
        if (saveProgressNow && updatedPos > 0L && player.playbackState == Player.STATE_READY && seekVerifyTargetMs < 0L) {
            PlaybackProgressStore.saveProgress(context, latestContentKey, updatedPos, dur)
        }
    }

    fun closePlayer() {
        val player = activePlayer
        val pos = realPlaybackPositionMs(player)
        val dur = (player?.duration ?: durationMs).coerceAtLeast(durationMs).coerceAtLeast(0L)
        if (pos > 0L && player?.playbackState != Player.STATE_IDLE) {
            PlaybackProgressStore.saveProgress(context, latestContentKey, pos, dur)
            maybeMarkCurrentEpisodeWatched(pos, dur, isEnded = false)
        }
        if (player != null && player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE) {
            player.playWhenReady = false
            player.pause()
        }
        onRequestClose()
    }

    // Picture-in-Picture configuration, remote actions, lifecycle handling & user-leave fallback
    val shouldAutoEnterPip = isPipSupported &&
        !isCastingRemote &&
        errorMessage == null &&
        (isPlaying || (isBuffering && activePlayer?.playWhenReady == true))
    val latestShouldAutoEnterPip by rememberUpdatedState(shouldAutoEnterPip)

    @RequiresApi(Build.VERSION_CODES.O)
    fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(safePipAspectRatio(videoAspectWidth, videoAspectHeight))
            .setActions(buildPipRemoteActions(context, activePlayer?.isPlaying == true))
        val rect = videoBoundsRect
        if (rect != null && rect.width() > 0 && rect.height() > 0 && !isInPipMode) {
            builder.setSourceRectHint(rect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun enterPipNow() {
        if (!isPipSupported || isCastingRemote || activity == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activePopup = PlayerPopupMode.NONE
            controlsVisible = false
            hudType = PlayerHudType.NONE
            runCatching {
                activity.enterPictureInPictureMode(buildPipParams(latestShouldAutoEnterPip))
            }
        }
    }

    // Keep Android 12+ PiP params (autoEnter, aspectRatio, sourceRect, Play/Pause icon) synced
    LaunchedEffect(
        activity,
        isPipSupported,
        shouldAutoEnterPip,
        isPlaying,
        videoAspectWidth,
        videoAspectHeight,
        videoBoundsRect,
        isInPipMode
    ) {
        if (isPipSupported && activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                activity.setPictureInPictureParams(buildPipParams(shouldAutoEnterPip))
            }
        }
    }

    // Pre-Android 12 (API 26..30) auto-enter PiP on Home / App Switcher + BroadcastReceiver for PiP controls + Lifecycle
    DisposableEffect(activity, activePlayer, isPipSupported) {
        val pipModeListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            val entering = info.isInPictureInPictureMode
            isInPipMode = entering
            if (entering) {
                activePopup = PlayerPopupMode.NONE
                controlsVisible = false
                hudType = PlayerHudType.NONE
            } else {
                // If Activity is stopped (CREATED) when PiP ends, the user dismissed the PiP window ('X')
                if (activity != null && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    closePlayer()
                }
            }
        }

        val userLeaveListener = Runnable {
            if (isPipSupported &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                latestShouldAutoEnterPip &&
                activity != null &&
                !activity.isInPictureInPictureMode
            ) {
                activePopup = PlayerPopupMode.NONE
                controlsVisible = false
                hudType = PlayerHudType.NONE
                runCatching {
                    activity.enterPictureInPictureMode(buildPipParams(false))
                }
            }
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val player = activePlayer ?: return@LifecycleEventObserver
                val pos = realPlaybackPositionMs(player)
                val dur = player.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
                if (pos > 0L && player.playbackState != Player.STATE_IDLE) {
                    PlaybackProgressStore.saveProgress(context, latestContentKey, pos, dur)
                }
                if (player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                    player.pause()
                }
            }
        }

        val pipReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_PIP_CONTROL) return
                val player = activePlayer ?: return
                when (intent.getIntExtra(EXTRA_PIP_CONTROL_TYPE, 0)) {
                    PIP_CONTROL_PLAY -> {
                        if (player.playbackState == Player.STATE_ENDED) {
                            performSeekTo(0L, saveProgressNow = false)
                        }
                        player.play()
                    }
                    PIP_CONTROL_PAUSE -> {
                        player.pause()
                    }
                    PIP_CONTROL_REWIND -> {
                        val cur = player.currentPosition.coerceAtLeast(0L)
                        performSeekTo((cur - 10_000L).coerceAtLeast(0L))
                    }
                    PIP_CONTROL_FORWARD -> {
                        val cur = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.coerceAtLeast(durationMs)
                        val target = if (dur > 0L) (cur + 10_000L).coerceIn(0L, dur) else cur + 10_000L
                        performSeekTo(target)
                    }
                }
            }
        }

        if (activity != null) {
            activity.addOnPictureInPictureModeChangedListener(pipModeListener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S
            ) {
                activity.addOnUserLeaveHintListener(userLeaveListener)
            }
            activity.lifecycle.addObserver(lifecycleObserver)
        }
        if (isPipSupported) {
            ContextCompat.registerReceiver(
                context,
                pipReceiver,
                IntentFilter(ACTION_PIP_CONTROL),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        onDispose {
            if (isPipSupported) {
                runCatching { context.unregisterReceiver(pipReceiver) }
                if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        activity.setPictureInPictureParams(
                            PictureInPictureParams.Builder()
                                .setAutoEnterEnabled(false)
                                .build()
                        )
                    }
                }
            }
            if (activity != null) {
                activity.removeOnPictureInPictureModeChangedListener(pipModeListener)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                ) {
                    activity.removeOnUserLeaveHintListener(userLeaveListener)
                }
                activity.lifecycle.removeObserver(lifecycleObserver)
            }
        }
    }

    // Hardware back closes open popup first, otherwise closes player
    BackHandler(enabled = !isInPipMode) {
        if (activePopup != PlayerPopupMode.NONE) {
            activePopup = PlayerPopupMode.NONE
        } else {
            closePlayer()
        }
    }

    fun handleSelectQualityOption(option: PlayerQualityOption) {
        val matchingContent = session?.content
        if (matchingContent != null) {
            PlaybackProgressStore.savePreferredQuality(
                context = context,
                contentId = matchingContent.id,
                qualityName = option.qualityName,
                linkId = option.id
            )
        }
        val activeEp = currentEpisode
        val activeSNum = currentSeasonNumber
        val updatedTitle = if (matchingContent != null) {
            if (activeEp != null && activeSNum != null) {
                ContentFormatters.formatSeriesEpisodePlaybackTitle(
                    seriesTitle = matchingContent.title,
                    seasonNumber = activeSNum,
                    episodeNumber = activeEp.episodeNumber,
                    episodeTitle = activeEp.title,
                    quality = option.qualityName
                )
            } else if (activeSNum != null) {
                ContentFormatters.formatSeasonPackPlaybackTitle(
                    seriesTitle = matchingContent.title,
                    seasonNumber = activeSNum,
                    quality = option.qualityName
                )
            } else {
                ContentFormatters.formatMoviePlaybackTitle(
                    title = matchingContent.title,
                    year = matchingContent.year,
                    quality = option.qualityName
                )
            }
        } else {
            currentTitle
        }

        val readyUrl = option.resolvedUrl?.takeIf {
            val u = it.trim()
            u.isNotBlank() && (
                u.startsWith("file://", ignoreCase = true) ||
                    u.startsWith("content://", ignoreCase = true) ||
                    HubcloudExtractor.isDirectPlayableUrl(u)
                )
        }
        if (readyUrl != null) {
            failedServerUrls = emptySet()
            autoSwitchRecoveryActive = false
            switchToStreamPreservingProgress(
                newUrl = readyUrl,
                newTitle = updatedTitle,
                newQualityBadge = option.qualityName,
                newLinkId = option.id,
                newCandidates = if (option.isDownloaded) emptyList() else option.candidates.ifEmpty { currentCandidates }
            )
            return
        }

        // If this quality option points to a downloaded series/ZIP pack, use extracted file or extract lazily
        if (option.isDownloaded && (option.zipFilePath.isNotBlank() || option.zipTaskId.isNotBlank()) && option.zipEntryName.isNotBlank()) {
            scope.launch {
                isSwitchingQuality = true
                activePopup = PlayerPopupMode.NONE
                try {
                    val pathFile = File(option.zipFilePath)
                    val sTitle = option.zipSeriesTitle.ifBlank { matchingContent?.title.orEmpty() }
                    val qLabel = option.zipQualityLabel.ifBlank { option.qualityName }
                    val inspectRes = ZipPackManager.inspectTaskOrDirectory(
                        context = context,
                        pathFile = pathFile,
                        taskId = option.zipTaskId,
                        fallbackTitle = "$sTitle $qLabel",
                        seriesTitle = sTitle,
                        qualityLabel = qLabel
                    ) ?: ZipPackManager.getCachedInspectResult(
                        context = context,
                        zipFile = pathFile,
                        taskId = option.zipTaskId,
                        seriesTitle = sTitle,
                        qualityLabel = qLabel
                    ) ?: if (pathFile.exists() && pathFile.isFile) {
                        ZipPackManager.inspectZip(
                            context = context,
                            zipFile = pathFile,
                            taskId = option.zipTaskId,
                            fallbackTitle = "$sTitle $qLabel",
                            seriesTitle = sTitle,
                            qualityLabel = qLabel
                        )
                    } else null

                    val zipEntry = inspectRes?.videoEntries?.firstOrNull { it.entryName == option.zipEntryName }
                    if (zipEntry == null) {
                        isSwitchingQuality = false
                        showShortcutFeedback("Episode not found in downloaded series")
                        return@launch
                    }
                    val outFile = zipEntry.extractedFile?.takeIf { it.exists() && it.isFile && it.length() > 0L }
                        ?: ZipPackManager.getExistingExtractedFile(context, option.zipTaskId, zipEntry)
                        ?: if (pathFile.exists() && pathFile.isFile) {
                            ZipPackManager.extractVideoEntry(
                                context = context,
                                zipFile = pathFile,
                                taskId = option.zipTaskId,
                                entry = zipEntry,
                                seriesTitle = sTitle,
                                qualityLabel = qLabel
                            )
                        } else null

                    if (outFile == null) {
                        isSwitchingQuality = false
                        showShortcutFeedback("Downloaded episode file not found")
                        return@launch
                    }

                    val fileUri = Uri.fromFile(outFile).toString()
                    qualityOptionsState = qualityOptionsState.map {
                        if (it.id == option.id) it.copy(resolvedUrl = fileUri) else it
                    }
                    isSwitchingQuality = false
                    failedServerUrls = emptySet()
                    autoSwitchRecoveryActive = false
                    switchToStreamPreservingProgress(
                        newUrl = fileUri,
                        newTitle = updatedTitle,
                        newQualityBadge = option.qualityName,
                        newLinkId = option.id,
                        newCandidates = emptyList()
                    )
                } catch (ce: CancellationException) {
                    isSwitchingQuality = false
                    throw ce
                } catch (e: Exception) {
                    isSwitchingQuality = false
                    showShortcutFeedback("Failed to open downloaded quality: ${e.localizedMessage ?: "Error"}")
                }
            }
            return
        }

        val safeRawOptUrl = option.rawUrl.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
        if (safeRawOptUrl.isNotBlank() && !HubcloudExtractor.isExtractablePageUrl(safeRawOptUrl)) {
            qualityOptionsState = qualityOptionsState.map {
                if (it.id == option.id) it.copy(resolvedUrl = safeRawOptUrl) else it
            }
            failedServerUrls = emptySet()
            autoSwitchRecoveryActive = false
            switchToStreamPreservingProgress(
                newUrl = safeRawOptUrl,
                newTitle = updatedTitle,
                newQualityBadge = option.qualityName,
                newLinkId = option.id,
                newCandidates = listOf(CandidateLink("Direct Stream", safeRawOptUrl))
            )
            return
        }

        // Extract the selected quality link lazily via R2 catalog slot while preserving playback position
        scope.launch {
            val contentId = matchingContent?.id.orEmpty().trim()
            val useSlot = contentId.isNotBlank() && (
                option.slotScope.isNotBlank() || safeRawOptUrl.isBlank() || HubcloudExtractor.isExtractablePageUrl(option.rawUrl)
            )
            isSwitchingQuality = true
            activePopup = PlayerPopupMode.NONE
            val extracted = withContext(Dispatchers.IO) {
                if (useSlot) {
                    val scopeEnum = LinkSlotScope.entries.firstOrNull {
                        it.apiValue.equals(option.slotScope, ignoreCase = true)
                    } ?: when {
                        activeEp != null && activeSNum != null -> LinkSlotScope.EPISODE
                        activeSNum != null && session?.isFullSeasonMkv == true -> LinkSlotScope.MKV
                        else -> LinkSlotScope.MOVIE
                    }
                    val slot = LinkSlotDescriptor(
                        scope = scopeEnum,
                        seasonNumber = option.seasonNumber ?: activeSNum,
                        episodeNumber = option.episodeNumber ?: activeEp?.episodeNumber,
                        linkIndex = option.linkIndex,
                        linkId = option.id.takeIf { it.isNotBlank() },
                        linkName = option.label.takeIf { it.isNotBlank() },
                        isVcloudName = option.label.contains("vcloud", ignoreCase = true)
                    )
                    StreamExtractor.extractCatalogSlot(contentId, slot)
                } else {
                    StreamExtractor.extractStream(safeRawOptUrl)
                }
            }
            val validationOriginal = if (useSlot) "" else safeRawOptUrl
            if ((useSlot || HubcloudExtractor.isExtractablePageUrl(safeRawOptUrl)) &&
                !StreamExtractor.hasValidExtractedStream(extracted, validationOriginal)
            ) {
                isSwitchingQuality = false
                showShortcutFeedback(extracted.errorMessage?.takeIf { it.isNotBlank() } ?: "Unable to extract stream right now")
                return@launch
            }
            val sortedCandidates = StreamExtractor.sortStreamCandidates(extracted.candidates)
            val chosenUrl = StreamExtractor.pickBestStreamUrl(extracted, validationOriginal)

            // Update cached option in list so switching back later is instant
            qualityOptionsState = qualityOptionsState.map {
                if (it.id == option.id) {
                    it.copy(resolvedUrl = chosenUrl, candidates = sortedCandidates)
                } else it
            }
            isSwitchingQuality = false
            failedServerUrls = emptySet()
            autoSwitchRecoveryActive = false
            switchToStreamPreservingProgress(
                newUrl = chosenUrl,
                newTitle = updatedTitle,
                newQualityBadge = option.qualityName,
                newLinkId = option.id,
                newCandidates = sortedCandidates
            )
        }
    }

    fun applyTrackOverride(trackOption: PlayerTrackOption, enableTrackType: Int? = null) {
        val player = activePlayer ?: return
        val group = latestTracks.groups.getOrNull(trackOption.groupIndex) ?: return
        val builder = player.trackSelectionParameters.buildUpon()
        if (enableTrackType != null) {
            builder.setTrackTypeDisabled(enableTrackType, false)
        }
        builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackOption.trackIndex))
        player.trackSelectionParameters = builder.build()
    }

    val currentCueGroup by MovizPlaybackService.currentCues.collectAsState()
    val currentSelectedSubtitleOption = remember(subtitleTrackOptions) {
        subtitleTrackOptions.firstOrNull { it.isSelected }
    }
    val currentSelectedSubKey = currentSelectedSubtitleOption?.let { "${it.groupIndex}:${it.trackIndex}" }.orEmpty()

    LaunchedEffect(currentSelectedSubKey) {
        seenSubtitleCueForCurrentTrack = false
    }

    LaunchedEffect(currentCueGroup, currentSelectedSubKey) {
        if (currentSelectedSubKey.isNotBlank() && currentCueGroup.cues.any { !it.text.isNullOrBlank() }) {
            seenSubtitleCueForCurrentTrack = true
            hasWorkedSubtitleOnceForUrl = true
            hasCheckedSubtitleAutoSwitchForUrl = true
        }
    }

    // Apply remembered global audio language once audio tracks are discovered for this stream
    LaunchedEffect(activePlayer, currentUrl, audioTrackOptions) {
        val player = activePlayer ?: return@LaunchedEffect
        if (hasAppliedGlobalAudioForUrl || audioTrackOptions.isEmpty()) return@LaunchedEffect
        hasAppliedGlobalAudioForUrl = true
        val prefAudioLang = PlaybackProgressStore.getPreferredAudioLanguage(context)
        if (prefAudioLang.isBlank()) return@LaunchedEffect
        val matchedAudio = audioTrackOptions.firstOrNull {
            it.languageKey.equals(prefAudioLang, ignoreCase = true) ||
                it.label.equals(prefAudioLang, ignoreCase = true)
        }
        if (matchedAudio != null && !matchedAudio.isSelected) {
            applyTrackOverride(matchedAudio, enableTrackType = C.TRACK_TYPE_AUDIO)
        }
    }

    // Apply remembered global subtitles state + language (preferring text subtitle formats over bitmap PGS/VobSub)
    LaunchedEffect(activePlayer, currentUrl, subtitleTrackOptions, isSubtitlesManuallyOff) {
        val player = activePlayer ?: return@LaunchedEffect
        if (hasAppliedGlobalSubtitleForUrl || subtitleTrackOptions.isEmpty()) return@LaunchedEffect
        if (isSubtitlesManuallyOff || !PlaybackProgressStore.getSubtitlesEnabled(context)) {
            hasAppliedGlobalSubtitleForUrl = true
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            return@LaunchedEffect
        }
        hasAppliedGlobalSubtitleForUrl = true
        val prefSubLang = PlaybackProgressStore.getPreferredSubtitleLanguage(context)
        val candidates = subtitleTrackOptions.filterNot {
            failedSubtitleTrackKeys.contains("${it.groupIndex}:${it.trackIndex}")
        }
        val preferredMatches = if (prefSubLang.isNotBlank()) {
            candidates.filter {
                it.languageKey.equals(prefSubLang, ignoreCase = true) ||
                    it.label.equals(prefSubLang, ignoreCase = true)
            }
        } else emptyList()

        val chosen = preferredMatches.sortedByDescending { it.isTextFormat }.firstOrNull()
            ?: candidates.sortedByDescending { it.isTextFormat }.firstOrNull()

        if (chosen != null) {
            lastSelectedSubtitleTrack = chosen
            if (!chosen.isSelected) {
                applyTrackOverride(chosen, enableTrackType = C.TRACK_TYPE_TEXT)
            }
        }
    }

    // Check once on video play only: if initial subtitle track produces no cues, switch once to a working same-language track; once subtitles work or are manually changed, never auto-switch again
    LaunchedEffect(
        activePlayer,
        currentUrl,
        currentSelectedSubKey,
        hasAppliedGlobalSubtitleForUrl,
        hasWorkedSubtitleOnceForUrl,
        hasCheckedSubtitleAutoSwitchForUrl,
        seenSubtitleCueForCurrentTrack,
        isPlaying,
        isBuffering,
        isSubtitlesManuallyOff,
        subtitleTrackOptions
    ) {
        val activeTrack = currentSelectedSubtitleOption ?: return@LaunchedEffect
        if (!hasAppliedGlobalSubtitleForUrl ||
            hasWorkedSubtitleOnceForUrl ||
            hasCheckedSubtitleAutoSwitchForUrl ||
            isSubtitlesManuallyOff ||
            seenSubtitleCueForCurrentTrack ||
            !isPlaying ||
            isBuffering
        ) {
            return@LaunchedEffect
        }

        val sameLanguageAlternatives = subtitleTrackOptions.filter { cand ->
            val candKey = "${cand.groupIndex}:${cand.trackIndex}"
            candKey != currentSelectedSubKey &&
                !failedSubtitleTrackKeys.contains(candKey) &&
                (cand.languageKey.equals(activeTrack.languageKey, ignoreCase = true) ||
                    cand.label.equals(activeTrack.label, ignoreCase = true))
        }.sortedByDescending { it.isTextFormat }

        if (sameLanguageAlternatives.isEmpty()) return@LaunchedEffect

        // Give text tracks ~12s (or ~16s during very first studio intro) to emit at least one cue
        val thresholdMs = if (currentPositionMs < 20_000L) 16_000L else 11_000L
        var elapsed = 0L
        while (elapsed < thresholdMs) {
            delay(500L)
            if (seenSubtitleCueForCurrentTrack ||
                hasWorkedSubtitleOnceForUrl ||
                hasCheckedSubtitleAutoSwitchForUrl ||
                isSubtitlesManuallyOff
            ) {
                return@LaunchedEffect
            }
            if (isPlaying && !isBuffering) elapsed += 500L
        }

        hasCheckedSubtitleAutoSwitchForUrl = true

        if (!seenSubtitleCueForCurrentTrack && !hasWorkedSubtitleOnceForUrl && !isSubtitlesManuallyOff) {
            val nextWorking = sameLanguageAlternatives.firstOrNull() ?: return@LaunchedEffect
            failedSubtitleTrackKeys = failedSubtitleTrackKeys + currentSelectedSubKey
            seenSubtitleCueForCurrentTrack = false
            lastSelectedSubtitleTrack = nextWorking
            applyTrackOverride(nextWorking, enableTrackType = C.TRACK_TYPE_TEXT)
            showShortcutFeedback("Subtitles: Switched to working ${nextWorking.label} track")
        }
    }

    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var lastTapTimeMs by remember { mutableLongStateOf(0L) }
    var lastTapZone by remember { mutableIntStateOf(0) } // -1 left, 0 center, 1 right
    var pendingSingleTapJob by remember { mutableStateOf<Job?>(null) }

    fun markControlInteraction() {
        pendingSingleTapJob?.cancel()
        controlsInteractionTick++
    }

    fun triggerSeekByWithHud(deltaSec: Int) {
        val player = activePlayer ?: return
        val cur = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(durationMs)
        val target = if (dur > 0L) {
            (cur + deltaSec * 1000L).coerceIn(0L, dur)
        } else {
            (cur + deltaSec * 1000L).coerceAtLeast(0L)
        }
        performSeekTo(target)
        doubleTapDeltaSec = if ((deltaSec < 0 && doubleTapDeltaSec < 0) || (deltaSec > 0 && doubleTapDeltaSec > 0)) {
            doubleTapDeltaSec + deltaSec
        } else {
            deltaSec
        }
        doubleTapResetJob?.cancel()
        doubleTapResetJob = scope.launch {
            delay(850L)
            doubleTapDeltaSec = 0
        }
    }

    fun triggerVolumeStep(stepDelta: Int) {
        val currentIdx = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val targetIdx = (currentIdx + stepDelta).coerceIn(0, maxVolume)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
        if (targetIdx > 0) {
            preMuteVolumeIndex = targetIdx
        }
        hudVolume = targetIdx.toFloat() / maxVolume.toFloat()
        hudType = PlayerHudType.VOLUME
        hudHideJob?.cancel()
        hudHideJob = scope.launch {
            delay(900L)
            hudType = PlayerHudType.NONE
        }
    }

    fun triggerToggleMute() {
        val currentIdx = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val targetIdx = if (currentIdx > 0) {
            preMuteVolumeIndex = currentIdx
            0
        } else {
            preMuteVolumeIndex.coerceIn(1, maxVolume)
        }
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
        hudVolume = targetIdx.toFloat() / maxVolume.toFloat()
        hudType = PlayerHudType.VOLUME
        hudHideJob?.cancel()
        hudHideJob = scope.launch {
            delay(900L)
            hudType = PlayerHudType.NONE
        }
        showShortcutFeedback(if (targetIdx == 0) "Muted" else "Unmuted")
    }

    fun triggerToggleSubtitlesQuick() {
        val player = activePlayer ?: return
        val currentlySelected = subtitleTrackOptions.firstOrNull { it.isSelected }
        if (currentlySelected != null) {
            lastSelectedSubtitleTrack = currentlySelected
            isSubtitlesManuallyOff = true
            hasCheckedSubtitleAutoSwitchForUrl = true
            PlaybackProgressStore.setSubtitlesEnabled(context, false)
            MovizPlaybackService.clearCues()
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            showShortcutFeedback("Subtitles: Off")
        } else {
            val prefLang = PlaybackProgressStore.getPreferredSubtitleLanguage(context)
            val preferred = lastSelectedSubtitleTrack?.let { prev ->
                subtitleTrackOptions.firstOrNull {
                    it.groupIndex == prev.groupIndex && it.trackIndex == prev.trackIndex
                }
            } ?: prefLang.takeIf { it.isNotBlank() }?.let { lang ->
                subtitleTrackOptions
                    .filter { !failedSubtitleTrackKeys.contains("${it.groupIndex}:${it.trackIndex}") }
                    .filter { it.languageKey.equals(lang, ignoreCase = true) || it.label.equals(lang, ignoreCase = true) }
                    .sortedByDescending { it.isTextFormat }
                    .firstOrNull()
            } ?: subtitleTrackOptions
                .filter { !failedSubtitleTrackKeys.contains("${it.groupIndex}:${it.trackIndex}") }
                .sortedByDescending { it.isTextFormat }
                .firstOrNull()
            if (preferred != null) {
                isSubtitlesManuallyOff = false
                seenSubtitleCueForCurrentTrack = false
                hasCheckedSubtitleAutoSwitchForUrl = true
                PlaybackProgressStore.setSubtitlesEnabled(context, true)
                PlaybackProgressStore.savePreferredSubtitleLanguage(
                    context,
                    preferred.languageKey.ifBlank { preferred.label }
                )
                applyTrackOverride(preferred, enableTrackType = C.TRACK_TYPE_TEXT)
                lastSelectedSubtitleTrack = preferred
                showShortcutFeedback("Subtitles: ${preferred.label}")
            } else {
                showShortcutFeedback("No subtitles available")
            }
        }
    }

    fun triggerStepPlaybackSpeed(direction: Int) {
        val currentIdx = PLAYER_SPEED_OPTIONS.indexOfFirst { abs(it - playbackSpeed) < 0.01f }
            .takeIf { it >= 0 } ?: PLAYER_SPEED_OPTIONS.indexOf(1.0f)
        val nextIdx = (currentIdx + direction).coerceIn(0, PLAYER_SPEED_OPTIONS.lastIndex)
        val nextSpeed = PLAYER_SPEED_OPTIONS[nextIdx]
        playbackSpeed = nextSpeed
        PlaybackProgressStore.savePreferredPlaybackSpeed(context, nextSpeed)
        activePlayer?.setPlaybackSpeed(nextSpeed)
        showShortcutFeedback(if (nextSpeed == 1.0f) "Speed: 1.0x (Normal)" else "Speed: ${nextSpeed}x")
    }

    fun triggerJumpPercent(digit: Int) {
        val player = activePlayer ?: return
        val dur = player.duration.coerceAtLeast(durationMs)
        if (dur <= 0L) return
        val pct = digit * 10
        val target = ((dur * pct) / 100L).coerceIn(0L, dur)
        performSeekTo(target)
        showShortcutFeedback("Jump $pct% • ${PlaybackProgressStore.formatDurationMs(target)}")
    }

    val latestKeyHandler by rememberUpdatedState<(KeyEvent) -> Boolean> { event ->
        if (isInPipMode) return@rememberUpdatedState false
        if (event.isCtrlPressed || event.isMetaPressed) return@rememberUpdatedState false

        val keyCode = event.keyCode
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP
        if (!isDown && !isUp) return@rememberUpdatedState false

        // When screen is locked, prevent accidental playback shortcuts; U unlocks, other keys reveal Unlock pill
        if (isLocked) {
            if (keyCode == KeyEvent.KEYCODE_U) {
                if (isDown && event.repeatCount == 0) {
                    isLocked = false
                    controlsVisible = true
                    markControlInteraction()
                    showShortcutFeedback("Controls Unlocked")
                }
                return@rememberUpdatedState true
            }
            if (keyCode == KeyEvent.KEYCODE_SPACE ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_K
            ) {
                if (isDown && event.repeatCount == 0) {
                    controlsVisible = true
                    markControlInteraction()
                    showShortcutFeedback("Locked • Press U to unlock")
                }
                return@rememberUpdatedState true
            }
            return@rememberUpdatedState false
        }

        // Shortcuts sheet open: H / ? / Info / Space closes it cleanly; Up/Down scroll list
        if (activePopup == PlayerPopupMode.SHORTCUTS) {
            if (keyCode == KeyEvent.KEYCODE_H ||
                keyCode == KeyEvent.KEYCODE_SLASH ||
                keyCode == KeyEvent.KEYCODE_INFO ||
                keyCode == KeyEvent.KEYCODE_SPACE
            ) {
                if (isDown && event.repeatCount == 0) {
                    activePopup = PlayerPopupMode.NONE
                    markControlInteraction()
                }
                return@rememberUpdatedState true
            }
        }

        // Universal alphabet & media shortcuts (YouTube / Netflix / VLC / Plex standard)
        val digitValue = when (keyCode) {
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
            else -> -1
        }
        if (digitValue >= 0 && activePopup == PlayerPopupMode.NONE) {
            if (isDown && event.repeatCount == 0) {
                triggerJumpPercent(digitValue)
            }
            return@rememberUpdatedState true
        }

        when (keyCode) {
            KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (isDown && event.repeatCount == 0) {
                    val player = activePlayer
                    if (player != null) {
                        if (player.isPlaying) {
                            player.pause()
                            showShortcutFeedback("Paused")
                        } else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                            player.play()
                            showShortcutFeedback("Playing")
                        }
                    }
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_SPACE -> {
                if (activePopup == PlayerPopupMode.NONE) {
                    if (isDown && event.repeatCount == 0) {
                        val player = activePlayer
                        if (player != null) {
                            if (player.isPlaying) {
                                player.pause()
                                showShortcutFeedback("Paused")
                            } else {
                                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                                player.play()
                                showShortcutFeedback("Playing")
                            }
                        }
                        markControlInteraction()
                    }
                    true
                } else false
            }

            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (isDown && event.repeatCount == 0) {
                    activePlayer?.let { p ->
                        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
                        p.play()
                    }
                    showShortcutFeedback("Playing")
                }
                true
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (isDown && event.repeatCount == 0) {
                    activePlayer?.pause()
                    showShortcutFeedback("Paused")
                }
                true
            }

            KeyEvent.KEYCODE_J,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (isDown) {
                    triggerSeekByWithHud(-10)
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (isDown) {
                    triggerSeekByWithHud(10)
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_VOLUME_MUTE -> {
                if (isDown && event.repeatCount == 0) {
                    triggerToggleMute()
                }
                true
            }

            KeyEvent.KEYCODE_V -> {
                if (isDown && event.repeatCount == 0) {
                    cycleDialogueBoost()
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_PLUS,
            KeyEvent.KEYCODE_EQUALS,
            KeyEvent.KEYCODE_NUMPAD_ADD -> {
                if (isDown) {
                    triggerVolumeStep(1)
                }
                true
            }

            KeyEvent.KEYCODE_MINUS,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> {
                if (isDown) {
                    triggerVolumeStep(-1)
                }
                true
            }

            KeyEvent.KEYCODE_C -> {
                if (isDown && event.repeatCount == 0) {
                    if (event.isShiftPressed) {
                        activePopup = if (activePopup == PlayerPopupMode.SUBTITLES) PlayerPopupMode.NONE else PlayerPopupMode.SUBTITLES
                    } else {
                        triggerToggleSubtitlesQuick()
                    }
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_F -> {
                if (isDown && event.repeatCount == 0) {
                    resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size
                    showShortcutFeedback("Aspect: ${resizeModes[resizeModeIndex].second}")
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_R -> {
                if (isDown && event.repeatCount == 0) {
                    val toPortrait = isLandscape
                    activity?.requestedOrientation = if (toPortrait) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                    showShortcutFeedback(if (toPortrait) "Orientation: Portrait" else "Orientation: Landscape")
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_I -> {
                if (isDown && event.repeatCount == 0) {
                    if (isPipSupported && !isCastingRemote) {
                        enterPipNow()
                    } else {
                        showShortcutFeedback("Picture-in-Picture unavailable")
                    }
                }
                true
            }

            KeyEvent.KEYCODE_S -> {
                if (isDown && event.repeatCount == 0) {
                    activePopup = if (activePopup == PlayerPopupMode.SPEED) PlayerPopupMode.NONE else PlayerPopupMode.SPEED
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_Q -> {
                if (isDown && event.repeatCount == 0) {
                    activePopup = if (activePopup == PlayerPopupMode.QUALITY) PlayerPopupMode.NONE else PlayerPopupMode.QUALITY
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_A -> {
                if (isDown && event.repeatCount == 0) {
                    activePopup = if (activePopup == PlayerPopupMode.AUDIO) PlayerPopupMode.NONE else PlayerPopupMode.AUDIO
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_E -> {
                if (isDown && event.repeatCount == 0) {
                    if (hasSeriesEpisodes) {
                        activePopup = if (activePopup == PlayerPopupMode.EPISODES) PlayerPopupMode.NONE else PlayerPopupMode.EPISODES
                    } else {
                        showShortcutFeedback("No episodes for this title")
                    }
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_N,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (isDown && event.repeatCount == 0) {
                    val upcoming = nextEpisodePair
                    if (upcoming != null) {
                        showShortcutFeedback(if (nextEpisodeLabel.isNotBlank()) "Up Next: $nextEpisodeLabel" else "Next Episode")
                        switchToEpisode(upcoming.first, upcoming.second, isAutoNext = false)
                    } else {
                        showShortcutFeedback("No next episode")
                    }
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.KEYCODE_COMMA -> {
                if (isDown && event.repeatCount == 0) {
                    triggerStepPlaybackSpeed(-1)
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_RIGHT_BRACKET,
            KeyEvent.KEYCODE_PERIOD -> {
                if (isDown && event.repeatCount == 0) {
                    triggerStepPlaybackSpeed(1)
                    markControlInteraction()
                }
                true
            }

            KeyEvent.KEYCODE_MOVE_HOME -> {
                if (isDown && event.repeatCount == 0 && activePopup == PlayerPopupMode.NONE) {
                    resumedBannerMs = null
                    PlaybackProgressStore.clearProgress(context, currentContentKey)
                    performSeekTo(0L, saveProgressNow = false)
                    showShortcutFeedback("Restarted • 0:00")
                    markControlInteraction()
                }
                activePopup == PlayerPopupMode.NONE
            }

            KeyEvent.KEYCODE_H,
            KeyEvent.KEYCODE_SLASH,
            KeyEvent.KEYCODE_INFO -> {
                if (isDown && event.repeatCount == 0) {
                    activePopup = if (activePopup == PlayerPopupMode.SHORTCUTS) PlayerPopupMode.NONE else PlayerPopupMode.SHORTCUTS
                    markControlInteraction()
                }
                true
            }

            // Hidden-controls D-pad shortcuts: Left/Right seek, Up/Down volume, Enter reveals controls
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (activePopup == PlayerPopupMode.NONE && !controlsVisible) {
                    if (isDown) triggerSeekByWithHud(-10)
                    true
                } else {
                    if (isDown) markControlInteraction()
                    false
                }
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (activePopup == PlayerPopupMode.NONE && !controlsVisible) {
                    if (isDown) triggerSeekByWithHud(10)
                    true
                } else {
                    if (isDown) markControlInteraction()
                    false
                }
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (activePopup == PlayerPopupMode.NONE && !controlsVisible) {
                    if (isDown) triggerVolumeStep(1)
                    true
                } else {
                    if (isDown) markControlInteraction()
                    false
                }
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (activePopup == PlayerPopupMode.NONE && !controlsVisible) {
                    if (isDown) triggerVolumeStep(-1)
                    true
                } else {
                    if (isDown) markControlInteraction()
                    false
                }
            }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (activePopup == PlayerPopupMode.NONE && !controlsVisible) {
                    if (isDown && event.repeatCount == 0) {
                        controlsVisible = true
                        markControlInteraction()
                        scope.launch {
                            delay(80L)
                            runCatching { playPauseFocusRequester.requestFocus() }
                        }
                    }
                    true
                } else {
                    if (isDown) markControlInteraction()
                    false
                }
            }

            else -> false
        }
    }

    DisposableEffect(tvFocusController) {
        val interceptor: (KeyEvent) -> Boolean = { ev -> latestKeyHandler(ev) }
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
        // Video surface layer ONLY: receives background taps, double-tap seek, hold-2x, and
        // vertical brightness/volume swipes so clicks on PlayerControlsOverlay buttons never
        // trigger tap-to-hide behind them.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInWindow().toAndroidRectF().toRect()
                    if (rect.width() > 0 && rect.height() > 0) {
                        videoBoundsRect = rect
                    }
                }
                .onSizeChanged { surfaceSize = it }
                .pointerInput(isLocked, activePopup, durationMs, isInPipMode) {
                    val touchSlop = viewConfig.touchSlop
                    val topSystemEdgePx = 64.dp.toPx()
                    val bottomSystemEdgePx = 44.dp.toPx()
                    val sideSystemEdgePx = 24.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (activePopup != PlayerPopupMode.NONE || isInPipMode) return@awaitEachGesture

                    val downPos = down.position
                    val width = surfaceSize.width.coerceAtLeast(1).toFloat()
                    val height = surfaceSize.height.coerceAtLeast(1).toFloat()
                    val isSystemEdgeTouch =
                        downPos.y < topSystemEdgePx ||
                            downPos.y > (height - bottomSystemEdgePx) ||
                            downPos.x < sideSystemEdgePx ||
                            downPos.x > (width - sideSystemEdgePx)
                    if (isSystemEdgeTouch) {
                        return@awaitEachGesture
                    }

                    var dragMode = GestureDragMode.NONE
                    var totalDx = 0f
                    var totalDy = 0f
                    var startBrightness = readInitialBrightness(context, dialogWindow)
                    var startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()

                    var hold2xJob: Job? = if (!isLocked) {
                        scope.launch {
                            delay(320L)
                            speedBeforeHold = playbackSpeed
                            isHolding2x = true
                            activePlayer?.setPlaybackSpeed(2.0f)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    } else null

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break

                        // If user adds a second finger, cancel gesture cleanly
                        if (event.changes.count { it.pressed } > 1) {
                            hold2xJob?.cancel()
                            break
                        }

                        val stepDx = change.position.x - change.previousPosition.x
                        val stepDy = change.position.y - change.previousPosition.y
                        totalDx += stepDx
                        totalDy += stepDy

                        if (!isLocked && !isHolding2x && dragMode == GestureDragMode.NONE) {
                            if (hypot(totalDx, totalDy) > touchSlop) {
                                hold2xJob?.cancel()
                                hold2xJob = null
                                hudHideJob?.cancel()

                                // Only vertical swipe up/down adjusts brightness (left) or volume (right);
                                // horizontal slide on the video area does not seek (progress bar handles seek sliding).
                                if (abs(totalDy) > abs(totalDx)) {
                                    dragMode = if (downPos.x < width * 0.5f) {
                                        startBrightness = readInitialBrightness(context, dialogWindow)
                                        GestureDragMode.BRIGHTNESS
                                    } else {
                                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
                                        GestureDragMode.VOLUME
                                    }
                                }
                            }
                        }

                        when (dragMode) {
                            GestureDragMode.BRIGHTNESS -> {
                                if (change.positionChanged()) change.consume()
                                val deltaFraction = -totalDy / (height * 0.7f)
                                val newBrightness = (startBrightness + deltaFraction).coerceIn(0.01f, 1.0f)
                                hudBrightness = newBrightness
                                hudType = PlayerHudType.BRIGHTNESS
                                applyWindowBrightness(dialogWindow, newBrightness)
                            }
                            GestureDragMode.VOLUME -> {
                                if (change.positionChanged()) change.consume()
                                val deltaFraction = -totalDy / (height * 0.7f)
                                val newVol = (startVolume + deltaFraction).coerceIn(0f, 1f)
                                hudVolume = newVol
                                hudType = PlayerHudType.VOLUME
                                val targetIdx = (newVol * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
                            }
                            GestureDragMode.NONE -> Unit
                        }
                    }

                    hold2xJob?.cancel()

                    if (isHolding2x) {
                        isHolding2x = false
                        activePlayer?.setPlaybackSpeed(speedBeforeHold)
                    } else if (dragMode == GestureDragMode.BRIGHTNESS || dragMode == GestureDragMode.VOLUME) {
                        hudHideJob?.cancel()
                        hudHideJob = scope.launch {
                            delay(650L)
                            hudType = PlayerHudType.NONE
                        }
                    } else if (hypot(totalDx, totalDy) <= touchSlop) {
                        // Clean Tap: detect double-tap on left/right zones or single tap toggle
                        val now = System.currentTimeMillis()
                        val zone = when {
                            downPos.x < width * 0.36f -> -1
                            downPos.x > width * 0.64f -> 1
                            else -> 0
                        }
                        if (!isLocked && zone != 0 && (now - lastTapTimeMs) <= 280L && lastTapZone == zone) {
                            pendingSingleTapJob?.cancel()
                            lastTapTimeMs = now
                            val stepSec = if (zone < 0) -10 else 10
                            val player = activePlayer
                            val cur = (player?.currentPosition ?: currentPositionMs).coerceAtLeast(0L)
                            val dur = (player?.duration ?: durationMs).coerceAtLeast(durationMs)
                            val target = if (dur > 0L) (cur + stepSec * 1000L).coerceIn(0L, dur) else (cur + stepSec * 1000L).coerceAtLeast(0L)
                            performSeekTo(target)
                            doubleTapDeltaSec = if ((stepSec < 0 && doubleTapDeltaSec < 0) || (stepSec > 0 && doubleTapDeltaSec > 0)) {
                                doubleTapDeltaSec + stepSec
                            } else {
                                stepSec
                            }
                            doubleTapResetJob?.cancel()
                            doubleTapResetJob = scope.launch {
                                delay(750L)
                                doubleTapDeltaSec = 0
                            }
                        } else {
                            lastTapTimeMs = now
                            lastTapZone = zone
                            pendingSingleTapJob?.cancel()
                            if (zone == 0 || isLocked) {
                                controlsVisible = !controlsVisible
                            } else {
                                pendingSingleTapJob = scope.launch {
                                    delay(260L)
                                    controlsVisible = !controlsVisible
                                }
                            }
                        }
                    }
                }
            }
        ) {
            if (isCastingRemote) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val posterUrl = session?.content?.posterUrl
                    if (!posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = posterUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.22f)
                        )
                    }
                    Surface(
                        color = Color(0xFF0E1015).copy(alpha = 0.88f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .widthIn(max = 380.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Emerald500.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.5f)),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.CastConnected,
                                        contentDescription = "Casting active",
                                        tint = Emerald500,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Casting to ${castDeviceName ?: "External Device"}",
                                color = Color.White,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = currentTitle,
                                color = Color(0xFFD4D4D8),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                val cueGroup by MovizPlaybackService.currentCues.collectAsState()
                val subtitleBottomFraction = when {
                    isInPipMode -> 0.05f
                    controlsVisible && !isLocked -> 0.22f
                    else -> 0.07f
                }
                key(playbackDeviceInfo?.playbackType) {
                    ContentFrame(
                        player = activePlayer,
                        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                        contentScale = if (isInPipMode) ContentScale.Fit else activeContentScale,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AndroidView(
                    factory = { ctx ->
                        SubtitleView(ctx).apply {
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            isClickable = false
                            isFocusable = false
                            setApplyEmbeddedStyles(true)
                            setApplyEmbeddedFontSizes(true)
                            setUserDefaultTextSize()
                            setStyle(
                                CaptionStyleCompat(
                                    AndroidColor.WHITE,
                                    AndroidColor.TRANSPARENT,
                                    AndroidColor.TRANSPARENT,
                                    CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                    AndroidColor.BLACK,
                                    null
                                )
                            )
                        }
                    },
                    update = { subtitleView ->
                        subtitleView.setBottomPaddingFraction(subtitleBottomFraction)
                        subtitleView.setCues(if (isSubtitlesManuallyOff) emptyList() else cueGroup.cues)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties {
                        if (activePopup != PlayerPopupMode.NONE) {
                            canFocus = false
                        }
                    }
            ) {
            PlayerControlsOverlay(
                visible = controlsVisible,
                isLocked = isLocked,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
            isHolding2x = isHolding2x,
            isSwitchingQuality = isSwitchingQuality,
            isSwitchingEpisode = isSwitchingEpisode,
            isPopupOpen = activePopup != PlayerPopupMode.NONE,
            isCastingRemote = isCastingRemote,
            castDeviceName = castDeviceName,
            hasEpisodes = hasSeriesEpisodes,
            hasNextEpisode = nextEpisodePair != null,
            nextEpisodeLabel = nextEpisodeLabel,
            title = currentTitle,
            episodeBadge = currentEpisodeBadge,
            qualityBadge = currentQualityBadge,
            currentPositionMs = currentPositionMs,
            durationMs = durationMs,
            bufferedPositionMs = bufferedPositionMs,
            playbackSpeed = playbackSpeed,
            resizeModeLabel = activeResizeLabel,
            isLandscape = isLandscape,
            hasSubtitles = subtitleTrackOptions.any { it.isSelected },
            errorMessage = errorMessage,
            resumedFromMs = resumedBannerMs,
            hudType = hudType,
            hudBrightness = hudBrightness,
            hudVolume = hudVolume,
            doubleTapDeltaSec = doubleTapDeltaSec,
            onScrubbingChanged = { scrubbing ->
                isScrubbingProgressBar = scrubbing
                if (!scrubbing) markControlInteraction()
            },
            onBack = { closePlayer() },
            onTogglePlayPause = {
                markControlInteraction()
                val player = activePlayer ?: return@PlayerControlsOverlay
                if (player.isPlaying) {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                    }
                    player.play()
                }
            },
            onSeekTo = { target ->
                markControlInteraction()
                performSeekTo(target)
            },
            onSeekBy = { deltaMs ->
                markControlInteraction()
                val player = activePlayer
                val cur = (player?.currentPosition ?: currentPositionMs).coerceAtLeast(0L)
                val target = if (durationMs > 0L) (cur + deltaMs).coerceIn(0L, durationMs)
                else (cur + deltaMs).coerceAtLeast(0L)
                performSeekTo(target)
            },
            onToggleLock = {
                markControlInteraction()
                val nextLocked = !isLocked
                isLocked = nextLocked
                if (nextLocked) {
                    activePopup = PlayerPopupMode.NONE
                    controlsVisible = false
                } else {
                    controlsVisible = true
                }
            },
            onToggleRotate = {
                markControlInteraction()
                activity?.requestedOrientation = if (isLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            },
            onCycleResizeMode = {
                markControlInteraction()
                resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size
            },
            isPipSupported = isPipSupported,
            onEnterPip = {
                markControlInteraction()
                enterPipNow()
            },
            onOpenEpisodesPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.EPISODES
            },
            onPlayNextEpisode = {
                markControlInteraction()
                nextEpisodePair?.let { (ns, ne) ->
                    switchToEpisode(ns, ne, isAutoNext = false)
                }
            },
            onOpenSpeedPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.SPEED
            },
            onOpenQualityPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.QUALITY
            },
            onOpenAudioPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.AUDIO
            },
            onOpenSubtitlesPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.SUBTITLES
            },
            onOpenShortcutsPopup = {
                markControlInteraction()
                activePopup = PlayerPopupMode.SHORTCUTS
            },
            dialogueBoostMode = dialogueBoostMode,
            onCycleDialogueBoost = {
                markControlInteraction()
                cycleDialogueBoost()
            },
            shortcutFeedbackText = shortcutFeedbackText,
            playPauseFocusRequester = playPauseFocusRequester,
            onStartOver = {
                markControlInteraction()
                resumedBannerMs = null
                PlaybackProgressStore.clearProgress(context, currentContentKey)
                performSeekTo(0L, saveProgressNow = false)
            },
            onRetry = {
                markControlInteraction()
                errorMessage = null
                isBuffering = true
                val player = activePlayer ?: return@PlayerControlsOverlay
                val resolvedPoster = session?.content?.posterUrl?.takeIf { it.isNotBlank() } ?: session?.posterUrl
                val item = buildCastFriendlyMediaItem(
                    url = currentUrl,
                    contentIdKey = currentContentKey,
                    title = currentTitle,
                    posterUrl = resolvedPoster
                )
                val resumePos = currentPositionMs.coerceAtLeast(0L)
                pendingSeekMs = resumePos
                if (resumePos > 5_000L) {
                    seekVerifyTargetMs = resumePos
                    seekVerifyOriginMs = 0L
                    seekVerifyRequestedAtMs = System.currentTimeMillis()
                }
                player.setMediaItem(item, resumePos)
                player.prepare()
                player.playWhenReady = true
            }
        )
            }

            PlayerPopupOverlay(
                mode = activePopup,
                isLocked = isLocked,
                currentSpeed = playbackSpeed,
                qualityOptions = qualityOptionsState,
                selectedLinkId = currentSelectedLinkId,
                candidates = currentCandidates,
                activeUrl = currentUrl,
                videoTrackOptions = videoTrackOptions,
                hasAdaptiveVideoOverride = hasAdaptiveVideoOverride,
                audioTrackOptions = audioTrackOptions,
                subtitleTrackOptions = subtitleTrackOptions,
                isSwitchingQuality = isSwitchingQuality,
                isCastingRemote = isCastingRemote,
                dialogueBoostMode = dialogueBoostMode,
                onSelectDialogueBoostMode = { boostMode ->
                    markControlInteraction()
                    applyDialogueBoostMode(boostMode)
                },
                seriesContent = session?.content,
                currentSeasonNumber = currentSeasonNumber,
                currentEpisodeNumber = currentEpisode?.episodeNumber,
                accessibleSeasonNumbers = session?.accessibleSeasonNumbers,
                onSelectEpisode = { season, episode ->
                    switchToEpisode(season, episode, isAutoNext = false)
                },
                onSelectSpeed = { speed ->
                    playbackSpeed = speed
                    PlaybackProgressStore.savePreferredPlaybackSpeed(context, speed)
                    activePlayer?.setPlaybackSpeed(speed)
                },
                onSelectQualityOption = { opt -> handleSelectQualityOption(opt) },
                onSelectCandidate = { cand ->
                    failedServerUrls = emptySet()
                    autoSwitchRecoveryActive = false
                    switchToStreamPreservingProgress(newUrl = cand.url)
                },
                onSelectVideoTrackAuto = {
                    hasAdaptiveVideoOverride = false
                    val player = activePlayer ?: return@PlayerPopupOverlay
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .build()
                },
                onSelectVideoTrack = { track ->
                    hasAdaptiveVideoOverride = true
                    applyTrackOverride(track)
                },
                onSelectAudioTrack = { track ->
                    PlaybackProgressStore.savePreferredAudioLanguage(
                        context,
                        track.languageKey.ifBlank { track.label }
                    )
                    applyTrackOverride(track, enableTrackType = C.TRACK_TYPE_AUDIO)
                },
                onDisableSubtitles = {
                    val player = activePlayer ?: return@PlayerPopupOverlay
                    isSubtitlesManuallyOff = true
                    hasCheckedSubtitleAutoSwitchForUrl = true
                    PlaybackProgressStore.setSubtitlesEnabled(context, false)
                    MovizPlaybackService.clearCues()
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .build()
                },
                onSelectSubtitleTrack = { track ->
                    val key = "${track.groupIndex}:${track.trackIndex}"
                    failedSubtitleTrackKeys = failedSubtitleTrackKeys - key
                    isSubtitlesManuallyOff = false
                    seenSubtitleCueForCurrentTrack = false
                    hasCheckedSubtitleAutoSwitchForUrl = true
                    lastSelectedSubtitleTrack = track
                    PlaybackProgressStore.setSubtitlesEnabled(context, true)
                    PlaybackProgressStore.savePreferredSubtitleLanguage(
                        context,
                        track.languageKey.ifBlank { track.label }
                    )
                    applyTrackOverride(track, enableTrackType = C.TRACK_TYPE_TEXT)
                },
                onDismiss = {
                    markControlInteraction()
                    activePopup = PlayerPopupMode.NONE
                }
            )

            // Netflix-style Up Next auto-play countdown (final 10s of episode or short grace timer on end)
            LaunchedEffect(upNextEndedWaiting, upNextDismissedForKey, currentContentKey, nextEpisodePair) {
                val upcoming = nextEpisodePair
                if (upNextEndedWaiting && !upNextDismissedForKey && upcoming != null) {
                    var remaining = 4
                    upNextEndedCountdownSec = remaining
                    while (remaining > 0 && upNextEndedWaiting && !upNextDismissedForKey) {
                        delay(1000L)
                        remaining -= 1
                        upNextEndedCountdownSec = remaining
                    }
                    if (upNextEndedWaiting && !upNextDismissedForKey) {
                        upNextEndedWaiting = false
                        switchToEpisode(upcoming.first, upcoming.second, isAutoNext = true)
                    }
                }
            }

            val remainingBeforeEndMs = if (durationMs > 30_000L && currentPositionMs > 0L) {
                durationMs - currentPositionMs
            } else {
                Long.MAX_VALUE
            }
            val inFinalWindow = !upNextEndedWaiting && remainingBeforeEndMs in 1L..10_000L
            val upcomingForPrompt = nextEpisodePair
            val showUpNextPrompt = upcomingForPrompt != null &&
                !upNextDismissedForKey &&
                !isLocked &&
                activePopup == PlayerPopupMode.NONE &&
                errorMessage == null &&
                !isSwitchingEpisode &&
                (upNextEndedWaiting || inFinalWindow)

            val promptSecondsLeft = when {
                upNextEndedWaiting -> upNextEndedCountdownSec.coerceAtLeast(1)
                inFinalWindow -> (((remainingBeforeEndMs + 999L) / 1000L).toInt()).coerceIn(1, 10)
                else -> 10
            }

            AnimatedVisibility(
                visible = showUpNextPrompt,
                enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.94f, animationSpec = tween(220)),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 18.dp,
                        bottom = if (controlsVisible && !isLocked) 92.dp else 22.dp
                    )
            ) {
                Surface(
                    color = ObsidianElevated.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    shadowElevation = 12.dp,
                    modifier = Modifier.widthIn(min = 250.dp, max = 320.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "UP NEXT IN ${promptSecondsLeft}s",
                                color = VipGold,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Auto-Play",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = nextEpisodeLabel.ifBlank { "Next Episode" },
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    upNextDismissedForKey = true
                                    upNextEndedWaiting = false
                                    markControlInteraction()
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(36.dp)
                                    .tvFocusTarget(shape = RoundedCornerShape(10.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Cancel",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = {
                                    upNextEndedWaiting = false
                                    markControlInteraction()
                                    upcomingForPrompt?.let { (ns, ne) ->
                                        switchToEpisode(ns, ne, isAutoNext = false)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(36.dp)
                                    .tvFocusTarget(shape = RoundedCornerShape(10.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Play Now",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
