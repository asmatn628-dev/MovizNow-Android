package com.moviznow.app.data.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.moviznow.app.data.extractor.GofileResolver
import com.moviznow.app.data.util.PlaybackProgressStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@OptIn(UnstableApi::class)
class MovizPlaybackService : MediaSessionService() {

    companion object {
        private const val PLAYER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val _currentCues = MutableStateFlow(CueGroup.EMPTY_TIME_ZERO)
        val currentCues: StateFlow<CueGroup> = _currentCues.asStateFlow()

        private val dialogueBoostProcessor = DialogueBoostAudioProcessor()
        private val _dialogueBoostMode = MutableStateFlow(DialogueBoostMode.OFF)
        val dialogueBoostMode: StateFlow<DialogueBoostMode> = _dialogueBoostMode.asStateFlow()

        fun clearCues() {
            _currentCues.value = CueGroup.EMPTY_TIME_ZERO
        }

        fun syncDialogueBoostFromPrefs(context: Context) {
            val saved = PlaybackProgressStore.getDialogueBoostMode(context)
            dialogueBoostProcessor.mode = saved
            _dialogueBoostMode.value = saved
        }

        fun setDialogueBoostMode(context: Context, mode: DialogueBoostMode) {
            dialogueBoostProcessor.mode = mode
            _dialogueBoostMode.value = mode
            PlaybackProgressStore.setDialogueBoostMode(context, mode)
        }

        fun cycleDialogueBoostMode(context: Context): DialogueBoostMode {
            val next = _dialogueBoostMode.value.next()
            setDialogueBoostMode(context, next)
            return next
        }
    }

    private var mediaSession: MediaSession? = null
    private var localPlayer: ExoPlayer? = null
    private var castPlayer: CastPlayer? = null

    private val localCueListener = object : Player.Listener {
        override fun onCues(cueGroup: CueGroup) {
            _currentCues.value = cueGroup
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            _currentCues.value = CueGroup.EMPTY_TIME_ZERO
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                _currentCues.value = CueGroup.EMPTY_TIME_ZERO
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        syncDialogueBoostFromPrefs(this)

        val baseHttpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(PLAYER_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(25_000)

        // Attach GoFile accountToken cookie & matching Referer/UA dynamically on GoFile CDN streams
        val httpDataSourceFactory = DataSource.Factory {
            val delegate = baseHttpDataSourceFactory.createDataSource()
            object : DataSource by delegate {
                override fun open(dataSpec: DataSpec): Long {
                    val uriStr = dataSpec.uri.toString()
                    val gofileHeaders = GofileResolver.getHeadersForUrl(uriStr)
                    if (gofileHeaders.isNotEmpty()) {
                        gofileHeaders.forEach { (k, v) ->
                            delegate.setRequestProperty(k, v)
                        }
                    }
                    return delegate.open(dataSpec)
                }
            }
        }

        // Wrap HttpDataSource inside DefaultDataSource so both HTTP(S) streams and local file:// downloads work seamlessly
        val dataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)

        val mediaSourceFactory = DefaultMediaSourceFactory(this, extractorsFactory)
            .setDataSourceFactory(dataSourceFactory)

        val trackSelector = DefaultTrackSelector(this)

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(dialogueBoostProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                    .build()
            }
        }

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(localCueListener)
        localPlayer = exoPlayer

        val unifiedCastPlayer = CastPlayer.Builder(this)
            .setLocalPlayer(exoPlayer)
            .build()
        castPlayer = unifiedCastPlayer

        mediaSession = MediaSession.Builder(this, unifiedCastPlayer).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            (!player.playWhenReady && player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_LOCAL) ||
            player.mediaItemCount == 0
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        localPlayer?.removeListener(localCueListener)
        clearCues()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        castPlayer = null
        localPlayer = null
        super.onDestroy()
    }
}
