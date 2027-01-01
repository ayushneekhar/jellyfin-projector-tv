package com.neekhar.jellyfinprojectortv.ui.player

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat as AndroidDateFormat
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text as TvText
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleEdgeStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleTextColor
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.IdleStage
import com.neekhar.jellyfinprojectortv.core.ui.IdleTracker
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem as JfMediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.extractMediaTechBadges
import com.neekhar.jellyfinprojectortv.data.syncplay.DeviceAudioState
import com.neekhar.jellyfinprojectortv.data.syncplay.RemotePlaystateAction
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayChipTone
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayConnectionStatus
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayPlayerCommand
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.ui.syncplay.SyncPlaySidePanel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
private const val ACTION_STREAM_MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"
private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"

internal fun readDeviceAudioState(audioManager: AudioManager): DeviceAudioState {
    val stream = AudioManager.STREAM_MUSIC
    val maxVol = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
    val curVol = audioManager.getStreamVolume(stream)
    val pct = ((curVol * 100f) / maxVol.toFloat()).roundToInt().coerceIn(0, 100)
    val muted = audioManager.isStreamMute(stream) || curVol == 0
    return DeviceAudioState(volumeLevel = pct, isMuted = muted)
}

private enum class HudFocusTarget {
    SCRUB_BAR,
    ACTION_AUDIO_SUBS,
    ACTION_CHAPTERS_OR_NEXT,
    ACTION_SYNCPLAY,
    ACTION_SETTINGS,
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    jellyfinApi: JellyfinApiClient,
    okHttpClient: OkHttpClient,
    mediaStreamingClient: OkHttpClient = okHttpClient,
    idleTracker: IdleTracker,
    idleStage: IdleStage,
    onExit: () -> Unit,
    onAutoExitToDetails: (itemId: String, seriesId: String?) -> Unit = { _, _ -> onExit() },
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val syncPlayState by viewModel.syncPlayManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val latestState by rememberUpdatedState(state)
    val latestSyncPlay by rememberUpdatedState(syncPlayState)
    val latestOnExit by rememberUpdatedState(onExit)
    val latestOnAutoExitToDetails by rememberUpdatedState(onAutoExitToDetails)

    var interactionTick by remember { mutableIntStateOf(0) }
    var exoTracksVersion by remember { mutableIntStateOf(0) }
    var audioSessionId by remember { mutableIntStateOf(C.AUDIO_SESSION_ID_UNSET) }
    var pendingSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var pendingSeekDeltaMs by remember { mutableLongStateOf(0L) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }
    var scheduledUnpauseJob by remember { mutableStateOf<Job?>(null) }
    var volumeKeySyncJob by remember { mutableStateOf<Job?>(null) }

    // Seed initial device volume/mute and observe physical remote / OS volume changes immediately
    DisposableEffect(context, audioManager, viewModel) {
        val am = audioManager
        if (am == null) {
            onDispose { }
        } else {
            val initial = readDeviceAudioState(am)
            viewModel.updateDeviceAudioState(
                volumeLevel = initial.volumeLevel,
                isMuted = initial.isMuted,
            )

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val action = intent?.action ?: return
                    if (action != ACTION_VOLUME_CHANGED && action != ACTION_STREAM_MUTE_CHANGED) return
                    val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                    if (streamType != -1 && streamType != AudioManager.STREAM_MUSIC) return
                    val updated = readDeviceAudioState(am)
                    viewModel.onDeviceAudioStateChanged(
                        volumeLevel = updated.volumeLevel,
                        isMuted = updated.isMuted,
                    )
                }
            }
            val filter = IntentFilter().apply {
                addAction(ACTION_VOLUME_CHANGED)
                addAction(ACTION_STREAM_MUTE_CHANGED)
            }
            val receiverRegistered = runCatching {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }.isSuccess

            val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    val updated = readDeviceAudioState(am)
                    viewModel.onDeviceAudioStateChanged(
                        volumeLevel = updated.volumeLevel,
                        isMuted = updated.isMuted,
                    )
                }
            }
            val observerRegistered = runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.System.CONTENT_URI,
                    true,
                    contentObserver,
                )
            }.isSuccess

            onDispose {
                volumeKeySyncJob?.cancel()
                if (receiverRegistered) {
                    runCatching { context.unregisterReceiver(receiver) }
                }
                if (observerRegistered) {
                    runCatching { context.contentResolver.unregisterContentObserver(contentObserver) }
                }
            }
        }
    }

    var hudFocusTarget by remember { mutableStateOf(HudFocusTarget.SCRUB_BAR) }
    var isScrubBarFocused by remember { mutableStateOf(false) }
    var isActionRowFocused by remember { mutableStateOf(false) }
    var autoFadedSegmentStartMs by remember { mutableStateOf<Long?>(null) }
    var activeVideoDecoderName by remember { mutableStateOf<String?>(null) }
    var activeAudioDecoderName by remember { mutableStateOf<String?>(null) }
    var hudClockNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val audioDelayMsRef = remember { AtomicLong(state.playerPrefs.audioDelayMs) }
    var lastAppliedAudioDelayMs by remember { mutableLongStateOf(state.playerPrefs.audioDelayMs) }

    val rootFocusRequester = remember { FocusRequester() }
    val scrubBarFocusRequester = remember { FocusRequester() }
    val audioSubsFocusRequester = remember { FocusRequester() }
    val chaptersOrNextFocusRequester = remember { FocusRequester() }
    val syncPlayFocusRequester = remember { FocusRequester() }
    val settingsFocusRequester = remember { FocusRequester() }
    val skipPillFocusRequester = remember { FocusRequester() }
    val nextEpPlayFocusRequester = remember { FocusRequester() }
    val errorFocusRequester = remember { FocusRequester() }

    val trickplayTileCache = remember(okHttpClient, jellyfinApi) {
        TrickplayTileCache(
            httpClient = okHttpClient,
            authHeaderProvider = { jellyfinApi.buildAuthHeader() },
        )
    }
    val activeTrickplayTileIndex = remember(state.trickplay, pendingSeekTargetMs, state.currentPositionMs) {
        state.trickplay?.tileIndexForPosition(pendingSeekTargetMs ?: state.currentPositionMs)
    }
    LaunchedEffect(state.item?.id, state.item?.mediaSourceId) {
        trickplayTileCache.clear()
    }
    // Eagerly preload & decode the current + adjacent Trickplay sprite sheets as soon as playback
    // starts (and as playback advances or the user scrubs across tile boundaries) so ±10s seeks
    // render preview thumbnails synchronously (0 ms) from RAM.
    LaunchedEffect(state.item?.id, state.item?.mediaSourceId, state.trickplay, activeTrickplayTileIndex) {
        val tp = state.trickplay ?: return@LaunchedEffect
        val anchorTile = activeTrickplayTileIndex ?: return@LaunchedEffect
        trickplayTileCache.preloadWindow(tp, anchorTile)
    }
    DisposableEffect(trickplayTileCache) {
        onDispose { trickplayTileCache.clear() }
    }

    // Report active playback state to IdleTracker (suppresses idle timer while video plays)
    LaunchedEffect(state.isPlaying, state.isEnded) {
        idleTracker.setVideoActivelyPlaying(state.isPlaying && !state.isEnded)
    }
    DisposableEffect(idleTracker) {
        onDispose { idleTracker.setVideoActivelyPlaying(false) }
    }

    // Keep projector screen awake unless Auto-Sleep (30m idle/paused) has kicked in
    DisposableEffect(idleStage) {
        val act = context as? Activity
        if (idleStage == IdleStage.AUTO_SLEEP) {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Build ExoPlayer with Jellyfin FFmpeg decoder, warm streaming OkHttp client, fast-start
    // DefaultLoadControl, and ForwardingAudioSink for ±500ms BT lip-sync delay
    val exoPlayer = remember(context, mediaStreamingClient) {
        val httpFactory = OkHttpDataSource.Factory(mediaStreamingClient)
            .setDefaultRequestProperties(
                mapOf("Authorization" to jellyfinApi.buildAuthHeader()),
            )
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 750,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink? {
                val base = super.buildAudioSink(
                    context,
                    enableFloatOutput,
                    enableAudioTrackPlaybackParams,
                ) ?: return null
                return object : ForwardingAudioSink(base) {
                    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                        val posUs = super.getCurrentPositionUs(sourceEnded)
                        return applyAudioDelayUs(posUs, audioDelayMsRef.get())
                    }
                }
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    // Keep BT lip-sync delay in sync; trigger a clean discontinuity/micro-seek when delay decreases
    // so MediaCodecAudioRenderer's monotonic clock clamp never freezes video + subtitles mid-playback.
    LaunchedEffect(state.playerPrefs.audioDelayMs, exoPlayer) {
        val nextDelayMs = state.playerPrefs.audioDelayMs
        val prevDelayMs = lastAppliedAudioDelayMs
        audioDelayMsRef.set(nextDelayMs)
        lastAppliedAudioDelayMs = nextDelayMs
        if (nextDelayMs < prevDelayMs &&
            exoPlayer.playbackState != Player.STATE_IDLE &&
            exoPlayer.playbackState != Player.STATE_ENDED
        ) {
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            exoPlayer.seekTo(curPos)
        }
    }

    // Night Mode / Dialogue Boost via Android LoudnessEnhancer
    DisposableEffect(audioSessionId, state.playerPrefs.audioBoostMode) {
        val mode = state.playerPrefs.audioBoostMode
        val enhancer: LoudnessEnhancer? =
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0 && mode != AudioBoostMode.OFF) {
                runCatching {
                    LoudnessEnhancer(audioSessionId).apply {
                        setTargetGain(mode.gainMb)
                        enabled = true
                    }
                }.getOrNull()
            } else {
                null
            }
        onDispose {
            runCatching { enhancer?.release() }
        }
    }

    // ExoPlayer Listener
    DisposableEffect(exoPlayer) {
        audioSessionId = exoPlayer.audioSessionId
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(newAudioSessionId: Int) {
                audioSessionId = newAudioSessionId
            }

            override fun onTracksChanged(tracks: Tracks) {
                exoTracksVersion++
                val cur = latestState
                if (!cur.isHls) {
                    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    if (audioGroups.isNotEmpty()) {
                        val hasSupportedAudio = audioGroups.any { g ->
                            (0 until g.length).any { idx -> g.isTrackSupported(idx) }
                        }
                        if (!hasSupportedAudio) {
                            viewModel.onDirectPlayAudioUnsupported()
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = if (exoPlayer.duration != C.TIME_UNSET) exoPlayer.duration else 0L
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                viewModel.onPlaybackProgress(
                    positionMs = pos,
                    bufferedMs = exoPlayer.bufferedPosition,
                    durationMs = dur,
                    isPlaying = exoPlayer.isPlaying,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isEnded = playbackState == Player.STATE_ENDED,
                )
                viewModel.syncPlayManager.onExoStateChanged(
                    isReady = playbackState == Player.STATE_READY,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isPlaying = exoPlayer.isPlaying,
                    positionMs = pos,
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val dur = if (exoPlayer.duration != C.TIME_UNSET) exoPlayer.duration else 0L
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                viewModel.onPlaybackProgress(
                    positionMs = pos,
                    bufferedMs = exoPlayer.bufferedPosition,
                    durationMs = dur,
                    isPlaying = isPlaying,
                    isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                    isEnded = exoPlayer.playbackState == Player.STATE_ENDED,
                )
                viewModel.syncPlayManager.onExoStateChanged(
                    isReady = exoPlayer.playbackState == Player.STATE_READY,
                    isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                    isPlaying = isPlaying,
                    positionMs = pos,
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                var cause: Throwable? = error.cause
                var httpStatus: Int? = null
                while (cause != null && httpStatus == null) {
                    if (cause is HttpDataSource.InvalidResponseCodeException) {
                        httpStatus = cause.responseCode
                    }
                    cause = cause.cause
                }
                viewModel.onPlayerError(
                    message = error.message ?: error.errorCodeName,
                    errorCode = error.errorCode,
                    httpStatusCode = httpStatus,
                )
            }
        }
        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                activeVideoDecoderName = decoderName
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                activeAudioDecoderName = decoderName
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            scheduledUnpauseJob?.cancel()
            seekCommitJob?.cancel()
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val ended = exoPlayer.playbackState == Player.STATE_ENDED || latestState.isEnded
            viewModel.reportStopSync(
                explicitPositionMs = pos.takeIf { it > 0L },
                completed = ended,
            )
            exoPlayer.removeAnalyticsListener(analyticsListener)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Pause cleanly when the Sleep Timer finishes
    LaunchedEffect(viewModel, exoPlayer) {
        viewModel.sleepTimerPauseEvents.collect {
            scheduledUnpauseJob?.cancel()
            scheduledUnpauseJob = null
            exoPlayer.pause()
        }
    }

    // Auto-close player cleanly back to Details when video ends without auto-advancing
    LaunchedEffect(viewModel, exoPlayer) {
        viewModel.autoExitEvents.collect { ev ->
            scheduledUnpauseJob?.cancel()
            scheduledUnpauseJob = null
            seekCommitJob?.cancel()
            seekCommitJob = null
            exoPlayer.pause()
            latestOnAutoExitToDetails(ev.itemId, ev.seriesId)
        }
    }

    // Refresh Stats for Nerds telemetry every 1s only while the overlay is visible
    LaunchedEffect(state.statsForNerdsVisible, exoPlayer, activeVideoDecoderName, activeAudioDecoderName) {
        if (!state.statsForNerdsVisible) return@LaunchedEffect
        while (true) {
            val vFmt = exoPlayer.videoFormat
            val aFmt = exoPlayer.audioFormat
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val bufAhead = (exoPlayer.bufferedPosition - curPos).coerceAtLeast(0L)
            val dropped = exoPlayer.videoDecoderCounters?.droppedBufferCount?.toLong()?.coerceAtLeast(0L) ?: 0L
            val hdrFromColor = formatColorInfoHdr(vFmt?.colorInfo)
            viewModel.updateStatsSnapshot(
                PlayerStatsSnapshot(
                    videoCodec = vFmt?.codecs?.takeIf { it.isNotBlank() } ?: vFmt?.sampleMimeType?.substringAfter('/'),
                    videoDecoder = activeVideoDecoderName,
                    videoWidth = vFmt?.width?.takeIf { it > 0 } ?: 0,
                    videoHeight = vFmt?.height?.takeIf { it > 0 } ?: 0,
                    videoFps = vFmt?.frameRate?.takeIf { it > 0f } ?: 0f,
                    videoBitrateBps = vFmt?.bitrate?.toLong()?.takeIf { it > 0L } ?: 0L,
                    hdrLabel = hdrFromColor,
                    audioCodec = aFmt?.codecs?.takeIf { it.isNotBlank() } ?: aFmt?.sampleMimeType?.substringAfter('/'),
                    audioDecoder = activeAudioDecoderName,
                    audioChannels = aFmt?.channelCount?.takeIf { it > 0 } ?: 0,
                    audioSampleRateHz = aFmt?.sampleRate?.takeIf { it > 0 } ?: 0,
                    audioBitrateBps = aFmt?.bitrate?.toLong()?.takeIf { it > 0L } ?: 0L,
                    droppedFrames = dropped,
                    bufferedAheadMs = bufAhead,
                ),
            )
            delay(1_000L)
        }
    }

    // Keep HUD "Ends at" wall-clock time fresh while HUD is visible
    LaunchedEffect(state.controlsVisible) {
        if (!state.controlsVisible) return@LaunchedEffect
        while (true) {
            hudClockNowMs = System.currentTimeMillis()
            delay(5_000L)
        }
    }

    // Pause on background
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val ended = exoPlayer.playbackState == Player.STATE_ENDED || latestState.isEnded
                exoPlayer.pause()
                viewModel.reportStopSync(
                    explicitPositionMs = pos.takeIf { it > 0L },
                    completed = ended,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val togglePlayPause: () -> Unit = {
        if (latestSyncPlay.joined) {
            viewModel.syncPlayManager.requestTogglePlayPause()
        } else if (latestState.isEnded) {
            exoPlayer.seekTo(0L)
            exoPlayer.play()
        } else if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
        interactionTick++
    }

    val seekToPosition: (Long) -> Unit = { targetMs ->
        val dur = latestState.durationMs
        val clamped = targetMs.coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        if (latestSyncPlay.joined) {
            viewModel.syncPlayManager.requestSeek(clamped)
        } else {
            exoPlayer.seekTo(clamped)
            viewModel.onUserSeek(clamped)
        }
        interactionTick++
    }

    val commitPendingSeek: () -> Unit = {
        seekCommitJob?.cancel()
        seekCommitJob = null
        val target = pendingSeekTargetMs
        pendingSeekTargetMs = null
        pendingSeekDeltaMs = 0L
        if (target != null) {
            seekToPosition(target)
        }
    }

    val cancelPendingSeek: () -> Unit = {
        seekCommitJob?.cancel()
        seekCommitJob = null
        pendingSeekTargetMs = null
        pendingSeekDeltaMs = 0L
        interactionTick++
    }

    val stepSeekBy: (Long) -> Unit = { deltaMs ->
        val dur = latestState.durationMs
        val base = pendingSeekTargetMs ?: exoPlayer.currentPosition.coerceAtLeast(0L)
        val next = (base + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        pendingSeekTargetMs = next
        pendingSeekDeltaMs += deltaMs
        hudFocusTarget = HudFocusTarget.SCRUB_BAR
        if (!latestState.controlsVisible) {
            viewModel.setControlsVisible(true)
        }
        interactionTick++

        seekCommitJob?.cancel()
        seekCommitJob = scope.launch {
            delay(650L)
            commitPendingSeek()
        }
    }

    // Apply incoming SyncPlay & Remote-Control commands deterministically to ExoPlayer
    LaunchedEffect(viewModel, exoPlayer) {
        viewModel.syncPlayManager.commands.collect { cmd ->
            when (cmd) {
                is SyncPlayPlayerCommand.SwitchItem -> {
                    scheduledUnpauseJob?.cancel()
                    scheduledUnpauseJob = null
                }
                is SyncPlayPlayerCommand.ScheduleUnpause -> {
                    scheduledUnpauseJob?.cancel()
                    scheduledUnpauseJob = null
                    val targetPos = cmd.positionMs.coerceAtLeast(0L)
                    if (cmd.delayMs > 0L) {
                        exoPlayer.pause()
                        if (abs(exoPlayer.currentPosition - targetPos) > 250L) {
                            exoPlayer.seekTo(targetPos)
                        }
                        scheduledUnpauseJob = scope.launch {
                            delay(cmd.delayMs)
                            exoPlayer.play()
                        }
                    } else {
                        if (abs(exoPlayer.currentPosition - targetPos) > 250L) {
                            exoPlayer.seekTo(targetPos)
                        }
                        exoPlayer.play()
                    }
                }
                is SyncPlayPlayerCommand.PauseAt -> {
                    scheduledUnpauseJob?.cancel()
                    scheduledUnpauseJob = null
                    exoPlayer.pause()
                    cmd.positionMs?.let { targetPos ->
                        val safe = targetPos.coerceAtLeast(0L)
                        if (abs(exoPlayer.currentPosition - safe) > 250L) {
                            exoPlayer.seekTo(safe)
                        }
                    }
                }
                is SyncPlayPlayerCommand.SeekAndPause -> {
                    scheduledUnpauseJob?.cancel()
                    scheduledUnpauseJob = null
                    val safe = cmd.positionMs.coerceAtLeast(0L)
                    exoPlayer.pause()
                    exoPlayer.seekTo(safe)
                    viewModel.syncPlayManager.onProgrammaticSeekApplied(
                        isReady = exoPlayer.playbackState == Player.STATE_READY,
                        positionMs = safe,
                    )
                }
                is SyncPlayPlayerCommand.LocalCatchUpSeek -> {
                    exoPlayer.seekTo(cmd.positionMs.coerceAtLeast(0L))
                }
                is SyncPlayPlayerCommand.SetDriftSpeed -> {
                    exoPlayer.playbackParameters = PlaybackParameters(cmd.speed, 1.0f)
                }
                is SyncPlayPlayerCommand.RemotePlaystate -> {
                    when (cmd.action) {
                        RemotePlaystateAction.PAUSE -> exoPlayer.pause()
                        RemotePlaystateAction.UNPAUSE -> exoPlayer.play()
                        RemotePlaystateAction.PLAY_PAUSE -> togglePlayPause()
                        RemotePlaystateAction.SEEK -> {
                            cmd.seekPositionMs?.let { pos ->
                                exoPlayer.seekTo(pos.coerceAtLeast(0L))
                                viewModel.onUserSeek(pos.coerceAtLeast(0L))
                            }
                        }
                        RemotePlaystateAction.STOP -> {
                            scheduledUnpauseJob?.cancel()
                            val ended = exoPlayer.playbackState == Player.STATE_ENDED || latestState.isEnded
                            exoPlayer.pause()
                            viewModel.reportStopSync(
                                explicitPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                                completed = ended,
                            )
                            latestOnExit()
                        }
                        RemotePlaystateAction.NEXT_TRACK -> viewModel.playNextEpisodeNow()
                        RemotePlaystateAction.PREVIOUS_TRACK -> viewModel.playPreviousEpisodeNow()
                        RemotePlaystateAction.REWIND -> stepSeekBy(-10_000L)
                        RemotePlaystateAction.FAST_FORWARD -> stepSeekBy(10_000L)
                    }
                }
                is SyncPlayPlayerCommand.RemoteSetAudioStream,
                is SyncPlayPlayerCommand.RemoteSetSubtitleStream,
                is SyncPlayPlayerCommand.RemoteSetPlaybackRate,
                -> Unit // Handled by PlayerViewModel
            }
        }
    }

    // Apply playback speed (SyncPlay drift speed takes priority while joined)
    LaunchedEffect(state.playbackRate, syncPlayState.joined, syncPlayState.driftSpeed) {
        val targetSpeed = if (syncPlayState.joined) syncPlayState.driftSpeed else state.playbackRate
        exoPlayer.playbackParameters = PlaybackParameters(targetSpeed, 1.0f)
    }

    val useInMemorySubtitleOverlay = shouldUseInMemorySubtitleOverlay(
        track = state.selectedSubtitleTrack,
        isHls = state.isHls,
        subtitleOffsetMs = state.subtitleOffsetMs,
        forceInMemoryOverlay = state.forceInMemorySubtitleOverlay,
    )

    // Load MediaItem whenever streamUrl or streamVersion changes
    var loadedPlaySessionId by remember { mutableStateOf("") }
    LaunchedEffect(state.streamUrl, state.streamVersion) {
        val uriStr = state.streamUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        activeVideoDecoderName = null
        activeAudioDecoderName = null
        val isInPlaceReload = loadedPlaySessionId.isNotEmpty() &&
            loadedPlaySessionId == state.playSessionId &&
            exoPlayer.playbackState != Player.STATE_IDLE
        val resumePosMs = if (isInPlaceReload) {
            exoPlayer.currentPosition.takeIf { it >= 0L } ?: state.startPositionMs.coerceAtLeast(0L)
        } else {
            state.startPositionMs.coerceAtLeast(0L)
        }
        val preservePlayWhenReady = resolveReloadPlayWhenReady(
            isInPlaceReload = isInPlaceReload,
            syncPlayJoined = syncPlayState.joined,
            exoPlayWhenReady = exoPlayer.playWhenReady,
            autoPlayOnLoad = state.autoPlayOnLoad,
        )
        loadedPlaySessionId = state.playSessionId

        // Only attach VTT sidecars for text subtitles; embedded bitmap tracks (PGS/VobSub) decode natively in Direct Play
        val sidecarTracks = selectSidecarSubtitleTracks(
            subtitleTracks = state.subtitleTracks,
            isHls = state.isHls,
            selectedSubtitleId = state.selectedSubtitleId,
        )
        val subConfigs = sidecarTracks
            .map { sub ->
                val effectiveUri = if (state.shiftedSubtitleTrackId == sub.id && !state.shiftedSubtitleUri.isNullOrBlank()) {
                    state.shiftedSubtitleUri!!
                } else {
                    WebVttShifter.withCacheBustQueryParam(sub.deliveryUri, state.subtitleCacheBust)
                }
                var flags = 0
                if (sub.id == state.selectedSubtitleId) flags = flags or C.SELECTION_FLAG_DEFAULT
                if (sub.isForced) flags = flags or C.SELECTION_FLAG_FORCED
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(effectiveUri))
                    .setId(sub.id)
                    .setMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage(sub.language.ifBlank { null })
                    .setLabel(sub.label)
                    .setSelectionFlags(flags)
                    .build()
            }
        val builder = MediaItem.Builder()
            .setUri(uriStr)
            .setSubtitleConfigurations(subConfigs)
        if (state.isHls) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        exoPlayer.setMediaItem(builder.build(), resumePosMs)
        viewModel.onSubtitleSidecarsAttached(sidecarTracks)
        applySubtitleSelection(
            player = exoPlayer,
            selectedSubtitleId = state.selectedSubtitleId,
            subtitleTracks = state.subtitleTracks,
            disableExoText = useInMemorySubtitleOverlay,
        )
        val targetSpeed = if (syncPlayState.joined) syncPlayState.driftSpeed else state.playbackRate
        exoPlayer.playbackParameters = PlaybackParameters(targetSpeed, 1.0f)
        exoPlayer.playWhenReady = preservePlayWhenReady
        exoPlayer.prepare()
    }

    // Apply subtitle selection to ExoPlayer
    LaunchedEffect(state.selectedSubtitleId, state.subtitleTracks, exoTracksVersion, useInMemorySubtitleOverlay) {
        applySubtitleSelection(
            player = exoPlayer,
            selectedSubtitleId = state.selectedSubtitleId,
            subtitleTracks = state.subtitleTracks,
            disableExoText = useInMemorySubtitleOverlay,
        )
    }

    // Apply Direct Play audio track selection
    LaunchedEffect(state.selectedAudioIndex, state.isHls, exoTracksVersion) {
        if (!state.isHls && state.selectedAudioIndex != null) {
            applyDirectAudioSelection(
                player = exoPlayer,
                selectedStreamIndex = state.selectedAudioIndex!!,
                audioTracks = state.audioTracks,
            )
        }
    }

    // 500ms position, device volume, & SyncPlay drift tick loop
    LaunchedEffect(exoPlayer, state.streamUrl) {
        if (state.streamUrl == null) return@LaunchedEffect
        while (true) {
            audioManager?.let { am ->
                val audioState = readDeviceAudioState(am)
                viewModel.updateDeviceAudioState(
                    volumeLevel = audioState.volumeLevel,
                    isMuted = audioState.isMuted,
                )
            }

            val dur = if (exoPlayer.duration != C.TIME_UNSET) exoPlayer.duration else 0L
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val isPlay = exoPlayer.isPlaying
            val isBuf = exoPlayer.playbackState == Player.STATE_BUFFERING
            viewModel.onPlaybackProgress(
                positionMs = curPos,
                bufferedMs = exoPlayer.bufferedPosition,
                durationMs = dur,
                isPlaying = isPlay,
                isBuffering = isBuf,
                isEnded = exoPlayer.playbackState == Player.STATE_ENDED,
            )
            viewModel.syncPlayManager.onPositionTick(
                positionMs = curPos,
                durationMs = dur,
                isPlaying = isPlay,
                isBuffering = isBuf,
                isScrubbing = pendingSeekTargetMs != null,
            )
            delay(500L)
        }
    }

    // Contextual Skip Intro / Recap / Credits pill auto-fade when HUD is hidden
    val activeSeg = state.visibleSkipSegment
    LaunchedEffect(activeSeg?.startMs, state.controlsVisible) {
        if (activeSeg == null) {
            autoFadedSegmentStartMs = null
        } else if (state.controlsVisible) {
            autoFadedSegmentStartMs = null
        } else if (autoFadedSegmentStartMs != activeSeg.startMs) {
            delay(10_000L)
            if (!latestState.controlsVisible && latestState.visibleSkipSegment?.startMs == activeSeg.startMs) {
                autoFadedSegmentStartMs = activeSeg.startMs
                rootFocusRequester.requestFocusWithRetry()
            }
        }
    }

    val skipPillVisible = activeSeg != null &&
        autoFadedSegmentStartMs != activeSeg.startMs &&
        state.activeDrawer == PlayerDrawer.NONE &&
        state.error == null &&
        !state.showNextEpisodeCard &&
        pendingSeekTargetMs == null

    val latestSkipPillVisible by rememberUpdatedState(skipPillVisible)

    // Auto-hide HUD after 4s of inactivity while playing (never while paused, scrubbing, or drawer open)
    LaunchedEffect(state.controlsVisible, state.isPlaying, state.activeDrawer, pendingSeekTargetMs, interactionTick) {
        if (state.controlsVisible &&
            state.isPlaying &&
            state.activeDrawer == PlayerDrawer.NONE &&
            pendingSeekTargetMs == null
        ) {
            delay(4_000L)
            viewModel.setControlsVisible(false)
        }
    }

    // Focus choreography when HUD opens/closes, a drawer closes, or an error clears
    LaunchedEffect(state.controlsVisible, state.activeDrawer, state.error == null) {
        if (state.activeDrawer != PlayerDrawer.NONE || !state.error.isNullOrBlank()) {
            return@LaunchedEffect
        }
        if (state.controlsVisible) {
            val target = when (hudFocusTarget) {
                HudFocusTarget.SCRUB_BAR -> scrubBarFocusRequester
                HudFocusTarget.ACTION_AUDIO_SUBS -> audioSubsFocusRequester
                HudFocusTarget.ACTION_CHAPTERS_OR_NEXT -> {
                    if (latestState.chapters.isNotEmpty() || latestState.nextEpisode != null) {
                        chaptersOrNextFocusRequester
                    } else {
                        scrubBarFocusRequester
                    }
                }
                HudFocusTarget.ACTION_SYNCPLAY -> syncPlayFocusRequester
                HudFocusTarget.ACTION_SETTINGS -> settingsFocusRequester
            }
            val focused = target.requestFocusWithRetry()
            if (!focused && target !== scrubBarFocusRequester) {
                scrubBarFocusRequester.requestFocusWithRetry()
            }
        } else {
            isScrubBarFocused = false
            isActionRowFocused = false
            hudFocusTarget = HudFocusTarget.SCRUB_BAR
            when {
                latestState.showNextEpisodeCard -> nextEpPlayFocusRequester.requestFocusWithRetry()
                latestSkipPillVisible -> skipPillFocusRequester.requestFocusWithRetry()
                else -> rootFocusRequester.requestFocusWithRetry()
            }
        }
    }

    // Focus primary error action whenever a playback error overlay appears
    LaunchedEffect(state.error) {
        if (!state.error.isNullOrBlank()) {
            errorFocusRequester.requestFocusWithRetry()
        }
    }

    // Contextual focus when Skip Pill or Next Episode card appears/disappears while HUD is hidden
    LaunchedEffect(skipPillVisible, state.showNextEpisodeCard) {
        if (latestState.activeDrawer != PlayerDrawer.NONE || latestState.controlsVisible || !latestState.error.isNullOrBlank()) {
            return@LaunchedEffect
        }
        when {
            state.showNextEpisodeCard -> nextEpPlayFocusRequester.requestFocusWithRetry()
            skipPillVisible -> skipPillFocusRequester.requestFocusWithRetry()
            else -> rootFocusRequester.requestFocusWithRetry()
        }
    }

    val skipActiveSegment: () -> Unit = {
        val seg = latestState.visibleSkipSegment ?: latestState.activeSegment
        if (seg != null) {
            viewModel.dismissSegment(seg.startMs)
            seekToPosition(seg.endMs)
            viewModel.showToast("Skipped ${seg.type.shortName}")
        }
    }

    val handlePlayerBack: () -> Unit = {
        val cur = latestState
        when (
            resolvePlayerBackAction(
                activeDrawer = cur.activeDrawer,
                hasPendingSeek = pendingSeekTargetMs != null,
                controlsVisible = cur.controlsVisible,
                isPlaying = cur.isPlaying,
                hasError = !cur.error.isNullOrBlank(),
            )
        ) {
            PlayerBackAction.RETURN_TO_AUDIO_SUBTITLES -> {
                viewModel.openDrawer(PlayerDrawer.AUDIO_SUBTITLES)
            }
            PlayerBackAction.CLOSE_DRAWER -> {
                viewModel.closeDrawer()
            }
            PlayerBackAction.CANCEL_PENDING_SEEK -> {
                cancelPendingSeek()
                if (cur.isPlaying) {
                    viewModel.setControlsVisible(false)
                }
            }
            PlayerBackAction.HIDE_CONTROLS -> {
                viewModel.setControlsVisible(false)
            }
            PlayerBackAction.EXIT_PLAYER -> {
                scheduledUnpauseJob?.cancel()
                val ended = exoPlayer.playbackState == Player.STATE_ENDED || cur.isEnded
                exoPlayer.pause()
                viewModel.reportStopSync(
                    explicitPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    completed = ended,
                )
                latestOnExit()
            }
        }
    }

    BackHandler(onBack = handlePlayerBack)

    var progressBarWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    var measuredBottomHudHeightPx by remember { mutableIntStateOf(0) }
    val hudOverlayVisible = state.controlsVisible &&
        state.activeDrawer == PlayerDrawer.NONE &&
        state.error == null
    val hudBreathingRoomPx = with(density) { 16.dp.roundToPx() }
    val hudClearancePx = if (measuredBottomHudHeightPx > 0) {
        measuredBottomHudHeightPx + hudBreathingRoomPx
    } else {
        0
    }
    val hudLiftProgress by animateFloatAsState(
        targetValue = if (hudOverlayVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "subtitleHudLift",
    )

    // IMPORTANT: Keep .focusable() OFF this parent Box. Having a focusable ancestor above
    // interactive children causes AndroidComposeView's Key.Back -> FocusDirection.Exit to
    // move focus up ("unselect") and swallow the first Back click before BackHandler runs.
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .onPreviewKeyEvent { keyEvent ->
                val code = keyEvent.nativeKeyEvent.keyCode
                if (code == AndroidKeyEvent.KEYCODE_VOLUME_UP ||
                    code == AndroidKeyEvent.KEYCODE_VOLUME_DOWN ||
                    code == AndroidKeyEvent.KEYCODE_VOLUME_MUTE
                ) {
                    if (audioManager != null) {
                        volumeKeySyncJob?.cancel()
                        volumeKeySyncJob = scope.launch {
                            delay(40L)
                            val updated = readDeviceAudioState(audioManager)
                            viewModel.onDeviceAudioStateChanged(
                                volumeLevel = updated.volumeLevel,
                                isMuted = updated.isMuted,
                            )
                        }
                    }
                    return@onPreviewKeyEvent false
                }
                if (code == AndroidKeyEvent.KEYCODE_ESCAPE) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                        handlePlayerBack()
                    }
                    return@onPreviewKeyEvent true
                }
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val repeat = keyEvent.nativeKeyEvent.repeatCount

                // Global hardware media remote keys work regardless of HUD state
                when (code) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    AndroidKeyEvent.KEYCODE_SPACE,
                    -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE) {
                            hudFocusTarget = HudFocusTarget.SCRUB_BAR
                            viewModel.setControlsVisible(true)
                        }
                        togglePlayPause()
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE) {
                            hudFocusTarget = HudFocusTarget.SCRUB_BAR
                            viewModel.setControlsVisible(true)
                        }
                        if (latestSyncPlay.joined) viewModel.syncPlayManager.requestUnpause() else exoPlayer.play()
                        interactionTick++
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE) {
                            hudFocusTarget = HudFocusTarget.SCRUB_BAR
                            viewModel.setControlsVisible(true)
                        }
                        if (latestSyncPlay.joined) viewModel.syncPlayManager.requestPause() else exoPlayer.pause()
                        interactionTick++
                        return@onPreviewKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE) {
                            stepSeekBy(-seekStepMsForRepeat(repeat))
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE) {
                            stepSeekBy(seekStepMsForRepeat(repeat).coerceAtLeast(15_000L))
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP,
                    -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE && repeat == 0) {
                            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                            val nextChapterMs = resolveNextChapterTargetMs(latestState.chapters, curPos)
                            when {
                                nextChapterMs != null -> {
                                    seekToPosition(nextChapterMs)
                                    val chTitle = latestState.chapterTitleAt(nextChapterMs)
                                    viewModel.showToast(
                                        if (!chTitle.isNullOrBlank()) "Chapter: $chTitle"
                                        else "Chapter · ${Formatters.formatDurationMs(nextChapterMs)}",
                                    )
                                }
                                latestState.nextEpisode != null -> viewModel.playNextEpisodeNow()
                                else -> viewModel.showToast("No next chapter or episode")
                            }
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
                    -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE && repeat == 0) {
                            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                            val prevChapterMs = resolvePreviousChapterTargetMs(latestState.chapters, curPos)
                            when {
                                prevChapterMs != null -> {
                                    seekToPosition(prevChapterMs)
                                    val chTitle = latestState.chapterTitleAt(prevChapterMs)
                                    viewModel.showToast(
                                        if (!chTitle.isNullOrBlank()) "Chapter: $chTitle"
                                        else "Chapter · ${Formatters.formatDurationMs(prevChapterMs)}",
                                    )
                                }
                                latestState.previousEpisode != null -> viewModel.playPreviousEpisodeNow()
                                curPos > CHAPTER_RESTART_THRESHOLD_MS -> {
                                    seekToPosition(0L)
                                    viewModel.showToast("Restarted")
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_CAPTIONS -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE && repeat == 0) {
                            viewModel.toggleCaptions()
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_INFO -> {
                        if (latestState.activeDrawer == PlayerDrawer.NONE && repeat == 0) {
                            viewModel.toggleStatsForNerds()
                            return@onPreviewKeyEvent true
                        }
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_STOP -> {
                        if (repeat == 0) {
                            scheduledUnpauseJob?.cancel()
                            val ended = exoPlayer.playbackState == Player.STATE_ENDED || latestState.isEnded
                            exoPlayer.pause()
                            viewModel.reportStopSync(
                                explicitPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                                completed = ended,
                            )
                            latestOnExit()
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                // When a drawer or overlay is open, let Compose handle focus inside it
                if (latestState.activeDrawer != PlayerDrawer.NONE) {
                    return@onPreviewKeyEvent false
                }

                // When HUD is hidden: Netflix TV instant D-pad choreography
                if (!latestState.controlsVisible) {
                    // When the Up Next card is shown, let Left/Right/OK operate Play Now / Dismiss
                    if (latestState.showNextEpisodeCard) {
                        when (code) {
                            AndroidKeyEvent.KEYCODE_DPAD_UP,
                            AndroidKeyEvent.KEYCODE_MENU,
                            -> {
                                hudFocusTarget = HudFocusTarget.SCRUB_BAR
                                viewModel.setControlsVisible(true)
                                interactionTick++
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                hudFocusTarget = HudFocusTarget.ACTION_AUDIO_SUBS
                                viewModel.setControlsVisible(true)
                                interactionTick++
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                    }

                    when (code) {
                        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                        AndroidKeyEvent.KEYCODE_ENTER,
                        -> {
                            if (latestSkipPillVisible && latestState.activeSegment != null) {
                                skipActiveSegment()
                                return@onPreviewKeyEvent true
                            }
                            hudFocusTarget = HudFocusTarget.SCRUB_BAR
                            viewModel.setControlsVisible(true)
                            togglePlayPause()
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                            stepSeekBy(-seekStepMsForRepeat(repeat))
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                            stepSeekBy(seekStepMsForRepeat(repeat))
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_UP,
                        AndroidKeyEvent.KEYCODE_MENU,
                        -> {
                            hudFocusTarget = HudFocusTarget.SCRUB_BAR
                            viewModel.setControlsVisible(true)
                            interactionTick++
                            return@onPreviewKeyEvent true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                            hudFocusTarget = HudFocusTarget.ACTION_AUDIO_SUBS
                            viewModel.setControlsVisible(true)
                            interactionTick++
                            return@onPreviewKeyEvent true
                        }
                    }
                } else {
                    if (code != AndroidKeyEvent.KEYCODE_BACK) {
                        interactionTick++
                    }
                    // Guard against rapid Left/Right taps during the brief 50ms focus transfer onto the Scrub Bar
                    if (!isActionRowFocused && !isScrubBarFocused && pendingSeekTargetMs != null) {
                        when (code) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                stepSeekBy(-seekStepMsForRepeat(repeat))
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                stepSeekBy(seekStepMsForRepeat(repeat))
                                return@onPreviewKeyEvent true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                            AndroidKeyEvent.KEYCODE_ENTER,
                            -> {
                                commitPendingSeek()
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                }
                false
            },
    ) {
        // Dedicated leaf focus sink when HUD and drawers are hidden.
        // Sibling (not ancestor) of all interactive UI so Back never unselects before closing.
        Box(
            modifier = Modifier
                .size(1.dp)
                .focusRequester(rootFocusRequester)
                .focusProperties {
                    canFocus = !state.controlsVisible &&
                        state.activeDrawer == PlayerDrawer.NONE &&
                        state.error == null &&
                        !state.showNextEpisodeCard
                }
                .focusable(),
        )

        // Video surface with live AspectMode & SubtitleView styling
        val targetResizeMode = aspectModeToResizeMode(state.aspectMode)
        val currentPlayerPrefs = state.playerPrefs
        val latestPlayerPrefs = rememberUpdatedState(currentPlayerPrefs)
        val latestHudLiftProgress = rememberUpdatedState(hudLiftProgress)
        val latestHudClearancePx = rememberUpdatedState(hudClearancePx)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = targetResizeMode
                    keepScreenOn = idleStage != IdleStage.AUTO_SLEEP
                    setBackgroundColor(AndroidColor.BLACK)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    subtitleView?.let { subView ->
                        applySubtitleViewPrefs(
                            subtitleView = subView,
                            prefs = latestPlayerPrefs.value,
                            fallbackContainerHeightPx = height,
                            hudLiftProgress = latestHudLiftProgress.value,
                            hudClearancePx = latestHudClearancePx.value,
                        )
                        subView.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
                            val newHeight = bottom - top
                            val oldHeight = oldBottom - oldTop
                            if (newHeight > 0 && newHeight != oldHeight) {
                                v.post {
                                    applySubtitleViewPrefs(
                                        subtitleView = subView,
                                        prefs = latestPlayerPrefs.value,
                                        fallbackContainerHeightPx = this@apply.height,
                                        hudLiftProgress = latestHudLiftProgress.value,
                                        hudClearancePx = latestHudClearancePx.value,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                if (view.resizeMode != targetResizeMode) {
                    view.resizeMode = targetResizeMode
                }
                val wantKeepOn = idleStage != IdleStage.AUTO_SLEEP
                if (view.keepScreenOn != wantKeepOn) {
                    view.keepScreenOn = wantKeepOn
                }
                view.subtitleView?.let { subView ->
                    applySubtitleViewPrefs(
                        subtitleView = subView,
                        prefs = currentPlayerPrefs,
                        fallbackContainerHeightPx = view.height,
                        hudLiftProgress = hudLiftProgress,
                        hudClearancePx = hudClearancePx,
                    )
                }
            },
            modifier = if (state.aspectMode == AspectMode.RATIO_16_9) {
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            } else {
                Modifier.fillMaxSize()
            },
        )

        // Decoupled in-memory SubtitleView overlay for zero-video-reload live subtitle sync
        if (useInMemorySubtitleOverlay) {
            var overlaySubtitleView by remember { mutableStateOf<SubtitleView?>(null) }
            LaunchedEffect(overlaySubtitleView, exoPlayer, state.activeSubtitleCues, state.subtitleOffsetMs) {
                val subView = overlaySubtitleView ?: return@LaunchedEffect
                var lastMatched: List<WebVttCue>? = null
                while (true) {
                    val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val matched = WebVttShifter.activeCuesAt(
                        cues = state.activeSubtitleCues,
                        sourcePositionMs = posMs - state.subtitleOffsetMs,
                    )
                    if (matched != lastMatched) {
                        lastMatched = matched
                        subView.setCues(
                            matched.map { cue ->
                                Cue.Builder().setText(cue.text).build()
                            },
                        )
                    }
                    delay(60L)
                }
            }
            AndroidView(
                factory = { ctx ->
                    SubtitleView(ctx).apply {
                        isFocusable = false
                        isFocusableInTouchMode = false
                        applySubtitleViewPrefs(
                            subtitleView = this,
                            prefs = latestPlayerPrefs.value,
                            fallbackContainerHeightPx = height,
                            hudLiftProgress = latestHudLiftProgress.value,
                            hudClearancePx = latestHudClearancePx.value,
                        )
                        addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
                            val newHeight = bottom - top
                            val oldHeight = oldBottom - oldTop
                            if (newHeight > 0 && newHeight != oldHeight) {
                                v.post {
                                    applySubtitleViewPrefs(
                                        subtitleView = this,
                                        prefs = latestPlayerPrefs.value,
                                        fallbackContainerHeightPx = newHeight,
                                        hudLiftProgress = latestHudLiftProgress.value,
                                        hudClearancePx = latestHudClearancePx.value,
                                    )
                                }
                            }
                        }
                        overlaySubtitleView = this
                    }
                },
                update = { subView ->
                    overlaySubtitleView = subView
                    applySubtitleViewPrefs(
                        subtitleView = subView,
                        prefs = currentPlayerPrefs,
                        fallbackContainerHeightPx = subView.height,
                        hudLiftProgress = hudLiftProgress,
                        hudClearancePx = hudClearancePx,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Buffering / loading spinner
        if (state.loading || state.isBuffering) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = TvColors.accent,
                    strokeWidth = 3.5.dp,
                    modifier = Modifier.size(44.dp),
                )
            }
        }

        // Sleek, borderless Netflix-style center Play icon when paused (no circle ring/outline)
        val centerPlayFocused = isScrubBarFocused || !hudOverlayVisible
        val centerPlayScale by animateFloatAsState(
            targetValue = if (centerPlayFocused) 1.10f else 0.94f,
            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
            label = "centerPlayScale",
        )
        val centerPlayAlpha by animateFloatAsState(
            targetValue = if (centerPlayFocused) 0.96f else 0.56f,
            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
            label = "centerPlayAlpha",
        )
        AnimatedVisibility(
            visible = !state.isPlaying &&
                !state.loading &&
                !state.isBuffering &&
                !state.isEnded &&
                state.error == null &&
                state.activeDrawer == PlayerDrawer.NONE &&
                pendingSeekTargetMs == null,
            enter = fadeIn(animationSpec = tween(160)),
            exit = fadeOut(animationSpec = tween(140)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = centerPlayScale
                        scaleY = centerPlayScale
                        alpha = centerPlayAlpha
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Soft dark offset silhouette keeps the bare white glyph legible over bright scenes
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color(0x73000000),
                    modifier = Modifier
                        .offset(y = 2.dp)
                        .size(64.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Paused",
                    tint = Color.White,
                    modifier = Modifier.size(64.dp),
                )
            }
        }

        // Error overlay
        if (!state.error.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.scrim)
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(TvColors.surface)
                        .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Playback Error",
                        color = TvColors.bad,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = state.error!!,
                        color = TvColors.textDim,
                        fontSize = 14.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!state.isHls) {
                            TvButton(
                                label = "Try HLS Transcode",
                                onClick = { viewModel.switchToHlsFallback() },
                                variant = TvButtonVariant.Primary,
                                icon = Icons.Rounded.HighQuality,
                                modifier = Modifier.focusRequester(errorFocusRequester),
                            )
                        }
                        TvButton(
                            label = "Retry",
                            onClick = { viewModel.retryCurrentItem() },
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.Rounded.Refresh,
                            modifier = if (state.isHls) Modifier.focusRequester(errorFocusRequester) else Modifier,
                        )
                        TvButton(
                            label = "Back",
                            onClick = onExit,
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        )
                    }
                }
            }
        }

        // Clean, Restrained Netflix TV Cinema HUD
        AnimatedVisibility(
            visible = hudOverlayVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient scrim + clean Title & Episode line (top-left only)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(152.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xCC000000),
                                    Color(0x59000000),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )

                val (headerTitle, headerSubtitle) = remember(state.item) {
                    formatPlayerHeader(state.item)
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 48.dp, top = 28.dp, end = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (headerTitle.isNotBlank()) {
                        PlayerClearLogoTitle(
                            title = headerTitle,
                            logoUrl = state.item?.logoUrl,
                            maxHeight = 48.dp,
                            maxWidth = 320.dp,
                        )
                    }
                    if (!headerSubtitle.isNullOrBlank()) {
                        Text(
                            text = headerSubtitle,
                            color = TvColors.textDim,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Top-right HUD tech & active playback metadata (clean borderless dot-separated typography)
                val hudTechSummary = remember(state.item, state.qualityPreset) {
                    val badges = state.item?.let { extractMediaTechBadges(it) }
                    listOfNotNull(
                        state.qualityPreset.shortLabel,
                        badges?.resolution,
                        badges?.hdr,
                        badges?.videoCodec,
                        badges?.audioCodec,
                    ).joinToString("  ·  ")
                }
                val hudActiveModifiers = buildList {
                    if (!syncPlayState.joined && abs(state.playbackRate - 1.0f) > 0.02f) {
                        val speedFmt = if (state.playbackRate == state.playbackRate.toInt().toFloat()) {
                            "${state.playbackRate.toInt()}x"
                        } else {
                            String.format(Locale.US, "%.2fx", state.playbackRate).replace(Regex("0+x$"), "x")
                        }
                        add(speedFmt)
                    }
                    if (state.sleepTimerPreset != SleepTimerPreset.OFF) {
                        val sleepText = state.sleepTimerRemainingMs?.let {
                            "Sleep ${formatSleepTimerRemainingShort(it)}"
                        } ?: "Sleep · End"
                        add(sleepText)
                    }
                    if (state.playerPrefs.audioBoostMode != AudioBoostMode.OFF) {
                        add(state.playerPrefs.audioBoostMode.label)
                    }
                    if (state.playerPrefs.audioDelayMs != 0L) {
                        val sign = if (state.playerPrefs.audioDelayMs > 0L) "+" else ""
                        add("BT ${sign}${state.playerPrefs.audioDelayMs}ms")
                    }
                }.joinToString("  ·  ")

                if (hudTechSummary.isNotBlank() || hudActiveModifiers.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 32.dp, end = 48.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (hudTechSummary.isNotBlank()) {
                            Text(
                                text = hudTechSummary,
                                color = Color(0xC2FFFFFF),
                                style = TabularNumStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (hudActiveModifiers.isNotBlank()) {
                            Text(
                                text = hudActiveModifiers,
                                color = TvColors.accent,
                                style = TabularNumStyle.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Bottom gradient scrim (lean cinema profile)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(164.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color(0x8C000000),
                                    Color(0xE6000000),
                                ),
                            ),
                        ),
                )

                // Live Trickplay Scrub Preview floating cleanly above the scrub thumb
                val scrubPos = pendingSeekTargetMs
                if (scrubPos != null) {
                    val dur = state.durationMs.coerceAtLeast(1L)
                    TrickplayScrubPopup(
                        positionMs = scrubPos,
                        deltaMs = pendingSeekDeltaMs,
                        durationMs = dur,
                        trickplay = state.trickplay,
                        chapterTitle = state.chapterTitleAt(scrubPos),
                        tileCache = trickplayTileCache,
                        barWidthPx = progressBarWidthPx,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 48.dp, bottom = 106.dp),
                    )
                }

                // Bottom scrub bar + timestamps + single 3-4 item action row
                val displayPos = pendingSeekTargetMs ?: state.currentPositionMs
                val dur = state.durationMs.coerceAtLeast(1L)
                val progressFrac = (displayPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val bufferedFrac = (state.bufferedPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val currentChapterName = remember(state.chapters, displayPos) {
                    state.chapterTitleAt(displayPos)
                }
                val remainingText = if (state.durationMs > 0L) {
                    "-${Formatters.formatDurationMs((state.durationMs - displayPos).coerceAtLeast(0L))}"
                } else {
                    ""
                }
                val is24Hour = remember(context) { AndroidDateFormat.is24HourFormat(context) }
                val effectiveRate = if (syncPlayState.joined) 1.0f else state.playbackRate
                val endsAtText = remember(displayPos, state.durationMs, hudClockNowMs, is24Hour, effectiveRate) {
                    Formatters.formatEndsAt(
                        positionMs = displayPos,
                        durationMs = state.durationMs,
                        nowEpochMs = hudClockNowMs,
                        is24Hour = is24Hour,
                        playbackRate = effectiveRate,
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            if (size.height > 0) {
                                measuredBottomHudHeightPx = size.height
                            }
                        }
                        .padding(start = 48.dp, end = 48.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Full-width focusable Scrub Bar
                    CinemaScrubBar(
                        progressFrac = progressFrac,
                        bufferedFrac = bufferedFrac,
                        chapterStartFracs = remember(state.chapters, state.durationMs) {
                            if (state.chapters.size > 1 && state.durationMs > 0L) {
                                state.chapters
                                    .filter { it.startMs > 0L && it.startMs < state.durationMs }
                                    .map { it.startMs.toFloat() / state.durationMs.toFloat() }
                            } else {
                                emptyList()
                            }
                        },
                        isFocused = isScrubBarFocused,
                        isScrubbing = pendingSeekTargetMs != null,
                        onBarWidthChanged = { progressBarWidthPx = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(scrubBarFocusRequester)
                            .onFocusChanged { focusState ->
                                isScrubBarFocused = focusState.isFocused
                                if (focusState.isFocused) {
                                    hudFocusTarget = HudFocusTarget.SCRUB_BAR
                                }
                            }
                            .focusProperties {
                                down = audioSubsFocusRequester
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val code = keyEvent.nativeKeyEvent.keyCode
                                val repeat = keyEvent.nativeKeyEvent.repeatCount
                                when (code) {
                                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                        stepSeekBy(-seekStepMsForRepeat(repeat))
                                        true
                                    }
                                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        stepSeekBy(seekStepMsForRepeat(repeat))
                                        true
                                    }
                                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                                    AndroidKeyEvent.KEYCODE_ENTER,
                                    -> {
                                        if (pendingSeekTargetMs != null) {
                                            commitPendingSeek()
                                        } else {
                                            togglePlayPause()
                                        }
                                        true
                                    }
                                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                                        when {
                                            latestSkipPillVisible -> {
                                                runCatching { skipPillFocusRequester.requestFocus() }
                                            }
                                            latestState.showNextEpisodeCard -> {
                                                runCatching { nextEpPlayFocusRequester.requestFocus() }
                                            }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable(),
                    )

                    // Elapsed time / chapter on left, remaining time on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = Formatters.formatDurationMs(displayPos),
                                color = if (pendingSeekTargetMs != null) Color.White else TvColors.text,
                                style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            )
                            if (!currentChapterName.isNullOrBlank()) {
                                Text(
                                    text = "·  $currentChapterName",
                                    color = TvColors.textDim,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (remainingText.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = remainingText,
                                    color = TvColors.textDim,
                                    style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                )
                                if (!endsAtText.isNullOrBlank()) {
                                    Text(
                                        text = "·  $endsAtText",
                                        color = TvColors.textFaint,
                                        style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    // Single Focused Bottom Action Row (borderless Netflix / Apple TV+ controls)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type == KeyEventType.KeyDown &&
                                    keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                                ) {
                                    true
                                } else {
                                    false
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 1. Audio & Subtitles (unified 2-column overlay)
                        HudActionButton(
                            label = "Audio & Subtitles",
                            icon = Icons.Rounded.Subtitles,
                            onClick = {
                                hudFocusTarget = HudFocusTarget.ACTION_AUDIO_SUBS
                                viewModel.openDrawer(PlayerDrawer.AUDIO_SUBTITLES)
                            },
                            modifier = Modifier
                                .focusRequester(audioSubsFocusRequester)
                                .focusProperties { up = scrubBarFocusRequester }
                                .onFocusChanged { fs ->
                                    if (fs.isFocused) {
                                        isActionRowFocused = true
                                        hudFocusTarget = HudFocusTarget.ACTION_AUDIO_SUBS
                                    } else if (hudFocusTarget == HudFocusTarget.ACTION_AUDIO_SUBS) {
                                        isActionRowFocused = false
                                    }
                                },
                        )

                        // 2. Chapters (when chapters exist) OR Next Episode (when episodic & no chapters)
                        if (state.chapters.isNotEmpty()) {
                            HudActionButton(
                                label = "Chapters",
                                icon = Icons.Rounded.List,
                                onClick = {
                                    hudFocusTarget = HudFocusTarget.ACTION_CHAPTERS_OR_NEXT
                                    viewModel.openDrawer(PlayerDrawer.CHAPTERS)
                                },
                                modifier = Modifier
                                    .focusRequester(chaptersOrNextFocusRequester)
                                    .focusProperties { up = scrubBarFocusRequester }
                                    .onFocusChanged { fs ->
                                        if (fs.isFocused) {
                                            isActionRowFocused = true
                                            hudFocusTarget = HudFocusTarget.ACTION_CHAPTERS_OR_NEXT
                                        } else if (hudFocusTarget == HudFocusTarget.ACTION_CHAPTERS_OR_NEXT) {
                                            isActionRowFocused = false
                                        }
                                    },
                            )
                        } else if (state.nextEpisode != null) {
                            HudActionButton(
                                label = "Next Episode",
                                icon = Icons.Rounded.SkipNext,
                                onClick = {
                                    hudFocusTarget = HudFocusTarget.SCRUB_BAR
                                    viewModel.playNextEpisodeNow()
                                },
                                modifier = Modifier
                                    .focusRequester(chaptersOrNextFocusRequester)
                                    .focusProperties { up = scrubBarFocusRequester }
                                    .onFocusChanged { fs ->
                                        if (fs.isFocused) {
                                            isActionRowFocused = true
                                            hudFocusTarget = HudFocusTarget.ACTION_CHAPTERS_OR_NEXT
                                        } else if (hudFocusTarget == HudFocusTarget.ACTION_CHAPTERS_OR_NEXT) {
                                            isActionRowFocused = false
                                        }
                                    },
                            )
                        }

                        // 3. SyncPlay
                        HudActionButton(
                            label = if (syncPlayState.joined) {
                                "SyncPlay · ${syncPlayState.participants.size.coerceAtLeast(1)}"
                            } else {
                                "SyncPlay"
                            },
                            icon = Icons.Rounded.Group,
                            activeHighlight = syncPlayState.joined,
                            showLiveDot = syncPlayState.joined,
                            onClick = {
                                hudFocusTarget = HudFocusTarget.ACTION_SYNCPLAY
                                viewModel.openDrawer(PlayerDrawer.SYNCPLAY)
                            },
                            modifier = Modifier
                                .focusRequester(syncPlayFocusRequester)
                                .focusProperties { up = scrubBarFocusRequester }
                                .onFocusChanged { fs ->
                                    if (fs.isFocused) {
                                        isActionRowFocused = true
                                        hudFocusTarget = HudFocusTarget.ACTION_SYNCPLAY
                                    } else if (hudFocusTarget == HudFocusTarget.ACTION_SYNCPLAY) {
                                        isActionRowFocused = false
                                    }
                                },
                        )

                        // 4. Settings (Aspect/Zoom, Speed, Audio Boost, BT Sync, Stream & Version)
                        HudActionButton(
                            label = "Settings",
                            icon = Icons.Rounded.Settings,
                            onClick = {
                                hudFocusTarget = HudFocusTarget.ACTION_SETTINGS
                                viewModel.openDrawer(PlayerDrawer.SETTINGS)
                            },
                            modifier = Modifier
                                .focusRequester(settingsFocusRequester)
                                .focusProperties { up = scrubBarFocusRequester }
                                .onFocusChanged { fs ->
                                    if (fs.isFocused) {
                                        isActionRowFocused = true
                                        hudFocusTarget = HudFocusTarget.ACTION_SETTINGS
                                    } else if (hudFocusTarget == HudFocusTarget.ACTION_SETTINGS) {
                                        isActionRowFocused = false
                                    }
                                },
                        )
                    }
                }
            }
        }

        // Contextual Skip Intro / Recap / Credits floating pill (bottom-right, 1-click OK, auto-fades)
        AnimatedVisibility(
            visible = skipPillVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 48.dp, bottom = if (state.controlsVisible) 122.dp else 40.dp),
        ) {
            if (activeSeg != null) {
                TvButton(
                    label = activeSeg.type.skipLabel,
                    onClick = skipActiveSegment,
                    variant = TvButtonVariant.Primary,
                    icon = Icons.Rounded.FastForward,
                    modifier = Modifier
                        .focusRequester(skipPillFocusRequester)
                        .focusProperties {
                            if (state.controlsVisible) {
                                down = scrubBarFocusRequester
                            }
                        },
                )
            }
        }

        // Contextual Next Episode card (bottom-right near end/outro)
        AnimatedVisibility(
            visible = state.showNextEpisodeCard && state.activeDrawer == PlayerDrawer.NONE && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 48.dp, bottom = if (state.controlsVisible) 122.dp else 40.dp),
        ) {
            val nextEp = state.nextEpisode
            if (nextEp != null) {
                Column(
                    modifier = Modifier
                        .width(348.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(TvColors.surface)
                        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val thumbUrl = nextEp.thumbUrl ?: nextEp.backdropUrl
                    if (!thumbUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = thumbUrl,
                            contentDescription = nextEp.displayTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvColors.bg),
                        )
                    }
                    val countdown = state.nextEpisodeCountdownSec
                    Text(
                        text = if (countdown != null) "Next Episode in ${countdown}s" else "Next Episode",
                        color = TvColors.accent,
                        style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    )
                    val (_, epSub) = formatPlayerHeader(nextEp)
                    Text(
                        text = epSub ?: nextEp.displayTitle,
                        color = TvColors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvButton(
                            label = "Play Now",
                            onClick = { viewModel.playNextEpisodeNow() },
                            variant = TvButtonVariant.Primary,
                            icon = Icons.Rounded.SkipNext,
                            compact = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(nextEpPlayFocusRequester)
                                .focusProperties {
                                    if (state.controlsVisible) {
                                        down = scrubBarFocusRequester
                                    }
                                },
                        )
                        TvButton(
                            label = "Dismiss",
                            onClick = { viewModel.dismissNextEpisode() },
                            variant = TvButtonVariant.Secondary,
                            compact = true,
                            modifier = Modifier.focusProperties {
                                if (state.controlsVisible) {
                                    down = scrubBarFocusRequester
                                }
                            },
                        )
                    }
                }
            }
        }

        // Transient SyncPlay status pill in top-right only when waiting, buffering, reconnecting, or errored
        val showTransientSyncPlayPill = syncPlayState.joined &&
            !hudOverlayVisible &&
            state.activeDrawer == PlayerDrawer.NONE &&
            state.error == null &&
            (
                syncPlayState.groupState == SyncPlayGroupState.WAITING ||
                    syncPlayState.isLocalBuffering ||
                    syncPlayState.connectionStatus == SyncPlayConnectionStatus.RECONNECTING ||
                    syncPlayState.connectionStatus == SyncPlayConnectionStatus.CONNECTING ||
                    !syncPlayState.error.isNullOrBlank()
                )
        AnimatedVisibility(
            visible = showTransientSyncPlayPill,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 32.dp, end = 48.dp),
        ) {
            CompactSyncPlayChip(syncPlayState = syncPlayState)
        }

        // Toggleable Stats for Nerds telemetry card (non-focusable, Info key or Settings drawer)
        AnimatedVisibility(
            visible = state.statsForNerdsVisible && state.activeDrawer == PlayerDrawer.NONE && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 48.dp, top = if (hudOverlayVisible) 114.dp else 28.dp),
        ) {
            StatsForNerdsOverlay(
                state = state,
                syncPlayState = syncPlayState,
                useInMemorySubtitleOverlay = useInMemorySubtitleOverlay,
            )
        }

        // Toast pill (always above HUD scrims)
        AnimatedVisibility(
            visible = !state.toastMessage.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
        ) {
            val msg = state.toastMessage
            if (!msg.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(TvColors.hudPanel)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = msg,
                        color = TvColors.text,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // Overlays & Drawers
        when (state.activeDrawer) {
            PlayerDrawer.AUDIO_SUBTITLES -> {
                AudioSubtitlesOverlay(
                    audioTracks = state.audioTracks,
                    selectedAudioIndex = state.selectedAudioIndex,
                    subtitleTracks = state.subtitleTracks,
                    selectedSubtitleId = state.selectedSubtitleId,
                    subtitleOffsetMs = state.subtitleOffsetMs,
                    onSelectAudioTrack = { viewModel.selectAudioTrack(it, closeAfter = false) },
                    onSelectSubtitleTrack = { viewModel.selectSubtitleTrack(it, closeAfter = false) },
                    onOpenRemoteSearch = { viewModel.openRemoteSubtitleSearch() },
                    onOpenSubtitleStyle = { viewModel.openDrawer(PlayerDrawer.SUBTITLE_STYLE) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SUBTITLE_STYLE -> {
                SubtitleStyleDrawer(
                    selectedSubtitleTrack = state.selectedSubtitleTrack,
                    subtitleOffsetMs = state.subtitleOffsetMs,
                    applyingOffset = state.applyingSubtitleOffset,
                    nearbyCues = state.nearbySubtitleCues,
                    loadingNearbyCues = state.loadingNearbyCues,
                    syncServerConfigured = state.subtitleSyncServerConfigured,
                    capabilitiesProbed = state.subtitleCapabilitiesProbed,
                    canWriteFile = state.subtitleCanWriteFile,
                    canShiftFile = state.subtitleCanShiftFile,
                    canAutoSync = state.subtitleCanAutoSync,
                    hasBackup = state.subtitleHasBackup,
                    autoSyncBusy = state.subtitleAutoSyncBusy,
                    saveBusy = state.subtitleSaveBusy,
                    restoreBusy = state.subtitleRestoreBusy,
                    syncStatusMessage = state.subtitleSyncStatusMessage,
                    syncError = state.subtitleSyncError,
                    prefs = state.playerPrefs,
                    onAdjustOffset = { viewModel.adjustSubtitleOffset(it) },
                    onResetOffset = { viewModel.resetSubtitleOffset() },
                    onRefreshNearbyCues = { viewModel.refreshNearbySubtitleCues() },
                    onApplyHeardItNowCue = { cue -> viewModel.applyHeardItNowCue(cue) },
                    onAutoSync = { viewModel.autoSyncActiveSubtitle() },
                    onSaveToSrt = { viewModel.saveSubtitleOffsetToSrt() },
                    onRestoreBackup = { viewModel.restoreSubtitleBackup() },
                    onSelectSize = { viewModel.setSubtitleSizeScale(it) },
                    onSelectBgStyle = { viewModel.setSubtitleBgStyle(it) },
                    onSelectEdgeStyle = { viewModel.setSubtitleEdgeStyle(it) },
                    onSelectTextColor = { viewModel.setSubtitleTextColor(it) },
                    onSelectMarginPct = { viewModel.setSubtitleBottomMarginPct(it) },
                    onBackToAudioSubtitles = { viewModel.openDrawer(PlayerDrawer.AUDIO_SUBTITLES) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SUBTITLE_SEARCH -> {
                RemoteSubtitleSearchDrawer(
                    language = state.remoteSubSearchLang,
                    searching = state.remoteSubSearching,
                    results = state.remoteSubResults,
                    error = state.remoteSubError,
                    downloadingId = state.downloadingRemoteSubId,
                    onSelectLanguage = { viewModel.searchRemoteSubtitles(it) },
                    onDownload = { viewModel.downloadAndApplyRemoteSubtitle(it) },
                    onBackToSubtitles = { viewModel.openDrawer(PlayerDrawer.AUDIO_SUBTITLES) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.CHAPTERS -> {
                ChaptersDrawer(
                    chapters = state.chapters,
                    activeChapterIndex = state.activeChapterIndex,
                    nextEpisode = state.nextEpisode,
                    onJumpToChapter = { ch ->
                        viewModel.closeDrawer()
                        seekToPosition(ch.startMs)
                    },
                    onPlayNextEpisode = {
                        viewModel.closeDrawer()
                        viewModel.playNextEpisodeNow()
                    },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SETTINGS -> {
                val streamSpecs = remember(state.item) {
                    val badges = state.item?.let { extractMediaTechBadges(it) }
                    badges?.toDisplayList()?.take(4)?.joinToString(" · ").orEmpty()
                }
                PlaybackSettingsDrawer(
                    aspectMode = state.aspectMode,
                    playbackRate = state.playbackRate,
                    syncPlayJoined = syncPlayState.joined,
                    prefs = state.playerPrefs,
                    qualityPreset = state.qualityPreset,
                    sleepTimerPreset = state.sleepTimerPreset,
                    sleepTimerRemainingMs = state.sleepTimerRemainingMs,
                    statsForNerdsVisible = state.statsForNerdsVisible,
                    streamSpecsSummary = streamSpecs,
                    sources = state.item?.mediaSources.orEmpty(),
                    selectedSourceId = state.item?.mediaSourceId.orEmpty(),
                    onSelectAspect = { viewModel.setAspectMode(it) },
                    onSelectSpeed = { viewModel.setPlaybackRate(it) },
                    onSelectSleepTimer = { viewModel.setSleepTimer(it) },
                    onToggleStatsForNerds = { viewModel.toggleStatsForNerds() },
                    onSelectBoost = { viewModel.setAudioBoostMode(it) },
                    onAdjustAudioDelay = { viewModel.adjustAudioDelay(it) },
                    onResetAudioDelay = { viewModel.resetAudioDelay() },
                    onSelectQualityPreset = { viewModel.selectQualityPreset(it) },
                    onSelectSource = { src -> viewModel.selectMediaSource(src.id) },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.SYNCPLAY -> {
                SyncPlaySidePanel(
                    syncPlayState = syncPlayState,
                    currentItemId = state.item?.id,
                    currentItemTitle = state.item?.name,
                    onRefreshGroups = { viewModel.syncPlayManager.refreshOpenGroups() },
                    onCreateGroup = {
                        viewModel.syncPlayManager.createGroup(
                            initialItemId = state.item?.id,
                            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                        )
                    },
                    onJoinGroup = { gid ->
                        viewModel.syncPlayManager.joinGroup(gid)
                        viewModel.closeDrawer()
                    },
                    onQueueCurrentItem = state.item?.id?.let { itemId ->
                        {
                            viewModel.syncPlayManager.queueItemInGroup(
                                itemId = itemId,
                                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                            )
                            viewModel.closeDrawer()
                        }
                    },
                    onLeaveGroup = {
                        viewModel.syncPlayManager.leaveGroup(disconnectSocket = false, showLeaveToast = true)
                    },
                    onClose = { viewModel.closeDrawer() },
                )
            }
            PlayerDrawer.NONE -> Unit
        }
    }
}

private fun seekStepMsForRepeat(repeatCount: Int): Long = when {
    repeatCount >= 15 -> 60_000L
    repeatCount >= 5 -> 30_000L
    else -> 10_000L
}

private fun formatPlayerHeader(item: JfMediaItem?): Pair<String, String?> {
    if (item == null) return "" to null
    if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
        val code = when {
            item.parentIndexNumber != null && item.indexNumber != null ->
                String.format(Locale.US, "S%02dE%02d", item.parentIndexNumber, item.indexNumber)
            item.indexNumber != null ->
                String.format(Locale.US, "E%02d", item.indexNumber)
            else -> ""
        }
        val subtitle = listOf(code, item.name).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }
        return item.seriesName to subtitle
    }
    return item.name to item.productionYear?.toString()
}

@Composable
private fun CompactSyncPlayChip(
    syncPlayState: SyncPlayUiState,
    modifier: Modifier = Modifier,
) {
    val hasError = !syncPlayState.error.isNullOrBlank()
    val dotColor = when {
        hasError -> TvColors.bad
        syncPlayState.statusChip?.tone == SyncPlayChipTone.OK -> TvColors.accent
        syncPlayState.statusChip?.tone == SyncPlayChipTone.WARN -> TvColors.warn
        syncPlayState.statusChip?.tone == SyncPlayChipTone.BAD -> TvColors.bad
        else -> TvColors.textDim
    }
    val label = when {
        hasError -> "SyncPlay · Error"
        syncPlayState.connectionStatus == SyncPlayConnectionStatus.RECONNECTING -> "SyncPlay · Reconnecting"
        syncPlayState.connectionStatus == SyncPlayConnectionStatus.CONNECTING -> "SyncPlay · Connecting"
        syncPlayState.isLocalBuffering -> "SyncPlay · Buffering"
        syncPlayState.groupState == SyncPlayGroupState.WAITING -> "SyncPlay · Waiting"
        else -> "SyncPlay · ${syncPlayState.participants.size.coerceAtLeast(1)}"
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xA6141414))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            color = TvColors.text,
            style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
    }
}

/**
 * Renders the official Jellyfin ClearLogo PNG title art when [logoUrl] is present and loads cleanly,
 * with zero-flicker graceful fallback to the plain styled text [title] when missing or failed.
 */
@Composable
private fun PlayerClearLogoTitle(
    title: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 48.dp,
    maxWidth: Dp = 320.dp,
) {
    val cleanLogo = logoUrl?.trim()?.takeIf { it.isNotEmpty() }
    var logoLoaded by remember(cleanLogo) { mutableStateOf(false) }
    var logoFailed by remember(cleanLogo) { mutableStateOf(false) }

    if (cleanLogo != null && !logoFailed) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!logoLoaded) {
                Text(
                    text = title,
                    color = TvColors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AsyncImage(
                model = cleanLogo,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                onSuccess = { logoLoaded = true },
                onError = { logoFailed = true },
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .heightIn(max = maxHeight)
                    .alpha(if (logoLoaded) 1f else 0f),
            )
        }
    } else {
        Text(
            text = title,
            color = TvColors.text,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

@Composable
private fun CinemaScrubBar(
    progressFrac: Float,
    bufferedFrac: Float,
    chapterStartFracs: List<Float>,
    isFocused: Boolean,
    isScrubbing: Boolean,
    onBarWidthChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = isFocused || isScrubbing
    Box(
        modifier = modifier
            .height(18.dp)
            .onSizeChanged { onBarWidthChanged(it.width) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeight = (if (active) 3.dp else 2.dp).toPx()
            val centerY = size.height / 2f
            val trackTop = centerY - trackHeight / 2f
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            // Unfilled rail (subtle translucent gray/white)
            drawRoundRect(
                color = Color(0x38FFFFFF),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = radius,
            )

            // Buffered portion
            val bufW = (bufferedFrac.coerceIn(0f, 1f) * size.width)
            if (bufW > 0f) {
                drawRoundRect(
                    color = Color(0x30FFFFFF),
                    topLeft = Offset(0f, trackTop),
                    size = Size(bufW, trackHeight),
                    cornerRadius = radius,
                )
            }

            // Played progress track (single-color clean white)
            val progW = (progressFrac.coerceIn(0f, 1f) * size.width)
            if (progW > 0f) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(0f, trackTop),
                    size = Size(progW, trackHeight),
                    cornerRadius = radius,
                )
            }

            // Subtle chapter tick marks
            val tickW = 1.5.dp.toPx()
            chapterStartFracs.forEach { frac ->
                val x = (frac * size.width).coerceIn(0f, size.width - tickW)
                drawRect(
                    color = Color(0xB3000000),
                    topLeft = Offset(x - tickW / 2f, trackTop),
                    size = Size(tickW, trackHeight),
                )
            }

            // Compact single-color pure white scrubber thumb
            val thumbR = (if (active) 4.5.dp else 2.5.dp).toPx()
            val haloR = if (active) 7.dp.toPx() else thumbR
            val thumbX = progW.coerceIn(haloR, (size.width - haloR).coerceAtLeast(haloR))
            if (active) {
                drawCircle(
                    color = Color(0x28FFFFFF),
                    radius = haloR,
                    center = Offset(thumbX, centerY),
                )
            }
            drawCircle(
                color = Color.White,
                radius = thumbR,
                center = Offset(thumbX, centerY),
            )
        }
    }
}

@Composable
private fun HudActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeHighlight: Boolean = false,
    showLiveDot: Boolean = false,
) {
    val shape = RoundedCornerShape(999.dp)
    val fg = if (activeHighlight) TvColors.accent else Color(0xA6FFFFFF)

    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = fg,
            focusedContainerColor = Color(0x38FFFFFF),
            focusedContentColor = Color.White,
            pressedContainerColor = Color(0x47FFFFFF),
            pressedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border.None,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(
            modifier = Modifier.fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val fgColor = TvLocalContentColor.current
                if (showLiveDot) {
                    Box(
                        modifier = Modifier
                            .size(5.5.dp)
                            .clip(CircleShape)
                            .background(TvColors.accent),
                    )
                }
                TvIcon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp),
                )
                TvText(
                    text = label,
                    color = fgColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TrickplayScrubPopup(
    positionMs: Long,
    deltaMs: Long,
    durationMs: Long,
    trickplay: TrickplayInfo?,
    chapterTitle: String?,
    tileCache: TrickplayTileCache,
    barWidthPx: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val frame = remember(trickplay, positionMs) {
        trickplay?.frameForPosition(positionMs)
    }

    var tileBitmap by remember(tileCache, frame?.tileIndex) {
        mutableStateOf<Bitmap?>(frame?.let { tileCache.getCached(it.tileIndex) })
    }
    LaunchedEffect(tileCache, frame?.tileIndex, frame?.tileUrl) {
        val f = frame ?: run {
            tileBitmap = null
            return@LaunchedEffect
        }
        val cached = tileCache.getCached(f.tileIndex)
        tileBitmap = cached ?: tileCache.loadTile(f.tileIndex, f.tileUrl)
    }

    val hasThumb = trickplay != null && frame != null
    val thumbWidthDp = 220.dp
    val thumbHeightDp = if (trickplay != null && trickplay.width > 0 && trickplay.height > 0) {
        (220f * (trickplay.height.toFloat() / trickplay.width.toFloat())).coerceIn(96f, 144f).dp
    } else {
        124.dp
    }

    var popupWidthPx by remember { mutableIntStateOf(0) }
    val fallbackWidthPx = with(density) { (if (hasThumb) thumbWidthDp else 128.dp).toPx() }
    val cardWidthPx = if (popupWidthPx > 0) popupWidthPx.toFloat() else fallbackWidthPx
    val scrubFrac = (positionMs.toFloat() / durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    val trackW = barWidthPx.toFloat().coerceAtLeast(cardWidthPx)
    val clampedX = (trackW * scrubFrac - cardWidthPx / 2f)
        .coerceIn(0f, (trackW - cardWidthPx).coerceAtLeast(0f))

    val deltaSec = deltaMs / 1_000L
    val deltaLabel = when {
        deltaSec > 0 -> "+${deltaSec}s"
        deltaSec < 0 -> "${deltaSec}s"
        else -> ""
    }

    val thumbShape = RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .offset { IntOffset(clampedX.roundToInt(), 0) }
            .onSizeChanged { popupWidthPx = it.width }
            .widthIn(max = if (hasThumb) thumbWidthDp else 200.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (hasThumb && trickplay != null && frame != null) {
            Box(
                modifier = Modifier
                    .width(thumbWidthDp)
                    .height(thumbHeightDp)
                    .clip(thumbShape)
                    .background(Color(0xFF0A0A0A))
                    .border(0.75.dp, Color(0x33FFFFFF), thumbShape),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = tileBitmap
                if (bmp != null && !bmp.isRecycled) {
                    val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val srcX = (frame.col * trickplay.width).coerceIn(0, (imgBitmap.width - 1).coerceAtLeast(0))
                        val srcY = (frame.row * trickplay.height).coerceIn(0, (imgBitmap.height - 1).coerceAtLeast(0))
                        val srcW = trickplay.width.coerceAtMost((imgBitmap.width - srcX).coerceAtLeast(1))
                        val srcH = trickplay.height.coerceAtMost((imgBitmap.height - srcY).coerceAtLeast(1))
                        drawImage(
                            image = imgBitmap,
                            srcOffset = IntOffset(srcX, srcY),
                            srcSize = IntSize(srcW, srcH),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(
                                size.width.roundToInt().coerceAtLeast(1),
                                size.height.roundToInt().coerceAtLeast(1),
                            ),
                        )
                    }
                } else {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Row(
            modifier = if (hasThumb) {
                Modifier
            } else {
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = Formatters.formatDurationMs(positionMs),
                color = Color.White,
                style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
            )
            if (deltaLabel.isNotEmpty()) {
                Text(
                    text = deltaLabel,
                    color = Color(0xB8FFFFFF),
                    style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                )
            }
        }

        if (!chapterTitle.isNullOrBlank()) {
            Text(
                text = chapterTitle,
                color = Color(0xB8FFFFFF),
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = thumbWidthDp),
            )
        }
    }
}

@Composable
private fun StatsForNerdsOverlay(
    state: PlayerUiState,
    syncPlayState: SyncPlayUiState,
    useInMemorySubtitleOverlay: Boolean,
    modifier: Modifier = Modifier,
) {
    val snap = state.statsSnapshot
    val badges = remember(state.item) { state.item?.let { extractMediaTechBadges(it) } }
    val resLabel = when {
        snap.videoWidth > 0 && snap.videoHeight > 0 -> {
            val fpsPart = if (snap.videoFps > 0f) String.format(Locale.US, " @ %.2f fps", snap.videoFps) else ""
            "${snap.videoWidth}×${snap.videoHeight}$fpsPart"
        }
        state.item?.width != null && state.item.height != null -> "${state.item.width}×${state.item.height}"
        else -> "—"
    }
    val hdrLabel = snap.hdrLabel ?: badges?.hdr ?: "SDR"
    val vCodecLabel = listOfNotNull(
        (snap.videoCodec ?: badges?.videoCodec)?.uppercase(Locale.US),
        snap.videoDecoder?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank { "—" }
    val aCodecLabel = listOfNotNull(
        (snap.audioCodec ?: badges?.audioCodec)?.uppercase(Locale.US),
        if (snap.audioChannels > 0) "${snap.audioChannels}ch" else badges?.audioChannels,
        if (snap.audioSampleRateHz > 0) "${snap.audioSampleRateHz / 1000} kHz" else null,
        snap.audioDecoder?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank { "—" }
    val activeSourceBitrate = remember(state.item) {
        state.item?.mediaSources?.firstOrNull {
            it.id.equals(state.item.mediaSourceId, ignoreCase = true)
        }?.bitrate
    }
    val bitrateLabel = buildList {
        val vBps = snap.videoBitrateBps.takeIf { it > 0L } ?: activeSourceBitrate
        Formatters.formatBitrate(vBps).takeIf { it.isNotEmpty() }?.let { add("V $it") }
        Formatters.formatBitrate(snap.audioBitrateBps.takeIf { it > 0L }).takeIf { it.isNotEmpty() }?.let { add("A $it") }
    }.joinToString(" / ").ifBlank { "—" }
    val subMode = when {
        state.selectedSubtitleTrack == null -> "Off"
        useInMemorySubtitleOverlay -> {
            val off = if (state.subtitleOffsetMs != 0L) " (${WebVttShifter.formatOffsetLabel(state.subtitleOffsetMs)})" else ""
            "Overlay VTT$off"
        }
        state.selectedSubtitleTrack?.isBitmapSubtitle == true -> "Native Bitmap"
        else -> "Native MKV"
    }
    val bufSec = snap.bufferedAheadMs / 1_000.0
    val bufferLine = String.format(Locale.US, "%.1fs ahead · %d dropped", bufSec, snap.droppedFrames)

    Column(
        modifier = modifier
            .widthIn(min = 310.dp, max = 420.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xCC0D0E11))
            .border(1.dp, TvColors.hairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "STATS FOR NERDS",
            color = TvColors.accent,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        StatsRow("Transport", "${state.qualityPreset.label} (${state.item?.container?.uppercase(Locale.US) ?: "—"})")
        StatsRow("Video", "$resLabel · $hdrLabel")
        StatsRow("V-Decoder", vCodecLabel)
        StatsRow("Audio", aCodecLabel)
        StatsRow("Bitrate", bitrateLabel)
        StatsRow("Buffer", bufferLine)
        StatsRow("Subtitles", subMode)
        if (state.playerPrefs.audioBoostMode != AudioBoostMode.OFF || state.playerPrefs.audioDelayMs != 0L) {
            val sign = if (state.playerPrefs.audioDelayMs > 0L) "+" else ""
            StatsRow("Audio FX", "${state.playerPrefs.audioBoostMode.label} · BT ${sign}${state.playerPrefs.audioDelayMs}ms")
        }
        if (syncPlayState.joined) {
            val pingPart = syncPlayState.pingMs?.let { " · ping ${it}ms" }.orEmpty()
            StatsRow(
                "SyncPlay",
                "${syncPlayState.groupState.name} · drift ${syncPlayState.driftMs}ms$pingPart",
            )
        }
    }
}

@Composable
private fun StatsRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            color = TvColors.textFaint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(68.dp),
        )
        Text(
            text = value,
            color = TvColors.text,
            style = TabularNumStyle.copy(fontSize = 11.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(UnstableApi::class)
private fun formatColorInfoHdr(colorInfo: ColorInfo?): String? {
    if (colorInfo == null) return null
    return when (colorInfo.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR10"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }
}

@OptIn(UnstableApi::class)
private fun aspectModeToResizeMode(mode: AspectMode): Int = when (mode) {
    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    AspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}

private const val SUBTITLE_BASE_TEXT_SIZE_FRACTION = 0.054f
private const val SUBTITLE_MAX_BOTTOM_PADDING_FRACTION = 0.45f
private const val SUBTITLE_HUD_FALLBACK_CLEARANCE_FRACTION = 0.22f

internal fun computeSubtitleBottomPaddingPx(
    containerHeightPx: Int,
    subtitleBottomMarginPct: Int,
): Int {
    if (containerHeightPx <= 0) return 0
    val clampedPct = subtitleBottomMarginPct.coerceIn(0, 40)
    return (containerHeightPx * (clampedPct / 100f)).roundToInt()
        .coerceIn(0, (containerHeightPx * SUBTITLE_MAX_BOTTOM_PADDING_FRACTION).roundToInt())
}

internal fun computeEffectiveSubtitleBottomPaddingPx(
    containerHeightPx: Int,
    subtitleBottomMarginPct: Int,
    hudLiftProgress: Float = 0f,
    hudClearancePx: Int = 0,
): Int {
    if (containerHeightPx <= 0) return 0
    val userBottomPaddingPx = computeSubtitleBottomPaddingPx(
        containerHeightPx = containerHeightPx,
        subtitleBottomMarginPct = subtitleBottomMarginPct,
    )
    val clampedProgress = hudLiftProgress.coerceIn(0f, 1f)
    if (clampedProgress <= 0f) return userBottomPaddingPx

    val maxPaddingPx = (containerHeightPx * SUBTITLE_MAX_BOTTOM_PADDING_FRACTION).roundToInt()
    val resolvedHudClearancePx = if (hudClearancePx > 0) {
        hudClearancePx
    } else {
        (containerHeightPx * SUBTITLE_HUD_FALLBACK_CLEARANCE_FRACTION).roundToInt()
    }.coerceIn(0, maxPaddingPx)

    val extraHudPaddingPx = (resolvedHudClearancePx - userBottomPaddingPx).coerceAtLeast(0)
    return (userBottomPaddingPx + (extraHudPaddingPx * clampedProgress).roundToInt())
        .coerceIn(0, maxPaddingPx)
}

internal fun computeCompensatedSubtitleTextSizeFraction(
    subtitleSizeScale: Float,
    containerHeightPx: Int,
    bottomPaddingPx: Int,
): Float {
    val baseFraction = SUBTITLE_BASE_TEXT_SIZE_FRACTION * subtitleSizeScale
    if (containerHeightPx <= 0 || bottomPaddingPx <= 0) return baseFraction
    val remainingHeight = (containerHeightPx - bottomPaddingPx).coerceAtLeast(1)
    val scaleFactor = (containerHeightPx.toFloat() / remainingHeight.toFloat()).coerceIn(1f, 2f)
    return baseFraction * scaleFactor
}

@OptIn(UnstableApi::class)
private fun applySubtitleViewPrefs(
    subtitleView: SubtitleView,
    prefs: PlayerPreferences,
    fallbackContainerHeightPx: Int = 0,
    hudLiftProgress: Float = 0f,
    hudClearancePx: Int = 0,
) {
    val bgColor = when (prefs.subtitleBgStyle) {
        SubtitleBgStyle.SEMI -> AndroidColor.argb(170, 0, 0, 0)
        SubtitleBgStyle.SOLID -> AndroidColor.argb(240, 0, 0, 0)
        SubtitleBgStyle.OUTLINE -> AndroidColor.TRANSPARENT
        SubtitleBgStyle.NONE -> AndroidColor.TRANSPARENT
    }
    val edgeType = when {
        prefs.subtitleBgStyle == SubtitleBgStyle.OUTLINE && prefs.subtitleEdgeStyle == SubtitleEdgeStyle.NONE ->
            CaptionStyleCompat.EDGE_TYPE_OUTLINE
        prefs.subtitleEdgeStyle == SubtitleEdgeStyle.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        prefs.subtitleEdgeStyle == SubtitleEdgeStyle.DROP_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        else -> CaptionStyleCompat.EDGE_TYPE_NONE
    }
    val foregroundColor = when (prefs.subtitleTextColor) {
        SubtitleTextColor.WHITE -> AndroidColor.WHITE
        SubtitleTextColor.YELLOW -> AndroidColor.rgb(255, 224, 102)
    }
    val containerHeightPx = subtitleView.height.takeIf { it > 0 } ?: fallbackContainerHeightPx
    val bottomPaddingPx = computeEffectiveSubtitleBottomPaddingPx(
        containerHeightPx = containerHeightPx,
        subtitleBottomMarginPct = prefs.subtitleBottomMarginPct,
        hudLiftProgress = hudLiftProgress,
        hudClearancePx = hudClearancePx,
    )
    val effectiveTextSizeFraction = computeCompensatedSubtitleTextSizeFraction(
        subtitleSizeScale = prefs.subtitleSizeScale,
        containerHeightPx = containerHeightPx,
        bottomPaddingPx = bottomPaddingPx,
    )

    subtitleView.setApplyEmbeddedStyles(false)
    subtitleView.setApplyEmbeddedFontSizes(false)
    subtitleView.setStyle(
        CaptionStyleCompat(
            foregroundColor,
            bgColor,
            AndroidColor.TRANSPARENT,
            edgeType,
            AndroidColor.BLACK,
            null,
        ),
    )
    // Media3's setBottomPaddingFraction() only affects cues with Cue.line == DIMEN_UNSET;
    // WebVTT/SRT/ASS parsers set explicit cue.line values and ignore it completely.
    // Applying bottom padding directly on SubtitleView shrinks CanvasSubtitleOutput's draw
    // bounds for ALL subtitle formats (VTT, SRT, ASS/SSA, PGS/VobSub), and setting the
    // fraction to 0f prevents double-padding DIMEN_UNSET cues.
    subtitleView.setBottomPaddingFraction(0f)
    subtitleView.setFractionalTextSize(effectiveTextSizeFraction)
    if (
        subtitleView.paddingLeft != 0 ||
        subtitleView.paddingTop != 0 ||
        subtitleView.paddingRight != 0 ||
        subtitleView.paddingBottom != bottomPaddingPx
    ) {
        subtitleView.setPadding(0, 0, 0, bottomPaddingPx)
        subtitleView.requestLayout()
        subtitleView.invalidate()
    }
}

@OptIn(UnstableApi::class)
internal fun applyAudioDelayUs(posUs: Long, audioDelayMs: Long): Long {
    if (posUs == AudioSink.CURRENT_POSITION_NOT_SET) return posUs
    val shifted = posUs + (audioDelayMs * 1_000L)
    return if (shifted == AudioSink.CURRENT_POSITION_NOT_SET || shifted == C.TIME_UNSET) {
        0L
    } else {
        shifted
    }
}

@OptIn(UnstableApi::class)
private fun applySubtitleSelection(
    player: ExoPlayer,
    selectedSubtitleId: String?,
    subtitleTracks: List<PlayerSubtitleTrack>,
    disableExoText: Boolean = false,
) {
    val builder = player.trackSelectionParameters.buildUpon()
    builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
    if (selectedSubtitleId == null || disableExoText) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        player.trackSelectionParameters = builder.build()
        return
    }

    val targetSub = subtitleTracks.firstOrNull { it.id == selectedSubtitleId }
    if (targetSub == null || targetSub.isExternal) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        player.trackSelectionParameters = builder.build()
        return
    }

    val embeddedGroups = player.currentTracks.groups.filter { g ->
        g.type == C.TRACK_TYPE_TEXT &&
            g.length > 0 &&
            (0 until g.length).none { idx -> g.getTrackFormat(idx).id?.startsWith("sub:") == true }
    }
    val candidates = embeddedGroups.map { g ->
        val fmt = g.getTrackFormat(0)
        val mime = fmt.sampleMimeType.orEmpty()
        val isBitmap = mime == MimeTypes.APPLICATION_PGS ||
            mime == MimeTypes.APPLICATION_VOBSUB ||
            mime == MimeTypes.APPLICATION_DVBSUBS
        val isForced = (fmt.selectionFlags and C.SELECTION_FLAG_FORCED) != 0
        EmbeddedSubtitleCandidate(
            isBitmap = isBitmap,
            language = fmt.language.orEmpty(),
            label = fmt.label.orEmpty(),
            isForced = isForced,
        )
    }

    val matchedIdx = matchEmbeddedSubtitleTrackIndex(
        targetSub = targetSub,
        subtitleTracks = subtitleTracks,
        containerTracks = candidates,
    )
    val matchedGroup = embeddedGroups.getOrNull(matchedIdx)
    if (matchedGroup == null) {
        // Keep TRACK_TYPE_TEXT disabled until container tracks arrive and match explicitly
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    } else {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        builder.setOverrideForType(TrackSelectionOverride(matchedGroup.mediaTrackGroup, listOf(0)))
    }
    player.trackSelectionParameters = builder.build()
}

@OptIn(UnstableApi::class)
private fun applyDirectAudioSelection(
    player: ExoPlayer,
    selectedStreamIndex: Int,
    audioTracks: List<PlayerAudioTrack>,
) {
    val audioGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    if (audioGroups.isEmpty()) return

    val trackOrdinal = audioTracks.indexOfFirst { it.streamIndex == selectedStreamIndex }
    val targetEntry = audioTracks.getOrNull(trackOrdinal)

    val matchedGroup = audioGroups.getOrNull(trackOrdinal)?.takeIf { g ->
        (0 until g.length).any { idx -> g.isTrackSupported(idx) }
    } ?: audioGroups.firstOrNull { group ->
        targetEntry != null && targetEntry.language.isNotBlank() && (0 until group.length).any { idx ->
            if (!group.isTrackSupported(idx)) return@any false
            val lang = group.getTrackFormat(idx).language.orEmpty()
            lang.equals(targetEntry.language, ignoreCase = true) ||
                lang.take(2).equals(targetEntry.language.take(2), ignoreCase = true)
        }
    } ?: return

    val supportedTrackIdx = (0 until matchedGroup.length).firstOrNull { matchedGroup.isTrackSupported(it) } ?: return
    val builder = player.trackSelectionParameters.buildUpon()
    builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    builder.setOverrideForType(TrackSelectionOverride(matchedGroup.mediaTrackGroup, listOf(supportedTrackIdx)))
    player.trackSelectionParameters = builder.build()
}
