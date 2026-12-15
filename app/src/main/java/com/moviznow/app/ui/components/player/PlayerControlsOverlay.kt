package com.moviznow.app.ui.components.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.util.UnstableApi
import com.moviznow.app.data.player.DialogueBoostMode
import com.moviznow.app.data.util.PlaybackProgressStore
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import kotlin.math.roundToInt

enum class PlayerHudType {
    NONE,
    BRIGHTNESS,
    VOLUME
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    isLocked: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isHolding2x: Boolean,
    isSwitchingQuality: Boolean,
    isSwitchingEpisode: Boolean = false,
    isCastingRemote: Boolean = false,
    castDeviceName: String? = null,
    hasEpisodes: Boolean = false,
    hasNextEpisode: Boolean = false,
    nextEpisodeLabel: String = "",
    title: String,
    episodeBadge: String = "",
    qualityBadge: String,
    currentPositionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    playbackSpeed: Float,
    resizeModeLabel: String,
    isLandscape: Boolean,
    hasSubtitles: Boolean,
    errorMessage: String?,
    resumedFromMs: Long?,
    hudType: PlayerHudType,
    hudBrightness: Float,
    hudVolume: Float,
    doubleTapDeltaSec: Int,
    onScrubbingChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onToggleLock: () -> Unit,
    onToggleRotate: () -> Unit,
    onCycleResizeMode: () -> Unit,
    isPipSupported: Boolean = false,
    onEnterPip: () -> Unit = {},
    onOpenEpisodesPopup: () -> Unit = {},
    onPlayNextEpisode: () -> Unit = {},
    onOpenSpeedPopup: () -> Unit,
    onOpenQualityPopup: () -> Unit,
    onOpenAudioPopup: () -> Unit,
    onOpenSubtitlesPopup: () -> Unit,
    onOpenShortcutsPopup: () -> Unit = {},
    dialogueBoostMode: DialogueBoostMode = DialogueBoostMode.OFF,
    onCycleDialogueBoost: () -> Unit = {},
    shortcutFeedbackText: String? = null,
    playPauseFocusRequester: FocusRequester? = null,
    onStartOver: () -> Unit,
    onRetry: () -> Unit
) {
    val isSlidingGesture = hudType == PlayerHudType.BRIGHTNESS || hudType == PlayerHudType.VOLUME
    val showActionControls = visible && !isLocked && !isHolding2x && !isSlidingGesture

    Box(modifier = Modifier.fillMaxSize()) {

        // 1. Buffering / Quality / Episode Switching Spinner (hidden if gesture HUD is active so center stays clean)
        if ((isBuffering || isSwitchingQuality || isSwitchingEpisode) && errorMessage == null && !isSlidingGesture) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                ) {
                    Box(
                        modifier = Modifier.padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Emerald500,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                if (isSwitchingQuality || isSwitchingEpisode) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = if (isSwitchingEpisode) "Loading episode…" else "Switching quality…",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 2. Hold-to-2x Speed Pill (Top Center)
        AnimatedVisibility(
            visible = isHolding2x,
            enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.84f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.75f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "2.0x Speed",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }

        // 2b. Keyboard Shortcut Feedback Pill (Top Center)
        AnimatedVisibility(
            visible = !shortcutFeedbackText.isNullOrBlank() && !isHolding2x && !isSlidingGesture,
            enter = fadeIn(tween(110)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp)
        ) {
            Surface(
                color = Color(0xFF0E1015).copy(alpha = 0.88f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.65f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Keyboard,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = shortcutFeedbackText.orEmpty(),
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 3. Resumed From Saved Position Pill
        AnimatedVisibility(
            visible = resumedFromMs != null && !isHolding2x && !isSlidingGesture,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp)
        ) {
            resumedFromMs?.let { posMs ->
                Surface(
                    color = Color(0xFF101217).copy(alpha = 0.9f),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = Emerald500,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Resumed from ${PlaybackProgressStore.formatDurationMs(posMs)}",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Emerald500.copy(alpha = 0.18f))
                                .clickable(onClick = onStartOver)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Start Over",
                                color = Emerald500,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }
        }

        // 4. Double-Tap Seek Feedback Overlays (separate left/right overlays so exit fade never flips direction)
        var lastRewindDeltaSec by remember { mutableIntStateOf(-10) }
        var lastForwardDeltaSec by remember { mutableIntStateOf(10) }
        if (doubleTapDeltaSec < 0) lastRewindDeltaSec = doubleTapDeltaSec
        if (doubleTapDeltaSec > 0) lastForwardDeltaSec = doubleTapDeltaSec

        AnimatedVisibility(
            visible = doubleTapDeltaSec < 0 && !isSlidingGesture,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 42.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FastRewind,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${lastRewindDeltaSec}s",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = doubleTapDeltaSec > 0 && !isSlidingGesture,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(horizontal = 42.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = Emerald500,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "+${lastForwardDeltaSec}s",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }

        // 5. Gesture HUDs: Brightness (Left slide) & Volume (Right slide)
        AnimatedVisibility(
            visible = hudType == PlayerHudType.BRIGHTNESS,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            VerticalGestureHud(
                icon = if (hudBrightness < 0.3f) Icons.Default.BrightnessLow
                else if (hudBrightness < 0.7f) Icons.Default.BrightnessMedium
                else Icons.Default.BrightnessHigh,
                label = "Brightness",
                fraction = hudBrightness
            )
        }

        AnimatedVisibility(
            visible = hudType == PlayerHudType.VOLUME,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            VerticalGestureHud(
                icon = if (hudVolume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff
                else Icons.AutoMirrored.Filled.VolumeUp,
                label = "Volume",
                fraction = hudVolume
            )
        }

        // 6. Error Recovery Card
        if (errorMessage != null) {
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
                        text = "Playback Failed",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = errorMessage,
                        color = Color(0xFFA1A1AA),
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onOpenQualityPopup,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text("Switch Server", color = Color.White, fontSize = 12.sp)
                        }
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Color.Black)
                        ) {
                            Text("Retry", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 7. Locked Screen Minimal Unlock Button (no background scrim/dim layer)
        AnimatedVisibility(
            visible = isLocked && visible,
            enter = fadeIn(tween(120)),
            exit = ExitTransition.None,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .safeDrawingPadding()
                .padding(start = 18.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.65f))
            ) {
                IconButton(
                    onClick = onToggleLock,
                    modifier = Modifier
                        .size(48.dp)
                        .tvFocusTarget(
                            label = "Unlock Screen",
                            category = "BUTTON",
                            shape = RoundedCornerShape(16.dp),
                            scaleOnFocus = 1.08f
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.LockOpen,
                        contentDescription = "Unlock screen",
                        tint = Emerald500
                    )
                }
            }
        }

        // 8. Full Controls Overlay (background gradient scrims only show when action buttons are showing, hide immediately, and stay hidden when locked)
        AnimatedVisibility(
            visible = showActionControls,
            enter = fadeIn(tween(140)),
            exit = ExitTransition.None,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Cinema Gradient Scrim + Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.88f),
                                    Color.Black.copy(alpha = 0.52f),
                                    Color.Transparent
                                )
                            )
                        )
                        .safeDrawingPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassHeaderButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (episodeBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .border(0.75.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 1.5.dp)
                                ) {
                                    Text(
                                        text = episodeBadge,
                                        color = Color.White,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            if (qualityBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Emerald500.copy(alpha = 0.16f))
                                        .border(0.75.dp, Emerald500.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 1.5.dp)
                                ) {
                                    Text(
                                        text = qualityBadge,
                                        color = Color(0xFF6EE7B7),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isCastingRemote) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Emerald500.copy(alpha = 0.22f))
                                        .border(0.75.dp, Emerald500.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 1.5.dp)
                                ) {
                                    Text(
                                        text = "Cast • ${castDeviceName ?: "TV"}",
                                        color = Emerald500,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Google Cast device selector button
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (isCastingRemote) Emerald500.copy(alpha = 0.22f)
                                else Color.Black.copy(alpha = 0.48f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (isCastingRemote) Emerald500.copy(alpha = 0.75f)
                                else Color.White.copy(alpha = 0.14f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides if (isCastingRemote) Emerald500 else Color.White
                        ) {
                            MediaRouteButton(
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }

                    if (isPipSupported && !isCastingRemote) {
                        GlassHeaderButton(
                            icon = Icons.Default.PictureInPictureAlt,
                            contentDescription = "Picture-in-Picture",
                            onClick = onEnterPip
                        )
                    }

                    GlassHeaderButton(
                        icon = Icons.Default.Lock,
                        contentDescription = "Lock screen",
                        onClick = onToggleLock
                    )

                    GlassHeaderButton(
                        icon = if (isLandscape) Icons.Default.StayCurrentPortrait else Icons.Default.ScreenRotation,
                        contentDescription = "Rotate screen",
                        onClick = onToggleRotate
                    )
                }

                // Center Transport Buttons: hidden automatically when sliding up/down or buffering!
                AnimatedVisibility(
                    visible = errorMessage == null && !isSlidingGesture && !isBuffering && !isSwitchingQuality && !isSwitchingEpisode && !isHolding2x,
                    enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.9f),
                    exit = ExitTransition.None,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        Surface(
                            onClick = { onSeekBy(-10_000L) },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(52.dp)
                                .tvFocusTarget(
                                    label = "Rewind 10s",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = Emerald500,
                            modifier = Modifier
                                .size(66.dp)
                                .then(
                                    if (playPauseFocusRequester != null) {
                                        Modifier.focusRequester(playPauseFocusRequester)
                                    } else Modifier
                                )
                                .tvFocusTarget(
                                    label = if (isPlaying) "Pause" else "Play",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.1f
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.Black,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = { onSeekBy(10_000L) },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .size(52.dp)
                                .tvFocusTarget(
                                    label = "Forward 10s",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Cinema Gradient Scrim + Enhanced Progress Bar + Feature Dock
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.62f),
                                    Color.Black.copy(alpha = 0.94f)
                                )
                            )
                        )
                        .safeDrawingPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var isScrubbing by remember { mutableStateOf(false) }
                    var scrubFraction by remember { mutableFloatStateOf(0f) }

                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val displayPosMs = if (isScrubbing) {
                        (scrubFraction * safeDuration).toLong()
                    } else {
                        currentPositionMs
                    }
                    val playedFraction = if (isScrubbing) {
                        scrubFraction
                    } else if (durationMs > 0L) {
                        (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val bufferedFraction = if (durationMs > 0L) {
                        (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    // Time Labels Row (tabular numerals prevent width jitter)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = PlaybackProgressStore.formatDurationMs(displayPosMs),
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = if (isScrubbing) Emerald500 else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "/",
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = if (durationMs > 0L) PlaybackProgressStore.formatDurationMs(durationMs) else "--:--",
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = Color(0xFFD4D4D8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (durationMs > 0L) {
                            val remainingMs = (durationMs - displayPosMs).coerceAtLeast(0L)
                            val playedPct = (playedFraction * 100f).roundToInt()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "$playedPct%",
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = if (isScrubbing) Emerald500 else Color(0xFFD4D4D8),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "•",
                                    color = Color.White.copy(alpha = 0.35f),
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = "-${PlaybackProgressStore.formatDurationMs(remainingMs)} left",
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    color = Color(0xFFA1A1AA),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Enhanced Custom Cinema Progress Bar Line (tap or slide anywhere along track)
                    CinemaProgressBar(
                        playedFraction = playedFraction,
                        bufferedFraction = bufferedFraction,
                        durationMs = durationMs,
                        enabled = durationMs > 0L,
                        onScrubStart = { frac ->
                            isScrubbing = true
                            scrubFraction = frac
                            onScrubbingChanged(true)
                        },
                        onScrubMove = { frac ->
                            scrubFraction = frac
                        },
                        onScrubEnd = { frac ->
                            isScrubbing = false
                            onScrubbingChanged(false)
                            val target = (frac * safeDuration).toLong().coerceIn(0L, safeDuration)
                            onSeekTo(target)
                        },
                        onScrubCancel = {
                            isScrubbing = false
                            onScrubbingChanged(false)
                        }
                    )

                    // Bottom Feature Pills Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasEpisodes) {
                            PlayerActionPill(
                                icon = Icons.Default.PlaylistPlay,
                                label = "Episodes",
                                highlighted = false,
                                onClick = onOpenEpisodesPopup
                            )
                        }
                        if (hasNextEpisode) {
                            PlayerActionPill(
                                icon = Icons.Default.SkipNext,
                                label = "Next Ep",
                                highlighted = true,
                                onClick = onPlayNextEpisode
                            )
                        }
                        PlayerActionPill(
                            icon = Icons.Default.Speed,
                            label = if (playbackSpeed == 1.0f) "Speed" else "${playbackSpeed}x",
                            highlighted = playbackSpeed != 1.0f,
                            onClick = onOpenSpeedPopup
                        )
                        PlayerActionPill(
                            icon = Icons.Default.HighQuality,
                            label = qualityBadge.ifBlank { "Quality" },
                            highlighted = false,
                            onClick = onOpenQualityPopup
                        )
                        PlayerActionPill(
                            icon = Icons.Default.Audiotrack,
                            label = "Audio",
                            highlighted = false,
                            onClick = onOpenAudioPopup
                        )
                        if (!isCastingRemote) {
                            PlayerActionPill(
                                icon = Icons.Default.RecordVoiceOver,
                                label = dialogueBoostMode.shortLabel,
                                highlighted = dialogueBoostMode != DialogueBoostMode.OFF,
                                onClick = onCycleDialogueBoost,
                                modifier = Modifier.testTag("player_dialogue_boost_pill")
                            )
                        }
                        PlayerActionPill(
                            icon = Icons.Default.Subtitles,
                            label = "CC",
                            highlighted = hasSubtitles,
                            onClick = onOpenSubtitlesPopup
                        )
                        PlayerActionPill(
                            icon = Icons.Default.AspectRatio,
                            label = resizeModeLabel,
                            highlighted = false,
                            onClick = onCycleResizeMode
                        )
                        PlayerActionPill(
                            icon = Icons.Default.Keyboard,
                            label = "Shortcuts",
                            highlighted = false,
                            onClick = onOpenShortcutsPopup
                        )
                    }
                }
            }
        }

        // 9. Up Next Floating Prompt near end of episode (visible even if main controls are hidden)
        val isNearEnd = hasNextEpisode &&
            durationMs > 30_000L &&
            (durationMs - currentPositionMs) in 1L..20_000L
        AnimatedVisibility(
            visible = isNearEnd && !isLocked && !isSlidingGesture && !isSwitchingEpisode && errorMessage == null,
            enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.94f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 16.dp, bottom = if (visible) 118.dp else 24.dp)
        ) {
            Surface(
                onClick = onPlayNextEpisode,
                color = Color(0xFF101217).copy(alpha = 0.92f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.7f)),
                modifier = Modifier.tvFocusTarget(
                    label = "Play Next Episode",
                    category = "BUTTON",
                    shape = RoundedCornerShape(14.dp),
                    scaleOnFocus = 1.05f
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Play Next Episode",
                        tint = Emerald500,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (nextEpisodeLabel.isNotBlank()) "Up Next: $nextEpisodeLabel" else "Play Next Episode",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CinemaProgressBar(
    playedFraction: Float,
    bufferedFraction: Float,
    durationMs: Long,
    enabled: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onScrubCancel: () -> Unit = {}
) {
    var isDragging by remember { mutableStateOf(false) }
    var barWidthPx by remember { mutableIntStateOf(1) }
    val density = LocalDensity.current

    val latestBarWidthPx by rememberUpdatedState(barWidthPx)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubMove by rememberUpdatedState(onScrubMove)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnScrubCancel by rememberUpdatedState(onScrubCancel)

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.5.dp else 4.dp,
        animationSpec = tween(140),
        label = "track_height"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 8.5.dp else 6.dp,
        animationSpec = tween(140),
        label = "thumb_radius"
    )

    val safePlayed = playedFraction.coerceIn(0f, 1f)
    val safeBuffered = bufferedFraction.coerceIn(0f, 1f)
    val previewMs = (safePlayed * durationMs.coerceAtLeast(0L)).toLong()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var currentFrac = (down.position.x / latestBarWidthPx.toFloat()).coerceIn(0f, 1f)
                    isDragging = true
                    latestOnScrubStart(currentFrac)
                    var completed = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val updatedFrac = (change.position.x / latestBarWidthPx.toFloat()).coerceIn(0f, 1f)
                            if (updatedFrac != currentFrac) {
                                currentFrac = updatedFrac
                                latestOnScrubMove(currentFrac)
                            }
                        }
                        isDragging = false
                        completed = true
                        latestOnScrubEnd(currentFrac)
                    } finally {
                        if (!completed && isDragging) {
                            isDragging = false
                            latestOnScrubCancel()
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Floating timestamp pill right above thumb while dragging along progress bar
        if (isDragging && durationMs > 0L) {
            val pillHalfWidthPx = with(density) { 34.dp.toPx() }
            val thumbX = (safePlayed * barWidthPx.toFloat())
                .coerceIn(pillHalfWidthPx, (barWidthPx.toFloat() - pillHalfWidthPx).coerceAtLeast(pillHalfWidthPx))
            Surface(
                color = Color(0xFF101217).copy(alpha = 0.94f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.65f)),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (thumbX - pillHalfWidthPx).roundToInt(),
                            y = with(density) { (-30).dp.roundToPx() }
                        )
                    }
            ) {
                Text(
                    text = PlaybackProgressStore.formatDurationMs(previewMs),
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = Emerald500,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val trackPx = trackHeight.toPx()
            val radiusPx = thumbRadius.toPx()
            val centerY = size.height / 2f
            val trackTop = centerY - trackPx / 2f
            val corner = CornerRadius(trackPx / 2f, trackPx / 2f)

            // 1. Base Track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackPx),
                cornerRadius = corner
            )

            // 2. Buffered Segment
            if (safeBuffered > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.42f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width * safeBuffered, trackPx),
                    cornerRadius = corner
                )
            }

            // 3. Played Gradient Progress Line
            val playedWidth = (size.width * safePlayed).coerceIn(0f, size.width)
            if (playedWidth > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFF059669), Emerald500, Color(0xFF6EE7B7)),
                        startX = 0f,
                        endX = playedWidth.coerceAtLeast(1f)
                    ),
                    topLeft = Offset(0f, trackTop),
                    size = Size(playedWidth, trackPx),
                    cornerRadius = corner
                )
            }

            // 4. Precision Thumb + Soft Halo
            val thumbX = playedWidth.coerceIn(radiusPx, (size.width - radiusPx).coerceAtLeast(radiusPx))
            if (isDragging) {
                drawCircle(
                    color = Emerald500.copy(alpha = 0.28f),
                    radius = radiusPx * 1.9f,
                    center = Offset(thumbX, centerY)
                )
            }
            drawCircle(
                color = Emerald500,
                radius = radiusPx,
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = Color.White,
                radius = radiusPx * 0.42f,
                center = Offset(thumbX, centerY)
            )
        }
    }
}

@Composable
private fun GlassHeaderButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.48f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = Modifier
            .size(44.dp)
            .tvFocusTarget(
                label = contentDescription,
                category = "BUTTON",
                shape = CircleShape,
                scaleOnFocus = 1.12f
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun VerticalGestureHud(
    icon: ImageVector,
    label: String,
    fraction: Float
) {
    val pct = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()
    Surface(
        color = Color(0xFF0E1015).copy(alpha = 0.88f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Emerald500.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .width(140.dp)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Emerald500,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = "$label  $pct%",
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black
            )
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                color = Emerald500,
                trackColor = Color.White.copy(alpha = 0.18f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun PlayerActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) Emerald500.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.1f),
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) Emerald500.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f)
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .tvFocusTarget(
                label = label,
                category = "BUTTON",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.06f
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) Emerald500 else Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (highlighted) Emerald500 else Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
